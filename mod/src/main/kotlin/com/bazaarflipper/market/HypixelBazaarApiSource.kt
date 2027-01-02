package com.bazaarflipper.market

import com.bazaarflipper.config.ModConfig
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max

class HypixelBazaarApiSource(
    private val configProvider: () -> ModConfig,
    private val onSnapshot: (MarketSnapshot) -> Unit = {},
    private val onLog: (level: String, message: String) -> Unit = { _, _ -> },
) : MarketSource {
    companion object {
        const val SOURCE_ID = "hypixel_bazaar_api"
        private const val HOURS_PER_WEEK = 168.0
        private const val REQUEST_TIMEOUT_SECONDS = 15L
        private const val MIN_POLL_INTERVAL_MS = 10_000L
        private const val STALE_REFRESH_BACKOFF_MS = 5_000L
        private const val ALIGNMENT_BUFFER_MS = 1_000L
        private const val MAX_CADENCE_OVERSHOOT_MS = 10_000L
        private const val FAST_ALIGN_MAX_CONFIG_MS = 25_000L
        private val S_MAXAGE_REGEX = Regex("""s-maxage\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
        private val MAXAGE_REGEX = Regex("""max-age\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)

        fun computeNextPollEpochMs(
            nowMs: Long,
            lastUpdatedMs: Long,
            previousLastUpdatedMs: Long,
            cacheControlHeader: String?,
            ageHeader: String?,
            minIntervalMs: Long = MIN_POLL_INTERVAL_MS,
            configuredIntervalMs: Long = 15_000L,
        ): Long {
            val safeMin = minIntervalMs.coerceAtLeast(MIN_POLL_INTERVAL_MS)
            val baseIntervalMs = configuredIntervalMs.coerceAtLeast(safeMin)
            val unchanged = previousLastUpdatedMs > 0L && lastUpdatedMs > 0L && lastUpdatedMs <= previousLastUpdatedMs

            if (baseIntervalMs > FAST_ALIGN_MAX_CONFIG_MS) {
                val slowDelayMs = if (unchanged) baseIntervalMs + STALE_REFRESH_BACKOFF_MS else baseIntervalMs
                return nowMs + slowDelayMs
            }

            val alignmentCapMs = max(baseIntervalMs + MAX_CADENCE_OVERSHOOT_MS, FAST_ALIGN_MAX_CONFIG_MS)
            val ageSec = ageHeader?.trim()?.toLongOrNull()?.coerceAtLeast(0L)
            val sMaxAgeSec = cacheControlHeader?.let { S_MAXAGE_REGEX.find(it)?.groupValues?.get(1)?.toLongOrNull() }
                ?.takeIf { it > 0L }
            val maxAgeSec = cacheControlHeader?.let { MAXAGE_REGEX.find(it)?.groupValues?.get(1)?.toLongOrNull() }
                ?.takeIf { it > 0L }
            val effectiveMaxAgeSec = listOfNotNull(sMaxAgeSec, maxAgeSec).minOrNull()
            val cacheTtlMs = effectiveMaxAgeSec?.let { maxAge ->
                val ttlMs = (maxAge - (ageSec ?: 0L)).coerceAtLeast(0L) * 1_000L + ALIGNMENT_BUFFER_MS
                val withBackoff = if (unchanged) ttlMs + STALE_REFRESH_BACKOFF_MS else ttlMs
                withBackoff.takeIf { it <= alignmentCapMs }?.coerceIn(safeMin, alignmentCapMs)
            }

            val observedCadenceDelayMs = if (!unchanged && previousLastUpdatedMs > 0L && lastUpdatedMs > previousLastUpdatedMs) {
                val deltaMs = lastUpdatedMs - previousLastUpdatedMs
                if (deltaMs in safeMin..alignmentCapMs) {
                    val snapshotAgeMs = when {
                        ageSec != null && ageSec * 1_000L <= deltaMs -> ageSec * 1_000L
                        nowMs >= lastUpdatedMs && (nowMs - lastUpdatedMs) <= deltaMs -> nowMs - lastUpdatedMs
                        else -> 0L
                    }
                    (deltaMs - snapshotAgeMs + ALIGNMENT_BUFFER_MS).coerceIn(safeMin, alignmentCapMs)
                } else {
                    null
                }
            } else {
                null
            }

            val chosenDelayMs = when {
                cacheTtlMs != null && observedCadenceDelayMs != null -> minOf(cacheTtlMs, observedCadenceDelayMs)
                observedCadenceDelayMs != null -> observedCadenceDelayMs
                cacheTtlMs != null -> cacheTtlMs
                unchanged -> (baseIntervalMs + STALE_REFRESH_BACKOFF_MS).coerceIn(safeMin, alignmentCapMs)
                else -> baseIntervalMs.coerceIn(safeMin, alignmentCapMs)
            }
            return nowMs + chosenDelayMs
        }

        fun parseBazaarResponse(
            json: String,
            fallbackEpochMs: Long = System.currentTimeMillis(),
        ): MarketSnapshot {
            val root = JsonParser.parseString(json).asJsonObject
            if (root.has("success") && !root.get("success").asBoolean) {
                val cause = root.get("cause")?.takeIf { !it.isJsonNull }?.asString ?: "unknown"
                throw IllegalArgumentException("Hypixel Bazaar API returned success=false: $cause")
            }

            val lastUpdated = root.getLongOrNull("lastUpdated") ?: fallbackEpochMs
            val productsObj = root.getAsJsonObject("products")
                ?: throw IllegalArgumentException("Hypixel Bazaar API response missing 'products' object")

            val quotes = LinkedHashMap<String, BazaarQuote>(productsObj.size())
            for ((productId, element) in productsObj.entrySet()) {
                if (!element.isJsonObject) continue
                val productObj = element.asJsonObject
                val quickStatus = productObj.getAsJsonObject("quick_status") ?: continue

                val buySummary = productObj.getAsJsonArray("buy_summary")
                val sellSummary = productObj.getAsJsonArray("sell_summary")
                val buySummaryTop = summaryLevel(buySummary, 0)
                val buySummarySecond = summaryLevel(buySummary, 1)
                val sellSummaryTop = summaryLevel(sellSummary, 0)
                val sellSummarySecond = summaryLevel(sellSummary, 1)
                val sellOfferLevels = parseLevels(buySummary)
                val buyOrderLevels = parseLevels(sellSummary)

                val quickBuyPrice = quickStatus.getDoubleOrNull("buyPrice") ?: 0.0
                val quickSellPrice = quickStatus.getDoubleOrNull("sellPrice") ?: 0.0

                val sellOfferPrice = buySummaryTop?.pricePerUnit?.takeIf { it > 0.0 } ?: quickBuyPrice
                val buyOrderPrice = sellSummaryTop?.pricePerUnit?.takeIf { it > 0.0 } ?: quickSellPrice
                val (nearTopSellOrders, nearTopSellUnits) = nearTopStats(buySummary, buySummaryTop?.pricePerUnit)
                val (nearTopBuyOrders, nearTopBuyUnits) = nearTopStats(sellSummary, sellSummaryTop?.pricePerUnit)

                val buyMovingWeek = quickStatus.getDoubleOrNull("buyMovingWeek")
                val sellMovingWeek = quickStatus.getDoubleOrNull("sellMovingWeek")

                val sellVolumePerHour = buyMovingWeek?.div(HOURS_PER_WEEK)
                val buyVolumePerHour = sellMovingWeek?.div(HOURS_PER_WEEK)

                val sellOrderCount = quickStatus.getIntOrNull("buyOrders") ?: 0
                val buyOrderCount = quickStatus.getIntOrNull("sellOrders") ?: 0
                val sellOfferQueueUnits = quickStatus.getLongOrNull("buyVolume")
                    ?: sumSummaryAmount(buySummary)
                val buyOrderQueueUnits = quickStatus.getLongOrNull("sellVolume")
                    ?: sumSummaryAmount(sellSummary)

                val resolved = BazaarCatalogResolver.resolve(productId)
                val canonicalId = resolved?.itemId ?: productId
                val canonicalName = resolved?.displayName ?: formatDisplayName(productId)

                quotes[canonicalId] = BazaarQuote(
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
                    capturedAtEpochMs = lastUpdated,
                    secondBuyOrderPrice = sellSummarySecond?.pricePerUnit?.takeIf { it > 0.0 },
                    secondSellOfferPrice = buySummarySecond?.pricePerUnit?.takeIf { it > 0.0 },
                    topBuyLevelUnits = sellSummaryTop?.amount?.takeIf { it >= 0L },
                    topSellLevelUnits = buySummaryTop?.amount?.takeIf { it >= 0L },
                    topBuyLevelOrders = sellSummaryTop?.orders?.takeIf { it >= 0 },
                    topSellLevelOrders = buySummaryTop?.orders?.takeIf { it >= 0 },
                    nearTopBuyOrders = nearTopBuyOrders,
                    nearTopSellOrders = nearTopSellOrders,
                    nearTopBuyUnits = nearTopBuyUnits,
                    nearTopSellUnits = nearTopSellUnits,
                    buyOrderLevels = buyOrderLevels,
                    sellOfferLevels = sellOfferLevels,
                    buyMovingWeek = buyMovingWeek,
                    sellMovingWeek = sellMovingWeek,
                    rawProductId = productId,
                )
            }

            return MarketSnapshot(
                sourceId = SOURCE_ID,
                capturedAtEpochMs = lastUpdated,
                quotes = quotes,
                apiLastUpdatedEpochMs = lastUpdated,
            )
        }

        internal fun formatDisplayName(productId: String): String =
            productId.split('_')
                .filter { it.isNotEmpty() }
                .joinToString(" ") { part ->
                    part.lowercase(Locale.ROOT).replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                    }
                }

        private data class SummaryLevel(
            val pricePerUnit: Double?,
            val amount: Long?,
            val orders: Int?,
        )

        private fun summaryLevel(summary: JsonArray?, index: Int): SummaryLevel? {
            if (summary == null || summary.size() <= index) return null
            val el = summary[index]
            if (!el.isJsonObject) return null
            val obj = el.asJsonObject
            return SummaryLevel(
                pricePerUnit = obj.getDoubleOrNull("pricePerUnit"),
                amount = obj.getLongOrNull("amount"),
                orders = obj.getIntOrNull("orders"),
            )
        }

        private fun parseLevels(summary: JsonArray?): List<OrderBookLevel> {
            if (summary == null || summary.isEmpty) return emptyList()
            val out = ArrayList<OrderBookLevel>(summary.size())
            for (el in summary) {
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                val price = obj.getDoubleOrNull("pricePerUnit") ?: continue
                if (!price.isFinite() || price <= 0.0) continue
                val amount = (obj.getLongOrNull("amount") ?: 0L).coerceAtLeast(0L)
                val orders = (obj.getIntOrNull("orders") ?: 1).coerceAtLeast(0)
                out.add(OrderBookLevel(pricePerUnit = price, amount = amount, orders = orders))
            }
            return out
        }

        private fun nearTopStats(summary: JsonArray?, topPrice: Double?): Pair<Int?, Long?> {
            if (summary == null || summary.isEmpty || topPrice == null || !topPrice.isFinite() || topPrice <= 0.0) {
                return null to null
            }
            var totalOrders = 0
            var totalUnits = 0L
            var sawAny = false
            for (el in summary) {
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                val price = obj.getDoubleOrNull("pricePerUnit") ?: continue
                if (price <= 0.0 || kotlin.math.abs(price - topPrice) / topPrice > 0.01) continue
                totalOrders += (obj.getIntOrNull("orders") ?: 1).coerceAtLeast(0)
                totalUnits += (obj.getLongOrNull("amount") ?: 0L).coerceAtLeast(0L)
                sawAny = true
            }
            return if (sawAny) totalOrders to totalUnits else null to null
        }

        private fun sumSummaryAmount(summary: JsonArray?): Long? {
            if (summary == null || summary.isEmpty) return null
            var total = 0L
            var sawAny = false
            for (el in summary) {
                if (!el.isJsonObject) continue
                val amt = el.asJsonObject.getLongOrNull("amount") ?: continue
                if (amt >= 0L) {
                    total += amt
                    sawAny = true
                }
            }
            return if (sawAny) total else null
        }

        private fun JsonObject.getDoubleOrNull(key: String): Double? =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() }

        private fun JsonObject.getIntOrNull(key: String): Int? =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

        private fun JsonObject.getLongOrNull(key: String): Long? =
            get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asLong }.getOrNull() }
    }

    override val sourceId: String = SOURCE_ID

    private val snapshotRef = AtomicReference<MarketSnapshot?>(null)
    private val refreshInFlight = AtomicBoolean(false)

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var lastSuccessEpochMs: Long = 0L
        private set

    @Volatile
    var nextApiPollEpochMs: Long = 0L
        private set

    @Volatile
    private var previousLastUpdatedMs: Long = 0L

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    private var scheduler: ScheduledExecutorService? = null
    @Volatile
    private var nextPollFuture: ScheduledFuture<*>? = null

    override fun latestSnapshot(): MarketSnapshot? = snapshotRef.get()

    fun secondsUntilNextApiSync(nowMs: Long = System.currentTimeMillis()): Int {
        val target = nextApiPollEpochMs
        if (target <= 0L) return 0
        return (((target - nowMs).coerceAtLeast(0L) + 999L) / 1_000L).toInt()
    }

    fun start() {
        if (scheduler != null) return
        val intervalSec = configProvider().bazaarApiPollIntervalSec.coerceAtLeast(10).toLong()
        val exec = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "bzflip-bazaar-api").apply { isDaemon = true }
        }
        scheduler = exec
        scheduleNextPoll(0L)
        onLog("INFO", "Started API-aligned Bazaar API poller (base interval=${intervalSec}s)")
    }

    fun stop() {
        nextPollFuture?.cancel(false)
        nextPollFuture = null
        scheduler?.shutdownNow()
        scheduler = null
    }

    override fun requestRefresh() {
        val exec = scheduler
        if (exec != null && !exec.isShutdown) {
            nextPollFuture?.cancel(false)
            exec.execute { pollInternal() }
        } else {
            pollInternal()
        }
    }

    private fun scheduleNextPoll(delayMs: Long) {
        val exec = scheduler ?: return
        if (exec.isShutdown) return
        val safeDelay = delayMs.coerceAtLeast(0L)
        nextPollFuture?.cancel(false)
        nextPollFuture = exec.schedule({ pollInternal() }, safeDelay, TimeUnit.MILLISECONDS)
    }

    private fun pollInternal() {
        if (!refreshInFlight.compareAndSet(false, true)) return
        val cfg = configProvider()
        val configuredIntervalMs = cfg.bazaarApiPollIntervalSec.coerceAtLeast(10).toLong() * 1_000L
        val baseUrl = cfg.apiBaseUrl.trimEnd('/')
        val uri = try {
            URI.create("$baseUrl/v2/skyblock/bazaar")
        } catch (ex: Exception) {
            lastError = "Invalid apiBaseUrl: ${ex.message}"
            onLog("WARN", lastError!!)
            refreshInFlight.set(false)
            scheduleNextPoll(max(15_000L, configuredIntervalMs))
            return
        }

        val reqBuilder = HttpRequest.newBuilder(uri)
            .GET()
            .timeout(Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
            .header("Accept", "application/json")
        if (cfg.apiKey.isNotBlank()) {
            reqBuilder.header("API-Key", cfg.apiKey.trim())
        }

        httpClient.sendAsync(reqBuilder.build(), HttpResponse.BodyHandlers.ofString())
            .whenComplete { response, error ->
                var nextDelayMs = max(15_000L, configuredIntervalMs)
                try {
                    if (error != null) {
                        lastError = error.message ?: error.javaClass.simpleName
                        onLog("WARN", "Bazaar API poll failed: $lastError")
                        return@whenComplete
                    }
                    if (response.statusCode() !in 200..299) {
                        lastError = "HTTP ${response.statusCode()}"
                        onLog("WARN", "Bazaar API poll returned $lastError")
                        return@whenComplete
                    }
                    val nowMs = System.currentTimeMillis()
                    val parsed = parseBazaarResponse(response.body(), fallbackEpochMs = nowMs)
                    val cacheControl = response.headers().firstValue("cache-control").orElse(null)
                    val ageHeader = response.headers().firstValue("age").orElse(null)
                    val nextEpoch = computeNextPollEpochMs(
                        nowMs = nowMs,
                        lastUpdatedMs = parsed.apiLastUpdatedEpochMs,
                        previousLastUpdatedMs = previousLastUpdatedMs,
                        cacheControlHeader = cacheControl,
                        ageHeader = ageHeader,
                        minIntervalMs = MIN_POLL_INTERVAL_MS,
                        configuredIntervalMs = configuredIntervalMs,
                    )
                    val updated = previousLastUpdatedMs <= 0L || parsed.apiLastUpdatedEpochMs > previousLastUpdatedMs
                    if (parsed.apiLastUpdatedEpochMs > previousLastUpdatedMs) {
                        previousLastUpdatedMs = parsed.apiLastUpdatedEpochMs
                    }
                    nextApiPollEpochMs = nextEpoch
                    nextDelayMs = (nextEpoch - nowMs).coerceAtLeast(MIN_POLL_INTERVAL_MS)
                    val snapshot = parsed.copy(nextRecommendedPollEpochMs = nextEpoch)
                    snapshotRef.set(snapshot)
                    lastSuccessEpochMs = nowMs
                    lastError = null
                    val updatedTag = if (updated) "fresh" else "unchanged"
                    onLog("DEBUG", "Bazaar API synced ${snapshot.quotes.size} products (nextSync=${nextDelayMs / 1_000L}s, $updatedTag)")
                    onSnapshot(snapshot)
                } catch (ex: Exception) {
                    lastError = ex.message ?: ex.javaClass.simpleName
                    onLog("WARN", "Bazaar API parse failed: $lastError")
                } finally {
                    refreshInFlight.set(false)
                    scheduleNextPoll(nextDelayMs)
                }
            }
    }
}
