package com.bazaarflipper

import com.bazaarflipper.client.AutoRecoveryManager
import com.bazaarflipper.client.AutoRecoveryState
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.RecoveryAction
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.SessionAutoUnwindGuard
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.config.storage.SecretsStore
import com.bazaarflipper.profit.RealizedProfitLedger
import com.bazaarflipper.telemetry.DiscordWebhookNotifier
import com.bazaarflipper.telemetry.GitHubUpdateChecker
import com.bazaarflipper.telemetry.WebhookSendResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.util.Random
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class V030Phase3UnattendedOpsRecoveryAndWebhooksTest {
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

    @Test
    fun `1 SessionAutoUnwindGuard uses run baseline for profit target, fires once on timer or daily pct, and tracks remaining minutes`() {
        var nowMs = 1_000_000L
        val guard = SessionAutoUnwindGuard(clockMs = { nowMs })

        // Start run when prior session already had +20M realized profit.
        guard.onAutoFlipStarted(currentRealizedProfitCoins = 20_000_000.0, nowMs = nowMs)
        assertEquals(60, guard.remainingMinutes(configMaxMinutes = 60, nowMs = nowMs))

        // At +24M total (+4M delta), profit target of +5M must NOT fire yet!
        nowMs += 15L * 60_000L
        assertEquals(45, guard.remainingMinutes(configMaxMinutes = 60, nowMs = nowMs))
        assertNull(
            guard.evaluate(
                currentRealizedProfitCoins = 24_000_000.0,
                dailyVolumeUsedCoins = 1_000_000_000.0,
                dailyLimitCoins = 15_000_000_000.0,
                configMaxMinutes = 60,
                configProfitTargetCoins = 5_000_000.0,
                configDailyLimitPercent = 80.0,
                nowMs = nowMs,
            ),
        )

        // At +25.2M total (+5.2M delta >= 5M) -> fires ONCE!
        val profitTrigger = guard.evaluate(
            currentRealizedProfitCoins = 25_200_000.0,
            dailyVolumeUsedCoins = 1_000_000_000.0,
            dailyLimitCoins = 15_000_000_000.0,
            configMaxMinutes = 60,
            configProfitTargetCoins = 5_000_000.0,
            configDailyLimitPercent = 80.0,
            nowMs = nowMs,
        )
        assertNotNull(profitTrigger)
        assertTrue(profitTrigger!!.reason.contains("profit target", ignoreCase = true))
        assertEquals(5_200_000.0, profitTrigger.runProfitDeltaCoins, 1.0)
        // Strictly one-shot: evaluating again returns null.
        assertNull(
            guard.evaluate(
                currentRealizedProfitCoins = 30_000_000.0,
                dailyVolumeUsedCoins = 15_000_000_000.0,
                dailyLimitCoins = 15_000_000_000.0,
                configMaxMinutes = 1,
                configProfitTargetCoins = 1.0,
                configDailyLimitPercent = 1.0,
                nowMs = nowMs + 120_000L,
            ),
        )

        // Command-line override timer (30m) overrides config (0) and fires at 30m.
        guard.onAutoFlipStarted(currentRealizedProfitCoins = 0.0, nowMs = nowMs, runMaxMinutesOverride = 30)
        nowMs += 30L * 60_000L
        val timerTrigger = guard.evaluate(0.0, 0.0, 15_000_000_000.0, 0, 0.0, 0.0, nowMs)
        assertNotNull(timerTrigger)
        assertTrue(timerTrigger!!.reason.contains("30m"))

        // Daily limit percentage threshold (80% of 15B = 12B) fires cleanly.
        guard.onAutoFlipStarted(currentRealizedProfitCoins = 0.0, nowMs = nowMs)
        val dailyTrigger = guard.evaluate(0.0, 12_100_000_000.0, 15_000_000_000.0, 0, 0.0, 80.0, nowMs)
        assertNotNull(dailyTrigger)
        assertTrue(dailyTrigger!!.reason.contains("Daily Bazaar limit", ignoreCase = true))
    }

    @Test
    fun `2 SecretsStore validates Discord webhook URLs, persists separately from config, and DiscordWebhookNotifier delivers valid embeds with backoff`() {
        val secretsFile = tempDir.resolve("secrets.json")
        val store = SecretsStore()
        store.attachAndLoad(secretsFile)

        // Reject invalid / plain HTTP / non-Discord URLs.
        assertNotNull(store.setDiscordWebhookUrl("http://discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz12345"))
        assertNotNull(store.setDiscordWebhookUrl("https://evil.example.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz12345"))
        assertNotNull(store.setDiscordWebhookUrl("https://discord.com/not-a-webhook"))
        assertFalse(store.hasDiscordWebhook())

        val validUrl = "https://discord.com/api/webhooks/123456789012345678/AbCdEfGhIjKlMnOpQrStUvWxYz0123456789"
        assertNull(store.setDiscordWebhookUrl(validUrl))
        assertTrue(store.hasDiscordWebhook())
        assertTrue(SecretsStore.maskWebhookUrl(validUrl).contains("1234…/••••"))
        assertFalse(SecretsStore.maskWebhookUrl(validUrl).contains("AbCdEfGh"))

        // Reload from disk.
        val reloaded = SecretsStore()
        reloaded.attachAndLoad(secretsFile)
        assertEquals(validUrl, reloaded.discordWebhookUrl())

        // Notifier sends valid escaped JSON embed, respects toggles, retries same payload on 429 & test callback.
        val payloads = CopyOnWriteArrayList<String>()
        val sleepCalls = CopyOnWriteArrayList<Long>()
        var alertsOn = false
        var hourlyOn = true
        var nowMs = 1_767_000_000_000L
        // Finding #7: event 1 hits 429 once then succeeds on retry (2 sends), event 2 succeeds (1 send) -> 3 total sends!
        val sendLatch = CountDownLatch(3)
        val notifier = DiscordWebhookNotifier(
            webhookUrlProvider = { reloaded.discordWebhookUrl() },
            alertsEnabledProvider = { alertsOn },
            hourlySummaryEnabledProvider = { hourlyOn },
            modVersionProvider = { "0.3.0" },
            clockMs = { nowMs },
            sleepMs = { ms -> sleepCalls.add(ms) },
            sender = { _, json ->
                payloads.add(json)
                sendLatch.countDown()
                if (payloads.size == 1) WebhookSendResult(429, retryAfterMs = 5_000L)
                else WebhookSendResult(204)
            },
        )

        // Alerts disabled -> returns false, queues nothing.
        assertFalse(notifier.notifyAlertPause("Daily limit reached", 4, "+1.2M"))

        // Hourly enabled -> enqueues valid JSON with special chars safely escaped.
        assertTrue(notifier.notifyHourlySummary("+5.4M", "+2.7M/h", "2.1B / 15.0B", "+257k", 12, 34))
        alertsOn = true
        assertTrue(notifier.notifyAlertPause("Server safety \"reboot\"\nLine 2", 6, "+5.4M"))
        assertTrue(sendLatch.await(3, TimeUnit.SECONDS))
        assertEquals(3, payloads.size, "429-rejected payload must be retried instead of dropped")
        assertEquals(payloads[0], payloads[1], "Retry must resend the exact same rejected payload")
        assertTrue(sleepCalls.any { it >= 5_000L }, "429 Retry-After must back off before retry")

        val parsed = Json.parseToJsonElement(payloads[2]).jsonObject
        val embed = parsed["embeds"]!!.jsonArray[0].jsonObject
        assertEquals("Automation Alert / Paused", embed["title"]!!.jsonPrimitive.content)
        assertTrue(embed["description"]!!.jsonPrimitive.content.contains("\"reboot\""))

        // Test webhook callback works end-to-end.
        val testLatch = CountDownLatch(1)
        var testOk = false
        notifier.sendTestWebhook { ok, _ ->
            testOk = ok
            testLatch.countDown()
        }
        assertTrue(testLatch.await(3, TimeUnit.SECONDS))
        assertTrue(testOk)
        notifier.shutdown()
    }

    @Test
    fun `3 AutoRecoveryManager waits, runs play sb then warp home with safety suppression, verifies purse, and enforces retry cap`() {
        var nowMs = 10_000L
        val mgr = AutoRecoveryManager(clockMs = { nowMs }, jitterRandom = Random(42L))

        // Disabled -> never schedules.
        assertEquals(
            RecoveryAction.None,
            mgr.onSafetyPause("Server safety auto-pause (you were spawned in limbo)", enabled = false, delaySec = 45, maxRetries = 2, nowMs = nowMs),
        )
        // Non-recoverable reason (daily limit) -> never schedules even when enabled.
        assertEquals(
            RecoveryAction.None,
            mgr.onSafetyPause("Daily Bazaar limit reached", enabled = true, delaySec = 45, maxRetries = 2, nowMs = nowMs),
        )

        // Recoverable Limbo kick -> schedules attempt 1/2.
        val scheduled = mgr.onSafetyPause("Server safety auto-pause (you were spawned in limbo)", enabled = true, delaySec = 45, maxRetries = 2, nowMs = nowMs)
        assertTrue(scheduled is RecoveryAction.Scheduled && scheduled.attempt == 1 && scheduled.waitSeconds in 30..60)
        assertFalse(mgr.isSuppressingSafetyPauses())

        // After wait -> sends `/play sb` and enables safety-pattern suppression.
        nowMs += (scheduled as RecoveryAction.Scheduled).waitSeconds.toLong() * 1_000L
        val playSb = mgr.tick(livePurse = null, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs)
        assertTrue(playSb is RecoveryAction.SendCommand && playSb.command == "play sb")
        assertTrue(mgr.isSuppressingSafetyPauses())

        // After 10s settle -> sends `/warp home`.
        nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
        val warpHome = mgr.tick(livePurse = null, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs)
        assertTrue(warpHome is RecoveryAction.SendCommand && warpHome.command == "warp home")

        // After 10s settle -> enters VERIFYING_PURSE; purse readable for 3s -> ResumeFlipping!
        nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
        assertEquals(RecoveryAction.None, mgr.tick(livePurse = null, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs))
        assertEquals(AutoRecoveryState.VERIFYING_PURSE, mgr.state)
        assertEquals(RecoveryAction.None, mgr.tick(livePurse = 50_000_000.0, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs))
        nowMs += AutoRecoveryManager.PURSE_STABLE_MS
        val resumed = mgr.tick(livePurse = 50_000_000.0, hasPlayer = true, delaySec = 45, maxRetries = 2, nowMs = nowMs)
        assertTrue(resumed is RecoveryAction.ResumeFlipping)
        assertEquals(AutoRecoveryState.IDLE, mgr.state)
        assertFalse(mgr.isSuppressingSafetyPauses())

        // Second kick within 5m uses attempt 2/2; if purse fails to appear past timeout -> GiveUp (retry cap)!
        val retry2 = mgr.onSafetyPause("Server safety auto-pause (evacuating to hub)", enabled = true, delaySec = 30, maxRetries = 2, nowMs = nowMs)
        assertTrue(retry2 is RecoveryAction.Scheduled && retry2.attempt == 2)
        nowMs += (retry2 as RecoveryAction.Scheduled).waitSeconds.toLong() * 1_000L
        assertTrue(mgr.tick(null, true, 30, 2, nowMs) is RecoveryAction.SendCommand)
        nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
        assertTrue(mgr.tick(null, true, 30, 2, nowMs) is RecoveryAction.SendCommand)
        nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
        mgr.tick(null, true, 30, 2, nowMs)
        nowMs += AutoRecoveryManager.PURSE_VERIFY_TIMEOUT_MS
        val giveUp = mgr.tick(null, true, 30, 2, nowMs)
        assertTrue(giveUp is RecoveryAction.GiveUp)
        assertEquals(AutoRecoveryState.EXHAUSTED, mgr.state)

        // Engine integration: suppressServerSafetyProvider blocks warp pause during recovery,
        // while normal safety pause triggers onServerSafetyPause!
        var suppressed = true
        val pausedReasons = ArrayList<String>()
        val engine = BazaarAutomationEngine(
            suppressServerSafetyProvider = { suppressed },
            onServerSafetyPause = { pausedReasons.add(it) },
        )
        engine.startAutoFlipPortfolio { emptyList() }
        engine.onChatMessage("Warping...")
        assertFalse(engine.isPaused(), "Warp chat must be suppressed while recovery is transitioning")
        assertTrue(pausedReasons.isEmpty())

        suppressed = false
        engine.onChatMessage("Evacuating to Hub...")
        assertTrue(engine.isPaused())
        assertEquals(1, pausedReasons.size)
    }

    @Test
    fun `4 GitHubUpdateChecker compares SemVer accurately, ignores drafts and prereleases, and emits single chat notice`() {
        assertTrue(GitHubUpdateChecker.isNewerVersion("0.3.0", "0.2.0"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v0.3.0", "0.3.0-beta.1"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v0.2.0", "0.2.0"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("0.1.9", "0.2.0"))

        val draftJson = """{"tag_name":"v9.9.9","draft":true,"prerelease":false,"html_url":"https://github.com/MCNEcho/bazaar-flipper/releases/tag/v9.9.9"}"""
        assertNull(GitHubUpdateChecker.parseLatestRelease(draftJson, "0.2.0"))

        val preJson = """{"tag_name":"v0.3.0-rc.1","draft":false,"prerelease":true,"html_url":"https://github.com/MCNEcho/bazaar-flipper/releases/tag/v0.3.0-rc.1"}"""
        assertNull(GitHubUpdateChecker.parseLatestRelease(preJson, "0.2.0"))

        val releaseJson = """{"tag_name":"v0.3.0","draft":false,"prerelease":false,"html_url":"https://github.com/MCNEcho/bazaar-flipper/releases/tag/v0.3.0"}"""
        val latch = CountDownLatch(1)
        val checker = GitHubUpdateChecker(
            currentVersionProvider = { "0.2.0" },
            enabledProvider = { true },
            fetcher = { releaseJson },
        )
        checker.checkAsyncOnce { latch.countDown() }
        assertTrue(latch.await(3, TimeUnit.SECONDS))
        val notice = checker.consumePendingNotice()
        assertNotNull(notice)
        assertTrue(notice!!.contains("v0.3.0") && notice.contains("v0.2.0"))
        assertNull(checker.consumePendingNotice(), "Chat notice must fire only once per session")
        checker.shutdown()
    }

    @Test
    fun `5 Schema v12 to v13 migration creates backup and defaults Phase 3 fields, and normal SELL claim never drops sibling escape reservation`() {
        val v12Path = tempDir.resolve("config.json")
        Files.writeString(
            v12Path,
            """
            {
              "schemaVersion": 12,
              "filters": { "spikeRejectionEnabled": true, "maxSpikeAbove7dMedianPercent": 20.0 },
              "orders": { "dynamicSlotScalingEnabled": true, "purseFloorReserveCoins": 2500000.0 }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val store = ConfigStore(v12Path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertTrue(Files.exists(tempDir.resolve("config.json.v12.bak")))
        assertTrue(loaded.orders.dynamicSlotScalingEnabled)
        assertEquals(2_500_000.0, loaded.orders.purseFloorReserveCoins, 1e-6)
        assertTrue(loaded.general.updateCheckEnabled)
        assertEquals(0, loaded.orders.sessionAutoUnwindMinutes)
        assertEquals(0.0, loaded.orders.sessionProfitTargetCoins, 1e-6)
        assertEquals(0.0, loaded.orders.sessionDailyLimitStopPercent, 1e-6)
        assertFalse(loaded.orders.autoRecoveryEnabled)
        assertEquals(45, loaded.orders.autoRecoveryDelaySec)
        assertEquals(3, loaded.orders.autoRecoveryMaxRetries)
        assertFalse(loaded.orders.discordWebhookAlertsEnabled)
        assertFalse(loaded.orders.discordHourlySummaryEnabled)
        store.close()
        // Verify secrets are NEVER written into config.json.
        assertFalse(Files.readString(v12Path, StandardCharsets.UTF_8).contains("discordWebhookUrl"))

        // PR #30 non-blocking follow-up: claiming a normal SELL at 1.2M must NOT remove a resting escape SELL reservation at 900k!
        val confirmSellBase = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
        var tNow = 10_000L
        val engine = BazaarAutomationEngine(
            clockMs = { tNow },
            actionDelayMsProvider = { 50L },
            maxRelistLossPercentProvider = { 5.0 },
            timedStopLossEscapeMinutesProvider = { 60 },
            maxSessionStopLossCoinsProvider = { 5_000_000.0 },
            taxRateProvider = { 0.01 },
            itemCostBasisProvider = { 1_000_000.0 },
        )
        engine.orderJournal.recordStopLossHeld("Null Ovoid", 900_000.0, "Underwater", tNow - 65L * 60_000L)
        engine.startSellOffer("Null Ovoid", customUnitPrice = 900_000.0)
        tNow += 100L
        assertTrue(engine.tick(confirmSellBase.copy(confirmUnitPrice = 900_000.0, confirmQuantity = 10, hasCooldownWarning = false), false) is AutomationAction.ClickSlot)
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 10x Null Ovoid for 9,000,000 coins")
        val escapeLoss = (1_000_000.0 - 900_000.0 * 0.99) * 10.0
        assertEquals(escapeLoss, engine.sessionStopLossEscapeSpent(), 1.0)

        // Normal SELL at 1.2M fills & is claimed -> must NOT touch the 900k escape reservation!
        engine.onChatMessage("[Bazaar] Claimed 11,880,000 coins from selling 10x Null Ovoid at 1,200,000 each!")
        assertEquals(escapeLoss, engine.sessionStopLossEscapeSpent(), 1.0)
    }

    @Test
    fun `6 Review regressions mid-flow resumeFromRecovery, start clears paused, manual warp excluded, Limbo after transfer pause, profit reset resync, session volume across midnight, and manual cancel with sibling`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val confirmSellBase = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
        var nowMs = 10_000L

        // (a) Finding #1 & #3 & #9: mid-flow hub kick -> resumeFromRecovery() cleanly re-sends `/bz` instead of 15s stuck timeout;
        //     startSellThemOff / startAutoFlipPortfolio while paused clears `paused = false`;
        //     and hub kick during SELL_THEM_OFF also fires onServerSafetyPause!
        val safetyCallbacks = ArrayList<String>()
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            onServerSafetyPause = { safetyCallbacks.add(it) },
        )
        engine.startAutoFlipPortfolio { emptyList() }
        // Advance into Manage Orders (mid-flow where openedBzCommandSent=true and screen was open)
        val openBz = engine.tick(null, false)
        assertTrue(openBz is AutomationAction.SendCommand && openBz.command == "bz")
        nowMs += 100L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)

        // World transfer pauses engine BEFORE Limbo chat arrives (Finding #2!) -> Limbo chat STILL triggers recovery callback!
        engine.pause("World switch detected (awaiting server status)")
        engine.onChatMessage("You were spawned in Limbo.")
        assertEquals(1, safetyCallbacks.size, "Limbo chat after transfer pause must still trigger recovery")
        assertTrue(engine.isPaused())

        // Resume via resumeFromRecovery() with NO screen open (world switch closed container) -> MUST send `/bz`, NOT stuck timeout!
        nowMs += 30_000L
        engine.resumeFromRecovery()
        assertFalse(engine.isPaused())
        val afterRecovery = engine.tick(null, false)
        assertTrue(afterRecovery is AutomationAction.SendCommand && afterRecovery.command == "bz", "Expected fresh /bz after recovery, got $afterRecovery")

        // Starting Sell-Off or new Auto-Flip while paused MUST clear paused = false (Finding #3)!
        engine.pause("Waiting recovery")
        assertTrue(engine.isPaused())
        engine.startSellThemOff()
        assertFalse(engine.isPaused(), "startSellThemOff must clear paused")

        // Hub kick during SELL_THEM_OFF triggers onServerSafetyPause (Finding #9)!
        engine.onChatMessage("Evacuating to Hub...")
        assertEquals(2, safetyCallbacks.size, "Hub kick during SELL_THEM_OFF must trigger recovery callback")
        assertTrue(engine.isPaused())
        engine.startAutoFlipPortfolio { emptyList() }
        assertFalse(engine.isPaused(), "startAutoFlipPortfolio must clear paused")

        // (b) Finding #5: Manual warps ("Warping...", "Sending to server") are NOT recoverable; kicks/reboots/Limbo ARE!
        assertFalse(AutoRecoveryManager.isRecoverableSafetyPause("Server safety auto-pause (warping...)"))
        assertFalse(AutoRecoveryManager.isRecoverableSafetyPause("Server safety auto-pause (sending to server)"))
        assertFalse(AutoRecoveryManager.isRecoverableSafetyPause("Server safety auto-pause (sending you to)"))
        assertTrue(AutoRecoveryManager.isRecoverableSafetyPause("Server safety auto-pause (evacuating to hub)"))
        assertTrue(AutoRecoveryManager.isRecoverableSafetyPause("Server safety auto-pause (you were spawned in limbo)"))
        assertTrue(AutoRecoveryManager.isRecoverableSafetyPause("Server safety auto-pause (a kick occurred in your connection)"))

        // (c) Finding #8: resyncProfitBaseline preserves timer while resetting profit target baseline after /bzflip profit reset.
        val guard = SessionAutoUnwindGuard(clockMs = { nowMs })
        guard.onAutoFlipStarted(currentRealizedProfitCoins = 20_000_000.0, nowMs = nowMs)
        nowMs += 20L * 60_000L
        guard.resyncProfitBaseline(0.0)
        assertEquals(40, guard.remainingMinutes(60, nowMs), "Timer must be preserved across profit reset")
        val targetHit = guard.evaluate(5_100_000.0, 0.0, 15_000_000_000.0, 60, 5_000_000.0, 0.0, nowMs)
        assertNotNull(targetHit, "Profit target must fire at +5.1M after profit reset, not wait for +25M")

        // (d) Finding #10: sessionVolumeCoins survives UTC midnight without resetting!
        var utcMs = 1_767_138_900_000L // 2025-12-30T23:55:00Z
        val ledger = RealizedProfitLedger(clockMs = { utcMs })
        ledger.recordTradeVolume(200_000_000.0, utcMs)
        utcMs += 10L * 60_000L // cross UTC midnight into next day!
        val snapAfterMidnight = ledger.snapshot(nowMs = utcMs)
        assertEquals(0.0, snapAfterMidnight.dailyVolumeUsedCoins, 1e-6, "Daily limit volume resets at UTC midnight")
        assertEquals(200_000_000.0, snapAfterMidnight.sessionVolumeCoins, 1e-6, "Session volume must persist across UTC midnight")

        // (e) Finding #12: manual SELL cancel chat alongside a non-escape sibling SELL does NOT drop the escape reservation!
        var t2 = 10_000L
        val sibEngine = BazaarAutomationEngine(
            clockMs = { t2 },
            actionDelayMsProvider = { 50L },
            maxRelistLossPercentProvider = { 5.0 },
            timedStopLossEscapeMinutesProvider = { 60 },
            maxSessionStopLossCoinsProvider = { 5_000_000.0 },
            taxRateProvider = { 0.01 },
            itemCostBasisProvider = { 1_000_000.0 },
        )
        sibEngine.orderJournal.recordStopLossHeld("Null Ovoid", 900_000.0, "Underwater", t2 - 65L * 60_000L)
        // Place escape SELL at 900k (1.09M loss) + normal SELL at 1.2M (0 loss) -> 2 active SELLs, 1 escape reservation!
        sibEngine.startSellOffer("Null Ovoid", customUnitPrice = 900_000.0)
        t2 += 100L
        assertTrue(sibEngine.tick(confirmSellBase.copy(confirmUnitPrice = 900_000.0, confirmQuantity = 10, hasCooldownWarning = false), false) is AutomationAction.ClickSlot)
        sibEngine.onChatMessage("[Bazaar] Sell Offer Setup! 10x Null Ovoid for 9,000,000 coins")
        sibEngine.startSellOffer("Null Ovoid", customUnitPrice = 1_200_000.0)
        t2 += 100L
        assertTrue(sibEngine.tick(confirmSellBase.copy(confirmUnitPrice = 1_200_000.0, confirmQuantity = 10, hasCooldownWarning = false), false) is AutomationAction.ClickSlot)
        sibEngine.onChatMessage("[Bazaar] Sell Offer Setup! 10x Null Ovoid for 12,000,000 coins")
        val escLoss = (1_000_000.0 - 900_000.0 * 0.99) * 10.0
        assertEquals(escLoss, sibEngine.sessionStopLossEscapeSpent(), 1.0)
        // Manual cancel chat (no price) -> hasNonEscapeSibling is true, so escape reservation stays intact!
        sibEngine.onChatMessage("[Bazaar] Cancelled! Refunded 10x Null Ovoid from cancelling Sell Offer!")
        assertEquals(escLoss, sibEngine.sessionStopLossEscapeSpent(), 1.0, "Manual SELL cancel with non-escape sibling must not drop escape reservation")

        // (f) Re-review blocking regression: user-initiated pause (P) AND P-cancel during recovery MUST NOT
        //     auto-recover when a subsequent hub kick / Limbo / reboot notice arrives!
        var t3 = 10_000L
        val userPauseCallbacks = ArrayList<String>()
        val userPauseEngine = BazaarAutomationEngine(
            clockMs = { t3 },
            actionDelayMsProvider = { 50L },
            onServerSafetyPause = { userPauseCallbacks.add(it) },
        )
        userPauseEngine.startAutoFlipPortfolio { emptyList() }
        // Case 1: User manually presses P -> userPaused = true -> hub kick must NOT schedule auto-recovery!
        assertTrue(userPauseEngine.togglePause())
        assertTrue(userPauseEngine.isUserPaused())
        userPauseEngine.onChatMessage("Evacuating to Hub...")
        assertTrue(userPauseCallbacks.isEmpty(), "Manual user pause must NOT trigger auto-recovery on later hub kick")
        assertTrue(userPauseEngine.isPaused())

        // Resuming via P clears userPaused AND resets stale mid-flow screen flags (never stalls on stuck timeout)!
        assertFalse(userPauseEngine.togglePause())
        assertFalse(userPauseEngine.isUserPaused())
        val resumedBz = userPauseEngine.tick(null, false)
        assertTrue(resumedBz is AutomationAction.SendCommand && resumedBz.command == "bz")

        // Case 2: Hub kick schedules recovery -> user presses P to cancel (markUserPaused) ->
        //         another Limbo message must NOT re-trigger auto-recovery!
        userPauseEngine.onChatMessage("Evacuating to Hub...")
        assertEquals(1, userPauseCallbacks.size)
        userPauseEngine.markUserPaused("Auto-recovery cancelled by user")
        assertTrue(userPauseEngine.isUserPaused())
        userPauseEngine.onChatMessage("You were spawned in Limbo.")
        assertEquals(1, userPauseCallbacks.size, "Cancelled recovery must stay user-paused across subsequent Limbo kicks")
    }
}
