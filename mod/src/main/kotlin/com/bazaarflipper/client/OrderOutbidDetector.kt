package com.bazaarflipper.client

import com.bazaarflipper.market.BazaarQuote
import java.util.Locale

data class OutbidStatus(
    val side: String,
    val itemName: String,
    val quantity: Int,
    val orderPrice: Double,
    val bestCompetitorPrice: Double,
    val outbidByCoins: Double,
    val ordersAhead: Int,
    val itemsAhead: Long,
) {
    fun formatAlert(): String {
        val sideLabel = if (side.equals("BUY", ignoreCase = true)) "Buy Order" else "Sell Offer"
        return String.format(
            Locale.US,
            "%s for %,dx %s OUTDATED (%.1f) — outbid by %,.1f coins (%,d orders, %,d items ahead)",
            sideLabel,
            quantity,
            itemName,
            orderPrice,
            outbidByCoins,
            ordersAhead,
            itemsAhead,
        )
    }
}

object OrderOutbidDetector {
    private const val OUTBID_EPSILON = 0.05

    fun evaluate(order: TrackedOrder, quote: BazaarQuote): OutbidStatus? {
        val orderPrice = order.expectedPrice
        if (!orderPrice.isFinite() || orderPrice <= 0.0) return null
        val isBuy = order.side.equals("BUY", ignoreCase = true)

        val result = if (isBuy) {
            val ahead = quote.buyOrderLevels.filter { it.pricePerUnit > orderPrice + OUTBID_EPSILON }
            if (ahead.isNotEmpty()) {
                val best = ahead.maxOf { it.pricePerUnit }
                val ordersAhead = ahead.sumOf { it.orders.coerceAtLeast(0) }
                val itemsAhead = ahead.sumOf { it.amount.coerceAtLeast(0L) }
                OutbidStatus(
                    side = "BUY",
                    itemName = order.itemName,
                    quantity = order.quantity,
                    orderPrice = orderPrice,
                    bestCompetitorPrice = best,
                    outbidByCoins = best - orderPrice,
                    ordersAhead = ordersAhead,
                    itemsAhead = itemsAhead,
                )
            } else if (quote.buyOrderLevels.isEmpty() && quote.buyOrderPrice > orderPrice + OUTBID_EPSILON) {
                OutbidStatus(
                    side = "BUY",
                    itemName = order.itemName,
                    quantity = order.quantity,
                    orderPrice = orderPrice,
                    bestCompetitorPrice = quote.buyOrderPrice,
                    outbidByCoins = quote.buyOrderPrice - orderPrice,
                    ordersAhead = 1,
                    itemsAhead = quote.topBuyLevelUnits ?: 0L,
                )
            } else {
                null
            }
        } else {
            val ahead = quote.sellOfferLevels.filter { it.pricePerUnit > 0.0 && it.pricePerUnit < orderPrice - OUTBID_EPSILON }
            if (ahead.isNotEmpty()) {
                val best = ahead.minOf { it.pricePerUnit }
                val ordersAhead = ahead.sumOf { it.orders.coerceAtLeast(0) }
                val itemsAhead = ahead.sumOf { it.amount.coerceAtLeast(0L) }
                OutbidStatus(
                    side = "SELL",
                    itemName = order.itemName,
                    quantity = order.quantity,
                    orderPrice = orderPrice,
                    bestCompetitorPrice = best,
                    outbidByCoins = orderPrice - best,
                    ordersAhead = ordersAhead,
                    itemsAhead = itemsAhead,
                )
            } else if (quote.sellOfferLevels.isEmpty() && quote.sellOfferPrice > 0.0 && quote.sellOfferPrice < orderPrice - OUTBID_EPSILON) {
                OutbidStatus(
                    side = "SELL",
                    itemName = order.itemName,
                    quantity = order.quantity,
                    orderPrice = orderPrice,
                    bestCompetitorPrice = quote.sellOfferPrice,
                    outbidByCoins = orderPrice - quote.sellOfferPrice,
                    ordersAhead = 1,
                    itemsAhead = quote.topSellLevelUnits ?: 0L,
                )
            } else {
                null
            }
        } ?: return null

        return if (result.ordersAhead >= 1 && (result.itemsAhead >= 1L || result.outbidByCoins >= 0.1)) {
            result
        } else {
            null
        }
    }
}
