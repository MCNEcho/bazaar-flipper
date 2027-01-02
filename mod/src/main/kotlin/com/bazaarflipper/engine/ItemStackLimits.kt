package com.bazaarflipper.engine

import com.bazaarflipper.market.GuiBazaarMarketSource
import kotlin.math.min

object ItemStackLimits {
    const val MAIN_INVENTORY_SIZE = UnstackableItems.MAIN_INVENTORY_SIZE
    const val DEFAULT_STACK_SIZE = 64
    const val SIXTEEN_STACK_SIZE = 16
    const val BUY_INVENTORY_HEADROOM_SLOTS = 4
    const val MAX_SINGLE_ORDER_STACKS = 16

    val SIXTEEN_STACK_SLUGS: Set<String> = setOf(
        "ENDER_PEARL",
        "ENCHANTED_ENDER_PEARL",
        "SNOWBALL",
        "SNOW_BALL",
        "EGG",
        "ENCHANTED_EGG",
        "SUPER_EGG",
        "ARMOR_STAND",
        "BUCKET",
        "HONEY_BOTTLE",
        "SIGN",
        "OAK_SIGN",
        "WRITABLE_BOOK",
    )

    fun maxStackSizeFor(
        itemName: String,
        itemId: String? = null,
        mcItemId: String? = null,
        observedMaxStackSize: Int? = null,
    ): Int {
        if (observedMaxStackSize != null && observedMaxStackSize in 1..DEFAULT_STACK_SIZE) {
            return observedMaxStackSize
        }
        if (UnstackableItems.isUnstackableItem(itemName, itemId, mcItemId)) {
            return 1
        }
        val idSlug = itemId?.let { GuiBazaarMarketSource.normalizeItemId(it) }
        val nameSlug = GuiBazaarMarketSource.normalizeItemId(itemName)
        if ((idSlug != null && idSlug in SIXTEEN_STACK_SLUGS) || nameSlug in SIXTEEN_STACK_SLUGS) {
            return SIXTEEN_STACK_SIZE
        }
        return DEFAULT_STACK_SIZE
    }

    fun maxUnitsForFreeSlots(
        freeSlots: Int,
        itemName: String,
        itemId: String? = null,
        mcItemId: String? = null,
        observedMaxStackSize: Int? = null,
    ): Int {
        if (EssenceItems.isEssenceItem(itemName, itemId)) {
            return EssenceItems.MAX_ORDER_QTY
        }
        if (freeSlots <= 0) return 0
        val cappedSlots = min(freeSlots, MAIN_INVENTORY_SIZE)
        return cappedSlots * maxStackSizeFor(itemName, itemId, mcItemId, observedMaxStackSize)
    }

    /**
     * Strictly monotonic inventory cap for sizing new BUY orders: reserves [BUY_INVENTORY_HEADROOM_SLOTS]
     * slots and caps any single physical order at [MAX_SINGLE_ORDER_STACKS] stacks so cancelling or
     * claiming a large order never overflows into `/pickupstash`. Allows a 1-slot floor only when
     * `freeSlots > 0` and no slots are already reserved for pending BUY orders.
     */
    fun maxSafeBuyUnitsForFreeSlots(
        freeSlots: Int,
        itemName: String,
        itemId: String? = null,
        mcItemId: String? = null,
        observedMaxStackSize: Int? = null,
        reservedSlotsForPendingBuys: Int = 0,
    ): Int {
        if (EssenceItems.isEssenceItem(itemName, itemId)) {
            return EssenceItems.MAX_ORDER_QTY
        }
        if (freeSlots <= 0) return 0
        val reserved = reservedSlotsForPendingBuys.coerceAtLeast(0)
        val available = (min(freeSlots, MAIN_INVENTORY_SIZE) - reserved).coerceAtLeast(0)
        val rawSafe = (available - BUY_INVENTORY_HEADROOM_SLOTS).coerceIn(0, MAX_SINGLE_ORDER_STACKS)
        val safeSlots = if (rawSafe == 0 && reserved == 0 && freeSlots > 0) 1 else rawSafe
        return safeSlots * maxStackSizeFor(itemName, itemId, mcItemId, observedMaxStackSize)
    }

    /** Number of physical inventory slots required to hold [quantity] units of [itemName]. */
    fun requiredSlotsForQuantity(
        quantity: Int,
        itemName: String,
        itemId: String? = null,
        mcItemId: String? = null,
        observedMaxStackSize: Int? = null,
    ): Int {
        if (quantity <= 0 || EssenceItems.isEssenceItem(itemName, itemId)) return 0
        val stackSize = maxStackSizeFor(itemName, itemId, mcItemId, observedMaxStackSize).coerceAtLeast(1)
        return (quantity + stackSize - 1) / stackSize
    }

    fun capQuantity(
        requestedQty: Int,
        freeSlots: Int,
        itemName: String,
        itemId: String? = null,
        mcItemId: String? = null,
        observedMaxStackSize: Int? = null,
    ): Int {
        if (requestedQty <= 0) return 0
        return min(requestedQty, maxUnitsForFreeSlots(freeSlots, itemName, itemId, mcItemId, observedMaxStackSize))
    }
}
