package com.bazaarflipper.market

import com.bazaarflipper.config.ModConfig
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min

data class AuctionListing(
    val uuid: String,
    val itemName: String,
    val tier: String,
    val category: String,
    val bin: Boolean,
    val price: Long,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val claimed: Boolean,
    val itemLore: String,
)

data class EndedAuctionSale(
    val auctionId: String,
    val seller: String,
    val buyer: String,
    val timestampEpochMs: Long,
    val price: Long,
    val bin: Boolean,
)

data class AuctionSnapshot(
    val capturedAtEpochMs: Long,
    val totalAuctions: Int,
    val totalPages: Int,
    val pagesFetched: Int,
    val listings: List<AuctionListing>,
    val recentEndedSales: List<EndedAuctionSale>,
) {
    fun lowestBinByItemName(): Map<String, Long> {
        val lowest = LinkedHashMap<String, Long>()
        for (listing in listings) {
            if (!listing.bin || listing.claimed || listing.price <= 0L) continue
            val key = listing.itemName.trim()
            if (key.isEmpty()) continue
            val current = lowest[key]
            if (current == null || listing.price < current) {
                lowest[key] = listing.price
            }
        }
        return lowest
    }
}

data class ParsedAuctionPage(
    val page: Int,
    val totalPages: Int,
    val totalAuctions: Int,
    val lastUpdatedEpochMs: Long,
    val auctions: List<AuctionListing>,
)

class HypixelAuctionApiSource(
    private val configProvider: () -> ModConfig,
    private val onSnapshot: (AuctionSnapshot) -> Unit = {},
    private val onLog: (level: String, message: String) -> Unit = { _, _ -> },
) {
    companion object {
        private const val REQUEST_TIMEOUT_SECONDS = 15L

        fun parseAuctionsPage(
            json: String,
            fallbackEpochMs: Long = System.currentTimeMillis(),
        ): ParsedAuctionPage {
            val root = JsonParser.parseString(json).asJsonObject
            if (root.has("success") && !root.get("success").asBoolean) {
                val cause = root.get("cause")?.takeIf { !it.isJsonNull }?.asString ?: "unknown"
                throw IllegalArgumentException("Hypixel Auctions API returned success=false: $cause")
            }

            val page = root.getIntOrNull("page") ?: 0
            val totalPages = root.getIntOrNull("totalPages") ?: 1
            val totalAuctions = root.getIntOrNull("totalAuctions") ?: 0
            val lastUpdated = root.getLongOrNull("lastUpdated") ?: fallbackEpochMs
            val arr = root.getAsJsonArray("auctions")

            val listings = ArrayList<AuctionListing>(arr?.size() ?: 0)
            if (arr != null) {
                for (el in arr) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    val bin = obj.getBooleanOrNull("bin") ?: false
                    val startingBid = obj.getLongOrNull("starting_bid") ?: 0L
                    val highestBid = obj.getLongOrNull("highest_bid_amount") ?: 0L
                    val effectivePrice = if (bin) startingBid else max(highestBid, startingBid)
                    listings.add(
                        AuctionListing(
                            uuid = obj.getStringOrNull("uuid") ?: "",
                            itemName = obj.getStringOrNull("item_name") ?: "",
                            tier = obj.getStringOrNull("tier") ?: "",
                            category = obj.getStringOrNull("category") ?: "",
                            bin = bin,
                            price = effectivePrice,
                            startEpochMs = obj.getLongOrNull("start") ?: 0L,
                            endEpochMs = obj.getLongOrNull("end") ?: 0L,
                            claimed = obj.getBooleanOrNull("claimed") ?: false,
                            itemLore = obj.getStringOrNull("item_lore") ?: "",
                        )
                    )
                }
            }

            return ParsedAuctionPage(
                page = page,
                totalPages = totalPages,
                totalAuctions = totalAuctions,
                lastUpdatedEpochMs = lastUpdated,
                auctions = listings,
            )
        }

        fun parseEndedAuctions(json: String): List<EndedAuctionSale> {
            val root = JsonParser.parseString(json).asJsonObject
            if (root.has("success") && !root.get("success").asBoolean) {
                val cause = root.get("cause")?.takeIf { !it.isJsonNull }?.asString ?: "unknown"
                throw IllegalArgumentException("Hypixel Ended Auctions API returned success=false: $cause")
            }

            val arr = root.getAsJsonArray("auctions") ?: return emptyList()
            val ended = ArrayList<EndedAuctionSale>(arr.size())
            for (el in arr) {
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                ended.add(
                    EndedAuctionSale(
                        auctionId = obj.getStringOrNull("auction_id") ?: "",
                        seller = obj.getStringOrNull("seller") ?: "",
                        buyer = obj.getStringOrNull("buyer") ?: "",
                        timestampEpochMs = obj.getLongOrNull("timestamp") ?: 0L,
                        price = obj.getLongOrNull("price") ?: 0L,
                        bin = obj.getBooleanOrNull("bin") ?: false,
                    )
                )
            }
            return ended
        }

        private fun JsonObject.getStringOrNull(key: String): String? =
            get(key)?.takeIf { it.isJsonPrimitive }?.asString

        private fun JsonObject.getIntOrNull(key: String): Int? =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

        private fun JsonObject.getLongOrNull(key: String): Long? =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asLong }.getOrNull() }

        private fun JsonObject.getBooleanOrNull(key: String): Boolean? =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() }
    }

    private val snapshotRef = AtomicReference<AuctionSnapshot?>(null)
    private val refreshInFlight = AtomicBoolean(false)

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var lastSuccessEpochMs: Long = 0L
        private set

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    private var scheduler: ScheduledExecutorService? = null

    fun latestSnapshot(): AuctionSnapshot? = snapshotRef.get()

    fun start() {
        if (scheduler != null) return
        val intervalSec = configProvider().auctionApiPollIntervalSec.coerceAtLeast(15).toLong()
        val exec = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "bzflip-auction-api").apply { isDaemon = true }
        }
        scheduler = exec
        exec.scheduleAtFixedRate(
            { pollInternal() },
            2L,
            intervalSec,
            TimeUnit.SECONDS,
        )
        onLog("INFO", "Started Auction House API poller (interval=${intervalSec}s)")
    }

    fun stop() {
        scheduler?.shutdownNow()
        scheduler = null
    }

    fun requestRefresh() {
        val exec = scheduler
        if (exec != null && !exec.isShutdown) {
            exec.execute { pollInternal() }
        } else {
            val worker = Thread({ pollInternal() }, "bzflip-auction-refresh").apply { isDaemon = true }
            worker.start()
        }
    }

    private fun pollInternal() {
        val cfg = configProvider()
        if (!cfg.auctionApiEnabled) return
        if (!refreshInFlight.compareAndSet(false, true)) return

        try {
            val baseUrl = cfg.apiBaseUrl.trimEnd('/')
            val maxPages = cfg.auctionMaxPagesPerPoll.coerceAtLeast(1)

            val firstBody = fetchString("$baseUrl/v2/skyblock/auctions?page=0", cfg.apiKey)
            val firstPage = parseAuctionsPage(firstBody)
            val allListings = ArrayList<AuctionListing>(firstPage.auctions.size * min(firstPage.totalPages, maxPages).coerceAtLeast(1))
            allListings.addAll(firstPage.auctions)

            val pagesToFetch = min(firstPage.totalPages, maxPages)
            var fetched = 1
            for (pageIndex in 1 until pagesToFetch) {
                try {
                    val body = fetchString("$baseUrl/v2/skyblock/auctions?page=$pageIndex", cfg.apiKey)
                    val parsed = parseAuctionsPage(body)
                    allListings.addAll(parsed.auctions)
                    fetched++
                } catch (ex: Exception) {
                    onLog("WARN", "Auction API page $pageIndex failed: ${ex.message}")
                    break
                }
            }

            val endedSales = try {
                val endedBody = fetchString("$baseUrl/v2/skyblock/auctions_ended", cfg.apiKey)
                parseEndedAuctions(endedBody)
            } catch (ex: Exception) {
                onLog("WARN", "Ended Auctions API failed: ${ex.message}")
                snapshotRef.get()?.recentEndedSales.orEmpty()
            }

            val snapshot = AuctionSnapshot(
                capturedAtEpochMs = firstPage.lastUpdatedEpochMs,
                totalAuctions = firstPage.totalAuctions,
                totalPages = firstPage.totalPages,
                pagesFetched = fetched,
                listings = allListings,
                recentEndedSales = endedSales,
            )
            snapshotRef.set(snapshot)
            lastSuccessEpochMs = System.currentTimeMillis()
            lastError = null
            onLog(
                "DEBUG",
                "Auction API synced ${snapshot.listings.size} listings ($fetched/${snapshot.totalPages} pages), ${endedSales.size} ended",
            )
            onSnapshot(snapshot)
        } catch (ex: Exception) {
            lastError = ex.message ?: ex.javaClass.simpleName
            onLog("WARN", "Auction API poll failed: $lastError")
        } finally {
            refreshInFlight.set(false)
        }
    }

    private fun fetchString(url: String, apiKey: String): String {
        val reqBuilder = HttpRequest.newBuilder(URI.create(url))
            .GET()
            .timeout(Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
            .header("Accept", "application/json")
        if (apiKey.isNotBlank()) {
            reqBuilder.header("API-Key", apiKey.trim())
        }
        val response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            throw IllegalStateException("HTTP ${response.statusCode()} for $url")
        }
        return response.body()
    }
}
