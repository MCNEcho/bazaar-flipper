package com.bazaarflipper.ui.theme

import kotlinx.serialization.Serializable

@Serializable
data class ThemePalette(
    val id: String,
    val name: String,
    val builtIn: Boolean = false,
    val background: Int,
    val surface: Int,
    val raisedSurface: Int,
    val border: Int,
    val primaryText: Int,
    val mutedText: Int,
    val accent: Int,
    val textOnAccent: Int,
    val success: Int,
    val warning: Int,
    val error: Int,
    val info: Int,
    val focusOutline: Int,
    val series1: Int,
    val series2: Int,
    val series3: Int,
    val series4: Int,
    val series5: Int,
    val series6: Int,
    val bazaarBuy: Int,
    val bazaarSell: Int,
    val bazaarProfit: Int,
    val bazaarLoss: Int,
    val staleData: Int,
    val backgroundImage: String = "",
) {
    fun withAccentOverride(newAccent: Int): ThemePalette {
        val safeText = if (ContrastChecker.meetsAA(textOnAccent, newAccent)) {
            textOnAccent
        } else {
            ContrastChecker.fixContrast(textOnAccent, newAccent)
        }
        return copy(accent = newAccent, focusOutline = newAccent, textOnAccent = safeText)
    }

    fun withBackgroundOpacity(opacity: Double): ThemePalette = copy(
        background = ColorMath.multiplyAlpha(background, opacity),
        surface = ColorMath.multiplyAlpha(surface, opacity.coerceAtLeast(0.45)),
    )

    fun seriesColor(index: Int): Int = when (Math.floorMod(index, 6)) {
        0 -> series1
        1 -> series2
        2 -> series3
        3 -> series4
        4 -> series5
        else -> series6
    }
}
