package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.profit.ProfitCsvExporter
import com.bazaarflipper.profit.RealizedProfitLedger
import com.bazaarflipper.ui.hud.ProfitSparklineMath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class V030Phase4AnalyticsQuarantineAndHudTest {
    @TempDir
    lateinit var tempDir: Path

    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") {
            return Paths.get(resource.toURI())
        }
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen {
        val dump = ScreenCaptureCodec.fromJson(
            Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8),
        )
        return BazaarScreenClassifier.classify(dump)
    }

    @Test
    fun `1 RealizedProfitLedger persists multi-day history rollups, computes per-item P&L with profit per 100M vol, and backfills legacy ledgers`() {
        val dayMs = 86_400_000L
        var nowMs = 1_767_096_000_000L // 2025-12-30T12:00:00Z
        val ledger = RealizedProfitLedger(clockMs = { nowMs })

        // Day 1 (10 days ago -> in All-Time, outside Last 7d)
        val day1Ms = nowMs - 10L * dayMs
        ledger.recordBuyFill("Recombobulator 3000", 1, 8_000_000.0, day1Ms, countDailyVolume = true)
        ledger.recordSellFill("Recombobulator 3000", 1, 9_000_000.0, 0.01, day1Ms + 60_000L, countDailyVolume = true)

        // Day 2 (2 days ago -> inside Last 7d)
        val day2Ms = nowMs - 2L * dayMs
        ledger.recordBuyFill("Null Ovoid", 10, 1_000_000.0, day2Ms, countDailyVolume = true)
        ledger.recordSellFill("Null Ovoid", 10, 950_000.0, 0.01, day2Ms + 60_000L, countDailyVolume = true) // loss!

        // Today -> inside Today & Last 7d
        ledger.recordBuyFill("Recombobulator 3000", 2, 8_000_000.0, nowMs, countDailyVolume = true)
        ledger.recordSellFill("Recombobulator 3000", 2, 9_000_000.0, 0.01, nowMs + 60_000L, countDailyVolume = true)

        val totals = ledger.multiDayTotals(nowMs + 60_000L)
        assertEquals(1, totals.todayTrades)
        assertTrue(totals.todayProfit > 1_700_000.0)
        assertEquals(2, totals.last7dTrades)
        assertEquals(3, totals.allTimeTrades)
        assertTrue(totals.allTimeProfit > totals.last7dProfit, "10-day-old profit is in All-Time but outside Last 7d")

        // Per-item P&L report sorts winners first, losers last, and calculates profit/100M vol.
        val report = ledger.itemPnLReport(nowMs + 60_000L)
        assertEquals(2, report.size)
        assertEquals("RECOMBOBULATOR_3000", report.first().itemId)
        assertEquals(100.0, report.first().winRatePercent, 0.01)
        assertNotNull(report.first().profitPer100MVolume)
        assertTrue(report.first().profitPer100MVolume!! > 0.0)
        assertEquals("NULL_OVOID", report.last().itemId)
        assertTrue(report.last().totalRealizedProfit < 0.0)

        // Save and reload across restart.
        val path = tempDir.resolve("profit_ledger.json")
        ledger.save(path)
        val reloaded = RealizedProfitLedger(clockMs = { nowMs + 60_000L })
        reloaded.load(path)
        assertEquals(3, reloaded.dailyHistorySnapshot().size)
        assertEquals(totals.allTimeProfit, reloaded.multiDayTotals().allTimeProfit, 1.0)
        assertEquals(totals.last7dProfit, reloaded.multiDayTotals().last7dProfit, 1.0)

        // Backfill legacy ledger (v0.2.0 file without dailyHistory field) across MULTIPLE days (Finding #2)!
        val legacyDay1Ms = nowMs - 3L * dayMs
        val legacyPath = tempDir.resolve("legacy_ledger.json")
        Files.writeString(
            legacyPath,
            """
            {
              "positions": {},
              "trades": [
                {
                  "timestampEpochMs": $legacyDay1Ms,
                  "itemId": "RECOMBOBULATOR_3000",
                  "displayName": "Recombobulator 3000",
                  "quantity": 1,
                  "sellUnitPrice": 9000000.0,
                  "taxRate": 0.01,
                  "netProceeds": 8910000.0,
                  "costBasis": 8000000.0,
                  "realizedProfit": 910000.0
                },
                {
                  "timestampEpochMs": $nowMs,
                  "itemId": "RECOMBOBULATOR_3000",
                  "displayName": "Recombobulator 3000",
                  "quantity": 1,
                  "sellUnitPrice": 9000000.0,
                  "taxRate": 0.01,
                  "netProceeds": 8910000.0,
                  "costBasis": 8000000.0,
                  "realizedProfit": 910000.0
                }
              ],
              "allTimeRealizedProfit": 1820000.0,
              "dailyDateUtc": "${totals.todayDateUtc}",
              "dailyVolumeUsedCoins": 17000000.0
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val migrated = RealizedProfitLedger(clockMs = { nowMs })
        migrated.load(legacyPath)
        assertEquals(2, migrated.dailyHistorySnapshot().size)
        assertEquals(910_000.0, migrated.multiDayTotals().todayProfit, 1.0)
        // Prior backfilled day MUST carry estimated volume (~16.91M) so 7d volume includes BOTH days (~33.91M)!
        assertTrue(migrated.multiDayTotals().last7dVolume >= 33_000_000.0, "Backfilled days must estimate volume to avoid inflating 7d profit/100M")
    }

    @Test
    fun `2 ProfitCsvExporter writes trades and daily CSVs with RFC-4180 escaping and formula neutralization`() {
        val nowMs = 1_767_096_000_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        ledger.recordBuyFill("=Evil, \"Item\"", 2, 1_000_000.0, nowMs, countDailyVolume = true)
        ledger.recordSellFill("=Evil, \"Item\"", 2, 1_200_000.0, 0.01, nowMs + 10_000L, countDailyVolume = true)

        val exportsDir = ProfitCsvExporter.defaultExportsDir(tempDir)
        val res = ProfitCsvExporter.export(ledger, exportsDir, nowMs)
        assertEquals(1, res.tradeRowCount)
        assertEquals(1, res.dailyRowCount)
        assertTrue(Files.exists(res.tradesPath))
        assertTrue(Files.exists(res.dailyPath))

        val tradesCsv = Files.readString(res.tradesPath, StandardCharsets.UTF_8)
        assertTrue(tradesCsv.startsWith("\uFEFFtimestamp_utc,item_id,item_name,quantity,sell_unit_price,tax_rate,net_proceeds,cost_basis,realized_profit\r\n"))
        assertTrue(tradesCsv.contains("\"'=Evil, \"\"Item\"\"\""), "Formula prefix and quotes must be safely escaped: $tradesCsv")

        val dailyCsv = Files.readString(res.dailyPath, StandardCharsets.UTF_8)
        assertTrue(dailyCsv.startsWith("\uFEFFutc_date,realized_profit,volume_coins,profit_per_100m_vol,trade_count,win_count,loss_count\r\n"))
        assertTrue(dailyCsv.contains("2025-12-30,"))

        // Finding #7: second export within the same second creates a unique `_2` filename instead of overwriting!
        val res2 = ProfitCsvExporter.export(ledger, exportsDir, nowMs)
        assertTrue(res2.tradesPath != res.tradesPath && res2.tradesPath.fileName.toString().endsWith("_2.csv"))
        assertTrue(res2.dailyPath != res.dailyPath && res2.dailyPath.fileName.toString().endsWith("_2.csv"))
    }

    @Test
    fun `3 BazaarOrderTracker exposes active quarantined items with remaining timers and 1-click unquarantine`() {
        var nowMs = 100_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })

        // Three zero-fill BUY outbid cancels trigger base quarantine.
        tracker.recordCancelled("BUY", "Null Ovoid", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 0, orderedQuantity = 20)
        nowMs += 60_000L
        tracker.recordCancelled("BUY", "Null Ovoid", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 0, orderedQuantity = 20)
        nowMs += 60_000L
        val reason = tracker.recordCancelled("BUY", "Null Ovoid", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 0, orderedQuantity = 20)
        assertNotNull(reason)

        val list = tracker.activeQuarantinedItems(nowMs)
        assertEquals(1, list.size)
        assertEquals("NULL_OVOID", list[0].itemId)
        assertEquals("Null Ovoid", list[0].displayName)
        assertEquals(BazaarOrderTracker.SLOT_HOG_QUARANTINE_SEC, list[0].remainingSeconds)
        assertTrue(list[0].reason.contains("zero-fill"))
        assertEquals(1, tracker.activeQuarantinedCount(nowMs))
        assertTrue(tracker.isEntrySuppressed("BUY", "Null Ovoid", nowMs))

        // 1-click Unquarantine clears quarantine, timer, and entry suppression immediately.
        assertTrue(tracker.unquarantineItem("Null Ovoid", nowMs))
        assertEquals(0, tracker.activeQuarantinedCount(nowMs))
        assertTrue(tracker.activeQuarantinedItems(nowMs).isEmpty())
        assertFalse(tracker.isEntrySuppressed("BUY", "Null Ovoid", nowMs))
        assertFalse(tracker.unquarantineItem("Null Ovoid", nowMs))

        // Finding #6: ordinary single cancel cooldown (NOT quarantined) must NOT return true or be cleared by unquarantineItem!
        tracker.recordCancelled("BUY", "Hydra Heart", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 0, orderedQuantity = 10)
        assertFalse(tracker.unquarantineItem("Hydra Heart", nowMs), "Non-quarantined item must return false")
        assertTrue(tracker.isCancelSuppressed("BUY", "Hydra Heart", nowMs), "Ordinary cooldown must stay intact")

        // Low-fill SELL quarantine (3 outbids <25% filled) + natural expiry via activeQuarantinedItems!
        repeat(3) { i ->
            tracker.recordCancelled("SELL", "Blaze Rod", 30L, nowMs + i * 1_000L, CancelDecision.OUTBID, filledQuantity = 1, orderedQuantity = 20)
        }
        assertEquals(1, tracker.activeQuarantinedCount(nowMs + 2_000L))
        nowMs += (BazaarOrderTracker.SLOT_HOG_QUARANTINE_SEC + 5L) * 1_000L
        assertTrue(tracker.activeQuarantinedItems(nowMs).isEmpty(), "Expired quarantine must clear naturally")
        assertEquals(0, tracker.activeQuarantinedCount(nowMs))
    }

    @Test
    fun `4 Slot-utilization BUY-SELL counts, sessionProfitSeries sparkline math, and schema v13 to v14 migration`() {
        // (a) Thread-safe live BUY/SELL counts on BazaarAutomationEngine (both active AND idle/paused observeManageOrdersScreen - Finding #1!).
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        var engineNowMs = 1_000L
        val engine = BazaarAutomationEngine(clockMs = { engineNowMs }, actionDelayMsProvider = { 50L })
        val mix = listOf(
            ActiveOrderEntry(10, "BUY", "Recombobulator 3000", 2, 0, 8_000_000.0, false, "BUY Recombobulator 3000", emptyList()),
            ActiveOrderEntry(11, "BUY", "Fuming Potato Book", 5, 0, 1_400_000.0, false, "BUY Fuming Potato Book", emptyList()),
            ActiveOrderEntry(12, "SELL", "Hydra Heart", 3, 0, 950_000.0, false, "SELL Hydra Heart", emptyList()),
        )
        // Idle Manage Orders observation updates exact BUY/SELL counts immediately!
        engine.observeManageOrdersScreen(ordersBase.copy(activeOrders = mix))
        assertEquals(2 to 1, engine.activeBuyAndSellCounts())

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        engineNowMs += 100L
        engine.tick(ordersBase.copy(activeOrders = mix.drop(1)), false)
        assertEquals(1 to 1, engine.activeBuyAndSellCounts())

        // Finding #5 & volume revert: rolling 512-point sparkline cap drops oldest anchor without fake 0 cliff,
        // and revertTradeVolume reduces daily history volume accurately.
        val rollLedger = RealizedProfitLedger(clockMs = { engineNowMs })
        rollLedger.recordTradeVolume(50_000_000.0, engineNowMs)
        rollLedger.revertTradeVolume(20_000_000.0, engineNowMs)
        assertEquals(30_000_000.0, rollLedger.dailyHistorySnapshot().first().volumeCoins, 1.0)
        repeat(520) { i ->
            rollLedger.recordBuyFill("Item $i", 1, 1_000.0, engineNowMs + i)
            rollLedger.recordSellFill("Item $i", 1, 2_000.0, 0.0, engineNowMs + i)
        }
        val rolledSeries = rollLedger.sessionProfitSeries(32)
        assertTrue(rolledSeries.first() > 0.0, "After >512 trades, rolling sparkline drops stale 0.0 anchor")

        // (b) Cumulative session profit sparkline series & pure geometry math.
        var nowMs = 1_767_096_000_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        assertEquals(listOf(0.0), ledger.sessionProfitSeries())
        ledger.recordBuyFill("Item A", 1, 1_000_000.0, nowMs)
        ledger.recordSellFill("Item A", 1, 1_200_000.0, 0.01, nowMs + 1_000L) // +188k
        ledger.recordBuyFill("Item B", 1, 1_000_000.0, nowMs + 2_000L)
        ledger.recordSellFill("Item B", 1, 950_000.0, 0.01, nowMs + 3_000L) // -59.5k -> cumulative ~128.5k
        val series = ledger.sessionProfitSeries(16)
        assertEquals(3, series.size)
        assertEquals(0.0, series[0], 1e-6)
        assertTrue(series[1] > 180_000.0)
        assertTrue(series[2] < series[1])

        val spark = ProfitSparklineMath.compute(series, width = 100, height = 18)
        assertEquals(2, spark.segments.size)
        assertTrue(spark.segments[0].isPositive, "First trade was profitable -> green")
        assertFalse(spark.segments[1].isPositive, "Second trade dipped -> red")
        assertTrue(spark.baselineY in 0 until 18)

        // Flat/empty edge cases never NaN or throw.
        assertTrue(ProfitSparklineMath.compute(emptyList(), 100, 18).segments.isEmpty())
        assertEquals(1, ProfitSparklineMath.compute(listOf(0.0), 100, 18).segments.size)

        // (c) Schema v13 -> v14 migration creates .v13.bak and defaults hud.showProfitSparkline = true.
        val v13Path = tempDir.resolve("config.json")
        Files.writeString(
            v13Path,
            """
            {
              "schemaVersion": 13,
              "hud": { "enabled": true }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val store = ConfigStore(v13Path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertTrue(Files.exists(tempDir.resolve("config.json.v13.bak")))
        assertTrue(loaded.hud.showProfitSparkline)
        store.close()
    }
}
