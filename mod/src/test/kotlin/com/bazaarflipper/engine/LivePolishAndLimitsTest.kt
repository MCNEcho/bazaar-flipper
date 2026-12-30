package com.bazaarflipper.engine

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.definitions.SettingCategory
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterPreset
import com.bazaarflipper.profit.RealizedProfitLedger
import com.bazaarflipper.ui.screens.SettingsSession
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class LivePolishAndLimitsTest {
    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") {
            return Paths.get(resource.toURI())
        }
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen {
        val dump = ScreenCaptureCodec.fromJson(
            Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8)
        )
        return BazaarScreenClassifier.classify(dump)
    }

    @Test
    fun `Plug-and-play profit presets configure full trading profile and cap slots by BazaarTaxTier`() {
        val base = AppConfig(
            general = AppConfig().general.copy(bazaarFlipperUpgrade = BazaarTaxTier.NONE),
        )
        val highTicket = FlipPresets.applyPreset(base, FilterPreset.HIGH_MARGIN)
        assertEquals(FilterPreset.HIGH_MARGIN, highTicket.filters.activePreset)
        assertEquals(5_000.0, highTicket.filters.minMarginCoins, 1e-9)
        assertEquals(2.0, highTicket.filters.minMarginPercent, 1e-9)
        assertEquals(15.0, highTicket.filters.minHourlyVolume, 1e-9)
        assertEquals(350_000.0, highTicket.filters.minEstimatedProfitPerHour, 1e-9)
        assertEquals(6, highTicket.orders.maxActiveOrders)
        assertEquals(60L, highTicket.orders.outbidRelistCooldownSec)
        assertEquals(0.25, highTicket.filters.budgetFractionOfPurse, 1e-9)
        assertTrue(highTicket.filters.excludeManipulatedFlips)

        val fast = FlipPresets.applyPreset(base, FilterPreset.HIGH_VOLUME)
        assertEquals(10, fast.orders.maxActiveOrders)
        assertEquals(150.0, fast.filters.minHourlyVolume, 1e-9)
        assertEquals(35L, fast.orders.outbidRelistCooldownSec)

        // Custom preset preserves user's numbers untouched
        val custom = FlipPresets.applyPreset(highTicket, FilterPreset.CUSTOM)
        assertEquals(FilterPreset.CUSTOM, custom.filters.activePreset)
        assertEquals(5_000.0, custom.filters.minMarginCoins, 1e-9)
        assertEquals(6, custom.orders.maxActiveOrders)
    }

    @Test
    fun `default claim-to-sell left-clicks filled BUY, clicks player inventory slot, then Create Sell Offer to Confirm`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val itemDetail = loadClassified("session-20261225-055812/031-wheat-seeds-enchanted-wheat.json")
        val sellPrice = loadClassified("session-20261225-055812/047-at-what-price-are-you-selling.json")
        val confirmSell = loadClassified("session-20261225-055812/048-confirm-sell-offer.json").copy(hasCooldownWarning = false)

        val filledBuy = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Enchanted Wheat",
            orderAmount = 10,
            filledAmount = 10,
            pricePerUnit = 400.0,
            isFilled = true,
            rawTitle = "BUY Enchanted Wheat",
            lore = listOf("Filled: 10/10 100%!", "You have 10 items to claim!"),
            hasClaimable = true,
        )
        val invWheat = CapturedSlot(
            slotIndex = 60,
            containerSlot = 24,
            inPlayerInventory = true,
            itemId = "minecraft:hay_block",
            count = 10,
            displayName = "Enchanted Wheat",
            lore = emptyList(),
        )

        val ledger = RealizedProfitLedger(clockMs = { 10_000L })
        var nowMs = 1_000L
        var invCount = 0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            inventoryItemCountProvider = { name -> if (name == "Enchanted Wheat") invCount else 0 },
            onTradeVolumeRecorded = { ledger.recordTradeVolume(it, nowMs) },
            onOrderClaimed = { side, name, qty, totalCoins, unitPrice ->
                if (side == "BUY") ledger.recordBuyFillWithTotalCoins(name, qty, totalCoins, nowMs, countDailyVolume = false)
                else ledger.recordSellFillNetProceeds(name, qty, totalCoins, unitPrice, 0.0125, nowMs, countDailyVolume = false)
            },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)

        // Left-click (button=0) claims filled BUY directly!
        nowMs += 100L
        val claimClick = engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false) as AutomationAction.ClickSlot
        assertEquals(19, claimClick.slotIndex)
        assertEquals(0, claimClick.button)
        assertFalse(claimClick.shift)

        // Items arrive in inventory + [Bazaar] Claimed chat arrives -> clicks Go Back (30) to Bazaar!
        invCount = 10
        engine.onChatMessage("[Bazaar] Claimed 10x Enchanted Wheat worth 4,000.0 coins bought for 400.0 each!")
        nowMs += 1_200L
        val goBack = engine.tick(ordersBase.copy(activeOrders = emptyList(), playerInventorySlots = emptyList()), false) as AutomationAction.ClickSlot
        assertEquals(30, goBack.slotIndex)

        // On MAIN_CATEGORY with Enchanted Wheat in player inventory -> clicks inventory slot 60 directly!
        nowMs += 100L
        val invClick = engine.tick(mainAdv.copy(playerInventorySlots = listOf(invWheat)), false) as AutomationAction.ClickSlot
        assertEquals(60, invClick.slotIndex)
        assertEquals(0, invClick.button)

        // ITEM_DETAIL -> Create Sell Offer (16, button=0) -> Best Offer -0.1 (12) -> Confirm (13)!
        nowMs += 100L
        val createSell = engine.tick(itemDetail, false) as AutomationAction.ClickSlot
        assertEquals(16, createSell.slotIndex)
        assertEquals(0, createSell.button)

        nowMs += 100L
        assertEquals(12, (engine.tick(sellPrice, false) as AutomationAction.ClickSlot).slotIndex)

        nowMs += 100L
        assertEquals(13, (engine.tick(confirmSell, false) as AutomationAction.ClickSlot).slotIndex)
        assertTrue(ledger.dailyVolumeUsedCoins(nowMs) > 0.0)
    }

    @Test
    fun `15B daily limit blocks new buy orders while still allowing selling and claiming`() {
        val ledger = RealizedProfitLedger(clockMs = { 1_766_649_600_000L })
        ledger.recordTradeVolume(15_000_000_000.0)
        assertEquals(0.0, ledger.dailyLimitRemainingCoins(15_000_000_000.0), 1e-6)

        val engine = BazaarAutomationEngine(
            livePurseProvider = { 50_000_000.0 },
            dailyLimitRemainingProvider = { ledger.dailyLimitRemainingCoins(15_000_000_000.0) },
        )

        val buyBlocked = engine.startBuyOrder("Wheat", 10, 100.0)
        assertNotNull(buyBlocked)
        assertTrue(buyBlocked!!.contains("Daily Bazaar limit", ignoreCase = true))
        assertTrue(engine.status().dailyLimitPaused)

        // Selling held items MUST still be allowed!
        assertNull(engine.startSellOffer("Wheat"))
    }

    @Test
    fun `1-minute chat and confirm cooldowns back off for 62s without stuck abort and auto-resume`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json").copy(hasCooldownWarning = true)
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 10_000_000.0 },
        )

        assertNull(engine.startBuyOrder("Wheat", 10, confirmBuy.confirmUnitPrice!!))
        engine.onChatMessage("[Bazaar] Placing orders is on cooldown for up to 1 minute!")
        val st = engine.status()
        assertTrue(st.cooldownRemainingSec >= 60, "Expected >=60s cooldown, got ${st.cooldownRemainingSec}s")

        // Waiting 40s (past 15s stuckTimeoutMs) must NOT abort!
        nowMs += 40_000L
        assertEquals(AutomationAction.None, engine.tick(confirmBuy, false))
        assertTrue(engine.isRunning())
        assertTrue(engine.status().cooldownRemainingSec >= 20)

        // After 62s elapsed, engine auto-resumes cleanly!
        nowMs += 23_000L
        assertEquals(0, engine.status().cooldownRemainingSec)
        assertEquals(AutomationAction.None, engine.tick(confirmBuy, false)) // warning #1 (short backoff)
        nowMs += 3_500L
        assertEquals(AutomationAction.None, engine.tick(confirmBuy, false)) // warning #2 -> 62s backoff
        assertTrue(engine.status().cooldownRemainingSec >= 60)

        // Clearing warning resumes straight into Confirm click (13)!
        nowMs += 63_000L
        val click = engine.tick(confirmBuy.copy(hasCooldownWarning = false), false) as AutomationAction.ClickSlot
        assertEquals(13, click.slotIndex)
    }

    @Test
    fun `developerMode false hides advancedOnly specs while search still finds them`() {
        val simpleSession = SettingsSession(AppConfig())
        assertFalse(simpleSession.currentConfig.general.developerMode)

        val flipVisible = simpleSession.visibleSpecs(SettingCategory.FLIP_FINDER).map { it.id }
        assertFalse("filters.maxSpreadRatio" in flipVisible)
        assertFalse("filters.minMarginPercent" in flipVisible)
        assertTrue("filters.favoritesOnly" in flipVisible)
        assertTrue("filters.excludeGardenMutations" in flipVisible)

        // Search ALWAYS finds developer-only specs even when Developer Mode is off!
        val hits = simpleSession.search("spread ratio").map { it.id }
        assertTrue("filters.maxSpreadRatio" in hits)

        // Turning developerMode on reveals everything!
        val devSession = SettingsSession(AppConfig(general = AppConfig().general.copy(developerMode = true)))
        assertTrue("filters.maxSpreadRatio" in devSession.visibleSpecs(SettingCategory.FLIP_FINDER).map { it.id })
        assertTrue("filters.minMarginPercent" in devSession.visibleSpecs(SettingCategory.FLIP_FINDER).map { it.id })
        assertTrue(SettingRegistry.byId("general.developerMode") != null)
        assertEquals(FlipSpeed.NORMAL.actionDelayMs, simpleSession.currentConfig.effectiveActionDelayMs)
        assertEquals(FlipSpeed.NORMAL.actionDelayMs, devSession.currentConfig.effectiveActionDelayMs)
    }
}
