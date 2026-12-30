package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarChatEvent
import com.bazaarflipper.client.BazaarChatParser
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.ScreenCaptureDump
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.MarketSource
import com.bazaarflipper.profit.RealizedProfitLedger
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

class PrAFindingsRegressionTest {
    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") return Paths.get(resource.toURI())
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen =
        BazaarScreenClassifier.classify(
            ScreenCaptureCodec.fromJson(
                Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8),
            ),
        )

    private fun candidate(itemId: String, displayName: String, buyPrice: Double, sellPrice: Double, qty: Int): FlipCandidate {
        val tax = sellPrice * 0.0125
        val net = sellPrice - tax - buyPrice
        return FlipCandidate(
            itemId = itemId,
            displayName = displayName,
            buyOrderPrice = buyPrice,
            sellOfferPrice = sellPrice,
            entryBuyPrice = buyPrice,
            exitSellPrice = sellPrice,
            grossSpread = sellPrice - buyPrice,
            taxRate = 0.0125,
            taxPerUnit = tax,
            netProfitPerUnit = net,
            netMarginPercent = if (buyPrice > 0.0) (net / buyPrice) * 100.0 else 0.0,
            effectiveHourlyVolume = 1_000.0,
            volumeUnknown = false,
            buyOrderCount = 10,
            sellOrderCount = 10,
            recommendedQuantity = qty,
            capitalRequired = buyPrice * qty,
            capitalVelocity = 1.0,
            estimatedTotalProfit = net * qty,
            estimatedProfitPerHour = 500_000.0,
            score = 500_000.0,
        )
    }

    private fun blankManageOrders(): ClassifiedBazaarScreen =
        BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-26T00:00:00Z",
                label = "blank-manage-orders",
                title = "Co-op Bazaar Orders",
                screenClass = "ContainerScreen",
                containerId = 36,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = emptyList(),
            ),
        )

    // --- 1. Real [Bazaar] chat parser, forwarding filter, progress/escrow/instant ignore, unrecognized logging ---

    @Test
    fun `BazaarChatParser parses all real in-game lines, repeat suffixes, anti-spoofing, and chat forwarding`() {
        assertEquals(
            BazaarChatEvent.OrderSetup("BUY", 160, "Cobblestone", 48.0),
            BazaarChatParser.parse("[Bazaar] Buy Order Setup! 160x Cobblestone for 48.0 coins."),
        )
        assertEquals(
            BazaarChatEvent.OrderSetup("BUY", 160, "Enchanted Nether Quartz", 192_656.0),
            BazaarChatParser.parse("[Bazaar] Buy Order Setup! 160x Enchanted Nether Quartz for 192,656 coins. (2)"),
        )
        assertEquals(
            BazaarChatEvent.OrderSetup("SELL", 160, "Cobblestone", 348.5),
            BazaarChatParser.parse("[Bazaar] Sell Offer Setup! 160x Cobblestone for 348.5 coins"),
        )
        assertEquals(
            BazaarChatEvent.OrderFilled("BUY", 160, "Cobblestone"),
            BazaarChatParser.parse("[Bazaar] Your Buy Order for 160x Cobblestone was filled!"),
        )
        assertEquals(
            BazaarChatEvent.BuyClaimed(70, "Cobblestone", 21.0, 0.3),
            BazaarChatParser.parse("[Bazaar] Claimed 70x Cobblestone worth 21.0 coins bought for 0.3 each! (3)"),
        )
        assertEquals(
            BazaarChatEvent.SellClaimed(348.5, 160, "Cobblestone", 2.2),
            BazaarChatParser.parse("[Bazaar] Claimed 348.5 coins from selling 160x Cobblestone at 2.2 each!"),
        )
        assertEquals(
            BazaarChatEvent.BuyCancelled(192_656.0),
            BazaarChatParser.parse("[Bazaar] Cancelled! Refunded 192,656 coins from cancelling Buy Order!"),
        )
        assertEquals(
            BazaarChatEvent.SellCancelled(160, "Cobblestone"),
            BazaarChatParser.parse("[Bazaar] Cancelled! Refunded 160x Cobblestone from cancelling Sell Offer!"),
        )
        assertEquals(BazaarChatEvent.GoodsToClaim, BazaarChatParser.parse("[Bazaar] You have goods to claim on this order!"))
        assertEquals(
            BazaarChatEvent.OrderCooldown(62_000L),
            BazaarChatParser.parse("[Bazaar] Placing orders is on cooldown for up to 1 minute!"),
        )

        assertEquals(
            BazaarChatEvent.InstantSold(64, "Cobblestone", 12.8),
            BazaarChatParser.parse("[Bazaar] Sold 64x Cobblestone for 12.8 coins!"),
        )

        val ignoredLines = listOf(
            "[Bazaar] Claiming order...",
            "[Bazaar] Cancelling order...",
            "[Bazaar] Submitting buy order...",
            "[Bazaar] Submitting sell offer...",
            "[Bazaar] Putting goods in escrow...",
            "[Bazaar] Executing instant buy...",
            "[Bazaar] Bought 64x Cobblestone for 140.8 coins!",
            "[Bazaar] Executing instant sell...",
        )
        for (line in ignoredLines) {
            assertEquals(BazaarChatEvent.Ignored, BazaarChatParser.parse(line), "Expected Ignored for: $line")
            assertTrue(BazaarChatParser.shouldForwardToEngine(line), "Controller must forward every [Bazaar] line: $line")
        }

        // Player chat cannot spoof [Bazaar] events and is not forwarded
        assertNull(BazaarChatParser.parse("TrollPlayer: [Bazaar] Buy Order Setup! 160x Cobblestone for 48.0 coins."))
        assertFalse(BazaarChatParser.shouldForwardToEngine("[VIP] Troll: [Bazaar] Claimed 160x Cobblestone worth 48.0 coins bought for 0.3 each!"))
        assertTrue(BazaarChatParser.shouldForwardToEngine("[Bazaar] Something brand new from server"))
        assertTrue(BazaarChatParser.shouldForwardToEngine("Evacuating to Hub..."))

        // Unrecognized [Bazaar] line logs warning and never guesses
        val warnings = mutableListOf<String>()
        val engine = BazaarAutomationEngine(onNotification = { lvl, msg -> if (lvl == "WARN") warnings.add(msg) })
        engine.onChatMessage("[Bazaar] Unknown experimental notice!")
        assertTrue(warnings.any { it.contains("Unknown experimental notice!") })
    }

    // --- 2. One Confirm click per order, no automatic retry, Manage Orders matching, late setup, cooldown ---

    @Test
    fun `Confirm verifies by side-item-qty-price, rolls back after settle, suppresses 2m, never retries, and restores on late setup`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 0.3)
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            onTradeVolumeRecorded = { ledger.recordTradeVolume(it, nowMs) },
            onTradeVolumeReverted = { ledger.revertTradeVolume(it, nowMs) },
        )

        // Manual buy 160x Cobblestone @ 0.3; progress/escrow messages do NOTHING!
        assertNull(engine.startBuyOrder("Cobblestone", 160, customUnitPrice = 0.3))
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        engine.onChatMessage("[Bazaar] Submitting buy order...")
        engine.onChatMessage("[Bazaar] Putting goods in escrow...")
        assertEquals(0, engine.status().cooldownRemainingSec)
        assertEquals(48.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)

        // Confirm screen closes WITHOUT Setup chat -> opens Manage Orders to verify
        nowMs += 200L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(50, (engine.tick(mainAdv, false) as AutomationAction.ClickSlot).slotIndex)

        // An unrelated older Cobblestone order (640x @ 0.7) MUST NOT falsely verify our 160x @ 0.3 order!
        val wrongOrder = ActiveOrderEntry(19, "BUY", "Cobblestone", 640, 0, 0.7, false, "BUY Cobblestone", emptyList())
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = listOf(wrongOrder)), false))
        assertEquals(48.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6, "Must wait settle window before rolling back")

        // After 3s settle window still missing -> rolls back, suppresses 2 minutes, stops manual order (NO retry!)
        nowMs += 3_100L
        val aborted = engine.tick(ordersBase.copy(activeOrders = listOf(wrongOrder)), false)
        assertTrue(aborted is AutomationAction.Aborted && aborted.closeScreen)
        assertEquals(0.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
        assertEquals(0, engine.activeOrdersCount)
        assertNull(engine.orderTracker.tracked("BUY", "Cobblestone"))
        assertTrue(engine.orderTracker.isSuppressed("BUY", "Cobblestone", nowMs + 115_000L))
        assertFalse(engine.orderTracker.isSuppressed("BUY", "Cobblestone", nowMs + 121_000L))

        // Late Setup message arrives AFTER rollback -> restores order, volume, tracker, and clears 2m suppression!
        engine.onChatMessage("[Bazaar] Buy Order Setup! 160x Cobblestone for 48.0 coins.")
        assertEquals(48.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
        assertEquals(1, engine.activeOrdersCount)
        assertNotNull(engine.orderTracker.tracked("BUY", "Cobblestone"))
        assertFalse(engine.orderTracker.isSuppressed("BUY", "Cobblestone", nowMs))
    }

    @Test
    fun `late Setup message during Manage Orders verification confirms placement immediately without rollback or duplicate`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 0.3)
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            onTradeVolumeRecorded = { ledger.recordTradeVolume(it, nowMs) },
            onTradeVolumeReverted = { ledger.revertTradeVolume(it, nowMs) },
        )

        assertNull(engine.startBuyOrder("Cobblestone", 160, customUnitPrice = 0.3))
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 150L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)

        // Setup message arrives while verifying -> immediately completes even if Manage Orders frame is empty!
        engine.onChatMessage("[Bazaar] Buy Order Setup! 160x Cobblestone for 48.0 coins.")
        nowMs += 100L
        val done = engine.tick(ordersEmpty, false)
        assertTrue(done is AutomationAction.Completed, "Expected Completed on late Setup, got $done")
        assertEquals(48.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
    }

    @Test
    fun `cooldown chat after Confirm immediately rolls back without retrying Confirm and backs off`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0)
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            onTradeVolumeRecorded = { ledger.recordTradeVolume(it, nowMs) },
            onTradeVolumeReverted = { ledger.revertTradeVolume(it, nowMs) },
        )

        engine.startAutoFlipPortfolio { listOf(candidate("WHEAT", "Wheat", 1_000.0, 1_100.0, 10)) }
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        nowMs += 100L
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        assertEquals(10_000.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)

        // Cooldown message arrives -> means NOT placed -> immediate rollback + 62s backoff, NO second Confirm click!
        engine.onChatMessage("[Bazaar] Placing orders is on cooldown for up to 1 minute!")
        assertEquals(0.0, ledger.dailyVolumeUsedCoins(nowMs), 1e-6)
        assertEquals(0, engine.activeOrdersCount)
        assertTrue(engine.status().cooldownRemainingSec >= 60)

        // During backoff -> waits cleanly
        nowMs += 30_000L
        assertEquals(AutomationAction.None, engine.tick(confirmBuy, false))

        // After 62s backoff -> closes stale Confirm screen to return to Manage Orders (NEVER re-clicks Confirm!)
        nowMs += 33_000L
        assertEquals(AutomationAction.CloseScreen, engine.tick(confirmBuy, false))
    }

    @Test
    fun `confirm screen showing cooldown then closing during backoff still sends bz to verify in Manage Orders`() {
        val confirmBuy = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_000.0)
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            cooldownBackoffMs = 3_000L,
            livePurseProvider = { 50_000_000.0 },
        )

        assertNull(engine.startBuyOrder("Wheat", 10, customUnitPrice = 1_000.0))
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(13, (engine.tick(confirmBuy, false) as AutomationAction.ClickSlot).slotIndex)
        // Confirm screen shows cooldown warning -> backs off and requests Manage Orders verify
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(confirmBuy.copy(hasCooldownWarning = true), false))
        // Screen closes during backoff with no chat message -> after backoff expires, MUST send /bz (never stuck-timeout!)
        nowMs += 3_100L
        val verifyOpen = engine.tick(null, false)
        assertTrue(verifyOpen is AutomationAction.SendCommand && verifyOpen.command == "bz", "Expected /bz verify open, got $verifyOpen")
    }

    // --- 3. Claims ONLY from [Bazaar] Claimed messages using total coins (after-tax sells), warning on missing chat ---

    @Test
    fun `claims record only from Claimed messages with exact total coins, after-tax sell totals, inventory-only sell queueing, and warn if missing`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val filledBuy = ActiveOrderEntry(19, "BUY", "Cobblestone", 70, 70, 0.3, true, "BUY Cobblestone", listOf("Filled: 70/70 100%!"), hasClaimable = true)
        val filledSell = ActiveOrderEntry(20, "SELL", "Cobblestone", 160, 160, 2.2, true, "SELL Cobblestone", listOf("Filled: 160/160 100%!"), hasClaimable = true)

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        val warnings = mutableListOf<String>()
        var cobbleInInv = 0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            taxRateProvider = { 0.0125 },
            inventoryItemCountProvider = { name -> if (name == "Cobblestone") cobbleInInv else 0 },
            onNotification = { lvl, msg -> if (lvl == "WARN") warnings.add(msg) },
            onOrderClaimed = { side, name, qty, totalCoins, unitPrice ->
                if (side == "BUY") ledger.recordBuyFillWithTotalCoins(name, qty, totalCoins, nowMs, countDailyVolume = false)
                else ledger.recordSellFillNetProceeds(name, qty, totalCoins, unitPrice, 0.0125, nowMs, countDailyVolume = false)
            },
        )

        engine.startAutoFlipPortfolio { emptyList() }
        engine.tick(null, false)
        nowMs += 100L

        // Claim filled BUY -> records NOTHING until [Bazaar] Claimed arrives
        assertEquals(19, (engine.tick(ordersBase.copy(activeOrders = listOf(filledBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        assertNull(ledger.positionFor("Cobblestone"))

        // [Bazaar] Claimed buy arrives with cobbleInInv = 0 -> records exact total 21.0, does NOT queue sale!
        engine.onChatMessage("[Bazaar] Claimed 70x Cobblestone worth 21.0 coins bought for 0.3 each!")
        assertEquals(70L, ledger.positionFor("Cobblestone")?.quantity)
        assertEquals(21.0, ledger.positionFor("Cobblestone")!!.totalCostCoins, 1e-6)
        nowMs += 1_200L
        assertEquals(AutomationAction.None, engine.tick(ordersBase.copy(activeOrders = emptyList()), false))
        assertFalse(engine.lastMessage.contains("sell", ignoreCase = true))

        // Add another 90x Cobblestone at 0.3 (= 27.0, total 160x @ 48.0), then sell claim with already-after-tax 348.5!
        engine.onChatMessage("[Bazaar] Claimed 90x Cobblestone worth 27.0 coins bought for 0.3 each!")
        engine.onChatMessage("[Bazaar] Claimed 348.5 coins from selling 160x Cobblestone at 2.2 each!")
        // Profit must be 348.5 - 48.0 = 300.5 (NOT taxed again!)
        assertEquals(300.5, ledger.snapshot().sessionRealizedProfit, 1e-4)

        // Missing Claimed chat after claim click -> logs warning and records NOTHING!
        nowMs += 3_500L
        assertEquals(20, (engine.tick(ordersBase.copy(activeOrders = listOf(filledSell)), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 1_200L
        engine.tick(ordersBase.copy(activeOrders = emptyList()), false)
        assertEquals(1, ledger.snapshot().tradeCount, "Must not record a trade without [Bazaar] Claimed chat")
        assertTrue(warnings.any { it.contains("No [Bazaar] Claimed message", ignoreCase = true) }, "Expected missing-claim warning: $warnings")
    }

    // --- 4. Cancels: order filling during cancel (GoodsToClaim) + buy refund matching ---

    @Test
    fun `order filling during cancel claims goods first then cancels remainder, and buy refund matches cancelled order`() {
        val ordersBase = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json")
        val orderOptionsCancelOnly = loadClassified("session-20261225-055812/012-order-options.json").copy(
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = 13,
        )
        val outbidBuy = ActiveOrderEntry(19, "BUY", "Enchanted Nether Quartz", 160, 0, 1_204.1, false, "BUY Enchanted Nether Quartz", emptyList())
        val partialFilled = outbidBuy.copy(filledAmount = 60, isPartiallyFilled = true, hasClaimable = true)
        val remainderUnfilled = outbidBuy.copy(filledAmount = 60, isPartiallyFilled = true, hasClaimable = false)

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            outbidRelistCooldownSecProvider = { 20L },
            marketTopPriceProvider = { side, _ -> if (side == "BUY") 1_210.0 else 1_400.0 },
        )
        engine.orderTracker.recordOrderPlaced("BUY", "Enchanted Nether Quartz", 1_204.1, 160, nowMs)
        nowMs += 25_000L

        engine.startAutoFlipPortfolio { listOf(candidate("ENCHANTED_QUARTZ", "Enchanted Nether Quartz", 1_210.1, 1_400.0, 160)) }
        engine.tick(null, false)
        nowMs += 100L
        // Click outbid order -> open Order Options -> click Cancel
        assertEquals(19, (engine.tick(ordersBase.copy(activeOrders = listOf(outbidBuy)), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(13, (engine.tick(orderOptionsCancelOnly, false) as AutomationAction.ClickSlot).slotIndex)

        // Order filled partially mid-cancel -> server sends GoodsToClaim!
        engine.onChatMessage("[Bazaar] You have goods to claim on this order!")
        // Must NOT have cancelled or suppressed yet; on Manage Orders it MUST Left-click to claim goods first!
        assertFalse(engine.orderTracker.isCancelSuppressed("BUY", "Enchanted Nether Quartz", nowMs))
        nowMs += 1_200L
        val claimFirst = engine.tick(ordersBase.copy(activeOrders = listOf(partialFilled)), false) as AutomationAction.ClickSlot
        assertEquals(19, claimFirst.slotIndex)
        assertEquals(0, claimFirst.button)
        engine.onChatMessage("[Bazaar] Claimed 60x Enchanted Nether Quartz worth 72,246 coins bought for 1,204.1 each!")

        // Remainder left after claim -> opens Order Options again to cancel whatever is left!
        nowMs += 1_200L
        val reopenCancel = engine.tick(ordersBase.copy(activeOrders = listOf(remainderUnfilled)), false) as AutomationAction.ClickSlot
        assertEquals(19, reopenCancel.slotIndex)
        nowMs += 100L
        assertEquals(13, (engine.tick(orderOptionsCancelOnly, false) as AutomationAction.ClickSlot).slotIndex)

        // Buy refund message (doesn't name item) matches Enchanted Nether Quartz and queues outbid relist!
        engine.onChatMessage("[Bazaar] Cancelled! Refunded 192,656 coins from cancelling Buy Order!")
        assertTrue(engine.orderTracker.isCancelSuppressed("BUY", "Enchanted Nether Quartz", nowMs))
        assertTrue(engine.lastMessage.contains("Enchanted Nether Quartz"))
        nowMs += 1_200L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersBase.copy(activeOrders = emptyList()), false))
        assertTrue(engine.lastMessage.contains("Relisting outbid BUY"), "Expected relist after matched buy refund, got: ${engine.lastMessage}")
    }

    // --- 5. Flip Order removed, 6. Sell-off finishes with "held by stop-loss", 7. Blank Manage Orders ignored ---

    @Test
    fun `Flip Order setting is removed, sell-off finishes with held by stop-loss, and blank Manage Orders is ignored`() {
        assertNull(SettingRegistry.byId("orders.useFlipOrderOnFullFill"))

        val blank = blankManageOrders()
        assertFalse(blank.isManageOrdersLoaded)

        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainAdv = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val confirmCrash = loadClassified("session-20261225-055812/048-confirm-sell-offer.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 800.0)
        val invWheat = CapturedSlot(60, 24, true, "minecraft:hay_block", 10, "Enchanted Wheat", emptyList())

        var nowMs = 1_000L
        val ledger = RealizedProfitLedger(clockMs = { nowMs })
        ledger.recordBuyFill("Enchanted Wheat", 10, 1_000.0, nowMs) // cost 1,000 -> 800 triggers 5% stop-loss!
        lateinit var engine: BazaarAutomationEngine
        engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxRelistLossPercentProvider = { 5.0 },
            itemCostBasisProvider = { ledger.positionFor(it)?.averageUnitCost },
            heldSellItemProvider = { if (engine.isSellTemporarilyBlocked("Enchanted Wheat")) null else "Enchanted Wheat" },
        )

        engine.startSellThemOff()
        engine.tick(null, false)
        nowMs += 100L
        engine.tick(mainAdv, false)
        nowMs += 100L
        // Blank Manage Orders frame must be ignored (returns None, does not finish)
        assertEquals(AutomationAction.None, engine.tick(blank, false))
        assertTrue(engine.isRunning())

        // Loaded Manage Orders starts selling Enchanted Wheat -> Confirm triggers stop-loss -> finishes with "held by stop-loss"!
        nowMs += 100L
        assertEquals(60, (engine.tick(ordersEmpty.copy(playerInventorySlots = listOf(invWheat)), false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        engine.tick(confirmCrash, false) // stop-loss holds Enchanted Wheat -> moves to MANAGE_ORDERS sweep
        nowMs += 100L
        val done = engine.tick(ordersEmpty.copy(playerInventorySlots = listOf(invWheat)), false)
        assertTrue(done is AutomationAction.Completed && done.summary.contains("held by stop-loss"), "Expected stop-loss completion, got: $done")
        assertFalse(engine.isRunning())
    }

    // --- 8. Core PR #8 safety checks: sell-off 5-skip cap, auto-skip & suppress-only, headroom, COFLNET freshness, confirm profit ---

    @Test
    fun `auto-skip, 5-skip cap, headroom, COFLNET per-item freshness, confirm profit, and suppress-only tracker stay intact`() {
        val now = 1_735_200_000_000L
        val deadApi = MarketSnapshot(
            sourceId = "hypixel_bazaar_api",
            capturedAtEpochMs = now - 3_600_000L,
            apiLastUpdatedEpochMs = now - 3_600_000L,
            quotes = mapOf("WHEAT" to BazaarQuote("WHEAT", "Wheat", 10.0, 15.0, 500.0, 500.0, 10, 10, capturedAtEpochMs = now - 3_600_000L)),
        )
        val freshCofl = MarketSnapshot(
            sourceId = "coflnet_bazaar",
            capturedAtEpochMs = now - 5_000L,
            quotes = mapOf("ENCHANTED_POTATO" to BazaarQuote("ENCHANTED_POTATO", "Enchanted Potato", 500.0, 600.0, 500.0, 500.0, 10, 10, capturedAtEpochMs = now - 5_000L)),
        )
        val apiSrc = object : MarketSource { override val sourceId = "hypixel_bazaar_api"; override fun latestSnapshot() = deadApi; override fun requestRefresh() = Unit }
        val coflSrc = object : MarketSource { override val sourceId = "coflnet_bazaar"; override fun latestSnapshot() = freshCofl; override fun requestRefresh() = Unit }
        val coflHybrid = HybridMarketSource(apiSrc, coflSrc, modeProvider = { MarketSourceMode.COFLNET }, coflnetSource = coflSrc)
        assertNull(coflHybrid.latestFreshQuote("Wheat", now, 120))
        assertNotNull(coflHybrid.latestFreshQuote("Enchanted Potato", now, 120))

        // Confirm skip suppresses entry without disturbing live tracked order or cancel monitoring, and stops at 5 skips
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val confirmLoss = loadClassified("session-20261225-055812/007-confirm-buy-order.json")
            .copy(hasCooldownWarning = false, confirmUnitPrice = 1_090.0)
        val cands = (1..6).map { i -> candidate("item_$i", "Item $i", 1_000.0, 1_030.0, 10) }
        var t = 1_000L
        val engine = BazaarAutomationEngine(
            clockMs = { t },
            actionDelayMsProvider = { 50L },
            livePurseProvider = { 50_000_000.0 },
            confirmTolerancePercentProvider = { 10.0 },
            taxRateProvider = { 0.0125 },
            marketTopPriceProvider = { side, _ -> if (side == "SELL") 1_030.0 else 1_000.0 },
        )
        engine.orderTracker.recordOrderPlaced("BUY", "Item 1", 900.0, 5, t - 50_000L)
        engine.startAutoFlipPortfolio { excluded -> cands.filter { it.itemId !in excluded } }
        engine.tick(null, false)
        t += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))

        for (i in 1..4) {
            t += 100L
            assertEquals(AutomationAction.CloseScreen, engine.tick(confirmLoss, false))
            assertTrue(engine.isRunning())
            if (i == 1) {
                assertNotNull(engine.orderTracker.tracked("BUY", "Item 1"))
                assertFalse(engine.orderTracker.isCancelSuppressed("BUY", "Item 1", t))
            }
            t += 100L
            assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        }
        t += 100L
        val fifth = engine.tick(confirmLoss, false)
        assertTrue(fifth is AutomationAction.Aborted && fifth.closeScreen)
        assertFalse(engine.isRunning())
    }
}
