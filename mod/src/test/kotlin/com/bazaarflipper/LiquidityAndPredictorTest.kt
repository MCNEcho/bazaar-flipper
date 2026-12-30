package com.bazaarflipper

import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.FlipStyle
import com.bazaarflipper.config.ModConfig
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.engine.FilterRejectionReason
import com.bazaarflipper.engine.FlipScorer
import com.bazaarflipper.engine.ItemStackLimits
import com.bazaarflipper.engine.ProfitEstimator
import com.bazaarflipper.engine.PurseOptimizer
import com.bazaarflipper.market.BazaarQuote
import com.bazaarflipper.market.CoflnetBazaarSource
import com.bazaarflipper.market.HypixelBazaarApiSource
import com.bazaarflipper.market.MarketSnapshot
import com.bazaarflipper.ui.widgets.SliderInputWidget
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LiquidityAndPredictorTest {
    @Test
    fun `log-scaled slider gives fine low-end precision, avoids Int overflow, and 89_9B config self-heals`() {
        assertTrue(SliderInputWidget.shouldUseLogScale(0.0, 50_000_000.0))
        assertFalse(SliderInputWidget.shouldUseLogScale(0.0, 500.0))

        // At 10% drag on 0..50M, log scale lands under 100 coins instead of 5,000,000!
        val atTenPct = SliderInputWidget.fractionToValue(0.10, 0.0, 50_000_000.0)
        assertTrue(atTenPct < 100.0, "Expected smooth low-end drag, got $atTenPct")

        // Round-trip inverse accuracy across orders of magnitude
        for (target in listOf(100.0, 1_000.0, 10_000.0, 100_000.0, 1_000_000.0, 25_000_000.0)) {
            val f = SliderInputWidget.valueToFraction(target, 0.0, 50_000_000.0)
            val back = SliderInputWidget.fractionToValue(f, 0.0, 50_000_000.0)
            assertEquals(target, back, target * 1e-6)
        }

        // No Int.MAX_VALUE overflow on huge spans with tiny steps
        val snapped = SliderInputWidget.snapValue(15_000_000_000.0, 0.0, 100_000_000_000.0, 1.0)
        assertEquals(15_000_000_000.0, snapped, 1e-6)

        // Accidental 89.9B minMarginCoins self-heals cleanly to 100.0
        val broken = AppConfig(filters = AppConfig().filters.copy(minMarginCoins = 89_900_000_000.0))
        val healed = broken.sanitized()
        assertEquals(100.0, healed.filters.minMarginCoins, 1e-6)
        assertTrue(broken.validated().fixes.any { it.contains("minMarginCoins") })

        // Fuck it We Ball (opt-in) greys out auto-managed filter settings
        val fiwbOff = AppConfig()
        val fiwbOn = AppConfig(general = AppConfig().general.copy(fuckItWeBallMode = true))
        val minMarginSpec = SettingRegistry.byId("filters.minMarginCoins")!!
        assertFalse(minMarginSpec.enabledWhen(fiwbOn))
        assertTrue(minMarginSpec.enabledWhen(fiwbOff))
        assertEquals("bazaar_flipper.disabled.managed_by_fiwb", minMarginSpec.disabledReasonKey)
    }

    @Test
    fun `Coflnet and Hypixel parsers share identical buy and sell volume polarity and capture queue depth`() {
        val hypixelJson = """
            {
              "success": true,
              "lastUpdated": 1735100000000,
              "products": {
                "ENCHANTED_DIAMOND": {
                  "product_id": "ENCHANTED_DIAMOND",
                  "buy_summary": [{ "amount": 500, "pricePerUnit": 1500.0, "orders": 4 }],
                  "sell_summary": [{ "amount": 800, "pricePerUnit": 1200.0, "orders": 5 }],
                  "quick_status": {
                    "productId": "ENCHANTED_DIAMOND",
                    "buyPrice": 1500.0,
                    "sellPrice": 1200.0,
                    "buyVolume": 12000,
                    "sellVolume": 24000,
                    "buyMovingWeek": 168000,
                    "sellMovingWeek": 336000,
                    "buyOrders": 40,
                    "sellOrders": 30
                  }
                }
              }
            }
        """.trimIndent()
        val coflnetJson = """
            {
              "productId": "ENCHANTED_DIAMOND",
              "buyPrice": 1200.0,
              "sellPrice": 1500.0,
              "buyVolume": 12000,
              "sellVolume": 24000,
              "buyMovingWeek": 168000,
              "sellMovingWeek": 336000,
              "buyOrdersCount": 30,
              "sellOrdersCount": 40,
              "timeStamp": "2026-12-07T10:30:00Z",
              "buyOrders": [{ "amount": 800, "pricePerUnit": 1200.0, "orders": 5 }],
              "sellOrders": [{ "amount": 500, "pricePerUnit": 1500.0, "orders": 4 }]
            }
        """.trimIndent()

        val hq = HypixelBazaarApiSource.parseBazaarResponse(hypixelJson).quotes.getValue("ENCHANTED_DIAMOND")
        val (cq, _) = CoflnetBazaarSource.parseSnapshot(coflnetJson)

        assertEquals(hq.buyVolumePerHour!!, cq.buyVolumePerHour!!, 1e-9)
        assertEquals(hq.sellVolumePerHour!!, cq.sellVolumePerHour!!, 1e-9)
        assertEquals(2_000.0, hq.buyVolumePerHour!!, 1e-9)  // sellMovingWeek / 168
        assertEquals(1_000.0, hq.sellVolumePerHour!!, 1e-9) // buyMovingWeek / 168
        assertEquals(24_000L, hq.buyOrderQueueUnits)
        assertEquals(12_000L, hq.sellOfferQueueUnits)
        assertEquals(24_000L, cq.buyOrderQueueUnits)
        assertEquals(12_000L, cq.sellOfferQueueUnits)
    }

    @Test
    fun `Sell-Trap protection rejects buyVol=5000 sellVol=2 and distinguishes ACTIVE vs PASSIVE cutoffs`() {
        val trap = BazaarQuote(
            itemId = "ENCHANTED_DIAMOND",
            displayName = "Enchanted Diamond",
            buyOrderPrice = 10_000.0,
            sellOfferPrice = 12_000.0,
            buyVolumePerHour = 5_000.0,
            sellVolumePerHour = 2.0,
            buyOrderCount = 10,
            sellOrderCount = 10,
        )
        val cfg = ModConfig(minMarginCoins = 100.0, minMarginPercent = 1.0, minHourlyVolume = 1.0, minEstimatedProfitPerHour = 0.0)
        val trapAnalysis = FlipScorer.analyzeFlips(MarketSnapshot("test", 1L, mapOf(trap.itemId to trap)), cfg)
        assertTrue(trapAnalysis.rankedCandidates.isEmpty())
        assertTrue(FilterRejectionReason.SLOW_SELL_LIQUIDITY in trapAnalysis.rejectedQuotes.single().allReasons)

        // Borderline slow-sell item: ratio = 15 / 100 = 0.15 -> rejected in ACTIVE (0.25), passes in PASSIVE (0.10)
        val slow = trap.copy(buyVolumePerHour = 100.0, sellVolumePerHour = 15.0)
        val activeRes = FlipScorer.evaluateQuote(slow, cfg.copy(flipStyle = FlipStyle.ACTIVE))
        val passiveRes = FlipScorer.evaluateQuote(slow, cfg.copy(flipStyle = FlipStyle.PASSIVE))
        assertNull(activeRes)
        assertNotNull(passiveRes)
        assertEquals(0.15, passiveRes!!.sellToBuyVolumeRatio!!, 1e-9)

        // FlipSpeed and FlipStyle apply via PurseOptimizer when fuckItWeBallMode is enabled
        val legitOpt = PurseOptimizer.optimizeForPurse(ModConfig(fuckItWeBallMode = true, flipSpeed = FlipSpeed.LEGIT, flipStyle = FlipStyle.PASSIVE), 50_000_000.0)
        val machOpt = PurseOptimizer.optimizeForPurse(ModConfig(fuckItWeBallMode = true, flipSpeed = FlipSpeed.MACH_FUCK, flipStyle = FlipStyle.ACTIVE), 50_000_000.0)
        assertEquals(540L, legitOpt.actionDelayMs)
        assertEquals(110L, machOpt.actionDelayMs)
        assertEquals(300L, legitOpt.outbidRelistCooldownSec)
        assertEquals(20L, machOpt.outbidRelistCooldownSec)

        // Session slow-item penalty deprioritizes stalled items
        val liquid = trap.copy(buyVolumePerHour = 500.0, sellVolumePerHour = 500.0)
        val unpenalized = FlipScorer.evaluateQuote(liquid, cfg)!!
        val penalized = FlipScorer.evaluateQuote(liquid, cfg, sessionSlowItemPenalties = mapOf(liquid.itemId to 0.25))!!
        assertEquals(unpenalized.score * 0.25, penalized.score, 1e-6)
    }

    @Test
    fun `ItemStackLimits caps stackables at 64, 16-stackables at 16, unstackables at 1, and blocks at 0 free slots`() {
        assertEquals(64, ItemStackLimits.maxStackSizeFor("Enchanted Diamond", "ENCHANTED_DIAMOND"))
        assertEquals(16, ItemStackLimits.maxStackSizeFor("Ender Pearl", "ENDER_PEARL"))
        assertEquals(16, ItemStackLimits.maxStackSizeFor("Enchanted Ender Pearl", "ENCHANTED_ENDER_PEARL"))
        assertEquals(1, ItemStackLimits.maxStackSizeFor("Recombobulator 3000", "RECOMBOBULATOR_3000"))

        assertEquals(128, ItemStackLimits.capQuantity(500, freeSlots = 2, itemName = "Enchanted Diamond", itemId = "ENCHANTED_DIAMOND"))
        assertEquals(32, ItemStackLimits.capQuantity(500, freeSlots = 2, itemName = "Ender Pearl", itemId = "ENDER_PEARL"))
        assertEquals(2, ItemStackLimits.capQuantity(500, freeSlots = 2, itemName = "Recombobulator 3000", itemId = "RECOMBOBULATOR_3000"))
        assertEquals(0, ItemStackLimits.capQuantity(500, freeSlots = 0, itemName = "Enchanted Diamond", itemId = "ENCHANTED_DIAMOND"))

        val q = BazaarQuote("ENCHANTED_DIAMOND", "Enchanted Diamond", 1_000.0, 1_200.0, 10_000.0, 10_000.0, 10, 10)
        val cfg = ModConfig(minMarginCoins = 10.0, minMarginPercent = 1.0, minEstimatedProfitPerHour = 0.0, maxOrderBudgetCoins = 50_000_000.0)
        val twoSlots = FlipScorer.evaluateQuote(q, cfg, freeInventorySlots = 2)!!
        assertEquals(128, twoSlots.recommendedQuantity)
        assertNull(FlipScorer.evaluateQuote(q, cfg, freeInventorySlots = 0))
    }

    @Test
    fun `ProfitEstimator scales honestly with purse, speed, style, and zeros out on empty candidates or full inventory`() {
        val candidates = listOf(
            FlipScorer.evaluateQuote(
                BazaarQuote("GRIFFIN_FEATHER", "Griffin Feather", 120_000.0, 130_000.0, 5_000.0, 5_000.0, 20, 20),
                ModConfig(minMarginCoins = 100.0, minMarginPercent = 0.5, minEstimatedProfitPerHour = 0.0),
                livePurse = 100_000_000.0,
            )!!,
        )

        val empty = ProfitEstimator.predict(emptyList(), ModConfig(), livePurse = 100_000_000.0)
        assertEquals(0.0, empty.expectedCoinsPerHour, 1e-6)
        assertEquals("No passing flips", empty.limitingFactor)

        val invFull = ProfitEstimator.predict(candidates, ModConfig(), livePurse = 100_000_000.0, freeInventorySlots = 0)
        assertEquals(0.0, invFull.expectedCoinsPerHour, 1e-6)
        assertEquals("Inventory full", invFull.limitingFactor)

        val dailyHit = ProfitEstimator.predict(candidates, ModConfig(), livePurse = 100_000_000.0, dailyLimitRemainingCoins = 0.0)
        assertEquals(0.0, dailyHit.expectedCoinsPerHour, 1e-6)

        val activeMach = ProfitEstimator.predict(candidates, ModConfig(flipStyle = FlipStyle.ACTIVE, flipSpeed = FlipSpeed.MACH_FUCK), 100_000_000.0)
        val passiveLegit = ProfitEstimator.predict(candidates, ModConfig(flipStyle = FlipStyle.PASSIVE, flipSpeed = FlipSpeed.LEGIT), 100_000_000.0)
        assertTrue(activeMach.expectedCoinsPerHour > passiveLegit.expectedCoinsPerHour)
        assertTrue(activeMach.conservativeCoinsPerHour < activeMach.expectedCoinsPerHour)
        assertTrue(activeMach.expectedCoinsPerHour < activeMach.optimisticCoinsPerHour)
    }
}
