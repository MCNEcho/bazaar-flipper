package com.bazaarflipper.ui.widgets

import com.bazaarflipper.client.TextSanitizer
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.expm1
import kotlin.math.ln1p
import kotlin.math.round
import kotlin.math.roundToInt

class SliderInputWidget(
    x: Int,
    y: Int,
    width: Int,
    height: Int = 18,
    val min: Double,
    val max: Double,
    val step: Double = 0.0,
    var value: Double,
    private val decimals: Int = 2,
    narrationLabel: String = "",
    tooltip: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    private val onChange: (Double) -> Unit,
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
    private var dragging = false
    private var typingMode = false
    private var textBuffer = formatValue(value)

    val usesLogScale: Boolean
        get() = shouldUseLogScale(min, max)

    companion object {
        const val LOG_SCALE_SPAN_THRESHOLD = 50_000.0

        fun shouldUseLogScale(min: Double, max: Double): Boolean =
            min >= 0.0 && (max - min) >= LOG_SCALE_SPAN_THRESHOLD

        fun valueToFraction(value: Double, min: Double, max: Double): Double {
            if (max <= min) return 0.0
            val clamped = value.coerceIn(min, max)
            return if (shouldUseLogScale(min, max)) {
                val denom = ln1p(max - min)
                if (denom <= 0.0) 0.0 else (ln1p(clamped - min) / denom).coerceIn(0.0, 1.0)
            } else {
                ((clamped - min) / (max - min)).coerceIn(0.0, 1.0)
            }
        }

        fun fractionToValue(fraction: Double, min: Double, max: Double): Double {
            if (max <= min) return min
            val f = fraction.coerceIn(0.0, 1.0)
            return if (shouldUseLogScale(min, max)) {
                (min + expm1(f * ln1p(max - min))).coerceIn(min, max)
            } else {
                (min + (max - min) * f).coerceIn(min, max)
            }
        }

        fun snapValue(raw: Double, min: Double, max: Double, step: Double): Double {
            val clamped = raw.coerceIn(min, max)
            if (step <= 0.0) return clamped
            val stepped = min + round((clamped - min) / step) * step
            return stepped.coerceIn(min, max)
        }
    }

    private fun inputBoxWidth(): Int = minOf(56, maxOf(38, width / 3))
    private fun trackStartX(): Int = x + 2
    private fun trackWidth(): Int = (width - inputBoxWidth() - 10).coerceAtLeast(24)

    fun setValueExternal(newValue: Double) {
        value = clampAndStep(newValue)
        if (!typingMode) textBuffer = formatValue(value)
    }

    override fun draw(
        graphics: GuiGraphicsExtractor,
        ctx: WidgetRenderContext,
        mouseX: Int,
        mouseY: Int,
        hovered: Boolean,
    ) {
        val p = ctx.palette
        val tX = trackStartX()
        val tW = trackWidth()
        val trackY = y + height / 2 - 2
        val fraction = valueToFraction(value, min, max)
        val filledW = (tW * fraction).roundToInt()

        McGuiCompat.drawRoundedRect(graphics, tX, trackY, tW, 4, p.surface, ctx.cornerStyle, radius = 1)
        if (filledW > 0) {
            val fillCol = if (enabled) p.accent else ColorMath.multiplyAlpha(p.accent, 0.5)
            McGuiCompat.drawRoundedRect(graphics, tX, trackY, filledW, 4, fillCol, ctx.cornerStyle, radius = 1)
        }

        val thumbX = (tX + filledW - 4).coerceIn(tX, tX + tW - 8)
        val thumbCol = when {
            !enabled -> p.mutedText
            dragging || hovered -> p.focusOutline
            else -> p.primaryText
        }
        McGuiCompat.drawRoundedRect(graphics, thumbX, y + 3, 8, height - 6, thumbCol, ctx.cornerStyle, radius = 2)

        val boxW = inputBoxWidth()
        val boxX = x + width - boxW
        val boxBorder = if (typingMode) p.focusOutline else p.border
        McGuiCompat.drawRoundedRect(graphics, boxX, y, boxW, height, p.raisedSurface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, boxX, y, boxW, height, boxBorder, ctx.cornerStyle)

        val text = if (typingMode) "$textBuffer|" else formatDisplayValue(value)
        McGuiCompat.withScissor(graphics, boxX + 2, y, boxX + boxW - 2, y + height) {
            val clipped = if (typingMode) text else McGuiCompat.ellipsize(ctx.font, text, (boxW - 8).coerceAtLeast(1))
            McGuiCompat.text(
                graphics,
                ctx.font,
                clipped,
                boxX + 4,
                y + (height - ctx.font.lineHeight) / 2,
                if (enabled) p.primaryText else p.mutedText,
                shadow = false,
            )
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled || button != 0 || !contains(mouseX, mouseY)) {
            if (typingMode) commitTyped()
            return false
        }
        val boxX = x + width - inputBoxWidth()
        if (mouseX >= boxX) {
            typingMode = true
            textBuffer = formatValue(value)
            focused = true
            return true
        }
        if (typingMode) commitTyped()
        dragging = true
        focused = true
        updateFromMouse(mouseX)
        return true
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, deltaX: Double, deltaY: Double): Boolean {
        if (!enabled || !dragging) return false
        updateFromMouse(mouseX)
        return true
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val was = dragging
        dragging = false
        return was
    }

    override fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!enabled || !focused) return false
        if (typingMode) {
            return when {
                keycode == InputConstants.KEYCODE_BACKSPACE || scancode == InputConstants.KEY_BACKSPACE -> {
                    if (textBuffer.isNotEmpty()) textBuffer = textBuffer.dropLast(1)
                    true
                }
                scancode == InputConstants.KEY_RETURN -> {
                    commitTyped()
                    true
                }
                scancode == InputConstants.KEY_ESCAPE -> {
                    typingMode = false
                    textBuffer = formatValue(value)
                    true
                }
                else -> false
            }
        }
        val delta = if (step > 0.0) step else (max - min) / 20.0
        return when (scancode) {
            InputConstants.KEY_LEFT -> {
                if (usesLogScale) {
                    applyValue(fractionToValue((valueToFraction(value, min, max) - 0.02).coerceIn(0.0, 1.0), min, max))
                } else {
                    applyValue(value - delta)
                }
                true
            }
            InputConstants.KEY_RIGHT -> {
                if (usesLogScale) {
                    applyValue(fractionToValue((valueToFraction(value, min, max) + 0.02).coerceIn(0.0, 1.0), min, max))
                } else {
                    applyValue(value + delta)
                }
                true
            }
            else -> false
        }
    }

    override fun charTyped(codepoint: Int): Boolean {
        if (!enabled || !typingMode) return false
        val ch = codepoint.toChar()
        if (ch.isDigit() || ch == '.' || ch == '-' || ch == ',' || ch == '_' || ch == ' ' ||
            ch.lowercaseChar() in setOf('k', 'm', 'b', 't')
        ) {
            if (textBuffer.length < 20) textBuffer += ch
            return true
        }
        return false
    }

    private fun updateFromMouse(mouseX: Double) {
        val fraction = ((mouseX - trackStartX()) / trackWidth().toDouble()).coerceIn(0.0, 1.0)
        applyValue(fractionToValue(fraction, min, max))
    }

    private fun commitTyped() {
        typingMode = false
        val parsed = TextSanitizer.parseCompactNumber(textBuffer)
        if (parsed != null && parsed.isFinite()) {
            applyValue(parsed)
        } else {
            textBuffer = formatValue(value)
        }
    }

    private fun applyValue(raw: Double) {
        val next = clampAndStep(raw)
        if (next != value) {
            value = next
            textBuffer = formatValue(next)
            onChange(next)
        } else {
            textBuffer = formatValue(value)
        }
    }

    private fun clampAndStep(raw: Double): Double =
        snapValue(raw, min, max, step)

    private fun formatDisplayValue(v: Double): String {
        val absV = kotlin.math.abs(v)
        return when {
            absV >= 1_000_000_000_000.0 -> compactSuffix(v / 1_000_000_000_000.0, "T")
            absV >= 1_000_000_000.0 -> compactSuffix(v / 1_000_000_000.0, "B")
            absV >= 1_000_000.0 -> compactSuffix(v / 1_000_000.0, "M")
            absV >= 10_000.0 -> compactSuffix(v / 1_000.0, "k")
            else -> formatValue(v)
        }
    }

    private fun compactSuffix(scaled: Double, suffix: String): String {
        val rounded = BigDecimal.valueOf(scaled).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros()
        return "${rounded.toPlainString()}$suffix"
    }

    private fun formatValue(v: Double): String {
        val rounded = BigDecimal.valueOf(v).setScale(decimals.coerceAtLeast(0), RoundingMode.HALF_UP).stripTrailingZeros()
        return rounded.toPlainString()
    }
}
