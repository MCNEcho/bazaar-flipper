package com.bazaarflipper.telemetry

import com.bazaarflipper.config.storage.SecretsStore
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class WebhookSendResult(
    val statusCode: Int,
    val retryAfterMs: Long = 0L,
    val error: String? = null,
) {
    val isSuccess: Boolean get() = statusCode in 200..299
}

data class WebhookEmbedField(
    val name: String,
    val value: String,
    val inline: Boolean = true,
)

/**
 * Off-thread, bounded-queue, rate-limit-aware Discord webhook notifier for unattended operations.
 * Sends clean embeds for ALERT pauses, hourly profit/volume summaries, auto-unwind triggers,
 * sell-off completions, and hub-kick auto-recovery events.
 */
class DiscordWebhookNotifier(
    private val webhookUrlProvider: () -> String,
    private val alertsEnabledProvider: () -> Boolean,
    private val hourlySummaryEnabledProvider: () -> Boolean,
    private val modVersionProvider: () -> String = { "0.3.0" },
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val sleepMs: (Long) -> Unit = { Thread.sleep(it) },
    private val sender: ((url: String, payloadJson: String) -> WebhookSendResult)? = null,
    private val onLog: (level: String, message: String) -> Unit = { _, _ -> },
) {
    private val httpClient: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
    }

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "bzflip-discord-webhook").apply { isDaemon = true }
    }

    private val pendingCount = AtomicInteger(0)

    @Volatile
    private var lastSentAtMs: Long = 0L

    @Volatile
    private var rateLimitedUntilMs: Long = 0L

    companion object {
        const val MAX_PENDING_EVENTS = 32
        const val MIN_SEND_INTERVAL_MS = 2_000L
        const val MAX_RETRY_AFTER_MS = 60_000L
        const val MAX_429_RETRIES = 2
        const val COLOR_ALERT_RED = 0xE74C3C
        const val COLOR_PROFIT_GREEN = 0x2ECC71
        const val COLOR_UNWIND_ORANGE = 0xF39C12
        const val COLOR_INFO_BLUE = 0x3498DB

        internal fun buildEmbedPayload(
            title: String,
            description: String,
            color: Int,
            fields: List<WebhookEmbedField>,
            modVersion: String,
            timestampEpochMs: Long,
        ): String {
            val fieldArray: JsonArray = buildJsonArray {
                for (f in fields) {
                    add(
                        buildJsonObject {
                            put("name", f.name.take(256))
                            put("value", f.value.ifBlank { "-" }.take(1024))
                            put("inline", f.inline)
                        },
                    )
                }
            }
            val embed: JsonObject = buildJsonObject {
                put("title", title.take(256))
                put("description", description.take(2048))
                put("color", color)
                if (fields.isNotEmpty()) {
                    put("fields", fieldArray)
                }
                put(
                    "footer",
                    buildJsonObject {
                        put("text", "Bazaar Flipper v$modVersion")
                    },
                )
                put("timestamp", Instant.ofEpochMilli(timestampEpochMs).toString())
            }
            val root = buildJsonObject {
                put("username", "Bazaar Flipper")
                put("embeds", JsonArray(listOf(embed)))
            }
            return root.toString()
        }
    }

    fun notifyAlertPause(reason: String, activeOrders: Int, sessionProfitText: String): Boolean {
        if (!alertsEnabledProvider()) return false
        return enqueueEmbed(
            title = "Automation Alert / Paused",
            description = reason,
            color = COLOR_ALERT_RED,
            fields = listOf(
                WebhookEmbedField("Active Orders", activeOrders.toString(), inline = true),
                WebhookEmbedField("Session Profit", sessionProfitText, inline = true),
            ),
        )
    }

    fun notifyAutoUnwindTriggered(reason: String, sessionProfitText: String, dailyUsedText: String): Boolean {
        if (!alertsEnabledProvider()) return false
        return enqueueEmbed(
            title = "Auto-Unwind Triggered",
            description = reason,
            color = COLOR_UNWIND_ORANGE,
            fields = listOf(
                WebhookEmbedField("Session Profit", sessionProfitText, inline = true),
                WebhookEmbedField("Daily Limit Used", dailyUsedText, inline = true),
            ),
        )
    }

    fun notifySellOffComplete(summary: String, sessionProfitText: String, heldByStopLoss: Boolean): Boolean {
        if (!alertsEnabledProvider()) return false
        return enqueueEmbed(
            title = if (heldByStopLoss) "Sell-Off Finished (Held by Stop-Loss)" else "Sell-Off Complete",
            description = summary,
            color = if (heldByStopLoss) COLOR_UNWIND_ORANGE else COLOR_INFO_BLUE,
            fields = listOf(
                WebhookEmbedField("Session Profit", sessionProfitText, inline = true),
            ),
        )
    }

    fun notifyAutoRecovery(stage: String, detail: String, isError: Boolean = false): Boolean {
        if (!alertsEnabledProvider()) return false
        return enqueueEmbed(
            title = "Auto-Recovery: $stage",
            description = detail,
            color = if (isError) COLOR_ALERT_RED else COLOR_INFO_BLUE,
            fields = emptyList(),
        )
    }

    fun notifyHourlySummary(
        sessionProfitText: String,
        profitPerHourText: String,
        dailyVolumeText: String,
        profitPer100MText: String,
        activeOrders: Int,
        fillsCount: Int,
    ): Boolean {
        if (!hourlySummaryEnabledProvider()) return false
        return enqueueEmbed(
            title = "Hourly Flipping Summary",
            description = "Unattended performance snapshot",
            color = COLOR_PROFIT_GREEN,
            fields = listOf(
                WebhookEmbedField("Session Profit", sessionProfitText, inline = true),
                WebhookEmbedField("Profit / Hr", profitPerHourText, inline = true),
                WebhookEmbedField("Profit / 100M Vol", profitPer100MText, inline = true),
                WebhookEmbedField("Daily Volume", dailyVolumeText, inline = true),
                WebhookEmbedField("Active Orders", activeOrders.toString(), inline = true),
                WebhookEmbedField("Session Fills", fillsCount.toString(), inline = true),
            ),
        )
    }

    fun sendTestWebhook(onResult: (ok: Boolean, message: String) -> Unit) {
        val url = webhookUrlProvider().trim()
        if (!SecretsStore.isValidDiscordWebhookUrl(url)) {
            onResult(false, "Configure a valid Discord webhook URL first.")
            return
        }
        if (executor.isShutdown) {
            onResult(false, "Webhook notifier is shut down.")
            return
        }
        val payload = buildEmbedPayload(
            title = "Bazaar Flipper Test Alert",
            description = "Webhook connection verified! Alerts and hourly summaries will post to this channel.",
            color = COLOR_PROFIT_GREEN,
            fields = listOf(
                WebhookEmbedField("Alerts", if (alertsEnabledProvider()) "Enabled" else "Disabled", inline = true),
                WebhookEmbedField("Hourly Summaries", if (hourlySummaryEnabledProvider()) "Enabled" else "Disabled", inline = true),
            ),
            modVersion = modVersionProvider(),
            timestampEpochMs = clockMs(),
        )
        executor.execute {
            val res = deliverWithBackoff(url, payload, allowSleep = false)
            if (res.isSuccess) {
                onResult(true, "Test webhook sent successfully.")
            } else {
                val err = res.error ?: "HTTP ${res.statusCode}"
                onResult(false, "Webhook test failed ($err).")
            }
        }
    }

    private fun enqueueEmbed(
        title: String,
        description: String,
        color: Int,
        fields: List<WebhookEmbedField>,
    ): Boolean {
        val url = webhookUrlProvider().trim()
        if (!SecretsStore.isValidDiscordWebhookUrl(url) || executor.isShutdown) return false
        if (pendingCount.incrementAndGet() > MAX_PENDING_EVENTS) {
            pendingCount.decrementAndGet()
            onLog("WARN", "Dropped Discord webhook event '$title': queue full ($MAX_PENDING_EVENTS)")
            return false
        }
        val payload = buildEmbedPayload(
            title = title,
            description = description,
            color = color,
            fields = fields,
            modVersion = modVersionProvider(),
            timestampEpochMs = clockMs(),
        )
        executor.execute {
            try {
                val res = deliverWithBackoff(url, payload, allowSleep = true)
                if (!res.isSuccess) {
                    onLog("WARN", "Discord webhook '$title' failed: ${res.error ?: "HTTP ${res.statusCode}"}")
                }
            } finally {
                pendingCount.decrementAndGet()
            }
        }
        return true
    }

    private fun deliverWithBackoff(url: String, payloadJson: String, allowSleep: Boolean): WebhookSendResult {
        var attempt = 0
        while (true) {
            val now = clockMs()
            val earliest = maxOf(lastSentAtMs + MIN_SEND_INTERVAL_MS, rateLimitedUntilMs)
            if (allowSleep && earliest > now) {
                val wait = (earliest - now).coerceAtMost(MAX_RETRY_AFTER_MS)
                try {
                    sleepMs(wait)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return WebhookSendResult(0, error = "interrupted")
                }
            }
            val result = try {
                sender?.invoke(url, payloadJson) ?: postHttp(url, payloadJson)
            } catch (ex: Exception) {
                WebhookSendResult(0, error = ex.message ?: ex.javaClass.simpleName)
            }
            val finishedAt = clockMs()
            lastSentAtMs = finishedAt
            if (result.statusCode == 429) {
                val retryMs = result.retryAfterMs.coerceIn(MIN_SEND_INTERVAL_MS, MAX_RETRY_AFTER_MS)
                rateLimitedUntilMs = finishedAt + retryMs
                if (allowSleep && attempt < MAX_429_RETRIES) {
                    attempt++
                    continue
                }
            }
            return result
        }
    }

    private fun postHttp(url: String, payloadJson: String): WebhookSendResult {
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json")
            .header("User-Agent", "BazaarFlipperMod/${modVersionProvider()}")
            .POST(HttpRequest.BodyPublishers.ofString(payloadJson, StandardCharsets.UTF_8))
            .build()
        val resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding())
        val retryAfterMs = resp.headers().firstValue("retry-after").orElse(null)
            ?.trim()
            ?.toDoubleOrNull()
            ?.let { (it * 1_000.0).toLong() }
            ?: 0L
        return WebhookSendResult(statusCode = resp.statusCode(), retryAfterMs = retryAfterMs)
    }

    fun shutdown(timeoutMs: Long = 1_500L) {
        executor.shutdown()
        try {
            executor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
