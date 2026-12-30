package com.bazaarflipper.ui.screens

import com.bazaarflipper.config.definitions.SettingCategory
import com.bazaarflipper.config.definitions.SettingRegistry
import com.bazaarflipper.config.definitions.SettingSpec
import com.bazaarflipper.config.model.AppConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class SettingsSessionTest {
    private fun loadLangMap(): Map<String, String> {
        val stream = javaClass.classLoader.getResourceAsStream("assets/bazaar_flipper/lang/en_us.json")
        assertNotNull(stream)
        val raw = stream!!.use { it.readBytes().toString(StandardCharsets.UTF_8) }
        return Json.parseToJsonElement(raw).jsonObject.mapValues { it.value.toString().trim('"') }
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `undo redo live preview dirty markers and reset single category all work accurately`() {
        val previews = ArrayList<AppConfig>()
        val initial = AppConfig()
        val session = SettingsSession(initial, onPreview = { previews.add(it) })

        val minMargin = SettingRegistry.byId("filters.minMarginCoins") as SettingSpec<Double>
        val maxOrders = SettingRegistry.byId("orders.maxActiveOrders") as SettingSpec<Int>

        assertFalse(session.isDirty)
        assertFalse(session.canUndo)
        assertFalse(session.canRedo)
        assertFalse(session.categoryHasChanges(SettingCategory.FLIP_FINDER))

        session.setValue(minMargin, 250.0)
        assertTrue(session.isDirty)
        assertTrue(session.canUndo)
        assertTrue(session.isModifiedFromDefault(minMargin))
        assertTrue(session.categoryHasChanges(SettingCategory.FLIP_FINDER))
        assertTrue(session.categoryHasUnsavedChanges(SettingCategory.FLIP_FINDER))
        assertEquals(250.0, previews.last().filters.minMarginCoins, 1e-9)

        session.setValue(maxOrders, 10)
        assertEquals(2, session.undoCount)
        assertTrue(session.categoryHasChanges(SettingCategory.ORDERS_AND_PROFIT))

        // Undo -> reverts maxOrders only, clears redo when new edit happens
        assertNotNull(session.undo())
        assertEquals(initial.orders.maxActiveOrders, session.currentConfig.orders.maxActiveOrders)
        assertEquals(250.0, session.currentConfig.filters.minMarginCoins, 1e-9)
        assertTrue(session.canRedo)

        // Redo -> restores maxOrders
        assertNotNull(session.redo())
        assertEquals(10, session.currentConfig.orders.maxActiveOrders)
        assertNull(session.redo())

        // Reset single setting
        session.resetSetting(minMargin)
        assertEquals(initial.filters.minMarginCoins, session.currentConfig.filters.minMarginCoins, 1e-9)
        assertTrue(session.categoryHasChanges(SettingCategory.ORDERS_AND_PROFIT))

        // Reset category
        session.resetCategory(SettingCategory.ORDERS_AND_PROFIT)
        assertEquals(initial.orders.maxActiveOrders, session.currentConfig.orders.maxActiveOrders)

        // Reset all + cancel revert
        session.setValue(minMargin, 500.0)
        session.setValue(maxOrders, 8)
        session.resetAll()
        assertEquals(AppConfig(), session.currentConfig)
        session.setValue(maxOrders, 6)
        val reverted = session.revert()
        assertEquals(initial, reverted)
        assertFalse(session.isDirty)
        assertFalse(session.canUndo)
        assertFalse(session.canRedo)
        assertEquals(initial, session.commit())
    }

    @Test
    fun `search finds settings across categories and returns empty state for gibberish`() {
        val lang = loadLangMap()
        val session = SettingsSession(AppConfig())

        val outbidHits = session.search("outbid") { lang[it] ?: it }
        assertTrue(outbidHits.any { it.id == "orders.outbidRelistCooldownSec" })

        val purseHits = session.search("purse") { lang[it] ?: it }
        assertTrue(purseHits.any { it.id == "filters.budgetFractionOfPurse" })
        assertTrue(purseHits.any { it.id == "orders.requireLivePurseForAutoBuy" })

        val empty = session.search("zzzz_no_such_setting_xyz") { lang[it] ?: it }
        assertTrue(empty.isEmpty())
    }

    @Test
    fun `responsive layout renders centered modal smaller than screen, collapses details below 540px, and fits 320x240 to 4K`() {
        val tiny = SettingsLayout.compute(320, 240)
        assertFalse(tiny.showDetailsPanel)
        assertNull(tiny.details)
        assertTrue(tiny.compactSidebar)
        assertTrue(tiny.panel.x >= 0 && tiny.panel.y >= 0)
        assertTrue(tiny.panel.right <= 320 && tiny.panel.bottom <= 240)
        assertTrue(tiny.center.width >= 120)
        assertTrue(tiny.center.right <= tiny.panel.right)
        assertTrue(tiny.footer.bottom <= tiny.panel.bottom)

        val sd = SettingsLayout.compute(640, 480)
        assertFalse(sd.showDetailsPanel)
        assertNull(sd.details)
        assertTrue(sd.panel.x > 0 && sd.panel.y > 0)
        assertTrue(sd.panel.width < 640 && sd.panel.height < 480)
        assertTrue(sd.center.width > 300)

        val hd = SettingsLayout.compute(1280, 720)
        assertTrue(hd.showDetailsPanel)
        assertNotNull(hd.details)
        assertTrue(hd.panel.x > 0 && hd.panel.y > 0)
        assertTrue(hd.panel.width < 1280 && hd.panel.height < 720)
        assertEquals((1280 - hd.panel.width) / 2, hd.panel.x)
        assertEquals((720 - hd.panel.height) / 2, hd.panel.y)
        assertTrue(hd.details!!.right <= hd.panel.right)
        assertTrue(hd.center.right < hd.details!!.x)

        val uhd = SettingsLayout.compute(3840, 2160)
        assertTrue(uhd.showDetailsPanel)
        assertNotNull(uhd.details)
        assertTrue(uhd.panel.width <= 640 && uhd.panel.height <= 390)
        assertTrue(uhd.details!!.right <= uhd.panel.right)
        assertTrue(uhd.footer.bottom <= uhd.panel.bottom)

        // User can explicitly hide details panel even on wide screens.
        val hidden = SettingsLayout.compute(1280, 720, detailsRequested = false)
        assertFalse(hidden.showDetailsPanel)
        assertNull(hidden.details)
    }

    @Test
    fun `all Phase 3 screen and modal i18n keys exist in en_us json`() {
        val lang = loadLangMap()
        val requiredKeys = listOf(
            "bazaar_flipper.settings.title",
            "bazaar_flipper.settings.search_placeholder",
            "bazaar_flipper.settings.empty_search",
            "bazaar_flipper.settings.undo",
            "bazaar_flipper.settings.redo",
            "bazaar_flipper.settings.reset_category",
            "bazaar_flipper.settings.reset_all",
            "bazaar_flipper.settings.open_theme_editor",
            "bazaar_flipper.modal.reset_category.title",
            "bazaar_flipper.modal.reset_all.title",
            "bazaar_flipper.modal.unsaved.title",
            "bazaar_flipper.about.open_config_folder",
            "bazaar_flipper.about.copy_debug_info",
            "bazaar_flipper.theme_editor.title",
            "bazaar_flipper.theme_editor.fix_contrast",
            "bazaar_flipper.theme_editor.contrast_ok",
        )
        for (key in requiredKeys) {
            assertTrue(key in lang, "Missing Phase 3 lang key: $key")
        }
    }
}
