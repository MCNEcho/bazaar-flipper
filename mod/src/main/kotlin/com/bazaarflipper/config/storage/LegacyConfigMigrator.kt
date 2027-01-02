package com.bazaarflipper.config.storage

import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.BazaarTaxTier
import com.bazaarflipper.config.FlipSpeed
import com.bazaarflipper.config.MarketSourceMode
import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.FilterPresetValues
import com.bazaarflipper.config.model.HudAnchor
import com.bazaarflipper.engine.FlipPresets
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

data class MigrationReport(
    val fromVersion: Int,
    val toVersion: Int,
    val migratedKeys: List<String> = emptyList(),
    val droppedKeys: List<String> = emptyList(),
    val ignoredKeys: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val backupPath: Path? = null,
)

data class MigrationOutcome(
    val migrated: Boolean,
    val json: JsonObject,
    val report: MigrationReport,
)

interface MigrationStep {
    val fromVersion: Int
    val toVersion: Int
    fun migrate(root: JsonObject): MigrationStepResult
}

data class MigrationStepResult(
    val json: JsonObject,
    val migratedKeys: List<String> = emptyList(),
    val droppedKeys: List<String> = emptyList(),
    val ignoredKeys: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)

object LegacyConfigMigrator {
    private val steps: List<MigrationStep> = listOf(
        V1ToV2MigrationStep,
        V2ToV3MigrationStep,
        V3ToV4MigrationStep,
        V4ToV5MigrationStep,
        V5ToV6MigrationStep,
        V6ToV7MigrationStep,
        V7ToV8MigrationStep,
        V8ToV9MigrationStep,
        V9ToV10MigrationStep,
        V10ToV11MigrationStep,
        V11ToV12MigrationStep,
        V12ToV13MigrationStep,
        V13ToV14MigrationStep,
        V14ToV15MigrationStep,
        V15ToV16MigrationStep,
        V16ToV17MigrationStep,
        V17ToV18MigrationStep,
    )

    fun detectVersion(root: JsonObject): Int {
        val raw = root["schemaVersion"] as? JsonPrimitive ?: return 1
        return raw.intOrNull ?: 1
    }

    fun migrateIfNeeded(
        rawRoot: JsonObject,
        sourcePath: Path? = null,
        rawFileContent: String? = null,
    ): MigrationOutcome {
        val startVersion = detectVersion(rawRoot)
        if (startVersion >= AppConfig.CURRENT_SCHEMA_VERSION) {
            return MigrationOutcome(
                migrated = false,
                json = rawRoot,
                report = MigrationReport(fromVersion = startVersion, toVersion = startVersion),
            )
        }

        var backupPath: Path? = null
        if (sourcePath != null && rawFileContent != null && startVersion in 1 until AppConfig.CURRENT_SCHEMA_VERSION) {
            val suffix = ".v$startVersion.bak"
            val candidate = sourcePath.resolveSibling("${sourcePath.fileName}$suffix")
            if (!Files.exists(candidate)) {
                try {
                    candidate.parent?.let { Files.createDirectories(it) }
                    Files.writeString(candidate, rawFileContent, StandardCharsets.UTF_8)
                    backupPath = candidate
                } catch (_: IOException) {
                    backupPath = null
                }
            } else {
                backupPath = candidate
            }
        }

        var current = rawRoot
        var version = startVersion
        val migratedKeys = ArrayList<String>()
        val droppedKeys = ArrayList<String>()
        val ignoredKeys = ArrayList<String>()
        val warnings = ArrayList<String>()

        while (version < AppConfig.CURRENT_SCHEMA_VERSION) {
            val step = steps.firstOrNull { it.fromVersion == version } ?: break
            val res = step.migrate(current)
            current = res.json
            version = step.toVersion
            migratedKeys.addAll(res.migratedKeys)
            droppedKeys.addAll(res.droppedKeys)
            ignoredKeys.addAll(res.ignoredKeys)
            warnings.addAll(res.warnings)
        }

        return MigrationOutcome(
            migrated = true,
            json = current,
            report = MigrationReport(
                fromVersion = startVersion,
                toVersion = version,
                migratedKeys = migratedKeys,
                droppedKeys = droppedKeys,
                ignoredKeys = ignoredKeys,
                warnings = warnings,
                backupPath = backupPath,
            ),
        )
    }

    private object V1ToV2MigrationStep : MigrationStep {
        override val fromVersion: Int = 1
        override val toVersion: Int = 2

        private val generalKeys = setOf("bazaarFlipperUpgrade")
        private val filterKeys = setOf(
            "minMarginCoins",
            "minMarginPercent",
            "minHourlyVolume",
            "preferKnownVolume",
            "estimatedFillShare",
            "minEstimatedProfitPerHour",
            "maxOrderBudgetCoins",
            "maxSpreadRatio",
            "minOrderCount",
            "applyUndercut",
            "maxResults",
        )
        private val orderKeys = setOf(
            "bazaarNavigationMode",
            "maxActiveOrders",
            "requireLivePurseForAutoBuy",
            "confirmPriceTolerancePercent",
            "minOrderAgeBeforeCancelSec",
            "orderCancelMinutesPerMillion",
            "cancelSuppressSec",
            "actionDelayMs",
        )
        private val dataSourceKeys = setOf(
            "marketSourceMode",
            "coflnetApiBaseUrl",
            "coflnetSessionToken",
            "coflnetPollIntervalSec",
            "coflnetBatchSize",
            "apiBaseUrl",
            "apiKey",
            "bazaarApiPollIntervalSec",
            "auctionApiEnabled",
            "auctionApiPollIntervalSec",
            "auctionMaxPagesPerPoll",
        )
        private val hudKeys = setOf("hudEnabled", "hudX", "hudY")
        private val advancedKeys = setOf("debugLogging")
        private val dropped = setOf("autoActionEnabled")

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val droppedKeys = ArrayList<String>()
            val ignoredKeys = ArrayList<String>()
            val warnings = ArrayList<String>()

            val general = LinkedHashMap<String, JsonElement>()
            val filters = LinkedHashMap<String, JsonElement>()
            val orders = LinkedHashMap<String, JsonElement>()
            val dataSource = LinkedHashMap<String, JsonElement>()
            val hudTopFlips = LinkedHashMap<String, JsonElement>()
            val hud = LinkedHashMap<String, JsonElement>()
            val advanced = LinkedHashMap<String, JsonElement>()

            hudTopFlips["anchor"] = JsonPrimitive(HudAnchor.TOP_LEFT.name)

            for ((key, value) in root.entries) {
                when (key) {
                    in dropped -> {
                        droppedKeys.add(key)
                        warnings.add("Dropped unused legacy key '$key' during v1->v2 migration")
                    }
                    in generalKeys -> {
                        if (key == "bazaarFlipperUpgrade") {
                            val normalized = normalizeEnum(value, BazaarTaxTier.entries, BazaarTaxTier.NONE, key, warnings)
                            general[key] = JsonPrimitive(normalized.name)
                        } else {
                            general[key] = value
                        }
                        migratedKeys.add(key)
                    }
                    in filterKeys -> {
                        filters[key] = value
                        migratedKeys.add(key)
                    }
                    in orderKeys -> {
                        if (key == "bazaarNavigationMode") {
                            val normalized = normalizeEnum(value, BazaarNavigationMode.entries, BazaarNavigationMode.SEARCH_SIGN, key, warnings)
                            orders[key] = JsonPrimitive(normalized.name)
                        } else {
                            orders[key] = value
                        }
                        migratedKeys.add(key)
                    }
                    in dataSourceKeys -> {
                        if (key == "marketSourceMode") {
                            val normalized = normalizeEnum(value, MarketSourceMode.entries, MarketSourceMode.HYBRID, key, warnings)
                            dataSource[key] = JsonPrimitive(normalized.name)
                        } else {
                            dataSource[key] = value
                        }
                        migratedKeys.add(key)
                    }
                    in hudKeys -> {
                        when (key) {
                            "hudEnabled" -> hud["enabled"] = value
                            "hudX" -> hudTopFlips["offsetX"] = value
                            "hudY" -> hudTopFlips["offsetY"] = value
                        }
                        migratedKeys.add(key)
                    }
                    in advancedKeys -> {
                        advanced[key] = value
                        migratedKeys.add(key)
                    }
                    "schemaVersion" -> Unit
                    else -> {
                        ignoredKeys.add(key)
                    }
                }
            }

            if (hudTopFlips.size > 1) {
                hud["topFlips"] = JsonObject(hudTopFlips)
            }

            val v2 = buildJsonObject {
                put("schemaVersion", 2)
                if (general.isNotEmpty()) put("general", JsonObject(general))
                if (filters.isNotEmpty()) put("filters", JsonObject(filters))
                if (orders.isNotEmpty()) put("orders", JsonObject(orders))
                if (dataSource.isNotEmpty()) put("dataSource", JsonObject(dataSource))
                if (hud.isNotEmpty()) put("hud", JsonObject(hud))
                if (advanced.isNotEmpty()) put("advanced", JsonObject(advanced))
            }

            return MigrationStepResult(
                json = v2,
                migratedKeys = migratedKeys,
                droppedKeys = droppedKeys,
                ignoredKeys = ignoredKeys,
                warnings = warnings,
            )
        }

        private fun <E : Enum<E>> normalizeEnum(
            value: JsonElement,
            entries: List<E>,
            fallback: E,
            key: String,
            warnings: MutableList<String>,
        ): E {
            val raw = runCatching { value.jsonPrimitive.content.trim() }.getOrNull()
            if (raw.isNullOrEmpty()) {
                warnings.add("Invalid enum value for '$key'; defaulted to ${fallback.name}")
                return fallback
            }
            val match = entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            if (match == null) {
                warnings.add("Unknown enum value '$raw' for '$key'; defaulted to ${fallback.name}")
                return fallback
            }
            return match
        }
    }

    private object V2ToV3MigrationStep : MigrationStep {
        override val fromVersion: Int = 2
        override val toVersion: Int = 3

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(3)

            val existingFilters = root["filters"] as? JsonObject
            val filters = LinkedHashMap<String, JsonElement>(existingFilters ?: emptyMap())
            if ("budgetFractionOfPurse" !in filters) {
                filters["budgetFractionOfPurse"] = JsonPrimitive(0.20)
                migratedKeys.add("filters.budgetFractionOfPurse")
            }
            merged["filters"] = JsonObject(filters)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            if ("outbidRelistCooldownSec" !in orders) {
                orders["outbidRelistCooldownSec"] = JsonPrimitive(20L)
                migratedKeys.add("orders.outbidRelistCooldownSec")
            }
            if ("dailyBazaarLimitCoins" !in orders) {
                orders["dailyBazaarLimitCoins"] = JsonPrimitive(15_000_000_000.0)
                migratedKeys.add("orders.dailyBazaarLimitCoins")
            }
            merged["orders"] = JsonObject(orders)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v2->v3 (added purse budget fraction, outbid relist cooldown, Flip Order toggle, daily Bazaar limit)"),
            )
        }
    }

    private object V3ToV4MigrationStep : MigrationStep {
        override val fromVersion: Int = 3
        override val toVersion: Int = 4

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(4)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            if (orders.remove("useFlipOrderOnFullFill") != null) {
                migratedKeys.add("orders.useFlipOrderOnFullFill")
            }
            if ("maxRelistLossPercent" !in orders) {
                orders["maxRelistLossPercent"] = JsonPrimitive(5.0)
                migratedKeys.add("orders.maxRelistLossPercent")
            }
            if ("maxActiveOrdersPerItem" !in orders) {
                orders["maxActiveOrdersPerItem"] = JsonPrimitive(1)
                migratedKeys.add("orders.maxActiveOrdersPerItem")
            }
            if ("maxSingleItemPursePercent" !in orders) {
                orders["maxSingleItemPursePercent"] = JsonPrimitive(25.0)
                migratedKeys.add("orders.maxSingleItemPursePercent")
            }
            merged["orders"] = JsonObject(orders)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v3->v4 (disabled useFlipOrderOnFullFill for inventory-first selling; added stop-loss and single-item exposure caps)"),
            )
        }
    }

    private object V4ToV5MigrationStep : MigrationStep {
        override val fromVersion: Int = 4
        override val toVersion: Int = 5

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val warnings = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(5)

            val existingDs = root["dataSource"] as? JsonObject
            val ds = LinkedHashMap<String, JsonElement>(existingDs ?: emptyMap())
            val mode = runCatching { ds["marketSourceMode"]?.jsonPrimitive?.content?.trim() }.getOrNull()
            val token = runCatching { ds["coflnetSessionToken"]?.jsonPrimitive?.content?.trim() }.getOrNull().orEmpty()
            if (mode.equals(MarketSourceMode.COFLNET.name, ignoreCase = true) && token.isEmpty()) {
                ds["marketSourceMode"] = JsonPrimitive(MarketSourceMode.HYBRID.name)
                migratedKeys.add("dataSource.marketSourceMode")
                warnings.add("Migrated config schema v4->v5 (switched unauthenticated COFLNET -> HYBRID 15s Hypixel API w/ full order-book depth)")
            } else {
                warnings.add("Migrated config schema v4->v5 (Scoring Engine v2 & per-quote freshness-preserving HYBRID)")
            }
            merged["dataSource"] = JsonObject(ds)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = warnings,
            )
        }
    }

    private object V5ToV6MigrationStep : MigrationStep {
        override val fromVersion: Int = 5
        override val toVersion: Int = 6

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val changes = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(6)

            val existingGeneral = root["general"] as? JsonObject
            val general = LinkedHashMap<String, JsonElement>(existingGeneral ?: emptyMap())
            val prevFiwb = runCatching { general["fuckItWeBallMode"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() }.getOrNull()
            if (prevFiwb == true) {
                general["fuckItWeBallMode"] = JsonPrimitive(false)
                migratedKeys.add("general.fuckItWeBallMode")
                changes.add("disabled legacy fuckItWeBallMode")
            }
            merged["general"] = JsonObject(general)

            val existingDs = root["dataSource"] as? JsonObject
            val ds = LinkedHashMap<String, JsonElement>(existingDs ?: emptyMap())
            val prevAh = runCatching { ds["auctionApiEnabled"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() }.getOrNull()
            if (prevAh == true) {
                ds["auctionApiEnabled"] = JsonPrimitive(false)
                migratedKeys.add("dataSource.auctionApiEnabled")
                changes.add("disabled unused Auction House API polling")
            }
            merged["dataSource"] = JsonObject(ds)

            val existingFilters = root["filters"] as? JsonObject
            val filters = LinkedHashMap<String, JsonElement>(existingFilters ?: emptyMap())
            if ("minEstimatedTotalProfitCoins" !in filters) {
                filters["minEstimatedTotalProfitCoins"] = JsonPrimitive(0.0)
                migratedKeys.add("filters.minEstimatedTotalProfitCoins")
            }
            if ("pinnedItemScoreBoost" !in filters) {
                filters["pinnedItemScoreBoost"] = JsonPrimitive(1.5)
                migratedKeys.add("filters.pinnedItemScoreBoost")
            }
            merged["filters"] = JsonObject(filters)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            if ("backgroundRunAndUngrabMouse" !in orders) {
                orders["backgroundRunAndUngrabMouse"] = JsonPrimitive(true)
                migratedKeys.add("orders.backgroundRunAndUngrabMouse")
            }
            merged["orders"] = JsonObject(orders)

            val detail = if (changes.isNotEmpty()) changes.joinToString("; ") else "added background mouse ungrab and high-margin scoring settings"
            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v5->v6 ($detail)"),
            )
        }
    }

    private object V6ToV7MigrationStep : MigrationStep {
        override val fromVersion: Int = 6
        override val toVersion: Int = 7

        private val OLD_V6_PRESET_SPREADS = mapOf(
            "SAFE" to 4.0,
            "BALANCED" to 10.0,
            "HIGH_MARGIN" to 15.0,
            "HIGH_VOLUME" to 8.0,
        )

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val changes = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(7)

            val existingFilters = root["filters"] as? JsonObject
            val filters = LinkedHashMap<String, JsonElement>(existingFilters ?: emptyMap())
            val activePresetName = runCatching { filters["activePreset"]?.jsonPrimitive?.content?.trim()?.uppercase() }.getOrNull() ?: "BALANCED"
            val targetPresetSpread = FlipPresets.DEFAULT_BUILT_IN_PRESETS[activePresetName]?.maxSpreadRatio ?: 1.35
            val oldPresetSpread = OLD_V6_PRESET_SPREADS[activePresetName] ?: 10.0

            val prevSpread = runCatching { filters["maxSpreadRatio"]?.jsonPrimitive?.content?.toDoubleOrNull() }.getOrNull()
            if (prevSpread == null ||
                kotlin.math.abs(prevSpread - 10.0) < 1e-9 ||
                kotlin.math.abs(prevSpread - oldPresetSpread) < 1e-9
            ) {
                filters["maxSpreadRatio"] = JsonPrimitive(targetPresetSpread)
                migratedKeys.add("filters.maxSpreadRatio")
                changes.add("maxSpreadRatio ${prevSpread ?: 10.0}->$targetPresetSpread")
            }
            val prevExcludeManip = runCatching { filters["excludeManipulatedFlips"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() }.getOrNull()
            if (prevExcludeManip == null || prevExcludeManip == false) {
                filters["excludeManipulatedFlips"] = JsonPrimitive(true)
                migratedKeys.add("filters.excludeManipulatedFlips")
                changes.add("enabled excludeManipulatedFlips")
            }

            // Migrate any saved built-in presets that still match the old v6 default spread caps.
            val existingPresets = filters["presets"] as? JsonObject
            if (existingPresets != null) {
                val updatedPresets = LinkedHashMap<String, JsonElement>(existingPresets)
                var presetsUpdated = false
                for ((presetName, oldSpread) in OLD_V6_PRESET_SPREADS) {
                    val savedPreset = existingPresets[presetName] as? JsonObject ?: continue
                    val savedSpread = runCatching { savedPreset["maxSpreadRatio"]?.jsonPrimitive?.content?.toDoubleOrNull() }.getOrNull()
                    val newPreset = FlipPresets.DEFAULT_BUILT_IN_PRESETS[presetName] ?: continue
                    if (savedSpread != null && kotlin.math.abs(savedSpread - oldSpread) < 1e-9) {
                        val nextPresetObj = LinkedHashMap<String, JsonElement>(savedPreset)
                        nextPresetObj["minMarginCoins"] = JsonPrimitive(newPreset.minMarginCoins)
                        nextPresetObj["minMarginPercent"] = JsonPrimitive(newPreset.minMarginPercent)
                        nextPresetObj["minHourlyVolume"] = JsonPrimitive(newPreset.minHourlyVolume)
                        nextPresetObj["minEstimatedProfitPerHour"] = JsonPrimitive(newPreset.minEstimatedProfitPerHour)
                        nextPresetObj["estimatedFillShare"] = JsonPrimitive(newPreset.estimatedFillShare)
                        nextPresetObj["maxSpreadRatio"] = JsonPrimitive(newPreset.maxSpreadRatio)
                        nextPresetObj["excludeManipulatedFlips"] = JsonPrimitive(newPreset.excludeManipulatedFlips)
                        updatedPresets[presetName] = JsonObject(nextPresetObj)
                        presetsUpdated = true
                    }
                }
                if (presetsUpdated) {
                    filters["presets"] = JsonObject(updatedPresets)
                    migratedKeys.add("filters.presets")
                    changes.add("updated built-in presets")
                }
            }
            merged["filters"] = JsonObject(filters)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            val prevMaxOrders = runCatching { orders["maxActiveOrders"]?.jsonPrimitive?.content?.toIntOrNull() }.getOrNull()
            if (prevMaxOrders == null || prevMaxOrders == 14) {
                orders["maxActiveOrders"] = JsonPrimitive(8)
                migratedKeys.add("orders.maxActiveOrders")
                changes.add("maxActiveOrders 14->8")
            }
            val prevOutbidCooldown = runCatching { orders["outbidRelistCooldownSec"]?.jsonPrimitive?.content?.toLongOrNull() }.getOrNull()
            if (prevOutbidCooldown == null || prevOutbidCooldown == 20L) {
                orders["outbidRelistCooldownSec"] = JsonPrimitive(45L)
                migratedKeys.add("orders.outbidRelistCooldownSec")
                changes.add("outbidRelistCooldownSec 20s->45s")
            }
            merged["orders"] = JsonObject(orders)

            val detail = if (changes.isNotEmpty()) changes.joinToString("; ") else "recalibrated engine defaults"
            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v6->v7 ($detail)"),
            )
        }
    }

    private object V7ToV8MigrationStep : MigrationStep {
        override val fromVersion: Int = 7
        override val toVersion: Int = 8

        private val OLD_V7_PRESETS: Map<String, FilterPresetValues> = mapOf(
            "SAFE" to FilterPresetValues(
                minMarginCoins = 250.0,
                minMarginPercent = 1.5,
                minHourlyVolume = 80.0,
                minEstimatedProfitPerHour = 300_000.0,
                estimatedFillShare = 0.12,
                maxSpreadRatio = 1.25,
                excludeManipulatedFlips = true,
            ),
            "BALANCED" to FilterPresetValues(
                minMarginCoins = 100.0,
                minMarginPercent = 0.8,
                minHourlyVolume = 30.0,
                minEstimatedProfitPerHour = 250_000.0,
                estimatedFillShare = 0.15,
                maxSpreadRatio = 1.35,
                excludeManipulatedFlips = true,
            ),
            "HIGH_MARGIN" to FilterPresetValues(
                minMarginCoins = 500.0,
                minMarginPercent = 2.5,
                minHourlyVolume = 15.0,
                minEstimatedProfitPerHour = 300_000.0,
                estimatedFillShare = 0.12,
                maxSpreadRatio = 1.60,
                excludeManipulatedFlips = true,
            ),
            "HIGH_VOLUME" to FilterPresetValues(
                minMarginCoins = 50.0,
                minMarginPercent = 0.5,
                minHourlyVolume = 150.0,
                minEstimatedProfitPerHour = 250_000.0,
                estimatedFillShare = 0.20,
                maxSpreadRatio = 1.30,
                excludeManipulatedFlips = true,
            ),
        )

        private val OLD_V7_DEFAULT_FILTERS = FilterPresetValues(
            minMarginCoins = 100.0,
            minMarginPercent = 0.5,
            minHourlyVolume = 5.0,
            minEstimatedProfitPerHour = 100_000.0,
            estimatedFillShare = 0.15,
            maxSpreadRatio = 1.35,
            excludeManipulatedFlips = true,
            maxActiveOrders = 8,
            outbidRelistCooldownSec = 45L,
            budgetFractionOfPurse = 0.20,
            flipStyle = com.bazaarflipper.config.FlipStyle.ACTIVE,
        )

        private fun matchesFilterPresetValues(obj: Map<String, JsonElement>, expected: FilterPresetValues, allowMissingDefaults: Boolean = false): Boolean {
            fun num(key: String, defaultVal: Double): Double? {
                val el = obj[key] ?: return if (allowMissingDefaults) defaultVal else null
                return runCatching { el.jsonPrimitive.content.toDoubleOrNull() }.getOrNull()
            }
            fun boolVal(key: String, defaultVal: Boolean): Boolean? {
                val el = obj[key] ?: return if (allowMissingDefaults) defaultVal else null
                return runCatching { el.jsonPrimitive.content.toBooleanStrictOrNull() }.getOrNull()
            }
            fun close(a: Double?, b: Double): Boolean = a != null && kotlin.math.abs(a - b) < 1e-6
            return close(num("minMarginCoins", expected.minMarginCoins), expected.minMarginCoins) &&
                close(num("minMarginPercent", expected.minMarginPercent), expected.minMarginPercent) &&
                close(num("minHourlyVolume", expected.minHourlyVolume), expected.minHourlyVolume) &&
                close(num("minEstimatedProfitPerHour", expected.minEstimatedProfitPerHour), expected.minEstimatedProfitPerHour) &&
                close(num("estimatedFillShare", expected.estimatedFillShare), expected.estimatedFillShare) &&
                close(num("maxSpreadRatio", expected.maxSpreadRatio), expected.maxSpreadRatio) &&
                boolVal("excludeManipulatedFlips", expected.excludeManipulatedFlips) == expected.excludeManipulatedFlips
        }

        private fun safeFlipSpeedForDelay(savedDelayMs: Long): FlipSpeed {
            // Pick the fastest FlipSpeed whose actionDelayMs is at least savedDelayMs (never faster than before).
            return FlipSpeed.entries
                .sortedBy { it.actionDelayMs }
                .firstOrNull { it.actionDelayMs >= savedDelayMs }
                ?: FlipSpeed.LEGIT
        }

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val droppedKeys = ArrayList<String>()
            val changes = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(8)

            // General: migrate showAdvancedSettings -> developerMode and drop removed dead fields
            val existingGeneral = root["general"] as? JsonObject
            val general = LinkedHashMap<String, JsonElement>(existingGeneral ?: emptyMap())
            val prevFiwb = runCatching { general["fuckItWeBallMode"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() }.getOrNull() == true
            val prevShowAdv = general.remove("showAdvancedSettings")
            var developerModeEnabled = if (prevShowAdv != null) {
                val enabled = runCatching { prevShowAdv.jsonPrimitive.content.toBooleanStrictOrNull() }.getOrNull() ?: false
                if ("developerMode" !in general) {
                    general["developerMode"] = JsonPrimitive(enabled)
                    migratedKeys.add("general.developerMode")
                    changes.add("showAdvancedSettings->developerMode=$enabled")
                }
                droppedKeys.add("general.showAdvancedSettings")
                enabled
            } else {
                runCatching { general["developerMode"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() }.getOrNull() ?: false
            }

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            val savedDelayMs = runCatching { orders["actionDelayMs"]?.jsonPrimitive?.content?.toLongOrNull() }.getOrNull()
            val rawSpeed = runCatching { general["flipSpeed"]?.jsonPrimitive?.content?.trim() }.getOrNull()
            val currentSpeed = FlipSpeed.entries.firstOrNull { it.name.equals(rawSpeed, ignoreCase = true) } ?: FlipSpeed.NORMAL

            // Finding #3 (items 1 & 6): Never silently speed up an upgraded user's click delay!
            if (!prevFiwb && !developerModeEnabled && savedDelayMs != null) {
                if (savedDelayMs > FlipSpeed.LEGIT.actionDelayMs) {
                    // Saved delay is slower than LEGIT (540ms): keep Developer Mode on so exact delay is preserved!
                    general["developerMode"] = JsonPrimitive(true)
                    developerModeEnabled = true
                    migratedKeys.add("general.developerMode")
                    if (currentSpeed != FlipSpeed.LEGIT) {
                        general["flipSpeed"] = JsonPrimitive(FlipSpeed.LEGIT.name)
                        migratedKeys.add("general.flipSpeed")
                    }
                    changes.add("enabled developerMode to preserve custom ${savedDelayMs}ms actionDelayMs")
                } else if (currentSpeed.actionDelayMs < savedDelayMs) {
                    val safeSpeed = safeFlipSpeedForDelay(savedDelayMs)
                    general["flipSpeed"] = JsonPrimitive(safeSpeed.name)
                    migratedKeys.add("general.flipSpeed")
                    changes.add("flipSpeed ${currentSpeed.name}->${safeSpeed.name} (${safeSpeed.actionDelayMs}ms for saved ${savedDelayMs}ms delay)")
                }
            } else if (prevFiwb && developerModeEnabled && (savedDelayMs == null || savedDelayMs < currentSpeed.actionDelayMs)) {
                // Rare FIWB + Developer Mode user with LEGIT/NORMAL speed: carry over effective FIWB speed into actionDelayMs.
                orders["actionDelayMs"] = JsonPrimitive(currentSpeed.actionDelayMs)
                migratedKeys.add("orders.actionDelayMs")
                changes.add("actionDelayMs->${currentSpeed.actionDelayMs}ms (from FIWB ${currentSpeed.name})")
            }

            for (dead in listOf("fuckItWeBallMode", "onboardingCompleted", "activeProfileName")) {
                if (general.remove(dead) != null) droppedKeys.add("general.$dead")
            }

            // Filters: drop unwired fields, refresh unmodified v7 built-in presets, and keep activePreset truthful
            val existingFilters = root["filters"] as? JsonObject
            if (existingFilters != null) {
                val filters = LinkedHashMap<String, JsonElement>(existingFilters)
                for (dead in listOf("sortMode", "excludedCategories", "watchlist")) {
                    if (filters.remove(dead) != null) droppedKeys.add("filters.$dead")
                }
                val existingPresets = filters["presets"] as? JsonObject
                if (existingPresets != null) {
                    val updatedPresets = LinkedHashMap<String, JsonElement>(existingPresets)
                    var presetsMigrated = false
                    for ((presetName, def) in FlipPresets.DEFAULT_BUILT_IN_PRESETS) {
                        val saved = existingPresets[presetName] as? JsonObject ?: continue
                        val oldV7 = OLD_V7_PRESETS[presetName]
                        if (oldV7 != null && matchesFilterPresetValues(saved, oldV7)) {
                            updatedPresets[presetName] = buildJsonObject {
                                put("minMarginCoins", def.minMarginCoins)
                                put("minMarginPercent", def.minMarginPercent)
                                put("minHourlyVolume", def.minHourlyVolume)
                                put("minEstimatedProfitPerHour", def.minEstimatedProfitPerHour)
                                put("estimatedFillShare", def.estimatedFillShare)
                                put("maxSpreadRatio", def.maxSpreadRatio)
                                put("excludeManipulatedFlips", def.excludeManipulatedFlips)
                                put("maxActiveOrders", def.maxActiveOrders)
                                put("outbidRelistCooldownSec", def.outbidRelistCooldownSec)
                                put("budgetFractionOfPurse", def.budgetFractionOfPurse)
                                put("flipStyle", def.flipStyle.name)
                            }
                            presetsMigrated = true
                        } else if ("maxActiveOrders" !in saved) {
                            val nextObj = LinkedHashMap<String, JsonElement>(saved)
                            nextObj["maxActiveOrders"] = JsonPrimitive(def.maxActiveOrders)
                            nextObj["outbidRelistCooldownSec"] = JsonPrimitive(def.outbidRelistCooldownSec)
                            nextObj["budgetFractionOfPurse"] = JsonPrimitive(def.budgetFractionOfPurse)
                            nextObj["flipStyle"] = JsonPrimitive(def.flipStyle.name)
                            updatedPresets[presetName] = JsonObject(nextObj)
                            presetsMigrated = true
                        }
                    }
                    if (presetsMigrated) {
                        filters["presets"] = JsonObject(updatedPresets)
                        migratedKeys.add("filters.presets")
                        changes.add("updated built-in presets to v8")
                    }
                }

                // Re-review item #2: keep live filters & activePreset truthful on upgrade
                val activePresetName = runCatching { filters["activePreset"]?.jsonPrimitive?.content?.trim()?.uppercase() }.getOrNull() ?: "BALANCED"
                val newPresetDef = FlipPresets.DEFAULT_BUILT_IN_PRESETS[activePresetName]
                val oldPresetDef = OLD_V7_PRESETS[activePresetName]
                if (newPresetDef != null && oldPresetDef != null) {
                    val liveMatchesOldPreset = matchesFilterPresetValues(filters, oldPresetDef, allowMissingDefaults = true)
                    val liveMatchesOldDefaults = activePresetName == "BALANCED" &&
                        matchesFilterPresetValues(filters, OLD_V7_DEFAULT_FILTERS, allowMissingDefaults = true)
                    val liveAlreadyMatchesNew = matchesFilterPresetValues(filters, newPresetDef, allowMissingDefaults = true)
                    val savedMaxOrders = runCatching { orders["maxActiveOrders"]?.jsonPrimitive?.content?.toIntOrNull() }.getOrNull()
                    val savedCooldown = runCatching { orders["outbidRelistCooldownSec"]?.jsonPrimitive?.content?.toLongOrNull() }.getOrNull()
                    val savedBudgetFrac = runCatching { filters["budgetFractionOfPurse"]?.jsonPrimitive?.content?.toDoubleOrNull() }.getOrNull()
                    val savedFlipStyle = runCatching { general["flipStyle"]?.jsonPrimitive?.content?.trim()?.uppercase() }.getOrNull()
                    val defaultOrderSettingsUntouched =
                        (savedMaxOrders == null || savedMaxOrders == 8 || savedMaxOrders == newPresetDef.maxActiveOrders) &&
                            (savedCooldown == null || savedCooldown == 45L || savedCooldown == newPresetDef.outbidRelistCooldownSec) &&
                            (savedBudgetFrac == null || kotlin.math.abs(savedBudgetFrac - 0.20) < 1e-6 || kotlin.math.abs(savedBudgetFrac - newPresetDef.budgetFractionOfPurse) < 1e-6) &&
                            (savedFlipStyle == null || savedFlipStyle == newPresetDef.flipStyle.name)

                    if ((liveMatchesOldPreset || liveMatchesOldDefaults) && defaultOrderSettingsUntouched) {
                        filters["minMarginCoins"] = JsonPrimitive(newPresetDef.minMarginCoins)
                        filters["minMarginPercent"] = JsonPrimitive(newPresetDef.minMarginPercent)
                        filters["minHourlyVolume"] = JsonPrimitive(newPresetDef.minHourlyVolume)
                        filters["minEstimatedProfitPerHour"] = JsonPrimitive(newPresetDef.minEstimatedProfitPerHour)
                        filters["estimatedFillShare"] = JsonPrimitive(newPresetDef.estimatedFillShare)
                        filters["maxSpreadRatio"] = JsonPrimitive(newPresetDef.maxSpreadRatio)
                        filters["excludeManipulatedFlips"] = JsonPrimitive(newPresetDef.excludeManipulatedFlips)
                        filters["budgetFractionOfPurse"] = JsonPrimitive(newPresetDef.budgetFractionOfPurse)
                        orders["maxActiveOrders"] = JsonPrimitive(newPresetDef.maxActiveOrders)
                        orders["outbidRelistCooldownSec"] = JsonPrimitive(newPresetDef.outbidRelistCooldownSec)
                        general["flipStyle"] = JsonPrimitive(newPresetDef.flipStyle.name)
                        migratedKeys.add("filters.activePreset")
                        changes.add("synced live $activePresetName settings to v8")
                    } else if (!liveAlreadyMatchesNew || !defaultOrderSettingsUntouched) {
                        filters["activePreset"] = JsonPrimitive("CUSTOM")
                        migratedKeys.add("filters.activePreset")
                        changes.add("marked custom filter config as CUSTOM preset")
                    }
                }
                merged["filters"] = JsonObject(filters)
            }

            merged["general"] = JsonObject(general)
            if (orders.isNotEmpty()) {
                merged["orders"] = JsonObject(orders)
            }

            // DataSource: drop removed Auction House fields (keep Coflnet intact)
            val existingDs = root["dataSource"] as? JsonObject
            if (existingDs != null) {
                val ds = LinkedHashMap<String, JsonElement>(existingDs)
                for (dead in listOf("auctionApiEnabled", "auctionApiPollIntervalSec", "auctionMaxPagesPerPoll")) {
                    if (ds.remove(dead) != null) droppedKeys.add("dataSource.$dead")
                }
                merged["dataSource"] = JsonObject(ds)
            }

            // HUD: drop removed unwired elements/flags
            val existingHud = root["hud"] as? JsonObject
            if (existingHud != null) {
                val hud = LinkedHashMap<String, JsonElement>(existingHud)
                for (dead in listOf("hideOutsideSkyBlock", "watchlist", "miniGraph")) {
                    if (hud.remove(dead) != null) droppedKeys.add("hud.$dead")
                }
                merged["hud"] = JsonObject(hud)
            }

            // Appearance: drop unwired animationsEnabled
            val existingAppearance = root["appearance"] as? JsonObject
            if (existingAppearance != null) {
                val appearance = LinkedHashMap<String, JsonElement>(existingAppearance)
                if (appearance.remove("animationsEnabled") != null) droppedKeys.add("appearance.animationsEnabled")
                merged["appearance"] = JsonObject(appearance)
            }

            // Advanced: drop unwired profileAutoSwitch
            val existingAdv = root["advanced"] as? JsonObject
            if (existingAdv != null) {
                val adv = LinkedHashMap<String, JsonElement>(existingAdv)
                if (adv.remove("profileAutoSwitch") != null) droppedKeys.add("advanced.profileAutoSwitch")
                merged["advanced"] = JsonObject(adv)
            }

            // Top-level removed sections
            if (merged.remove("graphs") != null) droppedKeys.add("graphs")
            if (merged.remove("alerts") != null) droppedKeys.add("alerts")

            val detail = if (changes.isNotEmpty()) changes.joinToString("; ") else "simplified UX + Developer Mode"
            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                droppedKeys = droppedKeys,
                warnings = listOf("Migrated config schema v7->v8 ($detail)"),
            )
        }
    }

    private object V8ToV9MigrationStep : MigrationStep {
        override val fromVersion: Int = 8
        override val toVersion: Int = 9

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(9)

            val existingFilters = root["filters"] as? JsonObject
            val filters = LinkedHashMap<String, JsonElement>(existingFilters ?: emptyMap())
            for (key in listOf("excludeEssence", "excludeUnstackables", "excludeEnchantedBooks")) {
                if (key !in filters) {
                    filters[key] = JsonPrimitive(false)
                    migratedKeys.add("filters.$key")
                }
            }
            merged["filters"] = JsonObject(filters)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            if ("alertOnAutomationPause" !in orders) {
                orders["alertOnAutomationPause"] = JsonPrimitive(true)
                migratedKeys.add("orders.alertOnAutomationPause")
            }
            merged["orders"] = JsonObject(orders)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v8->v9 (added one-click Essence/Unstackable/Book exclusions & pause alerts)"),
            )
        }
    }

    private object V9ToV10MigrationStep : MigrationStep {
        override val fromVersion: Int = 9
        override val toVersion: Int = 10

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(10)

            // Mark quickSetupShown = true for existing upgraded users so veterans aren't nagged by the first-run banner.
            val existingGeneral = root["general"] as? JsonObject
            val general = LinkedHashMap<String, JsonElement>(existingGeneral ?: emptyMap())
            if ("quickSetupShown" !in general) {
                general["quickSetupShown"] = JsonPrimitive(true)
                migratedKeys.add("general.quickSetupShown")
            }
            merged["general"] = JsonObject(general)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            if ("humanizedPacingEnabled" !in orders) {
                orders["humanizedPacingEnabled"] = JsonPrimitive(true)
                migratedKeys.add("orders.humanizedPacingEnabled")
            }
            if ("naturalBreaksEnabled" !in orders) {
                orders["naturalBreaksEnabled"] = JsonPrimitive(false)
                migratedKeys.add("orders.naturalBreaksEnabled")
            }
            merged["orders"] = JsonObject(orders)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v9->v10 (added humanized pacing & optional natural AFK breaks)"),
            )
        }
    }

    private object V10ToV11MigrationStep : MigrationStep {
        override val fromVersion: Int = 10
        override val toVersion: Int = 11

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(11)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            if ("purseFloorReserveCoins" !in orders) {
                orders["purseFloorReserveCoins"] = JsonPrimitive(0.0)
                migratedKeys.add("orders.purseFloorReserveCoins")
            }
            merged["orders"] = JsonObject(orders)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v10->v11 (added Purse Floor Reserve)"),
            )
        }
    }

    private object V11ToV12MigrationStep : MigrationStep {
        override val fromVersion: Int = 11
        override val toVersion: Int = 12

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(12)

            val existingFilters = root["filters"] as? JsonObject
            val filters = LinkedHashMap<String, JsonElement>(existingFilters ?: emptyMap())
            if ("spikeRejectionEnabled" !in filters) {
                filters["spikeRejectionEnabled"] = JsonPrimitive(true)
                migratedKeys.add("filters.spikeRejectionEnabled")
            }
            if ("maxSpikeAbove7dMedianPercent" !in filters) {
                filters["maxSpikeAbove7dMedianPercent"] = JsonPrimitive(20.0)
                migratedKeys.add("filters.maxSpikeAbove7dMedianPercent")
            }
            merged["filters"] = JsonObject(filters)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            if ("dynamicSlotScalingEnabled" !in orders) {
                orders["dynamicSlotScalingEnabled"] = JsonPrimitive(false)
                migratedKeys.add("orders.dynamicSlotScalingEnabled")
            }
            if ("earlyPartialBuyHarvestEnabled" !in orders) {
                orders["earlyPartialBuyHarvestEnabled"] = JsonPrimitive(false)
                migratedKeys.add("orders.earlyPartialBuyHarvestEnabled")
            }
            if ("partialHarvestMinCoins" !in orders) {
                orders["partialHarvestMinCoins"] = JsonPrimitive(2_000_000.0)
                migratedKeys.add("orders.partialHarvestMinCoins")
            }
            if ("timedStopLossEscapeMinutes" !in orders) {
                orders["timedStopLossEscapeMinutes"] = JsonPrimitive(0)
                migratedKeys.add("orders.timedStopLossEscapeMinutes")
            }
            if ("maxSessionStopLossCoins" !in orders) {
                orders["maxSessionStopLossCoins"] = JsonPrimitive(5_000_000.0)
                migratedKeys.add("orders.maxSessionStopLossCoins")
            }
            merged["orders"] = JsonObject(orders)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v11->v12 (added Auto-Scale Order Slots, Partial BUY Harvesting, Timed Stop-Loss Escape, and 7d Spike Rejection)"),
            )
        }
    }

    private object V12ToV13MigrationStep : MigrationStep {
        override val fromVersion: Int = 12
        override val toVersion: Int = 13

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(13)

            val existingGeneral = root["general"] as? JsonObject
            val general = LinkedHashMap<String, JsonElement>(existingGeneral ?: emptyMap())
            if ("updateCheckEnabled" !in general) {
                general["updateCheckEnabled"] = JsonPrimitive(true)
                migratedKeys.add("general.updateCheckEnabled")
            }
            merged["general"] = JsonObject(general)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            if ("sessionAutoUnwindMinutes" !in orders) {
                orders["sessionAutoUnwindMinutes"] = JsonPrimitive(0)
                migratedKeys.add("orders.sessionAutoUnwindMinutes")
            }
            if ("sessionProfitTargetCoins" !in orders) {
                orders["sessionProfitTargetCoins"] = JsonPrimitive(0.0)
                migratedKeys.add("orders.sessionProfitTargetCoins")
            }
            if ("sessionDailyLimitStopPercent" !in orders) {
                orders["sessionDailyLimitStopPercent"] = JsonPrimitive(0.0)
                migratedKeys.add("orders.sessionDailyLimitStopPercent")
            }
            if ("autoRecoveryEnabled" !in orders) {
                orders["autoRecoveryEnabled"] = JsonPrimitive(false)
                migratedKeys.add("orders.autoRecoveryEnabled")
            }
            if ("autoRecoveryDelaySec" !in orders) {
                orders["autoRecoveryDelaySec"] = JsonPrimitive(45)
                migratedKeys.add("orders.autoRecoveryDelaySec")
            }
            if ("autoRecoveryMaxRetries" !in orders) {
                orders["autoRecoveryMaxRetries"] = JsonPrimitive(3)
                migratedKeys.add("orders.autoRecoveryMaxRetries")
            }
            if ("discordWebhookAlertsEnabled" !in orders) {
                orders["discordWebhookAlertsEnabled"] = JsonPrimitive(false)
                migratedKeys.add("orders.discordWebhookAlertsEnabled")
            }
            if ("discordHourlySummaryEnabled" !in orders) {
                orders["discordHourlySummaryEnabled"] = JsonPrimitive(false)
                migratedKeys.add("orders.discordHourlySummaryEnabled")
            }
            merged["orders"] = JsonObject(orders)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v12->v13 (added Session Auto-Unwind, Hub-Kick Auto-Recovery, Discord Webhook toggles, and Startup Update Check)"),
            )
        }
    }

    private object V13ToV14MigrationStep : MigrationStep {
        override val fromVersion: Int = 13
        override val toVersion: Int = 14

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(14)

            val existingHud = root["hud"] as? JsonObject
            val hud = LinkedHashMap<String, JsonElement>(existingHud ?: emptyMap())
            if ("showProfitSparkline" !in hud) {
                hud["showProfitSparkline"] = JsonPrimitive(true)
                migratedKeys.add("hud.showProfitSparkline")
            }
            merged["hud"] = JsonObject(hud)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v13->v14 (added HUD Profit Sparkline toggle)"),
            )
        }
    }

    private object V14ToV15MigrationStep : MigrationStep {
        override val fromVersion: Int = 14
        override val toVersion: Int = 15

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(15)

            val existingFilters = root["filters"] as? JsonObject
            val filters = LinkedHashMap<String, JsonElement>(existingFilters ?: emptyMap())
            if ("excludeShards" !in filters) {
                filters["excludeShards"] = JsonPrimitive(true)
                migratedKeys.add("filters.excludeShards")
            }
            merged["filters"] = JsonObject(filters)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v14->v15 (added Exclude Shards filter toggle)"),
            )
        }
    }

    private object V15ToV16MigrationStep : MigrationStep {
        override val fromVersion: Int = 15
        override val toVersion: Int = 16

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(16)

            val existingOrders = root["orders"] as? JsonObject
            val orders = LinkedHashMap<String, JsonElement>(existingOrders ?: emptyMap())
            val prevEnabled = (orders["autoRecoveryEnabled"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
            if (prevEnabled != true) {
                orders["autoRecoveryEnabled"] = JsonPrimitive(true)
                migratedKeys.add("orders.autoRecoveryEnabled")
            }
            merged["orders"] = JsonObject(orders)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v15->v16 (enabled Auto-Recovery by default for server reboots and hub kicks)"),
            )
        }
    }

    private object V16ToV17MigrationStep : MigrationStep {
        override val fromVersion: Int = 16
        override val toVersion: Int = 17

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(17)

            val existingHud = root["hud"] as? JsonObject
            val hud = LinkedHashMap<String, JsonElement>(existingHud ?: emptyMap())
            val prevHideWhenIdle = (hud["hideWhenIdle"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
            if (prevHideWhenIdle != true) {
                hud["hideWhenIdle"] = JsonPrimitive(true)
                migratedKeys.add("hud.hideWhenIdle")
            }
            merged["hud"] = JsonObject(hud)

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v16->v17 (enabled Hide HUD When Idle by default; profit & order trackers stay visible while flipping and during No-Render)"),
            )
        }
    }

    private object V17ToV18MigrationStep : MigrationStep {
        override val fromVersion: Int = 17
        override val toVersion: Int = 18

        override fun migrate(root: JsonObject): MigrationStepResult {
            val migratedKeys = ArrayList<String>()
            val merged = LinkedHashMap<String, JsonElement>(root)
            merged["schemaVersion"] = JsonPrimitive(18)

            val existingFilters = root["filters"] as? JsonObject
            if (existingFilters != null) {
                val filters = LinkedHashMap<String, JsonElement>(existingFilters)
                val existingPresets = existingFilters["presets"] as? JsonObject
                if (existingPresets != null) {
                    val presets = LinkedHashMap<String, JsonElement>(existingPresets)
                    val lp = existingPresets["LARGE_PURSE"] as? JsonObject
                    if (lp != null) {
                        val oldProfitHr = (lp["minEstimatedProfitPerHour"] as? JsonPrimitive)?.content?.toDoubleOrNull()
                        if (oldProfitHr != null && kotlin.math.abs(oldProfitHr - 1_000_000.0) < 1e-6) {
                            val updatedLp = LinkedHashMap<String, JsonElement>(lp)
                            updatedLp["minEstimatedProfitPerHour"] = JsonPrimitive(500_000.0)
                            presets["LARGE_PURSE"] = JsonObject(updatedLp)
                            filters["presets"] = JsonObject(presets)
                            migratedKeys.add("filters.presets.LARGE_PURSE.minEstimatedProfitPerHour")
                        }
                    }
                }
                val activePreset = (existingFilters["activePreset"] as? JsonPrimitive)?.content
                val liveProfitHr = (existingFilters["minEstimatedProfitPerHour"] as? JsonPrimitive)?.content?.toDoubleOrNull()
                if (activePreset == "LARGE_PURSE" && liveProfitHr != null && kotlin.math.abs(liveProfitHr - 1_000_000.0) < 1e-6) {
                    filters["minEstimatedProfitPerHour"] = JsonPrimitive(500_000.0)
                    migratedKeys.add("filters.minEstimatedProfitPerHour")
                }
                merged["filters"] = JsonObject(filters)
            }

            return MigrationStepResult(
                json = JsonObject(merged),
                migratedKeys = migratedKeys,
                warnings = listOf("Migrated config schema v17->v18 (relaxed default LARGE_PURSE minEstimatedProfitPerHour 1M->500k to prevent candidate starvation)"),
            )
        }
    }

    val parser: Json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }
}
