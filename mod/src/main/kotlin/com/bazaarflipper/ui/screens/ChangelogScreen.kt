package com.bazaarflipper.ui.screens

import com.bazaarflipper.config.ChangelogCatalog
import com.bazaarflipper.config.ChangelogRelease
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
 * Scrollable in-client "What's New" modal screen presenting bundled release notes with version
 * selector pills, accessible from Settings -> About and `/bzflip changelog`.
 */
class ChangelogScreen(
    parent: Screen?,
    private val currentVersion: String,
    private val releases: List<ChangelogRelease> = ChangelogCatalog.loadBundled(),
    private val paletteProvider: () -> ThemePalette,
    private val cornerStyle: CornerStyle,
    private val reducedMotion: Boolean,
    private val onMarkSeen: () -> Unit = {},
) : McScreenAdapter(parent, Component.translatable("bazaar_flipper.changelog.title")) {

    private data class VersionPill(
        val index: Int,
        val label: String,
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
    ) {
        fun contains(mx: Double, my: Double): Boolean = mx >= x && mx < x + w && my >= y && my < y + h
    }

    private var selectedIndex: Int = ChangelogCatalog.initialReleaseIndex(releases, currentVersion)
    private var markedSeen: Boolean = false
    private var scrollOffset: Double = 0.0
    private var maxScroll: Double = 0.0
    private var lastFrameNanos: Long = System.nanoTime()

    private var cardX: Int = 0
    private var cardY: Int = 0
    private var cardW: Int = 440
    private var cardH: Int = 310
    private var pillsY: Int = 0
    private var bodyTop: Int = 0
    private var bodyBottom: Int = 0

    private val versionPills = ArrayList<VersionPill>()
    private lateinit var closeButton: ActionButtonWidget

    override fun init() {
        super.init()
        if (!markedSeen) {
            markedSeen = true
            onMarkSeen()
        }

        cardW = (width - 28).coerceIn(280, 480)
        cardH = (height - 24).coerceIn(200, 356)
        cardX = (width - cardW) / 2
        cardY = (height - cardH) / 2

        pillsY = cardY + 38
        bodyTop = pillsY + 22
        bodyBottom = cardY + cardH - 36

        rebuildVersionPills()

        val closeW = 110
        closeButton = ActionButtonWidget(
            x = cardX + (cardW - closeW) / 2,
            y = cardY + cardH - 28,
            width = closeW,
            height = 20,
            label = Component.translatable("bazaar_flipper.changelog.close").string,
            variant = ButtonVariant.PRIMARY,
        ) {
            onClose()
        }
    }

    private fun rebuildVersionPills() {
        versionPills.clear()
        var px = cardX + 12
        val maxRight = cardX + cardW - 12
        val pillH = 16
        releases.forEachIndexed { idx, rel ->
            val label = "v${rel.version}"
            val w = (font.width(label) + 12).coerceIn(40, 78)
            if (px + w > maxRight) return@forEachIndexed
            versionPills.add(VersionPill(idx, label, px, pillsY, w, pillH))
            px += w + 4
        }
    }

    private fun activeRelease(): ChangelogRelease =
        releases.getOrElse(selectedIndex) {
            ChangelogRelease(version = currentVersion, title = "No release notes available")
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
        val drewCardImage = ThemeImageManager.renderScreenPanelBackground(
            graphics = graphics,
            x = cardX,
            y = cardY,
            width = cardW,
            height = cardH,
            palette = p.copy(background = ColorMath.withAlpha(p.background, 248)),
            cornerStyle = cornerStyle,
        )
        McGuiCompat.drawRoundedOutline(graphics, cardX, cardY, cardW, cardH, p.accent, cornerStyle)
        graphics.fill(cardX + 2, cardY + 1, cardX + cardW - 2, cardY + 3, p.accent)

        val rel = activeRelease()
        val baseTitle = Component.translatable("bazaar_flipper.changelog.title").string
        val headerTitle = if (rel.version.isNotBlank()) "$baseTitle v${rel.version}" else baseTitle
        McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, headerTitle, cardW - 28), cardX + 12, cardY + 9, p.accent)

        val subtitleParts = buildList {
            if (rel.date.isNotBlank()) add(rel.date)
            if (rel.title.isNotBlank()) add(rel.title)
        }
        val subtitle = subtitleParts.joinToString(" • ").ifBlank { "Installed version: v$currentVersion" }
        McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, subtitle, cardW - 28), cardX + 12, cardY + 22, p.mutedText)

        // Version selector pills
        for (pill in versionPills) {
            val active = pill.index == selectedIndex
            val hovered = pill.contains(mouseX.toDouble(), mouseY.toDouble())
            val bg = when {
                active -> p.accent
                hovered -> ColorMath.lerp(p.raisedSurface, p.accent, 0.18)
                else -> p.raisedSurface
            }
            val fg = if (active) p.textOnAccent else p.primaryText
            McGuiCompat.drawRoundedRect(graphics, pill.x, pill.y, pill.w, pill.h, bg, cornerStyle, radius = 2)
            McGuiCompat.drawRoundedOutline(graphics, pill.x, pill.y, pill.w, pill.h, if (active) p.accent else p.border, cornerStyle, radius = 2)
            val pillText = McGuiCompat.ellipsize(font, pill.label, (pill.w - 6).coerceAtLeast(16))
            McGuiCompat.centeredText(graphics, font, pillText, pill.x + pill.w / 2, pill.y + (pill.h - font.lineHeight) / 2, fg, shadow = false)
        }

        // Scrollable changelog body
        val contentLeft = cardX + 14
        val contentRight = cardX + cardW - 18
        val contentWidth = (contentRight - contentLeft).coerceAtLeast(80)
        val viewportH = (bodyBottom - bodyTop).coerceAtLeast(40)
        val totalContentH = measureReleaseHeight(rel, contentWidth)
        maxScroll = (totalContentH - viewportH).coerceAtLeast(0).toDouble()
        scrollOffset = scrollOffset.coerceIn(0.0, maxScroll)

        McGuiCompat.drawRoundedRect(graphics, cardX + 10, bodyTop, cardW - 20, viewportH, ColorMath.withAlpha(p.surface, 225), cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, cardX + 10, bodyTop, cardW - 20, viewportH, ColorMath.multiplyAlpha(p.border, 0.7), cornerStyle)

        McGuiCompat.withScissor(graphics, cardX + 11, bodyTop + 1, cardX + cardW - 11, bodyBottom - 1) {
            var y = bodyTop + 8 - scrollOffset.toInt()
            for (section in rel.sections) {
                val headingCol = when {
                    section.heading.contains("Fix", ignoreCase = true) -> p.success
                    section.heading.contains("Improv", ignoreCase = true) -> p.info
                    else -> p.accent
                }
                McGuiCompat.text(graphics, font, section.heading, contentLeft + 2, y, headingCol)
                y += font.lineHeight + 3
                for (item in section.items) {
                    val bullet = "• $item"
                    y = McGuiCompat.textWithWordWrap(graphics, font, bullet, contentLeft + 6, y, (contentWidth - 8).coerceAtLeast(40), p.primaryText) + 4
                }
                y += 4
            }
        }

        // Scrollbar thumb
        if (maxScroll > 0.0) {
            val trackX = cardX + cardW - 14
            val trackY = bodyTop + 3
            val trackH = (viewportH - 6).coerceAtLeast(12)
            graphics.fill(trackX, trackY, trackX + 2, trackY + trackH, ColorMath.multiplyAlpha(p.border, 0.5))
            val thumbH = ((viewportH.toDouble() / totalContentH.coerceAtLeast(1).toDouble()) * trackH).toInt().coerceIn(14, trackH)
            val thumbY = trackY + ((scrollOffset / maxScroll) * (trackH - thumbH)).toInt()
            graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, p.accent)
        }

        closeButton.render(graphics, ctx, mouseX, mouseY)
    }

    private fun measureReleaseHeight(rel: ChangelogRelease, contentWidth: Int): Int {
        var h = 16
        val wrapW = (contentWidth - 8).coerceAtLeast(40)
        for (section in rel.sections) {
            h += font.lineHeight + 3
            for (item in section.items) {
                val lines = font.split(FormattedText.of("• $item"), wrapW).size
                h += lines * font.lineHeight + 4
            }
            h += 4
        }
        return h
    }

    override fun onMouseClicked(mouseX: Double, mouseY: Double, button: Int, doubleClick: Boolean): Boolean {
        if (button != 0) return false
        for (pill in versionPills) {
            if (pill.contains(mouseX, mouseY)) {
                if (selectedIndex != pill.index) {
                    selectedIndex = pill.index
                    scrollOffset = 0.0
                    McGuiCompat.playClickSound()
                }
                return true
            }
        }
        if (closeButton.mouseClicked(mouseX, mouseY, button)) return true
        return false
    }

    override fun onMouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (maxScroll <= 0.0) return false
        scrollOffset = (scrollOffset - scrollY * 18.0).coerceIn(0.0, maxScroll)
        return true
    }

    override fun onKeyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        val pageStep = ((bodyBottom - bodyTop) - 24).coerceAtLeast(36).toDouble()
        when (scancode) {
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                onClose()
                return true
            }
            InputConstants.KEY_UP -> {
                scrollOffset = (scrollOffset - 18.0).coerceIn(0.0, maxScroll)
                return true
            }
            InputConstants.KEY_DOWN -> {
                scrollOffset = (scrollOffset + 18.0).coerceIn(0.0, maxScroll)
                return true
            }
            InputConstants.KEY_PAGEUP -> {
                scrollOffset = (scrollOffset - pageStep).coerceIn(0.0, maxScroll)
                return true
            }
            InputConstants.KEY_PAGEDOWN -> {
                scrollOffset = (scrollOffset + pageStep).coerceIn(0.0, maxScroll)
                return true
            }
            InputConstants.KEY_HOME -> {
                scrollOffset = 0.0
                return true
            }
            InputConstants.KEY_END -> {
                scrollOffset = maxScroll
                return true
            }
            InputConstants.KEY_LEFT -> {
                if (versionPills.isNotEmpty() && selectedIndex > 0) {
                    selectedIndex--
                    scrollOffset = 0.0
                    McGuiCompat.playClickSound()
                    return true
                }
            }
            InputConstants.KEY_RIGHT -> {
                val maxIdx = (versionPills.lastOrNull()?.index ?: 0)
                if (selectedIndex < maxIdx) {
                    selectedIndex++
                    scrollOffset = 0.0
                    McGuiCompat.playClickSound()
                    return true
                }
            }
        }
        return false
    }
}
