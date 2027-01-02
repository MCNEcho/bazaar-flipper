package com.bazaarflipper.ui.theme

import com.bazaarflipper.config.model.ThemeImageFit
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin utilities for custom image themes:
 * - Safe filename validation & folder discovery under `config/bazaar_flipper/themes/images/`
 * - Aspect-preserving blit geometry math (`COVER`, `CONTAIN`, `STRETCH`, `TILE`)
 * - Dominant-color & WCAG AA 4.5:1 auto-palette extraction from ARGB pixels
 */
object ImagePaletteExtractor {
    val SUPPORTED_EXTENSIONS: Set<String> = setOf("png", "jpg", "jpeg", "bmp", "gif")
    const val MAX_IMAGE_FILE_BYTES: Long = 20L * 1024L * 1024L
    const val MAX_TEXTURE_DIMENSION: Int = 2048
    private const val MAX_FILENAME_LENGTH: Int = 128
    private const val MAX_TILES_PER_AXIS: Int = 64

    data class BlitRect(
        val dstX: Int,
        val dstY: Int,
        val dstW: Int,
        val dstH: Int,
        val srcU: Float,
        val srcV: Float,
        val srcW: Int,
        val srcH: Int,
    )

    fun imagesDir(configDir: Path): Path = configDir.resolve("themes").resolve("images")

    /**
     * Validates that [raw] is a plain filename (no directory separators, no `..`, no control chars)
     * with a supported image extension. Returns empty string if blank or invalid.
     */
    fun sanitizeImageFileName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_FILENAME_LENGTH) return ""
        if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..")) return ""
        if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return ""
        val dotIdx = trimmed.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx >= trimmed.lastIndex) return ""
        val ext = trimmed.substring(dotIdx + 1).lowercase(Locale.ROOT)
        if (ext !in SUPPORTED_EXTENSIONS) return ""
        return trimmed
    }

    fun resolveSafeImagePath(imagesDir: Path, fileName: String): Path? {
        val clean = sanitizeImageFileName(fileName)
        if (clean.isEmpty()) return null
        val normalizedDir = imagesDir.toAbsolutePath().normalize()
        val resolved = normalizedDir.resolve(clean).normalize()
        if (resolved.parent != normalizedDir) return null
        if (!Files.isRegularFile(resolved) || !Files.isReadable(resolved)) return null
        val size = runCatching { Files.size(resolved) }.getOrDefault(-1L)
        if (size <= 0L || size > MAX_IMAGE_FILE_BYTES) return null
        return resolved
    }

    fun listImageFiles(imagesDir: Path): List<String> {
        if (!Files.isDirectory(imagesDir)) return emptyList()
        return runCatching {
            Files.list(imagesDir).use { stream ->
                stream
                    .filter { Files.isRegularFile(it) && Files.isReadable(it) }
                    .map { it.fileName.toString() }
                    .filter { name ->
                        val clean = sanitizeImageFileName(name)
                        if (clean.isEmpty()) return@filter false
                        val size = runCatching { Files.size(imagesDir.resolve(clean)) }.getOrDefault(-1L)
                        size in 1L..MAX_IMAGE_FILE_BYTES
                    }
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList()
            }
        }.getOrDefault(emptyList())
    }

    fun computeBlitPlan(
        dstX: Int,
        dstY: Int,
        dstW: Int,
        dstH: Int,
        texW: Int,
        texH: Int,
        fit: ThemeImageFit,
    ): List<BlitRect> {
        if (dstW <= 0 || dstH <= 0 || texW <= 0 || texH <= 0) return emptyList()
        return when (fit) {
            ThemeImageFit.STRETCH -> listOf(
                BlitRect(dstX, dstY, dstW, dstH, 0f, 0f, texW, texH),
            )

            ThemeImageFit.COVER -> {
                val dstAspect = dstW.toDouble() / dstH.toDouble()
                val texAspect = texW.toDouble() / texH.toDouble()
                val (srcU, srcV, srcW, srcH) = if (texAspect > dstAspect) {
                    val cropW = (texH.toDouble() * dstAspect).roundToInt().coerceIn(1, texW)
                    val u = ((texW - cropW) / 2.0).toFloat()
                    Quad(u, 0f, cropW, texH)
                } else {
                    val cropH = (texW.toDouble() / dstAspect).roundToInt().coerceIn(1, texH)
                    val v = ((texH - cropH) / 2.0).toFloat()
                    Quad(0f, v, texW, cropH)
                }
                listOf(BlitRect(dstX, dstY, dstW, dstH, srcU, srcV, srcW, srcH))
            }

            ThemeImageFit.CONTAIN -> {
                val scale = min(dstW.toDouble() / texW.toDouble(), dstH.toDouble() / texH.toDouble())
                val drawW = (texW * scale).roundToInt().coerceIn(1, dstW)
                val drawH = (texH * scale).roundToInt().coerceIn(1, dstH)
                val drawX = dstX + (dstW - drawW) / 2
                val drawY = dstY + (dstH - drawH) / 2
                listOf(BlitRect(drawX, drawY, drawW, drawH, 0f, 0f, texW, texH))
            }

            ThemeImageFit.TILE -> {
                // Keep tile dimensions sensible so tiny images don't explode draw-call counts
                val minStepW = max(16, ceil(dstW.toDouble() / MAX_TILES_PER_AXIS).toInt())
                val minStepH = max(16, ceil(dstH.toDouble() / MAX_TILES_PER_AXIS).toInt())
                val tileW = max(texW, minStepW)
                val tileH = max(texH, minStepH)
                val out = ArrayList<BlitRect>()
                var y = dstY
                while (y < dstY + dstH) {
                    val drawH = min(tileH, dstY + dstH - y)
                    val srcH = ((drawH.toDouble() / tileH.toDouble()) * texH.toDouble()).roundToInt().coerceIn(1, texH)
                    var x = dstX
                    while (x < dstX + dstW) {
                        val drawW = min(tileW, dstX + dstW - x)
                        val srcW = ((drawW.toDouble() / tileW.toDouble()) * texW.toDouble()).roundToInt().coerceIn(1, texW)
                        out.add(BlitRect(x, y, drawW, drawH, 0f, 0f, srcW, srcH))
                        x += tileW
                    }
                    y += tileH
                }
                out
            }
        }
    }

    private data class Quad(val u: Float, val v: Float, val w: Int, val h: Int)

    /**
     * Generates a readable, WCAG AA 4.5:1 verified [ThemePalette] from an image's ARGB pixels.
     * Samples up to ~4,096 pixels uniformly, extracts the dominant backdrop hue and most vibrant
     * accent color, builds harmonious surface/text/chart roles, and runs [ContrastChecker.applyFixes].
     */
    fun extractThemeFromArgbPixels(
        themeName: String,
        imageFileName: String,
        pixels: IntArray,
        width: Int,
        height: Int,
    ): ThemePalette {
        val cleanImage = sanitizeImageFileName(imageFileName)
        val safeName = themeName.trim().ifEmpty {
            cleanImage.substringBeforeLast('.').ifEmpty { "Image Theme" }
        }.take(32)
        if (pixels.isEmpty() || width <= 0 || height <= 0) {
            return BuiltInThemes.DARK.copy(
                id = "custom_image",
                name = safeName,
                builtIn = false,
                backgroundImage = cleanImage,
            )
        }

        val total = min(pixels.size, width * height)
        val step = max(1, total / 4096)

        // 16x16x16 RGB color histogram (4096 bins)
        val binCount = IntArray(4096)
        val binR = LongArray(4096)
        val binG = LongArray(4096)
        val binB = LongArray(4096)

        var sampled = 0
        var lumSum = 0.0
        var idx = 0
        while (idx < total) {
            val argb = pixels[idx]
            val a = (argb ushr 24) and 0xFF
            if (a >= 64) {
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                val bin = ((r ushr 4) shl 8) or ((g ushr 4) shl 4) or (b ushr 4)
                binCount[bin] += 1
                binR[bin] += r
                binG[bin] += g
                binB[bin] += b
                lumSum += ContrastChecker.relativeLuminance(0xFF000000.toInt() or (r shl 16) or (g shl 8) or b)
                sampled += 1
            }
            idx += step
        }

        if (sampled == 0) {
            return BuiltInThemes.DARK.copy(
                id = "custom_image",
                name = safeName,
                builtIn = false,
                backgroundImage = cleanImage,
            )
        }

        var dominantBin = -1
        var dominantCount = 0
        var accentBin = -1
        var bestAccentScore = -1.0

        for (bin in 0 until 4096) {
            val count = binCount[bin]
            if (count <= 0) continue
            val r = (binR[bin] / count).toInt()
            val g = (binG[bin] / count).toInt()
            val b = (binB[bin] / count).toInt()
            if (count > dominantCount) {
                dominantCount = count
                dominantBin = bin
            }
            val (_, sat, light) = rgbToHsl(r, g, b)
            // Favor vibrant mid-luminance hues that stand out well as UI accents
            if (sat >= 0.22 && light in 0.22..0.82) {
                val weight = (count.toDouble() / sampled.toDouble()).pow(0.35)
                val midLightBonus = 1.0 - kotlin.math.abs(light - 0.55)
                val score = sat * weight * (0.6 + 0.4 * midLightBonus)
                if (score > bestAccentScore) {
                    bestAccentScore = score
                    accentBin = bin
                }
            }
        }

        val domRgb = binAverageRgb(dominantBin, binCount, binR, binG, binB) ?: Triple(24, 28, 38)
        val accRgb = binAverageRgb(accentBin, binCount, binR, binG, binB) ?: domRgb
        val (domHue, domSat, _) = rgbToHsl(domRgb.first, domRgb.second, domRgb.third)
        val (accHue, accSat, _) = rgbToHsl(accRgb.first, accRgb.second, accRgb.third)

        val avgLum = lumSum / sampled.toDouble()
        val isLight = avgLum >= 0.62

        val baseSat = domSat.coerceIn(0.08, 0.34)
        val vibrantSat = accSat.coerceIn(0.55, 0.88)

        val rawPalette = if (isLight) {
            val bg = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 0.55, 0.95), 0xF0)
            val surface = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 0.60, 0.91), 0xF5)
            val raised = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 0.65, 0.85), 0xFF)
            val border = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 0.70, 0.66), 0xFF)
            val primaryText = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 0.45, 0.12), 0xFF)
            val mutedText = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 0.35, 0.31), 0xFF)
            val accent = ColorMath.withAlpha(hslToRgb(accHue, vibrantSat, 0.38), 0xFF)
            val textOnAccent = 0xFFFFFFFF.toInt()
            val focus = ColorMath.withAlpha(hslToRgb(accHue, vibrantSat, 0.32), 0xFF)
            BuiltInThemes.LIGHT.copy(
                id = "custom_image",
                name = safeName,
                builtIn = false,
                background = bg,
                surface = surface,
                raisedSurface = raised,
                border = border,
                primaryText = primaryText,
                mutedText = mutedText,
                accent = accent,
                textOnAccent = textOnAccent,
                focusOutline = focus,
                series1 = accent,
                backgroundImage = cleanImage,
            )
        } else {
            val bg = ColorMath.withAlpha(hslToRgb(domHue, baseSat, 0.08), 0xEE)
            val surface = ColorMath.withAlpha(hslToRgb(domHue, baseSat, 0.12), 0xF2)
            val raised = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 1.1, 0.18), 0xFF)
            val border = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 1.15, 0.32), 0xFF)
            val primaryText = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 0.30, 0.95), 0xFF)
            val mutedText = ColorMath.withAlpha(hslToRgb(domHue, baseSat * 0.40, 0.72), 0xFF)
            val accent = ColorMath.withAlpha(hslToRgb(accHue, vibrantSat, 0.62), 0xFF)
            val textOnAccent = if (ContrastChecker.contrastRatio(0xFF101218.toInt(), accent) >= ContrastChecker.WCAG_AA_NORMAL) {
                0xFF101218.toInt()
            } else {
                0xFFFFFFFF.toInt()
            }
            val focus = ColorMath.withAlpha(hslToRgb(accHue, vibrantSat, 0.70), 0xFF)
            BuiltInThemes.DARK.copy(
                id = "custom_image",
                name = safeName,
                builtIn = false,
                background = bg,
                surface = surface,
                raisedSurface = raised,
                border = border,
                primaryText = primaryText,
                mutedText = mutedText,
                accent = accent,
                textOnAccent = textOnAccent,
                focusOutline = focus,
                series1 = accent,
                backgroundImage = cleanImage,
            )
        }

        return ContrastChecker.applyFixes(rawPalette)
    }

    private fun binAverageRgb(
        bin: Int,
        counts: IntArray,
        sumR: LongArray,
        sumG: LongArray,
        sumB: LongArray,
    ): Triple<Int, Int, Int>? {
        if (bin < 0 || counts[bin] <= 0) return null
        val c = counts[bin]
        return Triple(
            (sumR[bin] / c).toInt().coerceIn(0, 255),
            (sumG[bin] / c).toInt().coerceIn(0, 255),
            (sumB[bin] / c).toInt().coerceIn(0, 255),
        )
    }

    internal fun rgbToHsl(r: Int, g: Int, b: Int): Triple<Double, Double, Double> {
        val rf = r / 255.0
        val gf = g / 255.0
        val bf = b / 255.0
        val maxC = max(rf, max(gf, bf))
        val minC = min(rf, min(gf, bf))
        val delta = maxC - minC
        val l = (maxC + minC) / 2.0
        if (delta < 1e-6) return Triple(0.0, 0.0, l)
        val s = delta / (1.0 - kotlin.math.abs(2.0 * l - 1.0))
        val rawH = when (maxC) {
            rf -> ((gf - bf) / delta) % 6.0
            gf -> ((bf - rf) / delta) + 2.0
            else -> ((rf - gf) / delta) + 4.0
        }
        val h = ((rawH * 60.0) + 360.0) % 360.0
        return Triple(h, s.coerceIn(0.0, 1.0), l.coerceIn(0.0, 1.0))
    }

    internal fun hslToRgb(hDeg: Double, s: Double, l: Double): Int {
        val h = ((hDeg % 360.0) + 360.0) % 360.0
        val sat = s.coerceIn(0.0, 1.0)
        val lig = l.coerceIn(0.0, 1.0)
        val c = (1.0 - kotlin.math.abs(2.0 * lig - 1.0)) * sat
        val x = c * (1.0 - kotlin.math.abs(((h / 60.0) % 2.0) - 1.0))
        val m = lig - c / 2.0
        val (rf, gf, bf) = when {
            h < 60.0 -> Triple(c, x, 0.0)
            h < 120.0 -> Triple(x, c, 0.0)
            h < 180.0 -> Triple(0.0, c, x)
            h < 240.0 -> Triple(0.0, x, c)
            h < 300.0 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        val r = ((rf + m) * 255.0).roundToInt().coerceIn(0, 255)
        val g = ((gf + m) * 255.0).roundToInt().coerceIn(0, 255)
        val b = ((bf + m) * 255.0).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
