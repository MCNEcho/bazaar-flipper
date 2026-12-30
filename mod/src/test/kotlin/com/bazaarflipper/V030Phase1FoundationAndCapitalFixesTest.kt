package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.OutbidStatus
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.OrderBookLevel
import com.bazaarflipper.profit.OrderJournal
import com.bazaarflipper.profit.OrderJournalEventType
import com.bazaarflipper.profit.RealizedProfitLedger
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

class V030Phase1FoundationAndCapitalFixesTest {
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
            Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8),
        )
        return BazaarScreenClassifier.classify(dump)
    }

    private fun makeCandidate(
        id: String,
        name: String,
        buyPrice: Double,
        sellPrice: Double,
        qty: Int,
    ): FlipCandidate = FlipCandidate(
        itemId = id,
        displayName = name,
        buyOrderPrice = buyPrice,
        sellOfferPrice = sellPrice,
        entryBuyPrice = buyPrice,
        exitSellPrice = sellPrice,
        grossSpread = sellPrice - buyPrice,
        taxRate = 0.01,
        taxPerUnit = sellPrice * 0.01,
        netProfitPerUnit = sellPrice * 0.99 - buyPrice,
        netMarginPercent = ((sellPrice * 0.99 - buyPrice) / buyPrice) * 100.0,
        effectiveHourlyVolume = 100.0,
        volumeUnknown = false,
        buyOrderCount = 10,
        sellOrderCount = 10,
        recommendedQuantity = qty,
        capitalRequired = buyPrice * qty,
        capitalVelocity = 1.0,
        estimatedTotalProfit = (sellPrice * 0.99 - buyPrice) * qty,
        estimatedProfitPerHour = 1_000_000.0,
        score = 1_000_000.0,
    )

    @Test
    fun `1 RealizedProfitLedger backs up corrupt files instead of overwriting and persists async saves cleanly`() {
        val ledgerPath = tempDir.resolve("profit_ledger.json")
        Files.writeString(ledgerPath, "{ corrupt json !!!", StandardCharsets.UTF_8)

        var nowMs = 1_700_000_000_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        ledger.load(ledgerPath)

        assertNotNull(ledger.lastLoadWarning, "Corrupt ledger must record a warning")
        val corruptBackup = tempDir.resolve("profit_ledger.json.corrupt.$nowMs")
        assertTrue(Files.exists(corruptBackup), "Corrupt ledger must be backed up before any future save")
        assertEquals("{ corrupt json !!!", Files.readString(corruptBackup, StandardCharsets.UTF_8))

        // Async save + flush writes cleanly and reloads identically.
        ledger.recordBuyFill("Fuming Potato Book", 4, 1_400_000.0, nowMs)
        ledger.saveAsync(ledgerPath)
        ledger.flushAndSaveSync(ledgerPath)

        val reloaded = RealizedProfitLedger(clockMs = { nowMs })
        reloaded.load(ledgerPath)
        assertNull(reloaded.lastLoadWarning)
        assertEquals(5_600_000.0, reloaded.heldPositionCosts()["FUMING_POTATO_BOOK"]!!, 0.01)
    }

    @Test
    fun `2 OrderJournal persists lifecycle events, tracks lastProgressAtMs, and preserves underwaterSinceMs across reload`() {
        val journalPath = tempDir.resolve("order_journal.jsonl")
        var nowMs = 10_000L
        val journal = OrderJournal(clockMs = { nowMs })
        journal.attach(journalPath)

        journal.recordPlaced("BUY", "Fuming Potato Book", 10, 1_400_000.0, nowMs)
        assertEquals(10_000L, journal.activeOrderProgress("BUY", "Fuming Potato Book")?.lastProgressAtMs)

        // Progress to 4/10 updates lastProgressAtMs; repeated 4/10 does NOT emit duplicate progress event!
        nowMs = 40_000L
        assertNotNull(journal.recordProgress("BUY", "Fuming Potato Book", 10, 4, 1_400_000.0, nowMs))
        assertEquals(40_000L, journal.activeOrderProgress("BUY", "Fuming Potato Book")?.lastProgressAtMs)
        nowMs = 50_000L
        assertNull(journal.recordProgress("BUY", "Fuming Potato Book", 10, 4, 1_400_000.0, nowMs))
        assertEquals(40_000L, journal.activeOrderProgress("BUY", "Fuming Potato Book")?.lastProgressAtMs)

        // Stop-loss hold persists underwaterSinceMs!
        nowMs = 60_000L
        journal.recordStopLossHeld("Null Ovoid", 130_000.0, "Stop-loss held", nowMs)
        nowMs = 90_000L
        journal.recordStopLossHeld("Null Ovoid", 128_000.0, "Still held", nowMs)
        assertEquals(60_000L, journal.underwaterSinceMs("Null Ovoid"), "First underwater timestamp must be preserved")
        journal.flushAndShutdown()

        // Reload in a fresh OrderJournal -> active progress and underwaterSinceMs survive restart!
        val reloaded = OrderJournal(clockMs = { nowMs })
        reloaded.attach(journalPath)
        assertEquals(4, reloaded.activeOrderProgress("BUY", "Fuming Potato Book")?.filledQuantity)
        assertEquals(40_000L, reloaded.activeOrderProgress("BUY", "Fuming Potato Book")?.lastProgressAtMs)
        assertEquals(60_000L, reloaded.underwaterSinceMs("Null Ovoid"))
        assertTrue(reloaded.recentEventsSnapshot().any { it.type == OrderJournalEventType.STOP_LOSS_HELD })
        reloaded.flushAndShutdown()
    }

    @Test
    fun `3 SELL cancel stop-loss guard keeps resting SELL offer when relisting would breach stop-loss`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        var nowMs = 1_000L
        val crashingQuote = BazaarQuote(
            itemId = "NULL_OVOID",
            displayName = "Null Ovoid",
            buyOrderPrice = 110_000.0,
            sellOfferPrice = 120_000.0, // cost basis is 150,000 -> 120,000 * 0.99 = 118,800 (< 142,500 5% stop-loss!)
            buyVolumePerHour = 100.0,
            sellVolumePerHour = 100.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            sellOfferLevels = listOf(OrderBookLevel(120_000.0, 50L, 4), OrderBookLevel(160_000.0, 20L, 2)),
        )
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            outbidRelistCooldownSecProvider = { 45L },
            maxRelistLossPercentProvider = { 5.0 },
            taxRateProvider = { 0.01 },
            itemCostBasisProvider = { 150_000.0 },
            marketQuoteProvider = { crashingQuote },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 120_000.0 else 110_000.0 },
        )
        engine.orderTracker.recordOrderPlaced("SELL", "Null Ovoid", 160_000.0, 10, nowMs)
        nowMs += 60_000L
        val restingSell = ActiveOrderEntry(19, "SELL", "Null Ovoid", 10, 0, 160_000.0, false, "SELL Null Ovoid", emptyList())

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        val action = engine.tick(ordersBase.copy(activeOrders = listOf(restingSell)), false)

        // Must NOT click slot 19 to cancel the resting SELL offer into an un-relistable stop-loss trap!
        assertEquals(AutomationAction.None, action, "Resting SELL must NOT be cancelled when relist breaches stop-loss")
        assertNotNull(engine.orderJournal.underwaterSinceMs("Null Ovoid"), "Journal should record underwater timestamp")
    }

    @Test
    fun `4 Stale order timeout honors FlipStyle staleCancelMinutes instead of waiting 12_5 hours on 50M orders`() {
        var nowMs = 1_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })
        // 50M order: previously 50 * 15 min = 750 min (12.5 hours)!
        val bigEntry = ActiveOrderEntry(19, "BUY", "Recombobulator 3000", 5, 0, 10_000_000.0, false, "BUY Recombobulator 3000", emptyList())
        tracker.recordOrderPlaced("BUY", "Recombobulator 3000", 10_000_000.0, 5, nowMs)

        // At 15 minutes in ACTIVE mode (max = 5m * 4 = 20m): still waiting
        assertNull(
            tracker.shouldCancel(
                entry = bigEntry,
                marketTopPrice = 10_000_000.0,
                nowMs = nowMs + 15L * 60_000L,
                minOrderAgeBeforeCancelSec = 300L,
                orderCancelMinutesPerMillion = 15.0,
                staleCancelMinutes = FlipStyle.ACTIVE.staleCancelMinutes,
            ),
        )
        // At 21 minutes in ACTIVE mode: cancels cleanly as STALE (not 12.5 hours later!)
        assertEquals(
            CancelDecision.STALE,
            tracker.shouldCancel(
                entry = bigEntry,
                marketTopPrice = 10_000_000.0,
                nowMs = nowMs + 21L * 60_000L,
                minOrderAgeBeforeCancelSec = 300L,
                orderCancelMinutesPerMillion = 15.0,
                staleCancelMinutes = FlipStyle.ACTIVE.staleCancelMinutes,
            ),
        )
        // In PASSIVE mode (staleCancelMinutes = 45.0 -> 180m cap): still waiting at 21m, cancels at 181m!
        assertNull(
            tracker.shouldCancel(
                entry = bigEntry,
                marketTopPrice = 10_000_000.0,
                nowMs = nowMs + 21L * 60_000L,
                minOrderAgeBeforeCancelSec = 900L,
                orderCancelMinutesPerMillion = 15.0,
                staleCancelMinutes = FlipStyle.PASSIVE.staleCancelMinutes,
            ),
        )
        assertEquals(
            CancelDecision.STALE,
            tracker.shouldCancel(
                entry = bigEntry,
                marketTopPrice = 10_000_000.0,
                nowMs = nowMs + 181L * 60_000L,
                minOrderAgeBeforeCancelSec = 900L,
                orderCancelMinutesPerMillion = 15.0,
                staleCancelMinutes = FlipStyle.PASSIVE.staleCancelMinutes,
            ),
        )
    }

    @Test
    fun `5 Averaging-down block skips underwater or large held ledger positions while counting held stock in exposure caps`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        var nowMs = 1_000L
        val nullOvoid = makeCandidate("NULL_OVOID", "Null Ovoid", 140_000.0, 145_000.0, 5)
        val fumingBook = makeCandidate("FUMING_POTATO_BOOK", "Fuming Potato Book", 1_400_000.0, 1_520_000.0, 5)

        // Player holds 2M of underwater Null Ovoid (cost 150k, live sell 145k) after a restart -> MUST skip Null Ovoid & pick Fuming!
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            heldLedgerPositionsProvider = { mapOf("NULL_OVOID" to 2_000_000.0) },
            itemCostBasisProvider = { name -> if (name.contains("Null", ignoreCase = true)) 150_000.0 else null },
            marketTopPriceProvider = { side, name -> if (side == "SELL" && name.contains("Null", ignoreCase = true)) 145_000.0 else 1_520_000.0 },
        )
        engine.startAutoFlipPortfolio { listOf(nullOvoid, fumingBook) }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        assertTrue(engine.lastMessage.contains("Fuming Potato Book"), "Expected bot to skip held Null Ovoid and pick Fuming, got: ${engine.lastMessage}")

        // Also verify held position cost counts toward single-item exposure cap on manual startBuyOrder!
        val exposureEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            livePurseProvider = { 10_000_000.0 },
            maxSingleItemPursePercentProvider = { 25.0 }, // max 2.5M exposure per item
            heldLedgerPositionsProvider = { mapOf("FUMING_POTATO_BOOK" to 2_000_000.0) },
            requireVerifiedBazaarCatalogProvider = { false },
        )
        val err = exposureEngine.startBuyOrder("Fuming Potato Book", 1, customUnitPrice = 1_000_000.0) // 2M held + 1M new = 3M > 2.5M!
        assertNotNull(err, "Held ledger position must count toward single-item exposure cap")
        assertTrue(err!!.contains("exposure cap", ignoreCase = true), "Got: $err")
    }

    @Test
    fun `6 Purse Floor Reserve protects cash across FlipScorer, auto-buy, manual buy, and v10 to v11 migration`() {
        // (a) FlipScorer respects purseFloorReserveCoins: 15M purse with 10M reserve => only 5M spendable!
        val cfg = ModConfig(
            purseFloorReserveCoins = 10_000_000.0,
            maxOrderBudgetCoins = 50_000_000.0,
            budgetFractionOfPurse = 1.0,
            maxSingleItemPursePercent = 100.0,
            minMarginCoins = 100.0,
            minMarginPercent = 0.5,
            minHourlyVolume = 15.0,
            minEstimatedProfitPerHour = 10_000.0,
            minEstimatedTotalProfitCoins = 1_000.0,
            requireVerifiedBazaarCatalog = false,
            excludeManipulatedFlips = false,
        )
        val quote = BazaarQuote(
            itemId = "FUMING_POTATO_BOOK",
            displayName = "Fuming Potato Book",
            buyOrderPrice = 1_000_000.0,
            sellOfferPrice = 1_100_000.0,
            buyVolumePerHour = 300.0,
            sellVolumePerHour = 300.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
        )
        val cand = FlipScorer.evaluateQuote(quote, cfg, livePurse = 15_000_000.0)
        assertNotNull(cand)
        assertTrue(cand!!.capitalRequired <= 5_000_000.0 + 1.0, "FlipScorer must cap spend to purse minus reserve (<=5M), got ${cand.capitalRequired}")

        // When purse <= reserve (8M purse, 10M reserve): FlipScorer recommends nothing (0 spendable)!
        assertNull(FlipScorer.evaluateQuote(quote, cfg, livePurse = 8_000_000.0))

        // (b) Manual startBuyOrder refuses orders that dip into Purse Floor Reserve!
        val engine = BazaarAutomationEngine(
            livePurseProvider = { 15_000_000.0 },
            purseFloorReserveCoinsProvider = { 10_000_000.0 },
            maxOrderBudgetProvider = { 50_000_000.0 },
            maxSingleItemPursePercentProvider = { 50.0 },
            requireVerifiedBazaarCatalogProvider = { false },
        )
        val manualErr = engine.startBuyOrder("Fuming Potato Book", 6, customUnitPrice = 1_000_000.0) // 6M > 5M spendable!
        assertNotNull(manualErr, "Manual buy must respect Purse Floor Reserve")
        assertNull(engine.startBuyOrder("Fuming Potato Book", 4, customUnitPrice = 1_000_000.0))

        // (c) Schema v10 -> v11 migration creates .v10.bak and defaults purseFloorReserveCoins = 0.0
        val v10Path = ConfigStore.defaultPath(tempDir.resolve("v10"))
        Files.createDirectories(v10Path.parent)
        Files.writeString(
            v10Path,
            """
            {
              "schemaVersion": 10,
              "general": { "bazaarFlipperUpgrade": "TIER_2", "quickSetupShown": true },
              "orders": { "maxActiveOrders": 12, "humanizedPacingEnabled": true }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val store = ConfigStore(v10Path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertEquals(0.0, loaded.orders.purseFloorReserveCoins, 0.001)
        assertTrue(Files.exists(v10Path.resolveSibling("config.json.v10.bak")))
        store.close()
    }
}
