package com.bazaarflipper.ui.widgets

import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import net.minecraft.client.gui.GuiGraphicsExtractor

data class ReorderableItem(
    val id: String,
    val label: String,
    val visible: Boolean = true,
)

class ReorderableListWidget(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    items: List<ReorderableItem>,
    narrationLabel: String = "",
    tooltip: String? = null,
    enabled: Boolean = true,
    private val onOrderChanged: (List<ReorderableItem>) -> Unit,
) : UiWidget(
    x = x,
    y = y,
    width = width,
    height = height,
    narrationLabel = narrationLabel,
    tooltip = tooltip,
    enabled = enabled,
) {
    val entries: MutableList<ReorderableItem> = items.toMutableList()
    private val rowHeight = 20
    private var draggingIndex: Int = -1
    private var scrollOffset: Int = 0

    override fun draw(
        graphics: GuiGraphicsExtractor,
        ctx: WidgetRenderContext,
        mouseX: Int,
        mouseY: Int,
        hovered: Boolean,
    ) {
        val p = ctx.palette
        McGuiCompat.drawRoundedRect(graphics, x, y, width, height, p.surface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, x, y, width, height, p.border, ctx.cornerStyle)

        McGuiCompat.withScissor(graphics, x + 1, y + 1, x + width - 1, y + height - 1) {
            entries.forEachIndexed { idx, entry ->
                val ry = y + 2 + idx * rowHeight - scrollOffset
                if (ry + rowHeight < y || ry > y + height) return@forEachIndexed

                val isDragging = idx == draggingIndex
                val rowBg = if (isDragging) ColorMath.multiplyAlpha(p.accent, 0.35) else p.raisedSurface
                McGuiCompat.drawRoundedRect(graphics, x + 3, ry, width - 6, rowHeight - 2, rowBg, ctx.cornerStyle)

                val textY = ry + (rowHeight - 2 - ctx.font.lineHeight) / 2
                McGuiCompat.text(graphics, ctx.font, "≡", x + 7, textY, p.mutedText)
                val labelCol = if (entry.visible) p.primaryText else p.mutedText
                McGuiCompat.text(graphics, ctx.font, entry.label, x + 18, textY, labelCol)

                val eyeCol = if (entry.visible) p.success else p.mutedText
                McGuiCompat.text(graphics, ctx.font, if (entry.visible) "●" else "○", x + width - 48, textY, eyeCol)
                McGuiCompat.text(graphics, ctx.font, "▲", x + width - 32, textY, if (idx > 0) p.primaryText else p.mutedText)
                McGuiCompat.text(graphics, ctx.font, "▼", x + width - 18, textY, if (idx < entries.lastIndex) p.primaryText else p.mutedText)
            }
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled || button != 0 || !contains(mouseX, mouseY)) return false
        val idx = ((mouseY - y - 2 + scrollOffset) / rowHeight).toInt()
        if (idx !in entries.indices) return false

        when {
            mouseX >= x + width - 22 -> move(idx, idx + 1)
            mouseX >= x + width - 36 -> move(idx, idx - 1)
            mouseX >= x + width - 54 -> toggleVisible(idx)
            else -> draggingIndex = idx
        }
        focused = true
        return true
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, deltaX: Double, deltaY: Double): Boolean {
        if (!enabled || draggingIndex !in entries.indices) return false
        val targetIdx = ((mouseY - y - 2 + scrollOffset) / rowHeight).toInt().coerceIn(0, entries.lastIndex)
        if (targetIdx != draggingIndex) {
            move(draggingIndex, targetIdx)
            draggingIndex = targetIdx
        }
        return true
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val was = draggingIndex != -1
        draggingIndex = -1
        return was
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollY: Double): Boolean {
        if (!contains(mouseX, mouseY)) return false
        val maxScroll = (entries.size * rowHeight + 4 - height).coerceAtLeast(0)
        scrollOffset = (scrollOffset - (scrollY * rowHeight).toInt()).coerceIn(0, maxScroll)
        return true
    }

    private fun move(from: Int, to: Int) {
        if (from !in entries.indices || to !in entries.indices || from == to) return
        val item = entries.removeAt(from)
        entries.add(to, item)
        McGuiCompat.playClickSound()
        onOrderChanged(entries.toList())
    }

    private fun toggleVisible(idx: Int) {
        val entry = entries[idx]
        entries[idx] = entry.copy(visible = !entry.visible)
        McGuiCompat.playClickSound()
        onOrderChanged(entries.toList())
    }
}
