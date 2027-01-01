package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.DynamicSlotScaler
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.market.BaselineFetchTarget
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.CoflnetBazaarSource
import com.bazaarflipper.market.HistoricalPriceBaseline
import com.bazaarflipper.market.HistoricalPriceBaselineCache
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.HypixelBazaarApiSource
import com.bazaarflipper.market.MarketPulseTracker
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.MarketSource
import com.bazaarflipper.market.OrderBookLevel
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.profit.OrderJournal
import com.bazaarflipper.profit.OrderJournalEventType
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class V030Phase2ThroughputExitsAndSpikeDefenseTest {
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
    fun `1 Journal cleanups prune missing manual cancels, preserve concurrent orders on rollback, proactively clear recovered underwater, and guard pure STALE underwater SELL`() {
        val journalPath = tempDir.resolve("order_journal.jsonl")
        var nowMs = 10_000L
        val journal = OrderJournal(clockMs = { nowMs })
        journal.attach(journalPath)

        // (a) Concurrent SELL #1 + failed SELL #2 rollback must preserve SELL #1 live AND across restart!
        val firstSell = journal.recordPlaced("SELL", "Recombobulator 3000", 2, 10_000_000.0, nowMs)
        nowMs = 15_000L
        journal.recordPlaced("SELL", "Recombobulator 3000", 1, 9_999_999.0, nowMs)
        nowMs = 16_000L
        journal.recordRollback("SELL", "Recombobulator 3000", 1, 9_999_999.0, nowMs)
        assertEquals(firstSell.orderId, journal.activeOrderProgress("SELL", "Recombobulator 3000")?.orderId)

        // (b) Missing manually cancelled BUY requires 2-scan confirmation (never drops on 1st screen-before-chat frame!),
        // then prunes past grace window while fresh BUY stays intact.
        nowMs = 20_000L
        journal.recordPlaced("BUY", "Fuming Potato Book", 5, 1_400_000.0, nowMs)
        nowMs = 35_000L
        journal.recordPlaced("BUY", "Hydra Heart", 3, 900_000.0, nowMs)
        val firstScanPruned = journal.pruneMissingOrders(
            liveKeys = setOf("SELL:RECOMBOBULATOR_3000"),
            nowMs = 36_000L,
            graceMs = 10_000L,
            containerId = 10,
        )
        assertEquals(0, firstScanPruned, "First missing scan must NOT prune prematurely (screen-before-chat safety)")
        assertNotNull(journal.activeOrderProgress("BUY", "Fuming Potato Book"))

        val secondScanPruned = journal.pruneMissingOrders(
            liveKeys = setOf("SELL:RECOMBOBULATOR_3000"),
            nowMs = 37_000L,
            graceMs = 10_000L,
            containerId = 11,
        )
        assertEquals(1, secondScanPruned, "Second confirming scan (reopened container) prunes old missing BUY; fresh BUY stays")
        assertNull(journal.activeOrderProgress("BUY", "Fuming Potato Book"))
        assertNotNull(journal.activeOrderProgress("BUY", "Hydra Heart"))
        assertTrue(journal.recentEventsSnapshot().any { it.type == OrderJournalEventType.CANCELLED && it.reason == "PRUNED_MISSING" })
        journal.flushAndShutdown()

        // Verify disk replay preserves rolled-back concurrent SELL #1 and pruned BUY removal.
        val reloaded = OrderJournal(clockMs = { nowMs })
        reloaded.attach(journalPath)
        assertEquals(firstSell.orderId, reloaded.activeOrderProgress("SELL", "Recombobulator 3000")?.orderId)
        assertNull(reloaded.activeOrderProgress("BUY", "Fuming Potato Book"))
        reloaded.flushAndShutdown()

        // (c) Proactive underwater clear when resting SELL recovers above stop-loss WITHOUT needing a cancel trigger.
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        nowMs = 100_000L
        var liveSellTop = 120_000.0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            outbidRelistCooldownSecProvider = { 45L },
            maxRelistLossPercentProvider = { 5.0 },
            taxRateProvider = { 0.01 },
            itemCostBasisProvider = { 150_000.0 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") liveSellTop else 110_000.0 },
            marketQuoteProvider = {
                BazaarQuote(
                    itemId = "NULL_OVOID",
                    displayName = "Null Ovoid",
                    buyOrderPrice = 110_000.0,
                    sellOfferPrice = liveSellTop,
                    buyVolumePerHour = 100.0,
                    sellVolumePerHour = 100.0,
                    buyOrderCount = 10,
                    sellOrderCount = 10,
                    sellOfferLevels = listOf(OrderBookLevel(liveSellTop, 20L, 2)),
                )
            },
        )
        engine.orderJournal.recordStopLossHeld("Null Ovoid", 120_000.0, "Was underwater", nowMs)
        assertNotNull(engine.orderJournal.underwaterSinceMs("Null Ovoid"))

        // Price recovers to 160k (we are top offer at 160k -> NOT outbid, NOT stale!)
        liveSellTop = 160_000.0
        val restingSell = ActiveOrderEntry(19, "SELL", "Null Ovoid", 10, 0, 160_000.0, false, "SELL Null Ovoid", emptyList())
        engine.orderTracker.recordOrderPlaced("SELL", "Null Ovoid", 160_000.0, 10, nowMs)
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(ordersBase.copy(activeOrders = listOf(restingSell)), false)
        assertNull(engine.orderJournal.underwaterSinceMs("Null Ovoid"), "Recovered SELL price must proactively clear underwater timer")

        // (d) True non-outbid STALE underwater SELL (our resting SELL at 130k IS the top offer, so OUTBID=false, only STALE fires at 25m!)
        nowMs = 2_000_000L
        val staleTopSellEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxRelistLossPercentProvider = { 5.0 },
            taxRateProvider = { 0.01 },
            itemCostBasisProvider = { 150_000.0 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 130_000.0 else 110_000.0 },
            marketQuoteProvider = {
                BazaarQuote(
                    itemId = "NULL_OVOID",
                    displayName = "Null Ovoid",
                    buyOrderPrice = 110_000.0,
                    sellOfferPrice = 130_000.0, // Matches our own order -> NOT outbid!
                    buyVolumePerHour = 100.0,
                    sellVolumePerHour = 100.0,
                    buyOrderCount = 10,
                    sellOrderCount = 10,
                    sellOfferLevels = listOf(OrderBookLevel(130_000.0, 10L, 1)),
                )
            },
        )
        val staleTopSell = ActiveOrderEntry(19, "SELL", "Null Ovoid", 10, 0, 130_000.0, false, "SELL Null Ovoid", emptyList())
        staleTopSellEngine.orderTracker.recordOrderPlaced("SELL", "Null Ovoid", 130_000.0, 10, nowMs - 25L * 60_000L)
        staleTopSellEngine.startAutoFlipPortfolio { emptyList() }
        staleTopSellEngine.tick(null, false)
        nowMs += 100L
        assertEquals(
            AutomationAction.None,
            staleTopSellEngine.tick(ordersBase.copy(activeOrders = listOf(staleTopSell)), false),
            "Non-outbid STALE underwater SELL must NOT be cancelled",
        )
    }

    @Test
    fun `2 DynamicSlotScaler preserves manual cap when disabled and scales cleanly by tax tier while reserving sell headroom`() {
        assertEquals(3, DynamicSlotScaler.reservedSellHeadroom(BazaarTaxTier.NONE))
        assertEquals(4, DynamicSlotScaler.reservedSellHeadroom(BazaarTaxTier.TIER_1))
        assertEquals(4, DynamicSlotScaler.reservedSellHeadroom(BazaarTaxTier.TIER_2))

        // Disabled -> preserves user's configured maxActiveOrders
        assertEquals(
            8,
            DynamicSlotScaler.effectiveMaxTotalOrdersForNewBuy(BazaarTaxTier.TIER_2, 8, dynamicEnabled = false),
        )
        // Enabled without purse cap -> 11 / 17 / 24
        assertEquals(11, DynamicSlotScaler.effectiveMaxTotalOrdersForNewBuy(BazaarTaxTier.NONE, 8, dynamicEnabled = true))
        assertEquals(17, DynamicSlotScaler.effectiveMaxTotalOrdersForNewBuy(BazaarTaxTier.TIER_1, 8, dynamicEnabled = true))
        assertEquals(24, DynamicSlotScaler.effectiveMaxTotalOrdersForNewBuy(BazaarTaxTier.TIER_2, 8, dynamicEnabled = true))

        // Purse-gated scaling: with 25M spendable purse, 10M target order budget, and 8 active orders on TIER_2 -> floor(25/10)=2 -> 10
        assertEquals(
            10,
            DynamicSlotScaler.effectiveMaxTotalOrdersForNewBuy(
                taxTier = BazaarTaxTier.TIER_2,
                configuredMaxOrders = 8,
                dynamicEnabled = true,
                activeBuyCount = 5,
                activeSellCount = 3,
                spendablePurse = 25_000_000.0,
                targetOrderBudgetCoins = 10_000_000.0,
            ),
        )
        // Finding #5: leftover 1M cash on a 50M budget with 20 active orders must NOT allow order #21!
        assertEquals(
            20,
            DynamicSlotScaler.effectiveMaxTotalOrdersForNewBuy(
                taxTier = BazaarTaxTier.TIER_2,
                configuredMaxOrders = 8,
                dynamicEnabled = true,
                activeBuyCount = 12,
                activeSellCount = 8,
                spendablePurse = 1_000_000.0,
                targetOrderBudgetCoins = 50_000_000.0,
            ),
        )

        // End-to-end engine check: 8 active orders on TIER_2 with maxActiveOrders=8 -> blocked when dynamic=false, starts 9th BUY when dynamic=true!
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val eightOrders = (0 until 8).map { i ->
            val label = "Mock Item ${'A' + i}"
            ActiveOrderEntry(10 + i, "BUY", label, 10, 0, 100_000.0, false, "BUY $label", emptyList())
        }
        val cand = makeCandidate("RECOMBOBULATOR_3000", "Recombobulator 3000", 8_000_000.0, 9_000_000.0, 1)

        var dynamicOn = false
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxActiveOrdersProvider = { 8 },
            maxOrderBudgetProvider = { 20_000_000.0 },
            taxTierProvider = { BazaarTaxTier.TIER_2 },
            dynamicSlotScalingEnabledProvider = { dynamicOn },
            livePurseProvider = { 200_000_000.0 },
            requireVerifiedBazaarCatalogProvider = { false },
        )
        engine.startAutoFlipPortfolio { listOf(cand) }
        engine.tick(null, false)
        nowMs += 100L
        // Disabled -> 8/8 full, stays idle (None)
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = eightOrders), false))

        // Enabled -> dynamic cap scales past 8, closes Manage Orders to start 9th BUY!
        dynamicOn = true
        nowMs += 4_000L
        engine.startAutoFlipPortfolio { listOf(cand) }
        engine.tick(null, false)
        nowMs += 100L
        val scaledAction = engine.tick(ordersBase.copy(containerId = 37, activeOrders = eightOrders), false)
        assertEquals(AutomationAction.CloseScreen, scaledAction)
        assertTrue(engine.lastMessage.contains("Recombobulator 3000"))
    }

    @Test
    fun `3 Early Partial BUY Fill Harvesting requires threshold, 3m idle, spare slots, and caps at 1 harvest per order`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        var nowMs = 10_000L
        var harvestEnabled = false
        var freeSlots = 20

        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            taxTierProvider = { BazaarTaxTier.TIER_1 }, // 21 max slots
            earlyPartialBuyHarvestEnabledProvider = { harvestEnabled },
            partialHarvestMinCoinsProvider = { 2_000_000.0 },
            freeInventorySlotsProvider = { freeSlots },
            minOrderAgeBeforeCancelSecProvider = { 3_600L },
            outbidRelistCooldownSecProvider = { 3_600L },
        )

        val partialBuy = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Fuming Potato Book",
            orderAmount = 10,
            filledAmount = 2, // 2 * 1.4M = 2.8M >= 2.0M threshold
            pricePerUnit = 1_400_000.0,
            isFilled = false,
            rawTitle = "BUY Fuming Potato Book",
            lore = emptyList(),
            hasClaimable = true,
            isPartiallyFilled = true,
        )
        engine.orderJournal.recordPlaced("BUY", "Fuming Potato Book", 10, 1_400_000.0, nowMs)
        nowMs += 10_000L
        engine.orderJournal.recordProgress("BUY", "Fuming Potato Book", 10, 2, 1_400_000.0, nowMs)

        // Advance 4 minutes idle before starting the Manage Orders sweep.
        nowMs += 240_000L

        // (a) Disabled -> does NOT harvest even after 4 minutes idle
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(containerId = 40, activeOrders = listOf(partialBuy)), false))

        // (b) Enabled, but inventory tight (<3 slots) -> does NOT harvest
        harvestEnabled = true
        freeSlots = 2
        nowMs += 4_000L
        // Step through Go Back refresh -> fresh Manage Orders containerId
        assertTrue(engine.tick(ordersBase.copy(containerId = 40, activeOrders = listOf(partialBuy)), false) is AutomationAction.ClickSlot)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(containerId = 41, activeOrders = listOf(partialBuy)), false))

        // (c) Enabled + 20 free slots + 4m idle + 2.8M filled >= 2M -> clicks slot 19 to harvest!
        freeSlots = 20
        nowMs += 4_000L
        assertTrue(engine.tick(ordersBase.copy(containerId = 41, activeOrders = listOf(partialBuy)), false) is AutomationAction.ClickSlot)
        nowMs += 100L
        val harvestAction = engine.tick(ordersBase.copy(containerId = 42, activeOrders = listOf(partialBuy)), false)
        assertTrue(harvestAction is AutomationAction.ClickSlot && harvestAction.slotIndex == 19, "Expected early harvest click, got $harvestAction")

        // (d) Finding #8: if the click failed (no BuyClaimed chat), we do NOT spam immediately (60s backoff),
        //     but after 65s the order is STILL eligible to retry!
        nowMs += 2_000L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(containerId = 43, activeOrders = listOf(partialBuy)), false))
        nowMs += 65_000L
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        val retryHarvest = engine.tick(ordersBase.copy(containerId = 44, activeOrders = listOf(partialBuy)), false)
        assertTrue(retryHarvest is AutomationAction.ClickSlot && retryHarvest.slotIndex == 19, "Failed click must remain retryable after cooldown")

        // (e) Real BuyClaimed chat arrives -> records claimedQuantity=2 in OrderJournal & queues immediate SELL!
        engine.onChatMessage("[Bazaar] Claimed 2x Fuming Potato Book worth 2,800,000 coins bought for 1,400,000 each!")
        assertEquals(2, engine.orderJournal.activeOrderProgress("BUY", "Fuming Potato Book")?.claimedQuantity)

        // (f) Even after stop() + startAutoFlipPortfolio() and 4m more idle with more fills (4/10),
        //     OrderJournal.claimedQuantity > 0 permanently blocks a 2nd early harvest on this order!
        engine.stop("restart test")
        nowMs += 240_000L
        val moreFilledPartial = partialBuy.copy(filledAmount = 4)
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        val afterRestartAction = engine.tick(ordersBase.copy(containerId = 45, activeOrders = listOf(moreFilledPartial)), false)
        assertEquals(AutomationAction.None, afterRestartAction, "Per-order harvest cap must survive stop/restart once claimed")
    }

    @Test
    fun `4 Timed Stop-Loss Escape respects hold duration, -15pct hard floor, session loss cap, and rollback refunds`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val confirmSellBase = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
        var nowMs = 1_000L
        var escapeMin = 60
        var sessionCap = 5_000_000.0
        var liveSellTop = 900_000.0 // Cost basis 1_000_000 -> net ~891_000 (~10.9% loss: below 5% stop-loss, above 15% hard floor!)

        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            outbidRelistCooldownSecProvider = { 45L },
            maxRelistLossPercentProvider = { 5.0 },
            timedStopLossEscapeMinutesProvider = { escapeMin },
            maxSessionStopLossCoinsProvider = { sessionCap },
            taxRateProvider = { 0.01 },
            itemCostBasisProvider = { 1_000_000.0 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") liveSellTop else 850_000.0 },
            marketQuoteProvider = {
                BazaarQuote(
                    itemId = "NULL_OVOID",
                    displayName = "Null Ovoid",
                    buyOrderPrice = 850_000.0,
                    sellOfferPrice = liveSellTop,
                    buyVolumePerHour = 100.0,
                    sellVolumePerHour = 100.0,
                    buyOrderCount = 10,
                    sellOrderCount = 10,
                    sellOfferLevels = listOf(OrderBookLevel(liveSellTop, 50L, 4), OrderBookLevel(1_050_000.0, 20L, 2)),
                )
            },
        )
        val restingSell = ActiveOrderEntry(19, "SELL", "Null Ovoid", 10, 0, 1_050_000.0, false, "SELL Null Ovoid", emptyList())
        engine.orderTracker.recordOrderPlaced("SELL", "Null Ovoid", 1_050_000.0, 10, nowMs)
        engine.orderJournal.recordStopLossHeld("Null Ovoid", 900_000.0, "Underwater", nowMs)

        // (a) At 30 min (< 60 min) -> still held!
        nowMs += 30L * 60_000L
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(containerId = 50, activeOrders = listOf(restingSell)), false))

        // (b) At 65 min, but price crashed to 800k (-20.8% net, below -15% hard floor!) -> STILL held!
        nowMs += 35L * 60_000L
        liveSellTop = 800_000.0
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(containerId = 51, activeOrders = listOf(restingSell)), false))

        // (c) At 65 min, price at 900k (-10.9% net, inside -15% hard floor), but session cap is 500k while est loss is ~1.09M -> STILL held!
        nowMs += 4_000L
        liveSellTop = 900_000.0
        sessionCap = 500_000.0
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(containerId = 52, activeOrders = listOf(restingSell)), false))

        // (d) Raise session cap to 5M -> Timed stop-loss escape ALLOWS cancel of slot 19!
        nowMs += 4_000L
        sessionCap = 5_000_000.0
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        val escapeCancel = engine.tick(ordersBase.copy(containerId = 53, activeOrders = listOf(restingSell)), false)
        assertTrue(escapeCancel is AutomationAction.ClickSlot && escapeCancel.slotIndex == 19, "Expected escape cancel click, got $escapeCancel")

        // (e) Confirming an escaped SELL charges sessionStopLossEscapeSpent(), and rollback refunds it cleanly!
        engine.stop("reset")
        engine.orderJournal.recordStopLossHeld("Null Ovoid", 900_000.0, "Underwater", nowMs - 65L * 60_000L)
        engine.startSellOffer("Null Ovoid", customUnitPrice = 900_000.0)
        nowMs += 100L
        val confirmScreen = confirmSellBase.copy(
            confirmUnitPrice = 900_000.0,
            confirmQuantity = 10,
            hasCooldownWarning = false,
        )
        val confirmClick = engine.tick(confirmScreen, false)
        assertTrue(confirmClick is AutomationAction.ClickSlot && confirmClick.slotIndex == 13)
        val expectedLoss = (1_000_000.0 - 900_000.0 * 0.99) * 10.0
        assertEquals(expectedLoss, engine.sessionStopLossEscapeSpent(), 1.0)

        // Cooldown rejection rolls back (definitive rejection) -> sessionStopLossEscapeSpent must refund back to 0.0!
        engine.onChatMessage("[Bazaar] Placing orders is on cooldown for up to 1 minute!")
        assertEquals(0.0, engine.sessionStopLossEscapeSpent(), 1e-6)

        // (f) Finding #3 & late-restore: missing-on-Manage-Orders rollback saves for late restore;
        //     late Sell Offer Setup! recharges escape reservation; cancelling unsold SELL refunds it;
        //     relisting under 5M cap works without double-charging; SellClaimed locks in realized loss!
        engine.stop("reset2")
        engine.orderJournal.recordStopLossHeld("Null Ovoid", 900_000.0, "Underwater", nowMs - 65L * 60_000L)
        engine.startSellOffer("Null Ovoid", customUnitPrice = 900_000.0)
        nowMs += 100L
        assertTrue(engine.tick(confirmScreen, false) is AutomationAction.ClickSlot)
        assertEquals(expectedLoss, engine.sessionStopLossEscapeSpent(), 1.0)
        // Confirm times out (>3s) -> closes screen -> checks Manage Orders where order is missing for >3s -> rollback(saveForLateRestore=true)!
        nowMs += 3_500L
        assertEquals(AutomationAction.CloseScreen, engine.tick(confirmScreen, false))
        nowMs += 100L
        engine.tick(ordersBase.copy(containerId = 58, activeOrders = emptyList()), false)
        nowMs += 3_500L
        engine.tick(ordersBase.copy(containerId = 59, activeOrders = emptyList()), false)
        assertEquals(0.0, engine.sessionStopLossEscapeSpent(), 1e-6, "Missing-order rollback must release escape reservation")

        // Late Sell Offer Setup! arrives -> restores order AND recharges escape reservation!
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 10x Null Ovoid for 9,000,000 coins")
        assertEquals(expectedLoss, engine.sessionStopLossEscapeSpent(), 1.0, "Late setup restore must recharge escape reservation")

        // Manual/auto cancel of that unsold escaped SELL releases its reservation so relist doesn't double-charge!
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 10x Null Ovoid from cancelling Sell Offer!")
        assertEquals(0.0, engine.sessionStopLossEscapeSpent(), 1e-6, "Cancelling unsold escaped SELL must release its reservation")

        // Relist and fill -> SellClaimed converts reservation into realized escape loss!
        engine.startSellOffer("Null Ovoid", customUnitPrice = 900_000.0)
        nowMs += 100L
        assertTrue(engine.tick(confirmScreen, false) is AutomationAction.ClickSlot)
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 10x Null Ovoid for 9,000,000 coins")
        engine.onChatMessage("[Bazaar] Claimed 8,910,000 coins from selling 10x Null Ovoid at 900,000 each!")
        assertEquals(expectedLoss, engine.sessionStopLossEscapeSpent(), 1.0, "Realized escape loss stays accounted after SellClaimed")

        // (g) Finding #4: extra inventory qty or 1% price buffer exceeding -15% floor blocks escape cancel so items aren't stranded!
        var extraInv = 20
        val strandGuardEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            outbidRelistCooldownSecProvider = { 45L },
            maxRelistLossPercentProvider = { 5.0 },
            timedStopLossEscapeMinutesProvider = { 60 },
            maxSessionStopLossCoinsProvider = { 2_000_000.0 }, // 10 units = 1.09M (fits), but 10+20=30 units = 3.27M (> 2M cap!)
            taxRateProvider = { 0.01 },
            itemCostBasisProvider = { 1_000_000.0 },
            inventoryItemCountProvider = { extraInv },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 900_000.0 else 850_000.0 },
            marketQuoteProvider = {
                BazaarQuote(
                    itemId = "NULL_OVOID",
                    displayName = "Null Ovoid",
                    buyOrderPrice = 850_000.0,
                    sellOfferPrice = 900_000.0,
                    buyVolumePerHour = 100.0,
                    sellVolumePerHour = 100.0,
                    buyOrderCount = 10,
                    sellOrderCount = 10,
                    sellOfferLevels = listOf(OrderBookLevel(900_000.0, 50L, 4), OrderBookLevel(1_050_000.0, 20L, 2)),
                )
            },
        )
        strandGuardEngine.orderTracker.recordOrderPlaced("SELL", "Null Ovoid", 1_050_000.0, 10, nowMs - 65L * 60_000L)
        strandGuardEngine.orderJournal.recordStopLossHeld("Null Ovoid", 900_000.0, "Underwater", nowMs - 65L * 60_000L)
        strandGuardEngine.startAutoFlipPortfolio { emptyList() }
        strandGuardEngine.tick(null, false)
        nowMs += 100L
        assertEquals(
            AutomationAction.None,
            strandGuardEngine.tick(ordersBase.copy(containerId = 60, activeOrders = listOf(restingSell)), false),
            "Must NOT cancel escape SELL when order + extra inventory exceeds session cap",
        )
    }

    @Test
    fun `5 HistoricalPriceBaselineCache handles Coflnet inverted polarity, Z-less timestamps, disk cache, and FlipScorer OVERHEATED_SPIKE rejection`() {
        var nowMs = 1_767_000_000_000L
        // Sample JSON matching live Coflnet /api/bazaar/{tag}/history/week format:
        // `buy` > `sell` (inverted polarity) and Z-less LocalDateTime timestamps!
        val sampleJson = """
            [
              {"buy": 10500000.0, "sell": 10000000.0, "timestamp": "2026-12-26T10:00:00"},
              {"buy": 10600000.0, "sell": 10100000.0, "timestamp": "2026-12-27T10:00:00Z"},
              {"buy": 10400000.0, "sell": 9900000.0,  "timestamp": "2026-12-28T10:00:00"},
              {"buy": 10700000.0, "sell": 10200000.0, "timestamp": "2026-12-29T10:00:00"}
            ]
        """.trimIndent()

        val parsed = HistoricalPriceBaselineCache.parseHistoryResponse("RECOMBOBULATOR_3000", sampleJson, nowMs)
        assertNotNull(parsed)
        // Sorted buyOrder (min of buy,sell): [9.9M, 10.0M, 10.1M, 10.2M] -> median = 10.05M
        assertEquals(10_050_000.0, parsed!!.medianBuy7d, 1.0)
        // Sorted sellOffer (max of buy,sell): [10.4M, 10.5M, 10.6M, 10.7M] -> median = 10.55M
        assertEquals(10_550_000.0, parsed.medianSell7d, 1.0)

        // Disk cache round-trip + async fetch + rate-limit cap
        val cacheFile = tempDir.resolve("price_baselines_cache.json")
        var fetchCalls = 0
        val latch = CountDownLatch(1)
        val cache = HistoricalPriceBaselineCache(
            clockMs = { nowMs },
            maxFetchesPerMinute = 2,
            fetcher = { _, id ->
                fetchCalls++
                if (id == "RECOMBOBULATOR_3000") sampleJson else null
            },
        )
        cache.attachAndLoad(cacheFile)
        cache.requestRefreshForTopItems(listOf("RECOMBOBULATOR_3000", "MISSING_ITEM", "THIRD_RATE_LIMITED")) {
            latch.countDown()
        }
        assertTrue(latch.await(3, TimeUnit.SECONDS))
        cache.shutdown()
        assertEquals(2, fetchCalls, "Rate limit cap of 2/min must block 3rd item")
        assertTrue(Files.exists(cacheFile), "Disk cache must be persisted")

        val reloaded = HistoricalPriceBaselineCache(clockMs = { nowMs })
        reloaded.attachAndLoad(cacheFile)
        assertEquals(10_050_000.0, reloaded.snapshotFreshBaselines()["RECOMBOBULATOR_3000"]?.medianBuy7d ?: 0.0, 1.0)
        reloaded.shutdown()

        // FlipScorer rejects overheated spike (>20% above 7d median) with OVERHEATED_SPIKE!
        val spikedQuote = BazaarQuote(
            itemId = "RECOMBOBULATOR_3000",
            displayName = "Recombobulator 3000",
            buyOrderPrice = 12_500_000.0, // +24.4% above 10.05M median!
            sellOfferPrice = 13_200_000.0,
            buyVolumePerHour = 120.0,
            sellVolumePerHour = 120.0,
            buyOrderCount = 15,
            sellOrderCount = 15,
        )
        val normalQuote = spikedQuote.copy(
            itemId = "ENCHANTED_DIAMOND_BLOCK",
            displayName = "Enchanted Diamond Block",
            buyOrderPrice = 11_000_000.0, // +9.5% above 10.05M -> allowed!
            sellOfferPrice = 11_700_000.0,
        )
        val baselines = mapOf(
            "RECOMBOBULATOR_3000" to parsed,
            "ENCHANTED_DIAMOND_BLOCK" to parsed.copy(itemId = "ENCHANTED_DIAMOND_BLOCK"),
        )
        val snap = MarketSnapshot(
            sourceId = "hypixel-api",
            capturedAtEpochMs = nowMs,
            quotes = mapOf(spikedQuote.itemId to spikedQuote, normalQuote.itemId to normalQuote),
        )
        val cfg = ModConfig(
            requireVerifiedBazaarCatalog = false,
            excludeUnstackables = false,
            spikeRejectionEnabled = true,
            maxSpikeAbove7dMedianPercent = 20.0,
        )
        val analysis = FlipScorer.analyzeFlips(snap, cfg, historicalBaselines = baselines)
        assertEquals(listOf("ENCHANTED_DIAMOND_BLOCK"), analysis.passingCandidates.map { it.itemId })
        assertEquals(1, analysis.primaryRemovalCounts[FilterRejectionReason.OVERHEATED_SPIKE])

        // Disabling spikeRejectionEnabled allows the spiked item back through.
        val analysisOff = FlipScorer.analyzeFlips(snap, cfg.copy(spikeRejectionEnabled = false), historicalBaselines = baselines)
        assertEquals(2, analysisOff.passingCandidates.size)
    }

    @Test
    fun `6 Poll-delta recentFlowRatio nudges FlipScorer smoothly and config v11 to v12 migrates with backup`() {
        val tracker = MarketPulseTracker()
        val baseQuote = BazaarQuote(
            itemId = "ENCHANTED_GOLD_BLOCK",
            displayName = "Enchanted Gold Block",
            buyOrderPrice = 200_000.0,
            sellOfferPrice = 220_000.0,
            buyVolumePerHour = 100.0,
            sellVolumePerHour = 100.0,
            buyMovingWeek = 16_800.0, // 100/hr * 168h
            sellMovingWeek = 16_800.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
        )
        // Record 4 snapshots over 3 minutes where movingWeek jumps by +24/side (~580/hr vs 100/hr avg -> surge!)
        var t = 1_000_000L
        for (step in 0..3) {
            val delta = step * 8.0
            val q = baseQuote.copy(
                buyMovingWeek = 16_800.0 + delta,
                sellMovingWeek = 16_800.0 + delta,
            )
            tracker.recordSnapshot(
                MarketSnapshot(
                    sourceId = "hypixel-api",
                    capturedAtEpochMs = t,
                    quotes = mapOf(q.itemId to q),
                ),
            )
            t += 60_000L
        }
        val surgePulse = tracker.pulseFor("ENCHANTED_GOLD_BLOCK")
        assertNotNull(surgePulse)
        assertNotNull(surgePulse!!.recentFlowRatio, "Expected recentFlowRatio after >= 3 samples & >= 2 min")
        assertTrue(surgePulse.recentFlowRatio!! > 1.30, "Expected surge ratio > 1.30, got ${surgePulse.recentFlowRatio}")

        val cfg = ModConfig(requireVerifiedBazaarCatalog = false)
        val noFlowCand = FlipScorer.evaluateQuote(baseQuote, cfg)!!
        val surgeCand = FlipScorer.evaluateQuote(baseQuote, cfg, marketPulses = mapOf("ENCHANTED_GOLD_BLOCK" to surgePulse))!!
        assertTrue(surgeCand.score > noFlowCand.score, "Surge recentFlowRatio must boost score")
        assertTrue(surgeCand.scoreFormulaSummary.contains("flow="))

        // Schema v11 -> v12 migration creates .v11.bak, preserves purseFloorReserveCoins, and sets Phase 2 defaults.
        val v11Path = tempDir.resolve("config.json")
        Files.writeString(
            v11Path,
            """
            {
              "schemaVersion": 11,
              "orders": {
                "maxActiveOrders": 10,
                "purseFloorReserveCoins": 5000000.0
              }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val store = ConfigStore(v11Path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertTrue(Files.exists(tempDir.resolve("config.json.v11.bak")), "Expected .v11.bak backup file")
        assertEquals(5_000_000.0, loaded.orders.purseFloorReserveCoins, 1e-6)
        assertFalse(loaded.orders.dynamicSlotScalingEnabled)
        assertFalse(loaded.orders.earlyPartialBuyHarvestEnabled)
        assertEquals(2_000_000.0, loaded.orders.partialHarvestMinCoins, 1e-6)
        assertEquals(0, loaded.orders.timedStopLossEscapeMinutes)
        assertEquals(5_000_000.0, loaded.orders.maxSessionStopLossCoins, 1e-6)
        assertTrue(loaded.filters.spikeRejectionEnabled)
        assertEquals(20.0, loaded.filters.maxSpikeAbove7dMedianPercent, 1e-6)
        store.close()
    }

    @Test
    fun `7 Review regressions raw Coflnet tags, stale-while-revalidate baselines, cold-start hold, and hybrid movingWeek merge`() {
        var nowMs = 1_767_000_000_000L

        // (a) Finding #1: Hypixel API preserves raw productId (`ESSENCE_WITHER`, `MELON_BLOCK`) on canonical quotes
        val hypixelJson = """
            {
              "success": true,
              "lastUpdated": $nowMs,
              "products": {
                "ESSENCE_WITHER": {
                  "quick_status": { "buyPrice": 3200.0, "sellPrice": 3000.0, "buyMovingWeek": 168000.0, "sellMovingWeek": 168000.0, "buyOrders": 20, "sellOrders": 20 },
                  "buy_summary": [{"amount": 100, "pricePerUnit": 3200.0, "orders": 2}],
                  "sell_summary": [{"amount": 100, "pricePerUnit": 3000.0, "orders": 2}]
                },
                "MELON_BLOCK": {
                  "quick_status": { "buyPrice": 60.0, "sellPrice": 50.0, "buyMovingWeek": 168000.0, "sellMovingWeek": 168000.0, "buyOrders": 20, "sellOrders": 20 },
                  "buy_summary": [{"amount": 100, "pricePerUnit": 60.0, "orders": 2}],
                  "sell_summary": [{"amount": 100, "pricePerUnit": 50.0, "orders": 2}]
                }
              }
            }
        """.trimIndent()
        val parsedSnap = HypixelBazaarApiSource.parseBazaarResponse(hypixelJson, nowMs)
        val essenceQuote = parsedSnap.quotes.values.first { it.rawProductId == "ESSENCE_WITHER" }
        val melonQuote = parsedSnap.quotes.values.first { it.rawProductId == "MELON_BLOCK" }
        assertEquals("ESSENCE_WITHER", essenceQuote.rawProductId)
        assertEquals("MELON_BLOCK", melonQuote.rawProductId)

        // Baseline cache fetches using raw Coflnet tag (`MELON_BLOCK`) and stores under canonical ID!
        val requestedTags = ArrayList<String>()
        val sampleMelonHistory = """
            [
              {"buy": 52.0, "sell": 46.0, "timestamp": "2026-12-26T10:00:00"},
              {"buy": 53.0, "sell": 46.2, "timestamp": "2026-12-27T10:00:00"},
              {"buy": 51.0, "sell": 45.8, "timestamp": "2026-12-28T10:00:00"},
              {"buy": 52.5, "sell": 46.5, "timestamp": "2026-12-29T10:00:00"}
            ]
        """.trimIndent()
        val fetchLatch = CountDownLatch(1)
        val cache = HistoricalPriceBaselineCache(
            clockMs = { nowMs },
            cacheTtlMs = 4L * 3_600_000L,
            maxStaleAgeMs = 24L * 3_600_000L,
            fetcher = { _, tag ->
                requestedTags.add(tag)
                if (tag == "MELON_BLOCK") sampleMelonHistory else null
            },
        )
        assertFalse(cache.hasBaselineOrExhausted(melonQuote.itemId), "Cold start must hold before baseline fetch completes")
        cache.requestRefreshTargets(
            listOf(BaselineFetchTarget(canonicalId = melonQuote.itemId, coflnetTag = melonQuote.rawProductId!!)),
        ) {
            fetchLatch.countDown()
        }
        assertTrue(fetchLatch.await(3, TimeUnit.SECONDS))
        assertEquals(listOf("MELON_BLOCK"), requestedTags, "Must query Coflnet with raw tag MELON_BLOCK, not renamed canonical ID")
        assertTrue(cache.hasBaselineOrExhausted(melonQuote.itemId))
        assertEquals(46.1, cache.snapshotActiveBaselines()[melonQuote.itemId]!!.medianBuy7d, 0.2)

        // (b) Finding #2: After 5h (>4h TTL), snapshotActiveBaselines STILL keeps stale baseline active even if refetch fails!
        nowMs += 5L * 3_600_000L
        assertTrue(cache.snapshotFreshBaselines(nowMs).isEmpty(), "4h fresh view should be expired")
        assertEquals(46.1, cache.snapshotActiveBaselines(nowMs)[melonQuote.itemId]!!.medianBuy7d, 0.2, "Active view must retain stale baseline while refreshing")
        cache.shutdown()

        // (c) Finding #7: HybridMarketSource merge preserves buyMovingWeek/sellMovingWeek & rawProductId when GUI quote wins,
        //     and CoflnetBazaarSource populates movingWeek + rawProductId!
        val freshApiEssence = essenceQuote.copy(capturedAtEpochMs = nowMs)
        val guiOverlayQuote = freshApiEssence.copy(
            buyOrderPrice = 3_010.0,
            capturedAtEpochMs = nowMs + 1_000L,
            buyMovingWeek = null,
            sellMovingWeek = null,
            rawProductId = null,
        )
        val apiSource = object : MarketSource {
            override val sourceId = "api"
            override fun latestSnapshot() = MarketSnapshot("api", nowMs, mapOf(freshApiEssence.itemId to freshApiEssence), nowMs)
            override fun requestRefresh() {}
        }
        val guiSource = object : MarketSource {
            override val sourceId = "gui"
            override fun latestSnapshot() = MarketSnapshot("gui", nowMs + 1_000L, mapOf(freshApiEssence.itemId to guiOverlayQuote))
            override fun requestRefresh() {}
        }
        val merged = HybridMarketSource(apiSource, guiSource, { MarketSourceMode.HYBRID }).latestSnapshot()!!
        val mergedQuote = merged.quotes[essenceQuote.itemId]!!
        assertEquals(3_010.0, mergedQuote.buyOrderPrice, 0.01)
        assertEquals(168_000.0, mergedQuote.buyMovingWeek)
        assertEquals(168_000.0, mergedQuote.sellMovingWeek)
        assertEquals("ESSENCE_WITHER", mergedQuote.rawProductId)

        val coflSnapJson = """
            {
              "productId": "ESSENCE_WITHER",
              "buyPrice": 3000.0,
              "sellPrice": 3200.0,
              "buyMovingWeek": 168000.0,
              "sellMovingWeek": 168000.0,
              "buyOrdersCount": 20,
              "sellOrdersCount": 20
            }
        """.trimIndent()
        val (coflQuote, _) = CoflnetBazaarSource.parseSnapshot(coflSnapJson, nowMs)
        assertEquals(168_000.0, coflQuote.buyMovingWeek)
        assertEquals(168_000.0, coflQuote.sellMovingWeek)
        assertEquals("ESSENCE_WITHER", coflQuote.rawProductId)

        // (d) Re-review blocking bug #1: a throwing onUpdated callback on item A must NOT abort items B & C
        //     or leave them stuck inFlight forever!
        val threeLatch = CountDownLatch(3)
        val resilientCache = HistoricalPriceBaselineCache(
            clockMs = { nowMs },
            fetcher = { _, _ -> sampleMelonHistory },
        )
        resilientCache.requestRefreshTargets(
            listOf(
                BaselineFetchTarget("ITEM_A", "ITEM_A"),
                BaselineFetchTarget("ITEM_B", "ITEM_B"),
                BaselineFetchTarget("ITEM_C", "ITEM_C"),
            ),
        ) {
            threeLatch.countDown()
            if (threeLatch.count == 2L) {
                throw IllegalStateException("Simulated callback failure on ITEM_A")
            }
        }
        assertTrue(threeLatch.await(3, TimeUnit.SECONDS), "Items B and C must still complete after ITEM_A callback throws")
        assertTrue(resilientCache.hasBaselineOrExhausted("ITEM_A"))
        assertTrue(resilientCache.hasBaselineOrExhausted("ITEM_B"))
        assertTrue(resilientCache.hasBaselineOrExhausted("ITEM_C"))
        resilientCache.shutdown()

        // (e) Re-review bug #2: two concurrent escape SELL offers for the same item reserve independently;
        //     cancelling one drops total from 2.18M -> 1.09M (NOT 0.0)!
        val confirmSellBase = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
        var tNow = 10_000L
        val multiSellEngine = BazaarAutomationEngine(
            clockMs = { tNow },
            actionDelayMsProvider = { 50L },
            maxRelistLossPercentProvider = { 5.0 },
            timedStopLossEscapeMinutesProvider = { 60 },
            maxSessionStopLossCoinsProvider = { 5_000_000.0 },
            taxRateProvider = { 0.01 },
            itemCostBasisProvider = { 1_000_000.0 },
        )
        multiSellEngine.orderJournal.recordStopLossHeld("Null Ovoid", 900_000.0, "Underwater", tNow - 65L * 60_000L)
        val confirm10 = confirmSellBase.copy(confirmUnitPrice = 900_000.0, confirmQuantity = 10, hasCooldownWarning = false)
        // Place escape SELL #1 (1.09M loss)
        multiSellEngine.startSellOffer("Null Ovoid", customUnitPrice = 900_000.0)
        tNow += 100L
        assertTrue(multiSellEngine.tick(confirm10, false) is AutomationAction.ClickSlot)
        multiSellEngine.onChatMessage("[Bazaar] Sell Offer Setup! 10x Null Ovoid for 9,000,000 coins")
        // Place escape SELL #2 (1.09M loss -> 2.18M total reserved)
        multiSellEngine.startSellOffer("Null Ovoid", customUnitPrice = 900_000.0)
        tNow += 100L
        assertTrue(multiSellEngine.tick(confirm10, false) is AutomationAction.ClickSlot)
        multiSellEngine.onChatMessage("[Bazaar] Sell Offer Setup! 10x Null Ovoid for 9,000,000 coins")
        val singleLoss = (1_000_000.0 - 900_000.0 * 0.99) * 10.0
        assertEquals(singleLoss * 2.0, multiSellEngine.sessionStopLossEscapeSpent(), 1.0)
        // Cancel ONE of the two SELL offers -> must release ONLY 1.09M, keeping 1.09M reserved for the other!
        multiSellEngine.onChatMessage("[Bazaar] Cancelled! Refunded 10x Null Ovoid from cancelling Sell Offer!")
        assertEquals(singleLoss, multiSellEngine.sessionStopLossEscapeSpent(), 1.0)
    }
}
