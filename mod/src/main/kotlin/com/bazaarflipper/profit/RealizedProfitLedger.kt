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
)

@Serializable
data class PersistedProfitLedger(
    val positions: Map<String, PositionCost> = emptyMap(),
    val trades: List<RealizedTrade> = emptyList(),
    val allTimeRealizedProfit: Double = 0.0,
    val dailyDateUtc: String = "",
    val dailyVolumeUsedCoins: Double = 0.0,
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
        val costBasis = if (existing != null && existing.quantity > 0L) {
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

        val realized = if (existing != null && existing.quantity > 0L) {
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
        )
        trades.add(trade)
        if (trades.size > MAX_STORED_TRADES) {
            trades.removeAt(0)
        }
        sessionRealizedProfit += realized
        allTimeRealizedProfit += realized
        if (countDailyVolume) {
            dailyVolumeUsedCoins += grossProceeds
            sessionDailyVolumeCoins += grossProceeds
        }
        return trade
    }

    /**
     * Records an instant sell (`[Bazaar] Sold Nx Item for X coins!`) against an open flip position.
     * If no tracked position exists for the item (e.g. player instant-sold unrelated farm drops),
     * returns null without polluting trade history while still tracking daily volume when requested.
     */
    @Synchronized
    fun recordInstantSell(
        itemName: String,
        quantity: Int,
        totalCoins: Double,
        nowMs: Long = clockMs(),
        countDailyVolume: Boolean = true,
    ): RealizedTrade? {
        if (quantity <= 0 || !totalCoins.isFinite() || totalCoins < 0.0) return null
        rollDailyWindowIfNeeded(nowMs)
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return null
        if (countDailyVolume) {
            dailyVolumeUsedCoins += totalCoins
            sessionDailyVolumeCoins += totalCoins
        }
        val existing = positions[itemId]
        if (existing == null || existing.quantity <= 0L) {
            return null
        }
        val matchedQty = min(existing.quantity, quantity.toLong())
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
    private fun capturePersistedPayload(): PersistedProfitLedger =
        PersistedProfitLedger(
            positions = LinkedHashMap(positions),
            trades = ArrayList(trades),
            allTimeRealizedProfit = allTimeRealizedProfit,
            dailyDateUtc = dailyDateUtc,
            dailyVolumeUsedCoins = dailyVolumeUsedCoins,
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
        val today = utcDateString(clockMs())
        if (parsed.dailyDateUtc == today && parsed.dailyVolumeUsedCoins.isFinite()) {
            dailyDateUtc = today
            dailyVolumeUsedCoins = max(0.0, parsed.dailyVolumeUsedCoins)
        } else {
            dailyDateUtc = today
            dailyVolumeUsedCoins = 0.0
        }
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
