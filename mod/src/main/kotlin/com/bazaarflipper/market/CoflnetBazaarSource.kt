package com.bazaarflipper.market

import com.bazaarflipper.config.ModConfig
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class CoflnetBazaarSource(
    private val configProvider: () -> ModConfig,
    private val onSnapshot: (MarketSnapshot) -> Unit = {},
    private val onLog: (level: String, message: String) -> Unit = { _, _ -> },
) : MarketSource {
    companion object {
        const val SOURCE_ID = "coflnet_bazaar"
        private const val HOURS_PER_WEEK = 168.0
        private const val REQUEST_TIMEOUT_SECONDS = 15L
        private const val TAG_REFRESH_INTERVAL_MS = 3_600_000L

        fun parseBazaarTags(json: String): List<String> {
            val element = JsonParser.parseString(json)
            val arr: JsonArray = when {
                element.isJsonArray -> element.asJsonArray
                element.isJsonObject && element.asJsonObject.has("tags") -> element.asJsonObject.getAsJsonArray("tags")
                else -> throw IllegalArgumentException("Unexpected Coflnet tags payload")
            }
            return arr.mapNotNull { el ->
                el.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
            }
        }

        /**
         * Coflnet `/api/bazaar/{itemTag}/snapshot` polarity:
         * - `buyPrice` / `buyOrders[0]` = top buy order (`BazaarQuote.buyOrderPrice`)
         * - `sellPrice` / `sellOrders[0]` = lowest sell offer (`BazaarQuote.sellOfferPrice`)
         */
        fun parseSnapshot(json: String, fallbackEpochMs: Long = System.currentTimeMillis()): Pair<BazaarQuote, Long> {
            val obj = JsonParser.parseString(json).asJsonObject
            val productId = obj.getStringOrNull("productId")
                ?: throw IllegalArgumentException("Coflnet snapshot missing 'productId'")

            val buyOrdersArr = obj.getAsJsonArray("buyOrders")
            val sellOrdersArr = obj.getAsJsonArray("sellOrders")
            val buyTop = orderLevel(buyOrdersArr, 0)
            val buySecond = orderLevel(buyOrdersArr, 1)
            val sellTop = orderLevel(sellOrdersArr, 0)
            val sellSecond = orderLevel(sellOrdersArr, 1)

            val buyOrderPrice = buyTop?.pricePerUnit?.takeIf { it > 0.0 } ?: (obj.getDoubleOrNull("buyPrice") ?: 0.0)
            val sellOfferPrice = sellTop?.pricePerUnit?.takeIf { it > 0.0 } ?: (obj.getDoubleOrNull("sellPrice") ?: 0.0)
            val (nearTopBuyOrders, nearTopBuyUnits) = nearTopStats(buyOrdersArr, buyTop?.pricePerUnit)
            val (nearTopSellOrders, nearTopSellUnits) = nearTopStats(sellOrdersArr, sellTop?.pricePerUnit)

            val buyMovingWeek = obj.getDoubleOrNull("buyMovingWeek")
            val sellMovingWeek = obj.getDoubleOrNull("sellMovingWeek")
            // Match Hypixel & GUI polarity:
            // buyMovingWeek = insta-buys (consumes sell offers -> sellVolumePerHour)
            // sellMovingWeek = insta-sells (fills buy orders -> buyVolumePerHour)
            val sellVolumePerHour = buyMovingWeek?.div(HOURS_PER_WEEK)
            val buyVolumePerHour = sellMovingWeek?.div(HOURS_PER_WEEK)

            val buyOrderCount = obj.getIntOrNull("buyOrdersCount") ?: 0
            val sellOrderCount = obj.getIntOrNull("sellOrdersCount") ?: 0
            val sellOfferQueueUnits = obj.getLongOrNull("buyVolume")
                ?: sumOrderAmount(sellOrdersArr)
            val buyOrderQueueUnits = obj.getLongOrNull("sellVolume")
                ?: sumOrderAmount(buyOrdersArr)

            val tsEpochMs = obj.getStringOrNull("timeStamp")?.let { raw ->
                runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            } ?: fallbackEpochMs

            val resolved = BazaarCatalogResolver.resolve(productId)
            val canonicalId = resolved?.itemId ?: productId
            val canonicalName = resolved?.displayName ?: HypixelBazaarApiSource.formatDisplayName(productId)

            val quote = BazaarQuote(
                itemId = canonicalId,
                displayName = canonicalName,
                buyOrderPrice = buyOrderPrice,
                sellOfferPrice = sellOfferPrice,
                buyVolumePerHour = buyVolumePerHour,
                sellVolumePerHour = sellVolumePerHour,
                buyOrderCount = buyOrderCount,
                sellOrderCount = sellOrderCount,
                buyOrderQueueUnits = buyOrderQueueUnits,
                sellOfferQueueUnits = sellOfferQueueUnits,
                capturedAtEpochMs = tsEpochMs,
                secondBuyOrderPrice = buySecond?.pricePerUnit?.takeIf { it > 0.0 },
                secondSellOfferPrice = sellSecond?.pricePerUnit?.takeIf { it > 0.0 },
                topBuyLevelUnits = buyTop?.amount?.takeIf { it >= 0L },
                topSellLevelUnits = sellTop?.amount?.takeIf { it >= 0L },
                topBuyLevelOrders = buyTop?.orders?.takeIf { it >= 0 },
                topSellLevelOrders = sellTop?.orders?.takeIf { it >= 0 },
                nearTopBuyOrders = nearTopBuyOrders,
                nearTopSellOrders = nearTopSellOrders,
                nearTopBuyUnits = nearTopBuyUnits,
                nearTopSellUnits = nearTopSellUnits,
                buyMovingWeek = buyMovingWeek,
                sellMovingWeek = sellMovingWeek,
                rawProductId = productId,
            )
            return quote to tsEpochMs
        }

        private data class OrderLevel(
            val pricePerUnit: Double?,
            val amount: Long?,
            val orders: Int?,
        )

        private fun orderLevel(orders: JsonArray?, index: Int): OrderLevel? {
            if (orders == null || orders.size() <= index) return null
            val el = orders[index]
            if (!el.isJsonObject) return null
            val o = el.asJsonObject
            return OrderLevel(
                pricePerUnit = o.getDoubleOrNull("pricePerUnit"),
                amount = o.getLongOrNull("amount"),
                orders = o.getIntOrNull("orders"),
            )
        }

        private fun nearTopStats(orders: JsonArray?, topPrice: Double?): Pair<Int?, Long?> {
            if (orders == null || orders.isEmpty || topPrice == null || !topPrice.isFinite() || topPrice <= 0.0) {
                return null to null
            }
            var totalOrders = 0
            var totalUnits = 0L
            var sawAny = false
            for (el in orders) {
                if (!el.isJsonObject) continue
                val o = el.asJsonObject
                val price = o.getDoubleOrNull("pricePerUnit") ?: continue
                if (price <= 0.0 || kotlin.math.abs(price - topPrice) / topPrice > 0.01) continue
                totalOrders += (o.getIntOrNull("orders") ?: 1).coerceAtLeast(0)
                totalUnits += (o.getLongOrNull("amount") ?: 0L).coerceAtLeast(0L)
                sawAny = true
            }
            return if (sawAny) totalOrders to totalUnits else null to null
        }

        private fun sumOrderAmount(orders: JsonArray?): Long? {
            if (orders == null || orders.isEmpty) return null
            var total = 0L
            var sawAny = false
            for (el in orders) {
                if (!el.isJsonObject) continue
                val amt = el.asJsonObject.getLongOrNull("amount") ?: continue
                if (amt >= 0L) {
                    total += amt
                    sawAny = true
                }
            }
            return if (sawAny) total else null
        }

        private fun JsonObject.getLongOrNull(key: String): Long? =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asLong }.getOrNull() }

        private fun JsonObject.getStringOrNull(key: String): String? =
            get(key)?.takeIf { it.isJsonPrimitive }?.asString

        private fun JsonObject.getDoubleOrNull(key: String): Double? =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() }

        private fun JsonObject.getIntOrNull(key: String): Int? =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }
    }

    override val sourceId: String = SOURCE_ID

    private val lock = Any()
    private val quotesById = LinkedHashMap<String, BazaarQuote>()
    private val snapshotRef = AtomicReference<MarketSnapshot?>(null)
    private val refreshInFlight = AtomicBoolean(false)

    // Standard verified TLS HttpClient — never disables certificate validation.
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    private var scheduler: ScheduledExecutorService? = null
    private var cachedTags: List<String> = emptyList()
    private var lastTagsRefreshMs: Long = 0L
    private var nextBatchIndex: Int = 0

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var lastSuccessEpochMs: Long = 0L
        private set

    override fun latestSnapshot(): MarketSnapshot? = snapshotRef.get()

    fun start() {
        if (scheduler != null) return
        val intervalSec = configProvider().coflnetPollIntervalSec.coerceAtLeast(10).toLong()
        val exec = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "bzflip-coflnet-rest").apply { isDaemon = true }
        }
        scheduler = exec
        exec.scheduleAtFixedRate({ pollBatch() }, 1L, intervalSec, TimeUnit.SECONDS)
        onLog("INFO", "Started Coflnet REST poller (interval=${intervalSec}s)")
    }

    fun stop() {
        scheduler?.shutdownNow()
        scheduler = null
    }

    override fun requestRefresh() {
        val exec = scheduler
        if (exec != null && !exec.isShutdown) {
            exec.execute { pollBatch() }
        } else {
            val worker = Thread({ pollBatch() }, "bzflip-coflnet-refresh").apply { isDaemon = true }
            worker.start()
        }
    }

    fun upsertQuote(quote: BazaarQuote, timestampEpochMs: Long = System.currentTimeMillis()) {
        val snap = synchronized(lock) {
            quotesById[quote.itemId] = quote
            MarketSnapshot(
                sourceId = sourceId,
                capturedAtEpochMs = timestampEpochMs,
                quotes = quotesById.toMap(),
            ).also { snapshotRef.set(it) }
        }
        onSnapshot(snap)
    }

    private fun pollBatch() {
        if (!refreshInFlight.compareAndSet(false, true)) return
        try {
            val cfg = configProvider()
            val baseUrl = cfg.coflnetApiBaseUrl.trimEnd('/')
            val now = System.currentTimeMillis()
            val token = cfg.coflnetSessionToken.trim()

            if (cachedTags.isEmpty() || now - lastTagsRefreshMs >= TAG_REFRESH_INTERVAL_MS) {
                val tagsBody = fetchString("$baseUrl/api/items/bazaar/tags", token)
                cachedTags = parseBazaarTags(tagsBody)
                lastTagsRefreshMs = now
                nextBatchIndex = 0
                onLog("INFO", "Loaded ${cachedTags.size} Coflnet Bazaar tags")
            }

            if (cachedTags.isEmpty()) return
            val batchSize = cfg.coflnetBatchSize.coerceIn(1, cachedTags.size)
            val updates = ArrayList<Pair<BazaarQuote, Long>>(batchSize)
            var idx = nextBatchIndex
            repeat(batchSize) {
                val tag = cachedTags[idx % cachedTags.size]
                idx = (idx + 1) % cachedTags.size
                try {
                    val encodedTag = URLEncoder.encode(tag, StandardCharsets.UTF_8).replace("+", "%20")
                    val body = fetchString("$baseUrl/api/bazaar/$encodedTag/snapshot", token)
                    updates.add(parseSnapshot(body))
                } catch (ex: Exception) {
                    onLog("DEBUG", "Coflnet snapshot skipped for $tag: ${ex.message}")
                }
            }
            nextBatchIndex = idx

            if (updates.isNotEmpty()) {
                val latestTs = updates.maxOf { it.second }
                val snap = synchronized(lock) {
                    for ((q, ts) in updates) {
                        quotesById[q.itemId] = if (q.capturedAtEpochMs > 0L) q else q.copy(capturedAtEpochMs = ts)
                    }
                    MarketSnapshot(
                        sourceId = sourceId,
                        capturedAtEpochMs = latestTs,
                        quotes = quotesById.toMap(),
                    ).also { snapshotRef.set(it) }
                }
                lastSuccessEpochMs = System.currentTimeMillis()
                lastError = null
                onLog("DEBUG", "Coflnet REST updated ${updates.size} snapshots (cached=${snap.quotes.size}/${cachedTags.size})")
                onSnapshot(snap)
            }
        } catch (ex: Exception) {
            lastError = ex.message ?: ex.javaClass.simpleName
            onLog("WARN", "Coflnet REST poll failed: $lastError")
        } finally {
            refreshInFlight.set(false)
        }
    }

    private fun fetchString(url: String, bearerToken: String): String {
        val reqBuilder = HttpRequest.newBuilder(URI.create(url))
            .GET()
            .timeout(Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
            .header("Accept", "application/json")
        if (bearerToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
        }
        val response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            throw IllegalStateException("HTTP ${response.statusCode()} for $url")
        }
        return response.body()
    }
}
