package com.bazaarflipper.ui.widgets

import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.theme.ColorMath
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.roundToInt

class ColorPickerWidget(
    x: Int,
    y: Int,
    width: Int = 204,
    height: Int = 148,
    initialColor: Int,
    val originalColor: Int = initialColor,
    val recentColors: MutableList<Int> = mutableListOf(),
    narrationLabel: String = "Color Picker",
    private val onChange: (Int) -> Unit,
) : UiWidget(
    x = x,
    y = y,
    width = width,
    height = height,
    narrationLabel = narrationLabel,
) {
    private enum class DragTarget { NONE, SV, HUE, ALPHA }

    private var hue: Float
    private var sat: Float
    private var value: Float
    private var alphaVal: Int = ColorMath.alpha(initialColor)
    private var currentColor: Int = initialColor
    private var hexBuffer: String = ColorMath.toHexArgb(initialColor)
    private var editingHex = false
    private var dragTarget = DragTarget.NONE

    init {
        val hsv = ColorMath.rgbToHsv(initialColor)
        hue = hsv[0]
        sat = hsv[1]
        value = hsv[2]
    }

    fun selectedColor(): Int = currentColor

    private val svX get() = x + 6
    private val svY get() = y + 6
    private val svSize get() = 84
    private val hueX get() = svX + svSize + 8
    private val barW get() = 14
    private val alphaX get() = hueX + barW + 6
    private val previewX get() = alphaX + barW + 8
    private val previewW get() = (x + width - 6 - previewX).coerceAtLeast(30)
    private val hexY get() = svY + svSize + 8
    private val recentY get() = hexY + 22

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

        // 1. 2D Saturation / Value square (4px cells keep draw calls low and sharp).
        val step = 4
        var sy = 0
        while (sy < svSize) {
            val v = 1f - (sy.toFloat() / svSize)
            var sx = 0
            while (sx < svSize) {
                val s = sx.toFloat() / svSize
                val cellColor = ColorMath.hsvToArgb(hue, s, v, 255)
                graphics.fill(svX + sx, svY + sy, svX + minOf(sx + step, svSize), svY + minOf(sy + step, svSize), cellColor)
                sx += step
            }
            sy += step
        }
        McGuiCompat.drawRoundedOutline(graphics, svX, svY, svSize, svSize, p.border, ctx.cornerStyle, radius = 0)
        val dotX = (svX + sat * (svSize - 1)).roundToInt()
        val dotY = (svY + (1f - value) * (svSize - 1)).roundToInt()
        graphics.outline(dotX - 3, dotY - 3, 6, 6, p.primaryText)

        // 2. Hue bar
        var hy = 0
        while (hy < svSize) {
            val h = (hy.toFloat() / svSize) * 360f
            graphics.fill(hueX, svY + hy, hueX + barW, svY + minOf(hy + 2, svSize), ColorMath.hsvToArgb(h, 1f, 1f, 255))
            hy += 2
        }
        graphics.outline(hueX, svY, barW, svSize, p.border)
        val hueMarkerY = (svY + (hue / 360f) * (svSize - 2)).roundToInt()
        graphics.fill(hueX - 1, hueMarkerY, hueX + barW + 1, hueMarkerY + 2, p.primaryText)

        // 3. Alpha bar with theme-colored checkerboard
        val cell = 4
        var ay = 0
        while (ay < svSize) {
            var ax = 0
            while (ax < barW) {
                val checker = if (((ax / cell) + (ay / cell)) % 2 == 0) p.surface else p.raisedSurface
                graphics.fill(alphaX + ax, svY + ay, alphaX + minOf(ax + cell, barW), svY + minOf(ay + cell, svSize), checker)
                ax += cell
            }
            val a = ((1f - ay.toFloat() / svSize) * 255f).roundToInt().coerceIn(0, 255)
            graphics.fill(alphaX, svY + ay, alphaX + barW, svY + minOf(ay + 2, svSize), ColorMath.withAlpha(currentColor, a))
            ay += 2
        }
        graphics.outline(alphaX, svY, barW, svSize, p.border)
        val alphaMarkerY = (svY + (1f - alphaVal / 255f) * (svSize - 2)).roundToInt()
        graphics.fill(alphaX - 1, alphaMarkerY, alphaX + barW + 1, alphaMarkerY + 2, p.primaryText)

        // 4. Old vs New split preview
        val halfH = svSize / 2
        graphics.fill(previewX, svY, previewX + previewW, svY + halfH, originalColor)
        graphics.fill(previewX, svY + halfH, previewX + previewW, svY + svSize, currentColor)
        graphics.outline(previewX, svY, previewW, svSize, p.border)
        McGuiCompat.text(graphics, ctx.font, "Old", previewX + 3, svY + 3, p.primaryText, shadow = true)
        McGuiCompat.text(graphics, ctx.font, "New", previewX + 3, svY + halfH + 3, p.primaryText, shadow = true)

        // 5. Hex input + Copy/Paste buttons
        val hexW = width - 92
        McGuiCompat.drawRoundedRect(graphics, svX, hexY, hexW, 18, p.raisedSurface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, svX, hexY, hexW, 18, if (editingHex) p.focusOutline else p.border, ctx.cornerStyle)
        McGuiCompat.text(
            graphics,
            ctx.font,
            if (editingHex) "$hexBuffer|" else hexBuffer,
            svX + 5,
            hexY + (18 - ctx.font.lineHeight) / 2,
            p.primaryText,
        )

        val copyX = svX + hexW + 4
        val pasteX = copyX + 38
        McGuiCompat.drawRoundedRect(graphics, copyX, hexY, 34, 18, p.raisedSurface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, copyX, hexY, 34, 18, p.border, ctx.cornerStyle)
        McGuiCompat.centeredText(graphics, ctx.font, "Copy", copyX + 17, hexY + 5, p.primaryText)

        McGuiCompat.drawRoundedRect(graphics, pasteX, hexY, 38, 18, p.raisedSurface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, pasteX, hexY, 38, 18, p.border, ctx.cornerStyle)
        McGuiCompat.centeredText(graphics, ctx.font, "Paste", pasteX + 19, hexY + 5, p.primaryText)

        // 6. Recent colors row
        val maxSwatches = ((width - 12) / 16).coerceAtLeast(1)
        recentColors.take(maxSwatches).forEachIndexed { idx, col ->
            val rx = svX + idx * 16
            graphics.fill(rx, recentY, rx + 13, recentY + 13, col)
            graphics.outline(rx, recentY, 13, 13, p.border)
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!enabled || button != 0 || !contains(mouseX, mouseY)) {
            if (editingHex) commitHex()
            return false
        }
        focused = true

        if (mouseX >= svX && mouseX < svX + svSize && mouseY >= svY && mouseY < svY + svSize) {
            dragTarget = DragTarget.SV
            updateFromDrag(mouseX, mouseY)
            return true
        }
        if (mouseX >= hueX && mouseX < hueX + barW && mouseY >= svY && mouseY < svY + svSize) {
            dragTarget = DragTarget.HUE
            updateFromDrag(mouseX, mouseY)
            return true
        }
        if (mouseX >= alphaX && mouseX < alphaX + barW && mouseY >= svY && mouseY < svY + svSize) {
            dragTarget = DragTarget.ALPHA
            updateFromDrag(mouseX, mouseY)
            return true
        }

        val hexW = width - 92
        val copyX = svX + hexW + 4
        val pasteX = copyX + 38
        if (mouseY >= hexY && mouseY < hexY + 18) {
            when {
                mouseX >= svX && mouseX < svX + hexW -> {
                    editingHex = true
                    hexBuffer = ColorMath.toHexArgb(currentColor)
                    return true
                }
                mouseX >= copyX && mouseX < copyX + 34 -> {
                    McGuiCompat.setClipboard(ColorMath.toHexArgb(currentColor))
                    McGuiCompat.playClickSound()
                    return true
                }
                mouseX >= pasteX && mouseX < pasteX + 38 -> {
                    ColorMath.parseHexArgb(McGuiCompat.getClipboard())?.let { applyArgb(it) }
                    McGuiCompat.playClickSound()
                    return true
                }
            }
        }

        if (mouseY >= recentY && mouseY < recentY + 13) {
            val idx = ((mouseX - svX) / 16).toInt()
            if (idx in recentColors.indices) {
                applyArgb(recentColors[idx])
                McGuiCompat.playClickSound()
                return true
            }
        }
        return false
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, deltaX: Double, deltaY: Double): Boolean {
        if (!enabled || dragTarget == DragTarget.NONE) return false
        updateFromDrag(mouseX, mouseY)
        return true
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val was = dragTarget != DragTarget.NONE
        if (was) {
            recordRecent(currentColor)
        }
        dragTarget = DragTarget.NONE
        return was
    }

    override fun keyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!editingHex) return false
        return when {
            keycode == InputConstants.KEYCODE_BACKSPACE || scancode == InputConstants.KEY_BACKSPACE -> {
                if (hexBuffer.isNotEmpty()) hexBuffer = hexBuffer.dropLast(1)
                true
            }
            scancode == InputConstants.KEY_RETURN -> {
                commitHex()
                true
            }
            scancode == InputConstants.KEY_ESCAPE -> {
                editingHex = false
                hexBuffer = ColorMath.toHexArgb(currentColor)
                true
            }
            else -> false
        }
    }

    override fun charTyped(codepoint: Int): Boolean {
        if (!editingHex) return false
        val ch = codepoint.toChar()
        if (ch == '#' || ch.isDigit() || ch.lowercaseChar() in 'a'..'f') {
            if (hexBuffer.length < 9) hexBuffer += ch.uppercaseChar()
            return true
        }
        return false
    }

    private fun updateFromDrag(mouseX: Double, mouseY: Double) {
        when (dragTarget) {
            DragTarget.SV -> {
                sat = ((mouseX - svX) / svSize.toDouble()).toFloat().coerceIn(0f, 1f)
                value = (1.0 - (mouseY - svY) / svSize.toDouble()).toFloat().coerceIn(0f, 1f)
                syncFromHsv()
            }
            DragTarget.HUE -> {
                hue = (((mouseY - svY) / svSize.toDouble()) * 360.0).toFloat().coerceIn(0f, 359.99f)
                syncFromHsv()
            }
            DragTarget.ALPHA -> {
                alphaVal = ((1.0 - (mouseY - svY) / svSize.toDouble()) * 255.0).roundToInt().coerceIn(0, 255)
                syncFromHsv()
            }
            DragTarget.NONE -> Unit
        }
    }

    private fun syncFromHsv() {
        currentColor = ColorMath.hsvToArgb(hue, sat, value, alphaVal)
        hexBuffer = ColorMath.toHexArgb(currentColor)
        onChange(currentColor)
    }

    private fun applyArgb(argb: Int) {
        val hsv = ColorMath.rgbToHsv(argb)
        hue = hsv[0]
        sat = hsv[1]
        value = hsv[2]
        alphaVal = ColorMath.alpha(argb)
        currentColor = argb
        hexBuffer = ColorMath.toHexArgb(argb)
        recordRecent(argb)
        onChange(argb)
    }

    private fun commitHex() {
        editingHex = false
        val parsed = ColorMath.parseHexArgb(hexBuffer)
        if (parsed != null) {
            applyArgb(parsed)
        } else {
            hexBuffer = ColorMath.toHexArgb(currentColor)
        }
    }

    private fun recordRecent(color: Int) {
        recentColors.remove(color)
        recentColors.add(0, color)
        while (recentColors.size > 10) {
            recentColors.removeAt(recentColors.lastIndex)
        }
    }
}
