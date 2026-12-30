package com.bazaarflipper.ui.widgets

import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.roundToInt

class ToggleWidget(
    x: Int,
    y: Int,
    width: Int = 34,
    height: Int = 18,
    var value: Boolean,
    narrationLabel: String = "",
    tooltip: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    private val onChange: (Boolean) -> Unit,
) : UiWidget(
    x = x,
    y = y,
    width = width,
    height = height,
    narrationLabel = narrationLabel,
    tooltip = tooltip,
    enabled = enabled,
    disabledReason = disabledReason,
) {
    private var slideProgress: Float = if (value) 1f else 0f

    override fun draw(
        graphics: GuiGraphicsExtractor,
        ctx: WidgetRenderContext,
        mouseX: Int,
        mouseY: Int,
        hovered: Boolean,
    ) {
        val p = ctx.palette
        slideProgress = stepAnimation(slideProgress, if (value) 1f else 0f, ctx.reducedMotion, ctx.deltaSeconds, speed = 14f)

        val offTrack = ColorMath.lerp(p.surface, p.raisedSurface, 0.7)
        val track = if (!enabled) {
            ColorMath.multiplyAlpha(p.surface, 0.6)
        } else {
            val base = ColorMath.lerp(offTrack, p.accent, slideProgress.toDouble())
            ColorMath.lerp(base, p.primaryText, hoverProgress.toDouble() * 0.1)
        }
        val borderCol = if (value && enabled) p.accent else p.border
        McGuiCompat.drawRoundedRect(graphics, x, y, width, height, track, ctx.cornerStyle, radius = 2)
        McGuiCompat.drawRoundedOutline(graphics, x, y, width, height, borderCol, ctx.cornerStyle, radius = 2)

        val thumbSize = (height - 4).coerceAtLeast(8)
        val travel = (width - thumbSize - 4).coerceAtLeast(0)
        val thumbX = x + 2 + (travel * slideProgress).roundToInt()
        val thumbY = y + 2
        val thumbCol = if (!enabled) p.mutedText else if (value) p.textOnAccent else p.primaryText
        McGuiCompat.drawRoundedRect(graphics, thumbX, thumbY, thumbSize, thumbSize, thumbCol, ctx.cornerStyle, radius = 2)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled || button != 0 || !contains(mouseX, mouseY)) return false
        toggle()
        return true
    }

    override fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!enabled || !focused) return false
        if (scancode == InputConstants.KEY_RETURN || scancode == InputConstants.KEY_SPACE) {
            toggle()
            return true
        }
        return false
    }

    private fun toggle() {
        value = !value
        McGuiCompat.playClickSound()
        onChange(value)
    }
}
