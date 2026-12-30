package com.bazaarflipper.telemetry

import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class ReleaseUpdateInfo(
    val latestVersion: String,
    val currentVersion: String,
    val releaseUrl: String,
) {
    fun chatNotice(): String =
        "[BazaarFlipper] Update available: v$latestVersion (current v$currentVersion) — $releaseUrl"
}

/**
 * Single lightweight read-only startup check against `MCNEcho/bazaar-flipper` GitHub Releases.
 * Never downloads or executes anything; queues a single 1-line chat notice if a newer release exists.
 */
class GitHubUpdateChecker(
    private val currentVersionProvider: () -> String,
    private val enabledProvider: () -> Boolean = { true },
    private val releaseApiUrl: String = DEFAULT_RELEASE_API_URL,
    private val fetcher: ((url: String) -> String?)? = null,
    private val onLog: (level: String, message: String) -> Unit = { _, _ -> },
) {
    private val started = AtomicBoolean(false)
    private val latestRef = AtomicReference<ReleaseUpdateInfo?>(null)
    private val pendingNoticeRef = AtomicReference<String?>(null)

    private val httpClient: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
    }

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "bzflip-update-check").apply { isDaemon = true }
    }

    companion object {
        const val DEFAULT_RELEASE_API_URL = "https://api.github.com/repos/MCNEcho/bazaar-flipper/releases/latest"
        const val DEFAULT_RELEASE_PAGE_URL = "https://github.com/MCNEcho/bazaar-flipper/releases/latest"
        private val SEMVER_REGEX = Regex("""^v?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+.*)?$""")

        internal data class ParsedSemVer(
            val major: Int,
            val minor: Int,
            val patch: Int,
            val preRelease: String?,
        ) : Comparable<ParsedSemVer> {
            override fun compareTo(other: ParsedSemVer): Int {
                if (major != other.major) return major.compareTo(other.major)
                if (minor != other.minor) return minor.compareTo(other.minor)
                if (patch != other.patch) return patch.compareTo(other.patch)
                return when {
                    preRelease == null && other.preRelease == null -> 0
                    preRelease == null -> 1 // release > pre-release
                    other.preRelease == null -> -1
                    else -> preRelease.compareTo(other.preRelease, ignoreCase = true)
                }
            }
        }

        internal fun parseSemVer(raw: String): ParsedSemVer? {
            val match = SEMVER_REGEX.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
            val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
            val pre = match.groupValues[4].takeIf { it.isNotEmpty() }
            return ParsedSemVer(major, minor, patch, pre)
        }

        fun isNewerVersion(candidate: String, current: String): Boolean {
            val candVer = parseSemVer(candidate) ?: return false
            val currVer = parseSemVer(current) ?: return false
            return candVer > currVer
        }

        fun parseLatestRelease(json: String, currentVersion: String): ReleaseUpdateInfo? {
            val root = runCatching { JsonParser.parseString(json) }.getOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                ?: return null
            if (root.get("draft")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) return null
            if (root.get("prerelease")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) return null
            val tag = root.get("tag_name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (tag.isEmpty()) return null
            val normalizedLatest = tag.removePrefix("v").removePrefix("V")
            val normalizedCurrent = currentVersion.trim().removePrefix("v").removePrefix("V")
            if (!isNewerVersion(normalizedLatest, normalizedCurrent)) return null
            val htmlUrl = root.get("html_url")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?.takeIf { it.startsWith("https://github.com/") }
                ?: DEFAULT_RELEASE_PAGE_URL
            return ReleaseUpdateInfo(
                latestVersion = normalizedLatest,
                currentVersion = normalizedCurrent,
                releaseUrl = htmlUrl,
            )
        }
    }

    fun checkAsyncOnce(onDone: (ReleaseUpdateInfo?) -> Unit = {}) {
        if (!enabledProvider()) return
        if (!started.compareAndSet(false, true)) return
        if (executor.isShutdown) return
        val current = currentVersionProvider()
        executor.execute {
            val info = try {
                val body = fetcher?.invoke(releaseApiUrl) ?: fetchHttp(releaseApiUrl, current)
                if (body != null) parseLatestRelease(body, current) else null
            } catch (ex: Exception) {
                onLog("DEBUG", "GitHub update check skipped: ${ex.message}")
                null
            }
            if (info != null) {
                latestRef.set(info)
                pendingNoticeRef.set(info.chatNotice())
                onLog("INFO", "Update available: v${info.latestVersion} (current v${info.currentVersion})")
            }
            onDone(info)
        }
    }

    fun latestRelease(): ReleaseUpdateInfo? = latestRef.get()

    fun consumePendingNotice(): String? = pendingNoticeRef.getAndSet(null)

    private fun fetchHttp(url: String, currentVersion: String): String? {
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(8))
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "BazaarFlipperMod/$currentVersion")
            .GET()
            .build()
        val resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        return if (resp.statusCode() in 200..299) resp.body() else null
    }

    fun shutdown(timeoutMs: Long = 1_000L) {
        executor.shutdown()
        try {
            executor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
