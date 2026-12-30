package com.bazaarflipper.engine

import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.ModConfig
import kotlin.math.min

object PurseOptimizer {
    fun effectiveActionDelayMs(config: ModConfig): Long =
        if (config.fuckItWeBallMode) config.flipSpeed.actionDelayMs else config.actionDelayMs

    fun optimizeForPurse(base: ModConfig, livePurse: Double?): ModConfig {
        val cappedMaxOrders = base.effectiveMaxActiveOrders
        if (!base.fuckItWeBallMode) return base.copy(maxActiveOrders = cappedMaxOrders)
        val purse = if (livePurse != null && livePurse.isFinite() && livePurse > 0.0) {
            livePurse
        } else {
            50_000_000.0
        }
        val tiered = when {
            purse < 5_000_000.0 -> base.copy(
                minMarginCoins = 250.0,
                minMarginPercent = 2.0,
                minHourlyVolume = 60.0,
                minEstimatedProfitPerHour = 100_000.0,
                estimatedFillShare = 0.12,
                budgetFractionOfPurse = 0.30,
                maxOrderBudgetCoins = min(purse * 0.30, 5_000_000.0).coerceAtLeast(100_000.0),
                maxActiveOrders = cappedMaxOrders,
            )
            purse < 50_000_000.0 -> base.copy(
                minMarginCoins = 250.0,
                minMarginPercent = 1.0,
                minHourlyVolume = 25.0,
                minEstimatedProfitPerHour = 150_000.0,
                estimatedFillShare = 0.18,
                budgetFractionOfPurse = 0.25,
                maxOrderBudgetCoins = 15_000_000.0,
                maxActiveOrders = cappedMaxOrders,
            )
            purse < 250_000_000.0 -> base.copy(
                minMarginCoins = 500.0,
                minMarginPercent = 0.6,
                minHourlyVolume = 15.0,
                minEstimatedProfitPerHour = 250_000.0,
                estimatedFillShare = 0.22,
                budgetFractionOfPurse = 0.25,
                maxOrderBudgetCoins = 75_000_000.0,
                maxActiveOrders = cappedMaxOrders,
            )
            else -> base.copy(
                minMarginCoins = 1_000.0,
                minMarginPercent = 0.5,
                minHourlyVolume = 10.0,
                minEstimatedProfitPerHour = 400_000.0,
                estimatedFillShare = 0.25,
                budgetFractionOfPurse = 0.20,
                maxOrderBudgetCoins = 150_000_000.0,
                maxActiveOrders = cappedMaxOrders,
            )
        }
        val style = base.flipStyle
        val adjustedMinVol = if (style == FlipStyle.PASSIVE) {
            when {
                purse < 5_000_000.0 -> 8.0
                purse < 50_000_000.0 -> 6.0
                purse < 250_000_000.0 -> 5.0
                else -> 4.0
            }
        } else {
            tiered.minHourlyVolume
        }
        val adjustedMinEstProfitHr = if (style == FlipStyle.PASSIVE) {
            min(tiered.minEstimatedProfitPerHour, 100_000.0)
        } else {
            tiered.minEstimatedProfitPerHour
        }
        return tiered.copy(
            minHourlyVolume = adjustedMinVol,
            minEstimatedProfitPerHour = adjustedMinEstProfitHr,
            outbidRelistCooldownSec = style.outbidRelistCooldownSec,
            minOrderAgeBeforeCancelSec = style.minOrderAgeBeforeCancelSec,
            orderCancelMinutesPerMillion = style.staleCancelMinutes,
            actionDelayMs = base.flipSpeed.actionDelayMs,
        )
    }
}
