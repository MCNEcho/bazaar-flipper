package com.bazaarflipper.config

import com.bazaarflipper.config.model.AppConfig

/**
 * Pure Kotlin pre-start compatibility alert warning users that fancy Bazaar menu overhauls
 * from other SkyBlock mods (most commonly Skyblocker) are incompatible with Bazaar Flipper.
 */
object FancyMenuWarning {
    const val TITLE: String = "Incompatible Bazaar Menu Warning"
    const val SUBTITLE: String = "Disable fancy Bazaar menus from other mods before starting."
    const val SKYBLOCKER_DETECTED_BANNER: String = "Skyblocker mod detected! Make sure its Fancy Bazaar Menu is disabled."
    const val GENERAL_WARNING: String =
        "Fancy Bazaar menus from other mods are NOT compatible with Bazaar Flipper and will break order clicking and screen detection."
    const val SKYBLOCKER_HEADING: String = "Most common: Skyblocker"
    const val SKYBLOCKER_STEPS: String =
        "Run /skyblocker, open Config, search \"bz\", and disable Fancy Menu before starting."
    const val DONT_SHOW_AGAIN_LABEL: String = "Don't show this warning again"
    const val CONTINUE_BUTTON_LABEL: String = "Continue & Start"
    const val CANCEL_BUTTON_LABEL: String = "Cancel"

    fun shouldShow(config: AppConfig): Boolean = !config.general.fancyMenuWarningDismissed

    fun markDismissed(config: AppConfig): AppConfig =
        if (config.general.fancyMenuWarningDismissed) {
            config
        } else {
            config.copy(general = config.general.copy(fancyMenuWarningDismissed = true))
        }

    /**
     * Preserves an already-dismissed Fancy Menu warning when saving/reverting unrelated
     * settings snapshots from ModernSettingsScreen.
     */
    fun preserveDismissed(target: AppConfig, existing: AppConfig): AppConfig =
        if (existing.general.fancyMenuWarningDismissed && !target.general.fancyMenuWarningDismissed) {
            target.copy(general = target.general.copy(fancyMenuWarningDismissed = true))
        } else {
            target
        }
}

/**
 * Coordinates gating of automation start actions until the user acknowledges [FancyMenuWarning].
 * Client-thread only.
 */
class FancyMenuWarningGate {
    private var pendingAction: (() -> Unit)? = null
    var pendingActionLabel: String? = null
        private set

    fun hasPendingAction(): Boolean = pendingAction != null

    /**
     * Executes [action] immediately when [shouldPrompt] returns false; otherwise queues [action]
     * and invokes [onPromptOpen] so the warning modal is displayed before flipping starts.
     */
    fun requireAcknowledgedOrQueue(
        shouldPrompt: () -> Boolean,
        actionLabel: String,
        onPromptOpen: () -> Unit,
        action: () -> Unit,
    ): Boolean {
        if (!shouldPrompt()) {
            action()
            return true
        }
        pendingAction = action
        pendingActionLabel = actionLabel
        onPromptOpen()
        return false
    }

    /**
     * Persists permanent dismissal when [dontShowAgain] is true and executes any queued start action.
     * Returns true if a queued action was resumed.
     */
    fun onUserContinued(dontShowAgain: Boolean, persistDismissed: () -> Unit): Boolean {
        if (dontShowAgain) {
            persistDismissed()
        }
        val action = pendingAction
        pendingAction = null
        pendingActionLabel = null
        if (action != null) {
            action()
            return true
        }
        return false
    }

    /** Clears any queued start action without executing it and returns its label if one was pending. */
    fun onUserCancelled(): String? {
        val label = pendingActionLabel
        pendingAction = null
        pendingActionLabel = null
        return label
    }
}
