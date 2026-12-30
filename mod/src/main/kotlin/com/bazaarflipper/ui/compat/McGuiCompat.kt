package com.bazaarflipper.ui.compat

import com.mojang.blaze3d.Blaze3D
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FormattedText
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.item.ItemStack
import java.net.URI
import java.nio.file.Path

enum class CornerStyle {
    ROUNDED,
    SQUARE,
}

object McGuiCompat {
    inline fun withPose(graphics: GuiGraphicsExtractor, block: () -> Unit) {
        val pose = graphics.pose()
        pose.pushMatrix()
        try {
            block()
        } finally {
            pose.popMatrix()
        }
    }

    inline fun withScissor(
        graphics: GuiGraphicsExtractor,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        block: () -> Unit,
    ) {
        val minX = minOf(x1, x2)
        val minY = minOf(y1, y2)
        val maxX = maxOf(x1, x2)
        val maxY = maxOf(y1, y2)
        graphics.enableScissor(minX, minY, maxX, maxY)
        try {
            block()
        } finally {
            graphics.disableScissor()
        }
    }

    fun drawRoundedRect(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
        style: CornerStyle = CornerStyle.ROUNDED,
        radius: Int = 2,
    ) {
        if (width <= 0 || height <= 0) return
        val x2 = x + width
        val y2 = y + height
        if (style == CornerStyle.SQUARE || radius <= 0 || width < 6 || height < 6) {
            graphics.fill(x, y, x2, y2, color)
            return
        }
        val r = minOf(radius, 2, width / 3, height / 3)
        if (r == 1) {
            graphics.fill(x + 1, y, x2 - 1, y2, color)
            graphics.fill(x, y + 1, x2, y2 - 1, color)
        } else {
            graphics.fill(x + 2, y, x2 - 2, y + 1, color)
            graphics.fill(x + 1, y + 1, x2 - 1, y + 2, color)
            graphics.fill(x, y + 2, x2, y2 - 2, color)
            graphics.fill(x + 1, y2 - 2, x2 - 1, y2 - 1, color)
            graphics.fill(x + 2, y2 - 1, x2 - 2, y2, color)
        }
    }

    fun drawRoundedOutline(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
        style: CornerStyle = CornerStyle.ROUNDED,
        radius: Int = 2,
    ) {
        if (width <= 1 || height <= 1) return
        val x2 = x + width
        val y2 = y + height
        if (style == CornerStyle.SQUARE || radius <= 0 || width < 6 || height < 6) {
            graphics.outline(x, y, width, height, color)
            return
        }
        val r = minOf(radius, 2, width / 3, height / 3)
        if (r == 1) {
            graphics.fill(x + 1, y, x2 - 1, y + 1, color)
            graphics.fill(x + 1, y2 - 1, x2 - 1, y2, color)
            graphics.fill(x, y + 1, x + 1, y2 - 1, color)
            graphics.fill(x2 - 1, y + 1, x2, y2 - 1, color)
        } else {
            graphics.fill(x + 2, y, x2 - 2, y + 1, color)
            graphics.fill(x + 1, y + 1, x + 2, y + 2, color)
            graphics.fill(x2 - 2, y + 1, x2 - 1, y + 2, color)
            graphics.fill(x, y + 2, x + 1, y2 - 2, color)
            graphics.fill(x2 - 1, y + 2, x2, y2 - 2, color)
            graphics.fill(x + 1, y2 - 2, x + 2, y2 - 1, color)
            graphics.fill(x2 - 2, y2 - 2, x2 - 1, y2 - 1, color)
            graphics.fill(x + 2, y2 - 1, x2 - 2, y2, color)
        }
    }

    fun fillGradient(
        graphics: GuiGraphicsExtractor,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        colorFrom: Int,
        colorTo: Int,
    ) {
        graphics.fillGradient(x1, y1, x2, y2, colorFrom, colorTo)
    }

    fun text(
        graphics: GuiGraphicsExtractor,
        font: Font,
        text: String,
        x: Int,
        y: Int,
        color: Int,
        shadow: Boolean = true,
    ) {
        graphics.text(font, text, x, y, color, shadow)
    }

    fun centeredText(
        graphics: GuiGraphicsExtractor,
        font: Font,
        text: String,
        centerX: Int,
        y: Int,
        color: Int,
        shadow: Boolean = true,
    ) {
        if (shadow) {
            graphics.centeredText(font, text, centerX, y, color)
        } else {
            graphics.text(font, text, centerX - font.width(text) / 2, y, color, false)
        }
    }

    fun ellipsize(font: Font, text: String, maxWidth: Int): String {
        if (maxWidth <= 0) return ""
        if (font.width(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellipsisW = font.width(ellipsis)
        if (maxWidth <= ellipsisW) return ellipsis
        return font.plainSubstrByWidth(text, maxWidth - ellipsisW) + ellipsis
    }

    fun startTextInput(owner: Any, client: Minecraft = Minecraft.getInstance()) {
        runCatching { client.textInputManager().startTextInput(owner) }
    }

    fun stopTextInput(owner: Any, client: Minecraft = Minecraft.getInstance()) {
        runCatching { client.textInputManager().stopTextInput(owner) }
    }

    fun onTextInputFocusChange(owner: Any, focused: Boolean, client: Minecraft = Minecraft.getInstance()) {
        runCatching { client.textInputManager().onTextInputFocusChange(owner, focused) }
    }

    fun textWithWordWrap(
        graphics: GuiGraphicsExtractor,
        font: Font,
        text: String,
        x: Int,
        y: Int,
        lineWidth: Int,
        color: Int,
    ): Int = graphics.textWithWordWrap(font, FormattedText.of(text), x, y, lineWidth, color)

    fun item(graphics: GuiGraphicsExtractor, stack: ItemStack, x: Int, y: Int) {
        graphics.item(stack, x, y)
    }

    fun setTooltipForNextFrame(
        graphics: GuiGraphicsExtractor,
        font: Font,
        text: String,
        mouseX: Int,
        mouseY: Int,
    ) {
        graphics.setTooltipForNextFrame(font, Component.literal(text), mouseX, mouseY)
    }

    fun setTooltipLinesForNextFrame(
        graphics: GuiGraphicsExtractor,
        font: Font,
        lines: List<String>,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (lines.isEmpty()) return
        val components = lines.map { Component.literal(it) }
        graphics.setTooltipForNextFrame(font, components, java.util.Optional.empty(), mouseX, mouseY)
    }

    fun isHudHidden(client: Minecraft = Minecraft.getInstance()): Boolean =
        client.gui.hud.isHidden()

    fun isDebugScreenShown(client: Minecraft = Minecraft.getInstance()): Boolean =
        client.debugOverlay.showDebugScreen()

    fun getClipboard(client: Minecraft = Minecraft.getInstance()): String =
        client.keyboardHandler.clipboard

    fun setClipboard(text: String, client: Minecraft = Minecraft.getInstance()) {
        client.keyboardHandler.clipboard = text
    }

    fun playClickSound(volume: Float = 0.6f, pitch: Float = 1.0f, client: Minecraft = Minecraft.getInstance()) {
        if (volume <= 0f) return
        client.soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, volume.coerceIn(0f, 1f)))
    }

    fun playAlertSound(volume: Float = 0.8f, pitch: Float = 1.15f, client: Minecraft = Minecraft.getInstance()) {
        if (volume <= 0f) return
        client.soundManager.play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, pitch, volume.coerceIn(0f, 1f)))
    }

    fun openPath(path: Path) {
        Blaze3D.openPath(path)
    }

    fun openUri(uri: URI) {
        Blaze3D.openUri(uri)
    }

    fun sayNarrator(text: String, client: Minecraft = Minecraft.getInstance()) {
        if (client.narrator.isActive && text.isNotBlank()) {
            client.narrator.saySystemNow(text)
        }
    }
}
