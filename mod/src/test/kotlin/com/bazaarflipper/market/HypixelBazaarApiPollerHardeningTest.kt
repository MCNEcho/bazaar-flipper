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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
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

        private fun waitUntil(timeoutMs: Long = 3_000L, condition: () -> Boolean) {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!condition() && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }
            assertTrue(condition(), "Condition was not met within ${timeoutMs}ms")
        }
    }

    @Test
    fun `Issue 102 unchanged poll retains known 20s cadence, only backs off when overdue, and avoids Age 40-41 jump`() {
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

        // Manual refreshes mid-cycle (Age=3, 5, 7, 9) are NOT overdue so consecutiveUnchanged does NOT delay next sync
        for ((idx, age) in listOf(3, 5, 7, 9).withIndex()) {
            val delayMs = HypixelBazaarApiSource.computeNextPollEpochMs(
                nowMs = now,
                lastUpdatedMs = now - age * 1_000L,
                previousLastUpdatedMs = now - age * 1_000L,
                cacheControlHeader = HYPIXEL_CACHE_CONTROL,
                ageHeader = age.toString(),
                configuredIntervalMs = 15_000L,
                knownCadenceMs = 20_000L,
                consecutiveUnchanged = idx + 1,
            ) - now
            assertEquals((20 - age + 1) * 1_000L, delayMs, "Mid-cycle unchanged refresh at Age=$age must stay aligned")
        }

        // Repeated OVERDUE unchanged polls back off gently: 10s -> 15s -> 20s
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

        // Overdue snapshot (Age=31 > delta=20) retries at 10s floor, not 21s
        val overdue = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 31_000L,
            previousLastUpdatedMs = now - 51_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = "31",
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 10_000L, overdue)

        // Age=0 on a freshly cached 12s-old snapshot uses clockAge=12s -> 9s -> 10s floor (not 21s)
        val zeroAgeOldSnapshot = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 12_000L,
            previousLastUpdatedMs = now - 32_000L,
            cacheControlHeader = HYPIXEL_CACHE_CONTROL,
            ageHeader = "0",
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 10_000L, zeroAgeOldSnapshot)

        // Missing Age with +5m / -5m local clock skew falls back safely to cadence+1s (21s)
        assertEquals(
            now + 300_000L + 21_000L,
            HypixelBazaarApiSource.computeNextPollEpochMs(now + 300_000L, now, now - 20_000L, HYPIXEL_CACHE_CONTROL, null, configuredIntervalMs = 15_000L),
        )
        assertEquals(
            now - 300_000L + 21_000L,
            HypixelBazaarApiSource.computeNextPollEpochMs(now - 300_000L, now, now - 20_000L, HYPIXEL_CACHE_CONTROL, null, configuredIntervalMs = 15_000L),
        )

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
    fun `Issue 102 multi-poll jittery 20s backend simulation hits an actual late publish and recovers in 10s`() {
        // Non-zero base epoch; backend publishes at +0, +20, +40, +64 (+4s LATE!), +80, +100, +120
        val baseMs = 1_000_000L
        val publishTimesMs = listOf(0L, 20L, 40L, 64L, 80L, 100L, 120L).map { baseMs + it * 1_000L }
        var tMs = baseMs + 12_000L
        var prevUpdated = 0L
        var knownCadence = 0L
        var consecutiveUnchanged = 0
        var lateUnchangedDelaySec: Long? = null
        val observedDelaysSec = mutableListOf<Long>()

        repeat(8) {
            val latestPublishMs = publishTimesMs.last { it <= tMs }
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
            val delaySec = (nextEpoch - tMs) / 1_000L
            if (unchanged && ageSec >= 20L) {
                lateUnchangedDelaySec = delaySec
            }
            if (latestPublishMs > prevUpdated) {
                if (prevUpdated > 0L) {
                    val delta = latestPublishMs - prevUpdated
                    if (delta in 10_000L..25_000L) knownCadence = delta
                }
                prevUpdated = latestPublishMs
            }
            observedDelaysSec.add(delaySec)
            tMs = nextEpoch
        }

        // Poll at +61s arrives BEFORE the late +64s publish (Age=21s, unchanged) and must retry in 10s (not 20s)
        assertEquals(10L, lateUnchangedDelaySec, "Expected late publish at +64s to trigger a 10s unchanged retry; delays=$observedDelaysSec")
        assertTrue(observedDelaysSec.all { it in 10L..24L }, "Delays should stay in 10..24s, got $observedDelaysSec")
    }

    @Test
    fun `Issue 103 invalid API key recovers, backoff handles Retry-After overflow and 0, and stop clears countdown`() {
        val clock = AtomicLong(5_000_000L)
        val currentCfg = AtomicReference(ModConfig(apiBaseUrl = "https://api.hypixel.net", apiKey = "bad\nkey", bazaarApiPollIntervalSec = 15))
        val received = CopyOnWriteArrayList<MarketSnapshot>()
        val calls = AtomicInteger(0)

        val source = HypixelBazaarApiSource(
            configProvider = { currentCfg.get() },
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

        try {
            // One-off refresh while stopped (GUI mode): invalid key sets lastError, doesn't deadlock, leaves countdown at 0
            source.requestRefresh()
            assertNotNull(source.lastError)
            assertEquals(0, source.secondsUntilNextApiSync())

            // Fix API key -> poller starts and processes HTTP 429 Retry-After: 45
            currentCfg.set(currentCfg.get().copy(apiKey = "valid-key"))
            source.start()
            waitUntil { source.lastError == "HTTP 429" && source.secondsUntilNextApiSync() == 45 }

            // Manual refresh -> HTTP 503 (3rd consecutive error -> 60s exponential backoff)
            source.requestRefresh()
            waitUntil { source.lastError == "HTTP 503" && source.secondsUntilNextApiSync() == 60 }

            // Next refresh succeeds -> error cleared, snapshot stored, countdown set to 15s
            source.requestRefresh()
            waitUntil { received.isNotEmpty() && source.lastError == null && source.secondsUntilNextApiSync() == 15 }
            assertEquals(250.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)
        } finally {
            source.stop()
        }
        assertEquals(0, source.secondsUntilNextApiSync())

        // Verify computeErrorBackoffMs: overflow safety, Retry-After: 0 escalation, RFC-1123 HTTP-date, exponential cap
        val futureHttpDate = DateTimeFormatter.RFC_1123_DATE_TIME.format(
            Instant.ofEpochMilli(clock.get() + 35_000L).atOffset(ZoneOffset.UTC),
        )
        assertEquals(35_000L, HypixelBazaarApiSource.computeErrorBackoffMs(1, futureHttpDate, clock.get()))
        assertEquals(300_000L, HypixelBazaarApiSource.computeErrorBackoffMs(1, Long.MAX_VALUE.toString(), clock.get()))
        assertEquals(15_000L, HypixelBazaarApiSource.computeErrorBackoffMs(1, "0", clock.get()))
        assertEquals(30_000L, HypixelBazaarApiSource.computeErrorBackoffMs(2, "0", clock.get()))
        assertEquals(60_000L, HypixelBazaarApiSource.computeErrorBackoffMs(3, "0", clock.get()))
        assertEquals(120_000L, HypixelBazaarApiSource.computeErrorBackoffMs(4, null, clock.get()))
        assertEquals(120_000L, HypixelBazaarApiSource.computeErrorBackoffMs(9, null, clock.get()))
    }

    @Test
    fun `Issue 103 in-flight requestRefresh, stop-start, and in-flight URL change never drop polling`() {
        val clock = AtomicLong(7_000_000L)
        val currentCfg = AtomicReference(ModConfig(apiBaseUrl = "https://server-a.example.invalid", apiKey = "k1", bazaarApiPollIntervalSec = 15))
        val received = CopyOnWriteArrayList<MarketSnapshot>()
        val requestUrls = CopyOnWriteArrayList<String>()
        val firstReqStarted = CountDownLatch(1)
        val firstFuture = CompletableFuture<HttpResponse<String>>()
        val secondReqStarted = CountDownLatch(1)
        val secondFuture = CompletableFuture<HttpResponse<String>>()
        val callCount = AtomicInteger(0)

        val source = HypixelBazaarApiSource(
            configProvider = { currentCfg.get() },
            onSnapshot = { received.add(it) },
            clockMs = { clock.get() },
            requestSender = { req ->
                requestUrls.add(req.uri().toString())
                when (callCount.incrementAndGet()) {
                    1 -> {
                        firstReqStarted.countDown()
                        firstFuture
                    }
                    2 -> {
                        secondReqStarted.countDown()
                        secondFuture
                    }
                    else -> CompletableFuture.completedFuture(
                        fakeResponse(
                            req,
                            200,
                            bazaarJson(lastUpdated = clock.get() - 1_000L, price = 999.0),
                            mapOf("cache-control" to listOf(HYPIXEL_CACHE_CONTROL), "age" to listOf("1")),
                        ),
                    )
                }
            },
        )

        try {
            source.start()
            assertTrue(firstReqStarted.await(3, TimeUnit.SECONDS), "Initial request to server A should start")

            // While server A request is in-flight, switch URL to server B and request refresh
            currentCfg.set(currentCfg.get().copy(apiBaseUrl = "https://server-b.example.invalid"))
            source.requestRefresh()

            // Complete server A response -> must be DISCARDED and immediately poll server B!
            val reqA = HttpRequest.newBuilder(URI.create("https://server-a.example.invalid/v2/skyblock/bazaar")).build()
            firstFuture.complete(fakeResponse(reqA, 200, bazaarJson(lastUpdated = clock.get() - 1_000L, price = 111.0)))

            assertTrue(secondReqStarted.await(3, TimeUnit.SECONDS), "Server B request should launch immediately after discarding A")
            assertTrue(received.isEmpty(), "Discarded server A snapshot must NOT be published")

            // While server B request is in-flight, call stop() then start() -> must queue a 3rd poll instead of stalling
            source.stop()
            source.start()
            val reqB = HttpRequest.newBuilder(URI.create("https://server-b.example.invalid/v2/skyblock/bazaar")).build()
            secondFuture.complete(fakeResponse(reqB, 200, bazaarJson(lastUpdated = clock.get() - 2_000L, price = 222.0)))

            waitUntil { callCount.get() >= 3 && source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice == 999.0 && source.secondsUntilNextApiSync() > 0 }
            assertEquals("https://server-a.example.invalid/v2/skyblock/bazaar", requestUrls[0])
            assertEquals("https://server-b.example.invalid/v2/skyblock/bazaar", requestUrls[1])
            assertEquals("https://server-b.example.invalid/v2/skyblock/bazaar", requestUrls[2])
        } finally {
            source.stop()
        }
    }

    @Test
    fun `Issue 104 rejects isolated lagging CDN edges, recovers after 3 consistent older ticks, and resets on URL change`() {
        val clock = AtomicLong(6_000_000L)
        val currentCfg = AtomicReference(ModConfig(apiBaseUrl = "https://api.hypixel.net", bazaarApiPollIntervalSec = 15))
        val emitted = CopyOnWriteArrayList<MarketSnapshot>()
        val responses = ArrayDeque<Pair<Long?, Double>>(
            listOf(
                (clock.get() + 3_600_000L) to 500.0, // Poll 1: bogus future timestamp (+1h)
                (clock.get() - 40_000L) to 410.0, // Poll 2: older #1 -> rejected as lagging edge
                (clock.get() - 20_000L) to 420.0, // Poll 3: older #2 -> rejected as lagging edge
                (clock.get() - 1_000L) to 430.0, // Poll 4: older #3 (consistent advancing timeline) -> timeline-reset ACCEPTED!
                (clock.get() - 25_000L) to 390.0, // Poll 5: single isolated lagging edge -> rejected!
                null to 550.0, // Poll 6: missing lastUpdated -> accepted, apiLastUpdatedEpochMs=0L
                (clock.get() - 100_000L) to 300.0, // Poll 7: after apiBaseUrl switch -> accepted immediately!
            ),
        )

        val source = HypixelBazaarApiSource(
            configProvider = { currentCfg.get() },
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

        // Poll 1: future spike accepted initially
        source.requestRefresh()
        assertEquals(500.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)

        // Polls 2 & 3: first two older responses are ignored (lagging-edge protection)
        source.requestRefresh()
        source.requestRefresh()
        assertEquals(1, emitted.size)
        assertEquals(500.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)

        // Poll 4: 3rd consecutive advancing older response triggers timeline reset so prices don't freeze for 1h
        source.requestRefresh()
        assertEquals(2, emitted.size)
        assertEquals(430.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)

        // Poll 5: single isolated lagging edge is still rejected
        source.requestRefresh()
        assertEquals(2, emitted.size)
        assertEquals(430.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)

        // Poll 6: missing lastUpdated -> apiLastUpdatedEpochMs=0L, freshnessEpochMs() still works via capturedAtEpochMs
        source.requestRefresh()
        assertEquals(3, emitted.size)
        assertEquals(0L, source.latestSnapshot()?.apiLastUpdatedEpochMs)
        assertEquals(clock.get(), source.latestSnapshot()?.freshnessEpochMs())
        assertEquals(550.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)

        // Poll 7: switch apiBaseUrl -> resets state and accepts older timestamp immediately
        currentCfg.set(currentCfg.get().copy(apiBaseUrl = "https://clone.example.invalid"))
        source.requestRefresh()
        assertEquals(4, emitted.size)
        assertEquals(300.0, source.latestSnapshot()?.quotes?.get("WHEAT")?.buyOrderPrice)
    }

    @Test
    fun `Issue 105 AppConfig clamps poll min to 10 and computes effectiveStaleDataThresholdSec without mutating stored stale threshold`() {
        val lowPoll = AppConfig(dataSource = DataSourceConfig(bazaarApiPollIntervalSec = 5, staleDataThresholdSec = 120)).validated()
        assertEquals(10, lowPoll.config.dataSource.bazaarApiPollIntervalSec)
        assertEquals(120, lowPoll.config.dataSource.staleDataThresholdSec)
        assertEquals(120, lowPoll.config.dataSource.effectiveStaleDataThresholdSec)

        // Dragging poll up to 600 and back down to 15 must NEVER permanently mutate stored staleDataThresholdSec
        val draggedHigh = AppConfig(dataSource = DataSourceConfig(bazaarApiPollIntervalSec = 600, staleDataThresholdSec = 120)).validated().config
        assertEquals(120, draggedHigh.dataSource.staleDataThresholdSec, "Stored staleDataThresholdSec must stay 120")
        assertEquals(645, draggedHigh.dataSource.effectiveStaleDataThresholdSec, "Effective threshold adds 45s margin over 600s poll")

        val draggedBack = draggedHigh.copy(dataSource = draggedHigh.dataSource.copy(bazaarApiPollIntervalSec = 15)).validated().config
        assertEquals(120, draggedBack.dataSource.staleDataThresholdSec)
        assertEquals(120, draggedBack.dataSource.effectiveStaleDataThresholdSec)

        // Low stale=15 with poll=10 gets effective 70s (25s aligned + 45s margin); max poll=3600 gets 3645s
        val tightStale = AppConfig(dataSource = DataSourceConfig(bazaarApiPollIntervalSec = 10, staleDataThresholdSec = 15)).validated().config
        assertEquals(15, tightStale.dataSource.staleDataThresholdSec)
        assertEquals(70, tightStale.dataSource.effectiveStaleDataThresholdSec)

        val maxPoll = AppConfig(dataSource = DataSourceConfig(bazaarApiPollIntervalSec = 3_600, staleDataThresholdSec = 120)).validated().config
        assertEquals(120, maxPoll.dataSource.staleDataThresholdSec)
        assertEquals(3_645, maxPoll.dataSource.effectiveStaleDataThresholdSec)
    }
}
