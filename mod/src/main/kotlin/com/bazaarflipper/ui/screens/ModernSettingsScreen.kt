package com.bazaarflipper.ui.screens

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.DynamicSlotScaler
import com.bazaarflipper.client.NoRenderController
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.ChangelogCatalog
import com.bazaarflipper.config.FlipSortBy
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.RiskAgreement
import com.bazaarflipper.config.definitions.SettingCategory
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.definitions.SettingSpec
import com.bazaarflipper.config.definitions.SettingType
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterPreset
import com.bazaarflipper.config.model.TableColumnConfig
import com.bazaarflipper.config.model.ThemeImageFit
import com.bazaarflipper.config.model.UiDensity
import com.bazaarflipper.engine.FlipAnalysis
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipPresets
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.ProfitEstimator
import com.bazaarflipper.market.GuiBazaarMarketSource
import com.bazaarflipper.ui.FlipHudOverlay
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.compat.McScreenAdapter
import com.bazaarflipper.ui.theme.ClientFontCatalog
import com.bazaarflipper.ui.theme.ClientFontManager
import com.bazaarflipper.ui.theme.ColorMath
import com.bazaarflipper.ui.theme.FlashbangEffect
import com.bazaarflipper.ui.theme.ImagePaletteExtractor
import com.bazaarflipper.ui.theme.ThemeImageManager
import com.bazaarflipper.ui.theme.ThemeManager
import com.bazaarflipper.ui.theme.ThemePalette
import com.bazaarflipper.ui.widgets.ActionButtonWidget
import com.bazaarflipper.ui.widgets.ButtonVariant
import com.bazaarflipper.ui.widgets.DropdownWidget
import com.bazaarflipper.ui.widgets.KeybindCaptureWidget
import com.bazaarflipper.ui.widgets.SegmentedWidget
import com.bazaarflipper.ui.widgets.SliderInputWidget
import com.bazaarflipper.ui.widgets.ToggleWidget
import com.bazaarflipper.ui.widgets.UiWidget
import com.bazaarflipper.ui.widgets.ValidatedTextWidget
import com.bazaarflipper.ui.widgets.WidgetRenderContext
import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.KeyMapping
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.InputQuirks
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import java.nio.file.Path
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class ModernSettingsScreen(
    parent: Screen?,
    initialAppConfig: AppConfig,
    private val configDir: Path,
    private val themeManager: ThemeManager,
    private val onPreview: (AppConfig) -> Unit,
    private val onCommit: (AppConfig) -> Unit,
    private val onRevert: (AppConfig) -> Unit,
) : McScreenAdapter(parent, Component.translatable("bazaar_flipper.settings.title")) {
    companion object {
        private val SIMPLE_CATEGORIES: List<SettingCategory> = listOf(
            SettingCategory.GENERAL,
            SettingCategory.LIVE_FLIPS,
            SettingCategory.FLIP_FINDER,
            SettingCategory.HUD,
            SettingCategory.APPEARANCE,
            SettingCategory.KEYBINDS,
            SettingCategory.ABOUT,
        )
        var lastCategoryId: String = SettingCategory.GENERAL.id
        var lastScrollOffset: Int = 0
        private val collapsedGroups = LinkedHashSet<String>()
        private var detailsPanelRequested: Boolean = true

        /**
         * Returns a non-blocking SELL headroom hint when Dynamic Slot Scaling is off and
         * `maxActiveOrders` leaves fewer than `DynamicSlotScaler.reservedSellHeadroom(tier)` free
         * Bazaar slots for SELL offers/claims; returns null when headroom is healthy or scaling is on.
         */
        fun sellHeadroomWarning(cfg: AppConfig): String? {
            if (cfg.orders.dynamicSlotScalingEnabled) return null
            val tier = cfg.general.bazaarFlipperUpgrade
            val tierMax = tier.maxBazaarOrderSlots
            val headroom = DynamicSlotScaler.reservedSellHeadroom(tier)
            val safeCeiling = (tierMax - headroom).coerceAtLeast(1)
            val effectiveConfigured = cfg.orders.maxActiveOrders.coerceIn(1, tierMax)
            if (effectiveConfigured <= safeCeiling) return null
            val remainingSellSlots = (tierMax - effectiveConfigured).coerceAtLeast(0)
            return if (remainingSellSlots == 0) {
                "Tip: Use <=$safeCeiling orders or Dynamic Slot Scaling ($effectiveConfigured/$tierMax leaves 0 SELL slots)."
            } else {
                "Tip: Use <=$safeCeiling orders or Dynamic Slot Scaling ($effectiveConfigured/$tierMax leaves $remainingSellSlots SELL slot(s))."
            }
        }

        /**
         * Live single-line slot headroom status rendered under Quick Start in `SettingCategory.GENERAL`.
         * Kept persistently in the row list so crossing the warning threshold updates text/color in place
         * without rebuilding widgets or dropping slider/dropdown focus.
         */
        fun slotHeadroomStatusLine(cfg: AppConfig): Pair<String, Boolean> {
            sellHeadroomWarning(cfg)?.let { return it to true }
            val tier = cfg.general.bazaarFlipperUpgrade
            val tierMax = tier.maxBazaarOrderSlots
            val headroom = DynamicSlotScaler.reservedSellHeadroom(tier)
            val safeCeiling = (tierMax - headroom).coerceAtLeast(1)
            if (cfg.orders.dynamicSlotScalingEnabled) {
                return "Slots: Dynamic scaling active (up to $safeCeiling/$tierMax order cap, $headroom SELL slots reserved)." to false
            }
            val effectiveConfigured = cfg.orders.maxActiveOrders.coerceIn(1, tierMax)
            val remainingSellSlots = (tierMax - effectiveConfigured).coerceAtLeast(0)
            return "Slots: $effectiveConfigured/$tierMax max orders ($remainingSellSlots SELL slot(s) free)." to false
        }
    }

    private enum class ConfirmModalKind {
        NONE,
        RESET_CATEGORY,
        RESET_ALL,
        RESET_PROFIT,
        UNSAVED_CHANGES,
    }

    private sealed interface ListRow {
        val y: Int
        val height: Int

        data class GroupHeader(
            val groupKey: String,
            val label: String,
            val collapsed: Boolean,
            override var y: Int,
            override val height: Int,
        ) : ListRow

        data class SettingRow(
            val spec: SettingSpec<*>,
            override var y: Int,
            override val height: Int,
            val widget: UiWidget,
            val resetButton: ActionButtonWidget,
            val enabled: Boolean,
            val disabledReason: String?,
            val keyMapping: KeyMapping?,
        ) : ListRow

        data class ExtraActionRow(
            val label: String,
            val button: ActionButtonWidget,
            override var y: Int,
            override val height: Int,
            val dynamicTag: String? = null,
        ) : ListRow

        data class QuickControlsRow(
            val startStopBtn: ActionButtonWidget,
            val pauseBtn: ActionButtonWidget,
            val sellOffBtn: ActionButtonWidget,
            override var y: Int,
            override val height: Int,
        ) : ListRow

        data class ButtonBarRow(
            val buttons: List<ActionButtonWidget>,
            override var y: Int,
            override val height: Int,
        ) : ListRow

        data class DisabledFlipsInputRow(
            val input: ValidatedTextWidget,
            val disableButton: ActionButtonWidget,
            val clearButton: ActionButtonWidget,
            override var y: Int,
            override val height: Int,
        ) : ListRow

        data class WebhookControlsRow(
            val input: ValidatedTextWidget,
            val saveButton: ActionButtonWidget,
            val testButton: ActionButtonWidget,
            val clearButton: ActionButtonWidget,
            override var y: Int,
            override val height: Int,
        ) : ListRow

        data class DisabledFlipChipRow(
            val itemId: String,
            val enableButton: ActionButtonWidget,
            override var y: Int,
            override val height: Int,
        ) : ListRow

        data class QuarantinedItemRow(
            val label: String,
            val releaseButton: ActionButtonWidget,
            val blacklistButton: ActionButtonWidget,
            override var y: Int,
            override val height: Int,
        ) : ListRow

        data class ActionInfoRow(
            val text: String,
            val actionButton: ActionButtonWidget,
            override var y: Int,
            override val height: Int,
        ) : ListRow

        data class InfoLineRow(
            var text: String,
            override var y: Int,
            override val height: Int,
            var isWarning: Boolean = false,
            val dynamicTag: String? = null,
        ) : ListRow
    }

    private val session = SettingsSession(
        initialConfig = initialAppConfig,
        onPreview = { preview -> onPreview(preview) },
    )

    private var activeCategory: SettingCategory =
        SettingCategory.entries.firstOrNull { it.id == lastCategoryId } ?: SettingCategory.GENERAL
    private var searchQuery: String = ""
    private var scrollOffset: Int = lastScrollOffset
    private var maxScroll: Int = 0
    private var selectedSpecId: String? = null
    private var selectedFlipItemId: String? = null
    private var flipListScroll: Int = 0
    private var flipListMaxScroll: Int = 0
    private var flipListTop: Int = 0
    private var flipListBottom: Int = 0
    private var tableHeaderTop: Int = 0
    private var tablePresetTop: Int = 0
    private var showColumnsPopover: Boolean = false
    private var resizingColumnId: String? = null
    private var resizeStartMouseX: Double = 0.0
    private var resizeStartWidth: Int = 0
    private var flipCopyNoticeUntilMs: Long = 0L
    private var disableFlipDraft: String = ""
    private var disableFlipInput: ValidatedTextWidget? = null
    private var webhookUrlDraft: String = BazaarClientController.secretsStore.discordWebhookUrl()
    private var webhookUrlInput: ValidatedTextWidget? = null
    @Volatile
    private var webhookStatusNotice: String = ""
    @Volatile
    private var webhookNoticeDirty: Boolean = false
    private var csvExportNotice: String = ""
    private data class ColumnRect(val col: TableColumnConfig, val x: Int, val width: Int)
    private data class ClickRect(val x: Int, val y: Int, val w: Int, val h: Int, val onClick: () -> Unit) {
        fun contains(mx: Double, my: Double): Boolean = mx >= x && mx < x + w && my >= y && my < y + h
    }
    private val liveFlipClicks = ArrayList<ClickRect>()
    private val activeColumnRects = ArrayList<ColumnRect>()
    private var activeModal: ConfirmModalKind = ConfirmModalKind.NONE
    private var reopeningViaChildScreen: Boolean = false
    private var closeHandled: Boolean = false
    private var aboutCopyNotice: String = ""
    private var themeImageStatusText: String = ""
    private var themeImageStatusIsError: Boolean = false
    private var lastFrameNanos: Long = System.nanoTime()

    private var layout: SettingsLayout = SettingsLayout.compute(640, 480, detailsPanelRequested)
    private var listTop: Int = 0
    private var listBottom: Int = 0
    private var contentHeight: Int = 0

    private data class PresetPreviewCacheKey(
        val capturedAtEpochMs: Long,
        val config: AppConfig,
        val livePurseCoins: Long?,
        val dailyRemainingCoins: Long,
        val freeSlots: Int,
    )

    private var previewAnalysis: FlipAnalysis? = null
    private var presetPreviewRates: List<Pair<FilterPreset, Double>> = emptyList()
    private var presetPreviewCacheKey: PresetPreviewCacheKey? = null

    private lateinit var searchBox: ValidatedTextWidget
    private lateinit var undoButton: ActionButtonWidget
    private lateinit var redoButton: ActionButtonWidget
    private lateinit var detailsToggleButton: ActionButtonWidget
    private lateinit var resetCategoryButton: ActionButtonWidget
    private lateinit var resetSelectedButton: ActionButtonWidget
    private lateinit var resetAllButton: ActionButtonWidget
    private lateinit var cancelButton: ActionButtonWidget
    private lateinit var doneButton: ActionButtonWidget
    private lateinit var exportSupportBundleButton: ActionButtonWidget
    private lateinit var openChangelogButton: ActionButtonWidget
    private lateinit var openConfigFolderButton: ActionButtonWidget
    private lateinit var copyDebugInfoButton: ActionButtonWidget
    private lateinit var viewRiskAgreementButton: ActionButtonWidget
    private lateinit var clearSearchButton: ActionButtonWidget

    private val headerWidgets = ArrayList<UiWidget>()
    private val footerWidgets = ArrayList<UiWidget>()
    private val listRows = ArrayList<ListRow>()
    private val modalButtons = ArrayList<ActionButtonWidget>()
    private val rowRelativeY = ArrayList<Int>()

    override val useBlurredBackground: Boolean
        get() = session.currentConfig.appearance.blurEnabled

    override fun shouldCloseOnEsc(): Boolean = false

    private fun palette(): ThemePalette =
        themeManager.resolveActive(
            themeId = session.currentConfig.appearance.themeId,
            backgroundOpacity = session.currentConfig.appearance.backgroundOpacity,
        )

    private fun cornerStyle(): CornerStyle =
        if (session.currentConfig.appearance.roundedCorners) CornerStyle.ROUNDED else CornerStyle.SQUARE

    private fun reducedMotion(): Boolean =
        session.currentConfig.appearance.reduceMotion

    private fun tr(key: String): String =
        Component.translatable(key).string

    private fun rowHeightForDensity(): Int = when (session.currentConfig.appearance.density) {
        UiDensity.COMPACT -> 28
        UiDensity.COZY -> 34
        UiDensity.COMFORTABLE -> 40
    }

    private fun visibleCategories(): List<SettingCategory> =
        if (session.currentConfig.general.developerMode) SettingCategory.entries else SIMPLE_CATEGORIES

    override fun init() {
        super.init()
        reopeningViaChildScreen = false
        if (activeCategory !in visibleCategories()) {
            activeCategory = SettingCategory.GENERAL
        }
        layout = SettingsLayout.compute(width, height, detailsPanelRequested)
        buildChrome()
        buildAboutWidgets()
        refreshPreviewAnalysis()
        rebuildRows()
        rebuildModalButtons()
    }

    private fun buildChrome() {
        headerWidgets.clear()
        footerWidgets.clear()

        val h = layout.header
        val f = layout.footer
        val btnH = (h.height - 10).coerceIn(18, 22)
        val btnY = h.y + (h.height - btnH) / 2

        val detailsBtnW = if (layout.panel.width >= SettingsLayout.DETAILS_COLLAPSE_WIDTH) 48 else 0
        val redoW = 36
        val undoW = 36
        val rightEdge = h.right - 6

        val detailsX = rightEdge - detailsBtnW
        val redoX = (if (detailsBtnW > 0) detailsX - 4 else rightEdge) - redoW
        val undoX = redoX - 4 - undoW

        val titleText = if (layout.panel.width < 460) tr("bazaar_flipper.settings.title_short") else tr("bazaar_flipper.settings.title")
        val versionTag = "v${BazaarFlipperClient.modVersion}"
        val versionPillW = font.width(versionTag) + 8
        val searchX = h.x + 8 + font.width(titleText) + 5 + versionPillW + 8
        val searchW = (undoX - 8 - searchX).coerceAtLeast(64)

        searchBox = ValidatedTextWidget(
            x = searchX,
            y = btnY,
            width = searchW,
            height = btnH,
            value = searchQuery,
            placeholder = tr("bazaar_flipper.settings.search_placeholder"),
            maxLength = 64,
            narrationLabel = tr("bazaar_flipper.settings.search_placeholder"),
        ) { next ->
            if (searchQuery != next) {
                searchQuery = next
                scrollOffset = 0
                flipListScroll = 0
                lastScrollOffset = 0
                rebuildRows()
            }
        }
        headerWidgets.add(searchBox)

        undoButton = ActionButtonWidget(
            x = undoX,
            y = btnY,
            width = undoW,
            height = btnH,
            label = tr("bazaar_flipper.settings.undo"),
            variant = ButtonVariant.SECONDARY,
            enabled = session.canUndo,
            disabledReason = tr("bazaar_flipper.settings.nothing_to_undo"),
        ) {
            if (session.undo() != null) {
                refreshPreviewAnalysis()
                rebuildRows()
                syncChromeEnabled()
            }
        }
        headerWidgets.add(undoButton)

        redoButton = ActionButtonWidget(
            x = redoX,
            y = btnY,
            width = redoW,
            height = btnH,
            label = tr("bazaar_flipper.settings.redo"),
            variant = ButtonVariant.SECONDARY,
            enabled = session.canRedo,
            disabledReason = tr("bazaar_flipper.settings.nothing_to_redo"),
        ) {
            if (session.redo() != null) {
                refreshPreviewAnalysis()
                rebuildRows()
                syncChromeEnabled()
            }
        }
        headerWidgets.add(redoButton)

        detailsToggleButton = ActionButtonWidget(
            x = detailsX,
            y = btnY,
            width = detailsBtnW.coerceAtLeast(1),
            height = btnH,
            label = if (detailsPanelRequested) tr("bazaar_flipper.settings.hide_panel") else tr("bazaar_flipper.settings.show_panel"),
            variant = ButtonVariant.GHOST,
        ) {
            detailsPanelRequested = !detailsPanelRequested
            init()
        }
        detailsToggleButton.visible = layout.panel.width >= SettingsLayout.DETAILS_COLLAPSE_WIDTH
        if (detailsToggleButton.visible) {
            headerWidgets.add(detailsToggleButton)
        }

        // Reset category button sits at top-right of center header
        val c = layout.center
        val resetCatW = if (c.width < 220) 74 else 94
        resetCategoryButton = ActionButtonWidget(
            x = c.right - 6 - resetCatW,
            y = c.y + 4,
            width = resetCatW,
            height = 18,
            label = tr("bazaar_flipper.settings.reset_category"),
            variant = ButtonVariant.SECONDARY,
        ) {
            openModal(ConfirmModalKind.RESET_CATEGORY)
        }

        clearSearchButton = ActionButtonWidget(
            x = c.x + (c.width - 88) / 2,
            y = c.y + 72,
            width = 88,
            height = 20,
            label = tr("bazaar_flipper.settings.clear_search"),
            variant = ButtonVariant.SECONDARY,
        ) {
            searchQuery = ""
            searchBox.value = ""
            scrollOffset = 0
            lastScrollOffset = 0
            rebuildRows()
        }

        // Right panel Reset Setting button
        val d = layout.details
        resetSelectedButton = ActionButtonWidget(
            x = (d?.x ?: 0) + 8,
            y = (d?.y ?: 0) + 102,
            width = ((d?.width ?: 120) - 16).coerceAtLeast(60),
            height = 18,
            label = tr("bazaar_flipper.settings.reset_setting"),
            variant = ButtonVariant.SECONDARY,
        ) {
            val spec = selectedSpec() ?: return@ActionButtonWidget
            resetSpecGeneric(spec)
        }

        // Footer bar buttons
        val fBtnH = (f.height - 8).coerceIn(18, 22)
        val fBtnY = f.y + (f.height - fBtnH) / 2
        val doneW = if (layout.panel.width < 420) 56 else 72
        val cancelW = if (layout.panel.width < 420) 56 else 72
        val resetAllW = if (layout.panel.width < 420) 68 else 84

        doneButton = ActionButtonWidget(
            x = f.right - 6 - doneW,
            y = fBtnY,
            width = doneW,
            height = fBtnH,
            label = tr("bazaar_flipper.settings.done"),
            variant = ButtonVariant.PRIMARY,
        ) {
            commitAndClose()
        }
        cancelButton = ActionButtonWidget(
            x = doneButton.x - 6 - cancelW,
            y = fBtnY,
            width = cancelW,
            height = fBtnH,
            label = tr("bazaar_flipper.settings.cancel"),
            variant = ButtonVariant.SECONDARY,
        ) {
            requestCancel()
        }
        resetAllButton = ActionButtonWidget(
            x = if (layout.panel.width < 480) f.x + 6 else f.x + 126,
            y = fBtnY,
            width = resetAllW,
            height = fBtnH,
            label = tr("bazaar_flipper.settings.reset_all"),
            variant = ButtonVariant.DANGER,
        ) {
            openModal(ConfirmModalKind.RESET_ALL)
        }
        footerWidgets.add(resetAllButton)
        footerWidgets.add(cancelButton)
        footerWidgets.add(doneButton)
    }

    private fun buildAboutWidgets() {
        val c = layout.center
        val row1W = ((c.width - 22) / 2).coerceIn(88, 160)
        val row2W = ((c.width - 26) / 3).coerceIn(58, 110)
        // Compact 2-row action grid (2 primary actions on row 1, 3 utility actions on row 2) so About text never overlaps.
        val btnY = (c.bottom - 58).coerceAtLeast(c.y + 116)
        val hasUnreadChangelog = ChangelogCatalog.hasUnreadUpdate(BazaarFlipperClient.appConfig, BazaarFlipperClient.modVersion)
        exportSupportBundleButton = ActionButtonWidget(
            x = c.x + 8,
            y = btnY,
            width = row1W,
            height = 18,
            label = tr("bazaar_flipper.about.export_support_bundle"),
            variant = ButtonVariant.PRIMARY,
            tooltip = "Exports a single redacted .zip with config, debug log tail, order journal, profit ledger, and summary (never includes secrets.json)",
        ) {
            val outcome = BazaarClientController.exportSupportBundle(
                draftConfigForRedaction = session.currentConfig,
                openFolder = true,
            )
            aboutCopyNotice = outcome.fold(
                onSuccess = { res ->
                    "${tr("bazaar_flipper.about.bundle_exported")} ${res.bundlePath.fileName}"
                },
                onFailure = { ex ->
                    "${tr("bazaar_flipper.about.bundle_failed")}: ${ex.message ?: "unknown error"}"
                },
            )
        }
        openChangelogButton = ActionButtonWidget(
            x = c.x + 14 + row1W,
            y = btnY,
            width = row1W,
            height = 18,
            label = if (hasUnreadChangelog) tr("bazaar_flipper.about.whats_new_unread") else tr("bazaar_flipper.about.whats_new"),
            variant = if (hasUnreadChangelog) ButtonVariant.PRIMARY else ButtonVariant.SECONDARY,
            tooltip = "View release notes for Bazaar Flipper v${BazaarFlipperClient.modVersion} and prior versions (/bzflip changelog)",
        ) {
            reopeningViaChildScreen = true
            minecraft.gui.setScreen(
                ChangelogScreen(
                    parent = this,
                    currentVersion = BazaarFlipperClient.modVersion,
                    paletteProvider = ::palette,
                    cornerStyle = cornerStyle(),
                    reducedMotion = reducedMotion(),
                    onMarkSeen = {
                        BazaarClientController.markChangelogSeenNow()
                    },
                ),
            )
        }
        openConfigFolderButton = ActionButtonWidget(
            x = c.x + 8,
            y = btnY + 22,
            width = row2W,
            height = 18,
            label = tr("bazaar_flipper.about.open_config_folder"),
            variant = ButtonVariant.SECONDARY,
            tooltip = "Open the bazaar_flipper config and logs folder",
        ) {
            McGuiCompat.openPath(configDir)
        }
        copyDebugInfoButton = ActionButtonWidget(
            x = c.x + 13 + row2W,
            y = btnY + 22,
            width = row2W,
            height = 18,
            label = tr("bazaar_flipper.about.copy_debug_info"),
            variant = ButtonVariant.SECONDARY,
            tooltip = "Copy redacted version and runtime diagnostics to your clipboard",
        ) {
            val cfg = session.currentConfig
            val mcVer = FabricLoader.getInstance().getModContainer("minecraft")
                .map { it.metadata.version.friendlyString }.orElse("26.3")
            val loaderVer = FabricLoader.getInstance().getModContainer("fabricloader")
                .map { it.metadata.version.friendlyString }.orElse("unknown")
            val info = AboutDebugInfo.build(
                DebugInfoInput(
                    modVersion = BazaarFlipperClient.modVersion,
                    minecraftVersion = mcVer,
                    loaderVersion = loaderVer,
                    javaVersion = System.getProperty("java.version") ?: "25",
                    schemaVersion = cfg.schemaVersion,
                    marketSourceMode = cfg.dataSource.marketSourceMode,
                    navigationMode = cfg.orders.bazaarNavigationMode,
                    taxTier = cfg.general.bazaarFlipperUpgrade,
                    themeId = cfg.appearance.themeId,
                    maxActiveOrders = cfg.orders.maxActiveOrders,
                    bazaarQuoteCount = BazaarClientController.bazaarCount(),
                    passingFlipCount = previewAnalysis?.knownPassedCount ?: 0,
                    hasCoflnetToken = cfg.dataSource.coflnetSessionToken.isNotBlank(),
                    hasApiKey = cfg.dataSource.apiKey.isNotBlank(),
                    hasDiscordWebhook = BazaarClientController.secretsStore.hasDiscordWebhook(),
                    sensitiveValues = listOfNotNull(
                        minecraft.user?.name,
                        cfg.dataSource.coflnetSessionToken,
                        cfg.dataSource.apiKey,
                        BazaarClientController.secretsStore.discordWebhookUrl(),
                        configDir.toString(),
                    ),
                ),
            )
            McGuiCompat.setClipboard(info)
            aboutCopyNotice = tr("bazaar_flipper.about.debug_copied")
        }
        viewRiskAgreementButton = ActionButtonWidget(
            x = c.x + 18 + row2W * 2,
            y = btnY + 22,
            width = row2W,
            height = 18,
            label = tr("bazaar_flipper.about.view_risk_agreement"),
            variant = ButtonVariant.SECONDARY,
            tooltip = "Review the Disclaimer & Risk Agreement acceptance status",
        ) {
            val liveCfg = BazaarFlipperClient.appConfig
            reopeningViaChildScreen = true
            minecraft.gui.setScreen(
                RiskAgreementScreen(
                    parent = this,
                    alreadyAccepted = RiskAgreement.isAccepted(liveCfg),
                    statusText = RiskAgreement.formatAcceptedStatus(liveCfg),
                    pendingActionLabel = null,
                    paletteProvider = ::palette,
                    cornerStyle = cornerStyle(),
                    reducedMotion = reducedMotion(),
                    onAccept = { BazaarClientController.acceptRiskAgreementNow() },
                    onDecline = { BazaarClientController.declineRiskAgreementNow() },
                ),
            )
        }
    }

    private fun formatResetProfitButtonLabel(): String {
        val profitSnap = BazaarClientController.profitLedger.snapshot(session.currentConfig.orders.dailyBazaarLimitCoins)
        return "${tr("bazaar_flipper.settings.reset_profit")} (${BazaarClientController.formatSignedCompact(profitSnap.sessionRealizedProfit)} · ${FlipHudOverlay.formatDuration(profitSnap.activeRunSeconds)})"
    }

    private fun addResetProfitActionRow(c: LayoutRect, listTop: Int, cursorY: Int): Int {
        val resetLabel = formatResetProfitButtonLabel()
        val resetProfitBtn = ActionButtonWidget(
            x = c.x + 8,
            y = listTop + cursorY + 4,
            width = (c.width - 20).coerceIn(140, 240),
            height = 18,
            label = resetLabel,
            variant = ButtonVariant.SECONDARY,
            tooltip = "Resets session profit, HUD sparkline, and runtime timer while keeping open positions & daily limit (/bzflip profit reset)",
        ) {
            openModal(ConfirmModalKind.RESET_PROFIT)
        }
        listRows.add(ListRow.ExtraActionRow(resetLabel, resetProfitBtn, listTop + cursorY, 26, dynamicTag = "reset_profit"))
        rowRelativeY.add(cursorY)
        return cursorY + 26
    }

    private fun rebuildRows() {
        if (activeCategory !in visibleCategories()) {
            activeCategory = SettingCategory.GENERAL
        }
        listRows.clear()
        rowRelativeY.clear()
        disableFlipInput = null
        webhookUrlInput = null

        val c = layout.center
        listTop = c.y + 26
        listBottom = c.bottom - 4

        val searching = searchQuery.isNotBlank() && activeCategory != SettingCategory.LIVE_FLIPS
        val specs = if (searching) {
            session.search(searchQuery, ::tr)
        } else if (activeCategory == SettingCategory.ABOUT || activeCategory == SettingCategory.LIVE_FLIPS) {
            emptyList()
        } else {
            session.visibleSpecs(activeCategory)
        }

        if (selectedSpecId == null || specs.none { it.id == selectedSpecId }) {
            selectedSpecId = specs.firstOrNull()?.id
        }

        val baseRowH = rowHeightForDensity()
        var cursorY = 4

        // First-run 10-second Quick Setup banner for fresh installs until settings are saved once
        if (!searching && activeCategory == SettingCategory.GENERAL && !session.currentConfig.general.quickSetupShown) {
            listRows.add(
                ListRow.InfoLineRow(
                    "Quick Setup: 1) Pick Profit Preset  2) Pick Tax Tier  3) Click Start (G)",
                    listTop + cursorY,
                    18,
                ),
            )
            rowRelativeY.add(cursorY)
            cursorY += 20
        }

        // Quick Controls bar (Start/Stop, Pause/Resume, Sell-Off) at top of Quick Start
        if (!searching && activeCategory == SettingCategory.GENERAL) {
            val running = BazaarClientController.automation.isRunning()
            val paused = BazaarClientController.isPaused()
            val gap = 4
            val btnW = ((c.width - 16 - gap * 2) / 3).coerceAtLeast(48)
            val startBtn = ActionButtonWidget(
                x = c.x + 8,
                y = listTop + cursorY + 3,
                width = btnW,
                height = 18,
                label = if (running) "Stop (G)" else "Start (G)",
                variant = if (running) ButtonVariant.DANGER else ButtonVariant.PRIMARY,
            ) {
                val nowRunning = BazaarClientController.automation.isRunning()
                if (nowRunning) {
                    BazaarClientController.startOrStopFlippingFromUi()
                    rebuildRows()
                } else {
                    // Save dirty edits & mark quickSetupShown before closing screen & launching /bz so settings are never lost!
                    val needsCommit = session.isDirty || !session.currentConfig.general.quickSetupShown
                    val committed = session.commit().let { cfg ->
                        if (cfg.general.quickSetupShown) cfg else cfg.copy(general = cfg.general.copy(quickSetupShown = true))
                    }
                    closeHandled = true
                    if (needsCommit) {
                        onCommit(committed)
                    }
                    onClose()
                    BazaarClientController.startOrStopFlippingFromUi()
                }
            }
            val pauseBtn = ActionButtonWidget(
                x = c.x + 8 + btnW + gap,
                y = listTop + cursorY + 3,
                width = btnW,
                height = 18,
                label = if (paused) "Resume (P)" else "Pause (P)",
                variant = ButtonVariant.SECONDARY,
                enabled = running,
            ) {
                if (BazaarClientController.automation.isRunning()) {
                    BazaarClientController.togglePauseFromUi()
                }
                rebuildRows()
            }
            val sellOffBtn = ActionButtonWidget(
                x = c.x + 8 + (btnW + gap) * 2,
                y = listTop + cursorY + 3,
                width = btnW,
                height = 18,
                label = "Finish Selling",
                variant = ButtonVariant.SECONDARY,
                tooltip = "Unlist all BUY orders and keep relisting & claiming open SELL offers until all coins return to your purse",
            ) {
                val needsCommit = session.isDirty || !session.currentConfig.general.quickSetupShown
                val committed = session.commit().let { cfg ->
                    if (cfg.general.quickSetupShown) cfg else cfg.copy(general = cfg.general.copy(quickSetupShown = true))
                }
                closeHandled = true
                if (needsCommit) {
                    onCommit(committed)
                }
                onClose()
                BazaarClientController.startSellOffFromUi(ignoreStopLoss = false)
            }
            listRows.add(ListRow.QuickControlsRow(startBtn, pauseBtn, sellOffBtn, listTop + cursorY, 24))
            rowRelativeY.add(cursorY)
            cursorY += 26

            val noRenderActive = NoRenderController.isRequested()
            val noRenderRunning = com.bazaarflipper.client.NoRenderStateMachine.isClientRunningForNoRender(
                BazaarClientController.automation.mode,
                BazaarClientController.isPaused(),
            )
            val noRenderLabel = when {
                !noRenderActive -> "No-Render AFK: OFF"
                noRenderRunning -> "No-Render AFK: ON"
                else -> "No-Render AFK: ON (Idle)"
            }
            val noRenderBtn = ActionButtonWidget(
                x = c.x + 8,
                y = listTop + cursorY + 4,
                width = (c.width - 20).coerceIn(120, 210),
                height = 18,
                label = noRenderLabel,
                variant = if (noRenderActive) ButtonVariant.PRIMARY else ButtonVariant.SECONDARY,
                tooltip = "Toggle Low-Power No-Render mode (only activates while flipping is running; suppresses 3D world & particles to save GPU/CPU/RAM; also /bzflip norender)",
            ) {
                BazaarClientController.setNoRenderFromUi(!NoRenderController.isRequested())
                rebuildRows()
            }
            listRows.add(ListRow.ExtraActionRow("No-Render AFK Mode", noRenderBtn, listTop + cursorY, 26))
            rowRelativeY.add(cursorY)
            cursorY += 26

            cursorY = addResetProfitActionRow(c, listTop, cursorY)
        }

        // Persistent 1-line slot headroom status/warning under Quick Start (updates in-place with zero focus loss)
        if (!searching && activeCategory == SettingCategory.GENERAL) {
            val (statusText, isWarn) = slotHeadroomStatusLine(session.currentConfig)
            listRows.add(
                ListRow.InfoLineRow(
                    text = statusText,
                    y = listTop + cursorY,
                    height = 18,
                    isWarning = isWarn,
                    dynamicTag = "sell_headroom",
                ),
            )
            rowRelativeY.add(cursorY)
            cursorY += 20
        }

        // Finding #5: Surface a clear hint in Simple Mode when hidden Developer Mode filter overrides are active
        if (!searching && activeCategory == SettingCategory.GENERAL && !session.currentConfig.general.developerMode) {
            val hiddenOverrides = countHiddenDeveloperOverrides(session.currentConfig)
            if (hiddenOverrides > 0) {
                listRows.add(
                    ListRow.InfoLineRow(
                        "Note: $hiddenOverrides custom Developer Mode setting(s) active (enable Developer Mode to inspect).",
                        listTop + cursorY,
                        18,
                    ),
                )
                rowRelativeY.add(cursorY)
                cursorY += 20
            }
        }

        // Quick "Edit HUD Layout..." action inside HUD category
        if (!searching && activeCategory == SettingCategory.HUD) {
            val hudBtn = ActionButtonWidget(
                x = c.x + 8,
                y = listTop + cursorY + 4,
                width = (c.width - 20).coerceIn(96, 176),
                height = 18,
                label = tr("bazaar_flipper.settings.edit_hud_layout"),
                variant = ButtonVariant.PRIMARY,
            ) {
                openHudEditor()
            }
            listRows.add(ListRow.ExtraActionRow(tr("bazaar_flipper.settings.edit_hud_layout"), hudBtn, listTop + cursorY, 26))
            rowRelativeY.add(cursorY)
            cursorY += 26

            cursorY = addResetProfitActionRow(c, listTop, cursorY)
        }

        // Quick Theme selector + Theme Editor button at top of Appearance category
        if (!searching && activeCategory == SettingCategory.APPEARANCE) {
            val themes = themeManager.allThemes()
            val currentTheme = themeManager.byId(session.currentConfig.appearance.themeId) ?: themes.first()
            val ctrlW = (c.width * 0.44).toInt().coerceIn(88, 146)
            val ctrlX = c.right - 10 - ctrlW
            val picker = DropdownWidget(
                x = ctrlX,
                y = listTop + cursorY + 4,
                width = ctrlW,
                height = 18,
                options = themes.map { it.id },
                selected = currentTheme.id,
                labelOf = { id -> themeManager.byId(id)?.name ?: id },
                narrationLabel = tr("bazaar_flipper.theme_editor.themes"),
            ) { id ->
                val linkedImg = themeManager.byId(id)?.backgroundImage.orEmpty()
                val curApp = session.currentConfig.appearance
                if (FlashbangEffect.shouldTrigger(id, curApp.flashbangPrankEnabled, curApp.reduceMotion)) {
                    FlashbangEffect.trigger()
                }
                session.apply { cfg ->
                    val nextImg = if (linkedImg.isNotBlank()) linkedImg else cfg.appearance.themeImageFile
                    cfg.copy(appearance = cfg.appearance.copy(themeId = id, themeImageFile = nextImg))
                }
                syncChromeEnabled()
                rebuildRows()
            }
            val editBtn = ActionButtonWidget(
                x = c.x + 8,
                y = listTop + cursorY + 4,
                width = (ctrlX - c.x - 14).coerceIn(72, 132),
                height = 18,
                label = tr("bazaar_flipper.settings.open_theme_editor"),
                variant = ButtonVariant.PRIMARY,
            ) {
                openThemeEditor()
            }
            listRows.add(ListRow.ExtraActionRow(tr("bazaar_flipper.settings.open_theme_editor"), editBtn, listTop + cursorY, 26))
            rowRelativeY.add(cursorY)
            cursorY += 26

            // Embed quick theme dropdown row cleanly
            val themeSpec = SettingRegistry.byId("appearance.themeId")
            if (themeSpec != null) {
                val resetBtn = makeResetButton(c.right - 26, listTop + cursorY + 4, themeSpec)
                picker.x = (resetBtn.x - 4 - ctrlW).coerceAtLeast(c.x + 90)
                listRows.add(
                    ListRow.SettingRow(
                        spec = themeSpec,
                        y = listTop + cursorY,
                        height = baseRowH,
                        widget = picker,
                        resetButton = resetBtn,
                        enabled = true,
                        disabledReason = null,
                        keyMapping = null,
                    ),
                )
                rowRelativeY.add(cursorY)
                cursorY += baseRowH
            }
        }

        val grouped = specs.groupBy { if (searching) it.category.id else it.group }
        for ((groupKey, items) in grouped) {
            val headerLabel = if (searching) {
                val cat = SettingCategory.entries.firstOrNull { it.id == groupKey }
                cat?.let { tr(it.titleKey) } ?: formatGroupLabel(groupKey)
            } else {
                formatGroupLabel(groupKey)
            }
            val collapsed = !searching && (groupKey in collapsedGroups)
            val headerH = 20
            listRows.add(ListRow.GroupHeader(groupKey, headerLabel, collapsed, listTop + cursorY, headerH))
            rowRelativeY.add(cursorY)
            cursorY += headerH

            if (collapsed) continue

            if (!searching && activeCategory == SettingCategory.APPEARANCE && groupKey == "font") {
                val fPad = 8
                val gap = 4
                val availW = (c.width - fPad * 2 - gap).coerceAtLeast(120)
                val openW = (availW * 0.56).toInt().coerceAtLeast(64)
                val refreshW = (availW - openW).coerceAtLeast(52)
                val rowY = listTop + cursorY
                val openFontsBtn = ActionButtonWidget(
                    x = c.x + fPad,
                    y = rowY + 4,
                    width = openW,
                    height = 18,
                    label = tr("bazaar_flipper.appearance.open_fonts_folder"),
                    variant = ButtonVariant.SECONDARY,
                ) {
                    val dir = ClientFontManager.ensureFontsDir(configDir)
                    try {
                        McGuiCompat.openPath(dir)
                    } catch (_: Exception) {
                        // Ignore on headless environments
                    }
                }
                val refreshFontsBtn = ActionButtonWidget(
                    x = c.x + fPad + openW + gap,
                    y = rowY + 4,
                    width = refreshW,
                    height = 18,
                    label = tr("bazaar_flipper.appearance.refresh_fonts"),
                    variant = ButtonVariant.SECONDARY,
                ) {
                    ClientFontManager.invalidate()
                    rebuildRows()
                }
                listRows.add(ListRow.ButtonBarRow(listOf(openFontsBtn, refreshFontsBtn), rowY, 26))
                rowRelativeY.add(cursorY)
                cursorY += 26

                val customFonts = ClientFontCatalog.listFontFiles(ClientFontManager.fontsDir(configDir))
                val fontErr = ClientFontManager.lastError()
                val fontInfo = when {
                    !fontErr.isNullOrBlank() -> fontErr to true
                    customFonts.isEmpty() -> tr("bazaar_flipper.appearance.font_empty_hint") to false
                    else -> null
                }
                if (fontInfo != null) {
                    listRows.add(ListRow.InfoLineRow(fontInfo.first, listTop + cursorY, 16, isWarning = fontInfo.second))
                    rowRelativeY.add(cursorY)
                    cursorY += 16
                }
            }

            if (!searching && activeCategory == SettingCategory.APPEARANCE && groupKey == "theme_image") {
                val imgPad = 8
                val gap = 4
                val availW = (c.width - imgPad * 2 - gap * 2).coerceAtLeast(150)
                val openW = (availW * 0.36).toInt().coerceAtLeast(54)
                val refreshW = (availW * 0.24).toInt().coerceAtLeast(42)
                val matchW = (availW - openW - refreshW).coerceAtLeast(54)
                val rowY = listTop + cursorY
                val selectedImg = session.currentConfig.appearance.themeImageFile
                val openBtn = ActionButtonWidget(
                    x = c.x + imgPad,
                    y = rowY + 4,
                    width = openW,
                    height = 18,
                    label = tr("bazaar_flipper.appearance.open_images_folder"),
                    variant = ButtonVariant.SECONDARY,
                ) {
                    val dir = ThemeImageManager.ensureImagesDir(configDir)
                    try {
                        McGuiCompat.openPath(dir)
                    } catch (_: Exception) {
                        // Ignore OS desktop-open errors on headless environments
                    }
                }
                val refreshBtn = ActionButtonWidget(
                    x = c.x + imgPad + openW + gap,
                    y = rowY + 4,
                    width = refreshW,
                    height = 18,
                    label = tr("bazaar_flipper.appearance.refresh_images"),
                    variant = ButtonVariant.SECONDARY,
                ) {
                    ThemeImageManager.invalidate()
                    themeImageStatusText = ""
                    themeImageStatusIsError = false
                    rebuildRows()
                }
                val autoMatchBtn = ActionButtonWidget(
                    x = c.x + imgPad + openW + refreshW + gap * 2,
                    y = rowY + 4,
                    width = matchW,
                    height = 18,
                    label = tr("bazaar_flipper.appearance.auto_match_colors"),
                    variant = ButtonVariant.PRIMARY,
                    enabled = selectedImg.isNotBlank(),
                    disabledReason = tr("bazaar_flipper.setting.reason.no_theme_image"),
                ) {
                    autoMatchThemeFromSelectedImage()
                }
                listRows.add(ListRow.ButtonBarRow(listOf(openBtn, refreshBtn, autoMatchBtn), rowY, 26))
                rowRelativeY.add(cursorY)
                cursorY += 26

                val availableImages = ThemeImageManager.listAvailableImages(configDir)
                val loadErr = ThemeImageManager.lastError()
                val infoMsg = when {
                    themeImageStatusText.isNotBlank() -> themeImageStatusText to themeImageStatusIsError
                    !loadErr.isNullOrBlank() && selectedImg.isNotBlank() -> loadErr to true
                    availableImages.isEmpty() -> tr("bazaar_flipper.appearance.image_empty_hint") to false
                    else -> null
                }
                if (infoMsg != null) {
                    listRows.add(ListRow.InfoLineRow(infoMsg.first, listTop + cursorY, 16, isWarning = infoMsg.second))
                    rowRelativeY.add(cursorY)
                    cursorY += 16
                }
            }

            for (spec in items) {
                if (!searching && activeCategory == SettingCategory.APPEARANCE && spec.id == "appearance.themeId") {
                    continue
                }
                val enabled = spec.enabledWhen(session.currentConfig)
                val disabledReason = if (!enabled) spec.disabledReasonKey?.let(::tr) else null
                val rowH = if (disabledReason != null) baseRowH + 10 else baseRowH
                val resetBtn = makeResetButton(c.right - 26, listTop + cursorY + 5, spec)
                val ctrlW = (c.width * 0.40).toInt().coerceIn(82, 138)
                val ctrlX = (resetBtn.x - 6 - ctrlW).coerceAtLeast(c.x + 88)
                val ctrlY = listTop + cursorY + (baseRowH - 18) / 2
                val (widget, keyMapping) = createWidgetForSpec(spec, ctrlX, ctrlY, ctrlW, enabled, disabledReason)
                listRows.add(
                    ListRow.SettingRow(
                        spec = spec,
                        y = listTop + cursorY,
                        height = rowH,
                        widget = widget,
                        resetButton = resetBtn,
                        enabled = enabled,
                        disabledReason = disabledReason,
                        keyMapping = keyMapping,
                    ),
                )
                rowRelativeY.add(cursorY)
                cursorY += rowH
            }
            cursorY += 4
        }

        // Always-visible Discord Webhook Secret URL editor under Orders & Profit (stored in secrets.json)
        if (!searching && activeCategory == SettingCategory.ORDERS_AND_PROFIT) {
            val sectionKey = "discord_webhook_secret"
            val collapsed = sectionKey in collapsedGroups
            listRows.add(ListRow.GroupHeader(sectionKey, tr("bazaar_flipper.webhook.title"), collapsed, listTop + cursorY, 20))
            rowRelativeY.add(cursorY)
            cursorY += 20

            if (!collapsed) {
                val clearW = 42
                val testW = 38
                val saveW = 40
                val clearX = c.right - 10 - clearW
                val testX = clearX - 4 - testW
                val saveX = testX - 4 - saveW
                val inputW = (saveX - 4 - (c.x + 8)).coerceAtLeast(60)
                val input = ValidatedTextWidget(
                    x = c.x + 8,
                    y = listTop + cursorY + 4,
                    width = inputW,
                    height = 18,
                    value = webhookUrlDraft,
                    placeholder = tr("bazaar_flipper.webhook.placeholder"),
                    maxLength = 300,
                    secret = true,
                    narrationLabel = tr("bazaar_flipper.webhook.title"),
                ) { next ->
                    webhookUrlDraft = next
                }
                val saveBtn = ActionButtonWidget(
                    x = saveX,
                    y = listTop + cursorY + 4,
                    width = saveW,
                    height = 18,
                    label = tr("bazaar_flipper.webhook.save"),
                    variant = ButtonVariant.PRIMARY,
                ) {
                    val err = BazaarClientController.secretsStore.setDiscordWebhookUrl(webhookUrlDraft)
                    webhookStatusNotice = err ?: tr("bazaar_flipper.webhook.saved")
                    if (err == null) {
                        webhookUrlDraft = BazaarClientController.secretsStore.discordWebhookUrl()
                    }
                    rebuildRows()
                }
                val testBtn = ActionButtonWidget(
                    x = testX,
                    y = listTop + cursorY + 4,
                    width = testW,
                    height = 18,
                    label = tr("bazaar_flipper.webhook.test"),
                    variant = ButtonVariant.SECONDARY,
                    enabled = BazaarClientController.secretsStore.hasDiscordWebhook(),
                ) {
                    webhookStatusNotice = "Sending test webhook..."
                    BazaarClientController.discordWebhook.sendTestWebhook { _, msg ->
                        webhookStatusNotice = msg
                        webhookNoticeDirty = true
                    }
                    rebuildRows()
                }
                val clearBtn = ActionButtonWidget(
                    x = clearX,
                    y = listTop + cursorY + 4,
                    width = clearW,
                    height = 18,
                    label = tr("bazaar_flipper.webhook.clear"),
                    variant = ButtonVariant.DANGER,
                    enabled = BazaarClientController.secretsStore.hasDiscordWebhook() || webhookUrlDraft.isNotBlank(),
                ) {
                    val err = BazaarClientController.secretsStore.clearDiscordWebhookUrl()
                    if (err != null) {
                        webhookStatusNotice = err
                    } else {
                        webhookUrlDraft = ""
                        webhookStatusNotice = tr("bazaar_flipper.webhook.cleared")
                    }
                    rebuildRows()
                }
                webhookUrlInput = input
                listRows.add(ListRow.WebhookControlsRow(input, saveBtn, testBtn, clearBtn, listTop + cursorY, 26))
                rowRelativeY.add(cursorY)
                cursorY += 26

                val statusText = webhookStatusNotice.ifBlank {
                    if (BazaarClientController.secretsStore.hasDiscordWebhook()) {
                        "Configured: ${com.bazaarflipper.config.storage.SecretsStore.maskWebhookUrl(BazaarClientController.secretsStore.discordWebhookUrl())}"
                    } else {
                        "No webhook configured (stored privately in secrets.json)."
                    }
                }
                listRows.add(ListRow.InfoLineRow(statusText, listTop + cursorY, 18))
                rowRelativeY.add(cursorY)
                cursorY += 18
            }

            // Multi-Day P&L summary & 1-click CSV Export section under Orders & Profit
            val analyticsKey = "profit_analytics_csv"
            val analyticsCollapsed = analyticsKey in collapsedGroups
            listRows.add(ListRow.GroupHeader(analyticsKey, tr("bazaar_flipper.analytics.title"), analyticsCollapsed, listTop + cursorY, 20))
            rowRelativeY.add(cursorY)
            cursorY += 20
            if (!analyticsCollapsed) {
                val totals = BazaarClientController.profitLedger.multiDayTotals()
                val summaryLine = "Today ${BazaarClientController.formatSignedCompact(totals.todayProfit)} · 7d ${BazaarClientController.formatSignedCompact(totals.last7dProfit)} · All ${BazaarClientController.formatSignedCompact(totals.allTimeProfit)}"
                val exportW = 72
                val exportBtn = ActionButtonWidget(
                    x = c.right - 10 - exportW,
                    y = listTop + cursorY + 2,
                    width = exportW,
                    height = 18,
                    label = tr("bazaar_flipper.analytics.export_csv"),
                    variant = ButtonVariant.PRIMARY,
                ) {
                    BazaarClientController.exportProfitCsvNow()
                        .onSuccess { res ->
                            csvExportNotice = "Exported ${res.tradeRowCount} trades & ${res.dailyRowCount} days -> exports/${res.tradesPath.fileName}"
                        }
                        .onFailure { ex ->
                            csvExportNotice = "CSV export failed: ${ex.message}"
                        }
                    rebuildRows()
                }
                listRows.add(ListRow.ActionInfoRow(summaryLine, exportBtn, listTop + cursorY, 22))
                rowRelativeY.add(cursorY)
                cursorY += 22
                if (csvExportNotice.isNotBlank()) {
                    listRows.add(ListRow.InfoLineRow(csvExportNotice, listTop + cursorY, 18))
                    rowRelativeY.add(cursorY)
                    cursorY += 18
                }
            }
        }

        // Always-visible Quarantined Items & Disabled Flips sections under Flip Finder
        if (!searching && activeCategory == SettingCategory.FLIP_FINDER) {
            val quarKey = "quarantined_items"
            val quarCollapsed = quarKey in collapsedGroups
            val quarantined = BazaarClientController.automation.orderTracker.activeQuarantinedItems()
            val quarHeader = "${tr("bazaar_flipper.quarantine.title")} (${quarantined.size})"
            listRows.add(ListRow.GroupHeader(quarKey, quarHeader, quarCollapsed, listTop + cursorY, 20))
            rowRelativeY.add(cursorY)
            cursorY += 20

            if (!quarCollapsed) {
                if (quarantined.isEmpty()) {
                    listRows.add(ListRow.InfoLineRow(tr("bazaar_flipper.quarantine.empty"), listTop + cursorY, 18))
                    rowRelativeY.add(cursorY)
                    cursorY += 18
                } else {
                    for (q in quarantined) {
                        val blW = 54
                        val relW = 48
                        val blX = c.right - 10 - blW
                        val relX = blX - 4 - relW
                        val mins = q.remainingSeconds / 60L
                        val secs = q.remainingSeconds % 60L
                        val rowLabel = "${q.displayName} (${mins}m ${secs}s · ${q.reason})"
                        val releaseBtn = ActionButtonWidget(
                            x = relX,
                            y = listTop + cursorY + 2,
                            width = relW,
                            height = 18,
                            label = tr("bazaar_flipper.quarantine.unquarantine"),
                            variant = ButtonVariant.SECONDARY,
                        ) {
                            BazaarClientController.automation.orderTracker.unquarantineItem(q.itemId)
                            BazaarClientController.recomputeAnalysis()
                            refreshPreviewAnalysis()
                            rebuildRows()
                        }
                        val blacklistBtn = ActionButtonWidget(
                            x = blX,
                            y = listTop + cursorY + 2,
                            width = blW,
                            height = 18,
                            label = tr("bazaar_flipper.quarantine.blacklist"),
                            variant = ButtonVariant.DANGER,
                        ) {
                            // Keep active quarantine intact so Cancel/Undo in Settings never leaves the item unguarded.
                            session.apply { cfg ->
                                cfg.copy(filters = cfg.filters.copy(blacklist = cfg.filters.blacklist + q.itemId))
                            }
                            refreshPreviewAnalysis()
                            rebuildRows()
                            syncChromeEnabled()
                        }
                        listRows.add(ListRow.QuarantinedItemRow(rowLabel, releaseBtn, blacklistBtn, listTop + cursorY, 22))
                        rowRelativeY.add(cursorY)
                        cursorY += 22
                    }
                }
                cursorY += 4
            }

            val sectionKey = "disabled_flips"
            val collapsed = sectionKey in collapsedGroups
            listRows.add(ListRow.GroupHeader(sectionKey, tr("bazaar_flipper.disabled_flips.title"), collapsed, listTop + cursorY, 20))
            rowRelativeY.add(cursorY)
            cursorY += 20

            if (!collapsed) {
                val blacklist = session.currentConfig.filters.blacklist.toList().sorted()
                val clearW = 56
                val addW = 48
                val clearX = c.right - 10 - clearW
                val addX = clearX - 4 - addW
                val inputW = (addX - 4 - (c.x + 8)).coerceAtLeast(60)
                val input = ValidatedTextWidget(
                    x = c.x + 8,
                    y = listTop + cursorY + 4,
                    width = inputW,
                    height = 18,
                    value = disableFlipDraft,
                    placeholder = tr("bazaar_flipper.disabled_flips.placeholder"),
                    maxLength = 64,
                    narrationLabel = tr("bazaar_flipper.disabled_flips.title"),
                ) { next ->
                    disableFlipDraft = next
                }
                val addBtn = ActionButtonWidget(
                    x = addX,
                    y = listTop + cursorY + 4,
                    width = addW,
                    height = 18,
                    label = tr("bazaar_flipper.disabled_flips.disable"),
                    variant = ButtonVariant.SECONDARY,
                ) {
                    disableFlipFromDraft()
                }
                val clearBtn = ActionButtonWidget(
                    x = clearX,
                    y = listTop + cursorY + 4,
                    width = clearW,
                    height = 18,
                    label = tr("bazaar_flipper.disabled_flips.clear_all"),
                    variant = ButtonVariant.DANGER,
                    enabled = blacklist.isNotEmpty(),
                ) {
                    session.apply { cfg ->
                        cfg.copy(filters = cfg.filters.copy(blacklist = emptySet()))
                    }
                    refreshPreviewAnalysis()
                    rebuildRows()
                    syncChromeEnabled()
                }
                disableFlipInput = input
                listRows.add(ListRow.DisabledFlipsInputRow(input, addBtn, clearBtn, listTop + cursorY, 26))
                rowRelativeY.add(cursorY)
                cursorY += 26

                if (blacklist.isEmpty()) {
                    listRows.add(ListRow.InfoLineRow(tr("bazaar_flipper.disabled_flips.empty"), listTop + cursorY, 18))
                    rowRelativeY.add(cursorY)
                    cursorY += 18
                } else {
                    for (itemId in blacklist) {
                        val enableW = 48
                        val enableBtn = ActionButtonWidget(
                            x = c.right - 10 - enableW,
                            y = listTop + cursorY + 2,
                            width = enableW,
                            height = 18,
                            label = tr("bazaar_flipper.disabled_flips.enable"),
                            variant = ButtonVariant.SECONDARY,
                        ) {
                            val norm = GuiBazaarMarketSource.normalizeItemId(itemId)
                            session.apply { cfg ->
                                val nextBl = cfg.filters.blacklist.filterTo(LinkedHashSet()) {
                                    it != itemId && GuiBazaarMarketSource.normalizeItemId(it) != norm
                                }
                                cfg.copy(filters = cfg.filters.copy(blacklist = nextBl))
                            }
                            refreshPreviewAnalysis()
                            rebuildRows()
                            syncChromeEnabled()
                        }
                        listRows.add(ListRow.DisabledFlipChipRow(itemId, enableBtn, listTop + cursorY, 22))
                        rowRelativeY.add(cursorY)
                        cursorY += 22
                    }
                }
                cursorY += 4
            }
        }

        contentHeight = cursorY
        val viewH = (listBottom - listTop).coerceAtLeast(1)
        maxScroll = (contentHeight - viewH).coerceAtLeast(0)
        scrollOffset = scrollOffset.coerceIn(0, maxScroll)
        lastScrollOffset = scrollOffset
        updateScrollPositions()
        syncChromeEnabled()
    }

    private fun updateScrollPositions() {
        listRows.forEachIndexed { idx, row ->
            val newY = listTop + rowRelativeY[idx] - scrollOffset
            when (row) {
                is ListRow.GroupHeader -> row.y = newY
                is ListRow.ExtraActionRow -> {
                    row.y = newY
                    row.button.y = newY + 4
                }
                is ListRow.QuickControlsRow -> {
                    row.y = newY
                    row.startStopBtn.y = newY + 3
                    row.pauseBtn.y = newY + 3
                    row.sellOffBtn.y = newY + 3
                }
                is ListRow.ButtonBarRow -> {
                    row.y = newY
                    for (btn in row.buttons) {
                        btn.y = newY + 4
                    }
                }
                is ListRow.DisabledFlipsInputRow -> {
                    row.y = newY
                    row.input.y = newY + 4
                    row.disableButton.y = newY + 4
                    row.clearButton.y = newY + 4
                }
                is ListRow.WebhookControlsRow -> {
                    row.y = newY
                    row.input.y = newY + 4
                    row.saveButton.y = newY + 4
                    row.testButton.y = newY + 4
                    row.clearButton.y = newY + 4
                }
                is ListRow.DisabledFlipChipRow -> {
                    row.y = newY
                    row.enableButton.y = newY + 2
                }
                is ListRow.QuarantinedItemRow -> {
                    row.y = newY
                    row.releaseButton.y = newY + 2
                    row.blacklistButton.y = newY + 2
                }
                is ListRow.ActionInfoRow -> {
                    row.y = newY
                    row.actionButton.y = newY + 2
                }
                is ListRow.InfoLineRow -> row.y = newY
                is ListRow.SettingRow -> {
                    row.y = newY
                    val baseRowH = rowHeightForDensity()
                    row.widget.y = newY + (baseRowH - 18) / 2
                    row.resetButton.y = newY + (baseRowH - 18) / 2
                }
            }
        }
    }

    private fun makeResetButton(x: Int, y: Int, spec: SettingSpec<*>): ActionButtonWidget {
        val modified = session.isModifiedFromDefault(spec)
        return ActionButtonWidget(
            x = x,
            y = y,
            width = 18,
            height = 18,
            label = "↺",
            variant = ButtonVariant.GHOST,
            tooltip = tr("bazaar_flipper.settings.reset_setting"),
            enabled = modified,
        ) {
            resetSpecGeneric(spec)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun createWidgetForSpec(
        spec: SettingSpec<*>,
        x: Int,
        y: Int,
        width: Int,
        enabled: Boolean,
        disabledReason: String?,
    ): Pair<UiWidget, KeyMapping?> {
        val cfg = session.currentConfig
        val name = tr(spec.nameKey)
        val desc = tr(spec.descriptionKey)
        return when (val type = spec.type) {
            SettingType.BoolType -> {
                val boolSpec = spec as SettingSpec<Boolean>
                ToggleWidget(
                    x = x + width - 34,
                    y = y,
                    width = 34,
                    height = 18,
                    value = boolSpec.getter(cfg),
                    narrationLabel = name,
                    tooltip = desc,
                    enabled = enabled,
                    disabledReason = disabledReason,
                ) { next ->
                    session.setValue(boolSpec, next)
                    refreshPreviewAnalysis()
                    rebuildRows()
                } to null
            }
            is SettingType.IntRange -> {
                val intSpec = spec as SettingSpec<Int>
                SliderInputWidget(
                    x = x,
                    y = y,
                    width = width,
                    height = 18,
                    min = type.min.toDouble(),
                    max = type.max.toDouble(),
                    step = type.step.toDouble(),
                    value = intSpec.getter(cfg).toDouble(),
                    decimals = 0,
                    narrationLabel = name,
                    tooltip = desc,
                    enabled = enabled,
                    disabledReason = disabledReason,
                ) { next ->
                    session.setValue(intSpec, next.roundToInt().coerceIn(type.min, type.max))
                    refreshPreviewAnalysis()
                    updateDynamicSlotHeadroomRow()
                    syncChromeEnabled()
                } to null
            }
            is SettingType.LongRange -> {
                val longSpec = spec as SettingSpec<Long>
                SliderInputWidget(
                    x = x,
                    y = y,
                    width = width,
                    height = 18,
                    min = type.min.toDouble(),
                    max = type.max.toDouble(),
                    step = type.step.toDouble(),
                    value = longSpec.getter(cfg).toDouble(),
                    decimals = 0,
                    narrationLabel = name,
                    tooltip = desc,
                    enabled = enabled,
                    disabledReason = disabledReason,
                ) { next ->
                    session.setValue(longSpec, next.roundToLong().coerceIn(type.min, type.max))
                    refreshPreviewAnalysis()
                    syncChromeEnabled()
                } to null
            }
            is SettingType.DoubleRange -> {
                val doubleSpec = spec as SettingSpec<Double>
                val decimals = when {
                    type.step < 0.01 -> 3
                    type.step < 0.1 -> 2
                    type.step < 1.0 -> 1
                    else -> 0
                }
                SliderInputWidget(
                    x = x,
                    y = y,
                    width = width,
                    height = 18,
                    min = type.min,
                    max = type.max,
                    step = type.step,
                    value = doubleSpec.getter(cfg),
                    decimals = decimals,
                    narrationLabel = name,
                    tooltip = desc,
                    enabled = enabled,
                    disabledReason = disabledReason,
                ) { next ->
                    session.setValue(doubleSpec, next.coerceIn(type.min, type.max))
                    refreshPreviewAnalysis()
                    syncChromeEnabled()
                } to null
            }
            is SettingType.EnumChoice<*> -> createEnumWidget(spec, type, x, y, width, name, desc, enabled, disabledReason) to null
            is SettingType.StringText -> {
                val strSpec = spec as SettingSpec<String>
                if (spec.id == "appearance.fontId") {
                    val fontsDir = ClientFontManager.fontsDir(configDir)
                    val discovered = ClientFontCatalog.allOptionIds(fontsDir)
                    val current = ClientFontCatalog.sanitizeFontId(strSpec.getter(cfg))
                    val options = buildList {
                        addAll(discovered)
                        if (current !in discovered) add(current)
                    }
                    return DropdownWidget(
                        x = x,
                        y = y,
                        width = width,
                        height = 18,
                        options = options,
                        selected = current,
                        labelOf = ClientFontCatalog::displayLabel,
                        narrationLabel = name,
                        tooltip = desc,
                        enabled = enabled,
                        disabledReason = disabledReason,
                    ) { next ->
                        session.setValue(strSpec, next)
                        ClientFontManager.invalidate()
                        syncChromeEnabled()
                        rebuildRows()
                    } to null
                }
                if (spec.id == "appearance.themeImageFile") {
                    val discovered = ThemeImageManager.listAvailableImages(configDir)
                    val current = strSpec.getter(cfg)
                    val options = buildList {
                        add("")
                        if (current.isNotBlank() && current !in discovered) {
                            add(current)
                        }
                        addAll(discovered)
                    }
                    return DropdownWidget(
                        x = x,
                        y = y,
                        width = width,
                        height = 18,
                        options = options,
                        selected = current,
                        labelOf = { file -> if (file.isBlank()) tr("bazaar_flipper.appearance.image_none") else file },
                        narrationLabel = name,
                        tooltip = desc,
                        enabled = enabled,
                        disabledReason = disabledReason,
                    ) { next ->
                        session.setValue(strSpec, next)
                        ThemeImageManager.invalidate()
                        themeImageStatusText = ""
                        themeImageStatusIsError = false
                        syncChromeEnabled()
                        rebuildRows()
                    } to null
                }
                val validator: (String) -> String? = if (type.isUrl) {
                    { raw ->
                        val trimmed = raw.trim()
                        if (trimmed.isEmpty() || trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                            null
                        } else {
                            tr("bazaar_flipper.settings.invalid_url")
                        }
                    }
                } else {
                    { null }
                }
                ValidatedTextWidget(
                    x = x,
                    y = y,
                    width = width,
                    height = 18,
                    value = strSpec.getter(cfg),
                    maxLength = type.maxLength,
                    secret = type.isSecret,
                    narrationLabel = name,
                    tooltip = desc,
                    enabled = enabled,
                    disabledReason = disabledReason,
                    validator = validator,
                ) { next ->
                    session.setValue(strSpec, next)
                    syncChromeEnabled()
                } to null
            }
            is SettingType.Keybind -> {
                val mapping = BazaarClientController.allKeybindings().firstOrNull { it.name == type.translationKey }
                val keyLabel = mapping?.translatedKeyMessage?.string ?: spec.defaultValue.toString()
                val conflicts = mapping?.let { BazaarClientController.findKeyConflicts(it, minecraft) }.orEmpty()
                val captureWidget = KeybindCaptureWidget(
                    x = x,
                    y = y,
                    width = width,
                    height = 18,
                    keyDisplayName = keyLabel,
                    conflicts = conflicts,
                    narrationLabel = name,
                    tooltip = desc,
                    enabled = enabled && mapping != null,
                    disabledReason = disabledReason,
                    onKeyCaptured = { scancode, keycode ->
                        if (mapping != null) {
                            mapping.setKey(InputConstants.getKey(KeyEvent(scancode, keycode, 0)))
                            KeyMapping.resetMapping()
                            minecraft.options.save()
                            rebuildRows()
                        }
                    },
                    onClear = {
                        if (mapping != null) {
                            mapping.setKey(InputConstants.UNKNOWN)
                            KeyMapping.resetMapping()
                            minecraft.options.save()
                            rebuildRows()
                        }
                    },
                )
                captureWidget to mapping
            }
            is SettingType.StringSetChoice -> {
                val setSpec = spec as SettingSpec<Set<String>>
                ValidatedTextWidget(
                    x = x,
                    y = y,
                    width = width,
                    height = 18,
                    value = setSpec.getter(cfg).joinToString(", "),
                    maxLength = 512,
                    narrationLabel = name,
                    tooltip = desc,
                    enabled = enabled,
                    disabledReason = disabledReason,
                ) { next ->
                    val parsed = next.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    session.setValue(setSpec, parsed)
                    syncChromeEnabled()
                } to null
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun createEnumWidget(
        spec: SettingSpec<*>,
        type: SettingType.EnumChoice<*>,
        x: Int,
        y: Int,
        width: Int,
        name: String,
        desc: String,
        enabled: Boolean,
        disabledReason: String?,
    ): UiWidget {
        val enumSpec = spec as SettingSpec<Any>
        val options = type.values as List<Any>
        val current = enumSpec.getter(session.currentConfig)
        return if (options.size <= 3 && options.all { font.width(shortEnumLabel(it)) <= (width / options.size) - 8 }) {
            SegmentedWidget(
                x = x,
                y = y,
                width = width,
                height = 18,
                options = options,
                selected = current,
                labelOf = ::shortEnumLabel,
                narrationLabel = name,
                tooltip = desc,
                enabled = enabled,
                disabledReason = disabledReason,
            ) { next ->
                session.setValue(enumSpec, next)
                refreshPreviewAnalysis()
                rebuildRows()
            }
        } else {
            DropdownWidget(
                x = x,
                y = y,
                width = width,
                height = 18,
                options = options,
                selected = current,
                labelOf = ::formatEnumLabel,
                narrationLabel = name,
                tooltip = desc,
                enabled = enabled,
                disabledReason = disabledReason,
            ) { next ->
                session.setValue(enumSpec, next)
                refreshPreviewAnalysis()
                rebuildRows()
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun resetSpecGeneric(spec: SettingSpec<*>) {
        session.resetSetting(spec as SettingSpec<Any?>)
        refreshPreviewAnalysis()
        rebuildRows()
    }

    private fun selectedSpec(): SettingSpec<*>? =
        selectedSpecId?.let { SettingRegistry.byId(it) }

    private fun syncChromeEnabled() {
        undoButton.enabled = session.canUndo
        redoButton.enabled = session.canRedo
        resetCategoryButton.visible = searchQuery.isBlank() && activeCategory != SettingCategory.ABOUT && activeCategory != SettingCategory.LIVE_FLIPS
        val sel = selectedSpec()
        resetSelectedButton.enabled = sel != null && session.isModifiedFromDefault(sel)
    }

    private fun disableFlipFromDraft() {
        val raw = disableFlipDraft.trim()
        if (raw.isEmpty()) return
        val slug = GuiBazaarMarketSource.normalizeItemId(raw)
        if (slug.isBlank()) return
        session.apply { cfg ->
            val next = cfg.filters.blacklist.toMutableSet().apply { add(slug) }
            cfg.copy(filters = cfg.filters.copy(blacklist = next))
        }
        disableFlipDraft = ""
        refreshPreviewAnalysis()
        rebuildRows()
        syncChromeEnabled()
    }

    private fun updateDynamicSlotHeadroomRow() {
        val row = listRows.firstOrNull {
            it is ListRow.InfoLineRow && it.dynamicTag == "sell_headroom"
        } as? ListRow.InfoLineRow ?: return
        val (statusText, isWarn) = slotHeadroomStatusLine(session.currentConfig)
        row.text = statusText
        row.isWarning = isWarn
    }

    private fun countHiddenDeveloperOverrides(cfg: AppConfig): Int {
        val presetManagedIds = setOf(
            "general.flipStyle",
            "filters.minMarginCoins",
            "filters.minMarginPercent",
            "filters.minHourlyVolume",
            "filters.minEstimatedProfitPerHour",
            "filters.estimatedFillShare",
            "filters.maxSpreadRatio",
            "filters.excludeManipulatedFlips",
            "filters.budgetFractionOfPurse",
            "orders.outbidRelistCooldownSec",
        )
        val tradingCategories = setOf(
            SettingCategory.GENERAL,
            SettingCategory.FLIP_FINDER,
            SettingCategory.ORDERS_AND_PROFIT,
            SettingCategory.DATA,
        )
        val skipPresetManaged = cfg.filters.activePreset != FilterPreset.CUSTOM
        return SettingRegistry.all.count { spec ->
            spec.advancedOnly &&
                spec.category in tradingCategories &&
                (!skipPresetManaged || spec.id !in presetManagedIds) &&
                spec.isModified(cfg)
        }
    }

    private fun refreshPreviewAnalysis() {
        val snap = BazaarClientController.latestSnapshot()
        val livePurse = BazaarClientController.livePurse()
        val freeSlots = BazaarClientController.freeInventorySlots()
        val dailyRem = BazaarClientController.profitLedger.dailyLimitRemainingCoins(session.currentConfig.orders.dailyBazaarLimitCoins)
        val sessMult = BazaarClientController.automation.orderTracker.sessionItemScoreMultipliers()
        val realMult = BazaarClientController.profitLedger.itemProfitScoreMultipliers()
        val obsFill = BazaarClientController.automation.orderTracker.observedFillMinutesByItem()
        val pulses = BazaarClientController.marketPulseTracker.allPulses()
        val portfolio = BazaarClientController.totalPortfolioCapital()
        val baselines = BazaarClientController.historicalBaselines.snapshotActiveBaselines()
        previewAnalysis = if (snap != null) {
            val effectiveCfg = session.currentConfig.toLegacyModConfig()
            FlipScorer.analyzeFlips(
                snap,
                effectiveCfg,
                livePurse = livePurse,
                freeInventorySlots = freeSlots.takeIf { it >= 0 },
                sessionSlowItemPenalties = sessMult,
                marketPulses = pulses,
                portfolioCapitalCoins = portfolio,
                realizedProfitMultipliers = realMult,
                observedFillMinutesByItem = obsFill,
                historicalBaselines = baselines,
            )
        } else {
            BazaarClientController.latestAnalysis()
        }
        if (snap != null && activeCategory == SettingCategory.GENERAL) {
            val cacheKey = PresetPreviewCacheKey(
                capturedAtEpochMs = snap.capturedAtEpochMs,
                config = session.currentConfig,
                livePurseCoins = livePurse?.toLong(),
                dailyRemainingCoins = dailyRem.toLong(),
                freeSlots = freeSlots,
            )
            if (cacheKey != presetPreviewCacheKey) {
                presetPreviewCacheKey = cacheKey
                presetPreviewRates = FlipPresets.EDITABLE_PRESETS.map { preset ->
                    val pCfg = FlipPresets.applyPreset(session.currentConfig, preset).toLegacyModConfig()
                    val pAnalysis = FlipScorer.analyzeFlips(
                        snap,
                        pCfg,
                        livePurse = livePurse,
                        freeInventorySlots = freeSlots.takeIf { it >= 0 },
                        sessionSlowItemPenalties = sessMult,
                        marketPulses = pulses,
                        portfolioCapitalCoins = portfolio,
                        realizedProfitMultipliers = realMult,
                        observedFillMinutesByItem = obsFill,
                        historicalBaselines = baselines,
                    )
                    val pred = ProfitEstimator.predict(
                        candidates = pAnalysis.passingCandidates,
                        config = pCfg,
                        livePurse = livePurse,
                        dailyLimitRemainingCoins = dailyRem,
                        freeInventorySlots = freeSlots,
                    )
                    preset to pred.expectedCoinsPerHour
                }
            }
        } else if (snap == null) {
            presetPreviewRates = emptyList()
            presetPreviewCacheKey = null
        }
    }

    private fun filteredLiveFlips(): List<com.bazaarflipper.engine.FlipCandidate> {
        val all = previewAnalysis?.passingCandidates.orEmpty()
        val q = searchQuery.trim()
        if (q.isEmpty()) return all
        return all.filter {
            it.displayName.contains(q, ignoreCase = true) || it.itemId.contains(q, ignoreCase = true)
        }
    }

    private fun autoMatchThemeFromSelectedImage() {
        val fileName = session.currentConfig.appearance.themeImageFile
        if (fileName.isBlank()) return
        val sampled = ThemeImageManager.decodeSampledArgb(fileName, configDir)
        if (sampled == null) {
            themeImageStatusText = ThemeImageManager.lastError() ?: tr("bazaar_flipper.appearance.image_match_failed")
            themeImageStatusIsError = true
            rebuildRows()
            return
        }
        val (pixels, w, h) = sampled
        val baseName = fileName.substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifEmpty { "Image Theme" }
        val extracted = ImagePaletteExtractor.extractThemeFromArgbPixels(
            themeName = baseName,
            imageFileName = fileName,
            pixels = pixels,
            width = w,
            height = h,
        )
        val saved = themeManager.saveCustom(extracted)
        ThemeEditorScreen.saveCustomThemes(configDir.resolve("custom_themes.json"), themeManager.customThemesList())
        session.apply { cfg ->
            cfg.copy(appearance = cfg.appearance.copy(themeId = saved.id, themeImageFile = fileName))
        }
        themeImageStatusText = "${tr("bazaar_flipper.appearance.image_matched")}: ${saved.name}"
        themeImageStatusIsError = false
        syncChromeEnabled()
        rebuildRows()
    }

    private fun openThemeEditor() {
        val editor = ThemeEditorScreen(
            parent = this,
            themeManager = themeManager,
            initialThemeId = session.currentConfig.appearance.themeId,
            cornerStyle = cornerStyle(),
            reducedMotion = reducedMotion(),
            customThemesPath = configDir.resolve("custom_themes.json"),
            onThemeSelected = { themeId ->
                session.apply { it.copy(appearance = it.appearance.copy(themeId = themeId)) }
            },
        )
        reopeningViaChildScreen = true
        minecraft.gui.setScreen(editor)
    }

    private fun openHudEditor() {
        val editor = HudEditorScreen(
            parent = this,
            initialLayout = session.currentConfig.hud,
            paletteProvider = ::palette,
            cornerStyle = cornerStyle(),
            reducedMotion = reducedMotion(),
            onCommit = { updatedHud ->
                session.apply { it.copy(hud = updatedHud) }
                FlipHudOverlay.resetCircuitBreaker()
            },
        )
        reopeningViaChildScreen = true
        minecraft.gui.setScreen(editor)
    }

    private fun openModal(kind: ConfirmModalKind) {
        activeModal = kind
        rebuildModalButtons()
    }

    private fun closeModal() {
        activeModal = ConfirmModalKind.NONE
        modalButtons.clear()
    }

    private fun rebuildModalButtons() {
        modalButtons.clear()
        if (activeModal == ConfirmModalKind.NONE) return
        val mw = minOf(width - 24, 300)
        val mh = 96
        val mx = (width - mw) / 2
        val my = (height - mh) / 2
        val by = my + mh - 26

        when (activeModal) {
            ConfirmModalKind.RESET_CATEGORY -> {
                modalButtons.add(
                    ActionButtonWidget(mx + mw - 166, by, 76, 18, tr("bazaar_flipper.settings.confirm"), ButtonVariant.DANGER) {
                        session.resetCategory(activeCategory)
                        refreshPreviewAnalysis()
                        closeModal()
                        rebuildRows()
                    },
                )
                modalButtons.add(
                    ActionButtonWidget(mx + mw - 84, by, 76, 18, tr("bazaar_flipper.settings.cancel"), ButtonVariant.SECONDARY) {
                        closeModal()
                    },
                )
            }
            ConfirmModalKind.RESET_ALL -> {
                modalButtons.add(
                    ActionButtonWidget(mx + mw - 166, by, 76, 18, tr("bazaar_flipper.settings.confirm"), ButtonVariant.DANGER) {
                        session.resetAll()
                        refreshPreviewAnalysis()
                        closeModal()
                        rebuildRows()
                    },
                )
                modalButtons.add(
                    ActionButtonWidget(mx + mw - 84, by, 76, 18, tr("bazaar_flipper.settings.cancel"), ButtonVariant.SECONDARY) {
                        closeModal()
                    },
                )
            }
            ConfirmModalKind.RESET_PROFIT -> {
                modalButtons.add(
                    ActionButtonWidget(mx + mw - 166, by, 76, 18, tr("bazaar_flipper.settings.confirm"), ButtonVariant.DANGER) {
                        BazaarClientController.resetSessionProfitFromUi()
                        closeModal()
                        rebuildRows()
                    },
                )
                modalButtons.add(
                    ActionButtonWidget(mx + mw - 84, by, 76, 18, tr("bazaar_flipper.settings.cancel"), ButtonVariant.SECONDARY) {
                        closeModal()
                    },
                )
            }
            ConfirmModalKind.UNSAVED_CHANGES -> {
                val bw = ((mw - 24) / 3).coerceAtLeast(62)
                modalButtons.add(
                    ActionButtonWidget(mx + 8, by, bw, 18, tr("bazaar_flipper.settings.discard"), ButtonVariant.DANGER) {
                        session.revert()
                        onRevert(session.initialConfig)
                        closeHandled = true
                        closeModal()
                        onClose()
                    },
                )
                modalButtons.add(
                    ActionButtonWidget(mx + 12 + bw, by, bw, 18, tr("bazaar_flipper.settings.keep_editing"), ButtonVariant.SECONDARY) {
                        closeModal()
                    },
                )
                modalButtons.add(
                    ActionButtonWidget(mx + 16 + bw * 2, by, bw, 18, tr("bazaar_flipper.settings.save_and_close"), ButtonVariant.PRIMARY) {
                        closeModal()
                        commitAndClose()
                    },
                )
            }
            ConfirmModalKind.NONE -> Unit
        }
    }

    private fun requestCancel() {
        if (session.isDirty) {
            openModal(ConfirmModalKind.UNSAVED_CHANGES)
        } else {
            onClose()
        }
    }

    private fun commitAndClose() {
        val raw = session.commit()
        val finalConfig = if (raw.general.quickSetupShown) {
            raw
        } else {
            raw.copy(general = raw.general.copy(quickSetupShown = true))
        }
        closeHandled = true
        onCommit(finalConfig)
        onClose()
    }

    override fun onClose() {
        lastCategoryId = activeCategory.id
        lastScrollOffset = scrollOffset
        super.onClose()
    }

    override fun onChildScreenForceClosed() {
        reopeningViaChildScreen = false
        if (!closeHandled && session.revertIfUncommitted()) {
            onRevert(session.initialConfig)
        }
    }

    override fun removed() {
        if (!reopeningViaChildScreen && !closeHandled && session.revertIfUncommitted()) {
            onRevert(session.initialConfig)
        }
        super.removed()
    }

    override fun renderContent(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        delta: Float,
    ) {
        if (webhookNoticeDirty) {
            webhookNoticeDirty = false
            rebuildRows()
        }
        val now = System.nanoTime()
        val deltaSec = ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
        lastFrameNanos = now

        val p = palette()
        val cs = cornerStyle()
        val appearance = session.currentConfig.appearance

        // Soft dimmed scrim outside centered modal card
        graphics.fill(0, 0, width, height, ColorMath.multiplyAlpha(p.background, 0.55))
        val screenImageActive = ThemeImageManager.renderScreenPanelBackground(
            graphics = graphics,
            x = layout.panel.x,
            y = layout.panel.y,
            width = layout.panel.width,
            height = layout.panel.height,
            palette = p,
            cornerStyle = cs,
            appearance = appearance,
        )
        McGuiCompat.drawRoundedOutline(graphics, layout.panel.x, layout.panel.y, layout.panel.width, layout.panel.height, p.border, cs)

        val activeUiFont = McGuiCompat.activeFont(font)
        val panelPalette = if (screenImageActive) {
            p.copy(surface = ThemeImageManager.screenSubSurface(p, true, appearance))
        } else {
            p
        }
        val panelCtx = WidgetRenderContext(
            palette = panelPalette,
            cornerStyle = cs,
            reducedMotion = reducedMotion(),
            deltaSeconds = deltaSec,
            font = activeUiFont,
        )
        val overlayCtx = WidgetRenderContext(
            palette = p,
            cornerStyle = cs,
            reducedMotion = reducedMotion(),
            deltaSeconds = deltaSec,
            font = activeUiFont,
        )

        renderHeader(graphics, panelCtx, mouseX, mouseY)
        renderSidebar(graphics, panelPalette, cs, mouseX, mouseY)
        val expandedDropdown = renderCenterPanel(graphics, panelCtx, mouseX, mouseY)
        if (layout.showDetailsPanel) {
            renderDetailsPanel(graphics, panelCtx, mouseX, mouseY)
        }
        renderFooter(graphics, panelCtx, mouseX, mouseY)

        // Floating dropdown overlay renders strictly on top of sibling rows & scissor clip.
        expandedDropdown?.renderOverlay(graphics, overlayCtx, mouseX, mouseY)

        if (activeModal != ConfirmModalKind.NONE) {
            renderConfirmModal(graphics, overlayCtx, mouseX, mouseY)
        }

        // Flashbang 2s white-out prank overlay renders above everything
        FlashbangEffect.renderOverlay(graphics, width, height)
    }

    private fun renderHeader(graphics: GuiGraphicsExtractor, ctx: WidgetRenderContext, mouseX: Int, mouseY: Int) {
        val p = ctx.palette
        val h = layout.header
        McGuiCompat.drawRoundedRect(graphics, h.x, h.y, h.width, h.height, p.surface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, h.x, h.y, h.width, h.height, p.border, ctx.cornerStyle)

        val titleText = if (layout.panel.width < 460) tr("bazaar_flipper.settings.title_short") else tr("bazaar_flipper.settings.title")
        val textY = h.y + (h.height - font.lineHeight) / 2
        McGuiCompat.text(graphics, font, titleText, h.x + 8, textY, p.accent)

        val versionTag = "v${BazaarFlipperClient.modVersion}"
        val versionPillW = font.width(versionTag) + 8
        val versionPillH = (font.lineHeight + 4).coerceAtMost(h.height - 6)
        val versionPillX = h.x + 8 + font.width(titleText) + 5
        val versionPillY = h.y + (h.height - versionPillH) / 2
        McGuiCompat.drawRoundedRect(graphics, versionPillX, versionPillY, versionPillW, versionPillH, p.raisedSurface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, versionPillX, versionPillY, versionPillW, versionPillH, p.border, ctx.cornerStyle)
        McGuiCompat.text(graphics, font, versionTag, versionPillX + 4, versionPillY + (versionPillH - font.lineHeight) / 2, p.mutedText, shadow = false)

        if (layout.panel.width >= 560) {
            val modeTag = if (session.currentConfig.general.developerMode) {
                "DEV"
            } else {
                session.currentConfig.filters.activePreset.displayName
            }
            val themeName = themeManager.byId(session.currentConfig.appearance.themeId)?.name ?: p.name
            val badge = "$modeTag • $themeName"
            val badgeW = font.width(badge)
            if (searchBox.x + searchBox.width + 6 < undoButton.x - badgeW) {
                McGuiCompat.text(graphics, font, badge, undoButton.x - badgeW - 6, h.y + (h.height - font.lineHeight) / 2, p.mutedText)
            }
        }

        for (w in headerWidgets) {
            w.render(graphics, ctx, mouseX, mouseY)
        }
    }

    private fun renderSidebar(graphics: GuiGraphicsExtractor, p: ThemePalette, cs: CornerStyle, mouseX: Int, mouseY: Int) {
        val s = layout.sidebar
        McGuiCompat.drawRoundedRect(graphics, s.x, s.y, s.width, s.height, p.surface, cs)
        McGuiCompat.drawRoundedOutline(graphics, s.x, s.y, s.width, s.height, p.border, cs)

        val categories = visibleCategories()
        val catRowH = ((s.height - 8) / categories.size.coerceAtLeast(1)).coerceIn(13, 22)
        val searching = searchQuery.isNotBlank() && activeCategory != SettingCategory.LIVE_FLIPS
        categories.forEachIndexed { idx, cat ->
            val ry = s.y + 4 + idx * catRowH
            val isActive = !searching && cat == activeCategory
            val hovered = mouseX >= s.x + 2 && mouseX < s.right - 2 && mouseY >= ry && mouseY < ry + catRowH
            when {
                isActive -> {
                    McGuiCompat.drawRoundedRect(graphics, s.x + 3, ry + 1, s.width - 6, catRowH - 2, p.raisedSurface, cs)
                    graphics.fill(s.x + 3, ry + 2, s.x + 6, ry + catRowH - 2, p.accent)
                }
                hovered -> {
                    McGuiCompat.drawRoundedRect(graphics, s.x + 3, ry + 1, s.width - 6, catRowH - 2, ColorMath.multiplyAlpha(p.raisedSurface, 0.55), cs)
                }
            }
            val baseLabel = if (layout.compactSidebar) tr(cat.shortTitleKey) else tr(cat.titleKey)
            val rawLabel = if (cat == SettingCategory.ABOUT && ChangelogCatalog.hasUnreadUpdate(BazaarFlipperClient.appConfig, BazaarFlipperClient.modVersion)) {
                "$baseLabel •"
            } else {
                baseLabel
            }
            val label = McGuiCompat.ellipsize(font, rawLabel, s.width - 22)
            val textCol = if (isActive) p.primaryText else p.mutedText
            McGuiCompat.text(graphics, font, label, s.x + 10, ry + (catRowH - font.lineHeight) / 2, textCol, shadow = false)

            if (session.categoryHasChanges(cat)) {
                McGuiCompat.text(graphics, font, "*", s.right - 10, ry + (catRowH - font.lineHeight) / 2, p.accent, shadow = false)
            }
        }
    }

    private fun renderCenterPanel(
        graphics: GuiGraphicsExtractor,
        ctx: WidgetRenderContext,
        mouseX: Int,
        mouseY: Int,
    ): DropdownWidget<*>? {
        val p = ctx.palette
        val c = layout.center
        McGuiCompat.drawRoundedRect(graphics, c.x, c.y, c.width, c.height, p.surface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, c.x, c.y, c.width, c.height, p.border, ctx.cornerStyle)

        val searching = searchQuery.isNotBlank() && activeCategory != SettingCategory.LIVE_FLIPS
        val headerText = if (searching) {
            "${tr("bazaar_flipper.settings.search_results")} (${listRows.count { it is ListRow.SettingRow }})"
        } else {
            tr(activeCategory.titleKey)
        }
        McGuiCompat.text(graphics, font, headerText, c.x + 10, c.y + 8, p.primaryText)
        graphics.fill(c.x + 6, c.y + 24, c.right - 6, c.y + 25, p.border)

        if (!searching && activeCategory != SettingCategory.ABOUT && activeCategory != SettingCategory.LIVE_FLIPS) {
            resetCategoryButton.render(graphics, ctx, mouseX, mouseY)
        }

        if (!searching && activeCategory == SettingCategory.ABOUT) {
            renderAboutPanel(graphics, ctx, mouseX, mouseY)
            return null
        }

        if (activeCategory == SettingCategory.LIVE_FLIPS) {
            renderLiveFlipsPanel(graphics, ctx, mouseX, mouseY)
            return null
        }

        if (searching && listRows.isEmpty()) {
            McGuiCompat.centeredText(
                graphics,
                font,
                "${tr("bazaar_flipper.settings.empty_search")} \"$searchQuery\"",
                c.x + c.width / 2,
                c.y + 54,
                p.mutedText,
            )
            clearSearchButton.render(graphics, ctx, mouseX, mouseY)
            return null
        }

        var expandedDropdown: DropdownWidget<*>? = null
        val insideList = mouseY >= listTop && mouseY < listBottom
        val effMouseY = if (insideList && activeModal == ConfirmModalKind.NONE) mouseY else -10_000

        McGuiCompat.withScissor(graphics, c.x + 2, listTop, c.right - 2, listBottom) {
            for (row in listRows) {
                if (row.y + row.height < listTop || row.y > listBottom) continue
                when (row) {
                    is ListRow.GroupHeader -> {
                        val chevron = if (row.collapsed) "▸" else "▾"
                        McGuiCompat.drawRoundedRect(graphics, c.x + 6, row.y + 2, c.width - 14, row.height - 3, ColorMath.multiplyAlpha(p.raisedSurface, 0.7), ctx.cornerStyle)
                        val groupLabel = McGuiCompat.ellipsize(font, "$chevron ${row.label}", c.width - 24)
                        McGuiCompat.text(graphics, font, groupLabel, c.x + 10, row.y + 6, p.accent, shadow = false)
                    }
                    is ListRow.ExtraActionRow -> {
                        if (row.dynamicTag == "reset_profit") {
                            row.button.label = formatResetProfitButtonLabel()
                        }
                        row.button.render(graphics, ctx, mouseX, effMouseY)
                    }
                    is ListRow.QuickControlsRow -> {
                        val liveRunning = BazaarClientController.automation.isRunning()
                        val livePaused = BazaarClientController.isPaused()
                        row.startStopBtn.label = if (liveRunning) "Stop (G)" else "Start (G)"
                        row.startStopBtn.variant = if (liveRunning) ButtonVariant.DANGER else ButtonVariant.PRIMARY
                        row.pauseBtn.label = if (livePaused) "Resume (P)" else "Pause (P)"
                        row.pauseBtn.enabled = liveRunning
                        row.startStopBtn.render(graphics, ctx, mouseX, effMouseY)
                        row.pauseBtn.render(graphics, ctx, mouseX, effMouseY)
                        row.sellOffBtn.render(graphics, ctx, mouseX, effMouseY)
                    }
                    is ListRow.ButtonBarRow -> {
                        for (btn in row.buttons) {
                            btn.render(graphics, ctx, mouseX, effMouseY)
                        }
                    }
                    is ListRow.DisabledFlipsInputRow -> {
                        row.input.render(graphics, ctx, mouseX, effMouseY)
                        row.disableButton.render(graphics, ctx, mouseX, effMouseY)
                        row.clearButton.render(graphics, ctx, mouseX, effMouseY)
                    }
                    is ListRow.WebhookControlsRow -> {
                        row.input.render(graphics, ctx, mouseX, effMouseY)
                        row.saveButton.render(graphics, ctx, mouseX, effMouseY)
                        row.testButton.render(graphics, ctx, mouseX, effMouseY)
                        row.clearButton.render(graphics, ctx, mouseX, effMouseY)
                    }
                    is ListRow.DisabledFlipChipRow -> {
                        McGuiCompat.drawRoundedRect(graphics, c.x + 8, row.y + 2, c.width - 20, row.height - 4, ColorMath.multiplyAlpha(p.raisedSurface, 0.75), ctx.cornerStyle, radius = 2)
                        val labelMaxW = (row.enableButton.x - c.x - 18).coerceAtLeast(36)
                        val itemText = McGuiCompat.ellipsize(font, row.itemId, labelMaxW)
                        McGuiCompat.text(graphics, font, itemText, c.x + 12, row.y + 7, p.primaryText, shadow = false)
                        row.enableButton.render(graphics, ctx, mouseX, effMouseY)
                    }
                    is ListRow.QuarantinedItemRow -> {
                        McGuiCompat.drawRoundedRect(graphics, c.x + 8, row.y + 2, c.width - 20, row.height - 4, ColorMath.multiplyAlpha(p.raisedSurface, 0.75), ctx.cornerStyle, radius = 2)
                        val labelMaxW = (row.releaseButton.x - c.x - 18).coerceAtLeast(36)
                        val itemText = McGuiCompat.ellipsize(font, row.label, labelMaxW)
                        McGuiCompat.text(graphics, font, itemText, c.x + 12, row.y + 7, p.warning, shadow = false)
                        row.releaseButton.render(graphics, ctx, mouseX, effMouseY)
                        row.blacklistButton.render(graphics, ctx, mouseX, effMouseY)
                    }
                    is ListRow.ActionInfoRow -> {
                        McGuiCompat.drawRoundedRect(graphics, c.x + 8, row.y + 2, c.width - 20, row.height - 4, ColorMath.multiplyAlpha(p.raisedSurface, 0.75), ctx.cornerStyle, radius = 2)
                        val labelMaxW = (row.actionButton.x - c.x - 18).coerceAtLeast(36)
                        val text = McGuiCompat.ellipsize(font, row.text, labelMaxW)
                        McGuiCompat.text(graphics, font, text, c.x + 12, row.y + 7, p.primaryText, shadow = false)
                        row.actionButton.render(graphics, ctx, mouseX, effMouseY)
                    }
                    is ListRow.InfoLineRow -> {
                        val color = if (row.isWarning) p.warning else p.mutedText
                        McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, row.text, c.width - 24), c.x + 12, row.y + 5, color, shadow = false)
                    }
                    is ListRow.SettingRow -> {
                        val isSelected = row.spec.id == selectedSpecId
                        val rowBg = if (isSelected) ColorMath.multiplyAlpha(p.raisedSurface, 0.85) else ColorMath.withAlpha(p.surface, 0)
                        if (ColorMath.alpha(rowBg) > 0) {
                            McGuiCompat.drawRoundedRect(graphics, c.x + 6, row.y + 1, c.width - 14, row.height - 2, rowBg, ctx.cornerStyle)
                        }
                        if (isSelected) {
                            graphics.fill(c.x + 6, row.y + 3, c.x + 8, row.y + row.height - 3, p.accent)
                        }
                        val labelMaxW = (row.widget.x - c.x - 22).coerceAtLeast(36)
                        val modified = session.isModifiedFromDefault(row.spec)
                        val baseName = tr(row.spec.nameKey)
                        val name = McGuiCompat.ellipsize(font, baseName, labelMaxW)
                        val nameColor = if (row.enabled) p.primaryText else p.mutedText
                        McGuiCompat.text(graphics, font, name, c.x + 12, row.y + 7, nameColor, shadow = false)
                        if (modified) {
                            McGuiCompat.text(graphics, font, "*", c.x + 14 + font.width(name), row.y + 7, p.accent, shadow = false)
                        }
                        if (!row.enabled && !row.disabledReason.isNullOrBlank()) {
                            val reason = McGuiCompat.ellipsize(font, row.disabledReason, (c.width - 36).coerceAtLeast(40))
                            McGuiCompat.text(graphics, font, reason, c.x + 12, row.y + row.height - 11, p.mutedText, shadow = false)
                        }
                        row.widget.render(graphics, ctx, mouseX, effMouseY)
                        row.resetButton.render(graphics, ctx, mouseX, effMouseY)
                        val dd = row.widget as? DropdownWidget<*>
                        if (dd != null && dd.expanded) {
                            expandedDropdown = dd
                        }
                    }
                }
            }
        }

        // Scrollbar thumb
        if (maxScroll > 0) {
            val viewH = (listBottom - listTop).coerceAtLeast(1)
            val thumbH = ((viewH.toDouble() / contentHeight.toDouble()) * viewH).roundToInt().coerceIn(18, viewH)
            val thumbY = listTop + ((scrollOffset.toDouble() / maxScroll.toDouble()) * (viewH - thumbH)).roundToInt()
            graphics.fill(c.right - 5, listTop, c.right - 2, listBottom, ColorMath.multiplyAlpha(p.raisedSurface, 0.5))
            McGuiCompat.drawRoundedRect(graphics, c.right - 5, thumbY, 3, thumbH, p.accent, ctx.cornerStyle, radius = 1)
        }
        return expandedDropdown
    }

    private fun renderAboutPanel(graphics: GuiGraphicsExtractor, ctx: WidgetRenderContext, mouseX: Int, mouseY: Int) {
        val p = ctx.palette
        val c = layout.center
        val cfg = session.currentConfig
        val mcVer = FabricLoader.getInstance().getModContainer("minecraft")
            .map { it.metadata.version.friendlyString }.orElse("26.3")
        val loaderVer = FabricLoader.getInstance().getModContainer("fabricloader")
            .map { it.metadata.version.friendlyString }.orElse("unknown")
        val liveCfg = BazaarFlipperClient.appConfig
        val riskStatus = RiskAgreement.formatAcceptedStatus(liveCfg)
        val riskAccepted = RiskAgreement.isAccepted(liveCfg)
        val lines = listOf(
            "Bazaar Flipper v${BazaarFlipperClient.modVersion}",
            "Minecraft $mcVer • Fabric Loader $loaderVer • Java ${System.getProperty("java.version") ?: "25"}",
            "Config Schema v${cfg.schemaVersion} • Source: ${cfg.dataSource.marketSourceMode} • Nav: ${cfg.orders.bazaarNavigationMode}",
            "Tax Tier: ${cfg.general.bazaarFlipperUpgrade} (${cfg.general.bazaarFlipperUpgrade.taxPercent}%) • Max Orders: ${cfg.orders.maxActiveOrders}",
            "Loaded: ${BazaarClientController.bazaarCount()} BZ • ${previewAnalysis?.knownPassedCount ?: 0} passing",
            "Risk Agreement: $riskStatus",
            tr("bazaar_flipper.about.redaction_note"),
        )
        var y = c.y + 30
        val textMaxY = exportSupportBundleButton.y - 4
        McGuiCompat.withScissor(graphics, c.x + 4, c.y + 26, c.right - 4, textMaxY.coerceAtLeast(c.y + 30)) {
            for ((idx, line) in lines.withIndex()) {
                val col = when (idx) {
                    0 -> p.accent
                    lines.lastIndex - 1 -> if (riskAccepted) p.success else p.warning
                    lines.lastIndex -> p.success
                    else -> p.primaryText
                }
                y = McGuiCompat.textWithWordWrap(graphics, font, line, c.x + 10, y, c.width - 20, col) + 2
            }
        }

        exportSupportBundleButton.render(graphics, ctx, mouseX, mouseY)
        openChangelogButton.render(graphics, ctx, mouseX, mouseY)
        openConfigFolderButton.render(graphics, ctx, mouseX, mouseY)
        copyDebugInfoButton.render(graphics, ctx, mouseX, mouseY)
        viewRiskAgreementButton.render(graphics, ctx, mouseX, mouseY)

        if (aboutCopyNotice.isNotBlank()) {
            val noticeColor = if (aboutCopyNotice.startsWith(tr("bazaar_flipper.about.bundle_failed"))) p.error else p.success
            McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, aboutCopyNotice, c.width - 20), c.x + 10, viewRiskAgreementButton.y + 22, noticeColor)
        }
    }

    private fun renderLiveFlipsPanel(graphics: GuiGraphicsExtractor, ctx: WidgetRenderContext, mouseX: Int, mouseY: Int) {
        liveFlipClicks.clear()
        activeColumnRects.clear()
        val p = ctx.palette
        val c = layout.center
        val appCfg = session.currentConfig
        val analysis = previewAnalysis
        val legacyCfg = appCfg.toLegacyModConfig()
        val livePurse = BazaarClientController.livePurse()
        val prediction = ProfitEstimator.predict(
            candidates = analysis?.passingCandidates.orEmpty(),
            config = legacyCfg,
            livePurse = livePurse,
            dailyLimitRemainingCoins = BazaarClientController.profitLedger.dailyLimitRemainingCoins(appCfg.orders.dailyBazaarLimitCoins),
            freeInventorySlots = BazaarClientController.freeInventorySlots(),
        )

        // 1. Portfolio Prediction Card (compact 44px)
        val cardTop = c.y + 27
        val cardH = 44
        McGuiCompat.drawRoundedRect(graphics, c.x + 6, cardTop, c.width - 12, cardH, p.raisedSurface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, c.x + 6, cardTop, c.width - 12, cardH, p.border, ctx.cornerStyle)
        McGuiCompat.withScissor(graphics, c.x + 8, cardTop + 2, c.right - 8, cardTop + cardH - 2) {
            val innerW = (c.width - 24).coerceAtLeast(60)
            val estRange = "Est. ${BazaarClientController.formatCompact(prediction.conservativeCoinsPerHour)}-${BazaarClientController.formatCompact(prediction.optimisticCoinsPerHour)}/h"
            McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, estRange, innerW - 66), c.x + 12, cardTop + 4, p.bazaarProfit, shadow = false)
            val passStr = if (analysis != null) "${analysis.knownPassedCount}/${analysis.knownVolumeCount} pass" else "Waiting..."
            McGuiCompat.text(graphics, font, passStr, c.right - 12 - font.width(passStr), cardTop + 4, p.mutedText, shadow = false)

            val purseSrc = if (prediction.isLivePurse) "live" else "est"
            val tier = appCfg.general.bazaarFlipperUpgrade
            val activeSlots = legacyCfg.effectiveMaxActiveOrders
            val maxSlots = tier.maxBazaarOrderSlots
            val syncSec = BazaarClientController.secondsUntilNextApiSync()
            val syncTag = if (syncSec > 0) " • Sync ${syncSec}s" else ""
            val row2 = "${BazaarClientController.formatCompact(prediction.usedPurseCoins)} ($purseSrc) • Slots $activeSlots/$maxSlots ($tier)$syncTag"
            McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, row2, innerW), c.x + 12, cardTop + 15, p.primaryText, shadow = false)

            val row3 = "Limit: ${prediction.limitingFactor} • ${if (legacyCfg.flipStyle.name == "ACTIVE") "Active" else "Passive"} · ${when (legacyCfg.flipSpeed.name) { "LEGIT" -> "Legit"; "MACH_FUCK" -> "Mach"; else -> "Normal" }}"
            McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, row3, innerW), c.x + 12, cardTop + 26, p.info, shadow = false)

            val topRej = analysis?.primaryRemovalCounts?.entries
                ?.filter { it.value > 0 }
                ?.sortedByDescending { it.value }
                ?.take(2)
                ?.joinToString(" · ") { "${it.key.name} (${it.value})" }
                .orEmpty()
            val row4 = if (topRej.isNotEmpty()) "Rej: $topRej" else "Rej: none"
            McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, row4, innerW), c.x + 12, cardTop + 35, p.mutedText, shadow = false)
        }

        // 2. Preset Bar + Quick Filter Pills
        tablePresetTop = cardTop + cardH + 3
        val pillH = 14
        var px = c.x + 6
        fun pill(label: String, active: Boolean, w: Int, onClick: () -> Unit) {
            if (px + w > c.right - 6) return
            val bg = if (active) p.accent else p.raisedSurface
            val fg = if (active) p.textOnAccent else p.primaryText
            McGuiCompat.drawRoundedRect(graphics, px, tablePresetTop, w, pillH, bg, ctx.cornerStyle, radius = 2)
            McGuiCompat.drawRoundedOutline(graphics, px, tablePresetTop, w, pillH, if (active) p.accent else p.border, ctx.cornerStyle, radius = 2)
            McGuiCompat.centeredText(graphics, font, McGuiCompat.ellipsize(font, label, w - 4), px + w / 2, tablePresetTop + (pillH - font.lineHeight) / 2, fg, shadow = false)
            liveFlipClicks.add(ClickRect(px, tablePresetTop, w, pillH, onClick))
            px += w + 3
        }
        val activePreset = appCfg.filters.activePreset
        pill("Max", activePreset == FilterPreset.BALANCED, 26) { applyPresetAndRefresh(FilterPreset.BALANCED) }
        pill("HiTkt", activePreset == FilterPreset.HIGH_MARGIN, 32) { applyPresetAndRefresh(FilterPreset.HIGH_MARGIN) }
        pill("Safe", activePreset == FilterPreset.SAFE, 28) { applyPresetAndRefresh(FilterPreset.SAFE) }
        pill("Fast", activePreset == FilterPreset.HIGH_VOLUME, 26) { applyPresetAndRefresh(FilterPreset.HIGH_VOLUME) }
        pill("Whale", activePreset == FilterPreset.LARGE_PURSE, 34) { applyPresetAndRefresh(FilterPreset.LARGE_PURSE) }
        pill("Favs", appCfg.filters.favoritesOnly, 28) {
            session.apply { it.copy(filters = it.filters.copy(favoritesOnly = !it.filters.favoritesOnly)) }
            refreshPreviewAnalysis()
        }
        val colsW = 30
        val colsX = (c.right - 6 - colsW).coerceAtLeast(px)
        val colsBg = if (showColumnsPopover) p.accent else p.raisedSurface
        val colsFg = if (showColumnsPopover) p.textOnAccent else p.primaryText
        McGuiCompat.drawRoundedRect(graphics, colsX, tablePresetTop, colsW, pillH, colsBg, ctx.cornerStyle, radius = 2)
        McGuiCompat.drawRoundedOutline(graphics, colsX, tablePresetTop, colsW, pillH, p.border, ctx.cornerStyle, radius = 2)
        McGuiCompat.centeredText(graphics, font, "Cols", colsX + colsW / 2, tablePresetTop + (pillH - font.lineHeight) / 2, colsFg, shadow = false)
        liveFlipClicks.add(ClickRect(colsX, tablePresetTop, colsW, pillH) { showColumnsPopover = !showColumnsPopover })

        // 3. Clickable Sortable & Drag-Resizable Column Header Bar
        tableHeaderTop = tablePresetTop + pillH + 3
        val tableLeft = c.x + 8
        val tableRight = c.right - 8
        val rankW = 16
        val availW = (tableRight - tableLeft - rankW).coerceAtLeast(60)
        val visibleCols = FlipPresets.sanitizeColumns(appCfg.tableColumns).filter { it.visible }
        val totalPrefW = visibleCols.sumOf { it.width }.coerceAtLeast(1)
        var cx = tableLeft + rankW
        visibleCols.forEachIndexed { idx, col ->
            val colW = if (idx == visibleCols.lastIndex) {
                (tableRight - cx).coerceAtLeast(24)
            } else {
                ((col.width.toDouble() / totalPrefW.toDouble()) * availW).roundToInt().coerceAtLeast(24)
            }
            activeColumnRects.add(ColumnRect(col, cx, colW))
            cx += colW
        }

        graphics.fill(c.x + 6, tableHeaderTop, c.right - 6, tableHeaderTop + 13, ColorMath.multiplyAlpha(p.raisedSurface, 0.7))
        McGuiCompat.text(graphics, font, "#", tableLeft, tableHeaderTop + 3, p.accent, shadow = false)
        for ((i, cr) in activeColumnRects.withIndex()) {
            val sortKey = columnSortKey(cr.col.id)
            val indicator = if (sortKey != null && sortKey == appCfg.filters.sortBy) {
                if (appCfg.filters.sortAscending) " ▲" else " ▼"
            } else {
                ""
            }
            val label = McGuiCompat.ellipsize(font, "${columnTitle(cr.col.id)}$indicator", cr.width - 3)
            McGuiCompat.text(graphics, font, label, cr.x + 1, tableHeaderTop + 3, p.accent, shadow = false)
            if (i < activeColumnRects.lastIndex) {
                graphics.fill(cr.x + cr.width - 1, tableHeaderTop + 2, cr.x + cr.width, tableHeaderTop + 11, p.border)
            }
        }

        // 4. Virtualized Scrollable Ranked Flip List
        flipListTop = tableHeaderTop + 14
        flipListBottom = c.bottom - 4
        val items = filteredLiveFlips()
        if (selectedFlipItemId == null || items.none { it.itemId == selectedFlipItemId }) {
            selectedFlipItemId = items.firstOrNull()?.itemId
        }
        val pinnedNorm = appCfg.flipTable.pinnedItems.map { GuiBazaarMarketSource.normalizeItemId(it) }.toSet()

        val rowH = 15
        val totalH = items.size * rowH
        val viewH = (flipListBottom - flipListTop).coerceAtLeast(1)
        flipListMaxScroll = (totalH - viewH).coerceAtLeast(0)
        flipListScroll = flipListScroll.coerceIn(0, flipListMaxScroll)

        if (items.isEmpty()) {
            McGuiCompat.centeredText(
                graphics,
                font,
                McGuiCompat.ellipsize(font, tr("bazaar_flipper.live_flips.empty"), c.width - 24),
                c.x + c.width / 2,
                flipListTop + 20,
                p.mutedText,
                shadow = false,
            )
        } else {
            val startIdx = (flipListScroll / rowH).coerceIn(0, items.lastIndex)
            val endIdx = ((flipListScroll + viewH) / rowH + 1).coerceAtMost(items.size)
            McGuiCompat.withScissor(graphics, c.x + 2, flipListTop, c.right - 2, flipListBottom) {
                for (idx in startIdx until endIdx) {
                    val cand = items[idx]
                    val ry = flipListTop + idx * rowH - flipListScroll
                    val isSelected = cand.itemId == selectedFlipItemId
                    val isPinned = cand.itemId in pinnedNorm || GuiBazaarMarketSource.normalizeItemId(cand.displayName) in pinnedNorm
                    val hovered = mouseX >= c.x + 6 && mouseX < c.right - 8 && mouseY >= ry && mouseY < ry + rowH &&
                        mouseY >= flipListTop && mouseY < flipListBottom && activeModal == ConfirmModalKind.NONE && !showColumnsPopover
                    if (isSelected) {
                        McGuiCompat.drawRoundedRect(graphics, c.x + 6, ry, c.width - 14, rowH - 1, p.raisedSurface, ctx.cornerStyle, radius = 2)
                        graphics.fill(c.x + 6, ry + 1, c.x + 8, ry + rowH - 2, p.accent)
                    } else if (hovered) {
                        graphics.fill(c.x + 6, ry, c.right - 8, ry + rowH - 1, ColorMath.multiplyAlpha(p.raisedSurface, 0.5))
                    }
                    val textY = ry + (rowH - font.lineHeight) / 2
                    McGuiCompat.text(graphics, font, "${idx + 1}", tableLeft, textY, if (isPinned) p.accent else p.mutedText, shadow = false)
                    for (cr in activeColumnRects) {
                        val (cellText, cellColor) = formatColumnCell(cand, cr.col.id, isSelected, isPinned, p)
                        McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, cellText, cr.width - 3), cr.x + 1, textY, cellColor, shadow = false)
                    }
                }
            }
        }

        if (flipListMaxScroll > 0) {
            val thumbH = ((viewH.toDouble() / totalH.toDouble()) * viewH).roundToInt().coerceIn(18, viewH)
            val thumbY = flipListTop + ((flipListScroll.toDouble() / flipListMaxScroll.toDouble()) * (viewH - thumbH)).roundToInt()
            graphics.fill(c.right - 5, flipListTop, c.right - 2, flipListBottom, ColorMath.multiplyAlpha(p.raisedSurface, 0.5))
            McGuiCompat.drawRoundedRect(graphics, c.right - 5, thumbY, 3, thumbH, p.accent, ctx.cornerStyle, radius = 1)
        }

        // 5. Optional Columns Customize Popover
        if (showColumnsPopover) {
            val allCols = FlipPresets.sanitizeColumns(appCfg.tableColumns)
            val popW = minOf(c.width - 16, 174)
            val popH = 22 + allCols.size * 15 + 20
            val popX = c.right - 8 - popW
            val popY = tablePresetTop + pillH + 2
            McGuiCompat.drawRoundedRect(graphics, popX, popY, popW, popH, p.surface, ctx.cornerStyle)
            McGuiCompat.drawRoundedOutline(graphics, popX, popY, popW, popH, p.accent, ctx.cornerStyle)
            McGuiCompat.text(graphics, font, "Columns", popX + 6, popY + 5, p.accent, shadow = false)
            var ry = popY + 18
            for (col in allCols) {
                val visBg = if (col.visible) p.accent else p.raisedSurface
                val visFg = if (col.visible) p.textOnAccent else p.mutedText
                McGuiCompat.drawRoundedRect(graphics, popX + 6, ry, 20, 12, visBg, ctx.cornerStyle, radius = 2)
                McGuiCompat.centeredText(graphics, font, if (col.visible) "ON" else "--", popX + 16, ry + 2, visFg, shadow = false)
                liveFlipClicks.add(ClickRect(popX + 6, ry, 20, 12) {
                    session.apply { it.copy(tableColumns = FlipPresets.toggleColumnVisibility(it.tableColumns, col.id)) }
                })
                McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, columnTitle(col.id), 48), popX + 30, ry + 2, p.primaryText, shadow = false)

                val ctlBtns = listOf(
                    "<" to { session.apply { it.copy(tableColumns = FlipPresets.reorderColumn(it.tableColumns, col.id, -1)) } },
                    ">" to { session.apply { it.copy(tableColumns = FlipPresets.reorderColumn(it.tableColumns, col.id, 1)) } },
                    "-" to { session.apply { it.copy(tableColumns = FlipPresets.resizeColumn(it.tableColumns, col.id, col.width - 8)) } },
                    "+" to { session.apply { it.copy(tableColumns = FlipPresets.resizeColumn(it.tableColumns, col.id, col.width + 8)) } },
                )
                var bx = popX + popW - 6 - 4 * 15
                for ((lbl, fn) in ctlBtns) {
                    McGuiCompat.drawRoundedRect(graphics, bx, ry, 13, 12, p.raisedSurface, ctx.cornerStyle, radius = 2)
                    McGuiCompat.centeredText(graphics, font, lbl, bx + 6, ry + 2, p.primaryText, shadow = false)
                    liveFlipClicks.add(ClickRect(bx, ry, 13, 12) { fn(); Unit })
                    bx += 15
                }
                ry += 15
            }
            val resetY = popY + popH - 17
            McGuiCompat.drawRoundedRect(graphics, popX + 6, resetY, 64, 13, p.raisedSurface, ctx.cornerStyle, radius = 2)
            McGuiCompat.centeredText(graphics, font, "Reset Cols", popX + 38, resetY + 2, p.primaryText, shadow = false)
            liveFlipClicks.add(ClickRect(popX + 6, resetY, 64, 13) {
                session.apply { it.copy(tableColumns = FlipPresets.DEFAULT_TABLE_COLUMNS) }
            })
            McGuiCompat.drawRoundedRect(graphics, popX + popW - 44, resetY, 38, 13, p.accent, ctx.cornerStyle, radius = 2)
            McGuiCompat.centeredText(graphics, font, "Close", popX + popW - 25, resetY + 2, p.textOnAccent, shadow = false)
            liveFlipClicks.add(ClickRect(popX + popW - 44, resetY, 38, 13) { showColumnsPopover = false })
        }
    }

    private fun applyPresetAndRefresh(preset: FilterPreset) {
        session.apply { FlipPresets.applyPreset(it, preset) }
        refreshPreviewAnalysis()
    }

    private fun columnTitle(id: String): String = when (id) {
        "item" -> "Item"
        "net" -> "Net/u"
        "roi" -> "ROI%"
        "fill" -> "Fill"
        "estHr" -> "Est./h"
        "vol" -> "Vol/h"
        "trend" -> "Tr"
        "capital" -> "Cap"
        else -> id
    }

    private fun columnSortKey(id: String): FlipSortBy? = when (id) {
        "item" -> FlipSortBy.SCORE
        "net" -> FlipSortBy.PROFIT_PER_ITEM
        "roi" -> FlipSortBy.MARGIN_PERCENT
        "fill" -> FlipSortBy.COMPETITION_FILL
        "estHr" -> FlipSortBy.EST_PROFIT_PER_HOUR
        "vol" -> FlipSortBy.VOLUME
        else -> null
    }

    private fun formatColumnCell(cand: FlipCandidate, colId: String, isSelected: Boolean, isPinned: Boolean, p: ThemePalette): Pair<String, Int> {
        val baseCol = if (isSelected) p.primaryText else p.mutedText
        return when (colId) {
            "item" -> {
                val pin = if (isPinned) "* " else ""
                val warn = if (cand.manipulationWarning != null) "[!] " else ""
                val trend = cand.marketPulse?.let { "${it.trend.glyph} " }.orEmpty()
                val col = if (cand.manipulationWarning != null) p.warning else baseCol
                "$pin$warn$trend${cand.displayName}" to col
            }
            "net" -> BazaarClientController.formatCompact(cand.netProfitPerUnit) to p.primaryText
            "roi" -> String.format(Locale.US, "%.1f%%", cand.netMarginPercent) to p.mutedText
            "fill" -> {
                val rt = if (cand.estimatedBuyFillMinutes != null && cand.estimatedSellFillMinutes != null) {
                    cand.estimatedBuyFillMinutes + cand.estimatedSellFillMinutes
                } else null
                (rt?.let { String.format(Locale.US, "%.0fm", it) } ?: "?") to p.mutedText
            }
            "estHr" -> (cand.estimatedProfitPerHour?.let { BazaarClientController.formatCompact(it) + "/h" } ?: "?") to p.bazaarProfit
            "vol" -> (cand.effectiveHourlyVolume?.let { BazaarClientController.formatCompact(it) } ?: "?") to p.mutedText
            "trend" -> {
                val mp = cand.marketPulse
                val col = when (mp?.trend?.name) { "RISING" -> p.success; "FALLING" -> p.warning; else -> p.mutedText }
                (mp?.trend?.glyph ?: "-") to col
            }
            "capital" -> BazaarClientController.formatCompact(cand.capitalRequired) to p.mutedText
            else -> "" to baseCol
        }
    }

    private fun renderDetailsPanel(graphics: GuiGraphicsExtractor, ctx: WidgetRenderContext, mouseX: Int, mouseY: Int) {
        val d = layout.details ?: return
        val p = ctx.palette
        McGuiCompat.drawRoundedRect(graphics, d.x, d.y, d.width, d.height, p.surface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, d.x, d.y, d.width, d.height, p.border, ctx.cornerStyle)

        if (activeCategory == SettingCategory.LIVE_FLIPS) {
            renderLiveFlipDetails(graphics, d, p)
            return
        }

        McGuiCompat.withScissor(graphics, d.x + 2, d.y + 2, d.right - 2, d.bottom - 2) {
            McGuiCompat.text(graphics, font, tr("bazaar_flipper.settings.details"), d.x + 8, d.y + 8, p.accent, shadow = false)
            graphics.fill(d.x + 6, d.y + 22, d.right - 6, d.y + 23, p.border)

            val spec = selectedSpec()
            var y = d.y + 28
            if (spec != null) {
                McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, tr(spec.nameKey), d.width - 16), d.x + 8, y, p.primaryText, shadow = false)
                y += font.lineHeight + 4
                y = McGuiCompat.textWithWordWrap(graphics, font, tr(spec.descriptionKey), d.x + 8, y, d.width - 16, p.mutedText) + 4
                McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, "${tr("bazaar_flipper.settings.default_label")}: ${spec.defaultValue}", d.width - 16), d.x + 8, y, p.mutedText, shadow = false)
                y += font.lineHeight + 2
                rangeLabel(spec.type)?.let { rangeText ->
                    McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, "${tr("bazaar_flipper.settings.range_label")}: $rangeText", d.width - 16), d.x + 8, y, p.mutedText, shadow = false)
                    y += font.lineHeight + 4
                }
                resetSelectedButton.y = y
                resetSelectedButton.render(graphics, ctx, mouseX, mouseY)
                y += 24
            } else {
                McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, tr("bazaar_flipper.settings.select_setting_hint"), d.width - 16), d.x + 8, y, p.mutedText, shadow = false)
                y += 18
            }

            // Live Preview Card
            val previewTop = maxOf(y + 4, d.bottom - 114)
            if (previewTop + 48 <= d.bottom - 6) {
                val previewH = d.bottom - 6 - previewTop
                McGuiCompat.drawRoundedRect(graphics, d.x + 6, previewTop, d.width - 12, previewH, p.raisedSurface, ctx.cornerStyle)
                McGuiCompat.drawRoundedOutline(graphics, d.x + 6, previewTop, d.width - 12, previewH, p.border, ctx.cornerStyle)
                var py = previewTop + 6
                McGuiCompat.text(graphics, font, tr("bazaar_flipper.settings.live_preview"), d.x + 12, py, p.accent, shadow = false)
                py += font.lineHeight + 3

                val analysis = previewAnalysis
                val passLine = if (analysis != null) {
                    "${analysis.knownPassedCount} / ${analysis.knownVolumeCount} pass"
                } else {
                    tr("bazaar_flipper.settings.preview_waiting")
                }
                McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, passLine, d.width - 24), d.x + 12, py, p.primaryText, shadow = false)
                py += font.lineHeight + 3

                if (activeCategory == SettingCategory.GENERAL && presetPreviewRates.isNotEmpty()) {
                    for ((preset, rate) in presetPreviewRates) {
                        if (py + font.lineHeight > d.bottom - 28) break
                        val isCur = preset == session.currentConfig.filters.activePreset
                        val est = "${BazaarClientController.formatCompact(rate)}/h"
                        val tag = if (isCur) "* ${preset.displayName}" else preset.displayName
                        val label = McGuiCompat.ellipsize(font, tag, (d.width - 28 - font.width(est)).coerceAtLeast(36))
                        McGuiCompat.text(graphics, font, label, d.x + 12, py, if (isCur) p.accent else p.mutedText, shadow = false)
                        McGuiCompat.text(graphics, font, est, d.right - 12 - font.width(est), py, p.bazaarProfit, shadow = false)
                        py += font.lineHeight + 2
                    }
                } else if (analysis != null && analysis.knownPassedCount == 0) {
                    val topRej = analysis.primaryRemovalCounts.maxByOrNull { it.value }
                    if (topRej != null && topRej.value > 0) {
                        val rejText = "Top filter: ${topRej.key.name} (${topRej.value})"
                        McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, rejText, d.width - 24), d.x + 12, py, p.warning, shadow = false)
                        py += font.lineHeight + 2
                    }
                } else {
                    val top3 = analysis?.passingCandidates?.take(3).orEmpty()
                    for (c in top3) {
                        if (py + font.lineHeight > d.bottom - 28) break
                        val est = c.estimatedProfitPerHour?.let { BazaarClientController.formatCompact(it) + "/h" } ?: "?"
                        val label = McGuiCompat.ellipsize(font, c.displayName, (d.width - 28 - font.width(est)).coerceAtLeast(36))
                        McGuiCompat.text(graphics, font, label, d.x + 12, py, p.mutedText, shadow = false)
                        McGuiCompat.text(graphics, font, est, d.right - 12 - font.width(est), py, p.bazaarProfit, shadow = false)
                        py += font.lineHeight + 2
                    }
                }

                val effectiveCfg = session.currentConfig.toLegacyModConfig()
                val prediction = ProfitEstimator.predict(
                    candidates = analysis?.passingCandidates.orEmpty(),
                    config = effectiveCfg,
                    livePurse = BazaarClientController.livePurse(),
                    dailyLimitRemainingCoins = BazaarClientController.profitLedger.dailyLimitRemainingCoins(session.currentConfig.orders.dailyBazaarLimitCoins),
                    freeInventorySlots = BazaarClientController.freeInventorySlots(),
                )
                val estText = "Est. ${BazaarClientController.formatCompact(prediction.conservativeCoinsPerHour)}-${BazaarClientController.formatCompact(prediction.optimisticCoinsPerHour)}/h"
                McGuiCompat.text(
                    graphics,
                    font,
                    McGuiCompat.ellipsize(font, estText, d.width - 24),
                    d.x + 12,
                    d.bottom - 26,
                    p.info,
                    shadow = false,
                )
                val limitText = "Limit: ${prediction.limitingFactor}"
                McGuiCompat.text(
                    graphics,
                    font,
                    McGuiCompat.ellipsize(font, limitText, d.width - 24),
                    d.x + 12,
                    d.bottom - 15,
                    p.mutedText,
                    shadow = false,
                )
            }
        }
    }

    private fun renderLiveFlipDetails(graphics: GuiGraphicsExtractor, d: LayoutRect, p: ThemePalette) {
        McGuiCompat.withScissor(graphics, d.x + 2, d.y + 2, d.right - 2, d.bottom - 2) {
            McGuiCompat.text(graphics, font, tr("bazaar_flipper.live_flips.breakdown"), d.x + 8, d.y + 6, p.accent, shadow = false)
            graphics.fill(d.x + 6, d.y + 18, d.right - 6, d.y + 19, p.border)

            val items = filteredLiveFlips()
            val idx = items.indexOfFirst { it.itemId == selectedFlipItemId }
            val cand = if (idx >= 0) items[idx] else items.firstOrNull()
            if (cand == null) {
                McGuiCompat.textWithWordWrap(graphics, font, tr("bazaar_flipper.live_flips.select_hint"), d.x + 8, d.y + 26, d.width - 16, p.mutedText)
                return@withScissor
            }
            val rank = if (idx >= 0) idx + 1 else 1
            val w = d.width - 16
            var y = d.y + 22
            val pinnedSet = session.currentConfig.flipTable.pinnedItems
            val normId = GuiBazaarMarketSource.normalizeItemId(cand.displayName)
            val isPinned = cand.itemId in pinnedSet || normId in pinnedSet

            // Action buttons row: Pin, Copy, Blacklist
            val btnH = 13
            val btnW = ((w - 6) / 3).coerceAtLeast(30)
            val copiedActive = System.currentTimeMillis() < flipCopyNoticeUntilMs
            val cs = cornerStyle()
            fun actBtn(bx: Int, lbl: String, bg: Int, fg: Int, onClick: () -> Unit) {
                McGuiCompat.drawRoundedRect(graphics, bx, y, btnW, btnH, bg, cs, radius = 2)
                McGuiCompat.drawRoundedOutline(graphics, bx, y, btnW, btnH, p.border, cs, radius = 2)
                McGuiCompat.centeredText(graphics, font, McGuiCompat.ellipsize(font, lbl, btnW - 4), bx + btnW / 2, y + 2, fg, shadow = false)
                liveFlipClicks.add(ClickRect(bx, y, btnW, btnH, onClick))
            }
            actBtn(d.x + 8, if (isPinned) "Unpin" else "Pin", if (isPinned) p.accent else p.raisedSurface, if (isPinned) p.textOnAccent else p.primaryText) {
                session.apply { cfg ->
                    val next = cfg.flipTable.pinnedItems.toMutableSet()
                    if (cand.itemId in next || normId in next) { next.remove(cand.itemId); next.remove(normId) } else next.add(cand.itemId)
                    cfg.copy(flipTable = cfg.flipTable.copy(pinnedItems = next))
                }
                refreshPreviewAnalysis()
            }
            actBtn(d.x + 8 + btnW + 3, if (copiedActive) "Copied" else "Copy", p.raisedSurface, if (copiedActive) p.success else p.primaryText) {
                McGuiCompat.setClipboard(cand.displayName)
                flipCopyNoticeUntilMs = System.currentTimeMillis() + 1_500L
            }
            actBtn(d.x + 8 + (btnW + 3) * 2, tr("bazaar_flipper.disabled_flips.disable"), p.raisedSurface, p.warning) {
                session.apply { cfg ->
                    val norm = GuiBazaarMarketSource.normalizeItemId(cand.itemId)
                    val nextBl = cfg.filters.blacklist.toMutableSet().apply { add(norm) }
                    cfg.copy(filters = cfg.filters.copy(blacklist = nextBl))
                }
                refreshPreviewAnalysis()
            }
            y += btnH + 4

            val sparkH = 22
            val maxTextY = d.bottom - sparkH - 12
            fun line(text: String, color: Int = p.primaryText) {
                if (y + font.lineHeight > maxTextY) return
                McGuiCompat.text(graphics, font, McGuiCompat.ellipsize(font, text, w), d.x + 8, y, color, shadow = false)
                y += font.lineHeight + 1
            }

            line("#$rank ${cand.displayName}", p.primaryText)
            line("B+0.1: ${BazaarClientController.formatCompact(cand.entryBuyPrice)} | S-0.1: ${BazaarClientController.formatCompact(cand.exitSellPrice)}", p.mutedText)
            line("Net: +${BazaarClientController.formatCompact(cand.netProfitPerUnit)} (${String.format(Locale.US, "%.1f%%", cand.netMarginPercent)}) Tax ${String.format(Locale.US, "%.2f%%", cand.taxRate * 100.0)}", p.bazaarProfit)
            line("Qty ${cand.recommendedQuantity} | Cap ${BazaarClientController.formatCompact(cand.capitalRequired)}", p.primaryText)
            val wkVol = cand.effectiveHourlyVolume?.let { BazaarClientController.formatCompact(it * 168.0) } ?: "?"
            line("Wk Vol: $wkVol | Top: ${cand.nearTopBuyOrders ?: "?"}B/${cand.nearTopSellOrders ?: "?"}S", p.mutedText)
            cand.marketPulse?.let { mp ->
                val tc = when (mp.trend.name) { "RISING" -> p.success; "FALLING" -> p.warning; else -> p.mutedText }
                line("${mp.trend.glyph} ${mp.trend.label} | Churn ${String.format(Locale.US, "%.1f", mp.extraOrdersInWindow)}/${mp.windowMinutes}m", tc)
            }
            cand.manipulationWarning?.let { mw ->
                line("[!] Manip ${mw.severity.label}: ${mw.reasons.firstOrNull().orEmpty()}", p.warning)
            }
            if (cand.scoreFormulaSummary.isNotBlank()) {
                line(cand.scoreFormulaSummary, p.info)
            }
            if (cand.buyOrderLevels.isNotEmpty() || cand.sellOfferLevels.isNotEmpty()) {
                val topB = cand.buyOrderLevels.take(3).joinToString(", ") { "${BazaarClientController.formatCompact(it.pricePerUnit)}(${it.amount})" }
                val topS = cand.sellOfferLevels.take(3).joinToString(", ") { "${BazaarClientController.formatCompact(it.pricePerUnit)}(${it.amount})" }
                if (topB.isNotEmpty()) line("Book B: $topB", p.mutedText)
                if (topS.isNotEmpty()) line("Book S: $topS", p.mutedText)
            }

            // Honest Mini Price Sparkline (from real MarketPulseTracker history only!)
            val sparkTop = d.bottom - sparkH - 6
            McGuiCompat.drawRoundedRect(graphics, d.x + 6, sparkTop, d.width - 12, sparkH, p.raisedSurface, cs, radius = 2)
            McGuiCompat.drawRoundedOutline(graphics, d.x + 6, sparkTop, d.width - 12, sparkH, p.border, cs, radius = 2)
            val prices = BazaarClientController.marketPulseTracker.recentPrices(cand.itemId)
            if (prices.size < 2) {
                McGuiCompat.centeredText(
                    graphics,
                    font,
                    McGuiCompat.ellipsize(font, tr("bazaar_flipper.live_flips.collecting_history"), d.width - 20),
                    d.x + d.width / 2,
                    sparkTop + (sparkH - font.lineHeight) / 2,
                    p.mutedText,
                    shadow = false,
                )
            } else {
                val minP = prices.minOf { minOf(it.first, it.second) }
                val maxP = prices.maxOf { maxOf(it.first, it.second) }
                val span = (maxP - minP).coerceAtLeast(1e-6)
                val plotW = (d.width - 20).coerceAtLeast(10)
                val plotH = (sparkH - 6).coerceAtLeast(8)
                for (i in 0 until prices.size) {
                    val sx = d.x + 10 + ((i.toDouble() / (prices.size - 1).toDouble()) * plotW).roundToInt()
                    val by = sparkTop + 3 + plotH - (((prices[i].first - minP) / span) * plotH).roundToInt()
                    val sy = sparkTop + 3 + plotH - (((prices[i].second - minP) / span) * plotH).roundToInt()
                    graphics.fill(sx, by, sx + 2, by + 2, p.accent)
                    graphics.fill(sx, sy, sx + 2, sy + 2, p.bazaarProfit)
                }
            }
        }
    }

    private fun renderFooter(graphics: GuiGraphicsExtractor, ctx: WidgetRenderContext, mouseX: Int, mouseY: Int) {
        val p = ctx.palette
        val f = layout.footer
        McGuiCompat.drawRoundedRect(graphics, f.x, f.y, f.width, f.height, p.surface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, f.x, f.y, f.width, f.height, p.border, ctx.cornerStyle)

        if (layout.panel.width >= 480) {
            val legend = if (session.isDirty) tr("bazaar_flipper.settings.unsaved_legend") else tr("bazaar_flipper.settings.modified_legend")
            val legendCol = if (session.isDirty) p.warning else p.mutedText
            McGuiCompat.text(graphics, font, legend, f.x + 8, f.y + (f.height - font.lineHeight) / 2, legendCol)
        }
        for (w in footerWidgets) {
            w.render(graphics, ctx, mouseX, mouseY)
        }
    }

    private fun renderConfirmModal(graphics: GuiGraphicsExtractor, ctx: WidgetRenderContext, mouseX: Int, mouseY: Int) {
        val p = ctx.palette
        graphics.fill(0, 0, width, height, ColorMath.multiplyAlpha(p.background, 0.85))
        val mw = minOf(width - 24, 300)
        val mh = 96
        val mx = (width - mw) / 2
        val my = (height - mh) / 2
        McGuiCompat.drawRoundedRect(graphics, mx, my, mw, mh, p.surface, ctx.cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, mx, my, mw, mh, p.accent, ctx.cornerStyle)

        val (titleKey, bodyKey) = when (activeModal) {
            ConfirmModalKind.RESET_CATEGORY -> "bazaar_flipper.modal.reset_category.title" to "bazaar_flipper.modal.reset_category.body"
            ConfirmModalKind.RESET_ALL -> "bazaar_flipper.modal.reset_all.title" to "bazaar_flipper.modal.reset_all.body"
            ConfirmModalKind.RESET_PROFIT -> "bazaar_flipper.modal.reset_profit.title" to "bazaar_flipper.modal.reset_profit.body"
            ConfirmModalKind.UNSAVED_CHANGES -> "bazaar_flipper.modal.unsaved.title" to "bazaar_flipper.modal.unsaved.body"
            ConfirmModalKind.NONE -> return
        }
        McGuiCompat.text(graphics, font, tr(titleKey), mx + 10, my + 10, p.accent)
        McGuiCompat.textWithWordWrap(graphics, font, tr(bodyKey), mx + 10, my + 28, mw - 20, p.primaryText)

        for (btn in modalButtons) {
            btn.render(graphics, ctx, mouseX, mouseY)
        }
    }

    override fun onMouseClicked(mouseX: Double, mouseY: Double, button: Int, doubleClick: Boolean): Boolean {
        if (activeModal != ConfirmModalKind.NONE) {
            for (btn in modalButtons) {
                if (btn.mouseClicked(mouseX, mouseY, button)) return true
            }
            return true
        }

        // First offer clicks to any expanded dropdown overlay so it captures option selection cleanly.
        for (row in listRows) {
            if (row is ListRow.SettingRow) {
                val dd = row.widget as? DropdownWidget<*>
                if (dd != null && dd.expanded && dd.mouseClicked(mouseX, mouseY, button)) {
                    return true
                }
            }
        }

        // Unfocus text/slider inputs when clicking outside them (including outside modal panel).
        if (!searchBox.contains(mouseX, mouseY)) {
            searchBox.focused = false
        }
        disableFlipInput?.let { inp ->
            if (!inp.contains(mouseX, mouseY)) {
                inp.focused = false
            }
        }
        webhookUrlInput?.let { inp ->
            if (!inp.contains(mouseX, mouseY)) {
                inp.focused = false
            }
        }
        for (row in listRows) {
            if (row is ListRow.SettingRow && !row.widget.contains(mouseX, mouseY)) {
                if (row.widget is ValidatedTextWidget || row.widget is SliderInputWidget) {
                    row.widget.mouseClicked(mouseX, mouseY, button)
                    row.widget.focused = false
                }
            }
        }

        for (w in headerWidgets) {
            if (w.mouseClicked(mouseX, mouseY, button)) {
                McGuiCompat.onTextInputFocusChange(this, searchBox.focused)
                return true
            }
        }
        for (w in footerWidgets) {
            if (w.mouseClicked(mouseX, mouseY, button)) return true
        }

        val s = layout.sidebar
        val categories = visibleCategories()
        if (button == 0 && mouseX >= s.x && mouseX < s.right && mouseY >= s.y + 4 && mouseY < s.bottom - 4) {
            val catRowH = ((s.height - 8) / categories.size.coerceAtLeast(1)).coerceIn(13, 22)
            val idx = ((mouseY - (s.y + 4)) / catRowH).toInt()
            if (idx in categories.indices) {
                activeCategory = categories[idx]
                lastCategoryId = activeCategory.id
                searchQuery = ""
                searchBox.value = ""
                scrollOffset = 0
                lastScrollOffset = 0
                McGuiCompat.playClickSound()
                if (activeCategory == SettingCategory.GENERAL) {
                    refreshPreviewAnalysis()
                }
                rebuildRows()
                return true
            }
        }

        if (layout.showDetailsPanel && activeCategory != SettingCategory.LIVE_FLIPS && activeCategory != SettingCategory.ABOUT && resetSelectedButton.mouseClicked(mouseX, mouseY, button)) {
            return true
        }

        val c = layout.center
        if (searchQuery.isBlank() && activeCategory == SettingCategory.ABOUT) {
            if (exportSupportBundleButton.mouseClicked(mouseX, mouseY, button)) return true
            if (openChangelogButton.mouseClicked(mouseX, mouseY, button)) return true
            if (openConfigFolderButton.mouseClicked(mouseX, mouseY, button)) return true
            if (copyDebugInfoButton.mouseClicked(mouseX, mouseY, button)) return true
            if (viewRiskAgreementButton.mouseClicked(mouseX, mouseY, button)) return true
            return false
        }

        if (activeCategory == SettingCategory.LIVE_FLIPS) {
            if (button == 0) {
                for (btn in liveFlipClicks.reversed()) {
                    if (btn.contains(mouseX, mouseY)) {
                        McGuiCompat.playClickSound()
                        btn.onClick()
                        return true
                    }
                }
                if (!showColumnsPopover && mouseY >= tableHeaderTop && mouseY < tableHeaderTop + 13) {
                    for ((i, cr) in activeColumnRects.withIndex()) {
                        if (i < activeColumnRects.lastIndex && mouseX >= cr.x + cr.width - 2 && mouseX <= cr.x + cr.width + 2) {
                            resizingColumnId = cr.col.id
                            resizeStartMouseX = mouseX
                            resizeStartWidth = cr.col.width
                            return true
                        }
                        if (mouseX >= cr.x && mouseX < cr.x + cr.width) {
                            columnSortKey(cr.col.id)?.let { sortKey ->
                                session.apply { cfg ->
                                    val asc = if (cfg.filters.sortBy == sortKey) !cfg.filters.sortAscending else false
                                    cfg.copy(filters = cfg.filters.copy(sortBy = sortKey, sortAscending = asc))
                                }
                                refreshPreviewAnalysis()
                                McGuiCompat.playClickSound()
                                return true
                            }
                        }
                    }
                }
                if (!showColumnsPopover && mouseX >= c.x + 6 && mouseX < c.right - 6 && mouseY >= flipListTop && mouseY < flipListBottom) {
                    val items = filteredLiveFlips()
                    val idx = ((mouseY - flipListTop + flipListScroll) / 15.0).toInt()
                    if (idx in items.indices) {
                        selectedFlipItemId = items[idx].itemId
                        McGuiCompat.playClickSound()
                        return true
                    }
                }
            }
            return false
        }

        if (searchQuery.isBlank() && resetCategoryButton.mouseClicked(mouseX, mouseY, button)) {
            return true
        }
        if (searchQuery.isNotBlank() && listRows.isEmpty() && clearSearchButton.mouseClicked(mouseX, mouseY, button)) {
            return true
        }

        if (mouseX >= c.x && mouseX < c.right && mouseY >= listTop && mouseY < listBottom) {
            for (row in listRows) {
                if (mouseY < row.y || mouseY >= row.y + row.height) continue
                when (row) {
                    is ListRow.GroupHeader -> {
                        if (button == 0 && searchQuery.isBlank()) {
                            if (row.groupKey in collapsedGroups) {
                                collapsedGroups.remove(row.groupKey)
                            } else {
                                collapsedGroups.add(row.groupKey)
                            }
                            McGuiCompat.playClickSound()
                            rebuildRows()
                            return true
                        }
                    }
                    is ListRow.ExtraActionRow -> {
                        if (row.button.mouseClicked(mouseX, mouseY, button)) return true
                    }
                    is ListRow.QuickControlsRow -> {
                        if (row.startStopBtn.mouseClicked(mouseX, mouseY, button)) return true
                        if (row.pauseBtn.mouseClicked(mouseX, mouseY, button)) return true
                        if (row.sellOffBtn.mouseClicked(mouseX, mouseY, button)) return true
                    }
                    is ListRow.ButtonBarRow -> {
                        for (btn in row.buttons) {
                            if (btn.mouseClicked(mouseX, mouseY, button)) return true
                        }
                    }
                    is ListRow.DisabledFlipsInputRow -> {
                        if (row.input.mouseClicked(mouseX, mouseY, button)) {
                            McGuiCompat.onTextInputFocusChange(this, searchBox.focused || row.input.focused)
                            return true
                        }
                        if (row.disableButton.mouseClicked(mouseX, mouseY, button)) return true
                        if (row.clearButton.mouseClicked(mouseX, mouseY, button)) return true
                    }
                    is ListRow.WebhookControlsRow -> {
                        if (row.input.mouseClicked(mouseX, mouseY, button)) {
                            McGuiCompat.onTextInputFocusChange(this, searchBox.focused || row.input.focused)
                            return true
                        }
                        if (row.saveButton.mouseClicked(mouseX, mouseY, button)) return true
                        if (row.testButton.mouseClicked(mouseX, mouseY, button)) return true
                        if (row.clearButton.mouseClicked(mouseX, mouseY, button)) return true
                    }
                    is ListRow.DisabledFlipChipRow -> {
                        if (row.enableButton.mouseClicked(mouseX, mouseY, button)) return true
                    }
                    is ListRow.QuarantinedItemRow -> {
                        if (row.releaseButton.mouseClicked(mouseX, mouseY, button)) return true
                        if (row.blacklistButton.mouseClicked(mouseX, mouseY, button)) return true
                    }
                    is ListRow.ActionInfoRow -> {
                        if (row.actionButton.mouseClicked(mouseX, mouseY, button)) return true
                    }
                    is ListRow.InfoLineRow -> Unit
                    is ListRow.SettingRow -> {
                        selectedSpecId = row.spec.id
                        if (row.resetButton.mouseClicked(mouseX, mouseY, button)) return true
                        if (row.widget.mouseClicked(mouseX, mouseY, button)) return true
                        return true
                    }
                }
            }
        }
        return false
    }

    override fun onMouseDragged(mouseX: Double, mouseY: Double, button: Int, deltaX: Double, deltaY: Double): Boolean {
        if (activeModal != ConfirmModalKind.NONE) return true
        val resizeId = resizingColumnId
        if (resizeId != null) {
            val newW = (resizeStartWidth + (mouseX - resizeStartMouseX).roundToInt())
            session.apply { it.copy(tableColumns = FlipPresets.resizeColumn(it.tableColumns, resizeId, newW)) }
            return true
        }
        for (row in listRows) {
            if (row is ListRow.SettingRow && row.widget.mouseDragged(mouseX, mouseY, button, deltaX, deltaY)) {
                return true
            }
        }
        return false
    }

    override fun onMouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (resizingColumnId != null) {
            resizingColumnId = null
            return true
        }
        var handled = false
        for (row in listRows) {
            if (row is ListRow.SettingRow && row.widget.mouseReleased(mouseX, mouseY, button)) {
                handled = true
            }
        }
        return handled
    }

    override fun onMouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (activeModal != ConfirmModalKind.NONE) return true
        for (row in listRows) {
            if (row is ListRow.SettingRow) {
                val dd = row.widget as? DropdownWidget<*>
                if (dd != null && dd.expanded && dd.mouseScrolled(mouseX, mouseY, scrollY)) {
                    return true
                }
            }
        }
        val c = layout.center
        if (activeCategory == SettingCategory.LIVE_FLIPS) {
            if (mouseX >= c.x && mouseX < c.right && mouseY >= flipListTop && mouseY < flipListBottom && flipListMaxScroll > 0) {
                flipListScroll = (flipListScroll - (scrollY * 30).toInt()).coerceIn(0, flipListMaxScroll)
                return true
            }
            return false
        }
        if (mouseX >= c.x && mouseX < c.right && mouseY >= listTop && mouseY < listBottom && maxScroll > 0) {
            scrollOffset = (scrollOffset - (scrollY * 22).toInt()).coerceIn(0, maxScroll)
            lastScrollOffset = scrollOffset
            updateScrollPositions()
            return true
        }
        return false
    }

    override fun onKeyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        if (scancode == InputConstants.KEY_ESCAPE && FlashbangEffect.isActive()) {
            FlashbangEffect.dismiss()
            return true
        }
        if (activeModal != ConfirmModalKind.NONE) {
            if (scancode == InputConstants.KEY_ESCAPE) {
                closeModal()
                return true
            }
            return true
        }

        // Let active keybind capture or focused widgets handle keys first.
        for (row in listRows) {
            if (row is ListRow.SettingRow) {
                val capturing = (row.widget as? KeybindCaptureWidget)?.capturing == true
                if (capturing && row.widget.keyPressed(scancode, keycode, modifiers)) return true
            }
        }
        if (searchBox.keyPressed(scancode, keycode, modifiers)) return true
        disableFlipInput?.let { inp ->
            if (inp.focused && scancode == InputConstants.KEY_RETURN) {
                disableFlipFromDraft()
                return true
            }
            if (inp.keyPressed(scancode, keycode, modifiers)) return true
        }
        webhookUrlInput?.let { inp ->
            if (inp.focused && scancode == InputConstants.KEY_RETURN) {
                val err = BazaarClientController.secretsStore.setDiscordWebhookUrl(webhookUrlDraft)
                webhookStatusNotice = err ?: tr("bazaar_flipper.webhook.saved")
                if (err == null) webhookUrlDraft = BazaarClientController.secretsStore.discordWebhookUrl()
                rebuildRows()
                return true
            }
            if (inp.keyPressed(scancode, keycode, modifiers)) return true
        }
        for (row in listRows) {
            if (row is ListRow.SettingRow && row.widget.keyPressed(scancode, keycode, modifiers)) {
                return true
            }
        }

        val shortcut = (modifiers and InputQuirks.EDIT_SHORTCUT_KEY_MODIFIER) != 0
        if (shortcut && keycode == InputConstants.KEYCODE_F) {
            searchBox.focused = true
            return true
        }
        if (shortcut && keycode == InputConstants.KEYCODE_Z) {
            val shift = (modifiers and InputConstants.MOD_SHIFT) != 0
            val changed = if (shift) session.redo() else session.undo()
            if (changed != null) {
                refreshPreviewAnalysis()
                rebuildRows()
            }
            return true
        }
        if (shortcut && keycode == InputConstants.KEYCODE_Y) {
            if (session.redo() != null) {
                refreshPreviewAnalysis()
                rebuildRows()
            }
            return true
        }
        if (scancode == InputConstants.KEY_ESCAPE) {
            requestCancel()
            return true
        }
        return false
    }

    override fun onCharTyped(codepoint: Int): Boolean {
        if (activeModal != ConfirmModalKind.NONE) return true
        if (searchBox.charTyped(codepoint)) return true
        if (disableFlipInput?.charTyped(codepoint) == true) return true
        if (webhookUrlInput?.charTyped(codepoint) == true) return true
        for (row in listRows) {
            if (row is ListRow.SettingRow && row.widget.charTyped(codepoint)) return true
        }
        return false
    }

    private fun formatGroupLabel(raw: String): String =
        raw.split('_').joinToString(" ") { part ->
            part.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        }

    private fun formatEnumLabel(value: Any): String = when (value) {
        is FilterPreset -> value.displayName
        is BazaarTaxTier -> value.displayName
        is FlipSpeed -> value.displayName
        is FlipStyle -> value.displayName
        is ThemeImageFit -> value.displayName
        else -> value.toString().replace('_', ' ').lowercase(Locale.ROOT).split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        }
    }

    private fun shortEnumLabel(value: Any): String = when (value.toString()) {
        "DIRECT_COMMAND" -> "DIR"
        "MENU_TRAVERSAL" -> "MENU"
        "SEARCH_SIGN" -> "SRCH"
        "TIER_1" -> "T1"
        "TIER_2" -> "T2"
        "ACTIVE" -> "Active"
        "PASSIVE" -> "Passive"
        "LEGIT" -> "Slow"
        "NORMAL" -> "Normal"
        "MACH_FUCK" -> "Mach Fuck"
        else -> formatEnumLabel(value)
    }

    private fun rangeLabel(type: SettingType): String? = when (type) {
        is SettingType.IntRange -> "${type.min}..${type.max}"
        is SettingType.LongRange -> "${type.min}..${type.max}"
        is SettingType.DoubleRange -> "${type.min}..${type.max}"
        else -> null
    }
}
