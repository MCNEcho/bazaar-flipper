package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.ScreenCaptureDump
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.MarketSource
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

    private fun sellOrderWith055051Lore(
        slotIndex: Int,
        itemName: String,
        orderAmount: Int,
        filledAmount: Int,
        pricePerUnit: Double,
        unclaimedCoins: Double?,
        isFilled: Boolean = filledAmount >= orderAmount,
    ): ActiveOrderEntry {
        val lore = mutableListOf(
            "Worth ${(orderAmount * pricePerUnit).toInt()} coins",
            "",
            "Offer amount: ${orderAmount}x",
            "Filled: $filledAmount/$orderAmount ${if (isFilled) "100%!" else "${(filledAmount * 100) / orderAmount}%"}",
            "",
            "Price per unit: $pricePerUnit coins",
            "",
            "By: [MVP+] TruthfulEcho",
        )
        if (unclaimedCoins != null) {
            lore.add("")
            lore.add("You have $unclaimedCoins coins to claim!")
            lore.add("")
            lore.add("Click to claim!")
        }
        return ActiveOrderEntry(
            slotIndex = slotIndex,
            side = "SELL",
            itemName = itemName,
            orderAmount = orderAmount,
            filledAmount = filledAmount,
            pricePerUnit = pricePerUnit,
            isFilled = isFilled,
            rawTitle = "SELL $itemName",
            lore = lore,
            hasClaimable = unclaimedCoins != null && unclaimedCoins > 0.0,
            isPartiallyFilled = !isFilled && filledAmount > 0,
            unclaimedCoins = unclaimedCoins,
        )
    }

    private fun buyOrderWith055812Lore(
        slotIndex: Int,
        itemName: String,
        orderAmount: Int,
        filledAmount: Int,
        pricePerUnit: Double,
        unclaimedItems: Int?,
        isFilled: Boolean = filledAmount >= orderAmount,
    ): ActiveOrderEntry {
        val lore = mutableListOf(
            "Worth ${(orderAmount * pricePerUnit).toInt()} coins",
            "",
            "Order amount: ${orderAmount}x",
            "Filled: $filledAmount/$orderAmount ${if (isFilled) "100%!" else "${(filledAmount * 100) / orderAmount}%"}",
            "",
            "Price per unit: $pricePerUnit coins",
            "",
            "By: [MVP+] TruthfulEcho",
        )
        if (unclaimedItems != null) {
            lore.add("")
            lore.add("You have $unclaimedItems items to claim!")
            lore.add("")
            lore.add("Right-click for options!")
            lore.add("Left-click to claim into inventory!")
        }
        return ActiveOrderEntry(
            slotIndex = slotIndex,
            side = "BUY",
            itemName = itemName,
            orderAmount = orderAmount,
            filledAmount = filledAmount,
            pricePerUnit = pricePerUnit,
            isFilled = isFilled,
            rawTitle = "BUY $itemName",
            lore = lore,
            hasClaimable = unclaimedItems != null && unclaimedItems > 0,
            isPartiallyFilled = !isFilled && filledAmount > 0,
            unclaimedItems = unclaimedItems,
        )
    }

    private fun blankManageOrders(): ClassifiedBazaarScreen =
        BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-26T00:00:00Z",
                label = "blank-manage-orders",
                title = "Co-op Bazaar Orders",
                screenClass = "ContainerScreen",
                containerId = 36,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = emptyList(),
            ),
        )

    // --- Finding 1 (original) & Finding 2 (PR #8 review): confirm wait + Manage Orders verification + not enough coins ---

    @Test
    fun `confirm wait under slow server succeeds cleanly with setup chat and never self-aborts`() {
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
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(1, engine.activeOrdersCount)
        assertEquals(1, recordedVolumeCalls)

        // Slow server keeps confirm open 400ms (> 110ms actionDelayMs, < 3s verify timeout) -> waits cleanly!
        nowMs += 400L
        assertEquals(AutomationAction.None, engine.tick(confirmBuy, false))
        assertTrue(engine.isRunning())
        assertEquals(1, recordedVolumeCalls)

        // Explicit success chat arrives + screen closes -> completes without extra Manage Orders sweep
        engine.onChatMessage("[Bazaar] Buy Order Setup! 10x Wheat for 10,000 coins.")
        nowMs += 200L
        assertTrue(engine.tick(null, false) is AutomationAction.Completed)
    }

    @Test
    fun `unclear confirm after cooldown text verifies in Manage Orders and keeps order when present without double clicking`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0)
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")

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
        assertEquals(10_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)

        // Cooldown text appears on confirm screen after click -> backs off, does NOT click Confirm again!
        nowMs += 300L
        assertEquals(AutomationAction.None, engine.tick(confirmBuy.copy(hasCooldownWarning = true), false))

        // After backoff expires -> closes confirm screen, opens Manage Orders to verify!
        nowMs += 3_200L
        assertEquals(AutomationAction.CloseScreen, engine.tick(confirmBuy.copy(hasCooldownWarning = false), false))
        nowMs += 150L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 150L
        assertEquals(50, (engine.tick(mainAdv, false) as AutomationAction.ClickSlot).slotIndex)

        // Manage Orders shows the BUY Wheat order IS there -> keeps it as placed (1x volume, no duplicate!)
        nowMs += 150L
        val placedWheat = buyOrderWith055812Lore(20, "Wheat", 10, 0, 1_000.0, null, isFilled = false)
        val done = engine.tick(ordersBase.copy(activeOrders = listOf(placedWheat)), false)
        assertTrue(done is AutomationAction.Completed, "Expected Completed after verifying order exists, got $done")
        assertEquals(10_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
    }

    @Test
    fun `chat cooldown rejection after confirm verifies in Manage Orders, rolls back when missing, and retries once`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0)
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())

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
        assertEquals(10_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)

        // Chat cooldown rejection arrives while confirm screen stays open
        engine.onChatMessage("You are placing orders too fast! Please wait 1 minute.")
        nowMs += 200L
        assertEquals(AutomationAction.None, engine.tick(confirmBuy, false))

        // After 62s backoff -> MUST verify in Manage Orders (NOT re-click Confirm blindly or stuck-timeout!)
        nowMs += 62_500L
        assertEquals(AutomationAction.CloseScreen, engine.tick(confirmBuy, false))
        nowMs += 150L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 150L
        assertEquals(50, (engine.tick(mainAdv, false) as AutomationAction.ClickSlot).slotIndex)

        // Loaded Manage Orders shows NO Wheat order -> rolls back volume & retries cleanly!
        nowMs += 150L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        assertEquals(0.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6, "Volume must be rolled back when Manage Orders shows order missing")
        assertEquals(0, engine.activeOrdersCount)
        assertNull(engine.orderTracker.tracked("BUY", "Wheat"))

        // Retry reaches Confirm and succeeds with 1x volume!
        nowMs += 150L
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(10_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
    }

    @Test
    fun `lost confirm click and screen closing without success message both verify in Manage Orders`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0)
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())

        // Case A: Lost confirm click (confirm screen stays open past 3s timeout) -> closes & verifies in Manage Orders
        var nowMs = 1_000L
        val e1 = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 100L }, livePurseProvider = { 50_000_000.0 })
        assertEquals(null, e1.startBuyOrder("Wheat", 10, customUnitPrice = 1_000.0))
        assertEquals(13, (e1.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 3_100L
        assertEquals(AutomationAction.CloseScreen, e1.tick(confirmBuy, false))
        nowMs += 150L
        assertEquals("bz", (e1.tick(null, false) as AutomationAction.SendCommand).command)

        // Case B: Screen closes WITHOUT a success chat message -> opens Manage Orders to verify instead of assuming success
        val e2 = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 100L }, livePurseProvider = { 50_000_000.0 })
        assertEquals(null, e2.startBuyOrder("Wheat", 10, customUnitPrice = 1_000.0))
        assertEquals(13, (e2.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 200L
        val verifyCmd = e2.tick(null, false)
        assertTrue(verifyCmd is AutomationAction.SendCommand && verifyCmd.command == "bz", "Expected /bz Manage Orders verify, got $verifyCmd")
        nowMs += 150L
        // Missing in Manage Orders -> rolls back & retries
        assertEquals(AutomationAction.CloseScreen, e2.tick(ordersEmpty, false))
        assertEquals(0, e2.activeOrdersCount)
    }

    @Test
    fun `not enough coins after confirm rolls back and skips item in AUTO_FLIP`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0)

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            onTradeVolumeRecorded = { ledger.recordTradeVolume(it, nowMs) },
            onTradeVolumeReverted = { ledger.revertTradeVolume(it, nowMs) },
        )
        engine.startAutoFlipPortfolio {
            listOf(
                candidate("WHEAT", "Wheat", 1_000.0, 1_100.0, 10),
                candidate("CARROT_ITEM", "Carrot", 1_000.0, 1_100.0, 10),
            )
        }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        nowMs += 100L
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(10_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)

        // "Not enough coins" arrives -> immediately rolls back & skips Wheat!
        engine.onChatMessage("You do not have enough coins to afford this!")
        assertEquals(0.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
        assertEquals(0, engine.activeOrdersCount)
        nowMs += 100L
        val skipAction = engine.tick(confirmBuy, false)
        assertEquals(AutomationAction.CloseScreen, skipAction)
        assertTrue(engine.isRunning())
        assertTrue(engine.orderTracker.isSuppressed("BUY", "Wheat", nowMs))
    }

    // --- Finding 1 (PR #8 review): SELL_THEM_OFF skip re-queues and waits instead of finishing early ---

    @Test
    fun `SELL_THEM_OFF confirm skip re-queues item, waits for suppression, retries, and applies 5-skip cap`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val confirmSellCrash = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 8_000.0) // -20% vs 10k ref
        val invWheat = CapturedSlot(60, 24, true, "minecraft:hay_block", 10, "Enchanted Wheat", emptyList())

        var nowMs = 1_000L
        lateinit var engine: BazaarAutomationEngine
        engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            cancelSuppressSecProvider = { 10L },
            confirmTolerancePercentProvider = { 10.0 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 10_000.1 else null },
            heldSellItemProvider = { if (engine.isSellTemporarilyBlocked("Enchanted Wheat")) null else "Enchanted Wheat" },
        )

        engine.startSellThemOff()
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)

        // Skips #1..#4: each fails confirm, re-queues Enchanted Wheat, and waits (NEVER reports "Sell-off complete"!)
        for (attempt in 1..4) {
            nowMs += 100L
            val clickInv = engine.tick(ordersEmpty.copy(playerInventorySlots = listOf(invWheat)), false)
            assertTrue(clickInv is AutomationAction.ClickSlot && clickInv.slotIndex == 60, "Attempt $attempt expected inv click, got $clickInv")
            nowMs += 100L
            assertEquals(AutomationAction.CloseScreen, engine.tick(confirmSellCrash, false))
            assertTrue(engine.isRunning(), "SELL_THEM_OFF must stay running after skip #$attempt")
            assertTrue(engine.isSellTemporarilyBlocked("Enchanted Wheat"))

            // Next Manage Orders sweep while suppressed MUST wait (NOT finish "Sell-off complete"!)
            nowMs += 100L
            val waitAction = engine.tick(ordersEmpty.copy(playerInventorySlots = listOf(invWheat)), false)
            assertEquals(AutomationAction.None, waitAction, "Must wait while skipped sell is suppressed, got $waitAction")
            assertTrue(engine.isRunning())
            assertFalse(engine.lastMessage.contains("Sell-off complete"))

            // Advance past 10s suppression so retry fires
            nowMs += 11_000L
        }

        // Attempt #5 fails confirm -> 5 consecutive skips stops SELL_THEM_OFF with Aborted!
        val fifthInv = engine.tick(ordersEmpty.copy(playerInventorySlots = listOf(invWheat)), false)
        assertTrue(fifthInv is AutomationAction.ClickSlot && fifthInv.slotIndex == 60)
        nowMs += 100L
        val fifth = engine.tick(confirmSellCrash, false)
        assertTrue(fifth is AutomationAction.Aborted && fifth.closeScreen, "5th consecutive sell-off skip must stop loop, got $fifth")
        assertFalse(engine.isRunning())
    }

    // --- Finding 2 (original) + Finding 6 (PR #8 review): auto-mode skips, 5-skip cap, manual stops, budget & daily headroom ---

    @Test
    fun `AUTO_FLIP confirm failure skips and suppresses item without disturbing live order, stops after 5 skips, and manual still stops`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val confirmBuySpike = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 12_000.0)

        val cands = (1..6).map { i -> candidate("item_$i", "Item $i", 10_000.0, 11_000.0, 10) }
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 100_000_000.0 },
            confirmTolerancePercentProvider = { 10.0 },
            cancelSuppressSecProvider = { 30L },
        )

        // Seed a tracked order for Item 1 to verify Finding 7 (suppress must NOT remove tracked age or cancel-suppress!)
        engine.orderTracker.recordOrderPlaced("BUY", "Item 1", 9_000.0, 5, nowMs - 50_000L)

        engine.startAutoFlipPortfolio { excluded -> cands.filter { it.itemId !in excluded } }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))

        for (skipIdx in 1..4) {
            nowMs += 100L
            assertEquals(AutomationAction.CloseScreen, engine.tick(confirmBuySpike, false))
            assertTrue(engine.isRunning())
            assertTrue(engine.orderTracker.isSuppressed("BUY", "Item $skipIdx", nowMs))
            if (skipIdx == 1) {
                // Finding 7: live tracked order age untouched & isCancelSuppressed stays false!
                assertNotNull(engine.orderTracker.tracked("BUY", "Item 1"))
                assertFalse(engine.orderTracker.isCancelSuppressed("BUY", "Item 1", nowMs))
            }
            nowMs += 100L
            assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
            assertTrue(engine.lastMessage.contains("Item ${skipIdx + 1}"))
        }

        nowMs += 100L
        val fifth = engine.tick(confirmBuySpike, false)
        assertTrue(fifth is AutomationAction.Aborted && fifth.closeScreen)
        assertFalse(engine.isRunning())

        // Manual order still stops immediately on first confirm failure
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
    fun `sizing leaves 2 percent headroom on budget and daily limit for both new buys and relists`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val orderOptions = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = 13,
        )
        val confirmSlightlyHigher = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 3_005.0)

        // New buy with budget cap 2.1M
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxOrderBudgetProvider = { 2_100_000.0 },
            livePurseProvider = { 20_000_000.0 },
        )
        engine.startAutoFlipPortfolio { listOf(candidate("WHEAT", "Wheat", 3_000.1, 3_500.0, 699)) }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        nowMs += 100L
        val confirmClick = engine.tick(confirmSlightlyHigher, false)
        assertTrue(confirmClick is AutomationAction.ClickSlot && confirmClick.slotIndex == 13)

        // Finding 6: Relist when daily limit (2.1M) is the binding cap also leaves headroom so +1% rise confirms!
        val outbidBuy = buyOrderWith055812Lore(19, "Wheat", 1_000, 0, 2_000.0, null, isFilled = false)
        var t2 = 1_000L
        val relistDaily = BazaarAutomationEngine(
            clockMs = { t2 },
            actionDelayMsProvider = { 50L },
            maxOrderBudgetProvider = { 50_000_000.0 },
            livePurseProvider = { 50_000_000.0 },
            dailyLimitRemainingProvider = { 2_100_000.0 },
            outbidRelistCooldownSecProvider = { 20L },
            marketTopPriceProvider = { side, _ -> if (side == "BUY") 3_000.0 else 3_500.0 },
        )
        relistDaily.orderTracker.recordOrderPlaced("BUY", "Wheat", 2_000.0, 1_000, t2)
        t2 += 25_000L
        relistDaily.startAutoFlipPortfolio { listOf(candidate("WHEAT", "Wheat", 3_000.1, 3_500.0, 1_000)) }
        relistDaily.tick(null, false)
        t2 += 100L
        assertEquals(19, (relistDaily.tick(ordersEmpty.copy(activeOrders = listOf(outbidBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        t2 += 100L
        assertEquals(13, (relistDaily.tick(orderOptions, false) as AutomationAction.ClickSlot).slotIndex)
        t2 += 1_200L
        assertEquals(AutomationAction.CloseScreen, relistDaily.tick(ordersEmpty, false))
        assertTrue(relistDaily.lastMessage.contains("685x Wheat"), "Expected daily headroom qty 685, got: ${relistDaily.lastMessage}")
        t2 += 100L
        val relistConfirm = relistDaily.tick(confirmSlightlyHigher, false)
        assertTrue(relistConfirm is AutomationAction.ClickSlot && relistConfirm.slotIndex == 13)
    }

    // --- Finding 3 (original) & Finding 5 (PR #8 review): HYBRID + COFLNET per-item freshness at selection AND confirm ---

    @Test
    fun `HYBRID and COFLNET require per-item fresh quote at both buy selection and confirm`() {
        val now = 1_735_200_000_000L
        val deadApiSnap = MarketSnapshot(
            sourceId = "hypixel_bazaar_api",
            capturedAtEpochMs = now - 3_600_000L, // 60m old
            apiLastUpdatedEpochMs = now - 3_600_000L,
            quotes = mapOf(
                "WHEAT" to BazaarQuote("WHEAT", "Wheat", 10.0, 15.0, 500.0, 500.0, 10, 10, capturedAtEpochMs = now - 3_600_000L),
            ),
        )
        val freshOverlaySnap = MarketSnapshot(
            sourceId = "coflnet_bazaar",
            capturedAtEpochMs = now - 5_000L, // 1 fresh item stamps whole snapshot!
            quotes = mapOf(
                "ENCHANTED_POTATO" to BazaarQuote("ENCHANTED_POTATO", "Enchanted Potato", 500.0, 600.0, 500.0, 500.0, 10, 10, capturedAtEpochMs = now - 5_000L),
            ),
        )

        val apiSource = object : MarketSource {
            override val sourceId = "hypixel_bazaar_api"
            override fun latestSnapshot() = deadApiSnap
            override fun requestRefresh() = Unit
        }
        val overlaySource = object : MarketSource {
            override val sourceId = "coflnet_bazaar"
            override fun latestSnapshot() = freshOverlaySnap
            override fun requestRefresh() = Unit
        }

        // HYBRID: dead API stays stale despite fresh GUI overlay
        val hybrid = HybridMarketSource(apiSource, overlaySource, modeProvider = { MarketSourceMode.HYBRID })
        assertTrue(hybrid.latestSnapshot()!!.isStale(now, 120))
        assertTrue(hybrid.isMarketDataStale(now, 120))
        assertNull(hybrid.latestFreshQuote("Wheat", now, 120))
        assertNotNull(hybrid.latestFreshQuote("Enchanted Potato", now, 120))

        // COFLNET: even if 1 Coflnet item is fresh, hour-old Wheat MUST be rejected at selection AND at confirm!
        val coflHybrid = HybridMarketSource(apiSource, overlaySource, modeProvider = { MarketSourceMode.COFLNET }, coflnetSource = overlaySource)
        assertNull(coflHybrid.latestFreshQuote("Wheat", now, 120))

        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json").copy(hasCooldownWarning = false, confirmUnitPrice = 500.0)
        var t = now
        var potatoFresh = true
        val engine = BazaarAutomationEngine(
            clockMs = { t },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            marketDataStaleProvider = { coflHybrid.isMarketDataStale(t, 120) },
            itemQuoteFreshProvider = { name ->
                if (name.equals("Enchanted Potato", ignoreCase = true)) potatoFresh
                else coflHybrid.latestFreshQuote(name, t, 120) != null
            },
        )
        engine.startAutoFlipPortfolio {
            listOf(
                candidate("WHEAT", "Wheat", 10.0, 15.0, 100), // stale in COFLNET -> skipped!
                candidate("ENCHANTED_POTATO", "Enchanted Potato", 500.0, 600.0, 10), // fresh -> picked!
            )
        }
        engine.tick(null, false)
        t += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        assertTrue(engine.lastMessage.contains("Enchanted Potato"), "Must skip stale Wheat and pick fresh Enchanted Potato, got: ${engine.lastMessage}")

        // If Enchanted Potato goes stale BEFORE confirm -> skips at CONFIRM_BUY_ORDER!
        potatoFresh = false
        t += 100L
        val confirmAction = engine.tick(confirmBuy, false)
        assertEquals(AutomationAction.CloseScreen, confirmAction, "Stale item quote at confirm must skip")
        assertTrue(engine.lastMessage.contains("freshness", ignoreCase = true))
    }

    // --- Finding 4 (original): Confirm-time net profit check on new buys and relists ---

    @Test
    fun `new buys and relists reject unprofitable live confirm price even within +-10 percent tolerance`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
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
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(confirmLoss, false))
        assertTrue(engine.orderTracker.isSuppressed("BUY", "Wheat", nowMs))

        // Outbid relist path also rejects unprofitable live confirm
        val orderOptions = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = 13,
        )
        val outbidBuy = buyOrderWith055812Lore(19, "Wheat", 100, 0, 990.0, null, isFilled = false)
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
        t2 += 100L
        assertEquals(AutomationAction.CloseScreen, relistEngine.tick(confirmLoss, false))
    }

    // --- Findings 3 & 4 (PR #8 review): Unclaimed-lore pending-claim tests using 055051/159 and 055812/021 formats ---

    @Test
    fun `unclaimed lore parser matches real 055051-159 and 055812-021 fixtures and never guesses on unreadable lore`() {
        val orders159 = loadClassified("session-20261225-055051/159-co-op-bazaar-orders.json")
        assertTrue(orders159.isManageOrdersLoaded)
        val ff = orders159.activeOrders.first { it.itemName == "Feather Falling VI" }
        val iq = orders159.activeOrders.first { it.itemName == "Infinite Quiver VI" }
        assertEquals(61.4, ff.unclaimedCoins!!, 1e-6)
        assertEquals(81.1, iq.unclaimedCoins!!, 1e-6)
        assertEquals(2, BazaarScreenClassifier.parseUnclaimedUnits(ff, taxRate = 0.01))
        assertEquals(3, BazaarScreenClassifier.parseUnclaimedUnits(iq, taxRate = 0.01))

        val orders021 = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        assertTrue(orders021.isManageOrdersLoaded)
        val ew = orders021.activeOrders.first { it.itemName == "Enchanted Wheat" }
        assertEquals(10, ew.unclaimedItems)
        assertEquals(10, BazaarScreenClassifier.parseUnclaimedUnits(ew, taxRate = 0.0125))

        // Unreadable lore -> returns null (never guesses!), logs raw lore and records nothing!
        val unreadable = ew.copy(lore = listOf("Weird unknown format"), unclaimedItems = null)
        assertNull(BazaarScreenClassifier.parseUnclaimedUnits(unreadable, taxRate = 0.0125))

        val warnings = mutableListOf<String>()
        var recorded = 0
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            onNotification = { level, msg -> if (level == "WARN") warnings.add(msg) },
            onOrderFilledOrFlipped = { _, _, qty, _ -> recorded += qty },
        )
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(orders021.copy(activeOrders = listOf(unreadable)), false)
        nowMs += 1_200L
        engine.tick(orders021.copy(activeOrders = emptyList()), false)
        assertEquals(0, recorded, "Unreadable lore must record nothing")
        assertTrue(warnings.any { it.contains("Weird unknown format") }, "Raw lore must be logged on parse failure: $warnings")
    }

    @Test
    fun `unclaimed lore pending claim handles lag, blank frame, restart after partial claim, two identical orders, and repeat order`() {
        val ordersBase = loadClassified("session-20261225-055051/159-co-op-bazaar-orders.json")
        val blank = blankManageOrders()
        assertFalse(blank.isManageOrdersLoaded)

        // 1. Lag after claim + blank frame: nothing recorded during lag or blank frame, recorded ONCE when loaded screen drops!
        var nowMs = 1_000L
        var recorded = 0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            taxRateProvider = { 0.01 },
            onOrderFilledOrFlipped = { _, _, qty, _ -> recorded += qty },
        )
        val sell100 = sellOrderWith055051Lore(10, "Enchanted Wheat", 100, 100, 100.0, unclaimedCoins = 9_900.0)
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(10, (engine.tick(ordersBase.copy(activeOrders = listOf(sell100)), false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(0, recorded, "Must record nothing on click before confirmation")

        // Blank frame must NOT count as gone!
        nowMs += 1_200L
        assertEquals(AutomationAction.None, engine.tick(blank, false))
        assertEquals(0, recorded, "Blank frame must NEVER record as gone")

        // Lagged loaded frame still shows same order -> records nothing and allows retry click!
        nowMs += 1_200L
        val retryClick = engine.tick(ordersBase.copy(activeOrders = listOf(sell100)), false) as AutomationAction.ClickSlot
        assertEquals(10, retryClick.slotIndex)
        assertEquals(0, recorded)

        // Loaded screen shows order gone -> records 100 ONCE!
        nowMs += 1_200L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(100, recorded)

        // 2. Repeat of a finished order -> records another 100 cleanly (total 200)!
        nowMs += 3_500L
        assertEquals(10, (engine.tick(ordersBase.copy(activeOrders = listOf(sell100)), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 1_200L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(200, recorded)

        // 3. Two identical 64-unit orders -> records 64 + 64 = 128!
        val identA = sellOrderWith055051Lore(10, "Enchanted Diamond", 64, 64, 1_000.0, unclaimedCoins = 63_360.0)
        val identB = sellOrderWith055051Lore(11, "Enchanted Diamond", 64, 64, 1_000.0, unclaimedCoins = 63_360.0)
        var identTotal = 0
        val eIdent = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            taxRateProvider = { 0.01 },
            onOrderFilledOrFlipped = { _, _, qty, _ -> identTotal += qty },
        )
        eIdent.startAutoFlipPortfolio { emptyList() }
        eIdent.tick(null, false)
        nowMs += 100L
        assertEquals(10, (eIdent.tick(ordersBase.copy(activeOrders = listOf(identA, identB)), false) as AutomationAction.ClickSlot).slotIndex)
        // First order gone, second slides to slot 10 -> total dropped 128 -> 64 -> records 64, then clicks second!
        nowMs += 1_200L
        val clickSecond = eIdent.tick(ordersBase.copy(activeOrders = listOf(identB.copy(slotIndex = 10))), false) as AutomationAction.ClickSlot
        assertEquals(10, clickSecond.slotIndex)
        assertEquals(64, identTotal)
        nowMs += 1_200L
        eIdent.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(128, identTotal)

        // 4. Restart after a partial claim (400/1000 claimed before restart; 600 remaining in lore) -> records ONLY 600!
        var restartRecorded = 0
        val restartedEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            taxRateProvider = { 0.01 },
            onOrderFilledOrFlipped = { _, _, qty, _ -> restartRecorded += qty },
        )
        val afterRestart = sellOrderWith055051Lore(10, "Enchanted Wheat", 1_000, 1_000, 100.0, unclaimedCoins = 59_400.0)
        restartedEngine.startAutoFlipPortfolio { emptyList() }
        restartedEngine.tick(null, false)
        nowMs += 100L
        assertEquals(10, (restartedEngine.tick(ordersBase.copy(activeOrders = listOf(afterRestart)), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 1_200L
        restartedEngine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(600, restartRecorded, "Restart after partial claim must record only unclaimed 600, not 1000")
    }

    @Test
    fun `Claim All Coins records two partial sells accurately and Flip Order after partial claim records only unclaimed units`() {
        val orders159 = loadClassified("session-20261225-055051/159-co-op-bazaar-orders.json")

        // 1. Claim All Coins with two partial sells (not filled yet, so Claim All Coins runs directly!)
        val partialSellA = sellOrderWith055051Lore(10, "Feather Falling VI", 10, 2, 31.0, unclaimedCoins = 61.4, isFilled = false)
        val partialSellB = sellOrderWith055051Lore(11, "Infinite Quiver VI", 10, 3, 27.3, unclaimedCoins = 81.1, isFilled = false)
        val recordedByItem = LinkedHashMap<String, Int>()
        var nowMs = 1_000L
        val claimAllEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            taxRateProvider = { 0.01 },
            onOrderFilledOrFlipped = { side, name, qty, _ ->
                if (side == "SELL") recordedByItem[name] = (recordedByItem[name] ?: 0) + qty
            },
        )
        claimAllEngine.startAutoFlipPortfolio { emptyList() }
        claimAllEngine.tick(null, false)
        nowMs += 100L
        val claimAllClick = claimAllEngine.tick(
            orders159.copy(activeOrders = listOf(partialSellA, partialSellB), claimAllCoinsHasCoins = true),
            false,
        ) as AutomationAction.ClickSlot
        assertEquals(orders159.claimAllCoinsSlot, claimAllClick.slotIndex)
        assertTrue(recordedByItem.isEmpty(), "Nothing recorded before Manage Orders confirms Claim All Coins")

        // Next loaded Manage Orders shows both partial sells now have 0 unclaimed coins!
        nowMs += 1_200L
        claimAllEngine.tick(
            orders159.copy(
                activeOrders = listOf(
                    partialSellA.copy(lore = listOf("Offer amount: 10x", "Filled: 2/10 20%"), hasClaimable = false, unclaimedCoins = null),
                    partialSellB.copy(lore = listOf("Offer amount: 10x", "Filled: 3/10 30%"), hasClaimable = false, unclaimedCoins = null),
                ),
                claimAllCoinsHasCoins = false,
            ),
            false,
        )
        assertEquals(2, recordedByItem["Feather Falling VI"])
        assertEquals(3, recordedByItem["Infinite Quiver VI"])

        // 2. Flip Order after a partial claim (400/1000 claimed earlier -> lore says "You have 600 items to claim!")
        val orders021 = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptionsFlippable = loadClassified("session-20261225-055812/012-order-options.json").let { screen ->
            screen.copy(
                slots = screen.slots.map {
                    if (it.slotIndex == 15) it.copy(lore = listOf("Top offer: 500.0 coins", "Click to flip!")) else it
                },
            )
        }
        val flipBuy = buyOrderWith055812Lore(19, "Sludge Juice", 1_000, 1_000, 400.0, unclaimedItems = 600, isFilled = true)
        var flippedBuyQty = 0
        val flipEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            useFlipOrderOnFullFillProvider = { true },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 500.0 else null },
            onOrderFilledOrFlipped = { side, _, qty, _ -> if (side == "BUY") flippedBuyQty += qty },
        )
        flipEngine.startAutoFlipPortfolio { emptyList() }
        flipEngine.tick(null, false)
        nowMs += 100L
        assertEquals(1, (flipEngine.tick(orders021.copy(activeOrders = listOf(flipBuy)), false) as AutomationAction.ClickSlot).button)
        nowMs += 100L
        assertEquals(15, (flipEngine.tick(orderOptionsFlippable, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertTrue(flipEngine.tick(null, signOpen = true) is AutomationAction.TypeSignAndSubmit)
        assertEquals(0, flippedBuyQty, "Must not record before loaded Manage Orders confirms Flip Order")

        // Loaded Manage Orders shows BUY order gone -> records ONLY unclaimed 600, NOT 1,000!
        nowMs += 100L
        flipEngine.tick(orders021.copy(activeOrders = emptyList()), false)
        assertEquals(600, flippedBuyQty)
    }

    @Test
    fun `Finding 8 Flip Order confirm sell rollback restores prior SELL order state and reverts volume cleanly`() {
        val orders021 = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptionsFlippable = loadClassified("session-20261225-055812/012-order-options.json").let { screen ->
            screen.copy(
                slots = screen.slots.map {
                    if (it.slotIndex == 15) it.copy(lore = listOf("Top offer: 500.0 coins", "Click to flip!")) else it
                },
            )
        }
        val confirmSell = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 499.9)
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")

        val existingSell = sellOrderWith055051Lore(10, "Sludge Juice", 50, 0, 520.0, unclaimedCoins = null, isFilled = false)
        val flipBuy = buyOrderWith055812Lore(19, "Sludge Juice", 100, 100, 400.0, unclaimedItems = 100, isFilled = true)

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            cooldownBackoffMs = 1_000L,
            useFlipOrderOnFullFillProvider = { true },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 500.0 else null },
            onTradeVolumeRecorded = { ledger.recordTradeVolume(it, nowMs) },
            onTradeVolumeReverted = { ledger.revertTradeVolume(it, nowMs) },
        )
        // Seed an existing tracked SELL for Sludge Juice BEFORE the Flip Order runs
        engine.orderTracker.recordOrderPlaced("SELL", "Sludge Juice", 520.0, 50, nowMs - 10_000L)
        val priorTracked = engine.orderTracker.tracked("SELL", "Sludge Juice")!!

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        // Manage Orders has BOTH existingSell and filled flipBuy
        assertEquals(1, (engine.tick(orders021.copy(activeOrders = listOf(existingSell, flipBuy)), false) as AutomationAction.ClickSlot).button)
        nowMs += 100L
        assertEquals(15, (engine.tick(orderOptionsFlippable, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        // Simulate server showing CONFIRM_SELL_OFFER on Flip Order, then cooldown/rejection after click
        assertEquals(13, (engine.tick(confirmSell, false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(49_990.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
        // Cooldown warning appears -> triggers Manage Orders verification
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(confirmSell.copy(hasCooldownWarning = true), false))
        nowMs += 1_200L
        assertEquals(AutomationAction.CloseScreen, engine.tick(confirmSell.copy(hasCooldownWarning = false), false))
        nowMs += 100L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(50, (engine.tick(mainAdv, false) as AutomationAction.ClickSlot).slotIndex)

        // Loaded Manage Orders still only has the 1 prior SELL (new Flip SELL missing!) -> rolls back cleanly!
        nowMs += 100L
        engine.tick(orders021.copy(activeOrders = listOf(existingSell, flipBuy)), false)
        assertEquals(0.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6, "Flip Order sell volume must be reverted")
        val restored = engine.orderTracker.tracked("SELL", "Sludge Juice")
        assertNotNull(restored, "Prior SELL tracked order must be restored, not wiped")
        assertEquals(priorTracked.placedAtEpochMs, restored!!.placedAtEpochMs, "Prior SELL placedAtEpochMs must be preserved")
        assertEquals(520.0, restored.expectedPrice, 1e-6)
    }
}
