package com.bazaarflipper.client

import java.util.Random

enum class AutoRecoveryState {
    IDLE,
    WAITING_DELAY,
    WAITING_SKYBLOCK,
    WAITING_HOME,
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
 * Opt-in (off by default) state machine that recovers unattended `AUTO_FLIP` sessions after
 * Hypixel SkyBlock hub kicks, scheduled reboots, or Limbo spawns:
 *   1. Wait 30–60s (configurable, with bounded jitter)
 *   2. Run `/play sb` (suppressing warp safety-pattern false triggers while recovering)
 *   3. Run `/warp home` to return to the player's Private Island
 *   4. Verify live scoreboard purse is readable for 3s, then resume flipping
 *   5. Enforce a strict retry cap so recovery never loops endlessly
 */
class AutoRecoveryManager(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val jitterRandom: Random = Random(),
) {
    var state: AutoRecoveryState = AutoRecoveryState.IDLE
        private set

    var attemptsUsed: Int = 0
        private set

    private var triggerReason: String = ""
    private var nextStepAtMs: Long = 0L
    private var stepStartedAtMs: Long = 0L
    private var purseReadableSinceMs: Long = 0L
    private var recoveredAtMs: Long = 0L

    companion object {
        const val MIN_DELAY_SEC = 30
        const val MAX_DELAY_SEC = 120
        const val SCHEDULED_REBOOT_MIN_DELAY_SEC = 65
        const val COMMAND_SETTLE_MS = 10_000L
        const val PURSE_STABLE_MS = 3_000L
        const val PURSE_VERIFY_TIMEOUT_MS = 20_000L
        const val STABLE_RESET_MS = 5L * 60_000L

        // Pre-reboot countdown notices where Hypixel waits ~60s before evacuating the player.
        private val PRE_REBOOT_WARNING_PATTERNS = listOf(
            "scheduled reboot",
            "server will restart",
            "game update",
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

        fun isPreRebootWarning(reason: String): Boolean {
            val lower = reason.lowercase(java.util.Locale.ROOT)
            return PRE_REBOOT_WARNING_PATTERNS.any { lower.contains(it) }
        }
    }

    fun isActive(): Boolean =
        state == AutoRecoveryState.WAITING_DELAY ||
            state == AutoRecoveryState.WAITING_SKYBLOCK ||
            state == AutoRecoveryState.WAITING_HOME ||
            state == AutoRecoveryState.VERIFYING_PURSE

    /**
     * Suppresses warp/transfer safety-pattern false triggers ONLY during active `/play sb` ->
     * `/warp home` recovery transitions so our own recovery commands don't re-pause us.
     */
    fun isSuppressingSafetyPauses(): Boolean =
        state == AutoRecoveryState.WAITING_SKYBLOCK ||
            state == AutoRecoveryState.WAITING_HOME ||
            state == AutoRecoveryState.VERIFYING_PURSE

    fun remainingWaitSeconds(nowMs: Long = clockMs()): Int {
        if (state != AutoRecoveryState.WAITING_DELAY) return 0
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
        if (isActive()) return RecoveryAction.None
        val safeMax = maxRetries.coerceIn(1, 10)
        if (attemptsUsed >= safeMax) {
            state = AutoRecoveryState.EXHAUSTED
            return RecoveryAction.GiveUp("Auto-recovery retry cap reached ($attemptsUsed/$safeMax); staying paused ($reason)")
        }
        triggerReason = reason
        return scheduleNextAttempt(
            delaySec = delaySec,
            maxRetries = safeMax,
            nowMs = nowMs,
            isInitialAttemptForTrigger = true,
        )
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
                return RecoveryAction.None
            }
            AutoRecoveryState.EXHAUSTED -> return RecoveryAction.None
            AutoRecoveryState.WAITING_DELAY -> {
                if (!hasPlayer || nowMs < nextStepAtMs) return RecoveryAction.None
                state = AutoRecoveryState.WAITING_SKYBLOCK
                stepStartedAtMs = nowMs
                return RecoveryAction.SendCommand(
                    command = "play sb",
                    reason = "Auto-recovery ($attemptsUsed/$safeMax): rejoining SkyBlock",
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
                        state = AutoRecoveryState.IDLE
                        recoveredAtMs = nowMs
                        purseReadableSinceMs = 0L
                        val summary = "Auto-recovery succeeded on attempt $attemptsUsed/$safeMax (scoreboard purse verified); resuming flipping"
                        return RecoveryAction.ResumeFlipping(summary)
                    }
                    return RecoveryAction.None
                }
                purseReadableSinceMs = 0L
                if (nowMs - stepStartedAtMs >= PURSE_VERIFY_TIMEOUT_MS) {
                    if (attemptsUsed >= safeMax) {
                        state = AutoRecoveryState.EXHAUSTED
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
        triggerReason = ""
        nextStepAtMs = 0L
        stepStartedAtMs = 0L
        purseReadableSinceMs = 0L
        if (clearAttempts) {
            attemptsUsed = 0
            recoveredAtMs = 0L
        }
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
