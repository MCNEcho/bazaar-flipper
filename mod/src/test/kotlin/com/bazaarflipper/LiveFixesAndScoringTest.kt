package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarChatEvent
import com.bazaarflipper.client.BazaarChatParser
import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.BazaarScreenKind
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.OrderOutbidDetector
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.ScreenCaptureDump
import com.bazaarflipper.client.TrackedOrder
import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.config.storage.LegacyConfigMigrator
import com.bazaarflipper.engine.EssenceItems
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.ItemStackLimits
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.OrderBookLevel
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

class LiveFixesAndScoringTest {
    @TempDir
    lateinit var tempDir: Path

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

    private fun candidate(itemId: String, displayName: String, buyPrice: Double, sellPrice: Double, qty: Int): FlipCandidate {
        val tax = sellPrice * 0.01
        val net = sellPrice - tax - buyPrice
        return FlipCandidate(
            itemId = itemId,
            displayName = displayName,
            buyOrderPrice = buyPrice,
            sellOfferPrice = sellPrice,
            entryBuyPrice = buyPrice,
            exitSellPrice = sellPrice,
            grossSpread = sellPrice - buyPrice,
            taxRate = 0.01,
            taxPerUnit = tax,
            netProfitPerUnit = net,
            netMarginPercent = (net / buyPrice) * 100.0,
            effectiveHourlyVolume = 100.0,
            volumeUnknown = false,
            buyOrderCount = 10,
            sellOrderCount = 10,
            recommendedQuantity = qty,
            capitalRequired = buyPrice * qty,
            capitalVelocity = 1.0,
            estimatedTotalProfit = net * qty,
            estimatedProfitPerHour = 1_000_000.0,
            score = 1_000_000.0,
        )
    }

    @Test
    fun `OrderFilled while Manage Orders is already open bounces Go Back to refresh instead of flickering Thinking`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val staleRecomb = ActiveOrderEntry(23, "BUY", "Recombobulator 3000", 2, 0, 10_006_299.0, false, "BUY Recombobulator 3000", emptyList())
        val freshFilledRecomb = staleRecomb.copy(filledAmount = 2, isFilled = true, hasClaimable = true)

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxActiveOrdersProvider = { 1 },
            thinkPauseEnabledProvider = { true },
            thinkPauseRangeMsProvider = { 3_000L..4_000L },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        // First sweep sees 1/1 unfilled order -> enters THINKING (3-4s)
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = listOf(staleRecomb)), false))
        assertTrue(engine.status().thinkRemainingSec in 3..4)

        // OrderFilled arrives while Manage Orders is STILL open on screen!
        engine.onChatMessage("[Bazaar] Your Buy Order for 2x Recombobulator 3000 was filled!")
        assertEquals(0, engine.status().thinkRemainingSec)

        // Calling triggerUrgentManageSweep + tick on the STALE open screen MUST click Go Back (slot 30) to refresh!
        nowMs += 100L
        engine.triggerUrgentManageSweep()
        val refreshBack = engine.tick(ordersBase.copy(activeOrders = listOf(staleRecomb)), false) as AutomationAction.ClickSlot
        assertEquals(ordersBase.goBackSlot, refreshBack.slotIndex)
        assertEquals(0, engine.status().thinkRemainingSec, "Must NOT re-enter Thinking on stale screen")

        // Back on MAIN_CATEGORY -> immediately clicks Manage Orders (slot 50)
        nowMs += 100L
        assertEquals(50, (engine.tick(mainAdv, false) as AutomationAction.ClickSlot).slotIndex)

        // Fresh Manage Orders now shows filled Recombobulator -> claims immediately!
        nowMs += 100L
        val claim = engine.tick(ordersBase.copy(activeOrders = listOf(freshFilledRecomb)), false) as AutomationAction.ClickSlot
        assertEquals(23, claim.slotIndex)
        assertEquals(0, claim.button)
    }

    @Test
    fun `plural Claiming orders progress message from Claim All Coins is cleanly ignored`() {
        assertEquals(BazaarChatEvent.Ignored, BazaarChatParser.parse("[Bazaar] Claiming orders..."))
        assertEquals(BazaarChatEvent.Ignored, BazaarChatParser.parse("[Bazaar] Claiming order..."))
        assertEquals(
            BazaarChatEvent.OrderFilled("SELL", 2_176, "Enchanted Mithril"),
            BazaarChatParser.parse("[Bazaar] Your Sell Offer for 2,176x Enchanted Mithril was filled!"),
        )
    }

    @Test
    fun `Claude #1 healthy partial fill does not pin urgentFillPending or block new buys`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val healthyPartial = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Toxic Arrow Poison",
            orderAmount = 1_242,
            filledAmount = 320,
            pricePerUnit = 2_000.0,
            isFilled = false,
            rawTitle = "BUY Toxic Arrow Poison",
            lore = listOf("Filled: 320/1,242 25.8%", "You have 320 items to claim!"),
            hasClaimable = true,
            isPartiallyFilled = true,
        )
        val filledCobble = ActiveOrderEntry(
            slotIndex = 20,
            side = "BUY",
            itemName = "Cobblestone",
            orderAmount = 70,
            filledAmount = 70,
            pricePerUnit = 0.3,
            isFilled = true,
            rawTitle = "BUY Cobblestone",
            lore = listOf("Filled: 70/70 100%!"),
            hasClaimable = true,
        )

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxActiveOrdersProvider = { 5 },
            livePurseProvider = { 50_000_000.0 },
        )
        engine.startAutoFlipPortfolio { excluded ->
            listOf(candidate("RECOMBOBULATOR_3000", "Recombobulator 3000", 10_000_000.0, 10_300_000.0, 2))
                .filter { it.itemId !in excluded }
        }
        engine.tick(null, false)
        engine.onChatMessage("[Bazaar] Your Buy Order for 70x Cobblestone was filled!")
        assertTrue(engine.isUrgentFillPending())

        // Claim filled Cobblestone
        nowMs += 100L
        assertEquals(20, (engine.tick(ordersBase.copy(activeOrders = listOf(healthyPartial, filledCobble)), false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Claimed 70x Cobblestone worth 21.0 coins bought for 0.3 each!")

        // Only healthy partial remains -> urgentFillPending MUST clear and new BUY MUST start!
        nowMs += 1_200L
        val action = engine.tick(ordersBase.copy(activeOrders = listOf(healthyPartial)), false)
        assertFalse(engine.isUrgentFillPending(), "Healthy partial fill must not keep urgentFillPending stuck")
        assertEquals(AutomationAction.CloseScreen, action)
        assertTrue(engine.lastMessage.contains("Recombobulator 3000"), "Expected new BUY to start, got: ${engine.lastMessage}")
    }

    @Test
    fun `Claude #2 dropped bz retries cleanly and triggerUrgentManageSweep never defeats stuck timeout`() {
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            stuckTimeoutMs = 15_000L,
        )
        engine.startAutoFlipPortfolio { emptyList() }
        engine.onChatMessage("[Bazaar] Your Buy Order for 2x Recombobulator 3000 was filled!")

        // Initial /bz sent at t=1_000
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)

        // Repeated triggerUrgentManageSweep calls while screen stays null must NOT freeze stuck timeout;
        // dropped /bz retries at +4s and +8s, then aborts at +15s!
        var retryCount = 0
        var aborted = false
        for (step in 1..40) {
            nowMs += 500L
            engine.triggerUrgentManageSweep()
            val act = engine.tick(null, false)
            if (act is AutomationAction.SendCommand && act.command == "bz") retryCount++
            if (act is AutomationAction.Aborted) {
                aborted = true
                break
            }
        }
        assertEquals(2, retryCount, "Expected 2 /bz retries before stuck timeout")
        assertTrue(aborted, "Stuck timeout must fire when /bz never opens a screen")
    }

    @Test
    fun `PR B v5 to v6 migration backs up v5, disables legacy FIWB and AH polling, queues notice, and stays idempotent`() {
        val path = ConfigStore.defaultPath(tempDir)
        Files.createDirectories(path.parent)
        val v5Json = """
            {
              "schemaVersion": 5,
              "general": {
                "bazaarFlipperUpgrade": "TIER_2",
                "fuckItWeBallMode": true
              },
              "orders": {
                "maxActiveOrders": 7
              },
              "dataSource": {
                "marketSourceMode": "HYBRID",
                "auctionApiEnabled": true
              }
            }
        """.trimIndent()
        Files.writeString(path, v5Json, StandardCharsets.UTF_8)

        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertFalse(loaded.general.developerMode)
        assertTrue(loaded.orders.backgroundRunAndUngrabMouse)
        assertEquals(1.5, loaded.filters.pinnedItemScoreBoost, 1e-9)
        assertEquals(7, loaded.orders.maxActiveOrders)

        val bak = path.resolveSibling("config.json.v5.bak")
        assertTrue(Files.exists(bak), "Expected config.json.v5.bak backup")
        val notice = store.consumePendingNotice()
        assertNotNull(notice, "Expected one-time migration notice")
        assertTrue(notice!!.contains("v5->v${AppConfig.CURRENT_SCHEMA_VERSION}") && notice.contains("config.json.v5.bak"))
        assertNull(store.consumePendingNotice(), "Notice must be one-time only")

        val reparsed = LegacyConfigMigrator.parser.parseToJsonElement(Files.readString(path, StandardCharsets.UTF_8)) as JsonObject
        assertFalse(LegacyConfigMigrator.migrateIfNeeded(reparsed).migrated)
        store.close()
    }

    @Test
    fun `PR B daily limit latch only clears on UTC midnight, disconnect, or clearDailyLimitBlock, and K on sign only stops while running`() {
        var nowMs = 1_766_649_600_000L
        val engine = BazaarAutomationEngine(clockMs = { nowMs })
        engine.onChatMessage("[Bazaar] You have reached the daily Bazaar limit!")
        assertTrue(engine.status().dailyLimitPaused)

        // G/K/failsafe stop() must NOT clear daily limit latch!
        engine.stop("Emergency stop (key K)")
        assertTrue(engine.status().dailyLimitPaused)

        // Disconnect clears it
        engine.onServerDisconnect()
        assertFalse(engine.status().dailyLimitPaused)

        // Re-latch and clear via /bzflip limit clear equivalent
        engine.onChatMessage("[Bazaar] You have reached the daily Bazaar limit!")
        assertTrue(engine.status().dailyLimitPaused)
        engine.clearDailyLimitBlock()
        assertFalse(engine.status().dailyLimitPaused)

        // Sign screen K key: ONLY emergency-stops while automation is running; ignored when idle so typing 'k' works!
        assertEquals(
            BazaarClientController.ContainerKeyAction.NONE,
            BazaarClientController.resolveSignKeyAction(matchesEmergencyStop = true, isAutomationRunning = false),
        )
        assertEquals(
            BazaarClientController.ContainerKeyAction.EMERGENCY_STOP,
            BazaarClientController.resolveSignKeyAction(matchesEmergencyStop = true, isAutomationRunning = true),
        )
    }

    @Test
    fun `high-margin scoring rejects tiny penny flips on big purse, boosts pinned Recombobulator, scales big purse qty, and escalates slow-item avoidance`() {
        val recomb = BazaarQuote(
            itemId = "RECOMBOBULATOR_3000",
            displayName = "Recombobulator 3000",
            buyOrderPrice = 10_006_299.0,
            sellOfferPrice = 10_245_374.0,
            buyVolumePerHour = 120.0,
            sellVolumePerHour = 120.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
        )
        val tinyUmber = BazaarQuote(
            itemId = "ENCHANTED_UMBER",
            displayName = "Enchanted Umber",
            buyOrderPrice = 14_581.0,
            sellOfferPrice = 16_323.0,
            buyVolumePerHour = 15.0,
            sellVolumePerHour = 15.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
        )
        val snap = MarketSnapshot("test", 10_000L, mapOf(recomb.itemId to recomb, tinyUmber.itemId to tinyUmber))
        val bigPurse = 200_000_000.0
        val cfg = ModConfig(
            bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
            flipStyle = FlipStyle.ACTIVE,
            minMarginCoins = 100.0,
            minMarginPercent = 0.5,
            minHourlyVolume = 10.0,
            minEstimatedProfitPerHour = 10_000.0,
            maxOrderBudgetCoins = 100_000_000.0,
            budgetFractionOfPurse = 0.25,
            maxSingleItemPursePercent = 35.0,
        )

        val analysis = FlipScorer.analyzeFlips(snap, cfg, livePurse = bigPurse)
        val recombCand = analysis.passingCandidates.firstOrNull { it.itemId == "RECOMBOBULATOR_3000" }
        assertNotNull(recombCand, "Recombobulator 3000 must pass")
        assertTrue(recombCand!!.recommendedQuantity >= 3, "Big purse should size Recombobulator >= 3x, got ${recombCand.recommendedQuantity}")

        // Tiny Enchanted Umber order rejected on 200M purse by auto min-profit-per-order!
        val umberRej = analysis.rejectedQuotes.firstOrNull { it.quote.itemId == "ENCHANTED_UMBER" }
        assertNotNull(umberRej, "Tiny Enchanted Umber order should be rejected on 200M purse")
        assertTrue(FilterRejectionReason.BELOW_MIN_ESTIMATED_TOTAL_PROFIT in umberRej!!.allReasons)

        // Pinning Recombobulator 3000 boosts its score by pinnedItemScoreBoost (1.5x) without favoritesOnly!
        val pinnedAnalysis = FlipScorer.analyzeFlips(
            snap,
            cfg.copy(pinnedItems = setOf("RECOMBOBULATOR_3000"), pinnedItemScoreBoost = 1.5),
            livePurse = bigPurse,
        )
        val boosted = pinnedAnalysis.passingCandidates.first { it.itemId == "RECOMBOBULATOR_3000" }
        assertEquals(recombCand.score * 1.5, boosted.score, 1e-4)

        // Stronger slow/outbid item avoidance: escalating cooldowns + steeper penalties + recovery on fill
        var t = 1_000_000L
        val tracker = BazaarOrderTracker(clockMs = { t })
        tracker.recordCancelled("BUY", "Soulflow", cancelSuppressSec = 30L, nowMs = t, decision = CancelDecision.OUTBID)
        assertEquals(0.75, tracker.sessionItemScoreMultipliers(t).getValue("SOULFLOW"), 1e-6)
        assertFalse(tracker.isSuppressed("BUY", "Soulflow", t + 31_000L))

        // 2nd outbid -> 120s cooldown & 0.40x score!
        tracker.recordCancelled("BUY", "Soulflow", cancelSuppressSec = 30L, nowMs = t, decision = CancelDecision.OUTBID)
        assertEquals(0.40, tracker.sessionItemScoreMultipliers(t).getValue("SOULFLOW"), 1e-6)
        assertTrue(tracker.isSuppressed("BUY", "Soulflow", t + 115_000L))
        assertFalse(tracker.isSuppressed("BUY", "Soulflow", t + 121_000L))

        // 3rd outbid -> 300s cooldown & 0.20x score!
        tracker.recordCancelled("BUY", "Soulflow", cancelSuppressSec = 30L, nowMs = t, decision = CancelDecision.OUTBID)
        assertEquals(0.20, tracker.sessionItemScoreMultipliers(t).getValue("SOULFLOW"), 1e-6)
        assertTrue(tracker.isSuppressed("BUY", "Soulflow", t + 295_000L))

        // Stale cancel -> 300s cooldown, 2nd stale -> 900s cooldown & 0.10x score!
        tracker.recordCancelled("BUY", "White Gift", cancelSuppressSec = 30L, nowMs = t, decision = CancelDecision.STALE)
        assertTrue(tracker.isSuppressed("BUY", "White Gift", t + 295_000L))
        tracker.recordCancelled("BUY", "White Gift", cancelSuppressSec = 30L, nowMs = t, decision = CancelDecision.STALE)
        assertTrue(tracker.isSuppressed("BUY", "White Gift", t + 895_000L))
        assertEquals(0.10, tracker.sessionItemScoreMultipliers(t).getValue("WHITE_GIFT"), 1e-6)

        // Finding 3: expired stale penalty MUST NOT resurrect when a clean fill happens 26 minutes later!
        val afterDecay = t + 26L * 60_000L
        tracker.recordOrderPlaced("BUY", "White Gift", 3_000.0, 10, afterDecay)
        tracker.recordOrderFilled("BUY", "White Gift", afterDecay + 10_000L)
        assertEquals(1.35, tracker.sessionItemScoreMultipliers(afterDecay + 10_000L).getValue("WHITE_GIFT"), 1e-6)
    }

    @Test
    fun `Claude review fixes - escalated outbid blocks relist, slow Go Back waits for new containerId, and idle backoff refreshes Manage Orders`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptionsCancelOnly = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = 13,
        )
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")

        // Finding 1: 2nd+ outbid cancel activates escalated cooldown and blocks immediate relist!
        var t = 1_000L
        val relistEngine = BazaarAutomationEngine(
            clockMs = { t },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            outbidRelistCooldownSecProvider = { 20L },
            marketTopPriceProvider = { side, _ -> if (side == "BUY") 1_210.0 else 1_400.0 },
        )
        relistEngine.orderTracker.recordCancelled("BUY", "Enchanted Nether Quartz", nowMs = t, decision = CancelDecision.OUTBID)
        t += 35_000L
        relistEngine.orderTracker.recordOrderPlaced("BUY", "Enchanted Nether Quartz", 1_200.0, 160, t)
        t += 45_000L // past 2x escalated outbid cooldown (40s)
        val outbidOrder = ActiveOrderEntry(19, "BUY", "Enchanted Nether Quartz", 160, 0, 1_200.0, false, "BUY Enchanted Nether Quartz", emptyList())
        relistEngine.startAutoFlipPortfolio { listOf(candidate("ENCHANTED_QUARTZ", "Enchanted Nether Quartz", 1_210.1, 1_400.0, 160)) }
        relistEngine.tick(null, false)
        t += 100L
        assertEquals(19, (relistEngine.tick(ordersBase.copy(activeOrders = listOf(outbidOrder)), false) as AutomationAction.ClickSlot).slotIndex)
        t += 100L
        assertEquals(13, (relistEngine.tick(orderOptionsCancelOnly, false) as AutomationAction.ClickSlot).slotIndex)
        relistEngine.onChatMessage("[Bazaar] Cancelled! Refunded 192,000 coins from cancelling Buy Order!")
        assertTrue(relistEngine.orderTracker.isEntrySuppressed("BUY", "Enchanted Nether Quartz", t))
        t += 1_200L
        // Must NOT relist Enchanted Nether Quartz while escalated cooldown is active!
        relistEngine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertFalse(relistEngine.lastMessage.contains("Relisting outbid BUY"), "Escalated cooldown must skip immediate relist: ${relistEngine.lastMessage}")

        // Finding 2: slow server keeping same containerId after Go Back waits cleanly without clearing urgentFillPending!
        var t2 = 1_000L
        val staleRecomb = ActiveOrderEntry(23, "BUY", "Recombobulator 3000", 2, 0, 10_000_000.0, false, "BUY Recombobulator 3000", emptyList())
        val slowEngine = BazaarAutomationEngine(
            clockMs = { t2 },
            actionDelayMsProvider = { 50L },
            maxActiveOrdersProvider = { 1 },
            thinkPauseEnabledProvider = { false },
            cooldownBackoffMs = 3_000L,
        )
        slowEngine.startAutoFlipPortfolio { emptyList() }
        slowEngine.tick(null, false)
        t2 += 100L
        slowEngine.tick(mainAdv, false)
        t2 += 100L
        assertEquals(AutomationAction.None, slowEngine.tick(ordersBase.copy(activeOrders = listOf(staleRecomb)), false))
        slowEngine.onChatMessage("[Bazaar] Your Buy Order for 2x Recombobulator 3000 was filled!")
        t2 += 3_100L
        val goBack = slowEngine.tick(ordersBase.copy(activeOrders = listOf(staleRecomb)), false) as AutomationAction.ClickSlot
        assertEquals(ordersBase.goBackSlot, goBack.slotIndex)
        // 400ms later, SAME stale containerId still showing -> MUST wait (None) and keep urgentFillPending = true!
        t2 += 400L
        assertEquals(AutomationAction.None, slowEngine.tick(ordersBase.copy(activeOrders = listOf(staleRecomb)), false))
        assertTrue(slowEngine.isUrgentFillPending(), "Stale containerId must NOT clear urgentFillPending prematurely")

        // Finding 4: with thinkPauseEnabled=false, idle backoff expiry ALSO refreshes open Manage Orders!
        t2 += 100L
        assertEquals(50, (slowEngine.tick(mainAdv, false) as AutomationAction.ClickSlot).slotIndex)
        t2 += 100L
        assertEquals(AutomationAction.None, slowEngine.tick(ordersBase.copy(containerId = 99, activeOrders = listOf(staleRecomb)), false))
        t2 += 3_200L // idle backoff expires
        val idleRefresh = slowEngine.tick(ordersBase.copy(containerId = 99, activeOrders = listOf(staleRecomb)), false) as AutomationAction.ClickSlot
        assertEquals(ordersBase.goBackSlot, idleRefresh.slotIndex)
    }

    @Test
    fun `Essence bypasses inventory-slot caps up to 50k and sells via Bazaar search without re-buy loop`() {
        // 1. Essence detection & 50,000 cap independent of free inventory slots (even 0 slots!)
        assertTrue(EssenceItems.isEssenceItem("Wither Essence"))
        assertTrue(EssenceItems.isEssenceItem("Crimson Essence", "ESSENCE_CRIMSON"))
        assertFalse(EssenceItems.isEssenceItem("Recombobulator 3000", "RECOMBOBULATOR_3000"))

        assertEquals(50_000, ItemStackLimits.maxUnitsForFreeSlots(0, "Wither Essence", "WITHER_ESSENCE"))
        assertEquals(50_000, ItemStackLimits.maxUnitsForFreeSlots(35, "Wither Essence", "WITHER_ESSENCE"))
        assertEquals(2_240, ItemStackLimits.maxUnitsForFreeSlots(35, "Enchanted Mithril", "ENCHANTED_MITHRIL"))

        val essenceQuote = BazaarQuote(
            itemId = "WITHER_ESSENCE",
            displayName = "Wither Essence",
            buyOrderPrice = 1_600.0,
            sellOfferPrice = 1_820.0,
            buyVolumePerHour = 1_000_000.0,
            sellVolumePerHour = 1_000_000.0,
            buyOrderCount = 20,
            sellOrderCount = 20,
        )
        val highBudgetCfg = ModConfig(
            bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
            flipStyle = FlipStyle.PASSIVE,
            maxOrderBudgetCoins = 120_000_000.0,
            budgetFractionOfPurse = 1.0,
            maxSingleItemPursePercent = 100.0,
            orderSizeLimit = 71_680,
            requireVerifiedBazaarCatalog = false,
        )
        val scored = FlipScorer.evaluateQuote(essenceQuote, highBudgetCfg, livePurse = 200_000_000.0, freeInventorySlots = 1)
        assertNotNull(scored)
        assertEquals(50_000, scored!!.recommendedQuantity, "Essence should bypass 1-slot inv cap and cap at 50,000 (not 71,680)")

        // Manual startBuyOrder rejects > 50,000 for Essence, allows 50,000 even with 0 free slots!
        val manualEngine = BazaarAutomationEngine(
            freeInventorySlotsProvider = { 0 },
            maxOrderBudgetProvider = { 100_000_000.0 },
            livePurseProvider = { 100_000_000.0 },
            maxSingleItemPursePercentProvider = { 100.0 },
            requireVerifiedBazaarCatalogProvider = { false },
            marketTopPriceProvider = { _, _ -> 1_600.0 },
        )
        assertNotNull(manualEngine.startBuyOrder("Wither Essence", 50_001, customUnitPrice = 1_600.0))
        assertNull(manualEngine.startBuyOrder("Wither Essence", 50_000, customUnitPrice = 1_600.0))

        // 2. Claimed Wither Essence (0 items in player inventory!) queues a sell and opens Bazaar Search -> ITEM_DETAIL -> Sell Offer!
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val searchResults = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T05:33:05Z",
                label = "search-wither-essence",
                title = "Bazaar ➜ \"Wither Essence\"",
                screenClass = "ContainerScreen",
                containerId = 20,
                totalSlots = 90,
                containerSlotCount = 54,
                slots = listOf(
                    CapturedSlot(11, 11, false, "minecraft:player_head", 1, "Wither Essence", listOf("Essence", "Click to view details!")),
                ),
            ),
        )
        val essenceDetail = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T05:33:05Z",
                label = "essence-detail",
                title = "Essence ➜ Wither Essence",
                screenClass = "ContainerScreen",
                containerId = 21,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = listOf(
                    CapturedSlot(10, 10, false, "minecraft:golden_horse_armor", 1, "Buy Instantly", emptyList()),
                    CapturedSlot(11, 11, false, "minecraft:hopper", 1, "Sell Instantly", emptyList()),
                    CapturedSlot(13, 13, false, "minecraft:player_head", 1, "Wither Essence", emptyList()),
                    CapturedSlot(15, 15, false, "minecraft:filled_map", 1, "Create Buy Order", emptyList()),
                    CapturedSlot(16, 16, false, "minecraft:map", 1, "Create Sell Offer", listOf("Click to create sell offer!")),
                ),
            ),
        )
        val sellPrice = loadClassified("session-20261225-055812/047-at-what-price-are-you-selling.json")
        val confirmSell = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_818.8, confirmQuantity = 10_000)

        var nowMs = 1_000L
        val clearedPositions = mutableListOf<String>()
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            navigationModeProvider = { BazaarNavigationMode.SEARCH_SIGN },
            livePurseProvider = { 100_000_000.0 },
            freeInventorySlotsProvider = { 0 },
            inventoryItemCountProvider = { 0 }, // Essence is NEVER in player inventory!
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 1_818.9 else 1_601.5 },
            onPositionCleared = { clearedPositions.add(it) },
        )
        engine.startAutoFlipPortfolio { listOf(scored) }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        val filledEssence = ActiveOrderEntry(
            slotIndex = 23,
            side = "BUY",
            itemName = "Wither Essence",
            orderAmount = 10_000,
            filledAmount = 10_000,
            pricePerUnit = 1_601.6,
            isFilled = true,
            rawTitle = "BUY Wither Essence",
            lore = listOf("Filled: 10,000/10,000 100%!", "You have 10,000 items to claim!"),
            hasClaimable = true,
        )
        assertEquals(23, (engine.tick(ordersBase.copy(activeOrders = listOf(filledEssence)), false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Claimed 10,000x Wither Essence worth 16,016,000 coins bought for 1,601.6 each!")

        // After escrow delay, MUST pivot to SELL via Go Back -> Search -> Wither Essence -> Create Sell Offer (NOT buy again!)
        nowMs += 1_200L
        val backClick = engine.tick(ordersBase.copy(activeOrders = emptyList()), false) as AutomationAction.ClickSlot
        assertEquals(ordersBase.goBackSlot, backClick.slotIndex)
        assertTrue(engine.lastMessage.contains("Auto-flip sell: Wither Essence"), "Expected sell flow, got: ${engine.lastMessage}")

        nowMs += 100L
        val searchClick = engine.tick(mainAdv, false) as AutomationAction.ClickSlot
        assertEquals(45, searchClick.slotIndex)

        nowMs += 100L
        val signAction = engine.tick(null, true) as AutomationAction.TypeSignAndSubmit
        assertEquals("Wither Essence", signAction.text)

        nowMs += 100L
        val selectClick = engine.tick(searchResults, false) as AutomationAction.ClickSlot
        assertEquals(11, selectClick.slotIndex)

        nowMs += 100L
        val createSellClick = engine.tick(essenceDetail, false) as AutomationAction.ClickSlot
        assertEquals(16, createSellClick.slotIndex)

        nowMs += 100L
        val priceClick = engine.tick(sellPrice, false) as AutomationAction.ClickSlot
        assertEquals(12, priceClick.slotIndex)

        nowMs += 100L
        val confirmClick = engine.tick(confirmSell, false) as AutomationAction.ClickSlot
        assertEquals(13, confirmClick.slotIndex)
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 10,000x Wither Essence for 18,006,120 coins.")

        // 3. Stale Essence with "None in inventory!" on ITEM_DETAIL clears position cleanly instead of looping!
        val unavailableDetail = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T05:33:05Z",
                label = "essence-detail-empty",
                title = "Essence ➜ Wither Essence",
                screenClass = "ContainerScreen",
                containerId = 22,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = listOf(
                    CapturedSlot(10, 10, false, "minecraft:golden_horse_armor", 1, "Buy Instantly", emptyList()),
                    CapturedSlot(13, 13, false, "minecraft:player_head", 1, "Wither Essence", emptyList()),
                    CapturedSlot(15, 15, false, "minecraft:filled_map", 1, "Create Buy Order", emptyList()),
                    CapturedSlot(16, 16, false, "minecraft:map", 1, "Create Sell Offer", listOf("None in inventory!")),
                ),
            ),
        )
        assertTrue(unavailableDetail.createSellOfferUnavailable)
        val cleanupEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            onPositionCleared = { clearedPositions.add(it) },
        )
        assertNull(cleanupEngine.startSellOffer("Wither Essence"))
        val done = cleanupEngine.tick(unavailableDetail, false)
        assertTrue(done is AutomationAction.Completed)
        assertEquals(listOf("Wither Essence"), clearedPositions)
    }

    @Test
    fun `profit tracker records instant sells against open positions, ignores non-positions, and reverts daily volume on cancel`() {
        var nowMs = 1_798_608_000_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        ledger.onAutoFlipStarted(nowMs)

        // Buy 11,526x Wither Essence for 18,431,030 coins
        ledger.recordBuyFillWithTotalCoins("Wither Essence", 11_526, 18_431_030.0, nowMs, countDailyVolume = false)
        assertEquals(1, ledger.openPositionCount())

        // Unrelated manual instant sell (Flint not in positions) -> returns null, no phantom trade!
        val flintTrade = ledger.recordInstantSell("Flint", 548, 10_796.0, nowMs, countDailyVolume = true)
        assertNull(flintTrade)
        assertEquals(0, ledger.snapshot(nowMs = nowMs).tradeCount)
        assertEquals(10_796.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-4)

        // Instant sell of held Wither Essence -> closes open position & realizes exact profit!
        val essenceTrade = ledger.recordInstantSell("Wither Essence", 11_526, 18_467_944.0, nowMs, countDailyVolume = true)
        assertNotNull(essenceTrade)
        assertEquals(36_914.0, essenceTrade!!.realizedProfit, 1e-2)
        assertEquals(0, ledger.openPositionCount())
        assertNull(ledger.positionFor("Wither Essence"))
        assertEquals(36_914.0, ledger.snapshot(nowMs = nowMs).sessionRealizedProfit, 1e-2)

        // Engine chat wiring: InstantSold triggers callback, and bot-placed today BuyCancelled/SellCancelled revert daily volume!
        val engineLedger = RealizedProfitLedger(clockMs = { nowMs })
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            onTradeVolumeRecorded = { engineLedger.recordTradeVolume(it, nowMs) },
            onTradeVolumeReverted = { engineLedger.revertTradeVolume(it, nowMs) },
            onOrderClaimed = { side, name, qty, total, unit ->
                if (side == "BUY") engineLedger.recordBuyFillWithTotalCoins(name, qty, total, nowMs, countDailyVolume = false)
                else engineLedger.recordSellFillNetProceeds(name, qty, total, unit, 0.01, nowMs, countDailyVolume = false)
            },
            onInstantSold = { name, qty, total ->
                engineLedger.recordInstantSell(name, qty, total, nowMs, countDailyVolume = true)
            },
        )
        val todayUtc = java.time.Instant.ofEpochMilli(nowMs).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
        // Untracked manual BuyCancelled MUST NOT subtract from today's daily volume (Finding #7)!
        engineLedger.recordTradeVolume(5_000_000.0, nowMs)
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 20,100,000 coins from cancelling Buy Order!")
        assertEquals(5_000_000.0, engineLedger.dailyVolumeUsedCoins(nowMs), 1e-4, "Untracked manual buy cancel must not undercount daily volume")

        // Tracked SellCancelled placed today DOES revert its recorded volume; yesterday's order does NOT!
        engine.orderTracker.recordOrderPlaced("SELL", "Corleonite", 800_000.0, 2, nowMs, recordedVolumeCoins = 1_600_000.0, recordedVolumeUtcDate = todayUtc)
        engineLedger.recordTradeVolume(1_600_000.0, nowMs)
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 2x Corleonite from cancelling Sell Offer!")
        assertEquals(5_000_000.0, engineLedger.dailyVolumeUsedCoins(nowMs), 1e-4, "Cancelled today sell offer must revert only its recorded volume")

        engine.orderTracker.recordOrderPlaced("SELL", "Mithril Plate", 10_000_000.0, 1, nowMs, recordedVolumeCoins = 10_000_000.0, recordedVolumeUtcDate = "2020-01-01")
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 1x Mithril Plate from cancelling Sell Offer!")
        assertEquals(5_000_000.0, engineLedger.dailyVolumeUsedCoins(nowMs), 1e-4, "Yesterday's cancelled order must not subtract from today's daily volume")

        // Instant sell via chat clears open position and records realized P&L!
        engine.onChatMessage("[Bazaar] Claimed 2x Corleonite worth 1,094,807 coins bought for 547,403 each!")
        assertEquals(2L, engineLedger.positionFor("Corleonite")?.quantity)
        engine.onChatMessage("[Bazaar] Sold 2x Corleonite for 1,094,807 coins!")
        assertNull(engineLedger.positionFor("Corleonite"))
        assertEquals(1, engineLedger.snapshot(nowMs = nowMs).tradeCount)

        // Signed compact formatting handles positive, zero, and negative profit cleanly
        assertEquals("+1.9M", BazaarClientController.formatSignedCompact(1_900_000.0))
        assertEquals("0", BazaarClientController.formatSignedCompact(0.0))
        assertEquals("-250.0k", BazaarClientController.formatSignedCompact(-250_000.0))
    }

    @Test
    fun `engine recalibration - portfolio sizing, fake-spread defense, volume-aware outbid, and thin sell-bait protection`() {
        // 1. Portfolio capital sizing: 50M cash + 50M tied up = 100M portfolio -> still sizes 2x Recombobulator (20M), not 1x!
        val recomb = BazaarQuote(
            itemId = "RECOMBOBULATOR_3000",
            displayName = "Recombobulator 3000",
            buyOrderPrice = 10_000_000.0,
            sellOfferPrice = 10_260_000.0,
            buyVolumePerHour = 120.0,
            sellVolumePerHour = 120.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
        )
        val cfg = ModConfig(
            bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
            budgetFractionOfPurse = 0.25,
            maxSingleItemPursePercent = 25.0,
            maxOrderBudgetCoins = 50_000_000.0,
            requireVerifiedBazaarCatalog = false,
        )
        val cashOnly = FlipScorer.evaluateQuote(recomb, cfg, livePurse = 50_000_000.0)!!
        val withPortfolio = FlipScorer.evaluateQuote(
            recomb,
            cfg,
            livePurse = 50_000_000.0,
            portfolioCapitalCoins = 100_000_000.0,
        )!!
        assertEquals(1, cashOnly.recommendedQuantity)
        assertEquals(2, withPortfolio.recommendedQuantity, "Portfolio capital 100M should size 2x Recomb even with 50M cash")

        // 2. Fake-spread trap (Enchanted Tender Wood 30k -> 201k = 6.7x spread) rejected by default maxSpreadRatio=1.35
        val tenderWoodTrap = BazaarQuote(
            itemId = "ENCHANTED_TENDER_WOOD",
            displayName = "Enchanted Tender Wood",
            buyOrderPrice = 30_010.0,
            sellOfferPrice = 201_238.0,
            buyVolumePerHour = 25.0,
            sellVolumePerHour = 25.0,
            buyOrderCount = 5,
            sellOrderCount = 5,
        )
        assertNull(FlipScorer.evaluateQuote(tenderWoodTrap, cfg, livePurse = 100_000_000.0))
        // Even if maxSpreadRatio is relaxed to 10.0, margin cap keeps fake spread below Recombobulator 3000!
        val relaxedCfg = cfg.copy(maxSpreadRatio = 10.0, minEstimatedProfitPerHour = 10_000.0, minEstimatedTotalProfitCoins = 1_000.0)
        val ranked = FlipScorer.scoreQuotes(listOf(tenderWoodTrap, recomb), relaxedCfg, livePurse = 100_000_000.0)
        assertEquals("RECOMBOBULATOR_3000", ranked.first().itemId)

        // 3. Volume-aware outbid cancelling: 1 item ahead on a 100/h item holds queue; 50 items ahead (30m wait) cancels!
        var t = 100_000L
        val tracker = BazaarOrderTracker(clockMs = { t })
        val scrapEntry = ActiveOrderEntry(12, "SELL", "Suspicious Scrap", 26, 0, 136_230.8, false, "SELL Suspicious Scrap", emptyList())
        tracker.recordOrderPlaced("SELL", "Suspicious Scrap", 136_230.8, 26, t)
        t += 60_000L
        val tinyOutbidQuote = BazaarQuote(
            itemId = "SUSPICIOUS_SCRAP",
            displayName = "Suspicious Scrap",
            buyOrderPrice = 128_000.0,
            sellOfferPrice = 136_230.7,
            buyVolumePerHour = 100.0,
            sellVolumePerHour = 100.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            sellOfferLevels = listOf(OrderBookLevel(136_230.7, 1L, 1), OrderBookLevel(136_230.8, 26L, 1)),
        )
        val tinyStatus = OrderOutbidDetector.evaluate(tracker.tracked("SELL", "Suspicious Scrap")!!, tinyOutbidQuote)!!
        assertNull(
            tracker.shouldCancel(scrapEntry, 136_230.7, t, outbidRelistCooldownSec = 45L, outbidStatus = tinyStatus, sideHourlyVolume = 100.0, secondSellOfferPrice = 136_230.8),
            "1 item ahead (0.6 min flow) with 0.1c undercut must NOT trigger cancel churn",
        )
        val heavyOutbidQuote = tinyOutbidQuote.copy(
            sellOfferLevels = listOf(OrderBookLevel(136_230.7, 50L, 2), OrderBookLevel(136_230.8, 26L, 1)),
        )
        val heavyStatus = OrderOutbidDetector.evaluate(tracker.tracked("SELL", "Suspicious Scrap")!!, heavyOutbidQuote)!!
        assertEquals(
            CancelDecision.OUTBID,
            tracker.shouldCancel(scrapEntry, 136_230.7, t, outbidRelistCooldownSec = 45L, outbidStatus = heavyStatus, sideHourlyVolume = 100.0, secondSellOfferPrice = 136_230.8),
        )

        // 4. Thin level-1 sell bait guard: Enchanted Sponge at 27,567 with a 2-item bait dump at 19,566 (level 2 = 27,600)
        //    (a) Existing Sell Offer holds instead of cancelling into the bait!
        val spongeEntry = ActiveOrderEntry(13, "SELL", "Enchanted Sponge", 36, 0, 27_566.9, false, "SELL Enchanted Sponge", emptyList())
        tracker.recordOrderPlaced("SELL", "Enchanted Sponge", 27_566.9, 36, t - 60_000L)
        val baitQuote = BazaarQuote(
            itemId = "ENCHANTED_SPONGE",
            displayName = "Enchanted Sponge",
            buyOrderPrice = 18_855.0,
            sellOfferPrice = 19_566.0,
            secondSellOfferPrice = 27_600.0,
            topSellLevelUnits = 2L,
            buyVolumePerHour = 120.0,
            sellVolumePerHour = 120.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            sellOfferLevels = listOf(OrderBookLevel(19_566.0, 2L, 1), OrderBookLevel(27_600.0, 50L, 2)),
        )
        val baitStatus = OrderOutbidDetector.evaluate(tracker.tracked("SELL", "Enchanted Sponge")!!, baitQuote)!!
        assertNull(
            tracker.shouldCancel(spongeEntry, 19_566.0, t, outbidRelistCooldownSec = 45L, outbidStatus = baitStatus, sideHourlyVolume = 120.0, secondSellOfferPrice = 27_600.0),
            "Thin level-1 bait undercut must NOT cancel a profitable Sell Offer",
        )

        //    (b) New Sell Offer undercuts level-2 (27,599.9 via Custom Price slot 16) instead of dumping at 19,565.9!
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val sellPrice = loadClassified("session-20261225-055812/047-at-what-price-are-you-selling.json")
        val invSponge = CapturedSlot(60, 24, true, "minecraft:sponge", 36, "Enchanted Sponge", emptyList())
        val spongeDetail = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T05:36:15Z",
                label = "sponge-detail",
                title = "Sponge ➜ Enchanted Sponge",
                screenClass = "ContainerScreen",
                containerId = 30,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = listOf(
                    CapturedSlot(10, 10, false, "minecraft:golden_horse_armor", 1, "Buy Instantly", emptyList()),
                    CapturedSlot(13, 13, false, "minecraft:sponge", 1, "Enchanted Sponge", emptyList()),
                    CapturedSlot(15, 15, false, "minecraft:filled_map", 1, "Create Buy Order", emptyList()),
                    CapturedSlot(16, 16, false, "minecraft:map", 1, "Create Sell Offer", listOf("Click to create sell offer!")),
                ),
            ),
        )
        var nowMs = 1_000L
        val baitEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            heldSellItemProvider = { "Enchanted Sponge" },
            inventoryItemCountProvider = { name -> if (name == "Enchanted Sponge") 36 else 0 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 19_566.0 else 18_855.0 },
            marketQuoteProvider = { baitQuote },
        )
        baitEngine.startAutoFlipPortfolio { emptyList() }
        baitEngine.tick(null, false)
        nowMs += 100L
        val invClick = baitEngine.tick(ordersBase.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invSponge)), false) as AutomationAction.ClickSlot
        assertEquals(60, invClick.slotIndex)
        nowMs += 100L
        assertEquals(16, (baitEngine.tick(spongeDetail, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        // Must click Custom Price (slot 16), NOT Best Offer -0.1 (slot 12)!
        val customPriceBtn = baitEngine.tick(sellPrice, false) as AutomationAction.ClickSlot
        assertEquals(16, customPriceBtn.slotIndex, "Thin level-1 bait must trigger Custom Price (slot 16)")
        nowMs += 100L
        val signPrice = baitEngine.tick(null, true) as AutomationAction.TypeSignAndSubmit
        assertEquals("27599.9", signPrice.text)

        // 5. Post-SellCancelled inventory-packet settle prevents opening the next cancel screen before the refunded item arrives!
        var t5 = 1_000L
        var corleoniteInInv = 0
        val otherOutbid = ActiveOrderEntry(11, "SELL", "Enchanted Sponge", 34, 0, 20_000.0, false, "SELL Enchanted Sponge", emptyList())
        val cancelRaceEngine = BazaarAutomationEngine(
            clockMs = { t5 },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            outbidRelistCooldownSecProvider = { 10L },
            inventoryItemCountProvider = { name -> if (name == "Corleonite") corleoniteInInv else 0 },
            marketTopPriceProvider = { _, _ -> 18_000.0 },
        )
        cancelRaceEngine.orderTracker.recordOrderPlaced("SELL", "Enchanted Sponge", 20_000.0, 34, t5)
        t5 += 20_000L
        cancelRaceEngine.startAutoFlipPortfolio { emptyList() }
        cancelRaceEngine.tick(null, false)
        cancelRaceEngine.onChatMessage("[Bazaar] Cancelled! Refunded 2x Corleonite from cancelling Sell Offer!")
        // 400ms later, Corleonite inventory packet hasn't landed yet -> MUST wait (None), NOT click slot 11 to cancel Sponge!
        t5 += 400L
        assertEquals(AutomationAction.None, cancelRaceEngine.tick(ordersBase.copy(activeOrders = listOf(otherOutbid)), false))
        // 100ms later, Corleonite lands in inventory -> immediately sells Corleonite!
        corleoniteInInv = 2
        t5 += 100L
        val invCorleonite = CapturedSlot(61, 25, true, "minecraft:prismarine_crystals", 2, "Corleonite", emptyList())
        val sellCorleoniteClick = cancelRaceEngine.tick(ordersBase.copy(activeOrders = listOf(otherOutbid), playerInventorySlots = listOf(invCorleonite)), false) as AutomationAction.ClickSlot
        assertEquals(61, sellCorleoniteClick.slotIndex)
    }

    @Test
    fun `PR 12 Claude review fixes - bait cap and custom-price fallback, stop-loss uses safe price, v6-v7 migration, Essence active-sell guard, separate buy-sell coins, sell-off wait, and stale visibility`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val sellPrice = loadClassified("session-20261225-055812/047-at-what-price-are-you-selling.json")
        val invSponge = CapturedSlot(60, 24, true, "minecraft:sponge", 36, "Enchanted Sponge", emptyList())
        val spongeDetail = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T05:36:15Z",
                label = "sponge-detail-2",
                title = "Sponge ➜ Enchanted Sponge",
                screenClass = "ContainerScreen",
                containerId = 31,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = listOf(
                    CapturedSlot(10, 10, false, "minecraft:golden_horse_armor", 1, "Buy Instantly", emptyList()),
                    CapturedSlot(13, 13, false, "minecraft:sponge", 1, "Enchanted Sponge", emptyList()),
                    CapturedSlot(15, 15, false, "minecraft:filled_map", 1, "Create Buy Order", emptyList()),
                    CapturedSlot(16, 16, false, "minecraft:map", 1, "Create Sell Offer", listOf("Click to create sell offer!")),
                ),
            ),
        )

        // Finding #1 & #2: pending sell with bait dump BELOW stop-loss (19,566 vs 25,000 cost, level 2 = 27,600)
        // MUST use safe price (27,599.9) for stop-loss AND cap extreme level-2 (100,000 -> 19,566 * 1.45 = 28,370.7)!
        // And if server reopens SELL_OFFER_PRICE after custom price submit, MUST fall back to slot 12 (no infinite loop)!
        val extremeBaitQuote = BazaarQuote(
            itemId = "ENCHANTED_SPONGE",
            displayName = "Enchanted Sponge",
            buyOrderPrice = 18_855.0,
            sellOfferPrice = 19_566.0,
            secondSellOfferPrice = 100_000.0,
            topSellLevelUnits = 2L,
            buyVolumePerHour = 120.0,
            sellVolumePerHour = 120.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            sellOfferLevels = listOf(OrderBookLevel(19_566.0, 2L, 1), OrderBookLevel(100_000.0, 50L, 2)),
        )
        var t = 1_000L
        val baitStopLossEngine = BazaarAutomationEngine(
            clockMs = { t },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            itemCostBasisProvider = { 25_000.0 }, // raw 19,566 is -22% below cost (triggers 5% stop-loss if safe price isn't used!)
            inventoryItemCountProvider = { name -> if (name == "Enchanted Sponge") 36 else 0 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 19_566.0 else 18_855.0 },
            marketQuoteProvider = { extremeBaitQuote },
        )
        baitStopLossEngine.startAutoFlipPortfolio { emptyList() }
        baitStopLossEngine.tick(null, false)
        baitStopLossEngine.onChatMessage("[Bazaar] Claimed 36x Enchanted Sponge worth 900,000 coins bought for 25,000 each!")
        t += 100L
        // Finding #2: Must NOT get held by stop-loss; immediately clicks inventory slot 60 to sell!
        val invClick = baitStopLossEngine.tick(ordersBase.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invSponge)), false) as AutomationAction.ClickSlot
        assertEquals(60, invClick.slotIndex)
        t += 100L
        assertEquals(16, (baitStopLossEngine.tick(spongeDetail, false) as AutomationAction.ClickSlot).slotIndex)
        t += 100L
        assertEquals(16, (baitStopLossEngine.tick(sellPrice, false) as AutomationAction.ClickSlot).slotIndex)
        t += 100L
        // Finding #1: Capped at topSell * 1.45 = 28,370.7 (NOT 99,999.9!)
        val signCustom = baitStopLossEngine.tick(null, true) as AutomationAction.TypeSignAndSubmit
        assertEquals("28370.7", signCustom.text)
        // Finding A: If Confirm screen lags (screen == null between sign and Confirm), MUST wait cleanly (NOT send /bz)!
        t += 400L
        assertEquals(AutomationAction.None, baitStopLossEngine.tick(null, false), "Slow server after custom price sign must wait, not send /bz")
        // Finding #1 / A: If server genuinely rejects custom price and reopens SELL_OFFER_PRICE, holds & suppresses instead of dumping into bait!
        t += 100L
        val heldAfterReject = baitStopLossEngine.tick(sellPrice, false)
        assertFalse(heldAfterReject is AutomationAction.ClickSlot && heldAfterReject.slotIndex == 12, "Rejected custom price must NOT sell into bait via slot 12")
        assertTrue(baitStopLossEngine.isSellTemporarilyBlocked("Enchanted Sponge"))

        // Finding B: Shared bait check disagrees NEVER — low-volume (20/h) x1 and 120/h x5 (2.5m wait) are NOT bait in either placement or tracker!
        assertFalse(
            BazaarOrderTracker.isThinSellBait(10_900_000.0, 15_000_000.0, 1L, 20.0, 14_999_999.9),
            "20/h slow item with 1 unit at top must NOT be treated as bait",
        )
        assertFalse(
            BazaarOrderTracker.isThinSellBait(19_566.0, 27_600.0, 5L, 120.0, 27_599.9),
            "120/h item with 5 units (2.5 min queue wait) must NOT be treated as bait",
        )
        assertTrue(
            BazaarOrderTracker.isThinSellBait(19_566.0, 27_600.0, 2L, 120.0, 27_599.9),
            "120/h item with 2 units (1.0 min wait) and >=8% gap IS thin bait",
        )

        // Finding #3 (owner-approved full-pouch Essence sell): selling more Essence than tracked position never corrupts ledger!
        val essenceLedger = RealizedProfitLedger(clockMs = { t })
        essenceLedger.recordBuyFillWithTotalCoins("Wither Essence", 1_000, 1_600_000.0, t, countDailyVolume = false)
        val excessTrade = essenceLedger.recordSellFillNetProceeds("Wither Essence", 41_000, 73_800_000.0, 1_818.2, 0.01, t, countDailyVolume = false)!!
        assertNull(essenceLedger.positionFor("Wither Essence"))
        assertEquals(1_000.0 / 41_000.0 * 73_800_000.0 - 1_600_000.0, excessTrade.realizedProfit, 1.0)

        // Finding #6: v6 -> v7 migration updates ONLY untouched old defaults and preserves custom user values!
        val v6Path = tempDir.resolve("v6_config.json")
        Files.writeString(
            v6Path,
            """
            {
              "schemaVersion": 6,
              "filters": { "maxSpreadRatio": 10.0, "excludeManipulatedFlips": false },
              "orders": { "maxActiveOrders": 14, "outbidRelistCooldownSec": 20 }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val store6 = ConfigStore(v6Path)
        val migrated7 = store6.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, migrated7.schemaVersion)
        assertEquals(1.35, migrated7.filters.maxSpreadRatio, 1e-9)
        assertTrue(migrated7.filters.excludeManipulatedFlips)
        assertEquals(8, migrated7.orders.maxActiveOrders)
        assertEquals(45L, migrated7.orders.outbidRelistCooldownSec)
        assertTrue(Files.exists(v6Path.resolveSibling("v6_config.json.v6.bak")))
        store6.close()

        val v6CustomPath = tempDir.resolve("v6_custom.json")
        Files.writeString(
            v6CustomPath,
            """
            {
              "schemaVersion": 6,
              "filters": { "maxSpreadRatio": 2.5, "excludeManipulatedFlips": true },
              "orders": { "maxActiveOrders": 10, "outbidRelistCooldownSec": 60 }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val storeCustom = ConfigStore(v6CustomPath)
        val migratedCustom = storeCustom.load()
        assertEquals(2.5, migratedCustom.filters.maxSpreadRatio, 1e-9)
        assertEquals(10, migratedCustom.orders.maxActiveOrders)
        assertEquals(60L, migratedCustom.orders.outbidRelistCooldownSec)
        storeCustom.close()

        // Finding E: v6 -> v7 migrates non-Balanced active preset (SAFE 4.0 -> 1.25) AND untouched saved presets map!
        val v6PresetsPath = tempDir.resolve("v6_presets.json")
        Files.writeString(
            v6PresetsPath,
            """
            {
              "schemaVersion": 6,
              "filters": {
                "activePreset": "SAFE",
                "maxSpreadRatio": 4.0,
                "excludeManipulatedFlips": true,
                "presets": {
                  "SAFE": { "minMarginCoins": 250.0, "minMarginPercent": 2.0, "minHourlyVolume": 100.0, "minEstimatedProfitPerHour": 250000.0, "estimatedFillShare": 0.12, "maxSpreadRatio": 4.0, "excludeManipulatedFlips": true },
                  "BALANCED": { "minMarginCoins": 100.0, "minMarginPercent": 0.6, "minHourlyVolume": 40.0, "minEstimatedProfitPerHour": 150000.0, "estimatedFillShare": 0.15, "maxSpreadRatio": 10.0, "excludeManipulatedFlips": false }
                }
              }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val storePresets = ConfigStore(v6PresetsPath)
        val migratedPresets = storePresets.load()
        assertEquals(1.25, migratedPresets.filters.maxSpreadRatio, 1e-9, "SAFE active preset maxSpreadRatio must migrate 4.0 -> 1.25")
        assertEquals(1.35, migratedPresets.filters.presets.getValue("BALANCED").maxSpreadRatio, 1e-9)
        assertTrue(migratedPresets.filters.presets.getValue("BALANCED").excludeManipulatedFlips)
        storePresets.close()

        // Finding #8 & C: "None in inventory!" MUST NOT clear Essence position while a LIVE Manage Orders Sell Offer is open,
        // AND MUST suppress in AUTO_FLIP so leftover Essence never enters an endless reopen loop!
        val cleared = mutableListOf<String>()
        val essenceGuardEngine = BazaarAutomationEngine(
            clockMs = { t },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            onPositionCleared = { cleared.add(it) },
        )
        val liveEssenceSell = ActiveOrderEntry(10, "SELL", "Wither Essence", 2_000, 0, 1_800.0, false, "SELL Wither Essence", emptyList())
        val unavailableDetail = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T05:33:05Z",
                label = "essence-detail-empty-active",
                title = "Essence ➜ Wither Essence",
                screenClass = "ContainerScreen",
                containerId = 32,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = listOf(
                    CapturedSlot(10, 10, false, "minecraft:golden_horse_armor", 1, "Buy Instantly", emptyList()),
                    CapturedSlot(13, 13, false, "minecraft:player_head", 1, "Wither Essence", emptyList()),
                    CapturedSlot(15, 15, false, "minecraft:filled_map", 1, "Create Buy Order", emptyList()),
                    CapturedSlot(16, 16, false, "minecraft:map", 1, "Create Sell Offer", listOf("None in inventory!")),
                ),
            ),
        )
        essenceGuardEngine.startAutoFlipPortfolio { emptyList() }
        essenceGuardEngine.tick(null, false)
        // Live Manage Orders shows active Sell Offer for Wither Essence; a stray SellCancelled/Claimed tries to open it
        essenceGuardEngine.onChatMessage("[Bazaar] Claimed 100x Wither Essence worth 160,000 coins bought for 1,600 each!")
        t += 100L
        val backFromOrders = essenceGuardEngine.tick(ordersBase.copy(activeOrders = listOf(liveEssenceSell)), false) as AutomationAction.ClickSlot
        assertEquals(ordersBase.goBackSlot, backFromOrders.slotIndex)
        t += 100L
        essenceGuardEngine.tick(unavailableDetail, false)
        assertTrue(cleared.isEmpty(), "Live active Sell Offer in Manage Orders must prevent clearing Essence position: $cleared")
        assertTrue(essenceGuardEngine.isSellTemporarilyBlocked("Wither Essence"), "AUTO_FLIP must suppress briefly after None in inventory")

        // Finding C: Two partial claims (500 + 400 on 900) remove tracker record, and empty Manage Orders lets None-in-inventory clear stale leftover!
        essenceGuardEngine.orderTracker.recordOrderPlaced("SELL", "Wither Essence", 1_800.0, 900, t)
        essenceGuardEngine.onChatMessage("[Bazaar] Claimed 900,000 coins from selling 500x Wither Essence at 1,818.2 each!")
        assertNotNull(essenceGuardEngine.orderTracker.tracked("SELL", "Wither Essence"))
        essenceGuardEngine.onChatMessage("[Bazaar] Claimed 720,000 coins from selling 400x Wither Essence at 1,818.2 each!")
        assertNull(essenceGuardEngine.orderTracker.tracked("SELL", "Wither Essence"), "Cumulative partial claims must clear tracked sell")
        essenceGuardEngine.startManageOrders()
        essenceGuardEngine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertNull(essenceGuardEngine.startSellOffer("Wither Essence"))
        assertTrue(essenceGuardEngine.tick(unavailableDetail, false) is AutomationAction.Completed)
        assertEquals(listOf("Wither Essence"), cleared)

        // Finding D: Blacklisted Essence is NEVER auto-sold even when claimed!
        val blEngine = BazaarAutomationEngine(
            clockMs = { t },
            actionDelayMsProvider = { 50L },
            isItemBlacklistedProvider = { name -> name.equals("Wither Essence", ignoreCase = true) },
        )
        blEngine.startAutoFlipPortfolio { emptyList() }
        blEngine.tick(null, false)
        blEngine.onChatMessage("[Bazaar] Claimed 1,000x Wither Essence worth 1,600,000 coins bought for 1,600 each!")
        t += 100L
        // Must NOT pivot to selling blacklisted Wither Essence!
        blEngine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertFalse(blEngine.lastMessage.contains("Auto-flip sell: Wither Essence"), "Blacklisted Essence must never be queued for auto-sell")

        // Finding F: Failed SELL rollback removes its coins from activeOpenOrderCoins!
        val confirmSellFail = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0, confirmQuantity = 100)
        val sellRbEngine = BazaarAutomationEngine(clockMs = { t }, actionDelayMsProvider = { 50L })
        assertNull(sellRbEngine.startSellOffer("Enchanted Wheat"))
        assertEquals(13, (sellRbEngine.tick(confirmSellFail, false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(100_000.0, sellRbEngine.activeOpenOrderCoins(), 1e-2)
        sellRbEngine.onChatMessage("[Bazaar] Placing orders is on cooldown for up to 1 minute!")
        assertEquals(0.0, sellRbEngine.activeOpenOrderCoins(), 1e-2, "Rolled-back SELL must clear activeSellCoinsByItem")

        // Finding #9 & #12: BUY and SELL order coins are tracked separately and published via @Volatile!
        val coinsEngine = BazaarAutomationEngine(clockMs = { t }, actionDelayMsProvider = { 50L })
        coinsEngine.startManageOrders()
        val buyOrder = ActiveOrderEntry(19, "BUY", "Recombobulator 3000", 2, 0, 10_000_000.0, false, "BUY Recombobulator 3000", emptyList())
        val sellOrder = ActiveOrderEntry(10, "SELL", "Recombobulator 3000", 1, 0, 10_250_000.0, false, "SELL Recombobulator 3000", emptyList())
        coinsEngine.tick(ordersBase.copy(activeOrders = listOf(buyOrder, sellOrder)), false)
        assertEquals(20_000_000.0, coinsEngine.activeBuyOrderCoins(), 1e-2, "activeBuyOrderCoins must include BUY only")
        assertEquals(30_250_000.0, coinsEngine.activeOpenOrderCoins(), 1e-2, "activeOpenOrderCoins includes BUY + SELL")

        // Finding #10: SELL_THEM_OFF waits for refunded physical item packet after SellCancelled instead of completing early!
        var t10 = 1_000L
        var scrapInInv = 0
        val sellOffEngine = BazaarAutomationEngine(
            clockMs = { t10 },
            actionDelayMsProvider = { 50L },
            inventoryItemCountProvider = { name -> if (name == "Suspicious Scrap") scrapInInv else 0 },
        )
        sellOffEngine.startSellThemOff()
        sellOffEngine.tick(null, false)
        sellOffEngine.onChatMessage("[Bazaar] Cancelled! Refunded 26x Suspicious Scrap from cancelling Sell Offer!")
        t10 += 400L
        assertEquals(
            AutomationAction.None,
            sellOffEngine.tick(ordersBase.copy(activeOrders = emptyList()), false),
            "Sell-off must wait for refunded item's inventory packet instead of finishing early",
        )
        scrapInInv = 26
        t10 += 100L
        val invScrap = CapturedSlot(62, 26, true, "minecraft:paper", 26, "Suspicious Scrap", emptyList())
        val sellScrapClick = sellOffEngine.tick(ordersBase.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invScrap)), false) as AutomationAction.ClickSlot
        assertEquals(62, sellScrapClick.slotIndex)

        // Finding #11: When freshQuote shows NO outbid (outbidStatus == null) even if stale topPrice disagrees, STALE still triggers!
        var t11 = 1_000L
        val staleEntry = ActiveOrderEntry(19, "BUY", "Corleonite", 2, 0, 500_000.0, false, "BUY Corleonite", emptyList())
        val nonOutbidQuote = BazaarQuote(
            itemId = "CORLEONITE",
            displayName = "Corleonite",
            buyOrderPrice = 500_000.0,
            sellOfferPrice = 550_000.0,
            buyVolumePerHour = 100.0,
            sellVolumePerHour = 100.0,
            buyOrderCount = 5,
            sellOrderCount = 5,
            buyOrderLevels = listOf(OrderBookLevel(500_000.0, 2L, 1)),
        )
        val staleEngine = BazaarAutomationEngine(
            clockMs = { t11 },
            actionDelayMsProvider = { 50L },
            minOrderAgeBeforeCancelSecProvider = { 300L },
            orderCancelMinutesPerMillionProvider = { 1.0 },
            marketTopPriceProvider = { _, _ -> 510_000.0 }, // disagrees with freshQuote's order book
            marketQuoteProvider = { nonOutbidQuote },
        )
        staleEngine.orderTracker.recordOrderPlaced("BUY", "Corleonite", 500_000.0, 2, t11)
        t11 += 400_000L // > 300s stale threshold
        staleEngine.startAutoFlipPortfolio { emptyList() }
        staleEngine.tick(null, false)
        t11 += 100L
        val cancelStale = staleEngine.tick(ordersBase.copy(activeOrders = listOf(staleEntry)), false) as AutomationAction.ClickSlot
        assertEquals(19, cancelStale.slotIndex)
        assertTrue(cancelStale.reason.contains("STALE"), "Expected STALE cancel, got: ${cancelStale.reason}")
    }

    @Test
    fun `custom sell price rejection bouncing back to ITEM_DETAIL caps attempts at 1 instead of looping`() {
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
                OrderBookLevel(110_000.0, 1L, 1), // thin bait level-1
                OrderBookLevel(130_000.0, 50L, 4), // real level-2 price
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
        // Empty Manage Orders triggers inventory-first sell for Enchanted Wheat using safe custom price (129,999.9)
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        nowMs += 100L
        // 1st visit to ITEM_DETAIL -> clicks Create Sell Offer (16)
        val createSell = engine.tick(itemDetail, false) as AutomationAction.ClickSlot
        assertEquals(16, createSell.slotIndex)
        nowMs += 100L
        // SELL_OFFER_PRICE -> clicks Custom Price (16)
        val customBtn = engine.tick(sellPrice, false) as AutomationAction.ClickSlot
        assertEquals(16, customBtn.slotIndex)
        nowMs += 100L
        // Slow sign opening (<1s): waits cleanly without clicking slot 12!
        assertEquals(AutomationAction.None, engine.tick(sellPrice, false))
        nowMs += BazaarAutomationEngine.CUSTOM_PRICE_RECLICK_INTERVAL_MS
        // After 1s wait, re-clicks Custom Price (16), NEVER falling through to Best Offer -0.1 (12)!
        val retryCustomBtn = engine.tick(sellPrice, false) as AutomationAction.ClickSlot
        assertEquals(16, retryCustomBtn.slotIndex, "Slow sign must re-click Custom Price (16), never fall through to Best Offer -0.1 (12)")
        nowMs += 100L
        // Submit custom price on sign (now increments customSellPriceAttempts to 1)
        val signAct = engine.tick(null, true)
        assertTrue(signAct is AutomationAction.TypeSignAndSubmit)
        nowMs += 100L
        // Suppose server rejects the custom price and bounces back to ITEM_DETAIL: must NOT loop back to slot 16!
        val bounceAct = engine.tick(itemDetail, false)
        assertFalse(
            bounceAct is AutomationAction.ClickSlot && bounceAct.slotIndex == 16,
            "Expected engine to hold/abort instead of looping back into Create Sell Offer on ITEM_DETAIL bounce, got: $bounceAct",
        )
        assertTrue(engine.lastMessage.contains("rejected back to item detail", ignoreCase = true))
    }
}
