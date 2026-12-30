package com.bazaarflipper.ui.widgets

import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import com.bazaarflipper.ui.theme.ThemePalette
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

data class WidgetRenderContext(
    val palette: ThemePalette,
    val cornerStyle: CornerStyle = CornerStyle.ROUNDED,
    val reducedMotion: Boolean = false,
    val deltaSeconds: Float = 0.016f,
    val font: Font,
)

abstract class UiWidget(
    var x: Int,
    var y: Int,
    var width: Int,
    var height: Int,
    var narrationLabel: String = "",
    var tooltip: String? = null,
    var enabled: Boolean = true,
    var disabledReason: String? = null,
    var visible: Boolean = true,
    var focused: Boolean = false,
) {
    protected var hoverProgress: Float = 0f
    protected var focusProgress: Float = 0f

    fun contains(mouseX: Double, mouseY: Double): Boolean =
        visible && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height

    protected fun stepAnimation(current: Float, target: Float, reducedMotion: Boolean, deltaSeconds: Float, speed: Float = 12f): Float {
        if (reducedMotion) return target
        val step = (deltaSeconds.coerceIn(0f, 0.1f) * speed).coerceIn(0f, 1f)
        return current + (target - current) * step
    }

    fun render(graphics: GuiGraphicsExtractor, ctx: WidgetRenderContext, mouseX: Int, mouseY: Int) {
        if (!visible) return
        val hovered = contains(mouseX.toDouble(), mouseY.toDouble()) && enabled
        hoverProgress = stepAnimation(hoverProgress, if (hovered) 1f else 0f, ctx.reducedMotion, ctx.deltaSeconds)
        focusProgress = stepAnimation(focusProgress, if (focused && enabled) 1f else 0f, ctx.reducedMotion, ctx.deltaSeconds)

        draw(graphics, ctx, mouseX, mouseY, hovered)

        if (focusProgress > 0.05f) {
            val outline = ColorMath.multiplyAlpha(ctx.palette.focusOutline, focusProgress.toDouble())
            McGuiCompat.drawRoundedOutline(graphics, x - 1, y - 1, width + 2, height + 2, outline, ctx.cornerStyle)
        }

        if (contains(mouseX.toDouble(), mouseY.toDouble())) {
            val tip = if (!enabled && !disabledReason.isNullOrBlank()) disabledReason else tooltip
            if (!tip.isNullOrBlank()) {
                McGuiCompat.setTooltipForNextFrame(graphics, ctx.font, tip, mouseX, mouseY)
            }
        }
    }

    protected abstract fun draw(
        graphics: GuiGraphicsExtractor,
        ctx: WidgetRenderContext,
        mouseX: Int,
        mouseY: Int,
        hovered: Boolean,
    )

    open fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean = false
    open fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean = false
    open fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, deltaX: Double, deltaY: Double): Boolean = false
    open fun mouseScrolled(mouseX: Double, mouseY: Double, scrollY: Double): Boolean = false
    open fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean = false
    open fun charTyped(codepoint: Int): Boolean = false
}
