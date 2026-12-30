package com.bazaarflipper.ui.widgets

import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor

enum class ButtonVariant {
    PRIMARY,
    SECONDARY,
    DANGER,
    GHOST,
}

class ActionButtonWidget(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    var label: String,
    var variant: ButtonVariant = ButtonVariant.SECONDARY,
    tooltip: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    private val onClick: () -> Unit,
) : UiWidget(
    x = x,
    y = y,
    width = width,
    height = height,
    narrationLabel = label,
    tooltip = tooltip,
    enabled = enabled,
    disabledReason = disabledReason,
) {
    override fun draw(
        graphics: GuiGraphicsExtractor,
        ctx: WidgetRenderContext,
        mouseX: Int,
        mouseY: Int,
        hovered: Boolean,
    ) {
        val p = ctx.palette
        val (baseBg, hoverBg, borderCol, textCol) = when (variant) {
            ButtonVariant.PRIMARY -> Quad(
                p.accent,
                ColorMath.lerp(p.accent, p.primaryText, 0.16),
                p.accent,
                p.textOnAccent,
            )
            ButtonVariant.SECONDARY -> Quad(
                p.raisedSurface,
                ColorMath.lerp(p.raisedSurface, p.accent, 0.18),
                p.border,
                p.primaryText,
            )
            ButtonVariant.DANGER -> Quad(
                ColorMath.multiplyAlpha(p.error, 0.22),
                ColorMath.multiplyAlpha(p.error, 0.42),
                p.error,
                p.primaryText,
            )
            ButtonVariant.GHOST -> Quad(
                ColorMath.withAlpha(p.surface, 0),
                ColorMath.multiplyAlpha(p.raisedSurface, 0.85),
                ColorMath.withAlpha(p.border, 0),
                p.primaryText,
            )
        }

        val bg = if (!enabled) {
            ColorMath.multiplyAlpha(p.surface, 0.55)
        } else {
            ColorMath.lerp(baseBg, hoverBg, hoverProgress.toDouble())
        }
        val fg = if (!enabled) p.mutedText else textCol
        val stroke = if (!enabled) ColorMath.multiplyAlpha(p.border, 0.45) else borderCol

        if (ColorMath.alpha(bg) > 0) {
            McGuiCompat.drawRoundedRect(graphics, x, y, width, height, bg, ctx.cornerStyle)
        }
        if (ColorMath.alpha(stroke) > 0) {
            McGuiCompat.drawRoundedOutline(graphics, x, y, width, height, stroke, ctx.cornerStyle)
        }
        val textY = y + (height - ctx.font.lineHeight) / 2
        val useShadow = variant != ButtonVariant.PRIMARY
        McGuiCompat.withScissor(graphics, x + 3, y, x + width - 3, y + height) {
            val clipped = McGuiCompat.ellipsize(ctx.font, label, (width - 8).coerceAtLeast(1))
            McGuiCompat.centeredText(graphics, ctx.font, clipped, x + width / 2, textY, fg, shadow = useShadow)
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled || button != 0 || !contains(mouseX, mouseY)) return false
        McGuiCompat.playClickSound()
        onClick()
        return true
    }

    override fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!enabled || !focused) return false
        if (scancode == InputConstants.KEY_RETURN || scancode == InputConstants.KEY_SPACE) {
            McGuiCompat.playClickSound()
            onClick()
            return true
        }
        return false
    }

    private data class Quad(val a: Int, val b: Int, val c: Int, val d: Int)
}
