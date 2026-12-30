package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.BazaarScreenClassifier
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.client.CapturedSlot
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.OrderOutbidDetector
import com.bazaarflipper.client.OutbidStatus
import com.bazaarflipper.client.ScreenCaptureCodec
import com.bazaarflipper.client.ScreenCaptureDump
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.OrderBookLevel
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

class ChurnDefenseAndLiveBugFixesTest {

    private fun fixturesRoot(): Path {
        val resource = javaClass.classLoader.getResource("fixtures/bazaar-captures")
        if (resource != null && resource.protocol == "file") {
            return Paths.get(resource.toURI())
        }
        return Paths.get("src/test/resources/fixtures/bazaar-captures")
    }

    private fun loadClassified(relativePath: String): ClassifiedBazaarScreen {
        val dump = ScreenCaptureCodec.fromJson(
            Files.readString(fixturesRoot().resolve(relativePath), StandardCharsets.UTF_8),
        )
        return BazaarScreenClassifier.classify(dump)
    }

    private fun makeCandidate(
        id: String,
        name: String,
        buyPrice: Double,
        sellPrice: Double,
        qty: Int,
    ): FlipCandidate = FlipCandidate(
        itemId = id,
        displayName = name,
        buyOrderPrice = buyPrice,
        sellOfferPrice = sellPrice,
        entryBuyPrice = buyPrice,
        exitSellPrice = sellPrice,
        grossSpread = sellPrice - buyPrice,
        taxRate = 0.01,
        taxPerUnit = sellPrice * 0.01,
        netProfitPerUnit = sellPrice * 0.99 - buyPrice,
        netMarginPercent = ((sellPrice * 0.99 - buyPrice) / buyPrice) * 100.0,
        effectiveHourlyVolume = 100.0,
        volumeUnknown = false,
        buyOrderCount = 10,
        sellOrderCount = 10,
        recommendedQuantity = qty,
        capitalRequired = buyPrice * qty,
        capitalVelocity = 1.0,
        estimatedTotalProfit = (sellPrice * 0.99 - buyPrice) * qty,
        estimatedProfitPerHour = 1_000_000.0,
        score = 1_000_000.0,
    )

    @Test
    fun `1 Buy Order Setup arriving on stale empty Manage Orders bounces to refresh instead of placing duplicate BUY`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(
            containerId = 41,
            activeOrders = emptyList(),
        )
        val mainCat = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val searchRes = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T20:19:10Z",
                label = "search-cookie",
                title = "Bazaar ➜ \"Booster Cookie\"",
                screenClass = "ContainerScreen",
                containerId = 42,
                totalSlots = 90,
                containerSlotCount = 54,
                slots = listOf(
                    CapturedSlot(11, 11, false, "minecraft:cookie", 1, "Booster Cookie", emptyList()),
                ),
            ),
        )
        val detail = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T20:19:10Z",
                label = "detail-cookie",
                title = "Oddities ➜ Booster Cookie",
                screenClass = "ContainerScreen",
                containerId = 43,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = listOf(
                    CapturedSlot(10, 10, false, "minecraft:golden_horse_armor", 1, "Buy Instantly", emptyList()),
                    CapturedSlot(13, 13, false, "minecraft:cookie", 1, "Booster Cookie", emptyList()),
                    CapturedSlot(15, 15, false, "minecraft:filled_map", 1, "Create Buy Order", emptyList()),
                    CapturedSlot(16, 16, false, "minecraft:map", 1, "Create Sell Offer", emptyList()),
                ),
            ),
        )
        val buyQty = loadClassified("session-20261225-055812/005-how-many-do-you-want.json")
        val buyPrice = loadClassified("session-20261225-055812/006-how-much-do-you-want-to-pay.json")
        val buyConfirm = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T20:19:12Z",
                label = "confirm-cookie",
                title = "Confirm Buy Order",
                screenClass = "ContainerScreen",
                containerId = 44,
                totalSlots = 63,
                containerSlotCount = 27,
                slots = listOf(
                    CapturedSlot(
                        13,
                        13,
                        false,
                        "minecraft:filled_map",
                        1,
                        "Buy Order",
                        listOf("Price per unit: 13,405,114.5 coins", "Order: 2x Booster Cookie"),
                    ),
                ),
            ),
        )

        val cookie = makeCandidate("BOOSTER_COOKIE", "Booster Cookie", 13_405_114.5, 13_700_000.0, 2)
        var nowMs = 1_000L
        val excludedSnapshots = ArrayList<Set<String>>()
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxOrderBudgetProvider = { 50_000_000.0 },
            livePurseProvider = { 100_000_000.0 },
            maxSingleItemPursePercentProvider = { 50.0 },
        )
        engine.startAutoFlipPortfolio { excluded ->
            excludedSnapshots.add(excluded.toSet())
            listOf(cookie).filter { it.itemId !in excluded }
        }

        // Open Manage Orders (empty) -> selects Booster Cookie
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(50, (engine.tick(mainCat, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))

        // Navigate and click Confirm Buy Order
        nowMs += 100L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(45, (engine.tick(mainCat, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals("Booster Cookie", (engine.tick(null, true) as AutomationAction.TypeSignAndSubmit).text)
        nowMs += 100L
        assertEquals(11, (engine.tick(searchRes, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(15, (engine.tick(detail, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(16, (engine.tick(buyQty, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals("2", (engine.tick(null, true) as AutomationAction.TypeSignAndSubmit).text)
        nowMs += 100L
        assertEquals(12, (engine.tick(buyPrice, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(13, (engine.tick(buyConfirm, false) as AutomationAction.ClickSlot).slotIndex)

        // Screen closes before Buy Order Setup! arrives -> engine opens /bz -> Manage Orders (STALE empty frame!)
        nowMs += 100L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(50, (engine.tick(mainCat, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(ordersEmpty, false))

        // Now late Buy Order Setup! arrives WHILE stale empty Manage Orders is still on screen!
        nowMs += 200L
        engine.onChatMessage("[Bazaar] Buy Order Setup! 2x Booster Cookie for 26,810,229 coins.")
        val refreshAction = engine.tick(ordersEmpty, false)

        // Must bounce Go Back (slot 30) to refresh Manage Orders — NOT wipe activeOrderItemIds & place a duplicate buy!
        assertTrue(refreshAction is AutomationAction.ClickSlot, "Expected Go Back refresh click, got $refreshAction")
        assertEquals(ordersEmpty.goBackSlot, (refreshAction as AutomationAction.ClickSlot).slotIndex)
        assertEquals(1, excludedSnapshots.size, "Must NOT re-pick Booster Cookie before Manage Orders refreshes!")
    }

    @Test
    fun `2 Purse reservation prevents back-to-back stale-scoreboard overspend and releases once scoreboard drops`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainCat = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val detail = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T20:20:30Z",
                label = "detail-kismet",
                title = "Catacombs Misc. ➜ Kismet Feather",
                screenClass = "ContainerScreen",
                containerId = 51,
                totalSlots = 72,
                containerSlotCount = 36,
                slots = listOf(
                    CapturedSlot(10, 10, false, "minecraft:golden_horse_armor", 1, "Buy Instantly", emptyList()),
                    CapturedSlot(13, 13, false, "minecraft:feather", 1, "Kismet Feather", emptyList()),
                    CapturedSlot(15, 15, false, "minecraft:filled_map", 1, "Create Buy Order", emptyList()),
                    CapturedSlot(16, 16, false, "minecraft:map", 1, "Create Sell Offer", emptyList()),
                ),
            ),
        )
        val searchKismet = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T20:20:30Z",
                label = "search-kismet",
                title = "Bazaar ➜ \"Kismet Feather\"",
                screenClass = "ContainerScreen",
                containerId = 50,
                totalSlots = 90,
                containerSlotCount = 54,
                slots = listOf(CapturedSlot(11, 11, false, "minecraft:feather", 1, "Kismet Feather", emptyList())),
            ),
        )
        val buyQty = loadClassified("session-20261225-055812/005-how-many-do-you-want.json")
        val buyPrice = loadClassified("session-20261225-055812/006-how-much-do-you-want-to-pay.json")
        val confirmKismet = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T20:20:32Z",
                label = "confirm-kismet",
                title = "Confirm Buy Order",
                screenClass = "ContainerScreen",
                containerId = 52,
                totalSlots = 63,
                containerSlotCount = 27,
                slots = listOf(
                    CapturedSlot(
                        13,
                        13,
                        false,
                        "minecraft:filled_map",
                        1,
                        "Buy Order",
                        listOf("Price per unit: 1,200,000.0 coins", "Order: 13x Kismet Feather"),
                    ),
                ),
            ),
        )

        var nowMs = 1_000L
        var scoreboardPurse = 20_000_000.0 // Only 20M real cash!
        val kismet = makeCandidate("KISMET_FEATHER", "Kismet Feather", 1_200_000.0, 1_350_000.0, 13) // 15.6M
        val blazeRod = makeCandidate("ENCHANTED_BLAZE_ROD", "Enchanted Blaze Rod", 1_055_000.0, 1_135_000.0, 15) // 15.8M -> only 4.4M left!
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            maxOrderBudgetProvider = { 50_000_000.0 },
            livePurseProvider = { scoreboardPurse },
            portfolioCapitalProvider = { 200_000_000.0 },
            maxSingleItemPursePercentProvider = { 25.0 },
        )
        engine.startAutoFlipPortfolio { excluded ->
            listOf(kismet, blazeRod).filter { it.itemId !in excluded }
        }

        // Sweep Manage Orders -> picks Kismet Feather (13x @ 1.2M = 15.6M)
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(50, (engine.tick(mainCat, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        nowMs += 100L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(45, (engine.tick(mainCat, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals("Kismet Feather", (engine.tick(null, true) as AutomationAction.TypeSignAndSubmit).text)
        nowMs += 100L
        assertEquals(11, (engine.tick(searchKismet, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(15, (engine.tick(detail, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(16, (engine.tick(buyQty, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals("13", (engine.tick(null, true) as AutomationAction.TypeSignAndSubmit).text)
        nowMs += 100L
        assertEquals(12, (engine.tick(buyPrice, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(13, (engine.tick(confirmKismet, false) as AutomationAction.ClickSlot).slotIndex)

        // Setup arrives 100ms later while scoreboardPurse is STILL stale at 20M!
        nowMs += 100L
        engine.onChatMessage("[Bazaar] Buy Order Setup! 13x Kismet Feather for 15,600,000 coins.")
        val nextAction = engine.tick(null, false)
        assertTrue(nextAction is AutomationAction.SendCommand)
        // Must have sized Blaze Rod down to <= 4x (~4.22M) using reserved purse (20M - 15.6M = 4.4M), NOT 15x (15.8M)!
        assertTrue(engine.lastMessage.contains("4x Enchanted Blaze Rod"), "Expected <=4x Blaze Rod from reserved purse, got: ${engine.lastMessage}")
    }

    @Test
    fun `3 BUY_ORDER_PRICE insufficient coins lore and click caps cleanly skip item instead of looping forever`() {
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val mainCat = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val buyQty = loadClassified("session-20261225-055812/005-how-many-do-you-want.json")
        val buyPriceNormal = loadClassified("session-20261225-055812/006-how-much-do-you-want-to-pay.json")
        val buyPriceNoCoins = BazaarScreenClassifier.classify(
            ScreenCaptureDump(
                capturedAtUtc = "2026-12-30T20:20:36Z",
                label = "price-no-coins",
                title = "How much do you want to pay?",
                screenClass = "ContainerScreen",
                containerId = 60,
                totalSlots = 63,
                containerSlotCount = 27,
                slots = listOf(
                    CapturedSlot(
                        12,
                        12,
                        false,
                        "minecraft:gold_nugget",
                        1,
                        "Top Order +0.1",
                        listOf("Unit price: 1,055,000.1 coins", "You don't have enough coins!"),
                    ),
                ),
            ),
        )
        assertTrue(buyPriceNoCoins.hasInsufficientCoins)

        var nowMs = 1_000L
        val blazeRod = makeCandidate("ENCHANTED_BLAZE_ROD", "Enchanted Blaze Rod", 1_055_000.0, 1_135_000.0, 15)
        val notifications = ArrayList<String>()
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
            onNotification = { _, msg -> notifications.add(msg) },
        )
        engine.startAutoFlipPortfolio { listOf(blazeRod) }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(50, (engine.tick(mainCat, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))

        // (a) Insufficient coins lore immediately skips without clicking slot 12 at all!
        nowMs += 100L
        val skipAction = engine.tick(buyPriceNoCoins, false)
        assertEquals(AutomationAction.CloseScreen, skipAction)
        assertTrue(engine.isRunning(), "Auto mode must skip item and stay running")
        assertTrue(notifications.any { it.contains("Not enough coins", ignoreCase = true) })

        // (b) Silent server refusal (no lore text) caps clicks on BUY_ORDER_PRICE at MAX_BUY_PRICE_CLICKS (3) and skips!
        val engine2 = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
        )
        engine2.startAutoFlipPortfolio { listOf(blazeRod) }
        assertEquals("bz", (engine2.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(50, (engine2.tick(mainCat, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine2.tick(ordersEmpty, false))
        repeat(BazaarAutomationEngine.MAX_BUY_PRICE_CLICKS) {
            nowMs += 100L
            assertEquals(12, (engine2.tick(buyPriceNormal, false) as AutomationAction.ClickSlot).slotIndex)
        }
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine2.tick(buyPriceNormal, false))
        assertTrue(engine2.isRunning())

        // (c) Silent server refusal on BUY_ORDER_QTY caps clicks at MAX_BUY_QTY_CLICKS (4) and skips!
        val engine3 = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 50L },
        )
        engine3.startAutoFlipPortfolio { listOf(blazeRod) }
        assertEquals("bz", (engine3.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(50, (engine3.tick(mainCat, false) as AutomationAction.ClickSlot).slotIndex)
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine3.tick(ordersEmpty, false))
        repeat(BazaarAutomationEngine.MAX_BUY_QTY_CLICKS) {
            nowMs += 100L
            assertEquals(16, (engine3.tick(buyQty, false) as AutomationAction.ClickSlot).slotIndex)
        }
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine3.tick(buyQty, false))
        assertTrue(engine3.isRunning())
    }

    @Test
    fun `4 Transitional missing searchSlot and manageOrdersSlot wait to settle instead of hard-aborting`() {
        val mainCatSettled = loadClassified("session-20261225-055615/001-bazaar-oddities.json")
        val mainCatTransitional = mainCatSettled.copy(searchSlot = null, manageOrdersSlot = null)
        val ordersEmpty = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        val cand = makeCandidate("FUMING_POTATO_BOOK", "Fuming Potato Book", 1_400_000.0, 1_520_000.0, 5)

        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(clockMs = { nowMs }, actionDelayMsProvider = { 50L })
        engine.startAutoFlipPortfolio { listOf(cand) }
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)

        // Missing manageOrdersSlot on transitional frame must return None (NOT Aborted), then click slot 50 once settled!
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(mainCatTransitional, false))
        assertTrue(engine.isRunning())
        nowMs += 100L
        assertEquals(50, (engine.tick(mainCatSettled, false) as AutomationAction.ClickSlot).slotIndex)

        // Now move to BUY flow and verify missing searchSlot also waits instead of hard-aborting!
        nowMs += 100L
        assertEquals(AutomationAction.CloseScreen, engine.tick(ordersEmpty, false))
        nowMs += 100L
        assertEquals("bz", (engine.tick(null, false) as AutomationAction.SendCommand).command)
        nowMs += 100L
        assertEquals(AutomationAction.None, engine.tick(mainCatTransitional, false))
        assertTrue(engine.isRunning())
        nowMs += 100L
        assertEquals(45, (engine.tick(mainCatSettled, false) as AutomationAction.ClickSlot).slotIndex)
    }

    @Test
    fun `5 observeManageOrdersScreen prunes ghost manually-cancelled orders while keeping freshly placed orders within grace`() {
        var nowMs = 1_000L
        val engine = BazaarAutomationEngine(clockMs = { nowMs })
        engine.orderTracker.recordOrderPlaced("BUY", "Griffin Feather", 135_001.1, 182, nowMs)
        nowMs += 20_000L // past 10s grace
        engine.orderTracker.recordOrderPlaced("BUY", "Fuming Potato Book", 1_437_073.0, 10, nowMs) // fresh (0s old)

        val emptyOrders = loadClassified("session-20261225-055812/021-co-op-bazaar-orders.json").copy(activeOrders = emptyList())
        // First observation marks old missing order suspect; second observation >= 1s later confirms & prunes it!
        engine.observeManageOrdersScreen(emptyOrders)
        assertNotNull(engine.orderTracker.tracked("BUY", "Griffin Feather"), "Single transient frame must not immediately prune")
        nowMs += 1_500L
        engine.observeManageOrdersScreen(emptyOrders)

        assertNull(engine.orderTracker.tracked("BUY", "Griffin Feather"), "Old manually cancelled ghost order must be pruned")
        assertNotNull(engine.orderTracker.tracked("BUY", "Fuming Potato Book"), "Fresh order within grace window must be kept")
    }

    @Test
    fun `6 Escalating relist backoff (60s-120s-240s-480s) and stricter outbid proof stop Hydra Heart penny-war churn`() {
        var nowMs = 1_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })
        val hydraEntry = ActiveOrderEntry(12, "SELL", "Hydra Heart", 5, 0, 925_976.0, false, "SELL Hydra Heart", emptyList())
        tracker.recordOrderPlaced("SELL", "Hydra Heart", 925_976.0, 5, nowMs)
        nowMs += 65_000L

        // Single competitor with 9 items ahead (~6 min queue wait) and 0.1c undercut: must NOT cancel!
        val singleCompStatus = OutbidStatus("SELL", "Hydra Heart", 5, 925_976.0, 925_975.9, 0.1, ordersAhead = 1, itemsAhead = 9L)
        assertNull(
            tracker.shouldCancel(
                entry = hydraEntry,
                marketTopPrice = 925_975.9,
                nowMs = nowMs,
                outbidRelistCooldownSec = 60L,
                outbidStatus = singleCompStatus,
                sideHourlyVolume = 90.0, // 9 / 90 * 60 = 6.0 min wait, but only 1 order ahead!
            ),
            "Single competitor with <15 min wait and 0.1c undercut must NOT trigger outbid cancel",
        )

        // Two competitors with >= 5 min wait DOES trigger cancel on 1st outbid (after 60s):
        val twoCompStatus = OutbidStatus("SELL", "Hydra Heart", 5, 925_976.0, 925_975.8, 0.2, ordersAhead = 2, itemsAhead = 12L)
        assertEquals(
            CancelDecision.OUTBID,
            tracker.shouldCancel(hydraEntry, 925_975.8, nowMs, outbidRelistCooldownSec = 60L, outbidStatus = twoCompStatus, sideHourlyVolume = 90.0),
        )

        // After 1st outbid cancel -> 2nd relist requires 120s cooldown (2x 60s)!
        tracker.recordCancelled("SELL", "Hydra Heart", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 0, orderedQuantity = 5)
        tracker.recordOrderPlaced("SELL", "Hydra Heart", 925_975.7, 5, nowMs)
        nowMs += 90_000L
        assertNull(tracker.shouldCancel(hydraEntry, 925_975.5, nowMs, outbidRelistCooldownSec = 60L, outbidStatus = twoCompStatus, sideHourlyVolume = 90.0))
        nowMs += 35_000L // 125s total >= 120s
        assertEquals(
            CancelDecision.OUTBID,
            tracker.shouldCancel(hydraEntry, 925_975.5, nowMs, outbidRelistCooldownSec = 60L, outbidStatus = twoCompStatus, sideHourlyVolume = 90.0),
        )

        // After 2nd outbid cancel -> 3rd relist requires 240s cooldown (4x 60s)!
        tracker.recordCancelled("SELL", "Hydra Heart", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 0, orderedQuantity = 5)
        tracker.recordOrderPlaced("SELL", "Hydra Heart", 925_975.4, 5, nowMs)
        nowMs += 200_000L
        assertNull(tracker.shouldCancel(hydraEntry, 925_975.2, nowMs, outbidRelistCooldownSec = 60L, outbidStatus = twoCompStatus, sideHourlyVolume = 90.0))
        nowMs += 45_000L // 245s total >= 240s
        assertEquals(
            CancelDecision.OUTBID,
            tracker.shouldCancel(hydraEntry, 925_975.2, nowMs, outbidRelistCooldownSec = 60L, outbidStatus = twoCompStatus, sideHourlyVolume = 90.0),
        )

        // After 3rd outbid cancel -> 4th relist requires 480s cooldown (8x 60s)!
        tracker.recordCancelled("SELL", "Hydra Heart", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 0, orderedQuantity = 5)
        tracker.recordOrderPlaced("SELL", "Hydra Heart", 925_975.1, 5, nowMs)
        nowMs += 400_000L
        assertNull(tracker.shouldCancel(hydraEntry, 925_974.9, nowMs, outbidRelistCooldownSec = 60L, outbidStatus = twoCompStatus, sideHourlyVolume = 90.0))
        nowMs += 85_000L // 485s total >= 480s
        assertEquals(
            CancelDecision.OUTBID,
            tracker.shouldCancel(hydraEntry, 925_974.9, nowMs, outbidRelistCooldownSec = 60L, outbidStatus = twoCompStatus, sideHourlyVolume = 90.0),
        )
    }

    @Test
    fun `7 Live zero-fill BUY quarantine and low-fill SELL churn quarantine suppress BUY entry for 25m`() {
        var nowMs = 1_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })

        // (a) 2 zero-fill BUY outbids -> quarantines Booster Cookie for 25 minutes!
        val q1 = tracker.recordCancelled("BUY", "Booster Cookie", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 0, orderedQuantity = 2)
        assertNull(q1)
        nowMs += 60_000L
        val q2 = tracker.recordCancelled("BUY", "Booster Cookie", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 0, orderedQuantity = 2)
        assertNotNull(q2)
        assertTrue(q2!!.contains("Quarantined", ignoreCase = true))
        assertTrue(tracker.isEntrySuppressed("BUY", "Booster Cookie", nowMs + 20 * 60_000L))
        assertFalse(tracker.isEntrySuppressed("BUY", "Booster Cookie", nowMs + 26 * 60_000L))
        assertEquals(0.15, tracker.sessionItemScoreMultipliers(nowMs + 60_000L)["BOOSTER_COOKIE"]!!, 0.001)

        // (b) 3 SELL outbids with <25% filled -> quarantines Null Ovoid BUY re-entry for 25 minutes (SELL still allowed!)
        assertNull(tracker.recordCancelled("SELL", "Null Ovoid", 30L, nowMs, CancelDecision.OUTBID, filledQuantity = 1, orderedQuantity = 25))
        assertNull(tracker.recordCancelled("SELL", "Null Ovoid", 30L, nowMs + 10_000L, CancelDecision.OUTBID, filledQuantity = 1, orderedQuantity = 25))
        val sellQuarantine = tracker.recordCancelled("SELL", "Null Ovoid", 30L, nowMs + 20_000L, CancelDecision.OUTBID, filledQuantity = 1, orderedQuantity = 25)
        assertNotNull(sellQuarantine)
        assertTrue(sellQuarantine!!.contains("SELL outbids", ignoreCase = true))
        assertTrue(tracker.isEntrySuppressed("BUY", "Null Ovoid", nowMs + 20 * 60_000L))
        assertFalse(tracker.isEntrySuppressed("SELL", "Null Ovoid", nowMs + 20 * 60_000L))
    }

    @Test
    fun `8 FlipScorer caps buy quantity to 10m of sell-side flow and penalizes dense top-of-book walls`() {
        val cfg = ModConfig(
            flipStyle = FlipStyle.ACTIVE,
            estimatedFillShare = 0.50,
            minMarginCoins = 100.0,
            minMarginPercent = 0.5,
            minHourlyVolume = 15.0,
            minEstimatedProfitPerHour = 10_000.0,
            minEstimatedTotalProfitCoins = 1_000.0,
            maxOrderBudgetCoins = 50_000_000.0,
            requireVerifiedBazaarCatalog = false,
            excludeManipulatedFlips = false,
        )
        // With sellVolumePerHour=120/hr and estimatedFillShare=0.50, budget/volume/style caps all allow >20 units,
        // so the 10-minute sell-side flow cap strictly caps recommendedQuantity to <= 20 units!
        val cleanBookQuote = BazaarQuote(
            itemId = "NULL_OVOID",
            displayName = "Null Ovoid",
            buyOrderPrice = 150_000.0,
            sellOfferPrice = 172_000.0,
            buyVolumePerHour = 240.0,
            sellVolumePerHour = 120.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            nearTopBuyOrders = 1,
            nearTopSellOrders = 1,
            sellOfferLevels = listOf(
                OrderBookLevel(172_000.0, 2L, 1),
                OrderBookLevel(175_000.0, 10L, 2),
            ),
        )
        val walledBookQuote = cleanBookQuote.copy(
            sellOfferLevels = listOf(
                OrderBookLevel(172_000.0, 40L, 4),
                OrderBookLevel(172_200.0, 60L, 4),
                OrderBookLevel(172_500.0, 80L, 5), // 13 orders & 180 units (90m of sell flow) within 0.5% of top sell!
            ),
        )

        val cleanCand = FlipScorer.evaluateQuote(cleanBookQuote, cfg, livePurse = 100_000_000.0)
        val walledCand = FlipScorer.evaluateQuote(walledBookQuote, cfg, livePurse = 100_000_000.0)
        assertNotNull(cleanCand)
        assertNotNull(walledCand)
        assertTrue(cleanCand!!.recommendedQuantity <= 20, "Expected <= 20 units (10m of 120/hr sell flow), got ${cleanCand.recommendedQuantity}")
        assertTrue(walledCand!!.score < cleanCand.score * 0.70, "Dense top-of-book wall must heavily penalize score (${walledCand.score} vs ${cleanCand.score})")
        assertTrue(walledCand.scoreFormulaSummary.contains("wall="), "Expected wall penalty in score summary: ${walledCand.scoreFormulaSummary}")
    }
}
