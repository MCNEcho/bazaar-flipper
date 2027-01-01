package com.bazaarflipper

import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenKind
import com.bazaarflipper.client.BazaarViewMode
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.HudAnchor
import com.bazaarflipper.config.model.HudElementConfig
import com.bazaarflipper.config.model.HudLayoutConfig
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.ui.screens.AboutDebugInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V034Beta4FixesTest {
    private fun screenOf(
        kind: BazaarScreenKind,
        title: String,
        containerId: Int = 42,
        isManageOrdersLoaded: Boolean = true,
    ): ClassifiedBazaarScreen =
        ClassifiedBazaarScreen(
            kind = kind,
            title = title,
            containerId = containerId,
            containerSlotCount = 54,
            viewMode = BazaarViewMode.ADVANCED,
            viewModeToggleSlot = null,
            settingsSlot = null,
            searchSlot = null,
            manageOrdersSlot = null,
            goBackSlot = 49,
            nextPageSlot = null,
            claimAllCoinsSlot = null,
            claimAllCoinsHasCoins = false,
            confirmUnitPrice = null,
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = null,
            hasCooldownWarning = false,
            warningCountdownActive = false,
            warningReadyToConfirm = false,
            activeOrders = emptyList(),
            itemName = null,
            slots = emptyList(),
            isManageOrdersLoaded = isManageOrdersLoaded,
        )

    private fun sampleCandidate(name: String = "Giant Fragment Laser"): FlipCandidate =
        FlipCandidate(
            itemId = name.uppercase().replace(' ', '_'),
            displayName = name,
            buyOrderPrice = 100_000.0,
            sellOfferPrice = 120_000.0,
            entryBuyPrice = 100_000.1,
            exitSellPrice = 119_999.9,
            grossSpread = 19_999.8,
            taxRate = 0.0125,
            taxPerUnit = 1_500.0,
            netProfitPerUnit = 18_499.8,
            netMarginPercent = 18.5,
            effectiveHourlyVolume = 200.0,
            volumeUnknown = false,
            buyOrderCount = 10,
            sellOrderCount = 10,
            recommendedQuantity = 4,
            capitalRequired = 400_000.4,
            capitalVelocity = 2.0,
            estimatedTotalProfit = 73_999.2,
            estimatedProfitPerHour = 2_000_000.0,
            score = 100.0,
        )

    @Test
    fun `74 half-loaded Manage Orders times out cleanly and hands off to recovery instead of stalling forever`() {
        var fakeNow = 1_700_000_000_000L
        val recoveryReasons = ArrayList<String>()
        val engine = BazaarAutomationEngine(
            actionDelayMsProvider = { 0L },
            clockMs = { fakeNow },
            onStuckMenuOpenRecovery = { reason ->
                recoveryReasons.add(reason)
                true
            },
        )
        engine.startAutoFlip(candidateProvider = { null })

        val unloaded = screenOf(
            kind = BazaarScreenKind.MANAGE_ORDERS,
            title = "Co-op Bazaar Orders",
            isManageOrdersLoaded = false,
        )
        // Tick repeatedly for 14 seconds: must remain None and NOT refresh lastProgressAtMs
        for (i in 1..14) {
            fakeNow += 1_000L
            val act = engine.tick(unloaded, signOpen = false)
            assertEquals(AutomationAction.None, act)
            assertTrue(engine.isRunning())
            assertFalse(engine.isPaused())
        }
        // At 15s stuck timeout, recovery callback must fire and pause engine (NOT stop to IDLE)
        fakeNow += 1_500L
        val stuckAct = engine.tick(unloaded, signOpen = false)
        assertEquals(AutomationAction.None, stuckAct)
        assertEquals(1, recoveryReasons.size, "Unloaded Manage Orders stall must hand off to recovery")
        assertTrue(engine.isRunning(), "Engine must stay running (paused) in recovery, not stop to IDLE")
        assertTrue(engine.isPaused())
    }

    @Test
    fun `74 search-results stall with no pending submit skips item and keeps auto-flip running`() {
        var fakeNow = 1_700_000_000_000L
        val candidate = sampleCandidate("Unfindable Test Item")
        val engine = BazaarAutomationEngine(
            actionDelayMsProvider = { 0L },
            navigationModeProvider = { BazaarNavigationMode.SEARCH_SIGN },
            livePurseProvider = { 50_000_000.0 },
            clockMs = { fakeNow },
            onStuckMenuOpenRecovery = { false },
        )
        engine.startAutoFlip(candidateProvider = { candidate })

        // Advance from OPEN_MANAGE to BUY_ORDER via an empty loaded Manage Orders screen
        val emptyLoadedManage = screenOf(BazaarScreenKind.MANAGE_ORDERS, "Co-op Bazaar Orders", isManageOrdersLoaded = true)
        engine.tick(emptyLoadedManage, signOpen = false)
        fakeNow += 500L
        val searchScreen = screenOf(BazaarScreenKind.SEARCH_RESULTS, "Bazaar ➜ Search", containerId = 43)
        engine.tick(searchScreen, signOpen = false)

        // Sit on search results where the item is never found for > 15s
        fakeNow += 16_000L
        val act = engine.tick(searchScreen, signOpen = false)
        assertEquals(AutomationAction.CloseScreen, act, "Pre-submit search stall should skip item via CloseScreen")
        assertTrue(engine.isRunning(), "Unfindable search item must NOT abort the unattended session")
        assertFalse(engine.isPaused())
    }

    @Test
    fun `74 touchProgress keeps stuck timeout fresh while user mod screen holds engine ticking`() {
        var fakeNow = 1_700_000_000_000L
        var recoveryCalled = false
        val engine = BazaarAutomationEngine(
            actionDelayMsProvider = { 0L },
            clockMs = { fakeNow },
            onStuckMenuOpenRecovery = {
                recoveryCalled = true
                true
            },
        )
        engine.startAutoFlip(candidateProvider = { null })
        // Simulate 30 seconds with Settings open (calling touchProgress every 5s, never ticking engine)
        repeat(6) {
            fakeNow += 5_000L
            engine.touchProgress(fakeNow)
        }
        // Immediately after closing Settings, a tick 1s later must NOT trigger stuck timeout
        fakeNow += 1_000L
        engine.tick(null, signOpen = false)
        assertFalse(recoveryCalled, "touchProgress must keep lastProgressAtMs fresh while mod screen is open")
        assertTrue(engine.isRunning())
        assertFalse(engine.isPaused())
    }

    @Test
    fun `74 fromLegacyModConfig preserves custom HUD topFlips anchor and negative offsets`() {
        val customBase = AppConfig(
            hud = HudLayoutConfig(
                enabled = true,
                topFlips = HudElementConfig(
                    visible = true,
                    anchor = HudAnchor.BOTTOM_RIGHT,
                    offsetX = -16,
                    offsetY = -24,
                    scale = 1.25,
                ),
            ),
        )
        val roundTripped = AppConfig.fromLegacyModConfig(
            legacy = ModConfig(hudEnabled = false, hudX = 0, hudY = 0),
            base = customBase,
        )
        assertFalse(roundTripped.hud.enabled)
        assertEquals(HudAnchor.BOTTOM_RIGHT, roundTripped.hud.topFlips.anchor)
        assertEquals(-16, roundTripped.hud.topFlips.offsetX)
        assertEquals(-24, roundTripped.hud.topFlips.offsetY)
        assertEquals(1.25, roundTripped.hud.topFlips.scale)
    }

    @Test
    fun `74 AboutDebugInfo sanitizer preserves 4-part java_version while redacting real IPv4 addresses including next line`() {
        val raw = """
            mod_version: 0.3.4-beta.4
            java_version: 25.0.1.8
            java_version:
            198.51.100.99
            server=25.0.1.8
            peer=198.51.100.42:25565
        """.trimIndent()
        val clean = AboutDebugInfo.sanitize(raw)
        assertTrue(clean.contains("java_version: 25.0.1.8"), "java_version must stay readable, got:\n$clean")
        assertFalse(clean.contains("198.51.100.99"), "IPv4 on line after empty java_version: must still be redacted, got:\n$clean")
        assertTrue(clean.contains("server=[REDACTED_ADDR]"), "Raw IPv4 must still be redacted, got:\n$clean")
        assertTrue(clean.contains("peer=[REDACTED_ADDR]"), "IPv4:port must still be redacted, got:\n$clean")
    }

    @Test
    fun `74 SettingsSession commit prevents revertIfUncommitted while aborted edits revert cleanly`() {
        val initial = AppConfig()
        var livePreview = initial
        val committedSession = com.bazaarflipper.ui.screens.SettingsSession(initial) { livePreview = it }
        committedSession.apply { it.copy(filters = it.filters.copy(maxOrderBudgetCoins = 123_000_000.0)) }
        assertTrue(committedSession.isDirty)
        assertEquals(123_000_000.0, livePreview.filters.maxOrderBudgetCoins, 0.01)

        // Commit -> subsequent removed() check via revertIfUncommitted() MUST NOT undo the save!
        val committed = committedSession.commit()
        assertEquals(123_000_000.0, committed.filters.maxOrderBudgetCoins, 0.01)
        assertTrue(committedSession.committed)
        assertFalse(
            committedSession.revertIfUncommitted(),
            "Committed SettingsSession must NOT revert on screen removal",
        )
        assertEquals(123_000_000.0, livePreview.filters.maxOrderBudgetCoins, 0.01)

        // Uncommitted edit -> forced removal via revertIfUncommitted() MUST revert to initialConfig!
        var abortedPreview = initial
        val abortedSession = com.bazaarflipper.ui.screens.SettingsSession(initial) { abortedPreview = it }
        abortedSession.apply { it.copy(filters = it.filters.copy(maxOrderBudgetCoins = 99_000_000.0)) }
        assertEquals(99_000_000.0, abortedPreview.filters.maxOrderBudgetCoins, 0.01)
        assertTrue(abortedSession.revertIfUncommitted(), "Uncommitted SettingsSession must revert on forced removal")
        assertEquals(initial.filters.maxOrderBudgetCoins, abortedPreview.filters.maxOrderBudgetCoins, 0.01)
        assertFalse(abortedSession.isDirty)
    }
}
