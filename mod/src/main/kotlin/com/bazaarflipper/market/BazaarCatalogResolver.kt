package com.bazaarflipper.market

import com.bazaarflipper.client.BazaarRouteIndex
import java.util.Locale

data class ResolvedBazaarItem(
    val itemId: String,
    val displayName: String,
    val route: List<String>,
)

class BazaarCatalogResolver(
    private val routeIndex: BazaarRouteIndex = BazaarRouteIndex.defaultInstance(),
) {
    fun resolve(productIdOrName: String, displayNameHint: String? = null): ResolvedBazaarItem? {
        val rawKey = productIdOrName.trim().uppercase(Locale.ROOT)
        if (rawKey.isEmpty()) return null
        val normKey = GuiBazaarMarketSource.normalizeItemId(rawKey)

        val candidates = LinkedHashSet<String>()
        LEGACY_ALIASES[rawKey]?.let { candidates.add(it) }
        candidates.add(normKey)
        LEGACY_ALIASES[normKey]?.let { candidates.add(it) }

        if (normKey.startsWith("SHARD_") && normKey.length > 6) {
            candidates.add("${normKey.removePrefix("SHARD_")}_SHARD")
        }
        if (normKey.startsWith("ESSENCE_") && normKey.length > 8) {
            candidates.add("${normKey.removePrefix("ESSENCE_")}_ESSENCE")
        }
        if (normKey.startsWith("ENCHANTMENT_ULTIMATE_") && normKey.length > 21) {
            candidates.add(normKey.removePrefix("ENCHANTMENT_ULTIMATE_"))
        }
        if (normKey.startsWith("ENCHANTMENT_") && normKey.length > 12) {
            candidates.add(normKey.removePrefix("ENCHANTMENT_"))
        }
        if (normKey.endsWith("_GEM") && normKey.length > 4) {
            candidates.add("${normKey.removeSuffix("_GEM")}_GEMSTONE")
        }
        if (!displayNameHint.isNullOrBlank()) {
            candidates.add(GuiBazaarMarketSource.normalizeItemId(displayNameHint))
        }

        for (candidate in candidates) {
            val route = routeIndex.routeFor(candidate) ?: continue
            val leafName = route.lastOrNull()?.takeIf { it.isNotBlank() } ?: continue
            return ResolvedBazaarItem(
                itemId = candidate,
                displayName = leafName,
                route = route,
            )
        }
        return null
    }

    fun isVerifiedBazaarItem(itemId: String, displayName: String? = null): Boolean =
        resolve(itemId, displayName) != null

    fun rootCategoryFor(itemId: String, displayName: String? = null): String? =
        resolve(itemId, displayName)?.route?.firstOrNull()?.let { normalizeCategory(it) }

    companion object {
        private val defaultResolver: BazaarCatalogResolver by lazy {
            BazaarCatalogResolver(BazaarRouteIndex.defaultInstance())
        }

        val LEGACY_ALIASES: Map<String, String> = mapOf(
            "INK_SACK" to "INK_SAC",
            "INK_SACK:3" to "COCOA_BEANS",
            "INK_SACK:4" to "LAPIS_LAZULI",
            "ENCHANTED_INK_SACK" to "ENCHANTED_INK_SAC",
            "CARROT_ITEM" to "CARROT",
            "POTATO_ITEM" to "POTATO",
            "NETHER_STALK" to "NETHER_WART",
            "RAW_FISH" to "RAW_COD",
            "RAW_FISH:1" to "RAW_SALMON",
            "RAW_FISH:3" to "PUFFERFISH",
            "ENCHANTED_RAW_FISH" to "ENCHANTED_RAW_COD",
            "LOG" to "OAK_LOG",
            "LOG:1" to "SPRUCE_LOG",
            "LOG:2" to "BIRCH_LOG",
            "LOG:3" to "JUNGLE_LOG",
            "LOG_2" to "ACACIA_LOG",
            "LOG_2:1" to "DARK_OAK_LOG",
            "HUGE_MUSHROOM_1" to "BROWN_MUSHROOM_BLOCK",
            "HUGE_MUSHROOM_2" to "RED_MUSHROOM_BLOCK",
            "MELON" to "MELON_SLICE",
            "MELON_BLOCK" to "MELON",
            "WATER_LILY" to "LILY_PAD",
            "PORK" to "RAW_PORKCHOP",
            "ENCHANTED_PORK" to "ENCHANTED_RAW_PORKCHOP",
            "SULPHUR" to "GUNPOWDER",
            "SLIME_BALL" to "SLIMEBALL",
            "ENCHANTED_SLIME_BALL" to "ENCHANTED_SLIMEBALL",
            "ENDER_STONE" to "END_STONE",
            "ENCHANTED_ENDER_STONE" to "ENCHANTED_END_STONE",
            "SNOW_BALL" to "SNOWBALL",
            "QUARTZ" to "NETHER_QUARTZ",
            "ENCHANTED_QUARTZ" to "ENCHANTED_NETHER_QUARTZ",
            "WOOL" to "WHITE_WOOL",
            "MUTTON" to "RAW_MUTTON",
            "ENCHANTED_MUTTON" to "ENCHANTED_RAW_MUTTON",
            "RABBIT" to "RAW_RABBIT",
            "ENCHANTED_RABBIT" to "ENCHANTED_RAW_RABBIT",
            "ENCHANTED_GOLD" to "ENCHANTED_GOLD_INGOT",
            "ENCHANTED_HAY_BLOCK" to "ENCHANTED_HAY_BALE",
        )

        fun resolve(productIdOrName: String, displayNameHint: String? = null): ResolvedBazaarItem? =
            defaultResolver.resolve(productIdOrName, displayNameHint)

        fun isVerifiedBazaarItem(itemId: String, displayName: String? = null): Boolean =
            defaultResolver.isVerifiedBazaarItem(itemId, displayName)

        fun normalizeCategory(raw: String): String {
            val upper = raw.trim().uppercase(Locale.ROOT).replace("&", " AND ")
            val collapsed = upper.replace(Regex("[^A-Z0-9]+"), "_").trim('_')
            return if (collapsed == "WOODS_FISHES") "WOODS_AND_FISHES" else collapsed
        }

        fun rootCategoryFor(itemId: String, displayName: String? = null): String? =
            defaultResolver.rootCategoryFor(itemId, displayName)
    }
}
