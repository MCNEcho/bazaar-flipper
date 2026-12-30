package com.bazaarflipper.market

import com.bazaarflipper.config.MarketSourceMode
import kotlin.math.max

class HybridMarketSource(
    private val apiSource: MarketSource,
    private val guiSource: MarketSource,
    private val modeProvider: () -> MarketSourceMode,
    private val coflnetSource: MarketSource? = null,
) : MarketSource {
    companion object {
        const val SOURCE_ID = "hybrid"
        const val MAX_GUI_OVERLAY_LEAD_MS = 90_000L
    }

    override val sourceId: String = SOURCE_ID

    override fun latestSnapshot(): MarketSnapshot? {
        return when (modeProvider()) {
            MarketSourceMode.COFLNET -> {
                val base = mergeSnapshots(apiSource.latestSnapshot(), coflnetSource?.latestSnapshot(), isGuiOverlay = false)
                mergeSnapshots(base, guiSource.latestSnapshot(), isGuiOverlay = true)
            }
            MarketSourceMode.API -> apiSource.latestSnapshot()
            MarketSourceMode.GUI -> guiSource.latestSnapshot()
            MarketSourceMode.HYBRID -> mergeSnapshots(apiSource.latestSnapshot(), guiSource.latestSnapshot(), isGuiOverlay = true)
        }
    }

    override fun requestRefresh() {
        when (modeProvider()) {
            MarketSourceMode.COFLNET -> {
                coflnetSource?.requestRefresh()
                apiSource.requestRefresh()
            }
            MarketSourceMode.API, MarketSourceMode.HYBRID -> apiSource.requestRefresh()
            MarketSourceMode.GUI -> guiSource.requestRefresh()
        }
    }

    fun isMarketDataStale(
        nowMillis: Long = System.currentTimeMillis(),
        staleThresholdSec: Int = MarketSnapshot.DEFAULT_STALE_THRESHOLD_SEC,
    ): Boolean {
        return when (modeProvider()) {
            MarketSourceMode.API, MarketSourceMode.HYBRID -> {
                val apiSnap = apiSource.latestSnapshot()
                apiSnap == null || apiSnap.isStale(nowMillis, staleThresholdSec)
            }
            MarketSourceMode.COFLNET -> {
                val apiSnap = apiSource.latestSnapshot()
                val coflSnap = coflnetSource?.latestSnapshot()
                val apiFresh = apiSnap != null && !apiSnap.isStale(nowMillis, staleThresholdSec)
                val coflFresh = coflSnap != null && !coflSnap.isStale(nowMillis, staleThresholdSec)
                !apiFresh && !coflFresh
            }
            MarketSourceMode.GUI -> {
                val guiSnap = guiSource.latestSnapshot()
                guiSnap == null || guiSnap.isStale(nowMillis, staleThresholdSec)
            }
        }
    }

    fun latestFreshQuote(
        itemName: String,
        nowMillis: Long = System.currentTimeMillis(),
        staleThresholdSec: Int = MarketSnapshot.DEFAULT_STALE_THRESHOLD_SEC,
    ): BazaarQuote? {
        val snap = latestSnapshot() ?: return null
        val normId = GuiBazaarMarketSource.normalizeItemId(itemName)
        val q = snap.quotes[normId] ?: snap.quotes.values.firstOrNull {
            it.displayName.equals(itemName, ignoreCase = true)
        } ?: return null
        val quoteTs = q.capturedAtEpochMs.takeIf { it > 0L } ?: snap.freshnessEpochMs()
        val stale = (nowMillis - quoteTs).coerceAtLeast(0L) >= staleThresholdSec.coerceAtLeast(0).toLong() * 1_000L
        return if (stale) null else q
    }

    private fun mergeSnapshots(
        baseSnap: MarketSnapshot?,
        overlaySnap: MarketSnapshot?,
        isGuiOverlay: Boolean,
    ): MarketSnapshot? {
        if (baseSnap == null) return overlaySnap
        if (overlaySnap == null) return baseSnap

        val merged = LinkedHashMap<String, BazaarQuote>(baseSnap.quotes)

        for ((id, rawOverlay) in overlaySnap.quotes) {
            val overlayTs = rawOverlay.capturedAtEpochMs.takeIf { it > 0L } ?: overlaySnap.capturedAtEpochMs
            val overlayQuote = if (rawOverlay.capturedAtEpochMs > 0L) rawOverlay else rawOverlay.copy(capturedAtEpochMs = overlayTs)
            val rawExisting = merged[id]
            if (rawExisting == null) {
                merged[id] = overlayQuote
                continue
            }
            val primaryTs = rawExisting.capturedAtEpochMs.takeIf { it > 0L } ?: baseSnap.capturedAtEpochMs
            val existing = if (rawExisting.capturedAtEpochMs > 0L) rawExisting else rawExisting.copy(capturedAtEpochMs = primaryTs)

            // Per-quote freshness: stale GUI/Coflnet caches NEVER overwrite fresher Hypixel API quotes!
            val overlayWins = if (isGuiOverlay) {
                overlayTs > primaryTs && (overlayTs - primaryTs) <= MAX_GUI_OVERLAY_LEAD_MS
            } else {
                overlayTs > primaryTs
            }

            merged[id] = if (overlayWins) {
                coalesceDepthAndVolume(winner = overlayQuote, fallback = existing)
            } else {
                coalesceDepthAndVolume(winner = existing, fallback = overlayQuote)
            }
        }

        val effectiveApiTs = if (isGuiOverlay) {
            baseSnap.apiLastUpdatedEpochMs.takeIf { it > 0L } ?: baseSnap.capturedAtEpochMs
        } else {
            max(
                baseSnap.apiLastUpdatedEpochMs.takeIf { it > 0L } ?: baseSnap.capturedAtEpochMs,
                overlaySnap.apiLastUpdatedEpochMs.takeIf { it > 0L } ?: overlaySnap.capturedAtEpochMs,
            )
        }
        return MarketSnapshot(
            sourceId = SOURCE_ID,
            capturedAtEpochMs = max(baseSnap.capturedAtEpochMs, overlaySnap.capturedAtEpochMs),
            quotes = merged,
            apiLastUpdatedEpochMs = effectiveApiTs,
            nextRecommendedPollEpochMs = baseSnap.nextRecommendedPollEpochMs.takeIf { it > 0L } ?: overlaySnap.nextRecommendedPollEpochMs,
        )
    }

    private fun coalesceDepthAndVolume(winner: BazaarQuote, fallback: BazaarQuote): BazaarQuote =
        winner.copy(
            displayName = winner.displayName.ifBlank { fallback.displayName },
            buyVolumePerHour = winner.buyVolumePerHour ?: fallback.buyVolumePerHour,
            sellVolumePerHour = winner.sellVolumePerHour ?: fallback.sellVolumePerHour,
            buyOrderCount = if (winner.buyOrderCount > 0) winner.buyOrderCount else fallback.buyOrderCount,
            sellOrderCount = if (winner.sellOrderCount > 0) winner.sellOrderCount else fallback.sellOrderCount,
            buyOrderQueueUnits = winner.buyOrderQueueUnits ?: fallback.buyOrderQueueUnits,
            sellOfferQueueUnits = winner.sellOfferQueueUnits ?: fallback.sellOfferQueueUnits,
            capturedAtEpochMs = if (winner.capturedAtEpochMs > 0L) winner.capturedAtEpochMs else fallback.capturedAtEpochMs,
            secondBuyOrderPrice = winner.secondBuyOrderPrice ?: fallback.secondBuyOrderPrice,
            secondSellOfferPrice = winner.secondSellOfferPrice ?: fallback.secondSellOfferPrice,
            topBuyLevelUnits = winner.topBuyLevelUnits ?: fallback.topBuyLevelUnits,
            topSellLevelUnits = winner.topSellLevelUnits ?: fallback.topSellLevelUnits,
            topBuyLevelOrders = winner.topBuyLevelOrders ?: fallback.topBuyLevelOrders,
            topSellLevelOrders = winner.topSellLevelOrders ?: fallback.topSellLevelOrders,
            nearTopBuyOrders = winner.nearTopBuyOrders ?: fallback.nearTopBuyOrders,
            nearTopSellOrders = winner.nearTopSellOrders ?: fallback.nearTopSellOrders,
            nearTopBuyUnits = winner.nearTopBuyUnits ?: fallback.nearTopBuyUnits,
            nearTopSellUnits = winner.nearTopSellUnits ?: fallback.nearTopSellUnits,
            buyOrderLevels = winner.buyOrderLevels.ifEmpty { fallback.buyOrderLevels },
            sellOfferLevels = winner.sellOfferLevels.ifEmpty { fallback.sellOfferLevels },
            buyMovingWeek = winner.buyMovingWeek ?: fallback.buyMovingWeek,
            sellMovingWeek = winner.sellMovingWeek ?: fallback.sellMovingWeek,
            rawProductId = winner.rawProductId ?: fallback.rawProductId,
        )
}
