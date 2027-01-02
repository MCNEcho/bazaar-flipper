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
    }
}
