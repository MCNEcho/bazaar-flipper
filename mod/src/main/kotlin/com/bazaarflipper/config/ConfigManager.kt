package com.bazaarflipper.config

import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import java.nio.file.Path

/**
 * Compatibility facade delegating to the single canonical [ConfigStore] (`schemaVersion = 2`).
 */
object ConfigManager {
    const val MOD_CONFIG_DIR = ConfigStore.MOD_CONFIG_DIR
    const val CONFIG_FILE_NAME = ConfigStore.CONFIG_FILE_NAME

    @Volatile
    private var activeStore: ConfigStore? = null

    fun defaultPath(configDir: Path): Path = ConfigStore.defaultPath(configDir)

    fun store(path: Path): ConfigStore {
        val existing = activeStore
        if (existing != null && existing.path == path) {
            return existing
        }
        return ConfigStore(path).also { activeStore = it }
    }

    fun currentStore(): ConfigStore? = activeStore

    fun load(path: Path): ModConfig {
        val store = store(path)
        return store.load().toLegacyModConfig()
    }

    fun loadAppConfig(path: Path): AppConfig {
        val store = store(path)
        return store.load()
    }

    fun save(path: Path, config: ModConfig) {
        val existing = activeStore
        val store = if (existing != null && existing.path == path) existing else ConfigStore(path).also { activeStore = it }
        val base = if (existing != null && existing.path == path) existing.current else AppConfig()
        store.saveNow(AppConfig.fromLegacyModConfig(config, base))
    }

    fun encode(config: ModConfig): String =
        ConfigStore.encode(AppConfig.fromLegacyModConfig(config))

    fun decode(json: String, sourceLabel: String = "config.json"): ModConfig =
        try {
            ConfigStore.decodeResilient(json, sourceLabel).first.toLegacyModConfig()
        } catch (_: IllegalArgumentException) {
            ModConfig()
        }
}
