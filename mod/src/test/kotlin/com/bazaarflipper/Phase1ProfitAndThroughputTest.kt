package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ObservedFillTiming
import com.bazaarflipper.client.OutbidStatus
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.MarketPulse
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.OrderBookLevel
import com.bazaarflipper.market.PriceTrend
import com.bazaarflipper.profit.RealizedProfitLedger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class Phase1ProfitAndThroughputTest {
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

    @Test
    fun `1 automatic purse-tier adaptation favors fast ROI on small capital and high-ticket staples on large capital without violating caps`() {
        val fastSmall = BazaarQuote(
            itemId = "ENCHANTED_DIAMOND",
            displayName = "Enchanted Diamond",
            buyOrderPrice = 1_200.0,
            sellOfferPrice = 1_280.0,
            buyVolumePerHour = 20_000.0,
            sellVolumePerHour = 20_000.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
        )
        val slowSmall = fastSmall.copy(buyVolumePerHour = 3_000.0, sellVolumePerHour = 3_000.0)
        val highTicket = BazaarQuote(
            itemId = "RECOMBOBULATOR_3000",
            displayName = "Recombobulator 3000",
            buyOrderPrice = 8_000_000.0,
            sellOfferPrice = 8_300_000.0,
            buyVolumePerHour = 200.0,
            sellVolumePerHour = 200.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
        )
        val cfg = ModConfig(
            minMarginCoins = 10.0,
            minMarginPercent = 0.5,
            minHourlyVolume = 10.0,
            minEstimatedProfitPerHour = 10_000.0,
            maxOrderBudgetCoins = 100_000_000.0,
            budgetFractionOfPurse = 0.25,
            maxSingleItemPursePercent = 25.0,
        )

        // Small capital (<50M) boosts fast high-ROI item (<=12m) and trims slow item (>20m) vs neutral 100M capital
        val cappedCfg = cfg.copy(maxOrderBudgetCoins = 100_000.0, minEstimatedTotalProfitCoins = 1_000.0)
        val smallFastScore = FlipScorer.evaluateQuote(fastSmall, cappedCfg, livePurse = 20_000_000.0)!!.score
        val midFastScore = FlipScorer.evaluateQuote(fastSmall, cappedCfg, livePurse = 100_000_000.0)!!.score
        assertTrue(smallFastScore > midFastScore, "Expected <50M purse tier to boost fast high-ROI flip ($smallFastScore vs $midFastScore)")
        val smallSlowScore = FlipScorer.evaluateQuote(slowSmall, cappedCfg, livePurse = 20_000_000.0)!!.score
        val midSlowScore = FlipScorer.evaluateQuote(slowSmall, cappedCfg, livePurse = 100_000_000.0)!!.score
        assertTrue(smallSlowScore < midSlowScore, "Expected <50M purse tier to trim slow >20m flip ($smallSlowScore vs $midSlowScore)")

        // Large capital (>=250M) boosts high-ticket staple over neutral 100M capital (same budget cap)
        val bigCapCfg = cfg.copy(maxOrderBudgetCoins = 16_000_000.0)
        val bigTicketLarge = FlipScorer.evaluateQuote(highTicket, bigCapCfg, livePurse = 300_000_000.0)!!.score
        val bigTicketMid = FlipScorer.evaluateQuote(highTicket, bigCapCfg, livePurse = 100_000_000.0)!!.score
        assertTrue(bigTicketLarge > bigTicketMid, "Expected >=250M purse tier to boost high-ticket flip ($bigTicketLarge vs $bigTicketMid)")

        // Explicit maxPricePerItem cap is NEVER violated even on 500M purse
        assertNull(
            FlipScorer.evaluateQuote(highTicket, cfg.copy(maxPricePerItem = 5_000_000.0), livePurse = 500_000_000.0),
        )
    }

    @Test
    fun `2 realized profit feedback boosts winners, penalizes losers, decays over 6h, and live fill calibration adjusts Est per hr`() {
        var nowMs = 1_000_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })

        // Winner: Recombobulator 3000 earns +300k net twice
        ledger.recordBuyFill("Recombobulator 3000", 2, 8_000_000.0, nowMs)
        ledger.recordSellFill("Recombobulator 3000", 2, 8_300_000.0, 0.01, nowMs + 10_000L)
        // Loser: Enchanted Gold loses -150k net
        ledger.recordBuyFill("Enchanted Gold", 100, 10_000.0, nowMs)
        ledger.recordSellFill("Enchanted Gold", 100, 8_500.0, 0.01, nowMs + 10_000L)

        val mults = ledger.itemProfitScoreMultipliers(nowMs + 20_000L)
        val winnerMult = mults.getValue("RECOMBOBULATOR_3000")
        val loserMult = mults.getValue("ENCHANTED_GOLD")
        assertTrue(winnerMult > 1.05, "Winner should be boosted >1.05, got $winnerMult")
        assertTrue(loserMult < 0.70, "Loser should be penalized <0.70, got $loserMult")

        // After full 6h feedback window, multipliers decay away completely
        assertTrue(ledger.itemProfitScoreMultipliers(nowMs + RealizedProfitLedger.FEEDBACK_WINDOW_MS + 60_000L).isEmpty())

        // Live fill-time calibration + Quick-Rebuy boost in BazaarOrderTracker
        val tracker = BazaarOrderTracker(clockMs = { nowMs })
        tracker.recordOrderPlaced("BUY", "Recombobulator 3000", 8_000_000.0, 1, nowMs)
        nowMs += 45_000L // 0.75 min buy fill
        tracker.recordOrderFilled("BUY", "Recombobulator 3000", nowMs)

        tracker.recordOrderPlaced("SELL", "Recombobulator 3000", 8_300_000.0, 1, nowMs)
        nowMs += 60_000L // 1.0 min fast sell fill -> triggers Quick-Rebuy boost!
        tracker.recordOrderFilled("SELL", "Recombobulator 3000", nowMs)

        val obsFill = tracker.observedFillMinutesByItem(nowMs).getValue("RECOMBOBULATOR_3000")
        assertEquals(0.75, obsFill.buyAvgMinutes!!, 1e-6)
        assertEquals(1.0, obsFill.sellAvgMinutes!!, 1e-6)
        assertEquals(1, obsFill.buySampleCount)
        assertEquals(1, obsFill.sellSampleCount)

        // Finding #6: placing a second concurrent SELL does not erase the older SELL's timestamp
        tracker.recordOrderPlaced("SELL", "Booster Cookie", 13_000_000.0, 1, nowMs)
        nowMs += 300_000L // 5 min later
        tracker.recordOrderPlaced("SELL", "Booster Cookie", 13_000_000.0, 1, nowMs)
        assertEquals(nowMs - 300_000L, tracker.tracked("SELL", "Booster Cookie")!!.placedAtEpochMs)

        // Finding #4: tiny loss split across 2 partial claims does NOT trigger harsh 0.45x penalty
        val partialLedger = RealizedProfitLedger(clockMs = { nowMs })
        partialLedger.recordBuyFill("Wheat", 100, 100.0, nowMs)
        partialLedger.recordSellFill("Wheat", 50, 99.5, 0.0, nowMs + 1_000L) // -25 coins (-0.5%)
        partialLedger.recordSellFill("Wheat", 50, 99.5, 0.0, nowMs + 2_000L) // -25 coins (-0.5%)
        assertEquals(0.70, partialLedger.itemProfitScoreMultipliers(nowMs + 2_000L).getValue("WHEAT"), 1e-3)

        val sessWithRebuy = tracker.sessionItemScoreMultipliers(nowMs).getValue("RECOMBOBULATOR_3000")
        val sessAfterRebuyWindow = tracker.sessionItemScoreMultipliers(nowMs + BazaarOrderTracker.FAST_SELL_REBUY_WINDOW_MS + 1_000L).getValue("RECOMBOBULATOR_3000")
        assertTrue(sessWithRebuy > sessAfterRebuyWindow, "Fast SELL fill should add temporary Quick-Rebuy boost ($sessWithRebuy vs $sessAfterRebuyWindow)")

        // FlipScorer blends observed fill minutes by sample weight for Est./h & score WITHOUT hard-rejecting on SLOW_SELL_LIQUIDITY!
        val quote = BazaarQuote(
            itemId = "RECOMBOBULATOR_3000",
            displayName = "Recombobulator 3000",
            buyOrderPrice = 8_000_000.0,
            sellOfferPrice = 8_300_000.0,
            buyVolumePerHour = 120.0,
            sellVolumePerHour = 120.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
        )
        val cfg = ModConfig(minEstimatedProfitPerHour = 10_000.0)
        val base = FlipScorer.evaluateQuote(quote, cfg, livePurse = 100_000_000.0)!!
        val slowCalibrated = FlipScorer.evaluateQuote(
            quote,
            cfg,
            livePurse = 100_000_000.0,
            observedFillMinutesByItem = mapOf("RECOMBOBULATOR_3000" to ObservedFillTiming(40.0, 2, 40.0, 2)),
        )!!
        val winnerBoosted = FlipScorer.evaluateQuote(
            quote,
            cfg,
            livePurse = 100_000_000.0,
            realizedProfitMultipliers = mapOf("RECOMBOBULATOR_3000" to 1.30),
        )!!
        assertTrue(slowCalibrated.estimatedSellFillMinutes!! > base.estimatedSellFillMinutes!!)
        assertTrue(slowCalibrated.estimatedProfitPerHour!! < base.estimatedProfitPerHour!!)
        assertEquals(base.score * 1.30, winnerBoosted.score, 1e-3)
        assertTrue(winnerBoosted.scoreFormulaSummary.contains("real=1.30"))
    }

    @Test
    fun `3 BUY-side thin bait guard prevents chasing fake level-1 buy orders and penny-war churn penalizes tight high-churn items`() {
        // Thin 1-unit BUY bait at 1,120 when level-2 is 1,000 (+12% spike) on a 200/hr item
        assertTrue(
            BazaarOrderTracker.isThinBuyBait(
                topBuyPrice = 1_120.0,
                secondBuyPrice = 1_000.0,
                unitsAhead = 1L,
                buyVolumePerHour = 200.0,
            ),
        )
        // Real deep outbid (50 units ahead) is NOT thin bait
        assertFalse(
            BazaarOrderTracker.isThinBuyBait(
                topBuyPrice = 1_120.0,
                secondBuyPrice = 1_000.0,
                unitsAhead = 50L,
                buyVolumePerHour = 200.0,
            ),
        )
        // Cheap 1-coin item with normal +0.1 outbid (<2 coin gap) is NOT thin bait (Finding #8)
        assertFalse(
            BazaarOrderTracker.isThinBuyBait(
                topBuyPrice = 1.1,
                secondBuyPrice = 1.0,
                unitsAhead = 1L,
                buyVolumePerHour = 500.0,
            ),
        )

        var nowMs = 1_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })
        tracker.recordOrderPlaced("BUY", "Enchanted Diamond", 1_000.1, 64, nowMs)
        nowMs += 60_000L
        val entry = ActiveOrderEntry(19, "BUY", "Enchanted Diamond", 64, 0, 1_000.1, false, "BUY Enchanted Diamond", emptyList())

        // Thin 1-unit BUY bait above our order must NOT trigger OUTBID cancel!
        val baitOutbid = OutbidStatus("BUY", "Enchanted Diamond", 64, 1_000.1, 1_120.0, 119.9, ordersAhead = 1, itemsAhead = 1L)
        assertNull(
            tracker.shouldCancel(
                entry = entry,
                marketTopPrice = null,
                nowMs = nowMs,
                outbidRelistCooldownSec = 30L,
                outbidStatus = baitOutbid,
                sideHourlyVolume = 200.0,
                secondBuyOrderPrice = 1_000.0,
            ),
        )
        // Deep real BUY outbid DOES trigger OUTBID cancel!
        val realOutbid = OutbidStatus("BUY", "Enchanted Diamond", 64, 1_000.1, 1_020.0, 19.9, ordersAhead = 3, itemsAhead = 80L)
        assertEquals(
            CancelDecision.OUTBID,
            tracker.shouldCancel(
                entry = entry,
                marketTopPrice = null,
                nowMs = nowMs,
                outbidRelistCooldownSec = 30L,
                outbidStatus = realOutbid,
                sideHourlyVolume = 200.0,
                secondBuyOrderPrice = 1_015.0,
            ),
        )

        // FlipScorer penalizes mild thin BUY bait (8-15%) AND tight-spread high-churn penny-war items!
        val cleanQuote = BazaarQuote(
            itemId = "ENCHANTED_DIAMOND",
            displayName = "Enchanted Diamond",
            buyOrderPrice = 1_100.0,
            sellOfferPrice = 1_130.0, // ~1.4% net margin (<2%)
            buyVolumePerHour = 1_000.0,
            sellVolumePerHour = 1_000.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            secondBuyOrderPrice = 1_090.0,
            topBuyLevelUnits = 2L,
        )
        val baitedQuote = cleanQuote.copy(secondBuyOrderPrice = 1_000.0) // +10% thin buy bait (<15% rejection)
        val cfg = ModConfig(minMarginCoins = 1.0, minMarginPercent = 0.5, minHourlyVolume = 10.0, minEstimatedProfitPerHour = 1_000.0)

        val cleanScore = FlipScorer.evaluateQuote(cleanQuote, cfg)!!.score
        val baitedScore = FlipScorer.evaluateQuote(baitedQuote, cfg)!!.score
        assertEquals(cleanScore * 0.65, baitedScore, 1e-3)

        val pennyWarPulse = MarketPulse(
            windowMinutes = 15,
            extraOrdersInWindow = 100.0,
            extraOrdersPerMinute = 7.5,
            trend = PriceTrend.STABLE,
            buyDeviationPct = 0.0,
            sellDeviationPct = 0.0,
            sampleCount = 10,
        )
        val pennyWarScore = FlipScorer.evaluateQuote(cleanQuote, cfg, marketPulses = mapOf("ENCHANTED_DIAMOND" to pennyWarPulse))!!.score
        assertEquals(cleanScore * 0.50, pennyWarScore, 1e-3)
    }

    @Test
    fun `4 multi-claim pipelining claims all ready filled orders in one Manage Orders visit before exiting to sell back-to-back`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val filledBuy1 = ActiveOrderEntry(19, "BUY", "Enchanted Wheat", 10, 10, 400.0, true, "BUY Enchanted Wheat", listOf("Filled: 10/10 100%!"), hasClaimable = true)
        val filledBuy2 = ActiveOrderEntry(20, "BUY", "Griffin Feather", 5, 5, 120_000.0, true, "BUY Griffin Feather", listOf("Filled: 5/5 100%!"), hasClaimable = true)
        val filledSell = ActiveOrderEntry(21, "SELL", "Booster Cookie", 1, 1, 13_300_000.0, true, "SELL Booster Cookie", listOf("Filled: 1/1 100%!"), hasClaimable = true)

        var nowMs = 1_000L
        var freeSlots = 10
        val inv = mutableMapOf<String, Int>()
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            freeInventorySlotsProvider = { freeSlots },
            inventoryItemCountProvider = { name -> inv[name] ?: 0 },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)

        // 1st claim: slot 19 (Enchanted Wheat BUY)
        nowMs += 100L
        val c1 = engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy1, filledBuy2, filledSell)), false) as AutomationAction.ClickSlot
        assertEquals(19, c1.slotIndex)
        inv["Enchanted Wheat"] = 10
        engine.onChatMessage("[Bazaar] Claimed 10x Enchanted Wheat worth 4,000.0 coins bought for 400.0 each!")

        // 2nd claim WITHOUT exiting Manage Orders: slot 20 (Griffin Feather BUY) even though Enchanted Wheat is already in inv!
        nowMs += 1_200L
        val c2 = engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy2, filledSell)), false) as AutomationAction.ClickSlot
        assertEquals(20, c2.slotIndex)
        inv["Griffin Feather"] = 5
        engine.onChatMessage("[Bazaar] Claimed 5x Griffin Feather worth 600,000.0 coins bought for 120,000.0 each!")

        // 3rd claim WITHOUT exiting Manage Orders: slot 21 (Booster Cookie SELL coins)
        nowMs += 1_200L
        val c3 = engine.tick(ordersBase.copy(activeOrders = listOf(filledSell)), false) as AutomationAction.ClickSlot
        assertEquals(21, c3.slotIndex)
        engine.onChatMessage("[Bazaar] Claimed 13,133,750.0 coins from selling 1x Booster Cookie at 13,300,000.0 each!")

        // Now zero filled orders remain -> exits Manage Orders to start selling the claimed items back-to-back!
        nowMs += 1_200L
        val invWheatSlot = CapturedSlot(60, 24, true, "minecraft:hay_block", 10, "Enchanted Wheat", emptyList())
        val invFeatherSlot = CapturedSlot(61, 25, true, "minecraft:feather", 5, "Griffin Feather", emptyList())
        val sellStart = engine.tick(
            ordersBase.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invWheatSlot, invFeatherSlot)),
            false,
        ) as AutomationAction.ClickSlot
        assertTrue(sellStart.slotIndex == 60 || sellStart.slotIndex == 61, "Expected direct inventory sell click (60 or 61), got ${sellStart.slotIndex}")

        // Safety check: when inventory is tight (freeSlots = 1) and an item is already ready to sell,
        // stop pipelining physical BUY claims and sell inventory first!
        freeSlots = 1
        val tightEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            freeInventorySlotsProvider = { freeSlots },
            heldSellItemProvider = { "Enchanted Wheat" },
            inventoryItemCountProvider = { name -> if (name == "Enchanted Wheat") 10 else 0 },
        )
        tightEngine.startAutoFlipPortfolio { emptyList() }
        tightEngine.tick(null, false)
        nowMs += 100L
        val tightAct = tightEngine.tick(ordersBase.copy(activeOrders = listOf(filledBuy2), playerInventorySlots = listOf(invWheatSlot)), false) as AutomationAction.ClickSlot
        assertEquals(60, tightAct.slotIndex, "Tight inventory (1 free slot) must sell held item instead of claiming another physical BUY")

        // Finding #2: SELL_THEM_OFF with 0 free slots & nothing sellable must NOT finish as "Sell-off complete" while filled BUY remains!
        val fullSellOff = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            freeInventorySlotsProvider = { 0 },
            inventoryItemCountProvider = { 0 },
        )
        fullSellOff.startSellThemOff()
        fullSellOff.tick(null, false)
        nowMs += 100L
        val fullAct = fullSellOff.tick(ordersBase.copy(activeOrders = listOf(filledBuy2)), false)
        assertEquals(AutomationAction.None, fullAct, "Sell-off must back off with Inventory full warning, never complete with unclaimed filled BUY")
        assertTrue(fullSellOff.lastMessage.contains("Inventory full", ignoreCase = true))

        // Finding #5: stuck claim skips after 3 attempts and proceeds to sell queued items!
        val stuckClaimEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            freeInventorySlotsProvider = { 10 },
            heldSellItemProvider = { "Enchanted Wheat" },
            inventoryItemCountProvider = { name -> if (name == "Enchanted Wheat") 10 else 0 },
        )
        stuckClaimEngine.startAutoFlipPortfolio { emptyList() }
        stuckClaimEngine.tick(null, false)
        repeat(BazaarAutomationEngine.MAX_CONSECUTIVE_CLAIM_ATTEMPTS) {
            nowMs += 1_200L
            assertEquals(
                20,
                (stuckClaimEngine.tick(ordersBase.copy(activeOrders = listOf(filledBuy2), playerInventorySlots = listOf(invWheatSlot)), false) as AutomationAction.ClickSlot).slotIndex,
            )
        }
        nowMs += 1_200L
        val movedToSell = stuckClaimEngine.tick(ordersBase.copy(activeOrders = listOf(filledBuy2), playerInventorySlots = listOf(invWheatSlot)), false) as AutomationAction.ClickSlot
        assertEquals(60, movedToSell.slotIndex, "After 3 failed claim attempts, engine must skip stuck claim and sell held item")
    }

    @Test
    fun `5 custom sell-price sign retry cap paces re-clicks by 1s and holds safely after timeout instead of looping forever`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val itemDetail = loadClassified("session-20261225-055812/031-wheat-seeds-enchanted-wheat.json")
        val sellPrice = loadClassified("session-20261225-055812/047-at-what-price-are-you-selling.json")

        val baitQuote = BazaarQuote(
            itemId = "ENCHANTED_WHEAT",
            displayName = "Enchanted Wheat",
            buyOrderPrice = 100_000.0,
            sellOfferPrice = 110_000.0,
            buyVolumePerHour = 200.0,
            sellVolumePerHour = 200.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            secondSellOfferPrice = 130_000.0,
            topSellLevelUnits = 1L,
            sellOfferLevels = listOf(
                OrderBookLevel(110_000.0, 1L, 1),
                OrderBookLevel(130_000.0, 50L, 4),
            ),
        )

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            heldSellItemProvider = { "Enchanted Wheat" },
            inventoryItemCountProvider = { 10 },
            marketQuoteProvider = { baitQuote },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 110_000.0 else 100_000.0 },
            itemCostBasisProvider = { 100_000.0 },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        nowMs += 100L
        assertEquals(16, (engine.tick(itemDetail, false) as AutomationAction.ClickSlot).slotIndex)

        // First click on Custom Price (16)
        nowMs += 100L
        assertEquals(16, (engine.tick(sellPrice, false) as AutomationAction.ClickSlot).slotIndex)
        // Finding #3: 150ms later (fast speed lag), must WAIT instead of burning clicks or falling through to slot 12!
        nowMs += 150L
        assertEquals(AutomationAction.None, engine.tick(sellPrice, false))

        // After 1s+ intervals up to MAX_CUSTOM_PRICE_CLICKS & CUSTOM_PRICE_SIGN_TIMEOUT_MS, re-clicks slot 16 then holds safely!
        repeat(BazaarAutomationEngine.MAX_CUSTOM_PRICE_CLICKS - 1) {
            nowMs += BazaarAutomationEngine.CUSTOM_PRICE_RECLICK_INTERVAL_MS
            val click = engine.tick(sellPrice, false) as AutomationAction.ClickSlot
            assertEquals(16, click.slotIndex)
        }
        nowMs += BazaarAutomationEngine.CUSTOM_PRICE_RECLICK_INTERVAL_MS
        val capped = engine.tick(sellPrice, false)
        assertFalse(capped is AutomationAction.ClickSlot && (capped.slotIndex == 12 || capped.slotIndex == 16))
        assertTrue(engine.lastMessage.contains("failed to open", ignoreCase = true))
    }
}
