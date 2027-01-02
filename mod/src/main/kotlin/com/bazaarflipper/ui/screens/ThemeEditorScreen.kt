package com.bazaarflipper.ui.screens

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.compat.McScreenAdapter
import com.bazaarflipper.ui.theme.ColorMath
import com.bazaarflipper.ui.theme.ContrastChecker
import com.bazaarflipper.ui.theme.FlashbangEffect
import com.bazaarflipper.ui.theme.ThemeImageManager
import com.bazaarflipper.ui.theme.ThemeManager
import com.bazaarflipper.ui.theme.ThemePalette
import com.bazaarflipper.ui.widgets.ActionButtonWidget
import com.bazaarflipper.ui.widgets.ButtonVariant
import com.bazaarflipper.ui.widgets.ColorPickerWidget
import com.bazaarflipper.ui.widgets.UiWidget
import com.bazaarflipper.ui.widgets.ValidatedTextWidget
import com.bazaarflipper.ui.widgets.WidgetRenderContext
import com.mojang.blaze3d.platform.InputConstants
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale

class ThemeEditorScreen(
    parent: Screen?,
    private val themeManager: ThemeManager,
    initialThemeId: String,
    private val cornerStyle: CornerStyle,
    private val reducedMotion: Boolean,
    private val customThemesPath: Path,
    private val onThemeSelected: (String) -> Unit,
) : McScreenAdapter(parent, Component.translatable("bazaar_flipper.theme_editor.title")) {
    private data class ColorRole(
        val id: String,
        val label: String,
        val getter: (ThemePalette) -> Int,
        val setter: (ThemePalette, Int) -> ThemePalette,
    )

    companion object {
        private val jsonCodec = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

        private val ROLES: List<ColorRole> = listOf(
            ColorRole("background", "Background", { it.background }, { p, c -> p.copy(background = c) }),
            ColorRole("surface", "Surface", { it.surface }, { p, c -> p.copy(surface = c) }),
            ColorRole("raisedSurface", "Raised Surface", { it.raisedSurface }, { p, c -> p.copy(raisedSurface = c) }),
            ColorRole("border", "Border", { it.border }, { p, c -> p.copy(border = c) }),
            ColorRole("primaryText", "Primary Text", { it.primaryText }, { p, c -> p.copy(primaryText = c) }),
            ColorRole("mutedText", "Muted Text", { it.mutedText }, { p, c -> p.copy(mutedText = c) }),
            ColorRole("accent", "Accent", { it.accent }, { p, c -> p.copy(accent = c) }),
            ColorRole("textOnAccent", "Text On Accent", { it.textOnAccent }, { p, c -> p.copy(textOnAccent = c) }),
            ColorRole("focusOutline", "Focus Outline", { it.focusOutline }, { p, c -> p.copy(focusOutline = c) }),
            ColorRole("success", "Success", { it.success }, { p, c -> p.copy(success = c) }),
            ColorRole("warning", "Warning", { it.warning }, { p, c -> p.copy(warning = c) }),
            ColorRole("error", "Error", { it.error }, { p, c -> p.copy(error = c) }),
            ColorRole("info", "Info", { it.info }, { p, c -> p.copy(info = c) }),
            ColorRole("bazaarBuy", "Bazaar Buy", { it.bazaarBuy }, { p, c -> p.copy(bazaarBuy = c) }),
            ColorRole("bazaarSell", "Bazaar Sell", { it.bazaarSell }, { p, c -> p.copy(bazaarSell = c) }),
            ColorRole("bazaarProfit", "Bazaar Profit", { it.bazaarProfit }, { p, c -> p.copy(bazaarProfit = c) }),
            ColorRole("bazaarLoss", "Bazaar Loss", { it.bazaarLoss }, { p, c -> p.copy(bazaarLoss = c) }),
            ColorRole("staleData", "Stale Data", { it.staleData }, { p, c -> p.copy(staleData = c) }),
            ColorRole("series1", "Series 1", { it.series1 }, { p, c -> p.copy(series1 = c) }),
            ColorRole("series2", "Series 2", { it.series2 }, { p, c -> p.copy(series2 = c) }),
            ColorRole("series3", "Series 3", { it.series3 }, { p, c -> p.copy(series3 = c) }),
            ColorRole("series4", "Series 4", { it.series4 }, { p, c -> p.copy(series4 = c) }),
            ColorRole("series5", "Series 5", { it.series5 }, { p, c -> p.copy(series5 = c) }),
            ColorRole("series6", "Series 6", { it.series6 }, { p, c -> p.copy(series6 = c) }),
        )

        fun loadCustomThemes(path: Path): List<ThemePalette> {
            if (!Files.exists(path)) return emptyList()
            val raw = runCatching { Files.readString(path, StandardCharsets.UTF_8) }.getOrNull() ?: return emptyList()
            return runCatching { jsonCodec.decodeFromString<List<ThemePalette>>(raw) }.getOrDefault(emptyList())
        }

        fun saveCustomThemes(path: Path, themes: List<ThemePalette>) {
            try {
                path.parent?.let { Files.createDirectories(it) }
                val tmp = path.resolveSibling("${path.fileName}.tmp")
                Files.writeString(tmp, jsonCodec.encodeToString(themes) + "\n", StandardCharsets.UTF_8)
                try {
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (_: IOException) {
                // Keep in-memory state intact if disk write fails.
            }
        }
    }

    private var selectedThemeId: String = themeManager.byId(initialThemeId)?.id ?: "dark"
    private var selectedRoleIndex: Int = 6 // accent
    private var themeScroll: Int = 0
    private var roleScroll: Int = 0
    private var statusMessage: String = ""
    private var statusIsError: Boolean = false
    private var pendingSaveOnRelease: Boolean = false
    private var lastFrameNanos: Long = System.nanoTime()

    private var panelRect = LayoutRect(0, 0, 1, 1)
    private var leftRect = LayoutRect(0, 0, 1, 1)
    private var midRect = LayoutRect(0, 0, 1, 1)
    private var rightRect = LayoutRect(0, 0, 1, 1)

    private lateinit var renameBox: ValidatedTextWidget
    private lateinit var colorPicker: ColorPickerWidget
    private val buttons = ArrayList<UiWidget>()

    private fun selectedPalette(): ThemePalette =
        themeManager.resolveActive(selectedThemeId)

    private fun tr(key: String): String = Component.translatable(key).string

    override fun init() {
        super.init()
        rebuildUi()
    }

    private fun rebuildUi() {
        buttons.clear()
        val w = width.coerceAtLeast(320)
        val h = height.coerceAtLeast(240)
        val modalW = if (w <= 420) w - 8 else (w * 0.72).toInt().coerceIn(minOf(w - 16, 460), 640)
        val modalH = if (h <= 280) h - 8 else (h * 0.76).toInt().coerceIn(minOf(h - 16, 250), 390)
        panelRect = LayoutRect((w - modalW) / 2, (h - modalH) / 2, modalW, modalH)

        val pad = if (modalW < 420) 4 else 6
        val gap = if (modalW < 420) 4 else 6
        val headerH = 26
        val footerH = 26
        val bodyY = panelRect.y + pad + headerH + gap
        val bodyH = (panelRect.bottom - pad - footerH - gap - bodyY).coerceAtLeast(100)

        val leftW = when {
            modalW < 420 -> 88
            modalW < 540 -> 108
            else -> 128
        }
        val midW = when {
            modalW < 420 -> 84
            modalW < 540 -> 100
            else -> 114
        }
        val rightW = (panelRect.width - pad * 2 - leftW - midW - gap * 2).coerceAtLeast(100)

        leftRect = LayoutRect(panelRect.x + pad, bodyY, leftW, bodyH)
        midRect = LayoutRect(leftRect.right + gap, bodyY, midW, bodyH)
        rightRect = LayoutRect(midRect.right + gap, bodyY, rightW, bodyH)

        val current = selectedPalette()
        val isBuiltIn = current.builtIn
        val btnH = 18

        // Theme management controls inside bottom of left column
        val ctrlY = leftRect.bottom - (btnH * 3 + 12)
        renameBox = ValidatedTextWidget(
            x = leftRect.x + 4,
            y = ctrlY,
            width = (leftRect.width - 52).coerceAtLeast(36),
            height = btnH,
            value = current.name,
            placeholder = tr("bazaar_flipper.theme_editor.name_hint"),
            maxLength = 32,
            enabled = !isBuiltIn,
            disabledReason = tr("bazaar_flipper.theme_editor.builtin_readonly"),
            onChange = {},
        )
        buttons.add(renameBox)
        buttons.add(
            ActionButtonWidget(
                x = renameBox.x + renameBox.width + 4,
                y = ctrlY,
                width = (leftRect.width - renameBox.width - 12).coerceAtLeast(32),
                height = btnH,
                label = tr("bazaar_flipper.theme_editor.rename"),
                enabled = !isBuiltIn,
                disabledReason = tr("bazaar_flipper.theme_editor.builtin_readonly"),
            ) {
                val updated = themeManager.rename(selectedThemeId, renameBox.value)
                if (updated != null) {
                    persistAndSelect(updated.id, tr("bazaar_flipper.theme_editor.status.renamed"))
                }
            },
        )

        val halfW = ((leftRect.width - 12) / 2).coerceAtLeast(32)
        val row2Y = ctrlY + btnH + 4
        buttons.add(
            ActionButtonWidget(
                x = leftRect.x + 4,
                y = row2Y,
                width = halfW,
                height = btnH,
                label = tr("bazaar_flipper.theme_editor.duplicate"),
            ) {
                val copy = themeManager.duplicate(selectedThemeId, "${current.name} Copy")
                persistAndSelect(copy.id, tr("bazaar_flipper.theme_editor.status.duplicated"))
            },
        )
        buttons.add(
            ActionButtonWidget(
                x = leftRect.x + 8 + halfW,
                y = row2Y,
                width = (leftRect.width - 12 - halfW).coerceAtLeast(32),
                height = btnH,
                label = tr("bazaar_flipper.theme_editor.delete"),
                variant = ButtonVariant.DANGER,
                enabled = !isBuiltIn,
                disabledReason = tr("bazaar_flipper.theme_editor.builtin_readonly"),
            ) {
                if (themeManager.delete(selectedThemeId)) {
                    persistAndSelect("dark", tr("bazaar_flipper.theme_editor.status.deleted"))
                }
            },
        )

        val row3Y = row2Y + btnH + 4
        buttons.add(
            ActionButtonWidget(
                x = leftRect.x + 4,
                y = row3Y,
                width = halfW,
                height = btnH,
                label = tr("bazaar_flipper.theme_editor.import"),
            ) {
                val raw = McGuiCompat.getClipboard()
                runCatching { themeManager.importThemeJson(raw) }
                    .onSuccess { imported ->
                        persistAndSelect(imported.id, tr("bazaar_flipper.theme_editor.status.imported"))
                    }
                    .onFailure { ex ->
                        setStatus("${tr("bazaar_flipper.theme_editor.status.import_failed")}: ${ex.message ?: "invalid JSON"}", true)
                    }
            },
        )
        buttons.add(
            ActionButtonWidget(
                x = leftRect.x + 8 + halfW,
                y = row3Y,
                width = (leftRect.width - 12 - halfW).coerceAtLeast(32),
                height = btnH,
                label = tr("bazaar_flipper.theme_editor.export"),
            ) {
                val exported = themeManager.exportThemeJson(selectedThemeId)
                McGuiCompat.setClipboard(exported)
                setStatus(tr("bazaar_flipper.theme_editor.status.exported"), false)
            },
        )

        // Color picker in right panel
        val activeRole = ROLES[selectedRoleIndex.coerceIn(ROLES.indices)]
        val pickerW = (rightRect.width - 12).coerceIn(136, 260)
        val pickerH = 148
        colorPicker = ColorPickerWidget(
            x = rightRect.x + 6,
            y = rightRect.y + 22,
            width = pickerW,
            height = pickerH,
            initialColor = activeRole.getter(current),
            narrationLabel = activeRole.label,
        ) { newColor ->
            applyRoleColor(activeRole, newColor)
        }
        buttons.add(colorPicker)

        // One-click WCAG contrast fixer
        val issues = ContrastChecker.auditTheme(current)
        val fixBtnY = colorPicker.y + colorPicker.height + 24
        if (fixBtnY + 18 <= rightRect.bottom - 4) {
            buttons.add(
                ActionButtonWidget(
                    x = rightRect.x + 6,
                    y = fixBtnY,
                    width = (rightRect.width - 12).coerceAtLeast(80),
                    height = 18,
                    label = tr("bazaar_flipper.theme_editor.fix_contrast"),
                    variant = if (issues.isNotEmpty()) ButtonVariant.PRIMARY else ButtonVariant.SECONDARY,
                    enabled = issues.isNotEmpty(),
                    disabledReason = tr("bazaar_flipper.theme_editor.contrast_ok"),
                ) {
                    val fixed = ContrastChecker.applyFixes(selectedPalette())
                    saveEditedPalette(fixed, tr("bazaar_flipper.theme_editor.status.fixed_contrast"))
                },
            )
        }

        // Footer Done button
        val footerY = panelRect.bottom - pad - footerH
        val doneW = 80
        buttons.add(
            ActionButtonWidget(
                x = panelRect.right - pad - doneW,
                y = footerY + (footerH - 20) / 2,
                width = doneW,
                height = 20,
                label = tr("bazaar_flipper.settings.done"),
                variant = ButtonVariant.PRIMARY,
            ) {
                onThemeSelected(selectedThemeId)
                onClose()
            },
        )
    }

    private fun applyRoleColor(role: ColorRole, newColor: Int) {
        val current = selectedPalette()
        val updated = role.setter(current, newColor)
        if (current.builtIn) {
            val saved = themeManager.saveCustom(updated)
            selectedThemeId = saved.id
            saveCustomThemes(customThemesPath, themeManager.customThemesList())
            onThemeSelected(saved.id)
            setStatus(tr("bazaar_flipper.theme_editor.status.copy_on_edit"), false)
            rebuildUi()
        } else {
            val saved = themeManager.saveCustom(updated)
            selectedThemeId = saved.id
            onThemeSelected(saved.id)
            pendingSaveOnRelease = true
        }
    }

    private fun saveEditedPalette(updated: ThemePalette, message: String) {
        val saved = themeManager.saveCustom(updated)
        selectedThemeId = saved.id
        saveCustomThemes(customThemesPath, themeManager.customThemesList())
        onThemeSelected(saved.id)
        setStatus(message, false)
        rebuildUi()
    }

    private fun persistAndSelect(themeId: String, message: String) {
        selectedThemeId = themeId
        saveCustomThemes(customThemesPath, themeManager.customThemesList())
        onThemeSelected(themeId)
        setStatus(message, false)
        rebuildUi()
    }

    private fun setStatus(msg: String, isError: Boolean) {
        statusMessage = msg
        statusIsError = isError
    }

    override fun renderContent(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        delta: Float,
    ) {
        val now = System.nanoTime()
        val deltaSec = ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
        lastFrameNanos = now

        val p = selectedPalette()
        val ctx = WidgetRenderContext(
            palette = p,
            cornerStyle = cornerStyle,
            reducedMotion = reducedMotion,
            deltaSeconds = deltaSec,
            font = McGuiCompat.activeFont(font),
        )

        val pad = if (panelRect.width < 420) 4 else 6
        // Soft dimmed backdrop outside centered modal card
        graphics.fill(0, 0, width, height, ColorMath.multiplyAlpha(p.background, 0.55))
        val imageActive = ThemeImageManager.renderScreenPanelBackground(
            graphics = graphics,
            x = panelRect.x,
            y = panelRect.y,
            width = panelRect.width,
            height = panelRect.height,
            palette = p,
            cornerStyle = cornerStyle,
        )
        val subSurface = ThemeImageManager.screenSubSurface(p, imageActive)
        McGuiCompat.drawRoundedOutline(graphics, panelRect.x, panelRect.y, panelRect.width, panelRect.height, p.border, cornerStyle)

        // Header bar
        McGuiCompat.drawRoundedRect(graphics, panelRect.x + pad, panelRect.y + pad, panelRect.width - pad * 2, 26, subSurface, cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, panelRect.x + pad, panelRect.y + pad, panelRect.width - pad * 2, 26, p.border, cornerStyle)
        val headerTitle = McGuiCompat.ellipsize(
            font,
            "${tr("bazaar_flipper.theme_editor.title")} — ${p.name}${if (p.builtIn) " (${tr("bazaar_flipper.theme_editor.builtin_tag")})" else ""}",
            (panelRect.width - pad * 2 - 16).coerceAtLeast(40),
        )
        McGuiCompat.text(
            graphics,
            font,
            headerTitle,
            panelRect.x + pad + 8,
            panelRect.y + pad + (26 - font.lineHeight) / 2,
            p.primaryText,
            shadow = false,
        )

        // Left: Themes list
        McGuiCompat.drawRoundedRect(graphics, leftRect.x, leftRect.y, leftRect.width, leftRect.height, subSurface, cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, leftRect.x, leftRect.y, leftRect.width, leftRect.height, p.border, cornerStyle)
        McGuiCompat.text(graphics, font, tr("bazaar_flipper.theme_editor.themes"), leftRect.x + 6, leftRect.y + 5, p.mutedText)

        val themeListTop = leftRect.y + 18
        val themeListBottom = (leftRect.bottom - 70).coerceAtLeast(themeListTop + 20)
        val themes = themeManager.allThemes()
        val rowH = 18
        val maxThemeScroll = (themes.size * rowH - (themeListBottom - themeListTop)).coerceAtLeast(0)
        themeScroll = themeScroll.coerceIn(0, maxThemeScroll)

        McGuiCompat.withScissor(graphics, leftRect.x + 2, themeListTop, leftRect.right - 2, themeListBottom) {
            themes.forEachIndexed { idx, theme ->
                val ry = themeListTop + idx * rowH - themeScroll
                if (ry + rowH < themeListTop || ry > themeListBottom) return@forEachIndexed
                val active = theme.id == selectedThemeId
                val hovered = mouseX >= leftRect.x + 2 && mouseX < leftRect.right - 2 && mouseY >= ry && mouseY < ry + rowH
                when {
                    active -> {
                        McGuiCompat.drawRoundedRect(graphics, leftRect.x + 3, ry + 1, leftRect.width - 6, rowH - 2, p.raisedSurface, cornerStyle)
                        graphics.fill(leftRect.x + 3, ry + 2, leftRect.x + 6, ry + rowH - 2, p.accent)
                    }
                    hovered -> McGuiCompat.drawRoundedRect(graphics, leftRect.x + 3, ry + 1, leftRect.width - 6, rowH - 2, ColorMath.multiplyAlpha(p.raisedSurface, 0.55), cornerStyle)
                }
                val label = McGuiCompat.ellipsize(font, theme.name, leftRect.width - 28)
                McGuiCompat.text(graphics, font, label, leftRect.x + 10, ry + 5, if (active) p.primaryText else p.mutedText, shadow = false)
                graphics.fill(leftRect.right - 15, ry + 4, leftRect.right - 7, ry + rowH - 4, theme.accent)
            }
            if (maxThemeScroll > 0) {
                val trackH = (themeListBottom - themeListTop - 4).coerceAtLeast(10)
                val trackX = leftRect.right - 4
                val trackY = themeListTop + 2
                graphics.fill(trackX, trackY, trackX + 2, trackY + trackH, ColorMath.multiplyAlpha(p.border, 0.5))
                val visibleFrac = ((themeListBottom - themeListTop).toDouble() / (themes.size * rowH).toDouble()).coerceIn(0.15, 1.0)
                val thumbH = (trackH * visibleFrac).toInt().coerceIn(10, trackH)
                val thumbY = trackY + ((themeScroll.toDouble() / maxThemeScroll.toDouble()) * (trackH - thumbH)).toInt()
                graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, p.accent)
            }
        }

        // Mid: Color roles list
        McGuiCompat.drawRoundedRect(graphics, midRect.x, midRect.y, midRect.width, midRect.height, p.surface, cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, midRect.x, midRect.y, midRect.width, midRect.height, p.border, cornerStyle)
        McGuiCompat.text(graphics, font, tr("bazaar_flipper.theme_editor.roles"), midRect.x + 6, midRect.y + 5, p.mutedText)

        val roleListTop = midRect.y + 18
        val roleListBottom = midRect.bottom - 4
        val maxRoleScroll = (ROLES.size * rowH - (roleListBottom - roleListTop)).coerceAtLeast(0)
        roleScroll = roleScroll.coerceIn(0, maxRoleScroll)

        McGuiCompat.withScissor(graphics, midRect.x + 2, roleListTop, midRect.right - 2, roleListBottom) {
            ROLES.forEachIndexed { idx, role ->
                val ry = roleListTop + idx * rowH - roleScroll
                if (ry + rowH < roleListTop || ry > roleListBottom) return@forEachIndexed
                val active = idx == selectedRoleIndex
                if (active) {
                    McGuiCompat.drawRoundedRect(graphics, midRect.x + 3, ry + 1, midRect.width - 6, rowH - 2, p.raisedSurface, cornerStyle)
                    graphics.fill(midRect.x + 3, ry + 2, midRect.x + 5, ry + rowH - 2, p.accent)
                }
                val swatchCol = role.getter(p)
                graphics.fill(midRect.x + 8, ry + 4, midRect.x + 18, ry + rowH - 4, swatchCol)
                graphics.outline(midRect.x + 8, ry + 4, 10, rowH - 8, p.border)
                val label = McGuiCompat.ellipsize(font, role.label, midRect.width - 28)
                McGuiCompat.text(graphics, font, label, midRect.x + 22, ry + 5, if (active) p.primaryText else p.mutedText, shadow = false)
            }
            if (maxRoleScroll > 0) {
                val trackH = (roleListBottom - roleListTop - 4).coerceAtLeast(10)
                val trackX = midRect.right - 4
                val trackY = roleListTop + 2
                graphics.fill(trackX, trackY, trackX + 2, trackY + trackH, ColorMath.multiplyAlpha(p.border, 0.5))
                val visibleFrac = ((roleListBottom - roleListTop).toDouble() / (ROLES.size * rowH).toDouble()).coerceIn(0.15, 1.0)
                val thumbH = (trackH * visibleFrac).toInt().coerceIn(10, trackH)
                val thumbY = trackY + ((roleScroll.toDouble() / maxRoleScroll.toDouble()) * (trackH - thumbH)).toInt()
                graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, p.accent)
            }
        }

        // Right: Color picker + WCAG audit + live preview
        McGuiCompat.drawRoundedRect(graphics, rightRect.x, rightRect.y, rightRect.width, rightRect.height, p.surface, cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, rightRect.x, rightRect.y, rightRect.width, rightRect.height, p.border, cornerStyle)
        val activeRole = ROLES[selectedRoleIndex.coerceIn(ROLES.indices)]
        McGuiCompat.text(graphics, font, activeRole.label, rightRect.x + 6, rightRect.y + 6, p.primaryText)

        val issues = ContrastChecker.auditTheme(p)
        val auditY = colorPicker.y + colorPicker.height + 8
        val auditText = if (issues.isEmpty()) {
            tr("bazaar_flipper.theme_editor.contrast_ok")
        } else {
            val first = issues.first()
            String.format(
                Locale.US,
                "%s (%d): %s/%s %.1f:1",
                tr("bazaar_flipper.theme_editor.contrast_warn"),
                issues.size,
                first.foregroundRole,
                first.backgroundRole,
                first.ratio,
            )
        }
        McGuiCompat.text(
            graphics,
            font,
            McGuiCompat.ellipsize(font, auditText, rightRect.width - 12),
            rightRect.x + 6,
            auditY,
            if (issues.isEmpty()) p.success else p.warning,
            shadow = false,
        )

        // Live preview card below contrast button if room permits
        val previewY = auditY + 42
        if (previewY + 34 <= rightRect.bottom - 4) {
            val pw = rightRect.width - 12
            McGuiCompat.drawRoundedRect(graphics, rightRect.x + 6, previewY, pw, 34, p.raisedSurface, cornerStyle)
            McGuiCompat.drawRoundedOutline(graphics, rightRect.x + 6, previewY, pw, 34, p.border, cornerStyle)
            McGuiCompat.text(graphics, font, tr("bazaar_flipper.theme_editor.preview_sample"), rightRect.x + 12, previewY + 6, p.primaryText)
            McGuiCompat.text(graphics, font, "+2.4M/h", rightRect.x + 12, previewY + 19, p.bazaarProfit)
            val badgeW = 46
            McGuiCompat.drawRoundedRect(graphics, rightRect.x + pw - badgeW, previewY + 10, badgeW, 14, p.accent, cornerStyle)
            McGuiCompat.centeredText(graphics, font, "OK", rightRect.x + pw - badgeW / 2, previewY + 13, p.textOnAccent, shadow = false)
        }

        // Footer bar + status text
        val footerY = panelRect.bottom - pad - 26
        McGuiCompat.drawRoundedRect(graphics, panelRect.x + pad, footerY, panelRect.width - pad * 2, 26, p.surface, cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, panelRect.x + pad, footerY, panelRect.width - pad * 2, 26, p.border, cornerStyle)
        if (statusMessage.isNotBlank()) {
            McGuiCompat.text(
                graphics,
                font,
                McGuiCompat.ellipsize(font, statusMessage, (panelRect.width - pad * 2 - 104).coerceAtLeast(40)),
                panelRect.x + pad + 8,
                footerY + (26 - font.lineHeight) / 2,
                if (statusIsError) p.error else p.mutedText,
                shadow = false,
            )
        }

        for (w in buttons) {
            w.render(graphics, ctx, mouseX, mouseY)
        }

        FlashbangEffect.renderOverlay(graphics, width, height)
    }

    override fun onMouseClicked(mouseX: Double, mouseY: Double, button: Int, doubleClick: Boolean): Boolean {
        for (w in buttons) {
            if (w.mouseClicked(mouseX, mouseY, button)) return true
        }
        if (::renameBox.isInitialized && !renameBox.contains(mouseX, mouseY)) {
            renameBox.focused = false
        }
        if (button != 0) return false

        val themeListTop = leftRect.y + 18
        val themeListBottom = (leftRect.bottom - 70).coerceAtLeast(themeListTop + 20)
        if (mouseX >= leftRect.x && mouseX < leftRect.right && mouseY >= themeListTop && mouseY < themeListBottom) {
            val idx = ((mouseY - themeListTop + themeScroll) / 18).toInt()
            val themes = themeManager.allThemes()
            if (idx in themes.indices) {
                selectedThemeId = themes[idx].id
                val app = BazaarFlipperClient.appConfig.appearance
                if (FlashbangEffect.shouldTrigger(selectedThemeId, app.flashbangPrankEnabled, reducedMotion)) {
                    FlashbangEffect.trigger()
                }
                onThemeSelected(selectedThemeId)
                McGuiCompat.playClickSound()
                rebuildUi()
                return true
            }
        }

        val roleListTop = midRect.y + 18
        val roleListBottom = midRect.bottom - 4
        if (mouseX >= midRect.x && mouseX < midRect.right && mouseY >= roleListTop && mouseY < roleListBottom) {
            val idx = ((mouseY - roleListTop + roleScroll) / 18).toInt()
            if (idx in ROLES.indices) {
                selectedRoleIndex = idx
                McGuiCompat.playClickSound()
                rebuildUi()
                return true
            }
        }
        return false
    }

    override fun onMouseDragged(mouseX: Double, mouseY: Double, button: Int, deltaX: Double, deltaY: Double): Boolean {
        if (::colorPicker.isInitialized && colorPicker.mouseDragged(mouseX, mouseY, button, deltaX, deltaY)) {
            return true
        }
        return false
    }

    override fun onMouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (::colorPicker.isInitialized && colorPicker.mouseReleased(mouseX, mouseY, button)) {
            if (pendingSaveOnRelease) {
                pendingSaveOnRelease = false
                saveCustomThemes(customThemesPath, themeManager.customThemesList())
            }
            return true
        }
        if (pendingSaveOnRelease) {
            pendingSaveOnRelease = false
            saveCustomThemes(customThemesPath, themeManager.customThemesList())
        }
        return false
    }

    override fun onMouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val step = (scrollY * 18).toInt()
        if (mouseX >= leftRect.x && mouseX < leftRect.right && mouseY >= leftRect.y && mouseY < leftRect.bottom) {
            themeScroll = (themeScroll - step).coerceAtLeast(0)
            return true
        }
        if (mouseX >= midRect.x && mouseX < midRect.right && mouseY >= midRect.y && mouseY < midRect.bottom) {
            roleScroll = (roleScroll - step).coerceAtLeast(0)
            return true
        }
        return false
    }

    override fun onKeyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        for (w in buttons) {
            if (w.keyPressed(scancode, keycode, modifiers)) return true
        }
        if (scancode == InputConstants.KEY_ESCAPE) {
            onClose()
            return true
        }
        return false
    }

    override fun onCharTyped(codepoint: Int): Boolean {
        for (w in buttons) {
            if (w.charTyped(codepoint)) return true
        }
        return false
    }
}
