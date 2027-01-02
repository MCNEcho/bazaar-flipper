package com.bazaarflipper.ui.screens

import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.MarketSourceMode

data class DebugInfoInput(
    val modVersion: String,
    val minecraftVersion: String,
    val loaderVersion: String,
    val javaVersion: String,
    val schemaVersion: Int,
    val marketSourceMode: MarketSourceMode,
    val navigationMode: BazaarNavigationMode,
    val taxTier: BazaarTaxTier,
    val themeId: String,
    val maxActiveOrders: Int,
    val bazaarQuoteCount: Int,
    val passingFlipCount: Int,
    val hasCoflnetToken: Boolean,
    val hasApiKey: Boolean,
    val hasDiscordWebhook: Boolean = false,
    val sensitiveValues: List<String> = emptyList(),
)

object AboutDebugInfo {
    private val windowsPathRegex = Regex("""[A-Za-z]:\\[^\s"'<>|]+""")
    private val windowsForwardPathRegex = Regex("""(?<![A-Za-z0-9])[A-Za-z]:/(?!/)[^\s"'<>|]+""")
    private val unixSensitivePathRegex = Regex("""/(?:Users|home|var|tmp|opt|etc|mnt|Volumes)/[^\s"'<>|]+""")
    private val ipv4Regex = Regex("""\b\d{1,3}(?:\.\d{1,3}){3}(?::\d{1,5})?\b""")
    private val versionFieldPrefixRegex = Regex("""(?i)(?:java|mod|minecraft|fabric_loader|loader)_version:[ \t]*\z""")
    private val hostPortRegex = Regex("""\b[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+:\d{2,5}\b""")
    private val discordWebhookRegex = Regex("""https?://(?:(?:ptb|canary)\.)?discord(?:app)?\.com/api/webhooks/[^\s"'<>|]+""", RegexOption.IGNORE_CASE)
    private val jsonSecretFieldRegex = Regex("""("(?:apiKey|coflnetSessionToken|discordWebhookUrl|sessionToken)"\s*:\s*)"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val authHeaderRegex = Regex("""(?i)\b(authorization\s*:\s*bearer\s+)\S+""")
    private val credentialQueryRegex = Regex("""(?i)([?&](?:sid|conid|token|key|api[_-]?key|session(?:token)?|secret)=)[^&\s"'<>|]+""")
    private val bearerRegex = Regex("""(?i)\b(?:bearer|token|api[_-]?key|secret)\s*[:=]\s*(?!(?:configured|none)(?:\s|$))\S+""")
    private val uuidRegex = Regex("""\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b""")

    fun build(input: DebugInfoInput): String {
        val raw = buildString {
            appendLine("Bazaar Flipper Debug Info (redacted)")
            appendLine("mod_version: ${input.modVersion}")
            appendLine("minecraft_version: ${input.minecraftVersion}")
            appendLine("fabric_loader: ${input.loaderVersion}")
            appendLine("java_version: ${input.javaVersion}")
            appendLine("config_schema: ${input.schemaVersion}")
            appendLine("market_source: ${input.marketSourceMode.name}")
            appendLine("navigation_mode: ${input.navigationMode.name}")
            appendLine("tax_tier: ${input.taxTier.name} (${input.taxTier.taxPercent}%)")
            appendLine("theme_id: ${input.themeId}")
            appendLine("max_active_orders: ${input.maxActiveOrders}")
            appendLine("bazaar_quotes: ${input.bazaarQuoteCount}")
            appendLine("passing_flips: ${input.passingFlipCount}")
            appendLine("coflnet_token: ${if (input.hasCoflnetToken) "configured" else "none"}")
            appendLine("api_key: ${if (input.hasApiKey) "configured" else "none"}")
            append("discord_webhook: ${if (input.hasDiscordWebhook) "configured" else "none"}")
        }
        return sanitize(raw, input.sensitiveValues)
    }

    class CompiledSanitizer(
        sensitiveValues: Collection<String> = emptyList(),
        identifierValues: Collection<String> = emptyList(),
        hostValues: Collection<String> = emptyList(),
    ) {
        private val orderedSecrets: List<String> = sensitiveValues
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sortedByDescending { it.length }

        private val identifierRegexes: List<Regex> = identifierValues
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sortedByDescending { it.length }
            .map { Regex("""(?i)(?<![A-Za-z0-9_])${Regex.escape(it)}(?![A-Za-z0-9_])""") }

        private val hostRegexes: List<Regex> = hostValues
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sortedByDescending { it.length }
            .map { Regex("""(?i)(?<![A-Za-z0-9.-])${Regex.escape(it)}(?![A-Za-z0-9.-])""") }

        fun apply(raw: String): String {
            var result = raw
            for (secret in orderedSecrets) {
                result = result.replace(secret, "[REDACTED]", ignoreCase = true)
            }
            for (idRegex in identifierRegexes) {
                result = idRegex.replace(result, "[REDACTED]")
            }
            for (hostRegex in hostRegexes) {
                result = hostRegex.replace(result, "[REDACTED_ADDR]")
            }
            result = discordWebhookRegex.replace(result, "[REDACTED_WEBHOOK]")
            result = jsonSecretFieldRegex.replace(result) { m -> "${m.groupValues[1]}\"[REDACTED]\"" }
            result = authHeaderRegex.replace(result) { m -> "${m.groupValues[1]}[REDACTED_SECRET]" }
            result = credentialQueryRegex.replace(result) { m -> "${m.groupValues[1]}[REDACTED_SECRET]" }
            result = bearerRegex.replace(result, "[REDACTED_SECRET]")
            result = windowsPathRegex.replace(result, "[REDACTED_PATH]")
            result = windowsForwardPathRegex.replace(result, "[REDACTED_PATH]")
            result = unixSensitivePathRegex.replace(result, "[REDACTED_PATH]")
            result = ipv4Regex.replace(result) { m ->
                val prefix = result.substring((m.range.first - 28).coerceAtLeast(0), m.range.first)
                if (versionFieldPrefixRegex.containsMatchIn(prefix)) m.value else "[REDACTED_ADDR]"
            }
            result = hostPortRegex.replace(result, "[REDACTED_ADDR]")
            result = uuidRegex.replace(result, "[REDACTED_UUID]")
            return result
        }
    }

    fun sanitize(
        raw: String,
        sensitiveValues: Collection<String> = emptyList(),
        identifierValues: Collection<String> = emptyList(),
        hostValues: Collection<String> = emptyList(),
    ): String = CompiledSanitizer(sensitiveValues, identifierValues, hostValues).apply(raw)
}
