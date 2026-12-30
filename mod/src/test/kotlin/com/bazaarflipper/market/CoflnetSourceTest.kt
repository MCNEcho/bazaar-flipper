package com.bazaarflipper.market

import com.bazaarflipper.config.MarketSourceMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoflnetSourceTest {
    @Test
    fun `parses Coflnet bazaar tags array`() {
        val tags = CoflnetBazaarSource.parseBazaarTags("""["GOLD_BLOCK", "ENCHANTED_WHEAT", "BOOSTER_COOKIE"]""")
        assertEquals(listOf("GOLD_BLOCK", "ENCHANTED_WHEAT", "BOOSTER_COOKIE"), tags)
    }

    @Test
    fun `parses Coflnet snapshot respecting buyPrice as buyOrderPrice and sellPrice as sellOfferPrice`() {
        val json = """
            {
              "productId": "GOLD_BLOCK",
              "buyPrice": 10.5,
              "buyVolume": 150000,
              "buyMovingWeek": 2500000,
              "buyOrdersCount": 12,
              "sellPrice": 11.2,
              "sellVolume": 200000,
              "sellMovingWeek": 3000000,
              "sellOrdersCount": 8,
              "timeStamp": "2026-12-07T10:30:00Z",
              "buyOrders": [{ "amount": 500000, "pricePerUnit": 10.5, "orders": 3 }],
              "sellOrders": [{ "amount": 600000, "pricePerUnit": 11.2, "orders": 5 }]
            }
        """.trimIndent()

        val (quote, ts) = CoflnetBazaarSource.parseSnapshot(json)
        assertEquals("GOLD_BLOCK", quote.itemId)
        assertEquals("Gold Block", quote.displayName)
        assertEquals(10.5, quote.buyOrderPrice, 1e-9)
        assertEquals(11.2, quote.sellOfferPrice, 1e-9)
        assertEquals(3_000_000.0 / 168.0, quote.buyVolumePerHour!!, 1e-6)
        assertEquals(2_500_000.0 / 168.0, quote.sellVolumePerHour!!, 1e-6)
        assertEquals(200_000L, quote.buyOrderQueueUnits)
        assertEquals(150_000L, quote.sellOfferQueueUnits)
        assertEquals(12, quote.buyOrderCount)
        assertEquals(8, quote.sellOrderCount)
        assertTrue(ts > 0L)
    }

    @Test
    fun `parses Coflnet WebSocket envelopes for ping, loggedIn, bazaarFlip, and cancelOrder`() {
        val ping = CoflnetWebSocketClient.parseEnvelope("""{"type":"ping","data":"1735100000"}""")
        assertEquals(CoflnetWsEvent.Ping("1735100000"), ping)

        val loggedIn = CoflnetWebSocketClient.parseEnvelope("""{"type":"loggedIn","data":"{\"verified\":true}"}""")
        assertEquals(CoflnetWsEvent.LoggedIn(true), loggedIn)

        val flip = CoflnetWebSocketClient.parseEnvelope(
            """{"type":"bazaarFlip","data":"{\"itemName\":\"Enchanted Wheat\",\"itemTag\":\"ENCHANTED_WHEAT\",\"amount\":64,\"pricePerUnit\":\"1,234.5\",\"isBuyOrder\":true}"}"""
        ) as CoflnetWsEvent.PlaceOrder
        assertEquals("bazaarFlip", flip.type)
        assertEquals("Enchanted Wheat", flip.recommendation.itemName)
        assertEquals("ENCHANTED_WHEAT", flip.recommendation.itemTag)
        assertEquals(64, flip.recommendation.amount)
        assertEquals(1_234.5, flip.recommendation.pricePerUnit, 1e-9)
        assertTrue(flip.recommendation.isBuyOrder)

        val cancel = CoflnetWebSocketClient.parseEnvelope(
            """{"type":"cancelOrder","data":"{\"item\":\"Booster Cookie\",\"amount\":1,\"price\":12500000,\"isSell\":true}"}"""
        ) as CoflnetWsEvent.CancelOrder
        assertEquals("Booster Cookie", cancel.recommendation.itemName)
        assertEquals(1, cancel.recommendation.amount)
        assertEquals(12_500_000.0, cancel.recommendation.pricePerUnit, 1e-9)
        assertFalse(cancel.recommendation.isBuyOrder)
    }

    @Test
    fun `HybridMarketSource COFLNET mode overlays Coflnet over API catalog and preserves GUI volume`() {
        val apiSnap = MarketSnapshot(
            "api",
            1_000L,
            mapOf(
                "A" to BazaarQuote("A", "Item A", 100.0, 120.0, 500.0, 500.0, 5, 5),
                "B" to BazaarQuote("B", "Item B", 200.0, 260.0, 800.0, 800.0, 10, 10),
            ),
        )
        val coflnetSnap = MarketSnapshot(
            "coflnet",
            900L,
            mapOf(
                "A" to BazaarQuote("A", "Item A", 105.0, 125.0, 600.0, 600.0, 6, 7),
            ),
        )
        val guiSnap = MarketSnapshot(
            "gui",
            2_000L,
            mapOf(
                "A" to BazaarQuote("A", "Item A", 106.0, 126.0, null, null, 1, 1),
            ),
        )

        val hybrid = HybridMarketSource(
            apiSource = fixedSource("api", apiSnap),
            guiSource = fixedSource("gui", guiSnap),
            modeProvider = { MarketSourceMode.COFLNET },
            coflnetSource = fixedSource("coflnet", coflnetSnap),
        )

        val merged = hybrid.latestSnapshot()!!
        assertEquals(2, merged.quotes.size)
        val itemA = merged.quotes.getValue("A")
        assertEquals(106.0, itemA.buyOrderPrice, 1e-9)
        assertEquals(126.0, itemA.sellOfferPrice, 1e-9)
        // Fresher API (1000L, vol=500) must beat stale Coflnet (900L, vol=600); newer GUI (2000L) wins prices & preserves API volume.
        assertEquals(500.0, itemA.buyVolumePerHour!!, 1e-9)
        assertEquals(200.0, merged.quotes.getValue("B").buyOrderPrice, 1e-9)
    }

    private fun fixedSource(id: String, snapshot: MarketSnapshot) = object : MarketSource {
        override val sourceId = id
        override fun latestSnapshot() = snapshot
        override fun requestRefresh() {}
    }
}
