package com.bazaarflipper.client

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

class ScreenCaptureCodecTest {
    @TempDir
    lateinit var tempDir: Path

    private fun slot(index: Int, itemId: String = "minecraft:diamond", lore: List<String> = listOf("Line 1")) =
        CapturedSlot(
            slotIndex = index,
            containerSlot = index,
            inPlayerInventory = false,
            itemId = itemId,
            count = 1,
            displayName = itemId,
            lore = lore,
        )

    private fun settleAndTick(session: ScreenCaptureSession, screen: ObservedScreen, ticks: Int = 4): SessionTickResult {
        var last: SessionTickResult = SessionTickResult.Waiting
        repeat(ticks) {
            last = session.tick(screen)
        }
        return last
    }

    @Test
    fun `ordered title filenames and session folder naming are deterministic and sanitized`() {
        val instant = Instant.parse("2026-12-25T01:45:09Z")
        assertEquals("session-20261225-014509", ScreenCaptureCodec.buildSessionDirName(instant))
        assertEquals("001-bazaar-farming.json", ScreenCaptureCodec.buildOrderedFilename(1, "Bazaar -> Farming"))
        assertEquals("002-enchanted-wheat.json", ScreenCaptureCodec.buildOrderedFilename(2, "Enchanted Wheat"))
        assertEquals("010-screen.json", ScreenCaptureCodec.buildOrderedFilename(10, "  ...///  "))
        assertEquals("buy_orders_1", ScreenCaptureCodec.sanitizeLabel("BUY_ORDERS_1"))
        assertEquals(ScreenCaptureCodec.MAX_LABEL_LENGTH, ScreenCaptureCodec.sanitizeTitle("x".repeat(90)).length)
    }

    @Test
    fun `codec round trips dump without html escaping and writes file`() {
        val instant = Instant.parse("2026-12-25T02:03:04Z")
        val dump = ScreenCaptureDump(
            capturedAtUtc = instant.toString(),
            label = "bazaar-farming",
            title = "Bazaar -> Farming",
            screenClass = "net.minecraft.client.gui.screens.inventory.ContainerScreen",
            containerId = 7,
            totalSlots = 90,
            containerSlotCount = 54,
            slots = listOf(
                CapturedSlot(
                    slotIndex = 11,
                    containerSlot = 11,
                    inPlayerInventory = false,
                    itemId = "minecraft:diamond",
                    count = 1,
                    displayName = "Enchanted Diamond",
                    lore = listOf(
                        "Buy price: 1,234.5 coins",
                        "Ratio = 2 > 1 & Player's pick",
                    ),
                )
            ),
        )

        val json = ScreenCaptureCodec.toJson(dump)
        assertFalse(json.contains("\\u003d"))
        assertFalse(json.contains("\\u0027"))
        assertEquals(dump, ScreenCaptureCodec.fromJson(json))

        val outputPath = tempDir
            .resolve("bazaar_flipper")
            .resolve("captures")
            .resolve(ScreenCaptureCodec.buildSessionDirName(instant))
            .resolve(ScreenCaptureCodec.buildOrderedFilename(1, dump.title))
        val savedPath = ScreenCaptureCodec.writeToPath(outputPath, dump)
        assertTrue(Files.exists(savedPath))
        assertEquals("001-bazaar-farming.json", savedPath.fileName.toString())
        assertEquals(dump, ScreenCaptureCodec.fromJson(Files.readString(savedPath, StandardCharsets.UTF_8)))
    }

    @Test
    fun `session waits for settle, re-dumps in-place updates, skips exact duplicates, and auto-expires at 5 minutes`() {
        var nowMs = Instant.parse("2026-12-25T01:45:09Z").toEpochMilli()
        val session = ScreenCaptureSession(clockMs = { nowMs })

        assertEquals(SessionTickResult.Idle, session.tick(null))

        val start = session.start()
        assertEquals("session-20261225-014509", start.sessionDirName)
        assertTrue(session.isActive)

        val farming = ObservedScreen(
            containerId = 5,
            title = "Bazaar -> Farming",
            containerSlotCount = 54,
            containerSlots = listOf(slot(10, "minecraft:wheat", listOf("Buy: 10"))),
        )
        val wheatDetail = ObservedScreen(
            containerId = 5, // same containerId -> in-place update without closing/reopening
            title = "Enchanted Wheat",
            containerSlotCount = 54,
            containerSlots = listOf(slot(12, "minecraft:hay_block", listOf("Buy: 160"))),
        )

        // First 3 ticks are still settling (initial observe + 2 unchanged ticks)
        assertEquals(SessionTickResult.Waiting, session.tick(farming))
        assertEquals(SessionTickResult.Waiting, session.tick(farming))
        assertEquals(SessionTickResult.Waiting, session.tick(farming))

        val firstSave = session.tick(farming)
        assertTrue(firstSave is SessionTickResult.ShouldSave)
        firstSave as SessionTickResult.ShouldSave
        assertEquals("001-bazaar-farming.json", firstSave.target.filename)
        assertEquals(1, session.savedCount)

        // Staying on unchanged screen must not re-save
        assertEquals(SessionTickResult.Waiting, session.tick(farming))

        // In-place update on same containerId resets settle window and writes 002
        assertEquals(SessionTickResult.Waiting, session.tick(wheatDetail))
        assertEquals(SessionTickResult.Waiting, session.tick(wheatDetail))
        assertEquals(SessionTickResult.Waiting, session.tick(wheatDetail))
        val secondSave = session.tick(wheatDetail)
        assertTrue(secondSave is SessionTickResult.ShouldSave)
        secondSave as SessionTickResult.ShouldSave
        assertEquals("002-enchanted-wheat.json", secondSave.target.filename)
        assertEquals(2, session.savedCount)

        // Oscillating back in-place to exact earlier content skips duplicate
        val dupResult = settleAndTick(session, farming)
        assertTrue(dupResult is SessionTickResult.SkippedDuplicate)
        assertEquals(2, session.savedCount)
        assertEquals(SessionTickResult.Waiting, session.tick(farming))

        // Closing and reopening identical screen with different containerId still skips duplicate
        assertEquals(SessionTickResult.Waiting, session.tick(null))
        val reopenedFarming = farming.copy(containerId = 9)
        assertTrue(settleAndTick(session, reopenedFarming) is SessionTickResult.SkippedDuplicate)
        assertEquals(2, session.savedCount)

        // Just before 5 minutes: still active
        nowMs += ScreenCaptureSession.DEFAULT_DURATION_MS - 1L
        assertEquals(SessionTickResult.Waiting, session.tick(null))
        assertTrue(session.isActive)

        // At 5 minutes: auto-expires and reports saved count
        nowMs += 1L
        val expired = session.tick(null)
        assertEquals(SessionTickResult.Expired("session-20261225-014509", 2), expired)
        assertFalse(session.isActive)
        assertEquals(SessionTickResult.Idle, session.tick(reopenedFarming))
    }

    @Test
    fun `session stops cleanly and rollback reverts count and duplicate cache`() {
        var nowMs = 1_000L
        val session = ScreenCaptureSession(clockMs = { nowMs })
        session.start()

        val screen = ObservedScreen(
            containerId = 3,
            title = "Mining",
            containerSlotCount = 54,
            containerSlots = listOf(slot(11, "minecraft:iron_ingot")),
        )
        val save = settleAndTick(session, screen) as SessionTickResult.ShouldSave
        assertEquals(1, session.savedCount)

        session.rollbackSave(save.target)
        assertEquals(0, session.savedCount)

        // After reopening, rolled-back screen is eligible to save again as 001
        session.tick(null)
        val retry = settleAndTick(session, screen) as SessionTickResult.ShouldSave
        assertEquals("001-mining.json", retry.target.filename)
        assertEquals(1, session.savedCount)

        val stop = session.stop()
        assertTrue(stop.wasActive)
        assertEquals(1, stop.savedCount)
        assertFalse(session.isActive)
        assertFalse(session.stop().wasActive)
    }

    @Test
    fun `empty container waits until 40-tick safety timeout`() {
        val session = ScreenCaptureSession(clockMs = { 0L })
        session.start()

        val empty = ObservedScreen(
            containerId = 1,
            title = "Empty View",
            containerSlotCount = 27,
            containerSlots = emptyList(),
        )
        repeat(ScreenCaptureSession.DEFAULT_TIMEOUT_TICKS - 1) {
            assertEquals(SessionTickResult.Waiting, session.tick(empty))
        }
        val timedOut = session.tick(empty)
        assertTrue(timedOut is SessionTickResult.ShouldSave)
        assertEquals("001-empty-view.json", (timedOut as SessionTickResult.ShouldSave).target.filename)
    }
}
