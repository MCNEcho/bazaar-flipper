package com.bazaarflipper.market

import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.DataSourceConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLSession

class HypixelBazaarApiPollerHardeningTest {
    companion object {
        private const val HYPIXEL_CACHE_CONTROL = "public, max-age=60, s-maxage=300"

        private fun bazaarJson(lastUpdated: Long?, price: Double = 100.0): String {
            val tsField = if (lastUpdated != null) "\"lastUpdated\": $lastUpdated," else ""
            return """
                {
                  "success": true,
                  $tsField
                  "products": {
                    "WHEAT": {
                      "product_id": "WHEAT",
                      "buy_summary": [{ "amount": 500, "pricePerUnit": ${price + 5.0}, "orders": 2 }],
                      "sell_summary": [{ "amount": 500, "pricePerUnit": $price, "orders": 2 }],
                      "quick_status": {
                        "productId": "WHEAT",
                        "buyPrice": ${price + 5.0},
                        "sellPrice": $price,
                        "buyVolume": 500,
                        "sellVolume": 500,
                        "buyMovingWeek": 16800,
                        "sellMovingWeek": 16800,
                        "buyOrders": 2,
                        "sellOrders": 2
                      }
                    }
                  }
                }
            """.trimIndent()
        }

        private fun fakeResponse(
            request: HttpRequest,
            statusCode: Int,
            body: String,
            headers: Map<String, List<String>> = emptyMap(),
        ): HttpResponse<String> = object : HttpResponse<String> {
            override fun statusCode(): Int = statusCode
            override fun request(): HttpRequest = request
            override fun previousResponse(): Optional<HttpResponse<String>> = Optional.empty()
            override fun headers(): HttpHeaders = HttpHeaders.of(headers) { _, _ -> true }
            override fun body(): String = body
            override fun sslSession(): Optional<SSLSession> = Optional.empty()
            override fun uri(): URI = request.uri()
            override fun version(): HttpClient.Version = HttpClient.Version.HTTP_1_1
        }
    }

    @Test
    fun `Issue 102 unchanged poll retains known 20s cadence, backs off only on repeats, and avoids Age 40-41 jump`() {
        val now = 2_000_000L

        // Late refresh (Age=21 > 20s cadence): first unchanged miss retries at 10s floor instead of 20s
        val firstMissLate = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 21_000L,
            previousLastUpdatedMs = now - 21_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = "21",
            configuredIntervalMs = 15_000L,
            knownCadenceMs = 20_000L,
            consecutiveUnchanged = 1,
        )
        assertEquals(now + 10_000L, firstMissLate)

        // Manual refresh at Age=5 with known 20s cadence stays aligned to t+16s (next refresh + 1s)
        val midCycleManual = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 5_000L,
            previousLastUpdatedMs = now - 5_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = "5",
            configuredIntervalMs = 15_000L,
            knownCadenceMs = 20_000L,
            consecutiveUnchanged = 1,
        )
        assertEquals(now + 16_000L, midCycleManual)

        // Repeated unchanged polls back off gently: 10s -> 15s -> 20s -> 25s (capped)
        val repeat2 = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 31_000L,
            previousLastUpdatedMs = now - 31_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = "31",
            configuredIntervalMs = 15_000L,
            knownCadenceMs = 20_000L,
            consecutiveUnchanged = 2,
        )
        val repeat3 = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 46_000L,
            previousLastUpdatedMs = now - 46_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = "46",
            configuredIntervalMs = 15_000L,
            knownCadenceMs = 20_000L,
            consecutiveUnchanged = 3,
        )
        assertEquals(now + 15_000L, repeat2)
        assertEquals(now + 20_000L, repeat3)

        // Coarse Hypixel max-age=60 must NOT jump erratically between Age 40, 41, 51, and 56
        val delays = listOf(40, 41, 51, 56).map { age ->
            HypixelBazaarApiSource.computeNextPollEpochMs(
                nowMs = now,
                lastUpdatedMs = now - age * 1_000L,
                previousLastUpdatedMs = now - age * 1_000L,
                cacheControlHeader = HYPIXEL_CACHE_CONTROL,
                ageHeader = age.toString(),
                configuredIntervalMs = 15_000L,
                knownCadenceMs = 0L,
                consecutiveUnchanged = 1,
            ) - now
        }
        assertEquals(listOf(20_000L, 20_000L, 20_000L, 20_000L), delays)
    }

    @Test
    fun `Issue 102 handles Age above delta, Age 0 with older lastUpdated, clock skew, and config boundaries`() {
        val now = 3_000_000L

        // P2-1: Overdue snapshot (Age=31 > delta=20) retries at 10s floor, not 21s
        val overdue = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 31_000L,
            previousLastUpdatedMs = now - 51_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = "31",
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 10_000L, overdue)

        // P2-2: Age=0 on a freshly cached 12s-old snapshot uses clockAge=12s -> 9s -> 10s floor (not 21s)
        val zeroAgeOldSnapshot = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 12_000L,
            previousLastUpdatedMs = now - 32_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = "0",
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 10_000L, zeroAgeOldSnapshot)

        // Missing Age with +5m local clock skew falls back to cadence+1s (21s) instead of hammering 10s
        val missingAgePositiveSkew = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now + 300_000L,
            lastUpdatedMs = now,
            previousLastUpdatedMs = now - 20_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = null,
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 300_000L + 21_000L, missingAgePositiveSkew)

        // Missing Age with -5m local clock skew also safely uses 21s
        val missingAgeNegativeSkew = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now - 300_000L,
            lastUpdatedMs = now,
            previousLastUpdatedMs = now - 20_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = null,
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now - 300_000L + 21_000L, missingAgeNegativeSkew)

        // Config boundary checks: 5s->10s, 10s, 25s align; 26s and 3600s are literal
        assertEquals(
            now + 10_000L,
            HypixelBazaarApiSource.computeNextPollEpochMs(now, now - 12_000L, 0L, HYPIXEL_CACHE_CONTROL, "12", configuredIntervalMs = 5_000L),
        )
        assertEquals(
            now + 10_000L,
            HypixelBazaarApiSource.computeNextPollEpochMs(now, now - 12_000L, 0L, HYPIXEL_CACHE_CONTROL, "12", configuredIntervalMs = 10_000L),
        )
        assertEquals(
            now + 20_000L,
            HypixelBazaarApiSource.computeNextPollEpochMs(now, now - 1_000L, now - 21_000L, HYPIXEL_CACHE_CONTROL, "1", configuredIntervalMs = 25_000L),
        )
        assertEquals(
            now + 26_000L,
            HypixelBazaarApiSource.computeNextPollEpochMs(now, now - 1_000L, now - 21_000L, HYPIXEL_CACHE_CONTROL, "1", configuredIntervalMs = 26_000L),
        )
        assertEquals(
            now + 3_600_000L,
            HypixelBazaarApiSource.computeNextPollEpochMs(now, now - 1_000L, now - 21_000L, HYPIXEL_CACHE_CONTROL, "1", configuredIntervalMs = 3_600_000L),
        )
    }

    @Test
    fun `Issue 102 multi-poll jittery 20s backend simulation stays locked and recovers fast from late ticks`() {
        // Backend publishes at t = 0, 20, 42 (+2s late!), 60, 80, 101 (+1s late), 120
        val publishTimesSec = listOf(0L, 20L, 42L, 60L, 80L, 101L, 120L)
        var tMs = 12_000L // Start mid-cycle at Age=12
        var prevUpdated = 0L
        var knownCadence = 0L
        var consecutiveUnchanged = 0
        val observedDelaysSec = mutableListOf<Long>()

        repeat(8) {
            val latestPublishMs = publishTimesSec.last { it * 1_000L <= tMs } * 1_000L
            val ageSec = (tMs - latestPublishMs) / 1_000L
            val unchanged = prevUpdated > 0L && latestPublishMs <= prevUpdated
            consecutiveUnchanged = if (unchanged) consecutiveUnchanged + 1 else 0
            val nextEpoch = HypixelBazaarApiSource.computeNextPollEpochMs(
                nowMs = tMs,
                lastUpdatedMs = latestPublishMs,
                previousLastUpdatedMs = prevUpdated,
                cacheControlHeader = HYPIXEL_CACHE_CONTROL,
                ageHeader = ageSec.toString(),
                configuredIntervalMs = 15_000L,
                knownCadenceMs = knownCadence,
                consecutiveUnchanged = consecutiveUnchanged,
            )
            if (latestPublishMs > prevUpdated) {
                if (prevUpdated > 0L) {
                    val delta = latestPublishMs - prevUpdated
                    if (delta in 10_000L..25_000L) knownCadence = delta
                }
                prevUpdated = latestPublishMs
            }
            val delayMs = nextEpoch - tMs
            observedDelaysSec.add(delayMs / 1_000L)
            tMs = nextEpoch
        }

        // Every poll stays within [10s, 23s] and never slips into 60s or stalls for a full extra 20s on the late t=42 tick
        assertTrue(observedDelaysSec.all { it in 10L..23L }, "Delays should stay in 10..23s, got $observedDelaysSec")
        assertTrue(observedDelaysSec.contains(10L), "Late refresh at t=42 should trigger a fast 10s retry, got $observedDelaysSec")
    }

    @Test
    fun `Issue 103 invalid API key does not deadlock poller, backoff honors Retry-After, and stop clears countdown`() {
        val clock = AtomicLong(5_000_000L)
        var currentCfg = ModConfig(apiBaseUrl = "https://api.hypixel.net", apiKey = "bad\nkey", bazaarApiPollIntervalSec = 15)
        val received = mutableListOf<MarketSnapshot>()
        val calls = AtomicInteger(0)

        val source = HypixelBazaarApiSource(
            configProvider = { currentCfg },
            onSnapshot = { received.add(it) },
            clockMs = { clock.get() },
            requestSender = { req ->
                val n = calls.incrementAndGet()
                val resp = when (n) {
                    1 -> fakeResponse(req, 429, "{}", mapOf("retry-after" to listOf("45")))
                    2 -> fakeResponse(req, 503, "{}")
                    else -> fakeResponse(
                        req,
                        200,
                        bazaarJson(lastUpdated = clock.get() - 1_000L, price = 250.0),
                        mapOf("cache-control" to listOf(HYPIXEL_CACHE_CONTROL), "age" to listOf("1")),
                    )
                }
                CompletableFuture.completedFuture(resp)
            },
        )

        // One-off refresh while stopped (GUI mode): invalid key must set lastError, NOT deadlock, and leave countdown at 0
        source.requestRefresh()
        assertNotNull(source.lastError)
        assertEquals(0, source.secondsUntilNextApiSync())

        // Fix API key -> poller must NOT be wedged!
        currentCfg = currentCfg.copy(apiKey = "valid-key")
        source.start()
        // Wait briefly for initial poll (HTTP 429 with Retry-After: 45) to complete on scheduler thread
        val deadline = System.currentTimeMillis() + 3_000L
        while (calls.get() < 1 && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        Thread.sleep(50)
        assertEquals("HTTP 429", source.lastError)
        assertEquals(45, source.secondsUntilNextApiSync(), "429 Retry-After=45 should be reflected in countdown")

        // Trigger manual refresh -> HTTP 503 exponential backoff (3rd error: 60s? Actually 1=badKey, 2=429, 3=503 -> 60s)
        source.requestRefresh()
        val deadline2 = System.currentTimeMillis() + 3_000L
        while (calls.get() < 2 && System.currentTimeMillis() < deadline2) {
            Thread.sleep(20)
        }
        Thread.sleep(50)
        assertEquals("HTTP 503", source.lastError)
        assertEquals(60, source.secondsUntilNextApiSync(), "3rd consecutive error should back off to 60s")

        // Next refresh succeeds -> error cleared, snapshot stored, countdown set to 15s
        source.requestRefresh()
        val deadline3 = System.currentTimeMillis() + 3_000L
        while (received.isEmpty() && System.currentTimeMillis() < deadline3) {
            Thread.sleep(20)
        }
        Thread.sleep(50)
        assertNull(source.lastError)
        assertEquals(250.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)
        assertEquals(15, source.secondsUntilNextApiSync())

        // stop() clears countdown to 0
        source.stop()
        assertEquals(0, source.secondsUntilNextApiSync())

        // Verify computeErrorBackoffMs directly for RFC-1123 Retry-After and exponential cap
        val futureHttpDate = DateTimeFormatter.RFC_1123_DATE_TIME.format(
            Instant.ofEpochMilli(clock.get() + 35_000L).atOffset(ZoneOffset.UTC),
        )
        assertEquals(35_000L, HypixelBazaarApiSource.computeErrorBackoffMs(1, futureHttpDate, clock.get()))
        assertEquals(15_000L, HypixelBazaarApiSource.computeErrorBackoffMs(1, null, clock.get()))
        assertEquals(30_000L, HypixelBazaarApiSource.computeErrorBackoffMs(2, null, clock.get()))
        assertEquals(60_000L, HypixelBazaarApiSource.computeErrorBackoffMs(3, null, clock.get()))
        assertEquals(120_000L, HypixelBazaarApiSource.computeErrorBackoffMs(4, null, clock.get()))
        assertEquals(120_000L, HypixelBazaarApiSource.computeErrorBackoffMs(9, null, clock.get()))
    }

    @Test
    fun `Issue 104 rejects lagging CDN edge rollback, isolates missing lastUpdated, and resets on apiBaseUrl switch`() {
        val clock = AtomicLong(6_000_000L)
        var currentCfg = ModConfig(apiBaseUrl = "https://api.hypixel.net", bazaarApiPollIntervalSec = 15)
        val emitted = mutableListOf<MarketSnapshot>()
        val responses = ArrayDeque<Pair<Long?, Double>>(
            listOf(
                (clock.get() - 2_000L) to 500.0, // Poll 1: fresh T
                (clock.get() - 22_000L) to 400.0, // Poll 2: lagging CDN edge T-20s -> must be IGNORED!
                null to 550.0, // Poll 3: missing lastUpdated -> accepted, apiLastUpdatedEpochMs=0L, doesn't poison cadence
                (clock.get() - 100_000L) to 300.0, // Poll 4: after apiBaseUrl switch -> accepted even with older timestamp!
            ),
        )

        val source = HypixelBazaarApiSource(
            configProvider = { currentCfg },
            onSnapshot = { emitted.add(it) },
            clockMs = { clock.get() },
            requestSender = { req ->
                val (ts, price) = responses.removeFirst()
                CompletableFuture.completedFuture(
                    fakeResponse(
                        req,
                        200,
                        bazaarJson(lastUpdated = ts, price = price),
                        mapOf("cache-control" to listOf(HYPIXEL_CACHE_CONTROL), "age" to listOf("1")),
                    ),
                )
            },
        )

        // Poll 1: fresh
        source.requestRefresh()
        assertEquals(1, emitted.size)
        assertEquals(500.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)

        // Poll 2: lagging edge must NOT overwrite snapshotRef or emit onSnapshot
        source.requestRefresh()
        assertEquals(1, emitted.size, "Lagging CDN edge response must not fire onSnapshot")
        assertEquals(500.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice, "Lagging edge must not roll back prices")

        // Poll 3: missing lastUpdated produces apiLastUpdatedEpochMs = 0L
        source.requestRefresh()
        assertEquals(2, emitted.size)
        assertEquals(0L, source.latestSnapshot()?.apiLastUpdatedEpochMs)
        assertEquals(550.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)

        // Poll 4: switch apiBaseUrl -> resets previousLastUpdatedMs and accepts older timestamp from new server
        currentCfg = currentCfg.copy(apiBaseUrl = "https://clone.example.invalid")
        source.requestRefresh()
        assertEquals(3, emitted.size)
        assertEquals(300.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)
    }

    @Test
    fun `Issue 105 AppConfig clamps bazaarApiPollIntervalSec to min 10 and raises staleDataThresholdSec above poll interval`() {
        val lowPoll = AppConfig(dataSource = DataSourceConfig(bazaarApiPollIntervalSec = 5, staleDataThresholdSec = 120)).validated()
        assertEquals(10, lowPoll.config.dataSource.bazaarApiPollIntervalSec)
        assertEquals(120, lowPoll.config.dataSource.staleDataThresholdSec)

        val conflict = AppConfig(dataSource = DataSourceConfig(bazaarApiPollIntervalSec = 300, staleDataThresholdSec = 120)).validated()
        assertEquals(300, conflict.config.dataSource.bazaarApiPollIntervalSec)
        assertEquals(315, conflict.config.dataSource.staleDataThresholdSec)
        assertTrue(conflict.fixes.any { it.contains("staleDataThresholdSec") })

        val maxPoll = AppConfig(dataSource = DataSourceConfig(bazaarApiPollIntervalSec = 3_600, staleDataThresholdSec = 120)).validated()
        assertEquals(3_600, maxPoll.config.dataSource.bazaarApiPollIntervalSec)
        assertEquals(3_600, maxPoll.config.dataSource.staleDataThresholdSec)
    }
}
