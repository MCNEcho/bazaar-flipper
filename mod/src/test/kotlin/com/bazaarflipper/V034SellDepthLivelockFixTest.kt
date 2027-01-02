package com.bazaarflipper

import com.bazaarflipper.client.ActiveOrderEntry
import com.bazaarflipper.client.AutomationAction
import com.bazaarflipper.client.BazaarAutomationEngine
import com.bazaarflipper.client.BazaarScreenKind
import com.bazaarflipper.client.BazaarViewMode
import com.bazaarflipper.client.ClassifiedBazaarScreen
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.HybridMarketSource
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.market.MarketSource
import com.bazaarflipper.market.OrderBookLevel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V034SellDepthLivelockFixTest {

    private class StaticSource(private val snap: MarketSnapshot) : MarketSource {
        override val sourceId: String = snap.sourceId
        override fun latestSnapshot(): MarketSnapshot = snap
        override fun requestRefresh() = Unit
    }

    private fun manageOrdersScreen(activeOrders: List<ActiveOrderEntry>, cid: Int = 10): ClassifiedBazaarScreen =
        ClassifiedBazaarScreen(
            kind = BazaarScreenKind.MANAGE_ORDERS,
            title = "Co-op Bazaar Orders",
            containerId = cid,
            containerSlotCount = 36,
            viewMode = BazaarViewMode.ADVANCED,
            viewModeToggleSlot = null,
            settingsSlot = null,
            searchSlot = null,
            manageOrdersSlot = null,
            goBackSlot = 30,
            nextPageSlot = null,
            claimAllCoinsSlot = 32,
            claimAllCoinsHasCoins = false,
            confirmUnitPrice = null,
            orderOptionCollectSlot = null,
            orderOptionCancelSlot = null,
            hasCooldownWarning = false,
            warningCountdownActive = false,
            warningReadyToConfirm = false,
            activeOrders = activeOrders,
            itemName = null,
            slots = emptyList(),
            isManageOrdersLoaded = true,
        )

    @Test
    fun `90 HybridMarketSource only flags sellDepthInvalidatedByGui on sharp 8pct bait drops, not minor landing-page ticks`() {
        val apiTs = 100_000L
        val guiTs = 103_000L
        val apiStonks = BazaarQuote(
            itemId = "STOCK_OF_STONKS",
            displayName = "Stock of Stonks",
            buyOrderPrice = 3_570_000.0,
            sellOfferPrice = 3_620_000.0,
            buyVolumePerHour = 120.0,
            sellVolumePerHour = 120.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = apiTs,
            sellOfferLevels = listOf(
                OrderBookLevel(3_620_000.0, 5L, 1),
                OrderBookLevel(3_625_000.0, 10L, 2),
            ),
            secondSellOfferPrice = 3_625_000.0,
        )

        // 1. Minor 10-coin landing-page tick from 'Bazaar -> Oddities' MUST NOT set sellDepthInvalidatedByGui!
        val minorGuiStonks = BazaarQuote(
            itemId = "STOCK_OF_STONKS",
            displayName = "Stock of Stonks",
            buyOrderPrice = 3_570_005.0,
            sellOfferPrice = 3_619_990.0, // -0.0003% normal move
            buyVolumePerHour = null,
            sellVolumePerHour = null,
            buyOrderCount = 0,
            sellOrderCount = 0,
            capturedAtEpochMs = guiTs,
        )
        val minorHybrid = HybridMarketSource(
            apiSource = StaticSource(MarketSnapshot("api", apiTs, mapOf("STOCK_OF_STONKS" to apiStonks), apiTs)),
            guiSource = StaticSource(MarketSnapshot("gui", guiTs, mapOf("STOCK_OF_STONKS" to minorGuiStonks), guiTs)),
            modeProvider = { MarketSourceMode.HYBRID },
        )
        val minorMerged = minorHybrid.latestSnapshot()!!.quotes["STOCK_OF_STONKS"]!!
        assertFalse(minorMerged.sellDepthInvalidatedByGui, "Minor landing-page sell tick must not set sellDepthInvalidatedByGui")
        assertFalse(minorMerged.buyDepthInvalidatedByGui, "Minor landing-page buy tick must not set buyDepthInvalidatedByGui")
        assertTrue(minorMerged.sellOfferLevels.isEmpty(), "Stale API book levels must still clear when GUI price moved")

        // 2. Sharp >=8% thin-bait drop MUST still flag sellDepthInvalidatedByGui = true!
        val baitGuiStonks = minorGuiStonks.copy(sellOfferPrice = 3_200_000.0) // -11.6% drop
        val baitHybrid = HybridMarketSource(
            apiSource = StaticSource(MarketSnapshot("api", apiTs, mapOf("STOCK_OF_STONKS" to apiStonks), apiTs)),
            guiSource = StaticSource(MarketSnapshot("gui", guiTs, mapOf("STOCK_OF_STONKS" to baitGuiStonks), guiTs)),
            modeProvider = { MarketSourceMode.HYBRID },
        )
        assertTrue(baitHybrid.latestSnapshot()!!.quotes["STOCK_OF_STONKS"]!!.sellDepthInvalidatedByGui)

        // 3. P1 regression: when API level 1 is ALREADY thin bait (80 vs level-2 100) and GUI ticks slightly (79.9),
        //    comparing against level-2 (100) MUST still keep sellDepthInvalidatedByGui = true (and symmetric for BUY)!
        val apiPreExistingBait = BazaarQuote(
            itemId = "PRE_BAIT",
            displayName = "Pre Bait",
            buyOrderPrice = 120.0,
            sellOfferPrice = 80.0,
            buyVolumePerHour = 100.0,
            sellVolumePerHour = 100.0,
            buyOrderCount = 5,
            sellOrderCount = 5,
            capturedAtEpochMs = apiTs,
            secondBuyOrderPrice = 100.0,
            secondSellOfferPrice = 100.0,
        )
        val guiSlightTickOnBait = BazaarQuote(
            itemId = "PRE_BAIT",
            displayName = "Pre Bait",
            buyOrderPrice = 120.1,
            sellOfferPrice = 79.9,
            buyVolumePerHour = null,
            sellVolumePerHour = null,
            buyOrderCount = 0,
            sellOrderCount = 0,
            capturedAtEpochMs = guiTs,
        )
        val preBaitHybrid = HybridMarketSource(
            apiSource = StaticSource(MarketSnapshot("api", apiTs, mapOf("PRE_BAIT" to apiPreExistingBait), apiTs)),
            guiSource = StaticSource(MarketSnapshot("gui", guiTs, mapOf("PRE_BAIT" to guiSlightTickOnBait), guiTs)),
            modeProvider = { MarketSourceMode.HYBRID },
        )
        val preBaitMerged = preBaitHybrid.latestSnapshot()!!.quotes["PRE_BAIT"]!!
        assertTrue(preBaitMerged.sellDepthInvalidatedByGui, "Slight GUI tick on pre-existing API SELL bait must keep depth invalidated")
        assertTrue(preBaitMerged.buyDepthInvalidatedByGui, "Slight GUI tick on pre-existing API BUY bait must keep depth invalidated")
    }

    @Test
    fun `90 depth-invalidated held item in slot 0 never blocks Manage Orders cancels and never starves other held items`() {
        var nowMs = 500_000L
        val stonksInvalidated = BazaarQuote(
            itemId = "STOCK_OF_STONKS",
            displayName = "Stock of Stonks",
            buyOrderPrice = 3_570_000.0,
            sellOfferPrice = 3_100_000.0,
            buyVolumePerHour = 120.0,
            sellVolumePerHour = 120.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs,
            sellDepthInvalidatedByGui = true,
        )
        val figstoneHealthy = BazaarQuote(
            itemId = "FIGSTONE",
            displayName = "Figstone",
            buyOrderPrice = 401_000.0,
            sellOfferPrice = 435_000.0,
            buyVolumePerHour = 200.0,
            sellVolumePerHour = 200.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs,
            sellDepthInvalidatedByGui = false,
        )
        val rubyOutbidQuote = BazaarQuote(
            itemId = "FLAWLESS_RUBY_GEMSTONE",
            displayName = "Flawless Ruby Gemstone",
            buyOrderPrice = 2_120_000.0, // outbid by 20k!
            sellOfferPrice = 2_250_000.0,
            buyVolumePerHour = 100.0,
            sellVolumePerHour = 100.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
            capturedAtEpochMs = nowMs,
            buyOrderLevels = listOf(OrderBookLevel(2_120_000.0, 10L, 5)),
        )

        // (a) When ONLY Stock of Stonks is held and depth-invalidated, Manage Orders MUST NOT skip outbid cancels!
        val cancelEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            outbidRelistCooldownSecProvider = { 0L },
            heldSellItemsProvider = { listOf("Stock of Stonks") },
            marketQuoteProvider = { name ->
                when (name) {
                    "Stock of Stonks" -> stonksInvalidated
                    "Flawless Ruby Gemstone" -> rubyOutbidQuote
                    else -> null
                }
            },
            marketTopPriceProvider = { side, name ->
                if (name == "Flawless Ruby Gemstone" && side == "BUY") 2_120_000.0 else null
            },
        )
        cancelEngine.orderTracker.recordOrderPlaced("BUY", "Flawless Ruby Gemstone", 2_100_000.0, 2, nowMs - 120_000L)
        cancelEngine.startAutoFlipPortfolio { emptyList() }
        val outbidRuby = ActiveOrderEntry(
            slotIndex = 19,
            side = "BUY",
            itemName = "Flawless Ruby Gemstone",
            orderAmount = 2,
            filledAmount = 0,
            pricePerUnit = 2_100_000.0,
            isFilled = false,
            rawTitle = "BUY Flawless Ruby Gemstone",
            lore = emptyList(),
        )
        val cancelAct = cancelEngine.tick(manageOrdersScreen(listOf(outbidRuby), cid = 11), false)
        assertTrue(
            cancelAct is AutomationAction.ClickSlot && cancelAct.slotIndex == 19,
            "Manage Orders must cancel outbid Flawless Ruby Gemstone even while Stock of Stonks is depth-invalidated, got $cancelAct",
        )

        // (b) When Stock of Stonks (slot 0, depth-invalidated) AND Figstone (slot 1, healthy) are both held,
        //     tryStartNextInventorySell MUST skip Stock of Stonks and sell Figstone instead of deadlocking!
        val sellEngine = BazaarAutomationEngine(
            clockMs = { nowMs },
            actionDelayMsProvider = { 0L },
            thinkPauseEnabledProvider = { false },
            heldSellItemsProvider = { listOf("Stock of Stonks", "Figstone") },
            marketQuoteProvider = { name ->
                when (name) {
                    "Stock of Stonks" -> stonksInvalidated
                    "Figstone" -> figstoneHealthy
                    else -> null
                }
            },
            marketTopPriceProvider = { side, name ->
                if (name == "Figstone" && side == "SELL") 435_000.0 else null
            },
        )
        sellEngine.startAutoFlipPortfolio { emptyList() }
        val sellAct = sellEngine.tick(manageOrdersScreen(emptyList(), cid = 12), false)
        assertTrue(
            sellAct is AutomationAction.ClickSlot && sellAct.reason.contains("Figstone"),
            "Engine must skip depth-invalidated Stock of Stonks and sell healthy Figstone, got $sellAct",
        )
    }
}
