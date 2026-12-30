package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.AutomationMode
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.ScreenCaptureDump
import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.config.storage.LegacyConfigMigrator
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.GuiBazaarMarketSource
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.profit.RealizedProfitLedger
import kotlinx.serialization.json.JsonObject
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
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile

class EngineThroughputAndProfitTest {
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
    fun `coins-per-hour and capital-velocity ranking promotes Griffin Feather ahead of Cactus Flower and passes plates and Booster Cookie`() {
        val root = fixturesRoot()
        val files = Files.walk(root).use { stream ->
            stream.filter { it.isRegularFile() && it.extension == "json" }
                .sorted(compareBy { root.relativize(it).toString().replace('\\', '/') })
                .toList()
        }
        val source = GuiBazaarMarketSource()
        for (f in files) {
            source.ingest(ScreenCaptureCodec.fromJson(Files.readString(f, StandardCharsets.UTF_8)))
        }
        val snapshot = source.latestSnapshot()!!
        val cfg = ModConfig()
        val analysis = FlipScorer.analyzeFlips(snapshot, cfg)
        val passingById = analysis.passingCandidates.associateBy { it.itemId }

        assertEquals(MarketSourceMode.HYBRID, cfg.marketSourceMode)
        assertEquals(15, cfg.bazaarApiPollIntervalSec)
        assertEquals(14, cfg.maxActiveOrders)

        // Verify known-volume staples pass with v3 defaults.
        for (id in listOf("BOOSTER_COOKIE", "GLOSSY_GEMSTONE")) {
            assertTrue(id in passingById, "Expected $id to pass with v3 defaults")
        }

        // Direct-Mode-only captures have null 7d volume in fixtures: verify they pass every
        // non-volume v3 filter (in needsVolume) and pass outright once volume is known.
        val needsVolumeById = analysis.needsVolume.associateBy { it.itemId }
        for (id in listOf("UMBER_PLATE", "TUNGSTEN_PLATE", "MITHRIL_PLATE", "RECOMBOBULATOR_3000")) {
            assertTrue(id in needsVolumeById, "Expected $id to pass all non-volume v3 filters (in needsVolume)")
            val rawQuote = snapshot.quotes.getValue(id)
            assertNotNull(
                FlipScorer.evaluateQuote(rawQuote.copy(buyVolumePerHour = 100.0, sellVolumePerHour = 100.0), cfg),
                "Expected $id to pass with v3 defaults when volume is known",
            )
        }

        // Verify Griffin Feather ranks ahead of Cactus Flower!
        val order = analysis.passingCandidates.map { it.itemId }
        val griffinIdx = order.indexOf("GRIFFIN_FEATHER")
        val cactusIdx = order.indexOf("CACTUS_FLOWER")
        assertTrue(griffinIdx >= 0 && cactusIdx >= 0, "Both Griffin Feather and Cactus Flower must pass")
        assertTrue(
            griffinIdx < cactusIdx,
            "Expected Griffin Feather (idx=$griffinIdx) ahead of Cactus Flower (idx=$cactusIdx)",
        )
    }

    @Test
    fun `purse-fraction budget sizing caps recommended quantity dynamically`() {
        val quote = BazaarQuote(
            itemId = "BOOSTER_COOKIE",
            displayName = "Booster Cookie",
            buyOrderPrice = 10_000_000.0,
            sellOfferPrice = 10_800_000.0,
            buyVolumePerHour = 200.0,
            sellVolumePerHour = 200.0,
            buyOrderCount = 50,
            sellOrderCount = 50,
        )
        val cfg = ModConfig(maxOrderBudgetCoins = 50_000_000.0, budgetFractionOfPurse = 0.20, applyUndercut = false)

        // Near-top competition caps effective orders at 6 (ignores 50 resting whole-book orders), so 50M/10M = 5 passes ACTIVE too.
        val noPurseActive = FlipScorer.evaluateQuote(quote, cfg, livePurse = null)!!
        assertEquals(5, noPurseActive.recommendedQuantity)
        val noPursePassive = FlipScorer.evaluateQuote(quote, cfg.copy(flipStyle = FlipStyle.PASSIVE), livePurse = null)!!
        assertEquals(5, noPursePassive.recommendedQuantity) // 50M / 10M

        val purse100M = FlipScorer.evaluateQuote(quote, cfg, livePurse = 100_000_000.0)!!
        assertEquals(2, purse100M.recommendedQuantity) // (100M * 0.20) / 10M = 2
        assertEquals(20_000_000.0, purse100M.capitalRequired, 1e-6)
        assertTrue(purse100M.capitalVelocity > 0.0)
    }

    @Test
    fun `outbid relist cooldown 20s is decoupled from 300s stale timeout`() {
        var nowMs = 100_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })
        val entry = ActiveOrderEntry(
            slotIndex = 10,
            side = "BUY",
            itemName = "Griffin Feather",
            orderAmount = 10,
            filledAmount = 0,
            pricePerUnit = 120_000.0,
            isFilled = false,
            rawTitle = "BUY Griffin Feather",
            lore = emptyList(),
        )
        tracker.recordOrderPlaced("BUY", "Griffin Feather", 120_000.0, 10, nowMs)

        // Exact +0.1 outbid under 20s -> blocked
        nowMs += 19_000L
        assertNull(tracker.shouldCancel(entry, marketTopPrice = 120_000.1, nowMs = nowMs))

        // At 20s -> outbid triggers immediately!
        nowMs += 1_000L
        assertEquals(CancelDecision.OUTBID, tracker.shouldCancel(entry, marketTopPrice = 120_000.1, nowMs = nowMs))

        // Not outbid -> protected until stale timeout (>= 300s, scaled by order value: 1.2M * 15m/1M = 18m)
        assertNull(tracker.shouldCancel(entry, marketTopPrice = 120_000.0, nowMs = nowMs + 280_000L))
        assertEquals(CancelDecision.STALE, tracker.shouldCancel(entry, marketTopPrice = 120_000.0, nowMs = nowMs + 1_100_000L))
    }

    @Test
    fun `diversifies 14-slot portfolio, flips filled BUY via right-click slot 15, chains partial-fill right-click sell, and unwinds sell-off`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptionsUnflippable = loadClassified("session-20261225-055812/012-order-options.json")
        val orderOptionsFlippable = orderOptionsUnflippable.copy(
            slots = orderOptionsUnflippable.slots.map { slot ->
                if (slot.slotIndex == 15) {
                    slot.copy(lore = listOf("Directly create a new sell offer for", "10x products.", "Top offer: 680.0 coins", "", "Click to flip!"))
                } else {
                    slot
                }
            },
        )
        val sellPrice = loadClassified("session-20261225-055812/047-at-what-price-are-you-selling.json")
        val confirmSell = loadClassified("session-20261225-055812/048-confirm-sell-offer.json").copy(hasCooldownWarning = false)
        val flipSellPrice = confirmSell.confirmUnitPrice ?: 679.9
        val itemDetail = loadClassified("session-20261225-055812/031-wheat-seeds-enchanted-wheat.json")

        val ledger = RealizedProfitLedger(clockMs = { 10_000L })
        var nowMs = 1_000L
        var passedExcludedIds: Set<String> = emptySet()

        val filledBuy = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Enchanted Wheat",
            orderAmount = 10,
            filledAmount = 10,
            pricePerUnit = 400.0,
            isFilled = true,
            rawTitle = "BUY Enchanted Wheat",
            lore = listOf("Filled: 10/10 100%!", "You have 10 items to claim!"),
            unclaimedItems = 10,
        )
        val activeOther = ActiveOrderEntry(
            slotIndex = 20,
            side = "BUY",
            itemName = "Griffin Feather",
            orderAmount = 5,
            filledAmount = 0,
            pricePerUnit = 120_000.0,
            isFilled = false,
            rawTitle = "BUY Griffin Feather",
            lore = emptyList(),
        )

        val candidates = FlipScorer.scoreQuotes(
            listOf(
                BazaarQuote("GRIFFIN_FEATHER", "Griffin Feather", 120_000.0, 130_000.0, 500.0, 500.0, 10, 10),
                BazaarQuote("JACOBS_TICKET", "Jacob's Ticket", 27_000.0, 33_000.0, 500.0, 500.0, 10, 10),
            ),
            ModConfig(maxActiveOrders = 14),
        )

        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxActiveOrdersProvider = { 14 },
            navigationModeProvider = { BazaarNavigationMode.DIRECT_COMMAND },
            livePurseProvider = { 50_000_000.0 },
            useFlipOrderOnFullFillProvider = { true },
            marketTopPriceProvider = { side, name ->
                if (side == "SELL" && name == "Enchanted Wheat") flipSellPrice + 0.1 else null
            },
            onOrderFilledOrFlipped = { side, name, qty, price ->
                if (side == "BUY") ledger.recordBuyFill(name, qty, price, nowMs)
                else ledger.recordSellFill(name, qty, price, 0.0125, nowMs)
            },
        )

        // 1. Filled BUY row -> Right-click (button=1) -> Order options slot 15 (Flip Order) -> Best Offer -> Confirm!
        engine.startAutoFlipPortfolio { excluded ->
            passedExcludedIds = excluded
            candidates.filter { it.itemId !in excluded }
        }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        val manageWithFilled = ordersBase.copy(activeOrders = listOf(filledBuy, activeOther))
        val rightClick = engine.tick(manageWithFilled, false) as AutomationAction.ClickSlot
        assertEquals(19, rightClick.slotIndex)
        assertEquals(1, rightClick.button)

        nowMs += 100L
        val clickFlip = engine.tick(orderOptionsFlippable, false) as AutomationAction.ClickSlot
        assertEquals(15, clickFlip.slotIndex)
        // Must NOT record BUY position prematurely before the Flip Order sign/confirm succeeds!
        assertEquals(null, ledger.positionFor("Enchanted Wheat"))

        // Flip Order (slot 15) opens a Sign prompt directly -> type undercut price, then Confirm!
        nowMs += 100L
        val flipSign = engine.tick(null, signOpen = true) as AutomationAction.TypeSignAndSubmit
        assertTrue(flipSign.text.isNotBlank())
        nowMs += 100L
        assertEquals(13, (engine.tick(confirmSell, false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Order Flipped!")
        // Pending Flip Order BUY fill is recorded once loaded Manage Orders confirms the BUY order is gone!
        assertEquals(null, ledger.positionFor("Enchanted Wheat"))

        // 2. After Flip Order completes on loaded Manage Orders, BUY fill is recorded and chains straight to Jacob's Ticket BUY!
        nowMs += 100L
        val closeToBuy = engine.tick(manageWithFilled.copy(activeOrders = listOf(activeOther)), false)
        assertEquals(10L, ledger.positionFor("Enchanted Wheat")?.quantity)
        assertTrue(closeToBuy is AutomationAction.CloseScreen)
        assertTrue("GRIFFIN_FEATHER" in passedExcludedIds)
        assertTrue(engine.lastMessage.contains("Jacob's Ticket"))

        // 3. Partial-fill collect -> Right-click (button=1) on Create Sell Offer (slot 16)!
        val partialBuy = activeOther.copy(
            filledAmount = 2,
            itemName = "Enchanted Wheat",
            lore = listOf("Order amount: 5x", "Filled: 2/5 40%", "You have 2 items to claim!"),
            unclaimedItems = 2,
        )
        val partialOpts = orderOptionsUnflippable.copy(orderOptionCollectSlot = 14, orderOptionCancelSlot = 11)
        engine.startSellThemOff()
        assertEquals(AutomationMode.SELL_THEM_OFF, engine.mode)
        nowMs += 100L
        engine.tick(null, false) // /bz
        nowMs += 100L
        assertEquals(20, (engine.tick(manageWithFilled.copy(activeOrders = listOf(partialBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(14, (engine.tick(partialOpts, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 1_200L
        assertEquals(11, (engine.tick(partialOpts.copy(orderOptionCollectSlot = null), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 1_200L
        val closeToSell = engine.tick(manageWithFilled.copy(activeOrders = emptyList()), false)
        assertTrue(closeToSell is AutomationAction.CloseScreen)
        nowMs += 100L
        engine.tick(null, false) // /bz Enchanted Wheat
        nowMs += 100L
        val searchDump = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-25T08:40:00Z",
                label = "search-ew",
                title = "Bazaar ➜ \"Enchanted Wheat\"",
                screenClass = "net.minecraft.client.gui.screens.inventory.ContainerScreen",
                containerId = 7,
                totalSlots = 90,
                containerSlotCount = 54,
                slots = listOf(CapturedSlot(11, 11, false, "minecraft:hay_block", 1, "Enchanted Wheat", listOf("Buy price: 680 coins"))),
            )
        )
        assertEquals(11, (engine.tick(searchDump, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        val rightClickSell = engine.tick(itemDetail, false) as AutomationAction.ClickSlot
        assertEquals(16, rightClickSell.slotIndex)
        assertEquals(1, rightClickSell.button)
        assertTrue(rightClickSell.reason.contains("partial"))
    }

    @Test
    fun `RealizedProfitLedger tracks weighted avg cost, active run-time M per h, daily limit, coins tied up, and JSON persistence`() {
        var nowMs = 1_766_649_600_000L // fixed UTC day
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        ledger.onAutoFlipStarted(nowMs)

        ledger.recordBuyFill("Booster Cookie", 2, 10_000_000.0, nowMs)
        ledger.recordBuyFill("Booster Cookie", 2, 12_000_000.0, nowMs)
        assertEquals(11_000_000.0, ledger.positionFor("Booster Cookie")!!.averageUnitCost, 1e-6)
        assertEquals(44_000_000.0, ledger.coinsTiedUp(), 1e-6)

        // Advance 30 min active time, then 60 min PAUSED (must NOT dilute M/h!)
        nowMs += 1_800_000L
        ledger.onAutoFlipStopped(nowMs)
        nowMs += 3_600_000L
        ledger.onAutoFlipStarted(nowMs)

        // Sell 2 @ 13M w/ 1.25% tax -> net = 25,675,000; basis = 22,000,000; profit = 3,675,000
        val trade = ledger.recordSellFill("Booster Cookie", 2, 13_000_000.0, 0.0125, nowMs)!!
        assertEquals(3_675_000.0, trade.realizedProfit, 1e-4)
        assertEquals(7_350_000.0, ledger.realizedProfitPerHour(nowMs), 1.0) // 3.675M in 0.5h = 7.35M/h!
        assertEquals(22_000_000.0, ledger.coinsTiedUp(), 1e-4)
        assertEquals(70_000_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-4)
        assertEquals(14_930_000_000.0, ledger.dailyLimitRemainingCoins(15_000_000_000.0, nowMs), 1e-4)
        assertTrue(ledger.estimatedHoursToDailyLimit(15_000_000_000.0, nowMs)!! > 0.0)

        val path = tempDir.resolve("profit_ledger.json")
        ledger.save(path)

        val reloaded = RealizedProfitLedger(clockMs = { nowMs })
        reloaded.load(path)
        assertEquals(3_675_000.0, reloaded.snapshot(15_000_000_000.0, nowMs).allTimeRealizedProfit, 1e-4)
        assertEquals(70_000_000.0, reloaded.dailyVolumeUsedCoins(nowMs), 1e-4)
        assertEquals(2L, reloaded.positionFor("Booster Cookie")!!.quantity)
    }

    @Test
    fun `migrates v2 config to v3 preserving custom values, adding new v3 fields, backing up v2, and staying idempotent`() {
        val path = ConfigStore.defaultPath(tempDir)
        Files.createDirectories(path.parent)
        val v2Json = """
            {
              "schemaVersion": 2,
              "filters": {
                "minMarginPercent": 1.2,
                "maxOrderBudgetCoins": 40000000.0
              },
              "orders": {
                "maxActiveOrders": 12
              }
            }
        """.trimIndent()
        Files.writeString(path, v2Json, StandardCharsets.UTF_8)

        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(5, loaded.schemaVersion)
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertEquals(1.2, loaded.filters.minMarginPercent, 1e-9)
        assertEquals(40_000_000.0, loaded.filters.maxOrderBudgetCoins, 1e-6)
        assertEquals(0.20, loaded.filters.budgetFractionOfPurse, 1e-9)
        assertEquals(12, loaded.orders.maxActiveOrders)
        assertEquals(20L, loaded.orders.outbidRelistCooldownSec)
        assertFalse(loaded.orders.useFlipOrderOnFullFill)
        assertEquals(15_000_000_000.0, loaded.orders.dailyBazaarLimitCoins, 1e-6)
        assertEquals(5.0, loaded.orders.maxRelistLossPercent, 1e-9)
        assertEquals(1, loaded.orders.maxActiveOrdersPerItem)
        assertEquals(25.0, loaded.orders.maxSingleItemPursePercent, 1e-9)

        val v2Backup = path.resolveSibling("config.json.v2.bak")
        assertTrue(Files.exists(v2Backup))
        val parsedV4 = LegacyConfigMigrator.parser.parseToJsonElement(Files.readString(path, StandardCharsets.UTF_8)) as JsonObject
        assertFalse(LegacyConfigMigrator.migrateIfNeeded(parsedV4).migrated)
        store.close()
    }
}
