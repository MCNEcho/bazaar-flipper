package com.bazaarflipper.ui.theme

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ColorMath {
    fun alpha(argb: Int): Int = (argb ushr 24) and 0xFF
    fun red(argb: Int): Int = (argb ushr 16) and 0xFF
    fun green(argb: Int): Int = (argb ushr 8) and 0xFF
    fun blue(argb: Int): Int = argb and 0xFF

    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a.coerceIn(0, 255)) shl 24) or
            ((r.coerceIn(0, 255)) shl 16) or
            ((g.coerceIn(0, 255)) shl 8) or
            b.coerceIn(0, 255)

    fun withAlpha(color: Int, alpha: Int): Int =
        ((alpha.coerceIn(0, 255)) shl 24) or (color and 0x00FFFFFF)

    fun multiplyAlpha(color: Int, factor: Double): Int {
        val next = (alpha(color) * factor.coerceIn(0.0, 1.0)).roundToInt()
        return withAlpha(color, next)
    }

    fun lerp(from: Int, to: Int, t: Double): Int {
        val k = t.coerceIn(0.0, 1.0)
        return argb(
            (alpha(from) + (alpha(to) - alpha(from)) * k).roundToInt(),
            (red(from) + (red(to) - red(from)) * k).roundToInt(),
            (green(from) + (green(to) - green(from)) * k).roundToInt(),
            (blue(from) + (blue(to) - blue(from)) * k).roundToInt(),
        )
    }

    fun blendOver(fg: Int, bg: Int): Int {
        val fa = alpha(fg) / 255.0
        val ba = alpha(bg) / 255.0
        val outA = fa + ba * (1.0 - fa)
        if (outA <= 0.0) return 0
        val r = ((red(fg) * fa + red(bg) * ba * (1.0 - fa)) / outA).roundToInt()
        val g = ((green(fg) * fa + green(bg) * ba * (1.0 - fa)) / outA).roundToInt()
        val b = ((blue(fg) * fa + blue(bg) * ba * (1.0 - fa)) / outA).roundToInt()
        return argb((outA * 255.0).roundToInt(), r, g, b)
    }

    fun rgbToHsv(color: Int): FloatArray {
        val r = red(color) / 255f
        val g = green(color) / 255f
        val b = blue(color) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val h = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val s = if (maxC == 0f) 0f else delta / maxC
        return floatArrayOf(h, s, maxC)
    }

    fun hsvToArgb(h: Float, s: Float, v: Float, alpha: Int = 255): Int {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val valC = v.coerceIn(0f, 1f)
        val c = valC * sat
        val x = c * (1f - abs((hue / 60f) % 2f - 1f))
        val m = valC - c

        val (r1, g1, b1) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return argb(
            alpha,
            ((r1 + m) * 255f).roundToInt(),
            ((g1 + m) * 255f).roundToInt(),
            ((b1 + m) * 255f).roundToInt(),
        )
    }

    fun toHexArgb(color: Int): String =
        String.format(Locale.ROOT, "#%08X", color)

    fun parseHexArgb(raw: String): Int? {
        val cleaned = raw.trim().removePrefix("#")
        return when (cleaned.length) {
            3 -> {
                val r = "${cleaned[0]}${cleaned[0]}".toIntOrNull(16) ?: return null
                val g = "${cleaned[1]}${cleaned[1]}".toIntOrNull(16) ?: return null
                val b = "${cleaned[2]}${cleaned[2]}".toIntOrNull(16) ?: return null
                argb(255, r, g, b)
            }
            6 -> {
                val rgb = cleaned.toIntOrNull(16) ?: return null
                (0xFF shl 24) or rgb
            }
            8 -> cleaned.toLongOrNull(16)?.toInt()
            else -> null
        }
    }
}
