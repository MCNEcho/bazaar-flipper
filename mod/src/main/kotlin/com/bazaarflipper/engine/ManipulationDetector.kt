package com.bazaarflipper.engine

import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.MarketPulse
import java.util.Locale
import kotlin.math.abs

enum class ManipulationSeverity(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
}

data class ManipulationWarning(
    val severity: ManipulationSeverity,
    val reasons: List<String>,
)

object ManipulationDetector {
    fun assess(
        quote: BazaarQuote,
        pulse: MarketPulse?,
        effectiveHourlyVolume: Double?,
        sensitivityDeviationPct: Double = 12.0,
        minSafeVolume: Double = 25.0,
    ): ManipulationWarning? {
        val reasons = ArrayList<String>()
        var severe = false
        var medium = false
        val safeDev = sensitivityDeviationPct.coerceAtLeast(1.0)
        val safeVol = minSafeVolume.coerceAtLeast(0.0)

        if (pulse != null && pulse.sampleCount >= 3) {
            if (abs(pulse.buyDeviationPct) >= safeDev) {
                reasons.add(String.format(Locale.US, "Buy price %+.1f%% vs rolling avg", pulse.buyDeviationPct))
                if (abs(pulse.buyDeviationPct) >= safeDev * 2.0) severe = true else medium = true
            }
            if (abs(pulse.sellDeviationPct) >= safeDev) {
                reasons.add(String.format(Locale.US, "Sell price %+.1f%% vs rolling avg", pulse.sellDeviationPct))
                if (abs(pulse.sellDeviationPct) >= safeDev * 2.0) severe = true else medium = true
            }
        }

        if (effectiveHourlyVolume != null && effectiveHourlyVolume < safeVol) {
            reasons.add(String.format(Locale.US, "Low volume (%.1f/h < %.0f/h)", effectiveHourlyVolume, safeVol))
        }

        // Sell offers are sorted ascending (cheapest first: sellOfferPrice <= secondSellOfferPrice).
        val secondSell = quote.secondSellOfferPrice
        if (secondSell != null && secondSell.isFinite() && secondSell > 0.0 && quote.sellOfferPrice < secondSell * 0.90) {
            val gapPct = ((secondSell - quote.sellOfferPrice) / secondSell) * 100.0
            reasons.add(String.format(Locale.US, "Top sell -%.1f%% below level 2", gapPct))
            if (gapPct >= 20.0) severe = true else medium = true
        }

        // Buy orders are sorted descending (highest first: buyOrderPrice >= secondBuyOrderPrice).
        val secondBuy = quote.secondBuyOrderPrice
        if (secondBuy != null && secondBuy.isFinite() && secondBuy > 0.0 && quote.buyOrderPrice > secondBuy * 1.10) {
            val gapPct = ((quote.buyOrderPrice - secondBuy) / secondBuy) * 100.0
            reasons.add(String.format(Locale.US, "Top buy +%.1f%% above level 2", gapPct))
            if (gapPct >= 20.0) severe = true else medium = true
        }

        if (reasons.isEmpty()) return null
        val severity = when {
            severe || reasons.size >= 2 -> ManipulationSeverity.HIGH
            medium -> ManipulationSeverity.MEDIUM
            else -> ManipulationSeverity.LOW
        }
        return ManipulationWarning(severity = severity, reasons = reasons)
    }
}
