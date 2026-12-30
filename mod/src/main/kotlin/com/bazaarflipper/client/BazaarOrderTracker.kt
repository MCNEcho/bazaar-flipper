package com.bazaarflipper.client

import com.bazaarflipper.market.GuiBazaarMarketSource
import java.util.Locale
import kotlin.math.max

enum class CancelDecision {
    OUTBID,
    STALE,
}

data class TrackedOrder(
    val key: String,
    val side: String,
    val itemName: String,
    val expectedPrice: Double,
    val quantity: Int,
    val placedAtEpochMs: Long,
    val recordedVolumeCoins: Double = 0.0,
    val recordedVolumeUtcDate: String = "",
)

data class SessionItemStats(
    var fillCount: Int = 0,
    var totalFillMs: Long = 0L,
    var outbidCancelCount: Int = 0,
    var staleCancelCount: Int = 0,
    var lastOutcomeAtMs: Long = 0L,
) {
    val averageFillMs: Double?
        get() = if (fillCount > 0) totalFillMs.toDouble() / fillCount.toDouble() else null
}

class BazaarOrderTracker(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val trackedOrders = LinkedHashMap<String, TrackedOrder>()
    private val suppressedUntilMs = LinkedHashMap<String, Long>()
    private val entrySuppressedUntilMs = LinkedHashMap<String, Long>()
    private val itemStats = LinkedHashMap<String, SessionItemStats>()

    companion object {
        private const val OUTBID_THRESHOLD = 0.095
        const val SESSION_FEEDBACK_DECAY_MS = 25L * 60_000L

        fun keyFor(side: String, itemName: String): String =
            "${side.trim().uppercase(Locale.ROOT)}:${GuiBazaarMarketSource.normalizeItemId(itemName)}"

        fun staleTimeoutMs(
            totalOrderValueCoins: Double,
            minOrderAgeBeforeCancelSec: Long,
            orderCancelMinutesPerMillion: Double,
        ): Long {
            val minMs = minOrderAgeBeforeCancelSec.coerceAtLeast(0L) * 1_000L
            val scaledMs = ((totalOrderValueCoins.coerceAtLeast(0.0) / 1_000_000.0) * orderCancelMinutesPerMillion.coerceAtLeast(0.0) * 60_000.0).toLong()
            return max(minMs, scaledMs)
        }

        /**
         * Single source of truth for thin level-1 sell bait detection shared by sell placement
         * (`computeSafeSellCustomPrice`) and outbid cancellation (`shouldCancel`).
         * Requires meaningful hourly flow (>= 30/h), queue wait < 2 min, thin level-1 size,
         * and target price within Hypixel's 1.45x safe custom-price ceiling.
         */
        fun isThinSellBait(
            topSellPrice: Double,
            secondSellPrice: Double?,
            unitsAhead: Long,
            sellVolumePerHour: Double?,
            referenceSellPrice: Double? = null,
        ): Boolean {
            if (secondSellPrice == null || !topSellPrice.isFinite() || topSellPrice <= 0.0 || !secondSellPrice.isFinite()) {
                return false
            }
            if (unitsAhead <= 0L || topSellPrice >= secondSellPrice * 0.92) {
                return false
            }
            val vol = sellVolumePerHour?.takeIf { it.isFinite() && it > 0.0 } ?: return false
            if (vol < 30.0) return false
            val queueWaitMin = (unitsAhead.toDouble() / vol) * 60.0
            if (queueWaitMin >= 2.0) return false
            val thinThreshold = maxOf(5L, (vol * 0.03).toLong())
            if (unitsAhead > thinThreshold) return false
            val ref = referenceSellPrice ?: (secondSellPrice - 0.1)
            if (!ref.isFinite() || ref > topSellPrice * 1.45) return false
            return true
        }
    }

    @Synchronized
    fun recordOrderPlaced(
        side: String,
        itemName: String,
        expectedPrice: Double,
        quantity: Int,
        nowMs: Long = clockMs(),
        recordedVolumeCoins: Double = 0.0,
        recordedVolumeUtcDate: String = "",
    ) {
        val key = keyFor(side, itemName)
        trackedOrders[key] = TrackedOrder(
            key = key,
            side = side.uppercase(Locale.ROOT),
            itemName = itemName.trim(),
            expectedPrice = expectedPrice,
            quantity = quantity,
            placedAtEpochMs = nowMs,
            recordedVolumeCoins = if (recordedVolumeCoins.isFinite() && recordedVolumeCoins > 0.0) recordedVolumeCoins else 0.0,
            recordedVolumeUtcDate = recordedVolumeUtcDate,
        )
    }

    @Synchronized
    fun restoreOrRemoveOrder(side: String, itemName: String, previous: TrackedOrder?) {
        val key = keyFor(side, itemName)
        if (previous != null) {
            trackedOrders[key] = previous
        } else {
            trackedOrders.remove(key)
        }
    }

    @Synchronized
    fun recordOrderClaimed(
        side: String,
        itemName: String,
        claimedQuantity: Int,
        nowMs: Long = clockMs(),
    ) {
        if (claimedQuantity <= 0) return
        val key = keyFor(side, itemName)
        val tracked = trackedOrders[key] ?: return
        if (claimedQuantity >= tracked.quantity) {
            recordOrderFilled(side, itemName, nowMs)
        } else {
            trackedOrders[key] = tracked.copy(quantity = (tracked.quantity - claimedQuantity).coerceAtLeast(1))
        }
    }

    @Synchronized
    fun recordOrderFilled(
        side: String,
        itemName: String,
        nowMs: Long = clockMs(),
    ) {
        val key = keyFor(side, itemName)
        val tracked = trackedOrders.remove(key)
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (slug.isEmpty()) return
        val stats = itemStats.getOrPut(slug) { SessionItemStats() }
        resetExpiredStats(stats, nowMs)
        if (tracked != null) {
            stats.fillCount++
            stats.totalFillMs += (nowMs - tracked.placedAtEpochMs).coerceAtLeast(0L)
            if (stats.outbidCancelCount > 0) {
                stats.outbidCancelCount--
            }
            if (stats.staleCancelCount > 0) {
                stats.staleCancelCount--
            }
        }
        stats.lastOutcomeAtMs = nowMs
    }

    @Synchronized
    fun recordCancelled(
        side: String,
        itemName: String,
        cancelSuppressSec: Long = 30L,
        nowMs: Long = clockMs(),
        decision: CancelDecision? = null,
    ) {
        val key = keyFor(side, itemName)
        trackedOrders.remove(key)
        val baseSuppress = cancelSuppressSec.coerceAtLeast(0L)
        suppressedUntilMs[key] = nowMs + baseSuppress * 1_000L
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (slug.isNotEmpty() && decision != null) {
            val stats = itemStats.getOrPut(slug) { SessionItemStats() }
            resetExpiredStats(stats, nowMs)
            when (decision) {
                CancelDecision.OUTBID -> stats.outbidCancelCount++
                CancelDecision.STALE -> stats.staleCancelCount++
            }
            stats.lastOutcomeAtMs = nowMs
            // Escalate re-entry cooldown on items that keep getting outbid or going stale.
            val escalatedEntrySec = when (decision) {
                CancelDecision.STALE -> if (stats.staleCancelCount >= 2) maxOf(baseSuppress, 900L) else maxOf(baseSuppress, 300L)
                CancelDecision.OUTBID -> when {
                    stats.outbidCancelCount >= 3 -> maxOf(baseSuppress, 300L)
                    stats.outbidCancelCount >= 2 -> maxOf(baseSuppress, 120L)
                    else -> baseSuppress
                }
            }
            if (escalatedEntrySec > baseSuppress) {
                entrySuppressedUntilMs[key] = maxOf(
                    entrySuppressedUntilMs[key] ?: 0L,
                    nowMs + escalatedEntrySec * 1_000L,
                )
            }
        }
    }

    private fun resetExpiredStats(stats: SessionItemStats, nowMs: Long) {
        if (stats.lastOutcomeAtMs > 0L && nowMs - stats.lastOutcomeAtMs >= SESSION_FEEDBACK_DECAY_MS) {
            stats.fillCount = 0
            stats.totalFillMs = 0L
            stats.outbidCancelCount = 0
            stats.staleCancelCount = 0
        }
    }

    fun sessionItemStats(itemName: String): SessionItemStats? =
        itemStats[GuiBazaarMarketSource.normalizeItemId(itemName)]

    @Synchronized
    fun sessionItemScoreMultipliers(nowMs: Long = clockMs()): Map<String, Double> {
        if (itemStats.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Double>()
        for ((slug, stats) in itemStats) {
            if (stats.lastOutcomeAtMs <= 0L) continue
            val ageMs = (nowMs - stats.lastOutcomeAtMs).coerceAtLeast(0L)
            if (ageMs >= SESSION_FEEDBACK_DECAY_MS) continue
            val decay = (1.0 - ageMs.toDouble() / SESSION_FEEDBACK_DECAY_MS.toDouble()).coerceIn(0.0, 1.0)
            val raw = when {
                stats.staleCancelCount >= 2 -> 0.10
                stats.staleCancelCount >= 1 || stats.outbidCancelCount >= 3 -> 0.20
                stats.outbidCancelCount >= 2 -> 0.40
                stats.outbidCancelCount == 1 -> 0.75
                stats.fillCount > 0 -> {
                    val avg = stats.averageFillMs ?: Double.MAX_VALUE
                    when {
                        avg <= 60_000.0 -> 1.35
                        avg <= 120_000.0 -> 1.20
                        avg <= 180_000.0 -> 1.10
                        else -> 1.0
                    }
                }
                else -> 1.0
            }
            if (raw != 1.0) {
                val multiplier = 1.0 + (raw - 1.0) * decay
                out[slug] = multiplier
                out[slug.lowercase(Locale.ROOT)] = multiplier
            }
        }
        return out
    }

    /**
     * Suppresses placing new orders for (side, itemName) briefly without disturbing any live tracked
     * order's age or outbid/stale cancel monitoring.
     */
    @Synchronized
    fun suppress(
        side: String,
        itemName: String,
        suppressSec: Long = 30L,
        nowMs: Long = clockMs(),
    ) {
        val key = keyFor(side, itemName)
        entrySuppressedUntilMs[key] = nowMs + suppressSec.coerceAtLeast(0L) * 1_000L
    }

    @Synchronized
    fun clearSuppression(side: String, itemName: String) {
        entrySuppressedUntilMs.remove(keyFor(side, itemName))
    }

    @Synchronized
    fun isCancelSuppressed(side: String, itemName: String, nowMs: Long = clockMs()): Boolean {
        val key = keyFor(side, itemName)
        val until = suppressedUntilMs[key] ?: return false
        if (nowMs >= until) {
            suppressedUntilMs.remove(key)
            return false
        }
        return true
    }

    @Synchronized
    fun isEntrySuppressed(side: String, itemName: String, nowMs: Long = clockMs()): Boolean {
        val key = keyFor(side, itemName)
        val until = entrySuppressedUntilMs[key] ?: return false
        if (nowMs >= until) {
            entrySuppressedUntilMs.remove(key)
            return false
        }
        return true
    }

    @Synchronized
    fun isSuppressed(side: String, itemName: String, nowMs: Long = clockMs()): Boolean {
        if (isCancelSuppressed(side, itemName, nowMs)) return true
        return isEntrySuppressed(side, itemName, nowMs)
    }

    @Synchronized
    fun tracked(side: String, itemName: String): TrackedOrder? =
        trackedOrders[keyFor(side, itemName)]

    @Synchronized
    fun allTrackedOrders(): List<TrackedOrder> =
        trackedOrders.values.toList()

    @Synchronized
    fun shouldCancel(
        entry: ActiveOrderEntry,
        marketTopPrice: Double?,
        nowMs: Long = clockMs(),
        minOrderAgeBeforeCancelSec: Long = 300L,
        outbidRelistCooldownSec: Long = 20L,
        orderCancelMinutesPerMillion: Double = 15.0,
        outbidStatus: OutbidStatus? = null,
        sideHourlyVolume: Double? = null,
        secondSellOfferPrice: Double? = null,
    ): CancelDecision? {
        if (entry.isFilled) return null
        val key = keyFor(entry.side, entry.itemName)
        val record = trackedOrders.getOrPut(key) {
            TrackedOrder(
                key = key,
                side = entry.side.uppercase(Locale.ROOT),
                itemName = entry.itemName,
                expectedPrice = entry.pricePerUnit ?: 0.0,
                quantity = entry.orderAmount ?: 1,
                placedAtEpochMs = nowMs,
            )
        }

        val ageMs = nowMs - record.placedAtEpochMs
        val outbidCooldownMs = outbidRelistCooldownSec.coerceAtLeast(0L) * 1_000L

        val orderPrice = entry.pricePerUnit ?: record.expectedPrice.takeIf { it > 0.0 }
        if (ageMs >= outbidCooldownMs && orderPrice != null && orderPrice > 0.0) {
            val isBuy = entry.side.equals("BUY", ignoreCase = true)
            if (outbidStatus != null) {
                val relMovePct = (outbidStatus.outbidByCoins / orderPrice) * 100.0
                val queueWaitMinutes = sideHourlyVolume
                    ?.takeIf { it.isFinite() && it > 0.0 }
                    ?.let { (outbidStatus.itemsAhead.toDouble() / it) * 60.0 }

                // Shared thin level-1 sell bait guard: matches sell placement rules identically so
                // offers are never listed above bait and then immediately cancelled (or vice versa).
                val isThinSellBait = !isBuy &&
                    secondSellOfferPrice != null &&
                    secondSellOfferPrice.isFinite() &&
                    secondSellOfferPrice >= orderPrice - OUTBID_THRESHOLD &&
                    isThinSellBait(
                        topSellPrice = outbidStatus.bestCompetitorPrice,
                        secondSellPrice = secondSellOfferPrice,
                        unitsAhead = outbidStatus.itemsAhead,
                        sellVolumePerHour = sideHourlyVolume,
                        referenceSellPrice = orderPrice,
                    )

                if (!isThinSellBait) {
                    val materialOutbid = when {
                        relMovePct >= 0.5 -> true
                        queueWaitMinutes != null -> queueWaitMinutes >= 2.0
                        else -> outbidStatus.ordersAhead >= 2 || outbidStatus.itemsAhead >= 10L
                    }
                    if (materialOutbid) {
                        return CancelDecision.OUTBID
                    }
                }
            } else if (marketTopPrice != null && marketTopPrice > 0.0) {
                if (isBuy && marketTopPrice >= orderPrice + OUTBID_THRESHOLD) {
                    return CancelDecision.OUTBID
                }
                if (!isBuy && marketTopPrice <= orderPrice - OUTBID_THRESHOLD) {
                    return CancelDecision.OUTBID
                }
            }
        }

        val totalVal = (orderPrice ?: 0.0) * (entry.orderAmount ?: record.quantity).coerceAtLeast(1)
        val staleMs = staleTimeoutMs(totalVal, minOrderAgeBeforeCancelSec, orderCancelMinutesPerMillion)
        if (ageMs >= staleMs) {
            return CancelDecision.STALE
        }
        return null
    }
}
