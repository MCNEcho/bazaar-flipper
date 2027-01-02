package com.bazaarflipper.ui.theme

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets

class ThemeContrastTest {
    @Test
    fun `all 32 built-in themes are read-only, unique, localized, valid alpha, and pass WCAG AA 4_5 contrast`() {
        assertEquals(32, BuiltInThemes.ALL.size)
        assertEquals(32, BuiltInThemes.ALL.map { it.id }.toSet().size)

        val stream = javaClass.classLoader.getResourceAsStream("assets/bazaar_flipper/lang/en_us.json")
        assertNotNull(stream, "Missing en_us.json")
        val langKeys = Json.parseToJsonElement(stream!!.use { it.readBytes().toString(StandardCharsets.UTF_8) }).jsonObject.keys

        for (theme in BuiltInThemes.ALL) {
            assertTrue(theme.builtIn, "${theme.id} should be builtIn")
            assertTrue("bazaar_flipper.theme.${theme.id}" in langKeys, "Missing lang key for theme ${theme.id}")
            assertTrue(ColorMath.alpha(theme.background) >= 0xD0, "${theme.id} background alpha too low")
            assertTrue(ColorMath.alpha(theme.surface) >= 0xD0, "${theme.id} surface alpha too low")
            assertEquals(0xFF, ColorMath.alpha(theme.primaryText), "${theme.id} primaryText must be opaque")
            assertEquals(0xFF, ColorMath.alpha(theme.textOnAccent), "${theme.id} textOnAccent must be opaque")

            val issues = ContrastChecker.auditTheme(theme)
            assertTrue(
                issues.isEmpty(),
                "Theme '${theme.id}' failed WCAG AA contrast: " +
                    issues.joinToString { "${it.foregroundRole} on ${it.backgroundRole}=${"%.2f".format(it.ratio)}" },
            )
        }
    }

    @Test
    fun `contrast checker flags bad pairs and one-click fixer restores 4_5 ratio`() {
        val bad = BuiltInThemes.DARK.copy(
            id = "bad_test",
            name = "Bad Test",
            builtIn = false,
            primaryText = 0xFF1A2230.toInt(),
            textOnAccent = 0xFF5555AA.toInt(),
        )
        val issues = ContrastChecker.auditTheme(bad)
        assertTrue(issues.isNotEmpty())

        val fixed = ContrastChecker.applyFixes(bad)
        assertTrue(ContrastChecker.auditTheme(fixed).isEmpty())
        assertTrue(ContrastChecker.meetsAA(fixed.primaryText, fixed.background))
        assertTrue(ContrastChecker.meetsAA(fixed.textOnAccent, fixed.accent))
    }

    @Test
    fun `ThemeManager enforces read-only built-ins with copy-on-edit, rename, delete, export and import`() {
        val manager = ThemeManager()
        assertFalse(manager.delete("dark"))
        assertNull(manager.rename("dark", "Hacked"))

        val copy = manager.saveCustom(BuiltInThemes.DARK.copy(accent = 0xFF00AAFF.toInt()))
        assertFalse(copy.builtIn)
        assertNotEquals("dark", copy.id)
        assertEquals(0xFF00AAFF.toInt(), manager.byId(copy.id)!!.accent)

        val renamed = manager.rename(copy.id, "Ocean Dark")
        assertEquals("Ocean Dark", renamed!!.name)

        val exported = manager.exportThemeJson(copy.id)
        val imported = manager.importThemeJson(exported)
        assertFalse(imported.builtIn)
        assertNotEquals(copy.id, imported.id)
        assertEquals("Ocean Dark", imported.name)
        assertEquals(copy.accent, imported.accent)

        assertTrue(manager.delete(copy.id))
        assertNull(manager.byId(copy.id))

        assertThrows(IllegalArgumentException::class.java) {
            manager.exportThemeJson("non_existent")
        }
    }

    @Test
    fun `accent override and opacity preserve readability`() {
        val active = ThemeManager().resolveActive(
            themeId = "dark",
            accentOverride = 0xFFFFFF00.toInt(),
            backgroundOpacity = 0.7,
        )
        assertEquals(0xFFFFFF00.toInt(), active.accent)
        assertTrue(ContrastChecker.meetsAA(active.textOnAccent, active.accent))
        assertTrue(ColorMath.alpha(active.background) < ColorMath.alpha(BuiltInThemes.DARK.background))
    }
}
