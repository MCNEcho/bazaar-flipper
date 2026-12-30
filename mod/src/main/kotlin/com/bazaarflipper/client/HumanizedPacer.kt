package com.bazaarflipper.client

import com.bazaarflipper.config.FlipSpeed
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.roundToLong

/**
 * Provides bounded Gaussian micro-jitter for automated GUI/sign pacing and optional
 * idle-only natural AFK breaks so long sessions avoid robotic fixed-interval timing.
 */
class HumanizedPacer(
    private val gaussianRng: () -> Double = { ThreadLocalRandom.current().nextGaussian() },
    private val uniformRng: () -> Double = { ThreadLocalRandom.current().nextDouble() },
    private val minWorkIntervalMs: Long = DEFAULT_MIN_WORK_INTERVAL_MS,
    private val maxWorkIntervalMs: Long = DEFAULT_MAX_WORK_INTERVAL_MS,
    private val minBreakDurationMs: Long = DEFAULT_MIN_BREAK_DURATION_MS,
    private val maxBreakDurationMs: Long = DEFAULT_MAX_BREAK_DURATION_MS,
) {
    private var nextBreakDueAtMs: Long = 0L

    companion object {
        const val MIN_DELAY_FLOOR_MS = 50L
        const val DEFAULT_MIN_WORK_INTERVAL_MS = 25L * 60_000L
        const val DEFAULT_MAX_WORK_INTERVAL_MS = 35L * 60_000L
        const val DEFAULT_MIN_BREAK_DURATION_MS = 45_000L
        const val DEFAULT_MAX_BREAK_DURATION_MS = 90_000L
    }

    fun jitteredDelayMs(baseDelayMs: Long, flipSpeed: FlipSpeed, enabled: Boolean): Long {
        val safeBase = baseDelayMs.coerceAtLeast(0L)
        if (!enabled || safeBase <= 0L) return safeBase
        val spread = when (flipSpeed) {
            FlipSpeed.LEGIT -> 0.18
            FlipSpeed.NORMAL -> 0.15
            FlipSpeed.MACH_FUCK -> 0.08
        }
        // Clamp Gaussian sample to [-2, +2] sigma so delays stay strictly within [1-spread, 1+spread].
        val normalized = (gaussianRng().takeIf { it.isFinite() } ?: 0.0).coerceIn(-2.0, 2.0) / 2.0
        return (safeBase.toDouble() * (1.0 + normalized * spread))
            .roundToLong()
            .coerceAtLeast(minOf(safeBase, MIN_DELAY_FLOOR_MS).coerceAtLeast(1L))
    }

    fun resetBreaks(nowMs: Long = 0L) {
        nextBreakDueAtMs = if (nowMs > 0L) nowMs + sampleWorkIntervalMs() else 0L
    }

    fun pollBreakDurationMs(nowMs: Long, enabled: Boolean): Long {
        if (!enabled) {
            nextBreakDueAtMs = 0L
            return 0L
        }
        if (nextBreakDueAtMs <= 0L) {
            nextBreakDueAtMs = nowMs + sampleWorkIntervalMs()
            return 0L
        }
        if (nowMs < nextBreakDueAtMs) {
            return 0L
        }
        val breakMs = sampleBreakDurationMs()
        nextBreakDueAtMs = nowMs + breakMs + sampleWorkIntervalMs()
        return breakMs
    }

    private fun sampleWorkIntervalMs(): Long {
        val lo = minWorkIntervalMs.coerceAtLeast(1_000L)
        val hi = maxWorkIntervalMs.coerceAtLeast(lo)
        val u = (uniformRng().takeIf { it.isFinite() } ?: 0.5).coerceIn(0.0, 1.0)
        return lo + ((hi - lo).toDouble() * u).roundToLong()
    }

    private fun sampleBreakDurationMs(): Long {
        val lo = minBreakDurationMs.coerceAtLeast(1_000L)
        val hi = maxBreakDurationMs.coerceAtLeast(lo)
        val u = (uniformRng().takeIf { it.isFinite() } ?: 0.5).coerceIn(0.0, 1.0)
        return lo + ((hi - lo).toDouble() * u).roundToLong()
    }
}
