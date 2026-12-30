package com.bazaarflipper.ui.widgets

import com.bazaarflipper.client.TextSanitizer
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.InputQuirks

class ValidatedTextWidget(
    x: Int,
    y: Int,
    width: Int,
    height: Int = 18,
    var value: String,
    var placeholder: String = "",
    var maxLength: Int = 200,
    var secret: Boolean = false,
    var errorMessage: String? = null,
    var warningMessage: String? = null,
    narrationLabel: String = "",
    tooltip: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    private val validator: (String) -> String? = { null },
    private val onChange: (String) -> Unit,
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
    private var revealSecret = false
    private var selectAll = false

    companion object {
        fun compactNumberValidator(
            min: Double = 0.0,
            max: Double = Double.MAX_VALUE,
            strictMin: Boolean = false,
        ): (String) -> String? = { raw ->
            val parsed = TextSanitizer.parseCompactNumber(raw)
            when {
                parsed == null -> "Enter a valid number (supports k, m, b, t)"
                strictMin && parsed <= min -> "Must be > ${TextSanitizer.expandCompactNumber(min.toString()) ?: min}"
                !strictMin && parsed < min -> "Must be >= ${TextSanitizer.expandCompactNumber(min.toString()) ?: min}"
                parsed > max -> "Must be <= ${TextSanitizer.expandCompactNumber(max.toString()) ?: max}"
                else -> null
            }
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
        val hasError = !errorMessage.isNullOrBlank()
        val hasWarn = !hasError && !warningMessage.isNullOrBlank()
        val bg = if (!enabled) ColorMath.multiplyAlpha(p.surface, 0.55) else p.surface
        val borderCol = when {
            hasError -> p.error
            hasWarn -> p.warning
            focused -> p.focusOutline
            else -> p.border
        }

        McGuiCompat.drawRoundedRect(graphics, x, y, width, height, bg, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, x, y, width, height, borderCol, ctx.cornerStyle)

        val badgeSpace = if (hasError || hasWarn || secret) 14 else 4
        val displayText = when {
            value.isEmpty() -> placeholder
            secret && !revealSecret -> "•".repeat(value.length.coerceAtMost(24))
            else -> value
        }
        val textCol = when {
            value.isEmpty() -> p.mutedText
            !enabled -> p.mutedText
            else -> p.primaryText
        }
        val textY = y + (height - ctx.font.lineHeight) / 2
        McGuiCompat.withScissor(graphics, x + 4, y, x + width - badgeSpace, y + height) {
            val suffix = if (focused && enabled) "|" else ""
            McGuiCompat.text(graphics, ctx.font, displayText + suffix, x + 5, textY, textCol)
        }

        if (hasError) {
            McGuiCompat.text(graphics, ctx.font, "!", x + width - 9, textY, p.error)
        } else if (hasWarn) {
            McGuiCompat.text(graphics, ctx.font, "!", x + width - 9, textY, p.warning)
        } else if (secret) {
            McGuiCompat.text(graphics, ctx.font, if (revealSecret) "◉" else "○", x + width - 11, textY, p.mutedText)
        }

        if (contains(mouseX.toDouble(), mouseY.toDouble()) && (hasError || hasWarn)) {
            McGuiCompat.setTooltipForNextFrame(graphics, ctx.font, (errorMessage ?: warningMessage)!!, mouseX, mouseY)
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled || button != 0) return false
        if (!contains(mouseX, mouseY)) {
            focused = false
            selectAll = false
            return false
        }
        focused = true
        if (secret && mouseX >= x + width - 14) {
            revealSecret = !revealSecret
            return true
        }
        return true
    }

    override fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!enabled || !focused) return false
        val shortcutDown = (modifiers and InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER) != 0
        if (shortcutDown && keycode == InputConstants.KEYCODE_A) {
            selectAll = true
            return true
        }
        if (shortcutDown && keycode == InputConstants.KEYCODE_V) {
            val pasted = McGuiCompat.getClipboard()
            replaceOrAppend(pasted)
            return true
        }
        if (shortcutDown && keycode == InputConstants.KEYCODE_C && !secret) {
            McGuiCompat.setClipboard(value)
            return true
        }
        return when {
            keycode == InputConstants.KEYCODE_BACKSPACE || scancode == InputConstants.KEY_BACKSPACE -> {
                if (selectAll) {
                    setText("")
                    selectAll = false
                } else if (value.isNotEmpty()) {
                    setText(value.dropLast(1))
                }
                true
            }
            scancode == InputConstants.KEY_ESCAPE -> {
                focused = false
                selectAll = false
                true
            }
            else -> false
        }
    }

    override fun charTyped(codepoint: Int): Boolean {
        if (!enabled || !focused) return false
        if (codepoint < 0x20 || codepoint == 0x7F) return false
        replaceOrAppend(codepoint.toChar().toString())
        return true
    }

    private fun replaceOrAppend(chunk: String) {
        val clean = chunk.filter { it.code >= 0x20 && it.code != 0x7F }
        if (clean.isEmpty()) return
        val next = if (selectAll) {
            selectAll = false
            clean.take(maxLength)
        } else {
            (value + clean).take(maxLength)
        }
        setText(next)
    }

    private fun setText(next: String) {
        value = next
        errorMessage = validator(next)
        onChange(next)
    }
}
