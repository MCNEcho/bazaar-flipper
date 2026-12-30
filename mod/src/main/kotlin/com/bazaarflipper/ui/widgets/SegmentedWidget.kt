package com.bazaarflipper.ui.widgets

import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor

class SegmentedWidget<T>(
    x: Int,
    y: Int,
    width: Int,
    height: Int = 18,
    val options: List<T>,
    var selected: T,
    private val labelOf: (T) -> String,
    narrationLabel: String = "",
    tooltip: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    private val onChange: (T) -> Unit,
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
    override fun draw(
        graphics: GuiGraphicsExtractor,
        ctx: WidgetRenderContext,
        mouseX: Int,
        mouseY: Int,
        hovered: Boolean,
    ) {
        if (options.isEmpty()) return
        val p = ctx.palette
        McGuiCompat.drawRoundedRect(graphics, x, y, width, height, p.surface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, x, y, width, height, p.border, ctx.cornerStyle)

        val segW = width.toDouble() / options.size
        options.forEachIndexed { idx, opt ->
            val sx = (x + idx * segW).toInt()
            val ex = if (idx == options.lastIndex) x + width else (x + (idx + 1) * segW).toInt()
            val sw = (ex - sx).coerceAtLeast(1)
            val isSelected = opt == selected
            val segHover = enabled && mouseX >= sx && mouseX < ex && mouseY >= y && mouseY < y + height

            if (isSelected) {
                val fill = if (enabled) p.accent else ColorMath.multiplyAlpha(p.accent, 0.5)
                McGuiCompat.drawRoundedRect(graphics, sx + 1, y + 1, sw - 2, height - 2, fill, ctx.cornerStyle)
            } else if (segHover) {
                McGuiCompat.drawRoundedRect(graphics, sx + 1, y + 1, sw - 2, height - 2, p.raisedSurface, ctx.cornerStyle)
            }

            val textColor = when {
                !enabled -> p.mutedText
                isSelected -> p.textOnAccent
                else -> p.primaryText
            }
            val textY = y + (height - ctx.font.lineHeight) / 2
            McGuiCompat.withScissor(graphics, sx + 2, y, ex - 2, y + height) {
                val clipped = McGuiCompat.ellipsize(ctx.font, labelOf(opt), (sw - 6).coerceAtLeast(1))
                McGuiCompat.centeredText(graphics, ctx.font, clipped, sx + sw / 2, textY, textColor, shadow = !isSelected)
            }
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled || button != 0 || options.isEmpty() || !contains(mouseX, mouseY)) return false
        val relX = (mouseX - x).coerceIn(0.0, width - 0.001)
        val idx = ((relX / width) * options.size).toInt().coerceIn(0, options.lastIndex)
        selectIndex(idx)
        return true
    }

    override fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!enabled || !focused || options.isEmpty()) return false
        val currentIdx = options.indexOf(selected).coerceAtLeast(0)
        return when (scancode) {
            InputConstants.KEY_LEFT -> {
                selectIndex((currentIdx - 1).coerceAtLeast(0))
                true
            }
            InputConstants.KEY_RIGHT -> {
                selectIndex((currentIdx + 1).coerceAtMost(options.lastIndex))
                true
            }
            else -> false
        }
    }

    private fun selectIndex(idx: Int) {
        val next = options[idx]
        if (next != selected) {
            selected = next
            McGuiCompat.playClickSound()
            onChange(next)
        }
    }
}
