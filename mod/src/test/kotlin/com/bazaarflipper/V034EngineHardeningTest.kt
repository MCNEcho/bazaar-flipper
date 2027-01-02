package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenKind
import com.bazaarflipper.client.BazaarViewMode
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterPreset
import com.bazaarflipper.engine.FlipPresets
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.ItemStackLimits
import com.bazaarflipper.market.BazaarQuote
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V034EngineHardeningTest {

    @Test
    fun `78 MAX_SINGLE_ORDER_STACKS caps physical orders at 16 stacks so cancel-relist leaves 20 free slots`() {
        assertEquals(16, ItemStackLimits.MAX_SINGLE_ORDER_STACKS)
        // Even with 36 completely free slots, a 64-stack item caps at 16 * 64 = 1,024 units (leaves 20 slots free)
        assertEquals(1_024, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(36, "Enchanted Copper Block", "ENCHANTED_COPPER_BLOCK"))
        // 16-stack item caps at 16 * 16 = 256 units
        assertEquals(256, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(36, "Enchanted Ender Pearl", "ENCHANTED_ENDER_PEARL"))
        // Unstackable caps at 16 units
        assertEquals(16, ItemStackLimits.maxSafeBuyUnitsForFreeSlots(36, "Recombobulator 3000", "RECOMBOBULATOR_3000"))
    }

    @Test
    fun `78 oversized SELL cancel skipped for inventory space notifies player and tax-tier mismatch warns once`() {
        var nowMs = 1_700_000_000_000L
        val notifications = ArrayList<Pair<String, String>>()
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            stuckTimeoutMs = 600_000L,
            thinkPauseEnabledProvider = { false },
            taxTierProvider = { BazaarTaxTier.TIER_2 }, // 28 slots configured
            freeInventorySlotsProvider = { 9 }, // only 9 free slots
            outbidRelistCooldownSecProvider = { 0L },
            minOrderAgeBeforeCancelSecProvider = { 0L },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 190_000.0 else 180_000.0 },
            onNotification = { level, msg -> notifications.add(level to msg) },
        )
        val giantCopperSell = ActiveOrderEntry(
            slotIndex = 10,
            side = "SELL",
            itemName = "Enchanted Copper Block",
            orderAmount = 1_564,
            filledAmount = 0,
            pricePerUnit = 201_986.0,
            isFilled = false,
            rawTitle = "SELL Enchanted Copper Block",
            lore = emptyList(),
        )
        engine.orderTracker.recordOrderPlaced("SELL", "Enchanted Copper Block", 201_986.0, 1_564, nowMs - 120_000L)
        engine.startAutoFlipPortfolio { emptyList() }

        val manage = ClassifiedBazaarScreen(
            kind = BazaarScreenKind.MANAGE_ORDERS,
            title = "Co-op Bazaar Orders",
            containerId = 10,
            containerSlotCount = 36,
            viewMode = BazaarViewMode.ADVANCED,
            viewModeToggleSlot = null,
            settingsSlot = null,
            searchSlot = null,
            manageOrdersSlot = null,
            goBackSlot = null,
            nextPageSlot = null,
            claimAllCoinsSlot = 32,
            claimAllCoinsHasCoins = false,
            confirmUnitPrice = null,
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = null,
            hasCooldownWarning = false,
            warningCountdownActive = false,
            warningReadyToConfirm = false,
            activeOrders = listOf(giantCopperSell),
            itemName = null,
            slots = emptyList(),
            isManageOrdersLoaded = true,
        )

        // First tick skips cancel due to 25 > 9 free slots and sends a WARN notification.
        assertEquals(AutomationAction.None, engine.tick(manage, false))
        assertEquals(1, notifications.count { it.first == "WARN" && it.second.contains("free inventory space") })

        // Within 5m throttle, no duplicate inventory notification is emitted.
        nowMs += 65_000L
        engine.tick(manage.copy(containerId = 11), false)
        assertEquals(1, notifications.count { it.first == "WARN" && it.second.contains("free inventory space") })

        // After 5m, throttle allows reminder notification.
        nowMs += 305_000L
        engine.tick(manage.copy(containerId = 12), false)
        assertEquals(2, notifications.count { it.first == "WARN" && it.second.contains("free inventory space") })

        // MaxOrdersReached(14) while configured TIER_2 (28 slots) emits a one-time Tax Tier mismatch WARN.
        engine.onChatMessage("[Bazaar] You reached your maximum of 14 Bazaar orders!")
        engine.onChatMessage("[Bazaar] You reached your maximum of 14 Bazaar orders!")
        val tierWarnings = notifications.filter { it.first == "WARN" && it.second.contains("Tax Tier") }
        assertEquals(1, tierWarnings.size, "Expected exactly one Tax Tier mismatch warning, got $tierWarnings")
        assertTrue(tierWarnings[0].second.contains("14") && tierWarnings[0].second.contains("28"))
    }

    @Test
    fun `78 repeated missing-in-Manage-Orders SELL rollbacks apply exponential backoff, late setup resets count, MaxOrdersReached stays flat 2m, and Finish Selling never freezes`() {
        var nowMs = 1_700_000_000_000L
        val notifications = ArrayList<Pair<String, String>>()
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            stuckTimeoutMs = 600_000L,
            thinkPauseEnabledProvider = { false },
            taxTierProvider = { BazaarTaxTier.NONE },
            heldSellItemProvider = { "Refined Diamond" },
            inventoryItemCountProvider = { 12 },
            onNotification = { level, msg -> notifications.add(level to msg) },
        )
        engine.startAutoFlipPortfolio { emptyList() }

        val confirmSell = ClassifiedBazaarScreen(
            kind = BazaarScreenKind.CONFIRM_SELL_OFFER,
            title = "Confirm Sell Offer",
            containerId = 50,
            containerSlotCount = 27,
            viewMode = BazaarViewMode.ADVANCED,
            viewModeToggleSlot = null,
            settingsSlot = null,
            searchSlot = null,
            manageOrdersSlot = null,
            goBackSlot = 22,
            nextPageSlot = null,
            claimAllCoinsSlot = null,
            claimAllCoinsHasCoins = false,
            confirmUnitPrice = 975_000.0,
            confirmQuantity = 12,
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = null,
            hasCooldownWarning = false,
            warningCountdownActive = false,
            warningReadyToConfirm = false,
            activeOrders = emptyList(),
            itemName = "Refined Diamond",
            slots = emptyList(),
            isManageOrdersLoaded = true,
        )
        val emptyManage = ClassifiedBazaarScreen(
            kind = BazaarScreenKind.MANAGE_ORDERS,
            title = "Co-op Bazaar Orders",
            containerId = 51,
            containerSlotCount = 36,
            viewMode = BazaarViewMode.ADVANCED,
            viewModeToggleSlot = null,
            settingsSlot = null,
            searchSlot = null,
            manageOrdersSlot = null,
            goBackSlot = null,
            nextPageSlot = null,
            claimAllCoinsSlot = 32,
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
            isManageOrdersLoaded = true,
        )

        fun triggerMissingSellRollback(cidOffset: Int) {
            val startAct = engine.tick(emptyManage.copy(containerId = 60 + cidOffset), false)
            nowMs += 50L
            val click = engine.tick(confirmSell.copy(containerId = 70 + cidOffset), false)
            assertTrue(
                click is AutomationAction.ClickSlot && click.slotIndex == 13,
                "Expected Confirm Sell click (cidOffset=$cidOffset, startAct=$startAct, status=${engine.status()}), got $click",
            )
            // Screen closes without SellOfferSetup chat -> enters tickVerifyPendingSubmit
            nowMs += 50L
            engine.tick(null, false)
            // First Manage Orders observation starts MISSING_VERIFY_SETTLE_MS timer
            nowMs += 50L
            engine.tick(emptyManage.copy(containerId = 80 + cidOffset), false)
            // Past settle window -> rolls back and increments per-item backoff
            nowMs += 4_500L
            engine.tick(emptyManage.copy(containerId = 81 + cidOffset), false)
        }

        // First verify MaxOrdersReached stays flat 2m and does NOT escalate item failure count.
        engine.tick(emptyManage.copy(containerId = 55), false)
        nowMs += 50L
        assertTrue(engine.tick(confirmSell.copy(containerId = 56), false) is AutomationAction.ClickSlot)
        engine.onChatMessage("[Bazaar] You reached your maximum of 14 Bazaar orders!")
        engine.observeManageOrdersScreen(emptyManage.copy(containerId = 57))
        nowMs += 125_000L // past flat 2m

        // Rollback #1 (missing in Manage Orders) -> suppressed 2m (120s)
        triggerMissingSellRollback(0)
        assertEquals(0, notifications.count { it.second.contains("Repeated SELL rollback") })
        nowMs += 110_000L // still suppressed at 1m50s
        assertEquals(AutomationAction.None, engine.tick(emptyManage.copy(containerId = 85), false))
        nowMs += 15_000L // past 2m -> retries!

        // Rollback #2 -> suppressed 5m (300s)
        triggerMissingSellRollback(10)
        assertEquals(0, notifications.count { it.second.contains("Repeated SELL rollback") })
        nowMs += 200_000L // 3m20s > old flat 2m -> MUST still be suppressed!
        assertEquals(AutomationAction.None, engine.tick(emptyManage.copy(containerId = 95), false))
        nowMs += 110_000L // past 5m -> retries!

        // Rollback #3 -> suppressed 15m (900s) + emits WARN notification!
        triggerMissingSellRollback(20)
        val repeatedWarns = notifications.filter { it.first == "WARN" && it.second.contains("Repeated SELL rollback") }
        assertEquals(1, repeatedWarns.size, "Expected WARN on 3rd consecutive SELL rollback, got $notifications")
        assertTrue(repeatedWarns[0].second.contains("15m"))

        // Late SellOfferSetup restores order and resets consecutive rollback count back to 0!
        nowMs += 1_000L
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 12x Refined Diamond for 11,700,000 coins.")
        // Advance past RECENT_PLACEMENT_GRACE_MS (30s) and observe empty Manage Orders so the restored SELL clears
        nowMs += 35_000L
        engine.observeManageOrdersScreen(emptyManage.copy(containerId = 110))
        nowMs += 6_000L
        engine.observeManageOrdersScreen(emptyManage.copy(containerId = 111))
        // Triggering a fresh missing rollback after reset starts back at 2m (not 30m, and NO 2nd repeated-rollback WARN!)
        triggerMissingSellRollback(40)
        assertEquals(1, notifications.count { it.second.contains("Repeated SELL rollback") }, "Late setup must reset rollback count")

        // Finish Selling (SELL_THEM_OFF) with Refined Diamond on rollback backoff MUST still claim filled coins (never freeze)!
        engine.startSellThemOff()
        nowMs += 4_000L
        triggerMissingSellRollback(60) // puts Refined Diamond on rollback backoff while inside SELL_THEM_OFF
        val manageWithClaimableCoins = emptyManage.copy(containerId = 140, claimAllCoinsHasCoins = true)
        nowMs += 31_000L // past capped 30s sleep (well inside 2m..30m suppression!)
        val claimAct = engine.tick(manageWithClaimableCoins, false)
        assertTrue(
            claimAct is AutomationAction.ClickSlot && claimAct.slotIndex == 32,
            "SELL_THEM_OFF must still claim coins while another item is on rollback backoff, got $claimAct",
        )
    }

    @Test
    fun `78 v17 to v18 migration relaxes default saved LARGE_PURSE minEstimatedProfitPerHour while preserving custom edits`() {
        assertEquals(18, AppConfig.CURRENT_SCHEMA_VERSION)
        val oldV17Json = """
            {
              "schemaVersion": 17,
              "filters": {
                "activePreset": "LARGE_PURSE",
                "minMarginPercent": 1.0,
                "minMarginCoins": 2500.0,
                "minEstimatedProfitPerHour": 1000000.0,
                "presets": {
                  "LARGE_PURSE": {
                    "minMarginCoins": 2500.0,
                    "minMarginPercent": 1.0,
                    "minHourlyVolume": 30.0,
                    "minEstimatedProfitPerHour": 1000000.0,
                    "estimatedFillShare": 0.2,
                    "maxSpreadRatio": 1.45,
                    "excludeManipulatedFlips": true,
                    "maxActiveOrders": 11,
                    "outbidRelistCooldownSec": 45,
                    "budgetFractionOfPurse": 0.25,
                    "flipStyle": "ACTIVE",
                    "maxOrderBudgetCoins": 250000000.0,
                    "dynamicSlotScalingEnabled": true
                  }
                }
              }
            }
        """.trimIndent()
        val (migrated, warnings) = com.bazaarflipper.config.storage.ConfigStore.decodeResilient(oldV17Json, "v17-lp.json")
        assertEquals(18, migrated.schemaVersion)
        assertEquals(500_000.0, migrated.filters.minEstimatedProfitPerHour, 1e-6)
        assertEquals(500_000.0, migrated.filters.presets["LARGE_PURSE"]!!.minEstimatedProfitPerHour, 1e-6)
        assertEquals(1.0, migrated.filters.minMarginPercent, 1e-6)
        assertTrue(warnings.any { it.contains("v17->v18") })

        // Custom user override (e.g. 750k/hr) must NOT be clobbered by migration.
        val customV17Json = oldV17Json.replace(""""minEstimatedProfitPerHour": 1000000.0""", """"minEstimatedProfitPerHour": 750000.0""")
        val (customMigrated, _) = com.bazaarflipper.config.storage.ConfigStore.decodeResilient(customV17Json, "v17-custom.json")
        assertEquals(750_000.0, customMigrated.filters.minEstimatedProfitPerHour, 1e-6)
        assertEquals(750_000.0, customMigrated.filters.presets["LARGE_PURSE"]!!.minEstimatedProfitPerHour, 1e-6)
    }

    @Test
    fun `78 FlipScorer and LARGE_PURSE optimize 1_5B purse sizing, reject dust flips, and favor high-margin efficiency`() {
        // LARGE_PURSE keeps 1.0% min margin (letting marginEfficiencyFactor rank <1.2% vs >=2%) and 500k/hr floor to avoid candidate starvation.
        val largePurseApp = FlipPresets.applyPreset(AppConfig(), FilterPreset.LARGE_PURSE)
        assertEquals(1.0, largePurseApp.filters.minMarginPercent, 1e-6)
        assertEquals(2_500.0, largePurseApp.filters.minMarginCoins, 1e-6)
        assertEquals(500_000.0, largePurseApp.filters.minEstimatedProfitPerHour, 1e-6)

        val baseCfg = ModConfig(
            bazaarFlipperUpgrade = BazaarTaxTier.NONE,
            flipStyle = FlipStyle.ACTIVE,
            maxOrderBudgetCoins = 250_000_000.0,
            budgetFractionOfPurse = 0.25,
            maxSingleItemPursePercent = 25.0,
            minMarginCoins = 100.0,
            minMarginPercent = 0.5,
            minHourlyVolume = 30.0,
            minEstimatedProfitPerHour = 50_000.0,
            minEstimatedTotalProfitCoins = 0.0, // auto-scale enabled
            requireVerifiedBazaarCatalog = false,
            excludeGardenMutations = false,
        )

        // 1. On a 1.5B purse, a small order making ~100k total profit is rejected by the 150k auto-scale floor,
        //    whereas on a 100M purse (auto-scale floor 50k) it still passes!
        val dustQuote = BazaarQuote(
            itemId = "HEAVY_PEARL",
            displayName = "Heavy Pearl",
            buyOrderPrice = 100_000.0,
            sellOfferPrice = 108_000.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            buyVolumePerHour = 240.0,
            sellVolumePerHour = 240.0,
            topBuyLevelOrders = 1,
            topSellLevelOrders = 1,
            topBuyLevelUnits = 5L,
            topSellLevelUnits = 5L,
        )
        assertNotNull(
            FlipScorer.evaluateQuote(dustQuote, baseCfg, livePurse = 100_000_000.0, freeInventorySlots = 30),
            "100M purse should still accept ~100k order profit",
        )
        assertNull(
            FlipScorer.evaluateQuote(dustQuote, baseCfg, livePurse = 1_500_000_000.0, freeInventorySlots = 30),
            "1.5B purse should reject ~100k dust orders below 150k auto-scale floor",
        )

        // 2. High-ticket liquid item (>= 500k/u) scales up ~1.5x larger on a 1.5B purse than on a 100M purse.
        val mithrilPlateQuote = BazaarQuote(
            itemId = "MITHRIL_PLATE",
            displayName = "Mithril Plate",
            buyOrderPrice = 9_600_000.0,
            sellOfferPrice = 10_100_000.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            buyVolumePerHour = 60.0,
            sellVolumePerHour = 60.0,
            topBuyLevelOrders = 1,
            topSellLevelOrders = 1,
            topBuyLevelUnits = 2L,
            topSellLevelUnits = 2L,
        )
        val cand100M = FlipScorer.evaluateQuote(mithrilPlateQuote, baseCfg, livePurse = 100_000_000.0, freeInventorySlots = 30)!!
        val cand1500M = FlipScorer.evaluateQuote(mithrilPlateQuote, baseCfg, livePurse = 1_500_000_000.0, freeInventorySlots = 30)!!
        assertTrue(
            cand1500M.recommendedQuantity > cand100M.recommendedQuantity,
            "1.5B purse should size high-ticket Mithril Plate larger (${cand1500M.recommendedQuantity}) than 100M (${cand100M.recommendedQuantity})",
        )

        // 3. Daily-limit margin efficiency on 1.5B purse: strong >=2% margin flip outranks an equal-profit/hr thin 0.8% volume burner.
        val thinBurner = BazaarQuote(
            itemId = "THIN_BURNER",
            displayName = "Thin Burner",
            buyOrderPrice = 10_000_000.0,
            sellOfferPrice = 10_210_000.0, // ~0.82% net ROI after 1.25% tax
            buyOrderCount = 5,
            sellOrderCount = 5,
            buyVolumePerHour = 300.0,
            sellVolumePerHour = 300.0,
            topBuyLevelOrders = 1,
            topSellLevelOrders = 1,
            topBuyLevelUnits = 5L,
            topSellLevelUnits = 5L,
        )
        val strongMargin = BazaarQuote(
            itemId = "STRONG_MARGIN",
            displayName = "Strong Margin",
            buyOrderPrice = 3_333_333.0,
            sellOfferPrice = 3_460_000.0, // ~2.5% net ROI after 1.25% tax, similar profit/unit & profit/hr
            buyOrderCount = 5,
            sellOrderCount = 5,
            buyVolumePerHour = 300.0,
            sellVolumePerHour = 300.0,
            topBuyLevelOrders = 1,
            topSellLevelOrders = 1,
            topBuyLevelUnits = 5L,
            topSellLevelUnits = 5L,
        )
        val scoredThin = FlipScorer.evaluateQuote(thinBurner, baseCfg, livePurse = 1_500_000_000.0, freeInventorySlots = 30)!!
        val scoredStrong = FlipScorer.evaluateQuote(strongMargin, baseCfg, livePurse = 1_500_000_000.0, freeInventorySlots = 30)!!
        assertTrue(
            scoredStrong.score > scoredThin.score,
            "On 1.5B purse, strong >=2% margin flip (${scoredStrong.score}) must outrank thin <1.2% volume burner (${scoredThin.score})",
        )
        assertTrue(scoredThin.scoreFormulaSummary.contains("eff=0.72"), "Expected eff=0.72 in ${scoredThin.scoreFormulaSummary}")
        assertTrue(scoredStrong.scoreFormulaSummary.contains("eff=1.15"), "Expected eff=1.15 in ${scoredStrong.scoreFormulaSummary}")
    }
}
