package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.AutomationMode
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarChatEvent
import com.bazaarflipper.client.BazaarChatParser
import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.OrderOutbidDetector
import com.bazaarflipper.client.OutbidStatus
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.TextSanitizer
import com.bazaarflipper.client.TrackedOrder
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.RiskAgreement
import com.bazaarflipper.config.RiskAgreementGate
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.ItemStackLimits
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.MarketSource
import com.bazaarflipper.market.OrderBookLevel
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

class V033ReliabilityAndEngineFixesTest {
    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") return Paths.get(resource.toURI())
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen =
        BazaarScreenClassifier.classify(
            ScreenCaptureCodec.fromJson(
                Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8),
            ),
        )

    private fun makeCandidate(
        itemId: String,
        displayName: String,
        entryBuyPrice: Double,
        exitSellPrice: Double,
        qty: Int,
        score: Double = 100_000.0,
    ): FlipCandidate {
        val net = exitSellPrice * 0.98875 - entryBuyPrice
        return FlipCandidate(
            itemId = itemId,
            displayName = displayName,
            buyOrderPrice = entryBuyPrice - 0.1,
            sellOfferPrice = exitSellPrice + 0.1,
            entryBuyPrice = entryBuyPrice,
            exitSellPrice = exitSellPrice,
            grossSpread = exitSellPrice - entryBuyPrice,
            taxRate = 0.01125,
            taxPerUnit = exitSellPrice * 0.01125,
            netProfitPerUnit = net,
            netMarginPercent = (net / entryBuyPrice) * 100.0,
            effectiveHourlyVolume = 1_000.0,
            volumeUnknown = false,
            buyOrderCount = 10,
            sellOrderCount = 10,
            recommendedQuantity = qty,
            capitalRequired = entryBuyPrice * qty,
            capitalVelocity = 2.0,
            estimatedTotalProfit = net * qty,
            estimatedProfitPerHour = net * qty * 2.0,
            score = score,
        )
    }

    private class StaticSource(override val sourceId: String, var snap: MarketSnapshot?) : MarketSource {
        override fun latestSnapshot(): MarketSnapshot? = snap
        override fun requestRefresh() {}
    }

    // --- Issue #48: Chat parsing, PUA stripping, debounced /bz recovery, click/claim lag guards ---

    @Test
    fun `48 BazaarChatParser strips trailing Go To Orders tags and handles new error and progress lines`() {
        val buyFill = BazaarChatParser.parse(
            "[Bazaar] Your Buy Order for 890x Enchanted Mithril was filled! [Go To Orders]",
        )
        assertEquals(BazaarChatEvent.OrderFilled("BUY", 890, "Enchanted Mithril"), buyFill)

        val sellFill = BazaarChatParser.parse(
            "[Bazaar] Your Sell Offer for 4x Summoning Eye was filled! [Go To Orders]",
        )
        assertEquals(BazaarChatEvent.OrderFilled("SELL", 4, "Summoning Eye"), sellFill)

        val maxOrders = BazaarChatParser.parse("[Bazaar] You reached your maximum of 14 Bazaar orders!")
        assertEquals(BazaarChatEvent.MaxOrdersReached(14), maxOrders)

        val nothing = BazaarChatParser.parse("[Bazaar] Somehow, there was nothing to claim!")
        assertTrue(nothing is BazaarChatEvent.ClaimError && nothing.nothingToClaim)

        val claimErr = BazaarChatParser.parse("[Bazaar] There was an error claiming that order!")
        assertTrue(claimErr is BazaarChatEvent.ClaimError && !claimErr.nothingToClaim)

        assertEquals(BazaarChatEvent.Ignored, BazaarChatParser.parse("[Bazaar] Claiming order..."))
        assertEquals(BazaarChatEvent.Ignored, BazaarChatParser.parse("[Bazaar] Claiming orders..."))
        assertTrue(BazaarChatParser.isClaimingProgress("[Bazaar] Claiming order..."))
        assertTrue(BazaarChatParser.isClaimingProgress("[Bazaar] Claiming orders..."))

        // Must be ignored (NOT treated as cooldown or unrecognized).
        assertEquals(BazaarChatEvent.Ignored, BazaarChatParser.parse("[Bazaar] Please try again later!"))
        assertEquals(BazaarChatEvent.Ignored, BazaarChatParser.parse("[Bazaar] Couldn't find any buyers for Gravel!"))
    }

    @Test
    fun `48 TextSanitizer strips PUA icons for sign search and direct command`() {
        val query = TextSanitizer.buildSignSearchQuery("\uE008 Fine Amethyst Gemstone")
        assertFalse(query.any { it.code in 0xE000..0xF8FF }, "Search query must strip PUA glyphs: '$query'")
        assertTrue(query.contains("Amethyst", ignoreCase = true), "Expected distinctive gemstone name in '$query'")

        val clean = TextSanitizer.stripPrivateUseIcons("\uE008 Fine Amethyst Gemstone")
        assertEquals("Fine Amethyst Gemstone", clean)
    }

    @Test
    fun `48 INSPECT_MANAGE debounces screen=NONE reopen at 1_5s and avoids mid-swap bz spam`() {
        var nowMs = 10_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            stuckTimeoutMs = 15_000L,
        )
        engine.startManageOrders()

        // Initial /bz sent while screen == null.
        val firstCmd = engine.tick(null, false)
        assertTrue(firstCmd is AutomationAction.SendCommand && firstCmd.command == "bz")

        // Main screen opens -> clicks Manage Orders, resets bzCommandSentAtMs to 0.
        nowMs += 400L
        val mainScreen = loadClassified("session-20261225-055812/002-bazaar-farming.json")
        val openClick = engine.tick(mainScreen, false)
        assertTrue(openClick is AutomationAction.ClickSlot)
        assertEquals(mainScreen.manageOrdersSlot, (openClick as AutomationAction.ClickSlot).slotIndex)

        // Screen unexpectedly closes (screen == null):
        // At +500ms and +1.2s (< 1.5s) -> must NOT send /bz yet!
        nowMs += 500L
        assertEquals(AutomationAction.None, engine.tick(null, false))
        nowMs += 700L
        assertEquals(AutomationAction.None, engine.tick(null, false))

        // At >= 1.5s of screen == null -> cleanly re-issues /bz instead of hanging to 15s stuck timeout!
        nowMs += 900L // 1,600ms since null started
        val recoverCmd = engine.tick(null, false)
        assertTrue(
            recoverCmd is AutomationAction.SendCommand && recoverCmd.command == "bz",
            "Expected debounced /bz recovery, got $recoverCmd",
        )
    }

    @Test
    fun `48 Open Manage Orders gives click 3 its full backoff wait before closing to reopen bz`() {
        var nowMs = 10_000L
        val mainScreen = loadClassified("session-20261225-055812/002-bazaar-farming.json")
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 410L },
            thinkPauseEnabledProvider = { false },
        )
        engine.startManageOrders()
        engine.tick(null, false) // /bz

        // 1st click fires immediately when main screen appears.
        nowMs += 500L
        val c1 = engine.tick(mainScreen, false)
        assertTrue(c1 is AutomationAction.ClickSlot && c1.slotIndex == mainScreen.manageOrdersSlot)

        // 500ms later on the same container -> MUST back off (no 410ms click spam!).
        nowMs += 500L
        assertEquals(AutomationAction.None, engine.tick(mainScreen, false))

        // After 1.2s wait -> 2nd click fires.
        nowMs += 800L
        val c2 = engine.tick(mainScreen, false)
        assertTrue(c2 is AutomationAction.ClickSlot && c2.slotIndex == mainScreen.manageOrdersSlot)

        // After 2.4s wait (2 * 1.2s) -> 3rd click fires.
        nowMs += 1_500L
        assertEquals(AutomationAction.None, engine.tick(mainScreen, false))
        nowMs += 1_000L
        val c3 = engine.tick(mainScreen, false)
        assertTrue(c3 is AutomationAction.ClickSlot && c3.slotIndex == mainScreen.manageOrdersSlot)

        // 500ms and 3.0s after click #3 -> MUST still wait for full 3 * 1200ms = 3600ms backoff before closing!
        nowMs += 500L
        assertEquals(AutomationAction.None, engine.tick(mainScreen, false), "Click 3 must not close after 500ms")
        nowMs += 2_500L
        assertEquals(AutomationAction.None, engine.tick(mainScreen, false), "Click 3 must still wait at 3000ms")

        // After 3.6s total wait on click #3 -> closes screen to reopen /bz cleanly.
        nowMs += 700L
        assertEquals(AutomationAction.CloseScreen, engine.tick(mainScreen, false))
    }

    @Test
    fun `48 ClaimingProgress holds claim wait at 3_2s while order still visible so 4s claim never double-clicks`() {
        var nowMs = 10_000L
        val warnings = ArrayList<String>()
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val filledBuy = ActiveOrderEntry(23, "BUY", "Enchanted Umber", 68, 68, 15_000.0, true, "BUY Enchanted Umber", emptyList())
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            onNotification = { level, msg -> if (level == "WARN") warnings.add(msg) },
        )
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)

        nowMs += 100L
        val claimClick = engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false)
        assertTrue(claimClick is AutomationAction.ClickSlot && claimClick.slotIndex == 23)

        // Hypixel sends [Bazaar] Claiming order... 150ms later.
        nowMs += 150L
        engine.onChatMessage("[Bazaar] Claiming order...")

        // At +1.25s AND at +3.25s while the filled order is STILL visible on screen -> MUST return None (no double-click!).
        nowMs += 1_100L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false))
        nowMs += 2_000L // +3.25s elapsed while filledBuy is STILL on screen!
        assertEquals(
            AutomationAction.None,
            engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false),
            "Must not double-click filled order at +3.25s while ClaimingProgress is in flight",
        )

        // At +3.65s, order disappears from Manage Orders before delayed Claimed chat arrives -> NO false WARN (< 5.5s)!
        nowMs += 400L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertTrue(warnings.isEmpty(), "Expected no premature missing-claim warning before 5.5s: $warnings")

        // Real Claimed chat arrives at +4.15s -> recorded cleanly with zero warnings!
        nowMs += 500L
        engine.onChatMessage("[Bazaar] Claimed 68x Enchanted Umber worth 1,020,000 coins bought for 15,000 each!")
        nowMs += 2_500L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertTrue(warnings.isEmpty(), "Expected zero warnings after delayed claim arrived: $warnings")
    }

    @Test
    fun `48 ClaimError forces Manage Orders refresh even when stale filled order is still on screen`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val staleFilledBuy = ActiveOrderEntry(23, "BUY", "Enchanted Umber", 68, 68, 15_000.0, true, "BUY Enchanted Umber", emptyList())
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        val claimClick = engine.tick(ordersBase.copy(activeOrders = listOf(staleFilledBuy)), false)
        assertTrue(claimClick is AutomationAction.ClickSlot && claimClick.slotIndex == 23)

        // Server rejects with ClaimError while the stale filled order is still rendered on screen.
        nowMs += 200L
        engine.onChatMessage("[Bazaar] Somehow, there was nothing to claim!")

        // Next tick after backoff must click Go Back to force-refresh Manage Orders instead of re-clicking slot 23!
        nowMs += 1_500L
        val refreshAction = engine.tick(ordersBase.copy(activeOrders = listOf(staleFilledBuy)), false)
        assertTrue(
            refreshAction is AutomationAction.ClickSlot && refreshAction.slotIndex == ordersBase.goBackSlot,
            "Expected forced Go Back refresh after ClaimError even with filled order on screen, got $refreshAction",
        )
    }

    @Test
    fun `48 MaxOrdersReached in AUTO_FLIP rolls back tracker and volume, remembers server limit, and stops retry loop`() {
        var nowMs = 10_000L
        var revertedCoins = 0.0
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val fourteenOrders = (0 until 14).map { i ->
            ActiveOrderEntry(10 + i, "BUY", "Existing Item $i", 10, 0, 100_000.0, false, "BUY Existing Item $i", emptyList())
        }
        val cand = makeCandidate("ENCHANTED_DIAMOND", "Enchanted Diamond", 1_000.0, 1_200.0, 10)
        var heldSell: String? = "Enchanted Gold"
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            taxTierProvider = { BazaarTaxTier.TIER_2 }, // Client thinks 28 slots, server only allows 14!
            maxActiveOrdersProvider = { 20 },
            livePurseProvider = { 50_000_000.0 },
            maxOrderBudgetProvider = { 10_000_000.0 },
            dailyLimitRemainingProvider = { 15_000_000_000.0 },
            heldSellItemProvider = { heldSell },
            onTradeVolumeReverted = { revertedCoins += it },
        )
        // Start single BUY confirm then trigger MaxOrdersReached to verify tracker + volume rollback + suppression.
        engine.startBuyOrder("Enchanted Diamond", 10)
        engine.tick(null, false)
        nowMs += 100L
        val click = engine.tick(confirmBuy, false)
        assertTrue(click is AutomationAction.ClickSlot && click.slotIndex == 13)
        assertNotNull(engine.orderTracker.tracked("BUY", "Enchanted Diamond"))

        nowMs += 150L
        engine.onChatMessage("[Bazaar] You reached your maximum of 14 Bazaar orders!")
        assertEquals(AutomationMode.IDLE, engine.mode)
        assertEquals(14, engine.activeOrdersCount)
        assertNull(engine.orderTracker.tracked("BUY", "Enchanted Diamond"), "Tracker record must be rolled back")
        assertTrue(revertedCoins > 0.0, "Daily volume must be reverted on MaxOrdersReached")
        assertTrue(engine.orderTracker.isSuppressed("BUY", "Enchanted Diamond", nowMs + 1_000L), "Rejected BUY must be suppressed")

        // Now start AUTO_FLIP while 14 orders are active on server: remembered serverOrderLimit=14 must block BOTH new BUY and held SELL!
        nowMs += 3_000L
        engine.startAutoFlipPortfolio { listOf(cand) }
        engine.tick(null, false)
        nowMs += 100L
        val actionAtLimit = engine.tick(ordersBase.copy(activeOrders = fourteenOrders), false)
        assertEquals(
            AutomationAction.None,
            actionAtLimit,
            "Remembered serverOrderLimit=14 must block both new BUY and held SELL retry loop",
        )
    }

    // --- Issue #49: Escrowed SELL cost-basis guard, survival across stop/idle/journal/partial-fills ---

    @Test
    fun `49 recordInstantSell preserves escrowed Sell Offer cost basis and flags unmatched sells`() {
        var nowMs = 10_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })

        // Bot bought 1,015x Enchanted Mithril at 2,354.5 each = 2,389,818 coins, listed all 1,015x in Sell Offer.
        ledger.recordBuyFillWithTotalCoins("Enchanted Mithril", 1_015, 2_389_818.0, nowMs)

        // Player manually instant-sells 2,112x from their own sack while 1,015x is escrowed in Sell Offer.
        nowMs += 1_000L
        val ignored = ledger.recordInstantSell(
            itemName = "Enchanted Mithril",
            quantity = 2_112,
            totalCoins = 5_023_974.0,
            nowMs = nowMs,
            countDailyVolume = true,
            activeEscrowedSellQty = 1_015L,
        )
        assertNull(ignored, "Instant-sell must NOT consume position escrowed in active Sell Offer")
        assertEquals(1_015L, ledger.positionFor("Enchanted Mithril")?.quantity)
        assertEquals(2_389_818.0, ledger.positionFor("Enchanted Mithril")!!.totalCostCoins, 1e-4)

        // Real Sell Offer later fills in 3 claims (480 + 294 + 241 = 1,015) -> real profit attributed!
        val t1 = ledger.recordSellFillNetProceeds("Enchanted Mithril", 480, 1_240_699.0, 2_614.2, 0.01125, nowMs + 2_000L)!!
        val t2 = ledger.recordSellFillNetProceeds("Enchanted Mithril", 294, 759_231.0, 2_611.8, 0.01125, nowMs + 3_000L)!!
        val t3 = ledger.recordSellFillNetProceeds("Enchanted Mithril", 241, 622_363.0, 2_611.8, 0.01125, nowMs + 4_000L)!!
        assertFalse(t1.unmatched || t2.unmatched || t3.unmatched)
        assertEquals(232_475.0, t1.realizedProfit + t2.realizedProfit + t3.realizedProfit, 1.0)
        assertNull(ledger.positionFor("Enchanted Mithril"))

        // Manual instant-sell AFTER cancelling a Sell Offer (escrowed = 0, e.g. Carrot Zest liquidation) still records P&L!
        ledger.recordBuyFillWithTotalCoins("Carrot Zest", 9, 2_496_717.0, nowMs + 5_000L)
        val liq = ledger.recordInstantSell(
            itemName = "Carrot Zest",
            quantity = 9,
            totalCoins = 2_169_330.0,
            nowMs = nowMs + 6_000L,
            activeEscrowedSellQty = 0L,
        )
        assertNotNull(liq)
        assertEquals(-327_387.0, liq!!.realizedProfit, 1e-2)

        // Unmatched sell claim (no prior BUY position) is explicitly flagged unmatched = true.
        val unmatched = ledger.recordSellFillNetProceeds("Enchanted Coal", 65, 79_548.0, 1_239.3, 0.0125, nowMs + 7_000L)!!
        assertTrue(unmatched.unmatched)
        assertEquals(0.0, unmatched.realizedProfit, 1e-6)
    }

    @Test
    fun `49 escrow survives stop, idle observeManageOrdersScreen, manual OrderSetup, journal seed, and partial-fill claims`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )

        // 1. Seed from OrderJournal at startup (simulated restart with open 500x SELL, 100x already claimed).
        engine.orderJournal.recordPlaced("SELL", "Enchanted Gold", 500, 1_000.0, nowMs)
        engine.orderJournal.recordClaimed("SELL", "Enchanted Gold", 100, 100_000.0, 1_000.0, nowMs + 50L)
        engine.seedEscrowFromJournal()
        assertEquals(400L, engine.activeEscrowedSellQuantity("Enchanted Gold"))

        // 2. Manual SELL OrderSetup while idle adds escrow immediately.
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 200x Enchanted Iron for 200,000 coins.")
        assertEquals(200L, engine.activeEscrowedSellQuantity("Enchanted Iron"))

        // 3. Partial fill (480 of 1,015 filled, 480 still unclaimed coins -> escrow MUST stay 1,015, NOT drop to 535!).
        val partialUnclaimedSell = ActiveOrderEntry(
            slotIndex = 12,
            side = "SELL",
            itemName = "Enchanted Mithril",
            orderAmount = 1_015,
            filledAmount = 480,
            pricePerUnit = 2_614.2,
            isFilled = false,
            rawTitle = "SELL Enchanted Mithril",
            lore = listOf("You have 1,240,699 coins to claim!"),
            claimableCoinsAmount = 1_240_699.0,
        )
        // Sibling 100%-filled unclaimed SELL for the same item -> escrow MUST include all 300 units too!
        val filledUnclaimedSibling = ActiveOrderEntry(
            slotIndex = 13,
            side = "SELL",
            itemName = "Enchanted Mithril",
            orderAmount = 300,
            filledAmount = 300,
            pricePerUnit = 2_614.2,
            isFilled = true,
            rawTitle = "SELL Enchanted Mithril",
            lore = listOf("You have 775,000 coins to claim!"),
            claimableCoinsAmount = 775_000.0,
        )
        engine.observeManageOrdersScreen(ordersBase.copy(activeOrders = listOf(partialUnclaimedSell, filledUnclaimedSibling)))
        assertEquals(
            1_315L,
            engine.activeEscrowedSellQuantity("Enchanted Mithril"),
            "Filled-but-unclaimed SELL units must remain escrowed across siblings",
        )

        // 4. Stopping automation (e.g. player presses G) MUST preserve escrow!
        engine.startAutoFlipPortfolio { emptyList() }
        engine.stop("User stopped")
        assertEquals(1_315L, engine.activeEscrowedSellQuantity("Enchanted Mithril"))

        // 5. Claiming the 480 filled units reduces escrow cleanly by 480 -> 835 (535 remaining + 300 sibling).
        engine.onChatMessage("[Bazaar] Claimed 1,240,699 coins from selling 480x Enchanted Mithril at 2,614.2 each!")
        assertEquals(835L, engine.activeEscrowedSellQuantity("Enchanted Mithril"))

        // 6. Manual cancel of remaining 535 units leaves sibling's 300 units intact!
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 535x Enchanted Mithril from cancelling Sell Offer!")
        assertEquals(300L, engine.activeEscrowedSellQuantity("Enchanted Mithril"))
    }

    @Test
    fun `50 after-tax SELL recentConfirmedPlacements matches one-to-one without doubling count or escrow`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )

        // Hypixel Sell Offer Setup chat shows AFTER-TAX total (100 * 1000 * 0.9875 = 98,750 -> 987.5/u),
        // while Manage Orders displays GROSS unit price (1,000.0/u).
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 100x Enchanted Mithril for 98,750 coins.")
        nowMs += 500L

        val renderedSell = ActiveOrderEntry(12, "SELL", "Enchanted Mithril", 100, 0, 1_000.0, false, "SELL Enchanted Mithril", emptyList())
        // Both idle observeManageOrdersScreen AND active sweep must match the after-tax placement 1-to-1 -> count=1, escrow=100 (NOT 2 / 200!).
        engine.observeManageOrdersScreen(ordersBase.copy(activeOrders = listOf(renderedSell)))
        assertEquals(1, engine.activeOrdersCount, "After-tax SELL must match gross Manage Orders entry without double-counting")
        assertEquals(100L, engine.activeEscrowedSellQuantity("Enchanted Mithril"), "After-tax SELL must not double escrow")

        // Second unrendered SELL placement within 5s grace survives observeManageOrdersScreen!
        nowMs += 200L
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 50x Enchanted Gold for 49,375 coins.")
        nowMs += 300L
        engine.observeManageOrdersScreen(ordersBase.copy(activeOrders = listOf(renderedSell)))
        assertEquals(2, engine.activeOrdersCount, "observeManageOrdersScreen must preserve unrendered placement grace count")
        assertEquals(50L, engine.activeEscrowedSellQuantity("Enchanted Gold"))

        // If that 50x Enchanted Gold is cancelled within 5s, it must be removed from recentConfirmedPlacements (no phantom count!).
        nowMs += 300L
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 50x Enchanted Gold from cancelling Sell Offer!")
        nowMs += 100L
        engine.observeManageOrdersScreen(ordersBase.copy(activeOrders = listOf(renderedSell)))
        assertEquals(1, engine.activeOrdersCount, "Cancelled placement must be evicted from grace list")
        assertEquals(0L, engine.activeEscrowedSellQuantity("Enchanted Gold"))
    }

    // --- Issue #50: STALE guard, quote-age guard, HybridMarketSource levels, free-slot guard, quarantine, relist rotation ---

    @Test
    fun `50 STALE guard protects solo best-of-book SELL up to 3x staleMs, cancels tied-wall SELL and stale BUY`() {
        var nowMs = 10_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })
        val greenCandySell = ActiveOrderEntry(12, "SELL", "Green Candy", 67, 0, 659.9, false, "SELL Green Candy", emptyList())
        tracker.recordOrderPlaced("SELL", "Green Candy", 659.9, 67, nowMs)

        // 1. Solo best-of-book SELL at 6m (> 5m staleMs, < 15m hard cap) -> protected!
        nowMs += 360_000L
        assertNull(
            tracker.shouldCancel(
                entry = greenCandySell,
                marketTopPrice = 659.9,
                nowMs = nowMs,
                minOrderAgeBeforeCancelSec = 300L,
                outbidRelistCooldownSec = 45L,
                outbidStatus = null,
                hasFreshQuote = true,
                quoteTimestampMs = nowMs - 5_000L,
                hasTiedSellWall = false,
            ),
            "Must NOT stale-cancel a solo best-of-book SELL offer on a fresh quote",
        )

        // 2. Same SELL behind a tied-price wall -> MUST still stale-cancel!
        assertEquals(
            CancelDecision.STALE,
            tracker.shouldCancel(
                entry = greenCandySell,
                marketTopPrice = 659.9,
                nowMs = nowMs,
                minOrderAgeBeforeCancelSec = 300L,
                outbidRelistCooldownSec = 45L,
                outbidStatus = null,
                hasFreshQuote = true,
                quoteTimestampMs = nowMs - 5_000L,
                hasTiedSellWall = true,
            ),
            "Tied-price SELL wall must still allow STALE cancel",
        )

        // 3. Hard max age (3x staleMs = 15m) -> even solo best-of-book SELL eventually cancels.
        nowMs += 600_000L // total 960s > 900s (3 * 300s)
        assertEquals(
            CancelDecision.STALE,
            tracker.shouldCancel(
                entry = greenCandySell,
                marketTopPrice = 659.9,
                nowMs = nowMs,
                minOrderAgeBeforeCancelSec = 300L,
                outbidRelistCooldownSec = 45L,
                outbidStatus = null,
                hasFreshQuote = true,
                quoteTimestampMs = nowMs - 5_000L,
                hasTiedSellWall = false,
            ),
        )

        // 4. BUY order is NOT affected by the SELL stale guard (still stale-cancels at 1x staleMs).
        val buyPlacedAt = nowMs
        val buyEntry = ActiveOrderEntry(13, "BUY", "Green Candy", 67, 0, 600.0, false, "BUY Green Candy", emptyList())
        tracker.recordOrderPlaced("BUY", "Green Candy", 600.0, 67, buyPlacedAt)
        nowMs += 360_000L
        assertEquals(
            CancelDecision.STALE,
            tracker.shouldCancel(
                entry = buyEntry,
                marketTopPrice = 600.0,
                nowMs = nowMs,
                minOrderAgeBeforeCancelSec = 300L,
                outbidRelistCooldownSec = 45L,
                outbidStatus = null,
                hasFreshQuote = true,
                quoteTimestampMs = nowMs - 5_000L,
            ),
            "BUY orders must remain unaffected by the SELL stale guard",
        )

        // 5. Quote-age guard: an outbid quote captured BEFORE order placement must NOT trigger OUTBID cancel.
        val placedAt = nowMs
        val umber = ActiveOrderEntry(14, "SELL", "Enchanted Umber", 50, 0, 16_000.0, false, "SELL Enchanted Umber", emptyList())
        tracker.recordOrderPlaced("SELL", "Enchanted Umber", 16_000.0, 50, placedAt)
        nowMs += 50_000L
        val outbid = OutbidStatus("SELL", "Enchanted Umber", 50, 16_000.0, 15_900.0, 100.0, ordersAhead = 3, itemsAhead = 200L)
        assertNull(
            tracker.shouldCancel(
                entry = umber,
                marketTopPrice = 15_900.0,
                nowMs = nowMs,
                outbidRelistCooldownSec = 45L,
                outbidStatus = outbid,
                sideHourlyVolume = 300.0,
                hasFreshQuote = true,
                quoteTimestampMs = placedAt - 5_000L,
            ),
        )
        assertEquals(
            CancelDecision.OUTBID,
            tracker.shouldCancel(
                entry = umber,
                marketTopPrice = 15_900.0,
                nowMs = nowMs,
                outbidRelistCooldownSec = 45L,
                outbidStatus = outbid,
                sideHourlyVolume = 300.0,
                hasFreshQuote = true,
                quoteTimestampMs = placedAt + 10_000L,
            ),
        )
    }

    @Test
    fun `50 HybridMarketSource clears stale API levels and secondary depth fields when fresher GUI quote moves top price`() {
        val apiQuote = BazaarQuote(
            itemId = "ENCHANTED_UMBER",
            displayName = "Enchanted Umber",
            buyOrderPrice = 15_000.0,
            sellOfferPrice = 16_000.0,
            buyVolumePerHour = 500.0,
            sellVolumePerHour = 500.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = 100_000L,
            secondBuyOrderPrice = 14_900.0,
            secondSellOfferPrice = 16_200.0,
            topBuyLevelUnits = 100L,
            topSellLevelUnits = 100L,
            topBuyLevelOrders = 2,
            topSellLevelOrders = 2,
            nearTopBuyOrders = 3,
            nearTopSellOrders = 3,
            nearTopBuyUnits = 150L,
            nearTopSellUnits = 150L,
            sellOfferLevels = listOf(OrderBookLevel(16_000.0, 100L, 2)),
            buyOrderLevels = listOf(OrderBookLevel(15_000.0, 100L, 2)),
        )
        val guiQuote = BazaarQuote(
            itemId = "ENCHANTED_UMBER",
            displayName = "Enchanted Umber",
            buyOrderPrice = 15_000.0,
            sellOfferPrice = 15_500.0, // GUI saw a fresher 500c undercut!
            buyVolumePerHour = null,
            sellVolumePerHour = null,
            buyOrderCount = 0,
            sellOrderCount = 0,
            capturedAtEpochMs = 110_000L,
        )
        val hybrid = HybridMarketSource(
            apiSource = StaticSource("api", MarketSnapshot("api", 100_000L, mapOf("ENCHANTED_UMBER" to apiQuote), 100_000L)),
            guiSource = StaticSource("gui", MarketSnapshot("gui", 110_000L, mapOf("ENCHANTED_UMBER" to guiQuote), 0L)),
            modeProvider = { MarketSourceMode.HYBRID },
        )
        val merged = hybrid.latestSnapshot()!!.quotes["ENCHANTED_UMBER"]!!
        assertEquals(15_500.0, merged.sellOfferPrice, 1e-6)
        assertTrue(merged.sellOfferLevels.isEmpty(), "Stale API sellOfferLevels must be cleared when fresher GUI price moved")
        assertNull(merged.secondSellOfferPrice, "Stale API secondSellOfferPrice must be nulled on moved side")
        assertNull(merged.topSellLevelUnits, "Stale API topSellLevelUnits must be nulled on moved side")
        assertNull(merged.topSellLevelOrders, "Stale API topSellLevelOrders must be nulled on moved side")
        assertNull(merged.nearTopSellOrders, "Stale API nearTopSellOrders must be nulled on moved side")
        assertNull(merged.nearTopSellUnits, "Stale API nearTopSellUnits must be nulled on moved side")
        // Unchanged buy side retains all API depth fields.
        assertFalse(merged.buyOrderLevels.isEmpty())
        assertEquals(14_900.0, merged.secondBuyOrderPrice)
        assertEquals(100L, merged.topBuyLevelUnits)

        val order = TrackedOrder("SELL:ENCHANTED_UMBER", "SELL", "Enchanted Umber", 15_900.0, 10, 90_000L)
        val status = OrderOutbidDetector.evaluate(order, merged)
        assertNotNull(status, "OrderOutbidDetector must see fresher GUI undercut instead of stale API level")
        assertEquals(15_500.0, status!!.bestCompetitorPrice, 1e-6)
    }

    @Test
    fun `50 quarantine deduplicates warnings, escalates, resets strikes on fill, and penny-war SELL backs off at 4+ relists`() {
        var nowMs = 1_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })

        assertNull(tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs, CancelDecision.OUTBID, 0, 50))
        nowMs += 60_000L
        assertNull(tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs, CancelDecision.OUTBID, 0, 50))
        nowMs += 60_000L
        val firstWarn = tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs, CancelDecision.OUTBID, 0, 50)
        assertNotNull(firstWarn)
        assertTrue(firstWarn!!.contains("${BazaarOrderTracker.SLOT_HOG_QUARANTINE_SEC / 60}m"))

        // 4th and 5th SELL outbids while STILL quarantined must NOT spam duplicate Quarantine warnings!
        nowMs += 60_000L
        assertNull(tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs, CancelDecision.OUTBID, 0, 50))
        nowMs += 60_000L
        assertNull(tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs, CancelDecision.OUTBID, 0, 50))

        // Penny-war SELL cooldown: after 4+ relists, a minor undercut (< 0.1%) doubles cooldown from 360s (8x) to 720s (16x)!
        val pennyPlacedAt = nowMs
        val umberSell = ActiveOrderEntry(12, "SELL", "Enchanted Umber", 50, 0, 16_000.0, false, "SELL Enchanted Umber", emptyList())
        tracker.recordOrderPlaced("SELL", "Enchanted Umber", 16_000.0, 50, pennyPlacedAt)
        nowMs += 400_000L // > 360s normal 8x cap, < 720s penny-war 16x cap!
        val tinyUndercut = OutbidStatus("SELL", "Enchanted Umber", 50, 16_000.0, 15_999.0, 1.0, ordersAhead = 3, itemsAhead = 200L)
        assertNull(
            tracker.shouldCancel(
                entry = umberSell,
                marketTopPrice = 15_999.0,
                nowMs = nowMs,
                outbidRelistCooldownSec = 45L,
                outbidStatus = tinyUndercut,
                sideHourlyVolume = 300.0,
                hasFreshQuote = true,
                quoteTimestampMs = pennyPlacedAt + 10_000L,
            ),
            "Penny-war SELL (>=4 relists, tiny undercut) should extend cooldown past normal 360s cap to 720s",
        )
        nowMs += 350_000L // total 750s > 720s penny-war cap
        assertEquals(
            CancelDecision.OUTBID,
            tracker.shouldCancel(
                entry = umberSell,
                marketTopPrice = 15_999.0,
                nowMs = nowMs,
                outbidRelistCooldownSec = 45L,
                outbidStatus = tinyUndercut,
                sideHourlyVolume = 300.0,
                hasFreshQuote = true,
                quoteTimestampMs = pennyPlacedAt + 10_000L,
            ),
        )

        // After 10m quarantine expires, re-triggering on a new cycle escalates to 20m!
        val baseMin = BazaarOrderTracker.SLOT_HOG_QUARANTINE_SEC / 60L
        nowMs += (baseMin + 1L) * 60_000L
        assertNull(tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs, CancelDecision.OUTBID, 0, 50))
        nowMs += 60_000L
        assertNull(tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs, CancelDecision.OUTBID, 0, 50))
        nowMs += 60_000L
        val secondWarn = tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs, CancelDecision.OUTBID, 0, 50)
        assertNotNull(secondWarn)
        assertTrue(secondWarn!!.contains("${baseMin * 2}m"), "Expected escalated ${baseMin * 2}m quarantine on 2nd strike, got: $secondWarn")

        // A clean fill resets quarantineStrikes back to 0 so a much later incident starts back at base duration!
        nowMs += (baseMin * 2L + 5L) * 60_000L
        tracker.recordOrderFilled("SELL", "Enchanted Umber", nowMs)
        assertNull(tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs + 1_000L, CancelDecision.OUTBID, 0, 50))
        assertNull(tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs + 2_000L, CancelDecision.OUTBID, 0, 50))
        val afterFillWarn = tracker.recordCancelled("SELL", "Enchanted Umber", 30L, nowMs + 3_000L, CancelDecision.OUTBID, 0, 50)
        assertNotNull(afterFillWarn)
        assertTrue(afterFillWarn!!.contains("${baseMin}m"), "Strikes should reset after successful fill, got: $afterFillWarn")
    }

    @Test
    fun `50 monotonic inventory headroom cap across 0-35 slots and over-reserved cases`() {
        // Strictly monotonic non-decreasing with free slots when reserved == 0:
        assertEquals(0, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(0, "Enchanted Mithril", "ENCHANTED_MITHRIL"))
        assertEquals(64, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(1, "Enchanted Mithril", "ENCHANTED_MITHRIL"))
        assertEquals(64, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(2, "Enchanted Mithril", "ENCHANTED_MITHRIL"))
        assertEquals(64, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(4, "Enchanted Mithril", "ENCHANTED_MITHRIL"))
        assertEquals(64, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(5, "Enchanted Mithril", "ENCHANTED_MITHRIL"))
        assertEquals(128, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(6, "Enchanted Mithril", "ENCHANTED_MITHRIL"))
        assertEquals(256, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(8, "Enchanted Mithril", "ENCHANTED_MITHRIL"))
        assertEquals(1_536, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(35, "Enchanted Mithril", "ENCHANTED_MITHRIL"))

        // Monotonic non-increasing as reservedSlotsForPendingBuys grows (fixing Blocker #6!):
        assertEquals(3 * 64, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(10, "Enchanted Mithril", "ENCHANTED_MITHRIL", reservedSlotsForPendingBuys = 3))
        assertEquals(0, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(10, "Enchanted Mithril", "ENCHANTED_MITHRIL", reservedSlotsForPendingBuys = 6))
        assertEquals(0, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(10, "Enchanted Mithril", "ENCHANTED_MITHRIL", reservedSlotsForPendingBuys = 12))
        assertEquals(0, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(4, "Enchanted Mithril", "ENCHANTED_MITHRIL", reservedSlotsForPendingBuys = 1))
        assertEquals(10 * 64, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(24, "Enchanted Mithril", "ENCHANTED_MITHRIL", reservedSlotsForPendingBuys = 10))
        assertEquals(33, ItemStackLimits.requiredSlotsForQuantity(2_112, "Enchanted Mithril", "ENCHANTED_MITHRIL"))

        val q = BazaarQuote("ENCHANTED_MITHRIL", "Enchanted Mithril", 2_400.0, 2_600.0, 50_000.0, 50_000.0, 10, 10)
        val cfg = ModConfig(minMarginCoins = 10.0, minMarginPercent = 1.0, minEstimatedProfitPerHour = 0.0, maxOrderBudgetCoins = 50_000_000.0)
        val scored = FlipScorer.evaluateQuote(q, cfg, freeInventorySlots = 35)!!
        assertTrue(scored.recommendedQuantity <= 1_536, "Expected <= 24 stacks (1,536), got ${scored.recommendedQuantity}")
    }

    @Test
    fun `50 free-slot guard blocks unsafe SELL cancel, warns when underwater, and logs CancelDecision telemetry when safe`() {
        var nowMs = 10_000L
        var freeSlots = 27 // < 33 slots needed for 2,112x Enchanted Mithril!
        var costBasis = 3_000.0 // Underwater! (floor 2850 > 2550)
        val diagLogs = ArrayList<String>()
        val warnings = ArrayList<String>()
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val bigSell = ActiveOrderEntry(12, "SELL", "Enchanted Mithril", 2_112, 0, 2_600.0, false, "SELL Enchanted Mithril", emptyList())
        val freshOutbidQuote = BazaarQuote(
            itemId = "ENCHANTED_MITHRIL",
            displayName = "Enchanted Mithril",
            buyOrderPrice = 2_400.0,
            sellOfferPrice = 2_550.0,
            buyVolumePerHour = 500.0,
            sellVolumePerHour = 500.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs + 70_000L,
            sellOfferLevels = listOf(OrderBookLevel(2_550.0, 500L, 3)),
        )
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 45L },
            freeInventorySlotsProvider = { freeSlots },
            marketQuoteProvider = { freshOutbidQuote.copy(capturedAtEpochMs = nowMs - 1_000L) },
            itemCostBasisProvider = { costBasis },
            maxRelistLossPercentProvider = { 5.0 },
            onNotification = { level, msg -> if (level == "WARN") warnings.add(msg) },
            onDiagnosticLog = { _, msg -> diagLogs.add(msg) },
        )
        engine.orderTracker.recordOrderPlaced("SELL", "Enchanted Mithril", 2_600.0, 2_112, nowMs)
        nowMs += 75_000L
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)

        nowMs += 100L
        val skipped = engine.tick(ordersBase.copy(activeOrders = listOf(bigSell)), false)
        assertEquals(AutomationAction.None, skipped, "Must NOT cancel 33-stack SELL when only 27 free slots exist")
        assertTrue(diagLogs.any { it.contains("Skipped OUTBID cancel") && it.contains("needs 33 free slots") })
        assertTrue(
            warnings.any { it.contains("underwater") && it.contains("33 free slots") },
            "Underwater free-slot SELL cancel block must warn the user: $warnings",
        )

        // Once 34 free slots exist and order is above stop-loss floor -> cancel proceeds AND logs structured CancelDecision telemetry!
        freeSlots = 34
        costBasis = 2_000.0
        nowMs += 5_000L
        val refreshOrCancel = engine.tick(ordersBase.copy(activeOrders = listOf(bigSell)), false)
        val cancelAction = if (refreshOrCancel is AutomationAction.ClickSlot && refreshOrCancel.slotIndex == ordersBase.goBackSlot) {
            nowMs += 100L
            engine.tick(ordersBase.copy(containerId = ordersBase.containerId + 1, activeOrders = listOf(bigSell)), false)
        } else {
            refreshOrCancel
        }
        assertTrue(cancelAction is AutomationAction.ClickSlot && cancelAction.slotIndex == 12, "Expected cancel ClickSlot(12), got $cancelAction")
        assertTrue(
            diagLogs.any {
                it.contains("CancelDecision") &&
                    it.contains("reason=OUTBID") &&
                    it.contains("ordersAhead=3") &&
                    it.contains("quoteAgeMs=")
            },
            "Expected structured CancelDecision telemetry in $diagLogs",
        )
    }

    @Test
    fun `50 relist rotation skips relist only when stronger alternative is actually buyable and preserves message`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val cancelOptions = loadClassified("session-20261225-055812/012-order-options.json")
        val outbidBuy = ActiveOrderEntry(12, "BUY", "Enchanted Mithril", 20, 0, 2_400.0, false, "BUY Enchanted Mithril", emptyList())

        val mithrilCand = makeCandidate("ENCHANTED_MITHRIL", "Enchanted Mithril", 2_450.0, 2_650.0, 20, score = 100_000.0)
        val unbuyableAlt = makeCandidate("EXPENSIVE_ITEM", "Expensive Item", 50_000_000.0, 60_000_000.0, 1, score = 500_000.0) // exceeds maxPricePerItem!
        val buyableAlt = makeCandidate("ENCHANTED_GOLD", "Enchanted Gold", 1_000.0, 1_200.0, 20, score = 200_000.0)

        var portfolio = listOf(unbuyableAlt, mithrilCand)
        val freshOutbidQuote = BazaarQuote(
            itemId = "ENCHANTED_MITHRIL",
            displayName = "Enchanted Mithril",
            buyOrderPrice = 2_450.0,
            sellOfferPrice = 2_650.0,
            buyVolumePerHour = 1_000.0,
            sellVolumePerHour = 1_000.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs + 70_000L,
            buyOrderLevels = listOf(OrderBookLevel(2_450.0, 500L, 3)),
        )
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 45L },
            cancelSuppressSecProvider = { 0L },
            livePurseProvider = { 100_000_000.0 },
            maxOrderBudgetProvider = { 10_000_000.0 },
            maxPricePerItemProvider = { 1_000_000.0 },
            marketQuoteProvider = { freshOutbidQuote.copy(capturedAtEpochMs = nowMs - 1_000L) },
        )
        engine.orderTracker.recordOrderPlaced("BUY", "Enchanted Mithril", 2_400.0, 20, nowMs)
        nowMs += 100_000L // past 90s escalated cooldown after prior outbid relist
        engine.startAutoFlipPortfolio { portfolio }
        engine.tick(null, false)
        nowMs += 100L
        // Click outbid BUY to cancel -> confirm cancel -> refund chat -> relist check runs.
        assertTrue(engine.tick(ordersBase.copy(activeOrders = listOf(outbidBuy)), false) is AutomationAction.ClickSlot)
        nowMs += 100L
        assertTrue(engine.tick(cancelOptions, false) is AutomationAction.ClickSlot)
        nowMs += 100L
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 48,000 coins from cancelling Buy Order!")
        nowMs += 3_000L
        // Because unbuyableAlt exceeds maxPricePerItem, engine MUST relist Enchanted Mithril instead of rotating!
        val relistAction = engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertTrue(
            relistAction == AutomationAction.CloseScreen && engine.lastMessage.contains("Relisting outbid BUY: 20x Enchanted Mithril"),
            "Expected relist of Enchanted Mithril when stronger alt is unbuyable, got action=$relistAction msg='${engine.lastMessage}'",
        )

        // Now repeat with a genuinely BUYABLE stronger alternative -> must rotate cleanly to Enchanted Gold!
        portfolio = listOf(buyableAlt, mithrilCand)
        engine.stop("reset")
        nowMs += 1_000L
        engine.orderTracker.recordOrderPlaced("BUY", "Enchanted Mithril", 2_400.0, 20, nowMs)
        nowMs += 100_000L // past 90s escalated cooldown after prior outbid relist
        engine.startAutoFlipPortfolio { portfolio }
        engine.tick(null, false)
        nowMs += 100L
        assertTrue(engine.tick(ordersBase.copy(activeOrders = listOf(outbidBuy)), false) is AutomationAction.ClickSlot)
        nowMs += 100L
        assertTrue(engine.tick(cancelOptions, false) is AutomationAction.ClickSlot)
        nowMs += 100L
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 48,000 coins from cancelling Buy Order!")
        nowMs += 3_000L
        val rotateAction = engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(AutomationAction.CloseScreen, rotateAction)
        assertTrue(
            engine.lastMessage.contains("Enchanted Gold"),
            "Expected rotation to buyable stronger flip Enchanted Gold, got '${engine.lastMessage}'",
        )
    }

    @Test
    fun `48 sign entry and 2_5s post-sign lag do not trigger premature closed-screen bz abort`() {
        var nowMs = 10_000L
        val mainScreen = loadClassified("session-20261225-055812/002-bazaar-farming.json")
        val itemScreen = loadClassified("session-20261225-055812/004-wheat-seeds-wheat.json")
        val qtyScreen = loadClassified("session-20261225-055812/005-how-many-do-you-want.json")
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            livePurseProvider = { 50_000_000.0 },
            maxOrderBudgetProvider = { 10_000_000.0 },
            requireVerifiedBazaarCatalogProvider = { false },
        )
        assertNull(engine.startBuyOrder("Enchanted Diamond", 10, customUnitPrice = 1_000.0))
        assertTrue(engine.tick(null, false) is AutomationAction.SendCommand)

        // Click Search in Main Category.
        nowMs += 300L
        val searchClick = engine.tick(mainScreen, false)
        assertTrue(searchClick is AutomationAction.ClickSlot)

        // Sign stays open for 2.0s (screen == null, signOpen == true) -> submitting search sign must NOT trigger /bz!
        nowMs += 2_000L
        val searchSubmit = engine.tick(null, signOpen = true)
        assertTrue(searchSubmit is AutomationAction.TypeSignAndSubmit, "Expected search sign submit, got $searchSubmit")

        // Server lags 2.5s before opening Search Results (screen == null, signOpen == false) -> must still wait (< 4s)!
        nowMs += 1_500L
        assertEquals(AutomationAction.None, engine.tick(null, signOpen = false))
        nowMs += 1_000L // 2.5s post-sign
        assertEquals(AutomationAction.None, engine.tick(null, signOpen = false), "2.5s lag after search sign must NOT send /bz")

        // Same check on BUY_QTY_SIGN: open Buy Order -> Custom Amount -> sign open 2s -> 2.5s lag -> NO premature /bz!
        nowMs += 200L
        val openBuy = engine.tick(itemScreen, false)
        assertTrue(openBuy is AutomationAction.ClickSlot)
        nowMs += 200L
        val openQtySign = engine.tick(qtyScreen, false)
        assertTrue(openQtySign is AutomationAction.ClickSlot)
        nowMs += 2_000L
        val qtySubmit = engine.tick(null, signOpen = true)
        assertTrue(qtySubmit is AutomationAction.TypeSignAndSubmit, "Expected qty sign submit, got $qtySubmit")
        nowMs += 2_500L
        assertEquals(AutomationAction.None, engine.tick(null, signOpen = false), "2.5s lag after qty sign must NOT send /bz")
    }

    @Test
    fun `48 navigation reopen cycle limit allows stuckTimeoutMs to fire on dead server`() {
        var nowMs = 10_000L
        val mainScreen = loadClassified("session-20261225-055812/002-bazaar-farming.json")
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            stuckTimeoutMs = 15_000L,
        )
        engine.startManageOrders()
        engine.tick(null, false) // /bz

        var aborted = false
        var screenClosed = false
        // Simulate server rendering mainScreen repeatedly without ever opening Manage Orders.
        for (i in 0 until 60) {
            nowMs += 1_000L
            val act = engine.tick(if (screenClosed) null else mainScreen, false)
            if (act is AutomationAction.Aborted) {
                aborted = true
                break
            }
            screenClosed = act == AutomationAction.CloseScreen
        }
        assertTrue(aborted, "Stuck timeout must fire once MAX_NAV_REOPEN_CYCLES is exhausted")
    }

    @Test
    fun `50 concurrent physical BUYs are not choked by unfilled slot reservation and serverOrderLimit preserves SELL headroom`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        // Two 24-stack open physical BUYs (0% filled) + 35 free slots -> 3rd physical BUY must STILL be placed!
        val twoBigUnfilledBuys = listOf(
            ActiveOrderEntry(10, "BUY", "Enchanted Mithril", 1_536, 0, 2_400.0, false, "BUY Enchanted Mithril", emptyList()),
            ActiveOrderEntry(11, "BUY", "Enchanted Titanium", 1_536, 0, 5_000.0, false, "BUY Enchanted Titanium", emptyList()),
        )
        val thirdCand = makeCandidate("ENCHANTED_GOLD", "Enchanted Gold", 1_000.0, 1_200.0, 1_000)
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            freeInventorySlotsProvider = { 35 },
            livePurseProvider = { 100_000_000.0 },
            maxOrderBudgetProvider = { 50_000_000.0 },
            taxTierProvider = { BazaarTaxTier.TIER_2 },
            maxActiveOrdersProvider = { 20 },
        )
        engine.startAutoFlipPortfolio { listOf(thirdCand) }
        engine.tick(null, false)
        nowMs += 100L
        val action = engine.tick(ordersBase.copy(activeOrders = twoBigUnfilledBuys), false)
        assertEquals(AutomationAction.CloseScreen, action, "Two unfilled 24-stack BUYs must NOT starve a 3rd physical BUY")
        assertTrue(engine.lastMessage.contains("Enchanted Gold"))

        // Learned serverOrderLimit=14 reserves 3 SELL headroom slots -> effectiveMaxBuyOrders caps at 11!
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
        val limitEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            taxTierProvider = { BazaarTaxTier.TIER_2 },
            maxActiveOrdersProvider = { 20 },
            livePurseProvider = { 50_000_000.0 },
            maxOrderBudgetProvider = { 10_000_000.0 },
            heldSellItemProvider = { "Enchanted Gold" },
        )
        limitEngine.startBuyOrder("Enchanted Diamond", 10)
        limitEngine.tick(null, false)
        nowMs += 100L
        limitEngine.tick(confirmBuy, false)
        nowMs += 100L
        limitEngine.onChatMessage("[Bazaar] You reached your maximum of 14 Bazaar orders!")
        assertEquals(11, limitEngine.currentEffectiveMaxBuyOrders(nowMs), "Learned limit 14 must reserve 3 SELL slots (cap BUY at 11)")

        // SELL_THEM_OFF at 14/14 server limit with held sell item must WAIT, never falsely report "Sell-off complete"!
        val fourteenSells = (0 until 14).map { i ->
            ActiveOrderEntry(10 + i, "SELL", "Mock Item ${'A' + i}", 10, 0, 100_000.0, false, "SELL Mock Item ${'A' + i}", emptyList())
        }
        nowMs += 3_000L
        limitEngine.startSellThemOff()
        limitEngine.tick(null, false)
        nowMs += 100L
        val sellOffAct = limitEngine.tick(ordersBase.copy(activeOrders = fourteenSells), false)
        assertEquals(AutomationAction.None, sellOffAct, "Sell-off must wait when blocked by serverOrderLimit, not finish")
        assertEquals(AutomationMode.SELL_THEM_OFF, limitEngine.mode)
        assertTrue(limitEngine.lastMessage.contains("14/14"))
    }

    @Test
    fun `50 GUI-moved sell price defers OUTBID cancel until API depth restores bait protection`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val openSell = ActiveOrderEntry(12, "SELL", "Enchanted Umber", 50, 0, 16_000.0, false, "SELL Enchanted Umber", emptyList())
        val apiQuote = BazaarQuote(
            itemId = "ENCHANTED_UMBER",
            displayName = "Enchanted Umber",
            buyOrderPrice = 15_000.0,
            sellOfferPrice = 16_000.0,
            buyVolumePerHour = 500.0,
            sellVolumePerHour = 500.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs + 60_000L,
            secondSellOfferPrice = 16_100.0,
            topSellLevelUnits = 50L,
            sellOfferLevels = listOf(OrderBookLevel(16_000.0, 50L, 1)),
        )
        // GUI observes a 1-unit thin bait undercut at 12,000 -> HybridMarketSource flags sellDepthInvalidatedByGui = true!
        val guiBait = BazaarQuote(
            itemId = "ENCHANTED_UMBER",
            displayName = "Enchanted Umber",
            buyOrderPrice = 15_000.0,
            sellOfferPrice = 12_000.0,
            buyVolumePerHour = null,
            sellVolumePerHour = null,
            buyOrderCount = 0,
            sellOrderCount = 0,
            capturedAtEpochMs = nowMs + 70_000L,
        )
        val hybrid = HybridMarketSource(
            apiSource = StaticSource("api", MarketSnapshot("api", nowMs + 60_000L, mapOf("ENCHANTED_UMBER" to apiQuote), nowMs + 60_000L)),
            guiSource = StaticSource("gui", MarketSnapshot("gui", nowMs + 70_000L, mapOf("ENCHANTED_UMBER" to guiBait), 0L)),
            modeProvider = { MarketSourceMode.HYBRID },
        )
        val mergedQuote = hybrid.latestSnapshot()!!.quotes["ENCHANTED_UMBER"]!!
        assertTrue(mergedQuote.sellDepthInvalidatedByGui)

        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 45L },
            marketQuoteProvider = { mergedQuote },
        )
        engine.orderTracker.recordOrderPlaced("SELL", "Enchanted Umber", 16_000.0, 50, nowMs)
        nowMs += 75_000L
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(
            AutomationAction.None,
            engine.tick(ordersBase.copy(activeOrders = listOf(openSell)), false),
            "Must defer SELL OUTBID cancel when GUI overlay invalidated API level-2 bait depth",
        )
    }

    // --- Issue #56: First-run Disclaimer & Risk Agreement gate ---

    @Test
    fun `56 RiskAgreement version gating, config persistence, and preserveAcceptance work cleanly`() {
        val fresh = AppConfig()
        assertFalse(RiskAgreement.isAccepted(fresh))
        assertTrue(RiskAgreement.formatAcceptedStatus(fresh).contains("Not yet accepted"))

        val ts = 1_798_704_000_000L // 2026-12-31T08:00:00Z
        val accepted = RiskAgreement.markAccepted(fresh, nowMs = ts)
        assertTrue(RiskAgreement.isAccepted(accepted))
        assertEquals(RiskAgreement.CURRENT_VERSION, accepted.general.riskAgreementAcceptedVersion)
        assertEquals(ts, accepted.general.riskAgreementAcceptedAtEpochMs)
        assertTrue(RiskAgreement.formatAcceptedStatus(accepted).contains("Accepted (v${RiskAgreement.CURRENT_VERSION}"))

        // Round-trip save & load via ConfigStore preserves acceptance.
        val tmpDir = Files.createTempDirectory("bzflip-risk-test")
        try {
            val store = ConfigStore(tmpDir.resolve("config.json"))
            store.saveNow(accepted)
            val reloaded = store.load()
            assertTrue(RiskAgreement.isAccepted(reloaded))
            assertEquals(ts, reloaded.general.riskAgreementAcceptedAtEpochMs)
        } finally {
            tmpDir.toFile().deleteRecursively()
        }

        // Settings Save/Revert using an older snapshot (version 0) MUST NOT clobber accepted status!
        val staleSnapshot = AppConfig(general = fresh.general.copy(compactNumbers = false))
        val preserved = RiskAgreement.preserveAcceptance(staleSnapshot, accepted)
        assertTrue(RiskAgreement.isAccepted(preserved))
        assertEquals(ts, preserved.general.riskAgreementAcceptedAtEpochMs)
        assertFalse(preserved.general.compactNumbers)

        // Negative corrupted values are sanitized by AppConfig.validated().
        val negative = AppConfig(general = fresh.general.copy(riskAgreementAcceptedVersion = -5, riskAgreementAcceptedAtEpochMs = -10L))
        val fixed = negative.validated().config
        assertEquals(0, fixed.general.riskAgreementAcceptedVersion)
        assertEquals(0L, fixed.general.riskAgreementAcceptedAtEpochMs)
    }

    @Test
    fun `56 RiskAgreementGate blocks first macro start until accepted, cancels on decline, and resumes on accept`() {
        val gate = RiskAgreementGate()
        var accepted = false
        var promptOpens = 0
        var macroStarts = 0

        // 1. First macro start while not accepted -> opens prompt, does NOT start macro!
        val started1 = gate.requireAcceptedOrQueue(
            isAccepted = { accepted },
            actionLabel = "Auto-Flip",
            onPromptOpen = { promptOpens++ },
            action = { macroStarts++ },
        )
        assertFalse(started1)
        assertEquals(1, promptOpens)
        assertEquals(0, macroStarts)
        assertTrue(gate.hasPendingAction())
        assertEquals("Auto-Flip", gate.pendingActionLabel)

        // 2. User declines (or hits ESC) -> pending action is cleared without running!
        assertEquals("Auto-Flip", gate.onUserDeclined())
        assertFalse(gate.hasPendingAction())
        assertEquals(0, macroStarts)

        // 3. Second attempt (e.g., Sell-Off) -> opens prompt again; user accepts -> persists AND resumes queued action!
        val started2 = gate.requireAcceptedOrQueue(
            isAccepted = { accepted },
            actionLabel = "Sell-Off Unwind",
            onPromptOpen = { promptOpens++ },
            action = { macroStarts++ },
        )
        assertFalse(started2)
        assertEquals(2, promptOpens)
        assertEquals(0, macroStarts)

        val resumed = gate.onUserAccepted { accepted = true }
        assertTrue(resumed)
        assertTrue(accepted)
        assertEquals(1, macroStarts)
        assertFalse(gate.hasPendingAction())

        // 4. Subsequent macro starts bypass prompt immediately!
        val started3 = gate.requireAcceptedOrQueue(
            isAccepted = { accepted },
            actionLabel = "Auto-Flip",
            onPromptOpen = { promptOpens++ },
            action = { macroStarts++ },
        )
        assertTrue(started3)
        assertEquals(2, promptOpens)
        assertEquals(2, macroStarts)
    }

    @Test
    fun `56 accept from About with unsaved edits followed by Discard preserves acceptance and reverts edited settings on disk`() {
        val tmpDir = Files.createTempDirectory("bzflip-risk-discard-test")
        try {
            val store = ConfigStore(tmpDir.resolve("config.json"))
            val original = AppConfig()
            store.saveNow(original)

            // User previews an unsaved budget edit in Settings, then opens About and accepts Risk Agreement (saves to disk).
            val previewed = original.copy(filters = original.filters.copy(maxOrderBudgetCoins = 123_000_000.0))
            val savedOnAccept = RiskAgreement.markAccepted(previewed, nowMs = 1_798_704_000_000L)
            store.saveNow(savedOnAccept)

            // User clicks Discard -> onRevert detects acceptance changed and commits preserved original to disk!
            val reverted = RiskAgreement.preserveAcceptance(original, savedOnAccept)
            store.saveNow(reverted)

            val reloaded = store.load()
            assertTrue(RiskAgreement.isAccepted(reloaded), "Risk agreement acceptance must survive Settings Discard")
            assertEquals(
                original.filters.maxOrderBudgetCoins,
                reloaded.filters.maxOrderBudgetCoins,
                1e-6,
                "Discarded preview edit must NOT persist to disk",
            )
        } finally {
            tmpDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `50 ClaimError on partially filled order backs off and new SELL listing waits while sellDepthInvalidatedByGui is true`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val partialBuy = ActiveOrderEntry(
            slotIndex = 12,
            side = "BUY",
            itemName = "Enchanted Umber",
            orderAmount = 50,
            filledAmount = 10,
            pricePerUnit = 15_000.0,
            isFilled = false,
            rawTitle = "BUY Enchanted Umber",
            lore = listOf("You have 10x to claim!"),
            hasClaimable = true,
            claimableItemsCount = 10,
        )
        val outbidBuyQuote = BazaarQuote(
            itemId = "ENCHANTED_UMBER",
            displayName = "Enchanted Umber",
            buyOrderPrice = 15_500.0,
            sellOfferPrice = 16_500.0,
            buyVolumePerHour = 500.0,
            sellVolumePerHour = 500.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs + 70_000L,
            buyOrderLevels = listOf(OrderBookLevel(15_500.0, 200L, 3)),
        )
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 45L },
            marketQuoteProvider = { outbidBuyQuote },
        )
        engine.orderTracker.recordOrderPlaced("BUY", "Enchanted Umber", 15_000.0, 50, nowMs)
        nowMs += 75_000L
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        val partialClick = engine.tick(ordersBase.copy(activeOrders = listOf(partialBuy)), false)
        assertTrue(partialClick is AutomationAction.ClickSlot && partialClick.slotIndex == 12)

        // Server rejects partial claim with ClaimError -> must record claimSkipUntilMs and stop clicking slot 12!
        nowMs += 200L
        engine.onChatMessage("[Bazaar] There was an error claiming that order!")
        nowMs += 2_000L
        val afterErr = engine.tick(ordersBase.copy(containerId = ordersBase.containerId + 1, activeOrders = listOf(partialBuy)), false)
        assertFalse(
            afterErr is AutomationAction.ClickSlot && afterErr.slotIndex == 12,
            "Skipped partial claim must NOT immediately re-click slot 12 after ClaimError: $afterErr",
        )

        // New SELL listing held while sellDepthInvalidatedByGui == true!
        val invalidatedQuote = outbidBuyQuote.copy(
            sellOfferPrice = 12_000.0,
            secondSellOfferPrice = null,
            topSellLevelUnits = null,
            sellOfferLevels = emptyList(),
            sellDepthInvalidatedByGui = true,
        )
        val sellEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            heldSellItemProvider = { "Enchanted Umber" },
            marketQuoteProvider = { invalidatedQuote },
        )
        sellEngine.startAutoFlipPortfolio { emptyList() }
        sellEngine.tick(null, false)
        nowMs += 100L
        assertEquals(
            AutomationAction.None,
            sellEngine.tick(ordersBase.copy(activeOrders = emptyList()), false),
            "New SELL listing must wait while sellDepthInvalidatedByGui is true",
        )
    }

    // --- Issue #57: Finish Selling (unlist BUYs, keep relisting/claiming SELLs until all coins return to purse) ---

    @Test
    fun `57 Finish Selling unlists open BUY, manages and relists outbid SELL, claims filled coins, and completes only when empty`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val cancelOptions = loadClassified("session-20261225-055812/012-order-options.json")
        val openBuy = ActiveOrderEntry(10, "BUY", "Enchanted Diamond", 10, 0, 1_000.0, false, "BUY Enchanted Diamond", emptyList())
        val openSell = ActiveOrderEntry(12, "SELL", "Enchanted Umber", 50, 0, 16_000.0, false, "SELL Enchanted Umber", emptyList())
        val filledSell = openSell.copy(filledAmount = 50, isFilled = true, hasClaimable = true)

        var sellQuote: BazaarQuote = BazaarQuote(
            itemId = "ENCHANTED_UMBER",
            displayName = "Enchanted Umber",
            buyOrderPrice = 15_000.0,
            sellOfferPrice = 16_000.0, // best of book initially
            buyVolumePerHour = 500.0,
            sellVolumePerHour = 500.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs + 70_000L,
            sellOfferLevels = listOf(OrderBookLevel(16_000.0, 50L, 1)),
        )
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 45L },
            itemCostBasisProvider = { 14_000.0 },
            maxRelistLossPercentProvider = { 5.0 },
            marketQuoteProvider = { sellQuote.copy(capturedAtEpochMs = nowMs - 1_000L) },
        )
        engine.orderTracker.recordOrderPlaced("SELL", "Enchanted Umber", 16_000.0, 50, nowMs)
        nowMs += 75_000L

        engine.startSellThemOff(ignoreStopLoss = false)
        assertEquals(AutomationMode.SELL_THEM_OFF, engine.mode)
        engine.tick(null, false) // /bz

        // 1. Open BUY + open SELL -> cancels the open BUY first!
        nowMs += 100L
        val cancelBuyClick = engine.tick(ordersBase.copy(activeOrders = listOf(openBuy, openSell)), false)
        assertTrue(cancelBuyClick is AutomationAction.ClickSlot && cancelBuyClick.slotIndex == 10, "Expected open BUY cancel first, got $cancelBuyClick")
        nowMs += 100L
        assertTrue(engine.tick(cancelOptions, false) is AutomationAction.ClickSlot)
        nowMs += 100L
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 10,000 coins from cancelling Buy Order!")

        // 2. Only open SELL remains (best of book, not filled) -> MUST stay running (NOT complete early)!
        nowMs += 3_000L
        val waitAct = engine.tick(ordersBase.copy(containerId = ordersBase.containerId + 1, activeOrders = listOf(openSell)), false)
        assertEquals(AutomationAction.None, waitAct, "Finish selling must stay active while open SELL offers remain")
        assertTrue(engine.isRunning())
        assertTrue(engine.lastMessage.contains("1 open SELL"), "Expected managing-SELL status, got '${engine.lastMessage}'")

        // 3. SELL gets outbid (above stop-loss floor) -> background wake + relist cancels the outbid SELL!
        sellQuote = sellQuote.copy(
            sellOfferPrice = 15_500.0,
            sellOfferLevels = listOf(OrderBookLevel(15_500.0, 500L, 3)),
        )
        engine.notifyBackgroundOutbid()
        nowMs += 200L
        val refreshOrCancel = engine.tick(ordersBase.copy(containerId = ordersBase.containerId + 2, activeOrders = listOf(openSell)), false)
        val outbidCancelClick = if (refreshOrCancel is AutomationAction.ClickSlot && refreshOrCancel.slotIndex == ordersBase.goBackSlot) {
            nowMs += 100L
            engine.tick(ordersBase.copy(containerId = ordersBase.containerId + 3, activeOrders = listOf(openSell)), false)
        } else {
            refreshOrCancel
        }
        assertTrue(
            outbidCancelClick is AutomationAction.ClickSlot && outbidCancelClick.slotIndex == 12,
            "Finish selling must actively cancel outbid SELL offer to relist, got $outbidCancelClick",
        )

        // 4. Simulate SELL fills -> claims coins -> empty Manage Orders -> completes cleanly to purse!
        val claimEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )
        claimEngine.startSellThemOff()
        claimEngine.tick(null, false)
        nowMs += 100L
        val claimSellClick = claimEngine.tick(ordersBase.copy(activeOrders = listOf(filledSell)), false)
        assertTrue(claimSellClick is AutomationAction.ClickSlot && claimSellClick.slotIndex == 12, "Expected claim of filled SELL")
        nowMs += 100L
        claimEngine.onChatMessage("[Bazaar] Claimed 791,000 coins from selling 50x Enchanted Umber at 16,000 each!")
        nowMs += 1_500L
        val finished = claimEngine.tick(ordersBase.copy(containerId = ordersBase.containerId + 1, activeOrders = emptyList()), false)
        assertTrue(
            finished is AutomationAction.Completed && finished.summary.contains("all coins claimed to purse"),
            "Expected Finish selling completion once all orders & coins are cleared, got $finished",
        )
        assertFalse(claimEngine.isRunning())
    }

    @Test
    fun `57 Finish Selling respects stop-loss on outbid SELL by default and bypasses stop-loss when force=true`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val openSell = ActiveOrderEntry(12, "SELL", "Enchanted Umber", 50, 0, 16_000.0, false, "SELL Enchanted Umber", emptyList())
        val crashedQuote = BazaarQuote(
            itemId = "ENCHANTED_UMBER",
            displayName = "Enchanted Umber",
            buyOrderPrice = 11_000.0,
            sellOfferPrice = 12_000.0, // -25% below 16,000 cost basis -> below 5% stop-loss floor!
            buyVolumePerHour = 500.0,
            sellVolumePerHour = 500.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs + 70_000L,
            sellOfferLevels = listOf(OrderBookLevel(12_000.0, 500L, 3)),
        )

        // Normal Finish Selling: holds underwater SELL above stop-loss floor and stays running waiting.
        val normal = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 45L },
            itemCostBasisProvider = { 16_000.0 },
            maxRelistLossPercentProvider = { 5.0 },
            marketQuoteProvider = { crashedQuote.copy(capturedAtEpochMs = nowMs - 1_000L) },
        )
        normal.orderTracker.recordOrderPlaced("SELL", "Enchanted Umber", 16_000.0, 50, nowMs)
        nowMs += 75_000L
        normal.startSellThemOff(ignoreStopLoss = false)
        normal.tick(null, false)
        nowMs += 100L
        assertEquals(
            AutomationAction.None,
            normal.tick(ordersBase.copy(activeOrders = listOf(openSell)), false),
            "Normal Finish Selling must NOT cancel underwater SELL below stop-loss floor",
        )
        assertTrue(normal.isRunning())
        assertTrue(normal.lastMessage.contains("held by stop-loss"))

        // Force Finish Selling (ignoreStopLoss = true): bypasses stop-loss and immediately cancels underwater SELL to relist!
        val forced = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 45L },
            itemCostBasisProvider = { 16_000.0 },
            maxRelistLossPercentProvider = { 5.0 },
            marketQuoteProvider = { crashedQuote.copy(capturedAtEpochMs = nowMs - 1_000L) },
        )
        forced.orderTracker.recordOrderPlaced("SELL", "Enchanted Umber", 16_000.0, 50, nowMs - 75_000L)
        forced.startSellThemOff(ignoreStopLoss = true)
        forced.tick(null, false)
        nowMs += 100L
        val forceCancel = forced.tick(ordersBase.copy(activeOrders = listOf(openSell)), false)
        assertTrue(
            forceCancel is AutomationAction.ClickSlot && forceCancel.slotIndex == 12,
            "Force Finish Selling must bypass stop-loss to cancel & relist underwater SELL, got $forceCancel",
        )
    }

    @Test
    fun `57 Finish Selling waits instead of completing when held item is deferred by sellDepthInvalidatedByGui or recent SELL placement`() {
        var nowMs = 10_000L
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            claimAllCoinsHasCoins = false,
        )
        val invalidatedQuote = BazaarQuote(
            itemId = "ENCHANTED_UMBER",
            displayName = "Enchanted Umber",
            buyOrderPrice = 15_000.0,
            sellOfferPrice = 12_000.0,
            buyVolumePerHour = 500.0,
            sellVolumePerHour = 500.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs,
            sellDepthInvalidatedByGui = true,
        )
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            heldSellItemProvider = { "Enchanted Umber" },
            marketQuoteProvider = { invalidatedQuote },
        )
        engine.startSellThemOff()
        engine.tick(null, false)
        nowMs += 100L
        val act = engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(
            AutomationAction.None,
            act,
            "Finish Selling must wait when held item is deferred by sellDepthInvalidatedByGui, never finish early",
        )
        assertTrue(engine.isRunning())
        assertTrue(engine.lastMessage.contains("market depth"))

        // Also wait if a SELL placement was just confirmed via chat (<5s grace) and Manage Orders momentarily looks empty.
        val recentEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
        )
        recentEngine.startSellThemOff()
        recentEngine.tick(null, false)
        recentEngine.onChatMessage("[Bazaar] Sell Offer Setup! 50x Enchanted Umber for 791,000 coins.")
        nowMs += 300L
        assertEquals(
            AutomationAction.None,
            recentEngine.tick(ordersBase.copy(activeOrders = emptyList()), false),
            "Finish Selling must wait for recently confirmed SELL placement before completing",
        )
        assertTrue(recentEngine.isRunning())
    }
}
