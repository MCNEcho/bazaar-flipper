package com.bazaarflipper

import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.OrderOutbidDetector
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.TrackedOrder
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.HypixelBazaarApiSource
import com.bazaarflipper.market.MarketPulseTracker
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.OrderBookLevel
import com.bazaarflipper.market.PriceTrend
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Paths

class MarketIntelligenceUpgradesTest {
    @Test
    fun `computeNextPollEpochMs aligns to Cache-Control and Age, backs off on unchanged lastUpdated, and enforces 10s floor`() {
        val now = 1_000_000L
        // max-age=20, Age=5 -> remaining 15s + 1s = 16s
        val aligned = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 5_000L,
            previousLastUpdatedMs = now - 25_000L,
            cacheControlHeader = "public, max-age=20",
            ageHeader = "5",
            minIntervalMs = 10_000L,
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 16_000L, aligned)

        // Smaller of s-maxage / max-age is honored & enforces 10s minimum floor even when TTL is 0
        val floored = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now,
            previousLastUpdatedMs = now - 20_000L,
            cacheControlHeader = "public, s-maxage=3, max-age=60",
            ageHeader = "3",
        )
        assertEquals(now + 10_000L, floored)

        // Unchanged lastUpdated backs off gently by +5s
        val backoff = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 5_000L,
            previousLastUpdatedMs = now - 5_000L,
            cacheControlHeader = null,
            ageHeader = null,
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 20_000L, backoff)

        // Issue #100: Live Hypixel Cache-Control ("public, max-age=60, s-maxage=300") must not trap
        // polling at 60s when backend refreshes every ~20s.
        val hypixelHeader = "public, max-age=60, s-maxage=300"
        // Poll 1 (no previousLastUpdatedMs yet): falls back to configured 15s instead of clamping to 60s
        val firstPoll = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 12_000L,
            previousLastUpdatedMs = 0L,
            cacheControlHeader = hypixelHeader,
            ageHeader = "11",
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 15_000L, firstPoll)

        // Poll 2 (observed 20s cadence, Age=6, clockAge=7s): max(6,7)=7s -> aligns to 20 - 7 + 1 = 14s (exact lastUpdated+21s)
        val alignedPhase = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now + 15_000L,
            lastUpdatedMs = now + 8_000L,
            previousLastUpdatedMs = now - 12_000L,
            cacheControlHeader = hypixelHeader,
            ageHeader = "6",
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 15_000L + 14_000L, alignedPhase)

        // Poll 3 (observed 20s cadence, Age=1, clockAge=2s): max(1,2)=2s -> aligns to 20 - 2 + 1 = 19s (exact lastUpdated+21s)
        val steadyState = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now + 30_000L,
            lastUpdatedMs = now + 28_000L,
            previousLastUpdatedMs = now + 8_000L,
            cacheControlHeader = hypixelHeader,
            ageHeader = "1",
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 30_000L + 19_000L, steadyState)

        // Self-healing after a 90s network stall: ignores the 100s gap and returns to 15s instead of ratcheting to 60s
        val postStall = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now + 120_000L,
            lastUpdatedMs = now + 111_000L,
            previousLastUpdatedMs = now + 11_000L,
            cacheControlHeader = hypixelHeader,
            ageHeader = "9",
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 120_000L + 15_000L, postStall)

        // Clock-skew resilience: even if local clock is +5m ahead of Hypixel, Age header keeps 20s cadence accurate
        val clockSkewed = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now + 300_000L,
            lastUpdatedMs = now + 20_000L,
            previousLastUpdatedMs = now,
            cacheControlHeader = hypixelHeader,
            ageHeader = "4",
            configuredIntervalMs = 15_000L,
        )
        assertEquals(now + 300_000L + 17_000L, clockSkewed)

        // Slower user-configured poll interval (> 25s) is respected instead of speeding up
        val customSlow = HypixelBazaarApiSource.computeNextPollEpochMs(
            nowMs = now,
            lastUpdatedMs = now - 5_000L,
            previousLastUpdatedMs = now - 25_000L,
            cacheControlHeader = hypixelHeader,
            ageHeader = "5",
            configuredIntervalMs = 45_000L,
        )
        assertEquals(now + 45_000L, customSlow)

        // parseBazaarResponse populates apiLastUpdatedEpochMs and full OrderBookLevel lists
        val json = """
            {
              "success": true,
              "lastUpdated": 1735200012345,
              "products": {
                "SEEDS": {
                  "product_id": "SEEDS",
                  "buy_summary": [
                    { "amount": 500000, "pricePerUnit": 0.9, "orders": 20 },
                    { "amount": 554602, "pricePerUnit": 2.1, "orders": 31 },
                    { "amount": 90000, "pricePerUnit": 5.0, "orders": 10 }
                  ],
                  "sell_summary": [
                    { "amount": 1000, "pricePerUnit": 0.7, "orders": 4 }
                  ],
                  "quick_status": {
                    "productId": "SEEDS",
                    "buyPrice": 0.9,
                    "sellPrice": 0.7,
                    "buyVolume": 1144602,
                    "sellVolume": 1000,
                    "buyMovingWeek": 168000,
                    "sellMovingWeek": 168000,
                    "buyOrders": 61,
                    "sellOrders": 4
                  }
                }
              }
            }
        """.trimIndent()
        val snap = HypixelBazaarApiSource.parseBazaarResponse(json)
        assertEquals(1735200012345L, snap.apiLastUpdatedEpochMs)
        assertEquals(3, snap.quotes.getValue("SEEDS").sellOfferLevels.size)
        assertEquals(1, snap.quotes.getValue("SEEDS").buyOrderLevels.size)
    }

    @Test
    fun `OrderOutbidDetector computes exact outbidByCoins, ordersAhead, itemsAhead on both sides and notifyBackgroundOutbid triggers OPEN_MANAGE`() {
        val quote = BazaarQuote(
            itemId = "SEEDS",
            displayName = "Seeds",
            buyOrderPrice = 1.5,
            sellOfferPrice = 0.9,
            buyVolumePerHour = 10_000.0,
            sellVolumePerHour = 10_000.0,
            buyOrderCount = 10,
            sellOrderCount = 61,
            buyOrderLevels = listOf(
                OrderBookLevel(1.5, 1_200L, 5),
                OrderBookLevel(1.2, 800L, 3),
                OrderBookLevel(0.7, 500L, 2),
            ),
            sellOfferLevels = listOf(
                OrderBookLevel(0.9, 500_000L, 20),
                OrderBookLevel(2.1, 554_602L, 31),
                OrderBookLevel(4.2, 10_000L, 10),
            ),
        )

        val sellOrder = TrackedOrder("SELL:SEEDS", "SELL", "Seeds", expectedPrice = 4.2, quantity = 128, placedAtEpochMs = 1_000L)
        val sellOutbid = OrderOutbidDetector.evaluate(sellOrder, quote)!!
        assertEquals(3.3, sellOutbid.outbidByCoins, 1e-6)
        assertEquals(51, sellOutbid.ordersAhead)
        assertEquals(1_054_602L, sellOutbid.itemsAhead)
        assertTrue(sellOutbid.formatAlert().contains("51 orders"))
        assertTrue(sellOutbid.formatAlert().contains("1,054,602 items ahead"))

        val buyOrder = TrackedOrder("BUY:SEEDS", "BUY", "Seeds", expectedPrice = 0.7, quantity = 128, placedAtEpochMs = 1_000L)
        val buyOutbid = OrderOutbidDetector.evaluate(buyOrder, quote)!!
        assertEquals(0.8, buyOutbid.outbidByCoins, 1e-6)
        assertEquals(8, buyOutbid.ordersAhead)
        assertEquals(2_000L, buyOutbid.itemsAhead)

        // Front-of-queue orders return null
        val frontSell = sellOrder.copy(expectedPrice = 0.9)
        assertNull(OrderOutbidDetector.evaluate(frontSell, quote))
        val frontBuy = buyOrder.copy(expectedPrice = 1.5)
        assertNull(OrderOutbidDetector.evaluate(frontBuy, quote))

        // Background outbid immediately forces OPEN_MANAGE after current BUY completes!
        val res = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        val root = if (res != null && res.protocol == "file") Paths.get(res.toURI()) else Paths.get("src/test/resources/fixtures/bazaar-captures")
        val ordersEmpty = BazaarScreenClassifier.classify(ScreenCaptureCodec.fromJson(Files.readString(root.resolve("session-20261225-055812/021-co-op-bazaar-orders.json"), StandardCharsets.UTF_8))).copy(activeOrders = emptyList())
        val mainAdv = BazaarScreenClassifier.classify(ScreenCaptureCodec.fromJson(Files.readString(root.resolve("session-20261225-055615/001-bazaar-oddities.json"), StandardCharsets.UTF_8)))
        val confirmBuy = BazaarScreenClassifier.classify(ScreenCaptureCodec.fromJson(Files.readString(root.resolve("session-20261225-055812/007-confirm-buy-order.json"), StandardCharsets.UTF_8))).copy(hasCooldownWarning = false, confirmUnitPrice = 10_000.0)
        val cands = (1..3).map { i ->
            FlipCandidate("item_$i", "Item $i", 10_000.0, 11_000.0, 10_000.0, 11_000.0, 1_000.0, 0.01, 110.0, 890.0, 8.9, 500.0, false, 5, 5, 5, 50_000.0, 1.0, 4_450.0, 200_000.0, 200_000.0)
        }
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 50L }, livePurseProvider = { 50_000_000.0 }, maxActiveOrdersProvider = { 5 })
        engine.startAutoFlipPortfolio { ex -> cands.filter { it.itemId !in ex } }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        engine.tick(ordersEmpty, false) // starts Item 1 BUY
        nowMs += 100L
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Buy Order Setup! 5x Item 1 for 50,000 coins.")
        engine.notifyBackgroundOutbid()
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(null, false))
        assertEquals("OPEN_MANAGE", engine.status().step)
    }

    @Test
    fun `MarketPulseTracker caps ring buffer at 40, ignores duplicate lastUpdated, detects churn and trends, and shifts FlipScorer rank`() {
        val tracker = MarketPulseTracker()
        val baseTs = 1_735_200_000_000L

        // Push 100 unique snapshots -> ring buffer stays capped at MAX_SAMPLES (40)
        for (i in 0 until 100) {
            val ts = baseTs + i * 15_000L
            val stableQ = BazaarQuote("LOW_CHURN", "Low Churn", 10_000.0, 11_000.0 + if (i == 99) 400.0 else 0.0, 500.0, 500.0, 5, 5, nearTopBuyOrders = 2, nearTopSellOrders = 2)
            val noisyQ = BazaarQuote("HIGH_CHURN", "High Churn", 10_000.0 - if (i == 99) 400.0 else 0.0, 11_000.0 - if (i == 99) 400.0 else 0.0, 500.0, 500.0, 5, 5, nearTopBuyOrders = 2 + (i % 5) * 4, nearTopSellOrders = 2 + (i % 4) * 5)
            assertTrue(tracker.recordSnapshot(MarketSnapshot("api", ts, mapOf("LOW_CHURN" to stableQ, "HIGH_CHURN" to noisyQ), apiLastUpdatedEpochMs = ts)))
        }
        assertEquals(MarketPulseTracker.MAX_SAMPLES, tracker.sampleCountFor("LOW_CHURN"))

        // Duplicate apiLastUpdatedEpochMs rejected
        val dupTs = baseTs + 99 * 15_000L
        assertFalse(tracker.recordSnapshot(MarketSnapshot("api", dupTs + 5_000L, emptyMap(), apiLastUpdatedEpochMs = dupTs)))

        val lowPulse = tracker.pulseFor("LOW_CHURN")!!
        val highPulse = tracker.pulseFor("HIGH_CHURN")!!
        assertEquals(PriceTrend.RISING, lowPulse.trend)
        assertEquals(PriceTrend.FALLING, highPulse.trend)
        assertTrue(highPulse.extraOrdersInWindow > lowPulse.extraOrdersInWindow + 50.0)
        assertTrue(lowPulse.sellDeviationPct > 1.5)
        assertTrue(highPulse.sellDeviationPct < -1.5)

        // FlipScorer ranks equal-margin low-churn rising item ahead of high-churn falling item!
        val equalLow = BazaarQuote("LOW_CHURN", "Low Churn", 10_000.0, 11_000.0, 500.0, 500.0, 5, 5, nearTopBuyOrders = 3, nearTopSellOrders = 3, nearTopBuyUnits = 20L, nearTopSellUnits = 20L)
        val equalHigh = equalLow.copy(itemId = "HIGH_CHURN", displayName = "High Churn")
        val cfg = ModConfig(minMarginCoins = 0.0, minMarginPercent = 0.0, minHourlyVolume = 1.0, minEstimatedProfitPerHour = 0.0, requireVerifiedBazaarCatalog = false)
        val ranked = FlipScorer.rankFlips(
            MarketSnapshot("api", dupTs, mapOf("LOW_CHURN" to equalLow, "HIGH_CHURN" to equalHigh)),
            cfg,
            marketPulses = tracker.allPulses(),
        )
        assertEquals(listOf("LOW_CHURN", "HIGH_CHURN"), ranked.map { it.itemId })
        assertNotNull(ranked[0].marketPulse)
        assertTrue(ranked[0].score > ranked[1].score * 1.5)
    }
}
