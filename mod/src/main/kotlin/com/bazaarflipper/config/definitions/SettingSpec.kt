package com.bazaarflipper.config.definitions

import com.bazaarflipper.config.model.AppConfig

enum class SettingCategory(
    val id: String,
    val titleKey: String,
    val shortTitleKey: String,
) {
    GENERAL("general", "bazaar_flipper.category.general", "bazaar_flipper.category.general.short"),
    LIVE_FLIPS("live_flips", "bazaar_flipper.category.live_flips", "bazaar_flipper.category.live_flips.short"),
    FLIP_FINDER("flip_finder", "bazaar_flipper.category.flip_finder", "bazaar_flipper.category.flip_finder.short"),
    ORDERS_AND_PROFIT("orders_and_profit", "bazaar_flipper.category.orders_and_profit", "bazaar_flipper.category.orders_and_profit.short"),
    ALERTS("alerts", "bazaar_flipper.category.alerts", "bazaar_flipper.category.alerts.short"),
    HUD("hud", "bazaar_flipper.category.hud", "bazaar_flipper.category.hud.short"),
    GRAPHS("graphs", "bazaar_flipper.category.graphs", "bazaar_flipper.category.graphs.short"),
    APPEARANCE("appearance", "bazaar_flipper.category.appearance", "bazaar_flipper.category.appearance.short"),
    KEYBINDS("keybinds", "bazaar_flipper.category.keybinds", "bazaar_flipper.category.keybinds.short"),
    DATA("data", "bazaar_flipper.category.data", "bazaar_flipper.category.data.short"),
    PROFILES("profiles", "bazaar_flipper.category.profiles", "bazaar_flipper.category.profiles.short"),
    ADVANCED("advanced", "bazaar_flipper.category.advanced", "bazaar_flipper.category.advanced.short"),
    ABOUT("about", "bazaar_flipper.category.about", "bazaar_flipper.category.about.short"),
}

sealed interface SettingType {
    data object BoolType : SettingType
    data class IntRange(val min: Int, val max: Int, val step: Int = 1) : SettingType
    data class LongRange(val min: Long, val max: Long, val step: Long = 1L) : SettingType
    data class DoubleRange(
        val min: Double,
        val max: Double,
        val step: Double = 0.1,
        val strictMin: Boolean = false,
    ) : SettingType

    data class EnumChoice<E : Enum<E>>(val values: List<E>) : SettingType
    data class StringText(
        val maxLength: Int = 200,
        val isSecret: Boolean = false,
        val isUrl: Boolean = false,
    ) : SettingType

    data class StringSetChoice(val hintKey: String = "") : SettingType
    data class Keybind(val translationKey: String, val defaultKeyCode: Int) : SettingType
}

data class SettingSpec<T>(
    val id: String,
    val category: SettingCategory,
    val group: String,
    val type: SettingType,
    val defaultValue: T,
    val nameKey: String,
    val descriptionKey: String,
    val disabledReasonKey: String? = null,
    val keywords: List<String> = emptyList(),
    val advancedOnly: Boolean = false,
    val visibleWhen: (AppConfig) -> Boolean = { true },
    val enabledWhen: (AppConfig) -> Boolean = { true },
    val getter: (AppConfig) -> T,
    val setter: (AppConfig, T) -> AppConfig,
) {
    fun reset(config: AppConfig): AppConfig = setter(config, defaultValue)
    fun isModified(config: AppConfig): Boolean = getter(config) != defaultValue
}
