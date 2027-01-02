package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarChatEvent
import com.bazaarflipper.client.BazaarChatParser
import com.bazaarflipper.client.BazaarScreenKind
import com.bazaarflipper.client.BazaarViewMode
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.definitions.SettingCategory
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.definitions.SettingSpec
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.HudLayoutConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.ui.FlipHudOverlay
import com.bazaarflipper.ui.screens.ModernSettingsScreen
import com.bazaarflipper.ui.screens.SettingsSession
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V034SlowCancelAndHudTest {
    private fun utcDate(nowMs: Long): String =
        java.time.Instant.ofEpochMilli(nowMs).atOffset(java.time.ZoneOffset.UTC).toLocalDate().toString()

    private fun buyOrderEntry(
        slotIndex: Int = 10,
        itemName: String = "Enchanted Diamond",
        amount: Int = 100,
        price: Double = 1_000.0,
    ) = ActiveOrderEntry(
        slotIndex = slotIndex,
        side = "BUY",
        itemName = itemName,
        orderAmount = amount,
        filledAmount = 0,
        pricePerUnit = price,
        isFilled = false,
        rawTitle = "BUY $itemName",
        lore = listOf("Order amount: ${amount}x", "Price per unit: $price coins"),
    )

    private fun manageOrdersScreen(
        containerId: Int = 21,
        orders: List<ActiveOrderEntry>,
    ) = ClassifiedBazaarScreen(
        kind = BazaarScreenKind.MANAGE_ORDERS,
        title = "Co-op Bazaar Orders",
        containerId = containerId,
        containerSlotCount = 36,
        viewMode = BazaarViewMode.ADVANCED,
        viewModeToggleSlot = null,
        settingsSlot = null,
        searchSlot = null,
        manageOrdersSlot = null,
        goBackSlot = 31,
        nextPageSlot = null,
        claimAllCoinsSlot = 32,
        claimAllCoinsHasCoins = false,
        confirmUnitPrice = null,
        orderOptionCollectSlot = null,
        orderOptionCancelSlot = null,
        hasCooldownWarning = false,
        warningCountdownActive = false,
        warningReadyToConfirm = false,
        activeOrders = orders,
        itemName = null,
        slots = emptyList(),
        isManageOrdersLoaded = true,
    )

    private fun orderOptionsScreen(
        containerId: Int = 22,
        hasCollect: Boolean = false,
    ) = ClassifiedBazaarScreen(
        kind = BazaarScreenKind.ORDER_OPTIONS,
        title = "Order options",
        containerId = containerId,
        containerSlotCount = 27,
        viewMode = BazaarViewMode.ADVANCED,
        viewModeToggleSlot = null,
        settingsSlot = null,
        searchSlot = null,
        manageOrdersSlot = null,
        goBackSlot = 22,
        nextPageSlot = null,
        claimAllCoinsSlot = null,
        claimAllCoinsHasCoins = false,
        confirmUnitPrice = null,
        orderOptionCollectSlot = if (hasCollect) 11 else null,
        orderOptionCancelSlot = 13,
        hasCooldownWarning = false,
        warningCountdownActive = false,
        warningReadyToConfirm = false,
        activeOrders = emptyList(),
        itemName = null,
        slots = emptyList(),
        isManageOrdersLoaded = true,
    )

    @Test
    fun `62 BazaarChatParser recognizes CancellingProgress and AlreadyCancelled while keeping Cancelling ignored in parse`() {
        assertTrue(BazaarChatParser.isCancellingProgress("[Bazaar] Cancelling order..."))
        assertTrue(BazaarChatParser.isCancellingProgress("[Bazaar] Cancelling order... (2)"))
        assertFalse(BazaarChatParser.isCancellingProgress("[Bazaar] Claiming order..."))
        assertFalse(BazaarChatParser.isCancellingProgress("Player: [Bazaar] Cancelling order..."))

        // Existing parse() contract preserved: Cancelling order... stays Ignored.
        assertEquals(BazaarChatEvent.Ignored, BazaarChatParser.parse("[Bazaar] Cancelling order..."))

        val already = BazaarChatParser.parse("[Bazaar] Apparently, this order is already cancelled! Weird!")
        assertTrue(already is BazaarChatEvent.AlreadyCancelled, "Expected AlreadyCancelled, got $already")
        assertTrue(BazaarChatParser.shouldForwardToEngine("[Bazaar] Apparently, this order is already cancelled! Weird!"))
    }

    @Test
    fun `62 slow 4_4s cancel holds in ORDER_OPTIONS, screen=null, and MANAGE_ORDERS without double-cancel and releases on Cancelled`() {
        var nowMs = 100_000L
        var reverted = 0.0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 0L },
            minOrderAgeBeforeCancelSecProvider = { 0L },
            marketTopPriceProvider = { side, _ -> if (side == "BUY") 1_200.0 else 1_500.0 },
            onTradeVolumeReverted = { reverted += it },
        )
        val order = buyOrderEntry(slotIndex = 10, itemName = "Enchanted Diamond", amount = 100, price = 1_000.0)
        engine.orderTracker.recordOrderPlaced(
            side = "BUY",
            itemName = "Enchanted Diamond",
            expectedPrice = 1_000.0,
            quantity = 100,
            nowMs = nowMs - 120_000L,
            recordedVolumeCoins = 100_000.0,
            recordedVolumeUtcDate = utcDate(nowMs),
        )
        engine.startSellThemOff()

        // 1. Manage Orders opens -> clicks BUY order to open Order options (SELL_THEM_OFF unlists BUYs).
        val manage = manageOrdersScreen(containerId = 21, orders = listOf(order))
        val openOpts = engine.tick(manage, false)
        assertTrue(openOpts is AutomationAction.ClickSlot && openOpts.slotIndex == 10, "Expected open order options, got $openOpts")

        // 2. Order options opens -> clicks Cancel (slot 13).
        nowMs += 100L
        val opts = orderOptionsScreen(containerId = 22)
        val clickCancel = engine.tick(opts, false)
        assertTrue(clickCancel is AutomationAction.ClickSlot && clickCancel.slotIndex == 13, "Expected Cancel click, got $clickCancel")

        // 3. Server acknowledges `[Bazaar] Cancelling order...`.
        nowMs += 100L
        engine.onChatMessage("[Bazaar] Cancelling order...")

        // 4. Past normal ORDER_TRANSACTION_DELAY_MS (1.1s), still at t+2.0s:
        //    - ORDER_OPTIONS must HOLD (must NOT click Back to Manage Orders prematurely)
        nowMs += 1_900L
        assertEquals(AutomationAction.None, engine.tick(opts, false), "ORDER_OPTIONS must hold during slow cancel")

        //    - screen==null at t+3.0s must HOLD (must NOT spam /bz mid-cancel)
        nowMs += 1_000L
        assertEquals(AutomationAction.None, engine.tick(null, false), "screen==null must hold during slow cancel")

        //    - Stale MANAGE_ORDERS still showing the order at t+4.0s must HOLD (must NOT double-click slot 10!)
        nowMs += 1_000L
        assertEquals(AutomationAction.None, engine.tick(manage, false), "Stale MANAGE_ORDERS must hold during slow cancel")

        // 5. At t+4.4s `[Bazaar] Cancelled! Refunded 100,000 coins from cancelling Buy Order!` arrives -> reverts volume & releases hold!
        nowMs += 400L
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 100,000 coins from cancelling Buy Order!")
        assertEquals(100_000.0, reverted, 1e-6, "Late BuyCancelled must revert tracked daily volume")

        // Next tick on ORDER_OPTIONS now cleanly clicks Back to Manage Orders (hold released!).
        nowMs += 50L
        val backAction = engine.tick(opts, false)
        assertTrue(backAction is AutomationAction.ClickSlot && backAction.slotIndex == 22, "Hold must release immediately after BuyCancelled, got $backAction")
    }

    @Test
    fun `62 AlreadyCancelled preserves pendingCancelConfirmation for delayed BuyCancelled and forces Manage Orders refresh`() {
        var nowMs = 200_000L
        var reverted = 0.0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            onTradeVolumeReverted = { reverted += it },
        )
        val order = buyOrderEntry(slotIndex = 10, itemName = "Enchanted Gold", amount = 50, price = 2_000.0)
        engine.orderTracker.recordOrderPlaced(
            side = "BUY",
            itemName = "Enchanted Gold",
            expectedPrice = 2_000.0,
            quantity = 50,
            nowMs = nowMs - 60_000L,
            recordedVolumeCoins = 100_000.0,
            recordedVolumeUtcDate = utcDate(nowMs),
        )
        engine.startSellThemOff()

        val manage = manageOrdersScreen(containerId = 31, orders = listOf(order))
        val opts = orderOptionsScreen(containerId = 32)
        assertTrue(engine.tick(manage, false) is AutomationAction.ClickSlot)
        nowMs += 100L
        assertTrue(engine.tick(opts, false) is AutomationAction.ClickSlot)

        // Move past ORDER_TRANSACTION_DELAY_MS and observe stale MANAGE_ORDERS.
        nowMs += 1_500L
        engine.onChatMessage("[Bazaar] Cancelling order...")
        assertEquals(AutomationAction.None, engine.tick(manage, false))

        // At t+4.0s Hypixel sends `Apparently, this order is already cancelled! Weird!` ~400ms BEFORE `Cancelled!`.
        nowMs += 2_500L
        engine.onChatMessage("[Bazaar] Apparently, this order is already cancelled! Weird!")
        assertEquals(0.0, reverted, 1e-6, "AlreadyCancelled alone must NOT finalize or clear pendingCancelConfirmation")
        // Still holds briefly waiting for delayed Cancelled! instead of double-cancelling.
        assertEquals(AutomationAction.None, engine.tick(manage, false))

        // 400ms later `[Bazaar] Cancelled! Refunded 100,000 coins...` arrives -> reverts volume & finalizes!
        nowMs += 400L
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 100,000 coins from cancelling Buy Order!")
        assertEquals(100_000.0, reverted, 1e-6, "Delayed BuyCancelled after AlreadyCancelled must still revert daily volume")

        // Next tick on stale MANAGE_ORDERS clicks Go Back (slot 31) to force a fresh Manage Orders snapshot!
        nowMs += 50L
        val refreshAction = engine.tick(manage, false)
        assertTrue(refreshAction is AutomationAction.ClickSlot && refreshAction.slotIndex == 31, "Expected forced Go Back refresh after AlreadyCancelled, got $refreshAction")

        // Also verify AlreadyCancelled uses the shorter 1.5s timeout when no Cancelled! ever arrives.
        val engineShort = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )
        engineShort.startSellThemOff()
        engineShort.tick(manage, false)
        nowMs += 100L
        engineShort.tick(opts, false)
        nowMs += 1_500L
        engineShort.onChatMessage("[Bazaar] Apparently, this order is already cancelled! Weird!")
        assertEquals(AutomationAction.None, engineShort.tick(manage, false))
        nowMs += BazaarAutomationEngine.ALREADY_CANCELLED_WAIT_TIMEOUT_MS
        val shortRefresh = engineShort.tick(manage, false)
        assertTrue(shortRefresh is AutomationAction.ClickSlot && shortRefresh.slotIndex == 31, "AlreadyCancelled must time out at 1.5s and force refresh, got $shortRefresh")
    }

    @Test
    fun `62 GoodsToClaim and ServerTooLaggy release hold early while ServerTooLaggy keeps pendingCancelConfirmation for late BuyCancelled`() {
        var nowMs = 300_000L
        var reverted = 0.0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            onTradeVolumeReverted = { reverted += it },
        )
        val order = buyOrderEntry(slotIndex = 10, itemName = "Enchanted Emerald", amount = 40, price = 1_500.0)
        engine.orderTracker.recordOrderPlaced(
            side = "BUY",
            itemName = "Enchanted Emerald",
            expectedPrice = 1_500.0,
            quantity = 40,
            nowMs = nowMs - 60_000L,
            recordedVolumeCoins = 60_000.0,
            recordedVolumeUtcDate = utcDate(nowMs),
        )
        engine.startSellThemOff()

        val manage = manageOrdersScreen(containerId = 41, orders = listOf(order))
        val opts = orderOptionsScreen(containerId = 42)
        engine.tick(manage, false)
        nowMs += 100L
        engine.tick(opts, false)
        nowMs += 100L
        engine.onChatMessage("[Bazaar] Cancelling order...")

        // Past ORDER_TRANSACTION_DELAY_MS -> hold active.
        nowMs += 1_500L
        assertEquals(AutomationAction.None, engine.tick(opts, false))

        // ServerTooLaggy pauses engine and releases hold, but MUST preserve pendingCancelConfirmation!
        engine.onChatMessage("[Bazaar] This server is too laggy to use the Bazaar, sorry!")
        assertTrue(engine.isPaused())

        // Delayed BuyCancelled arriving right after ServerTooLaggy STILL reverts tracked daily volume!
        nowMs += 500L
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 60,000 coins from cancelling Buy Order!")
        assertEquals(60_000.0, reverted, 1e-6, "Late BuyCancelled after ServerTooLaggy must still revert daily volume")

        // Separate check: full GoodsToClaim -> Back -> Claim -> Reopen -> Cancel remainder flow must NOT re-stall for 5.5s (S1).
        val engine2 = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )
        engine2.startSellThemOff()
        engine2.tick(manage, false)
        nowMs += 100L
        engine2.tick(opts, false)
        nowMs += 100L
        engine2.onChatMessage("[Bazaar] Cancelling order...")
        nowMs += 1_500L
        assertEquals(AutomationAction.None, engine2.tick(opts, false))
        engine2.onChatMessage("[Bazaar] You have goods to claim on this order!")
        val backToClaim = engine2.tick(opts, false)
        assertTrue(backToClaim is AutomationAction.ClickSlot && backToClaim.slotIndex == 22, "GoodsToClaim must release hold immediately to back out and claim, got $backToClaim")
        // Manage Orders clicks the order to claim goods.
        nowMs += 100L
        val claimGoods = engine2.tick(manage, false)
        assertTrue(claimGoods is AutomationAction.ClickSlot && claimGoods.slotIndex == 10, "Expected claim click on Manage Orders, got $claimGoods")
        // Right after ORDER_TRANSACTION_DELAY_MS (1.2s, well under 5.5s), order has no claimable goods left -> must immediately reopen ORDER_OPTIONS without 5.5s stall!
        nowMs += 1_200L
        val reopenForCancel = engine2.tick(manage, false)
        assertTrue(reopenForCancel is AutomationAction.ClickSlot && reopenForCancel.slotIndex == 10, "Must immediately reopen ORDER_OPTIONS after claiming goods (no 5.5s re-hold), got $reopenForCancel")

        // S6: Order that fully fills during cancel -> GoodsToClaim -> Claim -> disappears -> ZERO false CANCELLED journal event!
        val engineFullFill = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )
        engineFullFill.orderJournal.recordPlaced("BUY", "Enchanted Emerald", 40, 1_500.0, nowMs - 60_000L)
        engineFullFill.startSellThemOff()
        engineFullFill.tick(manage, false)
        nowMs += 100L
        engineFullFill.tick(opts, false)
        nowMs += 1_200L
        engineFullFill.onChatMessage("[Bazaar] You have goods to claim on this order!")
        assertTrue(engineFullFill.tick(opts, false) is AutomationAction.ClickSlot) // Back
        nowMs += 100L
        assertTrue(engineFullFill.tick(manage, false) is AutomationAction.ClickSlot) // Claim filled goods
        nowMs += 1_200L
        engineFullFill.onChatMessage("[Bazaar] Claimed 40x Enchanted Emerald worth 60,000 coins bought for 1,500 each!")
        val emptyAfterClaim = manageOrdersScreen(containerId = 43, orders = emptyList())
        engineFullFill.tick(emptyAfterClaim, false)
        assertTrue(
            engineFullFill.orderJournal.recentEventsSnapshot().none { it.type.name == "CANCELLED" },
            "Order that fully filled during cancel and was claimed must NOT record a false CANCELLED journal event",
        )

        // S7: Cancel click with NO chat reply at all expires at 5.5s -> forces refresh -> discards stale confirmation on fresh screen!
        val engineSilent = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )
        engineSilent.orderJournal.recordPlaced("BUY", "Enchanted Emerald", 40, 1_500.0, nowMs - 60_000L)
        engineSilent.startAutoFlipPortfolio { emptyList() }
        engineSilent.startSellThemOff()
        engineSilent.tick(manage, false)
        nowMs += 100L
        engineSilent.tick(opts, false) // silent cancel click: no CancellingProgress, no AlreadyCancelled, no Cancelled!
        nowMs += BazaarAutomationEngine.CANCEL_CHAT_WAIT_TIMEOUT_MS + 100L
        val silentRefresh = engineSilent.tick(manage, false)
        assertTrue(silentRefresh is AutomationAction.ClickSlot && silentRefresh.slotIndex == 31, "Silent cancel must time out at 5.5s and refresh Manage Orders, got $silentRefresh")
    }

    @Test
    fun `62 ServerTooLaggy discards stale cancel confirmation on post-recovery Manage Orders if order is still live and clears goods latch (M1)`() {
        var nowMs = 350_000L
        var reverted = 0.0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            onTradeVolumeReverted = { reverted += it },
        )
        val order = buyOrderEntry(slotIndex = 10, itemName = "Enchanted Lapis", amount = 50, price = 1_000.0)
        engine.orderTracker.recordOrderPlaced(
            side = "BUY",
            itemName = "Enchanted Lapis",
            expectedPrice = 1_000.0,
            quantity = 50,
            nowMs = nowMs - 60_000L,
            recordedVolumeCoins = 50_000.0,
            recordedVolumeUtcDate = utcDate(nowMs),
        )
        engine.orderJournal.recordPlaced("BUY", "Enchanted Lapis", 50, 1_000.0, nowMs - 60_000L)
        engine.startAutoFlipPortfolio { emptyList() }
        // Force SELL_THEM_OFF just to drive cancel click cleanly, then inspect post-recovery live order.
        engine.startSellThemOff()

        val manageLive = manageOrdersScreen(containerId = 61, orders = listOf(order))
        val opts = orderOptionsScreen(containerId = 62)
        engine.tick(manageLive, false)
        nowMs += 100L
        engine.tick(opts, false)
        nowMs += 100L
        engine.onChatMessage("[Bazaar] You have goods to claim on this order!")
        // ServerTooLaggy hits while blockedByGoodsToClaim is true!
        engine.onChatMessage("[Bazaar] This server is too laggy to use the Bazaar, sorry!")
        assertTrue(engine.isPaused())

        // Recover and resume; fresh Manage Orders still shows the order as live (lag rejected the cancel!).
        nowMs += 10_000L
        engine.resumeFromRecovery()
        // First loaded Manage Orders sees the order still present -> discards stale pendingCancelConfirmation & blockedByGoodsToClaim.
        val openAfterRecovery = engine.tick(manageLive, false)
        assertTrue(openAfterRecovery is AutomationAction.ClickSlot && openAfterRecovery.slotIndex == 10)
        // Opening ORDER_OPTIONS must click Cancel (slot 13), NOT bounce Back in an infinite loop from stale blockedByGoodsToClaim!
        nowMs += 100L
        val cancelAfterRecovery = engine.tick(opts, false)
        assertTrue(cancelAfterRecovery is AutomationAction.ClickSlot && cancelAfterRecovery.slotIndex == 13, "Stale blockedByGoodsToClaim must be cleared on recovery, got $cancelAfterRecovery")

        // Second check (M1 core): AUTO_FLIP recovers with order still live -> price recovers -> order later FILLS & is claimed -> ZERO false cancel!
        val engineAuto = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 0L },
            minOrderAgeBeforeCancelSecProvider = { 0L },
            marketTopPriceProvider = { side, _ -> if (side == "BUY") 1_200.0 else 1_500.0 },
            onTradeVolumeReverted = { reverted += it },
        )
        engineAuto.orderTracker.recordOrderPlaced(
            side = "BUY",
            itemName = "Enchanted Lapis",
            expectedPrice = 1_000.0,
            quantity = 50,
            nowMs = nowMs - 120_000L,
            recordedVolumeCoins = 50_000.0,
            recordedVolumeUtcDate = utcDate(nowMs),
        )
        engineAuto.orderJournal.recordPlaced("BUY", "Enchanted Lapis", 50, 1_000.0, nowMs - 120_000L)
        engineAuto.startAutoFlipPortfolio { emptyList() }
        engineAuto.tick(manageLive, false) // clicks outbid order
        nowMs += 100L
        engineAuto.tick(opts, false) // clicks Cancel
        nowMs += 100L
        engineAuto.onChatMessage("[Bazaar] This server is too laggy to use the Bazaar, sorry!")

        // Recover when order is now FILLED (or still live and then fills) -> must NEVER emit a false CANCELLED event!
        nowMs += 10_000L
        engineAuto.resumeFromRecovery()
        val filledManage = manageOrdersScreen(containerId = 63, orders = listOf(order.copy(filledAmount = 50, isFilled = true)))
        val claimFilled = engineAuto.tick(filledManage, false)
        assertTrue(claimFilled is AutomationAction.ClickSlot && claimFilled.slotIndex == 10, "Should claim filled order, got $claimFilled")
        nowMs += 100L
        engineAuto.onChatMessage("[Bazaar] Claimed 50x Enchanted Lapis worth 50,000 coins bought for 1,000 each!")
        val emptyManage = manageOrdersScreen(containerId = 64, orders = emptyList())
        nowMs += 1_200L
        engineAuto.tick(emptyManage, false)
        assertEquals(0.0, reverted, 1e-6, "Filled order claimed after lag recovery must NOT revert volume as cancelled")
        assertTrue(
            engineAuto.orderJournal.recentEventsSnapshot().none { it.type.name == "CANCELLED" },
            "Filled order after lag recovery must NOT record a false CANCELLED journal event",
        )
    }

    @Test
    fun `62 slow cancel hold times out at 5_5s on all screens, signature matching prevents wrong-sibling finalize, and late SellCancelled avoids double-journal`() {
        var nowMs = 400_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )
        // Two BUY orders on same item at DIFFERENT prices (500.0 vs 499.0) -> S3 signature safety!
        val order500 = buyOrderEntry(slotIndex = 10, itemName = "Enchanted Iron", amount = 64, price = 500.0)
        val order499 = buyOrderEntry(slotIndex = 11, itemName = "Enchanted Iron", amount = 64, price = 499.0)
        engine.startSellThemOff()

        val manageTwo = manageOrdersScreen(containerId = 51, orders = listOf(order500, order499))
        val opts = orderOptionsScreen(containerId = 52)
        engine.tick(manageTwo, false) // selects slot 10 (order500)
        nowMs += 100L
        engine.tick(opts, false) // clicks Cancel on order500
        nowMs += 100L
        engine.onChatMessage("[Bazaar] Cancelling order...")

        // If the OTHER sibling (order499) disappears while order500 is still present -> must KEEP holding (must NOT falsely finalize order500)!
        nowMs += 1_500L
        val manageOnly500 = manageOrdersScreen(containerId = 53, orders = listOf(order500))
        assertEquals(AutomationAction.None, engine.tick(manageOnly500, false), "Disappearance of different-price sibling must NOT finalize cancelled order500")

        // When order500 actually disappears (only order499 remains) -> finalizes immediately and moves to order499!
        nowMs += 500L
        val manageOnly499 = manageOrdersScreen(containerId = 54, orders = listOf(order499))
        val nextAction = engine.tick(manageOnly499, false)
        assertTrue(
            nextAction is AutomationAction.ClickSlot && nextAction.slotIndex == 11,
            "Disappearance of matching signature order500 must finalize and move to order499, got $nextAction",
        )

        // Verify 5.5s timeout on MANAGE_ORDERS forces Go Back refresh (slot 31).
        nowMs += 100L
        engine.tick(opts, false)
        nowMs += 100L
        engine.onChatMessage("[Bazaar] Cancelling order...")
        nowMs += 2_000L
        assertEquals(AutomationAction.None, engine.tick(manageOnly499, false))
        nowMs += BazaarAutomationEngine.CANCEL_CHAT_WAIT_TIMEOUT_MS
        val timedOutManage = engine.tick(manageOnly499, false)
        assertTrue(
            timedOutManage is AutomationAction.ClickSlot && timedOutManage.slotIndex == 31,
            "After 5.5s timeout on stale MANAGE_ORDERS, expected Go Back refresh (slot 31), got $timedOutManage",
        )

        // Verify 5.5s timeout on ORDER_OPTIONS clicks Back (slot 22) and on screen==null reopens /bz.
        val engineTimeoutOpts = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 0L }, thinkPauseEnabledProvider = { false })
        engineTimeoutOpts.startSellThemOff()
        engineTimeoutOpts.tick(manageOnly499, false)
        nowMs += 100L
        engineTimeoutOpts.tick(opts, false)
        nowMs += 100L
        engineTimeoutOpts.onChatMessage("[Bazaar] Cancelling order...")
        nowMs += 1_500L
        assertEquals(AutomationAction.None, engineTimeoutOpts.tick(opts, false))
        nowMs += BazaarAutomationEngine.CANCEL_CHAT_WAIT_TIMEOUT_MS
        val timedOutOpts = engineTimeoutOpts.tick(opts, false)
        assertTrue(timedOutOpts is AutomationAction.ClickSlot && timedOutOpts.slotIndex == 22, "ORDER_OPTIONS timeout must click Back, got $timedOutOpts")

        val engineTimeoutNull = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 0L }, thinkPauseEnabledProvider = { false })
        engineTimeoutNull.startSellThemOff()
        engineTimeoutNull.tick(manageOnly499, false)
        nowMs += 100L
        engineTimeoutNull.tick(opts, false)
        nowMs += 100L
        engineTimeoutNull.onChatMessage("[Bazaar] Cancelling order...")
        nowMs += 1_500L
        assertEquals(AutomationAction.None, engineTimeoutNull.tick(null, false))
        nowMs += BazaarAutomationEngine.CANCEL_CHAT_WAIT_TIMEOUT_MS
        val timedOutNull = engineTimeoutNull.tick(null, false)
        assertTrue(timedOutNull is AutomationAction.SendCommand && timedOutNull.command == "bz", "screen==null timeout must reopen /bz, got $timedOutNull")

        // S2: Two identical SELL siblings -> screen updates 2->1 BEFORE late SellCancelled chat arrives ->
        // must NOT double-journal CANCELLED and must preserve surviving sibling's escrowed units!
        var sellReverted = 0.0
        val engineSell = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 0L },
            minOrderAgeBeforeCancelSecProvider = { 0L },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 900.0 else 800.0 },
            onTradeVolumeReverted = { sellReverted += it },
        )
        val sell1 = ActiveOrderEntry(10, "SELL", "Enchanted Coal", 64, 0, 1_000.0, false, "SELL Enchanted Coal", emptyList())
        val sell2 = ActiveOrderEntry(11, "SELL", "Enchanted Coal", 64, 0, 1_000.0, false, "SELL Enchanted Coal", emptyList())
        engineSell.orderTracker.recordOrderPlaced(
            side = "SELL",
            itemName = "Enchanted Coal",
            expectedPrice = 1_000.0,
            quantity = 64,
            nowMs = nowMs - 120_000L,
            recordedVolumeCoins = 64_000.0,
            recordedVolumeUtcDate = utcDate(nowMs),
        )
        engineSell.startAutoFlipPortfolio { emptyList() }
        val manageSellTwo = manageOrdersScreen(containerId = 71, orders = listOf(sell1, sell2))
        engineSell.tick(manageSellTwo, false) // clicks slot 10 (outbid SELL)
        nowMs += 100L
        engineSell.tick(opts, false) // clicks Cancel
        nowMs += 1_500L
        // Screen updates 2->1 BEFORE SellCancelled chat!
        val manageSellOne = manageOrdersScreen(containerId = 72, orders = listOf(sell2))
        engineSell.tick(manageSellOne, false)
        assertEquals(64L, engineSell.activeEscrowedSellQuantity("Enchanted Coal"), "Surviving sibling escrow must remain 64")
        val cancelsBeforeChat = engineSell.orderJournal.recentEventsSnapshot().count { it.type.name == "CANCELLED" }
        assertEquals(1, cancelsBeforeChat)

        // Now late SellCancelled arrives -> reverts volume, does NOT double-journal, and does NOT subtract surviving sibling's 64 escrow!
        nowMs += 200L
        engineSell.onChatMessage("[Bazaar] Cancelled! Refunded 64x Enchanted Coal from cancelling Sell Offer!")
        assertEquals(64_000.0, sellReverted, 1e-6, "Late SellCancelled must still revert daily volume via recentCancelledVolumes")
        assertEquals(1, engineSell.orderJournal.recentEventsSnapshot().count { it.type.name == "CANCELLED" }, "Late SellCancelled after screen-finalize must NOT write a second CANCELLED event")
        assertEquals(64L, engineSell.activeEscrowedSellQuantity("Enchanted Coal"), "Late SellCancelled must NOT subtract surviving sibling's escrow")
    }

    @Test
    fun `62 ModernSettingsScreen sellHeadroomWarning clamps to tierMax, puts action first, and slotHeadroomStatusLine updates cleanly`() {
        val base = AppConfig()
        // NONE tier (14 max, 3 reserved -> safeCeiling 11)
        assertNull(ModernSettingsScreen.sellHeadroomWarning(base.copy(orders = base.orders.copy(dynamicSlotScalingEnabled = false, maxActiveOrders = 11))))
        val none12 = ModernSettingsScreen.sellHeadroomWarning(base.copy(orders = base.orders.copy(dynamicSlotScalingEnabled = false, maxActiveOrders = 12)))
        assertNotNull(none12)
        assertTrue(none12!!.startsWith("Tip: Use <=11") && none12.contains("12/14") && none12.contains("2 SELL slot"))
        val none28 = ModernSettingsScreen.sellHeadroomWarning(base.copy(orders = base.orders.copy(dynamicSlotScalingEnabled = false, maxActiveOrders = 28)))
        assertNotNull(none28)
        assertTrue(none28!!.contains("14/14") && none28.contains("0 SELL slots"), "Values above tier cap must clamp to 14/14, got $none28")

        // TIER_1 (21 max, 4 reserved -> safeCeiling 17)
        val t1 = base.copy(general = base.general.copy(bazaarFlipperUpgrade = BazaarTaxTier.TIER_1))
        assertNull(ModernSettingsScreen.sellHeadroomWarning(t1.copy(orders = t1.orders.copy(dynamicSlotScalingEnabled = false, maxActiveOrders = 17))))
        assertNotNull(ModernSettingsScreen.sellHeadroomWarning(t1.copy(orders = t1.orders.copy(dynamicSlotScalingEnabled = false, maxActiveOrders = 18))))

        // TIER_2 (28 max, 4 reserved -> safeCeiling 24)
        val t2 = base.copy(general = base.general.copy(bazaarFlipperUpgrade = BazaarTaxTier.TIER_2))
        assertNull(ModernSettingsScreen.sellHeadroomWarning(t2.copy(orders = t2.orders.copy(dynamicSlotScalingEnabled = false, maxActiveOrders = 24))))
        assertNotNull(ModernSettingsScreen.sellHeadroomWarning(t2.copy(orders = t2.orders.copy(dynamicSlotScalingEnabled = false, maxActiveOrders = 25))))

        // When Dynamic Slot Scaling is ON, headroom is enforced automatically -> no warning.
        assertNull(ModernSettingsScreen.sellHeadroomWarning(base.copy(orders = base.orders.copy(dynamicSlotScalingEnabled = true, maxActiveOrders = 14))))

        // Live persistent status line flips cleanly between non-warning and warning across threshold.
        val (safeText, safeWarn) = ModernSettingsScreen.slotHeadroomStatusLine(base.copy(orders = base.orders.copy(dynamicSlotScalingEnabled = false, maxActiveOrders = 10)))
        assertFalse(safeWarn)
        assertTrue(safeText.contains("10/14"))
        val (warnText, isWarn) = ModernSettingsScreen.slotHeadroomStatusLine(base.copy(orders = base.orders.copy(dynamicSlotScalingEnabled = false, maxActiveOrders = 14)))
        assertTrue(isWarn)
        assertTrue(warnText.contains("0 SELL slots"))
        val (dynText, dynWarn) = ModernSettingsScreen.slotHeadroomStatusLine(base.copy(orders = base.orders.copy(dynamicSlotScalingEnabled = true, maxActiveOrders = 14)))
        assertFalse(dynWarn)
        assertTrue(dynText.contains("Dynamic scaling active"))
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `52 and 72 Hide HUD When Idle defaults ON, migrates v16 to v17, keeps HUD visible in No-Render and Bazaar menus while running`() {
        val defaults = AppConfig()
        assertTrue(defaults.hud.hideWhenIdle, "hud.hideWhenIdle must default to true (#72)")
        assertTrue(AppConfig.CURRENT_SCHEMA_VERSION >= 17)

        // Schema v16 configs migrate to current schema with hideWhenIdle=true.
        val v16HudJson = """{"schemaVersion":16,"hud":{"enabled":true,"hideWhenIdle":false}}"""
        val (migratedV16, warnings) = ConfigStore.decodeResilient(v16HudJson, "v16-hud.json")
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, migratedV16.schemaVersion)
        assertTrue(migratedV16.hud.hideWhenIdle, "v16->v17 migration should enable hideWhenIdle by default")
        assertTrue(warnings.any { it.contains("v16->v17") })

        // Explicit v17 config with hideWhenIdle=false is respected.
        val explicitV17Json = """{"schemaVersion":17,"hud":{"enabled":true,"hideWhenIdle":false}}"""
        val (decodedV17, _) = ConfigStore.decodeResilient(explicitV17Json, "v17-hud.json")
        assertFalse(decodedV17.hud.hideWhenIdle)

        // SettingRegistry exposes hud.hideWhenIdle in Simple Mode under HUD category & enabledWhen hud.enabled.
        val spec = SettingRegistry.byId("hud.hideWhenIdle") as? SettingSpec<Boolean>
        assertNotNull(spec, "hud.hideWhenIdle must be registered in SettingRegistry")
        assertEquals(SettingCategory.HUD, spec!!.category)
        assertFalse(spec.advancedOnly, "hud.hideWhenIdle should be visible in Simple Mode")
        assertTrue(spec.enabledWhen(defaults))
        assertFalse(spec.enabledWhen(defaults.copy(hud = defaults.hud.copy(enabled = false))))

        val simpleHudIds = SettingsSession(defaults).visibleSpecs(SettingCategory.HUD).map { it.id }
        assertTrue("hud.hideWhenIdle" in simpleHudIds)

        val disabledCfg = spec.setter(defaults, false)
        assertFalse(disabledCfg.hud.hideWhenIdle)

        // FlipHudOverlay.shouldRenderOverlay behavior across idle, active, menu, and No-Render states.
        val hudDefault = HudLayoutConfig(enabled = true, hideWhenIdle = true, hideInF1 = true, hideInF3 = true, hideInMenus = false)
        assertFalse(
            FlipHudOverlay.shouldRenderOverlay(hudDefault, isHudHidden = false, isDebugScreenShown = false, hasOpenScreen = false, isAutomationRunning = false),
            "HUD must hide when hideWhenIdle=true and automation is IDLE",
        )
        assertTrue(
            FlipHudOverlay.shouldRenderOverlay(hudDefault, isHudHidden = false, isDebugScreenShown = false, hasOpenScreen = false, isAutomationRunning = true),
            "HUD must render when hideWhenIdle=true and automation is running",
        )
        assertTrue(
            FlipHudOverlay.shouldRenderOverlay(hudDefault, isHudHidden = false, isDebugScreenShown = false, hasOpenScreen = true, isAutomationRunning = true),
            "HUD must stay visible during No-Render and open Bazaar menus while automation is running",
        )
        assertFalse(
            FlipHudOverlay.shouldRenderOverlay(hudDefault.copy(hideInMenus = true), isHudHidden = false, isDebugScreenShown = false, hasOpenScreen = true, isAutomationRunning = true),
            "hideInMenus=true must still suppress HUD when a screen is open",
        )
        assertFalse(
            FlipHudOverlay.shouldRenderOverlay(hudDefault, isHudHidden = true, isDebugScreenShown = false, hasOpenScreen = false, isAutomationRunning = true),
            "F1 hide must still apply when running",
        )

        // Container overlay routing and container-bounds overlap filtering (#72)
        assertTrue(FlipHudOverlay.shouldUseContainerOverlay(true, isAutomationRunning = true, isAutomationPaused = false, isNoRenderSuppressed = false))
        assertTrue(FlipHudOverlay.shouldUseContainerOverlay(true, isAutomationRunning = false, isAutomationPaused = false, isNoRenderSuppressed = true))
        assertFalse(FlipHudOverlay.shouldUseContainerOverlay(true, isAutomationRunning = true, isAutomationPaused = true, isNoRenderSuppressed = false))
        assertFalse(FlipHudOverlay.shouldUseContainerOverlay(false, isAutomationRunning = true, isAutomationPaused = false, isNoRenderSuppressed = true))

        val dummyEl = com.bazaarflipper.config.model.HudElementConfig()
        fun box(id: com.bazaarflipper.ui.HudBoxId, x: Int, y: Int, w: Int, h: Int) =
            com.bazaarflipper.ui.HudBoxRenderData(id, w, h, emptyList(), dummyEl, com.bazaarflipper.ui.hud.HudRect(x, y, w, h))

        // At 960x540 (1080p GUI scale 2), all 4 corner boxes sit cleanly outside the centered chest.
        val chest960 = FlipHudOverlay.containerExclusionRect(960, 540, isSignScreen = false)
        val boxes960 = listOf(
            box(com.bazaarflipper.ui.HudBoxId.STATUS_FLIPS, 8, 8, 236, 85),
            box(com.bazaarflipper.ui.HudBoxId.ACTIVE_ORDERS, 8, 460, 190, 72),
            box(com.bazaarflipper.ui.HudBoxId.SESSION_PROFIT, 750, 442, 202, 90),
            box(com.bazaarflipper.ui.HudBoxId.DATA_AGE, 790, 8, 162, 46),
        )
        assertEquals(4, FlipHudOverlay.filterNonOverlappingBoxes(boxes960, chest960).size)

        // At 480x270 (1080p GUI scale 4), boxes intersecting the chest are filtered out so zero slots are covered.
        val chest480 = FlipHudOverlay.containerExclusionRect(480, 270, isSignScreen = false)
        val boxes480 = listOf(
            box(com.bazaarflipper.ui.HudBoxId.STATUS_FLIPS, 8, 8, 236, 85), // overlaps chest (x=148..332, y=22..248)
            box(com.bazaarflipper.ui.HudBoxId.DATA_AGE, 340, 8, 132, 46),   // clears chest (x=340 >= 332)
        )
        val filtered480 = FlipHudOverlay.filterNonOverlappingBoxes(boxes480, chest480)
        assertEquals(listOf(com.bazaarflipper.ui.HudBoxId.DATA_AGE), filtered480.map { it.id })

        // NoRenderOverlay fallback helper: returns false if every HUD box is hidden.
        val allHidden = hudDefault.copy(
            topFlips = hudDefault.topFlips.copy(visible = false),
            activeOrders = hudDefault.activeOrders.copy(visible = false),
            sessionProfit = hudDefault.sessionProfit.copy(visible = false),
            dataAge = hudDefault.dataAge.copy(visible = false),
        )
        assertTrue(FlipHudOverlay.hasAnyVisibleActiveBox(hudDefault))
        assertFalse(FlipHudOverlay.hasAnyVisibleActiveBox(allHidden))

        val hudAlwaysShow = HudLayoutConfig(enabled = true, hideWhenIdle = false)
        assertTrue(
            FlipHudOverlay.shouldRenderOverlay(hudAlwaysShow, isHudHidden = false, isDebugScreenShown = false, hasOpenScreen = false, isAutomationRunning = false),
            "HUD must remain visible when hideWhenIdle=false even while IDLE",
        )
    }

    @Test
    fun `72 session runtime formatting and profit tracker reset preserve open positions and daily limit`() {
        assertEquals("0s", FlipHudOverlay.formatDuration(0.0))
        assertEquals("0s", FlipHudOverlay.formatDuration(-10.0))
        assertEquals("0s", FlipHudOverlay.formatDuration(Double.NaN))
        assertEquals("45s", FlipHudOverlay.formatDuration(45.9))
        assertEquals("1m 00s", FlipHudOverlay.formatDuration(60.0))
        assertEquals("12m 34s", FlipHudOverlay.formatDuration(754.2))
        assertEquals("1h 01m 01s", FlipHudOverlay.formatDuration(3661.0))

        var fakeNow = 1_700_000_000_000L
        val ledger = com.bazaarflipper.profit.RealizedProfitLedger(clockMs = { fakeNow })
        ledger.onAutoFlipStarted(fakeNow)
        ledger.recordBuyFill("Summoning Eye", 10, 1_000_000.0, fakeNow)
        fakeNow += 300_000L // +5m
        ledger.recordSellFill("Summoning Eye", 4, 1_200_000.0, taxRate = 0.01, nowMs = fakeNow)

        val beforeReset = ledger.snapshot(dailyLimitCoins = 10_000_000_000.0)
        assertTrue(beforeReset.sessionRealizedProfit > 0.0)
        assertEquals(300.0, beforeReset.activeRunSeconds, 0.01)
        assertTrue(beforeReset.dailyVolumeUsedCoins > 0.0)
        assertEquals(1, ledger.openPositionCount())
        assertTrue(ledger.sessionProfitSeries().size >= 2)

        // Reset session profit & runtime while active; preserve open positions & daily volume.
        ledger.startNewSession(fakeNow)
        ledger.onAutoFlipStarted(fakeNow)
        val rightAfterReset = ledger.snapshot(dailyLimitCoins = 10_000_000_000.0)
        assertEquals(0.0, rightAfterReset.sessionRealizedProfit, 0.01)
        assertEquals(0.0, rightAfterReset.activeRunSeconds, 0.01)
        assertEquals(listOf(0.0), ledger.sessionProfitSeries())
        assertEquals(1, ledger.openPositionCount(), "Open positions must be preserved across session reset")
        assertEquals(beforeReset.dailyVolumeUsedCoins, rightAfterReset.dailyVolumeUsedCoins, 0.01, "Daily Bazaar limit usage must be preserved")

        // Runtime continues ticking from 0s after reset while active.
        fakeNow += 95_000L
        assertEquals("1m 35s", FlipHudOverlay.formatDuration(ledger.activeRunSeconds(fakeNow)))
    }
}
