package com.bazaarflipper.profit

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CsvExportResult(
    val tradesPath: Path,
    val dailyPath: Path,
    val tradeRowCount: Int,
    val dailyRowCount: Int,
)

/**
 * Exports realized trade history and multi-day daily profit rollups to RFC-4180 CSV files
 * under `config/bazaar_flipper/exports/` with spreadsheet formula-injection neutralization.
 */
object ProfitCsvExporter {
    private val FILE_STAMP_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US).withZone(ZoneOffset.UTC)

    private const val UTF8_BOM = "\uFEFF"
    private const val CRLF = "\r\n"

    fun defaultExportsDir(configDir: Path): Path =
        configDir.resolve("exports")

    private fun uniqueFile(dir: Path, baseName: String, ext: String): Path {
        var candidate = dir.resolve("$baseName$ext")
        var suffix = 2
        while (Files.exists(candidate)) {
            candidate = dir.resolve("${baseName}_$suffix$ext")
            suffix++
        }
        return candidate
    }

    fun export(
        ledger: RealizedProfitLedger,
        exportsDir: Path,
        nowMs: Long = System.currentTimeMillis(),
    ): CsvExportResult {
        Files.createDirectories(exportsDir)
        val stamp = FILE_STAMP_FMT.format(Instant.ofEpochMilli(nowMs))
        val tradesPath = uniqueFile(exportsDir, "profit_trades_$stamp", ".csv")
        val dailyPath = uniqueFile(exportsDir, "profit_daily_$stamp", ".csv")

        val trades = ledger.allTradesSnapshot()
        val tradesCsv = UTF8_BOM + buildTradesCsv(trades)
        Files.writeString(tradesPath, tradesCsv, StandardCharsets.UTF_8)

        val daily = ledger.dailyHistorySnapshot(maxDays = 365)
        val dailyCsv = UTF8_BOM + buildDailyCsv(daily)
        Files.writeString(dailyPath, dailyCsv, StandardCharsets.UTF_8)

        return CsvExportResult(
            tradesPath = tradesPath,
            dailyPath = dailyPath,
            tradeRowCount = trades.size,
            dailyRowCount = daily.size,
        )
    }

    internal fun buildTradesCsv(trades: List<RealizedTrade>): String = buildString {
        append("timestamp_utc,item_id,item_name,quantity,sell_unit_price,tax_rate,net_proceeds,cost_basis,realized_profit").append(CRLF)
        for (t in trades) {
            val ts = Instant.ofEpochMilli(t.timestampEpochMs).toString()
            append(escapeTextCell(ts)).append(',')
            append(escapeTextCell(t.itemId)).append(',')
            append(escapeTextCell(t.displayName)).append(',')
            append(t.quantity).append(',')
            append(formatNumber(t.sellUnitPrice)).append(',')
            append(String.format(Locale.US, "%.5f", t.taxRate)).append(',')
            append(formatNumber(t.netProceeds)).append(',')
            append(formatNumber(t.costBasis)).append(',')
            append(formatNumber(t.realizedProfit)).append(CRLF)
        }
    }

    internal fun buildDailyCsv(days: List<DailyProfitSummary>): String = buildString {
        append("utc_date,realized_profit,volume_coins,profit_per_100m_vol,trade_count,win_count,loss_count").append(CRLF)
        for (d in days) {
            val eff = d.profitPer100MVolume?.let { formatNumber(it) } ?: ""
            append(escapeTextCell(d.utcDate)).append(',')
            append(formatNumber(d.realizedProfitCoins)).append(',')
            append(formatNumber(d.volumeCoins)).append(',')
            append(eff).append(',')
            append(d.tradeCount).append(',')
            append(d.winCount).append(',')
            append(d.lossCount).append(CRLF)
        }
    }

    internal fun escapeTextCell(raw: String): String {
        val cleaned = raw.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
        val neutralized = if (cleaned.isNotEmpty() && cleaned[0] in charArrayOf('=', '+', '-', '@', '\t')) {
            "'$cleaned"
        } else {
            cleaned
        }
        val needsQuotes = neutralized.indexOfAny(charArrayOf(',', '"', ' ')) >= 0 || neutralized != cleaned
        return if (needsQuotes) {
            "\"${neutralized.replace("\"", "\"\"")}\""
        } else {
            neutralized
        }
    }

    private fun formatNumber(value: Double): String =
        if (value.isFinite()) String.format(Locale.US, "%.2f", value) else "0.00"
}
