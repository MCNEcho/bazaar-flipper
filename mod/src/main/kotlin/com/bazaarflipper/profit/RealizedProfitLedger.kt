package com.bazaarflipper.profit

import com.bazaarflipper.market.GuiBazaarMarketSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min

@Serializable
data class PositionCost(
    val displayName: String,
    val quantity: Long,
    val totalCostCoins: Double,
) {
    val averageUnitCost: Double
        get() = if (quantity > 0L) totalCostCoins / quantity.toDouble() else 0.0
}

@Serializable
data class RealizedTrade(
    val timestampEpochMs: Long,
    val itemId: String,
    val displayName: String,
    val quantity: Int,
    val sellUnitPrice: Double,
    val taxRate: Double,
    val netProceeds: Double,
    val costBasis: Double,
    val realizedProfit: Double,
    val unmatched: Boolean = false,
)

@Serializable
data class DailyProfitSummary(
    val utcDate: String,
    val realizedProfitCoins: Double = 0.0,
    val volumeCoins: Double = 0.0,
    val tradeCount: Int = 0,
    val winCount: Int = 0,
    val lossCount: Int = 0,
) {
    val profitPer100MVolume: Double?
        get() = if (volumeCoins >= 1_000_000.0 && realizedProfitCoins.isFinite()) {
            realizedProfitCoins / (volumeCoins / 100_000_000.0)
        } else {
            null
        }
}

@Serializable
data class PersistedProfitLedger(
    val positions: Map<String, PositionCost> = emptyMap(),
    val trades: List<RealizedTrade> = emptyList(),
    val allTimeRealizedProfit: Double = 0.0,
    val dailyDateUtc: String = "",
    val dailyVolumeUsedCoins: Double = 0.0,
    val dailyHistory: Map<String, DailyProfitSummary> = emptyMap(),
)

data class MultiDayProfitTotals(
    val todayDateUtc: String,
    val todayProfit: Double,
    val todayVolume: Double,
    val todayTrades: Int,
    val last7dProfit: Double,
    val last7dVolume: Double,
    val last7dTrades: Int,
    val allTimeProfit: Double,
    val allTimeVolume: Double,
    val allTimeTrades: Int,
)

data class ItemPnLStats(
    val itemId: String,
    val displayName: String,
    val tradeCount: Int,
    val winCount: Int,
    val lossCount: Int,
    val totalCostBasis: Double,
    val totalNetProceeds: Double,
    val totalVolumeCoins: Double,
    val totalRealizedProfit: Double,
    val averageProfitPerTrade: Double,
    val profitPer100MVolume: Double?,
    val winRatePercent: Double,
    val lastTradeEpochMs: Long,
)

data class ItemRealizedPerformance(
    val itemId: String,
    val displayName: String,
    val tradeCount: Int,
    val winCount: Int,
    val lossCount: Int,
    val totalCostBasis: Double,
    val totalRealizedProfit: Double,
    val averageProfitPerTrade: Double,
    val lastTradeEpochMs: Long,
)

data class ProfitSnapshot(
    val sessionRealizedProfit: Double,
    val last24hRealizedProfit: Double,
    val allTimeRealizedProfit: Double,
    val activeRunSeconds: Double,
    val realizedProfitPerHour: Double,
    val dailyVolumeUsedCoins: Double,
    val dailyLimitRemainingCoins: Double,
    val estimatedHoursToDailyLimit: Double?,
    val coinsTiedUp: Double,
    val tradeCount: Int,
    val sessionVolumeCoins: Double = 0.0,
)

class RealizedProfitLedger(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val positions = LinkedHashMap<String, PositionCost>()
    private val trades = ArrayList<RealizedTrade>()
    private val dailyHistory = LinkedHashMap<String, DailyProfitSummary>()
    private val sessionProfitCurve = ArrayList<Double>().apply { add(0.0) }

    private var allTimeRealizedProfit: Double = 0.0
    private var sessionRealizedProfit: Double = 0.0
    private var sessionDailyVolumeCoins: Double = 0.0
    private var sessionTotalVolumeCoins: Double = 0.0
    private var dailyDateUtc: String = utcDateString(clockMs())
    private var dailyVolumeUsedCoins: Double = 0.0
    private var openBuyOrderCoins: Double = 0.0

    private var accumulatedActiveRunMs: Long = 0L
    private var activeRunStartedAtMs: Long? = null

    @Volatile
    var lastLoadWarning: String? = null
        private set

    @Volatile
    private var corruptWriteProtectedPath: Path? = null

    private val fileWriteLock = Any()
    private val pendingAsyncSave = AtomicReference<Pair<Path, PersistedProfitLedger>?>(null)
    private val asyncSaveExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "bazaar-profit-ledger-writer").apply { isDaemon = true }
    }

    @Synchronized
    fun startNewSession(nowMs: Long = clockMs()) {
        sessionRealizedProfit = 0.0
        sessionDailyVolumeCoins = 0.0
        sessionTotalVolumeCoins = 0.0
        sessionProfitCurve.clear()
        sessionProfitCurve.add(0.0)
        accumulatedActiveRunMs = 0L
        activeRunStartedAtMs = null
        rollDailyWindowIfNeeded(nowMs)
    }

    @Synchronized
    fun onAutoFlipStarted(nowMs: Long = clockMs()) {
        if (activeRunStartedAtMs == null) {
            activeRunStartedAtMs = nowMs
        }
    }

    @Synchronized
    fun onAutoFlipStopped(nowMs: Long = clockMs()) {
        val started = activeRunStartedAtMs ?: return
        accumulatedActiveRunMs += max(0L, nowMs - started)
        activeRunStartedAtMs = null
    }

    @Synchronized
    fun activeRunSeconds(nowMs: Long = clockMs()): Double {
        val liveDelta = activeRunStartedAtMs?.let { max(0L, nowMs - it) } ?: 0L
        return (accumulatedActiveRunMs + liveDelta) / 1000.0
    }

    @Synchronized
    fun setOpenBuyOrderCoins(coins: Double) {
        openBuyOrderCoins = if (coins.isFinite() && coins > 0.0) coins else 0.0
    }

    @Synchronized
    fun recordTradeVolume(
        coins: Double,
        nowMs: Long = clockMs(),
    ) {
        if (!coins.isFinite() || coins <= 0.0) return
        rollDailyWindowIfNeeded(nowMs)
        dailyVolumeUsedCoins += coins
        sessionDailyVolumeCoins += coins
        sessionTotalVolumeCoins += coins
        addDailyVolume(nowMs, coins)
    }

    @Synchronized
    fun revertTradeVolume(
        coins: Double,
        nowMs: Long = clockMs(),
    ) {
        if (!coins.isFinite() || coins <= 0.0) return
        rollDailyWindowIfNeeded(nowMs)
        dailyVolumeUsedCoins = max(0.0, dailyVolumeUsedCoins - coins)
        sessionDailyVolumeCoins = max(0.0, sessionDailyVolumeCoins - coins)
        sessionTotalVolumeCoins = max(0.0, sessionTotalVolumeCoins - coins)
        addDailyVolume(nowMs, -coins)
    }

    @Synchronized
    fun recordBuyFill(
        itemName: String,
        quantity: Int,
        unitPrice: Double,
        nowMs: Long = clockMs(),
        countDailyVolume: Boolean = true,
    ) {
        if (quantity <= 0 || !unitPrice.isFinite() || unitPrice <= 0.0) return
        recordBuyFillWithTotalCoins(itemName, quantity, unitPrice * quantity.toDouble(), nowMs, countDailyVolume)
    }

    @Synchronized
    fun recordBuyFillWithTotalCoins(
        itemName: String,
        quantity: Int,
        totalCoins: Double,
        nowMs: Long = clockMs(),
        countDailyVolume: Boolean = true,
    ) {
        if (quantity <= 0 || !totalCoins.isFinite() || totalCoins <= 0.0) return
        rollDailyWindowIfNeeded(nowMs)
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return

        val existing = positions[itemId]
        positions[itemId] = if (existing == null) {
            PositionCost(displayName = itemName.trim(), quantity = quantity.toLong(), totalCostCoins = totalCoins)
        } else {
            PositionCost(
                displayName = existing.displayName.ifEmpty { itemName.trim() },
                quantity = existing.quantity + quantity.toLong(),
                totalCostCoins = existing.totalCostCoins + totalCoins,
            )
        }
        if (countDailyVolume) {
            dailyVolumeUsedCoins += totalCoins
            sessionDailyVolumeCoins += totalCoins
            sessionTotalVolumeCoins += totalCoins
            addDailyVolume(nowMs, totalCoins)
        }
    }

    @Synchronized
    fun recordSellFill(
        itemName: String,
        quantity: Int,
        unitPrice: Double,
        taxRate: Double,
        nowMs: Long = clockMs(),
        countDailyVolume: Boolean = true,
    ): RealizedTrade? {
        if (quantity <= 0 || !unitPrice.isFinite() || unitPrice <= 0.0) return null
        val safeTax = if (taxRate.isFinite()) taxRate.coerceIn(0.0, 1.0) else 0.0
        val grossProceeds = unitPrice * quantity.toDouble()
        return recordSellFillNetProceeds(
            itemName = itemName,
            quantity = quantity,
            netProceedsCoins = grossProceeds * (1.0 - safeTax),
            grossUnitPrice = unitPrice,
            taxRate = safeTax,
            nowMs = nowMs,
            countDailyVolume = countDailyVolume,
        )
    }

    /** Records a sell claim using the already-after-tax total coins reported in `[Bazaar] Claimed ...`. */
    @Synchronized
    fun recordSellFillNetProceeds(
        itemName: String,
        quantity: Int,
        netProceedsCoins: Double,
        grossUnitPrice: Double,
        taxRate: Double = 0.0,
        nowMs: Long = clockMs(),
        countDailyVolume: Boolean = true,
    ): RealizedTrade? {
        if (quantity <= 0 || !netProceedsCoins.isFinite() || netProceedsCoins < 0.0) return null
        val safeTax = if (taxRate.isFinite()) taxRate.coerceIn(0.0, 1.0) else 0.0
        rollDailyWindowIfNeeded(nowMs)
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return null

        val netProceeds = netProceedsCoins
        val grossProceeds = if (grossUnitPrice.isFinite() && grossUnitPrice > 0.0) {
            grossUnitPrice * quantity.toDouble()
        } else {
            netProceeds
        }
        val effectiveUnitPrice = if (grossUnitPrice.isFinite() && grossUnitPrice > 0.0) {
            grossUnitPrice
        } else {
            netProceeds / quantity.toDouble()
        }
        val existing = positions[itemId]
        val isUnmatched = existing == null || existing.quantity <= 0L
        val costBasis = if (!isUnmatched) {
            val qtyUsed = min(existing.quantity, quantity.toLong())
            val basis = existing.averageUnitCost * qtyUsed.toDouble()
            val remainingQty = existing.quantity - qtyUsed
            if (remainingQty <= 0L) {
                positions.remove(itemId)
            } else {
                positions[itemId] = existing.copy(
                    quantity = remainingQty,
                    totalCostCoins = max(0.0, existing.totalCostCoins - basis),
                )
            }
            basis
        } else {
            netProceeds
        }

        val realized = if (!isUnmatched) {
            val matchedQty = min(existing.quantity, quantity.toLong())
            val matchedNet = netProceeds * (matchedQty.toDouble() / quantity.toDouble())
            matchedNet - costBasis
        } else {
            0.0
        }

        val trade = RealizedTrade(
            timestampEpochMs = nowMs,
            itemId = itemId,
            displayName = itemName.trim(),
            quantity = quantity,
            sellUnitPrice = effectiveUnitPrice,
            taxRate = safeTax,
            netProceeds = netProceeds,
            costBasis = costBasis,
            realizedProfit = realized,
            unmatched = isUnmatched,
        )
        trades.add(trade)
        if (trades.size > MAX_STORED_TRADES) {
            trades.removeAt(0)
        }
        sessionRealizedProfit += realized
        allTimeRealizedProfit += realized
        appendSessionProfitPoint(sessionRealizedProfit)
        recordDailyTrade(nowMs, realized)
        if (countDailyVolume) {
            dailyVolumeUsedCoins += grossProceeds
            sessionDailyVolumeCoins += grossProceeds
            sessionTotalVolumeCoins += grossProceeds
            addDailyVolume(nowMs, grossProceeds)
        }
        return trade
    }

    /**
     * Records an instant sell (`[Bazaar] Sold Nx Item for X coins!`) against an open flip position.
     * Subtracts [activeEscrowedSellQty] (units currently locked in live Bazaar Sell Offers, which
     * cannot be instant-sold unless cancelled first) so manual sack/inventory instant-sells never
     * steal cost basis or disable stop-loss on active Sell Offers.
     * If no unlisted tracked position exists for the item, returns null without polluting trade
     * history while still tracking daily volume when requested.
     */
    @Synchronized
    fun recordInstantSell(
        itemName: String,
        quantity: Int,
        totalCoins: Double,
        nowMs: Long = clockMs(),
        countDailyVolume: Boolean = true,
        activeEscrowedSellQty: Long = 0L,
    ): RealizedTrade? {
        if (quantity <= 0 || !totalCoins.isFinite() || totalCoins < 0.0) return null
        rollDailyWindowIfNeeded(nowMs)
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return null
        if (countDailyVolume) {
            dailyVolumeUsedCoins += totalCoins
            sessionDailyVolumeCoins += totalCoins
            sessionTotalVolumeCoins += totalCoins
            addDailyVolume(nowMs, totalCoins)
        }
        val existing = positions[itemId]
        if (existing == null || existing.quantity <= 0L) {
            return null
        }
        val unlistedQty = (existing.quantity - activeEscrowedSellQty.coerceAtLeast(0L)).coerceAtLeast(0L)
        if (unlistedQty <= 0L) {
            return null
        }
        val matchedQty = min(unlistedQty, quantity.toLong())
        val costBasis = existing.averageUnitCost * matchedQty.toDouble()
        val remainingQty = existing.quantity - matchedQty
        if (remainingQty <= 0L) {
            positions.remove(itemId)
        } else {
            positions[itemId] = existing.copy(
                quantity = remainingQty,
                totalCostCoins = max(0.0, existing.totalCostCoins - costBasis),
            )
        }
        val matchedNet = totalCoins * (matchedQty.toDouble() / quantity.toDouble())
        val realized = matchedNet - costBasis
        val trade = RealizedTrade(
            timestampEpochMs = nowMs,
            itemId = itemId,
            displayName = itemName.trim(),
            quantity = matchedQty.toInt(),
            sellUnitPrice = totalCoins / quantity.toDouble(),
            taxRate = 0.0,
            netProceeds = matchedNet,
            costBasis = costBasis,
            realizedProfit = realized,
        )
        trades.add(trade)
        if (trades.size > MAX_STORED_TRADES) {
            trades.removeAt(0)
        }
        sessionRealizedProfit += realized
        allTimeRealizedProfit += realized
        appendSessionProfitPoint(sessionRealizedProfit)
        recordDailyTrade(nowMs, realized)
        return trade
    }

    @Synchronized
    fun clearPosition(itemName: String): Boolean {
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return false
        return positions.remove(itemId) != null
    }

    @Synchronized
    fun clearAllPositions(): Int {
        val removed = positions.size
        positions.clear()
        return removed
    }

    @Synchronized
    fun openPositionCount(): Int = positions.count { it.value.quantity > 0L }

    @Synchronized
    fun realizedProfitPerHour(nowMs: Long = clockMs()): Double {
        val runSec = activeRunSeconds(nowMs)
        if (runSec <= 0.0) return 0.0
        return (sessionRealizedProfit / runSec) * 3600.0
    }

    @Synchronized
    fun realizedProfitLast24h(nowMs: Long = clockMs()): Double {
        val cutoff = nowMs - DAY_MS
        var sum = 0.0
        for (trade in trades) {
            if (trade.timestampEpochMs >= cutoff) {
                sum += trade.realizedProfit
            }
        }
        return sum
    }

    @Synchronized
    fun dailyVolumeUsedCoins(nowMs: Long = clockMs()): Double {
        rollDailyWindowIfNeeded(nowMs)
        return dailyVolumeUsedCoins
    }

    @Synchronized
    fun dailyLimitRemainingCoins(dailyLimitCoins: Double, nowMs: Long = clockMs()): Double {
        rollDailyWindowIfNeeded(nowMs)
        return max(0.0, dailyLimitCoins.coerceAtLeast(0.0) - dailyVolumeUsedCoins)
    }

    @Synchronized
    fun estimatedHoursToDailyLimit(dailyLimitCoins: Double, nowMs: Long = clockMs()): Double? {
        rollDailyWindowIfNeeded(nowMs)
        val remaining = dailyLimitCoins.coerceAtLeast(0.0) - dailyVolumeUsedCoins
        if (remaining <= 0.0) return 0.0
        val runHours = activeRunSeconds(nowMs) / 3600.0
        if (runHours <= 0.0 || sessionDailyVolumeCoins <= 0.0) return null
        val burnPerHour = sessionDailyVolumeCoins / runHours
        if (burnPerHour <= 0.0 || !burnPerHour.isFinite()) return null
        return remaining / burnPerHour
    }

    @Synchronized
    fun coinsTiedUp(extraOpenBuyOrdersCoins: Double = openBuyOrderCoins): Double {
        val inventoryCost = positions.values.sumOf { max(0.0, it.totalCostCoins) }
        val extra = if (extraOpenBuyOrdersCoins.isFinite() && extraOpenBuyOrdersCoins > 0.0) extraOpenBuyOrdersCoins else 0.0
        return inventoryCost + extra
    }

    @Synchronized
    fun positionFor(itemName: String): PositionCost? =
        positions[GuiBazaarMarketSource.normalizeItemId(itemName)]

    @Synchronized
    fun heldItemNames(): List<String> =
        positions.values.filter { it.quantity > 0L }.map { it.displayName }

    @Synchronized
    fun itemPerformance(
        nowMs: Long = clockMs(),
        lookbackMs: Long = DAY_MS,
    ): Map<String, ItemRealizedPerformance> {
        if (trades.isEmpty()) return emptyMap()
        val cutoff = nowMs - lookbackMs.coerceAtLeast(0L)
        data class Acc(
            var displayName: String,
            var tradeCount: Int = 0,
            var winCount: Int = 0,
            var lossCount: Int = 0,
            var totalCostBasis: Double = 0.0,
            var totalProfit: Double = 0.0,
            var lastTs: Long = 0L,
        )
        val byItem = LinkedHashMap<String, Acc>()
        for (t in trades) {
            if (t.timestampEpochMs < cutoff) continue
            val acc = byItem.getOrPut(t.itemId) { Acc(t.displayName) }
            if (acc.displayName.isBlank() && t.displayName.isNotBlank()) acc.displayName = t.displayName
            acc.tradeCount++
            if (t.realizedProfit > 0.0) acc.winCount++ else if (t.realizedProfit < 0.0) acc.lossCount++
            acc.totalCostBasis += max(0.0, t.costBasis)
            acc.totalProfit += t.realizedProfit
            if (t.timestampEpochMs > acc.lastTs) acc.lastTs = t.timestampEpochMs
        }
        val result = LinkedHashMap<String, ItemRealizedPerformance>(byItem.size)
        for ((id, acc) in byItem) {
            result[id] = ItemRealizedPerformance(
                itemId = id,
                displayName = acc.displayName,
                tradeCount = acc.tradeCount,
                winCount = acc.winCount,
                lossCount = acc.lossCount,
                totalCostBasis = acc.totalCostBasis,
                totalRealizedProfit = acc.totalProfit,
                averageProfitPerTrade = if (acc.tradeCount > 0) acc.totalProfit / acc.tradeCount.toDouble() else 0.0,
                lastTradeEpochMs = acc.lastTs,
            )
        }
        return result
    }

    /**
     * Converts recent realized per-item profit/loss performance (last 6h, decayed smoothly toward 1.0)
     * into bounded FlipScorer score multipliers (0.45..1.35) using aggregate cost/profit so splitting
     * an order across partial claims never distorts the bonus or penalty.
     */
    @Synchronized
    fun itemProfitScoreMultipliers(nowMs: Long = clockMs()): Map<String, Double> {
        val perf = itemPerformance(nowMs = nowMs, lookbackMs = FEEDBACK_WINDOW_MS)
        if (perf.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Double>(perf.size * 2)
        for ((id, p) in perf) {
            val ageMs = (nowMs - p.lastTradeEpochMs).coerceAtLeast(0L)
            if (ageMs >= FEEDBACK_WINDOW_MS) continue
            val decay = (1.0 - ageMs.toDouble() / FEEDBACK_WINDOW_MS.toDouble()).coerceIn(0.0, 1.0)
            val raw = when {
                p.totalRealizedProfit < 0.0 -> {
                    val lossPct = if (p.totalCostBasis > 0.0) (-p.totalRealizedProfit / p.totalCostBasis) * 100.0 else 0.0
                    when {
                        lossPct >= 2.0 || p.totalRealizedProfit <= -100_000.0 -> 0.45
                        else -> 0.70
                    }
                }
                p.totalRealizedProfit > 0.0 && p.winCount > 0 -> {
                    val winRate = p.winCount.toDouble() / p.tradeCount.toDouble()
                    val magBonus = (kotlin.math.ln1p(p.totalRealizedProfit / 100_000.0) * 0.14).coerceIn(0.04, 0.35)
                    (1.0 + magBonus * winRate).coerceIn(1.0, 1.35)
                }
                else -> 1.0
            }
            if (raw != 1.0) {
                val multiplier = (1.0 + (raw - 1.0) * decay).coerceIn(0.45, 1.35)
                out[id] = multiplier
                out[id.lowercase(java.util.Locale.ROOT)] = multiplier
            }
        }
        return out
    }

    @Synchronized
    fun heldPositionCosts(): Map<String, Double> {
        if (positions.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Double>(positions.size)
        for ((id, pos) in positions) {
            if (pos.quantity > 0L && pos.totalCostCoins.isFinite() && pos.totalCostCoins > 0.0) {
                out[id] = pos.totalCostCoins
            }
        }
        return out
    }

    @Synchronized
    fun snapshot(dailyLimitCoins: Double = DEFAULT_DAILY_LIMIT_COINS, nowMs: Long = clockMs()): ProfitSnapshot {
        rollDailyWindowIfNeeded(nowMs)
        return ProfitSnapshot(
            sessionRealizedProfit = sessionRealizedProfit,
            last24hRealizedProfit = realizedProfitLast24h(nowMs),
            allTimeRealizedProfit = allTimeRealizedProfit,
            activeRunSeconds = activeRunSeconds(nowMs),
            realizedProfitPerHour = realizedProfitPerHour(nowMs),
            dailyVolumeUsedCoins = dailyVolumeUsedCoins,
            dailyLimitRemainingCoins = dailyLimitRemainingCoins(dailyLimitCoins, nowMs),
            estimatedHoursToDailyLimit = estimatedHoursToDailyLimit(dailyLimitCoins, nowMs),
            coinsTiedUp = coinsTiedUp(),
            tradeCount = trades.size,
            sessionVolumeCoins = sessionTotalVolumeCoins,
        )
    }

    @Synchronized
    fun allTradesSnapshot(): List<RealizedTrade> = trades.toList()

    @Synchronized
    fun sessionProfitSeries(maxPoints: Int = 32): List<Double> {
        val cap = maxPoints.coerceAtLeast(2)
        if (sessionProfitCurve.size <= cap) return sessionProfitCurve.toList()
        val out = ArrayList<Double>(cap)
        val lastIdx = sessionProfitCurve.size - 1
        for (i in 0 until cap) {
            val idx = ((i.toDouble() / (cap - 1).toDouble()) * lastIdx).toInt().coerceIn(0, lastIdx)
            out.add(sessionProfitCurve[idx])
        }
        return out
    }

    @Synchronized
    fun dailyHistorySnapshot(maxDays: Int = 30): List<DailyProfitSummary> =
        dailyHistory.values
            .sortedByDescending { it.utcDate }
            .take(maxDays.coerceAtLeast(1))

    @Synchronized
    fun multiDayTotals(nowMs: Long = clockMs()): MultiDayProfitTotals {
        rollDailyWindowIfNeeded(nowMs)
        val today = utcDateString(nowMs)
        val todayEntry = dailyHistory[today]
        val cutoffDate = Instant.ofEpochMilli(nowMs)
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
            .minusDays(6L)
            .toString()

        var last7Profit = 0.0
        var last7Vol = 0.0
        var last7Trades = 0
        var allVol = 0.0
        var allTrades = 0
        for (day in dailyHistory.values) {
            if (day.volumeCoins.isFinite() && day.volumeCoins > 0.0) allVol += day.volumeCoins
            allTrades += day.tradeCount
            if (day.utcDate >= cutoffDate) {
                if (day.realizedProfitCoins.isFinite()) last7Profit += day.realizedProfitCoins
                if (day.volumeCoins.isFinite() && day.volumeCoins > 0.0) last7Vol += day.volumeCoins
                last7Trades += day.tradeCount
            }
        }
        return MultiDayProfitTotals(
            todayDateUtc = today,
            todayProfit = todayEntry?.realizedProfitCoins ?: 0.0,
            todayVolume = max(dailyVolumeUsedCoins, todayEntry?.volumeCoins ?: 0.0),
            todayTrades = todayEntry?.tradeCount ?: 0,
            last7dProfit = last7Profit,
            last7dVolume = last7Vol,
            last7dTrades = last7Trades,
            allTimeProfit = allTimeRealizedProfit,
            allTimeVolume = allVol,
            allTimeTrades = max(trades.size, allTrades),
        )
    }

    @Synchronized
    fun itemPnLReport(
        nowMs: Long = clockMs(),
        lookbackMs: Long? = null,
    ): List<ItemPnLStats> {
        if (trades.isEmpty()) return emptyList()
        val cutoff = lookbackMs?.let { nowMs - it.coerceAtLeast(0L) } ?: Long.MIN_VALUE
        data class Acc(
            var displayName: String,
            var tradeCount: Int = 0,
            var winCount: Int = 0,
            var lossCount: Int = 0,
            var totalCostBasis: Double = 0.0,
            var totalNetProceeds: Double = 0.0,
            var totalProfit: Double = 0.0,
            var lastTs: Long = 0L,
        )
        val byItem = LinkedHashMap<String, Acc>()
        for (t in trades) {
            if (t.timestampEpochMs < cutoff) continue
            val acc = byItem.getOrPut(t.itemId) { Acc(t.displayName) }
            if (acc.displayName.isBlank() && t.displayName.isNotBlank()) acc.displayName = t.displayName
            acc.tradeCount++
            if (t.realizedProfit > 0.0) acc.winCount++ else if (t.realizedProfit < 0.0) acc.lossCount++
            acc.totalCostBasis += max(0.0, t.costBasis)
            acc.totalNetProceeds += max(0.0, t.netProceeds)
            acc.totalProfit += t.realizedProfit
            if (t.timestampEpochMs > acc.lastTs) acc.lastTs = t.timestampEpochMs
        }
        return byItem.entries.map { (id, acc) ->
            val totalVol = acc.totalCostBasis + acc.totalNetProceeds
            val profitPer100M = if (totalVol >= 1_000_000.0) {
                acc.totalProfit / (totalVol / 100_000_000.0)
            } else {
                null
            }
            val winRate = if (acc.tradeCount > 0) (acc.winCount.toDouble() / acc.tradeCount.toDouble()) * 100.0 else 0.0
            ItemPnLStats(
                itemId = id,
                displayName = acc.displayName.ifBlank { id },
                tradeCount = acc.tradeCount,
                winCount = acc.winCount,
                lossCount = acc.lossCount,
                totalCostBasis = acc.totalCostBasis,
                totalNetProceeds = acc.totalNetProceeds,
                totalVolumeCoins = totalVol,
                totalRealizedProfit = acc.totalProfit,
                averageProfitPerTrade = if (acc.tradeCount > 0) acc.totalProfit / acc.tradeCount.toDouble() else 0.0,
                profitPer100MVolume = profitPer100M,
                winRatePercent = winRate,
                lastTradeEpochMs = acc.lastTs,
            )
        }.sortedByDescending { it.totalRealizedProfit }
    }

    private fun appendSessionProfitPoint(cumulativeProfit: Double) {
        if (!cumulativeProfit.isFinite()) return
        sessionProfitCurve.add(cumulativeProfit)
        if (sessionProfitCurve.size > MAX_SESSION_CURVE_POINTS) {
            // Slide window cleanly instead of keeping a stale 0.0 anchor that creates an artificial cliff.
            sessionProfitCurve.removeAt(0)
        }
    }

    private fun recordDailyTrade(nowMs: Long, realizedProfit: Double) {
        val date = utcDateString(nowMs)
        val cur = dailyHistory[date] ?: DailyProfitSummary(utcDate = date)
        dailyHistory[date] = cur.copy(
            realizedProfitCoins = cur.realizedProfitCoins + if (realizedProfit.isFinite()) realizedProfit else 0.0,
            tradeCount = cur.tradeCount + 1,
            winCount = cur.winCount + if (realizedProfit > 0.0) 1 else 0,
            lossCount = cur.lossCount + if (realizedProfit < 0.0) 1 else 0,
        )
        pruneDailyHistoryLocked()
    }

    private fun addDailyVolume(nowMs: Long, deltaCoins: Double) {
        if (!deltaCoins.isFinite() || deltaCoins == 0.0) return
        val date = utcDateString(nowMs)
        val cur = dailyHistory[date] ?: DailyProfitSummary(utcDate = date)
        dailyHistory[date] = cur.copy(volumeCoins = max(0.0, cur.volumeCoins + deltaCoins))
        pruneDailyHistoryLocked()
    }

    private fun pruneDailyHistoryLocked() {
        if (dailyHistory.size <= MAX_DAILY_HISTORY_DAYS) return
        val dropKeys = dailyHistory.keys.sorted().take(dailyHistory.size - MAX_DAILY_HISTORY_DAYS)
        for (k in dropKeys) {
            dailyHistory.remove(k)
        }
    }

    @Synchronized
    private fun capturePersistedPayload(): PersistedProfitLedger =
        PersistedProfitLedger(
            positions = LinkedHashMap(positions),
            trades = ArrayList(trades),
            allTimeRealizedProfit = allTimeRealizedProfit,
            dailyDateUtc = dailyDateUtc,
            dailyVolumeUsedCoins = dailyVolumeUsedCoins,
            dailyHistory = LinkedHashMap(dailyHistory),
        )

    private fun writePayloadAtomically(path: Path, payload: PersistedProfitLedger) {
        synchronized(fileWriteLock) {
            if (corruptWriteProtectedPath != null && corruptWriteProtectedPath == path) {
                throw IOException("Refusing to overwrite unbacked-up corrupt profit ledger at $path")
            }
            val encoded = JSON.encodeToString(payload)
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
        }
    }

    fun save(path: Path) {
        pendingAsyncSave.set(null)
        val payload = capturePersistedPayload()
        writePayloadAtomically(path, payload)
    }

    /**
     * Coalesces and writes the ledger off-thread so large trade histories never stall game ticks.
     */
    fun saveAsync(path: Path, onFailure: (Throwable) -> Unit = {}) {
        val payload = capturePersistedPayload()
        val wasEmpty = pendingAsyncSave.getAndSet(path to payload) == null
        if (wasEmpty && !asyncSaveExecutor.isShutdown) {
            asyncSaveExecutor.execute {
                while (true) {
                    val next = pendingAsyncSave.getAndSet(null) ?: break
                    runCatching { writePayloadAtomically(next.first, next.second) }
                        .onFailure(onFailure)
                }
            }
        }
    }

    fun flushAndSaveSync(path: Path?, timeoutMs: Long = 2_000L, onFailure: (Throwable) -> Unit = {}) {
        // Drain any queued/in-flight async writes FIRST so an older background write can never
        // overtake or race the final shutdown save on the shared `.tmp` file.
        pendingAsyncSave.set(null)
        asyncSaveExecutor.shutdown()
        runCatching { asyncSaveExecutor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS) }
            .onFailure(onFailure)
        if (path != null) {
            runCatching { save(path) }.onFailure(onFailure)
        }
    }

    @Synchronized
    fun load(path: Path) {
        lastLoadWarning = null
        corruptWriteProtectedPath = null
        if (!Files.exists(path)) return
        val raw = try {
            Files.readString(path, StandardCharsets.UTF_8)
        } catch (ex: Exception) {
            val backup = backupCorruptLedger(path)
            if (backup == null) corruptWriteProtectedPath = path
            lastLoadWarning = "Failed to read profit ledger (${ex.message}); backed up to ${backup?.fileName ?: "FAILED (writes paused)"}"
            return
        }
        val parsed = try {
            JSON.decodeFromString<PersistedProfitLedger>(raw)
        } catch (ex: Exception) {
            val backup = backupCorruptLedger(path)
            if (backup == null) corruptWriteProtectedPath = path
            lastLoadWarning = "Corrupt profit ledger detected (${ex.message}); backed up to ${backup?.fileName ?: "FAILED (writes paused)"}"
            return
        }
        positions.clear()
        positions.putAll(parsed.positions)
        trades.clear()
        trades.addAll(parsed.trades.takeLast(MAX_STORED_TRADES))
        allTimeRealizedProfit = if (parsed.allTimeRealizedProfit.isFinite()) parsed.allTimeRealizedProfit else 0.0
        dailyHistory.clear()
        if (parsed.dailyHistory.isNotEmpty()) {
            for ((date, summary) in parsed.dailyHistory) {
                if (date.isNotBlank()) {
                    dailyHistory[date] = summary.copy(
                        utcDate = date,
                        realizedProfitCoins = if (summary.realizedProfitCoins.isFinite()) summary.realizedProfitCoins else 0.0,
                        volumeCoins = if (summary.volumeCoins.isFinite()) max(0.0, summary.volumeCoins) else 0.0,
                    )
                }
            }
        } else if (trades.isNotEmpty()) {
            // Backfill daily rollups (profit, trade counts, and estimated volume from cost+proceeds)
            // on upgrade from v0.2.0 so 7d profit/100M efficiency is never inflated by missing volume.
            for (t in trades) {
                recordDailyTrade(t.timestampEpochMs, t.realizedProfit)
                val estVol = max(0.0, t.costBasis) + max(0.0, t.netProceeds)
                if (estVol > 0.0) {
                    addDailyVolume(t.timestampEpochMs, estVol)
                }
            }
        }
        val today = utcDateString(clockMs())
        if (parsed.dailyDateUtc == today && parsed.dailyVolumeUsedCoins.isFinite()) {
            dailyDateUtc = today
            dailyVolumeUsedCoins = max(0.0, parsed.dailyVolumeUsedCoins)
            val curToday = dailyHistory[today]
            if (curToday == null || curToday.volumeCoins < dailyVolumeUsedCoins) {
                dailyHistory[today] = (curToday ?: DailyProfitSummary(utcDate = today)).copy(
                    volumeCoins = dailyVolumeUsedCoins,
                )
            }
        } else {
            dailyDateUtc = today
            dailyVolumeUsedCoins = 0.0
        }
        pruneDailyHistoryLocked()
    }

    private fun backupCorruptLedger(path: Path): Path? =
        runCatching {
            val backup = path.resolveSibling("${path.fileName}.corrupt.${clockMs()}")
            Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING)
            backup
        }.getOrNull()

    private fun rollDailyWindowIfNeeded(nowMs: Long) {
        val today = utcDateString(nowMs)
        if (today != dailyDateUtc) {
            dailyDateUtc = today
            dailyVolumeUsedCoins = 0.0
            sessionDailyVolumeCoins = 0.0
        }
    }

    companion object {
        const val DEFAULT_DAILY_LIMIT_COINS = 15_000_000_000.0
        private const val DAY_MS = 86_400_000L
        const val FEEDBACK_WINDOW_MS = 6L * 3_600_000L
        private const val MAX_STORED_TRADES = 10_000
        private const val MAX_DAILY_HISTORY_DAYS = 365
        private const val MAX_SESSION_CURVE_POINTS = 512
        private val JSON = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }

        fun defaultPath(configDir: Path): Path =
            configDir.resolve("bazaar_flipper").resolve("profit_ledger.json")

        private fun utcDateString(epochMs: Long): String =
            Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate().toString()
    }
}
