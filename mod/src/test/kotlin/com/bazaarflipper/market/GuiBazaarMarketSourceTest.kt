package com.bazaarflipper.market

import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.ScreenCaptureDump
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipAnalysis
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.RejectedQuote
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile

class GuiBazaarMarketSourceTest {
    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") {
            return Paths.get(resource.toURI())
        }
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadAllFixtures(): List<Pair<String, ScreenCaptureDump>> {
        val root = fixturesRoot()
        val files = Files.walk(root).use { stream ->
            stream
                .filter { it.isRegularFile() && it.extension == "json" }
                .sorted(compareBy { root.relativize(it).toString().replace('\\', '/') })
                .toList()
        }
        return files.map { path ->
            val rel = root.relativize(path).toString().replace('\\', '/')
            rel to ScreenCaptureCodec.fromJson(Files.readString(path, StandardCharsets.UTF_8))
        }
    }

    private fun loadFixture(relativePath: String): ScreenCaptureDump {
        val path = fixturesRoot().resolve(relativePath)
        return ScreenCaptureCodec.fromJson(Files.readString(path, StandardCharsets.UTF_8))
    }

    @Test
    fun `parses Direct Mode product tile with null volume and fallback order counts`() {
        val dump = loadFixture("session-20261225-055051/006-farming-wheat-seeds.json")
        val quotes = GuiBazaarMarketSource.parseScreen(dump)
        val enchantedWheat = quotes.firstOrNull { it.itemId == "ENCHANTED_WHEAT" }
        assertNotNull(enchantedWheat)
        enchantedWheat!!
        assertEquals("Enchanted Wheat", enchantedWheat.displayName)
        assertEquals(682.0, enchantedWheat.sellOfferPrice, 1e-9)
        assertEquals(411.8, enchantedWheat.buyOrderPrice, 1e-9)
        assertNull(enchantedWheat.buyVolumePerHour)
        assertNull(enchantedWheat.sellVolumePerHour)
        assertEquals(1, enchantedWheat.sellOrderCount)
        assertEquals(1, enchantedWheat.buyOrderCount)
    }

    @Test
    fun `parses Advanced Mode product tile including compact suffixes and weekly-to-hourly conversion`() {
        val dump = loadFixture("session-20261225-055615/069-farming-wheat-seeds.json")
        val quotes = GuiBazaarMarketSource.parseScreen(dump)
        val enchantedWheat = quotes.firstOrNull { it.itemId == "ENCHANTED_WHEAT" }
        assertNotNull(enchantedWheat)
        enchantedWheat!!
        assertEquals(681.4, enchantedWheat.sellOfferPrice, 1e-9)
        assertEquals(435.1, enchantedWheat.buyOrderPrice, 1e-9)
        assertEquals(70, enchantedWheat.sellOrderCount)
        assertEquals(158, enchantedWheat.buyOrderCount)
        assertEquals(7_900_000.0 / 168.0, enchantedWheat.sellVolumePerHour!!, 1e-6)
        assertEquals(23_500_000.0 / 168.0, enchantedWheat.buyVolumePerHour!!, 1e-6)
    }

    @Test
    fun `parses single-product tile directly on main category screen and skips group tiles`() {
        val dump = loadFixture("session-20261225-055615/001-bazaar-oddities.json")
        val quotes = GuiBazaarMarketSource.parseScreen(dump)
        val ids = quotes.map { it.itemId }.toSet()
        assertTrue("BOOSTER_COOKIE" in ids)
        assertTrue("STOCK_OF_STONKS" in ids)
        assertTrue("EXP_BOTTLES" !in ids)
        assertTrue("PET_UPGRADES" !in ids)

        val cookie = quotes.first { it.itemId == "BOOSTER_COOKIE" }
        assertEquals(13_453_063.0, cookie.sellOfferPrice, 1e-9)
        assertEquals(12_731_646.0, cookie.buyOrderPrice, 1e-9)
        assertEquals(958, cookie.sellOrderCount)
        assertEquals(1_400, cookie.buyOrderCount)
        assertEquals(81_100.0 / 168.0, cookie.sellVolumePerHour!!, 1e-6)
        assertEquals(64_700.0 / 168.0, cookie.buyVolumePerHour!!, 1e-6)
    }

    @Test
    fun `handles Thorny Vines NA price with non-zero offers and Dwarven Treasure NA with No Orders`() {
        val fuel = loadFixture("session-20261225-055615/017-minion-upgrades-fuel.json")
        val thorny = GuiBazaarMarketSource.parseScreen(fuel).first { it.itemId == "THORNY_VINES" }
        assertEquals(0.0, thorny.sellOfferPrice, 1e-9)
        assertEquals(5, thorny.sellOrderCount)
        assertEquals(121.0 / 168.0, thorny.sellVolumePerHour!!, 1e-6)
        assertEquals(36_524.0, thorny.buyOrderPrice, 1e-9)
        assertEquals(50, thorny.buyOrderCount)
        assertEquals(18.0 / 168.0, thorny.buyVolumePerHour!!, 1e-6)

        val reforges = loadFixture("session-20261225-055615/002-1-4-oddities-reforge-stones.json")
        val reforgesParsed = GuiBazaarMarketSource.parseScreen(reforges)
        val dwarven = reforgesParsed.first { it.itemId == "DWARVEN_TREASURE" }
        assertEquals(2_999.8, dwarven.sellOfferPrice, 1e-9)
        assertEquals(16, dwarven.sellOrderCount)
        assertEquals(10_700.0 / 168.0, dwarven.sellVolumePerHour!!, 1e-6)
        assertEquals(0.0, dwarven.buyOrderPrice, 1e-9)
        assertEquals(0, dwarven.buyOrderCount)
        assertNull(dwarven.buyVolumePerHour)

        val moilLog = reforgesParsed.first { it.itemId == "MOIL_LOG" }
        assertEquals(0.0, moilLog.sellOfferPrice, 1e-9)
        assertEquals(0.0, moilLog.buyOrderPrice, 1e-9)
        assertEquals(0, moilLog.sellOrderCount)
        assertEquals(0, moilLog.buyOrderCount)
    }

    @Test
    fun `parses mixed enchantments screen and skips Loading placeholders and group tiles`() {
        val mixed = loadFixture("session-20261225-055051/140-1-4-enchantments-normal-enc.json")
        val mixedQuotes = GuiBazaarMarketSource.parseScreen(mixed)
        assertTrue(mixedQuotes.any { it.itemId == "ABSORB_1" })
        val absorb = mixedQuotes.first { it.itemId == "ABSORB_1" }
        assertEquals(5_363_940.0, absorb.sellOfferPrice, 1e-9)
        assertEquals(4_424_577.0, absorb.buyOrderPrice, 1e-9)

        val flowers = loadFixture("session-20261225-055051/107-woods-fishes-flowers.json")
        val flowerQuotes = GuiBazaarMarketSource.parseScreen(flowers)
        assertTrue(flowerQuotes.none { it.sellOfferPrice == 0.0 && it.buyOrderPrice == 0.0 })
    }

    @Test
    fun `parses Item Detail screens including truncated title, inventory-held sell slot, and missing slot 16`() {
        val lush = loadFixture("session-20261225-055615/041-cross-dimensional-lush-berber.json")
        val lushQuotes = GuiBazaarMarketSource.parseScreen(lush)
        assertEquals(1, lushQuotes.size)
        val lushQ = lushQuotes.single()
        assertEquals("LUSH_BERBERIS", lushQ.itemId)
        assertEquals("Lush Berberis", lushQ.displayName)
        assertEquals(2.4, lushQ.buyOrderPrice, 1e-9)
        assertEquals(31.4, lushQ.sellOfferPrice, 1e-9)
        assertNull(lushQ.buyVolumePerHour)
        assertNull(lushQ.sellVolumePerHour)

        val heldWheat = loadFixture("session-20261225-055615/058-wheat-seeds-wheat.json")
        val heldQ = GuiBazaarMarketSource.parseScreen(heldWheat).single()
        assertEquals("WHEAT", heldQ.itemId)
        assertEquals(0.6, heldQ.buyOrderPrice, 1e-9)
        assertEquals(2.9, heldQ.sellOfferPrice, 1e-9)

        val missing16 = loadFixture("session-20261225-055615/054-wheat-seeds-wheat.json")
        val missing16Q = GuiBazaarMarketSource.parseScreen(missing16).single()
        assertEquals("WHEAT", missing16Q.itemId)
        assertEquals(0.6, missing16Q.buyOrderPrice, 1e-9)
        assertTrue(missing16Q.sellOfferPrice > 0.0)

        val carrot = loadFixture("session-20261225-055812/041-carrot-enchanted-carrot.json")
        val carrotQ = GuiBazaarMarketSource.parseScreen(carrot).single()
        assertEquals(232.4, carrotQ.buyOrderPrice, 1e-9)
        assertEquals(275.1, carrotQ.sellOfferPrice, 1e-9)
    }

    @Test
    fun `ignores non-market screens`() {
        val nonMarketFiles = listOf(
            "session-20261225-055051/159-co-op-bazaar-orders.json",
            "session-20261225-055051/162-bazaar-settings.json",
            "session-20261225-055615/045-are-you-sure.json",
            "session-20261225-055615/050-wheat-instant-buy.json",
            "session-20261225-055615/053-how-many-do-you-want.json",
            "session-20261225-055615/059-at-what-price-are-you-selling.json",
            "session-20261225-055615/060-confirm.json",
            "session-20261225-055615/074-superboom-tnt-graphs.json",
            "session-20261225-055812/006-how-much-do-you-want-to-pay.json",
            "session-20261225-055812/007-confirm-buy-order.json",
            "session-20261225-055812/012-order-options.json",
            "session-20261225-055812/048-confirm-sell-offer.json",
        )
        for (file in nonMarketFiles) {
            val quotes = GuiBazaarMarketSource.parseScreen(loadFixture(file))
            assertTrue(quotes.isEmpty(), "Expected empty quote list for non-market screen $file, got $quotes")
        }
    }

    @Test
    fun `smart merge preserves known Advanced Mode volume across Item Detail and Direct Mode updates`() {
        val source = GuiBazaarMarketSource()
        val advanced = loadFixture("session-20261225-055615/069-farming-wheat-seeds.json")
        source.ingest(advanced)

        val before = source.latestSnapshot()!!.quotes.getValue("ENCHANTED_WHEAT")
        assertNotNull(before.buyVolumePerHour)
        assertNotNull(before.sellVolumePerHour)

        val detail = loadFixture("session-20261225-055812/031-wheat-seeds-enchanted-wheat.json")
        source.ingest(detail)

        val after = source.latestSnapshot()!!.quotes.getValue("ENCHANTED_WHEAT")
        assertEquals(681.1, after.sellOfferPrice, 1e-9)
        assertEquals(435.2, after.buyOrderPrice, 1e-9)
        assertEquals(before.buyVolumePerHour!!, after.buyVolumePerHour!!, 1e-9)
        assertEquals(before.sellVolumePerHour!!, after.sellVolumePerHour!!, 1e-9)
    }

    @Test
    fun `ingests all 309 fixtures without slug collisions and writes finalized filter analysis report`() {
        val fixtures = loadAllFixtures()
        assertEquals(309, fixtures.size, "Expected all 309 captured fixture JSONs")

        val source = GuiBazaarMarketSource()
        val itemIdToNames = LinkedHashMap<String, MutableSet<String>>()
        var nonEmptyScreens = 0

        for ((_, dump) in fixtures) {
            val parsed = source.ingest(dump)
            if (parsed.isNotEmpty()) {
                nonEmptyScreens++
            }
            for (quote in parsed) {
                itemIdToNames.getOrPut(quote.itemId) { LinkedHashSet() }.add(quote.displayName)
            }
        }

        val collisions = itemIdToNames.filterValues { it.size > 1 }
        assertTrue(collisions.isEmpty(), "Unexpected itemId slug collisions: $collisions")

        val snapshot = source.latestSnapshot()
        assertNotNull(snapshot)
        snapshot!!
        val pricedCount = snapshot.quotes.values.count { it.buyOrderPrice > 0.0 && it.sellOfferPrice > 0.0 }
        val knownPricedCount = snapshot.quotes.values.count {
            it.buyOrderPrice > 0.0 && it.sellOfferPrice > 0.0 &&
                it.buyVolumePerHour != null && it.sellVolumePerHour != null
        }
        val unknownPricedCount = pricedCount - knownPricedCount

        assertTrue(snapshot.quotes.size >= 1_217, "Expected >= 1217 items, got ${snapshot.quotes.size}")
        assertTrue(pricedCount >= 1_190, "Expected most items to be two-sided priced, got $pricedCount")
        assertTrue(nonEmptyScreens > 150)

        val config = ModConfig()
        val analysis = FlipScorer.analyzeFlips(snapshot, config)
        val ranked = FlipScorer.rankFlips(snapshot, config)
        assertEquals(analysis.rankedCandidates, ranked)
        assertTrue(analysis.rankedCandidates.isNotEmpty(), "Expected non-empty known-volume Top 20")
        assertTrue(analysis.rankedCandidates.all { !it.volumeUnknown })
        assertEquals(0, analysis.unknownPassedCount)
        assertTrue(analysis.needsVolume.isNotEmpty(), "Expected unknown-volume items in Needs Volume")
        assertEquals(
            analysis.totalQuotes,
            analysis.passingCandidates.size + analysis.rejectedQuotes.size,
        )
        assertEquals(
            analysis.knownVolumeCount,
            analysis.knownPassedCount + analysis.knownRejectedCount,
        )
        assertEquals(
            analysis.unknownVolumeCount,
            analysis.unknownPassedCount + analysis.unknownRejectedCount,
        )
        assertEquals(
            analysis.rejectedQuotes.size,
            analysis.primaryRemovalCounts.values.sum(),
        )

        val profitThresholds = listOf(0.0, 50_000.0, 100_000.0, 250_000.0, 500_000.0, 1_000_000.0)
        val distribution = profitThresholds.map { threshold ->
            val sweepAnalysis = FlipScorer.analyzeFlips(
                snapshot,
                config.copy(minEstimatedProfitPerHour = threshold),
            )
            threshold to sweepAnalysis.knownPassedCount
        }

        val reportContent = buildFilterReport(
            fixtureCount = fixtures.size,
            nonEmptyScreens = nonEmptyScreens,
            pricedCount = pricedCount,
            knownPricedCount = knownPricedCount,
            unknownPricedCount = unknownPricedCount,
            config = config,
            analysis = analysis,
            profitDistribution = distribution,
        )
        val reportPath = Paths.get("build/reports/filter-report.md")
        Files.createDirectories(reportPath.parent)
        Files.writeString(reportPath, reportContent, StandardCharsets.UTF_8)

        val stageReportPath = Paths.get("../stages/02_market-and-engine/output/filter-report.md")
        if (Files.exists(stageReportPath.parent)) {
            Files.writeString(stageReportPath, reportContent, StandardCharsets.UTF_8)
        }
    }

    private fun buildFilterReport(
        fixtureCount: Int,
        nonEmptyScreens: Int,
        pricedCount: Int,
        knownPricedCount: Int,
        unknownPricedCount: Int,
        config: ModConfig,
        analysis: FlipAnalysis,
        profitDistribution: List<Pair<Double, Int>>,
    ): String {
        val sb = StringBuilder()
        fun fmtCoins(v: Double?): String = if (v == null) "N/A" else String.format(Locale.US, "%,.1f", v)
        fun fmtIntCoins(v: Double): String = String.format(Locale.US, "%,.0f", v)
        fun fmtPct(v: Double?): String = if (v == null) "N/A" else String.format(Locale.US, "%.2f%%", v)
        fun fmtVol(v: Double?): String = if (v == null) "unknown" else String.format(Locale.US, "%,.1f/hr", v)
        fun fmtRatio(v: Double?): String = if (v == null) "N/A" else String.format(Locale.US, "%.2fx", v)

        val passAt0 = profitDistribution.firstOrNull { it.first == 0.0 }?.second ?: 0
        val passAt100k = profitDistribution.firstOrNull { it.first == 100_000.0 }?.second ?: 0
        val passAt250k = profitDistribution.firstOrNull { it.first == 250_000.0 }?.second ?: 0
        val passAt500k = profitDistribution.firstOrNull { it.first == 500_000.0 }?.second ?: 0
        val portfolioSlots = analysis.rankedCandidates.take(config.maxActiveOrders)
        val portfolioProfitPerHr = portfolioSlots.sumOf { it.estimatedProfitPerHour ?: 0.0 }
        val portfolioCapitalReq = portfolioSlots.sumOf { it.capitalRequired }

        sb.appendLine("# Stage 02 High-Throughput Filter Report (309 Captured Bazaar Fixtures)")
        sb.appendLine()
        sb.appendLine("Generated directly by `GuiBazaarMarketSourceTest` running `GuiBazaarMarketSource` + `FlipScorer.analyzeFlips` over all `309` captured JSON fixtures in chronological order (`session-20261225-055051` → `055615` → `055812`).")
        sb.appendLine()
        sb.appendLine("## Volume Rule Confirmation")
        sb.appendLine()
        sb.appendLine("- **Both sides required, lower side governs:** `effectiveHourlyVolume = if (buyVolumePerHour != null && sellVolumePerHour != null) min(buyVolumePerHour, sellVolumePerHour) else null`.")
        sb.appendLine("- `buyVolumePerHour` = `insta-sells in 7d / 168.0` (fills buy orders); `sellVolumePerHour` = `insta-buys in 7d / 168.0` (consumes sell offers).")
        sb.appendLine("- If either side is missing/`null`, `volumeUnknown = true` and the item is rejected with `UNKNOWN_VOLUME` while `preferKnownVolume = true` (no silent admission into the main ranked list). Unknown-volume items that pass every non-volume check appear separately in **Needs Volume** below.")
        sb.appendLine()
        sb.appendLine("## Finalized Default `ModConfig` Thresholds")
        sb.appendLine()
        sb.appendLine("| Setting | Value |")
        sb.appendLine("|---|---|")
        sb.appendLine("| `bazaarFlipperUpgrade` | `${config.bazaarFlipperUpgrade}` (`${config.bazaarFlipperUpgrade.taxPercent}%` tax) |")
        sb.appendLine("| `minMarginCoins` | `${fmtCoins(config.minMarginCoins)}` |")
        sb.appendLine("| `minMarginPercent` | `${fmtPct(config.minMarginPercent)}` |")
        sb.appendLine("| `minHourlyVolume` | `${fmtCoins(config.minHourlyVolume)}/hr` |")
        sb.appendLine("| `preferKnownVolume` | `${config.preferKnownVolume}` |")
        sb.appendLine("| `estimatedFillShare` | `${config.estimatedFillShare}` (`${String.format(Locale.US, "%.0f%%", config.estimatedFillShare * 100.0)}` of effective hourly volume) |")
        sb.appendLine("| `minEstimatedProfitPerHour` | `${fmtCoins(config.minEstimatedProfitPerHour)}/hr` |")
        sb.appendLine("| `maxOrderBudgetCoins` | `${fmtCoins(config.maxOrderBudgetCoins)}` |")
        sb.appendLine("| `budgetFractionOfPurse` | `${config.budgetFractionOfPurse}` (`${String.format(Locale.US, "%.0f%%", config.budgetFractionOfPurse * 100.0)}` of live purse) |")
        sb.appendLine("| `maxActiveOrders` | `${config.maxActiveOrders}` |")
        sb.appendLine("| `outbidRelistCooldownSec` | `${config.outbidRelistCooldownSec}s` (decoupled from `${config.minOrderAgeBeforeCancelSec}s` stale timeout) |")
        sb.appendLine("| `marketSourceMode` | `${config.marketSourceMode}` (`bazaarApiPollIntervalSec=${config.bazaarApiPollIntervalSec}s`) |")
        sb.appendLine("| `maxSpreadRatio` | `${fmtRatio(config.maxSpreadRatio)}` |")
        sb.appendLine("| `minOrderCount` | `${config.minOrderCount}` |")
        sb.appendLine("| `applyUndercut` | `${config.applyUndercut}` |")
        sb.appendLine("| `maxResults` | `${config.maxResults}` |")
        sb.appendLine()
        sb.appendLine("## Ingestion & Known-vs-Unknown Volume Split")
        sb.appendLine()
        sb.appendLine("Fixtures ingested: **$fixtureCount** files (**$nonEmptyScreens** screens yielded ≥ 1 parsed quote).")
        sb.appendLine()
        sb.appendLine("| Metric | Total | Known Volume | Unknown Volume |")
        sb.appendLine("|---|---:|---:|---:|")
        sb.appendLine("| Distinct normalized `itemId` quotes | ${analysis.totalQuotes} | ${analysis.knownVolumeCount} | ${analysis.unknownVolumeCount} |")
        sb.appendLine("| Two-sided positive prices | $pricedCount | $knownPricedCount | $unknownPricedCount |")
        sb.appendLine("| Passed all filters (main ranked pool) | ${analysis.passingCandidates.size} | ${analysis.knownPassedCount} | ${analysis.unknownPassedCount} |")
        sb.appendLine("| Rejected by ≥ 1 filter | ${analysis.rejectedQuotes.size} | ${analysis.knownRejectedCount} | ${analysis.unknownRejectedCount} |")
        sb.appendLine("| Returned in Top `${config.maxResults}` | ${analysis.rankedCandidates.size} | ${analysis.rankedCandidates.count { !it.volumeUnknown }} | ${analysis.rankedCandidates.count { it.volumeUnknown }} |")
        sb.appendLine("| Truncated by `maxResults` | ${analysis.truncatedByMaxResults} | ${analysis.truncatedByMaxResults} | 0 |")
        sb.appendLine("| Listed in **Needs Volume** (passed all non-volume checks) | ${analysis.needsVolume.size} | 0 | ${analysis.needsVolume.size} |")
        sb.appendLine()
        sb.appendLine("## Per-Filter Removal Breakdown")
        sb.appendLine()
        sb.appendLine("- **Primary removals** = first failing rule per quote (sums to `${analysis.rejectedQuotes.size}`, matching total rejected).")
        sb.appendLine("- **Total matching** = every quote that fails that rule even if it also fails an earlier rule.")
        sb.appendLine()
        sb.appendLine("| Filter Reason | Description | Primary Removals | Total Matching |")
        sb.appendLine("|---|---|---:|---:|")
        for (reason in FilterRejectionReason.entries) {
            sb.appendLine(
                "| `${reason.name}` | ${reason.description} | ${analysis.primaryRemovalCounts[reason] ?: 0} | ${analysis.totalMatchingCounts[reason] ?: 0} |"
            )
        }
        sb.appendLine("| `MAX_RESULTS_TRUNCATION` | Passed all filters, ranked below top ${config.maxResults} | ${analysis.truncatedByMaxResults} | ${analysis.truncatedByMaxResults} |")
        sb.appendLine()
        sb.appendLine("## Known-Volume `Est. Profit/Hr` Distribution & Default Proposal")
        sb.appendLine()
        sb.appendLine("Sweeping `minEstimatedProfitPerHour` with `estimatedFillShare = ${config.estimatedFillShare}` (all other defaults held constant):")
        sb.appendLine()
        sb.appendLine("| `minEstimatedProfitPerHour` (coins/hr) | Known-Volume Passing Items |")
        sb.appendLine("|---:|---:|")
        for ((threshold, count) in profitDistribution) {
            sb.appendLine("| ${fmtIntCoins(threshold)} | $count |")
        }
        sb.appendLine()
        sb.appendLine("**Data-backed default proposal:**")
        sb.appendLine("- Out of `${analysis.knownVolumeCount}` known-volume items, `$passAt0` pass all non-profit/hr checks (`minMarginCoins=${fmtIntCoins(config.minMarginCoins)}`, `minMarginPercent=${fmtPct(config.minMarginPercent)}`, `minHourlyVolume=${fmtCoins(config.minHourlyVolume)}/hr`, `maxSpreadRatio=${fmtRatio(config.maxSpreadRatio)}`, `maxOrderBudgetCoins=${fmtIntCoins(config.maxOrderBudgetCoins)}`).")
        sb.appendLine("- With active relisting (`estimatedFillShare = ${config.estimatedFillShare}`) and **`minEstimatedProfitPerHour = ${fmtIntCoins(config.minEstimatedProfitPerHour)}`**, **$passAt100k** known-volume items pass (vs `$passAt250k` at `250k/hr` and `$passAt500k` at `500k/hr`), capturing high-velocity low-ROI staples alongside high-ticket flips.")
        sb.appendLine("- Ranking uses `estimatedProfitPerHour * (0.5 + 0.5 * min(1.0, capitalVelocity))` where `capitalVelocity = estimatedProfitPerHour / capitalRequired`.")
        sb.appendLine()
        sb.appendLine("## Projected ${portfolioSlots.size}-Slot Portfolio Throughput")
        sb.appendLine()
        sb.appendLine("- Active concurrent slots modeled: **${portfolioSlots.size}** (configured `maxActiveOrders = ${config.maxActiveOrders}`, diversified across distinct items)")
        sb.appendLine("- Projected portfolio profit/hr at `${String.format(Locale.US, "%.0f%%", config.estimatedFillShare * 100.0)}` fill share: **${String.format(Locale.US, "%.2fM/h", portfolioProfitPerHr / 1_000_000.0)}** (`${fmtIntCoins(portfolioProfitPerHr)}` coins/hr)")
        sb.appendLine("- Total capital required across ${portfolioSlots.size} slots: **${String.format(Locale.US, "%.2fM", portfolioCapitalReq / 1_000_000.0)}** (`${fmtIntCoins(portfolioCapitalReq)}` coins)")
        sb.appendLine()
        sb.appendLine("## New Top ${analysis.rankedCandidates.size} Accepted Flips (Known Volume Only)")
        sb.appendLine()
        sb.appendLine("| Rank | Item | `itemId` | Buy Order | Sell Offer | Net/Unit | ROI % | Vol/Hr | Qty | Capital Req | Velocity | Est. Profit/Hr | Score |")
        sb.appendLine("|---:|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|")
        analysis.rankedCandidates.forEachIndexed { idx, c ->
            sb.appendLine(
                "| ${idx + 1} | ${c.displayName} | `${c.itemId}` | ${fmtCoins(c.buyOrderPrice)} | ${fmtCoins(c.sellOfferPrice)} | ${fmtCoins(c.netProfitPerUnit)} | ${fmtPct(c.netMarginPercent)} | ${fmtVol(c.effectiveHourlyVolume)} | ${c.recommendedQuantity} | ${fmtIntCoins(c.capitalRequired)} | ${String.format(Locale.US, "%.2fx/h", c.capitalVelocity)} | ${fmtCoins(c.estimatedProfitPerHour)} | ${fmtCoins(c.score)} |"
            )
        }
        sb.appendLine()
        sb.appendLine("## Needs Volume (${analysis.needsVolume.size} unknown-volume items passing all non-volume checks)")
        sb.appendLine()
        sb.appendLine("Excluded from the main ranked list while `preferKnownVolume = true`. Ranked by `netProfitPerUnit` DESC, `itemId` ASC. Showing top ${minOf(20, analysis.needsVolume.size)} of ${analysis.needsVolume.size}:")
        sb.appendLine()
        sb.appendLine("| Rank | Item | `itemId` | Buy Order | Sell Offer | Net/Unit | ROI % | Qty | Est. Total Profit |")
        sb.appendLine("|---:|---|---|---:|---:|---:|---:|---:|---:|")
        analysis.needsVolume.take(20).forEachIndexed { idx, c ->
            sb.appendLine(
                "| ${idx + 1} | ${c.displayName} | `${c.itemId}` | ${fmtCoins(c.buyOrderPrice)} | ${fmtCoins(c.sellOfferPrice)} | ${fmtCoins(c.netProfitPerUnit)} | ${fmtPct(c.netMarginPercent)} | ${c.recommendedQuantity} | ${fmtCoins(c.estimatedTotalProfit)} |"
            )
        }
        sb.appendLine()
        sb.appendLine("## Notable Removed Items by Primary Filter")
        sb.appendLine()
        val byPrimary = analysis.rejectedQuotes.groupBy { it.primaryReason }
        for (reason in FilterRejectionReason.entries) {
            val items = byPrimary[reason].orEmpty()
            sb.appendLine("### `${reason.name}` (${items.size} primary, ${analysis.totalMatchingCounts[reason] ?: 0} total matching)")
            sb.appendLine()
            if (items.isEmpty()) {
                sb.appendLine("_None._")
                sb.appendLine()
                continue
            }
            val sortedItems: List<RejectedQuote> = when (reason) {
                FilterRejectionReason.INVALID_OR_MISSING_PRICE -> items.sortedBy { it.quote.itemId }
                FilterRejectionReason.BELOW_MIN_ESTIMATED_PROFIT_PER_HOUR -> items.sortedByDescending { it.estimatedProfitPerHour ?: 0.0 }
                FilterRejectionReason.BELOW_MIN_HOURLY_VOLUME -> items.sortedByDescending { it.netProfitPerUnit ?: 0.0 }
                FilterRejectionReason.EXCEEDS_MAX_SPREAD_RATIO -> items.sortedByDescending { it.spreadRatio ?: 0.0 }
                FilterRejectionReason.ZERO_RECOMMENDED_QUANTITY -> items.sortedByDescending { it.quote.buyOrderPrice }
                else -> items.sortedByDescending { it.netProfitPerUnit ?: Double.NEGATIVE_INFINITY }
            }
            val limit = if (items.size <= 25) items.size else 15
            if (items.size > limit) {
                sb.appendLine("Showing top $limit of ${items.size} primary removals (highest-margin/notable first):")
                sb.appendLine()
            }
            sb.appendLine("| Item | Buy Order | Sell Offer | Net/Unit | ROI % | Ratio | Vol/Hr | Est. Profit/Hr | Orders (B/S) | Also Failed |")
            sb.appendLine("|---|---:|---:|---:|---:|---:|---:|---:|---|---|")
            for (rq in sortedItems.take(limit)) {
                val extra = rq.allReasons.drop(1).joinToString(", ") { "`${it.name}`" }.ifEmpty { "-" }
                sb.appendLine(
                    "| ${rq.quote.displayName} | ${fmtCoins(rq.quote.buyOrderPrice)} | ${fmtCoins(rq.quote.sellOfferPrice)} | ${fmtCoins(rq.netProfitPerUnit)} | ${fmtPct(rq.netMarginPercent)} | ${fmtRatio(rq.spreadRatio)} | ${fmtVol(rq.effectiveHourlyVolume)} | ${fmtCoins(rq.estimatedProfitPerHour)} | ${rq.quote.buyOrderCount}/${rq.quote.sellOrderCount} | $extra |"
                )
            }
            sb.appendLine()
        }
        return sb.toString()
    }
}
