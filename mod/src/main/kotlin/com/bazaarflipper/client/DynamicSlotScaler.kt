package com.bazaarflipper.client

import com.bazaarflipper.config.BazaarTaxTier
import kotlin.math.floor

/**
 * Computes effective Bazaar order slot limits for placing new BUY orders while preserving
 * dedicated headroom for incoming SELL offers, partial-fill harvests, and claims.
 */
object DynamicSlotScaler {

    fun reservedSellHeadroom(taxTier: BazaarTaxTier): Int = when (taxTier) {
        BazaarTaxTier.NONE -> 3
        BazaarTaxTier.TIER_1 -> 4
        BazaarTaxTier.TIER_2 -> 4
    }

    fun reservedSellHeadroomForLimit(serverLimit: Int): Int = when {
        serverLimit <= 1 -> 0
        serverLimit <= 4 -> 1
        serverLimit <= 14 -> 3
        else -> 4
    }

    /**
     * Returns the effective total active-order ceiling allowed before placing a new BUY order.
     * - When `dynamicEnabled == false`: preserves the user's explicit `configuredMaxOrders` cap
     *   (bounded by the Bazaar Tax Tier total slot limit).
     * - When `dynamicEnabled == true`: scales up to `tierMax - reservedSellHeadroom` (11 / 17 / 24)
     *   so Tier I / Tier II players automatically utilize their extra slots while keeping 3–4 slots
     *   strictly free for SELL offers and claims. Scaling past `configuredMaxOrders` requires enough
     *   spendable purse for at least one full target-sized order (`floor(spendablePurse / targetOrderBudgetCoins)`).
     */
    fun effectiveMaxTotalOrdersForNewBuy(
        taxTier: BazaarTaxTier,
        configuredMaxOrders: Int,
        dynamicEnabled: Boolean,
        activeBuyCount: Int = 0,
        activeSellCount: Int = 0,
        spendablePurse: Double? = null,
        targetOrderBudgetCoins: Double = 0.0,
    ): Int {
        val tierMax = taxTier.maxBazaarOrderSlots
        val manualCap = configuredMaxOrders.coerceIn(1, tierMax)
        if (!dynamicEnabled) return manualCap

        val safeCeiling = (tierMax - reservedSellHeadroom(taxTier)).coerceAtLeast(1)
        val activeTotal = (activeBuyCount + activeSellCount).coerceAtLeast(0)
        // Only scale past manualCap when spendable purse can fund full target-sized orders;
        // prevents tiny leftover cash (e.g. 1M on a 50M budget) from filling slots with dust orders.
        val purseDrivenCap = if (
            spendablePurse != null &&
            spendablePurse.isFinite() &&
            spendablePurse >= 0.0 &&
            targetOrderBudgetCoins.isFinite() &&
            targetOrderBudgetCoins > 0.0
        ) {
            val additionalFundable = floor(spendablePurse / targetOrderBudgetCoins).toInt().coerceAtLeast(0)
            (activeTotal + additionalFundable).coerceIn(minOf(manualCap, safeCeiling), safeCeiling)
        } else {
            safeCeiling
        }
        return purseDrivenCap.coerceIn(1, safeCeiling)
    }
}
