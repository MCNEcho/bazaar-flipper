package com.bazaarflipper.client

import kotlin.math.sqrt

sealed interface AnomalyEvent {
    data class UnexpectedMenuClose(
        val screenTitle: String,
        val recentCount: Int,
        val shouldPause: Boolean,
    ) : AnomalyEvent

    data class UnexpectedTeleport(
        val distanceBlocks: Double,
        val dimensionChanged: Boolean,
        val fromDimension: String,
        val toDimension: String,
        val fromX: Double,
        val fromY: Double,
        val fromZ: Double,
        val toX: Double,
        val toY: Double,
        val toZ: Double,
    ) : AnomalyEvent

    data class SilentLimboDetected(
        val missingSidebarDurationMs: Long,
    ) : AnomalyEvent
}

/**
 * Pure, headless safety monitor that watches active flipping ticks for anomalies that Hypixel
 * chat alone may not report:
 *   1. Unexpected external Bazaar menu closures (ignoring mod clicks/closes and 1-tick screen transitions).
 *   2. Unexpected player teleports or dimension switches without a known server reboot/recovery warp.
 *   3. Silent Limbo routing (SkyBlock scoreboard sidebar + purse vanishing continuously with no open screen).
 */
class LimboAndAnomalyDetector {
    companion object {
        const val MOD_ACTION_GRACE_MS = 2_500L
        const val USER_SCREEN_GRACE_MS = 2_500L
        const val EXPECTED_WARP_GRACE_MS = 15_000L
        const val MIN_OPEN_SCREEN_TICKS = 2
        const val MENU_CLOSE_CONFIRM_TICKS = 2
        const val MENU_CLOSE_WINDOW_MS = 60_000L
        const val MENU_CLOSE_PAUSE_THRESHOLD = 2
        const val TELEPORT_DISTANCE_THRESHOLD = 6.0
        const val SILENT_LIMBO_CONFIRM_MS = 4_000L
        const val POST_TELEPORT_LIMBO_WATCH_MS = 8_000L
        const val SILENT_LIMBO_COOLDOWN_MS = 30_000L
    }

    private var hasPositionBaseline: Boolean = false
    private var lastX: Double = 0.0
    private var lastY: Double = 0.0
    private var lastZ: Double = 0.0
    private var lastDimension: String = ""

    private var trackedOpenBazaarTitle: String? = null
    private var openBazaarTicks: Int = 0
    private var pendingCloseTitle: String? = null
    private var pendingCloseNullTicks: Int = 0
    private val recentUnexpectedCloseTimesMs = ArrayDeque<Long>()

    private var lastModScreenActionAtMs: Long = Long.MIN_VALUE / 4
    private var lastUserScreenAtMs: Long = Long.MIN_VALUE / 4
    private var lastExpectedWarpAtMs: Long = Long.MIN_VALUE / 4

    private var sawSkyblockSidebar: Boolean = false
    private var sidebarMissingSinceMs: Long = 0L
    private var lastSilentLimboFiredAtMs: Long = Long.MIN_VALUE / 4
    private var watchingPostTeleportSidebar: Boolean = false
    private var postTeleportWatchUntilMs: Long = 0L

    fun onModScreenAction(nowMs: Long) {
        lastModScreenActionAtMs = nowMs
        pendingCloseTitle = null
        pendingCloseNullTicks = 0
    }

    fun onExpectedServerWarp(nowMs: Long) {
        lastExpectedWarpAtMs = nowMs
        pendingCloseTitle = null
        pendingCloseNullTicks = 0
        trackedOpenBazaarTitle = null
        openBazaarTicks = 0
        hasPositionBaseline = false
        watchingPostTeleportSidebar = false
        postTeleportWatchUntilMs = 0L
    }

    fun resetForPauseOrResume(clearPostTeleportWatch: Boolean = true) {
        hasPositionBaseline = false
        trackedOpenBazaarTitle = null
        openBazaarTicks = 0
        pendingCloseTitle = null
        pendingCloseNullTicks = 0
        recentUnexpectedCloseTimesMs.clear()
        if (clearPostTeleportWatch) {
            sidebarMissingSinceMs = 0L
            watchingPostTeleportSidebar = false
            postTeleportWatchUntilMs = 0L
        }
    }

    fun reset() {
        resetForPauseOrResume(clearPostTeleportWatch = true)
        lastModScreenActionAtMs = Long.MIN_VALUE / 4
        lastUserScreenAtMs = Long.MIN_VALUE / 4
        lastExpectedWarpAtMs = Long.MIN_VALUE / 4
        sawSkyblockSidebar = false
        lastSilentLimboFiredAtMs = Long.MIN_VALUE / 4
    }

    fun observeTick(
        nowMs: Long,
        isActivelyFlipping: Boolean,
        awaitingTransferStatus: Boolean = false,
        x: Double,
        y: Double,
        z: Double,
        dimensionKey: String,
        hasSidebarObjective: Boolean,
        livePurse: Double?,
        isBazaarContainerOpen: Boolean,
        bazaarScreenTitle: String?,
        isAnyScreenOpen: Boolean,
        isUserOverlayScreenOpen: Boolean = false,
    ): List<AnomalyEvent> {
        val validPurse = livePurse != null && livePurse.isFinite() && livePurse >= 0.0
        val hasSkyblockUi = hasSidebarObjective || validPurse

        if (watchingPostTeleportSidebar && (hasSkyblockUi || nowMs > postTeleportWatchUntilMs)) {
            watchingPostTeleportSidebar = false
            postTeleportWatchUntilMs = 0L
            sidebarMissingSinceMs = 0L
        }

        if (!isActivelyFlipping && !awaitingTransferStatus && !watchingPostTeleportSidebar) {
            resetForPauseOrResume(clearPostTeleportWatch = true)
            return emptyList()
        }

        val events = ArrayList<AnomalyEvent>(2)

        // 1. Silent Limbo detection runs during active flipping, server-transfer grace, and post-teleport
        //    sidebar watch (so an instant Limbo move with no chat and no player==null still recovers).
        if (hasSkyblockUi) {
            sawSkyblockSidebar = true
            sidebarMissingSinceMs = 0L
        } else if (sawSkyblockSidebar && !isAnyScreenOpen && nowMs - lastSilentLimboFiredAtMs >= SILENT_LIMBO_COOLDOWN_MS) {
            if (sidebarMissingSinceMs == 0L) {
                sidebarMissingSinceMs = nowMs
            } else if (nowMs - sidebarMissingSinceMs >= SILENT_LIMBO_CONFIRM_MS) {
                val durationMs = nowMs - sidebarMissingSinceMs
                lastSilentLimboFiredAtMs = nowMs
                sidebarMissingSinceMs = 0L
                watchingPostTeleportSidebar = false
                postTeleportWatchUntilMs = 0L
                events.add(AnomalyEvent.SilentLimboDetected(missingSidebarDurationMs = durationMs))
            }
        } else {
            sidebarMissingSinceMs = 0L
        }

        if (!isActivelyFlipping) {
            hasPositionBaseline = false
            trackedOpenBazaarTitle = null
            openBazaarTicks = 0
            pendingCloseTitle = null
            pendingCloseNullTicks = 0
            return events
        }

        // 2. Unexpected player teleport / dimension switch without a known server reboot or recovery warp.
        if (!hasPositionBaseline) {
            lastX = x
            lastY = y
            lastZ = z
            lastDimension = dimensionKey
            hasPositionBaseline = true
        } else {
            val prevX = lastX
            val prevY = lastY
            val prevZ = lastZ
            val prevDim = lastDimension
            val dx = x - prevX
            val dy = y - prevY
            val dz = z - prevZ
            val distance = sqrt(dx * dx + dy * dy + dz * dz)
            val dimChanged = dimensionKey != prevDim
            lastX = x
            lastY = y
            lastZ = z
            lastDimension = dimensionKey
            if ((dimChanged || distance >= TELEPORT_DISTANCE_THRESHOLD) &&
                nowMs - lastExpectedWarpAtMs > EXPECTED_WARP_GRACE_MS
            ) {
                if (!hasSkyblockUi && sawSkyblockSidebar) {
                    watchingPostTeleportSidebar = true
                    postTeleportWatchUntilMs = nowMs + POST_TELEPORT_LIMBO_WATCH_MS
                    if (sidebarMissingSinceMs == 0L) {
                        sidebarMissingSinceMs = nowMs
                    }
                }
                events.add(
                    AnomalyEvent.UnexpectedTeleport(
                        distanceBlocks = distance,
                        dimensionChanged = dimChanged,
                        fromDimension = prevDim,
                        toDimension = dimensionKey,
                        fromX = prevX,
                        fromY = prevY,
                        fromZ = prevZ,
                        toX = x,
                        toY = y,
                        toZ = z,
                    ),
                )
            }
        }

        // 3. Unexpected external Bazaar menu closure (ignoring mod actions, user screens, warps, and 1-tick transitions).
        val withinGrace = (nowMs - lastModScreenActionAtMs <= MOD_ACTION_GRACE_MS) ||
            (nowMs - lastUserScreenAtMs <= USER_SCREEN_GRACE_MS) ||
            (nowMs - lastExpectedWarpAtMs <= EXPECTED_WARP_GRACE_MS)

        if (isUserOverlayScreenOpen) {
            lastUserScreenAtMs = nowMs
            trackedOpenBazaarTitle = null
            openBazaarTicks = 0
            pendingCloseTitle = null
            pendingCloseNullTicks = 0
        } else if (isBazaarContainerOpen) {
            trackedOpenBazaarTitle = bazaarScreenTitle?.takeIf { it.isNotBlank() } ?: "Bazaar"
            openBazaarTicks++
            pendingCloseTitle = null
            pendingCloseNullTicks = 0
        } else if (isAnyScreenOpen) {
            // Transitioned to a sign input screen or another container — not an unexpected menu close.
            trackedOpenBazaarTitle = null
            openBazaarTicks = 0
            pendingCloseTitle = null
            pendingCloseNullTicks = 0
        } else {
            // Screen is null.
            if (pendingCloseTitle == null && trackedOpenBazaarTitle != null) {
                if (openBazaarTicks >= MIN_OPEN_SCREEN_TICKS && !withinGrace) {
                    pendingCloseTitle = trackedOpenBazaarTitle
                    pendingCloseNullTicks = 1
                }
                trackedOpenBazaarTitle = null
                openBazaarTicks = 0
            } else if (pendingCloseTitle != null) {
                if (withinGrace) {
                    pendingCloseTitle = null
                    pendingCloseNullTicks = 0
                } else {
                    pendingCloseNullTicks++
                    if (pendingCloseNullTicks >= MENU_CLOSE_CONFIRM_TICKS) {
                        val closedTitle = pendingCloseTitle ?: "Bazaar"
                        pendingCloseTitle = null
                        pendingCloseNullTicks = 0
                        while (recentUnexpectedCloseTimesMs.isNotEmpty() &&
                            nowMs - recentUnexpectedCloseTimesMs.first() > MENU_CLOSE_WINDOW_MS
                        ) {
                            recentUnexpectedCloseTimesMs.removeFirst()
                        }
                        recentUnexpectedCloseTimesMs.addLast(nowMs)
                        val count = recentUnexpectedCloseTimesMs.size
                        events.add(
                            AnomalyEvent.UnexpectedMenuClose(
                                screenTitle = closedTitle,
                                recentCount = count,
                                shouldPause = count >= MENU_CLOSE_PAUSE_THRESHOLD,
                            ),
                        )
                    }
                }
            }
        }

        return events
    }
}
