package com.bazaarflipper

import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.model.HudAnchor
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.ui.hud.HudBoxMeasure
import com.bazaarflipper.ui.hud.HudLayoutMath
import com.bazaarflipper.ui.hud.HudRect
import com.bazaarflipper.ui.theme.BuiltInThemes
import com.bazaarflipper.ui.widgets.DropdownWidget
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
    fun `HudLayoutMath auto-resizes HUD panels on small windows without clumping while preserving full size`() {
        val defaultFourBoxes = listOf(
            HudBoxMeasure(HudAnchor.TOP_LEFT, 8, 8, baseWidth = 250, baseHeight = 96, userScale = 1.0),
            HudBoxMeasure(HudAnchor.TOP_RIGHT, -8, 8, baseWidth = 165, baseHeight = 46, userScale = 1.0),
            HudBoxMeasure(HudAnchor.BOTTOM_LEFT, 8, -8, baseWidth = 205, baseHeight = 76, userScale = 1.0),
            HudBoxMeasure(HudAnchor.BOTTOM_RIGHT, -8, -8, baseWidth = 210, baseHeight = 104, userScale = 1.0),
        )

        // Full-size viewports keep exact 1.0 scale.
        assertEquals(1.0, HudLayoutMath.computeAutoScale(defaultFourBoxes, 960, 540, enabled = true), 1e-6)
        assertEquals(1.0, HudLayoutMath.computeAutoScale(defaultFourBoxes, 640, 360, enabled = true), 1e-6)

        // Disabled autoResize always stays 1.0 even on tiny windows.
        assertEquals(1.0, HudLayoutMath.computeAutoScale(defaultFourBoxes, 320, 180, enabled = false), 1e-6)

        // Shrunk Minecraft windows scale down smoothly and keep all 4 corner boxes non-overlapping.
        for ((w, h) in listOf(480 to 270, 427 to 240, 320 to 180, 240 to 135)) {
            val autoScale = HudLayoutMath.computeAutoScale(defaultFourBoxes, w, h, enabled = true)
            assertTrue(autoScale < 1.0, "Expected autoScale < 1.0 at ${w}x$h, got $autoScale")
            assertTrue(autoScale >= HudLayoutMath.MIN_AUTO_SCALE, "autoScale $autoScale below min at ${w}x$h")

            val rects = defaultFourBoxes.map { b ->
                val eff = (b.userScale * autoScale).coerceIn(HudLayoutMath.MIN_AUTO_SCALE, HudLayoutMath.MAX_USER_SCALE)
                val (bw, bh) = HudLayoutMath.scaledSize(b.baseWidth, b.baseHeight, eff, minScale = HudLayoutMath.MIN_AUTO_SCALE)
                val (rx, ry) = HudLayoutMath.resolvePosition(
                    anchor = b.anchor,
                    offsetX = HudLayoutMath.scaleOffset(b.offsetX, autoScale),
                    offsetY = HudLayoutMath.scaleOffset(b.offsetY, autoScale),
                    boxW = bw,
                    boxH = bh,
                    screenW = w,
                    screenH = h,
                )
                HudRect(rx, ry, bw, bh)
            }
            for (i in rects.indices) {
                for (j in i + 1 until rects.size) {
                    assertFalse(
                        rects[i].intersects(rects[j]),
                        "Boxes $i (${rects[i]}) and $j (${rects[j]}) clumped/overlapped at ${w}x$h (autoScale=$autoScale)",
                    )
                }
            }
        }

        // Large user scale on a small window still shrinks further via content/collision guard and avoids overlap.
        val normalScale427 = HudLayoutMath.computeAutoScale(defaultFourBoxes, 427, 240, enabled = true)
        val oversized = defaultFourBoxes.map { it.copy(userScale = 1.6) }
        val overScale = HudLayoutMath.computeAutoScale(oversized, 427, 240, enabled = true)
        assertTrue(
            overScale < normalScale427,
            "Oversized user boxes at 427x240 should shrink more than normal ($normalScale427), got $overScale",
        )
        val overRects = oversized.map { b ->
            val eff = (b.userScale * overScale).coerceIn(HudLayoutMath.MIN_AUTO_SCALE, HudLayoutMath.MAX_USER_SCALE)
            val (bw, bh) = HudLayoutMath.scaledSize(b.baseWidth, b.baseHeight, eff, minScale = HudLayoutMath.MIN_AUTO_SCALE)
            val (rx, ry) = HudLayoutMath.resolvePosition(
                anchor = b.anchor,
                offsetX = HudLayoutMath.scaleOffset(b.offsetX, overScale),
                offsetY = HudLayoutMath.scaleOffset(b.offsetY, overScale),
                boxW = bw,
                boxH = bh,
                screenW = 427,
                screenH = 240,
            )
            HudRect(rx, ry, bw, bh)
        }
        for (i in overRects.indices) {
            for (j in i + 1 until overRects.size) {
                assertFalse(
                    overRects[i].intersects(overRects[j]),
                    "Oversized boxes $i (${overRects[i]}) and $j (${overRects[j]}) overlapped at 427x240",
                )
            }
        }

        // Offset scaling/unscaling round-trips cleanly.
        val scaledOff = HudLayoutMath.scaleOffset(120, 0.5)
        assertEquals(60, scaledOff)
        assertEquals(120, HudLayoutMath.unscaleOffset(scaledOff, 0.5))
        assertEquals(8, HudLayoutMath.scaleOffset(8, 1.0))
        assertEquals(8, HudLayoutMath.unscaleOffset(8, 1.0))

        // Nearest anchor re-anchoring picks local corner instead of huge cross-screen offsets.
        assertEquals(HudAnchor.TOP_LEFT, HudLayoutMath.nearestAnchor(10, 20, 180, 80, 960, 540))
        assertEquals(HudAnchor.BOTTOM_RIGHT, HudLayoutMath.nearestAnchor(760, 440, 180, 80, 960, 540))
        assertEquals(HudAnchor.CENTER, HudLayoutMath.nearestAnchor(400, 230, 160, 80, 960, 540))

        // Real-world legacy dragged config (support bundle #1: huge negative cross-screen offsets
        // authored on a 1920x1080 screen) must NEVER pile onto (0, 0) when shrunk to 960x540..320x180!
        val legacyDraggedLeftStack = listOf(
            HudBoxMeasure(HudAnchor.TOP_LEFT, 0, 267, baseWidth = 250, baseHeight = 96, userScale = 1.0),
            HudBoxMeasure(HudAnchor.BOTTOM_LEFT, 0, -781, baseWidth = 205, baseHeight = 76, userScale = 1.0),
            HudBoxMeasure(HudAnchor.BOTTOM_RIGHT, -1799, -884, baseWidth = 210, baseHeight = 104, userScale = 1.0),
            HudBoxMeasure(HudAnchor.TOP_RIGHT, -1684, 62, baseWidth = 165, baseHeight = 46, userScale = 1.0),
        )
        for ((w, h) in listOf(960 to 540, 640 to 360, 480 to 270, 427 to 240, 320 to 180)) {
            val resolved = HudLayoutMath.resolveResponsiveLayout(legacyDraggedLeftStack, w, h, autoResize = true)
            assertEquals(4, resolved.size)
            for (r in resolved) {
                assertTrue(r.rect.x >= 0 && r.rect.right <= w, "Box ${r.rect} out of X bounds at ${w}x$h")
                assertTrue(r.rect.y >= 0 && r.rect.bottom <= h, "Box ${r.rect} out of Y bounds at ${w}x$h")
            }
            for (i in resolved.indices) {
                for (j in i + 1 until resolved.size) {
                    assertFalse(
                        resolved[i].rect.intersects(resolved[j].rect),
                        "Legacy dragged boxes $i (${resolved[i].rect}) and $j (${resolved[j].rect}) overlapped at ${w}x$h",
                    )
                }
            }
        }

        // Claude PR #77 P0 regression: two intentionally overlapping boxes on a full-size 1920x1080
        // viewport MUST stay at scale 1.0 and keep their exact positions without shrinking or moving!
        val intentionalOverlap = listOf(
            HudBoxMeasure(HudAnchor.TOP_LEFT, 40, 40, baseWidth = 220, baseHeight = 90, userScale = 1.0),
            HudBoxMeasure(HudAnchor.TOP_LEFT, 100, 70, baseWidth = 200, baseHeight = 80, userScale = 1.0),
        )
        val fullRes = HudLayoutMath.resolveResponsiveLayout(intentionalOverlap, 1920, 1080, autoResize = true)
        assertEquals(1.0, fullRes[0].autoScale, 1e-6)
        assertEquals(1.0, fullRes[1].autoScale, 1e-6)
        assertEquals(40, fullRes[0].rect.x)
        assertEquals(40, fullRes[0].rect.y)
        assertEquals(100, fullRes[1].rect.x)
        assertEquals(70, fullRes[1].rect.y)

        // Claude PR #77 P1 regression: converting all boxes of bundle #1's legacy layout to 960x540
        // and dropping Session Profit at (700, 100) draws it at (700, 100) with zero jump!
        val initial960 = HudLayoutMath.resolveResponsiveLayout(legacyDraggedLeftStack, 960, 540, autoResize = true)
        val normalized960 = legacyDraggedLeftStack.mapIndexed { idx, b ->
            val r = initial960[idx].rect
            val (targetX, targetY) = if (idx == 2) 700 to 100 else r.x to r.y
            val anchor = HudLayoutMath.nearestAnchor(targetX, targetY, r.width, r.height, 960, 540)
            val (ox, oy) = HudLayoutMath.offsetFromPosition(anchor, targetX, targetY, r.width, r.height, 960, 540)
            b.copy(
                anchor = anchor,
                offsetX = HudLayoutMath.unscaleOffset(ox, initial960[idx].autoScale),
                offsetY = HudLayoutMath.unscaleOffset(oy, initial960[idx].autoScale),
            )
        }
        val afterDrop960 = HudLayoutMath.resolveResponsiveLayout(normalized960, 960, 540, autoResize = true, refScreenW = 960, refScreenH = 540)
        assertEquals(700, afterDrop960[2].rect.x)
        assertEquals(100, afterDrop960[2].rect.y)

        // Claude PR #77 P1 regression: hidden boxes do NOT shrink visible boxes' autoScale.
        val oneVisibleThreeHidden = listOf(
            HudBoxMeasure(HudAnchor.TOP_LEFT, 8, 8, baseWidth = 220, baseHeight = 80, userScale = 1.0, visible = true),
            HudBoxMeasure(HudAnchor.TOP_RIGHT, -8, 8, baseWidth = 260, baseHeight = 140, userScale = 2.0, visible = false),
            HudBoxMeasure(HudAnchor.BOTTOM_LEFT, 8, -8, baseWidth = 260, baseHeight = 140, userScale = 2.0, visible = false),
            HudBoxMeasure(HudAnchor.BOTTOM_RIGHT, -8, -8, baseWidth = 260, baseHeight = 140, userScale = 2.0, visible = false),
        )
        val scaleWithHidden = HudLayoutMath.computeAutoScale(oneVisibleThreeHidden, 640, 360, enabled = true)
        assertEquals(1.0, scaleWithHidden, 1e-6, "Hidden boxes must not shrink visible boxes' autoScale")
    }

    @Test
    fun `DropdownWidget supports scrolling across all 16 built-in themes`() {
        val themeIds = BuiltInThemes.ALL.map { it.id }
        val dd = DropdownWidget(
            x = 10,
            y = 10,
            width = 140,
            height = 18,
            options = themeIds,
            selected = themeIds.first(),
            labelOf = { it },
            onChange = {},
        )
        assertEquals(8, dd.visibleOptionCount())
        assertEquals(themeIds.size - 8, dd.maxScrollOffset())
        assertEquals(0, dd.scrollOffset)

        // Programmatic scroll clamps cleanly between 0 and maxScrollOffset.
        dd.scrollBy(5)
        assertEquals(5, dd.scrollOffset)
        dd.scrollBy(100)
        assertEquals(dd.maxScrollOffset(), dd.scrollOffset)
        dd.scrollBy(-100)
        assertEquals(0, dd.scrollOffset)

        // Opening via keyboard and arrowing down scrolls to keep later themes visible.
        dd.focused = true
        assertTrue(dd.keyPressed(com.mojang.blaze3d.platform.InputConstants.KEY_RETURN, 0, 0))
        assertTrue(dd.expanded)
        repeat(12) {
            assertTrue(dd.keyPressed(com.mojang.blaze3d.platform.InputConstants.KEY_DOWN, 0, 0))
        }
        assertTrue(dd.scrollOffset >= 5, "Expected dropdown to auto-scroll to reveal index 12, got ${dd.scrollOffset}")

        // Mouse wheel scrolls inside the expanded overlay.
        val beforeWheel = dd.scrollOffset
        assertTrue(dd.mouseScrolled(40.0, 40.0, 1.0)) // scroll up
        assertEquals(beforeWheel - 1, dd.scrollOffset)
        assertTrue(dd.mouseScrolled(40.0, 40.0, -1.0)) // scroll down
        assertEquals(beforeWheel, dd.scrollOffset)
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
