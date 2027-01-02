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
    val lastPlacedAtEpochMs: Long = placedAtEpochMs,
)

data class SessionSummaryStats(
    val totalFills: Int,
    val totalOutbidCancels: Int,
    val totalStaleCancels: Int,
    val avgFillSeconds: Double?,
)

data class ObservedFillTiming(
    val buyAvgMinutes: Double?,
    val buySampleCount: Int,
    val sellAvgMinutes: Double?,
    val sellSampleCount: Int,
)

data class QuarantinedItemInfo(
    val itemId: String,
    val displayName: String,
    val remainingSeconds: Long,
    val reason: String,
)

data class SessionItemStats(
    var displayName: String = "",
    var fillCount: Int = 0,
    var totalFillMs: Long = 0L,
    var buyFillCount: Int = 0,
    var totalBuyFillMs: Long = 0L,
    var sellFillCount: Int = 0,
    var totalSellFillMs: Long = 0L,
    var lastFastSellFillAtMs: Long = 0L,
    var outbidCancelCount: Int = 0,
    var staleCancelCount: Int = 0,
    var consecutiveZeroFillBuyOutbids: Int = 0,
    var lowFillSellOutbids: Int = 0,
    var quarantinedUntilMs: Long = 0L,
    var quarantinedAtMs: Long = 0L,
    var quarantineReason: String = "",
    var quarantineStrikes: Int = 0,
    var lastOutcomeAtMs: Long = 0L,
) {
    val averageFillMs: Double?
        get() = if (fillCount > 0) totalFillMs.toDouble() / fillCount.toDouble() else null

    val averageBuyFillMinutes: Double?
        get() = if (buyFillCount > 0) (totalBuyFillMs.toDouble() / buyFillCount.toDouble()) / 60_000.0 else null

    val averageSellFillMinutes: Double?
        get() = if (sellFillCount > 0) (totalSellFillMs.toDouble() / sellFillCount.toDouble()) / 60_000.0 else null
}

class BazaarOrderTracker(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private data class MissingObservation(
        val firstMissingMs: Long,
        val firstContainerId: Int,
    )

    private val trackedOrders = LinkedHashMap<String, TrackedOrder>()
    private val missingObservations = LinkedHashMap<String, MissingObservation>()
    private val suppressedUntilMs = LinkedHashMap<String, Long>()
    private val entrySuppressedUntilMs = LinkedHashMap<String, Long>()
    private val consecutiveOutbidRelists = LinkedHashMap<String, Pair<Int, Long>>()
    private val itemStats = LinkedHashMap<String, SessionItemStats>()
    private var sessionTotalFills: Int = 0
    private var sessionTotalFillMs: Long = 0L
    private var sessionTotalOutbidCancels: Int = 0
    private var sessionTotalStaleCancels: Int = 0

    companion object {
        private const val OUTBID_THRESHOLD = 0.095
        const val SESSION_FEEDBACK_DECAY_MS = 25L * 60_000L
        const val FAST_SELL_REBUY_WINDOW_MS = 5L * 60_000L
        const val FAST_SELL_THRESHOLD_MS = 180_000L
        const val SLOT_HOG_QUARANTINE_SEC = 10L * 60L
        const val ZERO_FILL_BUY_QUARANTINE_STRIKES = 3
        const val MIN_BUY_STRIKE_AGE_MS = 3L * 60_000L
        const val MIN_BUY_STRIKE_MOVE_PCT = 0.5
        const val MIN_STARVATION_RELEASE_AGE_SEC = 120L
        const val MAX_ESCALATED_QUARANTINE_MULTIPLIER = 4L
        const val MAX_ESCALATED_RELIST_COOLDOWN_SEC = 600L
        const val MAX_PENNY_WAR_SELL_COOLDOWN_SEC = 1_200L
        const val DEFAULT_GHOST_PRUNE_GRACE_MS = 10_000L
        const val DEFAULT_GHOST_PRUNE_CONFIRM_MS = 2_500L
        const val GHOST_PRUNE_STALE_MARKER_MS = 30_000L

        fun keyFor(side: String, itemName: String): String =
            "${side.trim().uppercase(Locale.ROOT)}:${GuiBazaarMarketSource.normalizeItemId(itemName)}"

        fun staleTimeoutMs(
            totalOrderValueCoins: Double,
            minOrderAgeBeforeCancelSec: Long,
            orderCancelMinutesPerMillion: Double,
            maxStaleMinutes: Double? = null,
        ): Long {
            val minMs = minOrderAgeBeforeCancelSec.coerceAtLeast(0L) * 1_000L
            val scaledMs = ((totalOrderValueCoins.coerceAtLeast(0.0) / 1_000_000.0) * orderCancelMinutesPerMillion.coerceAtLeast(0.0) * 60_000.0).toLong()
            val boundedMs = if (maxStaleMinutes != null && maxStaleMinutes.isFinite() && maxStaleMinutes > 0.0) {
                minOf(scaledMs, (maxStaleMinutes * 60_000.0).toLong())
            } else {
                scaledMs
            }
            return max(minMs, boundedMs)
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

        /**
         * Symmetric thin level-1 BUY bait guard: detects a tiny fake high buy order placed >= 8%
         * above level 2 on a liquid item so active BUY orders aren't needlessly cancelled & chased
         * into bait and FlipScorer can penalize baited books.
         */
        fun isThinBuyBait(
            topBuyPrice: Double,
            secondBuyPrice: Double?,
            unitsAhead: Long,
            buyVolumePerHour: Double?,
        ): Boolean {
            if (secondBuyPrice == null || !topBuyPrice.isFinite() || topBuyPrice <= 0.0 || !secondBuyPrice.isFinite() || secondBuyPrice <= 0.0) {
                return false
            }
            if (unitsAhead <= 0L || topBuyPrice <= secondBuyPrice * 1.08 || (topBuyPrice - secondBuyPrice) < 2.0) {
                return false
            }
            val vol = buyVolumePerHour?.takeIf { it.isFinite() && it > 0.0 } ?: return false
            if (vol < 30.0) return false
            val queueWaitMin = (unitsAhead.toDouble() / vol) * 60.0
            if (queueWaitMin >= 2.0) return false
            val thinThreshold = maxOf(5L, (vol * 0.03).toLong())
            return unitsAhead <= thinThreshold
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
        val existing = trackedOrders[key]
        // Preserve the older placedAtEpochMs when a second concurrent SELL is listed for the same item
        // so claiming the older offer can never fabricate a fake instant-fill duration.
        val effectivePlacedAt = if (existing != null && side.equals("SELL", ignoreCase = true)) {
            minOf(existing.placedAtEpochMs, nowMs)
        } else {
            nowMs
        }
        trackedOrders[key] = TrackedOrder(
            key = key,
            side = side.uppercase(Locale.ROOT),
            itemName = itemName.trim(),
            expectedPrice = expectedPrice,
            quantity = quantity,
            placedAtEpochMs = effectivePlacedAt,
            recordedVolumeCoins = if (recordedVolumeCoins.isFinite() && recordedVolumeCoins > 0.0) recordedVolumeCoins else 0.0,
            recordedVolumeUtcDate = recordedVolumeUtcDate,
            lastPlacedAtEpochMs = nowMs,
        )
        missingObservations.remove(key)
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
    fun pruneMissingOrders(
        liveKeys: Set<String>,
        nowMs: Long = clockMs(),
        graceMs: Long = DEFAULT_GHOST_PRUNE_GRACE_MS,
        confirmWindowMs: Long = DEFAULT_GHOST_PRUNE_CONFIRM_MS,
        containerId: Int = -1,
        skipKeys: Set<String> = emptySet(),
    ): Int {
        val safeGrace = graceMs.coerceAtLeast(0L)
        val safeConfirm = confirmWindowMs.coerceAtLeast(0L)
        for (liveKey in liveKeys) {
            missingObservations.remove(liveKey)
        }
        for (skipKey in skipKeys) {
            missingObservations.remove(skipKey)
        }
        val iter = trackedOrders.entries.iterator()
        var removed = 0
        while (iter.hasNext()) {
            val (key, record) = iter.next()
            if (key !in liveKeys && key !in skipKeys && nowMs - record.lastPlacedAtEpochMs >= safeGrace) {
                val prev = missingObservations[key]
                if (prev == null || nowMs - prev.firstMissingMs > GHOST_PRUNE_STALE_MARKER_MS) {
                    missingObservations[key] = MissingObservation(nowMs, containerId)
                } else {
                    val reopenedDifferentContainer = containerId >= 0 &&
                        prev.firstContainerId >= 0 &&
                        containerId != prev.firstContainerId
                    if (reopenedDifferentContainer || nowMs - prev.firstMissingMs >= safeConfirm) {
                        iter.remove()
                        missingObservations.remove(key)
                        removed++
                    }
                }
            }
        }
        missingObservations.keys.retainAll(trackedOrders.keys)
        return removed
    }

    @Synchronized
    fun recordOrderClaimed(
        side: String,
        itemName: String,
        claimedQuantity: Int,
        nowMs: Long = clockMs(),
    ) {
        if (claimedQuantity <= 0) return
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (slug.isNotEmpty() && side.equals("BUY", ignoreCase = true)) {
            itemStats[slug]?.consecutiveZeroFillBuyOutbids = 0
        }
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
        consecutiveOutbidRelists.remove(key)
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (slug.isEmpty()) return
        val stats = itemStats.getOrPut(slug) { SessionItemStats(displayName = itemName.trim()) }
        if (stats.displayName.isBlank() && itemName.isNotBlank()) stats.displayName = itemName.trim()
        resetExpiredStats(stats, nowMs)
        if (side.equals("BUY", ignoreCase = true)) {
            stats.consecutiveZeroFillBuyOutbids = 0
        } else if (side.equals("SELL", ignoreCase = true)) {
            stats.lowFillSellOutbids = 0
        }
        stats.quarantineStrikes = 0
        if (tracked != null) {
            val fillMs = (nowMs - tracked.placedAtEpochMs).coerceAtLeast(0L)
            stats.fillCount++
            stats.totalFillMs += fillMs
            sessionTotalFills++
            sessionTotalFillMs += fillMs
            if (side.equals("BUY", ignoreCase = true)) {
                stats.buyFillCount++
                stats.totalBuyFillMs += fillMs
            } else if (side.equals("SELL", ignoreCase = true)) {
                stats.sellFillCount++
                stats.totalSellFillMs += fillMs
                if (fillMs <= FAST_SELL_THRESHOLD_MS) {
                    stats.lastFastSellFillAtMs = nowMs
                }
            }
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
        filledQuantity: Int = 0,
        orderedQuantity: Int = 0,
        outbidMovePercent: Double? = null,
        orderAgeMs: Long? = null,
    ): String? {
        val key = keyFor(side, itemName)
        val priorTracked = trackedOrders.remove(key)
        val effectiveAgeMs = orderAgeMs ?: priorTracked?.let { (nowMs - it.placedAtEpochMs).coerceAtLeast(0L) }
        val baseSuppress = cancelSuppressSec.coerceAtLeast(0L)
        suppressedUntilMs[key] = nowMs + baseSuppress * 1_000L
        val slug = GuiBazaarMarketSource.normalizeItemId(itemName)
        var quarantineReason: String? = null
        if (slug.isNotEmpty() && decision != null) {
            val stats = itemStats.getOrPut(slug) { SessionItemStats(displayName = itemName.trim()) }
            if (stats.displayName.isBlank() && itemName.isNotBlank()) stats.displayName = itemName.trim()
            resetExpiredStats(stats, nowMs)
            when (decision) {
                CancelDecision.OUTBID -> {
                    stats.outbidCancelCount++
                    sessionTotalOutbidCancels++
                    val prevRelist = consecutiveOutbidRelists[key]
                    val nextRelistCount = if (prevRelist != null && nowMs - prevRelist.second < SESSION_FEEDBACK_DECAY_MS) {
                        prevRelist.first + 1
                    } else {
                        1
                    }
                    consecutiveOutbidRelists[key] = nextRelistCount to nowMs

                    val isBuy = side.equals("BUY", ignoreCase = true)
                    val wasAlreadyQuarantined = stats.quarantinedUntilMs > nowMs
                    if (isBuy && orderedQuantity > 0 && filledQuantity <= 0) {
                        // Minor fast BUY undercuts (e.g. 0.2-0.4 coins within <3m) are normal Bazaar competition
                        // and must NOT count as quarantine strikes unless the order rested >=3m or moved >=0.5%.
                        val minorFastUndercut = effectiveAgeMs != null &&
                            effectiveAgeMs < MIN_BUY_STRIKE_AGE_MS &&
                            outbidMovePercent != null &&
                            outbidMovePercent.isFinite() &&
                            outbidMovePercent < MIN_BUY_STRIKE_MOVE_PCT
                        if (!minorFastUndercut) {
                            stats.consecutiveZeroFillBuyOutbids++
                        }
                        if (stats.consecutiveZeroFillBuyOutbids >= ZERO_FILL_BUY_QUARANTINE_STRIKES) {
                            val buyKey = keyFor("BUY", itemName)
                            if (!wasAlreadyQuarantined) {
                                stats.quarantineStrikes++
                                stats.quarantinedAtMs = nowMs
                            }
                            val durationMult = (1L shl (stats.quarantineStrikes - 1).coerceIn(0, 2))
                                .coerceAtMost(MAX_ESCALATED_QUARANTINE_MULTIPLIER)
                            val quarantineSec = SLOT_HOG_QUARANTINE_SEC * durationMult
                            val untilMs = nowMs + quarantineSec * 1_000L
                            entrySuppressedUntilMs[buyKey] = maxOf(entrySuppressedUntilMs[buyKey] ?: 0L, untilMs)
                            stats.quarantinedUntilMs = maxOf(stats.quarantinedUntilMs, untilMs)
                            stats.quarantineReason = "${stats.consecutiveZeroFillBuyOutbids} zero-fill BUY outbids"
                            if (!wasAlreadyQuarantined) {
                                quarantineReason = "Quarantined $itemName for ${quarantineSec / 60}m (${stats.quarantineReason})"
                            }
                        }
                    } else if (!isBuy) {
                        val denom = orderedQuantity.coerceAtLeast(0)
                        val lowFill = denom > 0 && (filledQuantity.toDouble() / denom.toDouble()) < 0.25
                        if (lowFill) {
                            stats.lowFillSellOutbids++
                            if (stats.lowFillSellOutbids >= 3) {
                                val buyKey = keyFor("BUY", itemName)
                                if (!wasAlreadyQuarantined) {
                                    stats.quarantineStrikes++
                                    stats.quarantinedAtMs = nowMs
                                }
                                val durationMult = (1L shl (stats.quarantineStrikes - 1).coerceIn(0, 2))
                                    .coerceAtMost(MAX_ESCALATED_QUARANTINE_MULTIPLIER)
                                val quarantineSec = SLOT_HOG_QUARANTINE_SEC * durationMult
                                val untilMs = nowMs + quarantineSec * 1_000L
                                entrySuppressedUntilMs[buyKey] = maxOf(entrySuppressedUntilMs[buyKey] ?: 0L, untilMs)
                                stats.quarantinedUntilMs = maxOf(stats.quarantinedUntilMs, untilMs)
                                stats.quarantineReason = "${stats.lowFillSellOutbids} low-fill SELL outbids"
                                if (!wasAlreadyQuarantined) {
                                    quarantineReason = "Quarantined $itemName for ${quarantineSec / 60}m (${stats.lowFillSellOutbids} SELL outbids with <25% filled)"
                                }
                            }
                        } else if (filledQuantity > 0) {
                            stats.lowFillSellOutbids = 0
                        }
                    }
                }
                CancelDecision.STALE -> {
                    stats.staleCancelCount++
                    sessionTotalStaleCancels++
                }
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
        return quarantineReason
    }

    private fun resetExpiredStats(stats: SessionItemStats, nowMs: Long) {
        val expiredQuarantineEnd = if (stats.quarantinedUntilMs > 0L && nowMs >= stats.quarantinedUntilMs) {
            val end = stats.quarantinedUntilMs
            stats.quarantinedUntilMs = 0L
            stats.quarantineReason = ""
            stats.consecutiveZeroFillBuyOutbids = 0
            stats.lowFillSellOutbids = 0
            end
        } else {
            0L
        }
        val cleanReferenceMs = maxOf(stats.lastOutcomeAtMs, expiredQuarantineEnd)
        if (stats.quarantineStrikes > 0 && cleanReferenceMs > 0L && nowMs - cleanReferenceMs >= SESSION_FEEDBACK_DECAY_MS * 2L) {
            stats.quarantineStrikes = 0
        }
        if (stats.lastOutcomeAtMs > 0L && nowMs - stats.lastOutcomeAtMs >= SESSION_FEEDBACK_DECAY_MS) {
            stats.fillCount = 0
            stats.totalFillMs = 0L
            stats.buyFillCount = 0
            stats.totalBuyFillMs = 0L
            stats.sellFillCount = 0
            stats.totalSellFillMs = 0L
            stats.lastFastSellFillAtMs = 0L
            stats.outbidCancelCount = 0
            stats.staleCancelCount = 0
            stats.consecutiveZeroFillBuyOutbids = 0
            stats.lowFillSellOutbids = 0
            if (stats.quarantinedUntilMs <= nowMs) {
                stats.quarantinedUntilMs = 0L
            }
        }
    }

    fun sessionItemStats(itemName: String): SessionItemStats? =
        itemStats[GuiBazaarMarketSource.normalizeItemId(itemName)]

    @Synchronized
    fun activeQuarantinedItems(nowMs: Long = clockMs()): List<QuarantinedItemInfo> {
        if (itemStats.isEmpty()) return emptyList()
        val out = ArrayList<QuarantinedItemInfo>()
        for ((slug, stats) in itemStats) {
            if (stats.quarantinedUntilMs > nowMs) {
                val remSec = ((stats.quarantinedUntilMs - nowMs) + 999L) / 1_000L
                out.add(
                    QuarantinedItemInfo(
                        itemId = slug,
                        displayName = stats.displayName.ifBlank { slug },
                        remainingSeconds = remSec,
                        reason = stats.quarantineReason.ifBlank { "Slot-hog / churn quarantine" },
                    ),
                )
            } else if (stats.quarantinedUntilMs > 0L) {
                stats.quarantinedUntilMs = 0L
                stats.quarantineReason = ""
                stats.consecutiveZeroFillBuyOutbids = 0
                stats.lowFillSellOutbids = 0
            }
        }
        return out.sortedByDescending { it.remainingSeconds }
    }

    @Synchronized
    fun activeQuarantinedCount(nowMs: Long = clockMs()): Int =
        itemStats.values.count { it.quarantinedUntilMs > nowMs }

    @Synchronized
    fun unquarantineItem(itemNameOrSlug: String, nowMs: Long = clockMs()): Boolean {
        val slug = GuiBazaarMarketSource.normalizeItemId(itemNameOrSlug)
        if (slug.isEmpty()) return false
        val stats = itemStats[slug] ?: return false
        if (stats.quarantinedUntilMs <= nowMs) {
            if (stats.quarantinedUntilMs > 0L) {
                stats.quarantinedUntilMs = 0L
                stats.quarantineReason = ""
            }
            return false
        }
        stats.quarantinedUntilMs = 0L
        stats.quarantinedAtMs = 0L
        stats.quarantineReason = ""
        stats.quarantineStrikes = 0
        stats.consecutiveZeroFillBuyOutbids = 0
        stats.lowFillSellOutbids = 0
        stats.outbidCancelCount = 0
        stats.staleCancelCount = 0
        val buyKey = "BUY:$slug"
        val sellKey = "SELL:$slug"
        entrySuppressedUntilMs.remove(buyKey)
        entrySuppressedUntilMs.remove(sellKey)
        suppressedUntilMs.remove(buyKey)
        suppressedUntilMs.remove(sellKey)
        return true
    }

    @Synchronized
    fun isQuarantined(itemNameOrSlug: String, nowMs: Long = clockMs()): Boolean {
        val slug = GuiBazaarMarketSource.normalizeItemId(itemNameOrSlug)
        if (slug.isEmpty()) return false
        val stats = itemStats[slug] ?: return false
        return stats.quarantinedUntilMs > nowMs
    }

    /**
     * Clears all active quarantines and entry suppressions on a fresh user-initiated flipping start
     * so restarting automation (`G` / `/bzflip auto start`) never inherits stale 20–40m lockouts.
     */
    @Synchronized
    fun clearAllQuarantines(nowMs: Long = clockMs()): Int {
        var cleared = 0
        for ((slug, stats) in itemStats) {
            val wasActive = stats.quarantinedUntilMs > nowMs
            if (wasActive || stats.quarantinedUntilMs > 0L || stats.quarantineStrikes > 0 ||
                stats.consecutiveZeroFillBuyOutbids > 0 || stats.lowFillSellOutbids > 0
            ) {
                if (wasActive) cleared++
                stats.quarantinedUntilMs = 0L
                stats.quarantinedAtMs = 0L
                stats.quarantineReason = ""
                stats.quarantineStrikes = 0
                stats.consecutiveZeroFillBuyOutbids = 0
                stats.lowFillSellOutbids = 0
                entrySuppressedUntilMs.remove("BUY:$slug")
                entrySuppressedUntilMs.remove("SELL:$slug")
                suppressedUntilMs.remove("BUY:$slug")
                suppressedUntilMs.remove("SELL:$slug")
            }
        }
        return cleared
    }

    /**
     * Starvation relief valve: when active slots sit idle because all remaining passing candidates are
     * quarantined, releases the earliest-expiring quarantined item in [candidateSlugs] once it has
     * served at least [minElapsedSec] seconds in quarantine.
     */
    @Synchronized
    fun releaseEarliestQuarantineForStarvation(
        candidateSlugs: Set<String>,
        nowMs: Long = clockMs(),
        minElapsedSec: Long = MIN_STARVATION_RELEASE_AGE_SEC,
    ): String? {
        if (candidateSlugs.isEmpty() || itemStats.isEmpty()) return null
        val minElapsedMs = minElapsedSec.coerceAtLeast(0L) * 1_000L
        var bestSlug: String? = null
        var bestUntilMs = Long.MAX_VALUE
        for (rawSlug in candidateSlugs) {
            val slug = GuiBazaarMarketSource.normalizeItemId(rawSlug)
            val stats = itemStats[slug] ?: continue
            if (stats.quarantinedUntilMs <= nowMs) continue
            val elapsedMs = if (stats.quarantinedAtMs > 0L) (nowMs - stats.quarantinedAtMs).coerceAtLeast(0L) else minElapsedMs
            if (elapsedMs < minElapsedMs) continue
            if (stats.quarantinedUntilMs < bestUntilMs) {
                bestUntilMs = stats.quarantinedUntilMs
                bestSlug = slug
            }
        }
        val chosen = bestSlug ?: return null
        val stats = itemStats[chosen] ?: return null
        val displayName = stats.displayName.ifBlank { chosen }
        // Release the active quarantine lockout while preserving `quarantineStrikes` so a repeat
        // slot-hog still escalates (10m -> 20m -> 40m) if it immediately fails again.
        stats.quarantinedUntilMs = 0L
        stats.quarantinedAtMs = 0L
        stats.quarantineReason = ""
        stats.consecutiveZeroFillBuyOutbids = 0
        stats.lowFillSellOutbids = 0
        val buyKey = "BUY:$chosen"
        entrySuppressedUntilMs.remove(buyKey)
        suppressedUntilMs.remove(buyKey)
        return displayName
    }

    @Synchronized
    fun resetSessionSummary() {
        sessionTotalFills = 0
        sessionTotalFillMs = 0L
        sessionTotalOutbidCancels = 0
        sessionTotalStaleCancels = 0
    }

    @Synchronized
    fun sessionSummary(): SessionSummaryStats {
        val avgSec = if (sessionTotalFills > 0) (sessionTotalFillMs.toDouble() / sessionTotalFills.toDouble()) / 1_000.0 else null
        return SessionSummaryStats(
            totalFills = sessionTotalFills,
            totalOutbidCancels = sessionTotalOutbidCancels,
            totalStaleCancels = sessionTotalStaleCancels,
            avgFillSeconds = avgSec,
        )
    }

    @Synchronized
    fun observedFillMinutesByItem(nowMs: Long = clockMs()): Map<String, ObservedFillTiming> {
        if (itemStats.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, ObservedFillTiming>()
        for ((slug, stats) in itemStats) {
            if (stats.lastOutcomeAtMs <= 0L || nowMs - stats.lastOutcomeAtMs >= SESSION_FEEDBACK_DECAY_MS) continue
            val buyMin = stats.averageBuyFillMinutes
            val sellMin = stats.averageSellFillMinutes
            if (buyMin != null || sellMin != null) {
                val timing = ObservedFillTiming(
                    buyAvgMinutes = buyMin,
                    buySampleCount = stats.buyFillCount,
                    sellAvgMinutes = sellMin,
                    sellSampleCount = stats.sellFillCount,
                )
                out[slug] = timing
                out[slug.lowercase(Locale.ROOT)] = timing
            }
        }
        return out
    }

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
            var multiplier = 1.0 + (raw - 1.0) * decay
            // Quick-Rebuy momentum boost: when a SELL filled quickly with zero recent cancels,
            // temporarily boost re-entry priority over the next 5 minutes.
            if (stats.outbidCancelCount == 0 && stats.staleCancelCount == 0 && stats.lastFastSellFillAtMs > 0L) {
                val rebuyAgeMs = (nowMs - stats.lastFastSellFillAtMs).coerceAtLeast(0L)
                if (rebuyAgeMs < FAST_SELL_REBUY_WINDOW_MS) {
                    val rebuyDecay = 1.0 - (rebuyAgeMs.toDouble() / FAST_SELL_REBUY_WINDOW_MS.toDouble())
                    multiplier = (multiplier * (1.0 + 0.20 * rebuyDecay)).coerceAtMost(1.50)
                }
            }
            if (stats.quarantinedUntilMs > nowMs) {
                multiplier = minOf(multiplier, 0.15)
            }
            if (multiplier != 1.0) {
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
        secondBuyOrderPrice: Double? = null,
        staleCancelMinutes: Double? = null,
        hasFreshQuote: Boolean = false,
        quoteTimestampMs: Long = 0L,
        hasTiedSellWall: Boolean = false,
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
        val relistEntry = consecutiveOutbidRelists[key]
        val priorRelists = if (relistEntry != null && nowMs - relistEntry.second < SESSION_FEEDBACK_DECAY_MS) {
            relistEntry.first
        } else {
            0
        }
        val baseCooldownSec = outbidRelistCooldownSec.coerceAtLeast(0L)
        val isBuy = entry.side.equals("BUY", ignoreCase = true)
        val orderPrice = entry.pricePerUnit ?: record.expectedPrice.takeIf { it > 0.0 }
        val isPennyWarSell = !isBuy &&
            priorRelists >= 4 &&
            orderPrice != null &&
            orderPrice > 0.0 &&
            outbidStatus != null &&
            ((outbidStatus.outbidByCoins / orderPrice) * 100.0) < 0.1
        val escalatedCooldownSec = if (priorRelists > 0 && baseCooldownSec > 0L) {
            val shift = if (isPennyWarSell) priorRelists.coerceAtMost(4) else priorRelists.coerceAtMost(3)
            val factor = 1L shl shift
            val maxCap = if (isPennyWarSell) MAX_PENNY_WAR_SELL_COOLDOWN_SEC else MAX_ESCALATED_RELIST_COOLDOWN_SEC
            val capSec = maxOf(baseCooldownSec, maxCap)
            (baseCooldownSec * factor).coerceAtMost(capSec)
        } else {
            baseCooldownSec
        }
        val outbidCooldownMs = escalatedCooldownSec * 1_000L

        // Quote-age guard: never outbid-cancel an order using a market snapshot older than its placement!
        val quotePostdatesOrder = quoteTimestampMs <= 0L || quoteTimestampMs > record.lastPlacedAtEpochMs
        if (quotePostdatesOrder && ageMs >= outbidCooldownMs && orderPrice != null && orderPrice > 0.0) {
            if (outbidStatus != null) {
                val relMovePct = (outbidStatus.outbidByCoins / orderPrice) * 100.0
                val queueWaitMinutes = sideHourlyVolume
                    ?.takeIf { it.isFinite() && it > 0.0 }
                    ?.let { (outbidStatus.itemsAhead.toDouble() / it) * 60.0 }

                // Shared thin level-1 bait guards (SELL & BUY): ignore tiny 1-2 unit fake top-of-book
                // orders so neither BUY nor SELL offers are needlessly cancelled and chased into bait.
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
                val isThinBuyBait = isBuy &&
                    secondBuyOrderPrice != null &&
                    secondBuyOrderPrice.isFinite() &&
                    secondBuyOrderPrice <= orderPrice + OUTBID_THRESHOLD &&
                    isThinBuyBait(
                        topBuyPrice = outbidStatus.bestCompetitorPrice,
                        secondBuyPrice = secondBuyOrderPrice,
                        unitsAhead = outbidStatus.itemsAhead,
                        buyVolumePerHour = sideHourlyVolume,
                    )

                if (!isThinSellBait && !isThinBuyBait) {
                    // Slow-selling SELL anti-churn guard: on low-volume items (<60/h), a tiny <0.25% undercut
                    // with 1-2 items ahead produces huge queueWaitMinutes and causes constant 45s cancel/relist churn.
                    // Require a scaled rest period (2-6m) and deeper queue before cancelling tiny undercuts on slow SELLs.
                    val isSlowSellTinyUndercut = !isBuy &&
                        relMovePct < 0.25 &&
                        sideHourlyVolume != null &&
                        sideHourlyVolume.isFinite() &&
                        sideHourlyVolume > 0.0 &&
                        sideHourlyVolume < 60.0
                    val slowSellMinRestMs = if (isSlowSellTinyUndercut) {
                        val expectedRestMin = (120.0 / sideHourlyVolume).coerceIn(2.0, 6.0)
                        maxOf(outbidCooldownMs, (expectedRestMin * 60_000.0).toLong())
                    } else {
                        outbidCooldownMs
                    }
                    val materialOutbid = when {
                        relMovePct >= 0.5 && outbidStatus.outbidByCoins >= 0.25 -> true
                        isSlowSellTinyUndercut ->
                            ageMs >= slowSellMinRestMs && queueWaitMinutes != null &&
                                ((queueWaitMinutes >= 10.0 && outbidStatus.ordersAhead >= 2) || queueWaitMinutes >= 25.0)
                        queueWaitMinutes != null ->
                            (queueWaitMinutes >= 5.0 && outbidStatus.ordersAhead >= 2) || queueWaitMinutes >= 15.0
                        else -> outbidStatus.ordersAhead >= 2 && outbidStatus.itemsAhead >= 10L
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
        val maxStaleMin = staleCancelMinutes?.takeIf { it.isFinite() && it > 0.0 }?.let { it * 4.0 }
        val staleMs = staleTimeoutMs(totalVal, minOrderAgeBeforeCancelSec, orderCancelMinutesPerMillion, maxStaleMin)

        // Never stale-cancel a resting SELL offer when a fresh quote with a valid sell price confirms
        // nobody is ahead of (or tied in a wall with) our price, up to a hard maximum age (3x staleMs).
        val sellHasNoCompetitorAhead = !isBuy &&
            hasFreshQuote &&
            !hasTiedSellWall &&
            outbidStatus == null &&
            orderPrice != null &&
            orderPrice > 0.0 &&
            marketTopPrice != null &&
            marketTopPrice.isFinite() &&
            marketTopPrice > 0.0 &&
            marketTopPrice > orderPrice - OUTBID_THRESHOLD &&
            ageMs < staleMs * 3L
        if (sellHasNoCompetitorAhead) {
            return null
        }

        if (ageMs >= staleMs) {
            return CancelDecision.STALE
        }
        return null
    }
}
