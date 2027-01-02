package com.bazaarflipper.engine

import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.ObservedFillTiming
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.market.BazaarCatalogResolver
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.GardenMutations
import com.bazaarflipper.market.GuiBazaarMarketSource
import com.bazaarflipper.market.HistoricalPriceBaseline
import com.bazaarflipper.market.MarketPulse
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.PriceTrend
import java.util.Locale
import kotlin.math.floor
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min

enum class FilterRejectionReason(val description: String) {
    BLACKLISTED("Item is blacklisted in Flip Finder"),
    CATEGORY_EXCLUDED("Item root category not in allowedCategories"),
    NOT_FAVORITE("favoritesOnly enabled and item is not pinned"),
    EXCLUDED_GARDEN_MUTATION("Garden/Greenhouse Mutation excluded while excludeGardenMutations=true"),
    EXCLUDED_ESSENCE("Essence excluded while excludeEssence=true"),
    EXCLUDED_SHARD("Attribute Shard excluded while excludeShards=true"),
    EXCLUDED_UNSTACKABLE("Unstackable item excluded while excludeUnstackables=true"),
    EXCLUDED_ENCHANTED_BOOK("Enchanted Book excluded while excludeEnchantedBooks=true"),
    NOT_IN_BAZAAR_CATALOG("Item not found in verified /bz menu catalog while requireVerifiedBazaarCatalog=true"),
    INVALID_OR_MISSING_PRICE("Missing, N/A, zero, negative, or non-finite price/value"),
    MANIPULATED_SPREAD("Thin top-of-book order spikes >15% away from level-2 price"),
    MANIPULATED_EXCLUDED("Flagged by ManipulationDetector while excludeManipulatedFlips=true"),
    OVERHEATED_SPIKE("Buy order price spikes above 7d historical median"),
    NON_POSITIVE_SPREAD("Exit sell price <= entry buy price after undercut"),
    NON_POSITIVE_NET_PROFIT("Net profit per unit <= 0 after Bazaar tax"),
    BELOW_MIN_MARGIN_COINS("Net profit per unit below minMarginCoins"),
    BELOW_MIN_MARGIN_PERCENT("Net ROI % below minMarginPercent"),
    UNKNOWN_VOLUME("Hourly volume missing/unknown; excluded from main list while preferKnownVolume=true"),
    BELOW_MIN_HOURLY_VOLUME("Known effective hourly volume below minHourlyVolume"),
    SLOW_SELL_LIQUIDITY("Sell-offer liquidity too slow (Sell Trap) or exceeds FlipStyle fill-time/round-trip limit"),
    BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR("Estimated profit/hr below minEstimatedProfitPerHour"),
    BELOW_MIN_ESTIMATED_TOTAL_PROFIT("Estimated profit per order below minEstimatedTotalProfitCoins"),
    EXCEEDS_MAX_SPREAD_RATIO("Sell-offer / buy-order ratio exceeds maxSpreadRatio"),
    EXCEEDS_MAX_PRICE_PER_ITEM("Entry buy price exceeds maxPricePerItem"),
    BELOW_MIN_ORDER_COUNT("Active buy or sell order count below minOrderCount"),
    ZERO_RECOMMENDED_QUANTITY("Recommended order quantity <= 0 (budget too small)"),
}

data class RejectedQuote(
    val quote: BazaarQuote,
    val primaryReason: FilterRejectionReason,
    val allReasons: List<FilterRejectionReason>,
    val entryBuyPrice: Double?,
    val exitSellPrice: Double?,
    val netProfitPerUnit: Double?,
    val netMarginPercent: Double?,
    val spreadRatio: Double?,
    val effectiveHourlyVolume: Double?,
    val volumeUnknown: Boolean,
    val recommendedQuantity: Int?,
    val estimatedProfitPerHour: Double?,
)

data class FlipAnalysis(
    val totalQuotes: Int,
    val knownVolumeCount: Int,
    val unknownVolumeCount: Int,
    val knownPassedCount: Int,
    val knownRejectedCount: Int,
    val unknownPassedCount: Int,
    val unknownRejectedCount: Int,
    val passingCandidates: List<FlipCandidate>,
    val rankedCandidates: List<FlipCandidate>,
    val needsVolume: List<FlipCandidate>,
    val truncatedByMaxResults: Int,
    val rejectedQuotes: List<RejectedQuote>,
    val primaryRemovalCounts: Map<FilterRejectionReason, Int>,
    val totalMatchingCounts: Map<FilterRejectionReason, Int>,
)

object FlipScorer {
    const val UNDERCUT_STEP = 0.1
    const val MAX_ORDER_QUANTITY = 71_680

    private val rankingComparator = compareByDescending<FlipCandidate> { it.score }
        .thenByDescending { it.netProfitPerUnit }
        .thenBy { it.itemId }

    private val needsVolumeComparator = compareByDescending<FlipCandidate> { it.netProfitPerUnit }
        .thenBy { it.itemId }

    fun rankFlips(
        snapshot: MarketSnapshot,
        config: ModConfig,
        livePurse: Double? = null,
        freeInventorySlots: Int? = null,
        sessionSlowItemPenalties: Map<String, Double> = emptyMap(),
        marketPulses: Map<String, MarketPulse> = emptyMap(),
        portfolioCapitalCoins: Double? = null,
        realizedProfitMultipliers: Map<String, Double> = emptyMap(),
        observedFillMinutesByItem: Map<String, ObservedFillTiming> = emptyMap(),
        historicalBaselines: Map<String, HistoricalPriceBaseline> = emptyMap(),
    ): List<FlipCandidate> =
        scoreSnapshot(
            snapshot,
            config,
            livePurse,
            freeInventorySlots,
            sessionSlowItemPenalties,
            marketPulses,
            portfolioCapitalCoins,
            realizedProfitMultipliers,
            observedFillMinutesByItem,
            historicalBaselines,
        )

    fun scoreSnapshot(
        snapshot: MarketSnapshot,
        config: ModConfig,
        livePurse: Double? = null,
        freeInventorySlots: Int? = null,
        sessionSlowItemPenalties: Map<String, Double> = emptyMap(),
        marketPulses: Map<String, MarketPulse> = emptyMap(),
        portfolioCapitalCoins: Double? = null,
        realizedProfitMultipliers: Map<String, Double> = emptyMap(),
        observedFillMinutesByItem: Map<String, ObservedFillTiming> = emptyMap(),
        historicalBaselines: Map<String, HistoricalPriceBaseline> = emptyMap(),
    ): List<FlipCandidate> =
        scoreQuotes(
            snapshot.quotes.values,
            config,
            livePurse,
            freeInventorySlots,
            sessionSlowItemPenalties,
            marketPulses,
            portfolioCapitalCoins,
            realizedProfitMultipliers,
            observedFillMinutesByItem,
            historicalBaselines,
        )

    fun scoreQuotes(
        quotes: Collection<BazaarQuote>,
        config: ModConfig,
        livePurse: Double? = null,
        freeInventorySlots: Int? = null,
        sessionSlowItemPenalties: Map<String, Double> = emptyMap(),
        marketPulses: Map<String, MarketPulse> = emptyMap(),
        portfolioCapitalCoins: Double? = null,
        realizedProfitMultipliers: Map<String, Double> = emptyMap(),
        observedFillMinutesByItem: Map<String, ObservedFillTiming> = emptyMap(),
        historicalBaselines: Map<String, HistoricalPriceBaseline> = emptyMap(),
    ): List<FlipCandidate> {
        if (config.maxResults <= 0) {
            return emptyList()
        }
        return quotes
            .mapNotNull {
                evaluateQuote(
                    it,
                    config,
                    livePurse,
                    freeInventorySlots,
                    sessionSlowItemPenalties,
                    marketPulses,
                    portfolioCapitalCoins,
                    realizedProfitMultipliers,
                    observedFillMinutesByItem,
                    historicalBaselines,
                )
            }
            .let { list ->
                val pinnedNorm = config.pinnedItems.map { GuiBazaarMarketSource.normalizeItemId(it) }.toSet()
                FlipPresets.sortCandidates(list, config.sortBy, config.sortAscending, pinnedNorm)
            }
            .take(config.maxResults)
    }

    fun analyzeFlips(
        snapshot: MarketSnapshot,
        config: ModConfig,
        livePurse: Double? = null,
        freeInventorySlots: Int? = null,
        sessionSlowItemPenalties: Map<String, Double> = emptyMap(),
        marketPulses: Map<String, MarketPulse> = emptyMap(),
        portfolioCapitalCoins: Double? = null,
        realizedProfitMultipliers: Map<String, Double> = emptyMap(),
        observedFillMinutesByItem: Map<String, ObservedFillTiming> = emptyMap(),
        historicalBaselines: Map<String, HistoricalPriceBaseline> = emptyMap(),
    ): FlipAnalysis {
        val quotes = snapshot.quotes.values
        val passing = ArrayList<FlipCandidate>()
        val needsVolume = ArrayList<FlipCandidate>()
        val rejected = ArrayList<RejectedQuote>()

        var knownVolumeCount = 0
        var unknownVolumeCount = 0
        var knownPassedCount = 0
        var knownRejectedCount = 0
        var unknownPassedCount = 0
        var unknownRejectedCount = 0

        val primaryCounts = LinkedHashMap<FilterRejectionReason, Int>()
        val totalCounts = LinkedHashMap<FilterRejectionReason, Int>()
        for (reason in FilterRejectionReason.entries) {
            primaryCounts[reason] = 0
            totalCounts[reason] = 0
        }

        for (quote in quotes) {
            when (
                val outcome = evaluateDetailed(
                    quote,
                    config,
                    livePurse,
                    freeInventorySlots,
                    sessionSlowItemPenalties,
                    marketPulses,
                    portfolioCapitalCoins,
                    realizedProfitMultipliers,
                    observedFillMinutesByItem,
                    historicalBaselines,
                )
            ) {
                is EvaluationOutcome.Accepted -> {
                    if (outcome.candidate.volumeUnknown) {
                        unknownVolumeCount++
                        unknownPassedCount++
                    } else {
                        knownVolumeCount++
                        knownPassedCount++
                    }
                    passing.add(outcome.candidate)
                }
                is EvaluationOutcome.Rejected -> {
                    if (outcome.detail.volumeUnknown) {
                        unknownVolumeCount++
                        unknownRejectedCount++
                    } else {
                        knownVolumeCount++
                        knownRejectedCount++
                    }
                    rejected.add(outcome.detail)
                    outcome.needsVolumeCandidate?.let { needsVolume.add(it) }
                    primaryCounts[outcome.detail.primaryReason] =
                        (primaryCounts[outcome.detail.primaryReason] ?: 0) + 1
                    for (reason in outcome.detail.allReasons) {
                        totalCounts[reason] = (totalCounts[reason] ?: 0) + 1
                    }
                }
            }
        }

        val pinnedNorm = config.pinnedItems.map { GuiBazaarMarketSource.normalizeItemId(it) }.toSet()
        val sortedPassing = FlipPresets.sortCandidates(passing, config.sortBy, config.sortAscending, pinnedNorm)
        val sortedNeedsVolume = needsVolume.sortedWith(needsVolumeComparator)
        val ranked = if (config.maxResults <= 0) emptyList() else sortedPassing.take(config.maxResults)

        return FlipAnalysis(
            totalQuotes = quotes.size,
            knownVolumeCount = knownVolumeCount,
            unknownVolumeCount = unknownVolumeCount,
            knownPassedCount = knownPassedCount,
            knownRejectedCount = knownRejectedCount,
            unknownPassedCount = unknownPassedCount,
            unknownRejectedCount = unknownRejectedCount,
            passingCandidates = sortedPassing,
            rankedCandidates = ranked,
            needsVolume = sortedNeedsVolume,
            truncatedByMaxResults = sortedPassing.size - ranked.size,
            rejectedQuotes = rejected.sortedBy { it.quote.itemId },
            primaryRemovalCounts = primaryCounts,
            totalMatchingCounts = totalCounts,
        )
    }

    fun evaluateQuote(
        quote: BazaarQuote,
        config: ModConfig,
        livePurse: Double? = null,
        freeInventorySlots: Int? = null,
        sessionSlowItemPenalties: Map<String, Double> = emptyMap(),
        marketPulses: Map<String, MarketPulse> = emptyMap(),
        portfolioCapitalCoins: Double? = null,
        realizedProfitMultipliers: Map<String, Double> = emptyMap(),
        observedFillMinutesByItem: Map<String, ObservedFillTiming> = emptyMap(),
        historicalBaselines: Map<String, HistoricalPriceBaseline> = emptyMap(),
    ): FlipCandidate? =
        when (
            val outcome = evaluateDetailed(
                quote,
                config,
                livePurse,
                freeInventorySlots,
                sessionSlowItemPenalties,
                marketPulses,
                portfolioCapitalCoins,
                realizedProfitMultipliers,
                observedFillMinutesByItem,
                historicalBaselines,
            )
        ) {
            is EvaluationOutcome.Accepted -> outcome.candidate
            is EvaluationOutcome.Rejected -> null
        }

    private sealed interface EvaluationOutcome {
        data class Accepted(val candidate: FlipCandidate) : EvaluationOutcome
        data class Rejected(
            val detail: RejectedQuote,
            val needsVolumeCandidate: FlipCandidate? = null,
        ) : EvaluationOutcome
    }

    private fun evaluateDetailed(
        quote: BazaarQuote,
        config: ModConfig,
        livePurse: Double?,
        freeInventorySlots: Int?,
        sessionSlowItemPenalties: Map<String, Double>,
        marketPulses: Map<String, MarketPulse>,
        portfolioCapitalCoins: Double?,
        realizedProfitMultipliers: Map<String, Double>,
        observedFillMinutesByItem: Map<String, ObservedFillTiming>,
        historicalBaselines: Map<String, HistoricalPriceBaseline>,
    ): EvaluationOutcome {
        val buyVolumePerHour = quote.buyVolumePerHour
        val sellVolumePerHour = quote.sellVolumePerHour
        val volumesFinite =
            (buyVolumePerHour == null || buyVolumePerHour.isFinite()) &&
                (sellVolumePerHour == null || sellVolumePerHour.isFinite())

        val effectiveHourlyVolume: Double? = if (volumesFinite && buyVolumePerHour != null && sellVolumePerHour != null) {
            min(buyVolumePerHour, sellVolumePerHour)
        } else {
            null
        }
        val volumeUnknown = effectiveHourlyVolume == null
        val normItemId = quote.itemId.uppercase(Locale.ROOT)
        val normDisplay = GuiBazaarMarketSource.normalizeItemId(quote.displayName)
        val rootCat = BazaarCatalogResolver.rootCategoryFor(quote.itemId, quote.displayName)

        if (config.blacklistedItems.isNotEmpty()) {
            val bl = config.blacklistedItems.map { GuiBazaarMarketSource.normalizeItemId(it) }.toSet()
            if (normItemId in bl || normDisplay in bl) {
                return EvaluationOutcome.Rejected(
                    RejectedQuote(quote, FilterRejectionReason.BLACKLISTED, listOf(FilterRejectionReason.BLACKLISTED), null, null, null, null, null, effectiveHourlyVolume, volumeUnknown, null, null)
                )
            }
        }
        if (config.favoritesOnly) {
            val favs = config.pinnedItems.map { GuiBazaarMarketSource.normalizeItemId(it) }.toSet()
            if (normItemId !in favs && normDisplay !in favs) {
                return EvaluationOutcome.Rejected(
                    RejectedQuote(quote, FilterRejectionReason.NOT_FAVORITE, listOf(FilterRejectionReason.NOT_FAVORITE), null, null, null, null, null, effectiveHourlyVolume, volumeUnknown, null, null)
                )
            }
        }
        if (config.allowedCategories.isNotEmpty()) {
            val allowedNorm = config.allowedCategories.map { BazaarCatalogResolver.normalizeCategory(it) }.toSet()
            if (rootCat == null || rootCat !in allowedNorm) {
                return EvaluationOutcome.Rejected(
                    RejectedQuote(quote, FilterRejectionReason.CATEGORY_EXCLUDED, listOf(FilterRejectionReason.CATEGORY_EXCLUDED), null, null, null, null, null, effectiveHourlyVolume, volumeUnknown, null, null)
                )
            }
        }

        if (config.excludeGardenMutations && GardenMutations.isGardenMutation(quote.itemId, quote.displayName)) {
            val reasons = mutableListOf(FilterRejectionReason.EXCLUDED_GARDEN_MUTATION)
            if (config.requireVerifiedBazaarCatalog && !BazaarCatalogResolver.isVerifiedBazaarItem(quote.itemId, quote.displayName)) {
                reasons.add(FilterRejectionReason.NOT_IN_BAZAAR_CATALOG)
            }
            return EvaluationOutcome.Rejected(
                RejectedQuote(
                    quote = quote,
                    primaryReason = FilterRejectionReason.EXCLUDED_GARDEN_MUTATION,
                    allReasons = reasons,
                    entryBuyPrice = null,
                    exitSellPrice = null,
                    netProfitPerUnit = null,
                    netMarginPercent = null,
                    spreadRatio = null,
                    effectiveHourlyVolume = effectiveHourlyVolume,
                    volumeUnknown = volumeUnknown,
                    recommendedQuantity = null,
                    estimatedProfitPerHour = null,
                )
            )
        }

        if (config.excludeEssence && EssenceItems.isEssenceItem(quote.displayName, quote.itemId)) {
            return EvaluationOutcome.Rejected(
                RejectedQuote(quote, FilterRejectionReason.EXCLUDED_ESSENCE, listOf(FilterRejectionReason.EXCLUDED_ESSENCE), null, null, null, null, null, effectiveHourlyVolume, volumeUnknown, null, null)
            )
        }
        if (config.excludeShards && ShardItems.isShardItem(quote.displayName, quote.itemId)) {
            return EvaluationOutcome.Rejected(
                RejectedQuote(quote, FilterRejectionReason.EXCLUDED_SHARD, listOf(FilterRejectionReason.EXCLUDED_SHARD), null, null, null, null, null, effectiveHourlyVolume, volumeUnknown, null, null)
            )
        }
        if (config.excludeEnchantedBooks && UnstackableItems.isEnchantedBook(quote.displayName, quote.itemId)) {
            return EvaluationOutcome.Rejected(
                RejectedQuote(quote, FilterRejectionReason.EXCLUDED_ENCHANTED_BOOK, listOf(FilterRejectionReason.EXCLUDED_ENCHANTED_BOOK), null, null, null, null, null, effectiveHourlyVolume, volumeUnknown, null, null)
            )
        }
        if (config.excludeUnstackables && UnstackableItems.isUnstackableItem(quote.displayName, quote.itemId)) {
            return EvaluationOutcome.Rejected(
                RejectedQuote(quote, FilterRejectionReason.EXCLUDED_UNSTACKABLE, listOf(FilterRejectionReason.EXCLUDED_UNSTACKABLE), null, null, null, null, null, effectiveHourlyVolume, volumeUnknown, null, null)
            )
        }

        if (config.requireVerifiedBazaarCatalog && !BazaarCatalogResolver.isVerifiedBazaarItem(quote.itemId, quote.displayName)) {
            return EvaluationOutcome.Rejected(
                RejectedQuote(
                    quote = quote,
                    primaryReason = FilterRejectionReason.NOT_IN_BAZAAR_CATALOG,
                    allReasons = listOf(FilterRejectionReason.NOT_IN_BAZAAR_CATALOG),
                    entryBuyPrice = null,
                    exitSellPrice = null,
                    netProfitPerUnit = null,
                    netMarginPercent = null,
                    spreadRatio = null,
                    effectiveHourlyVolume = effectiveHourlyVolume,
                    volumeUnknown = volumeUnknown,
                    recommendedQuantity = null,
                    estimatedProfitPerHour = null,
                )
            )
        }

        val buyOrderPrice = quote.buyOrderPrice
        val sellOfferPrice = quote.sellOfferPrice
        val pricesValid = buyOrderPrice.isFinite() &&
            sellOfferPrice.isFinite() &&
            buyOrderPrice > 0.0 &&
            sellOfferPrice > 0.0

        val budgetFinite = config.maxOrderBudgetCoins.isFinite()
        val fillShareValid = config.estimatedFillShare.isFinite() && config.estimatedFillShare >= 0.0
        val volumeNegative = effectiveHourlyVolume != null && effectiveHourlyVolume < 0.0

        if (!pricesValid || !volumesFinite || volumeNegative || !budgetFinite || !fillShareValid) {
            val reasons = mutableListOf(FilterRejectionReason.INVALID_OR_MISSING_PRICE)
            if (volumeUnknown && config.preferKnownVolume) {
                reasons.add(FilterRejectionReason.UNKNOWN_VOLUME)
            }
            if (effectiveHourlyVolume != null && effectiveHourlyVolume >= 0.0 && effectiveHourlyVolume < config.minHourlyVolume) {
                reasons.add(FilterRejectionReason.BELOW_MIN_HOURLY_VOLUME)
            }
            if (quote.buyOrderCount < config.minOrderCount || quote.sellOrderCount < config.minOrderCount) {
                reasons.add(FilterRejectionReason.BELOW_MIN_ORDER_COUNT)
            }
            return EvaluationOutcome.Rejected(
                RejectedQuote(
                    quote = quote,
                    primaryReason = reasons.first(),
                    allReasons = reasons,
                    entryBuyPrice = null,
                    exitSellPrice = null,
                    netProfitPerUnit = null,
                    netMarginPercent = null,
                    spreadRatio = null,
                    effectiveHourlyVolume = effectiveHourlyVolume,
                    volumeUnknown = volumeUnknown,
                    recommendedQuantity = null,
                    estimatedProfitPerHour = null,
                )
            )
        }

        val entryBuyPrice = if (config.applyUndercut) buyOrderPrice + UNDERCUT_STEP else buyOrderPrice
        val exitSellPrice = if (config.applyUndercut) sellOfferPrice - UNDERCUT_STEP else sellOfferPrice
        val grossSpread = exitSellPrice - entryBuyPrice
        val taxRate = config.bazaarFlipperUpgrade.taxRate
        val taxPerUnit = exitSellPrice * taxRate
        val netProfitPerUnit = exitSellPrice * (1.0 - taxRate) - entryBuyPrice
        val netMarginPercent = if (entryBuyPrice > 0.0) (netProfitPerUnit / entryBuyPrice) * 100.0 else Double.NaN
        val spreadRatio = sellOfferPrice / buyOrderPrice

        val maxPurseFraction = min(config.budgetFractionOfPurse, config.maxSingleItemPursePercent / 100.0)
        val validLivePurse = livePurse?.takeIf { it.isFinite() && it > 0.0 }
        val reserveCoins = config.purseFloorReserveCoins.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val spendableLivePurse = validLivePurse?.let { (it - reserveCoins).coerceAtLeast(0.0) }
        val validPortfolio = portfolioCapitalCoins?.takeIf { it.isFinite() && it > 0.0 }
        // Size from total portfolio capital (purse + active orders + held inventory) so orders don't shrink
        // geometrically as cash gets deployed, while strictly capping by spendable live cash above reserve.
        val sizingCapital = when {
            validPortfolio != null && validLivePurse != null -> max(validPortfolio, validLivePurse)
            validPortfolio != null -> validPortfolio
            else -> spendableLivePurse
        }
        val targetOrderBudget = if (sizingCapital != null) {
            min(config.maxOrderBudgetCoins, sizingCapital * maxPurseFraction)
        } else {
            config.maxOrderBudgetCoins
        }
        val effectiveOrderBudget = if (spendableLivePurse != null) {
            min(targetOrderBudget, spendableLivePurse)
        } else {
            targetOrderBudget
        }

        // Scoring Engine v2 (near-top-of-book physics): compete only against active orders/units within 1% of the spread,
        // NOT dead whole-book resting orders/walls sitting far behind our +0.1 / -0.1 undercut.
        val effectiveNearTopBuyOrders = (quote.nearTopBuyOrders ?: quote.topBuyLevelOrders ?: min(quote.buyOrderCount.coerceAtLeast(1), 6)).coerceAtLeast(1)
        val effectiveNearTopSellOrders = (quote.nearTopSellOrders ?: quote.topSellLevelOrders ?: min(quote.sellOrderCount.coerceAtLeast(1), 6)).coerceAtLeast(1)
        // High-ticket items (>= 500k/u, e.g. Recombobulator 3000) scale up cleanly with larger purses across both volumeCap & styleTimeCap.
        val isLargePurse = sizingCapital != null && sizingCapital >= 250_000_000.0
        val baseShare = config.estimatedFillShare.coerceAtLeast(0.0)
        val safeFillShare = when {
            isLargePurse && entryBuyPrice >= 500_000.0 -> max(baseShare, 0.30)
            entryBuyPrice >= 500_000.0 -> max(baseShare, 0.25)
            else -> baseShare
        }
        val minCompShare = min(0.06, safeFillShare)
        val buyCompShare = (safeFillShare / (1.0 + (effectiveNearTopBuyOrders - 1).coerceAtLeast(0) * 0.08)).coerceIn(minCompShare, safeFillShare)
        val sellCompShare = (safeFillShare / (1.0 + (effectiveNearTopSellOrders - 1).coerceAtLeast(0) * 0.08)).coerceIn(minCompShare, safeFillShare)
        val nearTopBuyUnitsEffective = quote.nearTopBuyUnits ?: quote.topBuyLevelUnits
        val nearTopSellUnitsEffective = quote.nearTopSellUnits ?: quote.topSellLevelUnits
        val buyWallHours = if (nearTopBuyUnitsEffective != null && buyVolumePerHour != null && buyVolumePerHour > 0.0 && nearTopBuyUnitsEffective > 0L) {
            nearTopBuyUnitsEffective.toDouble() / buyVolumePerHour
        } else {
            0.0
        }
        val sellWallHours = if (nearTopSellUnitsEffective != null && sellVolumePerHour != null && sellVolumePerHour > 0.0 && nearTopSellUnitsEffective > 0L) {
            nearTopSellUnitsEffective.toDouble() / sellVolumePerHour
        } else {
            0.0
        }
        val buyWallFactor = 1.0 + (buyWallHours * 0.25).coerceAtMost(3.0)
        val sellWallFactor = 1.0 + (sellWallHours * 0.25).coerceAtMost(3.0)
        val realisticBuyRatePerHr: Double? = buyVolumePerHour?.let { if (it > 0.0) (it * buyCompShare) / buyWallFactor else 0.0 }
        val realisticSellRatePerHr: Double? = sellVolumePerHour?.let { if (it > 0.0) (it * sellCompShare) / sellWallFactor else 0.0 }

        val itemMaxOrderQty = if (EssenceItems.isEssenceItem(quote.displayName, quote.itemId)) {
            min(config.orderSizeLimit, EssenceItems.MAX_ORDER_QTY)
        } else {
            config.orderSizeLimit
        }
        val maxOrderQtyLimit = itemMaxOrderQty.coerceIn(1, MAX_ORDER_QUANTITY).toDouble()
        val budgetCap = if (entryBuyPrice > 0.0) floor(effectiveOrderBudget / entryBuyPrice) else 0.0
        var nonBudgetMinCap = maxOrderQtyLimit
        var nonBudgetLimiterLabel = "Order size limit"
        val baseRecommendedQuantity = if (effectiveHourlyVolume != null && realisticBuyRatePerHr != null && realisticSellRatePerHr != null) {
            val volumeCap = max(1.0, floor(effectiveHourlyVolume * safeFillShare))
            val sideSellTimeCap = if (realisticSellRatePerHr > 0.0 && config.flipStyle.maxSellFillMinutes > 0.75) {
                floor(realisticSellRatePerHr * ((config.flipStyle.maxSellFillMinutes - 0.75) / 60.0))
            } else {
                1.0
            }
            val roundTripPerUnitMin = if (realisticBuyRatePerHr > 0.0 && realisticSellRatePerHr > 0.0) {
                (60.0 / realisticBuyRatePerHr) + (60.0 / realisticSellRatePerHr)
            } else {
                Double.POSITIVE_INFINITY
            }
            val rtTimeCap = if (roundTripPerUnitMin.isFinite() && roundTripPerUnitMin > 0.0 && config.flipStyle.maxRoundTripMinutes > 1.5) {
                floor((config.flipStyle.maxRoundTripMinutes - 1.5) / roundTripPerUnitMin)
            } else {
                1.0
            }
            val styleTimeCap = max(1.0, min(sideSellTimeCap, rtTimeCap))
            // Cap order size to <= 10 min of real sell-side flow in ACTIVE mode (15 min for high-ticket items on large purses,
            // 30 min in PASSIVE) so slow/slot-hog items can't tie up slots while large purses can scale liquid high-ticket flips.
            val maxSellFlowMin = when {
                config.flipStyle == com.bazaarflipper.config.FlipStyle.PASSIVE -> 30.0
                isLargePurse && entryBuyPrice >= 500_000.0 -> 15.0
                else -> 10.0
            }
            val sellFlowCap = if (sellVolumePerHour > 0.0) {
                max(1.0, floor(sellVolumePerHour * (maxSellFlowMin / 60.0)))
            } else {
                volumeCap
            }
            val liquidityCap = min(min(volumeCap, styleTimeCap), sellFlowCap)
            if (liquidityCap < maxOrderQtyLimit) {
                nonBudgetMinCap = liquidityCap
                nonBudgetLimiterLabel = "Liquidity / flow"
            }
            min(budgetCap, nonBudgetMinCap).toInt()
        } else {
            min(budgetCap, maxOrderQtyLimit).toInt()
        }
        val invCap = if (freeInventorySlots != null) {
            ItemStackLimits.maxSafeBuyUnitsForFreeSlots(freeInventorySlots, quote.displayName, quote.itemId)
        } else {
            null
        }
        val recommendedQuantity = if (invCap != null) {
            min(baseRecommendedQuantity, invCap)
        } else {
            baseRecommendedQuantity
        }
        val sizingLimiter = when {
            invCap != null && invCap < baseRecommendedQuantity -> "Inventory slots"
            budgetCap <= nonBudgetMinCap -> when {
                spendableLivePurse != null && spendableLivePurse < targetOrderBudget -> "Spendable purse"
                sizingCapital != null && config.maxOrderBudgetCoins < sizingCapital * maxPurseFraction ->
                    "${formatCompactCap(config.maxOrderBudgetCoins)} max/order"
                config.maxSingleItemPursePercent / 100.0 < config.budgetFractionOfPurse ->
                    "Single-item exposure (${config.maxSingleItemPursePercent.toInt()}%)"
                else -> "Order budget (${(config.budgetFractionOfPurse * 100.0).toInt()}%)"
            }
            else -> nonBudgetLimiterLabel
        }

        val capitalRequired = if (recommendedQuantity > 0) entryBuyPrice * recommendedQuantity else 0.0
        val estimatedTotalProfit = netProfitPerUnit * recommendedQuantity

        val sellToBuyVolumeRatio: Double? = if (buyVolumePerHour != null && sellVolumePerHour != null) {
            when {
                buyVolumePerHour > 0.0 -> sellVolumePerHour / buyVolumePerHour
                sellVolumePerHour > 0.0 -> Double.POSITIVE_INFINITY
                else -> 0.0
            }
        } else {
            null
        }
        val orderQtyForTiming = max(1.0, recommendedQuantity.toDouble())
        val rawBuyFillMinutes: Double? = when {
            realisticBuyRatePerHr != null && realisticBuyRatePerHr > 0.0 ->
                (orderQtyForTiming / realisticBuyRatePerHr) * 60.0 + 0.75
            realisticBuyRatePerHr != null -> Double.POSITIVE_INFINITY
            else -> null
        }
        val rawSellFillMinutes: Double? = when {
            realisticSellRatePerHr != null && realisticSellRatePerHr > 0.0 ->
                (orderQtyForTiming / realisticSellRatePerHr) * 60.0 + 0.75
            realisticSellRatePerHr != null -> Double.POSITIVE_INFINITY
            else -> null
        }
        // Live fill-time calibration: blend observed session fill durations (weighted by sample count,
        // max 50%) for Est./h and ranking ONLY — keep raw order-book fill estimates for hard style filters
        // so one slow claim/pause never hard-rejects a healthy flip.
        val rawRoundTripMinutes: Double? = if (rawBuyFillMinutes != null && rawSellFillMinutes != null) {
            rawBuyFillMinutes + rawSellFillMinutes
        } else {
            null
        }
        val observedTiming = observedFillMinutesByItem[quote.itemId]
            ?: observedFillMinutesByItem[normDisplay]
            ?: observedFillMinutesByItem[quote.displayName.lowercase(Locale.ROOT)]
        val estimatedBuyFillMinutes: Double? = if (rawBuyFillMinutes != null && rawBuyFillMinutes.isFinite()) {
            val obs = observedTiming?.buyAvgMinutes?.takeIf { it.isFinite() && it > 0.0 }
            val n = observedTiming?.buySampleCount ?: 0
            if (obs != null && n > 0) {
                val weight = (n.toDouble() / (n.toDouble() + 2.0)).coerceAtMost(0.50)
                max(0.75, rawBuyFillMinutes * (1.0 - weight) + obs * weight)
            } else {
                rawBuyFillMinutes
            }
        } else {
            rawBuyFillMinutes
        }
        val estimatedSellFillMinutes: Double? = if (rawSellFillMinutes != null && rawSellFillMinutes.isFinite()) {
            val obs = observedTiming?.sellAvgMinutes?.takeIf { it.isFinite() && it > 0.0 }
            val n = observedTiming?.sellSampleCount ?: 0
            if (obs != null && n > 0) {
                val weight = (n.toDouble() / (n.toDouble() + 2.0)).coerceAtMost(0.50)
                max(0.75, rawSellFillMinutes * (1.0 - weight) + obs * weight)
            } else {
                rawSellFillMinutes
            }
        } else {
            rawSellFillMinutes
        }
        val roundTripMinutes: Double? = if (estimatedBuyFillMinutes != null && estimatedSellFillMinutes != null) {
            estimatedBuyFillMinutes + estimatedSellFillMinutes
        } else {
            null
        }

        // Cap the margin used for ranking so manipulated wide-spread dead walls (e.g. 100%+ paper spread)
        // can never outrank genuinely liquid high-ticket flips like Recombobulator 3000 or Mithril Plate.
        val scoredNetProfitPerUnit = if (entryBuyPrice > 0.0 && netProfitPerUnit.isFinite()) {
            min(netProfitPerUnit, entryBuyPrice * 0.25)
        } else {
            netProfitPerUnit
        }
        val scoredOrderProfit = scoredNetProfitPerUnit * recommendedQuantity
        val rawEstimatedProfitPerHour: Double? = if (
            realisticBuyRatePerHr != null &&
            realisticSellRatePerHr != null &&
            rawRoundTripMinutes != null &&
            rawRoundTripMinutes.isFinite() &&
            rawRoundTripMinutes > 0.0
        ) {
            val liqBounded = scoredNetProfitPerUnit * min(realisticBuyRatePerHr, realisticSellRatePerHr)
            val rawCycleHours = (rawRoundTripMinutes + 2.0) / 60.0
            val rawSlotHour = scoredOrderProfit / rawCycleHours
            min(liqBounded, rawSlotHour * 1.5)
        } else {
            null
        }
        val estimatedProfitPerHour: Double? = if (
            realisticBuyRatePerHr != null &&
            realisticSellRatePerHr != null &&
            roundTripMinutes != null &&
            roundTripMinutes.isFinite() &&
            roundTripMinutes > 0.0
        ) {
            val liqBounded = scoredNetProfitPerUnit * min(realisticBuyRatePerHr, realisticSellRatePerHr)
            // Account for real GUI clicks + outbid friction (+2.0 min per cycle) so tiny spam flips don't game hourly rate.
            val effectiveCycleHours = (roundTripMinutes + 2.0) / 60.0
            val realizedCoinsPerSlotHour = scoredOrderProfit / effectiveCycleHours
            min(liqBounded, realizedCoinsPerSlotHour * 1.5)
        } else {
            null
        }
        val capitalVelocity = if (capitalRequired > 0.0 && estimatedProfitPerHour != null && estimatedProfitPerHour.isFinite()) {
            max(0.0, estimatedProfitPerHour / capitalRequired)
        } else {
            0.0
        }
        val sessionMultiplier = (
            sessionSlowItemPenalties[quote.itemId]
                ?: sessionSlowItemPenalties[quote.displayName.lowercase(Locale.ROOT)]
                ?: sessionSlowItemPenalties[GuiBazaarMarketSource.normalizeItemId(quote.displayName)]
                ?: 1.0
            ).coerceIn(0.05, 1.50)
        val marketPulse = marketPulses[quote.itemId]
            ?: marketPulses[GuiBazaarMarketSource.normalizeItemId(quote.displayName)]
        val pulseFactor = if (marketPulse != null) {
            val isPennyWar = marketPulse.extraOrdersPerMinute >= 6.0 && netMarginPercent.isFinite() && netMarginPercent < 2.0
            val churnFactor = when {
                isPennyWar -> 0.50
                marketPulse.extraOrdersPerMinute < 0.5 -> 1.08
                marketPulse.extraOrdersPerMinute > 3.0 -> (0.85 - (marketPulse.extraOrdersPerMinute - 3.0) * 0.03).coerceIn(0.65, 0.85)
                else -> 1.0
            }
            val trendFactor = if (marketPulse.trend == PriceTrend.FALLING) 0.85 else 1.0
            (churnFactor * trendFactor).coerceIn(0.42, 1.10)
        } else {
            1.0
        }
        // Damped poll-delta volume flow multiplier with a neutral 0.70..1.30 deadband so noise
        // in movingWeek deltas never overreacts, while genuine demand surges/stalls nudge ranking.
        val recentFlowFactor = marketPulse?.recentFlowRatio?.takeIf { it.isFinite() && it > 0.0 }?.let { ratio ->
            when {
                ratio > 1.30 -> (1.0 + ((ratio - 1.30) / 1.20) * 0.25).coerceIn(1.0, 1.25)
                ratio < 0.70 -> (1.0 - ((0.70 - ratio) / 0.45) * 0.15).coerceIn(0.85, 1.0)
                else -> 1.0
            }
        } ?: 1.0
        val buyBaitFactor = if (
            quote.secondBuyOrderPrice != null &&
            quote.topBuyLevelUnits != null &&
            BazaarOrderTracker.isThinBuyBait(
                topBuyPrice = buyOrderPrice,
                secondBuyPrice = quote.secondBuyOrderPrice,
                unitsAhead = quote.topBuyLevelUnits,
                buyVolumePerHour = buyVolumePerHour,
            )
        ) {
            0.65
        } else {
            1.0
        }
        // Dense top-of-book wall penalty: penalize crowded sell books where many competing orders
        // or heavy unit walls sit within 0.5% of the top sell offer (classic penny-war / slot-hog signal).
        val topBookWallFactor = if (quote.sellOfferLevels.isNotEmpty() && sellOfferPrice > 0.0) {
            var tightOrders = 0
            var tightUnits = 0L
            val tightCeiling = sellOfferPrice * 1.005
            for (lvl in quote.sellOfferLevels) {
                if (lvl.pricePerUnit <= tightCeiling) {
                    tightOrders += lvl.orders.coerceAtLeast(0)
                    tightUnits += lvl.amount.coerceAtLeast(0L)
                }
            }
            val orderWallPenalty = if (tightOrders >= 4) {
                (1.0 - (tightOrders - 3).toDouble() * 0.06).coerceIn(0.60, 1.0)
            } else {
                1.0
            }
            val tightWallMinutes = if (sellVolumePerHour != null && sellVolumePerHour > 0.0 && tightUnits > 0L) {
                (tightUnits.toDouble() / sellVolumePerHour) * 60.0
            } else {
                0.0
            }
            val depthWallPenalty = if (tightWallMinutes >= 15.0) {
                (1.0 - ((tightWallMinutes - 15.0) / 60.0) * 0.35).coerceIn(0.65, 1.0)
            } else {
                1.0
            }
            (orderWallPenalty * depthWallPenalty).coerceIn(0.45, 1.0)
        } else {
            1.0
        }
        val realizedMultiplier = (
            realizedProfitMultipliers[quote.itemId]
                ?: realizedProfitMultipliers[normDisplay]
                ?: realizedProfitMultipliers[quote.displayName.lowercase(Locale.ROOT)]
                ?: 1.0
            ).coerceIn(0.45, 1.35)
        // Automatic purse-tier adaptation: smoothly favors fast high-ROI compounding on smaller purses (<50M)
        // and high-ticket capital-deploying flips on large purses (>=250M), without violating any user caps.
        val purseTierFactor = when {
            sizingCapital == null -> 1.0
            sizingCapital < 50_000_000.0 -> {
                val rt = roundTripMinutes?.takeIf { it.isFinite() }
                when {
                    rt != null && rt <= 12.0 && netMarginPercent >= 1.5 -> 1.12
                    rt != null && rt > 20.0 -> 0.92
                    else -> 1.0
                }
            }
            sizingCapital >= 250_000_000.0 -> {
                when {
                    entryBuyPrice >= 250_000.0 || capitalRequired >= 5_000_000.0 -> 1.20
                    capitalRequired in 1.0..500_000.0 -> 0.85
                    else -> 1.0
                }
            }
            else -> 1.0
        }
        // Favor higher profit per order (e.g. Recombobulator-class flips) instead of tiny high-churn spam.
        val orderProfitFactor = if (scoredOrderProfit.isFinite() && scoredOrderProfit > 0.0) {
            (0.75 + 0.25 * ln1p(scoredOrderProfit / 50_000.0)).coerceIn(0.75, 1.85)
        } else {
            0.75
        }
        val pinnedNormSet = config.pinnedItems.map { GuiBazaarMarketSource.normalizeItemId(it) }.toSet()
        val pinnedBoost = if (pinnedNormSet.isNotEmpty() && (normItemId in pinnedNormSet || normDisplay in pinnedNormSet)) {
            config.pinnedItemScoreBoost.coerceIn(1.0, 3.0)
        } else {
            1.0
        }
        val rawScore = if (estimatedProfitPerHour != null && roundTripMinutes != null && roundTripMinutes.isFinite()) {
            estimatedProfitPerHour * orderProfitFactor
        } else {
            netProfitPerUnit
        }
        // Daily-limit margin efficiency for large purses (>=250M): because Hypixel enforces a 15B/day
        // Bazaar volume cap, gently deprioritize sub-1.2% volume-burners (e.g. 0.6% Booster Cookies)
        // and boost >=2.0% high-margin flips that earn far more coins per billion of daily volume.
        val marginEfficiencyFactor = if (isLargePurse && netMarginPercent.isFinite()) {
            when {
                netMarginPercent < 1.2 -> 0.72
                netMarginPercent >= 2.0 -> 1.15
                else -> 1.0
            }
        } else {
            1.0
        }
        val score = rawScore * sessionMultiplier * realizedMultiplier * pulseFactor * recentFlowFactor * buyBaitFactor * topBookWallFactor * purseTierFactor * marginEfficiencyFactor * pinnedBoost
        val manipWarning = if (config.manipulationWarningEnabled) {
            ManipulationDetector.assess(
                quote = quote,
                pulse = marketPulse,
                effectiveHourlyVolume = effectiveHourlyVolume,
                sensitivityDeviationPct = config.manipulationDeviationPercent,
                minSafeVolume = config.manipulationMinVolume,
            )
        } else {
            null
        }
        val extraFactors = buildString {
            if (recentFlowFactor != 1.0) append(String.format(Locale.US, " × flow=%.2f", recentFlowFactor))
            if (realizedMultiplier != 1.0) append(String.format(Locale.US, " × real=%.2f", realizedMultiplier))
            if (buyBaitFactor != 1.0) append(String.format(Locale.US, " × bait=%.2f", buyBaitFactor))
            if (topBookWallFactor != 1.0) append(String.format(Locale.US, " × wall=%.2f", topBookWallFactor))
            if (purseTierFactor != 1.0) append(String.format(Locale.US, " × tier=%.2f", purseTierFactor))
            if (marginEfficiencyFactor != 1.0) append(String.format(Locale.US, " × eff=%.2f", marginEfficiencyFactor))
        }
        val scoreFormulaSummary = if (estimatedProfitPerHour != null) {
            String.format(
                Locale.US,
                "est=%.0f/h × ticket=%.2f × sess=%.2f × pulse=%.2f%s × pin=%.2f = %.0f",
                estimatedProfitPerHour,
                orderProfitFactor,
                sessionMultiplier,
                pulseFactor,
                extraFactors,
                pinnedBoost,
                score,
            )
        } else {
            String.format(
                Locale.US,
                "net=%.1f × sess=%.2f × pulse=%.2f%s × pin=%.2f = %.1f",
                netProfitPerUnit,
                sessionMultiplier,
                pulseFactor,
                extraFactors,
                pinnedBoost,
                score,
            )
        }

        val reasons = mutableListOf<FilterRejectionReason>()
        if (config.excludeManipulatedFlips && manipWarning != null && manipWarning.severity != ManipulationSeverity.LOW) {
            reasons.add(FilterRejectionReason.MANIPULATED_EXCLUDED)
        }
        if (config.spikeRejectionEnabled && historicalBaselines.isNotEmpty()) {
            val baseline = historicalBaselines[normItemId] ?: historicalBaselines[normDisplay]
            val maxSpikePct = config.maxSpikeAbove7dMedianPercent.takeIf { it.isFinite() && it > 0.0 } ?: 20.0
            if (baseline != null && baseline.medianBuy7d.isFinite() && baseline.medianBuy7d > 0.0) {
                val ceiling = baseline.medianBuy7d * (1.0 + maxSpikePct / 100.0)
                if (entryBuyPrice > ceiling) {
                    reasons.add(FilterRejectionReason.OVERHEATED_SPIKE)
                }
            }
        }
        // Sell offers are sorted ascending (sellOfferPrice <= secondSellOfferPrice);
        // buy orders are sorted descending (buyOrderPrice >= secondBuyOrderPrice).
        val thinSellSpike = quote.secondSellOfferPrice != null &&
            quote.secondSellOfferPrice > 0.0 &&
            sellOfferPrice < quote.secondSellOfferPrice * 0.85 &&
            (quote.topSellLevelUnits == null || quote.topSellLevelUnits <= max(5L, ((sellVolumePerHour ?: 0.0) * 0.02).toLong()))
        val thinBuySpike = quote.secondBuyOrderPrice != null &&
            quote.secondBuyOrderPrice > 0.0 &&
            buyOrderPrice > quote.secondBuyOrderPrice * 1.15 &&
            (quote.topBuyLevelUnits == null || quote.topBuyLevelUnits <= max(5L, ((buyVolumePerHour ?: 0.0) * 0.02).toLong()))
        if (thinSellSpike || thinBuySpike) {
            reasons.add(FilterRejectionReason.MANIPULATED_SPREAD)
        }
        if (config.maxPricePerItem.isFinite() && config.maxPricePerItem > 0.0 && entryBuyPrice > config.maxPricePerItem) {
            reasons.add(FilterRejectionReason.EXCEEDS_MAX_PRICE_PER_ITEM)
        }
        if (entryBuyPrice <= 0.0 || exitSellPrice <= entryBuyPrice) {
            reasons.add(FilterRejectionReason.NON_POSITIVE_SPREAD)
        }
        if (!netProfitPerUnit.isFinite() || netProfitPerUnit <= 0.0) {
            reasons.add(FilterRejectionReason.NON_POSITIVE_NET_PROFIT)
        }
        if (!netProfitPerUnit.isFinite() || netProfitPerUnit < config.minMarginCoins) {
            reasons.add(FilterRejectionReason.BELOW_MIN_MARGIN_COINS)
        }
        if (!netMarginPercent.isFinite() || netMarginPercent < config.minMarginPercent) {
            reasons.add(FilterRejectionReason.BELOW_MIN_MARGIN_PERCENT)
        }
        if (volumeUnknown && config.preferKnownVolume) {
            reasons.add(FilterRejectionReason.UNKNOWN_VOLUME)
        }
        if (effectiveHourlyVolume != null && effectiveHourlyVolume < config.minHourlyVolume) {
            reasons.add(FilterRejectionReason.BELOW_MIN_HOURLY_VOLUME)
        }
        if (!volumeUnknown) {
            val slowSellRatio = sellToBuyVolumeRatio != null &&
                sellVolumePerHour != null &&
                sellToBuyVolumeRatio < config.flipStyle.minSellToBuyRatio &&
                (sellVolumePerHour < 100.0 || sellToBuyVolumeRatio < 0.08)
            val slowSellTime = rawSellFillMinutes != null &&
                (!rawSellFillMinutes.isFinite() || rawSellFillMinutes > config.flipStyle.maxSellFillMinutes)
            val slowRoundTrip = rawRoundTripMinutes != null &&
                (!rawRoundTripMinutes.isFinite() || rawRoundTripMinutes > config.flipStyle.maxRoundTripMinutes)
            if (slowSellRatio || slowSellTime || slowRoundTrip) {
                reasons.add(FilterRejectionReason.SLOW_SELL_LIQUIDITY)
            }
        }
        // Use raw uncalibrated Est./h for the hard filter so one slow claim/pause never hard-rejects a healthy flip.
        if (rawEstimatedProfitPerHour != null && (!rawEstimatedProfitPerHour.isFinite() || rawEstimatedProfitPerHour < config.minEstimatedProfitPerHour)) {
            reasons.add(FilterRejectionReason.BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR)
        }
        val effectiveMinOrderProfit = when {
            config.minEstimatedTotalProfitCoins.isFinite() && config.minEstimatedTotalProfitCoins > 0.0 ->
                config.minEstimatedTotalProfitCoins
            sizingCapital != null && sizingCapital >= 5_000_000.0 ->
                (sizingCapital * 0.0005).coerceAtMost(350_000.0)
            else -> 0.0
        }
        if (effectiveMinOrderProfit > 0.0 && (!estimatedTotalProfit.isFinite() || estimatedTotalProfit < effectiveMinOrderProfit)) {
            reasons.add(FilterRejectionReason.BELOW_MIN_ESTIMATED_TOTAL_PROFIT)
        }
        if (spreadRatio > config.maxSpreadRatio) {
            reasons.add(FilterRejectionReason.EXCEEDS_MAX_SPREAD_RATIO)
        }
        if (quote.buyOrderCount < config.minOrderCount || quote.sellOrderCount < config.minOrderCount) {
            reasons.add(FilterRejectionReason.BELOW_MIN_ORDER_COUNT)
        }
        if (recommendedQuantity <= 0) {
            reasons.add(FilterRejectionReason.ZERO_RECOMMENDED_QUANTITY)
        }

        if (reasons.isEmpty() && (!estimatedTotalProfit.isFinite() || !score.isFinite())) {
            reasons.add(FilterRejectionReason.INVALID_OR_MISSING_PRICE)
        }

        val candidate = if (estimatedTotalProfit.isFinite() && score.isFinite()) {
            FlipCandidate(
                itemId = quote.itemId,
                displayName = quote.displayName,
                buyOrderPrice = buyOrderPrice,
                sellOfferPrice = sellOfferPrice,
                entryBuyPrice = entryBuyPrice,
                exitSellPrice = exitSellPrice,
                grossSpread = grossSpread,
                taxRate = taxRate,
                taxPerUnit = taxPerUnit,
                netProfitPerUnit = netProfitPerUnit,
                netMarginPercent = netMarginPercent,
                effectiveHourlyVolume = effectiveHourlyVolume,
                volumeUnknown = volumeUnknown,
                buyOrderCount = quote.buyOrderCount,
                sellOrderCount = quote.sellOrderCount,
                recommendedQuantity = recommendedQuantity,
                capitalRequired = capitalRequired,
                capitalVelocity = capitalVelocity,
                estimatedTotalProfit = estimatedTotalProfit,
                estimatedProfitPerHour = estimatedProfitPerHour,
                score = score,
                estimatedBuyFillMinutes = estimatedBuyFillMinutes,
                estimatedSellFillMinutes = estimatedSellFillMinutes,
                sellToBuyVolumeRatio = sellToBuyVolumeRatio,
                buyVolumePerHour = buyVolumePerHour,
                sellVolumePerHour = sellVolumePerHour,
                nearTopBuyOrders = quote.nearTopBuyOrders ?: quote.topBuyLevelOrders,
                nearTopSellOrders = quote.nearTopSellOrders ?: quote.topSellLevelOrders,
                nearTopBuyUnits = nearTopBuyUnitsEffective,
                nearTopSellUnits = nearTopSellUnitsEffective,
                sessionMultiplier = sessionMultiplier,
                marketPulse = marketPulse,
                manipulationWarning = manipWarning,
                scoreFormulaSummary = scoreFormulaSummary,
                buyOrderLevels = quote.buyOrderLevels.take(5),
                sellOfferLevels = quote.sellOfferLevels.take(5),
                rootCategory = rootCat,
                rawProductId = quote.rawProductId,
                sizingLimiter = sizingLimiter,
            )
        } else {
            null
        }

        if (reasons.isNotEmpty()) {
            val needsVolumeCandidate = if (
                candidate != null &&
                volumeUnknown &&
                config.preferKnownVolume &&
                reasons.size == 1 &&
                reasons.first() == FilterRejectionReason.UNKNOWN_VOLUME
            ) {
                candidate
            } else {
                null
            }
            return EvaluationOutcome.Rejected(
                detail = RejectedQuote(
                    quote = quote,
                    primaryReason = reasons.first(),
                    allReasons = reasons,
                    entryBuyPrice = entryBuyPrice,
                    exitSellPrice = exitSellPrice,
                    netProfitPerUnit = if (netProfitPerUnit.isFinite()) netProfitPerUnit else null,
                    netMarginPercent = if (netMarginPercent.isFinite()) netMarginPercent else null,
                    spreadRatio = if (spreadRatio.isFinite()) spreadRatio else null,
                    effectiveHourlyVolume = effectiveHourlyVolume,
                    volumeUnknown = volumeUnknown,
                    recommendedQuantity = recommendedQuantity,
                    estimatedProfitPerHour = estimatedProfitPerHour?.takeIf { it.isFinite() },
                ),
                needsVolumeCandidate = needsVolumeCandidate,
            )
        }

        return EvaluationOutcome.Accepted(candidate!!)
    }

    private fun formatCompactCap(value: Double): String = when {
        value >= 1_000_000_000.0 -> {
            val b = value / 1_000_000_000.0
            if (b == kotlin.math.floor(b)) "${b.toLong()}B" else String.format(Locale.US, "%.1fB", b)
        }
        value >= 1_000_000.0 -> {
            val m = value / 1_000_000.0
            if (m == kotlin.math.floor(m)) "${m.toLong()}M" else String.format(Locale.US, "%.1fM", m)
        }
        value >= 1_000.0 -> "${(value / 1_000.0).toLong()}k"
        else -> "${value.toLong()}"
    }
}
