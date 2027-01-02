package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarChatEvent
import com.bazaarflipper.client.BazaarChatParser
import com.bazaarflipper.client.BazaarOrderTracker
import com.bazaarflipper.client.BazaarScreenKind
import com.bazaarflipper.client.BazaarViewMode
import com.bazaarflipper.client.CancelDecision
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.client.OutbidStatus
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.engine.FlipCandidate
import com.bazaarflipper.telemetry.SupportBundleExporter
import com.bazaarflipper.telemetry.SupportBundleInput
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.zip.ZipFile

class V034QuarantineAndChurnFixesTest {

    private fun sampleCandidate(id: String, name: String): FlipCandidate = FlipCandidate(
        itemId = id,
        displayName = name,
        buyOrderPrice = 360_000.0,
        sellOfferPrice = 385_000.0,
        entryBuyPrice = 360_000.1,
        exitSellPrice = 384_999.9,
        grossSpread = 24_999.8,
        taxRate = 0.0125,
        taxPerUnit = 4_812.5,
        netProfitPerUnit = 20_187.3,
        netMarginPercent = 5.6,
        effectiveHourlyVolume = 120.0,
        volumeUnknown = false,
        buyOrderCount = 5,
        sellOrderCount = 5,
        recommendedQuantity = 10,
        capitalRequired = 3_600_001.0,
        capitalVelocity = 4.0,
        estimatedTotalProfit = 201_873.0,
        estimatedProfitPerHour = 800_000.0,
        score = 500_000.0,
    )

    private fun emptyManageOrders(containerId: Int): ClassifiedBazaarScreen = ClassifiedBazaarScreen(
        kind = BazaarScreenKind.MANAGE_ORDERS,
        title = "Co-op Bazaar Orders",
        containerId = containerId,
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

    @Test
    fun `84 minor fast BUY undercuts do not quarantine top flips, 3 real strikes quarantine 10m, and clearAllQuarantines resets`() {
        var nowMs = 10_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })

        // Repeat 5 fast 0.3-coin undercuts (<3m age, <0.5% move) on Heavy Pearl -> NEVER quarantines!
        repeat(5) {
            tracker.recordOrderPlaced("BUY", "Heavy Pearl", 361_500.0, 26, nowMs)
            nowMs += 60_000L // 1 minute age (< 3m)
            val q = tracker.recordCancelled(
                side = "BUY",
                itemName = "Heavy Pearl",
                cancelSuppressSec = 30L,
                nowMs = nowMs,
                decision = CancelDecision.OUTBID,
                filledQuantity = 0,
                orderedQuantity = 26,
                outbidMovePercent = 0.0001, // 0.3 coins on 361k
            )
            assertNull(q, "Minor fast 0.3-coin undercut must not trigger quarantine")
            assertFalse(tracker.isQuarantined("Heavy Pearl", nowMs))
        }

        // 3 real zero-fill strikes (rested >= 3m or moved >= 0.5%) -> quarantines for 10m!
        repeat(2) {
            tracker.recordOrderPlaced("BUY", "Heavy Pearl", 361_500.0, 26, nowMs)
            nowMs += 200_000L // > 3m rested
            assertNull(
                tracker.recordCancelled("BUY", "Heavy Pearl", 30L, nowMs, CancelDecision.OUTBID, 0, 26, outbidMovePercent = 0.1),
            )
        }
        tracker.recordOrderPlaced("BUY", "Heavy Pearl", 361_500.0, 26, nowMs)
        nowMs += 200_000L
        val warn = tracker.recordCancelled("BUY", "Heavy Pearl", 30L, nowMs, CancelDecision.OUTBID, 0, 26, outbidMovePercent = 0.1)
        assertNotNull(warn)
        assertTrue(warn!!.contains("10m"))
        assertTrue(tracker.isQuarantined("Heavy Pearl", nowMs))

        // Fresh user start clears all quarantines cleanly!
        assertEquals(1, tracker.clearAllQuarantines(nowMs))
        assertFalse(tracker.isQuarantined("Heavy Pearl", nowMs))
        assertEquals(0, tracker.activeQuarantinedCount(nowMs))
    }

    @Test
    fun `85 starvation relief valve releases earliest eligible quarantined flip to backfill idle slots and reports Quarantined limiter`() {
        var nowMs = 100_000L
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            stuckTimeoutMs = 600_000L,
            thinkPauseEnabledProvider = { false },
            livePurseProvider = { 100_000_000.0 },
            maxOrderBudgetProvider = { 25_000_000.0 },
            maxActiveOrdersProvider = { 11 },
            itemQuoteFreshProvider = { true },
            freeInventorySlotsProvider = { 30 },
        )
        val candA = sampleCandidate("HEAVY_PEARL", "Heavy Pearl")
        val candB = sampleCandidate("CANE_KNOT", "Cane Knot")

        // Quarantine both passing candidates (candA first, candB 30s later).
        repeat(3) {
            engine.orderTracker.recordCancelled("BUY", "Heavy Pearl", 30L, nowMs, CancelDecision.OUTBID, 0, 10)
        }
        nowMs += 30_000L
        repeat(3) {
            engine.orderTracker.recordCancelled("BUY", "Cane Knot", 30L, nowMs, CancelDecision.OUTBID, 0, 10)
        }

        engine.startAutoFlipPortfolio { listOf(candA, candB) }
        // Right after quarantine (< 2m min elapsed), starvation relief waits and reports "Quarantined: 2".
        nowMs += 40_000L // past 30s cancel cooldown, still < 120s min starvation release age
        engine.tick(emptyManageOrders(1), false)
        assertEquals(0, engine.lastUsableCandidateCount)
        assertEquals("Quarantined: 2", engine.lastBuyCapitalLimiter)

        // Once earliest quarantine (Heavy Pearl) passes 120s elapsed, starvation relief releases it and starts BUY!
        nowMs += 100_000L
        val act = engine.tick(emptyManageOrders(2), false)
        assertEquals(AutomationAction.CloseScreen, act, "Starvation relief should release Heavy Pearl and begin BUY navigation")
        assertFalse(engine.orderTracker.isQuarantined("Heavy Pearl", nowMs))
        assertTrue(engine.orderTracker.isQuarantined("Cane Knot", nowMs))
        assertEquals(1, engine.lastUsableCandidateCount)

        // Unaffordable quarantined candidate MUST NOT have its quarantine wiped by starvation relief!
        var brokeNowMs = 500_000L
        val brokeEngine = BazaarAutomationEngine(
            clockMs = { brokeNowMs },
            actionDelayMsProvider = { 0L },
            stuckTimeoutMs = 600_000L,
            thinkPauseEnabledProvider = { false },
            livePurseProvider = { 10_000.0 }, // far below candA's 360k unit price!
            maxOrderBudgetProvider = { 25_000_000.0 },
            maxActiveOrdersProvider = { 11 },
            itemQuoteFreshProvider = { true },
            freeInventorySlotsProvider = { 30 },
        )
        repeat(3) {
            brokeEngine.orderTracker.recordCancelled("BUY", "Heavy Pearl", 30L, brokeNowMs, CancelDecision.OUTBID, 0, 10)
        }
        brokeEngine.startAutoFlipPortfolio { listOf(candA) }
        brokeNowMs += 200_000L // past 120s min starvation release age
        brokeEngine.tick(emptyManageOrders(3), false)
        assertTrue(
            brokeEngine.orderTracker.isQuarantined("Heavy Pearl", brokeNowMs),
            "Starvation relief must NOT wipe quarantine for an unaffordable item",
        )
    }

    @Test
    fun `87 BazaarChatParser parses PriceRejected and engine immediately rolls back BUY and SELL submissions`() {
        val parsed = BazaarChatParser.parse("[Bazaar] This price doesn't work.")
        assertTrue(parsed is BazaarChatEvent.PriceRejected)
        assertTrue(BazaarChatParser.shouldForwardToEngine("[Bazaar] This price doesn't work."))

        var nowMs = 50_000L
        var reverted = 0.0
        val engine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            stuckTimeoutMs = 600_000L,
            thinkPauseEnabledProvider = { false },
            livePurseProvider = { 50_000_000.0 },
            maxOrderBudgetProvider = { 10_000_000.0 },
            onTradeVolumeReverted = { reverted += it },
        )
        assertNull(engine.startBuyOrder("Precursor Apparatus", 10))
        engine.tick(null, false)
        val confirmBuy = ClassifiedBazaarScreen(
            kind = BazaarScreenKind.CONFIRM_BUY_ORDER,
            title = "Confirm Buy Order",
            containerId = 20,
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
            confirmUnitPrice = 280_000.0,
            confirmQuantity = 10,
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = null,
            hasCooldownWarning = false,
            warningCountdownActive = false,
            warningReadyToConfirm = false,
            activeOrders = emptyList(),
            itemName = "Precursor Apparatus",
            slots = emptyList(),
            isManageOrdersLoaded = true,
        )
        nowMs += 50L
        assertTrue(engine.tick(confirmBuy, false) is AutomationAction.ClickSlot)
        assertNotNull(engine.orderTracker.tracked("BUY", "Precursor Apparatus"))

        // Server rejects price -> immediate rollback + suppression + clean stop in single-order mode!
        nowMs += 50L
        engine.onChatMessage("[Bazaar] This price doesn't work.")
        assertNull(engine.orderTracker.tracked("BUY", "Precursor Apparatus"))
        assertTrue(engine.orderTracker.isSuppressed("BUY", "Precursor Apparatus", nowMs))
        assertTrue(reverted > 0.0)
    }

    @Test
    fun `86 slow-selling SELL offers resist tiny 0_1-coin cancel churn until scaled rest period elapses`() {
        var nowMs = 100_000L
        val tracker = BazaarOrderTracker(clockMs = { nowMs })
        val kuudraSell = ActiveOrderEntry(
            slotIndex = 10,
            side = "SELL",
            itemName = "Kuudra Tentacle",
            orderAmount = 5,
            filledAmount = 0,
            pricePerUnit = 1_500_000.0,
            isFilled = false,
            rawTitle = "SELL Kuudra Tentacle",
            lore = emptyList(),
        )
        tracker.recordOrderPlaced("SELL", "Kuudra Tentacle", 1_500_000.0, 5, nowMs)

        // After 60s (> normal 45s cooldown), tiny 0.1-coin undercut on slow 25/h item must NOT cancel yet!
        nowMs += 60_000L
        val tinyUndercut = OutbidStatus("SELL", "Kuudra Tentacle", 5, 1_500_000.0, 1_499_999.9, 0.1, ordersAhead = 2, itemsAhead = 5L)
        assertNull(
            tracker.shouldCancel(
                entry = kuudraSell,
                marketTopPrice = 1_499_999.9,
                nowMs = nowMs,
                outbidRelistCooldownSec = 45L,
                outbidStatus = tinyUndercut,
                sideHourlyVolume = 25.0,
                hasFreshQuote = true,
                quoteTimestampMs = nowMs,
            ),
            "Slow-selling Kuudra Tentacle must not cancel after 60s on a 0.1-coin undercut",
        )

        // Real >=0.5% price drop still cancels immediately once cooldown passes!
        val realDrop = OutbidStatus("SELL", "Kuudra Tentacle", 5, 1_500_000.0, 1_490_000.0, 10_000.0, ordersAhead = 2, itemsAhead = 5L)
        assertEquals(
            CancelDecision.OUTBID,
            tracker.shouldCancel(
                entry = kuudraSell,
                marketTopPrice = 1_490_000.0,
                nowMs = nowMs,
                outbidRelistCooldownSec = 45L,
                outbidStatus = realDrop,
                sideHourlyVolume = 25.0,
                hasFreshQuote = true,
                quoteTimestampMs = nowMs,
            ),
        )
    }

    @Test
    fun `83 SupportBundleExporter writes usable_flips, buy_capital_limiter, quarantined_items, and filter_rejections`() {
        val dir = Files.createTempDirectory("bf-support-83")
        try {
            val res = SupportBundleExporter.export(
                SupportBundleInput(
                    modConfigDir = dir,
                    appConfig = AppConfig(),
                    modVersion = "0.3.4",
                    minecraftVersion = "26.3",
                    loaderVersion = "0.20.1",
                    javaVersion = "25",
                    bazaarQuoteCount = 2260,
                    passingFlipCount = 7,
                    usableFlipCount = 2,
                    buyCapitalLimiter = "Quarantined: 5",
                    quarantinedItems = listOf("Heavy Pearl (480s left, 3 zero-fill BUY outbids)"),
                    filterRejectionCounts = mapOf("PROFIT_PER_HOUR" to 1900, "MARGIN_PERCENT" to 210),
                    activeOrdersCount = 2,
                ),
            )
            ZipFile(res.bundlePath.toFile()).use { zip ->
                val summaryEntry = zip.entries().asSequence().first { it.name.endsWith("/summary.txt") }
                val text = zip.getInputStream(summaryEntry).readAllBytes().toString(StandardCharsets.UTF_8)
                assertTrue(text.contains("usable_flips: 2"))
                assertTrue(text.contains("buy_capital_limiter: Quarantined: 5"))
                assertTrue(text.contains("quarantined_items (1):"))
                assertTrue(text.contains("Heavy Pearl (480s left, 3 zero-fill BUY outbids)"))
                assertTrue(text.contains("filter_rejections:"))
                assertTrue(text.contains("PROFIT_PER_HOUR: 1900"))
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
