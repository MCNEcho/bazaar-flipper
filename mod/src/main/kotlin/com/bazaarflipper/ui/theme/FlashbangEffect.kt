package com.bazaarflipper.ui.theme

import com.bazaarflipper.ui.compat.McGuiCompat
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.roundToInt

/**
 * 2-second full-screen white flashbang joke effect triggered when selecting the `Flashbang`
 * theme or when `appearance.flashbangPrankEnabled` is turned on and a theme is clicked.
 * Respects `reduceMotion` and can be dismissed immediately with Esc.
 */
object FlashbangEffect {
    const val FLASHBANG_THEME_ID = "flashbang"
    const val DURATION_MS = 2_000L
    const val SOLID_HOLD_MS = 1_400L

    @Volatile
    private var startedAtMs: Long = 0L

    fun shouldTrigger(
        themeId: String,
        prankEnabled: Boolean,
        reduceMotion: Boolean,
    ): Boolean {
        if (reduceMotion) return false
        return prankEnabled || themeId.equals(FLASHBANG_THEME_ID, ignoreCase = true)
    }

    fun alphaAt(
        nowMs: Long,
        flashStartMs: Long,
        durationMs: Long = DURATION_MS,
        solidHoldMs: Long = SOLID_HOLD_MS,
    ): Double {
        if (flashStartMs <= 0L || durationMs <= 0L) return 0.0
        val elapsed = nowMs - flashStartMs
        if (elapsed < 0L || elapsed >= durationMs) return 0.0
        if (elapsed <= solidHoldMs) return 1.0
        val fadeWindow = (durationMs - solidHoldMs).coerceAtLeast(1L)
        val t = (elapsed - solidHoldMs).toDouble() / fadeWindow.toDouble()
        return (1.0 - t).coerceIn(0.0, 1.0)
    }

    fun trigger(nowMs: Long = System.currentTimeMillis(), playSound: Boolean = true) {
        startedAtMs = nowMs
        if (playSound) {
            try {
                McGuiCompat.playAlertSound(volume = 0.7f, pitch = 1.8f)
            } catch (_: Exception) {
                // Ignore in headless tests
            }
        }
    }

    fun dismiss() {
        startedAtMs = 0L
    }

    fun isActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        alphaAt(nowMs, startedAtMs) > 0.0

    fun renderOverlay(
        graphics: GuiGraphicsExtractor,
        screenW: Int,
        screenH: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val alpha = alphaAt(nowMs, startedAtMs)
        if (alpha <= 0.004) {
            if (startedAtMs > 0L && nowMs - startedAtMs >= DURATION_MS) {
                startedAtMs = 0L
            }
            return false
        }
        val aInt = (alpha * 255.0).roundToInt().coerceIn(0, 255)
        val color = (aInt shl 24) or 0x00FFFFFF
        graphics.fill(0, 0, screenW, screenH, color)
        return true
    }
}
