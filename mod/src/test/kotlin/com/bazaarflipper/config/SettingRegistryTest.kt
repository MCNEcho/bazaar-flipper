package com.bazaarflipper.config

import com.bazaarflipper.config.definitions.SettingCategory
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.definitions.SettingSpec
import com.bazaarflipper.config.model.AppConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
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
    fun `registry defines all 13 categories, unique IDs, all 35 active carried-over settings, and zero dead autoActionEnabled`() {
        assertEquals(13, SettingCategory.entries.size)
        val ids = SettingRegistry.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "Duplicate setting IDs detected")
        assertTrue(ids.none { it.contains("autoActionEnabled") })

        val requiredLegacyIds = listOf(
            "general.bazaarFlipperUpgrade",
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
            "dataSource.marketSourceMode",
            "orders.bazaarNavigationMode",
            "dataSource.coflnetApiBaseUrl",
            "dataSource.coflnetSessionToken",
            "dataSource.coflnetPollIntervalSec",
            "dataSource.coflnetBatchSize",
            "dataSource.apiBaseUrl",
            "dataSource.apiKey",
            "dataSource.bazaarApiPollIntervalSec",
            "dataSource.auctionApiEnabled",
            "dataSource.auctionApiPollIntervalSec",
            "dataSource.auctionMaxPagesPerPoll",
            "orders.maxActiveOrders",
            "orders.requireLivePurseForAutoBuy",
            "orders.confirmPriceTolerancePercent",
            "orders.minOrderAgeBeforeCancelSec",
            "orders.orderCancelMinutesPerMillion",
            "orders.cancelSuppressSec",
            "orders.actionDelayMs",
            "hud.enabled",
            "hud.topFlips.offsetX",
            "hud.topFlips.offsetY",
            "advanced.debugLogging",
        )
        for (req in requiredLegacyIds) {
            assertNotNull(SettingRegistry.byId(req), "Missing carried-over setting $req")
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
        assertTrue("key.bazaar_flipper.open_flip_table" in lang)
        assertTrue("key.bazaar_flipper.open_hud_editor" in lang)
        assertTrue("key.bazaar_flipper.open_graphs" in lang)

        val keybindIds = SettingRegistry.byCategory(SettingCategory.KEYBINDS).map { it.id }.toSet()
        assertEquals(
            setOf(
                "keybinds.open_settings",
                "keybinds.toggle_flipping",
                "keybinds.pause_flipping",
                "keybinds.emergency_stop",
                "keybinds.toggle_hud",
                "keybinds.open_flip_table",
                "keybinds.open_hud_editor",
                "keybinds.open_graphs",
            ),
            keybindIds,
        )
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `search, reset, modified marker, and enabledWhen behave accurately`() {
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
    }
}
