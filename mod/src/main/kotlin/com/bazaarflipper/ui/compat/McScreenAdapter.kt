package com.bazaarflipper.ui.compat

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

abstract class McScreenAdapter(
    protected val parent: Screen?,
    title: Component,
) : Screen(title) {
    companion object {
        /**
         * MC 26.3 reports SDL mouse button IDs (1=left, 2=middle, 3=right).
         * Normalize to widget convention (0=left, 1=right, 2=middle).
         */
        fun normalizeMouseButton(rawButton: Int): Int = when (rawButton) {
            InputConstants.MOUSE_BUTTON_LEFT -> 0
            InputConstants.MOUSE_BUTTON_RIGHT -> 1
            InputConstants.MOUSE_BUTTON_MIDDLE -> 2
            else -> rawButton
        }
    }
    protected open val useBlurredBackground: Boolean = true
    private var closingToParent: Boolean = false

    override fun isPauseScreen(): Boolean = false

    override fun shouldCloseOnEsc(): Boolean = true

    override fun extractBackground(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        delta: Float,
    ) {
        if (useBlurredBackground) {
            extractBlurredBackground(graphics)
        } else {
            super.extractBackground(graphics, mouseX, mouseY, delta)
        }
    }

    override fun extractRenderState(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        delta: Float,
    ) {
        super.extractRenderState(graphics, mouseX, mouseY, delta)
        renderContent(graphics, mouseX, mouseY, delta)
    }

    protected abstract fun renderContent(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        delta: Float,
    )

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean =
        onMouseClicked(event.x(), event.y(), normalizeMouseButton(event.button()), doubleClick) || super.mouseClicked(event, doubleClick)

    override fun mouseReleased(event: MouseButtonEvent): Boolean =
        onMouseReleased(event.x(), event.y(), normalizeMouseButton(event.button())) || super.mouseReleased(event)

    override fun mouseDragged(event: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean =
        onMouseDragged(event.x(), event.y(), normalizeMouseButton(event.button()), deltaX, deltaY) || super.mouseDragged(event, deltaX, deltaY)

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        onMouseScrolled(mouseX, mouseY, scrollX, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun keyPressed(event: KeyEvent): Boolean =
        onKeyPressed(event.key(), event.keycode(), event.modifiers()) || super.keyPressed(event)

    override fun charTyped(event: CharacterEvent): Boolean =
        onCharTyped(event.codepoint()) || super.charTyped(event)

    protected open fun onMouseClicked(mouseX: Double, mouseY: Double, button: Int, doubleClick: Boolean): Boolean = false
    protected open fun onMouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean = false
    protected open fun onMouseDragged(mouseX: Double, mouseY: Double, button: Int, deltaX: Double, deltaY: Double): Boolean = false
    protected open fun onMouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean = false
    protected open fun onKeyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean = false
    protected open fun onCharTyped(codepoint: Int): Boolean = false

    /** Invoked on a parent [McScreenAdapter] if a child screen is forcibly closed without returning to it. */
    internal open fun onChildScreenForceClosed() {}

    override fun init() {
        super.init()
        closingToParent = false
        McGuiCompat.startTextInput(this)
    }

    override fun removed() {
        McGuiCompat.stopTextInput(this)
        if (!closingToParent) {
            (parent as? McScreenAdapter)?.onChildScreenForceClosed()
        }
        super.removed()
    }

    override fun onClose() {
        closingToParent = true
        McGuiCompat.stopTextInput(this)
        minecraft.gui.setScreen(parent)
    }
}
