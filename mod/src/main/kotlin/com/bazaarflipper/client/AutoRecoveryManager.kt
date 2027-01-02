package com.bazaarflipper.client

import java.util.Random

enum class AutoRecoveryState {
    IDLE,
    WAITING_DELAY,
    WAITING_PROTOTYPE,
    WAITING_SKYBLOCK,
    WAITING_HOME,
    LAG_HOP_DELAY,
    LAG_HOP_HOME,
    LAG_HOP_HUB,
    VERIFYING_PURSE,
    EXHAUSTED,
}

sealed interface RecoveryAction {
    data object None : RecoveryAction
    data class Scheduled(val waitSeconds: Int, val attempt: Int, val maxRetries: Int, val reason: String) : RecoveryAction
    data class SendCommand(val command: String, val reason: String) : RecoveryAction
    data class ResumeFlipping(val summary: String) : RecoveryAction
    data class GiveUp(val reason: String) : RecoveryAction
}

/**
 * Enabled by default (schema v16+): state machine that recovers unattended `AUTO_FLIP` / `SELL_THEM_OFF`
 * sessions after Hypixel SkyBlock hub kicks, scheduled reboots, Limbo spawns, or laggy Bazaar lobbies:
 *   - Limbo: wait 30–120s, run `/prototype` -> `/play skyblock` -> `/warp home`, verify purse, resume.
 *   - Reboot/kick: wait 30–120s (65s+ for scheduled reboots), run `/play sb` -> `/warp home`, verify purse, resume.
 *   - Laggy Bazaar lobby: wait 2s, run `/warp home` -> `/hub`, verify purse, resume (escalating to full recovery if kicked mid-hop).
 */
class AutoRecoveryManager(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val jitterRandom: Random = Random(),
) {
    var state: AutoRecoveryState = AutoRecoveryState.IDLE
        private set

    var attemptsUsed: Int = 0
        private set

    var lagHopAttemptsUsed: Int = 0
        private set

    private var activeFlowIsLagHop: Boolean = false
    private var activeFlowIsLimbo: Boolean = false
    private var triggerReason: String = ""
    private var nextStepAtMs: Long = 0L
    private var stepStartedAtMs: Long = 0L
    private var purseReadableSinceMs: Long = 0L
    private var recoveredAtMs: Long = 0L
    private var lagHopRecoveredAtMs: Long = 0L

    companion object {
        const val MIN_DELAY_SEC = 30
        const val MAX_DELAY_SEC = 120
        const val SCHEDULED_REBOOT_MIN_DELAY_SEC = 65
        const val PROTOTYPE_SETTLE_MS = 6_000L
        const val COMMAND_SETTLE_MS = 10_000L
        const val LAG_HOP_INITIAL_DELAY_MS = 2_000L
        const val LAG_HOP_RETRY_DELAY_MS = 10_000L
        const val LAG_HOP_SETTLE_MS = 6_000L
        const val PURSE_STABLE_MS = 3_000L
        const val PURSE_VERIFY_TIMEOUT_MS = 20_000L
        const val STABLE_RESET_MS = 5L * 60_000L

        // Pre-reboot countdown notices where Hypixel waits ~60s before evacuating the player.
        private val PRE_REBOOT_WARNING_PATTERNS = listOf(
            "scheduled reboot",
            "server will restart",
            "game update",
        )

        private val LIMBO_PATTERNS = listOf(
            "you were spawned in limbo",
            "routed to limbo",
            "sent to limbo",
            "you are afk. move around a bit",
            "silent limbo",
            "limbo detected",
        )

        // Explicit allowlist of involuntary kick / reboot / Limbo safety pauses.
        // Intentionally excludes manual warps ("warping...", "sending to server", "sending you to")
        // so typing /hub or /warp yourself pauses safely without dragging you back to /warp home.
        private val RECOVERABLE_PATTERNS = listOf(
            "evacuating to hub",
            "evacuating to your island",
            "game update",
            "scheduled reboot",
            "server will restart",
            "you were spawned in limbo",
            "routed to limbo",
            "sent to limbo",
            "you are afk. move around a bit",
            "an exception occurred in your connection",
            "a kick occurred in your connection",
            "you were kicked while joining",
            "cannot join skyblock",
            "problem joining skyblock",
            "connection throttled",
            "dynamic pool error",
            "server closed",
        )

        fun isRecoverableSafetyPause(reason: String): Boolean {
            if (!reason.startsWith("Server safety auto-pause (", ignoreCase = true)) return false
            val lower = reason.lowercase(java.util.Locale.ROOT)
            return RECOVERABLE_PATTERNS.any { lower.contains(it) }
        }

        fun isLimboReason(reason: String): Boolean {
            val lower = reason.lowercase(java.util.Locale.ROOT)
            return LIMBO_PATTERNS.any { lower.contains(it) }
        }

        fun isPreRebootWarning(reason: String): Boolean {
            val lower = reason.lowercase(java.util.Locale.ROOT)
            return PRE_REBOOT_WARNING_PATTERNS.any { lower.contains(it) }
        }
    }

    fun isActive(): Boolean =
        state == AutoRecoveryState.WAITING_DELAY ||
            state == AutoRecoveryState.WAITING_PROTOTYPE ||
            state == AutoRecoveryState.WAITING_SKYBLOCK ||
            state == AutoRecoveryState.WAITING_HOME ||
            state == AutoRecoveryState.LAG_HOP_DELAY ||
            state == AutoRecoveryState.LAG_HOP_HOME ||
            state == AutoRecoveryState.LAG_HOP_HUB ||
            state == AutoRecoveryState.VERIFYING_PURSE

    /**
     * Suppresses warp/transfer safety-pattern false triggers ONLY during active recovery or
     * lag-hop transitions so our own `/prototype`, `/play skyblock`, `/play sb`, `/warp home`,
     * and `/hub` commands don't re-pause us.
     */
    fun isSuppressingSafetyPauses(): Boolean =
        state == AutoRecoveryState.WAITING_PROTOTYPE ||
            state == AutoRecoveryState.WAITING_SKYBLOCK ||
            state == AutoRecoveryState.WAITING_HOME ||
            state == AutoRecoveryState.LAG_HOP_HOME ||
            state == AutoRecoveryState.LAG_HOP_HUB ||
            state == AutoRecoveryState.VERIFYING_PURSE

    fun remainingWaitSeconds(nowMs: Long = clockMs()): Int {
        if (state != AutoRecoveryState.WAITING_DELAY && state != AutoRecoveryState.LAG_HOP_DELAY) return 0
        return (((nextStepAtMs - nowMs).coerceAtLeast(0L) + 999L) / 1_000L).toInt()
    }

    fun onSafetyPause(
        reason: String,
        enabled: Boolean,
        delaySec: Int,
        maxRetries: Int,
        nowMs: Long = clockMs(),
    ): RecoveryAction {
        if (!enabled || !isRecoverableSafetyPause(reason)) return RecoveryAction.None
        val limboTrigger = isLimboReason(reason)
        // Allow a real kick/Limbo/reboot occurring mid-lag-hop to escalate into full recovery;
        // if full recovery is already waiting and the player lands in Limbo, upgrade the pending
        // recovery to use `/prototype` -> `/play skyblock` without burning an extra retry.
        if (isActive() && !activeFlowIsLagHop) {
            if (state == AutoRecoveryState.WAITING_DELAY && limboTrigger && !activeFlowIsLimbo) {
                activeFlowIsLimbo = true
                triggerReason = reason
            }
            return RecoveryAction.None
        }
        val safeMax = maxRetries.coerceIn(1, 10)
        if (attemptsUsed >= safeMax) {
            state = AutoRecoveryState.EXHAUSTED
            activeFlowIsLagHop = false
            activeFlowIsLimbo = false
            return RecoveryAction.GiveUp("Auto-recovery retry cap reached ($attemptsUsed/$safeMax); staying paused ($reason)")
        }
        activeFlowIsLagHop = false
        activeFlowIsLimbo = limboTrigger
        triggerReason = reason
        return scheduleNextAttempt(
            delaySec = delaySec,
            maxRetries = safeMax,
            nowMs = nowMs,
            isInitialAttemptForTrigger = true,
        )
    }

    /**
     * Schedules Limbo recovery (`/prototype` -> `/play skyblock` -> `/warp home` -> verify purse)
     * when Limbo is detected silently via missing SkyBlock scoreboard rather than chat.
     */
    fun onSilentLimboDetected(
        reason: String,
        enabled: Boolean,
        delaySec: Int,
        maxRetries: Int,
        nowMs: Long = clockMs(),
    ): RecoveryAction {
        if (!enabled) return RecoveryAction.None
        if (isActive() && !activeFlowIsLagHop) {
            if (state == AutoRecoveryState.WAITING_DELAY && !activeFlowIsLimbo) {
                activeFlowIsLimbo = true
                triggerReason = reason
            }
            return RecoveryAction.None
        }
        val safeMax = maxRetries.coerceIn(1, 10)
        if (attemptsUsed >= safeMax) {
            state = AutoRecoveryState.EXHAUSTED
            activeFlowIsLagHop = false
            activeFlowIsLimbo = false
            return RecoveryAction.GiveUp("Auto-recovery retry cap reached ($attemptsUsed/$safeMax); staying paused ($reason)")
        }
        activeFlowIsLagHop = false
        activeFlowIsLimbo = true
        triggerReason = reason
        return scheduleNextAttempt(
            delaySec = delaySec,
            maxRetries = safeMax,
            nowMs = nowMs,
            isInitialAttemptForTrigger = true,
        )
    }

    /**
     * Schedules a lag lobby-hop (`/warp home` -> `/hub` -> verify purse -> resume) when Hypixel
     * rejects Bazaar usage due to a laggy lobby (`[Bazaar] This server is too laggy to use the Bazaar, sorry!`).
     */
    fun onServerTooLaggy(
        reason: String,
        enabled: Boolean = true,
        maxRetries: Int,
        nowMs: Long = clockMs(),
    ): RecoveryAction {
        if (!enabled) return RecoveryAction.None
        if (isActive()) return RecoveryAction.None
        if (lagHopAttemptsUsed > 0 && lagHopRecoveredAtMs > 0L && nowMs - lagHopRecoveredAtMs >= STABLE_RESET_MS) {
            lagHopAttemptsUsed = 0
            lagHopRecoveredAtMs = 0L
        }
        val safeMax = maxRetries.coerceIn(1, 10)
        if (lagHopAttemptsUsed >= safeMax) {
            state = AutoRecoveryState.EXHAUSTED
            return RecoveryAction.GiveUp(
                "Bazaar remained too laggy after $lagHopAttemptsUsed/$safeMax lobby hops (/warp home -> /hub); staying paused",
            )
        }
        activeFlowIsLagHop = true
        activeFlowIsLimbo = false
        triggerReason = reason
        return scheduleNextLagHop(maxRetries = safeMax, nowMs = nowMs, isFirstHop = lagHopAttemptsUsed == 0)
    }

    fun tick(
        livePurse: Double?,
        hasPlayer: Boolean,
        delaySec: Int,
        maxRetries: Int,
        nowMs: Long = clockMs(),
    ): RecoveryAction {
        val safeMax = maxRetries.coerceIn(1, 10)
        when (state) {
            AutoRecoveryState.IDLE -> {
                if (attemptsUsed > 0 && recoveredAtMs > 0L && nowMs - recoveredAtMs >= STABLE_RESET_MS) {
                    attemptsUsed = 0
                    recoveredAtMs = 0L
                }
                if (lagHopAttemptsUsed > 0 && lagHopRecoveredAtMs > 0L && nowMs - lagHopRecoveredAtMs >= STABLE_RESET_MS) {
                    lagHopAttemptsUsed = 0
                    lagHopRecoveredAtMs = 0L
                }
                return RecoveryAction.None
            }
            AutoRecoveryState.EXHAUSTED -> return RecoveryAction.None
            AutoRecoveryState.LAG_HOP_DELAY -> {
                if (!hasPlayer || nowMs < nextStepAtMs) return RecoveryAction.None
                state = AutoRecoveryState.LAG_HOP_HOME
                stepStartedAtMs = nowMs
                return RecoveryAction.SendCommand(
                    command = "warp home",
                    reason = "Lag recovery ($lagHopAttemptsUsed/$safeMax): warping home before rejoining hub",
                )
            }
            AutoRecoveryState.LAG_HOP_HOME -> {
                if (!hasPlayer || nowMs - stepStartedAtMs < LAG_HOP_SETTLE_MS) return RecoveryAction.None
                state = AutoRecoveryState.LAG_HOP_HUB
                stepStartedAtMs = nowMs
                return RecoveryAction.SendCommand(
                    command = "hub",
                    reason = "Lag recovery ($lagHopAttemptsUsed/$safeMax): returning to fresh SkyBlock hub",
                )
            }
            AutoRecoveryState.LAG_HOP_HUB -> {
                if (!hasPlayer || nowMs - stepStartedAtMs < LAG_HOP_SETTLE_MS) return RecoveryAction.None
                state = AutoRecoveryState.VERIFYING_PURSE
                stepStartedAtMs = nowMs
                purseReadableSinceMs = 0L
                return RecoveryAction.None
            }
            AutoRecoveryState.WAITING_DELAY -> {
                if (!hasPlayer || nowMs < nextStepAtMs) return RecoveryAction.None
                if (activeFlowIsLimbo) {
                    state = AutoRecoveryState.WAITING_PROTOTYPE
                    stepStartedAtMs = nowMs
                    return RecoveryAction.SendCommand(
                        command = "prototype",
                        reason = "Limbo recovery ($attemptsUsed/$safeMax): leaving Limbo via /prototype",
                    )
                }
                state = AutoRecoveryState.WAITING_SKYBLOCK
                stepStartedAtMs = nowMs
                return RecoveryAction.SendCommand(
                    command = "play sb",
                    reason = "Auto-recovery ($attemptsUsed/$safeMax): rejoining SkyBlock",
                )
            }
            AutoRecoveryState.WAITING_PROTOTYPE -> {
                if (!hasPlayer || nowMs - stepStartedAtMs < PROTOTYPE_SETTLE_MS) return RecoveryAction.None
                state = AutoRecoveryState.WAITING_SKYBLOCK
                stepStartedAtMs = nowMs
                return RecoveryAction.SendCommand(
                    command = "play skyblock",
                    reason = "Limbo recovery ($attemptsUsed/$safeMax): rejoining SkyBlock via /play skyblock",
                )
            }
            AutoRecoveryState.WAITING_SKYBLOCK -> {
                if (!hasPlayer || nowMs - stepStartedAtMs < COMMAND_SETTLE_MS) return RecoveryAction.None
                state = AutoRecoveryState.WAITING_HOME
                stepStartedAtMs = nowMs
                return RecoveryAction.SendCommand(
                    command = "warp home",
                    reason = "Auto-recovery ($attemptsUsed/$safeMax): warping to private island",
                )
            }
            AutoRecoveryState.WAITING_HOME -> {
                if (!hasPlayer || nowMs - stepStartedAtMs < COMMAND_SETTLE_MS) return RecoveryAction.None
                state = AutoRecoveryState.VERIFYING_PURSE
                stepStartedAtMs = nowMs
                purseReadableSinceMs = 0L
                return RecoveryAction.None
            }
            AutoRecoveryState.VERIFYING_PURSE -> {
                val validPurse = livePurse?.takeIf { it.isFinite() && it >= 0.0 }
                if (hasPlayer && validPurse != null) {
                    if (purseReadableSinceMs == 0L) {
                        purseReadableSinceMs = nowMs
                    }
                    if (nowMs - purseReadableSinceMs >= PURSE_STABLE_MS) {
                        val wasLagHop = activeFlowIsLagHop
                        val wasLimbo = activeFlowIsLimbo
                        state = AutoRecoveryState.IDLE
                        activeFlowIsLagHop = false
                        activeFlowIsLimbo = false
                        purseReadableSinceMs = 0L
                        val summary = if (wasLagHop) {
                            lagHopRecoveredAtMs = nowMs
                            if (attemptsUsed > 0) recoveredAtMs = nowMs
                            "Lag lobby-hop succeeded (/warp home -> /hub, attempt $lagHopAttemptsUsed/$safeMax); resuming flipping"
                        } else if (wasLimbo) {
                            recoveredAtMs = nowMs
                            if (lagHopAttemptsUsed > 0) lagHopRecoveredAtMs = nowMs
                            "Limbo recovery succeeded (/prototype -> /play skyblock -> /warp home, attempt $attemptsUsed/$safeMax); resuming flipping"
                        } else {
                            recoveredAtMs = nowMs
                            if (lagHopAttemptsUsed > 0) lagHopRecoveredAtMs = nowMs
                            "Auto-recovery succeeded on attempt $attemptsUsed/$safeMax (scoreboard purse verified); resuming flipping"
                        }
                        return RecoveryAction.ResumeFlipping(summary)
                    }
                    return RecoveryAction.None
                }
                purseReadableSinceMs = 0L
                if (nowMs - stepStartedAtMs >= PURSE_VERIFY_TIMEOUT_MS) {
                    if (activeFlowIsLagHop) {
                        if (lagHopAttemptsUsed >= safeMax) {
                            state = AutoRecoveryState.EXHAUSTED
                            activeFlowIsLagHop = false
                            activeFlowIsLimbo = false
                            return RecoveryAction.GiveUp(
                                "Lag lobby-hop failed to verify scoreboard purse after $lagHopAttemptsUsed/$safeMax attempts; staying paused",
                            )
                        }
                        return scheduleNextLagHop(maxRetries = safeMax, nowMs = nowMs, isFirstHop = false)
                    }
                    if (attemptsUsed >= safeMax) {
                        state = AutoRecoveryState.EXHAUSTED
                        activeFlowIsLimbo = false
                        return RecoveryAction.GiveUp(
                            "Auto-recovery failed to verify scoreboard purse after $attemptsUsed/$safeMax attempts; staying paused",
                        )
                    }
                    return scheduleNextAttempt(
                        delaySec = delaySec,
                        maxRetries = safeMax,
                        nowMs = nowMs,
                        isInitialAttemptForTrigger = false,
                    )
                }
                return RecoveryAction.None
            }
        }
    }

    fun reset(clearAttempts: Boolean = true) {
        state = AutoRecoveryState.IDLE
        activeFlowIsLagHop = false
        activeFlowIsLimbo = false
        triggerReason = ""
        nextStepAtMs = 0L
        stepStartedAtMs = 0L
        purseReadableSinceMs = 0L
        if (clearAttempts) {
            attemptsUsed = 0
            recoveredAtMs = 0L
            lagHopAttemptsUsed = 0
            lagHopRecoveredAtMs = 0L
        }
    }

    private fun scheduleNextLagHop(
        maxRetries: Int,
        nowMs: Long,
        isFirstHop: Boolean,
    ): RecoveryAction.Scheduled {
        lagHopAttemptsUsed++
        val delayMs = if (isFirstHop) LAG_HOP_INITIAL_DELAY_MS else LAG_HOP_RETRY_DELAY_MS
        state = AutoRecoveryState.LAG_HOP_DELAY
        stepStartedAtMs = nowMs
        nextStepAtMs = nowMs + delayMs
        purseReadableSinceMs = 0L
        return RecoveryAction.Scheduled(
            waitSeconds = ((delayMs + 999L) / 1_000L).toInt(),
            attempt = lagHopAttemptsUsed,
            maxRetries = maxRetries,
            reason = triggerReason,
        )
    }

    private fun scheduleNextAttempt(
        delaySec: Int,
        maxRetries: Int,
        nowMs: Long,
        isInitialAttemptForTrigger: Boolean,
    ): RecoveryAction.Scheduled {
        attemptsUsed++
        val minFloorSec = if (isInitialAttemptForTrigger && isPreRebootWarning(triggerReason)) {
            SCHEDULED_REBOOT_MIN_DELAY_SEC
        } else {
            MIN_DELAY_SEC
        }
        val baseSec = delaySec.coerceIn(minFloorSec, MAX_DELAY_SEC)
        val jitterSec = jitterRandom.nextInt(16) - 5 // [-5, +10] seconds
        val effectiveWaitSec = (baseSec + jitterSec).coerceIn(minFloorSec, MAX_DELAY_SEC)
        state = AutoRecoveryState.WAITING_DELAY
        stepStartedAtMs = nowMs
        nextStepAtMs = nowMs + effectiveWaitSec.toLong() * 1_000L
        purseReadableSinceMs = 0L
        return RecoveryAction.Scheduled(
            waitSeconds = effectiveWaitSec,
            attempt = attemptsUsed,
            maxRetries = maxRetries,
            reason = triggerReason,
        )
    }
}
