package com.bazaarflipper

import com.bazaarflipper.client.AnomalyEvent
import com.bazaarflipper.client.AutoRecoveryManager
import com.bazaarflipper.client.AutoRecoveryState
import com.bazaarflipper.client.LimboAndAnomalyDetector
import com.bazaarflipper.client.RecoveryAction
import com.bazaarflipper.client.ServerSafetyDetector
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random

class V034LimboAndAnomalyAlertsTest {
    @Test
    fun `80 chat Limbo variants route through prototype then play skyblock then warp home`() {
        val limboLines = listOf(
            "You were spawned in Limbo.",
            "An exception occurred in your connection, so you have been routed to limbo!",
            "You have been sent to Limbo due to inactivity.",
            "You are AFK. Move around a bit to return.",
        )

        for (line in limboLines) {
            val reason = ServerSafetyDetector.detectPauseReason(line)
            assertNotNull(reason, "Expected Limbo chat line to trigger safety pause: $line")
            assertTrue(AutoRecoveryManager.isRecoverableSafetyPause(reason!!), "Expected recoverable reason for: $line -> $reason")
            assertTrue(AutoRecoveryManager.isLimboReason(reason), "Expected Limbo reason for: $line -> $reason")

            var nowMs = 10_000L
            val mgr = AutoRecoveryManager(clockMs = { nowMs }, jitterRandom = Random(9L))
            val scheduled = mgr.onSafetyPause(reason, enabled = true, delaySec = 35, maxRetries = 2, nowMs = nowMs) as RecoveryAction.Scheduled
            nowMs += scheduled.waitSeconds.toLong() * 1_000L

            val step1 = mgr.tick(livePurse = null, hasPlayer = true, delaySec = 35, maxRetries = 2, nowMs = nowMs)
            assertTrue(step1 is RecoveryAction.SendCommand && step1.command == "prototype", "Expected /prototype for '$line', got $step1")
            assertEquals(AutoRecoveryState.WAITING_PROTOTYPE, mgr.state)
            assertTrue(mgr.isActive())
            assertTrue(mgr.isSuppressingSafetyPauses())

            nowMs += AutoRecoveryManager.PROTOTYPE_SETTLE_MS
            val step2 = mgr.tick(livePurse = null, hasPlayer = true, delaySec = 35, maxRetries = 2, nowMs = nowMs)
            assertTrue(step2 is RecoveryAction.SendCommand && step2.command == "play skyblock", "Expected /play skyblock for '$line', got $step2")
            assertEquals(AutoRecoveryState.WAITING_SKYBLOCK, mgr.state)

            nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
            val step3 = mgr.tick(livePurse = null, hasPlayer = true, delaySec = 35, maxRetries = 2, nowMs = nowMs)
            assertTrue(step3 is RecoveryAction.SendCommand && step3.command == "warp home", "Expected /warp home for '$line', got $step3")

            nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
            mgr.tick(livePurse = null, hasPlayer = true, delaySec = 35, maxRetries = 2, nowMs = nowMs)
            mgr.tick(livePurse = 100_000_000.0, hasPlayer = true, delaySec = 35, maxRetries = 2, nowMs = nowMs)
            nowMs += AutoRecoveryManager.PURSE_STABLE_MS
            val resumed = mgr.tick(livePurse = 100_000_000.0, hasPlayer = true, delaySec = 35, maxRetries = 2, nowMs = nowMs)
            assertTrue(resumed is RecoveryAction.ResumeFlipping && resumed.summary.contains("/prototype -> /play skyblock"))
        }
    }

    @Test
    fun `80 pending reboot recovery upgrades to prototype flow if Limbo hits mid-wait without extra retry`() {
        var nowMs = 50_000L
        val mgr = AutoRecoveryManager(clockMs = { nowMs }, jitterRandom = Random(12L))

        val scheduled = mgr.onSafetyPause(
            "Server safety auto-pause (scheduled reboot)",
            enabled = true,
            delaySec = 45,
            maxRetries = 2,
            nowMs = nowMs,
        ) as RecoveryAction.Scheduled
        assertEquals(1, scheduled.attempt)

        // Player lands in Limbo 10s into the reboot wait -> upgrades to Limbo flow without burning attempt #2.
        assertEquals(
            RecoveryAction.None,
            mgr.onSafetyPause(
                "Server safety auto-pause (you were spawned in limbo)",
                enabled = true,
                delaySec = 45,
                maxRetries = 2,
                nowMs = nowMs + 10_000L,
            ),
        )
        assertEquals(1, mgr.attemptsUsed)

        nowMs += scheduled.waitSeconds.toLong() * 1_000L
        val proto = mgr.tick(null, true, 45, 2, nowMs)
        assertTrue(proto is RecoveryAction.SendCommand && proto.command == "prototype")
        nowMs += AutoRecoveryManager.PROTOTYPE_SETTLE_MS
        val skyblock = mgr.tick(null, true, 45, 2, nowMs)
        assertTrue(skyblock is RecoveryAction.SendCommand && skyblock.command == "play skyblock")
    }

    @Test
    fun `80 silent Limbo detection fires after missing sidebar and triggers prototype recovery`() {
        val detector = LimboAndAnomalyDetector()
        var nowMs = 100_000L

        // Active tick in SkyBlock establishes sidebar baseline.
        assertTrue(
            detector.observeTick(
                nowMs = nowMs,
                isActivelyFlipping = true,
                x = 10.0,
                y = 64.0,
                z = 10.0,
                dimensionKey = "overworld",
                hasSidebarObjective = true,
                livePurse = 50_000_000.0,
                isBazaarContainerOpen = false,
                bazaarScreenTitle = null,
                isAnyScreenOpen = false,
            ).isEmpty(),
        )

        // Silent transfer into Limbo (awaitingTransferStatus=true, no sidebar, no purse, no screen).
        nowMs += 500L
        assertTrue(
            detector.observeTick(
                nowMs = nowMs,
                isActivelyFlipping = false,
                awaitingTransferStatus = true,
                x = -23.0,
                y = 31.0,
                z = 21.0,
                dimensionKey = "the_end",
                hasSidebarObjective = false,
                livePurse = null,
                isBazaarContainerOpen = false,
                bazaarScreenTitle = null,
                isAnyScreenOpen = false,
            ).isEmpty(),
        )

        // Still under 4s -> no alert yet.
        nowMs += LimboAndAnomalyDetector.SILENT_LIMBO_CONFIRM_MS - 500L
        assertTrue(
            detector.observeTick(
                nowMs = nowMs,
                isActivelyFlipping = false,
                awaitingTransferStatus = true,
                x = -23.0,
                y = 31.0,
                z = 21.0,
                dimensionKey = "the_end",
                hasSidebarObjective = false,
                livePurse = null,
                isBazaarContainerOpen = false,
                bazaarScreenTitle = null,
                isAnyScreenOpen = false,
            ).isEmpty(),
        )

        // Reaches 4s -> SilentLimboDetected fires!
        nowMs += 500L
        val events = detector.observeTick(
            nowMs = nowMs,
            isActivelyFlipping = false,
            awaitingTransferStatus = true,
            x = -23.0,
            y = 31.0,
            z = 21.0,
            dimensionKey = "the_end",
            hasSidebarObjective = false,
            livePurse = null,
            isBazaarContainerOpen = false,
            bazaarScreenTitle = null,
            isAnyScreenOpen = false,
        )
        assertEquals(1, events.size)
        assertTrue(events.single() is AnomalyEvent.SilentLimboDetected)

        // Hand-off to AutoRecoveryManager runs /prototype -> /play skyblock -> /warp home!
        val mgr = AutoRecoveryManager(clockMs = { nowMs }, jitterRandom = Random(3L))
        val sched = mgr.onSilentLimboDetected("Silent Limbo", enabled = true, delaySec = 30, maxRetries = 2, nowMs = nowMs) as RecoveryAction.Scheduled
        nowMs += sched.waitSeconds.toLong() * 1_000L
        val proto = mgr.tick(null, true, 30, 2, nowMs)
        assertTrue(proto is RecoveryAction.SendCommand && proto.command == "prototype")
        nowMs += AutoRecoveryManager.PROTOTYPE_SETTLE_MS
        val skyblock = mgr.tick(null, true, 30, 2, nowMs)
        assertTrue(skyblock is RecoveryAction.SendCommand && skyblock.command == "play skyblock")
    }

    @Test
    fun `80 unexpected teleport alerts on sudden jump or dimension change and ignores expected server warps`() {
        val detector = LimboAndAnomalyDetector()
        var nowMs = 10_000L

        // Establish baseline position.
        assertTrue(
            detector.observeTick(
                nowMs = nowMs,
                isActivelyFlipping = true,
                x = 0.0,
                y = 70.0,
                z = 0.0,
                dimensionKey = "overworld",
                hasSidebarObjective = true,
                livePurse = 10_000_000.0,
                isBazaarContainerOpen = false,
                bazaarScreenTitle = null,
                isAnyScreenOpen = false,
            ).isEmpty(),
        )

        // Normal tiny movement (< 6 blocks) does not trigger.
        nowMs += 50L
        assertTrue(
            detector.observeTick(
                nowMs = nowMs,
                isActivelyFlipping = true,
                x = 1.5,
                y = 70.0,
                z = 0.5,
                dimensionKey = "overworld",
                hasSidebarObjective = true,
                livePurse = 10_000_000.0,
                isBazaarContainerOpen = false,
                bazaarScreenTitle = null,
                isAnyScreenOpen = false,
            ).isEmpty(),
        )

        // Sudden 20-block teleport without reboot -> UnexpectedTeleport!
        nowMs += 50L
        val tpEvents = detector.observeTick(
            nowMs = nowMs,
            isActivelyFlipping = true,
            x = 21.5,
            y = 70.0,
            z = 0.5,
            dimensionKey = "overworld",
            hasSidebarObjective = true,
            livePurse = 10_000_000.0,
            isBazaarContainerOpen = false,
            bazaarScreenTitle = null,
            isAnyScreenOpen = false,
        )
        assertEquals(1, tpEvents.size)
        val tp = tpEvents.single() as AnomalyEvent.UnexpectedTeleport
        assertFalse(tp.dimensionChanged)
        assertTrue(tp.distanceBlocks >= 20.0)

        // Dimension change without reboot -> UnexpectedTeleport with dimensionChanged=true!
        nowMs += 50L
        val dimEvents = detector.observeTick(
            nowMs = nowMs,
            isActivelyFlipping = true,
            x = 21.5,
            y = 70.0,
            z = 0.5,
            dimensionKey = "the_nether",
            hasSidebarObjective = true,
            livePurse = 10_000_000.0,
            isBazaarContainerOpen = false,
            bazaarScreenTitle = null,
            isAnyScreenOpen = false,
        )
        assertEquals(1, dimEvents.size)
        assertTrue((dimEvents.single() as AnomalyEvent.UnexpectedTeleport).dimensionChanged)

        // Expected server warp suppresses teleport alert within grace window.
        detector.onExpectedServerWarp(nowMs)
        nowMs += 1_000L
        assertTrue(
            detector.observeTick(
                nowMs = nowMs,
                isActivelyFlipping = true,
                x = 500.0,
                y = 100.0,
                z = -300.0,
                dimensionKey = "overworld",
                hasSidebarObjective = true,
                livePurse = 10_000_000.0,
                isBazaarContainerOpen = false,
                bazaarScreenTitle = null,
                isAnyScreenOpen = false,
            ).isEmpty(),
        )
    }

    @Test
    fun `80 unexpected Bazaar menu close ignores mod clicks and sign transitions but alerts and pauses on repeated external closes`() {
        val detector = LimboAndAnomalyDetector()
        var nowMs = 50_000L

        fun tickScreen(
            bazaarOpen: Boolean,
            anyScreenOpen: Boolean = bazaarOpen,
            title: String? = if (bazaarOpen) "Co-op Bazaar Orders" else null,
            userOverlay: Boolean = false,
        ): List<AnomalyEvent> = detector.observeTick(
            nowMs = nowMs,
            isActivelyFlipping = true,
            x = 0.0,
            y = 70.0,
            z = 0.0,
            dimensionKey = "overworld",
            hasSidebarObjective = true,
            livePurse = 10_000_000.0,
            isBazaarContainerOpen = bazaarOpen,
            bazaarScreenTitle = title,
            isAnyScreenOpen = anyScreenOpen,
            isUserOverlayScreenOpen = userOverlay,
        )

        // Open Bazaar for 3 ticks, then mod clicks a slot -> screen closes to null -> MUST NOT alert!
        assertTrue(tickScreen(bazaarOpen = true).isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = true).isEmpty())
        detector.onModScreenAction(nowMs)
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = false).isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = false).isEmpty())

        // After grace expires, Bazaar opens and transitions 1 tick later to a Sign edit screen -> MUST NOT alert!
        nowMs += 3_000L
        assertTrue(tickScreen(bazaarOpen = true).isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = true).isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = false, anyScreenOpen = false).isEmpty()) // 1 null tick
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = false, anyScreenOpen = true).isEmpty()) // Sign screen opens on tick 2!

        // Now Bazaar opens with NO mod action, then closes unexpectedly and stays null for 2 ticks -> 1st alert (shouldPause=false)!
        nowMs += 3_000L
        assertTrue(tickScreen(bazaarOpen = true).isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = true).isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = false).isEmpty()) // tick 1 null
        nowMs += 50L
        val firstClose = tickScreen(bazaarOpen = false) // tick 2 null -> fires!
        assertEquals(1, firstClose.size)
        val ev1 = firstClose.single() as AnomalyEvent.UnexpectedMenuClose
        assertEquals("Co-op Bazaar Orders", ev1.screenTitle)
        assertEquals(1, ev1.recentCount)
        assertFalse(ev1.shouldPause)

        // Second unexpected external close within 60s -> shouldPause=true!
        nowMs += 5_000L
        assertTrue(tickScreen(bazaarOpen = true, title = "Bazaar -> Mining").isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = true, title = "Bazaar -> Mining").isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = false).isEmpty())
        nowMs += 50L
        val secondClose = tickScreen(bazaarOpen = false)
        assertEquals(1, secondClose.size)
        val ev2 = secondClose.single() as AnomalyEvent.UnexpectedMenuClose
        assertEquals("Bazaar -> Mining", ev2.screenTitle)
        assertEquals(2, ev2.recentCount)
        assertTrue(ev2.shouldPause)

        // Pausing/resuming clears old close history so a single close after resume does not immediately re-pause.
        detector.resetForPauseOrResume(clearPostTeleportWatch = true)
        nowMs += 3_000L
        assertTrue(tickScreen(bazaarOpen = true).isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = true).isEmpty())
        nowMs += 50L
        assertTrue(tickScreen(bazaarOpen = false).isEmpty())
        nowMs += 50L
        val afterResume = tickScreen(bazaarOpen = false).single() as AnomalyEvent.UnexpectedMenuClose
        assertEquals(1, afterResume.recentCount)
        assertFalse(afterResume.shouldPause)
    }

    @Test
    fun `80 P1 fixes - anomaly latch blocks reboot auto-resume, instant Limbo move still triggers silent Limbo, and Limbo during WAITING_HOME upgrades retry`() {
        // 1. P1-1: Safety anomaly pause must NOT be auto-resumed by a later server reboot chat line.
        var nowMs = 10_000L
        val recoveryCallbacks = ArrayList<String>()
        val engine = com.bazaarflipper.client.BazaarAutomationEngine(
            clockMs = { nowMs },
            onServerSafetyPause = { recoveryCallbacks.add(it) },
        )
        engine.startAutoFlipPortfolio { emptyList() }
        engine.pauseForSafetyAnomaly("Unexpected player teleport without server reboot")
        assertTrue(engine.isPaused())
        assertTrue(engine.safetyAnomalyLatched)
        engine.onChatMessage("[Important] This server will restart soon: Scheduled Reboot")
        assertTrue(recoveryCallbacks.isEmpty(), "Reboot chat must NOT schedule auto-recovery after a safety anomaly pause")
        assertTrue(engine.safetyAnomalyLatched)

        // Explicit Limbo chat CAN still escalate recovery out of an anomaly pause.
        engine.onChatMessage("You were spawned in Limbo.")
        assertEquals(1, recoveryCallbacks.size)
        assertFalse(engine.safetyAnomalyLatched)

        // 2. P1-2: Instant teleport + missing sidebar pauses immediately AND escalates to SilentLimboDetected after 4s.
        val detector = LimboAndAnomalyDetector()
        nowMs = 200_000L
        assertTrue(
            detector.observeTick(
                nowMs = nowMs,
                isActivelyFlipping = true,
                x = 0.0,
                y = 70.0,
                z = 0.0,
                dimensionKey = "overworld",
                hasSidebarObjective = true,
                livePurse = 50_000_000.0,
                isBazaarContainerOpen = false,
                bazaarScreenTitle = null,
                isAnyScreenOpen = false,
            ).isEmpty(),
        )
        // Instant Limbo move (no player==null, no chat): fires UnexpectedTeleport immediately and arms sidebar watch.
        nowMs += 50L
        val moveEvents = detector.observeTick(
            nowMs = nowMs,
            isActivelyFlipping = true,
            x = -23.0,
            y = 31.0,
            z = 21.0,
            dimensionKey = "the_end",
            hasSidebarObjective = false,
            livePurse = null,
            isBazaarContainerOpen = false,
            bazaarScreenTitle = null,
            isAnyScreenOpen = false,
        )
        assertEquals(1, moveEvents.size)
        assertTrue(moveEvents.single() is AnomalyEvent.UnexpectedTeleport)
        // Controller pauses with resetForPauseOrResume(clearPostTeleportWatch = false).
        detector.resetForPauseOrResume(clearPostTeleportWatch = false)

        // Even with isActivelyFlipping=false, missing sidebar for 4s still fires SilentLimboDetected!
        nowMs += LimboAndAnomalyDetector.SILENT_LIMBO_CONFIRM_MS
        val limboEvents = detector.observeTick(
            nowMs = nowMs,
            isActivelyFlipping = false,
            awaitingTransferStatus = false,
            x = -23.0,
            y = 31.0,
            z = 21.0,
            dimensionKey = "the_end",
            hasSidebarObjective = false,
            livePurse = null,
            isBazaarContainerOpen = false,
            bazaarScreenTitle = null,
            isAnyScreenOpen = false,
        )
        assertEquals(1, limboEvents.size)
        assertTrue(limboEvents.single() is AnomalyEvent.SilentLimboDetected)

        // 2b. Delayed sidebar removal (sidebar still present on teleport tick, removed 1 tick later) also catches silent Limbo!
        val delayedDetector = LimboAndAnomalyDetector()
        nowMs = 250_000L
        assertTrue(
            delayedDetector.observeTick(
                nowMs = nowMs,
                isActivelyFlipping = true,
                x = 0.0,
                y = 70.0,
                z = 0.0,
                dimensionKey = "overworld",
                hasSidebarObjective = true,
                livePurse = 50_000_000.0,
                isBazaarContainerOpen = false,
                bazaarScreenTitle = null,
                isAnyScreenOpen = false,
            ).isEmpty(),
        )
        nowMs += 50L
        // Teleport packet arrives BEFORE scoreboard clear packet (hasSidebarObjective is STILL true on this tick).
        val tpOnly = delayedDetector.observeTick(
            nowMs = nowMs,
            isActivelyFlipping = true,
            x = -23.0,
            y = 31.0,
            z = 21.0,
            dimensionKey = "the_end",
            hasSidebarObjective = true,
            livePurse = 50_000_000.0,
            isBazaarContainerOpen = false,
            bazaarScreenTitle = null,
            isAnyScreenOpen = false,
        )
        assertTrue(tpOnly.single() is AnomalyEvent.UnexpectedTeleport)
        delayedDetector.resetForPauseOrResume(clearPostTeleportWatch = false)

        // Next tick (while paused): scoreboard is now cleared -> starts 4s silent Limbo timer.
        nowMs += 50L
        assertTrue(
            delayedDetector.observeTick(
                nowMs = nowMs,
                isActivelyFlipping = false,
                awaitingTransferStatus = false,
                x = -23.0,
                y = 31.0,
                z = 21.0,
                dimensionKey = "the_end",
                hasSidebarObjective = false,
                livePurse = null,
                isBazaarContainerOpen = false,
                bazaarScreenTitle = null,
                isAnyScreenOpen = false,
            ).isEmpty(),
        )
        nowMs += LimboAndAnomalyDetector.SILENT_LIMBO_CONFIRM_MS
        val delayedLimbo = delayedDetector.observeTick(
            nowMs = nowMs,
            isActivelyFlipping = false,
            awaitingTransferStatus = false,
            x = -23.0,
            y = 31.0,
            z = 21.0,
            dimensionKey = "the_end",
            hasSidebarObjective = false,
            livePurse = null,
            isBazaarContainerOpen = false,
            bazaarScreenTitle = null,
            isAnyScreenOpen = false,
        )
        assertEquals(1, delayedLimbo.size)
        assertTrue(delayedLimbo.single() is AnomalyEvent.SilentLimboDetected)

        // 3. P1-3: Limbo line arriving during WAITING_HOME upgrades retry to /prototype -> /play skyblock.
        nowMs = 300_000L
        val mgr = AutoRecoveryManager(clockMs = { nowMs }, jitterRandom = Random(5L))
        val sched = mgr.onSafetyPause("Server safety auto-pause (evacuating to hub)", enabled = true, delaySec = 30, maxRetries = 2, nowMs = nowMs) as RecoveryAction.Scheduled
        nowMs += sched.waitSeconds.toLong() * 1_000L
        val playSb = mgr.tick(null, true, 30, 2, nowMs) as RecoveryAction.SendCommand
        assertEquals("play sb", playSb.command)
        nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
        val warpHome = mgr.tick(null, true, 30, 2, nowMs) as RecoveryAction.SendCommand
        assertEquals("warp home", warpHome.command)
        assertEquals(AutoRecoveryState.WAITING_HOME, mgr.state)

        // Limbo hits while in WAITING_HOME!
        mgr.onSafetyPause("Server safety auto-pause (you were spawned in limbo)", enabled = true, delaySec = 30, maxRetries = 2, nowMs = nowMs + 1_000L)
        // Purse fails to appear -> enters attempt 2/2 -> MUST run /prototype then /play skyblock!
        nowMs += AutoRecoveryManager.COMMAND_SETTLE_MS
        mgr.tick(null, true, 30, 2, nowMs) // VERIFYING_PURSE
        nowMs += AutoRecoveryManager.PURSE_VERIFY_TIMEOUT_MS
        val retry2 = mgr.tick(null, true, 30, 2, nowMs) as RecoveryAction.Scheduled
        nowMs += retry2.waitSeconds.toLong() * 1_000L
        val proto = mgr.tick(null, true, 30, 2, nowMs) as RecoveryAction.SendCommand
        assertEquals("prototype", proto.command)
        nowMs += AutoRecoveryManager.PROTOTYPE_SETTLE_MS
        val playSkyblock = mgr.tick(null, true, 30, 2, nowMs) as RecoveryAction.SendCommand
        assertEquals("play skyblock", playSkyblock.command)
    }
}
