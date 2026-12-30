package com.bazaarflipper.ui.theme

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ColorMathAndWidgetStateTest {
    @Test
    fun `HSV round-trips accurately for primary, secondary, and neutral colors`() {
        val samples = listOf(
            0xFFFF0000.toInt(),
            0xFF00FF00.toInt(),
            0xFF0000FF.toInt(),
            0xFF6366F1.toInt(),
            0xFFD4A024.toInt(),
            0xFF10B981.toInt(),
            0xFFFFFFFF.toInt(),
            0xFF000000.toInt(),
            0x8038BDF8.toInt(),
        )
        for (color in samples) {
            val hsv = ColorMath.rgbToHsv(color)
            val roundTripped = ColorMath.hsvToArgb(hsv[0], hsv[1], hsv[2], ColorMath.alpha(color))
            assertEquals(ColorMath.alpha(color), ColorMath.alpha(roundTripped))
            assertTrue(kotlin.math.abs(ColorMath.red(color) - ColorMath.red(roundTripped)) <= 1)
            assertTrue(kotlin.math.abs(ColorMath.green(color) - ColorMath.green(roundTripped)) <= 1)
            assertTrue(kotlin.math.abs(ColorMath.blue(color) - ColorMath.blue(roundTripped)) <= 1)
        }
    }

    @Test
    fun `hex parsing supports RGB, RRGGBB, AARRGGBB, and rejects garbage`() {
        assertEquals(0xFFFF00AA.toInt(), ColorMath.parseHexArgb("#F0A"))
        assertEquals(0xFF38BDF8.toInt(), ColorMath.parseHexArgb("#38bdf8"))
        assertEquals(0x80123456.toInt(), ColorMath.parseHexArgb("#80123456"))
        assertEquals("#80123456", ColorMath.toHexArgb(0x80123456.toInt()))
        assertNotNull(ColorMath.parseHexArgb("00FF00"))
        assertNull(ColorMath.parseHexArgb("#12345"))
        assertNull(ColorMath.parseHexArgb("not_hex"))
    }

    @Test
    fun `lerp and blendOver interpolate and alpha-composite correctly`() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        assertEquals(black, ColorMath.lerp(black, white, 0.0))
        assertEquals(white, ColorMath.lerp(black, white, 1.0))
        val mid = ColorMath.lerp(black, white, 0.5)
        assertTrue(ColorMath.red(mid) in 127..128)

        val semiWhite = ColorMath.withAlpha(white, 128)
        val blended = ColorMath.blendOver(semiWhite, black)
        assertEquals(255, ColorMath.alpha(blended))
        assertTrue(ColorMath.red(blended) in 126..130)
    }

    @Test
    fun `palette series colors wrap cleanly across 6 distinct slots`() {
        val dark = BuiltInThemes.DARK
        val firstSix = (0 until 6).map { dark.seriesColor(it) }
        assertEquals(6, firstSix.toSet().size)
        assertEquals(firstSix[0], dark.seriesColor(6))
    }
}
