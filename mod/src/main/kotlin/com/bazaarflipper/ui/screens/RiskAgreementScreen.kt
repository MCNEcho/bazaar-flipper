package com.bazaarflipper.ui.screens

import com.bazaarflipper.config.RiskAgreement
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
import net.minecraft.network.chat.FormattedText

/**
 * First-run (and About-viewable) modal screen presenting the Bazaar Flipper Disclaimer & Risk Agreement.
 * Users must explicitly check the acknowledgement checkbox before "I Agree & Continue" becomes enabled.
 */
class RiskAgreementScreen(
    parent: Screen?,
    private val alreadyAccepted: Boolean,
    private val statusText: String,
    private val pendingActionLabel: String?,
    private val paletteProvider: () -> ThemePalette,
    private val cornerStyle: CornerStyle,
    private val reducedMotion: Boolean,
    private val onAccept: () -> Unit,
    private val onDecline: () -> Unit,
) : McScreenAdapter(parent, Component.literal(RiskAgreement.TITLE)) {

    private var checkboxChecked: Boolean = alreadyAccepted
    private var resolved: Boolean = false
    private var scrollOffset: Double = 0.0
    private var maxScroll: Double = 0.0
    private var lastFrameNanos: Long = System.nanoTime()

    private var cardX: Int = 0
    private var cardY: Int = 0
    private var cardW: Int = 440
    private var cardH: Int = 310
    private var bodyTop: Int = 0
    private var bodyBottom: Int = 0
    private var checkboxX: Int = 0
    private var checkboxY: Int = 0
    private var checkboxW: Int = 0
    private var checkboxH: Int = 22

    private lateinit var declineOrCloseButton: ActionButtonWidget
    private var agreeButton: ActionButtonWidget? = null

    override fun init() {
        super.init()
        cardW = (width - 28).coerceIn(280, 470)
        cardH = (height - 24).coerceIn(210, 356)
        cardX = (width - cardW) / 2
        cardY = (height - cardH) / 2

        val headerH = 44
        val footerH = if (alreadyAccepted) 38 else 66
        bodyTop = cardY + headerH
        bodyBottom = cardY + cardH - footerH

        checkboxX = cardX + 14
        checkboxW = cardW - 28
        checkboxH = 22
        checkboxY = bodyBottom + 6

        val btnY = cardY + cardH - 30
        if (alreadyAccepted) {
            val closeW = 110
            declineOrCloseButton = ActionButtonWidget(
                x = cardX + (cardW - closeW) / 2,
                y = btnY,
                width = closeW,
                height = 20,
                label = RiskAgreement.CLOSE_BUTTON_LABEL,
                variant = ButtonVariant.PRIMARY,
            ) {
                resolved = true
                super.onClose()
            }
            agreeButton = null
        } else {
            val btnGap = 10
            val declineW = 112
            val agreeW = (cardW - 28 - declineW - btnGap).coerceAtLeast(130)
            declineOrCloseButton = ActionButtonWidget(
                x = cardX + 14,
                y = btnY,
                width = declineW,
                height = 20,
                label = RiskAgreement.DECLINE_BUTTON_LABEL,
                variant = ButtonVariant.DANGER,
            ) {
                handleDecline()
            }
            agreeButton = ActionButtonWidget(
                x = cardX + cardW - 14 - agreeW,
                y = btnY,
                width = agreeW,
                height = 20,
                label = RiskAgreement.AGREE_BUTTON_LABEL,
                variant = ButtonVariant.PRIMARY,
                enabled = checkboxChecked,
                disabledReason = RiskAgreement.CHECKBOX_REQUIRED_TOOLTIP,
            ) {
                if (checkboxChecked) {
                    handleAccept()
                }
            }
        }
    }

    private fun handleAccept() {
        if (resolved) return
        resolved = true
        super.onClose()
        onAccept()
    }

    private fun handleDecline() {
        if (resolved) return
        resolved = true
        super.onClose()
        onDecline()
    }

    override fun onClose() {
        if (!resolved) {
            resolved = true
            super.onClose()
            if (!alreadyAccepted) {
                onDecline()
            }
        } else {
            super.onClose()
        }
    }

    override fun removed() {
        if (!resolved) {
            resolved = true
            if (!alreadyAccepted) {
                onDecline()
            }
        }
        super.removed()
    }

    private fun toggleCheckbox() {
        if (alreadyAccepted) return
        checkboxChecked = !checkboxChecked
        agreeButton?.enabled = checkboxChecked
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

        // Main dialog card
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

        // Accent bar across top of card
        graphics.fill(cardX + 2, cardY + 1, cardX + cardW - 2, cardY + 3, p.warning)

        // Header
        McGuiCompat.text(graphics, font, RiskAgreement.TITLE, cardX + 14, cardY + 10, p.warning)
        val subLine = if (alreadyAccepted) {
            statusText
        } else if (!pendingActionLabel.isNullOrBlank()) {
            "Required before starting: $pendingActionLabel"
        } else {
            RiskAgreement.SUBTITLE
        }
        val subColor = if (alreadyAccepted) p.success else p.mutedText
        McGuiCompat.text(
            graphics,
            font,
            McGuiCompat.ellipsize(font, subLine, cardW - 28),
            cardX + 14,
            cardY + 24,
            subColor,
        )
        graphics.fill(cardX + 10, bodyTop - 4, cardX + cardW - 10, bodyTop - 3, p.border)

        // Scrollable risk sections body
        val contentLeft = cardX + 14
        val contentRight = cardX + cardW - 18
        val contentWidth = (contentRight - contentLeft).coerceAtLeast(80)
        val totalContentH = measureSectionsHeight(contentWidth)
        val viewportH = (bodyBottom - bodyTop).coerceAtLeast(40)
        maxScroll = (totalContentH - viewportH).coerceAtLeast(0).toDouble()
        scrollOffset = scrollOffset.coerceIn(0.0, maxScroll)

        McGuiCompat.drawRoundedRect(
            graphics,
            cardX + 10,
            bodyTop,
            cardW - 20,
            viewportH,
            ColorMath.withAlpha(p.surface, 220),
            cornerStyle,
        )
        McGuiCompat.drawRoundedOutline(
            graphics,
            cardX + 10,
            bodyTop,
            cardW - 20,
            viewportH,
            ColorMath.multiplyAlpha(p.border, 0.7),
            cornerStyle,
        )

        McGuiCompat.withScissor(graphics, cardX + 11, bodyTop + 1, cardX + cardW - 11, bodyBottom - 1) {
            var y = bodyTop + 8 - scrollOffset.toInt()
            for (section in RiskAgreement.SECTIONS) {
                McGuiCompat.text(graphics, font, section.heading, contentLeft + 2, y, p.accent)
                y += font.lineHeight + 2
                y = McGuiCompat.textWithWordWrap(graphics, font, section.body, contentLeft + 2, y, contentWidth - 4, p.primaryText) + 8
            }
        }

        // Scrollbar when content overflows
        if (maxScroll > 0.0) {
            val trackX = cardX + cardW - 14
            val trackY = bodyTop + 3
            val trackH = (viewportH - 6).coerceAtLeast(12)
            graphics.fill(trackX, trackY, trackX + 2, trackY + trackH, ColorMath.multiplyAlpha(p.border, 0.5))
            val thumbH = ((viewportH.toDouble() / totalContentH.coerceAtLeast(1).toDouble()) * trackH).toInt().coerceIn(14, trackH)
            val thumbY = trackY + ((scrollOffset / maxScroll) * (trackH - thumbH)).toInt()
            graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, p.accent)
        }

        // Checkbox row (only when acceptance is required)
        if (!alreadyAccepted) {
            val boxHovered = mouseX >= checkboxX && mouseX < checkboxX + checkboxW &&
                mouseY >= checkboxY && mouseY < checkboxY + checkboxH
            val rowBg = if (boxHovered) {
                ColorMath.lerp(p.surface, p.accent, 0.14)
            } else {
                ColorMath.withAlpha(p.surface, 200)
            }
            val rowBorder = if (checkboxChecked) p.success else if (boxHovered) p.accent else p.border
            McGuiCompat.drawRoundedRect(graphics, checkboxX, checkboxY, checkboxW, checkboxH, rowBg, cornerStyle)
            McGuiCompat.drawRoundedOutline(graphics, checkboxX, checkboxY, checkboxW, checkboxH, rowBorder, cornerStyle)

            val boxSize = 12
            val bx = checkboxX + 6
            val by = checkboxY + (checkboxH - boxSize) / 2
            val innerBg = if (checkboxChecked) p.success else p.raisedSurface
            McGuiCompat.drawRoundedRect(graphics, bx, by, boxSize, boxSize, innerBg, cornerStyle, radius = 1)
            McGuiCompat.drawRoundedOutline(graphics, bx, by, boxSize, boxSize, if (checkboxChecked) p.success else p.border, cornerStyle, radius = 1)
            if (checkboxChecked) {
                McGuiCompat.centeredText(graphics, font, "✓", bx + boxSize / 2, by + 2, p.textOnAccent, shadow = false)
            }

            val labelX = bx + boxSize + 7
            val labelMaxW = (checkboxX + checkboxW - labelX - 6).coerceAtLeast(40)
            val labelText = McGuiCompat.ellipsize(font, RiskAgreement.CHECKBOX_LABEL, labelMaxW)
            McGuiCompat.text(
                graphics,
                font,
                labelText,
                labelX,
                checkboxY + (checkboxH - font.lineHeight) / 2,
                if (checkboxChecked) p.primaryText else p.mutedText,
            )
        }

        // Buttons
        declineOrCloseButton.render(graphics, ctx, mouseX, mouseY)
        agreeButton?.let { btn ->
            btn.enabled = checkboxChecked
            btn.render(graphics, ctx, mouseX, mouseY)
            if (!btn.enabled && btn.contains(mouseX.toDouble(), mouseY.toDouble())) {
                McGuiCompat.setTooltipForNextFrame(graphics, font, RiskAgreement.CHECKBOX_REQUIRED_TOOLTIP, mouseX, mouseY)
            }
        }
    }

    private fun measureSectionsHeight(contentWidth: Int): Int {
        var h = 16
        for (section in RiskAgreement.SECTIONS) {
            val lines = font.split(FormattedText.of(section.body), (contentWidth - 4).coerceAtLeast(40)).size
            h += (font.lineHeight + 2) + (lines * font.lineHeight) + 8
        }
        return h
    }

    override fun onMouseClicked(mouseX: Double, mouseY: Double, button: Int, doubleClick: Boolean): Boolean {
        if (button != 0) return false
        if (!alreadyAccepted &&
            mouseX >= checkboxX && mouseX < checkboxX + checkboxW &&
            mouseY >= checkboxY && mouseY < checkboxY + checkboxH
        ) {
            toggleCheckbox()
            return true
        }
        if (declineOrCloseButton.mouseClicked(mouseX, mouseY, button)) return true
        if (agreeButton?.mouseClicked(mouseX, mouseY, button) == true) return true
        return false
    }

    override fun onMouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (maxScroll <= 0.0) return false
        scrollOffset = (scrollOffset - scrollY * 18.0).coerceIn(0.0, maxScroll)
        return true
    }

    override fun onKeyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (!alreadyAccepted && scancode == InputConstants.KEY_SPACE) {
            toggleCheckbox()
            return true
        }
        if (!alreadyAccepted && checkboxChecked && (scancode == InputConstants.KEY_RETURN || scancode == InputConstants.KEY_NUMPADENTER)) {
            handleAccept()
            return true
        }
        return false
    }
}
