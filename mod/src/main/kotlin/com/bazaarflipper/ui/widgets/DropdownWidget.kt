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

    var scrollOffset: Int = 0
        private set

    private var highlightedIndex: Int = options.indexOf(selected).coerceAtLeast(0)
    private var lastHoverMouseX: Int = Int.MIN_VALUE
    private var lastHoverMouseY: Int = Int.MIN_VALUE
    private val optionHeight = 16
    private val maxVisibleOptions = 8

    fun visibleOptionCount(): Int = options.size.coerceAtMost(maxVisibleOptions)

    fun maxScrollOffset(): Int = (options.size - maxVisibleOptions).coerceAtLeast(0)

    fun overlayHeight(): Int = visibleOptionCount() * optionHeight

    fun scrollBy(deltaRows: Int) {
        scrollOffset = (scrollOffset + deltaRows).coerceIn(0, maxScrollOffset())
    }

    private fun ensureIndexVisible(index: Int) {
        if (options.isEmpty()) {
            scrollOffset = 0
            return
        }
        val clamped = index.coerceIn(0, options.lastIndex)
        if (clamped < scrollOffset) {
            scrollOffset = clamped
        } else if (clamped >= scrollOffset + maxVisibleOptions) {
            scrollOffset = (clamped - maxVisibleOptions + 1).coerceIn(0, maxScrollOffset())
        }
    }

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
        val hasScrollbar = maxScrollOffset() > 0
        val contentRightPad = if (hasScrollbar) 7 else 2
        scrollOffset = scrollOffset.coerceIn(0, maxScrollOffset())

        McGuiCompat.drawRoundedRect(graphics, x, menuY, width, menuH, p.surface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, x, menuY, width, menuH, p.border, ctx.cornerStyle)

        val visibleCount = visibleOptionCount()
        val mouseMoved = mouseX != lastHoverMouseX || mouseY != lastHoverMouseY
        lastHoverMouseX = mouseX
        lastHoverMouseY = mouseY
        McGuiCompat.withScissor(graphics, x + 1, menuY + 1, x + width - 1, menuY + menuH - 1) {
            for (row in 0 until visibleCount) {
                val idx = scrollOffset + row
                if (idx !in options.indices) break
                val opt = options[idx]
                val oy = menuY + row * optionHeight
                val rowHover = mouseX >= x && mouseX < x + width && mouseY >= oy && mouseY < oy + optionHeight
                if (rowHover && mouseMoved) highlightedIndex = idx

                val isSelected = opt == selected
                when {
                    isSelected -> McGuiCompat.drawRoundedRect(graphics, x + 1, oy + 1, width - contentRightPad, optionHeight - 2, p.accent, ctx.cornerStyle)
                    idx == highlightedIndex -> McGuiCompat.drawRoundedRect(graphics, x + 1, oy + 1, width - contentRightPad, optionHeight - 2, p.raisedSurface, ctx.cornerStyle)
                }
                val fg = if (isSelected) p.textOnAccent else p.primaryText
                val clipped = McGuiCompat.ellipsize(ctx.font, labelOf(opt), (width - 10 - contentRightPad).coerceAtLeast(1))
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
            if (hasScrollbar) {
                val trackX = x + width - 4
                val trackY = menuY + 2
                val trackH = (menuH - 4).coerceAtLeast(8)
                graphics.fill(trackX, trackY, trackX + 2, trackY + trackH, ColorMath.multiplyAlpha(p.border, 0.55))
                val thumbH = ((visibleCount.toDouble() / options.size.toDouble()) * trackH).toInt().coerceIn(10, trackH)
                val thumbRange = (trackH - thumbH).coerceAtLeast(1)
                val thumbY = trackY + ((scrollOffset.toDouble() / maxScrollOffset().toDouble()) * thumbRange).toInt()
                graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, p.accent)
            }
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled || button != 0) return false
        if (expanded) {
            val menuY = y + height + 2
            val menuH = overlayHeight()
            if (mouseX >= x && mouseX < x + width && mouseY >= menuY && mouseY < menuY + menuH) {
                val row = ((mouseY - menuY) / optionHeight).toInt().coerceIn(0, visibleOptionCount() - 1)
                val idx = (scrollOffset + row).coerceIn(0, options.lastIndex)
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
            if (expanded) {
                ensureIndexVisible(highlightedIndex)
            }
            McGuiCompat.playClickSound()
            return true
        }
        return false
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollY: Double): Boolean {
        if (!enabled || !expanded || maxScrollOffset() <= 0) return false
        val menuY = y + height + 2
        val menuH = overlayHeight()
        val overOverlay = mouseX >= x && mouseX < x + width && mouseY >= menuY && mouseY < menuY + menuH
        if (!overOverlay && !contains(mouseX, mouseY)) return false
        val delta = when {
            scrollY > 0.0 -> -1
            scrollY < 0.0 -> 1
            else -> 0
        }
        if (delta != 0) {
            scrollBy(delta)
            return true
        }
        return false
    }

    override fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!enabled || !focused || options.isEmpty()) return false
        if (!expanded) {
            if (scancode == InputConstants.KEY_RETURN || scancode == InputConstants.KEY_SPACE) {
                expanded = true
                highlightedIndex = options.indexOf(selected).coerceAtLeast(0)
                ensureIndexVisible(highlightedIndex)
                return true
            }
            return false
        }
        return when (scancode) {
            InputConstants.KEY_UP -> {
                highlightedIndex = (highlightedIndex - 1).coerceAtLeast(0)
                ensureIndexVisible(highlightedIndex)
                true
            }
            InputConstants.KEY_DOWN -> {
                highlightedIndex = (highlightedIndex + 1).coerceAtMost(options.lastIndex)
                ensureIndexVisible(highlightedIndex)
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
