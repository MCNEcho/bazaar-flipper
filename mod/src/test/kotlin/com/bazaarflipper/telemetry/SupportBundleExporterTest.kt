package com.bazaarflipper.telemetry

import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterPreset
import com.bazaarflipper.engine.FlipPresets
import com.bazaarflipper.ui.screens.AboutDebugInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.zip.ZipFile

class SupportBundleExporterTest {
    private fun readZipEntries(zipPath: Path): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipFile(zipPath.toFile()).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val text = zf.getInputStream(entry).use { it.readBytes().toString(StandardCharsets.UTF_8) }
                out[entry.name] = text
            }
        }
        return out
    }

    @Test
    fun `exports complete redacted zip bundle, preserves valid JSON and URLs, excludes secrets json, and scrubs all sensitive data`(@TempDir tmpDir: Path) {
        val modDir = tmpDir.resolve("bazaar_flipper")
        Files.createDirectories(modDir)

        val secretPlayer = "TestWhalePlayer99"
        val secretApiKey = "hypixel-secret-api-key-999888777"
        val secretCoflnet = "coflnet-super-secret-session-token-12345"
        val secretWebhook = "https://discord.com/api/webhooks/111222333444555666/SuperSecretWebhookTokenXYZ"
        val secretIp = "198.51.100.42:25565"
        val secretUuid = "12345678-1234-5678-9abc-def012345678"
        val secretWinPath = """C:\Users\SecretOwner\PrismLauncher\instances\26.3 Fabric\minecraft\config\bazaar_flipper\debug.log"""
        val secretWinForwardPath = "C:/Users/SecretOwner/minecraft/config/bazaar_flipper/debug.log"
        val secretUnixPath = "/home/secretowner/.minecraft/config/bazaar_flipper/debug.log"

        // secrets.json MUST NEVER be included in the zip!
        Files.writeString(
            modDir.resolve("secrets.json"),
            """{"discordWebhookUrl": "$secretWebhook"}""",
            StandardCharsets.UTF_8,
        )

        // On-disk config.json with normal URLs (which must survive!) + secrets (which must be scrubbed!)
        Files.writeString(
            modDir.resolve("config.json"),
            """
            {
              "schemaVersion": 16,
              "orders": {
                "maxActiveOrders": 1000
              },
              "dataSource": {
                "apiBaseUrl": "https://api.hypixel.net",
                "coflnetApiBaseUrl": "https://sky.coflnet.com",
                "apiKey": "$secretApiKey",
                "coflnetSessionToken": "$secretCoflnet"
              }
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )

        // Rotated debug.log.1 + current debug.log with URLs, credential query params, paths, IP, webhook, UUID, username
        Files.writeString(
            modDir.resolve("debug.log.1"),
            "[2027-01-01T01:00:00Z] [INFO] [init] Rotated older line from $secretWinPath and $secretWinForwardPath\n",
            StandardCharsets.UTF_8,
        )
        Files.writeString(
            modDir.resolve("debug.log"),
            buildString {
                appendLine("[2027-01-01T02:00:00Z] [INFO] [telemetry] Initialized telemetry log at $secretUnixPath")
                appendLine("[2027-01-01T02:00:30Z] [INFO] [coflnet] Connecting to wss://sky.coflnet.com/modsocket?SId=SecretSid999&conId=SecretCon888 and https://api.hypixel.net/v2/skyblock/bazaar")
                appendLine("[2027-01-01T02:01:00Z] [WARN] [auto] Bazaar lobby too laggy for $secretPlayer on $secretIp uuid=$secretUuid")
                appendLine("[2027-01-01T02:02:00Z] [ERROR] [webhook] Failed posting to $secretWebhook with Authorization: Bearer SecretBearerXYZ")
                appendLine("[2027-01-01T02:03:00Z] [WARN] [auto] Server rejected order: maximum of 28 Bazaar orders reached")
            },
            StandardCharsets.UTF_8,
        )

        // Rotated order_journal.jsonl.1 + order_journal.jsonl
        Files.writeString(
            modDir.resolve("order_journal.jsonl.1"),
            (1..4).joinToString("\n") { idx ->
                """{"orderId":$idx,"type":"PLACED","side":"BUY","itemName":"Summoning Eye","note":"$secretPlayer"}"""
            } + "\n",
            StandardCharsets.UTF_8,
        )
        Files.writeString(
            modDir.resolve("order_journal.jsonl"),
            (5..8).joinToString("\n") { idx ->
                """{"orderId":$idx,"type":"PLACED","side":"BUY","itemName":"Summoning Eye","note":"$secretPlayer"}"""
            } + "\n",
            StandardCharsets.UTF_8,
        )

        // profit_ledger.json
        Files.writeString(
            modDir.resolve("profit_ledger.json"),
            """{"sessionRealizedProfit": 12500000.0, "positions": {"SUMMONING_EYE": 1000}, "owner": "$secretPlayer"}""",
            StandardCharsets.UTF_8,
        )

        val cfg = FlipPresets.applyPreset(
            AppConfig().copy(
                general = AppConfig().general.copy(bazaarFlipperUpgrade = BazaarTaxTier.TIER_2),
                dataSource = AppConfig().dataSource.copy(
                    apiKey = secretApiKey,
                    coflnetSessionToken = secretCoflnet,
                ),
            ),
            FilterPreset.LARGE_PURSE,
        )

        val result = SupportBundleExporter.export(
            SupportBundleInput(
                modConfigDir = modDir,
                appConfig = cfg,
                modVersion = "0.3.4-beta.4",
                minecraftVersion = "26.3",
                loaderVersion = "0.20.1",
                javaVersion = "25.0.1.8",
                osSummary = "Windows 11 (amd64)",
                bazaarQuoteCount = 1234,
                passingFlipCount = 87,
                activeOrdersCount = 18,
                freeInventorySlots = 24,
                noRenderActive = true,
                hasDiscordWebhook = true,
                sensitiveValues = listOf(secretApiKey, secretCoflnet, secretWebhook, secretIp),
                // Include tricky short/numeric identifiers ("max", "100") to verify JSON keys/numbers stay valid!
                identifierValues = listOf(secretPlayer, "max", "100"),
                exportedAt = Instant.parse("2027-01-01T08:00:00Z"),
                maxJournalLines = 5,
            ),
        )

        assertTrue(Files.isRegularFile(result.bundlePath))
        val zipName = result.bundlePath.fileName.toString()
        val match = Regex("""^bazaar-flipper-support-20270101-080000-([0-9a-f]{8})\.zip$""").matchEntire(zipName)
        assertNotNull(match, "Zip name should include 8-char hex hash, got $zipName")
        val bundleBase = zipName.removeSuffix(".zip")
        val bundleHash = match!!.groupValues[1]
        assertEquals(2, result.warnCount)
        assertEquals(1, result.errorCount)

        val entries = readZipEntries(result.bundlePath)
        assertEquals(
            setOf(
                "$bundleBase/summary.txt",
                "$bundleBase/config-redacted.json",
                "$bundleBase/debug-redacted.log",
                "$bundleBase/order_journal-tail.jsonl",
                "$bundleBase/profit_ledger.json",
            ),
            entries.keys,
        )
        assertFalse(entries.keys.any { it.endsWith("secrets.json") }, "secrets.json must NEVER be included in support bundle")

        fun entry(leaf: String): String = entries.getValue("$bundleBase/$leaf")

        // Verify NO sensitive value leaked into ANY entry of the zip!
        val forbidden = listOf(
            secretPlayer,
            secretApiKey,
            secretCoflnet,
            secretWebhook,
            secretIp,
            secretUuid,
            secretWinPath,
            secretWinForwardPath,
            secretUnixPath,
            "SecretOwner",
            "secretowner",
            "SecretSid999",
            "SecretCon888",
            "SecretBearerXYZ",
        )
        for ((entryName, content) in entries) {
            for (secret in forbidden) {
                assertFalse(
                    content.contains(secret, ignoreCase = true),
                    "Sensitive string '$secret' leaked into zip entry '$entryName'!",
                )
            }
        }

        // Verify config-redacted.json is valid JSON, preserves normal https:// URLs and maxActiveOrders=1000!
        val cfgObj = Json.parseToJsonElement(entry("config-redacted.json")).jsonObject
        assertEquals(16, cfgObj["schemaVersion"]!!.jsonPrimitive.content.toInt())
        assertEquals(1000, cfgObj["orders"]!!.jsonObject["maxActiveOrders"]!!.jsonPrimitive.content.toInt())
        val ds = cfgObj["dataSource"]!!.jsonObject
        assertEquals("https://api.hypixel.net", ds["apiBaseUrl"]!!.jsonPrimitive.content)
        assertEquals("https://sky.coflnet.com", ds["coflnetApiBaseUrl"]!!.jsonPrimitive.content)
        assertEquals("[REDACTED]", ds["apiKey"]!!.jsonPrimitive.content)
        assertEquals("[REDACTED]", ds["coflnetSessionToken"]!!.jsonPrimitive.content)

        // Verify normal URLs survive in debug-redacted.log while query secrets & forward-slash paths are redacted!
        val debugLog = entry("debug-redacted.log")
        assertTrue(debugLog.contains("https://api.hypixel.net/v2/skyblock/bazaar"), "Normal https:// URL must survive redaction")
        assertTrue(debugLog.contains("wss://sky.coflnet.com/modsocket?SId=[REDACTED_SECRET]&conId=[REDACTED_SECRET]"))
        assertTrue(debugLog.contains("Rotated older line"))
        assertTrue(debugLog.indexOf("Rotated older line") < debugLog.indexOf("Initialized telemetry log"))

        // Verify rotated order_journal.jsonl.1 + order_journal.jsonl combined into last 5 valid JSONL lines (4..8)!
        val journalLines = entry("order_journal-tail.jsonl").trim().lines()
        assertEquals(5, journalLines.size)
        val parsedIds = journalLines.map { Json.parseToJsonElement(it).jsonObject["orderId"]!!.jsonPrimitive.content.toInt() }
        assertEquals(listOf(4, 5, 6, 7, 8), parsedIds)

        // Verify profit_ledger.json is valid JSON with numeric 1000 preserved!
        val ledgerObj = Json.parseToJsonElement(entry("profit_ledger.json")).jsonObject
        assertEquals(1000, ledgerObj["positions"]!!.jsonObject["SUMMONING_EYE"]!!.jsonPrimitive.content.toInt())
        assertEquals("[REDACTED]", ledgerObj["owner"]!!.jsonPrimitive.content)

        // Verify summary.txt contains bundle_id, unredacted 4-segment java_version, file statuses and key events
        val summary = entry("summary.txt")
        assertTrue(summary.contains("bundle_id: $bundleHash"))
        assertTrue(summary.contains("java_version: 25.0.1.8"), "4-part java_version must not be redacted as IPv4, got:\n$summary")
        assertTrue(summary.contains("bundle_files:"))
        assertTrue(summary.contains("debug_log_warn_count: 2"))
        assertTrue(summary.contains("debug_log_error_count: 1"))
    }

    @Test
    fun `oversized profit ledger keeps valid JSON and positions while trimming trades, and handles malformed UTF-8`(@TempDir tmpDir: Path) {
        val modDir = tmpDir.resolve("bazaar_flipper")
        Files.createDirectories(modDir)

        // Create a profit_ledger.json larger than maxLedgerBytes (2 KB) with positions + 50 trades
        val tradesJson = (1..50).joinToString(",") { i ->
            """{"id":$i,"item":"Enchanted Diamond","profit":10000.0,"padding":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}"""
        }
        Files.writeString(
            modDir.resolve("profit_ledger.json"),
            """{"sessionRealizedProfit":500000.0,"positions":{"ENCHANTED_DIAMOND":{"qty":10,"avg":1000.0}},"trades":[$tradesJson]}""",
            StandardCharsets.UTF_8,
        )

        // Write debug.log containing a malformed UTF-8 byte sequence (0xFF 0xFE) -> must still be included cleanly!
        val badBytes = "[2027-01-01T01:00:00Z] [WARN] [auto] Bad byte: ".toByteArray(StandardCharsets.UTF_8) +
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            " end\n".toByteArray(StandardCharsets.UTF_8)
        Files.write(modDir.resolve("debug.log"), badBytes)

        val res = SupportBundleExporter.export(
            SupportBundleInput(
                modConfigDir = modDir,
                appConfig = AppConfig(),
                modVersion = "0.3.4",
                minecraftVersion = "26.3",
                loaderVersion = "0.20.1",
                javaVersion = "25",
                maxLedgerBytes = 2_048,
                maxLedgerTradesWhenTruncated = 5,
            ),
        )
        val entries = readZipEntries(res.bundlePath)
        val base = res.bundlePath.fileName.toString().removeSuffix(".zip")
        assertTrue("$base/debug-redacted.log" in entries, "Malformed UTF-8 byte must not drop debug.log")
        assertTrue("$base/profit_ledger.json" in entries)

        val ledgerObj = Json.parseToJsonElement(entries.getValue("$base/profit_ledger.json")).jsonObject
        assertNotNull(ledgerObj["positions"], "positions must be preserved when trimming oversized profit_ledger.json")
        val keptTrades = ledgerObj["trades"]!!.jsonArray
        assertEquals(5, keptTrades.size)
        assertEquals(46, keptTrades.first().jsonObject["id"]!!.jsonPrimitive.content.toInt())
        assertEquals(50, keptTrades.last().jsonObject["id"]!!.jsonPrimitive.content.toInt())
        assertEquals(50, ledgerObj["bundleTradesTruncatedFrom"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `handles missing optional log files, same-second collisions, and pruning without deleting newest bundle`(@TempDir tmpDir: Path) {
        val modDir = tmpDir.resolve("bazaar_flipper")
        Files.createDirectories(modDir)
        val fixedTime = Instant.parse("2027-01-01T09:30:00Z")

        val r1 = SupportBundleExporter.export(
            SupportBundleInput(modDir, AppConfig(), "0.3.4", "26.3", "0.20.1", "25", exportedAt = fixedTime, maxRetainedBundles = 2),
        )
        val r2 = SupportBundleExporter.export(
            SupportBundleInput(modDir, AppConfig(), "0.3.4", "26.3", "0.20.1", "25", exportedAt = fixedTime, maxRetainedBundles = 2),
        )
        val r3 = SupportBundleExporter.export(
            SupportBundleInput(modDir, AppConfig(), "0.3.4", "26.3", "0.20.1", "25", exportedAt = fixedTime.plusSeconds(2), maxRetainedBundles = 2),
        )

        val hashRegex = Regex("""^bazaar-flipper-support-\d{8}-\d{6}-[0-9a-f]{8}\.zip$""")
        val n1 = r1.bundlePath.fileName.toString()
        val n2 = r2.bundlePath.fileName.toString()
        val n3 = r3.bundlePath.fileName.toString()
        assertTrue(hashRegex.matches(n1), "Expected unique hash in $n1")
        assertTrue(hashRegex.matches(n2), "Expected unique hash in $n2")
        assertTrue(hashRegex.matches(n3), "Expected unique hash in $n3")
        assertTrue(n1 != n2, "Same-second exports must get distinct random hashes")
        assertTrue(n1.startsWith("bazaar-flipper-support-20270101-093000-"))
        assertTrue(n3.startsWith("bazaar-flipper-support-20270101-093002-"))
        assertTrue(Files.exists(r3.bundlePath), "Newest bundle must never be pruned")

        val remaining = Files.list(r3.outputDir).use { it.toList() }
        assertEquals(2, remaining.size)

        // Direct sanity check on AboutDebugInfo.sanitize preserving normal URLs and host-boundary server redaction
        val clean = AboutDebugInfo.sanitize(
            raw = "server=hypixel.net url=https://api.hypixel.net/v2/skyblock/bazaar path=C:/Users/alice/test.log",
            hostValues = listOf("hypixel.net"),
        )
        assertTrue(clean.contains("server=[REDACTED_ADDR]"), "Standalone server host must be redacted, got $clean")
        assertTrue(clean.contains("https://api.hypixel.net/v2/skyblock/bazaar"), "API subdomain URL must NOT be mangled by server host hypixel.net, got $clean")
        assertFalse(clean.contains("alice"))
    }
}
