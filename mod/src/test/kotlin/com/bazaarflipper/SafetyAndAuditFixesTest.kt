package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.ServerSafetyDetector
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterConfig
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.ManipulationDetector
import com.bazaarflipper.engine.ManipulationSeverity
import com.bazaarflipper.engine.PurseOptimizer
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

class SafetyAndAuditFixesTest {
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
    fun `1a outbid BUY relist refuses to rebuy when new top buy makes flip unprofitable (9000 buy vs 2500 sell on 2_1M budget)`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptions = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = 13,
        )
        val outbidBuy = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Wheat",
            orderAmount = 1_000,
            filledAmount = 0,
            pricePerUnit = 2_000.0,
            isFilled = false,
            rawTitle = "BUY Wheat",
            lore = listOf("Order amount: 1,000x", "Price per unit: 2,000 coins"),
        )

        var nowMs = 1_000L
        // Market spiked: top buy is now 9,000 while top sell is only 2,500 -> unprofitable!
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxOrderBudgetProvider = { 2_100_000.0 },
            livePurseProvider = { 20_000_000.0 },
            outbidRelistCooldownSecProvider = { 20L },
            marketTopPriceProvider = { side, _ -> if (side == "BUY") 9_000.0 else 2_500.0 },
        )
        engine.orderTracker.recordOrderPlaced("BUY", "Wheat", 2_000.0, 1_000, nowMs)
        nowMs += 25_000L

        // Even if portfolio provider still had stale Wheat candidate or empty list, live profit check blocks relist!
        engine.startAutoFlipPortfolio { listOf(candidate("WHEAT", "Wheat", 2_000.0, 2_500.0, 1_000)) }
        engine.tick(null, false)
        nowMs += 100L
        // Opens order options to cancel outbid BUY
        assertEquals(19, (engine.tick(ordersBase.copy(activeOrders = listOf(outbidBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(13, (engine.tick(orderOptions, false) as AutomationAction.ClickSlot).slotIndex)

        // Back on empty Manage Orders: MUST NOT relist Wheat at 9,000!
        nowMs += 1_200L
        val afterCancel = engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertFalse(engine.lastMessage.contains("Relisting outbid BUY"), "Unprofitable relist should be skipped, got: ${engine.lastMessage}")
        assertEquals(AutomationAction.None, afterCancel)
    }

    @Test
    fun `1b outbid BUY relist caps quantity to maxOrderBudgetCoins when price rises but flip stays profitable`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptions = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = 13,
        )
        val outbidBuy = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Wheat",
            orderAmount = 1_000,
            filledAmount = 0,
            pricePerUnit = 2_000.0,
            isFilled = false,
            rawTitle = "BUY Wheat",
            lore = listOf("Order amount: 1,000x", "Price per unit: 2,000 coins"),
        )

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxOrderBudgetProvider = { 2_100_000.0 },
            livePurseProvider = { 20_000_000.0 },
            outbidRelistCooldownSecProvider = { 20L },
            marketTopPriceProvider = { side, _ -> if (side == "BUY") 3_000.0 else 4_000.0 },
        )
        engine.orderTracker.recordOrderPlaced("BUY", "Wheat", 2_000.0, 1_000, nowMs)
        nowMs += 25_000L

        // Refreshed flip is still profitable at 3,000.1 -> 3,999.9, but 1,000x would cost 3.0M > 2.1M budget!
        engine.startAutoFlipPortfolio { listOf(candidate("WHEAT", "Wheat", 3_000.1, 3_999.9, 1_000)) }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(19, (engine.tick(ordersBase.copy(activeOrders = listOf(outbidBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(13, (engine.tick(orderOptions, false) as AutomationAction.ClickSlot).slotIndex)

        nowMs += 1_200L
        val relistAction = engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(AutomationAction.CloseScreen, relistAction)
        // floor(2_100_000 * 0.98 / 3_000.1) = 685 (strictly within 2.1M budget with 2% headroom, NOT 1,000!)
        assertTrue(engine.lastMessage.contains("Relisting outbid BUY: 685x Wheat"), "Got: ${engine.lastMessage}")
    }

    @Test
    fun `2 container menu key handler supports emergency stop key K and prioritizes it over G and P`() {
        assertEquals(
            BazaarClientController.ContainerKeyAction.EMERGENCY_STOP,
            BazaarClientController.resolveContainerKeyAction(
                matchesEmergencyStop = true,
                matchesToggleFlipping = false,
                matchesPauseFlipping = false,
            ),
        )
        assertEquals(
            BazaarClientController.ContainerKeyAction.EMERGENCY_STOP,
            BazaarClientController.resolveContainerKeyAction(
                matchesEmergencyStop = true,
                matchesToggleFlipping = true,
                matchesPauseFlipping = true,
            ),
        )
        assertEquals(
            BazaarClientController.ContainerKeyAction.TOGGLE_FLIPPING,
            BazaarClientController.resolveContainerKeyAction(false, true, false),
        )
        assertEquals(
            BazaarClientController.ContainerKeyAction.TOGGLE_PAUSE,
            BazaarClientController.resolveContainerKeyAction(false, false, true),
        )
        assertEquals(
            BazaarClientController.ContainerKeyAction.NONE,
            BazaarClientController.resolveContainerKeyAction(false, false, false),
        )
    }

    @Test
    fun `3 manual bzflip order buy enforces budget, exposure, maxPricePerItem, and orderSizeLimit even when customUnitPrice is null`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 5_000_000.0)

        // Case A: Market price known (5M) -> rejected immediately on startBuyOrder!
        val engineWithMarket = BazaarAutomationEngine(
            maxOrderBudgetProvider = { 1_000_000.0 },
            livePurseProvider = { 500_000_000_000.0 },
            marketTopPriceProvider = { side, _ -> if (side == "BUY") 5_000_000.0 else null },
        )
        val startErr = engineWithMarket.startBuyOrder("Booster Cookie", 71_680, customUnitPrice = null)
        assertNotNull(startErr)
        assertTrue(startErr!!.contains("maxOrderBudgetCoins"))

        // Case B: No market price known at command time -> MUST still abort on CONFIRM_BUY_ORDER!
        val engineNoMarket = BazaarAutomationEngine(
            maxOrderBudgetProvider = { 1_000_000.0 },
            livePurseProvider = { 500_000_000_000.0 },
            marketTopPriceProvider = { _, _ -> null },
        )
        assertNull(engineNoMarket.startBuyOrder("Booster Cookie", 71_680, customUnitPrice = null))
        val confirmAbort = engineNoMarket.tick(confirmBuy, false) as AutomationAction.Aborted
        assertTrue(confirmAbort.closeScreen)
        assertTrue(confirmAbort.reason.contains("maxOrderBudgetCoins"))
        assertFalse(engineNoMarket.isRunning())

        // Case C: Missing confirm unit price on CONFIRM_BUY_ORDER aborts safely instead of blindly confirming!
        val engineMissingPrice = BazaarAutomationEngine(
            maxOrderBudgetProvider = { 1_000_000.0 },
            livePurseProvider = { 500_000_000_000.0 },
        )
        assertNull(engineMissingPrice.startBuyOrder("Booster Cookie", 1, customUnitPrice = null))
        val missingAbort = engineMissingPrice.tick(confirmBuy.copy(confirmUnitPrice = null), false) as AutomationAction.Aborted
        assertTrue(missingAbort.closeScreen)
        assertTrue(missingAbort.reason.contains("missing"))
    }

    @Test
    fun `4 fake-price manipulation checks trigger on properly sorted Bazaar order books`() {
        // Properly sorted normal order book: sell offers ascending (1000 <= 1010), buy orders descending (950 >= 945)
        val normal = BazaarQuote(
            itemId = "ENCHANTED_DIAMOND",
            displayName = "Enchanted Diamond",
            buyOrderPrice = 950.0,
            sellOfferPrice = 1_000.0,
            buyVolumePerHour = 500.0,
            sellVolumePerHour = 500.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            secondBuyOrderPrice = 945.0,
            secondSellOfferPrice = 1_010.0,
            topBuyLevelUnits = 50L,
            topSellLevelUnits = 50L,
        )
        assertNull(ManipulationDetector.assess(normal, null, 500.0))

        // Sorted sell book with fake low bait / gap: level 0 = 800, level 1 = 1000 (-20% below level 2)
        val sellManip = normal.copy(sellOfferPrice = 800.0, secondSellOfferPrice = 1_000.0, topSellLevelUnits = 1L)
        val sellWarn = ManipulationDetector.assess(sellManip, null, 500.0)
        assertNotNull(sellWarn)
        assertEquals(ManipulationSeverity.HIGH, sellWarn!!.severity)
        assertTrue(sellWarn.reasons.any { it.contains("Top sell") && it.contains("below level 2") })

        // Sorted buy book with fake high bid: level 0 = 1200, level 1 = 950 (+26.3% above level 2)
        val buyManip = normal.copy(buyOrderPrice = 1_200.0, sellOfferPrice = 1_300.0, secondSellOfferPrice = 1_310.0, secondBuyOrderPrice = 950.0, topBuyLevelUnits = 1L)
        val buyWarn = ManipulationDetector.assess(buyManip, null, 500.0)
        assertNotNull(buyWarn)
        assertEquals(ManipulationSeverity.HIGH, buyWarn!!.severity)
        assertTrue(buyWarn.reasons.any { it.contains("Top buy") && it.contains("above level 2") })

        // FlipScorer rejects thin top-of-book spikes on properly sorted books
        val cfg = ModConfig(minMarginCoins = 0.0, minMarginPercent = 0.0, minHourlyVolume = 1.0, minEstimatedProfitPerHour = 0.0)
        val sellRej = FlipScorer.analyzeFlips(MarketSnapshot("test", 1L, mapOf(sellManip.itemId to sellManip.copy(buyOrderPrice = 700.0, secondBuyOrderPrice = 695.0))), cfg).rejectedQuotes.single()
        assertTrue(FilterRejectionReason.MANIPULATED_SPREAD in sellRej.allReasons)

        val buyRej = FlipScorer.analyzeFlips(MarketSnapshot("test", 1L, mapOf(buyManip.itemId to buyManip)), cfg).rejectedQuotes.single()
        assertTrue(FilterRejectionReason.MANIPULATED_SPREAD in buyRej.allReasons)
    }

    @Test
    fun `5 player chat cannot trigger daily limit or safety pause, and real daily limit resets at UTC midnight or stop`() {
        var nowMs = 1_766_649_600_000L // 2025-12-25T08:00:00Z
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            livePurseProvider = { 50_000_000.0 },
        )
        engine.startAutoFlipPortfolio { emptyList() }

        // Player chat spoofing attempts MUST ALL be ignored!
        val spoofedMessages = listOf(
            "TrollPlayer: daily bazaar limit",
            "[VIP] TrollPlayer: You have reached the daily Bazaar limit!",
            "§7[250] §b[MVP+] TrollPlayer§f: daily limit reached",
            "Guild > [MVP++] TrollPlayer [TAG]: daily bazaar limit",
            "Party > TrollPlayer: Evacuating to Hub...",
            "Co-op > Friend: Your Buy Order for 52x Tarantula Silk was filled!",
            "From [MVP] TrollPlayer: You reached your daily bazaar limit!",
        )
        for (msg in spoofedMessages) {
            assertTrue(ServerSafetyDetector.isPlayerChatMessage(msg), "Expected player chat detection for: $msg")
            engine.onChatMessage(msg)
            assertFalse(engine.status().dailyLimitPaused, "Spoofed message must NOT block buys: $msg")
            assertFalse(engine.isPaused(), "Spoofed message must NOT pause engine: $msg")
        }

        // Unrelated system message merely mentioning phrase mid-sentence also ignored
        engine.onChatMessage("Patch Notes: We adjusted the daily bazaar limit display in menus.")
        assertFalse(engine.status().dailyLimitPaused)

        // Real server message DOES block buys for the current UTC day
        engine.onChatMessage("§c[Bazaar] You have reached the daily Bazaar limit!")
        assertTrue(engine.status().dailyLimitPaused)
        assertNotNull(engine.startBuyOrder("Wheat", 10, 100.0))

        // Advances past UTC midnight -> auto-clears without restarting the game!
        nowMs += 24L * 3_600_000L
        assertFalse(engine.status().dailyLimitPaused)
        assertNull(engine.startBuyOrder("Wheat", 10, 100.0))

        // And stop() also clears any active daily-limit chat latch cleanly
        engine.onChatMessage("You reached your daily Bazaar limit!")
        assertTrue(engine.status().dailyLimitPaused)
        engine.stop("Manual restart")
        assertFalse(engine.status().dailyLimitPaused)
    }

    @Test
    fun `6 lagged Manage Orders menu does not double-count filled sale profit stats`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        // 100 * 500 * (1 - 0.0125) = 49,375.0 coins to claim (055051/159 lore format)
        val filledSell = ActiveOrderEntry(
            slotIndex = 19,
            side = "SELL",
            itemName = "Enchanted Wheat",
            orderAmount = 100,
            filledAmount = 100,
            pricePerUnit = 500.0,
            isFilled = true,
            rawTitle = "SELL Enchanted Wheat",
            lore = listOf(
                "Offer amount: 100x",
                "Filled: 100/100 100%!",
                "Price per unit: 500.0 coins",
                "You have 49,375.0 coins to claim!",
                "Click to claim!",
            ),
            hasClaimable = true,
            unclaimedCoins = 49_375.0,
        )

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        ledger.recordBuyFill("Enchanted Wheat", 300, 400.0, nowMs)
        var recordedQtyTotal = 0

        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            taxRateProvider = { 0.0125 },
            onOrderFilledOrFlipped = { side, name, qty, price ->
                if (side == "SELL") {
                    recordedQtyTotal += qty
                    ledger.recordSellFill(name, qty, price, 0.0125, nowMs)
                }
            },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)

        // Simulate 3 lagged ticks where the exact same 100-item filled SELL order stays on screen!
        // Because unclaimed total has not dropped yet, nothing is recorded while lagging, and retry clicks are allowed.
        repeat(3) {
            nowMs += 1_200L
            val click = engine.tick(ordersBase.copy(activeOrders = listOf(filledSell)), false) as AutomationAction.ClickSlot
            assertEquals(19, click.slotIndex)
        }
        assertEquals(0, recordedQtyTotal)

        // Once loaded Manage Orders confirms the order is gone -> records 100 ONCE, NOT 300!
        nowMs += 1_200L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(100, recordedQtyTotal)
        assertEquals(1, ledger.snapshot().tradeCount)
        assertEquals(200L, ledger.positionFor("Enchanted Wheat")!!.quantity)

        // A genuinely new finished 100-item SELL order records cleanly with no lingering history!
        nowMs += 3_500L
        val secondClick = engine.tick(ordersBase.copy(activeOrders = listOf(filledSell)), false) as AutomationAction.ClickSlot
        assertEquals(19, secondClick.slotIndex)
        nowMs += 1_200L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(200, recordedQtyTotal)
        assertEquals(2, ledger.snapshot().tradeCount)
    }

    @Test
    fun `7 stale market data via real HybridMarketSource pauses AUTO_FLIP new buys and outbid cancels until API recovers`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        var nowMs = 1_735_200_000_000L
        var apiTimestamp = nowMs - 3_600_000L // API dead for 60 minutes!

        val apiSource = object : MarketSource {
            override val sourceId = "hypixel_bazaar_api"
            override fun latestSnapshot() = MarketSnapshot(
                sourceId = sourceId,
                capturedAtEpochMs = apiTimestamp,
                apiLastUpdatedEpochMs = apiTimestamp,
                quotes = mapOf(
                    "WHEAT" to BazaarQuote("WHEAT", "Wheat", 999.0, 1_100.0, 500.0, 500.0, 10, 10, capturedAtEpochMs = apiTimestamp),
                    "CARROT_ITEM" to BazaarQuote("CARROT_ITEM", "Carrot", 100.0, 150.0, 500.0, 500.0, 10, 10, capturedAtEpochMs = apiTimestamp),
                ),
            )
            override fun requestRefresh() = Unit
        }
        // Even with a fresh GUI browse of Enchanted Potato 5s ago, dead API must stay stale!
        val guiSource = object : MarketSource {
            override val sourceId = "gui_bazaar"
            override fun latestSnapshot() = MarketSnapshot(
                sourceId = sourceId,
                capturedAtEpochMs = nowMs - 5_000L,
                quotes = mapOf(
                    "ENCHANTED_POTATO" to BazaarQuote("ENCHANTED_POTATO", "Enchanted Potato", 500.0, 600.0, null, null, 1, 1, capturedAtEpochMs = nowMs - 5_000L),
                ),
            )
            override fun requestRefresh() = Unit
        }
        val hybrid = HybridMarketSource(apiSource, guiSource, modeProvider = { MarketSourceMode.HYBRID })

        val openBuy = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Wheat",
            orderAmount = 100,
            filledAmount = 0,
            pricePerUnit = 10.0,
            isFilled = false,
            rawTitle = "BUY Wheat",
            lore = emptyList(),
        )
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            outbidRelistCooldownSecProvider = { 20L },
            marketDataStaleProvider = { hybrid.isMarketDataStale(nowMs, 120) },
            marketTopPriceProvider = { side, name ->
                hybrid.latestFreshQuote(name, nowMs, 120)?.let { q ->
                    if (side == "BUY") q.buyOrderPrice else q.sellOfferPrice
                }
            },
        )
        engine.orderTracker.recordOrderPlaced("BUY", "Wheat", 10.0, 100, nowMs)
        nowMs += 25_000L

        engine.startAutoFlipPortfolio { listOf(candidate("CARROT_ITEM", "Carrot", 100.0, 150.0, 100)) }
        engine.tick(null, false)
        nowMs += 100L

        // While API is dead (even with fresh GUI browse): must NOT outbid-cancel openBuy AND must NOT place new BUY for Carrot!
        assertTrue(engine.status().marketDataStale)
        val staleAction = engine.tick(ordersBase.copy(activeOrders = listOf(openBuy)), false)
        assertEquals(AutomationAction.None, staleAction)
        assertTrue(engine.lastMessage.contains("stale", ignoreCase = true))

        // API recovers -> stale becomes false -> resumes trading!
        apiTimestamp = nowMs - 5_000L
        nowMs += 3_500L
        assertFalse(engine.status().marketDataStale)
        val resumedAction = engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(AutomationAction.CloseScreen, resumedAction)
        assertTrue(engine.lastMessage.contains("Carrot"))
    }

    @Test
    fun `8 maxPricePerItem and orderSizeLimit round-trip through AppConfig and are enforced in FlipScorer and automation`() {
        val appCfg = AppConfig(
            filters = FilterConfig(
                maxPricePerItem = 500_000.0,
                orderSizeLimit = 64,
                minMarginCoins = 0.0,
                minMarginPercent = 0.0,
                minHourlyVolume = 1.0,
                minEstimatedProfitPerHour = 0.0,
            ),
        )
        val modCfg = appCfg.toLegacyModConfig()
        assertEquals(500_000.0, modCfg.maxPricePerItem, 1e-9)
        assertEquals(64, modCfg.orderSizeLimit)

        val roundTripped = AppConfig.fromLegacyModConfig(modCfg)
        assertEquals(500_000.0, roundTripped.filters.maxPricePerItem, 1e-9)
        assertEquals(64, roundTripped.filters.orderSizeLimit)

        val expensive = BazaarQuote("BOOSTER_COOKIE", "Booster Cookie", 10_000_000.0, 10_500_000.0, 500.0, 500.0, 10, 10)
        val cheap = BazaarQuote("WHEAT", "Wheat", 10.0, 15.0, 100_000.0, 100_000.0, 10, 10)
        val analysis = FlipScorer.analyzeFlips(
            MarketSnapshot("test", 1L, mapOf(expensive.itemId to expensive, cheap.itemId to cheap)),
            modCfg,
        )
        assertEquals(listOf("WHEAT"), analysis.passingCandidates.map { it.itemId })
        assertEquals(64, analysis.passingCandidates.single().recommendedQuantity)
        assertTrue(FilterRejectionReason.EXCEEDS_MAX_PRICE_PER_ITEM in analysis.rejectedQuotes.single().allReasons)

        // Automation also enforces both limits
        val engine = BazaarAutomationEngine(
            maxPricePerItemProvider = { 500_000.0 },
            orderSizeLimitProvider = { 64 },
            livePurseProvider = { 500_000_000.0 },
        )
        assertTrue(engine.startBuyOrder("Wheat", 65, 10.0)!!.contains("orderSizeLimit"))
        assertTrue(engine.startBuyOrder("Booster Cookie", 1, 1_000_000.0)!!.contains("maxPricePerItem"))
        assertNull(engine.startBuyOrder("Wheat", 64, 10.0))
    }

    @Test
    fun `9 default config keeps fuckItWeBallMode off and preserves user budget and margin`() {
        val modDefaults = ModConfig()
        val appDefaults = AppConfig()
        assertFalse(modDefaults.fuckItWeBallMode)
        assertFalse(appDefaults.general.fuckItWeBallMode)

        val custom = ModConfig(
            maxOrderBudgetCoins = 2_000_000.0,
            minMarginPercent = 5.0,
        )
        val optimized = PurseOptimizer.optimizeForPurse(custom, livePurse = 20_000_000.0)
        assertEquals(2_000_000.0, optimized.maxOrderBudgetCoins, 1e-6)
        assertEquals(5.0, optimized.minMarginPercent, 1e-6)
    }

    @Test
    fun `10 Auction House API polling is disabled by default`() {
        assertFalse(ModConfig().auctionApiEnabled)
        assertFalse(AppConfig().dataSource.auctionApiEnabled)
    }
}
