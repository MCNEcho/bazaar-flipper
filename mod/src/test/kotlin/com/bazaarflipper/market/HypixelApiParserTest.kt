package com.bazaarflipper.market

import com.bazaarflipper.config.MarketSourceMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HypixelApiParserTest {
    @Test
    fun `parses Hypixel Bazaar v2 JSON preferring top-of-book summaries and falling back to quick_status`() {
        val json = """
            {
              "success": true,
              "lastUpdated": 1735100000000,
              "products": {
                "ENCHANTED_GOLD": {
                  "product_id": "ENCHANTED_GOLD",
                  "buy_summary": [
                    { "amount": 64, "pricePerUnit": 950.5, "orders": 2 },
                    { "amount": 128, "pricePerUnit": 955.0, "orders": 4 }
                  ],
                  "sell_summary": [
                    { "amount": 32, "pricePerUnit": 900.2, "orders": 1 }
                  ],
                  "quick_status": {
                    "productId": "ENCHANTED_GOLD",
                    "buyPrice": 960.0,
                    "sellPrice": 890.0,
                    "buyVolume": 1000,
                    "sellVolume": 2000,
                    "buyMovingWeek": 16800,
                    "sellMovingWeek": 33600,
                    "buyOrders": 42,
                    "sellOrders": 19
                  }
                },
                "EMPTY_SUMMARY": {
                  "product_id": "EMPTY_SUMMARY",
                  "buy_summary": [],
                  "sell_summary": [],
                  "quick_status": {
                    "productId": "EMPTY_SUMMARY",
                    "buyPrice": 120.0,
                    "sellPrice": 100.0,
                    "buyMovingWeek": 1680,
                    "sellMovingWeek": 840,
                    "buyOrders": 5,
                    "sellOrders": 3
                  }
                }
              }
            }
        """.trimIndent()

        val snap = HypixelBazaarApiSource.parseBazaarResponse(json)
        assertEquals(1735100000000L, snap.capturedAtEpochMs)
        assertEquals(2, snap.quotes.size)

        val gold = snap.quotes.getValue("ENCHANTED_GOLD_INGOT")
        assertEquals("Enchanted Gold Ingot", gold.displayName)
        assertEquals(950.5, gold.sellOfferPrice, 1e-9)
        assertEquals(900.2, gold.buyOrderPrice, 1e-9)
        assertEquals(100.0, gold.sellVolumePerHour!!, 1e-9)
        assertEquals(200.0, gold.buyVolumePerHour!!, 1e-9)
        assertEquals(42, gold.sellOrderCount)
        assertEquals(19, gold.buyOrderCount)

        val fallback = snap.quotes.getValue("EMPTY_SUMMARY")
        assertEquals(120.0, fallback.sellOfferPrice, 1e-9)
        assertEquals(100.0, fallback.buyOrderPrice, 1e-9)
        assertEquals(10.0, fallback.sellVolumePerHour!!, 1e-9)
        assertEquals(5.0, fallback.buyVolumePerHour!!, 1e-9)
    }

    @Test
    fun `rejects Bazaar v2 response with success false`() {
        assertThrows(IllegalArgumentException::class.java) {
            HypixelBazaarApiSource.parseBazaarResponse("""{"success":false,"cause":"Invalid API key"}""")
        }
    }

    @Test
    fun `parses Hypixel Auctions v2 page, computes lowestBinByItemName, and parses ended auctions`() {
        val auctionsJson = """
            {
              "success": true,
              "page": 0,
              "totalPages": 3,
              "totalAuctions": 2500,
              "lastUpdated": 1735100001000,
              "auctions": [
                {
                  "uuid": "a1",
                  "item_name": "Hyperion",
                  "tier": "MYTHIC",
                  "category": "weapon",
                  "bin": true,
                  "starting_bid": 1500000000,
                  "highest_bid_amount": 0,
                  "start": 1,
                  "end": 2,
                  "claimed": false,
                  "item_lore": "Wither Impact"
                },
                {
                  "uuid": "a2",
                  "item_name": "Hyperion",
                  "tier": "MYTHIC",
                  "category": "weapon",
                  "bin": true,
                  "starting_bid": 1400000000,
                  "highest_bid_amount": 0,
                  "start": 1,
                  "end": 2,
                  "claimed": false,
                  "item_lore": ""
                },
                {
                  "uuid": "a3",
                  "item_name": "Hyperion",
                  "tier": "MYTHIC",
                  "category": "weapon",
                  "bin": true,
                  "starting_bid": 999,
                  "highest_bid_amount": 0,
                  "start": 1,
                  "end": 2,
                  "claimed": true,
                  "item_lore": ""
                },
                {
                  "uuid": "a4",
                  "item_name": "Aspect of the Void",
                  "tier": "EPIC",
                  "category": "weapon",
                  "bin": false,
                  "starting_bid": 5000000,
                  "highest_bid_amount": 7500000,
                  "start": 1,
                  "end": 2,
                  "claimed": false,
                  "item_lore": ""
                }
              ]
            }
        """.trimIndent()

        val endedJson = """
            {
              "success": true,
              "lastUpdated": 1735100002000,
              "auctions": [
                {
                  "auction_id": "e1",
                  "seller": "s1",
                  "buyer": "b1",
                  "timestamp": 1735100001500,
                  "price": 1420000000,
                  "bin": true
                }
              ]
            }
        """.trimIndent()

        val page = HypixelAuctionApiSource.parseAuctionsPage(auctionsJson)
        val ended = HypixelAuctionApiSource.parseEndedAuctions(endedJson)
        val snap = AuctionSnapshot(
            capturedAtEpochMs = page.lastUpdatedEpochMs,
            totalAuctions = page.totalAuctions,
            totalPages = page.totalPages,
            pagesFetched = 1,
            listings = page.auctions,
            recentEndedSales = ended,
        )

        assertEquals(3, snap.totalPages)
        assertEquals(2500, snap.totalAuctions)
        assertEquals(4, snap.listings.size)
        assertEquals(7_500_000L, snap.listings.first { it.uuid == "a4" }.price)
        assertEquals(mapOf("Hyperion" to 1_400_000_000L), snap.lowestBinByItemName())
        assertEquals(1, snap.recentEndedSales.size)
        assertEquals(1_420_000_000L, snap.recentEndedSales.single().price)
    }

    @Test
    fun `HybridMarketSource respects mode and preserves API volume when overlaid with fresher GUI quotes`() {
        var mode = MarketSourceMode.HYBRID

        val apiQuote = BazaarQuote("ENCHANTED_WHEAT", "Enchanted Wheat", 430.0, 680.0, 1000.0, 500.0, 50, 40)
        val guiQuoteNewer = BazaarQuote("ENCHANTED_WHEAT", "Enchanted Wheat", 435.2, 681.1, null, null, 1, 1)
        val guiOnly = BazaarQuote("CUSTOM_ITEM", "Custom Item", 10.0, 20.0, null, null, 1, 1)

        val apiSnap = MarketSnapshot("api", 1000L, mapOf(apiQuote.itemId to apiQuote))
        val guiSnap = MarketSnapshot("gui", 2000L, mapOf(guiQuoteNewer.itemId to guiQuoteNewer, guiOnly.itemId to guiOnly))

        val apiSource = object : MarketSource {
            override val sourceId = "api"
            override fun latestSnapshot() = apiSnap
            override fun requestRefresh() {}
        }
        val guiSource = object : MarketSource {
            override val sourceId = "gui"
            override fun latestSnapshot() = guiSnap
            override fun requestRefresh() {}
        }

        val hybrid = HybridMarketSource(apiSource, guiSource, modeProvider = { mode })

        val merged = hybrid.latestSnapshot()
        assertNotNull(merged)
        merged!!
        assertEquals(2, merged.quotes.size)
        val wheat = merged.quotes.getValue("ENCHANTED_WHEAT")
        assertEquals(435.2, wheat.buyOrderPrice, 1e-9)
        assertEquals(681.1, wheat.sellOfferPrice, 1e-9)
        assertEquals(1000.0, wheat.buyVolumePerHour!!, 1e-9)
        assertEquals(500.0, wheat.sellVolumePerHour!!, 1e-9)
        assertTrue("CUSTOM_ITEM" in merged.quotes)

        mode = MarketSourceMode.API
        val apiOnly = hybrid.latestSnapshot()!!
        assertEquals(1, apiOnly.quotes.size)
        assertNull(apiOnly.quotes["CUSTOM_ITEM"])

        mode = MarketSourceMode.GUI
        val guiOnlySnap = hybrid.latestSnapshot()!!
        assertEquals(2, guiOnlySnap.quotes.size)
        assertNull(guiOnlySnap.quotes.getValue("ENCHANTED_WHEAT").buyVolumePerHour)
    }
}
