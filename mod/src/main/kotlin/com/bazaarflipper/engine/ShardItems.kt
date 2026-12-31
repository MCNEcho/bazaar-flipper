package com.bazaarflipper.engine

import com.bazaarflipper.market.BazaarCatalogResolver
import com.bazaarflipper.market.GuiBazaarMarketSource
import java.util.Locale

/**
 * SkyBlock Attribute Shards (Hypixel API `SHARD_*` / Bazaar `Oddities -> Shards`) are stored in
 * the player's Hunting Box rather than regular inventory slots. This matcher identifies Attribute
 * Shards while explicitly preserving regular materials whose names also end in "Shard" (such as
 * Prismarine Shard, Glacite Shard, Meteor Shard, Spooky Shard, and Thunder Shards).
 */
object ShardItems {
    private val NON_ATTRIBUTE_SHARD_SLUGS = setOf(
        "PRISMARINE_SHARD",
        "ENCHANTED_PRISMARINE_SHARD",
        "GLACITE_SHARD",
        "METEOR_SHARD",
        "SPOOKY_SHARD",
        "THUNDER_SHARDS",
        "STARFALL_SHARD",
    )

    fun isShardItem(itemName: String, itemId: String? = null): Boolean {
        val idSlug = itemId?.trim()?.takeIf { it.isNotEmpty() }?.let {
            GuiBazaarMarketSource.normalizeItemId(it).uppercase(Locale.ROOT)
        }
        val nameSlug = GuiBazaarMarketSource.normalizeItemId(itemName).uppercase(Locale.ROOT)

        if (idSlug != null && idSlug in NON_ATTRIBUTE_SHARD_SLUGS) return false
        if (nameSlug in NON_ATTRIBUTE_SHARD_SLUGS) return false

        if (idSlug != null && idSlug.startsWith("SHARD_") && idSlug.length > "SHARD_".length) {
            return true
        }

        val resolved = BazaarCatalogResolver.resolve(itemId?.takeIf { it.isNotBlank() } ?: itemName, itemName)
        if (resolved != null) {
            return resolved.route.any { it.equals("Shards", ignoreCase = true) }
        }

        if (idSlug != null && idSlug.endsWith("_SHARD") && idSlug.length > "_SHARD".length) {
            return true
        }
        return nameSlug.endsWith("_SHARD") && nameSlug.length > "_SHARD".length
    }
}
