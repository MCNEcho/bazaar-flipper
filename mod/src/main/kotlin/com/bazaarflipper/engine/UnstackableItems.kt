package com.bazaarflipper.engine

import java.util.Locale
import kotlin.math.min

object UnstackableItems {
    const val MAIN_INVENTORY_SIZE = 36

    private val ENCHANT_TIER_REGEX = Regex("""^[A-Za-z][A-Za-z\s'-]+\s+[1-7]$""")
    private val KNOWN_UNSTACKABLE_IDS = setOf(
        "RECOMBOBULATOR_3000",
        "KISMET_FEATHER",
        "THE_ART_OF_WAR",
        "THE_ART_OF_PEACE",
        "WOOD_SINGULARITY",
        "FUMING_POTATO_BOOK",
        "HOT_POTATO_BOOK",
        "JALAPENO_BOOK",
        "BOOK_OF_STATS",
        "FIRST_MASTER_STAR",
        "SECOND_MASTER_STAR",
        "THIRD_MASTER_STAR",
        "FOURTH_MASTER_STAR",
        "FIFTH_MASTER_STAR",
        "IMPLOSION",
        "SHADOW_WARP",
        "WITHER_SHIELD",
        "PRECURSOR_EYE",
    )

    fun isEnchantedBook(
        itemName: String,
        itemId: String? = null,
        mcItemId: String? = null,
    ): Boolean {
        if (mcItemId.equals("minecraft:enchanted_book", ignoreCase = true)) {
            return true
        }
        val normId = itemId?.trim()?.uppercase(Locale.ROOT)
        if (normId != null) {
            if (normId.startsWith("ENCHANTMENT_")) return true
            if (normId.endsWith("_POTATO_BOOK") || normId == "BOOK_OF_STATS" || normId == "JALAPENO_BOOK") return true
        }
        val trimmedName = itemName.trim()
        if (ENCHANT_TIER_REGEX.matches(trimmedName)) {
            return true
        }
        return false
    }

    fun isUnstackableItem(
        itemName: String,
        itemId: String? = null,
        mcItemId: String? = null,
    ): Boolean {
        if (isEnchantedBook(itemName, itemId, mcItemId)) {
            return true
        }
        val normId = itemId?.trim()?.uppercase(Locale.ROOT)
        if (normId != null) {
            if (normId in KNOWN_UNSTACKABLE_IDS) return true
            if (normId.endsWith("_MASTER_STAR")) return true
        }
        return false
    }

    fun capQuantityForInventory(
        requestedQty: Int,
        freeSlots: Int,
        unstackable: Boolean,
    ): Int {
        if (requestedQty <= 0) return 0
        if (!unstackable) return requestedQty
        if (freeSlots <= 0) return 0
        return min(requestedQty, min(freeSlots, MAIN_INVENTORY_SIZE))
    }
}
