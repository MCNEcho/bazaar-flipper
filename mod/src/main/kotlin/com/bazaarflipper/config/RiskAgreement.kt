package com.bazaarflipper.config

import com.bazaarflipper.config.model.AppConfig
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * First-run Disclaimer & Risk Agreement versioned state and gating logic for macro automation.
 * Pure Kotlin (no Minecraft classes) so gating and persistence rules are directly unit-testable.
 */
object RiskAgreement {
    /** Increment whenever material disclaimer terms change to re-prompt users on next macro start. */
    const val CURRENT_VERSION: Int = 1

    const val TITLE: String = "Disclaimer & Risk Agreement"
    const val SUBTITLE: String = "Please review and accept these terms before running Bazaar Flipper automation."
    const val CHECKBOX_LABEL: String = "I have read, understand, and accept all risks and responsibilities."
    const val AGREE_BUTTON_LABEL: String = "I Agree & Continue"
    const val DECLINE_BUTTON_LABEL: String = "Decline"
    const val CLOSE_BUTTON_LABEL: String = "Close"
    const val CHECKBOX_REQUIRED_TOOLTIP: String = "Check the confirmation box above before continuing."

    data class RiskSection(
        val heading: String,
        val body: String,
    )

    val SECTIONS: List<RiskSection> = listOf(
        RiskSection(
            heading = "1. Server Rules & Account Risk",
            body = "Automated Bazaar actions (GUI clicking, sign input, and order management) violate Hypixel's live-server rules and may result in an account ban or profile wipe. Use only on authorized test/clone servers or entirely at your own risk.",
        ),
        RiskSection(
            heading = "2. In-Game Coin & Market Loss Risk",
            body = "Bazaar markets are volatile. Price crashes, market manipulation, server lag, game updates, or software bugs can cause partial or total loss of in-game coins or items. Profit is never guaranteed.",
        ),
        RiskSection(
            heading = "3. Provided As-Is & User Responsibility",
            body = "This mod is provided \"as is\" without warranty or liability of any kind. You are solely responsible for supervising automation, configuring safety limits (purse reserve, stop-loss, daily caps), and complying with all server rules.",
        ),
        RiskSection(
            heading = "4. Emergency Stop Controls",
            body = "You can immediately halt automation at any time by pressing G (toggle), pressing K (emergency stop), or running /bzflip auto stop.",
        ),
        RiskSection(
            heading = "5. Incompatible Mod Menus (Skyblocker)",
            body = "Fancy Bazaar menus from other mods are NOT compatible with Bazaar Flipper. Most common: Skyblocker — run /skyblocker, open Config, search \"bz\", and disable Fancy Menu.",
        ),
    )

    private val UTC_DATE_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)

    fun isAccepted(acceptedVersion: Int): Boolean =
        acceptedVersion >= CURRENT_VERSION

    fun isAccepted(config: AppConfig): Boolean =
        isAccepted(config.general.riskAgreementAcceptedVersion)

    fun markAccepted(config: AppConfig, nowMs: Long = System.currentTimeMillis()): AppConfig =
        config.copy(
            general = config.general.copy(
                riskAgreementAcceptedVersion = maxOf(config.general.riskAgreementAcceptedVersion, CURRENT_VERSION),
                riskAgreementAcceptedAtEpochMs = nowMs.coerceAtLeast(0L),
            ),
        )

    /**
     * Preserves an already-recorded risk agreement acceptance when saving/reverting unrelated
     * settings snapshots (e.g., if the user accepted from Settings -> About and then clicked Cancel/Save).
     */
    fun preserveAcceptance(target: AppConfig, existing: AppConfig): AppConfig {
        val targetVer = target.general.riskAgreementAcceptedVersion
        val existingVer = existing.general.riskAgreementAcceptedVersion
        if (existingVer <= targetVer) return target
        return target.copy(
            general = target.general.copy(
                riskAgreementAcceptedVersion = existingVer,
                riskAgreementAcceptedAtEpochMs = existing.general.riskAgreementAcceptedAtEpochMs,
            ),
        )
    }

    fun formatAcceptedStatus(config: AppConfig): String {
        val ver = config.general.riskAgreementAcceptedVersion
        if (!isAccepted(ver)) {
            return "Not yet accepted (required before starting macro)"
        }
        val ts = config.general.riskAgreementAcceptedAtEpochMs
        return if (ts > 0L) {
            "Accepted (v$ver on ${UTC_DATE_FMT.format(Instant.ofEpochMilli(ts))} UTC)"
        } else {
            "Accepted (v$ver)"
        }
    }
}

/**
 * Coordinates gating of macro start actions until the user accepts [RiskAgreement.CURRENT_VERSION].
 * Client-thread only.
 */
class RiskAgreementGate {
    private var pendingAction: (() -> Unit)? = null
    var pendingActionLabel: String? = null
        private set

    fun hasPendingAction(): Boolean = pendingAction != null

    /**
     * Executes [action] immediately when [isAccepted] returns true; otherwise queues [action]
     * and invokes [onPromptOpen] so the disclaimer modal is shown.
     */
    fun requireAcceptedOrQueue(
        isAccepted: () -> Boolean,
        actionLabel: String,
        onPromptOpen: () -> Unit,
        action: () -> Unit,
    ): Boolean {
        if (isAccepted()) {
            action()
            return true
        }
        pendingAction = action
        pendingActionLabel = actionLabel
        onPromptOpen()
        return false
    }

    /**
     * Persists acceptance via [persistAcceptance] and resumes any queued macro action.
     * Returns true if a queued action was resumed.
     */
    fun onUserAccepted(persistAcceptance: () -> Unit): Boolean {
        persistAcceptance()
        val action = pendingAction
        pendingAction = null
        pendingActionLabel = null
        if (action != null) {
            action()
            return true
        }
        return false
    }

    /** Clears any queued macro action without executing it and returns its label if one was pending. */
    fun onUserDeclined(): String? {
        val label = pendingActionLabel
        pendingAction = null
        pendingActionLabel = null
        return label
    }
}
