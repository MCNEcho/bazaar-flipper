package com.bazaarflipper.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class ConfigAndTaxTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `tax tiers match expected Bazaar Flipper rates`() {
        assertEquals(1.25, BazaarTaxTier.NONE.taxPercent, 1e-12)
        assertEquals(0.0125, BazaarTaxTier.NONE.taxRate, 1e-12)
        assertEquals(1.125, BazaarTaxTier.TIER_1.taxPercent, 1e-12)
        assertEquals(0.01125, BazaarTaxTier.TIER_1.taxRate, 1e-12)
        assertEquals(1.0, BazaarTaxTier.TIER_2.taxPercent, 1e-12)
        assertEquals(0.0100, BazaarTaxTier.TIER_2.taxRate, 1e-12)
    }

    @Test
    fun `defaults match finalized high-throughput specification`() {
        val cfg = ModConfig()
        assertEquals(BazaarTaxTier.NONE, cfg.bazaarFlipperUpgrade)
        assertEquals(0.0125, cfg.effectiveTaxRate, 1e-12)
        assertEquals(100.0, cfg.minMarginCoins, 1e-12)
        assertEquals(0.5, cfg.minMarginPercent, 1e-12)
        assertEquals(5.0, cfg.minHourlyVolume, 1e-12)
        assertTrue(cfg.preferKnownVolume)
        assertEquals(0.15, cfg.estimatedFillShare, 1e-12)
        assertEquals(100_000.0, cfg.minEstimatedProfitPerHour, 1e-12)
        assertEquals(50_000_000.0, cfg.maxOrderBudgetCoins, 1e-12)
        assertEquals(0.20, cfg.budgetFractionOfPurse, 1e-12)
        assertEquals(10.0, cfg.maxSpreadRatio, 1e-12)
        assertEquals(1, cfg.minOrderCount)
        assertTrue(cfg.applyUndercut)
        assertEquals(20, cfg.maxResults)
        assertEquals(MarketSourceMode.HYBRID, cfg.marketSourceMode)
        assertEquals(15, cfg.bazaarApiPollIntervalSec)
        assertEquals(14, cfg.maxActiveOrders)
        assertEquals(20L, cfg.outbidRelistCooldownSec)
        assertFalse(cfg.useFlipOrderOnFullFill)
        assertFalse(cfg.fuckItWeBallMode)
        assertFalse(cfg.auctionApiEnabled)
        assertEquals(0.0, cfg.maxPricePerItem, 1e-12)
        assertEquals(71_680, cfg.orderSizeLimit)
        assertFalse(cfg.showAdvancedSettings)
        assertEquals(15_000_000_000.0, cfg.dailyBazaarLimitCoins, 1e-6)
        assertEquals(350L, cfg.actionDelayMs)
        assertTrue(cfg.hudEnabled)
        assertTrue(cfg.debugLogging)
    }

    @Test
    fun `load creates default file when missing and round trips custom config`() {
        val path = ConfigManager.defaultPath(tempDir)
        assertFalse(Files.exists(path))

        val initial = ConfigManager.load(path)
        assertEquals(ModConfig(), initial)
        assertTrue(Files.exists(path))

        val updated = initial.copy(
            bazaarFlipperUpgrade = BazaarTaxTier.TIER_2,
            minMarginCoins = 1_250.5,
            minMarginPercent = 3.5,
            minHourlyVolume = 400.0,
            preferKnownVolume = false,
            estimatedFillShare = 0.10,
            minEstimatedProfitPerHour = 100_000.0,
            maxOrderBudgetCoins = 5_000_000.0,
            maxSpreadRatio = 6.0,
            minOrderCount = 3,
            applyUndercut = false,
            maxResults = 12,
            actionDelayMs = 500L,
            hudEnabled = false,
            debugLogging = false,
        )
        ConfigManager.save(path, updated)

        val reloaded = ConfigManager.load(path)
        assertEquals(updated, reloaded)
        assertEquals(0.0100, reloaded.effectiveTaxRate, 1e-12)
    }

    @Test
    fun `partial json preserves defaults for omitted fields`() {
        val decoded = ConfigManager.decode(
            """{"bazaarFlipperUpgrade":"tier_1","minMarginCoins":750.0}"""
        )
        assertEquals(BazaarTaxTier.TIER_1, decoded.bazaarFlipperUpgrade)
        assertEquals(750.0, decoded.minMarginCoins, 1e-12)
        assertEquals(0.5, decoded.minMarginPercent, 1e-12)
        assertEquals(5.0, decoded.minHourlyVolume, 1e-12)
        assertTrue(decoded.preferKnownVolume)
        assertEquals(0.15, decoded.estimatedFillShare, 1e-12)
        assertEquals(100_000.0, decoded.minEstimatedProfitPerHour, 1e-12)
        assertEquals(50_000_000.0, decoded.maxOrderBudgetCoins, 1e-12)
        assertTrue(decoded.applyUndercut)
        assertEquals(20, decoded.maxResults)
        assertTrue(decoded.hudEnabled)
        assertTrue(decoded.debugLogging)
    }

    @Test
    fun `unknown tax tier falls back to NONE without null`() {
        val decoded = ConfigManager.decode(
            """{"bazaarFlipperUpgrade":"TIER_99","minOrderCount":2}"""
        )
        assertEquals(BazaarTaxTier.NONE, decoded.bazaarFlipperUpgrade)
        assertEquals(2, decoded.minOrderCount)
    }

    @Test
    fun `malformed json backs up corrupt file as bak and loads defaults`() {
        val path = tempDir.resolve("config.json")
        val broken = "{not valid json"
        Files.writeString(path, broken, StandardCharsets.UTF_8)

        val loaded = ConfigManager.load(path)
        assertEquals(ModConfig(), loaded)
        val backup = tempDir.resolve("config.json.bak")
        assertTrue(Files.exists(backup))
        assertEquals(broken, Files.readString(backup, StandardCharsets.UTF_8))
    }
}
