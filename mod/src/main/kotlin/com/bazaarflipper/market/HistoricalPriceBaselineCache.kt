package com.bazaarflipper.market

import com.google.gson.JsonParser
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Serializable
data class HistoricalPriceBaseline(
    val itemId: String,
    val medianBuy7d: Double,
    val medianSell7d: Double,
    val sampleCount: Int,
    val fetchedAtEpochMs: Long,
)

data class BaselineFetchTarget(
    val canonicalId: String,
    val coflnetTag: String = canonicalId,
)

@Serializable
private data class PersistedBaselineCache(
    val baselines: Map<String, HistoricalPriceBaseline> = emptyMap(),
)

/**
 * Lazily fetches and disk-caches free public 7-day Bazaar price baselines from Coflnet
 * (`/api/bazaar/{itemTag}/history/week`) for top candidates only.
 *
 * Used strictly as a spike-rejection filter (never to "buy dips" / catch falling knives):
 * - Corrects Coflnet history polarity (`buy` is the higher instant-buy/sell-offer side,
 *   `sell` is the lower instant-sell/buy-order side) via `min(buy, sell)` / `max(buy, sell)`.
 * - Parses both ISO-8601 `Instant` strings and Z-less `LocalDateTime` timestamps returned by Coflnet.
 * - Rate-limits background fetches to stay well under Coflnet's public rate limit (~100/min).
 */
class HistoricalPriceBaselineCache(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
    private val maxStaleAgeMs: Long = DEFAULT_MAX_STALE_AGE_MS,
    private val maxFetchesPerMinute: Int = DEFAULT_MAX_FETCHES_PER_MINUTE,
    private val fetcher: ((baseUrl: String, itemId: String) -> String?)? = null,
    private val onLog: (level: String, message: String) -> Unit = { _, _ -> },
) {
    private val lock = Any()
    private val baselines = LinkedHashMap<String, HistoricalPriceBaseline>()
    private val failedRetryAfterMs = LinkedHashMap<String, Long>()
    private val inFlight = HashSet<String>()
    private val recentFetchTimestampsMs = ArrayDeque<Long>()
    private val httpClient: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
    }
    private val fetchExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "bazaar-history-baseline-fetcher").apply { isDaemon = true }
    }

    @Volatile
    private var cachePath: Path? = null

    companion object {
        const val DEFAULT_CACHE_TTL_MS = 4L * 3_600_000L
        const val DEFAULT_MAX_STALE_AGE_MS = 24L * 3_600_000L
        const val DEFAULT_FAILURE_BACKOFF_MS = 30L * 60_000L
        const val DEFAULT_MAX_FETCHES_PER_MINUTE = 8
        const val MIN_VALID_SAMPLES = 4
        private val JSON = Json {
            ignoreUnknownKeys = true
            prettyPrint = false
            encodeDefaults = true
        }

        fun defaultPath(configDir: Path): Path =
            configDir.resolve("bazaar_flipper").resolve("price_baselines_cache.json")

        internal fun parseTimestampEpochMs(raw: String?): Long? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()?.let { return it }
            return runCatching {
                LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull()
        }

        /**
         * Parses Coflnet `/api/bazaar/{tag}/history/week` JSON array into a 7d median baseline.
         * Handles Coflnet's inverted history polarity (`buy` >= `sell`) by taking `min` as
         * buy-order price and `max` as sell-offer price.
         */
        fun parseHistoryResponse(
            itemId: String,
            json: String,
            nowMs: Long = System.currentTimeMillis(),
        ): HistoricalPriceBaseline? {
            val root = runCatching { JsonParser.parseString(json) }.getOrNull() ?: return null
            if (!root.isJsonArray) return null
            val arr = root.asJsonArray
            val buyPrices = ArrayList<Double>(arr.size())
            val sellPrices = ArrayList<Double>(arr.size())
            val cutoffMs = nowMs - 8L * 86_400_000L

            for (el in arr) {
                if (!el.isJsonObject) continue
                val obj = el.asJsonObject
                val ts = obj.get("timestamp")?.takeIf { it.isJsonPrimitive }?.asString
                val tsMs = parseTimestampEpochMs(ts)
                if (tsMs != null && tsMs < cutoffMs) continue

                val rawBuy = obj.get("buy")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() }
                val rawSell = obj.get("sell")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() }
                if (rawBuy == null || rawSell == null || !rawBuy.isFinite() || !rawSell.isFinite()) continue
                if (rawBuy <= 0.0 || rawSell <= 0.0) continue

                // Coflnet history uses instant-buy as `buy` and instant-sell as `sell`, so buyOrder <= sellOffer.
                val buyOrder = minOf(rawBuy, rawSell)
                val sellOffer = maxOf(rawBuy, rawSell)
                buyPrices.add(buyOrder)
                sellPrices.add(sellOffer)
            }
            if (buyPrices.size < MIN_VALID_SAMPLES) return null
            return HistoricalPriceBaseline(
                itemId = itemId.uppercase(Locale.ROOT),
                medianBuy7d = medianOf(buyPrices),
                medianSell7d = medianOf(sellPrices),
                sampleCount = buyPrices.size,
                fetchedAtEpochMs = nowMs,
            )
        }

        private fun medianOf(values: MutableList<Double>): Double {
            values.sort()
            val n = values.size
            return if (n % 2 == 1) {
                values[n / 2]
            } else {
                (values[n / 2 - 1] + values[n / 2]) / 2.0
            }
        }
    }

    fun attachAndLoad(path: Path) {
        cachePath = path
        if (!Files.exists(path)) return
        val raw = runCatching { Files.readString(path, StandardCharsets.UTF_8) }.getOrNull() ?: return
        val parsed = runCatching { JSON.decodeFromString<PersistedBaselineCache>(raw) }.getOrNull() ?: return
        val now = clockMs()
        val effectiveMaxAge = maxOf(cacheTtlMs, maxStaleAgeMs)
        synchronized(lock) {
            for ((k, v) in parsed.baselines) {
                if (now - v.fetchedAtEpochMs < effectiveMaxAge && v.medianBuy7d.isFinite() && v.medianBuy7d > 0.0) {
                    baselines[k.uppercase(Locale.ROOT)] = v
                }
            }
        }
    }

    fun putBaseline(baseline: HistoricalPriceBaseline) {
        synchronized(lock) {
            baselines[baseline.itemId.uppercase(Locale.ROOT)] = baseline
            failedRetryAfterMs.remove(baseline.itemId.uppercase(Locale.ROOT))
        }
    }

    fun snapshotFreshBaselines(nowMs: Long = clockMs()): Map<String, HistoricalPriceBaseline> = synchronized(lock) {
        if (baselines.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, HistoricalPriceBaseline>()
        for ((k, v) in baselines) {
            if (nowMs - v.fetchedAtEpochMs < cacheTtlMs) {
                out[k] = v
            }
        }
        out
    }

    /**
     * Returns all usable baselines (including >4h stale ones up to [maxStaleAgeMs]) so expired
     * spike protections stay active while a background refetch runs or if Coflnet is temporarily down.
     */
    fun snapshotActiveBaselines(nowMs: Long = clockMs()): Map<String, HistoricalPriceBaseline> = synchronized(lock) {
        if (baselines.isEmpty()) return emptyMap()
        val effectiveMaxAge = maxOf(cacheTtlMs, maxStaleAgeMs)
        val out = LinkedHashMap<String, HistoricalPriceBaseline>()
        for ((k, v) in baselines) {
            if (nowMs - v.fetchedAtEpochMs < effectiveMaxAge) {
                out[k] = v
            }
        }
        out
    }

    /**
     * Returns true if [canonicalId] either has an active baseline OR has already been queried
     * recently (and returned no usable history / failed), so cold-start buys wait for the initial
     * fetch instead of buying unchecked while still failing open if Coflnet is down or lacks data.
     */
    fun hasBaselineOrExhausted(canonicalId: String, nowMs: Long = clockMs()): Boolean {
        val id = canonicalId.trim().uppercase(Locale.ROOT)
        if (id.isEmpty()) return true
        val effectiveMaxAge = maxOf(cacheTtlMs, maxStaleAgeMs)
        synchronized(lock) {
            val existing = baselines[id]
            if (existing != null && nowMs - existing.fetchedAtEpochMs < effectiveMaxAge) return true
            val retryAfter = failedRetryAfterMs[id]
            return retryAfter != null && nowMs < retryAfter
        }
    }

    fun requestRefreshForTopItems(
        itemIds: List<String>,
        coflnetBaseUrl: String = "https://sky.coflnet.com",
        onUpdated: () -> Unit = {},
    ) {
        requestRefreshTargets(
            targets = itemIds.map { BaselineFetchTarget(canonicalId = it, coflnetTag = it) },
            coflnetBaseUrl = coflnetBaseUrl,
            onUpdated = onUpdated,
        )
    }

    fun requestRefreshTargets(
        targets: List<BaselineFetchTarget>,
        coflnetBaseUrl: String = "https://sky.coflnet.com",
        onUpdated: () -> Unit = {},
    ) {
        if (targets.isEmpty() || fetchExecutor.isShutdown) return
        val now = clockMs()
        val toFetch = ArrayList<BaselineFetchTarget>()
        synchronized(lock) {
            while (recentFetchTimestampsMs.isNotEmpty() && now - recentFetchTimestampsMs.first() >= 60_000L) {
                recentFetchTimestampsMs.removeFirst()
            }
            val budget = (maxFetchesPerMinute - recentFetchTimestampsMs.size).coerceAtLeast(0)
            if (budget <= 0) return
            for (rawTarget in targets) {
                if (toFetch.size >= budget) break
                val canonicalId = rawTarget.canonicalId.trim().uppercase(Locale.ROOT)
                val tag = rawTarget.coflnetTag.trim().uppercase(Locale.ROOT).ifEmpty { canonicalId }
                if (canonicalId.isEmpty() || canonicalId in inFlight) continue
                val existing = baselines[canonicalId]
                if (existing != null && now - existing.fetchedAtEpochMs < cacheTtlMs) continue
                val retryAfter = failedRetryAfterMs[canonicalId]
                if (retryAfter != null && now < retryAfter) continue
                inFlight.add(canonicalId)
                recentFetchTimestampsMs.addLast(now)
                toFetch.add(BaselineFetchTarget(canonicalId = canonicalId, coflnetTag = tag))
            }
        }
        if (toFetch.isEmpty()) return

        val base = coflnetBaseUrl.trim().trimEnd('/')
        fetchExecutor.execute {
            var anyUpdated = false
            try {
                for (target in toFetch) {
                    val id = target.canonicalId
                    var updatedThisItem = false
                    try {
                        val body = fetcher?.invoke(base, target.coflnetTag) ?: fetchWeekHistoryHttp(base, target.coflnetTag)
                        if (body != null) {
                            val parsed = parseHistoryResponse(id, body, clockMs())
                            if (parsed != null) {
                                synchronized(lock) {
                                    baselines[id] = parsed
                                    failedRetryAfterMs.remove(id)
                                }
                                anyUpdated = true
                                updatedThisItem = true
                            } else {
                                synchronized(lock) {
                                    failedRetryAfterMs[id] = clockMs() + DEFAULT_FAILURE_BACKOFF_MS
                                }
                            }
                        } else {
                            synchronized(lock) {
                                failedRetryAfterMs[id] = clockMs() + DEFAULT_FAILURE_BACKOFF_MS
                            }
                        }
                    } catch (ex: Exception) {
                        synchronized(lock) {
                            failedRetryAfterMs[id] = clockMs() + DEFAULT_FAILURE_BACKOFF_MS
                        }
                        onLog("DEBUG", "7d history fetch failed for $id (tag=${target.coflnetTag}): ${ex.message}")
                    } finally {
                        synchronized(lock) {
                            inFlight.remove(id)
                        }
                    }
                    // Notify incrementally per item so cold-start items don't wait behind 8×10s timeouts,
                    // catching callback errors so remaining batch items always finish and never leak inFlight.
                    if (updatedThisItem) {
                        try {
                            onUpdated()
                        } catch (ex: Exception) {
                            onLog("WARN", "Baseline update callback failed for $id: ${ex.message}")
                        }
                    }
                }
            } finally {
                synchronized(lock) {
                    for (target in toFetch) {
                        inFlight.remove(target.canonicalId)
                    }
                }
                if (anyUpdated) {
                    persistQuietly()
                }
            }
        }
    }

    private fun fetchWeekHistoryHttp(baseUrl: String, itemId: String): String? {
        val encoded = URLEncoder.encode(itemId, StandardCharsets.UTF_8)
        val uri = URI.create("$baseUrl/api/bazaar/$encoded/history/week")
        val req = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(10))
            .header("Accept", "application/json")
            .header("User-Agent", "BazaarFlipperMod/0.3")
            .GET()
            .build()
        val resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        return if (resp.statusCode() in 200..299) resp.body() else null
    }

    private fun persistQuietly() {
        val path = cachePath ?: return
        val snapshot = synchronized(lock) { PersistedBaselineCache(LinkedHashMap(baselines)) }
        try {
            val encoded = JSON.encodeToString(snapshot)
            path.parent?.let { Files.createDirectories(it) }
            val tmp = path.resolveSibling("${path.fileName}.tmp")
            Files.writeString(tmp, encoded, StandardCharsets.UTF_8)
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: IOException) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (_: Exception) {
            // Best-effort cache persistence.
        }
    }

    fun shutdown(timeoutMs: Long = 1_500L) {
        fetchExecutor.shutdown()
        try {
            fetchExecutor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
