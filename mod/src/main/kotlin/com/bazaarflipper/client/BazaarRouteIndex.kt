package com.bazaarflipper.client

import com.bazaarflipper.market.GuiBazaarMarketSource
import com.google.gson.JsonParser
import java.nio.charset.StandardCharsets

class BazaarRouteIndex(
    private val routesByItemId: Map<String, List<String>>,
) {
    companion object {
        const val RESOURCE_NAME = "bazaar_routes.json"

        @Volatile
        private var cachedDefault: BazaarRouteIndex? = null

        fun defaultInstance(): BazaarRouteIndex {
            cachedDefault?.let { return it }
            return synchronized(this) {
                cachedDefault ?: loadFromClasspath().also { cachedDefault = it }
            }
        }

        fun loadFromClasspath(resourceName: String = RESOURCE_NAME): BazaarRouteIndex {
            val stream = BazaarRouteIndex::class.java.classLoader.getResourceAsStream(resourceName)
                ?: return BazaarRouteIndex(emptyMap())
            val json = stream.use { it.readBytes().toString(StandardCharsets.UTF_8) }
            return fromJson(json)
        }

        fun fromJson(json: String): BazaarRouteIndex {
            val obj = JsonParser.parseString(json).asJsonObject
            val map = LinkedHashMap<String, List<String>>(obj.size())
            for ((key, value) in obj.entrySet()) {
                if (!value.isJsonArray) continue
                val steps = value.asJsonArray.mapNotNull { el ->
                    el.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
                }
                if (steps.isNotEmpty()) {
                    map[key] = steps
                }
            }
            return BazaarRouteIndex(map)
        }
    }

    val size: Int
        get() = routesByItemId.size

    fun routeFor(itemNameOrId: String): List<String>? {
        val normalized = GuiBazaarMarketSource.normalizeItemId(itemNameOrId)
        return routesByItemId[normalized]
    }
}
