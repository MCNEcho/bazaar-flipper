package com.bazaarflipper

import com.bazaarflipper.config.FancyMenuWarning
import com.bazaarflipper.config.FancyMenuWarningGate
import com.bazaarflipper.config.RiskAgreement
import com.bazaarflipper.config.RiskAgreementGate
import com.bazaarflipper.config.model.AppConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V034FancyMenuWarningTest {
    @Test
    fun `91 FancyMenuWarning defaults to shown, includes Skyblocker disable instructions, and preserves dismissal across settings snapshots`() {
        val defaultCfg = AppConfig()
        assertFalse(defaultCfg.general.fancyMenuWarningDismissed)
        assertTrue(FancyMenuWarning.shouldShow(defaultCfg))

        assertTrue(FancyMenuWarning.GENERAL_WARNING.contains("NOT compatible", ignoreCase = true))
        assertTrue(FancyMenuWarning.SKYBLOCKER_STEPS.contains("/skyblocker"))
        assertTrue(FancyMenuWarning.SKYBLOCKER_STEPS.contains("Config"))
        assertTrue(FancyMenuWarning.SKYBLOCKER_STEPS.contains("bz"))
        assertTrue(FancyMenuWarning.SKYBLOCKER_STEPS.contains("Fancy Menu"))
        assertTrue(RiskAgreement.SECTIONS.any { it.body.contains("/skyblocker") && it.body.contains("Fancy Menu") })

        val dismissed = FancyMenuWarning.markDismissed(defaultCfg)
        assertTrue(dismissed.general.fancyMenuWarningDismissed)
        assertFalse(FancyMenuWarning.shouldShow(dismissed))

        // Saving/reverting a stale Settings snapshot must preserve an already-dismissed warning.
        val preserved = FancyMenuWarning.preserveDismissed(target = defaultCfg, existing = dismissed)
        assertTrue(preserved.general.fancyMenuWarningDismissed)
    }

    @Test
    fun `91 FancyMenuWarningGate queues start until user continues, persists only on dontShowAgain, and chains cleanly after RiskAgreementGate`() {
        var cfg = AppConfig()
        val riskGate = RiskAgreementGate()
        val fancyGate = FancyMenuWarningGate()
        var riskPrompted = 0
        var fancyPrompted = 0
        var startedCount = 0

        fun startAutoFlip() {
            riskGate.requireAcceptedOrQueue(
                isAccepted = { RiskAgreement.isAccepted(cfg) },
                actionLabel = "Auto-Flip",
                onPromptOpen = { riskPrompted++ },
                action = {
                    fancyGate.requireAcknowledgedOrQueue(
                        shouldPrompt = { FancyMenuWarning.shouldShow(cfg) },
                        actionLabel = "Auto-Flip",
                        onPromptOpen = { fancyPrompted++ },
                        action = { startedCount++ },
                    )
                },
            )
        }

        // First start prompts Risk Agreement first.
        startAutoFlip()
        assertEquals(1, riskPrompted)
        assertEquals(0, fancyPrompted)
        assertEquals(0, startedCount)

        // Accepting Risk Agreement chains directly into the Fancy Menu compatibility warning!
        riskGate.onUserAccepted { cfg = RiskAgreement.markAccepted(cfg) }
        assertEquals(1, fancyPrompted)
        assertEquals(0, startedCount)
        assertEquals("Auto-Flip", fancyGate.pendingActionLabel)

        // Clicking Cancel aborts start without marking dismissed.
        assertEquals("Auto-Flip", fancyGate.onUserCancelled())
        assertEquals(0, startedCount)
        assertNull(fancyGate.pendingActionLabel)
        assertTrue(FancyMenuWarning.shouldShow(cfg))

        // Next start skips Risk Agreement and opens Fancy Menu warning directly.
        startAutoFlip()
        assertEquals(1, riskPrompted)
        assertEquals(2, fancyPrompted)

        // Continuing with dontShowAgain=false runs start, and still reminds next time!
        assertTrue(fancyGate.onUserContinued(dontShowAgain = false) { cfg = FancyMenuWarning.markDismissed(cfg) })
        assertEquals(1, startedCount)
        assertTrue(FancyMenuWarning.shouldShow(cfg))

        // Continuing with dontShowAgain=true persists dismissal so future starts run immediately.
        startAutoFlip()
        assertEquals(3, fancyPrompted)
        assertTrue(fancyGate.onUserContinued(dontShowAgain = true) { cfg = FancyMenuWarning.markDismissed(cfg) })
        assertEquals(2, startedCount)
        assertFalse(FancyMenuWarning.shouldShow(cfg))

        startAutoFlip()
        assertEquals(3, fancyPrompted, "Once dismissed, subsequent starts must not re-prompt")
        assertEquals(3, startedCount)
    }
}
