package com.bazaarflipper.client

import com.bazaarflipper.telemetry.ModTelemetry
import net.minecraft.client.Minecraft
import net.minecraft.client.Options
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen
import net.minecraft.server.level.ParticleStatus

/**
 * Snapshot of the player's original Minecraft video options captured once when Low-Power No-Render
 * mode lowers them, so toggling off, suspending for menus, saving options.txt, disconnecting, or
 * exiting always preserves and restores the exact original values.
 */
data class SavedVideoOptions(
    val framerateLimit: Int,
    val enableVsync: Boolean,
    val renderDistance: Int,
    val simulationDistance: Int,
    val entityDistanceScaling: Double,
    val particles: ParticleStatus,
)

/** Abstraction over live Minecraft `Options` so No-Render state transitions are 100% unit-testable. */
interface VideoOptionsAdapter {
    fun snapshot(): SavedVideoOptions
    fun applyLowPower(saved: SavedVideoOptions, fpsCap: Int)
    fun restore(saved: SavedVideoOptions)
}

/**
 * Pure, deterministic state machine managing manual vs. auto No-Render activation, per-run
 * manual override suppression, interactive UI suspension, brief server-transfer continuity, and
 * idempotent snapshot/restore of temporary low-power video options.
 */
class NoRenderStateMachine {
    var manualEnabled: Boolean = false
        private set

    var autoEnabled: Boolean = false
        private set

    /** True if the player manually disabled No-Render during the current auto-flip run. */
    var autoSuppressedForRun: Boolean = false
        private set

    var screenSuspended: Boolean = false
        private set

    var clientRunning: Boolean = false
        private set

    var savedOptions: SavedVideoOptions? = null
        private set

    private var appliedFpsCap: Int = -1
    private var temporarilySwappedForSave: Boolean = false

    /** True when No-Render is requested (either manually or automatically via active flipping). */
    val isRequested: Boolean
        get() = manualEnabled || autoEnabled

    /** True when 3D world rendering and particles should currently be suppressed (only while actively running). */
    val isRenderingSuppressed: Boolean
        get() = isRequested && clientRunning && !screenSuspended

    /** Toggles manual No-Render mode. Turning off suppresses auto-re-engage for the current run. */
    fun toggleManual(): Boolean = setManual(!isRequested)

    fun setManual(enabled: Boolean): Boolean {
        manualEnabled = enabled
        if (enabled) {
            autoSuppressedForRun = false
        } else {
            autoEnabled = false
            autoSuppressedForRun = true
        }
        return isRequested
    }

    /**
     * Synchronizes auto-enable state, active running guard, interactive-screen suspension, and
     * temporary video options. Call once per client tick on the render thread.
     */
    fun sync(
        automationMode: AutomationMode,
        autoEnableSetting: Boolean,
        fpsCap: Int,
        suspendForScreen: Boolean,
        hasLevel: Boolean,
        adapter: VideoOptionsAdapter?,
        automationPaused: Boolean = false,
    ) {
        val isAutoEligible = isAutoEligibleMode(automationMode)
        clientRunning = isAutoEligible && !automationPaused
        if (!isAutoEligible) {
            autoEnabled = false
            autoSuppressedForRun = false
        } else if (autoEnableSetting && !autoSuppressedForRun) {
            autoEnabled = true
        } else if (!autoEnableSetting) {
            autoEnabled = false
        }

        // During brief Hypixel lobby/island transfers (level/player momentarily null), suspend rendering
        // suppression and restore options cleanly WITHOUT discarding manualEnabled so AFK mode resumes
        // automatically once the destination world loads. True disconnects call resetAndRestore().
        if (!hasLevel) {
            screenSuspended = true
            restoreIfApplied(adapter)
            return
        }

        screenSuspended = suspendForScreen
        val normalizedFps = normalizeFpsCap(fpsCap)
        if (isRenderingSuppressed) {
            applyIfNeeded(adapter, normalizedFps)
        } else {
            restoreIfApplied(adapter)
        }
    }

    /** Temporarily swaps the saved original options back in right before vanilla `Options.save()` writes `options.txt`. */
    fun beforeOptionsSave(adapter: VideoOptionsAdapter?) {
        val snap = savedOptions ?: return
        if (adapter == null || temporarilySwappedForSave) return
        temporarilySwappedForSave = true
        adapter.restore(snap)
    }

    /** Re-applies low-power options in memory immediately after vanilla `Options.save()` finishes. */
    fun afterOptionsSave(adapter: VideoOptionsAdapter?) {
        if (!temporarilySwappedForSave) return
        temporarilySwappedForSave = false
        val snap = savedOptions ?: return
        if (isRenderingSuppressed && adapter != null && appliedFpsCap >= 10) {
            adapter.applyLowPower(snap, appliedFpsCap)
        }
    }

    /** Unconditionally disables No-Render and restores any saved video options (disconnect / shutdown). */
    fun resetAndRestore(adapter: VideoOptionsAdapter?) {
        manualEnabled = false
        autoEnabled = false
        autoSuppressedForRun = false
        screenSuspended = false
        clientRunning = false
        temporarilySwappedForSave = false
        restoreIfApplied(adapter)
    }

    private fun applyIfNeeded(adapter: VideoOptionsAdapter?, normalizedFps: Int) {
        if (adapter == null) return
        val existing = savedOptions
        if (existing == null) {
            val snap = adapter.snapshot()
            savedOptions = snap
            appliedFpsCap = normalizedFps
            adapter.applyLowPower(snap, normalizedFps)
        } else if (appliedFpsCap != normalizedFps) {
            appliedFpsCap = normalizedFps
            adapter.applyLowPower(existing, normalizedFps)
        }
    }

    private fun restoreIfApplied(adapter: VideoOptionsAdapter?) {
        val snap = savedOptions ?: return
        if (adapter == null) return
        adapter.restore(snap)
        // Only clear savedOptions AFTER restore succeeds so a transient error never drops the user's originals.
        savedOptions = null
        appliedFpsCap = -1
        temporarilySwappedForSave = false
    }

    companion object {
        const val MIN_RENDER_DISTANCE = 2
        const val MIN_SIMULATION_DISTANCE = 5
        const val MIN_ENTITY_DISTANCE_SCALING = 0.5

        fun isAutoEligibleMode(mode: AutomationMode): Boolean =
            mode == AutomationMode.AUTO_FLIP || mode == AutomationMode.SELL_THEM_OFF

        fun isClientRunningForNoRender(mode: AutomationMode, paused: Boolean): Boolean =
            isAutoEligibleMode(mode) && !paused

        fun normalizeFpsCap(rawFps: Int): Int =
            ((rawFps.coerceIn(10, 30) / 10) * 10).coerceIn(10, 30)

        /**
         * Determines whether the currently open screen should temporarily suspend No-Render blackout
         * and restore normal video options so the player is never locked out of interactive UI,
         * inventory/chests while paused, or Video Settings. Automated Bazaar container/sign screens
         * stay dark while automation is actively running (not paused).
         */
        fun shouldSuspendForScreen(
            hasOpenScreen: Boolean,
            isBazaarAutomationScreen: Boolean,
            isAutomationActivelyRunning: Boolean,
        ): Boolean {
            if (!hasOpenScreen) return false
            return !(isAutomationActivelyRunning && isBazaarAutomationScreen)
        }
    }
}

/** Live Minecraft client singleton consulted by `GameRendererMixin`, `ParticleEngineMixin`, `OptionsMixin`, and `NoRenderOverlay`. */
object NoRenderController {
    private val stateMachine = NoRenderStateMachine()

    @Volatile
    private var renderingSuppressedVolatile: Boolean = false

    @Volatile
    private var requestedVolatile: Boolean = false

    private val recordedMixinHooks = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun recordMixinHook(hookName: String) {
        if (recordedMixinHooks.add(hookName)) {
            ModTelemetry.info("norender", "Verified Mixin hook active: $hookName")
        }
    }

    fun isRenderingSuppressed(): Boolean = renderingSuppressedVolatile

    fun isRequested(): Boolean = requestedVolatile

    fun isManualEnabled(): Boolean = stateMachine.manualEnabled

    fun isAutoEnabled(): Boolean = stateMachine.autoEnabled

    fun toggleManual(
        client: Minecraft? = null,
        automationMode: AutomationMode = AutomationMode.IDLE,
        automationPaused: Boolean = false,
        autoEnableSetting: Boolean = false,
        fpsCap: Int = 10,
    ): Boolean {
        val next = stateMachine.toggleManual()
        if (client != null) {
            tick(client, automationMode, automationPaused, autoEnableSetting, fpsCap)
        } else {
            publishFlags()
        }
        return next
    }

    fun setManual(
        enabled: Boolean,
        client: Minecraft? = null,
        automationMode: AutomationMode = AutomationMode.IDLE,
        automationPaused: Boolean = false,
        autoEnableSetting: Boolean = false,
        fpsCap: Int = 10,
    ): Boolean {
        val next = stateMachine.setManual(enabled)
        if (client != null) {
            tick(client, automationMode, automationPaused, autoEnableSetting, fpsCap)
        } else {
            publishFlags()
        }
        return next
    }

    fun tick(
        client: Minecraft,
        automationMode: AutomationMode,
        automationPaused: Boolean,
        autoEnableSetting: Boolean,
        fpsCap: Int,
    ) {
        val screen: Screen? = client.gui.screen()
        val isActivelyRunning = automationMode != AutomationMode.IDLE && !automationPaused
        val isOwnInventory = screen is AbstractContainerScreen<*> && screen.menu === client.player?.inventoryMenu
        val isBazaarScreen = (screen is AbstractContainerScreen<*> && !isOwnInventory) || screen is AbstractSignEditScreen
        val suspend = NoRenderStateMachine.shouldSuspendForScreen(
            hasOpenScreen = screen != null,
            isBazaarAutomationScreen = isBazaarScreen,
            isAutomationActivelyRunning = isActivelyRunning,
        )
        val hasLevel = client.level != null && client.player != null
        val prevSuppressed = renderingSuppressedVolatile
        runCatching {
            stateMachine.sync(
                automationMode = automationMode,
                autoEnableSetting = autoEnableSetting,
                fpsCap = fpsCap,
                suspendForScreen = suspend,
                hasLevel = hasLevel,
                adapter = MinecraftVideoOptionsAdapter(client.options),
                automationPaused = automationPaused,
            )
        }.onFailure { ex ->
            ModTelemetry.warn("norender", "Failed to sync No-Render options: ${ex.message}")
        }
        publishFlags()
        if (!prevSuppressed && renderingSuppressedVolatile) {
            safely { client.particleEngine.clearParticles() }
        }
        if (prevSuppressed != renderingSuppressedVolatile) {
            ModTelemetry.info(
                "norender",
                if (renderingSuppressedVolatile) {
                    "No-Render active (manual=${stateMachine.manualEnabled}, auto=${stateMachine.autoEnabled}, fpsCap=${NoRenderStateMachine.normalizeFpsCap(fpsCap)})"
                } else {
                    "No-Render inactive (requested=${stateMachine.isRequested}, running=${stateMachine.clientRunning}, suspended=${stateMachine.screenSuspended})"
                },
            )
        }
    }

    fun onBeforeOptionsSave(options: Options) {
        runCatching {
            stateMachine.beforeOptionsSave(MinecraftVideoOptionsAdapter(options))
        }.onFailure { ex ->
            ModTelemetry.warn("norender", "Failed to swap original options before Options.save(): ${ex.message}")
        }
    }

    fun onAfterOptionsSave(options: Options) {
        runCatching {
            stateMachine.afterOptionsSave(MinecraftVideoOptionsAdapter(options))
        }.onFailure { ex ->
            ModTelemetry.warn("norender", "Failed to re-apply low-power options after Options.save(): ${ex.message}")
        }
    }

    fun onDisconnectOrShutdown(client: Minecraft?) {
        val adapter = client?.options?.let { MinecraftVideoOptionsAdapter(it) }
        runCatching {
            stateMachine.resetAndRestore(adapter)
        }.onFailure { ex ->
            ModTelemetry.warn("norender", "Failed to restore video options on disconnect/shutdown: ${ex.message}")
        }
        publishFlags()
    }

    private fun publishFlags() {
        renderingSuppressedVolatile = stateMachine.isRenderingSuppressed
        requestedVolatile = stateMachine.isRequested
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
            // Keep remaining option restores/updates running even if one Minecraft OptionInstance throws.
        }
    }

    private class MinecraftVideoOptionsAdapter(private val opts: Options) : VideoOptionsAdapter {
        override fun snapshot(): SavedVideoOptions = SavedVideoOptions(
            framerateLimit = opts.framerateLimit().get(),
            enableVsync = opts.enableVsync().get(),
            renderDistance = opts.renderDistance().get(),
            simulationDistance = opts.simulationDistance().get(),
            entityDistanceScaling = opts.entityDistanceScaling().get(),
            particles = opts.particles().get(),
        )

        override fun applyLowPower(saved: SavedVideoOptions, fpsCap: Int) {
            // OptionsMixin intercepts any vanilla Options.save() so these temporary values never hit options.txt.
            safely { opts.enableVsync().set(false) }
            safely { opts.framerateLimit().set(minOf(saved.framerateLimit, NoRenderStateMachine.normalizeFpsCap(fpsCap)).coerceAtLeast(10)) }
            safely { opts.renderDistance().set(minOf(saved.renderDistance, NoRenderStateMachine.MIN_RENDER_DISTANCE).coerceAtLeast(NoRenderStateMachine.MIN_RENDER_DISTANCE)) }
            safely { opts.simulationDistance().set(minOf(saved.simulationDistance, NoRenderStateMachine.MIN_SIMULATION_DISTANCE)) }
            safely { opts.entityDistanceScaling().set(minOf(saved.entityDistanceScaling, NoRenderStateMachine.MIN_ENTITY_DISTANCE_SCALING).coerceAtLeast(NoRenderStateMachine.MIN_ENTITY_DISTANCE_SCALING)) }
            safely { opts.particles().set(ParticleStatus.MINIMAL) }
        }

        override fun restore(saved: SavedVideoOptions) {
            safely { opts.particles().set(saved.particles) }
            safely { opts.entityDistanceScaling().set(saved.entityDistanceScaling) }
            safely { opts.simulationDistance().set(saved.simulationDistance) }
            safely { opts.renderDistance().set(saved.renderDistance) }
            safely { opts.framerateLimit().set(saved.framerateLimit) }
            safely { opts.enableVsync().set(saved.enableVsync) }
        }
    }
}
