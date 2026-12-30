package com.bazaarflipper.market

import kotlin.math.max
import kotlin.math.roundToInt

enum class PriceTrend(val glyph: String, val label: String) {
    RISING("▲", "Rising"),
    STABLE("●", "Stable"),
    FALLING("▼", "Falling"),
}

data class MarketPulse(
    val windowMinutes: Int,
    val extraOrdersInWindow: Double,
    val extraOrdersPerMinute: Double,
    val trend: PriceTrend,
    val buyDeviationPct: Double,
    val sellDeviationPct: Double,
    val sampleCount: Int,
    val recentFlowRatio: Double? = null,
)

private data class PulseSample(
    val timestampMs: Long,
    val buyOrderPrice: Double,
    val sellOfferPrice: Double,
    val nearTopBuyOrders: Int?,
    val nearTopSellOrders: Int?,
    val buyMovingWeek: Double? = null,
    val sellMovingWeek: Double? = null,
)

class MarketPulseTracker(
    private val maxSamples: Int = MAX_SAMPLES,
) {
    companion object {
        const val MAX_SAMPLES = 40
        private const val MIN_NON_API_INTERVAL_MS = 10_000L
        private const val TREND_THRESHOLD_PCT = 1.5
        private const val UNDERCUT_EPSILON = 0.05
    }

    private val lock = Any()
    private val buffers = LinkedHashMap<String, ArrayDeque<PulseSample>>()
    private var lastApiUpdatedMs: Long = 0L
    private var lastSnapshotSampleMs: Long = 0L

    fun recordSnapshot(snapshot: MarketSnapshot): Boolean {
        val apiTs = snapshot.apiLastUpdatedEpochMs
        val sampleTs = if (apiTs > 0L) apiTs else snapshot.capturedAtEpochMs
        if (sampleTs <= 0L) return false

        synchronized(lock) {
            if (apiTs > 0L) {
                if (apiTs <= lastApiUpdatedMs) return false
                lastApiUpdatedMs = apiTs
            } else {
                if (lastSnapshotSampleMs > 0L && (sampleTs - lastSnapshotSampleMs) < MIN_NON_API_INTERVAL_MS) {
                    return false
                }
                lastSnapshotSampleMs = sampleTs
            }

            val cap = maxSamples.coerceAtLeast(2)
            for ((itemId, quote) in snapshot.quotes) {
                if (!quote.buyOrderPrice.isFinite() || quote.buyOrderPrice <= 0.0 ||
                    !quote.sellOfferPrice.isFinite() || quote.sellOfferPrice <= 0.0
                ) {
                    continue
                }
                val buf = buffers.getOrPut(itemId) { ArrayDeque(cap) }
                buf.addLast(
                    PulseSample(
                        timestampMs = sampleTs,
                        buyOrderPrice = quote.buyOrderPrice,
                        sellOfferPrice = quote.sellOfferPrice,
                        nearTopBuyOrders = quote.nearTopBuyOrders ?: quote.topBuyLevelOrders,
                        nearTopSellOrders = quote.nearTopSellOrders ?: quote.topSellLevelOrders,
                        buyMovingWeek = quote.buyMovingWeek,
                        sellMovingWeek = quote.sellMovingWeek,
                    )
                )
                while (buf.size > cap) {
                    buf.removeFirst()
                }
            }
            return true
        }
    }

    fun sampleCountFor(itemId: String): Int = synchronized(lock) {
        buffers[itemId]?.size ?: 0
    }

    fun pulseFor(itemId: String): MarketPulse? = synchronized(lock) {
        val buf = buffers[itemId] ?: return null
        computePulse(buf)
    }

    fun recentPrices(itemId: String): List<Pair<Double, Double>> = synchronized(lock) {
        val buf = buffers[itemId] ?: return emptyList()
        buf.map { it.buyOrderPrice to it.sellOfferPrice }
    }

    fun allPulses(): Map<String, MarketPulse> = synchronized(lock) {
        if (buffers.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, MarketPulse>(buffers.size)
        for ((itemId, buf) in buffers) {
            computePulse(buf)?.let { out[itemId] = it }
        }
        out
    }

    fun clear() = synchronized(lock) {
        buffers.clear()
        lastApiUpdatedMs = 0L
        lastSnapshotSampleMs = 0L
    }

    private fun computePulse(buf: ArrayDeque<PulseSample>): MarketPulse? {
        if (buf.size < 2) return null
        val first = buf.first()
        val last = buf.last()
        val spanMs = max(60_000L, last.timestampMs - first.timestampMs)
        val spanMinutesDouble = spanMs / 60_000.0
        val windowMinutes = spanMinutesDouble.roundToInt().coerceIn(1, 10)

        var extraOrders = 0.0
        var sumBuy = 0.0
        var sumSell = 0.0
        var prev: PulseSample? = null
        for (sample in buf) {
            sumBuy += sample.buyOrderPrice
            sumSell += sample.sellOfferPrice
            if (prev != null) {
                val pb = prev.nearTopBuyOrders
                val cb = sample.nearTopBuyOrders
                if (pb != null && cb != null && cb > pb) {
                    extraOrders += (cb - pb).toDouble()
                }
                val ps = prev.nearTopSellOrders
                val cs = sample.nearTopSellOrders
                if (ps != null && cs != null && cs > ps) {
                    extraOrders += (cs - ps).toDouble()
                }
                if (sample.buyOrderPrice > prev.buyOrderPrice + UNDERCUT_EPSILON) {
                    extraOrders += 0.5
                }
                if (sample.sellOfferPrice < prev.sellOfferPrice - UNDERCUT_EPSILON) {
                    extraOrders += 0.5
                }
            }
            prev = sample
        }

        val count = buf.size.toDouble()
        val avgBuy = sumBuy / count
        val avgSell = sumSell / count
        val buyDevPct = if (avgBuy > 0.0) ((last.buyOrderPrice - avgBuy) / avgBuy) * 100.0 else 0.0
        val sellDevPct = if (avgSell > 0.0) ((last.sellOfferPrice - avgSell) / avgSell) * 100.0 else 0.0
        val midDevPct = (buyDevPct + sellDevPct) / 2.0

        val trend = when {
            midDevPct >= TREND_THRESHOLD_PCT -> PriceTrend.RISING
            midDevPct <= -TREND_THRESHOLD_PCT -> PriceTrend.FALLING
            else -> PriceTrend.STABLE
        }

        // Short-term poll-delta volume estimator:
        // movingWeek(t2) - movingWeek(t1) ≈ actualNewVolume - expectedExpired7dVolume
        // => recentFlowRatio = 1.0 + delta / (avgHourlyVol * dtHours), computed over >= 2m & >= 3 samples.
        val rawSpanMs = last.timestampMs - first.timestampMs
        val recentFlowRatio = if (buf.size >= 3 && rawSpanMs >= 120_000L) {
            val dtHours = rawSpanMs.toDouble() / 3_600_000.0
            val buyRatio = estimateFlowRatio(first.buyMovingWeek, last.buyMovingWeek, dtHours)
            val sellRatio = estimateFlowRatio(first.sellMovingWeek, last.sellMovingWeek, dtHours)
            when {
                buyRatio != null && sellRatio != null -> minOf(buyRatio, sellRatio)
                buyRatio != null -> buyRatio
                else -> sellRatio
            }
        } else {
            null
        }

        return MarketPulse(
            windowMinutes = windowMinutes,
            extraOrdersInWindow = extraOrders,
            extraOrdersPerMinute = extraOrders / spanMinutesDouble,
            trend = trend,
            buyDeviationPct = buyDevPct,
            sellDeviationPct = sellDevPct,
            sampleCount = buf.size,
            recentFlowRatio = recentFlowRatio,
        )
    }

    private fun estimateFlowRatio(startWeek: Double?, endWeek: Double?, dtHours: Double): Double? {
        if (startWeek == null || endWeek == null || !startWeek.isFinite() || !endWeek.isFinite()) return null
        if (startWeek <= 0.0 || endWeek <= 0.0 || dtHours <= 0.0) return null
        val avgHourly = ((startWeek + endWeek) / 2.0) / 168.0
        val expectedExpired = avgHourly * dtHours
        if (expectedExpired < 1.0) return null
        val delta = endWeek - startWeek
        return (1.0 + delta / expectedExpired).coerceIn(0.25, 2.50)
    }
}
