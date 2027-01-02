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
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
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
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val requestSender: ((HttpRequest) -> CompletableFuture<HttpResponse<String>>)? = null,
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
        private const val ERROR_BACKOFF_BASE_MS = 15_000L
        private const val ERROR_BACKOFF_MAX_MS = 120_000L
        private const val RETRY_AFTER_MAX_MS = 300_000L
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
            knownCadenceMs: Long = 0L,
            consecutiveUnchanged: Int = 0,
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
            // Reject coarse CDN headers (e.g. Hypixel's max-age=60, s-maxage=300) at ALL Age values
            // so polling does not jump erratically once Age nears max-age.
            val cacheTtlMs = effectiveMaxAgeSec
                ?.takeIf { it <= alignmentCapMs / 1_000L }
                ?.let { maxAge ->
                    val ttlMs = (maxAge - (ageSec ?: 0L)).coerceAtLeast(0L) * 1_000L + ALIGNMENT_BUFFER_MS
                    val withBackoff = if (unchanged) ttlMs + STALE_REFRESH_BACKOFF_MS else ttlMs
                    withBackoff.coerceIn(safeMin, alignmentCapMs)
                }

            val freshDeltaMs = if (!unchanged && previousLastUpdatedMs > 0L && lastUpdatedMs > previousLastUpdatedMs) {
                (lastUpdatedMs - previousLastUpdatedMs).takeIf { it in safeMin..alignmentCapMs }
            } else {
                null
            }
            val activeCadenceMs = freshDeltaMs ?: knownCadenceMs.takeIf { it in safeMin..alignmentCapMs }

            val cadenceDelayMs = activeCadenceMs?.let { cadenceMs ->
                val isStrictlyOlder = previousLastUpdatedMs > 0L && lastUpdatedMs > 0L && lastUpdatedMs < previousLastUpdatedMs
                val headerAgeMs = ageSec?.times(1_000L)
                val clockAgeMs = if (lastUpdatedMs > 0L && nowMs >= lastUpdatedMs) nowMs - lastUpdatedMs else null
                val snapshotAgeMs = when {
                    isStrictlyOlder -> cadenceMs
                    headerAgeMs != null && headerAgeMs > cadenceMs -> cadenceMs
                    headerAgeMs != null -> {
                        if (clockAgeMs != null && clockAgeMs <= cadenceMs) max(headerAgeMs, clockAgeMs) else headerAgeMs
                    }
                    clockAgeMs != null && clockAgeMs <= cadenceMs -> clockAgeMs
                    clockAgeMs != null && clockAgeMs <= cadenceMs * 2L -> cadenceMs
                    else -> 0L
                }
                val baseAlignedMs = (cadenceMs - snapshotAgeMs + ALIGNMENT_BUFFER_MS).coerceIn(safeMin, alignmentCapMs)
                if (unchanged) {
                    val extraBackoffMs = (consecutiveUnchanged - 1).coerceAtLeast(0).toLong() * STALE_REFRESH_BACKOFF_MS
                    (baseAlignedMs + extraBackoffMs).coerceIn(safeMin, alignmentCapMs)
                } else {
                    baseAlignedMs
                }
            }

            val chosenDelayMs = when {
                cacheTtlMs != null && cadenceDelayMs != null -> minOf(cacheTtlMs, cadenceDelayMs)
                cadenceDelayMs != null -> cadenceDelayMs
                cacheTtlMs != null -> cacheTtlMs
                unchanged -> (baseIntervalMs + STALE_REFRESH_BACKOFF_MS).coerceIn(safeMin, alignmentCapMs)
                else -> baseIntervalMs.coerceIn(safeMin, alignmentCapMs)
            }
            return nowMs + chosenDelayMs
        }

        fun computeErrorBackoffMs(
            consecutiveErrors: Int,
            retryAfterHeader: String? = null,
            nowMs: Long = System.currentTimeMillis(),
        ): Long {
            val trimmed = retryAfterHeader?.trim()?.takeIf { it.isNotEmpty() }
            if (trimmed != null) {
                val seconds = trimmed.toLongOrNull()
                if (seconds != null) {
                    return (seconds.coerceAtLeast(0L) * 1_000L).coerceIn(MIN_POLL_INTERVAL_MS, RETRY_AFTER_MAX_MS)
                }
                val parsedEpochMs = runCatching {
                    ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                }.getOrNull()
                if (parsedEpochMs != null) {
                    return (parsedEpochMs - nowMs).coerceAtLeast(0L).coerceIn(MIN_POLL_INTERVAL_MS, RETRY_AFTER_MAX_MS)
                }
            }
            val shift = (consecutiveErrors.coerceAtLeast(1) - 1).coerceAtMost(4)
            return (ERROR_BACKOFF_BASE_MS shl shift).coerceIn(MIN_POLL_INTERVAL_MS, ERROR_BACKOFF_MAX_MS)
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

            val apiLastUpdated = root.getLongOrNull("lastUpdated")?.takeIf { it > 0L } ?: 0L
            val capturedAt = if (apiLastUpdated > 0L) apiLastUpdated else fallbackEpochMs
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
                    capturedAtEpochMs = capturedAt,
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
                capturedAtEpochMs = capturedAt,
                quotes = quotes,
                apiLastUpdatedEpochMs = apiLastUpdated,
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
    private val schedulerLock = Any()
    private val stateLock = Any()

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var lastSuccessEpochMs: Long = 0L
        private set

    @Volatile
    var nextApiPollEpochMs: Long = 0L
        private set

    private var lastBaseUrl: String? = null
    private var previousLastUpdatedMs: Long = 0L
    private var lastObservedCadenceMs: Long = 0L
    private var consecutiveUnchangedPolls: Int = 0
    private var consecutiveErrorCount: Int = 0

    private val httpClient: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build()
    }

    @Volatile
    private var scheduler: ScheduledExecutorService? = null
    @Volatile
    private var nextPollFuture: ScheduledFuture<*>? = null

    override fun latestSnapshot(): MarketSnapshot? = snapshotRef.get()

    fun secondsUntilNextApiSync(nowMs: Long = clockMs()): Int {
        val target = nextApiPollEpochMs
        if (target <= 0L) return 0
        return (((target - nowMs).coerceAtLeast(0L) + 999L) / 1_000L).toInt()
    }

    fun start() {
        val intervalSec = configProvider().bazaarApiPollIntervalSec.coerceAtLeast(10).toLong()
        val started = synchronized(schedulerLock) {
            if (scheduler != null) return@synchronized false
            val exec = Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "bzflip-bazaar-api").apply { isDaemon = true }
            }
            scheduler = exec
            scheduleNextPollLocked(0L)
            true
        }
        if (started) {
            onLog("INFO", "Started API-aligned Bazaar API poller (base interval=${intervalSec}s)")
        }
    }

    fun stop() {
        synchronized(schedulerLock) {
            nextPollFuture?.cancel(false)
            nextPollFuture = null
            scheduler?.shutdownNow()
            scheduler = null
            nextApiPollEpochMs = 0L
        }
    }

    override fun requestRefresh() {
        val exec = synchronized(schedulerLock) {
            val current = scheduler
            if (current != null && !current.isShutdown) {
                nextPollFuture?.cancel(false)
                nextPollFuture = null
                current
            } else {
                null
            }
        }
        if (exec != null) {
            try {
                exec.execute { pollInternal() }
            } catch (_: RejectedExecutionException) {
                // Scheduler shut down concurrently
            }
        } else {
            pollInternal()
        }
    }

    private fun scheduleNextPoll(delayMs: Long) {
        synchronized(schedulerLock) {
            scheduleNextPollLocked(delayMs)
        }
    }

    private fun scheduleNextPollLocked(delayMs: Long) {
        val exec = scheduler ?: return
        if (exec.isShutdown) return
        val safeDelay = delayMs.coerceAtLeast(0L)
        nextApiPollEpochMs = if (safeDelay > 0L) clockMs() + safeDelay else 0L
        nextPollFuture?.cancel(false)
        nextPollFuture = try {
            exec.schedule({ pollInternal() }, safeDelay, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            nextApiPollEpochMs = 0L
            null
        }
    }

    private fun recordErrorBackoff(retryAfterHeader: String? = null, nowMs: Long = clockMs()): Long =
        synchronized(stateLock) {
            consecutiveErrorCount += 1
            computeErrorBackoffMs(consecutiveErrorCount, retryAfterHeader = retryAfterHeader, nowMs = nowMs)
        }

    private fun handleSyncPollFailure(message: String) {
        lastError = message
        onLog("WARN", message)
        val backoffMs = recordErrorBackoff()
        scheduleNextPoll(backoffMs)
        refreshInFlight.set(false)
    }

    private fun pollInternal() {
        if (!refreshInFlight.compareAndSet(false, true)) return
        val cfg = try {
            configProvider()
        } catch (ex: Exception) {
            handleSyncPollFailure("Failed to read Bazaar API config: ${ex.message ?: ex.javaClass.simpleName}")
            return
        }
        val configuredIntervalMs = cfg.bazaarApiPollIntervalSec.coerceAtLeast(10).toLong() * 1_000L
        val baseUrl = cfg.apiBaseUrl.trimEnd('/')
        synchronized(stateLock) {
            if (lastBaseUrl != null && lastBaseUrl != baseUrl) {
                previousLastUpdatedMs = 0L
                lastObservedCadenceMs = 0L
                consecutiveUnchangedPolls = 0
                consecutiveErrorCount = 0
                snapshotRef.set(null)
            }
            lastBaseUrl = baseUrl
        }

        val request = try {
            val uri = URI.create("$baseUrl/v2/skyblock/bazaar")
            val reqBuilder = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(Duration.ofSeconds(REQUEST_TIMEOUT_SECONDS))
                .header("Accept", "application/json")
            if (cfg.apiKey.isNotBlank()) {
                reqBuilder.header("API-Key", cfg.apiKey.trim())
            }
            reqBuilder.build()
        } catch (ex: Exception) {
            handleSyncPollFailure("Invalid Bazaar API request configuration: ${ex.message ?: ex.javaClass.simpleName}")
            return
        }

        val future = try {
            requestSender?.invoke(request) ?: httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
        } catch (ex: Exception) {
            handleSyncPollFailure("Bazaar API request dispatch failed: ${ex.message ?: ex.javaClass.simpleName}")
            return
        }

        future.whenComplete { response, error ->
            var nextDelayMs = max(ERROR_BACKOFF_BASE_MS, configuredIntervalMs)
            try {
                if (error != null) {
                    lastError = error.message ?: error.javaClass.simpleName
                    nextDelayMs = recordErrorBackoff()
                    onLog("WARN", "Bazaar API poll failed: $lastError (retry=${nextDelayMs / 1_000L}s)")
                    return@whenComplete
                }
                if (response.statusCode() !in 200..299) {
                    val retryAfter = response.headers().firstValue("retry-after").orElse(null)
                    lastError = "HTTP ${response.statusCode()}"
                    nextDelayMs = recordErrorBackoff(retryAfterHeader = retryAfter)
                    onLog("WARN", "Bazaar API poll returned $lastError (retry=${nextDelayMs / 1_000L}s)")
                    return@whenComplete
                }
                val nowMs = clockMs()
                val parsed = parseBazaarResponse(response.body(), fallbackEpochMs = nowMs)
                val cacheControl = response.headers().firstValue("cache-control").orElse(null)
                val ageHeader = response.headers().firstValue("age").orElse(null)
                val alignmentCapMs = max(configuredIntervalMs + MAX_CADENCE_OVERSHOOT_MS, FAST_ALIGN_MAX_CONFIG_MS)

                var isStaleUrl = false
                var isLaggingEdge = false
                var updatedTag = "fresh"
                var nextEpoch = nowMs + configuredIntervalMs

                synchronized(stateLock) {
                    if (lastBaseUrl != baseUrl) {
                        isStaleUrl = true
                        return@synchronized
                    }
                    consecutiveErrorCount = 0
                    val incomingApiTs = parsed.apiLastUpdatedEpochMs
                    val prevApiTs = previousLastUpdatedMs
                    isLaggingEdge = incomingApiTs > 0L && prevApiTs > 0L && incomingApiTs < prevApiTs
                    val unchanged = incomingApiTs > 0L && prevApiTs > 0L && incomingApiTs <= prevApiTs
                    val nextConsecutiveUnchanged = if (unchanged) consecutiveUnchangedPolls + 1 else 0

                    nextEpoch = computeNextPollEpochMs(
                        nowMs = nowMs,
                        lastUpdatedMs = incomingApiTs,
                        previousLastUpdatedMs = prevApiTs,
                        cacheControlHeader = cacheControl,
                        ageHeader = ageHeader,
                        minIntervalMs = MIN_POLL_INTERVAL_MS,
                        configuredIntervalMs = configuredIntervalMs,
                        knownCadenceMs = lastObservedCadenceMs,
                        consecutiveUnchanged = nextConsecutiveUnchanged,
                    )
                    consecutiveUnchangedPolls = nextConsecutiveUnchanged
                    if (incomingApiTs > 0L && incomingApiTs > prevApiTs) {
                        if (prevApiTs > 0L) {
                            val deltaMs = incomingApiTs - prevApiTs
                            if (deltaMs in MIN_POLL_INTERVAL_MS..alignmentCapMs) {
                                lastObservedCadenceMs = deltaMs
                            }
                        }
                        previousLastUpdatedMs = incomingApiTs
                    }
                    updatedTag = when {
                        isLaggingEdge -> "stale-edge"
                        unchanged -> "unchanged"
                        else -> "fresh"
                    }
                }

                if (isStaleUrl) {
                    nextDelayMs = MIN_POLL_INTERVAL_MS
                    return@whenComplete
                }

                nextDelayMs = (nextEpoch - nowMs).coerceAtLeast(MIN_POLL_INTERVAL_MS)
                lastSuccessEpochMs = nowMs
                lastError = null
                if (isLaggingEdge) {
                    onLog(
                        "DEBUG",
                        "Bazaar API ignored older CDN edge response (incoming=${parsed.apiLastUpdatedEpochMs}, nextSync=${nextDelayMs / 1_000L}s, $updatedTag)",
                    )
                    return@whenComplete
                }

                val snapshot = parsed.copy(nextRecommendedPollEpochMs = nextEpoch)
                snapshotRef.set(snapshot)
                onLog("DEBUG", "Bazaar API synced ${snapshot.quotes.size} products (nextSync=${nextDelayMs / 1_000L}s, $updatedTag)")
                onSnapshot(snapshot)
            } catch (ex: Exception) {
                lastError = ex.message ?: ex.javaClass.simpleName
                nextDelayMs = recordErrorBackoff()
                onLog("WARN", "Bazaar API parse failed: $lastError (retry=${nextDelayMs / 1_000L}s)")
            } finally {
                scheduleNextPoll(nextDelayMs)
                refreshInFlight.set(false)
            }
        }
    }
}
