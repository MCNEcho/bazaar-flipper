package com.bazaarflipper.client

import com.bazaarflipper.market.GuiBazaarMarketSource
import java.util.Locale
import kotlin.math.roundToInt

enum class BazaarScreenKind {
    NON_BAZAAR,
    MAIN_CATEGORY,
    SEARCH_RESULTS,
    PRODUCT_GROUP,
    PRODUCT_LIST,
    ITEM_DETAIL,
    BUY_ORDER_QTY,
    BUY_ORDER_PRICE,
    SELL_OFFER_PRICE,
    CONFIRM_BUY_ORDER,
    CONFIRM_SELL_OFFER,
    CONFIRM_WARNING,
    CONFIRM_OTHER,
    MANAGE_ORDERS,
    ORDER_OPTIONS,
    SETTINGS,
    INSTANT_BUY,
    GRAPHS,
}

enum class BazaarViewMode {
    DIRECT,
    ADVANCED,
    UNKNOWN,
}

data class ActiveOrderEntry(
    val slotIndex: Int,
    val side: String,
    val itemName: String,
    val orderAmount: Int?,
    val filledAmount: Int?,
    val pricePerUnit: Double?,
    val isFilled: Boolean,
    val rawTitle: String,
    val lore: List<String>,
    val hasClaimable: Boolean = false,
    val isPartiallyFilled: Boolean = false,
    val claimableItemsCount: Int? = null,
    val claimableCoinsAmount: Double? = null,
)

data class ClassifiedBazaarScreen(
    val kind: BazaarScreenKind,
    val title: String,
    val containerId: Int,
    val containerSlotCount: Int,
    val viewMode: BazaarViewMode,
    val viewModeToggleSlot: Int?,
    val settingsSlot: Int?,
    val searchSlot: Int?,
    val manageOrdersSlot: Int?,
    val goBackSlot: Int?,
    val nextPageSlot: Int?,
    val claimAllCoinsSlot: Int?,
    val claimAllCoinsHasCoins: Boolean,
    val confirmUnitPrice: Double?,
    val confirmQuantity: Int? = null,
    val orderOptionCollectSlot: Int?,
    val orderOptionCancelSlot: Int?,
    val hasCooldownWarning: Boolean,
    val warningCountdownActive: Boolean,
    val warningReadyToConfirm: Boolean,
    val activeOrders: List<ActiveOrderEntry>,
    val itemName: String?,
    val slots: List<CapturedSlot>,
    val playerInventorySlots: List<CapturedSlot> = emptyList(),
    val isManageOrdersLoaded: Boolean = true,
    val isManageOrdersGridOverflowed: Boolean = false,
    val createSellOfferUnavailable: Boolean = false,
    val hasInsufficientCoins: Boolean = false,
)

object BazaarScreenClassifier {
    private const val TITLE_ARROW = " ➜ "
    private val ITEM_DETAIL_MARKERS = setOf(
        "Buy Instantly",
        "Sell Instantly",
        "Create Buy Order",
        "Create Sell Offer",
    )
    private val ORDER_OPTION_SLOTS = ((10..16) + (19..25)).toSet()
    private val SIDEBAR_TAB_SLOTS = setOf(0, 9, 18, 27, 36)
    private val PAGE_PREFIX_REGEX = Regex("""^\(\d+/\d+\)\s*""")
    private val PAGE_SUFFIX_REGEX = Regex("""\s*\(\d+/\d+\)$""")
    private val ORDER_OPTION_IGNORED = setOf("Go Back", "Close", "Flip Order")
    private val ORDER_SIDE_REGEX = Regex("""^(BUY|SELL)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val ORDER_AMOUNT_REGEX = Regex("""^(?:Order|Offer)\s+amount:\s*([0-9,]+)x$""", RegexOption.IGNORE_CASE)
    private val FILLED_REGEX = Regex("""^Filled:\s*([0-9,]+)\s*/\s*([0-9,]+).*""", RegexOption.IGNORE_CASE)
    private val PRICE_PER_UNIT_REGEX = Regex("""^Price per unit:\s*([0-9,]+(?:\.[0-9]+)?)\s+coins$""", RegexOption.IGNORE_CASE)
    private val CONFIRM_QTY_REGEX = Regex("""^(?:Order|Selling):\s*([0-9,]+)x\b""", RegexOption.IGNORE_CASE)
    private val CLAIM_ITEMS_COUNT_REGEX = Regex("""You have\s+([0-9,]+)\s+items?\s+to claim""", RegexOption.IGNORE_CASE)
    private val CLAIM_COINS_AMOUNT_REGEX = Regex("""You have\s+([0-9,]+(?:\.[0-9]+)?)\s+coins?\s+to claim""", RegexOption.IGNORE_CASE)
    private val WARNING_COUNTDOWN_REGEX = Regex("""^Can\s+\w+\s+in\s+\d+s$""", RegexOption.IGNORE_CASE)
    private val ZERO_COINS_REGEX = Regex("""\b0(?:\.0+)?\s*coins?\b""", RegexOption.IGNORE_CASE)
    private val POSITIVE_COINS_REGEX = Regex("""(?:\b[1-9][0-9,]*(?:\.[0-9]+)?|\b0\.[0-9]*[1-9][0-9]*)\s*coins?\b""", RegexOption.IGNORE_CASE)

    /**
     * Interior order grid slots (columns 1..7 of rows 1..totalRows-2) across 4-, 5-, and 6-row
     * Manage Orders chests, strictly excluding the bottom control bar row (containerSlotCount - 9..end).
     */
    fun orderSlotIndices(containerSlotCount: Int): Set<Int> {
        val bottomBarStart = (containerSlotCount - 9).coerceAtLeast(0)
        val totalRows = (containerSlotCount / 9).coerceAtLeast(0)
        if (totalRows < 3) {
            return ORDER_OPTION_SLOTS.filterTo(LinkedHashSet()) { it < bottomBarStart }
        }
        val slots = LinkedHashSet<Int>()
        for (row in 1 until (totalRows - 1)) {
            val rowStart = row * 9
            for (col in 1..7) {
                val idx = rowStart + col
                if (idx < bottomBarStart) {
                    slots.add(idx)
                }
            }
        }
        return slots
    }

    /**
     * Detects when Hypixel's Manage Orders chest may be hiding/truncating trailing orders off the
     * bottom of the grid. Hypixel renders SELL offers and BUY orders on separate rows inside at most
     * a 6-row (54-slot, 4 interior rows of 7) chest, so whenever `ceil(sells/7) + ceil(buys/7) > 4`,
     * trailing BUY orders drop past slot 43 (either row 4 `37..43` is completely full or SELLs
     * themselves have reached row 4). Smaller 4-row/5-row chests expand dynamically so they only
     * overflow if a Next Page button is present.
     */
    fun isManageOrdersGridPotentiallyOverflowed(
        containerSlotCount: Int,
        activeOrders: List<ActiveOrderEntry>,
        hasNextPage: Boolean,
    ): Boolean {
        if (hasNextPage) return true
        if (containerSlotCount < 54) return false
        val totalRows = (containerSlotCount / 9).coerceAtLeast(0)
        if (totalRows < 6) return false
        val lastRowStart = (totalRows - 2) * 9 // 36 for 54-slot chest -> interior slots 37..43
        val lastRowSlots = (lastRowStart + 1)..(lastRowStart + 7)
        val lastRowOrders = activeOrders.filter { it.slotIndex in lastRowSlots }
        if (lastRowOrders.isEmpty()) return false
        val uniqueSlots = lastRowOrders.mapTo(HashSet()) { it.slotIndex }
        if (uniqueSlots.size >= 7) return true
        return lastRowOrders.any { it.side.equals("SELL", ignoreCase = true) }
    }

    private fun inferContainerSlotCount(containerSlots: List<CapturedSlot>): Int {
        val maxIdx = containerSlots.maxOfOrNull { it.slotIndex } ?: return 36
        val rounded = ((maxIdx / 9) + 1) * 9
        return rounded.coerceAtLeast(36)
    }

    private fun isGoBackLabel(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.equals("Go Back", ignoreCase = true) || trimmed.equals("Back", ignoreCase = true)
    }

    private fun hasPositiveClaimableCoins(lore: List<String>): Boolean {
        if (lore.any { it.contains("don't have any", ignoreCase = true) }) return false
        if (lore.any { ZERO_COINS_REGEX.containsMatchIn(it) }) return false
        return lore.any {
            it.contains("click to claim", ignoreCase = true) || POSITIVE_COINS_REGEX.containsMatchIn(it)
        }
    }

    fun classify(dump: ScreenCaptureDump): ClassifiedBazaarScreen {
        val containerSlots = dump.slots.filter { !it.inPlayerInventory }
        val playerInvSlots = dump.slots.filter {
            it.inPlayerInventory &&
                !it.itemId.endsWith("air") &&
                it.displayName.isNotBlank()
        }
        val bySlot = containerSlots.associateBy { it.slotIndex }
        val title = dump.title.trim()
        val lower = title.lowercase(Locale.ROOT)

        val kind = detectKind(title, lower, containerSlots)
        val (viewMode, toggleSlot) = detectViewMode(kind, dump.containerSlotCount, containerSlots, bySlot)

        val settingsSlot = if (kind == BazaarScreenKind.MAIN_CATEGORY || kind == BazaarScreenKind.SEARCH_RESULTS) {
            containerSlots.firstOrNull { it.slotIndex == 52 || it.displayName.trim().equals("Bazaar Settings", ignoreCase = true) }?.slotIndex
        } else {
            null
        }
        val searchSlot = if (kind == BazaarScreenKind.MAIN_CATEGORY || kind == BazaarScreenKind.SEARCH_RESULTS) {
            containerSlots.firstOrNull { it.slotIndex == 45 || it.displayName.trim().equals("Search", ignoreCase = true) }?.slotIndex
        } else {
            null
        }
        val manageOrdersSlot = when (kind) {
            BazaarScreenKind.MAIN_CATEGORY, BazaarScreenKind.SEARCH_RESULTS -> containerSlots.firstOrNull {
                it.slotIndex == 50 || it.displayName.trim().equals("Manage Orders", ignoreCase = true)
            }?.slotIndex
            BazaarScreenKind.ITEM_DETAIL -> containerSlots.firstOrNull {
                it.slotIndex == 32 || it.displayName.trim().equals("Manage Orders", ignoreCase = true)
            }?.slotIndex
            else -> null
        }
        val bottomBarBackIdx = (dump.containerSlotCount - 6).takeIf { it >= 0 }
        val goBackSlot = containerSlots.firstOrNull {
            bottomBarBackIdx != null && it.slotIndex == bottomBarBackIdx && isGoBackLabel(it.displayName)
        }?.slotIndex ?: containerSlots.firstOrNull {
            isGoBackLabel(it.displayName)
        }?.slotIndex ?: if (kind == BazaarScreenKind.MANAGE_ORDERS || kind == BazaarScreenKind.ORDER_OPTIONS) {
            bottomBarBackIdx?.takeIf { idx ->
                val slot = bySlot[idx]
                slot != null &&
                    !slot.itemId.endsWith("air") &&
                    !slot.itemId.endsWith("glass_pane") &&
                    !ORDER_SIDE_REGEX.matches(slot.displayName.trim())
            }
        } else {
            null
        }

        val nextPageSlot = containerSlots.firstOrNull {
            it.displayName.trim().equals("Next Page", ignoreCase = true)
        }?.slotIndex

        val claimAllSlotObj = if (kind == BazaarScreenKind.MANAGE_ORDERS) {
            containerSlots.firstOrNull {
                val n = it.displayName.trim()
                n.equals("Claim All Coins", ignoreCase = true) || n.contains("claim all", ignoreCase = true)
            }
        } else {
            null
        }
        val claimAllHasCoins = claimAllSlotObj != null && hasPositiveClaimableCoins(claimAllSlotObj.lore)

        val confirmUnitPrice = if (kind == BazaarScreenKind.CONFIRM_BUY_ORDER || kind == BazaarScreenKind.CONFIRM_SELL_OFFER) {
            bySlot[13]?.let { parsePricePerUnit(it.lore) }
        } else {
            null
        }
        val confirmQuantity = if (kind == BazaarScreenKind.CONFIRM_BUY_ORDER || kind == BazaarScreenKind.CONFIRM_SELL_OFFER) {
            bySlot[13]?.let { parseConfirmQuantity(it.lore) }
        } else {
            null
        }

        var collectSlot: Int? = null
        var cancelSlot: Int? = null
        if (kind == BazaarScreenKind.ORDER_OPTIONS) {
            for (slot in containerSlots) {
                if (slot.slotIndex !in ORDER_OPTION_SLOTS) continue
                val name = slot.displayName.trim()
                if (name in ORDER_OPTION_IGNORED) continue
                if (cancelSlot == null && name.contains("Cancel Order", ignoreCase = true)) {
                    cancelSlot = slot.slotIndex
                } else if (collectSlot == null && (
                        name.contains("Collect", ignoreCase = true) ||
                            name.contains("Claim", ignoreCase = true) ||
                            slot.lore.any { it.contains("to claim", ignoreCase = true) || it.contains("click to collect", ignoreCase = true) }
                        )
                ) {
                    collectSlot = slot.slotIndex
                }
            }
        }

        val hasCooldown = containerSlots.any { slot ->
            slot.lore.any { it.contains("Placing orders is on cooldown", ignoreCase = true) }
        }
        val checkedCoinsSlot = when (kind) {
            BazaarScreenKind.BUY_ORDER_PRICE -> bySlot[12]
            BazaarScreenKind.CONFIRM_BUY_ORDER -> bySlot[13]
            else -> null
        }
        val hasInsufficientCoins = checkedCoinsSlot?.lore?.any { line ->
            line.contains("don't have enough coins", ignoreCase = true) ||
                line.contains("not enough coins", ignoreCase = true) ||
                line.contains("cannot afford", ignoreCase = true) ||
                line.contains("can't afford", ignoreCase = true)
        } ?: false

        var warningCountdown = false
        var warningReady = false
        if (kind == BazaarScreenKind.CONFIRM_WARNING) {
            val s13 = bySlot[13]
            if (s13 != null) {
                val name = s13.displayName.trim()
                val loreLines = s13.lore.map { it.trim() }
                warningCountdown = s13.itemId == "minecraft:barrier" ||
                    name.equals("WARNING", ignoreCase = true) ||
                    loreLines.any { WARNING_COUNTDOWN_REGEX.matches(it) }
                warningReady = !warningCountdown && (
                    name.equals("Confirm", ignoreCase = true) ||
                        loreLines.any { it.equals("Click to confirm", ignoreCase = true) }
                    )
            }
        }

        val activeOrders = if (kind == BazaarScreenKind.MANAGE_ORDERS) {
            parseActiveOrders(containerSlots, dump.containerSlotCount)
        } else {
            emptyList()
        }

        val hasCloseControl = containerSlots.any { it.displayName.trim().equals("Close", ignoreCase = true) }
        val hasLoadingMarker = containerSlots.any { slot ->
            slot.displayName.trim().equals("Loading...", ignoreCase = true) ||
                slot.lore.any { it.trim().equals("Loading...", ignoreCase = true) }
        }
        val isManageOrdersLoaded = kind != BazaarScreenKind.MANAGE_ORDERS || (
            !hasLoadingMarker && (goBackSlot != null || claimAllSlotObj != null || hasCloseControl)
        )
        val isManageOrdersGridOverflowed = kind == BazaarScreenKind.MANAGE_ORDERS &&
            isManageOrdersLoaded &&
            isManageOrdersGridPotentiallyOverflowed(
                containerSlotCount = dump.containerSlotCount,
                activeOrders = activeOrders,
                hasNextPage = nextPageSlot != null,
            )

        val itemName = if (kind == BazaarScreenKind.ITEM_DETAIL) {
            val center = bySlot[13]?.displayName?.trim().orEmpty()
            center.ifEmpty {
                if (title.contains(TITLE_ARROW)) title.substringAfterLast(TITLE_ARROW).trim() else title
            }.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val createSellOfferUnavailable = if (kind == BazaarScreenKind.ITEM_DETAIL) {
            val sellSlot = bySlot[16] ?: containerSlots.firstOrNull {
                it.displayName.trim().equals("Create Sell Offer", ignoreCase = true)
            }
            sellSlot != null &&
                sellSlot.lore.none { it.contains("Click to create sell offer", ignoreCase = true) } &&
                sellSlot.lore.any {
                    it.contains("None in inventory", ignoreCase = true) ||
                        it.contains("You don't have any", ignoreCase = true) ||
                        it.contains("don't have any to sell", ignoreCase = true)
                }
        } else {
            false
        }

        return ClassifiedBazaarScreen(
            kind = kind,
            title = title,
            containerId = dump.containerId,
            containerSlotCount = dump.containerSlotCount,
            viewMode = viewMode,
            viewModeToggleSlot = toggleSlot,
            settingsSlot = settingsSlot,
            searchSlot = searchSlot,
            manageOrdersSlot = manageOrdersSlot,
            goBackSlot = goBackSlot,
            nextPageSlot = nextPageSlot,
            claimAllCoinsSlot = claimAllSlotObj?.slotIndex,
            claimAllCoinsHasCoins = claimAllHasCoins,
            confirmUnitPrice = confirmUnitPrice,
            confirmQuantity = confirmQuantity,
            orderOptionCollectSlot = collectSlot,
            orderOptionCancelSlot = cancelSlot,
            hasCooldownWarning = hasCooldown,
            warningCountdownActive = warningCountdown,
            warningReadyToConfirm = warningReady,
            activeOrders = activeOrders,
            itemName = itemName,
            slots = containerSlots,
            playerInventorySlots = playerInvSlots,
            isManageOrdersLoaded = isManageOrdersLoaded,
            isManageOrdersGridOverflowed = isManageOrdersGridOverflowed,
            createSellOfferUnavailable = createSellOfferUnavailable,
            hasInsufficientCoins = hasInsufficientCoins,
        )
    }

    fun findPlayerInventorySlot(screen: ClassifiedBazaarScreen, itemName: String): CapturedSlot? {
        val targetTrim = itemName.trim()
        if (targetTrim.isEmpty()) return null
        val targetSlug = GuiBazaarMarketSource.normalizeItemId(targetTrim)
        return screen.playerInventorySlots.firstOrNull {
            it.displayName.trim().equals(targetTrim, ignoreCase = true)
        } ?: screen.playerInventorySlots.firstOrNull {
            GuiBazaarMarketSource.normalizeItemId(it.displayName) == targetSlug
        }
    }

    fun findProductSlot(screen: ClassifiedBazaarScreen, itemName: String): CapturedSlot? {
        val targetTrim = itemName.trim()
        val targetSlug = GuiBazaarMarketSource.normalizeItemId(targetTrim)
        val isTabbed54 = screen.containerSlotCount == 54 &&
            (screen.kind == BazaarScreenKind.MAIN_CATEGORY || screen.kind == BazaarScreenKind.SEARCH_RESULTS)

        val candidates = screen.slots.filter { slot ->
            slot.displayName.isNotBlank() &&
                !slot.itemId.endsWith("_stained_glass_pane") &&
                slot.itemId != "minecraft:glass_pane" &&
                !(isTabbed54 && (slot.slotIndex in SIDEBAR_TAB_SLOTS || slot.slotIndex >= 45)) &&
                !slot.lore.firstOrNull()?.trim().equals("Category", ignoreCase = true) &&
                slot.lore.none { it.trim().equals("Click to view products!", ignoreCase = true) }
        }

        return candidates.firstOrNull { it.displayName.trim().equals(targetTrim, ignoreCase = true) }
            ?: candidates.firstOrNull { GuiBazaarMarketSource.normalizeItemId(it.displayName) == targetSlug }
    }

    /**
     * Locates a category tab, subgroup tile, or product tile for MENU_TRAVERSAL.
     * Supports prefix matching for truncated menu titles (e.g. "Normal Enc" -> "Normal Enchantments").
     */
    fun findNavigationSlot(screen: ClassifiedBazaarScreen, stepName: String): CapturedSlot? {
        val targetTrim = stepName.trim()
        val targetSlug = GuiBazaarMarketSource.normalizeItemId(targetTrim)
        val candidates = screen.slots.filter { slot ->
            slot.displayName.isNotBlank() &&
                !slot.itemId.endsWith("_stained_glass_pane") &&
                slot.itemId != "minecraft:glass_pane"
        }

        return candidates.firstOrNull { it.displayName.trim().equals(targetTrim, ignoreCase = true) }
            ?: candidates.firstOrNull { GuiBazaarMarketSource.normalizeItemId(it.displayName) == targetSlug }
            ?: if (targetTrim.length >= 6) {
                candidates.firstOrNull { it.displayName.trim().startsWith(targetTrim, ignoreCase = true) }
            } else {
                null
            }
    }

    fun parseActiveOrders(
        containerSlots: List<CapturedSlot>,
        containerSlotCount: Int = inferContainerSlotCount(containerSlots),
    ): List<ActiveOrderEntry> {
        val allowedSlots = orderSlotIndices(containerSlotCount)
        val orders = ArrayList<ActiveOrderEntry>()
        for (slot in containerSlots) {
            if (slot.slotIndex !in allowedSlots) continue
            val match = ORDER_SIDE_REGEX.matchEntire(slot.displayName.trim()) ?: continue
            val side = match.groupValues[1].uppercase(Locale.ROOT)
            val itemName = match.groupValues[2].trim()

            var orderAmount: Int? = null
            var filledAmount: Int? = null
            var pricePerUnit: Double? = null
            var hasClaimText = false
            var has100Percent = false
            var claimItemsCount: Int? = null
            var claimCoinsAmount: Double? = null

            for (raw in slot.lore) {
                val line = raw.trim()
                ORDER_AMOUNT_REGEX.matchEntire(line)?.let { m ->
                    orderAmount = GuiBazaarMarketSource.parseCompactNumber(m.groupValues[1])?.roundToInt()
                }
                FILLED_REGEX.matchEntire(line)?.let { m ->
                    filledAmount = GuiBazaarMarketSource.parseCompactNumber(m.groupValues[1])?.roundToInt()
                    if (orderAmount == null) {
                        orderAmount = GuiBazaarMarketSource.parseCompactNumber(m.groupValues[2])?.roundToInt()
                    }
                    if (line.contains("100%")) {
                        has100Percent = true
                        hasClaimText = true
                    }
                }
                if (line.equals("Filled!", ignoreCase = true) || line.contains("100%!")) {
                    has100Percent = true
                    hasClaimText = true
                }
                var lineParsedZeroClaim = false
                CLAIM_ITEMS_COUNT_REGEX.find(line)?.let { m ->
                    claimItemsCount = GuiBazaarMarketSource.parseCompactNumber(m.groupValues[1])?.roundToInt()
                    if (claimItemsCount == 0) lineParsedZeroClaim = true
                }
                CLAIM_COINS_AMOUNT_REGEX.find(line)?.let { m ->
                    claimCoinsAmount = GuiBazaarMarketSource.parseCompactNumber(m.groupValues[1])
                    if ((claimCoinsAmount ?: 0.0) <= 0.0) lineParsedZeroClaim = true
                }
                PRICE_PER_UNIT_REGEX.matchEntire(line)?.let { m ->
                    pricePerUnit = GuiBazaarMarketSource.parseCompactNumber(m.groupValues[1])
                }
                if (!lineParsedZeroClaim && (
                        line.contains("to claim", ignoreCase = true) ||
                            line.contains("Left-click to claim", ignoreCase = true) ||
                            line.contains("Click to claim", ignoreCase = true)
                    )
                ) {
                    hasClaimText = true
                }
            }

            val ordAmt = orderAmount
            val fillAmt = filledAmount
            val isFilled: Boolean
            val isPartiallyFilled: Boolean
            val hasClaimable: Boolean
            val hasPositiveClaim = hasClaimText ||
                (claimItemsCount != null && claimItemsCount > 0) ||
                (claimCoinsAmount != null && claimCoinsAmount > 0.0)
            if (ordAmt != null && ordAmt > 0 && fillAmt != null) {
                isFilled = fillAmt >= ordAmt
                isPartiallyFilled = fillAmt in 1 until ordAmt
                hasClaimable = hasPositiveClaim
            } else if (ordAmt != null && ordAmt > 0 && claimItemsCount != null && claimItemsCount < ordAmt) {
                isFilled = false
                isPartiallyFilled = claimItemsCount > 0
                hasClaimable = claimItemsCount > 0
            } else {
                isFilled = has100Percent || hasPositiveClaim
                isPartiallyFilled = false
                hasClaimable = hasPositiveClaim
            }
            orders.add(
                ActiveOrderEntry(
                    slotIndex = slot.slotIndex,
                    side = side,
                    itemName = itemName,
                    orderAmount = orderAmount,
                    filledAmount = filledAmount,
                    pricePerUnit = pricePerUnit,
                    isFilled = isFilled,
                    rawTitle = slot.displayName,
                    lore = slot.lore,
                    hasClaimable = hasClaimable,
                    isPartiallyFilled = isPartiallyFilled,
                    claimableItemsCount = claimItemsCount,
                    claimableCoinsAmount = claimCoinsAmount,
                )
            )
        }
        return orders
    }

    private fun parseConfirmQuantity(lore: List<String>): Int? {
        for (rawLine in lore) {
            val match = CONFIRM_QTY_REGEX.find(rawLine.trim()) ?: continue
            return GuiBazaarMarketSource.parseCompactNumber(match.groupValues[1])?.roundToInt()?.takeIf { it > 0 }
        }
        return null
    }

    private fun parsePricePerUnit(lore: List<String>): Double? {
        for (rawLine in lore) {
            val match = PRICE_PER_UNIT_REGEX.matchEntire(rawLine.trim()) ?: continue
            return GuiBazaarMarketSource.parseCompactNumber(match.groupValues[1])
        }
        return null
    }

    private fun detectKind(
        title: String,
        lower: String,
        containerSlots: List<CapturedSlot>,
    ): BazaarScreenKind {
        val strippedManageTitle = PAGE_SUFFIX_REGEX
            .replace(PAGE_PREFIX_REGEX.replace(title, ""), "")
            .trim()
            .lowercase(Locale.ROOT)
        if (strippedManageTitle == "co-op bazaar orders" ||
            strippedManageTitle == "your bazaar orders" ||
            strippedManageTitle == "bazaar orders"
        ) {
            return BazaarScreenKind.MANAGE_ORDERS
        }
        if (lower == "order options") return BazaarScreenKind.ORDER_OPTIONS
        if (lower == "how many do you want?") return BazaarScreenKind.BUY_ORDER_QTY
        if (lower == "how much do you want to pay?") return BazaarScreenKind.BUY_ORDER_PRICE
        if (lower == "at what price are you selling?") return BazaarScreenKind.SELL_OFFER_PRICE
        if (lower == "confirm buy order") return BazaarScreenKind.CONFIRM_BUY_ORDER
        if (lower == "confirm sell offer") return BazaarScreenKind.CONFIRM_SELL_OFFER
        if (lower == "confirm") return BazaarScreenKind.CONFIRM_WARNING
        if (lower.startsWith("are you sure")) return BazaarScreenKind.CONFIRM_OTHER
        if (title.contains(TITLE_ARROW)) {
            val suffix = title.substringAfterLast(TITLE_ARROW).trim().lowercase(Locale.ROOT)
            if (suffix == "settings") return BazaarScreenKind.SETTINGS
            if (suffix == "graphs") return BazaarScreenKind.GRAPHS
            if (suffix == "instant buy") return BazaarScreenKind.INSTANT_BUY
        }
        val strippedTitle = PAGE_PREFIX_REGEX.replace(title, "").trim()
        if (strippedTitle.contains(TITLE_ARROW) && strippedTitle.startsWith("Bazaar", ignoreCase = true)) {
            val suffix = strippedTitle.substringAfter(TITLE_ARROW).trim()
            if (suffix.startsWith("\"") || suffix.startsWith("\u201c")) {
                return BazaarScreenKind.SEARCH_RESULTS
            }
        }
        if (lower.startsWith("bazaar ➜")) return BazaarScreenKind.MAIN_CATEGORY
        if (containerSlots.count { it.displayName.trim() in ITEM_DETAIL_MARKERS } >= 2) {
            return BazaarScreenKind.ITEM_DETAIL
        }
        val hasPriceOrLoading = containerSlots.any { slot ->
            slot.lore.any { line ->
                val t = line.trim()
                t.startsWith("Buy price:", ignoreCase = true) ||
                    t.startsWith("Sell price:", ignoreCase = true) ||
                    t.equals("Loading...", ignoreCase = true)
            }
        }
        if (hasPriceOrLoading) return BazaarScreenKind.PRODUCT_LIST
        val hasGroup = containerSlots.any { slot ->
            slot.lore.any { it.trim().equals("Click to view products!", ignoreCase = true) }
        }
        if (hasGroup) return BazaarScreenKind.PRODUCT_GROUP
        return BazaarScreenKind.NON_BAZAAR
    }

    private fun detectViewMode(
        kind: BazaarScreenKind,
        containerSlotCount: Int,
        containerSlots: List<CapturedSlot>,
        bySlot: Map<Int, CapturedSlot>,
    ): Pair<BazaarViewMode, Int?> {
        when (kind) {
            BazaarScreenKind.SETTINGS -> {
                val toggle = bySlot[15] ?: containerSlots.firstOrNull {
                    val n = it.displayName.trim()
                    n.equals("Direct Mode", ignoreCase = true) || n.equals("Advanced Mode", ignoreCase = true)
                }
                return modeFromToggle(toggle)
            }
            BazaarScreenKind.PRODUCT_LIST, BazaarScreenKind.PRODUCT_GROUP -> {
                val expectedSlot = when (containerSlotCount) {
                    36 -> 34
                    45 -> 43
                    54 -> 52
                    else -> null
                }
                val toggle = expectedSlot?.let { bySlot[it] } ?: containerSlots.firstOrNull {
                    val n = it.displayName.trim()
                    n.equals("Direct Mode", ignoreCase = true) || n.equals("Advanced Mode", ignoreCase = true)
                }
                return modeFromToggle(toggle)
            }
            BazaarScreenKind.MAIN_CATEGORY -> {
                val hasAdvancedMarker = containerSlots.any { slot ->
                    slot.lore.any { line ->
                        val t = line.trim()
                        (t.startsWith("▶ ") && t.contains(" | ")) ||
                            t.contains("insta-buys in 7d", ignoreCase = true) ||
                            t.contains("insta-sells in 7d", ignoreCase = true)
                    }
                }
                if (hasAdvancedMarker) return BazaarViewMode.ADVANCED to null
                val hasPreviewOrPrice = containerSlots.any { slot ->
                    slot.lore.any { line ->
                        val t = line.trim()
                        t.startsWith("▶ ") || t.startsWith("Buy price:", ignoreCase = true)
                    }
                }
                return (if (hasPreviewOrPrice) BazaarViewMode.DIRECT else BazaarViewMode.UNKNOWN) to null
            }
            else -> return BazaarViewMode.UNKNOWN to null
        }
    }

    private fun modeFromToggle(toggle: CapturedSlot?): Pair<BazaarViewMode, Int?> {
        if (toggle == null) return BazaarViewMode.UNKNOWN to null
        val name = toggle.displayName.trim()
        return when {
            name.equals("Direct Mode", ignoreCase = true) || toggle.itemId == "minecraft:iron_ore" ->
                BazaarViewMode.DIRECT to toggle.slotIndex
            name.equals("Advanced Mode", ignoreCase = true) || toggle.itemId == "minecraft:gold_ore" ->
                BazaarViewMode.ADVANCED to toggle.slotIndex
            else -> BazaarViewMode.UNKNOWN to null
        }
    }
}
