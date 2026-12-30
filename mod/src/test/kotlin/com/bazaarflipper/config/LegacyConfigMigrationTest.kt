package com.bazaarflipper.config

import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.HudAnchor
import com.bazaarflipper.config.storage.ConfigStore
import com.bazaarflipper.config.storage.LegacyConfigMigrator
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

class LegacyConfigMigrationTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `migrates all 35 active v1 fields losslessly, drops autoActionEnabled, backs up v1, and is idempotent`() {
        val path = ConfigStore.defaultPath(tempDir)
        Files.createDirectories(path.parent)
        val v1Json = """
            {
              "bazaarFlipperUpgrade": "tier_2",
              "minMarginCoins": 250.5,
              "minMarginPercent": 3.5,
              "minHourlyVolume": 220.0,
              "preferKnownVolume": false,
              "estimatedFillShare": 0.08,
              "minEstimatedProfitPerHour": 80000.0,
              "maxOrderBudgetCoins": 25000000.0,
              "maxSpreadRatio": 6.5,
              "minOrderCount": 4,
              "applyUndercut": false,
              "maxResults": 15,
              "marketSourceMode": "hybrid",
              "bazaarNavigationMode": "menu_traversal",
              "coflnetApiBaseUrl": "https://sky.coflnet.com",
              "coflnetSessionToken": "secret-tok",
              "coflnetPollIntervalSec": 90,
              "coflnetBatchSize": 18,
              "apiBaseUrl": "https://api.hypixel.net",
              "apiKey": "secret-key",
              "bazaarApiPollIntervalSec": 45,
              "auctionApiEnabled": false,
              "auctionApiPollIntervalSec": 120,
              "auctionMaxPagesPerPoll": 30,
              "maxActiveOrders": 7,
              "requireLivePurseForAutoBuy": false,
              "confirmPriceTolerancePercent": 7.5,
              "minOrderAgeBeforeCancelSec": 600,
              "orderCancelMinutesPerMillion": 12.0,
              "cancelSuppressSec": 45,
              "autoActionEnabled": true,
              "actionDelayMs": 500,
              "hudEnabled": false,
              "hudX": 42,
              "hudY": 64,
              "debugLogging": false,
              "unknownOldKey": "ignored"
            }
        """.trimIndent()
        Files.writeString(path, v1Json, StandardCharsets.UTF_8)

        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)

        // All 35 active fields preserved losslessly + v3 defaults populated
        assertEquals(BazaarTaxTier.TIER_2, loaded.general.bazaarFlipperUpgrade)
        assertEquals(0.20, loaded.filters.budgetFractionOfPurse, 1e-9)
        assertEquals(45L, loaded.orders.outbidRelistCooldownSec)
        assertEquals(15_000_000_000.0, loaded.orders.dailyBazaarLimitCoins, 1e-6)
        assertEquals(250.5, loaded.filters.minMarginCoins, 1e-9)
        assertEquals(3.5, loaded.filters.minMarginPercent, 1e-9)
        assertEquals(220.0, loaded.filters.minHourlyVolume, 1e-9)
        assertFalse(loaded.filters.preferKnownVolume)
        assertEquals(0.08, loaded.filters.estimatedFillShare, 1e-9)
        assertEquals(80_000.0, loaded.filters.minEstimatedProfitPerHour, 1e-9)
        assertEquals(25_000_000.0, loaded.filters.maxOrderBudgetCoins, 1e-9)
        assertEquals(6.5, loaded.filters.maxSpreadRatio, 1e-9)
        assertEquals(4, loaded.filters.minOrderCount)
        assertFalse(loaded.filters.applyUndercut)
        assertEquals(15, loaded.filters.maxResults)
        assertEquals(MarketSourceMode.HYBRID, loaded.dataSource.marketSourceMode)
        assertEquals(BazaarNavigationMode.MENU_TRAVERSAL, loaded.orders.bazaarNavigationMode)
        assertEquals("https://sky.coflnet.com", loaded.dataSource.coflnetApiBaseUrl)
        assertEquals("secret-tok", loaded.dataSource.coflnetSessionToken)
        assertEquals(90, loaded.dataSource.coflnetPollIntervalSec)
        assertEquals(18, loaded.dataSource.coflnetBatchSize)
        assertEquals("https://api.hypixel.net", loaded.dataSource.apiBaseUrl)
        assertEquals("secret-key", loaded.dataSource.apiKey)
        assertEquals(45, loaded.dataSource.bazaarApiPollIntervalSec)
        assertEquals(7, loaded.orders.maxActiveOrders)
        assertFalse(loaded.orders.requireLivePurseForAutoBuy)
        assertEquals(7.5, loaded.orders.confirmPriceTolerancePercent, 1e-9)
        assertEquals(600L, loaded.orders.minOrderAgeBeforeCancelSec)
        assertEquals(12.0, loaded.orders.orderCancelMinutesPerMillion, 1e-9)
        assertEquals(45L, loaded.orders.cancelSuppressSec)
        assertEquals(500L, loaded.orders.actionDelayMs)
        assertFalse(loaded.hud.enabled)
        assertEquals(HudAnchor.TOP_LEFT, loaded.hud.topFlips.anchor)
        assertEquals(42, loaded.hud.topFlips.offsetX)
        assertEquals(64, loaded.hud.topFlips.offsetY)
        assertFalse(loaded.advanced.debugLogging)

        // Backup, dropped autoActionEnabled, ignored unknown key, one-time notice
        val backup = path.resolveSibling("config.json.v1.bak")
        assertTrue(Files.exists(backup))
        assertEquals(v1Json, Files.readString(backup, StandardCharsets.UTF_8))

        val report = store.lastMigrationReport
        assertNotNull(report)
        assertTrue("autoActionEnabled" in report!!.droppedKeys)
        assertEquals(listOf("unknownOldKey"), report.ignoredKeys)

        val writtenV2 = Files.readString(path, StandardCharsets.UTF_8)
        assertFalse(writtenV2.contains("autoActionEnabled"))
        assertNotNull(store.consumePendingNotice())
        assertNull(store.consumePendingNotice())

        // Running migration a second time is strictly idempotent
        val parsedV2 = LegacyConfigMigrator.parser.parseToJsonElement(writtenV2) as kotlinx.serialization.json.JsonObject
        val secondRun = LegacyConfigMigrator.migrateIfNeeded(parsedV2)
        assertFalse(secondRun.migrated)
        assertEquals(loaded, store.load())
        store.close()
    }

    @Test
    fun `v7 to v8 migration preserves showAdvancedSettings as developerMode, strips dead fields, and creates v7 backup`() {
        val path = ConfigStore.defaultPath(tempDir.resolve("v7"))
        Files.createDirectories(path.parent)
        val v7Json = """
            {
              "schemaVersion": 7,
              "general": {
                "bazaarFlipperUpgrade": "TIER_1",
                "showAdvancedSettings": true,
                "fuckItWeBallMode": false,
                "activeProfileName": "Default"
              },
              "dataSource": {
                "marketSourceMode": "COFLNET",
                "coflnetApiBaseUrl": "https://sky.coflnet.com",
                "auctionApiEnabled": false,
                "auctionApiPollIntervalSec": 60
              },
              "alerts": { "enabled": true },
              "graphs": { "defaultStyle": "LINE" }
            }
        """.trimIndent()
        Files.writeString(path, v7Json, StandardCharsets.UTF_8)

        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        assertTrue(loaded.general.developerMode)
        assertEquals(BazaarTaxTier.TIER_1, loaded.general.bazaarFlipperUpgrade)
        assertEquals(MarketSourceMode.COFLNET, loaded.dataSource.marketSourceMode)
        assertEquals("https://sky.coflnet.com", loaded.dataSource.coflnetApiBaseUrl)

        val backup = path.resolveSibling("config.json.v7.bak")
        assertTrue(Files.exists(backup))
        val written = Files.readString(path, StandardCharsets.UTF_8)
        assertFalse(written.contains("showAdvancedSettings"))
        assertFalse(written.contains("fuckItWeBallMode"))
        assertFalse(written.contains("auctionApiEnabled"))
        assertFalse(written.contains("\"alerts\""))
        assertFalse(written.contains("\"graphs\""))
        assertTrue(written.contains("\"developerMode\": true"))
        store.close()
    }

    @Test
    fun `v7 to v8 migration refreshes unmodified v7 presets, preserves hand-edited presets, and never speeds up leftover MACH_FUCK`() {
        val path = ConfigStore.defaultPath(tempDir.resolve("v7_presets_speed"))
        Files.createDirectories(path.parent)
        val v7Json = """
            {
              "schemaVersion": 7,
              "general": {
                "bazaarFlipperUpgrade": "TIER_2",
                "fuckItWeBallMode": false,
                "showAdvancedSettings": false,
                "flipSpeed": "MACH_FUCK"
              },
              "orders": {
                "actionDelayMs": 1000
              },
              "filters": {
                "activePreset": "BALANCED",
                "presets": {
                  "BALANCED": {
                    "minMarginCoins": 100.0,
                    "minMarginPercent": 0.8,
                    "minHourlyVolume": 30.0,
                    "minEstimatedProfitPerHour": 250000.0,
                    "estimatedFillShare": 0.15,
                    "maxSpreadRatio": 1.35,
                    "excludeManipulatedFlips": true
                  },
                  "HIGH_MARGIN": {
                    "minMarginCoins": 500.0,
                    "minMarginPercent": 2.5,
                    "minHourlyVolume": 15.0,
                    "minEstimatedProfitPerHour": 300000.0,
                    "estimatedFillShare": 0.12,
                    "maxSpreadRatio": 1.60,
                    "excludeManipulatedFlips": true
                  },
                  "SAFE": {
                    "minMarginCoins": 9999.0,
                    "minMarginPercent": 4.0,
                    "minHourlyVolume": 200.0,
                    "minEstimatedProfitPerHour": 500000.0,
                    "estimatedFillShare": 0.12,
                    "maxSpreadRatio": 1.20,
                    "excludeManipulatedFlips": true
                  }
                }
              }
            }
        """.trimIndent()
        Files.writeString(path, v7Json, StandardCharsets.UTF_8)

        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(AppConfig.CURRENT_SCHEMA_VERSION, loaded.schemaVersion)
        // Re-review item #1: saved actionDelayMs=1000 (>540ms LEGIT) -> enables developerMode so exact 1000ms is preserved!
        assertTrue(loaded.general.developerMode)
        assertEquals(FlipSpeed.LEGIT, loaded.general.flipSpeed)
        assertEquals(1000L, loaded.effectiveActionDelayMs)
        val notice = store.consumePendingNotice()
        assertNotNull(notice)
        assertTrue(notice!!.contains("1000ms"), "Expected migration notice to explain preserving 1000ms delay, got: $notice")

        // Finding #2: unmodified v7 BALANCED & HIGH_MARGIN presets refreshed to v8 values AND live filters synced!
        val bal = loaded.filters.presets.getValue("BALANCED")
        assertEquals(0.5, bal.minMarginPercent, 1e-9)
        assertEquals(15.0, bal.minHourlyVolume, 1e-9)
        assertEquals(100_000.0, bal.minEstimatedProfitPerHour, 1e-9)
        assertEquals(8, bal.maxActiveOrders)
        assertEquals(com.bazaarflipper.config.model.FilterPreset.BALANCED, loaded.filters.activePreset)
        assertEquals(15.0, loaded.filters.minHourlyVolume, 1e-9)

        val hiM = loaded.filters.presets.getValue("HIGH_MARGIN")
        assertEquals(5_000.0, hiM.minMarginCoins, 1e-9)
        assertEquals(2.0, hiM.minMarginPercent, 1e-9)
        assertEquals(1.50, hiM.maxSpreadRatio, 1e-9)
        assertEquals(6, hiM.maxActiveOrders)

        // Hand-edited SAFE preset preserves user's custom filter numbers while backfilling v8 order fields
        val customSafe = loaded.filters.presets.getValue("SAFE")
        assertEquals(9_999.0, customSafe.minMarginCoins, 1e-9)
        assertEquals(6, customSafe.maxActiveOrders)
        store.close()

        // Re-review items #1 & #2: saved delay <= 540ms downgrades flipSpeed without forcing developerMode,
        // and custom live filters under BALANCED label switch activePreset -> CUSTOM!
        val path2 = ConfigStore.defaultPath(tempDir.resolve("v7_custom_live_and_450ms"))
        Files.createDirectories(path2.parent)
        Files.writeString(
            path2,
            """
            {
              "schemaVersion": 7,
              "general": {
                "fuckItWeBallMode": false,
                "showAdvancedSettings": false,
                "flipSpeed": "MACH_FUCK"
              },
              "orders": {
                "actionDelayMs": 450
              },
              "filters": {
                "activePreset": "BALANCED",
                "minMarginCoins": 777.0,
                "minMarginPercent": 3.0,
                "minHourlyVolume": 50.0,
                "minEstimatedProfitPerHour": 200000.0,
                "estimatedFillShare": 0.15,
                "maxSpreadRatio": 1.35,
                "excludeManipulatedFlips": true
              }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        val store2 = ConfigStore(path2)
        val loaded2 = store2.load()
        assertFalse(loaded2.general.developerMode)
        assertEquals(FlipSpeed.LEGIT, loaded2.general.flipSpeed)
        assertEquals(540L, loaded2.effectiveActionDelayMs)
        assertEquals(com.bazaarflipper.config.model.FilterPreset.CUSTOM, loaded2.filters.activePreset)
        assertEquals(777.0, loaded2.filters.minMarginCoins, 1e-9)
        store2.close()
    }
}
