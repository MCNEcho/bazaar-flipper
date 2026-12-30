package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.MarketSource
import com.bazaarflipper.profit.RealizedProfitLedger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class PrAFindingsRegressionTest {
    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") {
            return Paths.get(resource.toURI())
        }
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen =
        BazaarScreenClassifier.classify(
            ScreenCaptureCodec.fromJson(
                Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8),
            ),
        )

    private fun candidate(
        itemId: String,
        displayName: String,
        buyPrice: Double,
        sellPrice: Double,
        qty: Int,
    ): FlipCandidate {
        val tax = sellPrice * 0.0125
        val net = sellPrice - tax - buyPrice
        return FlipCandidate(
            itemId = itemId,
            displayName = displayName,
            buyOrderPrice = buyPrice,
            sellOfferPrice = sellPrice,
            entryBuyPrice = buyPrice,
            exitSellPrice = sellPrice,
            grossSpread = sellPrice - buyPrice,
            taxRate = 0.0125,
            taxPerUnit = tax,
            netProfitPerUnit = net,
            netMarginPercent = if (buyPrice > 0.0) (net / buyPrice) * 100.0 else 0.0,
            effectiveHourlyVolume = 1_000.0,
            volumeUnknown = false,
            buyOrderCount = 10,
            sellOrderCount = 10,
            recommendedQuantity = qty,
            capitalRequired = buyPrice * qty,
            capitalVelocity = 1.0,
            estimatedTotalProfit = net * qty,
            estimatedProfitPerHour = 500_000.0,
            score = 500_000.0,
        )
    }

    @Test
    fun `finding 1a slow server after BUY confirm waits instead of self-aborting or double-counting`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0)

        var nowMs = 1_000L
        var recordedVolumeCalls = 0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 110L },
            livePurseProvider = { 50_000_000.0 },
            onTradeVolumeRecorded = { recordedVolumeCalls++ },
        )

        assertEquals(null, engine.startBuyOrder("Wheat", 10, customUnitPrice = 1_000.0))
        val click = engine.tick(confirmBuy, false) as AutomationAction.ClickSlot
        assertEquals(13, click.slotIndex)
        assertEquals(1, engine.activeOrdersCount)
        assertEquals(1, recordedVolumeCalls)

        // Server is slow: confirm screen still open after actionDelayMs (400ms > 110ms)
        nowMs += 400L
        val waitAction = engine.tick(confirmBuy, false)
        assertEquals(AutomationAction.None, waitAction, "Should wait while submitSent=true instead of rechecking/aborting")
        assertTrue(engine.isRunning(), "Engine must NOT stop on slow confirm screen")
        assertEquals(1, engine.activeOrdersCount)
        assertEquals(1, recordedVolumeCalls)

        // Screen closes -> completes cleanly
        nowMs += 200L
        assertTrue(engine.tick(null, false) is AutomationAction.Completed)
    }

    @Test
    fun `finding 1b BUY confirm rejected by cooldown warning rolls back order and retries without double-counting`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0)

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            cooldownBackoffMs = 3_000L,
            livePurseProvider = { 50_000_000.0 },
            onTradeVolumeRecorded = { ledger.recordTradeVolume(it, nowMs) },
            onTradeVolumeReverted = { ledger.revertTradeVolume(it, nowMs) },
        )

        assertEquals(null, engine.startBuyOrder("Wheat", 10, customUnitPrice = 1_000.0))
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(1, engine.activeOrdersCount)
        assertEquals(10_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)

        // Server rejected confirm with a cooldown warning on the confirm screen
        nowMs += 300L
        assertEquals(AutomationAction.None, engine.tick(confirmBuy.copy(hasCooldownWarning = true), false))
        assertTrue(engine.isRunning())
        assertEquals(0, engine.activeOrdersCount, "Rejected confirm must roll back activeOrdersCount")
        assertEquals(0.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6, "Rejected confirm must roll back trade volume")
        assertEquals(null, engine.orderTracker.tracked("BUY", "Wheat"), "Rejected confirm must roll back tracked order")

        // After cooldown backoff clears, retries slot 13 cleanly (does NOT self-abort as duplicate)
        nowMs += 3_200L
        val retryClick = engine.tick(confirmBuy.copy(hasCooldownWarning = false), false)
        assertTrue(retryClick is AutomationAction.ClickSlot && retryClick.slotIndex == 13, "Expected retry click 13, got $retryClick")
        assertEquals(1, engine.activeOrdersCount)
        assertEquals(10_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6, "Volume must be 1x after rollback + retry, never 2x")
    }

    @Test
    fun `finding 1c slow server and cooldown rejection after SELL confirm wait and roll back without double-counting`() {
        val confirmSell = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0)

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        var volumeCalls = 0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            cooldownBackoffMs = 3_000L,
            onTradeVolumeRecorded = {
                volumeCalls++
                ledger.recordTradeVolume(it, nowMs)
            },
            onTradeVolumeReverted = { ledger.revertTradeVolume(it, nowMs) },
        )

        assertEquals(null, engine.startSellOffer("Enchanted Wheat", customUnitPrice = 1_000.0))
        assertEquals(13, (engine.tick(confirmSell, false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(1, engine.activeOrdersCount)
        assertEquals(1, volumeCalls)
        assertEquals(1_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)

        // Slow confirm screen stays open -> must wait, NOT click again or double-count!
        nowMs += 400L
        assertEquals(AutomationAction.None, engine.tick(confirmSell, false))
        assertEquals(1, engine.activeOrdersCount)
        assertEquals(1, volumeCalls)

        // Cooldown rejection rolls back order count & volume and allows clean retry after backoff
        nowMs += 200L
        assertEquals(AutomationAction.None, engine.tick(confirmSell.copy(hasCooldownWarning = true), false))
        assertEquals(0, engine.activeOrdersCount)
        assertEquals(0.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
        assertEquals(null, engine.orderTracker.tracked("SELL", "Enchanted Wheat"))

        nowMs += 3_200L
        val retryClick = engine.tick(confirmSell.copy(hasCooldownWarning = false), false)
        assertTrue(retryClick is AutomationAction.ClickSlot && retryClick.slotIndex == 13, "Expected retry click 13, got $retryClick")
        assertEquals(1, engine.activeOrdersCount)
        assertEquals(1_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
    }

    @Test
    fun `finding 2a AUTO_FLIP confirm failure skips and suppresses item, continues loop, and stops after 5 consecutive skips`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val confirmBuySpike = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 12_000.0) // +20% above 10,000 expected

        val cands = (1..6).map { i -> candidate("item_$i", "Item $i", 10_000.0, 11_000.0, 10) }
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 100_000_000.0 },
            confirmTolerancePercentProvider = { 10.0 },
            cancelSuppressSecProvider = { 30L },
        )

        engine.startAutoFlipPortfolio { excluded -> cands.filter { it.itemId !in excluded } }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))

        // Skips #1..#4 must close screen, suppress the item, keep AUTO_FLIP running, and move on!
        for (skipIdx in 1..4) {
            nowMs += 100L
            val action = engine.tick(confirmBuySpike, false)
            assertEquals(AutomationAction.CloseScreen, action, "Skip #$skipIdx should return CloseScreen, got $action")
            assertTrue(engine.isRunning(), "AUTO_FLIP must keep running on skip #$skipIdx")
            assertTrue(engine.orderTracker.isSuppressed("BUY", "Item $skipIdx", nowMs), "Item $skipIdx must be suppressed")

            // Manage Orders picks the next unsuppressed item
            nowMs += 100L
            val nextStart = engine.tick(ordersEmpty, false)
            assertEquals(AutomationAction.CloseScreen, nextStart)
            assertTrue(engine.lastMessage.contains("Item ${skipIdx + 1}"), "Expected Item ${skipIdx + 1}, got: ${engine.lastMessage}")
        }

        // Skip #5 in a row stops the loop!
        nowMs += 100L
        val fifth = engine.tick(confirmBuySpike, false)
        assertTrue(fifth is AutomationAction.Aborted && fifth.closeScreen, "5th consecutive skip must stop loop, got $fifth")
        assertFalse(engine.isRunning())

        // Manual order still stops immediately on the very first confirm failure!
        val manual = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 100_000_000.0 },
            confirmTolerancePercentProvider = { 10.0 },
        )
        assertEquals(null, manual.startBuyOrder("Wheat", 10, customUnitPrice = 10_000.0))
        val manualAbort = manual.tick(confirmBuySpike, false)
        assertTrue(manualAbort is AutomationAction.Aborted && manualAbort.closeScreen)
        assertFalse(manual.isRunning())
    }

    @Test
    fun `finding 2b sizing headroom prevents tiny price rise on budget-sized order from failing confirm`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val confirmSlightlyHigher = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 3_005.0) // +0.16% above 3,000.1

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxOrderBudgetProvider = { 2_100_000.0 },
            livePurseProvider = { 20_000_000.0 },
        )

        // Candidate asks for 699x @ 3,000.1 (right against 2.1M budget); headroom should size slightly below 699
        // so a tiny tick to 3,005.0 still confirms cleanly!
        engine.startAutoFlipPortfolio { listOf(candidate("WHEAT", "Wheat", 3_000.1, 3_500.0, 699)) }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))

        nowMs += 100L
        val confirmClick = engine.tick(confirmSlightlyHigher, false)
        assertTrue(confirmClick is AutomationAction.ClickSlot && confirmClick.slotIndex == 13, "Expected confirm click 13 with headroom, got $confirmClick")
    }

    @Test
    fun `finding 3 HYBRID GUI browsing of one item must not mask a dead API for other quotes`() {
        val now = 1_735_200_000_000L
        val deadApiSnap = MarketSnapshot(
            sourceId = "hypixel_bazaar_api",
            capturedAtEpochMs = now - 3_600_000L, // 60 minutes old!
            apiLastUpdatedEpochMs = now - 3_600_000L,
            quotes = mapOf(
                "WHEAT" to BazaarQuote("WHEAT", "Wheat", 10.0, 15.0, 500.0, 500.0, 10, 10, capturedAtEpochMs = now - 3_600_000L),
                "CARROT_ITEM" to BazaarQuote("CARROT_ITEM", "Carrot", 20.0, 30.0, 500.0, 500.0, 10, 10, capturedAtEpochMs = now - 3_600_000L),
            ),
        )
        // Bot just viewed Enchanted Potato in-game 5 seconds ago
        val freshGuiSnap = MarketSnapshot(
            sourceId = "gui_bazaar",
            capturedAtEpochMs = now - 5_000L,
            quotes = mapOf(
                "ENCHANTED_POTATO" to BazaarQuote("ENCHANTED_POTATO", "Enchanted Potato", 500.0, 600.0, null, null, 1, 1, capturedAtEpochMs = now - 5_000L),
            ),
        )

        val apiSource = object : MarketSource {
            override val sourceId = "hypixel_bazaar_api"
            override fun latestSnapshot() = deadApiSnap
            override fun requestRefresh() = Unit
        }
        val guiSource = object : MarketSource {
            override val sourceId = "gui_bazaar"
            override fun latestSnapshot() = freshGuiSnap
            override fun requestRefresh() = Unit
        }
        val hybrid = HybridMarketSource(apiSource, guiSource, modeProvider = { MarketSourceMode.HYBRID })

        // Merged snapshot has apiLastUpdatedEpochMs 60m old, and Wheat quote is 60m old -> MUST be detected as stale!
        val merged = hybrid.latestSnapshot()!!
        val wheat = merged.quotes.getValue("WHEAT")
        assertTrue(
            (now - wheat.capturedAtEpochMs) >= 120_000L && (now - merged.apiLastUpdatedEpochMs) >= 120_000L,
        )
        assertTrue(merged.isStale(now, 120), "HYBRID snapshot with 60m dead API must report stale even after GUI browse")
        assertTrue(hybrid.isMarketDataStale(now, 120))
        assertEquals(null, hybrid.latestFreshQuote("Wheat", now, 120), "60m-old Wheat quote must be rejected as stale")
        assertTrue(hybrid.latestFreshQuote("Enchanted Potato", now, 120) != null, "5s-old GUI Enchanted Potato quote is individually fresh")
    }

    @Test
    fun `finding 4 relist and auto-flip buy reject unprofitable live confirm price even within +-10 percent tolerance`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        // Expected buy = 1,000.1, sell = 1,030.0. Confirm shows 1,090.0 (+9.0%, inside ±10%, but > 1,030 sell!)
        val confirmLoss = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_090.0)

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            confirmTolerancePercentProvider = { 10.0 },
            taxRateProvider = { 0.0125 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 1_030.0 else 1_000.0 },
        )

        engine.startAutoFlipPortfolio { listOf(candidate("WHEAT", "Wheat", 1_000.1, 1_030.0, 100)) }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))

        // MUST NOT click Confirm (slot 13) at 1,090 when sell price is 1,030!
        nowMs += 100L
        val action = engine.tick(confirmLoss, false)
        assertEquals(AutomationAction.CloseScreen, action, "Unprofitable buy at 1,090 vs 1,030 sell must skip with CloseScreen, got $action")
        assertTrue(engine.isRunning())
        assertTrue(engine.orderTracker.isSuppressed("BUY", "Wheat", nowMs))

        // Outbid relist path also rejects unprofitable live confirm at 1,090 vs 1,030 sell!
        val orderOptions = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = 13,
        )
        val outbidBuy = ActiveOrderEntry(19, "BUY", "Wheat", 100, 0, 990.0, false, "BUY Wheat", emptyList())
        var t2 = 1_000L
        val relistEngine = BazaarAutomationEngine(
            clockMs = { t2 },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            outbidRelistCooldownSecProvider = { 20L },
            confirmTolerancePercentProvider = { 10.0 },
            taxRateProvider = { 0.0125 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 1_030.0 else 1_000.0 },
        )
        relistEngine.orderTracker.recordOrderPlaced("BUY", "Wheat", 990.0, 100, t2)
        t2 += 25_000L
        relistEngine.startAutoFlipPortfolio { listOf(candidate("WHEAT", "Wheat", 1_000.1, 1_030.0, 100)) }
        relistEngine.tick(null, false)
        t2 += 100L
        assertEquals(19, (relistEngine.tick(ordersEmpty.copy(activeOrders = listOf(outbidBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        t2 += 100L
        assertEquals(13, (relistEngine.tick(orderOptions, false) as AutomationAction.ClickSlot).slotIndex)
        t2 += 1_200L
        assertEquals(AutomationAction.CloseScreen, relistEngine.tick(ordersEmpty, false))
        assertTrue(relistEngine.lastMessage.contains("Relisting outbid BUY"))
        t2 += 100L
        val relistConfirmAction = relistEngine.tick(confirmLoss, false)
        assertEquals(AutomationAction.CloseScreen, relistConfirmAction, "Unprofitable relist at 1,090 must skip, got $relistConfirmAction")
        assertTrue(relistEngine.isRunning())
    }

    @Test
    fun `finding 5 cumulative partial fills, transient empty frame, and slot shifts do not over-count profit stats`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")

        // 5a: Partial fills of 400 -> 450 -> 1,000 on one 1,000-unit order must sum to 1,000 (NOT 1,850!)
        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        ledger.recordBuyFill("Enchanted Wheat", 2_000, 400.0, nowMs)
        var totalRecorded = 0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            outbidRelistCooldownSecProvider = { 20L },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 490.0 else null }, // triggers partial claim before outbid
            onOrderFilledOrFlipped = { side, name, qty, price ->
                if (side == "SELL") {
                    totalRecorded += qty
                    ledger.recordSellFill(name, qty, price, 0.0125, nowMs)
                }
            },
        )
        engine.orderTracker.recordOrderPlaced("SELL", "Enchanted Wheat", 500.0, 1_000, nowMs)
        nowMs += 25_000L
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)

        val partial400 = ActiveOrderEntry(20, "SELL", "Enchanted Wheat", 1_000, 400, 500.0, false, "SELL Enchanted Wheat", listOf("Filled: 400/1,000"), hasClaimable = true, isPartiallyFilled = true)
        nowMs += 1_200L
        assertEquals(20, (engine.tick(ordersBase.copy(activeOrders = listOf(partial400)), false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(400, totalRecorded)

        // Wait past partial-claim 2s timeout, order fills 50 more (cumulative 450/1,000)
        nowMs += 2_500L
        val partial450 = partial400.copy(filledAmount = 450, lore = listOf("Filled: 450/1,000"))
        assertEquals(20, (engine.tick(ordersBase.copy(activeOrders = listOf(partial450)), false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(450, totalRecorded, "Cumulative 400 -> 450 must add +50, not +450")

        // Finally fills completely (cumulative 1,000/1,000)
        nowMs += 2_500L
        val full1000 = partial400.copy(filledAmount = 1_000, isFilled = true, isPartiallyFilled = false, lore = listOf("Filled: 1,000/1,000 100%!"))
        assertEquals(20, (engine.tick(ordersBase.copy(activeOrders = listOf(full1000)), false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(1_000, totalRecorded, "Total across 400 -> 450 -> 1,000 must equal 1,000, not 1,850")

        // 5b: Single transient empty menu frame followed by same order reappearing must NOT double-count!
        nowMs += 1_200L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        nowMs += 3_500L
        engine.tick(ordersBase.copy(activeOrders = listOf(full1000)), false)
        assertEquals(1_000, totalRecorded, "Transient empty menu frame must NOT cause re-count")

        // 5c: Same order shifting from slot 20 to slot 19 must NOT double-count!
        nowMs += 1_200L
        engine.tick(ordersBase.copy(activeOrders = listOf(full1000.copy(slotIndex = 19))), false)
        assertEquals(1_000, totalRecorded, "Order shifting slot 20 -> 19 must NOT cause re-count")
    }
}
