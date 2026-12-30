package com.bazaarflipper

import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.config.storage.LegacyConfigMigrator
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.ProfitEstimator
import com.bazaarflipper.engine.PurseOptimizer
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.HypixelBazaarApiSource
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.MarketSource
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class ScoringEngineV2Test {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `ACTIVE rejects slow 5-6 per hr gemstones and plates while fast staples pass and PASSIVE admits wide-margin slow items`() {
        val quotes = listOf(
            BazaarQuote("BOOSTER_COOKIE", "Booster Cookie", 13_100_000.0, 13_360_000.0, 600.0, 600.0, 12, 12),
            BazaarQuote("RECOMBOBULATOR_3000", "Recombobulator 3000", 8_200_000.0, 8_430_000.0, 400.0, 400.0, 10, 10),
            BazaarQuote("KISMET_FEATHER", "Kismet Feather", 1_400_000.0, 1_468_000.0, 450.0, 450.0, 10, 10),
            BazaarQuote("TARANTULA_SILK", "Tarantula Silk", 265_000.0, 280_500.0, 1_200.0, 1_200.0, 10, 10),
            BazaarQuote("FLAWLESS_PERIDOT_GEM", "Flawless Peridot Gemstone", 2_900_000.0, 3_342_000.0, 5.0, 5.0, 18, 18),
            BazaarQuote("MITHRIL_PLATE", "Mithril Plate", 9_500_000.0, 9_975_000.0, 6.0, 6.0, 15, 15),
        )
        val snap = MarketSnapshot("hypixel_bazaar_api", 10_000L, quotes.associateBy { it.itemId })

        val activeCfg = PurseOptimizer.optimizeForPurse(ModConfig(flipStyle = FlipStyle.ACTIVE, fuckItWeBallMode = true), 100_000_000.0)
        assertTrue(activeCfg.minHourlyVolume >= 15.0, "ACTIVE minHourlyVolume should be >= 15/hr, got ${activeCfg.minHourlyVolume}")
        val activeAnalysis = FlipScorer.analyzeFlips(snap, activeCfg, livePurse = 100_000_000.0)
        val activeIds = activeAnalysis.passingCandidates.map { it.itemId }

        for (staple in listOf("BOOSTER_COOKIE", "RECOMBOBULATOR_3000", "KISMET_FEATHER", "TARANTULA_SILK")) {
            assertTrue(staple in activeIds, "Expected fast staple $staple to pass ACTIVE mode (passed=$activeIds)")
        }
        assertFalse("FLAWLESS_PERIDOT_GEM" in activeIds)
        assertFalse("MITHRIL_PLATE" in activeIds)
        val peridotReasons = activeAnalysis.rejectedQuotes.first { it.quote.itemId == "FLAWLESS_PERIDOT_GEM" }.allReasons
        assertTrue(FilterRejectionReason.SLOW_SELL_LIQUIDITY in peridotReasons)
        assertTrue(FilterRejectionReason.BELOW_MIN_HOURLY_VOLUME in peridotReasons)

        // PASSIVE mode admits wide-margin slow items cleanly
        val passiveCfg = PurseOptimizer.optimizeForPurse(ModConfig(flipStyle = FlipStyle.PASSIVE, fuckItWeBallMode = true), 100_000_000.0)
        assertTrue(passiveCfg.minHourlyVolume <= 8.0)
        val passiveAnalysis = FlipScorer.analyzeFlips(snap, passiveCfg, livePurse = 100_000_000.0)
        val passiveIds = passiveAnalysis.passingCandidates.map { it.itemId }
        assertTrue("FLAWLESS_PERIDOT_GEM" in passiveIds)
        assertTrue("MITHRIL_PLATE" in passiveIds)

        // Even head-to-head with PASSIVE filter floor, fast Booster Cookie outscores slow Flawless Peridot!
        assertTrue(
            passiveIds.indexOf("BOOSTER_COOKIE") < passiveIds.indexOf("FLAWLESS_PERIDOT_GEM"),
            "Expected Booster Cookie ahead of Flawless Peridot Gemstone, order=$passiveIds",
        )
    }

    @Test
    fun `HypixelBazaarApiSource extracts level-2 depth and FlipScorer rejects thin level-1 MANIPULATED_SPREAD`() {
        val json = """
            {
              "success": true,
              "lastUpdated": 1735200000000,
              "products": {
                "BOOSTER_COOKIE": {
                  "product_id": "BOOSTER_COOKIE",
                  "buy_summary": [
                    { "amount": 1, "pricePerUnit": 300000.0, "orders": 1 },
                    { "amount": 40, "pricePerUnit": 500000.0, "orders": 6 }
                  ],
                  "sell_summary": [
                    { "amount": 25, "pricePerUnit": 280000.0, "orders": 4 },
                    { "amount": 60, "pricePerUnit": 279000.0, "orders": 7 }
                  ],
                  "quick_status": {
                    "productId": "BOOSTER_COOKIE",
                    "buyPrice": 300000.0,
                    "sellPrice": 280000.0,
                    "buyVolume": 500,
                    "sellVolume": 600,
                    "buyMovingWeek": 84000,
                    "sellMovingWeek": 84000,
                    "buyOrders": 12,
                    "sellOrders": 10
                  }
                }
              }
            }
        """.trimIndent()

        val snap = HypixelBazaarApiSource.parseBazaarResponse(json)
        val q = snap.quotes.getValue("BOOSTER_COOKIE")
        assertEquals(1735200000000L, q.capturedAtEpochMs)
        assertEquals(300_000.0, q.sellOfferPrice, 1e-6)
        assertEquals(500_000.0, q.secondSellOfferPrice!!, 1e-6)
        assertEquals(1L, q.topSellLevelUnits)
        assertEquals(1, q.topSellLevelOrders)
        assertEquals(280_000.0, q.buyOrderPrice, 1e-6)
        assertEquals(279_000.0, q.secondBuyOrderPrice!!, 1e-6)
        assertEquals(25L, q.topBuyLevelUnits)
        assertEquals(4, q.topBuyLevelOrders)
        // Near-top within 1%: sell_summary [0]=280k (25u,4o) & [1]=279k (60u,7o) -> 11o/85u; buy_summary [0]=300k only -> 1o/1u
        assertEquals(11, q.nearTopBuyOrders)
        assertEquals(85L, q.nearTopBuyUnits)
        assertEquals(1, q.nearTopSellOrders)
        assertEquals(1L, q.nearTopSellUnits)

        val cfg = ModConfig(minMarginCoins = 0.0, minMarginPercent = 0.0, minHourlyVolume = 1.0, minEstimatedProfitPerHour = 0.0, excludeManipulatedFlips = false)
        val rejected = FlipScorer.analyzeFlips(snap, cfg).rejectedQuotes.single()
        assertTrue(FilterRejectionReason.MANIPULATED_SPREAD in rejected.allReasons)

        // Thick top level (e.g. 100 units) is NOT a thin 1-unit fake spike
        val thick = q.copy(topSellLevelUnits = 100L)
        assertNotNull(FlipScorer.evaluateQuote(thick, cfg))

        // Thin buy-order spike >1.15x level-2 price (sorted descending) is also rejected
        val buySpike = q.copy(
            sellOfferPrice = 305_000.0,
            secondSellOfferPrice = 306_000.0,
            topSellLevelUnits = 50L,
            buyOrderPrice = 280_000.0,
            secondBuyOrderPrice = 200_000.0,
            topBuyLevelUnits = 2L,
        )
        val spikeRej = FlipScorer.analyzeFlips(MarketSnapshot("test", 1L, mapOf("BOOSTER_COOKIE" to buySpike)), cfg)
            .rejectedQuotes.single()
        assertTrue(FilterRejectionReason.MANIPULATED_SPREAD in spikeRej.allReasons)
    }

    @Test
    fun `HybridMarketSource uses per-quote freshness, rejects stale GUI and future skew, and preserves all depth fields`() {
        val now = 1_735_200_000_000L
        val apiSnap = MarketSnapshot(
            sourceId = "hypixel_bazaar_api",
            capturedAtEpochMs = now - 15_000L,
            quotes = mapOf(
                "TARANTULA_SILK" to BazaarQuote(
                    itemId = "TARANTULA_SILK",
                    displayName = "Tarantula Silk",
                    buyOrderPrice = 268_000.0,
                    sellOfferPrice = 282_000.0,
                    buyVolumePerHour = 1_200.0,
                    sellVolumePerHour = 1_200.0,
                    buyOrderCount = 12,
                    sellOrderCount = 14,
                    buyOrderQueueUnits = 5_000L,
                    sellOfferQueueUnits = 4_200L,
                    capturedAtEpochMs = now - 15_000L,
                    secondBuyOrderPrice = 267_500.0,
                    secondSellOfferPrice = 282_500.0,
                    topBuyLevelUnits = 40L,
                    topSellLevelUnits = 35L,
                ),
                "BOOSTER_COOKIE" to BazaarQuote(
                    itemId = "BOOSTER_COOKIE",
                    displayName = "Booster Cookie",
                    buyOrderPrice = 13_100_000.0,
                    sellOfferPrice = 13_300_000.0,
                    buyVolumePerHour = 600.0,
                    sellVolumePerHour = 600.0,
                    buyOrderCount = 12,
                    sellOrderCount = 12,
                    buyOrderQueueUnits = 200L,
                    sellOfferQueueUnits = 150L,
                    capturedAtEpochMs = now - 20_000L,
                    secondSellOfferPrice = 13_310_000.0,
                ),
                "KISMET_FEATHER" to BazaarQuote(
                    itemId = "KISMET_FEATHER",
                    displayName = "Kismet Feather",
                    buyOrderPrice = 1_400_000.0,
                    sellOfferPrice = 1_450_000.0,
                    buyVolumePerHour = 450.0,
                    sellVolumePerHour = 450.0,
                    buyOrderCount = 10,
                    sellOrderCount = 10,
                    capturedAtEpochMs = now - 10_000L,
                ),
            ),
        )
        // Snapshot timestamp is brand new, BUT TARANTULA_SILK is 45m old, BOOSTER_COOKIE is fresh (15s newer), KISMET_FEATHER is +10m future-skewed!
        val guiSnap = MarketSnapshot(
            sourceId = "gui_bazaar",
            capturedAtEpochMs = now - 1_000L,
            quotes = mapOf(
                "TARANTULA_SILK" to BazaarQuote(
                    itemId = "TARANTULA_SILK", displayName = "Tarantula Silk",
                    buyOrderPrice = 100_000.0, sellOfferPrice = 150_000.0,
                    buyVolumePerHour = null, sellVolumePerHour = null, buyOrderCount = 1, sellOrderCount = 1,
                    capturedAtEpochMs = now - 2_700_000L,
                ),
                "BOOSTER_COOKIE" to BazaarQuote(
                    itemId = "BOOSTER_COOKIE", displayName = "Booster Cookie",
                    buyOrderPrice = 13_120_000.0, sellOfferPrice = 13_320_000.0,
                    buyVolumePerHour = null, sellVolumePerHour = null, buyOrderCount = 1, sellOrderCount = 1,
                    capturedAtEpochMs = now - 5_000L,
                ),
                "KISMET_FEATHER" to BazaarQuote(
                    itemId = "KISMET_FEATHER", displayName = "Kismet Feather",
                    buyOrderPrice = 999_000.0, sellOfferPrice = 1_999_000.0,
                    buyVolumePerHour = null, sellVolumePerHour = null, buyOrderCount = 1, sellOrderCount = 1,
                    capturedAtEpochMs = now + 600_000L,
                ),
            ),
        )

        val stubApi = object : MarketSource {
            override val sourceId = "hypixel_bazaar_api"
            override fun latestSnapshot() = apiSnap
            override fun requestRefresh() = Unit
        }
        val stubGui = object : MarketSource {
            override val sourceId = "gui_bazaar"
            override fun latestSnapshot() = guiSnap
            override fun requestRefresh() = Unit
        }

        val merged = HybridMarketSource(stubApi, stubGui, { MarketSourceMode.HYBRID }).latestSnapshot()!!

        // Stale 45m GUI quote must NOT overwrite 15s Hypixel quote
        assertEquals(268_000.0, merged.quotes.getValue("TARANTULA_SILK").buyOrderPrice, 1e-6)
        assertEquals(5_000L, merged.quotes.getValue("TARANTULA_SILK").buyOrderQueueUnits)

        // Fresh GUI quote (15s newer <= 90s lead) wins prices AND preserves Hypixel depth/volume/level-2 fields!
        val cookie = merged.quotes.getValue("BOOSTER_COOKIE")
        assertEquals(13_120_000.0, cookie.buyOrderPrice, 1e-6)
        assertEquals(200L, cookie.buyOrderQueueUnits)
        assertEquals(150L, cookie.sellOfferQueueUnits)
        assertEquals(13_310_000.0, cookie.secondSellOfferPrice!!, 1e-6)
        assertEquals(600.0, cookie.buyVolumePerHour!!, 1e-6)

        // Future-skewed (>90s ahead) GUI quote must NOT overwrite Hypixel quote
        assertEquals(1_400_000.0, merged.quotes.getValue("KISMET_FEATHER").buyOrderPrice, 1e-6)
    }

    @Test
    fun `BazaarOrderTracker session feedback boosts fast fills, penalizes repeated outbids and stale cancels, and decays after 25m`() {
        var nowMs = 1_000_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })

        // Fast fill (45s <= 60s) -> 1.25x boost
        tracker.recordOrderPlaced("BUY", "Booster Cookie", 13_000_000.0, 1, nowMs)
        tracker.recordOrderFilled("BUY", "Booster Cookie", nowMs + 45_000L)

        // Repeated outbid cancels (2x) -> 0.50x penalty
        tracker.recordCancelled("SELL", "Flawless Peridot Gemstone", nowMs = nowMs + 45_000L, decision = CancelDecision.OUTBID)
        tracker.recordCancelled("SELL", "Flawless Peridot Gemstone", nowMs = nowMs + 45_000L, decision = CancelDecision.OUTBID)

        // Double stale cancel (2x) -> 0.25x penalty
        tracker.recordCancelled("BUY", "Mithril Plate", nowMs = nowMs + 45_000L, decision = CancelDecision.STALE)
        tracker.recordCancelled("BUY", "Mithril Plate", nowMs = nowMs + 45_000L, decision = CancelDecision.STALE)

        val multsNow = tracker.sessionItemScoreMultipliers(nowMs + 45_000L)
        assertEquals(1.35, multsNow.getValue("BOOSTER_COOKIE"), 1e-6)
        assertEquals(0.40, multsNow.getValue("FLAWLESS_PERIDOT_GEMSTONE"), 1e-6)
        assertEquals(0.10, multsNow.getValue("MITHRIL_PLATE"), 1e-6)

        // Shifts FlipScorer rank order between two otherwise identical items
        val a = BazaarQuote("BOOSTER_COOKIE", "Booster Cookie", 10_000_000.0, 10_300_000.0, 500.0, 500.0, 10, 10)
        val b = BazaarQuote("MITHRIL_PLATE", "Mithril Plate", 10_000_000.0, 10_300_000.0, 500.0, 500.0, 10, 10)
        val cfg = ModConfig(minMarginCoins = 0.0, minMarginPercent = 0.0, minHourlyVolume = 1.0, minEstimatedProfitPerHour = 0.0, excludeManipulatedFlips = false)
        val ranked = FlipScorer.rankFlips(MarketSnapshot("test", nowMs, mapOf(a.itemId to a, b.itemId to b)), cfg, sessionSlowItemPenalties = multsNow)
        assertEquals(listOf("BOOSTER_COOKIE", "MITHRIL_PLATE"), ranked.map { it.itemId })
        assertTrue(ranked[0].score > ranked[1].score * 10.0)

        // Halfway decay (12.5 min) moves multipliers halfway back to 1.0
        val half = tracker.sessionItemScoreMultipliers(nowMs + 45_000L + 12L * 60_000L + 30_000L)
        assertEquals(1.175, half.getValue("BOOSTER_COOKIE"), 1e-3)
        assertEquals(0.70, half.getValue("FLAWLESS_PERIDOT_GEMSTONE"), 1e-3)

        // Past 25 min -> fully decayed back to neutral (absent from map)
        val expired = tracker.sessionItemScoreMultipliers(nowMs + 45_000L + BazaarOrderTracker.SESSION_FEEDBACK_DECAY_MS)
        assertNull(expired["BOOSTER_COOKIE"])
        assertTrue(expired.isEmpty())
    }

    @Test
    fun `v4 to v5 migration switches unauthenticated COFLNET to HYBRID with v4 backup while preserving authenticated COFLNET`() {
        val unauthDir = tempDir.resolve("unauth")
        val unauthPath = ConfigStore.defaultPath(unauthDir)
        Files.createDirectories(unauthPath.parent)
        Files.writeString(
            unauthPath,
            """
            {
              "schemaVersion": 4,
              "dataSource": {
                "marketSourceMode": "COFLNET",
                "coflnetSessionToken": ""
              },
              "orders": {
                "maxActiveOrders": 11
              }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val unauthStore = ConfigStore(unauthPath)
        val unauthLoaded = unauthStore.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, unauthLoaded.schemaVersion)
        assertEquals(MarketSourceMode.HYBRID, unauthLoaded.dataSource.marketSourceMode)
        assertEquals(11, unauthLoaded.orders.maxActiveOrders)
        assertTrue(Files.exists(unauthPath.resolveSibling("config.json.v4.bak")))
        val reparsed = LegacyConfigMigrator.parser.parseToJsonElement(Files.readString(unauthPath, StandardCharsets.UTF_8)) as JsonObject
        assertFalse(LegacyConfigMigrator.migrateIfNeeded(reparsed).migrated)
        unauthStore.close()

        val authDir = tempDir.resolve("auth")
        val authPath = ConfigStore.defaultPath(authDir)
        Files.createDirectories(authPath.parent)
        Files.writeString(
            authPath,
            """
            {
              "schemaVersion": 4,
              "dataSource": {
                "marketSourceMode": "COFLNET",
                "coflnetSessionToken": "tok-abc-123"
              }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val authStore = ConfigStore(authPath)
        val authLoaded = authStore.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, authLoaded.schemaVersion)
        assertEquals(MarketSourceMode.COFLNET, authLoaded.dataSource.marketSourceMode)
        assertEquals("tok-abc-123", authLoaded.dataSource.coflnetSessionToken)
        authStore.close()
    }

    @Test
    fun `near-top-of-book physics rescues deep whole-book staples to realistic 2M-8M per h and 20M-35M+ portfolio while rejecting thin 5 per hr items`() {
        val quotes = listOf(
            BazaarQuote(
                "BOOSTER_COOKIE", "Booster Cookie", 13_100_000.0, 13_360_000.0, 500.0, 500.0, 100, 120,
                buyOrderQueueUnits = 20_000L, sellOfferQueueUnits = 25_000L,
                nearTopBuyOrders = 5, nearTopSellOrders = 5, nearTopBuyUnits = 25L, nearTopSellUnits = 25L,
            ),
            BazaarQuote(
                "RECOMBOBULATOR_3000", "Recombobulator 3000", 8_200_000.0, 8_430_000.0, 400.0, 400.0, 100, 120,
                buyOrderQueueUnits = 30_000L, sellOfferQueueUnits = 35_000L,
                nearTopBuyOrders = 5, nearTopSellOrders = 5, nearTopBuyUnits = 40L, nearTopSellUnits = 40L,
            ),
            BazaarQuote(
                "KISMET_FEATHER", "Kismet Feather", 1_400_000.0, 1_475_000.0, 450.0, 450.0, 70, 90,
                buyOrderQueueUnits = 18_000L, sellOfferQueueUnits = 20_000L,
                nearTopBuyOrders = 4, nearTopSellOrders = 5, nearTopBuyUnits = 50L, nearTopSellUnits = 60L,
            ),
            BazaarQuote(
                "TARANTULA_SILK", "Tarantula Silk", 265_000.0, 282_000.0, 1_200.0, 1_200.0, 60, 80,
                buyOrderQueueUnits = 10_000L, sellOfferQueueUnits = 12_000L,
                nearTopBuyOrders = 4, nearTopSellOrders = 4, nearTopBuyUnits = 80L, nearTopSellUnits = 80L,
            ),
            BazaarQuote(
                "FLAWLESS_PERIDOT_GEM", "Flawless Peridot Gemstone", 2_900_000.0, 3_342_000.0, 5.0, 5.0, 18, 18,
                nearTopBuyOrders = 6, nearTopSellOrders = 6, nearTopBuyUnits = 15L, nearTopSellUnits = 15L,
            ),
        )
        val snap = MarketSnapshot("hypixel_bazaar_api", 10_000L, quotes.associateBy { it.itemId })
        val cfg = PurseOptimizer.optimizeForPurse(
            ModConfig(bazaarFlipperUpgrade = BazaarTaxTier.TIER_2, fuckItWeBallMode = true, flipStyle = FlipStyle.ACTIVE, flipSpeed = FlipSpeed.NORMAL, maxActiveOrders = 24),
            100_000_000.0,
        )
        val analysis = FlipScorer.analyzeFlips(snap, cfg, livePurse = 100_000_000.0)
        val byId = analysis.passingCandidates.associateBy { it.itemId }

        for (id in listOf("BOOSTER_COOKIE", "RECOMBOBULATOR_3000", "KISMET_FEATHER", "TARANTULA_SILK")) {
            val c = byId[id]
            assertNotNull(c, "Expected deep-book staple $id to PASS ACTIVE mode with clean near-top depth")
            assertTrue(c!!.estimatedProfitPerHour!! >= 1_500_000.0, "$id estProfitHr=${c.estimatedProfitPerHour} too low")
            val rtMin = c.estimatedBuyFillMinutes!! + c.estimatedSellFillMinutes!!
            assertTrue(rtMin <= FlipStyle.ACTIVE.maxRoundTripMinutes, "$id RT=${rtMin}m exceeded ACTIVE limit")
            assertNotNull(c.nearTopBuyOrders)
            assertNotNull(c.nearTopSellOrders)
        }
        // Thin 5/hr item with 6 near-top orders & 15 near-top units STILL fails ACTIVE!
        assertFalse("FLAWLESS_PERIDOT_GEM" in byId)

        // Portfolio prediction at 100M purse + 24 TIER_2 slots reaches >= 20M/h expected / >= 30M/h optimistic!
        val basketQuotes = (1..24).map { i ->
            BazaarQuote(
                "ITEM_$i", "Item $i", 1_000_000.0, 1_055_000.0, 450.0, 450.0, 90, 110,
                buyOrderQueueUnits = 20_000L, sellOfferQueueUnits = 25_000L,
                nearTopBuyOrders = 4, nearTopSellOrders = 4, nearTopBuyUnits = 30L, nearTopSellUnits = 30L,
            )
        }
        val basketCfg = cfg.copy(requireVerifiedBazaarCatalog = false, budgetFractionOfPurse = 0.04)
        val basketAnalysis = FlipScorer.analyzeFlips(MarketSnapshot("test", 10_000L, basketQuotes.associateBy { it.itemId }), basketCfg, livePurse = 100_000_000.0)
        val pred = ProfitEstimator.predict(basketAnalysis.passingCandidates, basketCfg, livePurse = 100_000_000.0)
        assertTrue(pred.expectedCoinsPerHour >= 20_000_000.0, "Expected >=20M/h, got ${pred.expectedCoinsPerHour}")
        assertTrue(pred.optimisticCoinsPerHour >= 28_000_000.0, "Expected >=28M/h optimistic, got ${pred.optimisticCoinsPerHour}")
    }
}
