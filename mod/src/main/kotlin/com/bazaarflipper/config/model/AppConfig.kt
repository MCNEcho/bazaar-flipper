package com.bazaarflipper.config.model

import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.ChangelogCatalog
import com.bazaarflipper.config.FlipSortBy
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.engine.FlipPresets
import kotlinx.serialization.Serializable
import java.net.URI

@Serializable
enum class FilterPreset(val displayName: String) {
    CUSTOM("Custom"),
    SAFE("Safe & Steady"),
    BALANCED("Max Profit"),
    HIGH_MARGIN("High-Ticket"),
    HIGH_VOLUME("Fast Turnover"),
    LARGE_PURSE("Large Purse"),
}

@Serializable
enum class HudAnchor {
    TOP_LEFT,
    TOP_CENTER,
    TOP_RIGHT,
    MIDDLE_LEFT,
    CENTER,
    MIDDLE_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_CENTER,
    BOTTOM_RIGHT,
}

@Serializable
enum class UiDensity {
    COMPACT,
    COZY,
    COMFORTABLE,
}

@Serializable
data class GeneralConfig(
    val bazaarFlipperUpgrade: BazaarTaxTier = BazaarTaxTier.NONE,
    val compactNumbers: Boolean = true,
    val showItemIcons: Boolean = true,
    val developerMode: Boolean = false,
    val quickSetupShown: Boolean = false,
    val fancyMenuWarningDismissed: Boolean = false,
    val riskAgreementAcceptedVersion: Int = 0,
    val riskAgreementAcceptedAtEpochMs: Long = 0L,
    val lastSeenChangelogVersion: String = "",
    val lastNotifiedChangelogVersion: String = "",
    val updateCheckEnabled: Boolean = true,
    val flipStyle: FlipStyle = FlipStyle.ACTIVE,
    val flipSpeed: FlipSpeed = FlipSpeed.NORMAL,
)

@Serializable
data class FilterPresetValues(
    val minMarginCoins: Double,
    val minMarginPercent: Double,
    val minHourlyVolume: Double,
    val minEstimatedProfitPerHour: Double,
    val estimatedFillShare: Double,
    val maxSpreadRatio: Double,
    val excludeManipulatedFlips: Boolean = true,
    val maxActiveOrders: Int = 8,
    val outbidRelistCooldownSec: Long = 45L,
    val budgetFractionOfPurse: Double = 0.20,
    val flipStyle: FlipStyle = FlipStyle.ACTIVE,
    val maxOrderBudgetCoins: Double? = null,
    val dynamicSlotScalingEnabled: Boolean? = null,
)

@Serializable
data class TableColumnConfig(
    val id: String,
    val visible: Boolean = true,
    val width: Int = 52,
)

@Serializable
data class FilterConfig(
    val minMarginCoins: Double = 100.0,
    val minMarginPercent: Double = 0.5,
    val minHourlyVolume: Double = 15.0,
    val preferKnownVolume: Boolean = true,
    val estimatedFillShare: Double = 0.15,
    val minEstimatedProfitPerHour: Double = 100_000.0,
    val minEstimatedTotalProfitCoins: Double = 0.0,
    val maxOrderBudgetCoins: Double = 50_000_000.0,
    val budgetFractionOfPurse: Double = 0.20,
    val pinnedItemScoreBoost: Double = 1.5,
    val maxSpreadRatio: Double = 1.35,
    val minOrderCount: Int = 1,
    val applyUndercut: Boolean = true,
    val requireVerifiedBazaarCatalog: Boolean = true,
    val excludeGardenMutations: Boolean = true,
    val excludeEssence: Boolean = false,
    val excludeShards: Boolean = true,
    val excludeUnstackables: Boolean = false,
    val excludeEnchantedBooks: Boolean = false,
    val maxResults: Int = 20,
    val maxPricePerItem: Double = 0.0,
    val orderSizeLimit: Int = 71_680,
    val sortBy: FlipSortBy = FlipSortBy.SCORE,
    val sortAscending: Boolean = false,
    val activePreset: FilterPreset = FilterPreset.BALANCED,
    val allowedCategories: Set<String> = emptySet(),
    val favoritesOnly: Boolean = false,
    val blacklist: Set<String> = emptySet(),
    val manipulationWarningEnabled: Boolean = true,
    val manipulationDeviationPercent: Double = 12.0,
    val manipulationMinVolume: Double = 25.0,
    val excludeManipulatedFlips: Boolean = true,
    val spikeRejectionEnabled: Boolean = true,
    val maxSpikeAbove7dMedianPercent: Double = 20.0,
    val prePresetMaxOrderBudgetCoins: Double? = null,
    val prePresetDynamicSlotScalingEnabled: Boolean? = null,
    val presets: Map<String, FilterPresetValues> = FlipPresets.DEFAULT_BUILT_IN_PRESETS,
)

@Serializable
data class OrdersAndAutomationConfig(
    val bazaarNavigationMode: BazaarNavigationMode = BazaarNavigationMode.SEARCH_SIGN,
    val maxActiveOrders: Int = 8,
    val dynamicSlotScalingEnabled: Boolean = false,
    val earlyPartialBuyHarvestEnabled: Boolean = false,
    val partialHarvestMinCoins: Double = 2_000_000.0,
    val timedStopLossEscapeMinutes: Int = 0,
    val maxSessionStopLossCoins: Double = 5_000_000.0,
    val sessionAutoUnwindMinutes: Int = 0,
    val sessionProfitTargetCoins: Double = 0.0,
    val sessionDailyLimitStopPercent: Double = 0.0,
    val autoRecoveryEnabled: Boolean = true,
    val autoRecoveryDelaySec: Int = 45,
    val autoRecoveryMaxRetries: Int = 3,
    val discordWebhookAlertsEnabled: Boolean = false,
    val discordHourlySummaryEnabled: Boolean = false,
    val requireLivePurseForAutoBuy: Boolean = true,
    val confirmPriceTolerancePercent: Double = 10.0,
    val minOrderAgeBeforeCancelSec: Long = 300L,
    val outbidRelistCooldownSec: Long = 45L,
    val orderCancelMinutesPerMillion: Double = 15.0,
    val cancelSuppressSec: Long = 30L,
    val actionDelayMs: Long = FlipSpeed.NORMAL.actionDelayMs,
    val thinkPauseEnabled: Boolean = true,
    val backgroundRunAndUngrabMouse: Boolean = true,
    val autoNoRenderWhileFlipping: Boolean = false,
    val noRenderFpsCap: Int = 10,
    val alertOnAutomationPause: Boolean = true,
    val humanizedPacingEnabled: Boolean = true,
    val naturalBreaksEnabled: Boolean = false,
    val dailyBazaarLimitCoins: Double = 15_000_000_000.0,
    val maxRelistLossPercent: Double = 5.0,
    val maxActiveOrdersPerItem: Int = 1,
    val maxSingleItemPursePercent: Double = 25.0,
    val purseFloorReserveCoins: Double = 0.0,
)

@Serializable
data class DataSourceConfig(
    val marketSourceMode: MarketSourceMode = MarketSourceMode.HYBRID,
    val coflnetApiBaseUrl: String = "https://sky.coflnet.com",
    val coflnetSessionToken: String = "",
    val coflnetPollIntervalSec: Int = 60,
    val coflnetBatchSize: Int = 10,
    val apiBaseUrl: String = "https://api.hypixel.net",
    val apiKey: String = "",
    val bazaarApiPollIntervalSec: Int = 15,
    val staleDataThresholdSec: Int = 120,
    val requestTimeoutSec: Int = 15,
    val historyRetentionMinutes: Int = 180,
) {
    /**
     * Effective stale-data threshold computed on read without mutating the user's stored
     * [staleDataThresholdSec]. Ensures slow poll intervals (or aligned ~20-25s polling)
     * never permanently starve trading due to an outdated default threshold.
     */
    val effectiveStaleDataThresholdSec: Int
        get() {
            val effectivePollSec = if (bazaarApiPollIntervalSec <= 25) {
                maxOf(bazaarApiPollIntervalSec, 25)
            } else {
                bazaarApiPollIntervalSec
            }
            return maxOf(staleDataThresholdSec, effectivePollSec + 45)
        }
}

@Serializable
data class HudElementConfig(
    val visible: Boolean = true,
    val anchor: HudAnchor = HudAnchor.TOP_LEFT,
    val offsetX: Int = 8,
    val offsetY: Int = 8,
    val scale: Double = 1.0,
    val opacity: Double = 0.85,
    val rowCount: Int = 5,
    val showBorder: Boolean = true,
)

@Serializable
data class HudLayoutConfig(
    val enabled: Boolean = true,
    val hideWhenIdle: Boolean = true,
    val autoResize: Boolean = true,
    val refScreenWidth: Int = 0,
    val refScreenHeight: Int = 0,
    val hideInF1: Boolean = true,
    val hideInF3: Boolean = true,
    val hideInMenus: Boolean = false,
    val snapEnabled: Boolean = true,
    val showGrid: Boolean = false,
    val showProfitSparkline: Boolean = true,
    val topFlips: HudElementConfig = HudElementConfig(
        visible = true,
        anchor = HudAnchor.TOP_LEFT,
        offsetX = 8,
        offsetY = 8,
        rowCount = 5,
    ),
    val activeOrders: HudElementConfig = HudElementConfig(
        visible = true,
        anchor = HudAnchor.BOTTOM_LEFT,
        offsetX = 8,
        offsetY = -8,
        rowCount = 4,
    ),
    val sessionProfit: HudElementConfig = HudElementConfig(
        visible = true,
        anchor = HudAnchor.BOTTOM_RIGHT,
        offsetX = -8,
        offsetY = -8,
        rowCount = 3,
    ),
    val dataAge: HudElementConfig = HudElementConfig(
        visible = true,
        anchor = HudAnchor.TOP_RIGHT,
        offsetX = -8,
        offsetY = 8,
        rowCount = 2,
    ),
)

@Serializable
enum class ThemeImageFit(val displayName: String) {
    COVER("Cover (Fill)"),
    CONTAIN("Contain (Fit)"),
    STRETCH("Stretch"),
    TILE("Tile"),
}

@Serializable
data class AppearanceConfig(
    val themeId: String = "dark",
    val uiScale: Double = 1.0,
    val backgroundOpacity: Double = 0.85,
    val blurEnabled: Boolean = true,
    val roundedCorners: Boolean = true,
    val density: UiDensity = UiDensity.COZY,
    val reduceMotion: Boolean = false,
    val fontId: String = "default",
    val flashbangPrankEnabled: Boolean = false,
    val themeImageFile: String = "",
    val themeImageFit: ThemeImageFit = ThemeImageFit.COVER,
    val themeImageTintOpacity: Double = 0.55,
    val themeImageOnScreens: Boolean = true,
    val themeImageOnNoRender: Boolean = true,
    val themeImageOnHud: Boolean = false,
)

@Serializable
data class FlipTableConfig(
    val visibleColumns: List<String> = listOf(
        "item",
        "buyOrder",
        "sellOffer",
        "netProfit",
        "roi",
        "volume",
        "estProfitHr",
    ),
    val sortColumn: String = "score",
    val sortDescending: Boolean = true,
    val showNeedsVolume: Boolean = false,
    val pinnedItems: Set<String> = emptySet(),
)

@Serializable
data class AdvancedConfig(
    val debugLogging: Boolean = true,
    val debugLogMaxBytes: Long = 2_097_152L,
    val stuckTimeoutMs: Long = 15_000L,
    val cooldownBackoffMs: Long = 3_000L,
    val guiSettleTicks: Int = 2,
)

data class AppConfigValidationResult(
    val config: AppConfig,
    val fixes: List<String>,
)

@Serializable
data class AppConfig(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val general: GeneralConfig = GeneralConfig(),
    val filters: FilterConfig = FilterConfig(),
    val orders: OrdersAndAutomationConfig = OrdersAndAutomationConfig(),
    val dataSource: DataSourceConfig = DataSourceConfig(),
    val hud: HudLayoutConfig = HudLayoutConfig(),
    val appearance: AppearanceConfig = AppearanceConfig(),
    val flipTable: FlipTableConfig = FlipTableConfig(),
    val tableColumns: List<TableColumnConfig> = FlipPresets.DEFAULT_TABLE_COLUMNS,
    val advanced: AdvancedConfig = AdvancedConfig(),
) {
    val effectiveTaxRate: Double
        get() = general.bazaarFlipperUpgrade.taxRate

    val effectiveMaxActiveOrders: Int
        get() = orders.maxActiveOrders.coerceIn(1, general.bazaarFlipperUpgrade.maxBazaarOrderSlots)

    val effectiveActionDelayMs: Long
        get() = if (general.developerMode) orders.actionDelayMs else general.flipSpeed.actionDelayMs

    fun sanitized(): AppConfig = validated().config

    fun validated(): AppConfigValidationResult {
        val fixes = ArrayList<String>()
        val defaults = AppConfig()

        fun clampDouble(name: String, value: Double, min: Double, max: Double, fallback: Double): Double {
            if (!value.isFinite()) {
                fixes.add("$name was non-finite; reset to $fallback")
                return fallback
            }
            val clamped = value.coerceIn(min, max)
            if (clamped != value) fixes.add("$name clamped from $value to $clamped")
            return clamped
        }

        fun clampInt(name: String, value: Int, min: Int, max: Int): Int {
            val clamped = value.coerceIn(min, max)
            if (clamped != value) fixes.add("$name clamped from $value to $clamped")
            return clamped
        }

        fun clampLong(name: String, value: Long, min: Long, max: Long): Long {
            val clamped = value.coerceIn(min, max)
            if (clamped != value) fixes.add("$name clamped from $value to $clamped")
            return clamped
        }

        fun sanitizeUrl(name: String, raw: String, fallback: String): String {
            val trimmed = raw.trim().trimEnd('/')
            val valid = try {
                val uri = URI.create(trimmed)
                val scheme = uri.scheme?.lowercase()
                (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
            } catch (_: Exception) {
                false
            }
            return if (valid) {
                trimmed
            } else {
                fixes.add("$name '$raw' invalid; reset to $fallback")
                fallback
            }
        }

        fun validateHudElement(prefix: String, el: HudElementConfig): HudElementConfig = el.copy(
            offsetX = clampInt("$prefix.offsetX", el.offsetX, -4_000, 4_000),
            offsetY = clampInt("$prefix.offsetY", el.offsetY, -4_000, 4_000),
            scale = clampDouble("$prefix.scale", el.scale, 0.5, 2.5, 1.0),
            opacity = clampDouble("$prefix.opacity", el.opacity, 0.1, 1.0, 0.85),
            rowCount = clampInt("$prefix.rowCount", el.rowCount, 1, 20),
        )

        val rawMinMarginCoins = filters.minMarginCoins
        val repairedMinMarginCoins = if (!rawMinMarginCoins.isFinite() || rawMinMarginCoins > 50_000_000.0) {
            fixes.add("filters.minMarginCoins was $rawMinMarginCoins (>50M slider bug); reset to ${defaults.filters.minMarginCoins}")
            defaults.filters.minMarginCoins
        } else {
            clampDouble("filters.minMarginCoins", rawMinMarginCoins, 0.0, 50_000_000.0, defaults.filters.minMarginCoins)
        }
        val fixedFilters = filters.copy(
            minMarginCoins = repairedMinMarginCoins,
            minMarginPercent = clampDouble("filters.minMarginPercent", filters.minMarginPercent, 0.0, 500.0, defaults.filters.minMarginPercent),
            minHourlyVolume = clampDouble("filters.minHourlyVolume", filters.minHourlyVolume, 0.0, 100_000.0, defaults.filters.minHourlyVolume),
            estimatedFillShare = clampDouble("filters.estimatedFillShare", filters.estimatedFillShare, 0.001, 1.0, defaults.filters.estimatedFillShare),
            minEstimatedProfitPerHour = clampDouble("filters.minEstimatedProfitPerHour", filters.minEstimatedProfitPerHour, 0.0, 500_000_000.0, defaults.filters.minEstimatedProfitPerHour),
            minEstimatedTotalProfitCoins = clampDouble("filters.minEstimatedTotalProfitCoins", filters.minEstimatedTotalProfitCoins, 0.0, 500_000_000.0, defaults.filters.minEstimatedTotalProfitCoins),
            maxOrderBudgetCoins = clampDouble("filters.maxOrderBudgetCoins", filters.maxOrderBudgetCoins, 1_000.0, 5_000_000_000.0, defaults.filters.maxOrderBudgetCoins),
            budgetFractionOfPurse = clampDouble("filters.budgetFractionOfPurse", filters.budgetFractionOfPurse, 0.01, 1.0, defaults.filters.budgetFractionOfPurse),
            pinnedItemScoreBoost = clampDouble("filters.pinnedItemScoreBoost", filters.pinnedItemScoreBoost, 1.0, 3.0, defaults.filters.pinnedItemScoreBoost),
            maxSpreadRatio = clampDouble("filters.maxSpreadRatio", filters.maxSpreadRatio, 1.01, 100.0, defaults.filters.maxSpreadRatio),
            minOrderCount = clampInt("filters.minOrderCount", filters.minOrderCount, 0, 100_000),
            maxResults = clampInt("filters.maxResults", filters.maxResults, 1, 200),
            maxPricePerItem = clampDouble("filters.maxPricePerItem", filters.maxPricePerItem, 0.0, 5_000_000_000.0, defaults.filters.maxPricePerItem),
            orderSizeLimit = clampInt("filters.orderSizeLimit", filters.orderSizeLimit, 1, 71_680),
            manipulationDeviationPercent = clampDouble("filters.manipulationDeviationPercent", filters.manipulationDeviationPercent, 1.0, 10_000.0, defaults.filters.manipulationDeviationPercent),
            manipulationMinVolume = clampDouble("filters.manipulationMinVolume", filters.manipulationMinVolume, 0.0, 100_000.0, defaults.filters.manipulationMinVolume),
            maxSpikeAbove7dMedianPercent = clampDouble("filters.maxSpikeAbove7dMedianPercent", filters.maxSpikeAbove7dMedianPercent, 5.0, 200.0, defaults.filters.maxSpikeAbove7dMedianPercent),
            prePresetMaxOrderBudgetCoins = filters.prePresetMaxOrderBudgetCoins?.takeIf { it.isFinite() }?.coerceIn(1_000.0, 5_000_000_000.0),
        )

        val fixedOrders = orders.copy(
            maxActiveOrders = clampInt("orders.maxActiveOrders", orders.maxActiveOrders, 1, general.bazaarFlipperUpgrade.maxBazaarOrderSlots),
            partialHarvestMinCoins = clampDouble("orders.partialHarvestMinCoins", orders.partialHarvestMinCoins, 100_000.0, 5_000_000_000.0, defaults.orders.partialHarvestMinCoins),
            timedStopLossEscapeMinutes = clampInt("orders.timedStopLossEscapeMinutes", orders.timedStopLossEscapeMinutes, 0, 1_440),
            maxSessionStopLossCoins = clampDouble("orders.maxSessionStopLossCoins", orders.maxSessionStopLossCoins, 0.0, 5_000_000_000.0, defaults.orders.maxSessionStopLossCoins),
            sessionAutoUnwindMinutes = clampInt("orders.sessionAutoUnwindMinutes", orders.sessionAutoUnwindMinutes, 0, 1_440),
            sessionProfitTargetCoins = clampDouble("orders.sessionProfitTargetCoins", orders.sessionProfitTargetCoins, 0.0, 50_000_000_000.0, defaults.orders.sessionProfitTargetCoins),
            sessionDailyLimitStopPercent = clampDouble("orders.sessionDailyLimitStopPercent", orders.sessionDailyLimitStopPercent, 0.0, 100.0, defaults.orders.sessionDailyLimitStopPercent),
            autoRecoveryDelaySec = clampInt("orders.autoRecoveryDelaySec", orders.autoRecoveryDelaySec, 30, 120),
            autoRecoveryMaxRetries = clampInt("orders.autoRecoveryMaxRetries", orders.autoRecoveryMaxRetries, 1, 10),
            confirmPriceTolerancePercent = clampDouble("orders.confirmPriceTolerancePercent", orders.confirmPriceTolerancePercent, 0.0, 100.0, defaults.orders.confirmPriceTolerancePercent),
            minOrderAgeBeforeCancelSec = clampLong("orders.minOrderAgeBeforeCancelSec", orders.minOrderAgeBeforeCancelSec, 0L, 86_400L),
            outbidRelistCooldownSec = clampLong("orders.outbidRelistCooldownSec", orders.outbidRelistCooldownSec, 5L, 3_600L),
            orderCancelMinutesPerMillion = clampDouble("orders.orderCancelMinutesPerMillion", orders.orderCancelMinutesPerMillion, 0.0, 10_000.0, defaults.orders.orderCancelMinutesPerMillion),
            cancelSuppressSec = clampLong("orders.cancelSuppressSec", orders.cancelSuppressSec, 0L, 3_600L),
            actionDelayMs = clampLong("orders.actionDelayMs", orders.actionDelayMs, 50L, 10_000L),
            noRenderFpsCap = ((clampInt("orders.noRenderFpsCap", orders.noRenderFpsCap, 10, 30) / 10) * 10).coerceIn(10, 30),
            dailyBazaarLimitCoins = clampDouble("orders.dailyBazaarLimitCoins", orders.dailyBazaarLimitCoins, 1_000_000.0, 100_000_000_000.0, defaults.orders.dailyBazaarLimitCoins),
            purseFloorReserveCoins = clampDouble("orders.purseFloorReserveCoins", orders.purseFloorReserveCoins, 0.0, 50_000_000_000.0, defaults.orders.purseFloorReserveCoins),
            maxRelistLossPercent = clampDouble("orders.maxRelistLossPercent", orders.maxRelistLossPercent, 0.0, 50.0, defaults.orders.maxRelistLossPercent),
            maxActiveOrdersPerItem = clampInt("orders.maxActiveOrdersPerItem", orders.maxActiveOrdersPerItem, 1, 5),
            maxSingleItemPursePercent = clampDouble("orders.maxSingleItemPursePercent", orders.maxSingleItemPursePercent, 5.0, 100.0, defaults.orders.maxSingleItemPursePercent),
        )

        val fixedDataSource = dataSource.copy(
            coflnetApiBaseUrl = sanitizeUrl("dataSource.coflnetApiBaseUrl", dataSource.coflnetApiBaseUrl, defaults.dataSource.coflnetApiBaseUrl),
            coflnetSessionToken = dataSource.coflnetSessionToken.trim(),
            coflnetPollIntervalSec = clampInt("dataSource.coflnetPollIntervalSec", dataSource.coflnetPollIntervalSec, 10, 3_600),
            coflnetBatchSize = clampInt("dataSource.coflnetBatchSize", dataSource.coflnetBatchSize, 1, 100),
            apiBaseUrl = sanitizeUrl("dataSource.apiBaseUrl", dataSource.apiBaseUrl, defaults.dataSource.apiBaseUrl),
            apiKey = dataSource.apiKey.trim(),
            bazaarApiPollIntervalSec = clampInt("dataSource.bazaarApiPollIntervalSec", dataSource.bazaarApiPollIntervalSec, 10, 3_600),
            staleDataThresholdSec = clampInt("dataSource.staleDataThresholdSec", dataSource.staleDataThresholdSec, 15, 3_600),
            requestTimeoutSec = clampInt("dataSource.requestTimeoutSec", dataSource.requestTimeoutSec, 3, 120),
            historyRetentionMinutes = clampInt("dataSource.historyRetentionMinutes", dataSource.historyRetentionMinutes, 5, 10_080),
        )

        val fixedHud = hud.copy(
            refScreenWidth = clampInt("hud.refScreenWidth", hud.refScreenWidth, 0, 16_000),
            refScreenHeight = clampInt("hud.refScreenHeight", hud.refScreenHeight, 0, 16_000),
            topFlips = validateHudElement("hud.topFlips", hud.topFlips),
            activeOrders = validateHudElement("hud.activeOrders", hud.activeOrders),
            sessionProfit = validateHudElement("hud.sessionProfit", hud.sessionProfit),
            dataAge = validateHudElement("hud.dataAge", hud.dataAge),
        )

        val sanitizedThemeImage = com.bazaarflipper.ui.theme.ImagePaletteExtractor.sanitizeImageFileName(appearance.themeImageFile)
        if (appearance.themeImageFile.isNotBlank() && sanitizedThemeImage.isEmpty()) {
            fixes.add("appearance.themeImageFile '${appearance.themeImageFile}' was invalid; cleared")
        }
        val sanitizedFontId = com.bazaarflipper.ui.theme.ClientFontCatalog.sanitizeFontId(appearance.fontId)
        if (appearance.fontId.isNotBlank() && !appearance.fontId.equals(sanitizedFontId, ignoreCase = true)) {
            fixes.add("appearance.fontId '${appearance.fontId}' was invalid; reset to $sanitizedFontId")
        }
        val fixedAppearance = appearance.copy(
            themeId = appearance.themeId.trim().ifEmpty {
                fixes.add("appearance.themeId was blank; reset to dark")
                "dark"
            },
            uiScale = clampDouble("appearance.uiScale", appearance.uiScale, 0.75, 2.0, 1.0),
            backgroundOpacity = clampDouble("appearance.backgroundOpacity", appearance.backgroundOpacity, 0.1, 1.0, 0.85),
            fontId = sanitizedFontId,
            themeImageFile = sanitizedThemeImage,
            themeImageTintOpacity = clampDouble(
                "appearance.themeImageTintOpacity",
                appearance.themeImageTintOpacity,
                0.0,
                0.95,
                defaults.appearance.themeImageTintOpacity,
            ),
        )

        val fixedFlipTable = flipTable.copy(
            visibleColumns = flipTable.visibleColumns.ifEmpty {
                fixes.add("flipTable.visibleColumns was empty; reset to defaults")
                defaults.flipTable.visibleColumns
            },
            sortColumn = flipTable.sortColumn.trim().ifEmpty { "score" },
        )
        val fixedTableColumns = FlipPresets.sanitizeColumns(tableColumns)

        val fixedAdvanced = advanced.copy(
            debugLogMaxBytes = clampLong("advanced.debugLogMaxBytes", advanced.debugLogMaxBytes, 65_536L, 52_428_800L),
            stuckTimeoutMs = clampLong("advanced.stuckTimeoutMs", advanced.stuckTimeoutMs, 3_000L, 120_000L),
            cooldownBackoffMs = clampLong("advanced.cooldownBackoffMs", advanced.cooldownBackoffMs, 500L, 60_000L),
            guiSettleTicks = clampInt("advanced.guiSettleTicks", advanced.guiSettleTicks, 1, 20),
        )

        val fixedVersion = if (schemaVersion != CURRENT_SCHEMA_VERSION) {
            fixes.add("schemaVersion normalized from $schemaVersion to $CURRENT_SCHEMA_VERSION")
            CURRENT_SCHEMA_VERSION
        } else {
            schemaVersion
        }

        val fixedGeneral = general.copy(
            riskAgreementAcceptedVersion = general.riskAgreementAcceptedVersion.coerceAtLeast(0),
            riskAgreementAcceptedAtEpochMs = general.riskAgreementAcceptedAtEpochMs.coerceAtLeast(0L),
            lastSeenChangelogVersion = ChangelogCatalog.normalizeVersion(general.lastSeenChangelogVersion),
            lastNotifiedChangelogVersion = ChangelogCatalog.normalizeVersion(general.lastNotifiedChangelogVersion),
        )

        return AppConfigValidationResult(
            config = copy(
                schemaVersion = fixedVersion,
                general = fixedGeneral,
                filters = fixedFilters,
                orders = fixedOrders,
                dataSource = fixedDataSource,
                hud = fixedHud,
                appearance = fixedAppearance,
                flipTable = fixedFlipTable,
                tableColumns = fixedTableColumns,
                advanced = fixedAdvanced,
            ),
            fixes = fixes,
        )
    }

    fun toLegacyModConfig(): ModConfig = ModConfig(
        bazaarFlipperUpgrade = general.bazaarFlipperUpgrade,
        developerMode = general.developerMode,
        updateCheckEnabled = general.updateCheckEnabled,
        flipStyle = general.flipStyle,
        flipSpeed = general.flipSpeed,
        minMarginCoins = filters.minMarginCoins,
        minMarginPercent = filters.minMarginPercent,
        minHourlyVolume = filters.minHourlyVolume,
        preferKnownVolume = filters.preferKnownVolume,
        estimatedFillShare = filters.estimatedFillShare,
        minEstimatedProfitPerHour = filters.minEstimatedProfitPerHour,
        minEstimatedTotalProfitCoins = filters.minEstimatedTotalProfitCoins,
        maxOrderBudgetCoins = filters.maxOrderBudgetCoins,
        budgetFractionOfPurse = filters.budgetFractionOfPurse,
        pinnedItemScoreBoost = filters.pinnedItemScoreBoost,
        maxSpreadRatio = filters.maxSpreadRatio,
        minOrderCount = filters.minOrderCount,
        applyUndercut = filters.applyUndercut,
        requireVerifiedBazaarCatalog = filters.requireVerifiedBazaarCatalog,
        excludeGardenMutations = filters.excludeGardenMutations,
        excludeEssence = filters.excludeEssence,
        excludeShards = filters.excludeShards,
        excludeUnstackables = filters.excludeUnstackables,
        excludeEnchantedBooks = filters.excludeEnchantedBooks,
        maxResults = filters.maxResults,
        maxPricePerItem = filters.maxPricePerItem,
        orderSizeLimit = filters.orderSizeLimit,
        allowedCategories = filters.allowedCategories,
        pinnedItems = flipTable.pinnedItems,
        favoritesOnly = filters.favoritesOnly,
        blacklistedItems = filters.blacklist,
        manipulationWarningEnabled = filters.manipulationWarningEnabled,
        manipulationDeviationPercent = filters.manipulationDeviationPercent,
        manipulationMinVolume = filters.manipulationMinVolume,
        excludeManipulatedFlips = filters.excludeManipulatedFlips,
        spikeRejectionEnabled = filters.spikeRejectionEnabled,
        maxSpikeAbove7dMedianPercent = filters.maxSpikeAbove7dMedianPercent,
        sortBy = filters.sortBy,
        sortAscending = filters.sortAscending,
        marketSourceMode = dataSource.marketSourceMode,
        bazaarNavigationMode = orders.bazaarNavigationMode,
        coflnetApiBaseUrl = dataSource.coflnetApiBaseUrl,
        coflnetSessionToken = dataSource.coflnetSessionToken,
        coflnetPollIntervalSec = dataSource.coflnetPollIntervalSec,
        coflnetBatchSize = dataSource.coflnetBatchSize,
        apiBaseUrl = dataSource.apiBaseUrl,
        apiKey = dataSource.apiKey,
        bazaarApiPollIntervalSec = dataSource.bazaarApiPollIntervalSec,
        maxActiveOrders = orders.maxActiveOrders,
        dynamicSlotScalingEnabled = orders.dynamicSlotScalingEnabled,
        earlyPartialBuyHarvestEnabled = orders.earlyPartialBuyHarvestEnabled,
        partialHarvestMinCoins = orders.partialHarvestMinCoins,
        timedStopLossEscapeMinutes = orders.timedStopLossEscapeMinutes,
        maxSessionStopLossCoins = orders.maxSessionStopLossCoins,
        sessionAutoUnwindMinutes = orders.sessionAutoUnwindMinutes,
        sessionProfitTargetCoins = orders.sessionProfitTargetCoins,
        sessionDailyLimitStopPercent = orders.sessionDailyLimitStopPercent,
        autoRecoveryEnabled = orders.autoRecoveryEnabled,
        autoRecoveryDelaySec = orders.autoRecoveryDelaySec,
        autoRecoveryMaxRetries = orders.autoRecoveryMaxRetries,
        discordWebhookAlertsEnabled = orders.discordWebhookAlertsEnabled,
        discordHourlySummaryEnabled = orders.discordHourlySummaryEnabled,
        requireLivePurseForAutoBuy = orders.requireLivePurseForAutoBuy,
        confirmPriceTolerancePercent = orders.confirmPriceTolerancePercent,
        minOrderAgeBeforeCancelSec = orders.minOrderAgeBeforeCancelSec,
        outbidRelistCooldownSec = orders.outbidRelistCooldownSec,
        orderCancelMinutesPerMillion = orders.orderCancelMinutesPerMillion,
        cancelSuppressSec = orders.cancelSuppressSec,
        actionDelayMs = orders.actionDelayMs,
        thinkPauseEnabled = orders.thinkPauseEnabled,
        backgroundRunAndUngrabMouse = orders.backgroundRunAndUngrabMouse,
        autoNoRenderWhileFlipping = orders.autoNoRenderWhileFlipping,
        noRenderFpsCap = orders.noRenderFpsCap,
        alertOnAutomationPause = orders.alertOnAutomationPause,
        humanizedPacingEnabled = orders.humanizedPacingEnabled,
        naturalBreaksEnabled = orders.naturalBreaksEnabled,
        dailyBazaarLimitCoins = orders.dailyBazaarLimitCoins,
        maxRelistLossPercent = orders.maxRelistLossPercent,
        maxActiveOrdersPerItem = orders.maxActiveOrdersPerItem,
        maxSingleItemPursePercent = orders.maxSingleItemPursePercent,
        purseFloorReserveCoins = orders.purseFloorReserveCoins,
        hudEnabled = hud.enabled,
        hudX = hud.topFlips.offsetX.coerceAtLeast(0),
        hudY = hud.topFlips.offsetY.coerceAtLeast(0),
        debugLogging = advanced.debugLogging,
    )

    companion object {
        const val CURRENT_SCHEMA_VERSION = 18

        fun fromLegacyModConfig(legacy: ModConfig, base: AppConfig = AppConfig()): AppConfig =
            base.copy(
                schemaVersion = CURRENT_SCHEMA_VERSION,
                general = base.general.copy(
                    bazaarFlipperUpgrade = legacy.bazaarFlipperUpgrade,
                    developerMode = legacy.developerMode,
                    updateCheckEnabled = legacy.updateCheckEnabled,
                    flipStyle = legacy.flipStyle,
                    flipSpeed = legacy.flipSpeed,
                ),
                filters = base.filters.copy(
                    minMarginCoins = legacy.minMarginCoins,
                    minMarginPercent = legacy.minMarginPercent,
                    minHourlyVolume = legacy.minHourlyVolume,
                    preferKnownVolume = legacy.preferKnownVolume,
                    estimatedFillShare = legacy.estimatedFillShare,
                    minEstimatedProfitPerHour = legacy.minEstimatedProfitPerHour,
                    minEstimatedTotalProfitCoins = legacy.minEstimatedTotalProfitCoins,
                    maxOrderBudgetCoins = legacy.maxOrderBudgetCoins,
                    budgetFractionOfPurse = legacy.budgetFractionOfPurse,
                    pinnedItemScoreBoost = legacy.pinnedItemScoreBoost,
                    maxSpreadRatio = legacy.maxSpreadRatio,
                    minOrderCount = legacy.minOrderCount,
                    applyUndercut = legacy.applyUndercut,
                    requireVerifiedBazaarCatalog = legacy.requireVerifiedBazaarCatalog,
                    excludeGardenMutations = legacy.excludeGardenMutations,
                    excludeEssence = legacy.excludeEssence,
                    excludeShards = legacy.excludeShards,
                    excludeUnstackables = legacy.excludeUnstackables,
                    excludeEnchantedBooks = legacy.excludeEnchantedBooks,
                    maxResults = legacy.maxResults,
                    maxPricePerItem = legacy.maxPricePerItem,
                    orderSizeLimit = legacy.orderSizeLimit,
                    allowedCategories = legacy.allowedCategories,
                    favoritesOnly = legacy.favoritesOnly,
                    blacklist = legacy.blacklistedItems,
                    manipulationWarningEnabled = legacy.manipulationWarningEnabled,
                    manipulationDeviationPercent = legacy.manipulationDeviationPercent,
                    manipulationMinVolume = legacy.manipulationMinVolume,
                    excludeManipulatedFlips = legacy.excludeManipulatedFlips,
                    spikeRejectionEnabled = legacy.spikeRejectionEnabled,
                    maxSpikeAbove7dMedianPercent = legacy.maxSpikeAbove7dMedianPercent,
                    sortBy = legacy.sortBy,
                    sortAscending = legacy.sortAscending,
                ),
                orders = base.orders.copy(
                    bazaarNavigationMode = legacy.bazaarNavigationMode,
                    maxActiveOrders = legacy.maxActiveOrders,
                    dynamicSlotScalingEnabled = legacy.dynamicSlotScalingEnabled,
                    earlyPartialBuyHarvestEnabled = legacy.earlyPartialBuyHarvestEnabled,
                    partialHarvestMinCoins = legacy.partialHarvestMinCoins,
                    timedStopLossEscapeMinutes = legacy.timedStopLossEscapeMinutes,
                    maxSessionStopLossCoins = legacy.maxSessionStopLossCoins,
                    sessionAutoUnwindMinutes = legacy.sessionAutoUnwindMinutes,
                    sessionProfitTargetCoins = legacy.sessionProfitTargetCoins,
                    sessionDailyLimitStopPercent = legacy.sessionDailyLimitStopPercent,
                    autoRecoveryEnabled = legacy.autoRecoveryEnabled,
                    autoRecoveryDelaySec = legacy.autoRecoveryDelaySec,
                    autoRecoveryMaxRetries = legacy.autoRecoveryMaxRetries,
                    discordWebhookAlertsEnabled = legacy.discordWebhookAlertsEnabled,
                    discordHourlySummaryEnabled = legacy.discordHourlySummaryEnabled,
                    requireLivePurseForAutoBuy = legacy.requireLivePurseForAutoBuy,
                    confirmPriceTolerancePercent = legacy.confirmPriceTolerancePercent,
                    minOrderAgeBeforeCancelSec = legacy.minOrderAgeBeforeCancelSec,
                    outbidRelistCooldownSec = legacy.outbidRelistCooldownSec,
                    orderCancelMinutesPerMillion = legacy.orderCancelMinutesPerMillion,
                    cancelSuppressSec = legacy.cancelSuppressSec,
                    actionDelayMs = legacy.actionDelayMs,
                    thinkPauseEnabled = legacy.thinkPauseEnabled,
                    backgroundRunAndUngrabMouse = legacy.backgroundRunAndUngrabMouse,
                    autoNoRenderWhileFlipping = legacy.autoNoRenderWhileFlipping,
                    noRenderFpsCap = legacy.noRenderFpsCap,
                    alertOnAutomationPause = legacy.alertOnAutomationPause,
                    humanizedPacingEnabled = legacy.humanizedPacingEnabled,
                    naturalBreaksEnabled = legacy.naturalBreaksEnabled,
                    dailyBazaarLimitCoins = legacy.dailyBazaarLimitCoins,
                    maxRelistLossPercent = legacy.maxRelistLossPercent,
                    maxActiveOrdersPerItem = legacy.maxActiveOrdersPerItem,
                    maxSingleItemPursePercent = legacy.maxSingleItemPursePercent,
                    purseFloorReserveCoins = legacy.purseFloorReserveCoins,
                ),
                dataSource = base.dataSource.copy(
                    marketSourceMode = legacy.marketSourceMode,
                    coflnetApiBaseUrl = legacy.coflnetApiBaseUrl,
                    coflnetSessionToken = legacy.coflnetSessionToken,
                    coflnetPollIntervalSec = legacy.coflnetPollIntervalSec,
                    coflnetBatchSize = legacy.coflnetBatchSize,
                    apiBaseUrl = legacy.apiBaseUrl,
                    apiKey = legacy.apiKey,
                    bazaarApiPollIntervalSec = legacy.bazaarApiPollIntervalSec,
                ),
                hud = base.hud.copy(
                    enabled = legacy.hudEnabled,
                ),
                flipTable = base.flipTable.copy(
                    pinnedItems = legacy.pinnedItems,
                ),
                advanced = base.advanced.copy(debugLogging = legacy.debugLogging),
            )
    }
}
