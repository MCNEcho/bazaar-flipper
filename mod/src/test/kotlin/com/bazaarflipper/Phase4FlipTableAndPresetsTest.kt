package com.bazaarflipper

import com.bazaarflipper.config.FlipSortBy
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterPreset
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipPresets
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.ManipulationDetector
import com.bazaarflipper.engine.ManipulationSeverity
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.MarketPulse
import com.bazaarflipper.market.MarketPulseTracker
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.PriceTrend
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class Phase4FlipTableAndPresetsTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `all 4 editable presets apply distinct thresholds, persist edits through ConfigStore, and reset cleanly`() {
        val base = AppConfig()
        val safe = FlipPresets.applyPreset(base, FilterPreset.SAFE)
        val bal = FlipPresets.applyPreset(base, FilterPreset.BALANCED)
        val hiMargin = FlipPresets.applyPreset(base, FilterPreset.HIGH_MARGIN)
        val hiVol = FlipPresets.applyPreset(base, FilterPreset.HIGH_VOLUME)

        assertTrue(safe.filters.excludeManipulatedFlips)
        assertTrue(bal.filters.excludeManipulatedFlips)
        assertTrue(hiMargin.filters.minMarginPercent > bal.filters.minMarginPercent)
        assertTrue(hiVol.filters.minHourlyVolume > safe.filters.minHourlyVolume)

        // Edit SAFE preset and persist via ConfigStore JSON round-trip
        val edited = FlipPresets.saveCurrentToPreset(
            safe.copy(filters = safe.filters.copy(minMarginPercent = 3.75)),
            FilterPreset.SAFE,
        )
        val store = ConfigStore(ConfigStore.defaultPath(tempDir))
        store.saveNow(edited)
        val reloaded = ConfigStore(ConfigStore.defaultPath(tempDir)).load()
        assertEquals(3.75, reloaded.filters.presets.getValue("SAFE").minMarginPercent, 1e-9)

        // Reset SAFE back to built-in default (1.5%)
        val reset = FlipPresets.resetPreset(reloaded, FilterPreset.SAFE)
        assertEquals(1.5, reset.filters.minMarginPercent, 1e-9)
        assertEquals(1.5, reset.filters.presets.getValue("SAFE").minMarginPercent, 1e-9)
        store.close()
    }

    @Test
    fun `FlipSortBy supports all 6 sort keys asc and desc with pinned items always floating to top`() {
        val quotes = listOf(
            BazaarQuote("A_LOW_VOL", "Alpha", 10_000.0, 12_000.0, 100.0, 100.0, 4, 4, nearTopBuyOrders = 2, nearTopSellOrders = 2, nearTopBuyUnits = 10L, nearTopSellUnits = 10L),
            BazaarQuote("B_HIGH_VOL", "Beta", 10_000.0, 10_600.0, 1_500.0, 1_500.0, 4, 4, nearTopBuyOrders = 2, nearTopSellOrders = 2, nearTopBuyUnits = 20L, nearTopSellUnits = 20L),
            BazaarQuote("C_MID", "Gamma", 10_000.0, 11_000.0, 500.0, 500.0, 4, 4, nearTopBuyOrders = 2, nearTopSellOrders = 2, nearTopBuyUnits = 15L, nearTopSellUnits = 15L),
        )
        val snap = MarketSnapshot("test", 1L, quotes.associateBy { it.itemId })
        val cfg = ModConfig(minMarginCoins = 0.0, minMarginPercent = 0.0, minHourlyVolume = 10.0, minEstimatedProfitPerHour = 0.0, requireVerifiedBazaarCatalog = false)

        val byProfitDesc = FlipScorer.rankFlips(snap, cfg.copy(sortBy = FlipSortBy.PROFIT_PER_ITEM, sortAscending = false))
        assertEquals(listOf("A_LOW_VOL", "C_MID", "B_HIGH_VOL"), byProfitDesc.map { it.itemId })

        val byProfitAsc = FlipScorer.rankFlips(snap, cfg.copy(sortBy = FlipSortBy.PROFIT_PER_ITEM, sortAscending = true))
        assertEquals(listOf("B_HIGH_VOL", "C_MID", "A_LOW_VOL"), byProfitAsc.map { it.itemId })

        val byMarginDesc = FlipScorer.rankFlips(snap, cfg.copy(sortBy = FlipSortBy.MARGIN_PERCENT, sortAscending = false))
        assertEquals("A_LOW_VOL", byMarginDesc.first().itemId)

        val byVolDesc = FlipScorer.rankFlips(snap, cfg.copy(sortBy = FlipSortBy.VOLUME, sortAscending = false))
        assertEquals(listOf("B_HIGH_VOL", "C_MID", "A_LOW_VOL"), byVolDesc.map { it.itemId })

        val byEstHrDesc = FlipScorer.rankFlips(snap, cfg.copy(sortBy = FlipSortBy.EST_PROFIT_PER_HOUR, sortAscending = false))
        assertTrue(byEstHrDesc[0].estimatedProfitPerHour!! >= byEstHrDesc[1].estimatedProfitPerHour!!)

        val byFillAsc = FlipScorer.rankFlips(snap, cfg.copy(sortBy = FlipSortBy.COMPETITION_FILL, sortAscending = true))
        assertEquals(3, byFillAsc.size)

        // Pinning B_HIGH_VOL keeps it on top even when sorted by highest PROFIT_PER_ITEM!
        val pinnedFirst = FlipScorer.rankFlips(snap, cfg.copy(sortBy = FlipSortBy.PROFIT_PER_ITEM, sortAscending = false, pinnedItems = setOf("B_HIGH_VOL")))
        assertEquals("B_HIGH_VOL", pinnedFirst.first().itemId)

        // favoritesOnly filters strictly to pinned items
        val favOnly = FlipScorer.analyzeFlips(snap, cfg.copy(pinnedItems = setOf("C_MID"), favoritesOnly = true))
        assertEquals(listOf("C_MID"), favOnly.passingCandidates.map { it.itemId })
    }

    @Test
    fun `allowedCategories filters accurately by Bazaar root category including Woods and Fishes`() {
        val snap = MarketSnapshot(
            "test",
            1L,
            mapOf(
                "WHEAT" to BazaarQuote("WHEAT", "Wheat", 10.0, 15.0, 5_000.0, 5_000.0, 5, 5),
                "ENCHANTED_DIAMOND" to BazaarQuote("ENCHANTED_DIAMOND", "Enchanted Diamond", 1_000.0, 1_200.0, 500.0, 500.0, 5, 5),
                "OAK_LOG" to BazaarQuote("OAK_LOG", "Oak Log", 100.0, 140.0, 1_000.0, 1_000.0, 5, 5),
            ),
        )
        val baseCfg = ModConfig(minMarginCoins = 0.0, minMarginPercent = 0.0, minHourlyVolume = 1.0, minEstimatedProfitPerHour = 0.0, maxSpreadRatio = 10.0)
        val farmingOnly = FlipScorer.analyzeFlips(snap, baseCfg.copy(allowedCategories = setOf("FARMING")))
        assertEquals(listOf("WHEAT"), farmingOnly.passingCandidates.map { it.itemId })
        assertTrue(farmingOnly.rejectedQuotes.all { it.primaryReason == FilterRejectionReason.CATEGORY_EXCLUDED })

        val woodsOnly = FlipScorer.analyzeFlips(snap, baseCfg.copy(allowedCategories = setOf("WOODS_AND_FISHES")))
        assertEquals(listOf("OAK_LOG"), woodsOnly.passingCandidates.map { it.itemId })
    }

    @Test
    fun `ManipulationDetector enforces sampleCount gate, flags deviation and low vol and level-2 gap, and honors excludeManipulatedFlips`() {
        val clean = BazaarQuote("BOOSTER_COOKIE", "Booster Cookie", 10_000.0, 11_000.0, 500.0, 500.0, 5, 5, secondBuyOrderPrice = 9_900.0, secondSellOfferPrice = 11_100.0)
        val spikedPulse2 = MarketPulse(1, 0.5, 0.5, PriceTrend.RISING, buyDeviationPct = 0.0, sellDeviationPct = 20.0, sampleCount = 2)
        val spikedPulse5 = spikedPulse2.copy(sampleCount = 5)

        // < 3 samples must NOT false-alarm on fresh startup
        assertNull(ManipulationDetector.assess(clean, spikedPulse2, 500.0, 12.0, 25.0))

        // >= 3 samples with 20% deviation flags warning
        val devWarn = ManipulationDetector.assess(clean, spikedPulse5, 500.0, 12.0, 25.0)!!
        assertEquals(ManipulationSeverity.MEDIUM, devWarn.severity)
        assertTrue(devWarn.reasons.any { it.contains("rolling avg") })

        // Low volume only -> LOW severity
        val lowVolWarn = ManipulationDetector.assess(clean, null, 10.0, 12.0, 25.0)!!
        assertEquals(ManipulationSeverity.LOW, lowVolWarn.severity)

        // Level-1/Level-2 gap >= 10% on properly sorted order books flags warning
        val sellGapQuote = clean.copy(sellOfferPrice = 9_500.0, secondSellOfferPrice = 11_000.0) // -13.6% below level 2 (ascending)
        val sellGapWarn = ManipulationDetector.assess(sellGapQuote, null, 500.0, 12.0, 25.0)!!
        assertTrue(sellGapWarn.reasons.any { it.contains("level 2") })

        val buyGapQuote = clean.copy(buyOrderPrice = 11_500.0, secondBuyOrderPrice = 10_000.0) // +15.0% above level 2 (descending)
        val buyGapWarn = ManipulationDetector.assess(buyGapQuote, null, 500.0, 12.0, 25.0)!!
        assertTrue(buyGapWarn.reasons.any { it.contains("level 2") })

        // excludeManipulatedFlips=false keeps with warning badge & real scoreFormulaSummary; true rejects!
        val cfg = ModConfig(minMarginCoins = 0.0, minMarginPercent = 0.0, minHourlyVolume = 1.0, minEstimatedProfitPerHour = 0.0, manipulationDeviationPercent = 12.0, manipulationMinVolume = 25.0)
        val kept = FlipScorer.analyzeFlips(
            MarketSnapshot("test", 1L, mapOf("BOOSTER_COOKIE" to clean)),
            cfg.copy(excludeManipulatedFlips = false),
            marketPulses = mapOf("BOOSTER_COOKIE" to spikedPulse5),
        ).passingCandidates.single()
        assertNotNull(kept.manipulationWarning)
        assertTrue(kept.scoreFormulaSummary.contains("est=") && kept.scoreFormulaSummary.contains("pulse="))

        val excluded = FlipScorer.analyzeFlips(
            MarketSnapshot("test", 1L, mapOf("BOOSTER_COOKIE" to clean)),
            cfg.copy(excludeManipulatedFlips = true),
            marketPulses = mapOf("BOOSTER_COOKIE" to spikedPulse5),
        )
        assertTrue(excluded.passingCandidates.isEmpty())
        assertTrue(FilterRejectionReason.MANIPULATED_EXCLUDED in excluded.rejectedQuotes.single().allReasons)
    }

    @Test
    fun `TableColumnConfig reorder resize visibility clamp and ConfigStore round-trip plus recentPrices sparkline`() {
        val reordered = FlipPresets.reorderColumn(FlipPresets.DEFAULT_TABLE_COLUMNS, "vol", -3)
        assertEquals("vol", reordered[2].id)

        val resized = FlipPresets.resizeColumn(reordered, "net", 999)
        assertEquals(160, resized.first { it.id == "net" }.width)
        val minResized = FlipPresets.resizeColumn(resized, "net", 5)
        assertEquals(24, minResized.first { it.id == "net" }.width)

        val toggled = FlipPresets.toggleColumnVisibility(minResized, "vol")
        assertTrue(toggled.first { it.id == "vol" }.visible)

        val store = ConfigStore(ConfigStore.defaultPath(tempDir))
        store.saveNow(AppConfig(tableColumns = toggled))
        val reloaded = ConfigStore(ConfigStore.defaultPath(tempDir)).load()
        assertEquals(toggled, reloaded.tableColumns)
        store.close()

        // Honest recentPrices accessor returns real samples only
        val pulse = MarketPulseTracker()
        assertTrue(pulse.recentPrices("WHEAT").isEmpty())
        pulse.recordSnapshot(MarketSnapshot("api", 10_000L, mapOf("WHEAT" to BazaarQuote("WHEAT", "Wheat", 10.0, 12.0, 500.0, 500.0, 5, 5)), apiLastUpdatedEpochMs = 10_000L))
        pulse.recordSnapshot(MarketSnapshot("api", 25_000L, mapOf("WHEAT" to BazaarQuote("WHEAT", "Wheat", 11.0, 13.0, 500.0, 500.0, 5, 5)), apiLastUpdatedEpochMs = 25_000L))
        assertEquals(listOf(10.0 to 12.0, 11.0 to 13.0), pulse.recentPrices("WHEAT"))
    }
}
