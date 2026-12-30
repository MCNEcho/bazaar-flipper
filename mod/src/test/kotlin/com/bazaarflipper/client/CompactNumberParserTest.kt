package com.bazaarflipper.client

import com.bazaarflipper.ui.widgets.SliderInputWidget
import com.bazaarflipper.ui.widgets.ValidatedTextWidget
import com.mojang.blaze3d.platform.InputConstants
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CompactNumberParserTest {
    @Test
    fun `expandCompactNumber produces exact BigDecimal plain strings without scientific notation`() {
        val cases = mapOf(
            "10k" to "10000",
            "1.5k" to "1500",
            "0.5k" to "500",
            "10m" to "10000000",
            "1.5m" to "1500000",
            "1.5 m" to "1500000",
            "1b" to "1000000000",
            "2.5b" to "2500000000",
            "1.25B" to "1250000000",
            "2.75b" to "2750000000",
            "1.5t" to "1500000000000",
            "1,250,000" to "1250000",
            "10_000_000" to "10000000",
            "0" to "0",
            "0.0m" to "0",
        )
        for ((input, expected) in cases) {
            val expanded = TextSanitizer.expandCompactNumber(input)
            assertEquals(expected, expanded, "Mismatch for '$input'")
            assertFalse(expanded!!.contains('E', ignoreCase = true), "Scientific notation in '$expanded'")
        }
    }

    @Test
    fun `rejects invalid compact number inputs`() {
        val invalid = listOf("", "   ", "NaN", "Infinity", "-Infinity", "10mm", "1.2.3m", "1e5", "abc", ".", "10km")
        for (raw in invalid) {
            assertNull(TextSanitizer.expandCompactNumber(raw), "Should reject '$raw'")
            assertNull(TextSanitizer.parseCompactNumber(raw), "Should reject '$raw'")
            assertNull(TextSanitizer.parseCompactLong(raw), "Should reject '$raw'")
            assertNull(TextSanitizer.parseCompactInt(raw), "Should reject '$raw'")
        }
    }

    @Test
    fun `parseCompactInt and parseCompactLong enforce exact integer semantics and bounds`() {
        assertEquals(1_500, TextSanitizer.parseCompactInt("1.5k"))
        assertEquals(64, TextSanitizer.parseCompactInt("64"))
        assertNull(TextSanitizer.parseCompactInt("1.5"))
        assertNull(TextSanitizer.parseCompactInt("10b"))

        assertEquals(2_500_000_000L, TextSanitizer.parseCompactLong("2.5b"))
        assertEquals(1_500_000_000_000L, TextSanitizer.parseCompactLong("1.5t"))
        assertNull(TextSanitizer.parseCompactLong("1.25"))
    }

    @Test
    fun `SliderInputWidget accepts typed compact shorthand 10m and 1_5b`() {
        var latest = 0.0
        val slider = SliderInputWidget(
            x = 0,
            y = 0,
            width = 180,
            height = 18,
            min = 0.0,
            max = 5_000_000_000.0,
            value = 100.0,
            onChange = { latest = it },
        )

        // Click inside the right-hand numeric input box
        assertTrue(slider.mouseClicked(165.0, 9.0, 0))
        // Clear current text ("100")
        repeat(3) { slider.keyPressed(InputConstants.KEY_BACKSPACE, InputConstants.KEYCODE_BACKSPACE, 0) }
        for (ch in "10m") slider.charTyped(ch.code)
        slider.keyPressed(InputConstants.KEY_RETURN, 0, 0)
        assertEquals(10_000_000.0, latest, 1e-6)

        assertTrue(slider.mouseClicked(165.0, 9.0, 0))
        repeat(10) { slider.keyPressed(InputConstants.KEY_BACKSPACE, InputConstants.KEYCODE_BACKSPACE, 0) }
        for (ch in "1.5b") slider.charTyped(ch.code)
        slider.keyPressed(InputConstants.KEY_RETURN, 0, 0)
        assertEquals(1_500_000_000.0, latest, 1e-3)
    }

    @Test
    fun `ValidatedTextWidget compactNumberValidator accepts compact shorthand and rejects invalid strings`() {
        assertEquals(10_000_000.0, TextSanitizer.parseCompactNumber("10m")!!, 1e-6)
        assertEquals(1_500_000.0, TextSanitizer.parseCompactNumber("1.5m")!!, 1e-6)
        assertEquals(2_500.0, TextSanitizer.parseCompactNumber("2.5k")!!, 1e-6)
        assertEquals(1_000_000_000.0, TextSanitizer.parseCompactNumber("1b")!!, 1e-6)

        val validator = ValidatedTextWidget.compactNumberValidator(min = 1.0, max = 10_000_000_000.0)
        assertNull(validator("1.5b"))
        assertNull(validator("10m"))
        assertNull(validator("2.5k"))
        assertNotNull(validator("10mm"))
        assertNotNull(validator("0"))
    }
}
