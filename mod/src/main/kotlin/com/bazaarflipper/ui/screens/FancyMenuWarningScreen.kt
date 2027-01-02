package com.bazaarflipper.ui.screens

import com.bazaarflipper.config.FancyMenuWarning
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.compat.McScreenAdapter
import com.bazaarflipper.ui.theme.ColorMath
import com.bazaarflipper.ui.theme.ThemeImageManager
import com.bazaarflipper.ui.theme.ThemePalette
import com.bazaarflipper.ui.widgets.ActionButtonWidget
import com.bazaarflipper.ui.widgets.ButtonVariant
import com.bazaarflipper.ui.widgets.WidgetRenderContext
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * Pre-start compatibility alert warning users that fancy Bazaar menu overhauls from other mods
 * (most commonly Skyblocker: `/skyblocker` -> Config -> search `bz` -> disable Fancy Menu) are
 * incompatible with Bazaar Flipper.
 */
class FancyMenuWarningScreen(
    parent: Screen?,
    private val pendingActionLabel: String?,
    private val skyblockerDetected: Boolean,
    private val paletteProvider: () -> ThemePalette,
    private val cornerStyle: CornerStyle,
    private val reducedMotion: Boolean,
    private val onContinue: (dontShowAgain: Boolean) -> Unit,
    private val onCancel: () -> Unit,
) : McScreenAdapter(parent, Component.literal(FancyMenuWarning.TITLE)) {

    private var dontShowAgain: Boolean = false
    private var resolved: Boolean = false
    private val openedAtMs: Long = System.currentTimeMillis()
    private var lastFrameNanos: Long = System.nanoTime()

    private var cardX: Int = 0
    private var cardY: Int = 0
    private var cardW: Int = 430
    private var cardH: Int = 248
    private var checkboxX: Int = 0
    private var checkboxY: Int = 0
    private var checkboxW: Int = 0
    private var checkboxH: Int = 22

    private lateinit var cancelButton: ActionButtonWidget
    private lateinit var continueButton: ActionButtonWidget

    override fun init() {
        super.init()
        cardW = (width - 28).coerceIn(280, 450)
        cardH = (height - 24).coerceIn(200, if (skyblockerDetected) 262 else 238)
        cardX = (width - cardW) / 2
        cardY = (height - cardH) / 2

        checkboxX = cardX + 14
        checkboxW = cardW - 28
        checkboxH = 22
        checkboxY = cardY + cardH - 58

        val btnY = cardY + cardH - 30
        val btnGap = 10
        val cancelW = 106
        val continueW = (cardW - 28 - cancelW - btnGap).coerceAtLeast(130)
        cancelButton = ActionButtonWidget(
            x = cardX + 14,
            y = btnY,
            width = cancelW,
            height = 20,
            label = FancyMenuWarning.CANCEL_BUTTON_LABEL,
            variant = ButtonVariant.SECONDARY,
        ) {
            handleCancel()
        }
        continueButton = ActionButtonWidget(
            x = cardX + cardW - 14 - continueW,
            y = btnY,
            width = continueW,
            height = 20,
            label = FancyMenuWarning.CONTINUE_BUTTON_LABEL,
            variant = ButtonVariant.PRIMARY,
        ) {
            handleContinue()
        }
    }

    private fun handleContinue() {
        if (resolved) return
        resolved = true
        super.onClose()
        onContinue(dontShowAgain)
    }

    private fun handleCancel() {
        if (resolved) return
        resolved = true
        super.onClose()
        onCancel()
    }

    override fun onClose() {
        if (!resolved) {
            resolved = true
            super.onClose()
            onCancel()
        } else {
            super.onClose()
        }
    }

    override fun removed() {
        if (!resolved) {
            resolved = true
            onCancel()
        }
        super.removed()
    }

    private fun toggleDontShowAgain() {
        dontShowAgain = !dontShowAgain
        McGuiCompat.playClickSound()
    }

    override fun renderContent(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        delta: Float,
    ) {
        val nowNanos = System.nanoTime()
        val dt = ((nowNanos - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
        lastFrameNanos = nowNanos

        val p = paletteProvider()
        val ctx = WidgetRenderContext(
            palette = p,
            cornerStyle = cornerStyle,
            reducedMotion = reducedMotion,
            deltaSeconds = dt,
            font = font,
        )

        // Dim backdrop
        graphics.fill(0, 0, width, height, ColorMath.withAlpha(0x000000, 175))

        // Main card
        ThemeImageManager.renderScreenPanelBackground(
            graphics = graphics,
            x = cardX,
            y = cardY,
            width = cardW,
            height = cardH,
            palette = p.copy(background = ColorMath.withAlpha(p.background, 248)),
            cornerStyle = cornerStyle,
        )
        McGuiCompat.drawRoundedOutline(graphics, cardX, cardY, cardW, cardH, p.warning, cornerStyle)
        graphics.fill(cardX + 2, cardY + 1, cardX + cardW - 2, cardY + 3, p.warning)

        // Header
        McGuiCompat.text(graphics, font, FancyMenuWarning.TITLE, cardX + 14, cardY + 10, p.warning)
        val subLine = if (!pendingActionLabel.isNullOrBlank()) {
            "Before starting $pendingActionLabel: ${FancyMenuWarning.SUBTITLE}"
        } else {
            FancyMenuWarning.SUBTITLE
        }
        McGuiCompat.text(
            graphics,
            font,
            McGuiCompat.ellipsize(font, subLine, cardW - 28),
            cardX + 14,
            cardY + 24,
            p.mutedText,
        )
        val bodyTop = cardY + 42
        val bodyBottom = checkboxY - 8
        graphics.fill(cardX + 10, bodyTop - 4, cardX + cardW - 10, bodyTop - 3, p.border)

        // Body box
        McGuiCompat.drawRoundedRect(
            graphics,
            cardX + 10,
            bodyTop,
            cardW - 20,
            (bodyBottom - bodyTop).coerceAtLeast(40),
            ColorMath.withAlpha(p.surface, 220),
            cornerStyle,
        )
        McGuiCompat.drawRoundedOutline(
            graphics,
            cardX + 10,
            bodyTop,
            cardW - 20,
            (bodyBottom - bodyTop).coerceAtLeast(40),
            ColorMath.multiplyAlpha(p.border, 0.7),
            cornerStyle,
        )

        val contentX = cardX + 18
        val contentW = (cardW - 36).coerceAtLeast(80)
        var y = bodyTop + 10
        if (skyblockerDetected) {
            val bannerH = 18
            McGuiCompat.drawRoundedRect(
                graphics,
                contentX - 2,
                y - 2,
                contentW + 4,
                bannerH,
                ColorMath.withAlpha(p.warning, 42),
                cornerStyle,
            )
            McGuiCompat.drawRoundedOutline(
                graphics,
                contentX - 2,
                y - 2,
                contentW + 4,
                bannerH,
                p.warning,
                cornerStyle,
            )
            McGuiCompat.text(
                graphics,
                font,
                McGuiCompat.ellipsize(font, FancyMenuWarning.SKYBLOCKER_DETECTED_BANNER, contentW - 4),
                contentX + 2,
                y + 2,
                p.warning,
            )
            y += bannerH + 8
        }

        y = McGuiCompat.textWithWordWrap(graphics, font, FancyMenuWarning.GENERAL_WARNING, contentX, y, contentW, p.primaryText) + 10
        McGuiCompat.text(graphics, font, FancyMenuWarning.SKYBLOCKER_HEADING, contentX, y, p.accent)
        y += font.lineHeight + 3
        McGuiCompat.textWithWordWrap(graphics, font, FancyMenuWarning.SKYBLOCKER_STEPS, contentX, y, contentW, p.primaryText)

        // Checkbox row
        val boxHovered = mouseX >= checkboxX && mouseX < checkboxX + checkboxW &&
            mouseY >= checkboxY && mouseY < checkboxY + checkboxH
        val rowBg = if (boxHovered) ColorMath.lerp(p.surface, p.accent, 0.14) else ColorMath.withAlpha(p.surface, 200)
        val rowBorder = if (dontShowAgain) p.accent else if (boxHovered) p.accent else p.border
        McGuiCompat.drawRoundedRect(graphics, checkboxX, checkboxY, checkboxW, checkboxH, rowBg, cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, checkboxX, checkboxY, checkboxW, checkboxH, rowBorder, cornerStyle)

        val boxSize = 12
        val bx = checkboxX + 6
        val by = checkboxY + (checkboxH - boxSize) / 2
        McGuiCompat.drawRoundedRect(graphics, bx, by, boxSize, boxSize, if (dontShowAgain) p.accent else p.raisedSurface, cornerStyle, radius = 1)
        McGuiCompat.drawRoundedOutline(graphics, bx, by, boxSize, boxSize, if (dontShowAgain) p.accent else p.border, cornerStyle, radius = 1)
        if (dontShowAgain) {
            McGuiCompat.centeredText(graphics, font, "✓", bx + boxSize / 2, by + 2, p.textOnAccent, shadow = false)
        }
        val labelX = bx + boxSize + 7
        val labelMaxW = (checkboxX + checkboxW - labelX - 6).coerceAtLeast(40)
        McGuiCompat.text(
            graphics,
            font,
            McGuiCompat.ellipsize(font, FancyMenuWarning.DONT_SHOW_AGAIN_LABEL, labelMaxW),
            labelX,
            checkboxY + (checkboxH - font.lineHeight) / 2,
            if (dontShowAgain) p.primaryText else p.mutedText,
        )

        cancelButton.render(graphics, ctx, mouseX, mouseY)
        continueButton.render(graphics, ctx, mouseX, mouseY)
    }

    override fun onMouseClicked(mouseX: Double, mouseY: Double, button: Int, doubleClick: Boolean): Boolean {
        if (button != 0) return false
        if (mouseX >= checkboxX && mouseX < checkboxX + checkboxW &&
            mouseY >= checkboxY && mouseY < checkboxY + checkboxH
        ) {
            toggleDontShowAgain()
            return true
        }
        if (cancelButton.mouseClicked(mouseX, mouseY, button)) return true
        if (continueButton.mouseClicked(mouseX, mouseY, button)) return true
        return false
    }

    override fun onKeyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (scancode == InputConstants.KEY_SPACE) {
            toggleDontShowAgain()
            return true
        }
        if (scancode == InputConstants.KEY_RETURN || scancode == InputConstants.KEY_NUMPADENTER) {
            if (System.currentTimeMillis() - openedAtMs >= 500L) {
                handleContinue()
            }
            return true
        }
        return false
    }
}
