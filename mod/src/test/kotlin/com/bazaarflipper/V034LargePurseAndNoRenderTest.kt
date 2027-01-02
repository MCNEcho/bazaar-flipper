package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationMode
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.BazaarScreenKind
import com.bazaarflipper.client.BazaarViewMode
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.NoRenderStateMachine
import com.bazaarflipper.client.SavedVideoOptions
import com.bazaarflipper.client.VideoOptionsAdapter
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.definitions.SettingCategory
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.definitions.SettingSpec
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterPreset
import com.bazaarflipper.config.model.HudLayoutConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipPresets
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.ProfitEstimator
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.ui.FlipHudOverlay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.minecraft.server.level.ParticleStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class V034LargePurseAndNoRenderTest {
    private class FakeVideoOptionsAdapter(
        var current: SavedVideoOptions,
    ) : VideoOptionsAdapter {
        var snapshotCalls: Int = 0
        var applyCalls: Int = 0
        var restoreCalls: Int = 0

        override fun snapshot(): SavedVideoOptions {
            snapshotCalls++
            return current
        }

        override fun applyLowPower(saved: SavedVideoOptions, fpsCap: Int) {
            applyCalls++
            current = SavedVideoOptions(
                framerateLimit = minOf(saved.framerateLimit, NoRenderStateMachine.normalizeFpsCap(fpsCap)).coerceAtLeast(10),
                enableVsync = false,
                renderDistance = minOf(saved.renderDistance, NoRenderStateMachine.MIN_RENDER_DISTANCE).coerceAtLeast(NoRenderStateMachine.MIN_RENDER_DISTANCE),
                simulationDistance = minOf(saved.simulationDistance, NoRenderStateMachine.MIN_SIMULATION_DISTANCE),
                entityDistanceScaling = minOf(saved.entityDistanceScaling, NoRenderStateMachine.MIN_ENTITY_DISTANCE_SCALING).coerceAtLeast(NoRenderStateMachine.MIN_ENTITY_DISTANCE_SCALING),
                particles = ParticleStatus.MINIMAL,
            )
        }

        override fun restore(saved: SavedVideoOptions) {
            restoreCalls++
            current = saved
        }
    }

    private fun highLiquidQuote(
        itemId: String = "RECOMBOBULATOR_3000",
        displayName: String = "Recombobulator 3000",
        buyPrice: Double = 8_000_000.0,
        sellPrice: Double = 8_600_000.0,
        buyVolHr: Double = 1_500.0,
        sellVolHr: Double = 1_500.0,
    ) = BazaarQuote(
        itemId = itemId,
        displayName = displayName,
        buyOrderPrice = buyPrice,
        sellOfferPrice = sellPrice,
        buyOrderCount = 12,
        sellOrderCount = 12,
        buyVolumePerHour = buyVolHr,
        sellVolumePerHour = sellVolHr,
        topBuyLevelOrders = 2,
        topSellLevelOrders = 2,
        topBuyLevelUnits = 10L,
        topSellLevelUnits = 10L,
    )

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `54 LARGE_PURSE preset applies whale budget and dynamic scaling and restores prior values when leaving without clobbering BALANCED`() {
        val defaults = AppConfig()
        val customBudgetBalanced = defaults.copy(
            filters = defaults.filters.copy(maxOrderBudgetCoins = 80_000_000.0),
            orders = defaults.orders.copy(dynamicSlotScalingEnabled = false),
        )
        // Custom budget on BALANCED stays BALANCED (not forced to CUSTOM) because BALANCED overrides are nullable.
        assertTrue(FlipPresets.matchesPreset(customBudgetBalanced, FilterPreset.BALANCED))
        assertEquals(FilterPreset.BALANCED, FlipPresets.syncActivePreset(customBudgetBalanced).filters.activePreset)

        // Switching to LARGE_PURSE saves prior (80M, false) and applies (250M, true).
        val largePurse = FlipPresets.applyPreset(customBudgetBalanced, FilterPreset.LARGE_PURSE)
        assertEquals(FilterPreset.LARGE_PURSE, largePurse.filters.activePreset)
        assertEquals(250_000_000.0, largePurse.filters.maxOrderBudgetCoins, 1e-6)
        assertTrue(largePurse.orders.dynamicSlotScalingEnabled)
        assertEquals(80_000_000.0, largePurse.filters.prePresetMaxOrderBudgetCoins)
        assertEquals(false, largePurse.filters.prePresetDynamicSlotScalingEnabled)
        assertTrue(FlipPresets.matchesPreset(largePurse, FilterPreset.LARGE_PURSE))

        // Modifying maxOrderBudgetCoins or dynamicSlotScalingEnabled while on LARGE_PURSE flips activePreset to CUSTOM
        // AND clears the saved prePreset* value so switching to another preset preserves the user's explicit edit (#12).
        val budgetSpec = SettingRegistry.byId("filters.maxOrderBudgetCoins") as SettingSpec<Double>
        assertFalse(budgetSpec.advancedOnly, "filters.maxOrderBudgetCoins must be accessible in Simple Mode")
        val editedBudget = budgetSpec.setter(largePurse, 400_000_000.0)
        assertEquals(FilterPreset.CUSTOM, editedBudget.filters.activePreset)
        assertNull(editedBudget.filters.prePresetMaxOrderBudgetCoins)
        val afterExplicitEditSwitch = FlipPresets.applyPreset(editedBudget, FilterPreset.HIGH_VOLUME)
        assertEquals(400_000_000.0, afterExplicitEditSwitch.filters.maxOrderBudgetCoins, 1e-6, "Explicit budget edit must NOT be reverted to 80M when switching to HIGH_VOLUME")

        val dynSpec = SettingRegistry.byId("orders.dynamicSlotScalingEnabled") as SettingSpec<Boolean>
        val editedDyn = dynSpec.setter(largePurse, false)
        assertEquals(FilterPreset.CUSTOM, editedDyn.filters.activePreset)
        assertNull(editedDyn.filters.prePresetDynamicSlotScalingEnabled)

        // Switching away from LARGE_PURSE back to BALANCED restores the player's prior (80M, false)!
        val backToBalanced = FlipPresets.applyPreset(largePurse, FilterPreset.BALANCED)
        assertEquals(FilterPreset.BALANCED, backToBalanced.filters.activePreset)
        assertEquals(80_000_000.0, backToBalanced.filters.maxOrderBudgetCoins, 1e-6)
        assertFalse(backToBalanced.orders.dynamicSlotScalingEnabled)
        assertNull(backToBalanced.filters.prePresetMaxOrderBudgetCoins)
        assertNull(backToBalanced.filters.prePresetDynamicSlotScalingEnabled)
    }

    @Test
    fun `54 FlipScorer and ProfitEstimator directly report binding caps like 50M max per order, spendable purse, and liquidity`() {
        val cfg50M = ModConfig(
            bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
            maxOrderBudgetCoins = 50_000_000.0,
            budgetFractionOfPurse = 0.25,
            maxSingleItemPursePercent = 25.0,
            dynamicSlotScalingEnabled = true,
            requireVerifiedBazaarCatalog = false,
            excludeGardenMutations = false,
        )
        // With 1B purse and very liquid Recombobulator 3000 -> bound by 50M max/order!
        val capped50M = FlipScorer.evaluateQuote(
            quote = highLiquidQuote(),
            config = cfg50M,
            livePurse = 1_000_000_000.0,
            freeInventorySlots = 30,
        )
        assertNotNull(capped50M)
        assertEquals("50M max/order", capped50M!!.sizingLimiter)

        val pred = ProfitEstimator.predict(
            candidates = listOf(capped50M),
            config = cfg50M,
            livePurse = 1_000_000_000.0,
            freeInventorySlots = 30,
        )
        assertEquals("50M max/order", pred.limitingFactor)

        // Raising maxOrderBudgetCoins to 500M on a low-volume item -> bound by Liquidity / flow!
        val cfg500M = cfg50M.copy(maxOrderBudgetCoins = 500_000_000.0)
        val liqCapped = FlipScorer.evaluateQuote(
            quote = highLiquidQuote(buyVolHr = 30.0, sellVolHr = 30.0),
            config = cfg500M,
            livePurse = 1_000_000_000.0,
            freeInventorySlots = 30,
        )
        assertNotNull(liqCapped)
        assertEquals("Liquidity / flow", liqCapped!!.sizingLimiter)

        // Tight spendable purse below target order budget -> bound by Spendable purse!
        val purseCapped = FlipScorer.evaluateQuote(
            quote = highLiquidQuote(),
            config = cfg500M,
            livePurse = 25_000_000.0,
            portfolioCapitalCoins = 1_000_000_000.0,
            freeInventorySlots = 30,
        )
        assertNotNull(purseCapped)
        assertEquals("Spendable purse", purseCapped!!.sizingLimiter)
    }

    @Test
    fun `54 BazaarAutomationEngine reports exact binding limiter and avoids double-counting escrowed SELL stock in unlistedHeldInventoryCoins`() {
        var nowMs = 100_000L
        val sellOrder = ActiveOrderEntry(
            slotIndex = 10,
            side = "SELL",
            itemName = "Enchanted Diamond",
            orderAmount = 100,
            filledAmount = 0,
            pricePerUnit = 1_000.0,
            isFilled = false,
            rawTitle = "SELL Enchanted Diamond",
            lore = emptyList(),
        )
        val manageWithOrders = ClassifiedBazaarScreen(
            kind = BazaarScreenKind.MANAGE_ORDERS,
            title = "Co-op Bazaar Orders",
            containerId = 9,
            containerSlotCount = 36,
            viewMode = BazaarViewMode.ADVANCED,
            viewModeToggleSlot = null,
            settingsSlot = null,
            searchSlot = null,
            manageOrdersSlot = null,
            goBackSlot = 31,
            nextPageSlot = null,
            claimAllCoinsSlot = 32,
            claimAllCoinsHasCoins = false,
            confirmUnitPrice = null,
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = null,
            hasCooldownWarning = false,
            warningCountdownActive = false,
            warningReadyToConfirm = false,
            activeOrders = listOf(sellOrder),
            itemName = null,
            slots = emptyList(),
            isManageOrdersLoaded = true,
        )

        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            maxActiveOrdersProvider = { 1 },
            livePurseProvider = { 500_000_000.0 },
            maxOrderBudgetProvider = { 50_000_000.0 },
            // 150k total held in ledger for Enchanted Diamond, of which 100k is already escrowed in sellOrder -> only 50k unlisted!
            heldLedgerPositionsProvider = { mapOf("ENCHANTED_DIAMOND" to 150_000.0, "ENCHANTED_GOLD" to 40_000.0) },
        )
        val cand = FlipCandidate(
            itemId = "RECOMBOBULATOR_3000",
            displayName = "Recombobulator 3000",
            buyOrderPrice = 8_000_000.0,
            sellOfferPrice = 8_600_000.0,
            entryBuyPrice = 8_000_000.1,
            exitSellPrice = 8_599_999.9,
            grossSpread = 599_999.8,
            taxRate = 0.01,
            taxPerUnit = 86_000.0,
            netProfitPerUnit = 513_999.8,
            netMarginPercent = 6.4,
            effectiveHourlyVolume = 1_500.0,
            volumeUnknown = false,
            buyOrderCount = 10,
            sellOrderCount = 10,
            recommendedQuantity = 6,
            capitalRequired = 48_000_000.0,
            capitalVelocity = 2.0,
            estimatedTotalProfit = 3_083_998.0,
            estimatedProfitPerHour = 12_000_000.0,
            score = 12_000_000.0,
            sizingLimiter = "50M max/order",
        )
        engine.startAutoFlipPortfolio { listOf(cand) }
        engine.tick(manageWithOrders, false)

        // Open SELL order = 100k; unlisted held = (150k - 100k) + 40k = 90k (never double-counts active SELL escrow!).
        assertEquals(100_000.0, engine.activeOpenOrderCoins(), 1e-6)
        assertEquals(90_000.0, engine.unlistedHeldInventoryCoins(), 1e-6)
        assertEquals("Order slots (1/1)", engine.lastCapitalLimiter())
    }

    @Test
    fun `59 NoRenderStateMachine handles manual vs auto activation, screen suspension, option restore idempotency, and disconnect`() {
        val original = SavedVideoOptions(
            framerateLimit = 140,
            enableVsync = true,
            renderDistance = 12,
            simulationDistance = 10,
            entityDistanceScaling = 1.5,
            particles = ParticleStatus.ALL,
        )
        val adapter = FakeVideoOptionsAdapter(original)
        val sm = NoRenderStateMachine()

        // Initially inactive.
        assertFalse(sm.isRequested)
        assertFalse(sm.isRenderingSuppressed)
        sm.sync(AutomationMode.IDLE, autoEnableSetting = false, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertEquals(0, adapter.applyCalls)
        assertEquals(original, adapter.current)

        // 1. Auto-enable engages on AUTO_FLIP and snapshots original options ONCE.
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = true, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertTrue(sm.autoEnabled)
        assertTrue(sm.isRenderingSuppressed)
        assertEquals(1, adapter.snapshotCalls)
        assertEquals(1, adapter.applyCalls)
        assertEquals(10, adapter.current.framerateLimit)
        assertFalse(adapter.current.enableVsync)
        assertEquals(2, adapter.current.renderDistance)
        assertEquals(5, adapter.current.simulationDistance)
        assertEquals(0.5, adapter.current.entityDistanceScaling, 1e-6)
        assertEquals(ParticleStatus.MINIMAL, adapter.current.particles)

        // Repeated ticks while active are idempotent (never re-snapshot or overwrite original).
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = true, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertEquals(1, adapter.snapshotCalls)
        assertEquals(1, adapter.applyCalls)

        // 2. Opening interactive Settings/Pause screen suspends blackout AND restores original options so options.txt stays clean!
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = true, fpsCap = 10, suspendForScreen = true, hasLevel = true, adapter = adapter)
        assertTrue(sm.isRequested)
        assertFalse(sm.isRenderingSuppressed)
        assertEquals(original, adapter.current)
        assertEquals(1, adapter.restoreCalls)

        // Closing Settings screen re-engages No-Render and re-applies low-power options cleanly.
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = true, fpsCap = 20, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertTrue(sm.isRenderingSuppressed)
        assertEquals(20, adapter.current.framerateLimit)

        // 2b. Manual off while auto-flipping with Auto No-Render ON must STAY off for the rest of the run (#1)!
        assertFalse(sm.setManual(false))
        assertTrue(sm.autoSuppressedForRun)
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = true, fpsCap = 20, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertFalse(sm.isRequested, "Manual off must NOT be overridden on the next AUTO_FLIP tick")
        assertFalse(sm.isRenderingSuppressed)
        assertEquals(original, adapter.current)

        // Turning manual back on clears autoSuppressedForRun, and options save swaps real values around disk write (#4).
        assertTrue(sm.setManual(true))
        assertFalse(sm.autoSuppressedForRun)
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = true, fpsCap = 20, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertTrue(sm.isRenderingSuppressed)
        assertEquals(20, adapter.current.framerateLimit)
        sm.beforeOptionsSave(adapter)
        assertEquals(original, adapter.current, "beforeOptionsSave must expose original user options to options.txt")
        sm.afterOptionsSave(adapter)
        assertEquals(20, adapter.current.framerateLimit, "afterOptionsSave must re-apply low-power options in memory")

        // 2c. Brief null-level transfer (Hypixel warp/lag-hop) restores options cleanly WITHOUT losing manualEnabled (#3)!
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = false, fpsCap = 20, suspendForScreen = false, hasLevel = false, adapter = adapter)
        assertTrue(sm.manualEnabled, "Brief server transfer must keep manualEnabled")
        assertFalse(sm.isRenderingSuppressed)
        assertEquals(original, adapter.current)
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = false, fpsCap = 20, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertTrue(sm.isRenderingSuppressed, "No-Render must automatically re-engage once destination world loads")

        // 3. Stopping automation (IDLE) clears autoEnabled and autoSuppressedForRun cleanly.
        sm.setManual(false)
        sm.sync(AutomationMode.IDLE, autoEnableSetting = true, fpsCap = 20, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertFalse(sm.autoEnabled)
        assertFalse(sm.autoSuppressedForRun)
        assertFalse(sm.isRenderingSuppressed)
        assertEquals(original, adapter.current)

        // Next AUTO_FLIP run re-engages auto No-Render normally.
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = true, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertTrue(sm.autoEnabled)
        assertTrue(sm.isRenderingSuppressed)

        // 4. No-Render ONLY activates while the client is actively running (never while IDLE or PAUSED),
        //    arming while idle engages automatically once flipping starts, and disconnect/shutdown restores idempotently (#76).
        sm.sync(AutomationMode.IDLE, autoEnableSetting = false, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertTrue(sm.toggleManual())
        sm.sync(AutomationMode.IDLE, autoEnableSetting = false, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter)
        assertTrue(sm.isRequested, "Manual toggle while IDLE should arm No-Render")
        assertFalse(sm.isRenderingSuppressed, "No-Render must NOT suppress rendering while IDLE")
        assertEquals(original, adapter.current, "Video options must stay untouched while IDLE")

        // Starting AUTO_FLIP (unpaused) activates armed No-Render immediately.
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = false, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter, automationPaused = false)
        assertTrue(sm.isRenderingSuppressed, "Armed No-Render must activate once flipping is running")
        assertEquals(10, adapter.current.framerateLimit)

        // Pausing automation immediately deactivates No-Render and restores original video options.
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = false, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter, automationPaused = true)
        assertTrue(sm.isRequested)
        assertFalse(sm.isRenderingSuppressed, "No-Render must NOT stay active while automation is paused")
        assertEquals(original, adapter.current, "Pausing automation must restore original video options")

        // Resuming automation re-engages No-Render seamlessly.
        sm.sync(AutomationMode.AUTO_FLIP, autoEnableSetting = false, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter, automationPaused = false)
        assertTrue(sm.isRenderingSuppressed)
        assertEquals(10, adapter.current.framerateLimit)

        // Stopping automation to IDLE deactivates No-Render and restores original video options even with manual armed.
        sm.sync(AutomationMode.IDLE, autoEnableSetting = false, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter, automationPaused = false)
        assertFalse(sm.isRenderingSuppressed, "Stopping automation must deactivate No-Render")
        assertEquals(original, adapter.current)

        // Re-engage while running to verify resetAndRestore restores idempotently.
        sm.sync(AutomationMode.SELL_THEM_OFF, autoEnableSetting = false, fpsCap = 10, suspendForScreen = false, hasLevel = true, adapter = adapter, automationPaused = false)
        assertTrue(sm.isRenderingSuppressed)
        assertEquals(10, adapter.current.framerateLimit)

        sm.resetAndRestore(adapter)
        assertFalse(sm.isRequested)
        assertFalse(sm.isRenderingSuppressed)
        assertEquals(original, adapter.current)
        val restoresAfterFirst = adapter.restoreCalls
        sm.resetAndRestore(adapter) // idempotent second call
        assertEquals(restoresAfterFirst, adapter.restoreCalls)

        // 5. Screen suspension helper rules: automated Bazaar screens stay dark while actively running; interactive/paused screens suspend (#7).
        assertFalse(NoRenderStateMachine.shouldSuspendForScreen(hasOpenScreen = false, isBazaarAutomationScreen = false, isAutomationActivelyRunning = false))
        assertFalse(NoRenderStateMachine.shouldSuspendForScreen(hasOpenScreen = true, isBazaarAutomationScreen = true, isAutomationActivelyRunning = true))
        assertTrue(NoRenderStateMachine.shouldSuspendForScreen(hasOpenScreen = true, isBazaarAutomationScreen = true, isAutomationActivelyRunning = false))
        assertTrue(NoRenderStateMachine.shouldSuspendForScreen(hasOpenScreen = true, isBazaarAutomationScreen = false, isAutomationActivelyRunning = true))

        // 6. FPS cap normalization & HUD overlay suppression & container key action.
        assertEquals(10, NoRenderStateMachine.normalizeFpsCap(5))
        assertEquals(10, NoRenderStateMachine.normalizeFpsCap(14))
        assertEquals(20, NoRenderStateMachine.normalizeFpsCap(20))
        assertEquals(30, NoRenderStateMachine.normalizeFpsCap(45))

        // #72: HUD profit/order trackers MUST stay visible while flipping during No-Render (and hide when idle if hideWhenIdle=true).
        assertTrue(
            FlipHudOverlay.shouldRenderOverlay(
                hudCfg = HudLayoutConfig(enabled = true, hideWhenIdle = true, hideInMenus = false),
                isHudHidden = false,
                isDebugScreenShown = false,
                hasOpenScreen = true,
                isAutomationRunning = true,
            ),
            "HUD trackers must stay visible during No-Render and open Bazaar menus while automation is running",
        )
        assertTrue(
            FlipHudOverlay.shouldUseContainerOverlay(
                isContainerOrSignScreen = true,
                isAutomationRunning = true,
                isAutomationPaused = false,
                isNoRenderSuppressed = true,
            ),
        )
        assertFalse(
            FlipHudOverlay.shouldUseContainerOverlay(
                isContainerOrSignScreen = true,
                isAutomationRunning = true,
                isAutomationPaused = true,
                isNoRenderSuppressed = false,
            ),
            "Paused user inspecting a chest without No-Render should keep HUD beneath container slots",
        )
        assertFalse(
            FlipHudOverlay.shouldRenderOverlay(
                hudCfg = HudLayoutConfig(enabled = true, hideWhenIdle = true, hideInMenus = false),
                isHudHidden = false,
                isDebugScreenShown = false,
                hasOpenScreen = false,
                isAutomationRunning = false,
            ),
            "HUD trackers must hide when idle with hideWhenIdle=true even during manual No-Render",
        )
        assertEquals(
            BazaarClientController.ContainerKeyAction.TOGGLE_NO_RENDER,
            BazaarClientController.resolveContainerKeyAction(
                matchesEmergencyStop = false,
                matchesToggleFlipping = false,
                matchesPauseFlipping = false,
                matchesToggleNoRender = true,
            ),
        )
    }

    @Test
    fun `59 Mixin config and fabric mod json declare GameRendererMixin and ParticleEngineMixin and config defaults safely`() {
        val defaults = AppConfig()
        assertFalse(defaults.orders.autoNoRenderWhileFlipping)
        assertEquals(10, defaults.orders.noRenderFpsCap)

        // Old config JSON without autoNoRenderWhileFlipping / noRenderFpsCap decodes cleanly.
        val (decoded, _) = ConfigStore.decodeResilient("""{"schemaVersion":16,"orders":{"maxActiveOrders":8}}""", "old.json")
        assertFalse(decoded.orders.autoNoRenderWhileFlipping)
        assertEquals(10, decoded.orders.noRenderFpsCap)

        val mixinStream = javaClass.classLoader.getResourceAsStream("bazaar_flipper.mixins.json")
        assertNotNull(mixinStream, "Missing bazaar_flipper.mixins.json")
        val mixinJson = Json.parseToJsonElement(mixinStream!!.use { it.readBytes().toString(StandardCharsets.UTF_8) }).jsonObject
        val clientMixins = mixinJson["client"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue("GameRendererMixin" in clientMixins)
        assertTrue("ParticleEngineMixin" in clientMixins)
        assertTrue("OptionsMixin" in clientMixins)

        val modJsonStream = javaClass.classLoader.getResourceAsStream("fabric.mod.json")
        assertNotNull(modJsonStream, "Missing fabric.mod.json")
        val modJson = Json.parseToJsonElement(modJsonStream!!.use { it.readBytes().toString(StandardCharsets.UTF_8) }).jsonObject
        val declaredMixins = modJson["mixins"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue("bazaar_flipper.mixins.json" in declaredMixins)
    }

    @Test
    fun `66 6-row Manage Orders grid overflow preserves hidden Summoning Eye BUY order, blocks duplicates, and skips false pruning`() {
        // 1. 4-row chest (36 slots) with 14/14 orders is NOT overflowed; 6-row chest (54 slots) with full row 4 (37..43) IS overflowed!
        val full4RowOrders = ((10..16) + (19..25)).mapIndexed { idx, slot ->
            ActiveOrderEntry(slot, if (slot <= 16) "SELL" else "BUY", "Item $idx", 10, 0, 100.0, false, "BUY Item $idx", emptyList())
        }
        assertFalse(
            com.bazaarflipper.client.BazaarScreenClassifier.isManageOrdersGridPotentiallyOverflowed(36, full4RowOrders, hasNextPage = false),
            "4-row 14/14 chest must NOT be falsely flagged as overflowed",
        )

        // 8 SELLs (row 1: 10..16 + row 2: 19) + 14 BUYs (row 3: 28..34 + row 4: 37..43) = 22 visible orders, row 4 completely full -> overflowed!
        val sellSlots = (10..16).toList() + listOf(19)
        val buySlots = (28..34).toList() + (37..43).toList()
        val overflowedVisibleOrders = sellSlots.mapIndexed { idx, slot ->
            ActiveOrderEntry(slot, "SELL", "Sell Item $idx", 10, 0, 500.0, false, "SELL Sell Item $idx", emptyList())
        } + buySlots.mapIndexed { idx, slot ->
            ActiveOrderEntry(slot, "BUY", "Buy Item $idx", 10, 0, 500.0, false, "BUY Buy Item $idx", emptyList())
        }
        assertTrue(
            com.bazaarflipper.client.BazaarScreenClassifier.isManageOrdersGridPotentiallyOverflowed(54, overflowedVisibleOrders, hasNextPage = false),
            "6-row chest with all 7 slots of row 4 (37..43) full must be flagged as overflowed",
        )

        // SELL reaching row 4 (slot 37) on 54-slot chest leaves 0 rows for BUYs -> overflowed!
        val sellInRow4 = listOf(ActiveOrderEntry(37, "SELL", "Overflow Sell", 10, 0, 500.0, false, "SELL Overflow Sell", emptyList()))
        assertTrue(
            com.bazaarflipper.client.BazaarScreenClassifier.isManageOrdersGridPotentiallyOverflowed(54, sellInRow4, hasNextPage = false),
            "SELL offer on row 4 of 54-slot chest must be flagged as overflowed",
        )

        // 2. Engine integration: Summoning Eye BUY is tracked, gets pushed off row 4 by 8th SELL ->
        //    must NOT be pruned, must stay in activeOrderItemIds, and must NOT place a duplicate Summoning Eye BUY!
        var nowMs = 500_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            maxActiveOrdersProvider = { 28 },
            livePurseProvider = { 500_000_000.0 },
            maxOrderBudgetProvider = { 50_000_000.0 },
        )
        engine.orderTracker.recordOrderPlaced("BUY", "Summoning Eye", 1_204_506.0, 24, nowMs - 30_000L)
        engine.orderJournal.recordPlaced("BUY", "Summoning Eye", 24, 1_204_506.0, nowMs - 30_000L)

        val eyeCandidate = FlipCandidate(
            itemId = "SUMMONING_EYE",
            displayName = "Summoning Eye",
            buyOrderPrice = 1_204_506.0,
            sellOfferPrice = 1_250_000.0,
            entryBuyPrice = 1_204_506.1,
            exitSellPrice = 1_249_999.9,
            grossSpread = 45_493.8,
            taxRate = 0.01,
            taxPerUnit = 12_500.0,
            netProfitPerUnit = 32_993.8,
            netMarginPercent = 2.7,
            effectiveHourlyVolume = 500.0,
            volumeUnknown = false,
            buyOrderCount = 10,
            sellOrderCount = 10,
            recommendedQuantity = 24,
            capitalRequired = 28_908_146.4,
            capitalVelocity = 2.0,
            estimatedTotalProfit = 791_851.2,
            estimatedProfitPerHour = 10_000_000.0,
            score = 10_000_000.0,
        )
        engine.startAutoFlipPortfolio { listOf(eyeCandidate) }

        val overflowScreen1 = ClassifiedBazaarScreen(
            kind = BazaarScreenKind.MANAGE_ORDERS,
            title = "Co-op Bazaar Orders",
            containerId = 81,
            containerSlotCount = 54,
            viewMode = BazaarViewMode.ADVANCED,
            viewModeToggleSlot = null,
            settingsSlot = null,
            searchSlot = null,
            manageOrdersSlot = null,
            goBackSlot = 48,
            nextPageSlot = null,
            claimAllCoinsSlot = 50,
            claimAllCoinsHasCoins = false,
            confirmUnitPrice = null,
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = null,
            hasCooldownWarning = false,
            warningCountdownActive = false,
            warningReadyToConfirm = false,
            activeOrders = overflowedVisibleOrders,
            itemName = null,
            slots = emptyList(),
            isManageOrdersLoaded = true,
            isManageOrdersGridOverflowed = true,
        )
        // Observe across 2 distinct containers (normally enough to trigger 2-frame pruneMissingOrders!).
        val action1 = engine.tick(overflowScreen1, false)
        assertEquals(com.bazaarflipper.client.AutomationAction.None, action1, "Must NOT place duplicate BUY when Manage Orders grid is overflowed")
        engine.observeManageOrdersScreen(overflowScreen1.copy(containerId = 82))
        nowMs += 5_000L
        val action2 = engine.tick(overflowScreen1.copy(containerId = 82), false)
        assertFalse(action2 is com.bazaarflipper.client.AutomationAction.CloseScreen, "Must NOT close Manage Orders to place a duplicate BUY order, got $action2")

        // Hidden Summoning Eye BUY order MUST still be tracked, MUST NOT be pruned in journal, and MUST stay in activeOrderItemIds!
        assertNotNull(engine.orderTracker.tracked("BUY", "Summoning Eye"), "Hidden Summoning Eye order must NOT be pruned during grid overflow")
        assertTrue("SUMMONING_EYE" in engine.activeOrderItemIdsSnapshot(), "Hidden Summoning Eye must remain in activeOrderItemIds")
        assertTrue(
            engine.orderJournal.recentEventsSnapshot().none { it.reason == "PRUNED_MISSING" },
            "Hidden orders during grid overflow must NOT be marked PRUNED_MISSING",
        )
        assertEquals("Manage Orders grid full (4 rows)", engine.lastCapitalLimiter())
        assertEquals(23, engine.activeOrdersCount, "activeOrdersCount must include the 22 visible + 1 hidden tracked Summoning Eye order")
        // Observe idle HUD counts also include the hidden BUY order (#16).
        val (buyCnt, sellCnt) = engine.activeBuyAndSellCounts()
        assertEquals(15, buyCnt)
        assertEquals(8, sellCnt)

        // Missing SELL offers ARE still pruned normally during overflow when visibleSellCount < 28 (#9),
        // and MaxOrdersReached preserves the 28-order floor across overflowed frames (#21)!
        engine.orderTracker.recordOrderPlaced("SELL", "Phantom Sell Item", 1_000.0, 10, nowMs - 60_000L)
        engine.observeManageOrdersScreen(overflowScreen1.copy(containerId = 83))
        nowMs += 5_000L
        engine.observeManageOrdersScreen(overflowScreen1.copy(containerId = 84))
        assertNull(engine.orderTracker.tracked("SELL", "Phantom Sell Item"), "Missing SELL must still be pruned when <28 SELLs are visible")
        assertNotNull(engine.orderTracker.tracked("BUY", "Summoning Eye"), "Hidden BUY must STILL be preserved")

        engine.onChatMessage("[Bazaar] You reached your maximum of 28 Bazaar orders!")
        engine.observeManageOrdersScreen(overflowScreen1.copy(containerId = 85))
        assertEquals(28, engine.activeOrdersCount, "MaxOrdersReached floor (28) must persist across overflowed frames")

        // Leaving overflow resumes normal pruning!
        val nonOverflowScreen = overflowScreen1.copy(
            containerId = 86,
            activeOrders = overflowedVisibleOrders.take(10),
            isManageOrdersGridOverflowed = false,
        )
        engine.observeManageOrdersScreen(nonOverflowScreen)
        nowMs += 5_000L
        engine.observeManageOrdersScreen(nonOverflowScreen.copy(containerId = 87))
        assertNull(engine.orderTracker.tracked("BUY", "Summoning Eye"), "Leaving overflow must resume normal ghost pruning")
    }
}
