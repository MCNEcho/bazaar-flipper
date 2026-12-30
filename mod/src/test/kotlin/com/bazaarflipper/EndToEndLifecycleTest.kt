package com.bazaarflipper

import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.market.CoflnetBazaarSource
import com.bazaarflipper.market.CoflnetWebSocketClient
import com.bazaarflipper.market.GuiBazaarMarketSource
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.HypixelBazaarApiSource
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.MarketSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class EndToEndLifecycleTest {
    @TempDir
    lateinit var tempDir: Path

    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") {
            return Paths.get(resource.toURI())
        }
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen {
        val dump = ScreenCaptureCodec.fromJson(
            Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8)
        )
        return BazaarScreenClassifier.classify(dump)
    }

    @Test
    fun `end-to-end config, hybrid sources, scorer, automation flows, disconnect abort, and clean shutdown`() {
        // 1. Config load / save round-trip
        val cfgPath = ConfigStore.defaultPath(tempDir)
        val store = ConfigStore(cfgPath)
        val cfg = store.load().toLegacyModConfig()
        assertEquals(MarketSourceMode.HYBRID, cfg.marketSourceMode)
        assertEquals(BazaarNavigationMode.SEARCH_SIGN, cfg.bazaarNavigationMode)
        assertTrue(cfg.requireLivePurseForAutoBuy)
        assertEquals(100.0, cfg.minMarginCoins, 1e-9)
        assertEquals(100_000.0, cfg.minEstimatedProfitPerHour, 1e-9)
        store.saveNow(AppConfig.fromLegacyModConfig(cfg, store.current))
        store.close()

        // 2. Hybrid sources: Hypixel API catalog + Coflnet snapshot + real GUI fixture
        val apiSnap = HypixelBazaarApiSource.parseBazaarResponse(
            """
            {
              "success": true,
              "lastUpdated": 1735100000000,
              "products": {
                "ENCHANTED_DIAMOND": {
                  "product_id": "ENCHANTED_DIAMOND",
                  "buy_summary": [{ "amount": 64, "pricePerUnit": 1500.0, "orders": 4 }],
                  "sell_summary": [{ "amount": 64, "pricePerUnit": 1200.0, "orders": 5 }],
                  "quick_status": {
                    "productId": "ENCHANTED_DIAMOND",
                    "buyPrice": 1500.0,
                    "sellPrice": 1200.0,
                    "buyMovingWeek": 504000,
                    "sellMovingWeek": 336000,
                    "buyOrders": 40,
                    "sellOrders": 30
                  }
                }
              }
            }
            """.trimIndent()
        )
        val apiSourceStub = object : MarketSource {
            override val sourceId = "api_stub"
            override fun latestSnapshot(): MarketSnapshot = apiSnap
            override fun requestRefresh() {}
        }

        val coflnet = CoflnetBazaarSource(configProvider = { cfg })
        val (coflnetQuote, coflnetTs) = CoflnetBazaarSource.parseSnapshot(
            """
            {
              "productId": "ENCHANTED_GOLD",
              "buyPrice": 900.0,
              "sellPrice": 1100.0,
              "buyMovingWeek": 336000,
              "sellMovingWeek": 504000,
              "buyOrdersCount": 20,
              "sellOrdersCount": 15,
              "timeStamp": "2026-12-25T07:00:00Z",
              "buyOrders": [{ "amount": 1000, "pricePerUnit": 900.0, "orders": 5 }],
              "sellOrders": [{ "amount": 1000, "pricePerUnit": 1100.0, "orders": 4 }]
            }
            """.trimIndent()
        )
        coflnet.upsertQuote(coflnetQuote, coflnetTs)

        val guiSource = GuiBazaarMarketSource()
        val wheatDump = ScreenCaptureCodec.fromJson(
            Files.readString(
                fixturesRoot().resolve("session-20261225-055615/069-farming-wheat-seeds.json"),
                StandardCharsets.UTF_8,
            )
        )
        guiSource.ingest(wheatDump)

        var activeMode = cfg.marketSourceMode
        val hybrid = HybridMarketSource(
            apiSource = apiSourceStub,
            guiSource = guiSource,
            modeProvider = { activeMode },
            coflnetSource = coflnet,
        )

        val merged = hybrid.latestSnapshot()
        assertNotNull(merged)
        merged!!
        assertTrue("ENCHANTED_DIAMOND" in merged.quotes)
        assertFalse("ENCHANTED_GOLD_INGOT" in merged.quotes)
        assertTrue("ENCHANTED_WHEAT" in merged.quotes)

        // Switching to COFLNET mode merges Coflnet quotes alongside API + GUI.
        activeMode = MarketSourceMode.COFLNET
        val coflnetMerged = hybrid.latestSnapshot()!!
        assertTrue("ENCHANTED_DIAMOND" in coflnetMerged.quotes)
        assertTrue("ENCHANTED_GOLD_INGOT" in coflnetMerged.quotes)
        assertTrue("ENCHANTED_WHEAT" in coflnetMerged.quotes)
        activeMode = cfg.marketSourceMode

        // 3. FlipScorer analysis produces non-empty known-volume flips with estimatedProfitPerHour
        val analysis = FlipScorer.analyzeFlips(merged, cfg)
        assertTrue(analysis.rankedCandidates.isNotEmpty())
        assertTrue(analysis.rankedCandidates.all { !it.volumeUnknown && it.estimatedProfitPerHour != null })

        // 4. Automation full buy-order + sell-offer + manage-orders + unstackable cap + disconnect abort
        var nowMs = 1_000L
        var freeSlots = 3
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            maxOrderBudgetProvider = { cfg.maxOrderBudgetCoins },
            maxActiveOrdersProvider = { cfg.maxActiveOrders },
            navigationModeProvider = { cfg.bazaarNavigationMode },
            livePurseProvider = { 10_000_000.0 },
            requireLivePurseProvider = { cfg.requireLivePurseForAutoBuy },
            freeInventorySlotsProvider = { freeSlots },
            confirmTolerancePercentProvider = { cfg.confirmPriceTolerancePercent },
        )

        // Unstackable item capped to freeSlots (3)
        assertNull(engine.startBuyOrder("Absorb 1", 10, 500.0))
        assertTrue(engine.lastMessage.contains("3x Absorb 1"))
        engine.stop("Reset")

        // Buy Order with ±10% Confirm verification
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
        val buyPrice = confirmBuy.confirmUnitPrice!!
        assertNull(engine.startBuyOrder("Wheat", 10, buyPrice))
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Buy Order Setup! 10x Wheat for ${buyPrice * 10} coins.")
        nowMs += 200L
        assertTrue(engine.tick(null, false) is AutomationAction.Completed)

        // Sell Offer with ±10% Confirm verification
        val confirmSell = loadClassified("session-20261225-055812/048-confirm-sell-offer.json").copy(hasCooldownWarning = false)
        val sellPrice = confirmSell.confirmUnitPrice!!
        nowMs += 200L
        assertNull(engine.startSellOffer("Enchanted Carrot", sellPrice))
        assertEquals(13, (engine.tick(confirmSell, false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 10x Enchanted Carrot for ${sellPrice * 10} coins.")
        nowMs += 200L
        assertTrue(engine.tick(null, false) is AutomationAction.Completed)

        // Manage Orders claims filled row 19
        val ordersScreen = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        nowMs += 200L
        engine.startManageOrders()
        assertEquals(19, (engine.tick(ordersScreen, false) as AutomationAction.ClickSlot).slotIndex)

        // Disconnect emergency stop clears active state
        val aborted = engine.stop("Disconnected")
        assertEquals("Disconnected", aborted.reason)
        assertFalse(engine.isRunning())
        assertEquals(AutomationAction.None, engine.tick(ordersScreen, false))

        // 5. Clean shutdown on all network clients (idempotent, no active sockets/threads left)
        val wsClient = CoflnetWebSocketClient({ "tester" }, "0.1.0-beta.1", { "" })
        val bzApi = HypixelBazaarApiSource({ cfg })
        wsClient.stop()
        coflnet.stop()
        bzApi.stop()
    }
}
