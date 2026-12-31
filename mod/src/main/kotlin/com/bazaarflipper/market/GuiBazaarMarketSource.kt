package com.bazaarflipper.market

import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ScreenCaptureDump
import java.time.Instant
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

class GuiBazaarMarketSource : MarketSource {
    companion object {
        const val SOURCE_ID = "gui_bazaar"
        private const val HOURS_PER_WEEK = 168.0
        private const val TITLE_ARROW = " ➜ "

        private val ITEM_DETAIL_MARKERS = setOf(
            "Buy Instantly",
            "Sell Instantly",
            "Create Buy Order",
            "Create Sell Offer",
        )

        private val IGNORED_CONTROL_NAMES = setOf(
            "Search",
            "Sell Inventory Now",
            "Sell Sacks Now",
            "Close",
            "Manage Orders",
            "Bazaar History",
            "Bazaar Settings",
            "Go Back",
            "Direct Mode",
            "Advanced Mode",
            "Filter",
            "Next Page",
            "Previous Page",
            "View Graphs",
            "Instasell Ignore",
            "Claim All Coins",
        )

        private val BUY_PRICE_REGEX = Regex("""^Buy price:\s*(.+)$""", RegexOption.IGNORE_CASE)
        private val SELL_PRICE_REGEX = Regex("""^Sell price:\s*(.+)$""", RegexOption.IGNORE_CASE)
        private val PRICE_COINS_REGEX = Regex("""^([0-9,]+(?:\.[0-9]+)?)\s+coins$""", RegexOption.IGNORE_CASE)
        private val PRICE_PER_UNIT_REGEX = Regex("""^Price per unit:\s*([0-9,]+(?:\.[0-9]+)?)\s+coins$""", RegexOption.IGNORE_CASE)
        private val PAGE_PREFIX_REGEX = Regex("""^\(\d+/\d+\)\s*""")
        private val PAGE_SUFFIX_REGEX = Regex("""\s*\(\d+/\d+\)$""")
        private val OFFER_COUNT_REGEX = Regex("""^[0-9,]+(?:\.[0-9]+)?[kKmMbB]?\s+in\s+([0-9,]+(?:\.[0-9]+)?[kKmMbB]?)\s+offers?$""", RegexOption.IGNORE_CASE)
        private val ORDER_COUNT_REGEX = Regex("""^[0-9,]+(?:\.[0-9]+)?[kKmMbB]?\s+in\s+([0-9,]+(?:\.[0-9]+)?[kKmMbB]?)\s+orders?$""", RegexOption.IGNORE_CASE)
        private val INSTA_BUYS_7D_REGEX = Regex("""^([0-9,]+(?:\.[0-9]+)?[kKmMbB]?)\s+insta-buys\s+in\s+7d$""", RegexOption.IGNORE_CASE)
        private val INSTA_SELLS_7D_REGEX = Regex("""^([0-9,]+(?:\.[0-9]+)?[kKmMbB]?)\s+insta-sells\s+in\s+7d$""", RegexOption.IGNORE_CASE)
        private val BOOK_ENTRY_REGEX = Regex(
            """^-\s*([0-9,]+(?:\.[0-9]+)?)\s+coins\s+each(?:\s*\|\s*[0-9,]+(?:\.[0-9]+)?x\s+(?:in|from)\s+([0-9,]+(?:\.[0-9]+)?[kKmMbB]?)\s+(?:orders?|offers?))?$""",
            RegexOption.IGNORE_CASE,
        )
        private val APOSTROPHE_REGEX = Regex("['\u2019]")
        private val NON_ALNUM_REGEX = Regex("[^A-Z0-9]+")
        private val EDGE_UNDERSCORE_REGEX = Regex("^_+|_+$")

        fun normalizeItemId(displayName: String): String {
            val cleaned = displayName
                .trim()
                .replace(APOSTROPHE_REGEX, "")
                .uppercase(Locale.ROOT)
                .replace(NON_ALNUM_REGEX, "_")
                .replace(EDGE_UNDERSCORE_REGEX, "")
            return cleaned.ifEmpty { "UNKNOWN_ITEM" }
        }

        fun parseCompactNumber(raw: String): Double? {
            val trimmed = raw.trim().replace(",", "")
            if (trimmed.isEmpty()) return null
            val last = trimmed.last()
            val (numPart, multiplier) = when (last) {
                'k', 'K' -> trimmed.dropLast(1) to 1_000.0
                'm', 'M' -> trimmed.dropLast(1) to 1_000_000.0
                'b', 'B' -> trimmed.dropLast(1) to 1_000_000_000.0
                else -> trimmed to 1.0
            }
            val value = numPart.toDoubleOrNull() ?: return null
            val scaled = value * multiplier
            return if (scaled.isFinite()) scaled else null
        }

        fun isNonMarketScreen(title: String): Boolean {
            val trimmed = title.trim()
            val lower = trimmed.lowercase(Locale.ROOT)
            val strippedManage = PAGE_SUFFIX_REGEX
                .replace(PAGE_PREFIX_REGEX.replace(lower, ""), "")
                .trim()
            if (strippedManage == "co-op bazaar orders" ||
                strippedManage == "your bazaar orders" ||
                strippedManage == "bazaar orders"
            ) {
                return true
            }
            if (lower == "order options") return true
            if (lower == "confirm" || lower.startsWith("confirm ")) return true
            if (lower.startsWith("how many")) return true
            if (lower.startsWith("how much")) return true
            if (lower.startsWith("at what price")) return true
            if (lower.startsWith("are you sure")) return true
            if (trimmed.contains(TITLE_ARROW)) {
                val suffix = trimmed.substringAfterLast(TITLE_ARROW).trim().lowercase(Locale.ROOT)
                if (suffix == "settings" || suffix == "graphs" || suffix == "instant buy") {
                    return true
                }
            }
            return false
        }

        fun parseScreen(dump: ScreenCaptureDump): List<BazaarQuote> {
            if (isNonMarketScreen(dump.title)) {
                return emptyList()
            }
            val containerSlots = dump.slots.filter { !it.inPlayerInventory }
            if (containerSlots.isEmpty()) {
                return emptyList()
            }

            if (isItemDetailScreen(containerSlots)) {
                val quote = parseItemDetailScreen(dump.title, containerSlots)
                return listOfNotNull(quote)
            }

            return containerSlots.mapNotNull(::parseProductTile)
        }

        private fun isItemDetailScreen(containerSlots: List<CapturedSlot>): Boolean =
            containerSlots.count { it.displayName.trim() in ITEM_DETAIL_MARKERS } >= 2

        private fun parseItemDetailScreen(
            title: String,
            containerSlots: List<CapturedSlot>,
        ): BazaarQuote? {
            val buyInstantly = containerSlots.firstOrNull { it.displayName.trim() == "Buy Instantly" }
            val sellInstantly = containerSlots.firstOrNull { it.displayName.trim() == "Sell Instantly" }
            val createBuyOrder = containerSlots.firstOrNull { it.displayName.trim() == "Create Buy Order" }
            val createSellOffer = containerSlots.firstOrNull { it.displayName.trim() == "Create Sell Offer" }

            val centerSlot = containerSlots.firstOrNull { it.slotIndex == 13 }
            val titleSuffix = if (title.contains(TITLE_ARROW)) {
                title.substringAfterLast(TITLE_ARROW).trim()
            } else {
                title.trim()
            }
            val displayName = centerSlot?.displayName?.trim().orEmpty().ifEmpty { titleSuffix }
            if (displayName.isEmpty()) {
                return null
            }

            val topOffers = createSellOffer?.let { parseOrderBook(it.lore, "Top Offers:") }
            val topOrders = createBuyOrder?.let { parseOrderBook(it.lore, "Top Orders:") }

            val fallbackSellOffer = buyInstantly?.let { parsePricePerUnit(it.lore) }
            val fallbackBuyOrder = sellInstantly?.let { parsePricePerUnit(it.lore) }

            val sellOfferPrice = topOffers?.topPrice ?: fallbackSellOffer ?: 0.0
            val buyOrderPrice = topOrders?.topPrice ?: fallbackBuyOrder ?: 0.0

            val sellOrderCount = when {
                topOffers != null && topOffers.entryCount > 0 -> topOffers.totalOrderCount
                sellOfferPrice > 0.0 -> 1
                else -> 0
            }
            val buyOrderCount = when {
                topOrders != null && topOrders.entryCount > 0 -> topOrders.totalOrderCount
                buyOrderPrice > 0.0 -> 1
                else -> 0
            }

            return BazaarQuote(
                itemId = normalizeItemId(displayName),
                displayName = displayName,
                buyOrderPrice = buyOrderPrice,
                sellOfferPrice = sellOfferPrice,
                buyVolumePerHour = null,
                sellVolumePerHour = null,
                buyOrderCount = buyOrderCount,
                sellOrderCount = sellOrderCount,
            )
        }

        private data class ParsedOrderBook(
            val topPrice: Double?,
            val entryCount: Int,
            val totalOrderCount: Int,
        )

        private fun parseOrderBook(lore: List<String>, header: String): ParsedOrderBook {
            var inSection = false
            var topPrice: Double? = null
            var entryCount = 0
            var totalCount = 0

            for (rawLine in lore) {
                val line = rawLine.trim()
                if (line.equals(header, ignoreCase = true)) {
                    inSection = true
                    continue
                }
                if (!inSection) continue
                if (line.isEmpty()) break

                val match = BOOK_ENTRY_REGEX.matchEntire(line) ?: continue
                val price = parseCompactNumber(match.groupValues[1])
                if (price != null && topPrice == null) {
                    topPrice = price
                }
                entryCount++
                val countRaw = match.groupValues[2]
                if (countRaw.isNotEmpty()) {
                    val countVal = parseCompactNumber(countRaw)?.roundToInt() ?: 0
                    totalCount += countVal
                }
            }

            return ParsedOrderBook(
                topPrice = topPrice,
                entryCount = entryCount,
                totalOrderCount = totalCount,
            )
        }

        private fun parsePricePerUnit(lore: List<String>): Double? {
            for (rawLine in lore) {
                val match = PRICE_PER_UNIT_REGEX.matchEntire(rawLine.trim()) ?: continue
                return parseCompactNumber(match.groupValues[1])
            }
            return null
        }

        private fun parseProductTile(slot: CapturedSlot): BazaarQuote? {
            val displayName = slot.displayName.trim()
            if (displayName.isEmpty() || slot.lore.isEmpty()) return null
            if (slot.itemId == "minecraft:glass_pane" || slot.itemId.endsWith("_stained_glass_pane")) return null
            if (displayName in IGNORED_CONTROL_NAMES) return null

            val lines = slot.lore.map { it.trim() }
            if (lines.firstOrNull()?.equals("Category", ignoreCase = true) == true) return null
            if (lines.any { it.equals("Click to view products!", ignoreCase = true) }) return null
            if (lines.any { it.equals("Loading...", ignoreCase = true) }) return null

            var hasBuyPriceLine = false
            var hasSellPriceLine = false
            var sellOfferPrice = 0.0
            var buyOrderPrice = 0.0

            var advancedMode = false
            var parsedOfferCount: Int? = null
            var parsedOrderCount: Int? = null
            var sellVolumePerHour: Double? = null
            var buyVolumePerHour: Double? = null

            for (line in lines) {
                if (line.isEmpty()) continue

                BUY_PRICE_REGEX.matchEntire(line)?.let { match ->
                    hasBuyPriceLine = true
                    val rawVal = match.groupValues[1].trim()
                    sellOfferPrice = if (rawVal.equals("N/A", ignoreCase = true)) {
                        0.0
                    } else {
                        PRICE_COINS_REGEX.matchEntire(rawVal)
                            ?.let { parseCompactNumber(it.groupValues[1]) }
                            ?: 0.0
                    }
                    continue
                }

                SELL_PRICE_REGEX.matchEntire(line)?.let { match ->
                    hasSellPriceLine = true
                    val rawVal = match.groupValues[1].trim()
                    buyOrderPrice = if (rawVal.equals("N/A", ignoreCase = true)) {
                        0.0
                    } else {
                        PRICE_COINS_REGEX.matchEntire(rawVal)
                            ?.let { parseCompactNumber(it.groupValues[1]) }
                            ?: 0.0
                    }
                    continue
                }

                if (line.equals("No Offers!", ignoreCase = true)) {
                    advancedMode = true
                    parsedOfferCount = 0
                    continue
                }

                if (line.equals("No Orders!", ignoreCase = true)) {
                    advancedMode = true
                    parsedOrderCount = 0
                    continue
                }

                OFFER_COUNT_REGEX.matchEntire(line)?.let { match ->
                    advancedMode = true
                    parsedOfferCount = parseCompactNumber(match.groupValues[1])?.roundToInt()
                    continue
                }

                ORDER_COUNT_REGEX.matchEntire(line)?.let { match ->
                    advancedMode = true
                    parsedOrderCount = parseCompactNumber(match.groupValues[1])?.roundToInt()
                    continue
                }

                INSTA_BUYS_7D_REGEX.matchEntire(line)?.let { match ->
                    advancedMode = true
                    sellVolumePerHour = parseCompactNumber(match.groupValues[1])?.div(HOURS_PER_WEEK)
                    continue
                }

                INSTA_SELLS_7D_REGEX.matchEntire(line)?.let { match ->
                    advancedMode = true
                    buyVolumePerHour = parseCompactNumber(match.groupValues[1])?.div(HOURS_PER_WEEK)
                    continue
                }
            }

            if (!hasBuyPriceLine && !hasSellPriceLine) {
                return null
            }

            val sellOrderCount = if (advancedMode) {
                parsedOfferCount ?: if (sellOfferPrice > 0.0) 1 else 0
            } else {
                if (sellOfferPrice > 0.0) 1 else 0
            }
            val buyOrderCount = if (advancedMode) {
                parsedOrderCount ?: if (buyOrderPrice > 0.0) 1 else 0
            } else {
                if (buyOrderPrice > 0.0) 1 else 0
            }

            return BazaarQuote(
                itemId = normalizeItemId(displayName),
                displayName = displayName,
                buyOrderPrice = buyOrderPrice,
                sellOfferPrice = sellOfferPrice,
                buyVolumePerHour = buyVolumePerHour,
                sellVolumePerHour = sellVolumePerHour,
                buyOrderCount = buyOrderCount,
                sellOrderCount = sellOrderCount,
            )
        }

        private fun mergeQuote(existing: BazaarQuote?, incoming: BazaarQuote): BazaarQuote {
            if (existing == null) return incoming
            return incoming.copy(
                buyVolumePerHour = incoming.buyVolumePerHour ?: existing.buyVolumePerHour,
                sellVolumePerHour = incoming.sellVolumePerHour ?: existing.sellVolumePerHour,
                buyOrderQueueUnits = incoming.buyOrderQueueUnits ?: existing.buyOrderQueueUnits,
                sellOfferQueueUnits = incoming.sellOfferQueueUnits ?: existing.sellOfferQueueUnits,
                capturedAtEpochMs = if (incoming.capturedAtEpochMs > 0L) incoming.capturedAtEpochMs else existing.capturedAtEpochMs,
                secondBuyOrderPrice = incoming.secondBuyOrderPrice ?: existing.secondBuyOrderPrice,
                secondSellOfferPrice = incoming.secondSellOfferPrice ?: existing.secondSellOfferPrice,
                topBuyLevelUnits = incoming.topBuyLevelUnits ?: existing.topBuyLevelUnits,
                topSellLevelUnits = incoming.topSellLevelUnits ?: existing.topSellLevelUnits,
                topBuyLevelOrders = incoming.topBuyLevelOrders ?: existing.topBuyLevelOrders,
                topSellLevelOrders = incoming.topSellLevelOrders ?: existing.topSellLevelOrders,
                nearTopBuyOrders = incoming.nearTopBuyOrders ?: existing.nearTopBuyOrders,
                nearTopSellOrders = incoming.nearTopSellOrders ?: existing.nearTopSellOrders,
                nearTopBuyUnits = incoming.nearTopBuyUnits ?: existing.nearTopBuyUnits,
                nearTopSellUnits = incoming.nearTopSellUnits ?: existing.nearTopSellUnits,
            )
        }
    }

    override val sourceId: String = SOURCE_ID

    private val lock = Any()
    private val quotesById = LinkedHashMap<String, BazaarQuote>()
    private val snapshotRef = AtomicReference<MarketSnapshot?>(null)

    override fun latestSnapshot(): MarketSnapshot? = snapshotRef.get()

    override fun requestRefresh() {
        // Passive GUI ingestion: Stage 03 drives screen visits and calls ingest().
    }

    fun ingest(dump: ScreenCaptureDump): List<BazaarQuote> {
        val parsed = parseScreen(dump)
        if (parsed.isEmpty()) {
            return emptyList()
        }
        val capturedAtEpochMs = try {
            Instant.parse(dump.capturedAtUtc).toEpochMilli()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }

        synchronized(lock) {
            for (quote in parsed) {
                val stamped = quote.copy(capturedAtEpochMs = capturedAtEpochMs)
                quotesById[quote.itemId] = mergeQuote(quotesById[quote.itemId], stamped)
            }
            snapshotRef.set(
                MarketSnapshot(
                    sourceId = sourceId,
                    capturedAtEpochMs = capturedAtEpochMs,
                    quotes = quotesById.toMap(),
                )
            )
        }
        return parsed
    }

    fun clear() {
        synchronized(lock) {
            quotesById.clear()
            snapshotRef.set(null)
        }
    }
}
