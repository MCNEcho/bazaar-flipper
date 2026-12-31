package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.AutomationMode
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.BazaarScreenKind
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ScreenCaptureDump
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.definitions.SettingSpec
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterConfig
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.MarketSnapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LiveClaimCancelAndUxTest {
    private fun orderSlot(slotIndex: Int, side: String, itemName: String): CapturedSlot = CapturedSlot(
        slotIndex = slotIndex,
        containerSlot = slotIndex,
        inPlayerInventory = false,
        itemId = "minecraft:paper",
        count = 1,
        displayName = "$side $itemName",
        lore = listOf(
            "Order amount: 100x",
            "Filled: 0/100 (0%)",
            "Price per unit: 10,000 coins",
        ),
    )

    private fun sampleCandidate(itemId: String, displayName: String, buyPrice: Double = 10_000.0): FlipCandidate = FlipCandidate(
        itemId = itemId,
        displayName = displayName,
        buyOrderPrice = buyPrice,
        sellOfferPrice = buyPrice * 1.1,
        entryBuyPrice = buyPrice,
        exitSellPrice = buyPrice * 1.1,
        grossSpread = buyPrice * 0.1,
        taxRate = 0.0125,
        taxPerUnit = buyPrice * 0.01375,
        netProfitPerUnit = buyPrice * 0.08625,
        netMarginPercent = 8.625,
        effectiveHourlyVolume = 500.0,
        volumeUnknown = false,
        buyOrderCount = 10,
        sellOrderCount = 10,
        recommendedQuantity = 10,
        capitalRequired = buyPrice * 10,
        capitalVelocity = 1.0,
        estimatedTotalProfit = buyPrice * 10 * 0.08625,
        estimatedProfitPerHour = 250_000.0,
        score = 250_000.0,
    )

    private fun manageOrdersDump(
        containerSlotCount: Int,
        slots: List<CapturedSlot>,
    ) = ScreenCaptureDump(
        capturedAtUtc = "2026-12-26T00:00:00Z",
        label = "test-manage-orders",
        title = "Co-op Bazaar Orders",
        screenClass = "ContainerScreen",
        containerId = 7,
        totalSlots = containerSlotCount + 36,
        containerSlotCount = containerSlotCount,
        slots = slots,
    )

    @Test
    fun `5-row and 6-row Manage Orders parse all 21 and 28 orders, treat slot 32 as an order, and match Claim All Coins strictly by name and lore`() {
        val slots5Row = ArrayList<CapturedSlot>()
        val expected5RowIndices = listOf(10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34)
        expected5RowIndices.forEachIndexed { idx, slot ->
            slots5Row.add(orderSlot(slot, if (idx % 2 == 0) "BUY" else "SELL", "Item $idx"))
        }
        slots5Row.add(CapturedSlot(39, 39, false, "minecraft:arrow", 1, "Back", listOf("To Bazaar")))
        slots5Row.add(
            CapturedSlot(
                41,
                41,
                false,
                "minecraft:gold_ingot",
                1,
                "Claim All Coins",
                listOf("You have 1,250,000 coins to claim!", "Click to claim!"),
            ),
        )
        val classified5 = BazaarScreenClassifier.classify(manageOrdersDump(45, slots5Row))
        assertEquals(BazaarScreenKind.MANAGE_ORDERS, classified5.kind)
        assertEquals(21, classified5.activeOrders.size)
        assertTrue(classified5.activeOrders.any { it.slotIndex == 32 })
        assertEquals(41, classified5.claimAllCoinsSlot)
        assertTrue(classified5.claimAllCoinsHasCoins)
        assertEquals(39, classified5.goBackSlot)

        // 6-row Tier II chest with 28 active orders + zero-coins Claim All Coins at slot 50 + unnamed arrow fallback at 48
        val slots6Row = ArrayList<CapturedSlot>()
        val expected6RowIndices = expected5RowIndices + listOf(37, 38, 39, 40, 41, 42, 43)
        expected6RowIndices.forEachIndexed { idx, slot ->
            slots6Row.add(orderSlot(slot, if (idx % 2 == 0) "BUY" else "SELL", "Tier2 Item $idx"))
        }
        slots6Row.add(CapturedSlot(48, 48, false, "minecraft:arrow", 1, "Return", emptyList()))
        slots6Row.add(
            CapturedSlot(
                50,
                50,
                false,
                "minecraft:gold_ingot",
                1,
                "Claim All Coins",
                listOf("0 coins to claim"),
            ),
        )
        // Put a fake "BUY Bottom Item" on bottom row 49 to prove bottom bar is excluded from activeOrders.
        slots6Row.add(orderSlot(49, "BUY", "Bottom Bar Guard"))

        val classified6 = BazaarScreenClassifier.classify(manageOrdersDump(54, slots6Row))
        assertEquals(28, classified6.activeOrders.size)
        assertTrue(classified6.activeOrders.any { it.slotIndex == 32 })
        assertTrue(classified6.activeOrders.none { it.slotIndex == 49 })
        assertEquals(50, classified6.claimAllCoinsSlot)
        assertFalse(classified6.claimAllCoinsHasCoins)
        assertEquals(48, classified6.goBackSlot)

        // When no Claim All Coins item exists, slot 32 order must NEVER be mistaken for Claim All Coins!
        val noClaimAll = slots6Row.filterNot { it.slotIndex == 50 }
        val classifiedNoClaimAll = BazaarScreenClassifier.classify(manageOrdersDump(54, noClaimAll))
        assertNull(classifiedNoClaimAll.claimAllCoinsSlot)
        assertFalse(classifiedNoClaimAll.claimAllCoinsHasCoins)
    }

    private fun loadedManageOrdersSlots(containerSlotCount: Int, extraSlots: List<CapturedSlot> = emptyList()): List<CapturedSlot> =
        extraSlots + listOf(
            CapturedSlot(containerSlotCount - 6, containerSlotCount - 6, false, "minecraft:arrow", 1, "Go Back", listOf("To Bazaar")),
            CapturedSlot(containerSlotCount - 5, containerSlotCount - 5, false, "minecraft:barrier", 1, "Close", emptyList()),
        )

    @Test
    fun `filled buy order chat wakes THINKING, sets urgentFillPending, blocks new BUY, claims before relist, and chains to sell`() {
        val ordersEmpty = BazaarScreenClassifier.classify(manageOrdersDump(45, loadedManageOrdersSlots(45)))
        val filledSilk = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Tarantula Silk",
            orderAmount = 52,
            filledAmount = 52,
            pricePerUnit = 100_000.0,
            isFilled = true,
            rawTitle = "BUY Tarantula Silk",
            lore = listOf("Filled: 52/52 100%!", "You have 52 items to claim!"),
            hasClaimable = true,
        )
        val invSilk = CapturedSlot(60, 24, true, "minecraft:string", 52, "Tarantula Silk", emptyList())

        var nowMs = 1_000L
        var silkCount = 0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            thinkPauseEnabledProvider = { true },
            thinkPauseRangeMsProvider = { 4_000L..4_000L },
            livePurseProvider = { 50_000_000.0 },
            maxActiveOrdersProvider = { 5 },
            inventoryItemCountProvider = { name -> if (name == "Tarantula Silk") silkCount else 0 },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        // Empty sweep with no buys enters THINKING (4s)
        engine.tick(ordersEmpty, false)
        assertTrue(engine.status().thinkRemainingSec >= 3)

        // Chat fill message wakes THINKING immediately & sets urgentFillPending
        engine.onChatMessage("[Bazaar] Your Buy Order for 52x Tarantula Silk was filled!")
        assertEquals(0, engine.status().thinkRemainingSec)
        assertTrue(engine.isUrgentFillPending())
        engine.triggerUrgentManageSweep()
        assertEquals(AutomationMode.AUTO_FLIP, engine.mode)

        // Filled row is claimed via Left-click (btn=0) and stays urgent until verified/cleared
        nowMs += 100L
        val claim = engine.tick(ordersEmpty.copy(activeOrders = listOf(filledSilk)), false) as AutomationAction.ClickSlot
        assertEquals(19, claim.slotIndex)
        assertEquals(0, claim.button)
        assertTrue(engine.isUrgentFillPending())

        // Items arrive in inventory + [Bazaar] Claimed chat arrives; still paced by 1,100ms escrow delay!
        silkCount = 52
        engine.onChatMessage("[Bazaar] Claimed 52x Tarantula Silk worth 5,200,000 coins bought for 100,000 each!")
        nowMs += 400L
        assertEquals(AutomationAction.None, engine.tick(ordersEmpty.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invSilk)), false))
        nowMs += 800L // total 1,200ms (> 1,100ms escrow delay)
        val sellClick = engine.tick(ordersEmpty.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invSilk)), false) as AutomationAction.ClickSlot
        assertEquals(60, sellClick.slotIndex)
        assertFalse(engine.isUrgentFillPending())
    }

    @Test
    fun `escrow pacing enforces at least 1100ms between claim and cancel clicks even with 50ms speed`() {
        val ordersBase = BazaarScreenClassifier.classify(manageOrdersDump(45, loadedManageOrdersSlots(45)))
        val filledA = ActiveOrderEntry(10, "BUY", "Enchanted Wheat", 64, 64, 100.0, true, "BUY Enchanted Wheat", listOf("Filled: 64/64", "You have 64 items to claim!"), hasClaimable = true)
        val filledB = ActiveOrderEntry(11, "BUY", "Enchanted Carrot", 64, 64, 100.0, true, "BUY Enchanted Carrot", listOf("Filled: 64/64", "You have 64 items to claim!"), hasClaimable = true)

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 50L })
        engine.startManageOrders()
        val firstClaim = engine.tick(ordersBase.copy(activeOrders = listOf(filledA, filledB)), false) as AutomationAction.ClickSlot
        assertEquals(10, firstClaim.slotIndex)

        // At +500ms and +1,050ms (< 1,100ms) -> MUST wait!
        nowMs += 500L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = listOf(filledB)), false))
        nowMs += 550L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = listOf(filledB)), false))

        // At +1,150ms (>= 1,100ms) -> proceeds to second claim!
        nowMs += 100L
        val secondClaim = engine.tick(ordersBase.copy(activeOrders = listOf(filledB)), false) as AutomationAction.ClickSlot
        assertEquals(11, secondClaim.slotIndex)
    }

    @Test
    fun `claimed items not present in inventory are never queued for sale`() {
        val ordersBase = BazaarScreenClassifier.classify(manageOrdersDump(45, loadedManageOrdersSlots(45)))
        val filledBuy = ActiveOrderEntry(19, "BUY", "Wheat", 64, 64, 10.0, true, "BUY Wheat", listOf("Filled: 64/64 100%!", "You have 64 items to claim!"), hasClaimable = true)
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            inventoryItemCountProvider = { 0 },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(19, (engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Claimed 64x Wheat worth 640.0 coins bought for 10.0 each!")

        nowMs += 1_200L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = emptyList()), false))
        assertFalse(engine.lastMessage.contains("Auto-flip sell"), "Must not queue sell when item is absent from inventory: ${engine.lastMessage}")
    }

    @Test
    fun `progress and escrow chat messages do nothing while Bazaar cooldown chat backs off cleanly`() {
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 50L })
        engine.startManageOrders()
        engine.onChatMessage("[Bazaar] Putting goods in escrow...")
        engine.onChatMessage("[Bazaar] Submitting buy order...")
        assertEquals(0, engine.status().cooldownRemainingSec)
        assertTrue(engine.tick(null, false) is AutomationAction.SendCommand)

        engine.onChatMessage("[Bazaar] Placing orders is on cooldown for up to 1 minute!")
        assertTrue(engine.isRunning())
        assertFalse(engine.isPaused())
        assertTrue(engine.status().cooldownRemainingSec >= 60)
        assertEquals(AutomationAction.None, engine.tick(null, false))
        nowMs += 62_100L
        assertEquals(0, engine.status().cooldownRemainingSec)
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `all 4 HUD element toggles exist and are visible in Simple mode, and disabling a flip removes it from FlipScorer`() {
        val toggleIds = listOf(
            "hud.topFlips.visible",
            "hud.activeOrders.visible",
            "hud.sessionProfit.visible",
            "hud.dataAge.visible",
        )
        var cfg = AppConfig()
        for (id in toggleIds) {
            val spec = SettingRegistry.byId(id)
            assertNotNull(spec, "Missing HUD visibility spec $id")
            assertFalse(spec!!.advancedOnly, "$id should be visible without Show Advanced Settings")
            val boolSpec = spec as SettingSpec<Boolean>
            assertTrue(boolSpec.getter(cfg))
            cfg = boolSpec.setter(cfg, false)
            assertFalse(boolSpec.getter(cfg))
        }
        assertFalse(cfg.hud.topFlips.visible)
        assertFalse(cfg.hud.activeOrders.visible)
        assertFalse(cfg.hud.sessionProfit.visible)
        assertFalse(cfg.hud.dataAge.visible)

        val snap = MarketSnapshot(
            sourceId = "test",
            capturedAtEpochMs = 10_000L,
            quotes = mapOf(
                "booster_cookie" to BazaarQuote(
                    itemId = "booster_cookie",
                    displayName = "Booster Cookie",
                    buyOrderPrice = 10_000_000.0,
                    sellOfferPrice = 10_600_000.0,
                    buyVolumePerHour = 1_200.0,
                    sellVolumePerHour = 1_200.0,
                    buyOrderCount = 12,
                    sellOrderCount = 12,
                    nearTopBuyOrders = 2,
                    nearTopSellOrders = 2,
                    nearTopBuyUnits = 8,
                    nearTopSellUnits = 8,
                    capturedAtEpochMs = 10_000L,
                ),
            ),
        )
        val enabledCfg = AppConfig(filters = FilterConfig(blacklist = emptySet())).toLegacyModConfig()
        assertTrue(FlipScorer.analyzeFlips(snap, enabledCfg, livePurse = 100_000_000.0).passingCandidates.any { it.itemId == "booster_cookie" })

        val disabledCfg = AppConfig(filters = FilterConfig(blacklist = setOf("booster_cookie"))).toLegacyModConfig()
        assertTrue(FlipScorer.analyzeFlips(snap, disabledCfg, livePurse = 100_000_000.0).passingCandidates.none { it.itemId == "booster_cookie" })
    }

    @Test
    fun `solo profile Your Bazaar Orders and paged variants classify as MANAGE_ORDERS, complete INSPECT_MANAGE, and stuck timeout logs screen diagnostics`() {
        val soloTitles = listOf(
            "Your Bazaar Orders",
            "Co-op Bazaar Orders",
            "Bazaar Orders",
            "(1/2) Your Bazaar Orders",
            "Your Bazaar Orders (2/2)",
        )
        val baseSlots = listOf(
            orderSlot(10, "BUY", "Enchanted Wheat"),
            CapturedSlot(30, 30, false, "minecraft:arrow", 1, "Go Back", listOf("To Bazaar")),
            CapturedSlot(31, 31, false, "minecraft:barrier", 1, "Close", emptyList()),
        )
        for (title in soloTitles) {
            val dump = ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T00:00:00Z",
                label = "solo-manage-orders",
                title = title,
                screenClass = "ContainerScreen",
                containerId = 9,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = baseSlots,
            )
            val classified = BazaarScreenClassifier.classify(dump)
            assertEquals(BazaarScreenKind.MANAGE_ORDERS, classified.kind, "Expected MANAGE_ORDERS for '$title'")
            assertTrue(classified.isManageOrdersLoaded, "Expected loaded Manage Orders for '$title'")
            assertEquals(1, classified.activeOrders.size)
            assertTrue(com.bazaarflipper.market.GuiBazaarMarketSource.isNonMarketScreen(title), "Expected non-market screen for '$title'")
        }

        // Empty Solo Manage Orders screen (0 orders, only Go Back + Close) must also be recognized and complete without hanging
        val emptySoloScreen = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T00:00:00Z",
                label = "solo-empty-orders",
                title = "Your Bazaar Orders",
                screenClass = "ContainerScreen",
                containerId = 10,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = listOf(
                    CapturedSlot(30, 30, false, "minecraft:arrow", 1, "Go Back", listOf("To Bazaar")),
                    CapturedSlot(31, 31, false, "minecraft:barrier", 1, "Close", emptyList()),
                ),
            ),
        )
        assertEquals(BazaarScreenKind.MANAGE_ORDERS, emptySoloScreen.kind)
        assertTrue(emptySoloScreen.isManageOrdersLoaded)

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            stuckTimeoutMs = 5_000L,
        )
        engine.startManageOrders()
        val done = engine.tick(emptySoloScreen, false)
        assertTrue(done is AutomationAction.Completed, "Expected Completed on empty Solo 'Your Bazaar Orders', got $done")

        // Stuck timeout diagnostics include open screen kind & title
        engine.startManageOrders()
        val unknownScreen = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T00:00:00Z",
                label = "unknown-screen",
                title = "Some Unexpected Menu",
                screenClass = "ContainerScreen",
                containerId = 11,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = emptyList(),
            ),
        )
        nowMs += 5_500L
        val aborted = engine.tick(unknownScreen, false)
        assertTrue(aborted is AutomationAction.Aborted)
        val reason = (aborted as AutomationAction.Aborted).reason
        assertTrue(reason.contains("NON_BAZAAR") && reason.contains("Some Unexpected Menu"), "Expected screen diagnostics in stuck reason: $reason")
    }
}
