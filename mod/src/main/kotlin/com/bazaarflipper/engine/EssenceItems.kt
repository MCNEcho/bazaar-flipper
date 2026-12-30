package com.bazaarflipper.engine

import com.bazaarflipper.market.GuiBazaarMarketSource
import java.util.Locale

/**
 * Skyblock Essence items are stored in the player's virtual Essence pouch rather than physical
 * inventory slots, so they bypass inventory-slot stack caps and use Hypixel's 50,000 per-order cap.
 * Because they never appear in player inventory, sell offers must be opened via Bazaar search/menu.
 */
object EssenceItems {
    const val MAX_ORDER_QTY = 50_000

    fun isEssenceItem(itemName: String, itemId: String? = null): Boolean {
        val idSlug = itemId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            GuiBazaarMarketSource.normalizeItemId(it).uppercase(Locale.ROOT)
        }
        if (idSlug != null && isEssenceSlug(idSlug)) {
            return true
        }
        val nameSlug = GuiBazaarMarketSource.normalizeItemId(itemName).uppercase(Locale.ROOT)
        return isEssenceSlug(nameSlug)
    }

    private fun isEssenceSlug(slug: String): Boolean {
        if (slug.isEmpty()) return false
        return (slug.endsWith("_ESSENCE") && slug.length > "_ESSENCE".length) ||
            (slug.startsWith("ESSENCE_") && slug.length > "ESSENCE_".length)
    }
}
