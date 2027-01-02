package com.bazaarflipper

import com.bazaarflipper.client.AutoRecoveryManager
import com.bazaarflipper.client.AutoRecoveryState
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.AutomationMode
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarChatEvent
import com.bazaarflipper.client.BazaarChatParser
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.RecoveryAction
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.engine.FlipCandidate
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
import java.util.Random

class V034AutoRecoveryAndLagHopTest {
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

    @Test
    fun `61 Auto-Recovery defaults to enabled and migrates v15 configs while respecting explicit v16 opt-out`() {
        assertTrue(AppConfig().orders.autoRecoveryEnabled)
        assertTrue(ModConfig().autoRecoveryEnabled)
        assertTrue(AppConfig.CURRENT_SCHEMA_VERSION >= 16)

        // Existing v15 config with autoRecoveryEnabled=false migrates through v16 with autoRecoveryEnabled=true.
        val v15Json = """
            {
              "schemaVersion": 15,
              "orders": {
                "autoRecoveryEnabled": false
              }
            }
        """.trimIndent()
        val (migrated, warnings) = ConfigStore.decodeResilient(v15Json, "v15.json")
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, migrated.schemaVersion)
        assertTrue(migrated.orders.autoRecoveryEnabled, "v15->v16 migration must enable Auto-Recovery by default")
        assertTrue(warnings.any { it.contains("v15->v16") })

        // Explicit v16 config with autoRecoveryEnabled=false must stay false (user opt-out respected!).
        val v16OptOutJson = """
            {
              "schemaVersion": 16,
              "orders": {
                "autoRecoveryEnabled": false
              }
            }
        """.trimIndent()
        val (optOut, _) = ConfigStore.decodeResilient(v16OptOutJson, "v16.json")
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, optOut.schemaVersion)
        assertFalse(optOut.orders.autoRecoveryEnabled, "Explicit v16 autoRecoveryEnabled=false must be preserved")
    }

    @Test
    fun `61 BazaarChatParser parses ServerTooLaggy and AutoRecoveryManager hops warp home then hub and resumes`() {
        val parsed = BazaarChatParser.parse("[Bazaar] This server is too laggy to use the Bazaar, sorry!")
        assertTrue(parsed is BazaarChatEvent.ServerTooLaggy)
        assertTrue(BazaarChatParser.shouldForwardToEngine("[Bazaar] This server is too laggy to use the Bazaar, sorry!"))

        var nowMs = 10_000L
        val mgr = AutoRecoveryManager(clockMs = { nowMs }, jitterRandom = Random(7L))

        // Trigger lag lobby-hop (attempt 1/2).
        val scheduled = mgr.onServerTooLaggy(
            reason = "[Bazaar] This server is too laggy to use the Bazaar, sorry!",
            maxRetries = 2,
            nowMs = nowMs,
        )
        assertTrue(scheduled is RecoveryAction.Scheduled && scheduled.attempt == 1 && scheduled.waitSeconds == 2)
        assertEquals(AutoRecoveryState.LAG_HOP_DELAY, mgr.state)
        assertTrue(mgr.isActive())
        // During LAG_HOP_DELAY (before any warp is sent), safety pauses are NOT suppressed yet.
        assertFalse(mgr.isSuppressingSafetyPauses())

        // Duplicate lag chat while hop is already active is ignored (no double-scheduling).
        assertEquals(RecoveryAction.None, mgr.onServerTooLaggy("lag", maxRetries = 2, nowMs = nowMs + 500L))

        // After 2s delay -> sends `/warp home`.
        nowMs += AutoRecoveryManager.LAG_HOP_INITIAL_DELAY_MS
        val warpHome = mgr.tick(livePurse = 50_000_000.0, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs)
        assertTrue(warpHome is RecoveryAction.SendCommand && warpHome.command == "warp home", "Expected /warp home, got $warpHome")
        assertEquals(AutoRecoveryState.LAG_HOP_HOME, mgr.state)
        assertTrue(mgr.isSuppressingSafetyPauses())

        // World switch (hasPlayer = false) pauses step cleanly without failing.
        nowMs += 3_000L
        assertEquals(RecoveryAction.None, mgr.tick(livePurse = null, hasPlayer = false, delaySec = 45, maxRetries = 2, nowMs = nowMs))

        // After 6s settle on island -> sends `/hub`.
        nowMs += AutoRecoveryManager.LAG_HOP_SETTLE_MS
        val toHub = mgr.tick(livePurse = 50_000_000.0, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs)
        assertTrue(toHub is RecoveryAction.SendCommand && toHub.command == "hub", "Expected /hub, got $toHub")
        assertEquals(AutoRecoveryState.LAG_HOP_HUB, mgr.state)

        // After 6s settle in hub -> enters VERIFYING_PURSE -> 3s readable purse -> ResumeFlipping!
        nowMs += AutoRecoveryManager.LAG_HOP_SETTLE_MS
        assertEquals(RecoveryAction.None, mgr.tick(livePurse = null, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs))
        assertEquals(AutoRecoveryState.VERIFYING_PURSE, mgr.state)
        assertEquals(RecoveryAction.None, mgr.tick(livePurse = 50_000_000.0, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs))
        nowMs += AutoRecoveryManager.PURSE_STABLE_MS
        val resumed = mgr.tick(livePurse = 50_000_000.0, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs)
        assertTrue(resumed is RecoveryAction.ResumeFlipping && resumed.summary.contains("/warp home -> /hub"))
        assertEquals(AutoRecoveryState.IDLE, mgr.state)
        assertFalse(mgr.isActive())
        assertFalse(mgr.isSuppressingSafetyPauses())

        // Second lag hop within 5m uses attempt 2/2; third lag hop immediately hits GiveUp (retry cap)!
        val hop2 = mgr.onServerTooLaggy("lag 2", maxRetries = 2, nowMs = nowMs + 10_000L)
        assertTrue(hop2 is RecoveryAction.Scheduled && hop2.attempt == 2 && hop2.waitSeconds == 10)
        // Complete hop 2 cleanly
        nowMs += 10_000L + AutoRecoveryManager.LAG_HOP_RETRY_DELAY_MS
        assertTrue(mgr.tick(null, true, 45, 2, nowMs) is RecoveryAction.SendCommand)
        nowMs += AutoRecoveryManager.LAG_HOP_SETTLE_MS
        assertTrue(mgr.tick(null, true, 45, 2, nowMs) is RecoveryAction.SendCommand)
        nowMs += AutoRecoveryManager.LAG_HOP_SETTLE_MS
        mgr.tick(null, true, 45, 2, nowMs)
        mgr.tick(50_000_000.0, true, 45, 2, nowMs)
        nowMs += AutoRecoveryManager.PURSE_STABLE_MS
        assertTrue(mgr.tick(50_000_000.0, true, 45, 2, nowMs) is RecoveryAction.ResumeFlipping)

        // 3rd consecutive lag hop within 5m -> GiveUp!
        val giveUp = mgr.onServerTooLaggy("lag 3", maxRetries = 2, nowMs = nowMs + 5_000L)
        assertTrue(giveUp is RecoveryAction.GiveUp)
        assertEquals(AutoRecoveryState.EXHAUSTED, mgr.state)

        // Separate from reboot counter: reset restores clean state.
        mgr.reset(clearAttempts = true)
        assertEquals(0, mgr.lagHopAttemptsUsed)
        assertEquals(AutoRecoveryState.IDLE, mgr.state)
    }

    @Test
    fun `61 engine pauses AUTO_FLIP and rolls back pending submit on ServerTooLaggy without cancel spam`() {
        var nowMs = 10_000L
        val lagTriggers = ArrayList<String>()
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")

        // 1. AUTO_FLIP: pauses cleanly and invokes onServerTooLaggy once (second lag line ignored while paused).
        val autoEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            onServerTooLaggy = { lagTriggers.add(it) },
        )
        autoEngine.startAutoFlipPortfolio { emptyList() }
        autoEngine.onChatMessage("[Bazaar] This server is too laggy to use the Bazaar, sorry!")
        assertTrue(autoEngine.isPaused(), "AUTO_FLIP must pause immediately on ServerTooLaggy")
        assertEquals(1, lagTriggers.size)
        // Repeat line while already paused does not double-trigger.
        autoEngine.onChatMessage("[Bazaar] This server is too laggy to use the Bazaar, sorry!")
        assertEquals(1, lagTriggers.size)

        // 2. Single BUY_ORDER with pending submit: rolls back tracker & stops cleanly!
        var reverted = 0.0
        val buyEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            livePurseProvider = { 50_000_000.0 },
            maxOrderBudgetProvider = { 10_000_000.0 },
            onTradeVolumeReverted = { reverted += it },
        )
        assertNull(buyEngine.startBuyOrder("Enchanted Diamond", 10))
        buyEngine.tick(null, false)
        nowMs += 100L
        assertTrue(buyEngine.tick(confirmBuy, false) is AutomationAction.ClickSlot)
        assertNotNull(buyEngine.orderTracker.tracked("BUY", "Enchanted Diamond"))

        nowMs += 100L
        buyEngine.onChatMessage("[Bazaar] This server is too laggy to use the Bazaar, sorry!")
        assertEquals(AutomationMode.IDLE, buyEngine.mode)
        assertNull(buyEngine.orderTracker.tracked("BUY", "Enchanted Diamond"))
        assertTrue(reverted > 0.0)
    }

    @Test
    fun `61 ServerTooLaggy preserves pending submit in AUTO_FLIP and confirmedBySetup in single BUY_ORDER, and real kick mid-lag-hop escalates to play sb`() {
        var nowMs = 10_000L
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")

        // 1. Single BUY_ORDER already confirmedBySetup -> lag line must NOT roll back tracker or volume!
        var reverted = 0.0
        val confirmedBuyEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            livePurseProvider = { 50_000_000.0 },
            maxOrderBudgetProvider = { 10_000_000.0 },
            onTradeVolumeReverted = { reverted += it },
        )
        assertNull(confirmedBuyEngine.startBuyOrder("Enchanted Diamond", 10))
        confirmedBuyEngine.tick(null, false)
        nowMs += 100L
        confirmedBuyEngine.tick(confirmBuy, false)
        nowMs += 50L
        confirmedBuyEngine.onChatMessage("[Bazaar] Buy Order Setup! 10x Enchanted Diamond for 10,000 coins.")
        nowMs += 50L
        confirmedBuyEngine.onChatMessage("[Bazaar] This server is too laggy to use the Bazaar, sorry!")
        assertNotNull(confirmedBuyEngine.orderTracker.tracked("BUY", "Enchanted Diamond"), "Confirmed order must NOT be rolled back")
        assertEquals(0.0, reverted, 1e-6)

        // 2. AUTO_FLIP with real pending submit (needsManageVerify) -> lag line preserves tracker & lets resume verify!
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            activeOrders = emptyList(),
            claimAllCoinsHasCoins = false,
        )
        val diamondCand = FlipCandidate(
            itemId = "ENCHANTED_DIAMOND",
            displayName = "Enchanted Diamond",
            buyOrderPrice = 999.9,
            sellOfferPrice = 1_200.1,
            entryBuyPrice = 1_000.0,
            exitSellPrice = 1_200.0,
            grossSpread = 200.0,
            taxRate = 0.0125,
            taxPerUnit = 15.0,
            netProfitPerUnit = 185.0,
            netMarginPercent = 18.5,
            effectiveHourlyVolume = 1_000.0,
            volumeUnknown = false,
            buyOrderCount = 10,
            sellOrderCount = 10,
            recommendedQuantity = 10,
            capitalRequired = 10_000.0,
            capitalVelocity = 2.0,
            estimatedTotalProfit = 1_850.0,
            estimatedProfitPerHour = 3_700.0,
            score = 100_000.0,
        )
        var autoReverted = 0.0
        val mgr = AutoRecoveryManager(clockMs = { nowMs }, jitterRandom = Random(7L))
        val autoEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            livePurseProvider = { 50_000_000.0 },
            maxOrderBudgetProvider = { 10_000_000.0 },
            suppressServerSafetyProvider = { mgr.isSuppressingSafetyPauses() },
            onServerSafetyPause = { reason ->
                mgr.onSafetyPause(reason, enabled = true, delaySec = 45, maxRetries = 3, nowMs = nowMs)
            },
            onServerTooLaggy = { reason ->
                mgr.onServerTooLaggy(reason, enabled = true, maxRetries = 3, nowMs = nowMs)
            },
            onTradeVolumeReverted = { autoReverted += it },
        )
        autoEngine.startAutoFlipPortfolio { listOf(diamondCand) }
        autoEngine.tick(null, false) // /bz
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, autoEngine.tick(ordersEmpty, false)) // starts BUY_ORDER for Enchanted Diamond
        nowMs += 100L
        assertTrue(autoEngine.tick(confirmBuy.copy(confirmUnitPrice = 1_000.0), false) is AutomationAction.ClickSlot) // creates real pendingSubmitVerification!
        assertNotNull(autoEngine.orderTracker.tracked("BUY", "Enchanted Diamond"))
        // Screen closes before Buy Order Setup chat arrives -> enters needsManageVerify, then lag line hits!
        nowMs += 100L
        autoEngine.tick(null, false)
        autoEngine.onChatMessage("[Bazaar] This server is too laggy to use the Bazaar, sorry!")
        assertEquals(0.0, autoReverted, 1e-6, "AUTO_FLIP must NOT falsely roll back pending submit on ServerTooLaggy")
        assertNotNull(autoEngine.orderTracker.tracked("BUY", "Enchanted Diamond"), "Pending submit must remain tracked for post-hop Manage Orders verify")
        assertTrue(autoEngine.isPaused())
        assertEquals(AutoRecoveryState.LAG_HOP_DELAY, mgr.state)
        nowMs += AutoRecoveryManager.LAG_HOP_INITIAL_DELAY_MS
        val warpHome = mgr.tick(50_000_000.0, true, 45, 3, nowMs)
        assertTrue(warpHome is RecoveryAction.SendCommand && warpHome.command == "warp home")
        assertEquals(AutoRecoveryState.LAG_HOP_HOME, mgr.state)

        // Normal warp chat ("Warping...") is suppressed during LAG_HOP_HOME.
        autoEngine.onChatMessage("Warping...")
        assertEquals(AutoRecoveryState.LAG_HOP_HOME, mgr.state)

        // Real Limbo kick mid-lag-hop MUST escalate to full Limbo recovery (/prototype -> /play skyblock)!
        autoEngine.onChatMessage("You were spawned in Limbo.")
        assertEquals(AutoRecoveryState.WAITING_DELAY, mgr.state)
        val waitSec = mgr.remainingWaitSeconds(nowMs)
        assertTrue(waitSec >= AutoRecoveryManager.MIN_DELAY_SEC)
        nowMs += waitSec.toLong() * 1_000L
        val proto = mgr.tick(null, true, 45, 3, nowMs)
        assertTrue(proto is RecoveryAction.SendCommand && proto.command == "prototype", "Escalated Limbo kick must run /prototype first, got $proto")
        assertEquals(AutoRecoveryState.WAITING_PROTOTYPE, mgr.state)
        nowMs += AutoRecoveryManager.PROTOTYPE_SETTLE_MS
        val playSkyblock = mgr.tick(null, true, 45, 3, nowMs)
        assertTrue(playSkyblock is RecoveryAction.SendCommand && playSkyblock.command == "play skyblock", "Escalated Limbo kick must run /play skyblock after /prototype, got $playSkyblock")

        // Resuming from recovery preserves the pending submit and verifies it via /bz!
        autoEngine.resumeFromRecovery()
        assertFalse(autoEngine.isPaused())
        val resumeCmd = autoEngine.tick(null, false)
        assertTrue(resumeCmd is AutomationAction.SendCommand && resumeCmd.command == "bz")
        assertNotNull(autoEngine.orderTracker.tracked("BUY", "Enchanted Diamond"))

        // When Auto-Recovery is explicitly OFF, onServerTooLaggy does NOT schedule warps.
        val offMgr = AutoRecoveryManager(clockMs = { nowMs })
        assertEquals(RecoveryAction.None, offMgr.onServerTooLaggy("lag", enabled = false, maxRetries = 3, nowMs = nowMs))
        assertEquals(AutoRecoveryState.IDLE, offMgr.state)
    }

    @Test
    fun `61 frozen pre-reboot lobby screen=NONE stuck timeout hands off to AutoRecoveryManager and catches delayed Evacuating chat`() {
        var nowMs = 10_000L
        val mgr = AutoRecoveryManager(clockMs = { nowMs }, jitterRandom = Random(7L))
        var recoveryEnabled = true
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            stuckTimeoutMs = 15_000L,
            suppressServerSafetyProvider = { mgr.isSuppressingSafetyPauses() },
            onServerSafetyPause = { reason ->
                mgr.onSafetyPause(reason, enabled = recoveryEnabled, delaySec = 45, maxRetries = 2, nowMs = nowMs)
            },
            onStuckMenuOpenRecovery = { reason ->
                mgr.onServerTooLaggy(reason, enabled = recoveryEnabled, maxRetries = 2, nowMs = nowMs) is RecoveryAction.Scheduled
            },
        )
        engine.startAutoFlipPortfolio { emptyList() }
        // Initial /bz sent, server is frozen right before reboot so screen stays null for 15s!
        assertTrue(engine.tick(null, false) is AutomationAction.SendCommand)
        nowMs += 15_500L
        val stuckAct = engine.tick(null, false)
        assertEquals(AutomationAction.None, stuckAct, "Frozen lobby screen=NONE timeout must pause into AutoRecovery, NOT abort to IDLE")
        assertEquals(AutomationMode.AUTO_FLIP, engine.mode)
        assertTrue(engine.isPaused())
        assertEquals(AutoRecoveryState.LAG_HOP_DELAY, mgr.state)

        // Exact screenshot scenario: `Evacuating to Your Island...` arrives 1s AFTER the stuck timeout -> escalates to /play sb recovery!
        nowMs += 1_000L
        engine.onChatMessage("Evacuating to Your Island...")
        assertEquals(AutoRecoveryState.WAITING_DELAY, mgr.state)
        val waitSec = mgr.remainingWaitSeconds(nowMs)
        assertTrue(waitSec >= AutoRecoveryManager.MIN_DELAY_SEC)
        nowMs += waitSec.toLong() * 1_000L
        val playSb = mgr.tick(null, true, 45, 2, nowMs)
        assertTrue(playSb is RecoveryAction.SendCommand && playSb.command == "play sb")
        nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
        assertTrue(mgr.tick(null, true, 45, 2, nowMs) is RecoveryAction.SendCommand) // /warp home
        nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
        mgr.tick(null, true, 45, 2, nowMs) // -> VERIFYING_PURSE
        mgr.tick(50_000_000.0, true, 45, 2, nowMs)
        nowMs += AutoRecoveryManager.PURSE_STABLE_MS
        assertTrue(mgr.tick(50_000_000.0, true, 45, 2, nowMs) is RecoveryAction.ResumeFlipping)
        // After 5m of clean running post-escalated recovery, lagHopAttemptsUsed must reset back to 0!
        nowMs += AutoRecoveryManager.STABLE_RESET_MS
        mgr.tick(50_000_000.0, true, 45, 2, nowMs)
        assertEquals(0, mgr.lagHopAttemptsUsed, "Escalated recovery success must decay lagHopAttemptsUsed after 5m")

        // When Auto-Recovery is OFF -> stuck timeout still aborts cleanly to IDLE!
        recoveryEnabled = false
        val offEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            stuckTimeoutMs = 15_000L,
            onStuckMenuOpenRecovery = { reason ->
                mgr.onServerTooLaggy(reason, enabled = false, maxRetries = 2, nowMs = nowMs) is RecoveryAction.Scheduled
            },
        )
        offEngine.startAutoFlipPortfolio { emptyList() }
        offEngine.tick(null, false)
        nowMs += 15_500L
        val aborted = offEngine.tick(null, false)
        assertTrue(aborted is AutomationAction.Aborted)
        assertEquals(AutomationMode.IDLE, offEngine.mode)
    }
}
