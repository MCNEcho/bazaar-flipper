package com.bazaarflipper.ui.theme

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

class ThemeManager(
    initialCustomThemes: List<ThemePalette> = emptyList(),
) {
    private val jsonCodec = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val customThemes = LinkedHashMap<String, ThemePalette>()

    init {
        for (theme in initialCustomThemes) {
            if (BuiltInThemes.byId(theme.id) == null) {
                customThemes[theme.id] = theme.copy(builtIn = false)
            }
        }
    }

    fun allThemes(): List<ThemePalette> = BuiltInThemes.ALL + customThemes.values

    fun customThemesList(): List<ThemePalette> = customThemes.values.toList()

    fun byId(id: String): ThemePalette? =
        BuiltInThemes.byId(id) ?: customThemes[id.lowercase(Locale.ROOT)]

    fun resolveActive(
        themeId: String,
        accentOverride: Int? = null,
        backgroundOpacity: Double = 1.0,
    ): ThemePalette {
        val base = byId(themeId) ?: BuiltInThemes.DARK
        val withOpacity = if (backgroundOpacity < 0.999) base.withBackgroundOpacity(backgroundOpacity) else base
        return if (accentOverride != null) withOpacity.withAccentOverride(accentOverride) else withOpacity
    }

    fun duplicate(sourceId: String, newName: String): ThemePalette {
        val source = byId(sourceId) ?: BuiltInThemes.DARK
        val safeName = newName.trim().ifEmpty { "${source.name} Copy" }
        val uniqueId = generateUniqueId(safeName)
        val copy = source.copy(id = uniqueId, name = safeName, builtIn = false)
        customThemes[uniqueId] = copy
        return copy
    }

    fun saveCustom(palette: ThemePalette): ThemePalette {
        if (palette.builtIn || BuiltInThemes.byId(palette.id) != null) {
            return duplicate(palette.id, "${palette.name} Custom").copy(
                background = palette.background,
                surface = palette.surface,
                raisedSurface = palette.raisedSurface,
                border = palette.border,
                primaryText = palette.primaryText,
                mutedText = palette.mutedText,
                accent = palette.accent,
                textOnAccent = palette.textOnAccent,
                success = palette.success,
                warning = palette.warning,
                error = palette.error,
                info = palette.info,
                focusOutline = palette.focusOutline,
                series1 = palette.series1,
                series2 = palette.series2,
                series3 = palette.series3,
                series4 = palette.series4,
                series5 = palette.series5,
                series6 = palette.series6,
                bazaarBuy = palette.bazaarBuy,
                bazaarSell = palette.bazaarSell,
                bazaarProfit = palette.bazaarProfit,
                bazaarLoss = palette.bazaarLoss,
                staleData = palette.staleData,
                backgroundImage = palette.backgroundImage,
            ).also { customThemes[it.id] = it }
        }
        val stored = palette.copy(id = palette.id.lowercase(Locale.ROOT), builtIn = false)
        customThemes[stored.id] = stored
        return stored
    }

    fun rename(customId: String, newName: String): ThemePalette? {
        val key = customId.lowercase(Locale.ROOT)
        if (BuiltInThemes.byId(key) != null) return null
        val existing = customThemes[key] ?: return null
        val updated = existing.copy(name = newName.trim().ifEmpty { existing.name })
        customThemes[key] = updated
        return updated
    }

    fun delete(customId: String): Boolean {
        val key = customId.lowercase(Locale.ROOT)
        if (BuiltInThemes.byId(key) != null) return false
        return customThemes.remove(key) != null
    }

    fun exportThemeJson(themeId: String): String {
        val theme = byId(themeId) ?: throw IllegalArgumentException("Unknown theme id '$themeId'")
        return jsonCodec.encodeToString(theme) + "\n"
    }

    fun importThemeJson(rawJson: String): ThemePalette {
        val decoded = jsonCodec.decodeFromString<ThemePalette>(rawJson)
        val safeName = decoded.name.trim().ifEmpty {
            throw IllegalArgumentException("Imported theme name cannot be blank")
        }
        val uniqueId = generateUniqueId(safeName)
        val imported = decoded.copy(id = uniqueId, name = safeName, builtIn = false)
        customThemes[uniqueId] = imported
        return imported
    }

    private fun generateUniqueId(name: String): String {
        val slug = name.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifEmpty { "custom_theme" }
        var candidate = "custom_$slug"
        var index = 2
        while (byId(candidate) != null) {
            candidate = "custom_${slug}_$index"
            index++
        }
        return candidate
    }
}
