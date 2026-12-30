package com.bazaarflipper.ui.widgets

import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor

class KeybindCaptureWidget(
    x: Int,
    y: Int,
    width: Int = 110,
    height: Int = 18,
    var keyDisplayName: String,
    var conflicts: List<String> = emptyList(),
    narrationLabel: String = "",
    tooltip: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    private val onKeyCaptured: (scancode: Int, keycode: Int) -> Unit,
    private val onClear: () -> Unit = {},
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
    var capturing: Boolean = false
        private set

    override fun draw(
        graphics: GuiGraphicsExtractor,
        ctx: WidgetRenderContext,
        mouseX: Int,
        mouseY: Int,
        hovered: Boolean,
    ) {
        val p = ctx.palette
        val hasConflict = conflicts.isNotEmpty()
        val bg = when {
            !enabled -> ColorMath.multiplyAlpha(p.surface, 0.55)
            capturing -> ColorMath.multiplyAlpha(p.accent, 0.35)
            else -> ColorMath.lerp(p.raisedSurface, p.accent, hoverProgress.toDouble() * 0.16)
        }
        val borderCol = when {
            capturing -> p.focusOutline
            hasConflict -> p.warning
            else -> p.border
        }

        McGuiCompat.drawRoundedRect(graphics, x, y, width, height, bg, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, x, y, width, height, borderCol, ctx.cornerStyle)

        val label = when {
            capturing -> "> Press key... <"
            hasConflict -> "! $keyDisplayName"
            else -> keyDisplayName
        }
        val textCol = when {
            !enabled -> p.mutedText
            capturing -> p.primaryText
            hasConflict -> p.warning
            else -> p.primaryText
        }
        val textY = y + (height - ctx.font.lineHeight) / 2
        McGuiCompat.centeredText(graphics, ctx.font, label, x + width / 2, textY, textCol)

        if (hasConflict && contains(mouseX.toDouble(), mouseY.toDouble())) {
            val conflictTip = "Conflicts with: ${conflicts.joinToString(", ")}"
            McGuiCompat.setTooltipForNextFrame(graphics, ctx.font, conflictTip, mouseX, mouseY)
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled) return false
        if (contains(mouseX, mouseY) && button == 0) {
            capturing = !capturing
            focused = true
            McGuiCompat.playClickSound()
            return true
        }
        if (capturing) {
            capturing = false
        }
        return false
    }

    override fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!enabled || !capturing) return false
        capturing = false
        if (scancode == InputConstants.KEY_ESCAPE) {
            onClear()
            return true
        }
        onKeyCaptured(scancode, keycode)
        McGuiCompat.playClickSound()
        return true
    }
}
