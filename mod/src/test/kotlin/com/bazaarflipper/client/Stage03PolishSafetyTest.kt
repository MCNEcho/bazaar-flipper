package com.bazaarflipper.client

import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.engine.UnstackableItems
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

class Stage03PolishSafetyTest {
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
    fun `vanillaChatText strips section codes, control characters, and DEL`() {
        val dirty = "§6§lEnchanted\u0000 Wheat\u0007\n\t§a!\u007F"
        assertEquals("Enchanted Wheat!", TextSanitizer.vanillaChatText(dirty))
    }

    @Test
    fun `ScoreboardPurseReader parses Purse and Piggy lines with color codes and commas`() {
        assertEquals(
            12_345_678.9,
            ScoreboardPurseReader.parsePurseFromLines(listOf("§eSKYBLOCK", "§fPurse: §612,345,678.9", "Bits: 100"))!!,
            1e-9,
        )
        assertEquals(
            2_500_000.0,
            ScoreboardPurseReader.parsePurseFromLines(listOf("Piggy: 2,500,000"))!!,
            1e-9,
        )
        assertNull(ScoreboardPurseReader.parsePurseFromLines(listOf("SKYBLOCK", "Bits: 500")))
    }

    @Test
    fun `UnstackableItems caps quantity to free main inventory slots`() {
        assertTrue(UnstackableItems.isUnstackableItem("Absorb 1", mcItemId = "minecraft:enchanted_book"))
        assertTrue(UnstackableItems.isUnstackableItem("Pyroclasm 6"))
        assertTrue(UnstackableItems.isUnstackableItem("Recombobulator 3000", itemId = "RECOMBOBULATOR_3000"))
        assertFalse(UnstackableItems.isUnstackableItem("Enchanted Wheat"))
        assertFalse(UnstackableItems.isUnstackableItem("Super Compactor 3000"))

        assertEquals(4, UnstackableItems.capQuantityForInventory(10, freeSlots = 4, unstackable = true))
        assertEquals(0, UnstackableItems.capQuantityForInventory(10, freeSlots = 0, unstackable = true))
        assertEquals(36, UnstackableItems.capQuantityForInventory(100, freeSlots = 50, unstackable = true))
        assertEquals(1000, UnstackableItems.capQuantityForInventory(1000, freeSlots = 1, unstackable = false))
    }

    @Test
    fun `requireLivePurseForAutoBuy pauses when purse unreadable and caps budget to purse`() {
        var purse: Double? = null
        val engine = BazaarAutomationEngine(
            maxOrderBudgetProvider = { 10_000_000.0 },
            livePurseProvider = { purse },
            requireLivePurseProvider = { true },
            maxSingleItemPursePercentProvider = { 100.0 },
        )

        val paused = engine.startBuyOrder("Enchanted Wheat", 10, 500.0)
        assertNotNull(paused)
        assertTrue(paused!!.contains("purse", ignoreCase = true))

        purse = 2_000.0
        val overPurse = engine.startBuyOrder("Enchanted Wheat", 10, 500.0)
        assertNotNull(overPurse)
        assertTrue(overPurse!!.contains("2000.0"))

        assertNull(engine.startBuyOrder("Enchanted Wheat", 2, 500.0))
    }

    @Test
    fun `bazaar_routes json loads all 1317 routes and supports DIRECT_COMMAND, MENU_TRAVERSAL, and SEARCH_SIGN`() {
        val routes = BazaarRouteIndex.defaultInstance()
        assertEquals(1_317, routes.size)
        assertEquals(listOf("Farming", "Wheat & Seeds", "Enchanted Wheat"), routes.routeFor("Enchanted Wheat"))
        assertEquals(listOf("Oddities", "Enchantments", "Normal Enc", "Absorb 1"), routes.routeFor("Absorb 1"))

        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val enchantsGroup = loadClassified("session-20261225-055051/139-oddities-enchantments.json")
        val farmingTab = loadClassified("session-20261225-055615/047-bazaar-farming.json")
        val wheatList = loadClassified("session-20261225-055615/069-farming-wheat-seeds.json")

        // Prefix match handles truncated menu title "Normal Enc" -> slot 12 "Normal Enchantments"
        val normalEncSlot = BazaarScreenClassifier.findNavigationSlot(enchantsGroup, "Normal Enc")
        assertNotNull(normalEncSlot)
        assertEquals(12, normalEncSlot!!.slotIndex)

        // DIRECT_COMMAND
        var nowMs = 1_000L
        val directEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            navigationModeProvider = { BazaarNavigationMode.DIRECT_COMMAND },
        )
        assertNull(directEngine.startBuyOrder("§6Enchanted Wheat", 10, null))
        val directCmd = directEngine.tick(null, false) as AutomationAction.SendCommand
        assertEquals("bz Enchanted Wheat", directCmd.command)

        // MENU_TRAVERSAL
        val menuEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            navigationModeProvider = { BazaarNavigationMode.MENU_TRAVERSAL },
            routeIndex = routes,
        )
        assertNull(menuEngine.startBuyOrder("Enchanted Wheat", 10, null))
        assertEquals("bz", (menuEngine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 200L
        val clickFarming = menuEngine.tick(mainAdv, false) as AutomationAction.ClickSlot
        assertEquals(0, clickFarming.slotIndex)
        nowMs += 200L
        val clickWheatGroup = menuEngine.tick(farmingTab, false) as AutomationAction.ClickSlot
        assertEquals(11, clickWheatGroup.slotIndex)
        nowMs += 200L
        val clickProduct = menuEngine.tick(wheatList, false) as AutomationAction.ClickSlot
        assertEquals(12, clickProduct.slotIndex)

        // SEARCH_SIGN fallback when item has no route
        val searchFallback = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            navigationModeProvider = { BazaarNavigationMode.MENU_TRAVERSAL },
            routeIndex = BazaarRouteIndex(emptyMap()),
            requireVerifiedBazaarCatalogProvider = { false },
        )
        assertNull(searchFallback.startBuyOrder("Unmapped Test Item", 1, null))
        assertEquals("bz", (searchFallback.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 200L
        assertEquals(45, (searchFallback.tick(mainAdv, false) as AutomationAction.ClickSlot).slotIndex)
    }

    @Test
    fun `confirm price tolerance failsafe passes within 10 percent and aborts beyond 10 percent on buy and sell`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
        val confirmSell = loadClassified("session-20261225-055812/048-confirm-sell-offer.json").copy(hasCooldownWarning = false)
        assertNotNull(confirmBuy.confirmUnitPrice)
        assertNotNull(confirmSell.confirmUnitPrice)

        val buyPrice = confirmBuy.confirmUnitPrice!!
        val sellPrice = confirmSell.confirmUnitPrice!!

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            confirmTolerancePercentProvider = { 10.0 },
        )

        // Buy within ±10% passes
        assertNull(engine.startBuyOrder("Wheat", 10, buyPrice * 1.05))
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)

        // Buy >10% deviation aborts & closes screen (use distinct item because Wheat BUY is now optimistically active)
        nowMs += 200L
        assertNull(engine.startBuyOrder("Carrot", 10, buyPrice * 1.25))
        val buyAbort = engine.tick(confirmBuy, false) as AutomationAction.Aborted
        assertTrue(buyAbort.closeScreen)
        assertTrue(buyAbort.reason.contains("Confirm price failsafe"))

        // Sell within ±10% passes
        nowMs += 200L
        assertNull(engine.startSellOffer("Enchanted Carrot", sellPrice * 0.95))
        assertEquals(13, (engine.tick(confirmSell, false) as AutomationAction.ClickSlot).slotIndex)

        // Sell >10% deviation aborts & closes screen
        nowMs += 200L
        assertNull(engine.startSellOffer("Enchanted Carrot", sellPrice * 0.70))
        val sellAbort = engine.tick(confirmSell, false) as AutomationAction.Aborted
        assertTrue(sellAbort.closeScreen)
        assertTrue(sellAbort.reason.contains("Confirm price failsafe"))
    }

    @Test
    fun `order tracker enforces 20s outbid cooldown, 5m stale protection, partial-fill collect-then-cancel, and 30s cancel suppression`() {
        var nowMs = 1_000_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })
        val entry = ActiveOrderEntry(
            slotIndex = 20,
            side = "BUY",
            itemName = "Wheat",
            orderAmount = 640,
            filledAmount = 100,
            pricePerUnit = 0.7,
            isFilled = false,
            rawTitle = "BUY Wheat",
            lore = emptyList(),
        )
        tracker.recordOrderPlaced("BUY", "Wheat", 0.7, 640, nowMs)

        // Protected under 20s outbid cooldown even when outbid
        nowMs += 19_000L
        assertNull(tracker.shouldCancel(entry, marketTopPrice = 1.5, nowMs = nowMs))

        // Not outbid: still protected under 5-minute stale threshold
        nowMs += 2_000L // 21s elapsed
        assertNull(tracker.shouldCancel(entry, marketTopPrice = 0.7, nowMs = nowMs))

        // After 20s: outbid triggers fast cancel/relist (decoupled from 300s stale!)
        assertEquals(CancelDecision.OUTBID, tracker.shouldCancel(entry, marketTopPrice = 1.5, nowMs = nowMs))

        // Non-outbid triggers STALE once >= 300s elapsed
        assertEquals(CancelDecision.STALE, tracker.shouldCancel(entry, marketTopPrice = 0.7, nowMs = nowMs + 280_000L))
        nowMs += 280_000L

        // Partial-fill collect-then-cancel + 30s cancel suppression in automation engine
        val ordersScreen = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").let { s ->
            s.copy(activeOrders = listOf(entry))
        }
        val orderOptionsPartial = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = 14,
            orderOptionCancelSlot = 11,
        )
        val orderOptionsClean = orderOptionsPartial.copy(orderOptionCollectSlot = null)

        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            minOrderAgeBeforeCancelSecProvider = { 300L },
            cancelSuppressSecProvider = { 30L },
            marketTopPriceProvider = { _, _ -> 1.5 },
            orderTracker = tracker,
        )

        engine.startManageOrders()
        val openOpts = engine.tick(ordersScreen, false) as AutomationAction.ClickSlot
        assertEquals(20, openOpts.slotIndex)

        nowMs += 200L
        val collectFirst = engine.tick(orderOptionsPartial, false) as AutomationAction.ClickSlot
        assertEquals(14, collectFirst.slotIndex)

        nowMs += 1_200L
        val cancelAfterCollect = engine.tick(orderOptionsClean, false) as AutomationAction.ClickSlot
        assertEquals(11, cancelAfterCollect.slotIndex)
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 10.0 coins from cancelling Buy Order!")

        // Cancelled order is suppressed for 30s
        assertTrue(tracker.isSuppressed("BUY", "Wheat", nowMs))
        nowMs += 29_000L
        assertTrue(tracker.isSuppressed("BUY", "Wheat", nowMs))
        nowMs += 2_000L
        assertFalse(tracker.isSuppressed("BUY", "Wheat", nowMs))
    }
}
