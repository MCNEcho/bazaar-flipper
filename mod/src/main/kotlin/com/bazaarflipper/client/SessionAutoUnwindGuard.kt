package com.bazaarflipper.client

import java.util.Locale
import kotlin.math.ceil

data class AutoUnwindTrigger(
    val reason: String,
    val elapsedMinutes: Long,
    val runProfitDeltaCoins: Double,
    val dailyUsedPercent: Double,
)

/**
 * Monitors an active `AUTO_FLIP` run against optional unattended stop guards:
 * - Session duration timer (`N` minutes)
 * - Profit target (`+X` realized coins above the run's starting baseline)
 * - Daily Bazaar limit ceiling (`Y%` of configured daily limit)
 *
 * Fires at most once per run so triggering Sell-Off + Stop never loops.
 */
class SessionAutoUnwindGuard(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private var active: Boolean = false
    private var triggered: Boolean = false
    private var startedAtMs: Long = 0L
    private var baselineRealizedProfitCoins: Double = 0.0

    // Optional command-line per-run overrides (cleared when run stops).
    var overrideMaxMinutes: Int? = null
        private set
    var overrideProfitTargetCoins: Double? = null
        private set
    var overrideDailyLimitPercent: Double? = null
        private set

    fun onAutoFlipStarted(
        currentRealizedProfitCoins: Double,
        nowMs: Long = clockMs(),
        runMaxMinutesOverride: Int? = null,
        runProfitTargetOverride: Double? = null,
        runDailyLimitPctOverride: Double? = null,
    ) {
        active = true
        triggered = false
        startedAtMs = nowMs
        baselineRealizedProfitCoins = if (currentRealizedProfitCoins.isFinite()) currentRealizedProfitCoins else 0.0
        overrideMaxMinutes = runMaxMinutesOverride?.takeIf { it > 0 }
        overrideProfitTargetCoins = runProfitTargetOverride?.takeIf { it.isFinite() && it > 0.0 }
        overrideDailyLimitPercent = runDailyLimitPctOverride?.takeIf { it.isFinite() && it in 1.0..100.0 }
    }

    fun setRunOverrides(
        maxMinutes: Int? = overrideMaxMinutes,
        profitTargetCoins: Double? = overrideProfitTargetCoins,
        dailyLimitPercent: Double? = overrideDailyLimitPercent,
    ) {
        overrideMaxMinutes = maxMinutes?.takeIf { it > 0 }
        overrideProfitTargetCoins = profitTargetCoins?.takeIf { it.isFinite() && it > 0.0 }
        overrideDailyLimitPercent = dailyLimitPercent?.takeIf { it.isFinite() && it in 1.0..100.0 }
    }

    fun clearRunOverrides() {
        overrideMaxMinutes = null
        overrideProfitTargetCoins = null
        overrideDailyLimitPercent = null
    }

    /** Resyncs the profit baseline (e.g. on `/bzflip profit reset`) without resetting the active timer. */
    fun resyncProfitBaseline(currentRealizedProfitCoins: Double) {
        if (!active || triggered) return
        baselineRealizedProfitCoins = if (currentRealizedProfitCoins.isFinite()) currentRealizedProfitCoins else 0.0
    }

    fun onStoppedOrUnwindStarted() {
        active = false
        triggered = true
        clearRunOverrides()
    }

    fun isActive(): Boolean = active && !triggered

    fun remainingMinutes(
        configMaxMinutes: Int,
        nowMs: Long = clockMs(),
    ): Int? {
        if (!active || triggered) return null
        val effectiveMin = overrideMaxMinutes ?: configMaxMinutes
        if (effectiveMin <= 0) return null
        val targetMs = startedAtMs + effectiveMin.toLong() * 60_000L
        val remMs = (targetMs - nowMs).coerceAtLeast(0L)
        return ceil(remMs.toDouble() / 60_000.0).toInt()
    }

    fun runProfitDelta(currentRealizedProfitCoins: Double): Double {
        if (!active || !currentRealizedProfitCoins.isFinite()) return 0.0
        return currentRealizedProfitCoins - baselineRealizedProfitCoins
    }

    fun evaluate(
        currentRealizedProfitCoins: Double,
        dailyVolumeUsedCoins: Double,
        dailyLimitCoins: Double,
        configMaxMinutes: Int,
        configProfitTargetCoins: Double,
        configDailyLimitPercent: Double,
        nowMs: Long = clockMs(),
    ): AutoUnwindTrigger? {
        if (!active || triggered) return null

        val elapsedMs = (nowMs - startedAtMs).coerceAtLeast(0L)
        val elapsedMin = elapsedMs / 60_000L
        val profitDelta = if (currentRealizedProfitCoins.isFinite()) {
            currentRealizedProfitCoins - baselineRealizedProfitCoins
        } else {
            0.0
        }
        val dailyUsedPct = if (dailyLimitCoins.isFinite() && dailyLimitCoins > 0.0 && dailyVolumeUsedCoins.isFinite()) {
            (dailyVolumeUsedCoins / dailyLimitCoins) * 100.0
        } else {
            0.0
        }

        val effectiveMaxMinutes = overrideMaxMinutes ?: configMaxMinutes
        if (effectiveMaxMinutes > 0 && elapsedMs >= effectiveMaxMinutes.toLong() * 60_000L) {
            triggered = true
            active = false
            return AutoUnwindTrigger(
                reason = "Session timer reached (${effectiveMaxMinutes}m)",
                elapsedMinutes = elapsedMin,
                runProfitDeltaCoins = profitDelta,
                dailyUsedPercent = dailyUsedPct,
            )
        }

        val effectiveProfitTarget = overrideProfitTargetCoins ?: configProfitTargetCoins
        if (effectiveProfitTarget.isFinite() && effectiveProfitTarget > 0.0 && profitDelta >= effectiveProfitTarget) {
            triggered = true
            active = false
            return AutoUnwindTrigger(
                reason = String.format(
                    Locale.US,
                    "Session profit target reached (+%.0f >= +%.0f coins)",
                    profitDelta,
                    effectiveProfitTarget,
                ),
                elapsedMinutes = elapsedMin,
                runProfitDeltaCoins = profitDelta,
                dailyUsedPercent = dailyUsedPct,
            )
        }

        val effectiveDailyPct = overrideDailyLimitPercent ?: configDailyLimitPercent
        if (effectiveDailyPct.isFinite() && effectiveDailyPct in 1.0..100.0 && dailyUsedPct >= effectiveDailyPct) {
            triggered = true
            active = false
            return AutoUnwindTrigger(
                reason = String.format(
                    Locale.US,
                    "Daily Bazaar limit threshold reached (%.1f%% >= %.1f%%)",
                    dailyUsedPct,
                    effectiveDailyPct,
                ),
                elapsedMinutes = elapsedMin,
                runProfitDeltaCoins = profitDelta,
                dailyUsedPercent = dailyUsedPct,
            )
        }

        return null
    }
}
