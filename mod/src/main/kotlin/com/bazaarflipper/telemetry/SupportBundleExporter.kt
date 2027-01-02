package com.bazaarflipper.telemetry

import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.ui.screens.AboutDebugInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.BufferedOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class SupportBundleInput(
    val modConfigDir: Path,
    val appConfig: AppConfig,
    val modVersion: String,
    val minecraftVersion: String,
    val loaderVersion: String,
    val javaVersion: String,
    val osSummary: String = "${System.getProperty("os.name") ?: "unknown"} (${System.getProperty("os.arch") ?: "unknown"})",
    val bazaarQuoteCount: Int = 0,
    val passingFlipCount: Int = 0,
    val usableFlipCount: Int? = null,
    val buyCapitalLimiter: String = "",
    val quarantinedItems: List<String> = emptyList(),
    val filterRejectionCounts: Map<String, Int> = emptyMap(),
    val activeOrdersCount: Int = 0,
    val freeInventorySlots: Int = 36,
    val noRenderActive: Boolean = false,
    val hasDiscordWebhook: Boolean = false,
    /** Exact secrets (API keys, tokens, webhooks, paths) scrubbed verbatim. */
    val sensitiveValues: List<String> = emptyList(),
    /** Short/human identifiers (e.g. player username, OS username) scrubbed on identifier boundaries only. */
    val identifierValues: List<String> = emptyList(),
    /** Server hostnames/IPs scrubbed on host boundaries so e.g. `hypixel.net` never mangles `api.hypixel.net`. */
    val hostValues: List<String> = emptyList(),
    val exportedAt: Instant = Instant.now(),
    val maxDebugLogBytes: Int = DEFAULT_MAX_DEBUG_LOG_BYTES,
    val maxJournalLines: Int = DEFAULT_MAX_JOURNAL_LINES,
    val maxLedgerBytes: Int = DEFAULT_MAX_LEDGER_BYTES,
    val maxLedgerTradesWhenTruncated: Int = DEFAULT_MAX_LEDGER_TRADES_WHEN_TRUNCATED,
    val maxRetainedBundles: Int = DEFAULT_MAX_RETAINED_BUNDLES,
) {
    companion object {
        const val DEFAULT_MAX_DEBUG_LOG_BYTES = 512 * 1024
        const val DEFAULT_MAX_JOURNAL_LINES = 2_000
        const val DEFAULT_MAX_LEDGER_BYTES = 512 * 1024
        const val DEFAULT_MAX_LEDGER_TRADES_WHEN_TRUNCATED = 500
        const val DEFAULT_MAX_RETAINED_BUNDLES = 10
    }
}

data class SupportBundleResult(
    val bundlePath: Path,
    val outputDir: Path,
    val includedEntries: List<String>,
    val warnCount: Int,
    val errorCount: Int,
)

/**
 * Exports a single, strictly redacted `.zip` diagnostic bundle to
 * `config/bazaar_flipper/support-bundles/bazaar-flipper-support-<timestamp>-<hash>.zip` so testers
 * can drag-and-drop one uniquely named file for bug triage without manually gathering files,
 * overwriting previous downloads, or leaking secrets.
 *
 * Strictly never reads or includes `secrets.json`.
 */
object SupportBundleExporter {
    const val BUNDLES_DIR_NAME = "support-bundles"
    private const val BUNDLE_PREFIX = "bazaar-flipper-support-"
    private const val BUNDLE_SUFFIX = ".zip"
    private const val MAX_RECENT_KEY_EVENTS = 10

    private val timestampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

    private val random = SecureRandom()

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    private val compactJson = Json {
        prettyPrint = false
        encodeDefaults = true
    }

    private val secretJsonKeyNames = setOf(
        "apikey",
        "coflnetsessiontoken",
        "discordwebhookurl",
        "sessiontoken",
    )

    private val keyEventRegex = Regex(
        """(?i)(?:\[ERROR\]|\[ALERT\]|auto-pause|auto-recovery|too laggy|maximum of \d+ bazaar orders|stuck timeout|evacuating|reboot|limbo|rollback|pruned_missing|server safety)""",
    )

    private data class TailReadResult(
        val bytes: ByteArray,
        val truncated: Boolean,
        val status: String,
    )

    private data class FileExportContent(
        val entryName: String,
        val content: String?,
        val status: String,
    )

    fun export(input: SupportBundleInput): SupportBundleResult {
        val outputDir = input.modConfigDir.resolve(BUNDLES_DIR_NAME)
        Files.createDirectories(outputDir)

        val exactSecrets = buildExactSecrets(input)
        val identifiers = buildIdentifierValues(input)
        val sanitizer = AboutDebugInfo.CompiledSanitizer(exactSecrets, identifiers, input.hostValues)
        val fileStatuses = LinkedHashMap<String, String>()

        val debugBundle = buildDebugLogContent(input.modConfigDir, input.maxDebugLogBytes, sanitizer)
        fileStatuses["debug-redacted.log"] = debugBundle.status

        val rawDebugLines = debugBundle.rawLines
        val warnCount = rawDebugLines.count { it.contains("[WARN]") }
        val errorCount = rawDebugLines.count { it.contains("[ERROR]") }
        val recentKeyEvents = rawDebugLines
            .filter { keyEventRegex.containsMatchIn(it) }
            .takeLast(MAX_RECENT_KEY_EVENTS)
            .map { sanitizer.apply(it) }

        val configExport = buildRedactedConfigJson(input.modConfigDir, input.appConfig, sanitizer)
        fileStatuses[configExport.entryName] = configExport.status

        val journalExport = buildRedactedJournalContent(input.modConfigDir, input.maxJournalLines, sanitizer)
        fileStatuses[journalExport.entryName] = journalExport.status

        val ledgerExport = buildRedactedLedgerContent(
            modConfigDir = input.modConfigDir,
            maxBytes = input.maxLedgerBytes,
            maxTrades = input.maxLedgerTradesWhenTruncated,
            sanitizer = sanitizer,
        )
        fileStatuses[ledgerExport.entryName] = ledgerExport.status

        val (bundleId, bundleBaseName, bundlePath) = nextUniqueBundleTarget(outputDir, input.exportedAt)
        val summaryText = buildSummary(
            input = input,
            bundleId = bundleId,
            warnCount = warnCount,
            errorCount = errorCount,
            recentKeyEvents = recentKeyEvents,
            fileStatuses = fileStatuses,
            sanitizer = sanitizer,
        )

        val tmpPath = outputDir.resolve("${bundlePath.fileName}.tmp")
        val includedEntries = ArrayList<String>(5)
        val entryPrefix = "$bundleBaseName/"

        try {
            ZipOutputStream(BufferedOutputStream(Files.newOutputStream(tmpPath))).use { zip ->
                fun addUtf8Entry(name: String, content: String) {
                    val fullName = "$entryPrefix$name"
                    zip.putNextEntry(ZipEntry(fullName))
                    zip.write(content.toByteArray(StandardCharsets.UTF_8))
                    zip.closeEntry()
                    includedEntries.add(fullName)
                }

                addUtf8Entry("summary.txt", summaryText)
                configExport.content?.let { addUtf8Entry(configExport.entryName, it) }
                debugBundle.redactedContent?.let { addUtf8Entry("debug-redacted.log", it) }
                journalExport.content?.let { addUtf8Entry(journalExport.entryName, it) }
                ledgerExport.content?.let { addUtf8Entry(ledgerExport.entryName, it) }
            }
            Files.move(tmpPath, bundlePath, StandardCopyOption.REPLACE_EXISTING)
        } catch (ex: Throwable) {
            try {
                Files.deleteIfExists(tmpPath)
            } catch (_: Throwable) {
            }
            throw ex
        }

        pruneOldBundles(outputDir, keepBundle = bundlePath, maxRetained = input.maxRetainedBundles.coerceAtLeast(1))

        return SupportBundleResult(
            bundlePath = bundlePath,
            outputDir = outputDir,
            includedEntries = includedEntries,
            warnCount = warnCount,
            errorCount = errorCount,
        )
    }

    private fun buildExactSecrets(input: SupportBundleInput): List<String> {
        val values = ArrayList<String>(input.sensitiveValues.size + 4)
        values.addAll(input.sensitiveValues)
        values.add(input.appConfig.dataSource.apiKey)
        values.add(input.appConfig.dataSource.coflnetSessionToken)
        values.add(input.modConfigDir.toString())
        input.modConfigDir.parent?.let { values.add(it.toString()) }
        return values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private fun buildIdentifierValues(input: SupportBundleInput): List<String> {
        val values = ArrayList<String>(input.identifierValues.size + 2)
        values.addAll(input.identifierValues)
        System.getProperty("user.name")?.takeIf { it.length >= 3 }?.let { values.add(it) }
        return values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private fun buildSummary(
        input: SupportBundleInput,
        bundleId: String,
        warnCount: Int,
        errorCount: Int,
        recentKeyEvents: List<String>,
        fileStatuses: Map<String, String>,
        sanitizer: AboutDebugInfo.CompiledSanitizer,
    ): String {
        val cfg = input.appConfig
        val raw = buildString {
            appendLine("Bazaar Flipper Support Bundle Summary (redacted)")
            appendLine("bundle_id: $bundleId")
            appendLine("exported_utc: ${input.exportedAt}")
            appendLine("mod_version: ${input.modVersion}")
            appendLine("minecraft_version: ${input.minecraftVersion}")
            appendLine("fabric_loader: ${input.loaderVersion}")
            appendLine("java_version: ${input.javaVersion}")
            appendLine("os: ${input.osSummary}")
            appendLine("config_schema: ${cfg.schemaVersion}")
            appendLine("active_preset: ${cfg.filters.activePreset.name} (${cfg.filters.activePreset.displayName})")
            appendLine("tax_tier: ${cfg.general.bazaarFlipperUpgrade.name} (${cfg.general.bazaarFlipperUpgrade.taxPercent}%, ${cfg.general.bazaarFlipperUpgrade.maxBazaarOrderSlots} slots)")
            appendLine("max_active_orders: ${cfg.orders.maxActiveOrders}")
            appendLine("dynamic_slot_scaling: ${cfg.orders.dynamicSlotScalingEnabled}")
            appendLine("max_order_budget_coins: ${cfg.filters.maxOrderBudgetCoins.toLong()}")
            appendLine("budget_fraction_of_purse: ${cfg.filters.budgetFractionOfPurse}")
            appendLine("flip_style: ${cfg.general.flipStyle.name}")
            appendLine("flip_speed: ${cfg.general.flipSpeed.name}")
            appendLine("market_source: ${cfg.dataSource.marketSourceMode.name}")
            appendLine("navigation_mode: ${cfg.orders.bazaarNavigationMode.name}")
            appendLine("auto_recovery_enabled: ${cfg.orders.autoRecoveryEnabled}")
            appendLine("auto_no_render_while_flipping: ${cfg.orders.autoNoRenderWhileFlipping}")
            appendLine("no_render_active: ${input.noRenderActive}")
            appendLine("bazaar_quotes: ${input.bazaarQuoteCount}")
            appendLine("passing_flips: ${input.passingFlipCount}")
            input.usableFlipCount?.let { appendLine("usable_flips: $it") }
            if (input.buyCapitalLimiter.isNotBlank()) {
                appendLine("buy_capital_limiter: ${input.buyCapitalLimiter}")
            }
            appendLine("active_orders: ${input.activeOrdersCount}")
            appendLine("free_inventory_slots: ${input.freeInventorySlots}")
            appendLine("coflnet_token: ${if (cfg.dataSource.coflnetSessionToken.isNotBlank()) "configured" else "none"}")
            appendLine("api_key: ${if (cfg.dataSource.apiKey.isNotBlank()) "configured" else "none"}")
            appendLine("discord_webhook: ${if (input.hasDiscordWebhook) "configured" else "none"}")
            appendLine("debug_log_warn_count: $warnCount")
            appendLine("debug_log_error_count: $errorCount")
            appendLine()
            appendLine("bundle_files:")
            for ((name, status) in fileStatuses) {
                appendLine("  $name: $status")
            }
            appendLine()
            appendLine("quarantined_items (${input.quarantinedItems.size}):")
            if (input.quarantinedItems.isEmpty()) {
                appendLine("  (none)")
            } else {
                for (q in input.quarantinedItems) {
                    appendLine("  $q")
                }
            }
            if (input.filterRejectionCounts.isNotEmpty()) {
                appendLine()
                appendLine("filter_rejections:")
                for ((reason, count) in input.filterRejectionCounts.entries.sortedByDescending { it.value }) {
                    if (count > 0) {
                        appendLine("  $reason: $count")
                    }
                }
            }
            appendLine()
            appendLine("recent_key_events (up to $MAX_RECENT_KEY_EVENTS):")
            if (recentKeyEvents.isEmpty()) {
                appendLine("  (none)")
            } else {
                for (ev in recentKeyEvents) {
                    appendLine("  $ev")
                }
            }
        }
        return sanitizer.apply(raw)
    }

    private fun buildRedactedConfigJson(
        modConfigDir: Path,
        appConfig: AppConfig,
        sanitizer: AboutDebugInfo.CompiledSanitizer,
    ): FileExportContent {
        val onDisk = modConfigDir.resolve("config.json")
        if (Files.isRegularFile(onDisk)) {
            val bytes = try {
                Files.readAllBytes(onDisk)
            } catch (_: Throwable) {
                null
            }
            if (bytes != null && bytes.isNotEmpty()) {
                val raw = decodeUtf8Lenient(bytes)
                val sanitized = sanitizeJsonText(raw, sanitizer, pretty = true)
                return FileExportContent("config-redacted.json", sanitized, "included (from config.json)")
            }
        }
        val stripped = appConfig.copy(
            dataSource = appConfig.dataSource.copy(
                apiKey = "",
                coflnetSessionToken = "",
            ),
        )
        val encoded = prettyJson.encodeToString(AppConfig.serializer(), stripped)
        val sanitized = sanitizeJsonText(encoded, sanitizer, pretty = true)
        return FileExportContent("config-redacted.json", sanitized, "included (from live config)")
    }

    private data class DebugLogBundle(
        val rawLines: List<String>,
        val redactedContent: String?,
        val status: String,
    )

    private fun buildDebugLogContent(
        modConfigDir: Path,
        maxBytes: Int,
        sanitizer: AboutDebugInfo.CompiledSanitizer,
    ): DebugLogBundle {
        val safeMax = maxBytes.coerceAtLeast(1024)
        val currentPath = modConfigDir.resolve("debug.log")
        val rotatedPath = modConfigDir.resolve("debug.log.1")
        val cur = readTailBytesAtomic(currentPath, safeMax)
        val remaining = (safeMax - cur.bytes.size).coerceAtLeast(0)
        val rot = if (remaining > 0) {
            readTailBytesAtomic(rotatedPath, remaining)
        } else {
            TailReadResult(ByteArray(0), truncated = false, status = "skipped")
        }

        if (cur.bytes.isEmpty() && rot.bytes.isEmpty()) {
            val status = if (cur.status == "unreadable" || rot.status == "unreadable") "unreadable" else "missing"
            return DebugLogBundle(emptyList(), null, status)
        }

        val combined = buildString {
            if (rot.bytes.isNotEmpty()) {
                val rotStr = decodeUtf8Lenient(rot.bytes)
                val trimmed = if (rot.truncated) rotStr.substringAfter('\n', "") else rotStr
                if (trimmed.isNotEmpty()) {
                    append(trimmed)
                    if (!trimmed.endsWith('\n')) append('\n')
                }
            }
            if (cur.bytes.isNotEmpty()) {
                val curStr = decodeUtf8Lenient(cur.bytes)
                val trimmed = if (cur.truncated) curStr.substringAfter('\n', "") else curStr
                append(trimmed)
            }
        }
        val lines = combined.lineSequence().filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) {
            return DebugLogBundle(emptyList(), null, "empty")
        }
        val wasTruncated = cur.truncated || rot.truncated
        val status = if (wasTruncated) "included (truncated tail)" else "included"
        val redacted = sanitizer.apply(lines.joinToString("\n") + "\n")
        return DebugLogBundle(lines, redacted, status)
    }

    private fun buildRedactedJournalContent(
        modConfigDir: Path,
        maxLines: Int,
        sanitizer: AboutDebugInfo.CompiledSanitizer,
    ): FileExportContent {
        if (maxLines <= 0) return FileExportContent("order_journal-tail.jsonl", null, "skipped")
        val rotatedPath = modConfigDir.resolve("order_journal.jsonl.1")
        val currentPath = modConfigDir.resolve("order_journal.jsonl")
        val hasRotated = Files.isRegularFile(rotatedPath)
        val hasCurrent = Files.isRegularFile(currentPath)
        if (!hasRotated && !hasCurrent) {
            return FileExportContent("order_journal-tail.jsonl", null, "missing")
        }

        val deque = ArrayDeque<String>(minOf(maxLines, 256))
        var totalSeen = 0
        var anyReadSuccess = false
        for (path in listOf(rotatedPath, currentPath)) {
            if (!Files.isRegularFile(path)) continue
            val ok = readLinesLenient(path) { line ->
                if (line.isNotBlank()) {
                    totalSeen++
                    if (deque.size >= maxLines) deque.removeFirst()
                    deque.addLast(line)
                }
            }
            if (ok) anyReadSuccess = true
        }
        if (!anyReadSuccess) {
            return FileExportContent("order_journal-tail.jsonl", null, "unreadable")
        }
        if (deque.isEmpty()) {
            return FileExportContent("order_journal-tail.jsonl", null, "empty")
        }
        val sanitizedLines = deque.map { line -> sanitizeJsonText(line, sanitizer, pretty = false) }
        val status = if (totalSeen > maxLines) "included (truncated to last $maxLines lines)" else "included"
        return FileExportContent("order_journal-tail.jsonl", sanitizedLines.joinToString("\n") + "\n", status)
    }

    private fun buildRedactedLedgerContent(
        modConfigDir: Path,
        maxBytes: Int,
        maxTrades: Int,
        sanitizer: AboutDebugInfo.CompiledSanitizer,
    ): FileExportContent {
        val ledgerPath = modConfigDir.resolve("profit_ledger.json")
        if (!Files.isRegularFile(ledgerPath)) {
            return FileExportContent("profit_ledger.json", null, "missing")
        }
        val rawBytes = try {
            Files.readAllBytes(ledgerPath)
        } catch (_: Throwable) {
            return FileExportContent("profit_ledger.json", null, "unreadable")
        }
        if (rawBytes.isEmpty()) {
            return FileExportContent("profit_ledger.json", null, "empty")
        }
        val rawText = decodeUtf8Lenient(rawBytes)
        val parsed = runCatching { Json.parseToJsonElement(rawText) }.getOrNull()
        if (parsed != null) {
            // Trim oversized trades BEFORE sanitizing so 10,000-trade ledgers stay fast on the client thread.
            if (rawBytes.size > maxBytes && parsed is JsonObject && parsed["trades"] is JsonArray) {
                val trades = parsed["trades"] as JsonArray
                val keepCount = maxTrades.coerceAtLeast(1)
                val trimmedTrades = if (trades.size > keepCount) JsonArray(trades.takeLast(keepCount)) else trades
                val rebuilt = LinkedHashMap<String, JsonElement>(parsed.size + 1)
                for ((k, v) in parsed) {
                    rebuilt[k] = if (k == "trades") trimmedTrades else v
                }
                rebuilt["bundleTradesTruncatedFrom"] = JsonPrimitive(trades.size)
                val sanitizedTrimmed = sanitizeJsonElement(JsonObject(rebuilt), sanitizer)
                val trimmedEncoded = prettyJson.encodeToString(JsonElement.serializer(), sanitizedTrimmed)
                return FileExportContent(
                    "profit_ledger.json",
                    trimmedEncoded,
                    "included (trades truncated ${trades.size}->${trimmedTrades.size}; positions preserved)",
                )
            }
            val sanitizedElement = sanitizeJsonElement(parsed, sanitizer)
            val fullEncoded = prettyJson.encodeToString(JsonElement.serializer(), sanitizedElement)
            return FileExportContent("profit_ledger.json", fullEncoded, "included")
        }
        // Unparseable ledger file: emit sanitized tail with explicit .txt extension so no entry is invalid JSON.
        val tailText = if (rawBytes.size > maxBytes) {
            val slice = rawBytes.copyOfRange(rawBytes.size - maxBytes, rawBytes.size)
            decodeUtf8Lenient(slice).substringAfter('\n', "")
        } else {
            rawText
        }
        val sanitized = sanitizer.apply(tailText)
        return FileExportContent("profit_ledger-tail.txt", sanitized, "included (raw unparseable fallback)")
    }

    /**
     * Parses JSON and sanitizes ONLY string values (never keys, booleans, or numeric primitives)
     * so short or numeric usernames (e.g. "max" or "100") can never corrupt JSON structure.
     */
    private fun sanitizeJsonText(
        raw: String,
        sanitizer: AboutDebugInfo.CompiledSanitizer,
        pretty: Boolean,
    ): String {
        val parsed = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
        if (parsed != null) {
            val sanitized = sanitizeJsonElement(parsed, sanitizer)
            val formatter = if (pretty) prettyJson else compactJson
            return formatter.encodeToString(JsonElement.serializer(), sanitized)
        }
        return sanitizer.apply(raw)
    }

    private fun sanitizeJsonElement(
        element: JsonElement,
        sanitizer: AboutDebugInfo.CompiledSanitizer,
    ): JsonElement = when (element) {
        is JsonObject -> {
            val out = LinkedHashMap<String, JsonElement>(element.size)
            for ((k, v) in element) {
                if (k.lowercase() in secretJsonKeyNames && v is JsonPrimitive && v.isString && v.content.isNotBlank()) {
                    out[k] = JsonPrimitive("[REDACTED]")
                } else {
                    out[k] = sanitizeJsonElement(v, sanitizer)
                }
            }
            JsonObject(out)
        }
        is JsonArray -> JsonArray(element.map { sanitizeJsonElement(it, sanitizer) })
        is JsonPrimitive -> {
            if (element.isString) {
                JsonPrimitive(sanitizer.apply(element.content))
            } else {
                element
            }
        }
    }

    /** Reads trailing bytes and truncation status atomically from a single open channel (rotation-safe). */
    private fun readTailBytesAtomic(path: Path, maxBytes: Int): TailReadResult {
        if (maxBytes <= 0 || !Files.isRegularFile(path)) {
            return TailReadResult(ByteArray(0), truncated = false, status = "missing")
        }
        return try {
            Files.newByteChannel(path).use { channel ->
                val size = channel.size()
                if (size <= 0L) {
                    return TailReadResult(ByteArray(0), truncated = false, status = "empty")
                }
                val toRead = minOf(size, maxBytes.toLong()).toInt()
                val startOffset = size - toRead
                channel.position(startOffset)
                val buf = ByteBuffer.allocate(toRead)
                while (buf.hasRemaining()) {
                    if (channel.read(buf) < 0) break
                }
                TailReadResult(
                    bytes = buf.array().copyOf(buf.position()),
                    truncated = startOffset > 0L,
                    status = if (startOffset > 0L) "truncated" else "ok",
                )
            }
        } catch (_: Throwable) {
            TailReadResult(ByteArray(0), truncated = false, status = "unreadable")
        }
    }

    private fun readLinesLenient(path: Path, onLine: (String) -> Unit): Boolean = try {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        java.io.BufferedReader(java.io.InputStreamReader(Files.newInputStream(path).buffered(), decoder)).use { reader ->
            reader.forEachLine(onLine)
        }
        true
    } catch (_: Throwable) {
        false
    }

    private fun decodeUtf8Lenient(bytes: ByteArray): String {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        return decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }

    private fun nextShortHash(): String {
        val bytes = ByteArray(4)
        random.nextBytes(bytes)
        return bytes.joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xFF) }
    }

    private fun nextUniqueBundleTarget(outputDir: Path, instant: Instant): Triple<String, String, Path> {
        val stamp = timestampFormatter.format(instant)
        while (true) {
            val hash = nextShortHash()
            val baseName = "$BUNDLE_PREFIX$stamp-$hash"
            val candidate = outputDir.resolve("$baseName$BUNDLE_SUFFIX")
            if (!Files.exists(candidate)) {
                return Triple(hash, baseName, candidate)
            }
        }
    }

    private fun pruneOldBundles(outputDir: Path, keepBundle: Path, maxRetained: Int) {
        try {
            val keepName = keepBundle.fileName.toString()
            val others = Files.list(outputDir).use { stream ->
                stream.filter { p ->
                    Files.isRegularFile(p) &&
                        p.fileName.toString() != keepName &&
                        p.fileName.toString().startsWith(BUNDLE_PREFIX) &&
                        p.fileName.toString().endsWith(BUNDLE_SUFFIX)
                }.sorted(
                    compareByDescending<Path> { Files.getLastModifiedTime(it).toMillis() }
                        .thenByDescending { it.fileName.toString() },
                ).toList()
            }
            val keepOthers = (maxRetained - 1).coerceAtLeast(0)
            for (stale in others.drop(keepOthers)) {
                Files.deleteIfExists(stale)
            }
        } catch (_: Throwable) {
            // Best-effort cleanup of older support bundles.
        }
    }
}
