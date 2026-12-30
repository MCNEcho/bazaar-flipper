package com.bazaarflipper.ui.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class ContrastIssue(
    val foregroundRole: String,
    val backgroundRole: String,
    val ratio: Double,
    val requiredRatio: Double,
    val suggestedColor: Int,
)

object ContrastChecker {
    const val WCAG_AA_NORMAL = 4.5
    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    fun relativeLuminance(argb: Int): Double {
        val r = linearize(ColorMath.red(argb) / 255.0)
        val g = linearize(ColorMath.green(argb) / 255.0)
        val b = linearize(ColorMath.blue(argb) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val opaqueBg = if (ColorMath.alpha(bgArgb) < 255) ColorMath.blendOver(bgArgb, BLACK) else bgArgb
        val compositedFg = if (ColorMath.alpha(fgArgb) < 255) ColorMath.blendOver(fgArgb, opaqueBg) else fgArgb
        val l1 = relativeLuminance(compositedFg)
        val l2 = relativeLuminance(opaqueBg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    fun meetsAA(fgArgb: Int, bgArgb: Int, minRatio: Double = WCAG_AA_NORMAL): Boolean =
        contrastRatio(fgArgb, bgArgb) >= minRatio

    fun fixContrast(fgArgb: Int, bgArgb: Int, minRatio: Double = WCAG_AA_NORMAL): Int {
        if (meetsAA(fgArgb, bgArgb, minRatio)) return fgArgb
        val opaqueBg = if (ColorMath.alpha(bgArgb) < 255) ColorMath.blendOver(bgArgb, BLACK) else bgArgb
        val whiteRatio = contrastRatio(WHITE, opaqueBg)
        val blackRatio = contrastRatio(BLACK, opaqueBg)
        val target = if (whiteRatio >= blackRatio) WHITE else BLACK
        val alpha = ColorMath.alpha(fgArgb).takeIf { it > 0 } ?: 255

        for (step in 1..20) {
            val candidate = ColorMath.withAlpha(ColorMath.lerp(fgArgb, target, step / 20.0), alpha)
            if (contrastRatio(candidate, opaqueBg) >= minRatio) {
                return candidate
            }
        }
        return ColorMath.withAlpha(target, alpha)
    }

    fun auditTheme(palette: ThemePalette, minRatio: Double = WCAG_AA_NORMAL): List<ContrastIssue> {
        val checks = listOf(
            Triple("primaryText", palette.primaryText, "background" to palette.background),
            Triple("primaryText", palette.primaryText, "surface" to palette.surface),
            Triple("primaryText", palette.primaryText, "raisedSurface" to palette.raisedSurface),
            Triple("mutedText", palette.mutedText, "surface" to palette.surface),
            Triple("textOnAccent", palette.textOnAccent, "accent" to palette.accent),
        )
        val issues = ArrayList<ContrastIssue>()
        for ((fgRole, fg, bgPair) in checks) {
            val (bgRole, bg) = bgPair
            val ratio = contrastRatio(fg, bg)
            if (ratio < minRatio) {
                issues.add(
                    ContrastIssue(
                        foregroundRole = fgRole,
                        backgroundRole = bgRole,
                        ratio = ratio,
                        requiredRatio = minRatio,
                        suggestedColor = fixContrast(fg, bg, minRatio),
                    )
                )
            }
        }
        return issues
    }

    fun applyFixes(palette: ThemePalette, minRatio: Double = WCAG_AA_NORMAL): ThemePalette {
        var fixed = palette
        if (!meetsAA(fixed.primaryText, fixed.background, minRatio)) {
            fixed = fixed.copy(primaryText = fixContrast(fixed.primaryText, fixed.background, minRatio))
        }
        if (!meetsAA(fixed.primaryText, fixed.surface, minRatio)) {
            fixed = fixed.copy(primaryText = fixContrast(fixed.primaryText, fixed.surface, minRatio))
        }
        if (!meetsAA(fixed.primaryText, fixed.raisedSurface, minRatio)) {
            fixed = fixed.copy(primaryText = fixContrast(fixed.primaryText, fixed.raisedSurface, minRatio))
        }
        if (!meetsAA(fixed.mutedText, fixed.surface, minRatio)) {
            fixed = fixed.copy(mutedText = fixContrast(fixed.mutedText, fixed.surface, minRatio))
        }
        if (!meetsAA(fixed.textOnAccent, fixed.accent, minRatio)) {
            fixed = fixed.copy(textOnAccent = fixContrast(fixed.textOnAccent, fixed.accent, minRatio))
        }
        return fixed
    }

    private fun linearize(channel: Double): Double =
        if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
}
