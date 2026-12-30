package com.bazaarflipper.ui.widgets

import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor

class DropdownWidget<T>(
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
    var expanded: Boolean = false
        private set

    private var highlightedIndex: Int = options.indexOf(selected).coerceAtLeast(0)
    private val optionHeight = 16

    fun overlayHeight(): Int = (options.size * optionHeight).coerceAtMost(optionHeight * 8)

    override fun draw(
        graphics: GuiGraphicsExtractor,
        ctx: WidgetRenderContext,
        mouseX: Int,
        mouseY: Int,
        hovered: Boolean,
    ) {
        val p = ctx.palette
        val bg = if (!enabled) ColorMath.multiplyAlpha(p.surface, 0.55) else ColorMath.lerp(p.raisedSurface, p.accent, hoverProgress.toDouble() * 0.14)
        val borderCol = if (expanded || focused) p.focusOutline else p.border
        McGuiCompat.drawRoundedRect(graphics, x, y, width, height, bg, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, x, y, width, height, borderCol, ctx.cornerStyle)

        val textY = y + (height - ctx.font.lineHeight) / 2
        McGuiCompat.withScissor(graphics, x + 3, y, x + width - 14, y + height) {
            val clipped = McGuiCompat.ellipsize(ctx.font, labelOf(selected), (width - 20).coerceAtLeast(1))
            McGuiCompat.text(
                graphics,
                ctx.font,
                clipped,
                x + 6,
                textY,
                if (enabled) p.primaryText else p.mutedText,
                shadow = false,
            )
        }
        McGuiCompat.text(graphics, ctx.font, if (expanded) "▲" else "▼", x + width - 12, textY, p.mutedText)
    }

    /** Call after all sibling widgets have drawn so the floating menu renders on top. */
    fun renderOverlay(graphics: GuiGraphicsExtractor, ctx: WidgetRenderContext, mouseX: Int, mouseY: Int) {
        if (!visible || !expanded || options.isEmpty()) return
        val p = ctx.palette
        val menuY = y + height + 2
        val menuH = overlayHeight()

        McGuiCompat.drawRoundedRect(graphics, x, menuY, width, menuH, p.surface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, x, menuY, width, menuH, p.border, ctx.cornerStyle)

        McGuiCompat.withScissor(graphics, x + 1, menuY + 1, x + width - 1, menuY + menuH - 1) {
            options.forEachIndexed { idx, opt ->
                val oy = menuY + idx * optionHeight
                if (oy >= menuY + menuH) return@forEachIndexed
                val rowHover = mouseX >= x && mouseX < x + width && mouseY >= oy && mouseY < oy + optionHeight
                if (rowHover) highlightedIndex = idx

                val isSelected = opt == selected
                when {
                    isSelected -> McGuiCompat.drawRoundedRect(graphics, x + 1, oy + 1, width - 2, optionHeight - 2, p.accent, ctx.cornerStyle)
                    idx == highlightedIndex -> McGuiCompat.drawRoundedRect(graphics, x + 1, oy + 1, width - 2, optionHeight - 2, p.raisedSurface, ctx.cornerStyle)
                }
                val fg = if (isSelected) p.textOnAccent else p.primaryText
                val clipped = McGuiCompat.ellipsize(ctx.font, labelOf(opt), (width - 12).coerceAtLeast(1))
                McGuiCompat.text(
                    graphics,
                    ctx.font,
                    clipped,
                    x + 6,
                    oy + (optionHeight - ctx.font.lineHeight) / 2,
                    fg,
                    shadow = !isSelected,
                )
            }
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled || button != 0) return false
        if (expanded) {
            val menuY = y + height + 2
            val menuH = overlayHeight()
            if (mouseX >= x && mouseX < x + width && mouseY >= menuY && mouseY < menuY + menuH) {
                val idx = ((mouseY - menuY) / optionHeight).toInt().coerceIn(0, options.lastIndex)
                choose(idx)
                return true
            }
            if (!contains(mouseX, mouseY)) {
                expanded = false
                return false
            }
        }
        if (contains(mouseX, mouseY)) {
            expanded = !expanded
            focused = true
            highlightedIndex = options.indexOf(selected).coerceAtLeast(0)
            McGuiCompat.playClickSound()
            return true
        }
        return false
    }

    override fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!enabled || !focused || options.isEmpty()) return false
        if (!expanded) {
            if (scancode == InputConstants.KEY_RETURN || scancode == InputConstants.KEY_SPACE) {
                expanded = true
                return true
            }
            return false
        }
        return when (scancode) {
            InputConstants.KEY_UP -> {
                highlightedIndex = (highlightedIndex - 1).coerceAtLeast(0)
                true
            }
            InputConstants.KEY_DOWN -> {
                highlightedIndex = (highlightedIndex + 1).coerceAtMost(options.lastIndex)
                true
            }
            InputConstants.KEY_RETURN, InputConstants.KEY_SPACE -> {
                choose(highlightedIndex)
                true
            }
            InputConstants.KEY_ESCAPE -> {
                expanded = false
                true
            }
            else -> false
        }
    }

    private fun choose(idx: Int) {
        val next = options[idx]
        expanded = false
        if (next != selected) {
            selected = next
            onChange(next)
        }
        McGuiCompat.playClickSound()
    }
}
