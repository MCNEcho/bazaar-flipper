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
    fun `78 repeated SELL rollbacks apply exponential backoff and notify on 3rd consecutive failure`() {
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

        // Drive 3 consecutive SELL rollbacks via MaxOrdersReached on confirm.
        fun triggerOneSellRollback(cidOffset: Int) {
            // Tick empty manage orders -> initiates inventory sell for Refined Diamond
            engine.tick(emptyManage.copy(containerId = 60 + cidOffset), false)
            nowMs += 50L
            // Click confirm sell offer -> creates pendingSubmitVerification(side="SELL")
            val click = engine.tick(confirmSell.copy(containerId = 70 + cidOffset), false)
            assertTrue(click is AutomationAction.ClickSlot && click.slotIndex == 13, "Expected Confirm Sell click, got $click")
            // Server rejects -> triggers rollback with exponential backoff
            engine.onChatMessage("[Bazaar] You reached your maximum of 14 Bazaar orders!")
            // Clear serverOrderLimit gate via empty manage observation so backoff timing alone governs retry
            engine.observeManageOrdersScreen(emptyManage.copy(containerId = 80 + cidOffset))
        }

        // Rollback #1 -> suppressed 2m (120s)
        triggerOneSellRollback(0)
        assertEquals(0, notifications.count { it.second.contains("Repeated SELL rollback") })
        nowMs += 110_000L // still suppressed at 1m50s
        assertEquals(AutomationAction.None, engine.tick(emptyManage.copy(containerId = 81), false))
        nowMs += 15_000L // past 2m -> retries!

        // Rollback #2 -> suppressed 5m (300s)
        triggerOneSellRollback(10)
        assertEquals(0, notifications.count { it.second.contains("Repeated SELL rollback") })
        nowMs += 200_000L // 3m20s > old flat 2m, must STILL be suppressed!
        assertEquals(AutomationAction.None, engine.tick(emptyManage.copy(containerId = 91), false))
        nowMs += 110_000L // past 5m -> retries!

        // Rollback #3 -> suppressed 15m (900s) + emits WARN notification!
        triggerOneSellRollback(20)
        val repeatedWarns = notifications.filter { it.first == "WARN" && it.second.contains("Repeated SELL rollback") }
        assertEquals(1, repeatedWarns.size, "Expected WARN on 3rd consecutive SELL rollback, got $notifications")
        assertTrue(repeatedWarns[0].second.contains("15m"))
    }

    @Test
    fun `78 FlipScorer and LARGE_PURSE optimize 1_5B purse sizing, reject dust flips, and favor high-margin efficiency`() {
        // LARGE_PURSE defaults enforce 1.5% min margin and 5k min profit/item.
        val largePurseApp = FlipPresets.applyPreset(AppConfig(), FilterPreset.LARGE_PURSE)
        assertEquals(1.5, largePurseApp.filters.minMarginPercent, 1e-6)
        assertEquals(5_000.0, largePurseApp.filters.minMarginCoins, 1e-6)

        val baseCfg = ModConfig(
            bazaarFlipperUpgrade = BazaarTaxTier.NONE,
            flipStyle = FlipStyle.ACTIVE,
            maxOrderBudgetCoins = 250_000_000.0,
            budgetFractionOfPurse = 0.25,
            maxSingleItemPursePercent = 25.0,
            minMarginCoins = 100.0,
            minMarginPercent = 0.5,
            minHourlyVolume = 30.0,
            minEstimatedProfitPerHour = 100_000.0,
            minEstimatedTotalProfitCoins = 0.0, // auto-scale enabled
            requireVerifiedBazaarCatalog = false,
            excludeGardenMutations = false,
        )

        // 1. On a 1.5B purse, a tiny dust order making ~200k total profit is rejected by the raised 350k auto-scale floor,
        //    whereas on a 100M purse (auto-scale floor 50k) it still passes!
        val dustQuote = BazaarQuote(
            itemId = "HEAVY_PEARL",
            displayName = "Heavy Pearl",
            buyOrderPrice = 100_000.0,
            sellOfferPrice = 106_000.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            buyVolumePerHour = 300.0,
            sellVolumePerHour = 300.0, // 10m sell flow = 50 units -> ~233k profit
            topBuyLevelOrders = 1,
            topSellLevelOrders = 1,
            topBuyLevelUnits = 5L,
            topSellLevelUnits = 5L,
        )
        assertNotNull(
            FlipScorer.evaluateQuote(dustQuote, baseCfg, livePurse = 100_000_000.0, freeInventorySlots = 30),
            "100M purse should still accept ~200k order profit",
        )
        assertNull(
            FlipScorer.evaluateQuote(dustQuote, baseCfg, livePurse = 1_500_000_000.0, freeInventorySlots = 30),
            "1.5B purse should reject ~200k dust orders below 350k auto-scale floor",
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
