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
}
