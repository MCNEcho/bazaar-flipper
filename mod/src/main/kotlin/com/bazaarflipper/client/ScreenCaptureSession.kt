package com.bazaarflipper.client

import java.time.Instant

data class ObservedScreen(
    val containerId: Int,
    val title: String,
    val containerSlotCount: Int,
    val containerSlots: List<CapturedSlot>,
) {
    fun fingerprint(): ScreenFingerprint = ScreenFingerprint(
        title = title,
        containerSlotCount = containerSlotCount,
        containerSlots = containerSlots.sortedBy { it.slotIndex },
    )
}

data class ScreenFingerprint(
    val title: String,
    val containerSlotCount: Int,
    val containerSlots: List<CapturedSlot>,
)

data class CaptureSaveTarget(
    val sessionDirName: String,
    val sequenceNumber: Int,
    val filename: String,
    val fingerprint: ScreenFingerprint,
)

data class SessionStartResult(
    val sessionDirName: String,
    val startedAtMs: Long,
    val expiresAtMs: Long,
    val replacedActiveSession: Boolean,
    val previousSavedCount: Int,
)

data class SessionStopResult(
    val wasActive: Boolean,
    val sessionDirName: String?,
    val savedCount: Int,
)

sealed interface SessionTickResult {
    data object Idle : SessionTickResult
    data object Waiting : SessionTickResult
    data class SkippedDuplicate(val title: String) : SessionTickResult
    data class ShouldSave(val target: CaptureSaveTarget) : SessionTickResult
    data class Expired(val sessionDirName: String, val savedCount: Int) : SessionTickResult
}

class ScreenCaptureSession(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val durationMs: Long = DEFAULT_DURATION_MS,
    private val stableTicksRequired: Int = DEFAULT_STABLE_TICKS,
    private val safetyTimeoutTicks: Int = DEFAULT_TIMEOUT_TICKS,
) {
    companion object {
        const val DEFAULT_DURATION_MS = 300_000L
        const val DEFAULT_STABLE_TICKS = 3
        const val DEFAULT_TIMEOUT_TICKS = 40
    }

    var isActive: Boolean = false
        private set

    var activeSessionDirName: String? = null
        private set

    var savedCount: Int = 0
        private set

    private var expiresAtMs: Long = 0L
    private val seenFingerprints = HashSet<ScreenFingerprint>()

    private var trackedContainerId: Int? = null
    private var lastFingerprint: ScreenFingerprint? = null
    private var handledFingerprint: ScreenFingerprint? = null
    private var unchangedTicks: Int = 0
    private var waitedTicks: Int = 0

    fun start(): SessionStartResult {
        val replaced = isActive
        val prevCount = savedCount
        val nowMs = clockMs()
        val dirName = ScreenCaptureCodec.buildSessionDirName(Instant.ofEpochMilli(nowMs))

        isActive = true
        activeSessionDirName = dirName
        savedCount = 0
        expiresAtMs = nowMs + durationMs
        seenFingerprints.clear()
        resetScreenTracking()

        return SessionStartResult(
            sessionDirName = dirName,
            startedAtMs = nowMs,
            expiresAtMs = expiresAtMs,
            replacedActiveSession = replaced,
            previousSavedCount = prevCount,
        )
    }

    fun stop(): SessionStopResult {
        val wasActive = isActive
        val dirName = activeSessionDirName
        val count = savedCount
        resetAll()
        return SessionStopResult(
            wasActive = wasActive,
            sessionDirName = dirName,
            savedCount = count,
        )
    }

    fun rollbackSave(target: CaptureSaveTarget) {
        seenFingerprints.remove(target.fingerprint)
        if (savedCount > 0) {
            savedCount--
        }
    }

    fun tick(observed: ObservedScreen?): SessionTickResult {
        if (!isActive) {
            return SessionTickResult.Idle
        }

        if (clockMs() >= expiresAtMs) {
            val dirName = activeSessionDirName ?: ScreenCaptureCodec.buildSessionDirName(Instant.ofEpochMilli(clockMs()))
            val count = savedCount
            resetAll()
            return SessionTickResult.Expired(dirName, count)
        }

        if (observed == null) {
            resetScreenTracking()
            return SessionTickResult.Waiting
        }

        val fingerprint = observed.fingerprint()
        if (trackedContainerId != observed.containerId) {
            resetScreenTracking()
            trackedContainerId = observed.containerId
        }

        if (fingerprint != lastFingerprint) {
            lastFingerprint = fingerprint
            handledFingerprint = null
            unchangedTicks = 0
            waitedTicks = 1
            return SessionTickResult.Waiting
        }

        if (handledFingerprint == fingerprint) {
            return SessionTickResult.Waiting
        }

        waitedTicks++
        if (fingerprint.containerSlots.isNotEmpty()) {
            unchangedTicks++
        } else {
            unchangedTicks = 0
        }

        val settled = fingerprint.containerSlots.isNotEmpty() && unchangedTicks >= stableTicksRequired
        val timedOut = waitedTicks >= safetyTimeoutTicks
        if (!settled && !timedOut) {
            return SessionTickResult.Waiting
        }

        handledFingerprint = fingerprint
        if (!seenFingerprints.add(fingerprint)) {
            return SessionTickResult.SkippedDuplicate(observed.title)
        }

        val nextSequence = savedCount + 1
        savedCount = nextSequence
        val dirName = activeSessionDirName ?: return SessionTickResult.Waiting
        val filename = ScreenCaptureCodec.buildOrderedFilename(nextSequence, observed.title)
        return SessionTickResult.ShouldSave(
            CaptureSaveTarget(
                sessionDirName = dirName,
                sequenceNumber = nextSequence,
                filename = filename,
                fingerprint = fingerprint,
            )
        )
    }

    private fun resetAll() {
        isActive = false
        activeSessionDirName = null
        savedCount = 0
        expiresAtMs = 0L
        seenFingerprints.clear()
        resetScreenTracking()
    }

    private fun resetScreenTracking() {
        trackedContainerId = null
        lastFingerprint = null
        handledFingerprint = null
        unchangedTicks = 0
        waitedTicks = 0
    }
}
