package com.bazaarflipper.config

import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.telemetry.GitHubUpdateChecker
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets

@Serializable
data class ChangelogSection(
    val heading: String,
    val items: List<String> = emptyList(),
)

@Serializable
data class ChangelogRelease(
    val version: String,
    val date: String = "",
    val title: String = "",
    val sections: List<ChangelogSection> = emptyList(),
)

@Serializable
data class ChangelogDocument(
    val releases: List<ChangelogRelease> = emptyList(),
)

/**
 * Loads bundled release notes from `assets/bazaar_flipper/changelog.json` and tracks per-version
 * changelog seen and upgrade-notice state.
 */
object ChangelogCatalog {
    const val RESOURCE_PATH = "assets/bazaar_flipper/changelog.json"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Volatile
    private var cachedReleases: List<ChangelogRelease>? = null

    fun parseJson(raw: String): List<ChangelogRelease> =
        runCatching {
            json.decodeFromString(ChangelogDocument.serializer(), raw)
                .releases
                .filter { it.version.isNotBlank() }
        }.getOrElse { emptyList() }

    fun loadBundled(): List<ChangelogRelease> {
        cachedReleases?.let { return it }
        val stream = ChangelogCatalog::class.java.classLoader.getResourceAsStream(RESOURCE_PATH)
        val loaded = if (stream != null) {
            runCatching {
                stream.use { it.readBytes().toString(StandardCharsets.UTF_8) }
            }.map(::parseJson).getOrElse { emptyList() }
        } else {
            emptyList()
        }
        val safe = if (loaded.isNotEmpty()) {
            loaded
        } else {
            listOf(
                ChangelogRelease(
                    version = "",
                    title = "Release Notes Unavailable",
                    sections = listOf(
                        ChangelogSection(
                            heading = "Info",
                            items = listOf("Bundled changelog resource could not be loaded."),
                        ),
                    ),
                ),
            )
        }
        cachedReleases = safe
        return safe
    }

    /** Normalized comparison key (strips whitespace and optional leading 'v'). */
    fun normalizeVersion(version: String): String =
        version.trim().removePrefix("v").removePrefix("V")

    /**
     * Records [currentVersion] as the notification baseline on a brand-new install
     * (`quickSetupShown == false` and neither changelog field set) so completing Quick Setup later
     * never fires a false "Updated to vX.Y.Z!" chat message. Leaves `lastSeenChangelogVersion`
     * empty so the About -> What's New indicator stays discoverable until opened.
     */
    fun applyFreshInstallBaseline(config: AppConfig, currentVersion: String): AppConfig {
        val normalized = normalizeVersion(currentVersion)
        if (normalized.isEmpty()) return config
        val g = config.general
        if (g.quickSetupShown ||
            normalizeVersion(g.lastSeenChangelogVersion).isNotEmpty() ||
            normalizeVersion(g.lastNotifiedChangelogVersion).isNotEmpty()
        ) {
            return config
        }
        return config.copy(
            general = g.copy(lastNotifiedChangelogVersion = normalized),
        )
    }

    /** Returns true when the user has not yet opened the changelog for [currentVersion]. */
    fun hasUnreadUpdate(config: AppConfig, currentVersion: String): Boolean {
        val current = normalizeVersion(currentVersion)
        if (current.isEmpty()) return false
        val seen = normalizeVersion(config.general.lastSeenChangelogVersion)
        return seen != current
    }

    /**
     * Returns true once per version when we should emit an "Updated to vX.Y.Z!" chat notice:
     * - Never fires if the user already opened the changelog or was already notified for [currentVersion].
     * - Never fires on brand-new installs (baselined at startup via [applyFreshInstallBaseline]).
     * - Never fires on downgrades (checks [GitHubUpdateChecker.isNewerVersion] against the prior
     *   seen/notified version, so `0.3.4-beta.2` -> `0.3.4` notifies while `0.3.5` -> `0.3.4` does not).
     * - Fires once for existing pre-changelog users (`quickSetupShown == true` with empty changelog fields).
     */
    fun shouldShowUpgradeChatNotice(config: AppConfig, currentVersion: String): Boolean {
        val current = normalizeVersion(currentVersion)
        if (current.isEmpty()) return false
        val seen = normalizeVersion(config.general.lastSeenChangelogVersion)
        val notified = normalizeVersion(config.general.lastNotifiedChangelogVersion)
        if (seen == current || notified == current) return false
        val baseline = when {
            seen.isNotEmpty() && notified.isNotEmpty() ->
                if (GitHubUpdateChecker.isNewerVersion(notified, seen)) notified else seen
            seen.isNotEmpty() -> seen
            notified.isNotEmpty() -> notified
            else -> ""
        }
        if (baseline.isNotEmpty()) {
            return GitHubUpdateChecker.isNewerVersion(current, baseline)
        }
        return config.general.quickSetupShown
    }

    fun markNotified(config: AppConfig, currentVersion: String): AppConfig {
        val normalized = normalizeVersion(currentVersion)
        if (normalized.isEmpty() || normalizeVersion(config.general.lastNotifiedChangelogVersion) == normalized) {
            return config
        }
        return config.copy(
            general = config.general.copy(lastNotifiedChangelogVersion = normalized),
        )
    }

    fun markSeen(config: AppConfig, currentVersion: String): AppConfig {
        val normalized = normalizeVersion(currentVersion)
        if (normalized.isEmpty()) return config
        val g = config.general
        if (normalizeVersion(g.lastSeenChangelogVersion) == normalized &&
            normalizeVersion(g.lastNotifiedChangelogVersion) == normalized
        ) {
            return config
        }
        return config.copy(
            general = g.copy(
                lastSeenChangelogVersion = normalized,
                lastNotifiedChangelogVersion = normalized,
            ),
        )
    }

    /** Preserves changelog seen/notified flags from [live] when a settings preview/commit/revert runs. */
    fun preserveState(target: AppConfig, live: AppConfig): AppConfig {
        val liveSeen = normalizeVersion(live.general.lastSeenChangelogVersion)
        val liveNotified = normalizeVersion(live.general.lastNotifiedChangelogVersion)
        val targetSeen = normalizeVersion(target.general.lastSeenChangelogVersion)
        val targetNotified = normalizeVersion(target.general.lastNotifiedChangelogVersion)
        val nextSeen = liveSeen.ifEmpty { targetSeen }
        val nextNotified = liveNotified.ifEmpty { targetNotified }
        if (nextSeen == targetSeen && nextNotified == targetNotified) return target
        return target.copy(
            general = target.general.copy(
                lastSeenChangelogVersion = nextSeen,
                lastNotifiedChangelogVersion = nextNotified,
            ),
        )
    }

    /** Finds the best matching release index for [currentVersion] (exact match or base-version match). */
    fun initialReleaseIndex(releases: List<ChangelogRelease>, currentVersion: String): Int {
        if (releases.isEmpty()) return 0
        val norm = normalizeVersion(currentVersion)
        val exact = releases.indexOfFirst { normalizeVersion(it.version).equals(norm, ignoreCase = true) }
        if (exact >= 0) return exact
        val base = norm.substringBefore('+').substringBefore('-')
        val baseIdx = releases.indexOfFirst { normalizeVersion(it.version).equals(base, ignoreCase = true) }
        return if (baseIdx >= 0) baseIdx else 0
    }
}
