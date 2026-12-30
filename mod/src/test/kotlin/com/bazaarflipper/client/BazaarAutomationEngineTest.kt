package com.bazaarflipper.client

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile

class BazaarAutomationEngineTest {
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
    fun `classifier handles all 309 real fixtures without exceptions`() {
        val root = fixturesRoot()
        val files = Files.walk(root).use { stream ->
            stream.filter { it.isRegularFile() && it.extension == "json" }.toList()
        }
        assertEquals(309, files.size)
        val kinds = HashSet<BazaarScreenKind>()
        for (file in files) {
            val dump = ScreenCaptureCodec.fromJson(Files.readString(file, StandardCharsets.UTF_8))
            val classified = BazaarScreenClassifier.classify(dump)
            kinds.add(classified.kind)
        }
        assertTrue(BazaarScreenKind.MAIN_CATEGORY in kinds)
        assertTrue(BazaarScreenKind.PRODUCT_LIST in kinds)
        assertTrue(BazaarScreenKind.ITEM_DETAIL in kinds)
        assertTrue(BazaarScreenKind.SETTINGS in kinds)
        assertTrue(BazaarScreenKind.MANAGE_ORDERS in kinds)
        assertTrue(BazaarScreenKind.CONFIRM_WARNING in kinds)
        assertTrue(BazaarScreenKind.CONFIRM_BUY_ORDER in kinds)
        assertTrue(BazaarScreenKind.CONFIRM_SELL_OFFER in kinds)
    }

    @Test
    fun `detects Direct Mode and switches to Advanced Mode on Settings, product-list, and main category`() {
        val directSettings = loadClassified("session-20261225-055051/162-bazaar-settings.json")
        assertEquals(BazaarScreenKind.SETTINGS, directSettings.kind)
        assertEquals(BazaarViewMode.DIRECT, directSettings.viewMode)
        assertEquals(15, directSettings.viewModeToggleSlot)

        val directList = loadClassified("session-20261225-055051/006-farming-wheat-seeds.json")
        assertEquals(BazaarScreenKind.PRODUCT_LIST, directList.kind)
        assertEquals(BazaarViewMode.DIRECT, directList.viewMode)
        assertEquals(34, directList.viewModeToggleSlot)

        val advancedList = loadClassified("session-20261225-055615/069-farming-wheat-seeds.json")
        assertEquals(BazaarViewMode.ADVANCED, advancedList.viewMode)

        val directMain = loadClassified("session-20261225-055051/001-bazaar-combat.json")
        assertEquals(BazaarScreenKind.MAIN_CATEGORY, directMain.kind)
        assertEquals(BazaarViewMode.DIRECT, directMain.viewMode)
        assertEquals(52, directMain.settingsSlot)

        val advancedMain = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        assertEquals(BazaarViewMode.ADVANCED, advancedMain.viewMode)

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 100L })

        engine.startSwitchToAdvanced()
        val click34 = engine.tick(directList, signOpen = false) as AutomationAction.ClickSlot
        assertEquals(34, click34.slotIndex)
        nowMs += 150L
        val doneList = engine.tick(advancedList, signOpen = false)
        assertTrue(doneList is AutomationAction.Completed)

        engine.startSwitchToAdvanced()
        nowMs += 150L
        val clickSettings = engine.tick(directMain, signOpen = false) as AutomationAction.ClickSlot
        assertEquals(52, clickSettings.slotIndex)
        nowMs += 150L
        val clickToggle = engine.tick(directSettings, signOpen = false) as AutomationAction.ClickSlot
        assertEquals(15, clickToggle.slotIndex)
        nowMs += 150L
        val advancedSettings = directSettings.copy(viewMode = BazaarViewMode.ADVANCED)
        val clickBack = engine.tick(advancedSettings, signOpen = false) as AutomationAction.ClickSlot
        assertEquals(30, clickBack.slotIndex)
        nowMs += 150L
        assertTrue(engine.tick(advancedMain, signOpen = false) is AutomationAction.Completed)
    }

    @Test
    fun `executes Buy Order flow across real fixtures including sign inputs and budget check`() {
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val productListAdv = loadClassified("session-20261225-055615/069-farming-wheat-seeds.json")
        val itemDetail = loadClassified("session-20261225-055812/031-wheat-seeds-enchanted-wheat.json")
        val qtyScreen = loadClassified("session-20261225-055812/005-how-many-do-you-want.json")
        val priceScreen = loadClassified("session-20261225-055812/006-how-much-do-you-want-to-pay.json")
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            maxOrderBudgetProvider = { 100_000.0 },
        )

        val rejected = engine.startBuyOrder("Enchanted Wheat", 500, customUnitPrice = 500.0)
        assertTrue(rejected != null && rejected.contains("maxOrderBudgetCoins"))

        assertEquals(null, engine.startBuyOrder("Enchanted Wheat", 10, customUnitPrice = 435.3))
        val cmd = engine.tick(null, false) as AutomationAction.SendCommand
        assertEquals("bz", cmd.command)

        nowMs += 200L
        val search = engine.tick(mainAdv, false) as AutomationAction.ClickSlot
        assertEquals(45, search.slotIndex)

        nowMs += 200L
        val searchSign = engine.tick(null, true) as AutomationAction.TypeSignAndSubmit
        assertEquals("Enchanted Wheat", searchSign.text)

        nowMs += 200L
        val pickTile = engine.tick(productListAdv, false) as AutomationAction.ClickSlot
        assertEquals(12, pickTile.slotIndex)

        nowMs += 200L
        val createBuy = engine.tick(itemDetail, false) as AutomationAction.ClickSlot
        assertEquals(15, createBuy.slotIndex)

        nowMs += 200L
        val customQty = engine.tick(qtyScreen, false) as AutomationAction.ClickSlot
        assertEquals(16, customQty.slotIndex)

        nowMs += 200L
        val qtySign = engine.tick(null, true) as AutomationAction.TypeSignAndSubmit
        assertEquals("10", qtySign.text)

        nowMs += 200L
        val customPrice = engine.tick(priceScreen, false) as AutomationAction.ClickSlot
        assertEquals(16, customPrice.slotIndex)

        nowMs += 200L
        val priceSign = engine.tick(null, true) as AutomationAction.TypeSignAndSubmit
        assertEquals("435.3", priceSign.text)

        nowMs += 200L
        val confirm = engine.tick(confirmBuy.copy(confirmUnitPrice = 435.3), false) as AutomationAction.ClickSlot
        assertEquals(13, confirm.slotIndex)
        engine.onChatMessage("[Bazaar] Buy Order Setup! 10x Enchanted Wheat for 4,353 coins.")

        nowMs += 200L
        val done = engine.tick(null, false)
        assertTrue(done is AutomationAction.Completed)
        assertFalse(engine.isRunning())
    }

    @Test
    fun `executes Sell Offer flow and handles Confirm warning countdown without timing out`() {
        val itemDetail = loadClassified("session-20261225-055812/031-wheat-seeds-enchanted-wheat.json")
        val sellPrice = loadClassified("session-20261225-055812/047-at-what-price-are-you-selling.json")
        val confirmSell = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
        val warnStart = loadClassified("session-20261225-055615/060-confirm.json")
        val warnEmpty = loadClassified("session-20261225-055615/066-confirm.json")
        val warnReady = loadClassified("session-20261225-055615/067-confirm.json")

        assertTrue(warnStart.warningCountdownActive)
        assertFalse(warnStart.warningReadyToConfirm)
        assertTrue(warnReady.warningReadyToConfirm)

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            stuckTimeoutMs = 3_000L,
            cooldownBackoffMs = 1_500L,
        )
        assertEquals(null, engine.startSellOffer("Enchanted Wheat", customUnitPrice = null))

        val openSell = engine.tick(itemDetail, false) as AutomationAction.ClickSlot
        assertEquals(16, openSell.slotIndex)
        nowMs += 200L
        val bestMinus = engine.tick(sellPrice, false) as AutomationAction.ClickSlot
        assertEquals(12, bestMinus.slotIndex)
        val submitCooldown = confirmSell
        assertTrue(submitCooldown.hasCooldownWarning)
        nowMs += 200L
        assertEquals(AutomationAction.None, engine.tick(submitCooldown, false))

        // After cooldown expires on server, screen loses cooldown warning and submits slot 13
        nowMs += 1_600L
        val submit = engine.tick(confirmSell.copy(hasCooldownWarning = false), false) as AutomationAction.ClickSlot
        assertEquals(13, submit.slotIndex)

        // Wait > stuckTimeoutMs across 5s countdown without aborting!
        repeat(6) {
            nowMs += 1_000L
            assertEquals(AutomationAction.None, engine.tick(warnStart, false))
        }
        nowMs += 500L
        assertEquals(AutomationAction.None, engine.tick(warnEmpty, false))

        nowMs += 500L
        val clickConfirm = engine.tick(warnReady, false) as AutomationAction.ClickSlot
        assertEquals(13, clickConfirm.slotIndex)
        engine.onChatMessage("[Bazaar] Sell Offer Setup! 10x Enchanted Wheat for 6,800 coins.")

        nowMs += 200L
        assertTrue(engine.tick(null, false) is AutomationAction.Completed)
    }

    @Test
    fun `manages active orders, claims filled row, skips empty Claim All Coins, handles cooldown and emergency stop`() {
        val ordersScreen = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        assertEquals(BazaarScreenKind.MANAGE_ORDERS, ordersScreen.kind)
        assertEquals(2, ordersScreen.activeOrders.size)
        assertTrue(ordersScreen.activeOrders.first { it.slotIndex == 19 }.isFilled)
        assertFalse(ordersScreen.activeOrders.first { it.slotIndex == 20 }.isFilled)
        assertFalse(ordersScreen.claimAllCoinsHasCoins)

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            cooldownBackoffMs = 2_000L,
            stuckTimeoutMs = 5_000L,
        )
        engine.startManageOrders()
        val claim = engine.tick(ordersScreen, false) as AutomationAction.ClickSlot
        assertEquals(19, claim.slotIndex)
        assertEquals(0, claim.button)
        assertFalse(claim.shift)

        // After filled row claimed, only unfilled order remains -> completes cleanly without clicking Claim All Coins (after 1.1s escrow delay)
        val remainingOnly = ordersScreen.copy(activeOrders = ordersScreen.activeOrders.filter { !it.isFilled })
        nowMs += 1_200L
        val done = engine.tick(remainingOnly, false)
        assertTrue(done is AutomationAction.Completed)

        // Short click-throttle backoff via chat (~2s) — use distinct item because Wheat BUY is still active in fixture
        assertEquals(null, engine.startBuyOrder("Carrot", 10, null))
        engine.onChatMessage("Slow down! Please wait a moment.")
        assertEquals(AutomationAction.None, engine.tick(null, false))
        nowMs += 2_100L
        assertTrue(engine.tick(null, false) is AutomationAction.SendCommand)

        // 1-minute "on cooldown" backoff via chat (62s) and clean resume
        assertEquals(null, engine.startBuyOrder("Carrot", 10, null))
        engine.onChatMessage("Placing orders is on cooldown! Please wait a moment.")
        assertTrue(engine.status().cooldownRemainingSec >= 60)
        assertEquals(AutomationAction.None, engine.tick(null, false))
        nowMs += 62_100L
        assertTrue(engine.tick(null, false) is AutomationAction.SendCommand)

        // Emergency stop
        val stop = engine.stop("Manual halt")
        assertEquals("Manual halt", stop.reason)
        assertFalse(engine.isRunning())
        assertEquals(AutomationAction.None, engine.tick(null, false))

        // Stuck timeout
        engine.startManageOrders()
        nowMs += 5_100L
        val aborted = engine.tick(null, false)
        assertTrue(aborted is AutomationAction.Aborted)
        assertFalse(engine.isRunning())
    }

    @Test
    fun `search results screen classifies as SEARCH_RESULTS and clicks matching item slot instead of looping Search`() {
        val searchDump = ScreenCaptureDump(
            capturedAtUtc = "2026-12-25T08:15:00Z",
            label = "bazaar-quartz-block",
            title = "Bazaar ➜ \"Quartz Block\"",
            screenClass = "net.minecraft.client.gui.screens.inventory.ContainerScreen",
            containerId = 42,
            totalSlots = 90,
            containerSlotCount = 54,
            slots = listOf(
                CapturedSlot(0, 0, false, "minecraft:golden_hoe", 1, "Farming", listOf("Category")),
                CapturedSlot(9, 9, false, "minecraft:diamond_pickaxe", 1, "Mining", listOf("Category")),
                CapturedSlot(11, 11, false, "minecraft:quartz_block", 1, "Quartz Block", listOf("Buy price: 1,200 coins", "Sell price: 900 coins")),
                CapturedSlot(45, 45, false, "minecraft:oak_sign", 1, "Search", listOf("Find products")),
                CapturedSlot(50, 50, false, "minecraft:book", 1, "Manage Orders", listOf("View active orders")),
                CapturedSlot(52, 52, false, "minecraft:redstone_torch", 1, "Bazaar Settings", listOf("Edit settings")),
            ),
        )
        val classified = BazaarScreenClassifier.classify(searchDump)
        assertEquals(BazaarScreenKind.SEARCH_RESULTS, classified.kind)
        assertEquals(45, classified.searchSlot)
        assertEquals(52, classified.settingsSlot)
        assertEquals(50, classified.manageOrdersSlot)

        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val itemDetail = loadClassified("session-20261225-055812/031-wheat-seeds-enchanted-wheat.json")

        // 1. SEARCH_SIGN mode: /bz -> Search (45) -> Sign "Quartz Block" -> click slot 11 -> Create Buy Order (15)
        var nowMs = 1_000L
        val searchEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            navigationModeProvider = { com.bazaarflipper.config.BazaarNavigationMode.SEARCH_SIGN },
            requireVerifiedBazaarCatalogProvider = { false },
        )
        assertEquals(null, searchEngine.startBuyOrder("Quartz Block", 10, null))
        assertEquals("bz", (searchEngine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 200L
        assertEquals(45, (searchEngine.tick(mainAdv, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 200L
        assertEquals("Quartz Block", (searchEngine.tick(null, true) as AutomationAction.TypeSignAndSubmit).text)
        nowMs += 200L
        assertEquals(11, (searchEngine.tick(classified, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 200L
        assertEquals(15, (searchEngine.tick(itemDetail, false) as AutomationAction.ClickSlot).slotIndex)

        // 2. DIRECT_COMMAND mode: /bz Quartz Block -> click slot 11
        val directEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            navigationModeProvider = { com.bazaarflipper.config.BazaarNavigationMode.DIRECT_COMMAND },
            requireVerifiedBazaarCatalogProvider = { false },
        )
        assertEquals(null, directEngine.startBuyOrder("Quartz Block", 10, null))
        assertEquals("bz Quartz Block", (directEngine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 200L
        assertEquals(11, (directEngine.tick(classified, false) as AutomationAction.ClickSlot).slotIndex)

        // 3. Paginated search results: (1/2) clicks Next Page, (2/2) clicks matching slot
        val page1 = BazaarScreenClassifier.classify(
            searchDump.copy(
                title = "(1/2) Bazaar ➜ \"Quartz\"",
                slots = searchDump.slots.filter { it.slotIndex != 11 } +
                    CapturedSlot(53, 53, false, "minecraft:arrow", 1, "Next Page", listOf("Go to page 2")),
            )
        )
        val page2 = BazaarScreenClassifier.classify(searchDump.copy(title = "(2/2) Bazaar ➜ \"Quartz\""))
        assertEquals(BazaarScreenKind.SEARCH_RESULTS, page1.kind)
        assertEquals(BazaarScreenKind.SEARCH_RESULTS, page2.kind)
        val pagedEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            navigationModeProvider = { com.bazaarflipper.config.BazaarNavigationMode.DIRECT_COMMAND },
            requireVerifiedBazaarCatalogProvider = { false },
        )
        assertEquals(null, pagedEngine.startBuyOrder("Quartz Block", 10, null))
        pagedEngine.tick(null, false)
        nowMs += 200L
        assertEquals(53, (pagedEngine.tick(page1, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 200L
        assertEquals(11, (pagedEngine.tick(page2, false) as AutomationAction.ClickSlot).slotIndex)

        // 4. Unrelated old search screen open when starting new order (step == OPEN_BZ) clicks Search (45)
        val unrelated = BazaarScreenClassifier.classify(
            searchDump.copy(
                title = "Bazaar ➜ \"Old Item\"",
                slots = searchDump.slots.filter { it.slotIndex != 11 },
            )
        )
        val freshEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 100L },
            navigationModeProvider = { com.bazaarflipper.config.BazaarNavigationMode.SEARCH_SIGN },
            requireVerifiedBazaarCatalogProvider = { false },
        )
        assertEquals(null, freshEngine.startBuyOrder("Quartz Block", 10, null))
        assertEquals(45, (freshEngine.tick(unrelated, false) as AutomationAction.ClickSlot).slotIndex)
    }
}
