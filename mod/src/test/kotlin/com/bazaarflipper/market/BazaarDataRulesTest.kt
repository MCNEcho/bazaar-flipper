package com.bazaarflipper.market

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BazaarDataRulesTest {
    @Test
    fun `instantBuyPrice maps to sellOfferPrice and instantSellPrice maps to buyOrderPrice`() {
        val q = BazaarQuote(
            itemId = "ENCHANTED_WHEAT",
            displayName = "Enchanted Wheat",
            buyOrderPrice = 435.1,
            sellOfferPrice = 681.4,
            buyVolumePerHour = 1_000.0,
            sellVolumePerHour = 500.0,
            buyOrderCount = 158,
            sellOrderCount = 70,
        )
        assertEquals(681.4, q.instantBuyPrice, 1e-9)
        assertEquals(435.1, q.instantSellPrice, 1e-9)
        assertTrue(q.instantBuyPrice >= q.instantSellPrice)
    }

    @Test
    fun `MarketSnapshot computes ageMillis and stale state accurately`() {
        val snap = MarketSnapshot("test", capturedAtEpochMs = 100_000L, quotes = emptyMap())
        assertEquals(0L, snap.ageMillis(nowMillis = 90_000L))
        assertEquals(60_000L, snap.ageMillis(nowMillis = 160_000L))
        assertFalse(snap.isStale(nowMillis = 219_999L, staleThresholdSec = 120))
        assertTrue(snap.isStale(nowMillis = 220_000L, staleThresholdSec = 120))
    }
}
