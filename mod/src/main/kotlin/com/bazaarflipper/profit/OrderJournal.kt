package com.bazaarflipper.profit

import com.bazaarflipper.market.GuiBazaarMarketSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@Serializable
enum class OrderJournalEventType {
    PLACED,
    PROGRESS,
    CLAIMED,
    CANCELLED,
    STOP_LOSS_HELD,
    UNDERWATER_CLEARED,
}

@Serializable
data class OrderJournalEvent(
    val orderId: Long,
    val timestampMs: Long,
    val type: OrderJournalEventType,
    val side: String,
    val itemId: String,
    val itemName: String,
    val quantity: Int = 0,
    val filledQuantity: Int = 0,
    val unitPrice: Double = 0.0,
    val totalCoins: Double = 0.0,
    val reason: String = "",
)

data class ActiveOrderProgress(
    val orderId: Long,
    val side: String,
    val itemId: String,
    val itemName: String,
    val placedAtMs: Long,
    val lastProgressAtMs: Long,
    val orderedQuantity: Int,
    val filledQuantity: Int,
    val claimedQuantity: Int = 0,
    val unitPrice: Double,
)

/**
 * Append-only JSONL order lifecycle journal (`order_journal.jsonl`).
 * Tracks active order fill progression (`lastProgressAtMs`), persisted underwater start times
 * (`underwaterSinceMs`), and recent lifecycle events for partial harvesting, timed stop-loss,
 * and slot-hour analytics. Disk writes happen off-thread on a single daemon writer.
 */
class OrderJournal(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
) {
    private data class MissingObservation(
        val firstMissingMs: Long,
        val firstContainerId: Int,
    )

    private val nextOrderId = AtomicLong(1L)
    private val activeByKey = LinkedHashMap<String, ActiveOrderProgress>()
    private val previousActiveByKey = LinkedHashMap<String, ActiveOrderProgress>()
    private val missingObservations = LinkedHashMap<String, MissingObservation>()
    private val underwaterSinceByItem = LinkedHashMap<String, Long>()
    private val lastStopLossLoggedAtMsByItem = LinkedHashMap<String, Long>()
    private val recentEvents = ArrayDeque<OrderJournalEvent>()

    @Volatile
    private var journalPath: Path? = null

    private val writerExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "bazaar-order-journal-writer").apply { isDaemon = true }
    }

    companion object {
        const val DEFAULT_MAX_FILE_BYTES = 2L * 1024L * 1024L
        const val MAX_RECENT_EVENTS = 500
        const val STOP_LOSS_LOG_DEDUP_MS = 120_000L
        const val DEFAULT_PRUNE_GRACE_MS = 10_000L
        const val DEFAULT_PRUNE_CONFIRM_MS = 8_000L
        const val PRUNE_STALE_MARKER_MS = 120_000L
        private val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun defaultPath(configDir: Path): Path =
            configDir.resolve("bazaar_flipper").resolve("order_journal.jsonl")

        private fun keyFor(side: String, itemId: String): String =
            "${side.trim().uppercase(Locale.ROOT)}:${itemId.trim().uppercase(Locale.ROOT)}"
    }

    @Synchronized
    fun attach(path: Path) {
        journalPath = path
        var maxId = 0L
        // Replay rotated `.1` file BEFORE current file so live orders, order IDs, and underwater
        // timestamps survive file rotation + restart without losing state.
        val rotated = path.resolveSibling("${path.fileName}.1")
        for (source in listOf(rotated, path)) {
            if (!Files.exists(source)) continue
            val lines = runCatching { Files.readAllLines(source, StandardCharsets.UTF_8) }.getOrNull() ?: continue
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                val ev = runCatching { JSON.decodeFromString<OrderJournalEvent>(trimmed) }.getOrNull() ?: continue
                if (ev.orderId > maxId) maxId = ev.orderId
                applyEventInMemory(ev)
            }
        }
        nextOrderId.set(maxId + 1L)
    }

    @Synchronized
    fun recordPlaced(
        side: String,
        itemName: String,
        quantity: Int,
        unitPrice: Double,
        nowMs: Long = clockMs(),
    ): OrderJournalEvent {
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        val ev = OrderJournalEvent(
            orderId = nextOrderId.getAndIncrement(),
            timestampMs = nowMs,
            type = OrderJournalEventType.PLACED,
            side = side.uppercase(Locale.ROOT),
            itemId = itemId,
            itemName = itemName.trim(),
            quantity = quantity.coerceAtLeast(0),
            filledQuantity = 0,
            unitPrice = if (unitPrice.isFinite()) unitPrice else 0.0,
            totalCoins = if (unitPrice.isFinite() && quantity > 0) unitPrice * quantity else 0.0,
        )
        recordAndPersist(ev)
        return ev
    }

    /**
     * Records live fill progress observed on a Manage Orders screen. Only emits a journal line
     * when `filledQuantity` actually increases (or when an untracked order is first seen).
     */
    @Synchronized
    fun recordProgress(
        side: String,
        itemName: String,
        orderedQuantity: Int,
        filledQuantity: Int,
        unitPrice: Double,
        nowMs: Long = clockMs(),
    ): OrderJournalEvent? {
        val upperSide = side.uppercase(Locale.ROOT)
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return null
        val key = keyFor(upperSide, itemId)
        val existing = activeByKey[key]
        val clampedFilled = filledQuantity.coerceAtLeast(0)
        if (existing != null && clampedFilled <= existing.filledQuantity) {
            return null
        }
        val orderId = existing?.orderId ?: nextOrderId.getAndIncrement()
        val ev = OrderJournalEvent(
            orderId = orderId,
            timestampMs = nowMs,
            type = OrderJournalEventType.PROGRESS,
            side = upperSide,
            itemId = itemId,
            itemName = itemName.trim(),
            quantity = orderedQuantity.coerceAtLeast(0),
            filledQuantity = clampedFilled,
            unitPrice = if (unitPrice.isFinite()) unitPrice else 0.0,
            totalCoins = if (unitPrice.isFinite() && clampedFilled > 0) unitPrice * clampedFilled else 0.0,
        )
        recordAndPersist(ev)
        return ev
    }

    @Synchronized
    fun recordClaimed(
        side: String,
        itemName: String,
        claimedQuantity: Int,
        totalCoins: Double,
        unitPrice: Double,
        nowMs: Long = clockMs(),
    ): OrderJournalEvent {
        val upperSide = side.uppercase(Locale.ROOT)
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        val key = keyFor(upperSide, itemId)
        val orderId = activeByKey[key]?.orderId ?: nextOrderId.getAndIncrement()
        val ev = OrderJournalEvent(
            orderId = orderId,
            timestampMs = nowMs,
            type = OrderJournalEventType.CLAIMED,
            side = upperSide,
            itemId = itemId,
            itemName = itemName.trim(),
            quantity = claimedQuantity.coerceAtLeast(0),
            filledQuantity = claimedQuantity.coerceAtLeast(0),
            unitPrice = if (unitPrice.isFinite()) unitPrice else 0.0,
            totalCoins = if (totalCoins.isFinite()) totalCoins else 0.0,
        )
        recordAndPersist(ev)
        return ev
    }

    @Synchronized
    fun recordCancelled(
        side: String,
        itemName: String,
        orderedQuantity: Int,
        filledQuantity: Int,
        unitPrice: Double,
        reason: String,
        nowMs: Long = clockMs(),
    ): OrderJournalEvent {
        val upperSide = side.uppercase(Locale.ROOT)
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        val key = keyFor(upperSide, itemId)
        val orderId = activeByKey[key]?.orderId ?: nextOrderId.getAndIncrement()
        val ev = OrderJournalEvent(
            orderId = orderId,
            timestampMs = nowMs,
            type = OrderJournalEventType.CANCELLED,
            side = upperSide,
            itemId = itemId,
            itemName = itemName.trim(),
            quantity = orderedQuantity.coerceAtLeast(0),
            filledQuantity = filledQuantity.coerceAtLeast(0),
            unitPrice = if (unitPrice.isFinite()) unitPrice else 0.0,
            reason = reason,
        )
        recordAndPersist(ev)
        return ev
    }

    @Synchronized
    fun recordRollback(
        side: String,
        itemName: String,
        orderedQuantity: Int,
        unitPrice: Double,
        nowMs: Long = clockMs(),
    ): OrderJournalEvent {
        return recordCancelled(side, itemName, orderedQuantity, 0, unitPrice, "ROLLBACK", nowMs)
    }

    /**
     * Prunes active journal orders that disappeared from Manage Orders (e.g. manual cancels)
     * past the placement grace window AND after a second confirming observation (either a
     * reopened Manage Orders container or [confirmWindowMs] elapsed), matching BazaarOrderTracker
     * so transient screen-before-chat frames never prematurely drop active orders or claimed state.
     */
    @Synchronized
    fun pruneMissingOrders(
        liveKeys: Set<String>,
        nowMs: Long = clockMs(),
        graceMs: Long = DEFAULT_PRUNE_GRACE_MS,
        confirmWindowMs: Long = DEFAULT_PRUNE_CONFIRM_MS,
        containerId: Int = -1,
        skipKeys: Set<String> = emptySet(),
    ): Int {
        val safeGrace = graceMs.coerceAtLeast(0L)
        val safeConfirm = confirmWindowMs.coerceAtLeast(0L)
        for (liveKey in liveKeys) {
            missingObservations.remove(liveKey)
        }
        for (skipKey in skipKeys) {
            missingObservations.remove(skipKey)
        }
        val toPrune = ArrayList<ActiveOrderProgress>()
        for ((key, prog) in activeByKey) {
            if (key in liveKeys || key in skipKeys) continue
            if (nowMs - prog.placedAtMs < safeGrace) continue
            if (safeConfirm == 0L) {
                toPrune.add(prog)
                continue
            }
            val prev = missingObservations[key]
            if (prev == null || nowMs - prev.firstMissingMs > PRUNE_STALE_MARKER_MS) {
                missingObservations[key] = MissingObservation(nowMs, containerId)
            } else {
                val reopenedDifferentContainer = containerId >= 0 &&
                    prev.firstContainerId >= 0 &&
                    containerId != prev.firstContainerId
                if (reopenedDifferentContainer || nowMs - prev.firstMissingMs >= safeConfirm) {
                    toPrune.add(prog)
                }
            }
        }
        for (prog in toPrune) {
            val key = keyFor(prog.side, prog.itemId)
            missingObservations.remove(key)
            previousActiveByKey.remove(key)
            recordCancelled(
                side = prog.side,
                itemName = prog.itemName,
                orderedQuantity = prog.orderedQuantity,
                filledQuantity = prog.filledQuantity,
                unitPrice = prog.unitPrice,
                reason = "PRUNED_MISSING",
                nowMs = nowMs,
            )
        }
        return toPrune.size
    }

    @Synchronized
    fun recordStopLossHeld(
        itemName: String,
        sellPrice: Double,
        reason: String,
        nowMs: Long = clockMs(),
    ): OrderJournalEvent? {
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return null
        val lastLogged = lastStopLossLoggedAtMsByItem[itemId]
        if (lastLogged != null && nowMs - lastLogged < STOP_LOSS_LOG_DEDUP_MS) {
            // Avoid spamming the journal on every Manage Orders scan while already underwater.
            if (itemId !in underwaterSinceByItem) {
                underwaterSinceByItem[itemId] = nowMs
            }
            return null
        }
        lastStopLossLoggedAtMsByItem[itemId] = nowMs
        val ev = OrderJournalEvent(
            orderId = nextOrderId.getAndIncrement(),
            timestampMs = nowMs,
            type = OrderJournalEventType.STOP_LOSS_HELD,
            side = "SELL",
            itemId = itemId,
            itemName = itemName.trim(),
            unitPrice = if (sellPrice.isFinite()) sellPrice else 0.0,
            reason = reason,
        )
        recordAndPersist(ev)
        return ev
    }

    @Synchronized
    fun activeOrderProgress(side: String, itemName: String): ActiveOrderProgress? {
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return null
        return activeByKey[keyFor(side, itemId)]
    }

    /**
     * Returns unclaimed escrowed quantities (`orderedQuantity - claimedQuantity`) for active SELL
     * orders replayed from disk so the automation engine can seed escrow on startup before the first
     * Manage Orders sweep.
     */
    @Synchronized
    fun activeSellEscrowByItem(): Map<String, Long> {
        if (activeByKey.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Long>()
        for (prog in activeByKey.values) {
            if (!prog.side.equals("SELL", ignoreCase = true)) continue
            val unclaimed = (prog.orderedQuantity - prog.claimedQuantity).coerceAtLeast(0).toLong()
            if (unclaimed > 0L && prog.itemId.isNotEmpty()) {
                out[prog.itemId] = (out[prog.itemId] ?: 0L) + unclaimed
            }
        }
        return out
    }

    @Synchronized
    fun underwaterSinceMs(itemName: String): Long? {
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return null
        return underwaterSinceByItem[itemId]
    }

    @Synchronized
    fun clearUnderwater(itemName: String, nowMs: Long = clockMs(), reason: String = "recovered"): OrderJournalEvent? {
        val itemId = GuiBazaarMarketSource.normalizeItemId(itemName)
        if (itemId.isEmpty()) return null
        lastStopLossLoggedAtMsByItem.remove(itemId)
        if (itemId !in underwaterSinceByItem) return null
        val ev = OrderJournalEvent(
            orderId = nextOrderId.getAndIncrement(),
            timestampMs = nowMs,
            type = OrderJournalEventType.UNDERWATER_CLEARED,
            side = "SELL",
            itemId = itemId,
            itemName = itemName.trim(),
            reason = reason,
        )
        recordAndPersist(ev)
        return ev
    }

    @Synchronized
    fun clearAllUnderwater(nowMs: Long = clockMs(), reason: String = "positions_cleared") {
        val keys = underwaterSinceByItem.keys.toList()
        for (itemId in keys) {
            clearUnderwater(itemId, nowMs, reason)
        }
    }

    @Synchronized
    fun recentEventsSnapshot(): List<OrderJournalEvent> = recentEvents.toList()

    fun flushAndShutdown(timeoutMs: Long = 2_000L) {
        writerExecutor.shutdown()
        runCatching { writerExecutor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS) }
    }

    private fun recordAndPersist(ev: OrderJournalEvent) {
        applyEventInMemory(ev)
        val target = journalPath ?: return
        val encoded = JSON.encodeToString(ev) + "\n"
        if (!writerExecutor.isShutdown) {
            writerExecutor.execute {
                runCatching { appendLineSafely(target, encoded) }
            }
        }
    }

    private fun applyEventInMemory(ev: OrderJournalEvent) {
        recentEvents.addLast(ev)
        while (recentEvents.size > MAX_RECENT_EVENTS) {
            recentEvents.removeFirst()
        }
        val key = keyFor(ev.side, ev.itemId)
        when (ev.type) {
            OrderJournalEventType.PLACED -> {
                activeByKey[key]?.let { prev ->
                    previousActiveByKey[key] = prev
                }
                activeByKey[key] = ActiveOrderProgress(
                    orderId = ev.orderId,
                    side = ev.side,
                    itemId = ev.itemId,
                    itemName = ev.itemName,
                    placedAtMs = ev.timestampMs,
                    lastProgressAtMs = ev.timestampMs,
                    orderedQuantity = ev.quantity,
                    filledQuantity = 0,
                    claimedQuantity = 0,
                    unitPrice = ev.unitPrice,
                )
            }
            OrderJournalEventType.PROGRESS -> {
                val prev = activeByKey[key]
                activeByKey[key] = ActiveOrderProgress(
                    orderId = prev?.orderId ?: ev.orderId,
                    side = ev.side,
                    itemId = ev.itemId,
                    itemName = ev.itemName,
                    placedAtMs = prev?.placedAtMs ?: ev.timestampMs,
                    lastProgressAtMs = ev.timestampMs,
                    orderedQuantity = maxOf(prev?.orderedQuantity ?: 0, ev.quantity),
                    filledQuantity = maxOf(prev?.filledQuantity ?: 0, ev.filledQuantity),
                    claimedQuantity = prev?.claimedQuantity ?: 0,
                    unitPrice = if (ev.unitPrice > 0.0) ev.unitPrice else (prev?.unitPrice ?: 0.0),
                )
            }
            OrderJournalEventType.CLAIMED -> {
                val prev = activeByKey[key]
                if (prev == null) {
                    if (ev.side == "SELL") {
                        underwaterSinceByItem.remove(ev.itemId)
                        lastStopLossLoggedAtMsByItem.remove(ev.itemId)
                    }
                } else {
                    val newClaimed = prev.claimedQuantity + ev.quantity.coerceAtLeast(0)
                    val newFilled = maxOf(prev.filledQuantity, newClaimed)
                    if (prev.orderedQuantity <= 0 || newClaimed >= prev.orderedQuantity) {
                        activeByKey.remove(key)
                        previousActiveByKey.remove(key)
                        if (ev.side == "SELL") {
                            underwaterSinceByItem.remove(ev.itemId)
                            lastStopLossLoggedAtMsByItem.remove(ev.itemId)
                        }
                    } else {
                        activeByKey[key] = prev.copy(
                            lastProgressAtMs = ev.timestampMs,
                            filledQuantity = newFilled,
                            claimedQuantity = newClaimed,
                        )
                    }
                }
            }
            OrderJournalEventType.CANCELLED -> {
                activeByKey.remove(key)
                if (ev.reason == "ROLLBACK") {
                    previousActiveByKey.remove(key)?.let { prior ->
                        // Preserve an earlier concurrent order on the same (side, item) across both live rollback and disk replay.
                        activeByKey[key] = prior
                    }
                } else {
                    previousActiveByKey.remove(key)
                }
            }
            OrderJournalEventType.STOP_LOSS_HELD -> {
                if (ev.itemId.isNotEmpty() && ev.itemId !in underwaterSinceByItem) {
                    underwaterSinceByItem[ev.itemId] = ev.timestampMs
                }
                if (ev.itemId.isNotEmpty()) {
                    lastStopLossLoggedAtMsByItem[ev.itemId] = maxOf(
                        lastStopLossLoggedAtMsByItem[ev.itemId] ?: 0L,
                        ev.timestampMs,
                    )
                }
            }
            OrderJournalEventType.UNDERWATER_CLEARED -> {
                if (ev.itemId.isNotEmpty()) {
                    underwaterSinceByItem.remove(ev.itemId)
                    lastStopLossLoggedAtMsByItem.remove(ev.itemId)
                }
            }
        }
    }

    private fun appendLineSafely(target: Path, line: String) {
        target.parent?.let { Files.createDirectories(it) }
        if (Files.exists(target) && Files.size(target) >= maxFileBytes) {
            val rotated = target.resolveSibling("${target.fileName}.1")
            Files.move(target, rotated, StandardCopyOption.REPLACE_EXISTING)
        }
        Files.writeString(
            target,
            line,
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            StandardOpenOption.APPEND,
        )
    }
}
