package com.bazaarflipper

import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.model.HudAnchor
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.ui.hud.HudLayoutMath
import com.bazaarflipper.ui.hud.HudRect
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

class HudAndControlFlowTest {
    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") {
            return Paths.get(resource.toURI())
        }
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen {
        val dump = ScreenCaptureCodec.fromJson(
            Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8)
        )
        return BazaarScreenClassifier.classify(dump)
    }

    @Test
    fun `HudLayoutMath converts anchors and offsets, clamps onscreen at 320x240 and 4K, and snaps unless Shift held`() {
        for ((w, h) in listOf(320 to 240, 1280 to 720, 3840 to 2160)) {
            for (anchor in HudAnchor.entries) {
                val (x, y) = HudLayoutMath.resolvePosition(anchor, 8, -8, 120, 60, w, h)
                assertTrue(x in 0..(w - 120), "x=$x out of bounds for $anchor at ${w}x$h")
                assertTrue(y in 0..(h - 60), "y=$y out of bounds for $anchor at ${w}x$h")
                val (ox, oy) = HudLayoutMath.offsetFromPosition(anchor, x, y, 120, 60, w, h)
                val (x2, y2) = HudLayoutMath.resolvePosition(anchor, ox, oy, 120, 60, w, h)
                assertEquals(x, x2)
                assertEquals(y, y2)
            }
        }

        // Clamping oversized negative/positive positions
        val (cx, cy) = HudLayoutMath.clampOnScreen(-500, 9999, 100, 50, 320, 240)
        assertEquals(0, cx)
        assertEquals(190, cy)

        // Snapping to sibling edge vs Shift bypass
        val sibling = HudRect(100, 50, 80, 40)
        val snapped = HudLayoutMath.snapPosition(104, 120, 60, 30, 640, 480, listOf(sibling), shiftHeld = false)
        assertEquals(100, snapped.x)
        assertEquals(100, snapped.guideX)

        val free = HudLayoutMath.snapPosition(104, 120, 60, 30, 640, 480, listOf(sibling), shiftHeld = true)
        assertEquals(104, free.x)
        assertNull(free.guideX)
        assertNull(free.guideY)
    }

    @Test
    fun `Pause and Resume preserve active task and pause stuck timer while Stop halts cleanly`() {
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            stuckTimeoutMs = 5_000L,
            livePurseProvider = { 10_000_000.0 },
        )

        assertNull(engine.startBuyOrder("Wheat", 10, 100.0))
        assertTrue(engine.isRunning())
        assertFalse(engine.isPaused())

        assertTrue(engine.togglePause())
        assertTrue(engine.isPaused())
        assertTrue(engine.status().paused)

        // Wait 60s while paused -> must NOT trigger 5s stuck timeout or send commands!
        nowMs += 60_000L
        assertEquals(AutomationAction.None, engine.tick(null, false))
        assertTrue(engine.isRunning())

        // Resume -> proceeds immediately with /bz command!
        assertFalse(engine.togglePause())
        assertFalse(engine.isPaused())
        val cmd = engine.tick(null, false) as AutomationAction.SendCommand
        assertEquals("bz", cmd.command)

        // Stop clears paused & running state completely
        engine.pause()
        engine.stop("User stop")
        assertFalse(engine.isRunning())
        assertFalse(engine.isPaused())
    }

    @Test
    fun `THINKING pause matches FlipSpeed ranges and never triggers stuck-timeout abort`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json").copy(hasCooldownWarning = false)
        val unitPrice = confirmBuy.confirmUnitPrice!!

        for (speed in FlipSpeed.entries) {
            var nowMs = 1_000L
            val range = speed.thinkPauseMinMs..speed.thinkPauseMaxMs
            var serveCandidate = true
            val engine = BazaarAutomationEngine(
                clockMs = { nowMs },
                actionDelayMsProvider = { speed.actionDelayMs },
                stuckTimeoutMs = 1_000L, // deliberately shorter than every FlipSpeed min think pause
                thinkPauseEnabledProvider = { true },
                thinkPauseRangeMsProvider = { range },
                livePurseProvider = { 10_000_000.0 },
                requireVerifiedBazaarCatalogProvider = { false },
            )

            repeat(5) {
                val sample = engine.nextThinkPauseMs()
                assertTrue(sample in range, "Sample $sample outside $range for $speed")
            }

            // 1. Order-cycle completion triggers THINKING pause cleanly without stuck-timeout abort.
            val candidate = FlipCandidate(
                itemId = "wheat",
                displayName = "Wheat",
                buyOrderPrice = unitPrice,
                sellOfferPrice = unitPrice * 1.1,
                entryBuyPrice = unitPrice,
                exitSellPrice = unitPrice * 1.1,
                grossSpread = unitPrice * 0.1,
                taxRate = 0.01125,
                taxPerUnit = unitPrice * 0.01125,
                netProfitPerUnit = unitPrice * 0.08875,
                netMarginPercent = 8.875,
                effectiveHourlyVolume = 500.0,
                volumeUnknown = false,
                buyOrderCount = 10,
                sellOrderCount = 10,
                recommendedQuantity = 10,
                capitalRequired = unitPrice * 10,
                capitalVelocity = 1.0,
                estimatedTotalProfit = unitPrice * 0.8875,
                estimatedProfitPerHour = 100_000.0,
                score = 100_000.0,
            )
            engine.startAutoFlipPortfolio { if (serveCandidate) { serveCandidate = false; listOf(candidate) } else emptyList() }
            assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
            nowMs += speed.actionDelayMs + 50L
            assertNotNull(engine.tick(mainAdv, false))
            nowMs += speed.actionDelayMs + 50L
            // Empty Manage Orders selects candidate -> enters BUY_ORDER (CloseScreen)
            assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
            nowMs += speed.actionDelayMs + 50L
            // Confirm Buy Order -> slot 13
            assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
            engine.onChatMessage("[Bazaar] Buy Order Setup! 10x Wheat for ${unitPrice * 10} coins.")
            nowMs += speed.actionDelayMs + 50L
            // Closing screen completes BUY_ORDER sub-flow -> NO forced think pause between consecutive orders!
            assertEquals(AutomationAction.None, engine.tick(null, false))
            assertEquals(0, engine.status().thinkRemainingSec, "Back-to-back orders must not force a think pause for $speed")

            // Immediately sweeps Manage Orders -> empty sweep with no queued work triggers idle THINKING pause!
            nowMs += speed.actionDelayMs + 50L
            val resumeCmd = engine.tick(null, false)
            assertTrue(resumeCmd is AutomationAction.SendCommand && resumeCmd.command == "bz", "Expected /bz sweep for $speed, got $resumeCmd")
            nowMs += speed.actionDelayMs + 50L
            assertNotNull(engine.tick(mainAdv, false))
            nowMs += speed.actionDelayMs + 50L
            assertEquals(AutomationAction.None, engine.tick(ordersEmpty, false))
            assertTrue(engine.status().thinkRemainingSec > 0, "Expected idle sweep thinkRemainingSec > 0 for $speed")

            // Advance past stuckTimeoutMs (1_000ms) while still inside min think pause (2_000ms) -> must NOT abort
            nowMs += 1_200L
            assertEquals(AutomationAction.None, engine.tick(null, false))
            assertTrue(engine.isRunning(), "Engine aborted during THINKING pause for $speed: ${engine.lastMessage}")
            assertTrue(engine.status().thinkRemainingSec > 0)

            // Advance past max think pause -> think clears and auto-flip resumes with /bz
            nowMs += speed.thinkPauseMaxMs
            assertEquals(0, engine.status().thinkRemainingSec)
            val afterThink = engine.tick(null, false)
            assertTrue(afterThink is AutomationAction.SendCommand && afterThink.command == "bz", "Expected /bz resume after think for $speed, got $afterThink")
        }
    }
}
