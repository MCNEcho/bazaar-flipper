package com.bazaarflipper.config

import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.storage.ConfigStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class ConfigStoreTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `creates default v5 config atomically and round trips updates with debounced flush`() {
        val path = ConfigStore.defaultPath(tempDir)
        val store = ConfigStore(path, debounceMs = 150L)

        val initial = store.load()
        assertEquals(AppConfig(), initial)
        assertTrue(Files.exists(path))
        assertTrue(Files.readString(path, StandardCharsets.UTF_8).contains("\"schemaVersion\": ${AppConfig.CURRENT_SCHEMA_VERSION}"))

        store.update { cfg ->
            cfg.copy(
                filters = cfg.filters.copy(minMarginCoins = 750.0, maxResults = 35),
                hud = cfg.hud.copy(enabled = false),
            )
        }
        store.flushSave()
        store.close()

        val reloaded = ConfigStore(path).load()
        assertEquals(750.0, reloaded.filters.minMarginCoins, 1e-9)
        assertEquals(35, reloaded.filters.maxResults)
        assertEquals(false, reloaded.hud.enabled)
    }

    @Test
    fun `corrupt config is backed up to bak, defaults loaded, and one-time notice queued`() {
        val path = ConfigStore.defaultPath(tempDir)
        Files.createDirectories(path.parent)
        val corrupt = "{broken json!!!"
        Files.writeString(path, corrupt, StandardCharsets.UTF_8)

        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(AppConfig(), loaded)

        val backup = path.resolveSibling("config.json.bak")
        assertTrue(Files.exists(backup))
        assertEquals(corrupt, Files.readString(backup, StandardCharsets.UTF_8))

        val notice = store.consumePendingNotice()
        assertNotNull(notice)
        assertTrue(notice!!.contains("config.json.bak"))
        assertNull(store.consumePendingNotice())
        store.close()
    }

    @Test
    fun `single bad-typed field resets only that field while preserving valid fields and ignoring unknown keys`() {
        val path = ConfigStore.defaultPath(tempDir)
        Files.createDirectories(path.parent)
        val partialBad = """
            {
              "schemaVersion": 5,
              "unknownFutureSection": { "foo": 123 },
              "filters": {
                "minMarginCoins": "not_a_number",
                "minMarginPercent": 4.5,
                "maxResults": 9999
              },
              "dataSource": {
                "coflnetApiBaseUrl": "ftp://invalid.example",
                "bazaarApiPollIntervalSec": 55
              }
            }
        """.trimIndent()
        Files.writeString(path, partialBad, StandardCharsets.UTF_8)

        val store = ConfigStore(path)
        val loaded = store.load()
        assertEquals(100.0, loaded.filters.minMarginCoins, 1e-9) // reset to default
        assertEquals(4.5, loaded.filters.minMarginPercent, 1e-9) // preserved!
        assertEquals(200, loaded.filters.maxResults) // clamped!
        assertEquals("https://sky.coflnet.com", loaded.dataSource.coflnetApiBaseUrl) // reset invalid URL
        assertEquals(55, loaded.dataSource.bazaarApiPollIntervalSec) // preserved!
        assertTrue(store.lastWarnings.isNotEmpty())
        store.close()
    }
}
