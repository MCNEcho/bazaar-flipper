package com.bazaarflipper.config.model

import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.FlipSortBy
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.engine.FlipPresets
import kotlinx.serialization.Serializable
import java.net.URI

@Serializable
enum class FlipSortMode {
    SCORE,
    NET_PROFIT,
    ROI_PERCENT,
    HOURLY_VOLUME,
    EST_PROFIT_PER_HOUR,
    ITEM_NAME,
}

@Serializable
enum class FilterPreset {
    CUSTOM,
    SAFE,
    BALANCED,
    HIGH_MARGIN,
    HIGH_VOLUME,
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
enum class GraphStyle {
    LINE,
    AREA,
    BAR,
    STEP,
    SPARKLINE,
}

@Serializable
data class GeneralConfig(
    val bazaarFlipperUpgrade: BazaarTaxTier = BazaarTaxTier.NONE,
    val onboardingCompleted: Boolean = false,
    val activeProfileName: String = "Default",
    val compactNumbers: Boolean = true,
    val showItemIcons: Boolean = true,
    val fuckItWeBallMode: Boolean = false,
    val showAdvancedSettings: Boolean = false,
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
    val excludeManipulatedFlips: Boolean = false,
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
    val minHourlyVolume: Double = 5.0,
    val preferKnownVolume: Boolean = true,
    val estimatedFillShare: Double = 0.15,
    val minEstimatedProfitPerHour: Double = 100_000.0,
    val minEstimatedTotalProfitCoins: Double = 0.0,
    val maxOrderBudgetCoins: Double = 50_000_000.0,
    val budgetFractionOfPurse: Double = 0.20,
    val pinnedItemScoreBoost: Double = 1.5,
    val maxSpreadRatio: Double = 10.0,
    val minOrderCount: Int = 1,
    val applyUndercut: Boolean = true,
    val requireVerifiedBazaarCatalog: Boolean = true,
    val excludeGardenMutations: Boolean = true,
    val maxResults: Int = 20,
    val maxPricePerItem: Double = 0.0,
    val orderSizeLimit: Int = 71_680,
    val sortMode: FlipSortMode = FlipSortMode.SCORE,
    val sortBy: FlipSortBy = FlipSortBy.SCORE,
    val sortAscending: Boolean = false,
    val activePreset: FilterPreset = FilterPreset.BALANCED,
    val allowedCategories: Set<String> = emptySet(),
    val excludedCategories: Set<String> = emptySet(),
    val favoritesOnly: Boolean = false,
    val blacklist: Set<String> = emptySet(),
    val watchlist: Set<String> = emptySet(),
    val manipulationWarningEnabled: Boolean = true,
    val manipulationDeviationPercent: Double = 12.0,
    val manipulationMinVolume: Double = 25.0,
    val excludeManipulatedFlips: Boolean = false,
    val presets: Map<String, FilterPresetValues> = FlipPresets.DEFAULT_BUILT_IN_PRESETS,
)

@Serializable
data class OrdersAndAutomationConfig(
    val bazaarNavigationMode: BazaarNavigationMode = BazaarNavigationMode.SEARCH_SIGN,
    val maxActiveOrders: Int = 14,
    val requireLivePurseForAutoBuy: Boolean = true,
    val confirmPriceTolerancePercent: Double = 10.0,
    val minOrderAgeBeforeCancelSec: Long = 300L,
    val outbidRelistCooldownSec: Long = 20L,
    val orderCancelMinutesPerMillion: Double = 15.0,
    val cancelSuppressSec: Long = 30L,
    val actionDelayMs: Long = 350L,
    val thinkPauseEnabled: Boolean = true,
    val backgroundRunAndUngrabMouse: Boolean = true,
    val dailyBazaarLimitCoins: Double = 15_000_000_000.0,
    val maxRelistLossPercent: Double = 5.0,
    val maxActiveOrdersPerItem: Int = 1,
    val maxSingleItemPursePercent: Double = 25.0,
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
    val auctionApiEnabled: Boolean = false,
    val auctionApiPollIntervalSec: Int = 60,
    val auctionMaxPagesPerPoll: Int = 50,
    val staleDataThresholdSec: Int = 120,
    val requestTimeoutSec: Int = 15,
    val historyRetentionMinutes: Int = 180,
)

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
    val hideInF1: Boolean = true,
    val hideInF3: Boolean = true,
    val hideOutsideSkyBlock: Boolean = false,
    val hideInMenus: Boolean = false,
    val snapEnabled: Boolean = true,
    val showGrid: Boolean = false,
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
    val watchlist: HudElementConfig = HudElementConfig(
        visible = false,
        anchor = HudAnchor.MIDDLE_LEFT,
        offsetX = 8,
        offsetY = 0,
        rowCount = 5,
    ),
    val miniGraph: HudElementConfig = HudElementConfig(
        visible = false,
        anchor = HudAnchor.BOTTOM_LEFT,
        offsetX = 8,
        offsetY = -36,
        rowCount = 1,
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
data class AppearanceConfig(
    val themeId: String = "dark",
    val uiScale: Double = 1.0,
    val backgroundOpacity: Double = 0.85,
    val blurEnabled: Boolean = true,
    val roundedCorners: Boolean = true,
    val density: UiDensity = UiDensity.COZY,
    val animationsEnabled: Boolean = true,
    val reduceMotion: Boolean = false,
)

@Serializable
data class GraphConfig(
    val defaultStyle: GraphStyle = GraphStyle.LINE,
    val defaultWindowMinutes: Int = 60,
    val maxSamplesPerItem: Int = 720,
    val showGridLines: Boolean = true,
    val showLegend: Boolean = true,
    val showTradeMarkers: Boolean = true,
    val smoothingEnabled: Boolean = false,
    val pauseUpdates: Boolean = false,
)

@Serializable
data class AlertChannelConfig(
    val enabled: Boolean = false,
    val toast: Boolean = true,
    val chat: Boolean = false,
    val title: Boolean = false,
    val sound: Boolean = false,
)

@Serializable
data class AlertConfig(
    val enabled: Boolean = true,
    val suppressOnStaleData: Boolean = true,
    val cooldownSec: Int = 30,
    val soundVolume: Double = 0.6,
    val orderFilled: AlertChannelConfig = AlertChannelConfig(
        enabled = true,
        toast = true,
        chat = true,
        title = false,
        sound = true,
    ),
    val outbid: AlertChannelConfig = AlertChannelConfig(
        enabled = true,
        toast = true,
        chat = true,
        title = false,
        sound = false,
    ),
    val targetPrice: AlertChannelConfig = AlertChannelConfig(
        enabled = false,
        toast = true,
        chat = false,
        title = false,
        sound = false,
    ),
    val marginThreshold: AlertChannelConfig = AlertChannelConfig(
        enabled = false,
        toast = true,
        chat = false,
        title = false,
        sound = false,
    ),
    val priceSpike: AlertChannelConfig = AlertChannelConfig(
        enabled = true,
        toast = true,
        chat = true,
        title = false,
        sound = false,
    ),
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
    val profileAutoSwitch: Boolean = false,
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
    val graphs: GraphConfig = GraphConfig(),
    val alerts: AlertConfig = AlertConfig(),
    val flipTable: FlipTableConfig = FlipTableConfig(),
    val tableColumns: List<TableColumnConfig> = FlipPresets.DEFAULT_TABLE_COLUMNS,
    val advanced: AdvancedConfig = AdvancedConfig(),
) {
    val effectiveTaxRate: Double
        get() = general.bazaarFlipperUpgrade.taxRate

    val effectiveMaxActiveOrders: Int
        get() = orders.maxActiveOrders.coerceIn(1, general.bazaarFlipperUpgrade.maxBazaarOrderSlots)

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

        val fixedGeneral = general.copy(
            activeProfileName = general.activeProfileName.trim().ifEmpty {
                fixes.add("general.activeProfileName was blank; reset to Default")
                "Default"
            },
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
        )

        val fixedOrders = orders.copy(
            maxActiveOrders = clampInt("orders.maxActiveOrders", orders.maxActiveOrders, 1, fixedGeneral.bazaarFlipperUpgrade.maxBazaarOrderSlots),
            confirmPriceTolerancePercent = clampDouble("orders.confirmPriceTolerancePercent", orders.confirmPriceTolerancePercent, 0.0, 100.0, defaults.orders.confirmPriceTolerancePercent),
            minOrderAgeBeforeCancelSec = clampLong("orders.minOrderAgeBeforeCancelSec", orders.minOrderAgeBeforeCancelSec, 0L, 86_400L),
            outbidRelistCooldownSec = clampLong("orders.outbidRelistCooldownSec", orders.outbidRelistCooldownSec, 5L, 3_600L),
            orderCancelMinutesPerMillion = clampDouble("orders.orderCancelMinutesPerMillion", orders.orderCancelMinutesPerMillion, 0.0, 10_000.0, defaults.orders.orderCancelMinutesPerMillion),
            cancelSuppressSec = clampLong("orders.cancelSuppressSec", orders.cancelSuppressSec, 0L, 3_600L),
            actionDelayMs = clampLong("orders.actionDelayMs", orders.actionDelayMs, 50L, 10_000L),
            dailyBazaarLimitCoins = clampDouble("orders.dailyBazaarLimitCoins", orders.dailyBazaarLimitCoins, 1_000_000.0, 100_000_000_000.0, defaults.orders.dailyBazaarLimitCoins),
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
            bazaarApiPollIntervalSec = clampInt("dataSource.bazaarApiPollIntervalSec", dataSource.bazaarApiPollIntervalSec, 5, 3_600),
            auctionApiPollIntervalSec = clampInt("dataSource.auctionApiPollIntervalSec", dataSource.auctionApiPollIntervalSec, 15, 3_600),
            auctionMaxPagesPerPoll = clampInt("dataSource.auctionMaxPagesPerPoll", dataSource.auctionMaxPagesPerPoll, 1, 200),
            staleDataThresholdSec = clampInt("dataSource.staleDataThresholdSec", dataSource.staleDataThresholdSec, 15, 3_600),
            requestTimeoutSec = clampInt("dataSource.requestTimeoutSec", dataSource.requestTimeoutSec, 3, 120),
            historyRetentionMinutes = clampInt("dataSource.historyRetentionMinutes", dataSource.historyRetentionMinutes, 5, 10_080),
        )

        val fixedHud = hud.copy(
            topFlips = validateHudElement("hud.topFlips", hud.topFlips),
            activeOrders = validateHudElement("hud.activeOrders", hud.activeOrders),
            sessionProfit = validateHudElement("hud.sessionProfit", hud.sessionProfit),
            watchlist = validateHudElement("hud.watchlist", hud.watchlist),
            miniGraph = validateHudElement("hud.miniGraph", hud.miniGraph),
            dataAge = validateHudElement("hud.dataAge", hud.dataAge),
        )

        val fixedAppearance = appearance.copy(
            themeId = appearance.themeId.trim().ifEmpty {
                fixes.add("appearance.themeId was blank; reset to dark")
                "dark"
            },
            uiScale = clampDouble("appearance.uiScale", appearance.uiScale, 0.75, 2.0, 1.0),
            backgroundOpacity = clampDouble("appearance.backgroundOpacity", appearance.backgroundOpacity, 0.1, 1.0, 0.85),
        )

        val fixedGraphs = graphs.copy(
            defaultWindowMinutes = clampInt("graphs.defaultWindowMinutes", graphs.defaultWindowMinutes, 5, 10_080),
            maxSamplesPerItem = clampInt("graphs.maxSamplesPerItem", graphs.maxSamplesPerItem, 60, 10_000),
        )

        val fixedAlerts = alerts.copy(
            cooldownSec = clampInt("alerts.cooldownSec", alerts.cooldownSec, 0, 3_600),
            soundVolume = clampDouble("alerts.soundVolume", alerts.soundVolume, 0.0, 1.0, 0.6),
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

        return AppConfigValidationResult(
            config = copy(
                schemaVersion = fixedVersion,
                general = fixedGeneral,
                filters = fixedFilters,
                orders = fixedOrders,
                dataSource = fixedDataSource,
                hud = fixedHud,
                appearance = fixedAppearance,
                graphs = fixedGraphs,
                alerts = fixedAlerts,
                flipTable = fixedFlipTable,
                tableColumns = fixedTableColumns,
                advanced = fixedAdvanced,
            ),
            fixes = fixes,
        )
    }

    fun toLegacyModConfig(): ModConfig = ModConfig(
        bazaarFlipperUpgrade = general.bazaarFlipperUpgrade,
        fuckItWeBallMode = general.fuckItWeBallMode,
        showAdvancedSettings = general.showAdvancedSettings,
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
        auctionApiEnabled = dataSource.auctionApiEnabled,
        auctionApiPollIntervalSec = dataSource.auctionApiPollIntervalSec,
        auctionMaxPagesPerPoll = dataSource.auctionMaxPagesPerPoll,
        maxActiveOrders = orders.maxActiveOrders,
        requireLivePurseForAutoBuy = orders.requireLivePurseForAutoBuy,
        confirmPriceTolerancePercent = orders.confirmPriceTolerancePercent,
        minOrderAgeBeforeCancelSec = orders.minOrderAgeBeforeCancelSec,
        outbidRelistCooldownSec = orders.outbidRelistCooldownSec,
        orderCancelMinutesPerMillion = orders.orderCancelMinutesPerMillion,
        cancelSuppressSec = orders.cancelSuppressSec,
        actionDelayMs = orders.actionDelayMs,
        thinkPauseEnabled = orders.thinkPauseEnabled,
        backgroundRunAndUngrabMouse = orders.backgroundRunAndUngrabMouse,
        dailyBazaarLimitCoins = orders.dailyBazaarLimitCoins,
        maxRelistLossPercent = orders.maxRelistLossPercent,
        maxActiveOrdersPerItem = orders.maxActiveOrdersPerItem,
        maxSingleItemPursePercent = orders.maxSingleItemPursePercent,
        hudEnabled = hud.enabled,
        hudX = hud.topFlips.offsetX.coerceAtLeast(0),
        hudY = hud.topFlips.offsetY.coerceAtLeast(0),
        debugLogging = advanced.debugLogging,
    )

    companion object {
        const val CURRENT_SCHEMA_VERSION = 6

        fun fromLegacyModConfig(legacy: ModConfig, base: AppConfig = AppConfig()): AppConfig =
            base.copy(
                schemaVersion = CURRENT_SCHEMA_VERSION,
                general = base.general.copy(
                    bazaarFlipperUpgrade = legacy.bazaarFlipperUpgrade,
                    fuckItWeBallMode = legacy.fuckItWeBallMode,
                    showAdvancedSettings = legacy.showAdvancedSettings,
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
                    sortBy = legacy.sortBy,
                    sortAscending = legacy.sortAscending,
                ),
                orders = base.orders.copy(
                    bazaarNavigationMode = legacy.bazaarNavigationMode,
                    maxActiveOrders = legacy.maxActiveOrders,
                    requireLivePurseForAutoBuy = legacy.requireLivePurseForAutoBuy,
                    confirmPriceTolerancePercent = legacy.confirmPriceTolerancePercent,
                    minOrderAgeBeforeCancelSec = legacy.minOrderAgeBeforeCancelSec,
                    outbidRelistCooldownSec = legacy.outbidRelistCooldownSec,
                    orderCancelMinutesPerMillion = legacy.orderCancelMinutesPerMillion,
                    cancelSuppressSec = legacy.cancelSuppressSec,
                    actionDelayMs = legacy.actionDelayMs,
                    thinkPauseEnabled = legacy.thinkPauseEnabled,
                    backgroundRunAndUngrabMouse = legacy.backgroundRunAndUngrabMouse,
                    dailyBazaarLimitCoins = legacy.dailyBazaarLimitCoins,
                    maxRelistLossPercent = legacy.maxRelistLossPercent,
                    maxActiveOrdersPerItem = legacy.maxActiveOrdersPerItem,
                    maxSingleItemPursePercent = legacy.maxSingleItemPursePercent,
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
                    auctionApiEnabled = legacy.auctionApiEnabled,
                    auctionApiPollIntervalSec = legacy.auctionApiPollIntervalSec,
                    auctionMaxPagesPerPoll = legacy.auctionMaxPagesPerPoll,
                ),
                hud = base.hud.copy(
                    enabled = legacy.hudEnabled,
                    topFlips = base.hud.topFlips.copy(
                        anchor = HudAnchor.TOP_LEFT,
                        offsetX = legacy.hudX,
                        offsetY = legacy.hudY,
                    ),
                ),
                flipTable = base.flipTable.copy(
                    pinnedItems = legacy.pinnedItems,
                ),
                advanced = base.advanced.copy(debugLogging = legacy.debugLogging),
            )
    }
}
