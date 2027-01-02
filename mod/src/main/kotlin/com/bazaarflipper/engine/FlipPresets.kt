package com.bazaarflipper.engine

import com.bazaarflipper.config.FlipSortBy
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterPreset
import com.bazaarflipper.config.model.FilterPresetValues
import com.bazaarflipper.config.model.TableColumnConfig
import com.bazaarflipper.market.GuiBazaarMarketSource

object FlipPresets {
    val EDITABLE_PRESETS: List<FilterPreset> = listOf(
        FilterPreset.BALANCED,
        FilterPreset.HIGH_MARGIN,
        FilterPreset.SAFE,
        FilterPreset.HIGH_VOLUME,
        FilterPreset.LARGE_PURSE,
    )

    val DEFAULT_BUILT_IN_PRESETS: Map<String, FilterPresetValues> = linkedMapOf(
        FilterPreset.BALANCED.name to FilterPresetValues(
            minMarginCoins = 100.0,
            minMarginPercent = 0.5,
            minHourlyVolume = 15.0,
            minEstimatedProfitPerHour = 100_000.0,
            estimatedFillShare = 0.15,
            maxSpreadRatio = 1.35,
            excludeManipulatedFlips = true,
            maxActiveOrders = 8,
            outbidRelistCooldownSec = 45L,
            budgetFractionOfPurse = 0.20,
            flipStyle = FlipStyle.ACTIVE,
        ),
        FilterPreset.HIGH_MARGIN.name to FilterPresetValues(
            minMarginCoins = 5_000.0,
            minMarginPercent = 2.0,
            minHourlyVolume = 15.0,
            minEstimatedProfitPerHour = 350_000.0,
            estimatedFillShare = 0.12,
            maxSpreadRatio = 1.50,
            excludeManipulatedFlips = true,
            maxActiveOrders = 6,
            outbidRelistCooldownSec = 60L,
            budgetFractionOfPurse = 0.25,
            flipStyle = FlipStyle.ACTIVE,
        ),
        FilterPreset.SAFE.name to FilterPresetValues(
            minMarginCoins = 250.0,
            minMarginPercent = 1.5,
            minHourlyVolume = 80.0,
            minEstimatedProfitPerHour = 300_000.0,
            estimatedFillShare = 0.12,
            maxSpreadRatio = 1.25,
            excludeManipulatedFlips = true,
            maxActiveOrders = 6,
            outbidRelistCooldownSec = 60L,
            budgetFractionOfPurse = 0.18,
            flipStyle = FlipStyle.ACTIVE,
        ),
        FilterPreset.HIGH_VOLUME.name to FilterPresetValues(
            minMarginCoins = 50.0,
            minMarginPercent = 0.6,
            minHourlyVolume = 150.0,
            minEstimatedProfitPerHour = 250_000.0,
            estimatedFillShare = 0.20,
            maxSpreadRatio = 1.28,
            excludeManipulatedFlips = true,
            maxActiveOrders = 10,
            outbidRelistCooldownSec = 35L,
            budgetFractionOfPurse = 0.15,
            flipStyle = FlipStyle.ACTIVE,
        ),
        FilterPreset.LARGE_PURSE.name to FilterPresetValues(
            minMarginCoins = 2_500.0,
            minMarginPercent = 1.5,
            minHourlyVolume = 30.0,
            minEstimatedProfitPerHour = 1_000_000.0,
            estimatedFillShare = 0.20,
            maxSpreadRatio = 1.45,
            excludeManipulatedFlips = true,
            maxActiveOrders = 11,
            outbidRelistCooldownSec = 45L,
            budgetFractionOfPurse = 0.25,
            flipStyle = FlipStyle.ACTIVE,
            maxOrderBudgetCoins = 250_000_000.0,
            dynamicSlotScalingEnabled = true,
        ),
    )

    val DEFAULT_TABLE_COLUMNS: List<TableColumnConfig> = listOf(
        TableColumnConfig("item", visible = true, width = 92),
        TableColumnConfig("net", visible = true, width = 42),
        TableColumnConfig("roi", visible = true, width = 34),
        TableColumnConfig("fill", visible = true, width = 32),
        TableColumnConfig("estHr", visible = true, width = 48),
        TableColumnConfig("vol", visible = false, width = 42),
        TableColumnConfig("trend", visible = false, width = 28),
        TableColumnConfig("capital", visible = false, width = 44),
    )

    fun valuesFor(config: AppConfig, preset: FilterPreset): FilterPresetValues =
        config.filters.presets[preset.name]
            ?: DEFAULT_BUILT_IN_PRESETS[preset.name]
            ?: DEFAULT_BUILT_IN_PRESETS.getValue(FilterPreset.BALANCED.name)

    fun applyPreset(config: AppConfig, preset: FilterPreset): AppConfig {
        if (preset == FilterPreset.CUSTOM) {
            return config.copy(filters = config.filters.copy(activePreset = FilterPreset.CUSTOM))
        }
        val values = valuesFor(config, preset)
        val maxTierSlots = config.general.bazaarFlipperUpgrade.maxBazaarOrderSlots
        val nextBudget: Double
        val nextSavedBudget: Double?
        if (values.maxOrderBudgetCoins != null) {
            nextSavedBudget = config.filters.prePresetMaxOrderBudgetCoins ?: config.filters.maxOrderBudgetCoins
            nextBudget = values.maxOrderBudgetCoins
        } else {
            nextBudget = config.filters.prePresetMaxOrderBudgetCoins ?: config.filters.maxOrderBudgetCoins
            nextSavedBudget = null
        }
        val nextDynamicScaling: Boolean
        val nextSavedDynamicScaling: Boolean?
        if (values.dynamicSlotScalingEnabled != null) {
            nextSavedDynamicScaling = config.filters.prePresetDynamicSlotScalingEnabled ?: config.orders.dynamicSlotScalingEnabled
            nextDynamicScaling = values.dynamicSlotScalingEnabled
        } else {
            nextDynamicScaling = config.filters.prePresetDynamicSlotScalingEnabled ?: config.orders.dynamicSlotScalingEnabled
            nextSavedDynamicScaling = null
        }
        return config.copy(
            general = config.general.copy(
                flipStyle = values.flipStyle,
            ),
            filters = config.filters.copy(
                activePreset = preset,
                minMarginCoins = values.minMarginCoins,
                minMarginPercent = values.minMarginPercent,
                minHourlyVolume = values.minHourlyVolume,
                minEstimatedProfitPerHour = values.minEstimatedProfitPerHour,
                estimatedFillShare = values.estimatedFillShare,
                maxSpreadRatio = values.maxSpreadRatio,
                excludeManipulatedFlips = values.excludeManipulatedFlips,
                budgetFractionOfPurse = values.budgetFractionOfPurse,
                maxOrderBudgetCoins = nextBudget,
                prePresetMaxOrderBudgetCoins = nextSavedBudget,
                prePresetDynamicSlotScalingEnabled = nextSavedDynamicScaling,
            ),
            orders = config.orders.copy(
                maxActiveOrders = values.maxActiveOrders.coerceIn(1, maxTierSlots),
                outbidRelistCooldownSec = values.outbidRelistCooldownSec,
                dynamicSlotScalingEnabled = nextDynamicScaling,
            ),
        )
    }

    fun matchesPreset(config: AppConfig, preset: FilterPreset): Boolean {
        if (preset == FilterPreset.CUSTOM) return false
        val v = valuesFor(config, preset)
        val f = config.filters
        val o = config.orders
        val maxTierSlots = config.general.bazaarFlipperUpgrade.maxBazaarOrderSlots
        fun close(a: Double, b: Double): Boolean = kotlin.math.abs(a - b) < 1e-6
        return close(f.minMarginCoins, v.minMarginCoins) &&
            close(f.minMarginPercent, v.minMarginPercent) &&
            close(f.minHourlyVolume, v.minHourlyVolume) &&
            close(f.minEstimatedProfitPerHour, v.minEstimatedProfitPerHour) &&
            close(f.estimatedFillShare, v.estimatedFillShare) &&
            close(f.maxSpreadRatio, v.maxSpreadRatio) &&
            f.excludeManipulatedFlips == v.excludeManipulatedFlips &&
            close(f.budgetFractionOfPurse, v.budgetFractionOfPurse) &&
            (v.maxOrderBudgetCoins == null || close(f.maxOrderBudgetCoins, v.maxOrderBudgetCoins)) &&
            (v.dynamicSlotScalingEnabled == null || o.dynamicSlotScalingEnabled == v.dynamicSlotScalingEnabled) &&
            o.maxActiveOrders == v.maxActiveOrders.coerceIn(1, maxTierSlots) &&
            o.outbidRelistCooldownSec == v.outbidRelistCooldownSec &&
            config.general.flipStyle == v.flipStyle
    }

    fun syncActivePreset(config: AppConfig): AppConfig {
        val current = config.filters.activePreset
        if (current != FilterPreset.CUSTOM && matchesPreset(config, current)) {
            return config
        }
        val matched = EDITABLE_PRESETS.firstOrNull { matchesPreset(config, it) }
        val next = matched ?: FilterPreset.CUSTOM
        return if (next == current) config else config.copy(filters = config.filters.copy(activePreset = next))
    }

    fun saveCurrentToPreset(config: AppConfig, preset: FilterPreset): AppConfig {
        if (preset == FilterPreset.CUSTOM) return config
        val f = config.filters
        val updatedPresets = LinkedHashMap(DEFAULT_BUILT_IN_PRESETS)
        updatedPresets.putAll(f.presets)
        val basePreset = valuesFor(config, preset)
        updatedPresets[preset.name] = FilterPresetValues(
            minMarginCoins = f.minMarginCoins,
            minMarginPercent = f.minMarginPercent,
            minHourlyVolume = f.minHourlyVolume,
            minEstimatedProfitPerHour = f.minEstimatedProfitPerHour,
            estimatedFillShare = f.estimatedFillShare,
            maxSpreadRatio = f.maxSpreadRatio,
            excludeManipulatedFlips = f.excludeManipulatedFlips,
            maxActiveOrders = config.orders.maxActiveOrders,
            outbidRelistCooldownSec = config.orders.outbidRelistCooldownSec,
            budgetFractionOfPurse = f.budgetFractionOfPurse,
            flipStyle = config.general.flipStyle,
            maxOrderBudgetCoins = if (basePreset.maxOrderBudgetCoins != null) f.maxOrderBudgetCoins else null,
            dynamicSlotScalingEnabled = if (basePreset.dynamicSlotScalingEnabled != null) config.orders.dynamicSlotScalingEnabled else null,
        )
        return config.copy(filters = f.copy(activePreset = preset, presets = updatedPresets))
    }

    fun resetPreset(config: AppConfig, preset: FilterPreset): AppConfig {
        val def = DEFAULT_BUILT_IN_PRESETS[preset.name] ?: return config
        val updatedPresets = LinkedHashMap(DEFAULT_BUILT_IN_PRESETS)
        updatedPresets.putAll(config.filters.presets)
        updatedPresets[preset.name] = def
        val withMap = config.copy(filters = config.filters.copy(presets = updatedPresets))
        return if (config.filters.activePreset == preset) applyPreset(withMap, preset) else withMap
    }

    fun sanitizeColumns(columns: List<TableColumnConfig>): List<TableColumnConfig> {
        val defaultById = DEFAULT_TABLE_COLUMNS.associateBy { it.id }
        val seen = HashSet<String>()
        val result = ArrayList<TableColumnConfig>(DEFAULT_TABLE_COLUMNS.size)
        for (col in columns) {
            if (col.id !in defaultById || !seen.add(col.id)) continue
            val minW = if (col.id == "item") 48 else 24
            val maxW = if (col.id == "item") 220 else 160
            result.add(col.copy(width = col.width.coerceIn(minW, maxW)))
        }
        for (def in DEFAULT_TABLE_COLUMNS) {
            if (seen.add(def.id)) result.add(def)
        }
        if (result.none { it.visible }) {
            return DEFAULT_TABLE_COLUMNS
        }
        return result
    }

    fun reorderColumn(columns: List<TableColumnConfig>, id: String, delta: Int): List<TableColumnConfig> {
        val list = sanitizeColumns(columns).toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return list
        val target = (idx + delta).coerceIn(0, list.lastIndex)
        if (target == idx) return list
        val moved = list.removeAt(idx)
        list.add(target, moved)
        return list
    }

    fun resizeColumn(columns: List<TableColumnConfig>, id: String, newWidth: Int): List<TableColumnConfig> =
        sanitizeColumns(
            columns.map { col ->
                if (col.id == id) col.copy(width = newWidth) else col
            },
        )

    fun toggleColumnVisibility(columns: List<TableColumnConfig>, id: String): List<TableColumnConfig> {
        val list = sanitizeColumns(columns)
        val target = list.firstOrNull { it.id == id } ?: return list
        if (target.visible && list.count { it.visible } <= 1) return list
        return list.map { if (it.id == id) it.copy(visible = !it.visible) else it }
    }

    fun sortCandidates(
        candidates: List<FlipCandidate>,
        sortBy: FlipSortBy,
        ascending: Boolean,
        pinnedNormalizedIds: Set<String> = emptySet(),
    ): List<FlipCandidate> {
        val keyComparator: Comparator<FlipCandidate> = when (sortBy) {
            FlipSortBy.SCORE -> compareBy { it.score }
            FlipSortBy.PROFIT_PER_ITEM -> compareBy { it.netProfitPerUnit }
            FlipSortBy.MARGIN_PERCENT -> compareBy { it.netMarginPercent }
            FlipSortBy.EST_PROFIT_PER_HOUR -> compareBy { it.estimatedProfitPerHour ?: Double.NEGATIVE_INFINITY }
            FlipSortBy.VOLUME -> compareBy { it.effectiveHourlyVolume ?: Double.NEGATIVE_INFINITY }
            FlipSortBy.COMPETITION_FILL -> compareBy {
                val b = it.estimatedBuyFillMinutes
                val s = it.estimatedSellFillMinutes
                if (b != null && s != null) b + s else Double.POSITIVE_INFINITY
            }
        }
        val directed = if (ascending) keyComparator else keyComparator.reversed()
        val withTieBreak = directed
            .thenByDescending { it.netProfitPerUnit }
            .thenBy { it.itemId }

        if (pinnedNormalizedIds.isEmpty()) {
            return candidates.sortedWith(withTieBreak)
        }
        val pinnedFirst = compareByDescending<FlipCandidate> { c ->
            c.itemId in pinnedNormalizedIds || GuiBazaarMarketSource.normalizeItemId(c.displayName) in pinnedNormalizedIds
        }
        return candidates.sortedWith(pinnedFirst.then(withTieBreak))
    }
}
