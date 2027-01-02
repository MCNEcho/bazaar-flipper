package com.bazaarflipper.config

import com.bazaarflipper.config.definitions.SettingCategory
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.definitions.SettingSpec
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterPreset
import com.bazaarflipper.ui.screens.SettingsSession
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class SettingRegistryTest {
    private fun loadLangMap(): Map<String, String> {
        val stream = javaClass.classLoader.getResourceAsStream("assets/bazaar_flipper/lang/en_us.json")
        assertNotNull(stream, "Missing assets/bazaar_flipper/lang/en_us.json")
        val raw = stream!!.use { it.readBytes().toString(StandardCharsets.UTF_8) }
        val obj = Json.parseToJsonElement(raw).jsonObject
        return obj.mapValues { it.value.toString().trim('"') }
    }

    @Test
    fun `registry defines 10 active categories, unique IDs, Coflnet settings, and zero removed dead settings`() {
        assertEquals(10, SettingCategory.entries.size)
        val ids = SettingRegistry.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "Duplicate setting IDs detected")
        assertTrue(ids.none { it.contains("autoActionEnabled") })
        assertNull(SettingRegistry.byId("general.fuckItWeBallMode"))
        assertNull(SettingRegistry.byId("dataSource.auctionApiEnabled"))
        assertNull(SettingRegistry.byId("keybinds.open_flip_table"))
        assertNull(SettingRegistry.byId("keybinds.open_graphs"))

        val requiredActiveIds = listOf(
            "filters.activePreset",
            "general.bazaarFlipperUpgrade",
            "general.flipSpeed",
            "general.developerMode",
            "filters.minMarginCoins",
            "filters.minMarginPercent",
            "filters.minHourlyVolume",
            "filters.preferKnownVolume",
            "filters.estimatedFillShare",
            "filters.minEstimatedProfitPerHour",
            "filters.maxOrderBudgetCoins",
            "filters.maxSpreadRatio",
            "filters.minOrderCount",
            "filters.applyUndercut",
            "filters.maxResults",
            "filters.excludeShards",
            "dataSource.marketSourceMode",
            "orders.bazaarNavigationMode",
            "dataSource.coflnetApiBaseUrl",
            "dataSource.coflnetSessionToken",
            "dataSource.coflnetPollIntervalSec",
            "dataSource.coflnetBatchSize",
            "dataSource.apiBaseUrl",
            "dataSource.apiKey",
            "dataSource.bazaarApiPollIntervalSec",
            "orders.maxActiveOrders",
            "orders.dynamicSlotScalingEnabled",
            "orders.earlyPartialBuyHarvestEnabled",
            "orders.partialHarvestMinCoins",
            "orders.timedStopLossEscapeMinutes",
            "orders.maxSessionStopLossCoins",
            "orders.sessionAutoUnwindMinutes",
            "orders.sessionProfitTargetCoins",
            "orders.sessionDailyLimitStopPercent",
            "orders.autoRecoveryEnabled",
            "orders.autoRecoveryDelaySec",
            "orders.autoRecoveryMaxRetries",
            "orders.discordWebhookAlertsEnabled",
            "orders.discordHourlySummaryEnabled",
            "orders.autoNoRenderWhileFlipping",
            "orders.noRenderFpsCap",
            "general.updateCheckEnabled",
            "filters.spikeRejectionEnabled",
            "filters.maxSpikeAbove7dMedianPercent",
            "orders.backgroundRunAndUngrabMouse",
            "orders.requireLivePurseForAutoBuy",
            "orders.confirmPriceTolerancePercent",
            "orders.minOrderAgeBeforeCancelSec",
            "orders.orderCancelMinutesPerMillion",
            "orders.cancelSuppressSec",
            "orders.actionDelayMs",
            "hud.enabled",
            "hud.hideWhenIdle",
            "hud.autoResize",
            "hud.showProfitSparkline",
            "hud.topFlips.offsetX",
            "hud.topFlips.offsetY",
            "advanced.debugLogging",
        )
        for (req in requiredActiveIds) {
            assertNotNull(SettingRegistry.byId(req), "Missing active setting $req")
        }
    }

    @Test
    fun `every category and setting key exists in en_us lang json`() {
        val lang = loadLangMap()
        for (cat in SettingCategory.entries) {
            assertTrue(cat.titleKey in lang, "Missing lang key ${cat.titleKey}")
            assertTrue(cat.shortTitleKey in lang, "Missing lang key ${cat.shortTitleKey}")
        }
        for (spec in SettingRegistry.all) {
            assertTrue(spec.nameKey in lang, "Missing lang key ${spec.nameKey}")
            assertTrue(spec.descriptionKey in lang, "Missing lang key ${spec.descriptionKey}")
            spec.disabledReasonKey?.let { key ->
                assertTrue(key in lang, "Missing lang key $key")
            }
        }
        assertTrue("key.bazaar_flipper.toggle_hud" in lang)
        assertTrue("key.bazaar_flipper.emergency_stop" in lang)
        assertTrue("key.bazaar_flipper.open_settings" in lang)
        assertTrue("key.bazaar_flipper.toggle_flipping" in lang)
        assertTrue("key.bazaar_flipper.pause_flipping" in lang)
        assertTrue("key.bazaar_flipper.open_hud_editor" in lang)
        assertTrue("key.bazaar_flipper.toggle_no_render" in lang)

        val keybindIds = SettingRegistry.byCategory(SettingCategory.KEYBINDS).map { it.id }.toSet()
        assertEquals(
            setOf(
                "keybinds.open_settings",
                "keybinds.toggle_flipping",
                "keybinds.pause_flipping",
                "keybinds.emergency_stop",
                "keybinds.toggle_hud",
                "keybinds.open_hud_editor",
                "keybinds.toggle_no_render",
            ),
            keybindIds,
        )
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `search, reset, modified marker, preset apply, and simple vs developer mode visibility work accurately`() {
        val lang = loadLangMap()
        val purseHits = SettingRegistry.search("purse") { lang[it] ?: it }
        assertTrue(purseHits.any { it.id == "orders.requireLivePurseForAutoBuy" })

        val taxHits = SettingRegistry.search("1.125") { lang[it] ?: it }
        assertTrue(taxHits.any { it.id == "general.bazaarFlipperUpgrade" })

        val spec = SettingRegistry.byId("filters.minMarginCoins") as SettingSpec<Double>
        val defaults = AppConfig()
        assertFalse(spec.isModified(defaults))
        val edited = spec.setter(defaults, 999.0)
        assertTrue(spec.isModified(edited))
        assertEquals(defaults, spec.reset(edited))

        val manipDev = SettingRegistry.byId("filters.manipulationDeviationPercent")!!
        assertTrue(manipDev.enabledWhen(defaults))
        assertFalse(manipDev.enabledWhen(defaults.copy(filters = defaults.filters.copy(manipulationWarningEnabled = false))))

        val resetCats = SettingRegistry.resetCategory(edited, SettingCategory.FLIP_FINDER)
        assertEquals(defaults.filters.minMarginCoins, resetCats.filters.minMarginCoins, 1e-9)

        // Finding #4: fresh AppConfig() already matches BALANCED (Max Profit) preset with zero drift!
        assertEquals(defaults, com.bazaarflipper.engine.FlipPresets.applyPreset(defaults, FilterPreset.BALANCED))

        // Changing Profit Preset via SettingRegistry applies full preset values (filters + orders)
        val presetSpec = SettingRegistry.byId("filters.activePreset") as SettingSpec<FilterPreset>
        val highTicket = presetSpec.setter(defaults, FilterPreset.HIGH_MARGIN)
        assertEquals(FilterPreset.HIGH_MARGIN, highTicket.filters.activePreset)
        assertEquals(5_000.0, highTicket.filters.minMarginCoins, 1e-9)
        assertEquals(2.0, highTicket.filters.minMarginPercent, 1e-9)
        assertEquals(6, highTicket.orders.maxActiveOrders)
        assertEquals(60L, highTicket.orders.outbidRelistCooldownSec)

        // Finding #5: editing any preset-controlled field flips activePreset to CUSTOM, and resetting restores it
        val maxOrdersSpec = SettingRegistry.byId("orders.maxActiveOrders") as SettingSpec<Int>
        val customOrders = maxOrdersSpec.setter(highTicket, 10)
        assertEquals(FilterPreset.CUSTOM, customOrders.filters.activePreset)
        val backToHighTicket = maxOrdersSpec.setter(customOrders, 6)
        assertEquals(FilterPreset.HIGH_MARGIN, backToHighTicket.filters.activePreset)

        // Finding #6: FlipSpeed syncs actionDelayMs and enabling Developer Mode keeps current FlipSpeed's delay
        val speedSpec = SettingRegistry.byId("general.flipSpeed") as SettingSpec<FlipSpeed>
        val devSpec = SettingRegistry.byId("general.developerMode") as SettingSpec<Boolean>
        val slowSimple = speedSpec.setter(defaults, FlipSpeed.LEGIT)
        assertEquals(FlipSpeed.LEGIT.actionDelayMs, slowSimple.orders.actionDelayMs)
        val slowDev = devSpec.setter(slowSimple, true)
        assertEquals(FlipSpeed.LEGIT.actionDelayMs, slowDev.effectiveActionDelayMs)

        // Simple mode (developerMode = false) shows only minimal Quick Start settings & hides Coflnet/advanced tuning
        val simpleSession = SettingsSession(AppConfig())
        val simpleGeneral = simpleSession.visibleSpecs(SettingCategory.GENERAL).map { it.id }
        assertEquals(
            listOf(
                "filters.activePreset",
                "general.bazaarFlipperUpgrade",
                "general.flipSpeed",
                "orders.maxActiveOrders",
                "orders.dynamicSlotScalingEnabled",
                "orders.backgroundRunAndUngrabMouse",
                "orders.alertOnAutomationPause",
                "orders.naturalBreaksEnabled",
                "orders.purseFloorReserveCoins",
                "general.developerMode",
            ),
            simpleGeneral,
        )
        assertTrue(simpleSession.visibleSpecs(SettingCategory.DATA).isEmpty())
        assertEquals(
            listOf(
                "orders.sessionAutoUnwindMinutes",
                "orders.sessionProfitTargetCoins",
                "orders.sessionDailyLimitStopPercent",
                "orders.autoRecoveryEnabled",
                "orders.discordWebhookAlertsEnabled",
                "orders.discordHourlySummaryEnabled",
                "orders.autoNoRenderWhileFlipping",
            ),
            simpleSession.visibleSpecs(SettingCategory.ORDERS_AND_PROFIT).map { it.id },
        )
        assertTrue("filters.maxOrderBudgetCoins" in simpleSession.visibleSpecs(SettingCategory.FLIP_FINDER).map { it.id })
        assertTrue(simpleSession.visibleSpecs(SettingCategory.ADVANCED).isEmpty())

        // Enabling Developer Mode unlocks Orders & Profit, Data (including Coflnet), Advanced, and full Flip Finder controls
        val devSession = SettingsSession(AppConfig(general = AppConfig().general.copy(developerMode = true)))
        assertTrue("dataSource.coflnetApiBaseUrl" in devSession.visibleSpecs(SettingCategory.DATA).map { it.id })
        assertTrue("dataSource.coflnetSessionToken" in devSession.visibleSpecs(SettingCategory.DATA).map { it.id })
        assertTrue("orders.outbidRelistCooldownSec" in devSession.visibleSpecs(SettingCategory.ORDERS_AND_PROFIT).map { it.id })
        assertTrue("filters.maxSpreadRatio" in devSession.visibleSpecs(SettingCategory.FLIP_FINDER).map { it.id })
    }
}
