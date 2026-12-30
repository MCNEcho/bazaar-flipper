package com.bazaarflipper.market

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CompletionStage
import java.util.concurrent.atomic.AtomicReference

data class CoflnetOrderRecommendation(
    val itemName: String,
    val itemTag: String?,
    val amount: Int,
    val pricePerUnit: Double,
    val totalPrice: Double?,
    val isBuyOrder: Boolean,
)

sealed interface CoflnetWsEvent {
    data class Ping(val rawData: String) : CoflnetWsEvent
    data class LoggedIn(val verified: Boolean) : CoflnetWsEvent
    data class PlaceOrder(val type: String, val recommendation: CoflnetOrderRecommendation) : CoflnetWsEvent
    data class CancelOrder(val recommendation: CoflnetOrderRecommendation) : CoflnetWsEvent
    data class WriteToChat(val message: String) : CoflnetWsEvent
    data class Unknown(val type: String, val rawData: String) : CoflnetWsEvent
}

/**
 * Optional Coflnet WebSocket client using standard verified TLS (`HttpClient.newWebSocketBuilder()`).
 * Activates ONLY when a non-blank `sessionToken` is provided in `config.json`.
 */
class CoflnetWebSocketClient(
    private val playerNameProvider: () -> String,
    private val modVersion: String,
    private val sessionTokenProvider: () -> String,
    private val onEvent: (CoflnetWsEvent) -> Unit = {},
    private val onLog: (level: String, message: String) -> Unit = { _, _ -> },
) {
    companion object {
        const val DEFAULT_WS_URL = "wss://sky.coflnet.com/modsocket"

        fun parseEnvelope(rawJson: String): CoflnetWsEvent {
            val obj = JsonParser.parseString(rawJson).asJsonObject
            val type = obj.get("type")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
            val dataEl: JsonElement? = obj.get("data")
            val rawData = when {
                dataEl == null || dataEl.isJsonNull -> ""
                dataEl.isJsonPrimitive && dataEl.asJsonPrimitive.isString -> dataEl.asString
                else -> dataEl.toString()
            }

            return when (type) {
                "ping" -> CoflnetWsEvent.Ping(rawData)
                "loggedIn" -> {
                    val verified = runCatching {
                        JsonParser.parseString(rawData).asJsonObject.get("verified")?.asBoolean == true
                    }.getOrDefault(false)
                    CoflnetWsEvent.LoggedIn(verified)
                }
                "bazaarFlip", "bzRecommend", "placeOrder" -> {
                    CoflnetWsEvent.PlaceOrder(type, parseRecommendation(rawData))
                }
                "cancelOrder" -> {
                    CoflnetWsEvent.CancelOrder(parseRecommendation(rawData))
                }
                "writeToChat" -> {
                    val msg = runCatching {
                        val parsed = JsonParser.parseString(rawData)
                        if (parsed.isJsonObject && parsed.asJsonObject.has("text")) {
                            parsed.asJsonObject.get("text").asString
                        } else {
                            rawData
                        }
                    }.getOrDefault(rawData)
                    CoflnetWsEvent.WriteToChat(msg)
                }
                else -> CoflnetWsEvent.Unknown(type, rawData)
            }
        }

        fun parseRecommendation(dataJson: String): CoflnetOrderRecommendation {
            val obj = JsonParser.parseString(dataJson).asJsonObject
            val itemName = obj.firstString("itemName", "item", "name") ?: ""
            val itemTag = obj.firstString("itemTag", "tag")
            val amount = obj.firstDouble("amount", "count")?.toInt() ?: 0
            val pricePerUnit = obj.firstDouble("pricePerUnit", "price", "unitPrice") ?: 0.0
            val totalPrice = obj.firstDouble("totalPrice", "total")
            val isBuyOrder = when {
                obj.has("isSell") && obj.get("isSell").isJsonPrimitive -> !obj.get("isSell").asBoolean
                obj.has("isBuyOrder") && obj.get("isBuyOrder").isJsonPrimitive -> obj.get("isBuyOrder").asBoolean
                obj.has("isBuy") && obj.get("isBuy").isJsonPrimitive -> obj.get("isBuy").asBoolean
                else -> true
            }
            return CoflnetOrderRecommendation(
                itemName = itemName,
                itemTag = itemTag,
                amount = amount,
                pricePerUnit = pricePerUnit,
                totalPrice = totalPrice,
                isBuyOrder = isBuyOrder,
            )
        }

        private fun JsonObject.firstString(vararg keys: String): String? {
            for (key in keys) {
                val el = get(key) ?: continue
                if (el.isJsonPrimitive) {
                    val s = el.asString.trim()
                    if (s.isNotEmpty()) return s
                }
            }
            return null
        }

        private fun JsonObject.firstDouble(vararg keys: String): Double? {
            for (key in keys) {
                val el = get(key) ?: continue
                if (!el.isJsonPrimitive) continue
                val raw = el.asString.replace(",", "").trim()
                val parsed = raw.toDoubleOrNull()
                if (parsed != null && parsed.isFinite()) return parsed
            }
            return null
        }
    }

    // Standard verified TLS HttpClient — never disables certificate validation.
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    private val webSocketRef = AtomicReference<WebSocket?>(null)

    @Volatile
    var connected: Boolean = false
        private set

    fun start(wsBaseUrl: String = DEFAULT_WS_URL) {
        val token = sessionTokenProvider().trim()
        if (token.isEmpty()) {
            onLog("INFO", "Coflnet WebSocket disabled (coflnetSessionToken is blank)")
            return
        }
        if (webSocketRef.get() != null) return

        val player = URLEncoder.encode(playerNameProvider().ifBlank { "player" }, StandardCharsets.UTF_8)
        val version = URLEncoder.encode(modVersion, StandardCharsets.UTF_8)
        val sid = URLEncoder.encode(token, StandardCharsets.UTF_8)
        val uri = URI.create("$wsBaseUrl?player=$player&version=$version&SId=$sid")

        onLog("INFO", "Connecting Coflnet WebSocket (standard TLS)")
        httpClient.newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .buildAsync(uri, Listener())
            .whenComplete { ws, error ->
                if (error != null) {
                    connected = false
                    onLog("WARN", "Coflnet WebSocket connection failed: ${error.message ?: error.javaClass.simpleName}")
                } else {
                    webSocketRef.set(ws)
                    connected = true
                    onLog("INFO", "Coflnet WebSocket connected")
                }
            }
    }

    fun stop() {
        val ws = webSocketRef.getAndSet(null)
        connected = false
        ws?.sendClose(WebSocket.NORMAL_CLOSURE, "shutdown")
    }

    private inner class Listener : WebSocket.Listener {
        private val buffer = StringBuilder()

        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            buffer.append(data)
            if (last) {
                val payload = buffer.toString()
                buffer.setLength(0)
                runCatching { parseEnvelope(payload) }
                    .onSuccess { event ->
                        if (event is CoflnetWsEvent.Ping) {
                            val dataJson = runCatching {
                                JsonParser.parseString(event.rawData.ifBlank { "\"\"" }).toString()
                            }.getOrElse { Gson().toJson(event.rawData) }
                            webSocket.sendText("""{"type":"pong","data":$dataJson}""", true)
                        }
                        onEvent(event)
                    }
                    .onFailure { ex ->
                        onLog("DEBUG", "Failed to parse Coflnet WS frame: ${ex.message}")
                    }
            }
            webSocket.request(1)
            return null
        }

        override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
            connected = false
            webSocketRef.compareAndSet(webSocket, null)
            onLog("INFO", "Coflnet WebSocket closed ($statusCode): $reason")
            return null
        }

        override fun onError(webSocket: WebSocket, error: Throwable) {
            connected = false
            webSocketRef.compareAndSet(webSocket, null)
            onLog("WARN", "Coflnet WebSocket error: ${error.message ?: error.javaClass.simpleName}")
        }
    }
}
