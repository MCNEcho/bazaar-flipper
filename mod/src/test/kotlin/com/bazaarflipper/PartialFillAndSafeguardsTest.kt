package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.ServerSafetyDetector
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.GeneralConfig
import com.bazaarflipper.config.model.OrdersAndAutomationConfig
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.config.storage.LegacyConfigMigrator
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.ProfitEstimator
import com.bazaarflipper.engine.PurseOptimizer
import com.bazaarflipper.profit.RealizedProfitLedger
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class PartialFillAndSafeguardsTest {
    @TempDir
    lateinit var tempDir: Path

    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") {
            return Paths.get(resource.toURI())
        }
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen =
        BazaarScreenClassifier.classify(
            ScreenCaptureCodec.fromJson(
                Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8)
            )
        )

    private fun sampleCandidate(
        itemId: String = "jacobs_ticket",
        displayName: String = "Jacob's Ticket",
        entryBuyPrice: Double = 10_000.0,
        qty: Int = 10,
    ) = FlipCandidate(
        itemId = itemId,
        displayName = displayName,
        buyOrderPrice = entryBuyPrice,
        sellOfferPrice = entryBuyPrice * 1.1,
        entryBuyPrice = entryBuyPrice,
        exitSellPrice = entryBuyPrice * 1.1,
        grossSpread = entryBuyPrice * 0.1,
        taxRate = 0.0125,
        taxPerUnit = entryBuyPrice * 0.01375,
        netProfitPerUnit = entryBuyPrice * 0.08625,
        netMarginPercent = 8.625,
        effectiveHourlyVolume = 500.0,
        volumeUnknown = false,
        buyOrderCount = 10,
        sellOrderCount = 10,
        recommendedQuantity = qty,
        capitalRequired = entryBuyPrice * qty,
        capitalVelocity = 1.0,
        estimatedTotalProfit = entryBuyPrice * qty * 0.08625,
        estimatedProfitPerHour = 250_000.0,
        score = 250_000.0,
    )

    @Test
    fun `v3 to v4 migration disables useFlipOrderOnFullFill, backs up v3, preserves custom values, and is idempotent`() {
        val path = ConfigStore.defaultPath(tempDir)
        Files.createDirectories(path.parent)
        val v3Json = """
            {
              "schemaVersion": 3,
              "general": {
                "bazaarFlipperUpgrade": "TIER_2"
              },
              "orders": {
                "maxActiveOrders": 16,
                "useFlipOrderOnFullFill": true
              },
              "dataSource": {
                "marketSourceMode": "HYBRID"
              }
            }
        """.trimIndent()
        Files.writeString(path, v3Json, StandardCharsets.UTF_8)

        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(5, loaded.schemaVersion)
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertFalse(loaded.orders.useFlipOrderOnFullFill)
        assertEquals("TIER_2", loaded.general.bazaarFlipperUpgrade.name)
        assertEquals("HYBRID", loaded.dataSource.marketSourceMode.name)
        assertEquals(16, loaded.orders.maxActiveOrders)
        assertEquals(5.0, loaded.orders.maxRelistLossPercent, 1e-9)
        assertEquals(1, loaded.orders.maxActiveOrdersPerItem)
        assertEquals(25.0, loaded.orders.maxSingleItemPursePercent, 1e-9)

        val v3Backup = path.resolveSibling("config.json.v3.bak")
        assertTrue(Files.exists(v3Backup))
        val reparsed = LegacyConfigMigrator.parser.parseToJsonElement(Files.readString(path, StandardCharsets.UTF_8)) as JsonObject
        assertFalse(LegacyConfigMigrator.migrateIfNeeded(reparsed).migrated)
        store.close()
    }

    @Test
    fun `FlipSpeed click ranges match rebalance`() {
        assertEquals(460L, FlipSpeed.LEGIT.clickDelayMinMs)
        assertEquals(620L, FlipSpeed.LEGIT.clickDelayMaxMs)
        assertEquals(540L, FlipSpeed.LEGIT.actionDelayMs)
        assertEquals(340L, FlipSpeed.NORMAL.clickDelayMinMs)
        assertEquals(480L, FlipSpeed.NORMAL.clickDelayMaxMs)
        assertEquals(410L, FlipSpeed.NORMAL.actionDelayMs)
        assertEquals(80L, FlipSpeed.MACH_FUCK.clickDelayMinMs)
        assertEquals(140L, FlipSpeed.MACH_FUCK.clickDelayMaxMs)
        assertEquals(110L, FlipSpeed.MACH_FUCK.actionDelayMs)
        for (speed in FlipSpeed.entries) {
            assertEquals(2_000L, speed.thinkPauseMinMs)
            assertEquals(4_000L, speed.thinkPauseMaxMs)
        }
    }

    @Test
    fun `parseActiveOrders distinguishes partial fill 320 of 1242 from fully filled orders`() {
        val partialSlot = CapturedSlot(
            slotIndex = 23,
            containerSlot = 23,
            inPlayerInventory = false,
            itemId = "minecraft:lime_dye",
            count = 1,
            displayName = "BUY Toxic Arrow Poison",
            lore = listOf(
                "Order amount: 1,242x",
                "Filled: 320/1,242 25.8%",
                "Price per unit: 2,000.0 coins",
                "You have 320 items to claim!",
            ),
        )
        val fullSlot = CapturedSlot(
            slotIndex = 19,
            containerSlot = 19,
            inPlayerInventory = false,
            itemId = "minecraft:wheat",
            count = 1,
            displayName = "BUY Enchanted Wheat",
            lore = listOf(
                "Order amount: 10x",
                "Filled: 10/10 100%!",
                "Price per unit: 435.3 coins",
                "You have 10 items to claim!",
            ),
        )
        val parsed = BazaarScreenClassifier.parseActiveOrders(listOf(partialSlot, fullSlot))
        val partial = parsed.first { it.slotIndex == 23 }
        val full = parsed.first { it.slotIndex == 19 }

        assertFalse(partial.isFilled)
        assertTrue(partial.isPartiallyFilled)
        assertTrue(partial.hasClaimable)
        assertEquals(320, partial.filledAmount)
        assertEquals(1242, partial.orderAmount)

        assertTrue(full.isFilled)
        assertFalse(full.isPartiallyFilled)
        assertTrue(full.hasClaimable)
    }

    @Test
    fun `partial outbid BUY claims partial items, cancels remainder, and sells inventory FIRST before new BUY`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptions = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = 13,
        )
        val partialBuy = ActiveOrderEntry(
            slotIndex = 23,
            side = "BUY",
            itemName = "Toxic Arrow Poison",
            orderAmount = 1242,
            filledAmount = 320,
            pricePerUnit = 2_000.0,
            isFilled = false,
            rawTitle = "BUY Toxic Arrow Poison",
            lore = listOf("Filled: 320/1,242", "You have 320 items to claim!"),
            hasClaimable = true,
            isPartiallyFilled = true,
        )
        val invTap = CapturedSlot(60, 24, true, "minecraft:lime_dye", 64, "Toxic Arrow Poison", emptyList())
        var nowMs = 1_000L
        var tapCount = 0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            outbidRelistCooldownSecProvider = { 20L },
            marketTopPriceProvider = { side, name -> if (side == "BUY" && name == "Toxic Arrow Poison") 2_100.0 else null },
            inventoryItemCountProvider = { name -> if (name == "Toxic Arrow Poison") tapCount else 0 },
        )

        // Seed placed order age past 20s outbid threshold before starting sweep (keeps 15s stuckTimeout intact)
        engine.orderTracker.recordOrderPlaced(
            side = "BUY",
            itemName = "Toxic Arrow Poison",
            expectedPrice = 2_000.0,
            quantity = 1242,
            nowMs = nowMs,
        )
        nowMs += 25_000L

        engine.startAutoFlipPortfolio { listOf(sampleCandidate()) }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L

        // Step 1: Left-click (btn=0) claims partial 320 items FIRST
        val claimPartial = engine.tick(ordersBase.copy(activeOrders = listOf(partialBuy)), false) as AutomationAction.ClickSlot
        assertEquals(23, claimPartial.slotIndex)
        assertEquals(0, claimPartial.button)

        // Simulate items landing in player inventory + remaining unfilled order (past 1.1s escrow txn delay)
        tapCount = 320
        nowMs += 1_200L
        val remainder = partialBuy.copy(
            hasClaimable = false,
            isPartiallyFilled = false,
            filledAmount = 0,
            lore = listOf("Order amount: 1,242x", "Click to view options!"),
            unclaimedItems = null,
        )
        // Step 2: Resolves inventory check & opens Order options to cancel remainder
        val openCancel = engine.tick(ordersBase.copy(activeOrders = listOf(remainder)), false) as AutomationAction.ClickSlot
        assertEquals(23, openCancel.slotIndex)

        nowMs += 100L
        val confirmCancel = engine.tick(orderOptions, false) as AutomationAction.ClickSlot
        assertEquals(13, confirmCancel.slotIndex)

        // Step 3: MUST sell Toxic Arrow Poison from inventory FIRST (NOT buy Jacob's Ticket!)
        nowMs += 1_200L
        val sellFirst = engine.tick(ordersBase.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invTap)), false)
        assertTrue(engine.lastMessage.contains("Toxic Arrow Poison"), "Expected inventory-first sell, got: ${engine.lastMessage}")
        assertTrue(sellFirst is AutomationAction.ClickSlot && sellFirst.slotIndex == 60)
    }

    @Test
    fun `partial outbid SELL claims coins, cancels remainder, and relists refunded items immediately`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptions = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = 13,
        )
        val partialSell = ActiveOrderEntry(
            slotIndex = 10,
            side = "SELL",
            itemName = "Glossy Gemstone",
            orderAmount = 20,
            filledAmount = 5,
            pricePerUnit = 1_500_000.0,
            isFilled = false,
            rawTitle = "SELL Glossy Gemstone",
            lore = listOf("Filled: 5/20", "You have 7,500,000 coins to claim!"),
            hasClaimable = true,
            isPartiallyFilled = true,
        )
        var nowMs = 1_000L
        var glossyCount = 0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 100_000_000.0 },
            outbidRelistCooldownSecProvider = { 20L },
            marketTopPriceProvider = { side, name -> if (side == "SELL" && name == "Glossy Gemstone") 1_450_000.0 else null },
            inventoryItemCountProvider = { name -> if (name == "Glossy Gemstone") glossyCount else 0 },
        )

        // Seed placed order age past 20s outbid threshold before starting sweep (keeps 15s stuckTimeout intact)
        engine.orderTracker.recordOrderPlaced(
            side = "SELL",
            itemName = "Glossy Gemstone",
            expectedPrice = 1_500_000.0,
            quantity = 20,
            nowMs = nowMs,
        )
        nowMs += 25_000L

        engine.startAutoFlipPortfolio { listOf(sampleCandidate()) }
        engine.tick(null, false)
        nowMs += 100L

        // Claim partial coins first
        val claimCoins = engine.tick(ordersBase.copy(activeOrders = listOf(partialSell)), false) as AutomationAction.ClickSlot
        assertEquals(10, claimCoins.slotIndex)
        assertEquals(0, claimCoins.button)

        // Open cancel on remainder (past 1.1s escrow txn delay)
        nowMs += 1_200L
        val remainder = partialSell.copy(hasClaimable = false, isPartiallyFilled = false, filledAmount = 0)
        val openCancel = engine.tick(ordersBase.copy(activeOrders = listOf(remainder)), false) as AutomationAction.ClickSlot
        assertEquals(10, openCancel.slotIndex)

        // Cancel returns 20 unsold gemstones to inventory
        nowMs += 100L
        assertEquals(13, (engine.tick(orderOptions, false) as AutomationAction.ClickSlot).slotIndex)
        glossyCount = 15

        // Next MANAGE_ORDERS tick immediately chains into selling refunded Glossy Gemstone FIRST!
        nowMs += 1_200L
        val invGlossy = CapturedSlot(61, 25, true, "minecraft:emerald", 15, "Glossy Gemstone", emptyList())
        val relistClick = engine.tick(ordersBase.copy(activeOrders = emptyList(), playerInventorySlots = listOf(invGlossy)), false)
        assertTrue(engine.lastMessage.contains("Glossy Gemstone"), "Expected Glossy Gemstone relist, got: ${engine.lastMessage}")
        assertTrue(relistClick is AutomationAction.ClickSlot && relistClick.slotIndex == 61)
    }

    @Test
    fun `Flip Order sign prompt handles cancel without false success or stuck timeout`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptionsFlippable = loadClassified("session-20261225-055812/012-order-options.json").let { screen ->
            screen.copy(
                slots = screen.slots.map {
                    if (it.slotIndex == 15) it.copy(lore = listOf("Top offer: 500.0 coins", "Click to flip!")) else it
                }
            )
        }
        val filledBuy = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Sludge Juice",
            orderAmount = 100,
            filledAmount = 100,
            pricePerUnit = 400.0,
            isFilled = true,
            rawTitle = "BUY Sludge Juice",
            lore = listOf("Filled: 100/100 100%!", "You have 100 items to claim!"),
            hasClaimable = true,
            unclaimedItems = 100,
        )
        var recordedBuys = 0
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            useFlipOrderOnFullFillProvider = { true },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 500.0 else null },
            onOrderFilledOrFlipped = { side, _, _, _ -> if (side == "BUY") recordedBuys++ },
        )
        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(1, (engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false) as AutomationAction.ClickSlot).button)
        nowMs += 100L
        assertEquals(15, (engine.tick(orderOptionsFlippable, false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(0, recordedBuys) // must not record before sign/confirm succeeds

        // Sign exited without submitting -> returns to Manage Orders and falls back to Left-click claim!
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false))
        nowMs += 100L
        val fallbackClaim = engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false) as AutomationAction.ClickSlot
        assertEquals(0, fallbackClaim.button)
        assertEquals(0, recordedBuys) // recorded once loaded Manage Orders confirms the order is gone!
        nowMs += 1_200L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(1, recordedBuys)
    }

    @Test
    fun `Stop-Loss floor blocks relisting below average cost minus maxRelistLossPercent`() {
        val ledger = RealizedProfitLedger(clockMs = { 10_000L })
        ledger.recordBuyFill("Sludge Juice", 100, 10_000.0, 10_000L)
        val confirmSell = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 8_000.0) // -20% below 10k cost!
        val notifications = mutableListOf<String>()
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            taxRateProvider = { 0.0125 },
            maxRelistLossPercentProvider = { 5.0 },
            itemCostBasisProvider = { ledger.positionFor(it)?.averageUnitCost },
            onNotification = { _, msg -> notifications.add(msg) },
        )

        engine.startSellOffer("Sludge Juice", customUnitPrice = 8_000.0)
        assertEquals(AutomationAction.Completed("Stop-loss held Sludge Juice"), engine.tick(confirmSell, false))
        assertTrue(notifications.any { it.contains("Stop-loss held Sludge Juice") })
    }

    @Test
    fun `Single-item exposure cap blocks duplicate BUY orders and over-25-percent purse allocation`() {
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 10_000_000.0 },
            maxOrderBudgetProvider = { 50_000_000.0 },
            maxActiveOrdersPerItemProvider = { 1 },
            maxSingleItemPursePercentProvider = { 25.0 },
            requireVerifiedBazaarCatalogProvider = { false },
        )

        // 3M > 25% of 10M purse (2.5M) -> blocked!
        val overCap = engine.startBuyOrder("Wheat", 3_000, customUnitPrice = 1_000.0)
        assertNotNull(overCap)
        assertTrue(overCap!!.contains("25.0%"))

        // 2M <= 2.5M -> allowed!
        assertNull(engine.startBuyOrder("Wheat", 2_000, customUnitPrice = 1_000.0))

        // Active BUY order already exists in MANAGE_ORDERS -> blocks duplicate candidate in AUTO_FLIP
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val existingBuy = ActiveOrderEntry(10, "BUY", "Wheat", 2000, 0, 1_000.0, false, "BUY Wheat", emptyList())
        engine.startAutoFlipPortfolio { listOf(sampleCandidate("wheat", "Wheat", 1_000.0, 100)) }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = listOf(existingBuy)), false))
        assertFalse(engine.lastMessage.contains("Auto-flip buy: 100x Wheat"))
    }

    @Test
    fun `Sacks-routing check skips inventory sell cleanly when claimed items do not appear in inventory`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val filledBuy = ActiveOrderEntry(
            19, "BUY", "Wheat", 64, 64, 10.0, true, "BUY Wheat",
            listOf("Filled: 64/64 100%!", "You have 64 items to claim!"),
            hasClaimable = true,
            unclaimedItems = 64,
        )
        val notes = mutableListOf<String>()
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            inventoryItemCountProvider = { 0 }, // routed straight to Sacks -> delta 0!
            onNotification = { _, msg -> notes.add(msg) },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        assertEquals(19, (engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 1_600L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = emptyList()), false))
        assertTrue(notes.any { it.contains("Sacks") })
    }

    @Test
    fun `ServerSafetyDetector and onChatMessage auto-pause on reboot, evacuating, and Limbo messages`() {
        val messages = listOf(
            "§cEvacuating to Hub...",
            "§e[Important] §cThis server will restart soon: Game Update",
            "§cScheduled Reboot in 60s",
            "You were spawned in Limbo.",
            "An exception occurred in your connection, so you were put in the SkyBlock Lobby!",
            "Sending to server mini123A...",
        )
        for (msg in messages) {
            assertNotNull(ServerSafetyDetector.detectPauseReason(msg), "Should detect: $msg")
            var nowMs = 1_000L
            val engine = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 50L })
            engine.startAutoFlipPortfolio { emptyList() }
            engine.onChatMessage(msg)
            assertTrue(engine.isPaused(), "Engine should pause on: $msg")
            assertEquals(AutomationAction.None, engine.tick(null, false))
        }
    }

    @Test
    fun `BazaarTaxTier caps maxActiveOrders in AppConfig, PurseOptimizer, ProfitEstimator, and SettingRegistry stays user-managed`() {
        assertEquals(14, BazaarTaxTier.NONE.maxBazaarOrderSlots)
        assertEquals(21, BazaarTaxTier.TIER_1.maxBazaarOrderSlots)
        assertEquals(28, BazaarTaxTier.TIER_2.maxBazaarOrderSlots)

        val noneClamped = AppConfig(
            general = GeneralConfig(bazaarFlipperUpgrade = BazaarTaxTier.NONE),
            orders = OrdersAndAutomationConfig(maxActiveOrders = 28),
        ).sanitized()
        assertEquals(14, noneClamped.orders.maxActiveOrders)
        assertEquals(14, noneClamped.effectiveMaxActiveOrders)

        val tier1Clamped = AppConfig(
            general = GeneralConfig(bazaarFlipperUpgrade = BazaarTaxTier.TIER_1),
            orders = OrdersAndAutomationConfig(maxActiveOrders = 28),
        ).sanitized()
        assertEquals(21, tier1Clamped.orders.maxActiveOrders)
        assertEquals(21, tier1Clamped.effectiveMaxActiveOrders)

        val tier2Allowed = AppConfig(
            general = GeneralConfig(bazaarFlipperUpgrade = BazaarTaxTier.TIER_2),
            orders = OrdersAndAutomationConfig(maxActiveOrders = 28),
        ).sanitized()
        assertEquals(28, tier2Allowed.orders.maxActiveOrders)

        // FIWB keeps user's maxActiveOrders untouched (still capped by upgrade tier)
        val user10Tier2 = PurseOptimizer.optimizeForPurse(
            ModConfig(bazaarFlipperUpgrade = BazaarTaxTier.TIER_2, fuckItWeBallMode = true, maxActiveOrders = 10),
            500_000_000.0,
        )
        assertEquals(10, user10Tier2.maxActiveOrders)
        val over25Tier1 = PurseOptimizer.optimizeForPurse(
            ModConfig(bazaarFlipperUpgrade = BazaarTaxTier.TIER_1, fuckItWeBallMode = true, maxActiveOrders = 25),
            500_000_000.0,
        )
        assertEquals(21, over25Tier1.maxActiveOrders)

        // ProfitEstimator caps active slots by upgrade tier
        val manyCandidates = (1..25).map { idx -> sampleCandidate("item_$idx", "Item $idx", 10_000.0, 10) }
        val predNone = ProfitEstimator.predict(manyCandidates, ModConfig(bazaarFlipperUpgrade = BazaarTaxTier.NONE, maxActiveOrders = 28), 50_000_000.0)
        assertEquals(14, predNone.activeCandidateCount)
        assertTrue(predNone.limitingFactor.contains("14"))

        // SettingRegistry keeps orders.maxActiveOrders enabled even when FIWB is ON
        val maxOrdersSpec = SettingRegistry.byId("orders.maxActiveOrders")!!
        assertFalse(maxOrdersSpec.advancedOnly)
        assertTrue(maxOrdersSpec.enabledWhen(AppConfig(general = GeneralConfig(fuckItWeBallMode = true))))
        assertNull(maxOrdersSpec.disabledReasonKey)
    }

    @Test
    fun `AUTO_FLIP BUY clicks slot 12 Top Order +0_1 while keeping ±10 percent Confirm deviation failsafe`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val buyPrice = loadClassified("session-20261225-055812/006-how-much-do-you-want-to-pay.json")
        val confirmBuySpike = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 12_000.0) // +20% above 10,000 expected!

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            confirmTolerancePercentProvider = { 10.0 },
        )
        engine.startAutoFlipPortfolio { listOf(sampleCandidate("jacobs_ticket", "Jacob's Ticket", 10_000.0, 10)) }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))

        // BUY_ORDER_PRICE MUST click slot 12 (Top Order +0.1), NOT slot 16 (Custom Price sign)!
        nowMs += 100L
        val priceClick = engine.tick(buyPrice, false) as AutomationAction.ClickSlot
        assertEquals(12, priceClick.slotIndex)
        assertTrue(priceClick.reason.contains("Top Order +0.1"))

        // Confirm Buy Order with +20% deviation in AUTO_FLIP MUST skip (CloseScreen + suppress) and keep running!
        nowMs += 100L
        val skipped = engine.tick(confirmBuySpike, false)
        assertEquals(AutomationAction.CloseScreen, skipped)
        assertTrue(engine.isRunning())
        assertTrue(engine.orderTracker.isSuppressed("BUY", "Jacob's Ticket", nowMs))
        assertTrue(engine.lastMessage.contains("deviates"))
    }

    @Test
    fun `normal inventory SELL clicks slot 12 Best Offer -0_1 and enforces ±10 percent Confirm and live Stop-Loss`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val itemDetail = loadClassified("session-20261225-055812/031-wheat-seeds-enchanted-wheat.json")
        val sellPrice = loadClassified("session-20261225-055812/047-at-what-price-are-you-selling.json")
        val confirmSellLow = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 9_200.0) // -8% vs 10,000 ref (within ±10%), BUT below 5% stop-loss floor!
        val invWheat = CapturedSlot(60, 24, true, "minecraft:hay_block", 10, "Enchanted Wheat", emptyList())

        val notifications = mutableListOf<String>()
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            confirmTolerancePercentProvider = { 10.0 },
            taxRateProvider = { 0.0125 },
            maxRelistLossPercentProvider = { 5.0 },
            itemCostBasisProvider = { 10_000.0 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 10_000.1 else null },
            heldSellItemProvider = { "Enchanted Wheat" },
            onNotification = { _, msg -> notifications.add(msg) },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        val invClick = engine.tick(ordersEmpty.copy(playerInventorySlots = listOf(invWheat)), false) as AutomationAction.ClickSlot
        assertEquals(60, invClick.slotIndex)
        nowMs += 100L
        assertEquals(16, (engine.tick(itemDetail, false) as AutomationAction.ClickSlot).slotIndex)

        // SELL_OFFER_PRICE MUST click slot 12 (Best Offer -0.1), NOT slot 16 (Custom Price sign)!
        nowMs += 100L
        val sellClick = engine.tick(sellPrice, false) as AutomationAction.ClickSlot
        assertEquals(12, sellClick.slotIndex)
        assertTrue(sellClick.reason.contains("Best Offer -0.1"))

        // Live Confirm price 9,200 is within ±10% of 10,000, but after 1.25% tax (9,085) < 9,500 stop-loss floor -> HELD!
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(confirmSellLow, false))
        assertTrue(notifications.any { it.contains("Stop-loss held Enchanted Wheat") })

        // And a >10% deviation on Confirm Sell Offer in AUTO_FLIP skips (CloseScreen + suppress) instead of halting!
        val confirmSellCrash = confirmSellLow.copy(confirmUnitPrice = 8_000.0)
        val engine2 = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            confirmTolerancePercentProvider = { 10.0 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 10_000.1 else null },
            heldSellItemProvider = { "Enchanted Wheat" },
        )
        engine2.startAutoFlipPortfolio { emptyList() }
        engine2.tick(null, false)
        nowMs += 100L
        engine2.tick(mainAdv, false)
        nowMs += 100L
        engine2.tick(ordersEmpty.copy(playerInventorySlots = listOf(invWheat)), false)
        nowMs += 100L
        val skipped = engine2.tick(confirmSellCrash, false)
        assertEquals(AutomationAction.CloseScreen, skipped)
        assertTrue(engine2.isRunning())
        assertTrue(engine2.orderTracker.isSuppressed("SELL", "Enchanted Wheat", nowMs))
        assertTrue(engine2.lastMessage.contains("deviates"))
    }

    @Test
    fun `AUTO_FLIP chains consecutive BUY orders directly without redundant Manage Orders until full, filled chat, or sweep interval`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 10_000.0)
        val cands = (1..6).map { i -> sampleCandidate("item_$i", "Item $i", 10_000.0, 5) }

        // 1. Consecutive BUY #1 -> BUY #2 -> BUY #3 with maxActiveOrders = 5 skips Manage Orders!
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 100_000_000.0 },
            maxActiveOrdersProvider = { 5 },
            outbidRelistCooldownSecProvider = { 20L },
        )
        engine.startAutoFlipPortfolio { excluded -> cands.filter { it.itemId !in excluded } }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(50, (engine.tick(mainAdv, false) as AutomationAction.ClickSlot).slotIndex) // initial scan
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        assertTrue(engine.lastMessage.contains("Item 1"))

        // Confirm Buy #1 -> success chat + screen closes -> chains STRAIGHT to Buy #2 via /bz (NO Manage Orders!)
        nowMs += 100L
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Buy Order Setup! 5x Item 1 for 50,000 coins.")
        nowMs += 100L
        val buy2Cmd = engine.tick(null, false) as AutomationAction.SendCommand
        assertEquals("bz", buy2Cmd.command)
        assertTrue(engine.lastMessage.contains("Item 2"), "Expected direct chain to Item 2, got: ${engine.lastMessage}")
        assertEquals(1, engine.activeOrdersCount)

        // Confirm Buy #2 -> chat fill message arrives -> MUST trigger Manage Orders sweep immediately!
        nowMs += 100L
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Buy Order Setup! 5x Item 2 for 50,000 coins.")
        engine.onChatMessage("[Bazaar] Your Buy Order for 52x Tarantula Silk was filled!")
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(null, false))
        assertEquals("OPEN_MANAGE", engine.status().step)

        // Re-scan clears fill flag -> now at 2/5, confirm Buy #3..#5 -> full slots (5/5) opens Manage Orders!
        nowMs += 100L
        engine.tick(ordersEmpty, false) // resets activeOrdersCount=0 and clears needsManageOrdersSweep
        for (expectedIdx in 1..4) {
            nowMs += 100L
            assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
            engine.onChatMessage("[Bazaar] Buy Order Setup! 5x Item $expectedIdx for 50,000 coins.")
            nowMs += 100L
            val next = engine.tick(null, false)
            assertTrue(next is AutomationAction.SendCommand, "Expected direct chain at slot $expectedIdx/5, got $next")
        }
        nowMs += 100L
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Buy Order Setup! 5x Item 5 for 50,000 coins.")
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(null, false))
        assertEquals("OPEN_MANAGE", engine.status().step)
        assertEquals(5, engine.activeOrdersCount)

        // 2. Sweep interval elapsed triggers Manage Orders even with open slots!
        var t2 = 1_000L
        val engine2 = BazaarAutomationEngine(
            clockMs = { t2 },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 100_000_000.0 },
            maxActiveOrdersProvider = { 5 },
            outbidRelistCooldownSecProvider = { 20L },
            stuckTimeoutMs = 30_000L,
        )
        engine2.startAutoFlipPortfolio { excluded -> cands.filter { it.itemId !in excluded } }
        engine2.tick(null, false)
        t2 += 100L
        engine2.tick(mainAdv, false)
        t2 += 100L
        engine2.tick(ordersEmpty, false) // lastManageOrdersSweepMs = 1_200L
        t2 += 21_000L // >= 20s sweepIntervalMs
        assertEquals(13, (engine2.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        engine2.onChatMessage("[Bazaar] Buy Order Setup! 5x Item 1 for 50,000 coins.")
        t2 += 100L
        assertEquals(AutomationAction.None, engine2.tick(null, false))
        assertEquals("OPEN_MANAGE", engine2.status().step)
    }
}
