package com.bazaarflipper.config.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale

@Serializable
data class SecretsData(
    val discordWebhookUrl: String = "",
)

/**
 * Stores sensitive user secrets (currently Discord Webhook URL) in a dedicated
 * `config/bazaar_flipper/secrets.json` file separate from `config.json` so config backups,
 * exports, and debug info never expose webhook tokens.
 */
class SecretsStore {
    private val lock = Any()

    @Volatile
    private var path: Path? = null

    @Volatile
    private var cached: SecretsData = SecretsData()

    companion object {
        private val ALLOWED_DISCORD_HOSTS = setOf(
            "discord.com",
            "discordapp.com",
            "ptb.discord.com",
            "canary.discord.com",
        )
        private val WEBHOOK_PATH_REGEX = Regex("""^/api/webhooks/\d{15,25}/[A-Za-z0-9._-]{20,128}/?$""")
        private val JSON = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }

        fun defaultPath(configDir: Path): Path =
            configDir.resolve("bazaar_flipper").resolve("secrets.json")

        fun isValidDiscordWebhookUrl(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return false
            val uri = runCatching { URI.create(trimmed) }.getOrNull() ?: return false
            if (!uri.scheme.equals("https", ignoreCase = true)) return false
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            if (host !in ALLOWED_DISCORD_HOSTS) return false
            if (uri.port != -1 && uri.port != 443) return false
            val path = uri.rawPath ?: return false
            return WEBHOOK_PATH_REGEX.matches(path)
        }

        fun maskWebhookUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            val idx = trimmed.indexOf("/api/webhooks/")
            if (idx < 0) return "[REDACTED_WEBHOOK]"
            val prefix = trimmed.substring(0, idx + "/api/webhooks/".length)
            val rest = trimmed.substring(idx + "/api/webhooks/".length)
            val idPart = rest.substringBefore('/', "")
            val idPreview = if (idPart.length >= 4) "${idPart.take(4)}…" else "…"
            return "$prefix$idPreview/••••"
        }
    }

    fun attachAndLoad(filePath: Path) {
        synchronized(lock) {
            path = filePath
            if (!Files.exists(filePath)) {
                cached = SecretsData()
                return
            }
            val loaded = runCatching {
                val raw = Files.readString(filePath, StandardCharsets.UTF_8)
                JSON.decodeFromString<SecretsData>(raw)
            }.getOrNull()
            val cleanUrl = loaded?.discordWebhookUrl?.trim().orEmpty()
            cached = SecretsData(
                discordWebhookUrl = if (cleanUrl.isEmpty() || isValidDiscordWebhookUrl(cleanUrl)) cleanUrl else "",
            )
        }
    }

    fun discordWebhookUrl(): String = cached.discordWebhookUrl

    fun hasDiscordWebhook(): Boolean = cached.discordWebhookUrl.isNotBlank()

    fun setDiscordWebhookUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isNotEmpty() && !isValidDiscordWebhookUrl(trimmed)) {
            return "Webhook URL must be a valid https://discord.com/api/webhooks/<id>/<token> URL"
        }
        synchronized(lock) {
            val next = cached.copy(discordWebhookUrl = trimmed)
            val err = persistLocked(next)
            if (err != null) return err
            cached = next
        }
        return null
    }

    fun clearDiscordWebhookUrl(): String? {
        synchronized(lock) {
            val next = cached.copy(discordWebhookUrl = "")
            val err = persistLocked(next)
            if (err != null) return err
            cached = next
        }
        return null
    }

    private fun persistLocked(data: SecretsData): String? {
        val target = path ?: return null
        return try {
            target.parent?.let { Files.createDirectories(it) }
            val encoded = JSON.encodeToString(data)
            val tmp = target.resolveSibling("${target.fileName}.tmp")
            Files.writeString(tmp, encoded, StandardCharsets.UTF_8)
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: IOException) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
            }
            null
        } catch (ex: Exception) {
            "Failed to save secrets.json: ${ex.message ?: ex.javaClass.simpleName}"
        }
    }
}
