package com.bazaarflipper.config

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.DataSourceConfig
import com.bazaarflipper.config.model.GeneralConfig
import com.bazaarflipper.config.storage.ConfigStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class ChangelogTest {
    @Test
    fun `bundled changelog resource loads cleanly and matches mod_version and fallback version`() {
        val releases = ChangelogCatalog.loadBundled()
        assertTrue(releases.isNotEmpty(), "Bundled changelog should have at least one release")
        val topVersion = ChangelogCatalog.normalizeVersion(releases.first().version)
        val fallbackBase = ChangelogCatalog.normalizeVersion(BazaarFlipperClient.FALLBACK_VERSION).substringBefore('-')
        assertEquals(
            fallbackBase,
            topVersion,
            "Top changelog release should match current mod fallback base version",
        )

        val gradleProps = Path.of("gradle.properties").takeIf { Files.exists(it) }
            ?: Path.of("mod", "gradle.properties").takeIf { Files.exists(it) }
        if (gradleProps != null) {
            val propsText = Files.readString(gradleProps, StandardCharsets.UTF_8)
            val modVer = Regex("""(?m)^\s*mod_version\s*=\s*(.+?)\s*$""").find(propsText)?.groupValues?.get(1)
            assertNotNull(modVer, "gradle.properties must define mod_version")
            assertEquals(
                ChangelogCatalog.normalizeVersion(modVer!!),
                ChangelogCatalog.normalizeVersion(BazaarFlipperClient.FALLBACK_VERSION),
                "FALLBACK_VERSION should match gradle.properties mod_version",
            )
            assertEquals(
                ChangelogCatalog.normalizeVersion(modVer).substringBefore('-'),
                topVersion,
                "Top changelog release should match gradle.properties base mod_version",
            )
        }

        for (rel in releases) {
            assertTrue(rel.version.isNotBlank(), "Release version must not be blank")
            assertTrue(rel.sections.isNotEmpty(), "Release ${rel.version} must have at least one section")
            for (sec in rel.sections) {
                assertTrue(sec.heading.isNotBlank(), "Section heading in ${rel.version} must not be blank")
                assertTrue(sec.items.isNotEmpty(), "Section '${sec.heading}' in ${rel.version} must have items")
                assertTrue(sec.items.all { it.isNotBlank() }, "Section items in ${rel.version} must not be blank")
            }
        }
    }

    @Test
    fun `normalizeVersion strips whitespace and leading v prefix`() {
        assertEquals("0.3.4", ChangelogCatalog.normalizeVersion("0.3.4"))
        assertEquals("0.3.4", ChangelogCatalog.normalizeVersion("v0.3.4"))
        assertEquals("0.3.4", ChangelogCatalog.normalizeVersion("  V0.3.4  "))
        assertEquals("0.3.4-beta.2", ChangelogCatalog.normalizeVersion("v0.3.4-beta.2"))
        assertEquals("", ChangelogCatalog.normalizeVersion("   "))
    }

    @Test
    fun `fresh install baseline prevents false update notice after quick setup completes`() {
        val fresh = AppConfig(general = GeneralConfig(quickSetupShown = false))
        val baselined = ChangelogCatalog.applyFreshInstallBaseline(fresh, "0.3.4")
        assertEquals("0.3.4", baselined.general.lastNotifiedChangelogVersion)
        assertEquals("", baselined.general.lastSeenChangelogVersion)
        assertTrue(ChangelogCatalog.hasUnreadUpdate(baselined, "0.3.4"))
        assertFalse(ChangelogCatalog.shouldShowUpgradeChatNotice(baselined, "0.3.4"))

        // User finishes Quick Setup / clicks Done in Settings -> still NO false "Updated to v0.3.4!" notice
        val afterQuickSetup = baselined.copy(general = baselined.general.copy(quickSetupShown = true))
        assertFalse(
            ChangelogCatalog.shouldShowUpgradeChatNotice(afterQuickSetup, "0.3.4"),
            "Fresh install completing Quick Setup must not trigger a false upgrade notice",
        )

        // When that user later upgrades to 0.3.5, the notice fires once!
        assertTrue(ChangelogCatalog.shouldShowUpgradeChatNotice(afterQuickSetup, "0.3.5"))
    }

    @Test
    fun `upgrade notice is once per version, allows pre-release to stable, and suppresses downgrades`() {
        // Existing pre-changelog user upgrading to 0.3.4
        val preChangelog = AppConfig(general = GeneralConfig(quickSetupShown = true))
        assertSame(preChangelog, ChangelogCatalog.applyFreshInstallBaseline(preChangelog, "0.3.4"))
        assertTrue(ChangelogCatalog.shouldShowUpgradeChatNotice(preChangelog, "0.3.4"))

        // Once emitted and persisted via markNotified, subsequent sessions do NOT re-emit,
        // while the About unread indicator stays visible until markSeen is called.
        val afterNotice = ChangelogCatalog.markNotified(preChangelog, "0.3.4")
        assertFalse(ChangelogCatalog.shouldShowUpgradeChatNotice(afterNotice, "0.3.4"))
        assertTrue(ChangelogCatalog.hasUnreadUpdate(afterNotice, "0.3.4"))
        assertSame(afterNotice, ChangelogCatalog.markNotified(afterNotice, "v0.3.4"))

        // Upgrading from 0.3.4-beta.2 -> 0.3.4 stable DOES notify
        val fromBeta = AppConfig(general = GeneralConfig(lastSeenChangelogVersion = "0.3.4-beta.2"))
        assertTrue(ChangelogCatalog.shouldShowUpgradeChatNotice(fromBeta, "0.3.4"))

        // Downgrading from 0.3.5 -> 0.3.4 does NOT announce "Updated to v0.3.4!"
        val downgradedFromSeen = AppConfig(general = GeneralConfig(lastSeenChangelogVersion = "0.3.5"))
        assertFalse(ChangelogCatalog.shouldShowUpgradeChatNotice(downgradedFromSeen, "0.3.4"))
        val downgradedFromNotified = AppConfig(general = GeneralConfig(lastNotifiedChangelogVersion = "0.3.5"))
        assertFalse(ChangelogCatalog.shouldShowUpgradeChatNotice(downgradedFromNotified, "0.3.4"))

        // Blank current version never notifies
        assertFalse(ChangelogCatalog.hasUnreadUpdate(preChangelog, "  "))
        assertFalse(ChangelogCatalog.shouldShowUpgradeChatNotice(preChangelog, ""))
    }

    @Test
    fun `markSeen and preserveState keep seen and notified state intact across edits and reverts`() {
        val initial = AppConfig()
        val marked = ChangelogCatalog.markSeen(initial, "v0.3.4")
        assertEquals("0.3.4", marked.general.lastSeenChangelogVersion)
        assertEquals("0.3.4", marked.general.lastNotifiedChangelogVersion)
        assertFalse(ChangelogCatalog.hasUnreadUpdate(marked, "0.3.4"))
        assertFalse(ChangelogCatalog.shouldShowUpgradeChatNotice(marked, "0.3.4"))

        // Idempotent when already marked
        assertSame(marked, ChangelogCatalog.markSeen(marked, "0.3.4"))
        assertSame(initial, ChangelogCatalog.markSeen(initial, ""))

        // Preserves both seen & notified when settings preview/commit/revert runs
        val reverted = ChangelogCatalog.preserveState(target = initial, live = marked)
        assertEquals("0.3.4", reverted.general.lastSeenChangelogVersion)
        assertEquals("0.3.4", reverted.general.lastNotifiedChangelogVersion)

        // Does not erase target state when live is blank
        val untouched = ChangelogCatalog.preserveState(target = marked, live = initial)
        assertEquals("0.3.4", untouched.general.lastSeenChangelogVersion)
        assertEquals("0.3.4", untouched.general.lastNotifiedChangelogVersion)
    }

    @Test
    fun `persistMetadataOnCommitted saves changelog seen flag without leaking unsaved settings draft to disk`(@TempDir tmpDir: Path) {
        val configFile = tmpDir.resolve("config.json")
        val store = ConfigStore(configFile)
        val initial = AppConfig(
            dataSource = DataSourceConfig(marketSourceMode = MarketSourceMode.HYBRID),
        )
        store.saveNow(initial)

        // Simulate user changing marketSourceMode to GUI in Settings preview (not committed),
        // then clicking About -> What's New, then manually undoing the edit and clicking Cancel.
        val unsavedDraft = initial.copy(
            dataSource = initial.dataSource.copy(marketSourceMode = MarketSourceMode.GUI),
        )
        val updatedLive = store.persistMetadataOnCommitted(unsavedDraft) { cfg ->
            ChangelogCatalog.markSeen(cfg, "0.3.4")
        }

        // In-memory draft keeps GUI + gets seen/notified updated immediately for UI
        assertEquals(MarketSourceMode.GUI, updatedLive.dataSource.marketSourceMode)
        assertEquals("0.3.4", updatedLive.general.lastSeenChangelogVersion)
        assertEquals("0.3.4", updatedLive.general.lastNotifiedChangelogVersion)

        // On-disk config MUST still have HYBRID (draft never leaked) AND persisted seen/notified = "0.3.4"
        val reloaded = ConfigStore(configFile).load()
        assertEquals(MarketSourceMode.HYBRID, reloaded.dataSource.marketSourceMode)
        assertEquals("0.3.4", reloaded.general.lastSeenChangelogVersion)
        assertEquals("0.3.4", reloaded.general.lastNotifiedChangelogVersion)
        store.close()
    }

    @Test
    fun `initialReleaseIndex matches exact, prerelease, and build-metadata versions`() {
        val releases = listOf(
            ChangelogRelease(version = "0.3.4"),
            ChangelogRelease(version = "0.3.3"),
            ChangelogRelease(version = "0.3.2"),
        )
        assertEquals(0, ChangelogCatalog.initialReleaseIndex(releases, "0.3.4"))
        assertEquals(0, ChangelogCatalog.initialReleaseIndex(releases, "v0.3.4-beta.2"))
        assertEquals(1, ChangelogCatalog.initialReleaseIndex(releases, "0.3.3"))
        assertEquals(1, ChangelogCatalog.initialReleaseIndex(releases, "0.3.3+mc26.3"))
        assertEquals(2, ChangelogCatalog.initialReleaseIndex(releases, "V0.3.2"))
        assertEquals(0, ChangelogCatalog.initialReleaseIndex(releases, "9.9.9"))
        assertEquals(0, ChangelogCatalog.initialReleaseIndex(emptyList(), "0.3.4"))
    }

    @Test
    fun `parseJson ignores malformed input and blank versions`() {
        assertTrue(ChangelogCatalog.parseJson("{not valid json").isEmpty())
        val parsed = ChangelogCatalog.parseJson(
            """
            {
              "releases": [
                { "version": "", "title": "Skip me" },
                { "version": "0.3.4", "title": "Valid", "sections": [{ "heading": "New", "items": ["Item 1"] }] }
              ]
            }
            """.trimIndent(),
        )
        assertEquals(1, parsed.size)
        assertEquals("0.3.4", parsed.first().version)
    }

    @Test
    fun `existing v16 config JSON without changelog fields loads cleanly and normalizes`() {
        val raw = """
            {
              "schemaVersion": 16,
              "general": {
                "quickSetupShown": true
              }
            }
        """.trimIndent()
        val (decoded, _) = ConfigStore.decodeResilient(raw)
        assertEquals("", decoded.general.lastSeenChangelogVersion)
        assertEquals("", decoded.general.lastNotifiedChangelogVersion)
        assertTrue(decoded.general.quickSetupShown)

        val rawWithV = """
            {
              "schemaVersion": 16,
              "general": {
                "lastSeenChangelogVersion": " v0.3.4 ",
                "lastNotifiedChangelogVersion": " V0.3.4 "
              }
            }
        """.trimIndent()
        val normalized = ConfigStore.decodeResilient(rawWithV).first.validated().config
        assertEquals("0.3.4", normalized.general.lastSeenChangelogVersion)
        assertEquals("0.3.4", normalized.general.lastNotifiedChangelogVersion)
    }

    @Test
    fun `en_us lang resource includes all changelog and about button keys`() {
        val stream = ChangelogTest::class.java.classLoader
            .getResourceAsStream("assets/bazaar_flipper/lang/en_us.json")
        assertNotNull(stream, "en_us.json must exist on classpath")
        val text = stream!!.use { it.readBytes().toString(StandardCharsets.UTF_8) }
        val obj = Json.parseToJsonElement(text).jsonObject
        for (key in listOf(
            "bazaar_flipper.about.whats_new",
            "bazaar_flipper.about.whats_new_unread",
            "bazaar_flipper.changelog.title",
            "bazaar_flipper.changelog.close",
        )) {
            val value = obj[key]?.jsonPrimitive?.content
            assertNotNull(value, "Missing lang key: $key")
            assertTrue(value!!.isNotBlank(), "Blank lang key: $key")
        }
    }
}
