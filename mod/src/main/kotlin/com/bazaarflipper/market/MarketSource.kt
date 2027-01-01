package com.bazaarflipper.market

data class OrderBookLevel(
    val pricePerUnit: Double,
    val amount: Long,
    val orders: Int,
)

data class BazaarQuote(
    val itemId: String,
    val displayName: String,
    val buyOrderPrice: Double,
    val sellOfferPrice: Double,
    val buyVolumePerHour: Double?,
    val sellVolumePerHour: Double?,
    val buyOrderCount: Int,
    val sellOrderCount: Int,
    val buyOrderQueueUnits: Long? = null,
    val sellOfferQueueUnits: Long? = null,
    val capturedAtEpochMs: Long = 0L,
    val secondBuyOrderPrice: Double? = null,
    val secondSellOfferPrice: Double? = null,
    val topBuyLevelUnits: Long? = null,
    val topSellLevelUnits: Long? = null,
    val topBuyLevelOrders: Int? = null,
    val topSellLevelOrders: Int? = null,
    val nearTopBuyOrders: Int? = null,
    val nearTopSellOrders: Int? = null,
    val nearTopBuyUnits: Long? = null,
    val nearTopSellUnits: Long? = null,
    val buyOrderLevels: List<OrderBookLevel> = emptyList(),
    val sellOfferLevels: List<OrderBookLevel> = emptyList(),
    val buyMovingWeek: Double? = null,
    val sellMovingWeek: Double? = null,
    val rawProductId: String? = null,
    val buyDepthInvalidatedByGui: Boolean = false,
    val sellDepthInvalidatedByGui: Boolean = false,
) {
    /** Lowest active Sell Offer price (what a player pays when instant-buying). */
    val instantBuyPrice: Double
        get() = sellOfferPrice

    /** Highest active Buy Order price (what a player receives when instant-selling). */
    val instantSellPrice: Double
        get() = buyOrderPrice

    fun isStale(
        nowMillis: Long = System.currentTimeMillis(),
        staleThresholdSec: Int = MarketSnapshot.DEFAULT_STALE_THRESHOLD_SEC,
    ): Boolean = capturedAtEpochMs > 0L &&
        (nowMillis - capturedAtEpochMs).coerceAtLeast(0L) >= staleThresholdSec.coerceAtLeast(0).toLong() * 1_000L
}

data class MarketSnapshot(
    val sourceId: String,
    val capturedAtEpochMs: Long,
    val quotes: Map<String, BazaarQuote>,
    val apiLastUpdatedEpochMs: Long = 0L,
    val nextRecommendedPollEpochMs: Long = 0L,
) {
    fun freshnessEpochMs(): Long =
        if (apiLastUpdatedEpochMs > 0L) apiLastUpdatedEpochMs else capturedAtEpochMs

    fun ageMillis(nowMillis: Long = System.currentTimeMillis()): Long =
        (nowMillis - freshnessEpochMs()).coerceAtLeast(0L)

    fun isStale(
        nowMillis: Long = System.currentTimeMillis(),
        staleThresholdSec: Int = DEFAULT_STALE_THRESHOLD_SEC,
    ): Boolean = ageMillis(nowMillis) >= staleThresholdSec.coerceAtLeast(0).toLong() * 1_000L

    companion object {
        const val DEFAULT_STALE_THRESHOLD_SEC = 120
    }
}

interface MarketSource {
    val sourceId: String
    fun latestSnapshot(): MarketSnapshot?
    fun requestRefresh()
}
