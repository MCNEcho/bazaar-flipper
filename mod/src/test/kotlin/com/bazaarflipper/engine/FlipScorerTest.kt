package com.bazaarflipper.engine

import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.MarketSnapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.floor
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min

class FlipScorerTest {
    private fun quote(
        itemId: String = "ENCHANTED_DIAMOND",
        displayName: String = "Enchanted Diamond",
        buyOrderPrice: Double = 1000.0,
        sellOfferPrice: Double = 1100.0,
        buyVolumePerHour: Double? = 400.0,
        sellVolumePerHour: Double? = 800.0,
        buyOrderCount: Int = 10,
        sellOrderCount: Int = 12,
    ) = BazaarQuote(
        itemId = itemId,
        displayName = displayName,
        buyOrderPrice = buyOrderPrice,
        sellOfferPrice = sellOfferPrice,
        buyVolumePerHour = buyVolumePerHour,
        sellVolumePerHour = sellVolumePerHour,
        buyOrderCount = buyOrderCount,
        sellOrderCount = sellOrderCount,
    )

    @Test
    fun `computes exact formulas with undercut enabled across all tax tiers`() {
        val sample = quote(
            buyOrderPrice = 10_000.0,
            sellOfferPrice = 11_000.0,
            buyVolumePerHour = 1_000.0,
            sellVolumePerHour = 600.0,
        )

        val expectedByTier = mapOf(
            BazaarTaxTier.NONE to 0.0125,
            BazaarTaxTier.TIER_1 to 0.01125,
            BazaarTaxTier.TIER_2 to 0.0100,
        )

        for ((tier, expectedRate) in expectedByTier) {
            val candidate = FlipScorer.evaluateQuote(
                sample,
                ModConfig(
                    bazaarFlipperUpgrade = tier,
                    minMarginCoins = 0.0,
                    minMarginPercent = 0.0,
                    minHourlyVolume = 1.0,
                    minEstimatedProfitPerHour = 0.0,
                    applyUndercut = true,
                ),
            )
            assertNotNull(candidate, "Expected candidate for $tier")
            candidate!!

            val entry = 10_000.1
            val exit = 10_999.9
            val taxPerUnit = exit * expectedRate
            val netProfit = exit * (1.0 - expectedRate) - entry
            val marginPercent = (netProfit / entry) * 100.0
            val effectiveVol = 600.0
            val compShare = 0.15 / (1.0 + 5 * 0.08) // min(10,6)=6 near-top orders fallback
            val realisticBuy = 1_000.0 * compShare
            val realisticSell = 600.0 * compShare
            val sideSellCap = floor(realisticSell * ((FlipStyle.ACTIVE.maxSellFillMinutes - 0.75) / 60.0))
            val rtCap = floor((FlipStyle.ACTIVE.maxRoundTripMinutes - 1.5) / ((60.0 / realisticBuy) + (60.0 / realisticSell)))
            val qty = min(min(min(floor(50_000_000.0 / entry), floor(effectiveVol * 0.15)), max(1.0, min(sideSellCap, rtCap))), 71_680.0).toInt()
            val capitalReq = entry * qty
            val estBuyMin = (qty / realisticBuy) * 60.0 + 0.75
            val estSellMin = (qty / realisticSell) * 60.0 + 0.75
            val rtMin = estBuyMin + estSellMin
            val liqBounded = netProfit * min(realisticBuy, realisticSell)
            val realizedSlotHr = (netProfit * qty) / ((rtMin + 2.0) / 60.0)
            val estProfitPerHr = min(liqBounded, realizedSlotHr * 1.5)
            val velocity = estProfitPerHr / capitalReq
            val orderProfitFactor = (0.75 + 0.25 * ln1p((netProfit * qty) / 50_000.0)).coerceIn(0.75, 1.85)
            val expectedScore = estProfitPerHr * orderProfitFactor

            assertEquals(entry, candidate.entryBuyPrice, 1e-9)
            assertEquals(exit, candidate.exitSellPrice, 1e-9)
            assertEquals(exit - entry, candidate.grossSpread, 1e-9)
            assertEquals(expectedRate, candidate.taxRate, 1e-12)
            assertEquals(taxPerUnit, candidate.taxPerUnit, 1e-9)
            assertEquals(netProfit, candidate.netProfitPerUnit, 1e-9)
            assertEquals(marginPercent, candidate.netMarginPercent, 1e-9)
            assertEquals(effectiveVol, candidate.effectiveHourlyVolume!!, 1e-9)
            assertFalse(candidate.volumeUnknown)
            assertEquals(qty, candidate.recommendedQuantity)
            assertEquals(capitalReq, candidate.capitalRequired, 1e-9)
            assertEquals(velocity, candidate.capitalVelocity, 1e-9)
            assertEquals(netProfit * qty, candidate.estimatedTotalProfit, 1e-9)
            assertEquals(estProfitPerHr, candidate.estimatedProfitPerHour!!, 1e-9)
            assertEquals(expectedScore, candidate.score, 1e-9)
        }
    }

    @Test
    fun `effectiveHourlyVolume always uses lower of both sides and treats single null side as unknown`() {
        val baseCfg = ModConfig(
            preferKnownVolume = false,
            minMarginCoins = 0.0,
            minMarginPercent = 0.0,
            minHourlyVolume = 0.0,
            minEstimatedProfitPerHour = 0.0,
            applyUndercut = false,
        )

        val buyLower = FlipScorer.evaluateQuote(
            quote(buyVolumePerHour = 120.0, sellVolumePerHour = 900.0),
            baseCfg,
        )!!
        assertEquals(120.0, buyLower.effectiveHourlyVolume!!, 1e-9)
        assertFalse(buyLower.volumeUnknown)

        val sellLower = FlipScorer.evaluateQuote(
            quote(buyVolumePerHour = 900.0, sellVolumePerHour = 150.0),
            baseCfg,
        )!!
        assertEquals(150.0, sellLower.effectiveHourlyVolume!!, 1e-9)
        assertFalse(sellLower.volumeUnknown)

        val sellNull = FlipScorer.evaluateQuote(
            quote(buyVolumePerHour = 900.0, sellVolumePerHour = null),
            baseCfg,
        )!!
        assertNull(sellNull.effectiveHourlyVolume)
        assertTrue(sellNull.volumeUnknown)

        val buyNull = FlipScorer.evaluateQuote(
            quote(buyVolumePerHour = null, sellVolumePerHour = 900.0),
            baseCfg,
        )!!
        assertNull(buyNull.effectiveHourlyVolume)
        assertTrue(buyNull.volumeUnknown)
    }

    @Test
    fun `preferKnownVolume true excludes unknown volume into UNKNOWN_VOLUME and populates needsVolume only when otherwise valid`() {
        val snapshot = MarketSnapshot(
            sourceId = "test",
            capturedAtEpochMs = 1_000L,
            quotes = mapOf(
                "KNOWN_OK" to quote(itemId = "KNOWN_OK", buyOrderPrice = 10_000.0, sellOfferPrice = 12_000.0, buyVolumePerHour = 500.0, sellVolumePerHour = 500.0),
                "UNKNOWN_HIGH" to quote(itemId = "UNKNOWN_HIGH", buyOrderPrice = 10_000.0, sellOfferPrice = 15_000.0, buyVolumePerHour = null, sellVolumePerHour = null),
                "UNKNOWN_LOW" to quote(itemId = "UNKNOWN_LOW", buyOrderPrice = 10_000.0, sellOfferPrice = 11_000.0, buyVolumePerHour = 500.0, sellVolumePerHour = null),
                "UNKNOWN_BAD_RATIO" to quote(itemId = "UNKNOWN_BAD_RATIO", buyOrderPrice = 100.0, sellOfferPrice = 2_000.0, buyVolumePerHour = null, sellVolumePerHour = null),
                "UNKNOWN_LOW_MARGIN" to quote(itemId = "UNKNOWN_LOW_MARGIN", buyOrderPrice = 1_000.0, sellOfferPrice = 1_050.0, buyVolumePerHour = null, sellVolumePerHour = null),
            ),
        )

        val cfg = ModConfig(
            bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
            minMarginCoins = 100.0,
            minMarginPercent = 2.0,
            minHourlyVolume = 100.0,
            preferKnownVolume = true,
            estimatedFillShare = 0.05,
            minEstimatedProfitPerHour = 30_000.0,
            maxSpreadRatio = 10.0,
            applyUndercut = false,
            requireVerifiedBazaarCatalog = false,
        )

        val analysis = FlipScorer.analyzeFlips(snapshot, cfg)
        assertEquals(listOf("KNOWN_OK"), analysis.rankedCandidates.map { it.itemId })
        assertEquals(listOf("UNKNOWN_HIGH", "UNKNOWN_LOW"), analysis.needsVolume.map { it.itemId })
        assertEquals(1, analysis.knownVolumeCount)
        assertEquals(1, analysis.knownPassedCount)
        assertEquals(0, analysis.knownRejectedCount)
        assertEquals(4, analysis.unknownVolumeCount)
        assertEquals(0, analysis.unknownPassedCount)
        assertEquals(4, analysis.unknownRejectedCount)
        assertEquals(3, analysis.primaryRemovalCounts[FilterRejectionReason.UNKNOWN_VOLUME])
        assertEquals(4, analysis.totalMatchingCounts[FilterRejectionReason.UNKNOWN_VOLUME])

        val badRatio = analysis.rejectedQuotes.first { it.quote.itemId == "UNKNOWN_BAD_RATIO" }
        assertTrue(FilterRejectionReason.UNKNOWN_VOLUME in badRatio.allReasons)
        assertTrue(FilterRejectionReason.EXCEEDS_MAX_SPREAD_RATIO in badRatio.allReasons)
        assertTrue(analysis.needsVolume.none { it.itemId == "UNKNOWN_BAD_RATIO" })
    }

    @Test
    fun `preferKnownVolume false allows unknown volume to bypass minHourlyVolume and minEstimatedProfitPerHour`() {
        val cfg = ModConfig(
            bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
            minMarginCoins = 500.0,
            minMarginPercent = 2.0,
            minHourlyVolume = 10_000.0,
            preferKnownVolume = false,
            minEstimatedProfitPerHour = 500_000.0,
            maxOrderBudgetCoins = 50_000.0,
            applyUndercut = false,
        )

        val bothNull = FlipScorer.evaluateQuote(
            quote(buyOrderPrice = 10_000.0, sellOfferPrice = 11_000.0, buyVolumePerHour = null, sellVolumePerHour = null),
            cfg,
        )
        assertNotNull(bothNull)
        bothNull!!
        assertTrue(bothNull.volumeUnknown)
        assertNull(bothNull.effectiveHourlyVolume)
        assertNull(bothNull.estimatedProfitPerHour)
        assertEquals(890.0, bothNull.netProfitPerUnit, 1e-9)
        assertEquals(890.0, bothNull.score, 1e-9)
        assertEquals(5, bothNull.recommendedQuantity)

        val knownLow = FlipScorer.evaluateQuote(
            quote(buyOrderPrice = 10_000.0, sellOfferPrice = 11_000.0, buyVolumePerHour = 9_999.0, sellVolumePerHour = 50_000.0),
            cfg,
        )
        assertNull(knownLow)

        val hardCappedUnknown = FlipScorer.evaluateQuote(
            quote(buyOrderPrice = 100.0, sellOfferPrice = 1_000.0, buyVolumePerHour = null, sellVolumePerHour = null),
            cfg.copy(maxOrderBudgetCoins = 100_000_000.0, maxSpreadRatio = 20.0),
        )!!
        assertTrue(hardCappedUnknown.volumeUnknown)
        assertEquals(71_680, hardCappedUnknown.recommendedQuantity)
    }

    @Test
    fun `filters known-volume quotes by estimatedFillShare and minEstimatedProfitPerHour`() {
        // TIER_2 (1% tax), no undercut, buy=1000, sell=1200 -> net = 188.0/unit; Scoring Engine v2 bounds slot profit/hr by RT + 0.75m overhead.
        val q = quote(buyOrderPrice = 1_000.0, sellOfferPrice = 1_200.0, buyVolumePerHour = 500.0, sellVolumePerHour = 800.0)
        val snap = MarketSnapshot("test", 1_000L, mapOf(q.itemId to q))

        val rejected = FlipScorer.analyzeFlips(
            snap,
            ModConfig(
                bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
                minMarginCoins = 100.0,
                minMarginPercent = 2.0,
                minHourlyVolume = 100.0,
                estimatedFillShare = 0.05,
                minEstimatedProfitPerHour = 5_000.0,
                applyUndercut = false,
            ),
        )
        assertTrue(rejected.rankedCandidates.isEmpty())
        assertEquals(1, rejected.primaryRemovalCounts[FilterRejectionReason.BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR])
        val expectedRejProfitHr = min(188.0 * 25.0, ((188.0 * 11.0) / (((11.0 / 25.0) * 60.0 + 0.75 + (11.0 / 40.0) * 60.0 + 0.75 + 2.0) / 60.0)) * 1.5)
        assertEquals(expectedRejProfitHr, rejected.rejectedQuotes.single().estimatedProfitPerHour!!, 1e-9)

        val accepted = FlipScorer.analyzeFlips(
            snap,
            ModConfig(
                bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
                minMarginCoins = 100.0,
                minMarginPercent = 2.0,
                minHourlyVolume = 100.0,
                estimatedFillShare = 0.10,
                minEstimatedProfitPerHour = 5_000.0,
                applyUndercut = false,
            ),
        )
        assertEquals(1, accepted.rankedCandidates.size)
        val accShare = (0.10 / (1.0 + 5 * 0.08)).coerceIn(0.06, 0.10)
        val accBuy = 500.0 * accShare
        val accSell = 800.0 * accShare
        val accQty = max(1.0, min(floor(accSell * ((FlipStyle.ACTIVE.maxSellFillMinutes - 0.75) / 60.0)), floor((FlipStyle.ACTIVE.maxRoundTripMinutes - 1.5) / ((60.0 / accBuy) + (60.0 / accSell)))))
        val expectedAccProfitHr = min(188.0 * accBuy, ((188.0 * accQty) / (((accQty / accBuy) * 60.0 + 0.75 + (accQty / accSell) * 60.0 + 0.75 + 2.0) / 60.0)) * 1.5)
        assertEquals(expectedAccProfitHr, accepted.rankedCandidates.single().estimatedProfitPerHour!!, 1e-9)
    }

    @Test
    fun `disables undercut when applyUndercut is false`() {
        val sample = quote(buyOrderPrice = 10_000.0, sellOfferPrice = 11_000.0)
        val candidate = FlipScorer.evaluateQuote(
            sample,
            ModConfig(applyUndercut = false, minMarginCoins = 0.0, minMarginPercent = 0.0, minEstimatedProfitPerHour = 0.0),
        )!!
        assertEquals(10_000.0, candidate.entryBuyPrice, 1e-9)
        assertEquals(11_000.0, candidate.exitSellPrice, 1e-9)
        assertEquals(1_000.0, candidate.grossSpread, 1e-9)
    }

    @Test
    fun `tax tier determines profitability for marginal spread`() {
        val marginal = quote(buyOrderPrice = 100_000.0, sellOfferPrice = 101_150.0, buyVolumePerHour = 200.0, sellVolumePerHour = 200.0)
        val baseCfg = ModConfig(minMarginCoins = 1.0, minMarginPercent = 0.0, minEstimatedProfitPerHour = 0.0, applyUndercut = false)

        assertNull(FlipScorer.evaluateQuote(marginal, baseCfg.copy(bazaarFlipperUpgrade = BazaarTaxTier.NONE)))
        assertNotNull(FlipScorer.evaluateQuote(marginal, baseCfg.copy(bazaarFlipperUpgrade = BazaarTaxTier.TIER_1)))
        val tier2 = FlipScorer.evaluateQuote(marginal, baseCfg.copy(bazaarFlipperUpgrade = BazaarTaxTier.TIER_2))
        assertNotNull(tier2)
        assertTrue(tier2!!.netProfitPerUnit > 100.0)
    }

    @Test
    fun `rejects quotes failing each safety and filter guard`() {
        val cfg = ModConfig(
            minMarginCoins = 500.0,
            minMarginPercent = 5.0,
            minHourlyVolume = 100.0,
            minEstimatedProfitPerHour = 0.0,
            maxOrderBudgetCoins = 10_000.0,
            maxSpreadRatio = 3.0,
            minOrderCount = 2,
            applyUndercut = false,
        )

        assertNull(FlipScorer.evaluateQuote(quote(buyOrderPrice = 0.0), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(sellOfferPrice = -5.0), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyOrderPrice = Double.NaN), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyVolumePerHour = Double.NaN), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyOrderPrice = 1_000.0, sellOfferPrice = 1_000.0), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyOrderPrice = 1_000.0, sellOfferPrice = 1_005.0), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyOrderPrice = 1_000.0, sellOfferPrice = 1_200.0), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyOrderPrice = 20_000.0, sellOfferPrice = 20_800.0), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyVolumePerHour = 99.0, sellVolumePerHour = 1_000.0), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyOrderPrice = 100.0, sellOfferPrice = 301.0), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyOrderCount = 1, sellOrderCount = 5), cfg))
        assertNull(FlipScorer.evaluateQuote(quote(buyOrderCount = 5, sellOrderCount = 1), cfg))
        assertNull(
            FlipScorer.evaluateQuote(
                quote(buyOrderPrice = 10_001.0, sellOfferPrice = 12_000.0),
                cfg,
            )
        )
    }

    @Test
    fun `caps recommended quantity by budget, hourly volume fraction, and 71680 hard limit`() {
        val baseCfg = ModConfig(minMarginCoins = 0.0, minMarginPercent = 0.0, minHourlyVolume = 1.0, minEstimatedProfitPerHour = 0.0, maxSpreadRatio = 10.0, applyUndercut = false)

        val budgetLimited = FlipScorer.evaluateQuote(
            quote(buyOrderPrice = 4_000.0, sellOfferPrice = 5_000.0, buyVolumePerHour = 10_000.0, sellVolumePerHour = 10_000.0),
            baseCfg.copy(maxOrderBudgetCoins = 10_000.0),
        )!!
        assertEquals(2, budgetLimited.recommendedQuantity)

        val volumeFloorOne = FlipScorer.evaluateQuote(
            quote(buyOrderPrice = 100.0, sellOfferPrice = 200.0, buyVolumePerHour = 3.0, sellVolumePerHour = 3.0),
            baseCfg.copy(maxOrderBudgetCoins = 10_000_000.0, flipStyle = FlipStyle.PASSIVE),
        )!!
        assertEquals(1, volumeFloorOne.recommendedQuantity)

        val hardCapped = FlipScorer.evaluateQuote(
            quote(buyOrderPrice = 10.0, sellOfferPrice = 20.0, buyVolumePerHour = 10_000_000.0, sellVolumePerHour = 10_000_000.0),
            baseCfg.copy(maxOrderBudgetCoins = 100_000_000.0),
        )!!
        assertEquals(71_680, hardCapped.recommendedQuantity)
    }

    @Test
    fun `sorts deterministically by score desc, netProfit desc, itemId asc and respects maxResults`() {
        // TIER_2 (1% tax), no undercut, fillShare=0.20 (all vel >= 1.0 so score == estProfitPerHour):
        // A_TIE & Z_TIE: buy=100, sell=2000 -> net=1880, vol=200 -> est=75,200
        // HIGH_NET_SAME_SCORE: buy=200, sell=4000 -> net=3760, vol=100 -> est=75,200
        // TOP: buy=1000, sell=3000 -> net=1970, vol=500 -> est=197,000
        val snapshot = MarketSnapshot(
            sourceId = "test",
            capturedAtEpochMs = 1_000L,
            quotes = mapOf(
                "Z_TIE" to quote(itemId = "Z_TIE", buyOrderPrice = 100.0, sellOfferPrice = 2000.0, buyVolumePerHour = 200.0, sellVolumePerHour = 200.0),
                "A_TIE" to quote(itemId = "A_TIE", buyOrderPrice = 100.0, sellOfferPrice = 2000.0, buyVolumePerHour = 200.0, sellVolumePerHour = 200.0),
                "HIGH_NET_SAME_SCORE" to quote(itemId = "HIGH_NET_SAME_SCORE", buyOrderPrice = 200.0, sellOfferPrice = 4000.0, buyVolumePerHour = 100.0, sellVolumePerHour = 100.0),
                "TOP" to quote(itemId = "TOP", buyOrderPrice = 1000.0, sellOfferPrice = 3000.0, buyVolumePerHour = 500.0, sellVolumePerHour = 500.0),
            ),
        )

        val ranked = FlipScorer.scoreSnapshot(
            snapshot,
            ModConfig(
                bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
                minMarginCoins = 0.0,
                minMarginPercent = 0.0,
                minHourlyVolume = 10.0,
                estimatedFillShare = 0.20,
                minEstimatedProfitPerHour = 0.0,
                maxSpreadRatio = 50.0,
                applyUndercut = false,
                requireVerifiedBazaarCatalog = false,
                maxResults = 3,
            ),
        )
        assertEquals(listOf("TOP", "HIGH_NET_SAME_SCORE", "A_TIE"), ranked.map { it.itemId })

        val tieBreakNetAndId = FlipScorer.scoreSnapshot(
            snapshot,
            ModConfig(
                bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
                minMarginCoins = 0.0,
                minMarginPercent = 0.0,
                minHourlyVolume = 10.0,
                estimatedFillShare = 0.20,
                minEstimatedProfitPerHour = 0.0,
                maxSpreadRatio = 50.0,
                applyUndercut = false,
                requireVerifiedBazaarCatalog = false,
                maxResults = 10,
            ),
        )
        assertEquals(listOf("TOP", "HIGH_NET_SAME_SCORE", "A_TIE", "Z_TIE"), tieBreakNetAndId.map { it.itemId })

        assertTrue(
            FlipScorer.scoreSnapshot(snapshot, ModConfig(maxResults = 0)).isEmpty()
        )
    }
}
