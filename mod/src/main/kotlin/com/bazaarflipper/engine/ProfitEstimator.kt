package com.bazaarflipper.engine

import com.bazaarflipper.client.DynamicSlotScaler
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.ModConfig
import kotlin.math.max
import kotlin.math.min

data class HourlyProfitPrediction(
    val conservativeCoinsPerHour: Double,
    val expectedCoinsPerHour: Double,
    val optimisticCoinsPerHour: Double,
    val limitingFactor: String,
    val usedPurseCoins: Double,
    val isLivePurse: Boolean,
    val activeCandidateCount: Int,
)

object ProfitEstimator {
    private const val FALLBACK_PURSE_COINS = 50_000_000.0

    fun predict(
        candidates: List<FlipCandidate>,
        config: ModConfig,
        livePurse: Double?,
        dailyLimitRemainingCoins: Double = config.dailyBazaarLimitCoins,
        freeInventorySlots: Int = ItemStackLimits.MAIN_INVENTORY_SIZE,
    ): HourlyProfitPrediction {
        val isLive = livePurse != null && livePurse.isFinite() && livePurse > 0.0
        val usedPurse = if (isLive) livePurse!! else FALLBACK_PURSE_COINS

        if (freeInventorySlots <= 0) {
            return HourlyProfitPrediction(0.0, 0.0, 0.0, "Inventory full", usedPurse, isLive, 0)
        }
        if (dailyLimitRemainingCoins <= 0.0) {
            return HourlyProfitPrediction(0.0, 0.0, 0.0, "Daily limit reached", usedPurse, isLive, 0)
        }
        val knownCandidates = candidates.filter { it.estimatedProfitPerHour != null && it.estimatedProfitPerHour > 0.0 }
        if (knownCandidates.isEmpty()) {
            return HourlyProfitPrediction(0.0, 0.0, 0.0, "No passing flips", usedPurse, isLive, 0)
        }

        val maxPurseFraction = min(config.budgetFractionOfPurse, config.maxSingleItemPursePercent / 100.0)
        val spendablePurse = (usedPurse - config.purseFloorReserveCoins.coerceAtLeast(0.0)).coerceAtLeast(0.0)
        val targetOrderBudget = min(config.maxOrderBudgetCoins, spendablePurse * maxPurseFraction)
        val effectiveSlots = DynamicSlotScaler.effectiveMaxTotalOrdersForNewBuy(
            taxTier = config.bazaarFlipperUpgrade,
            configuredMaxOrders = config.effectiveMaxActiveOrders,
            dynamicEnabled = config.dynamicSlotScalingEnabled,
            spendablePurse = spendablePurse,
            targetOrderBudgetCoins = targetOrderBudget,
        )
        val activeCount = min(effectiveSlots, knownCandidates.size)
        val basket = knownCandidates.take(activeCount)

        val totalCapital = basket.sumOf { max(0.0, it.capitalRequired) }
        val purseScale = if (totalCapital > usedPurse && totalCapital > 0.0) usedPurse / totalCapital else 1.0

        val rawHourlyProfit = basket.sumOf { it.estimatedProfitPerHour ?: 0.0 } * purseScale
        val rawHourlyTurnover = basket.sumOf { c ->
            val netProfit = max(1.0, c.netProfitPerUnit)
            val estUnitsPerHour = (c.estimatedProfitPerHour ?: 0.0) / netProfit
            estUnitsPerHour * (c.entryBuyPrice + c.exitSellPrice)
        } * purseScale

        val speedFactor = when (config.flipSpeed) {
            FlipSpeed.LEGIT -> 0.72
            FlipSpeed.NORMAL -> 0.90
            FlipSpeed.MACH_FUCK -> 1.05
        }
        val styleFactor = when (config.flipStyle) {
            FlipStyle.ACTIVE -> 1.0
            FlipStyle.PASSIVE -> 0.65
        }

        var expected = rawHourlyProfit * speedFactor * styleFactor
        var dailyLimited = false
        val effectiveHourlyTurnover = rawHourlyTurnover * speedFactor * styleFactor
        if (effectiveHourlyTurnover > dailyLimitRemainingCoins && effectiveHourlyTurnover > 0.0) {
            expected *= (dailyLimitRemainingCoins / effectiveHourlyTurnover)
            dailyLimited = true
        }

        val dominantBasketLimiter = basket.mapNotNull { it.sizingLimiter.takeIf { s -> s.isNotBlank() } }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

        val limitingFactor = when {
            dailyLimited -> "Daily limit"
            purseScale < 0.999 -> "Purse"
            dominantBasketLimiter != null && (dominantBasketLimiter.contains("max/order") || dominantBasketLimiter.contains("exposure") || dominantBasketLimiter.contains("Inventory")) ->
                dominantBasketLimiter
            activeCount < knownCandidates.size -> "Order slots ($effectiveSlots)"
            dominantBasketLimiter != null -> dominantBasketLimiter
            config.flipSpeed == FlipSpeed.LEGIT -> "Speed (${config.flipSpeed.displayName})"
            config.flipStyle == FlipStyle.PASSIVE -> "Passive hold"
            else -> "Market liquidity"
        }

        return HourlyProfitPrediction(
            conservativeCoinsPerHour = expected * 0.55,
            expectedCoinsPerHour = expected,
            optimisticCoinsPerHour = expected * 1.35,
            limitingFactor = limitingFactor,
            usedPurseCoins = usedPurse,
            isLivePurse = isLive,
            activeCandidateCount = activeCount,
        )
    }
}
