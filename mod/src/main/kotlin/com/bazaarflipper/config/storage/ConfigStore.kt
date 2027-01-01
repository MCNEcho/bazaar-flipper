package com.bazaarflipper.config.storage

import com.bazaarflipper.config.model.AppConfig
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class ConfigStore(
    val path: Path,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
) : Closeable {
    companion object {
        const val MOD_CONFIG_DIR = "bazaar_flipper"
        const val CONFIG_FILE_NAME = "config.json"
        const val DEFAULT_DEBOUNCE_MS = 250L

        private val logger = LoggerFactory.getLogger("bazaar_flipper")

        val jsonCodec: Json = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
            isLenient = false
        }

        fun defaultPath(configDir: Path): Path =
            configDir.resolve(MOD_CONFIG_DIR).resolve(CONFIG_FILE_NAME)

        fun encode(config: AppConfig): String =
            jsonCodec.encodeToString(config) + "\n"

        fun decodeResilient(rawJson: String, sourceLabel: String = "config.json"): Pair<AppConfig, List<String>> {
            val warnings = ArrayList<String>()
            if (rawJson.isBlank()) {
                warnings.add("Config $sourceLabel is blank; loaded defaults")
                return AppConfig() to warnings
            }

            val element = try {
                jsonCodec.parseToJsonElement(rawJson)
            } catch (ex: SerializationException) {
                throw IllegalArgumentException("Malformed JSON in $sourceLabel: ${ex.message}", ex)
            } catch (ex: IllegalArgumentException) {
                throw IllegalArgumentException("Malformed JSON in $sourceLabel: ${ex.message}", ex)
            }

            if (element !is JsonObject) {
                throw IllegalArgumentException("Config $sourceLabel root must be a JSON object")
            }

            val migration = LegacyConfigMigrator.migrateIfNeeded(element)
            warnings.addAll(migration.report.warnings)
            return decodeObjectResilient(migration.json, warnings)
        }

        private fun decodeObjectResilient(
            incoming: JsonObject,
            warnings: MutableList<String>,
        ): Pair<AppConfig, List<String>> {
            // Fast path: full decode succeeds with zero field errors.
            try {
                val decoded = jsonCodec.decodeFromJsonElement<AppConfig>(incoming)
                val validated = decoded.validated()
                warnings.addAll(validated.fixes)
                return validated.config to warnings
            } catch (_: SerializationException) {
                // Fall back to leaf-by-leaf recovery so only bad-typed fields reset.
            } catch (_: IllegalArgumentException) {
                // Same recovery path.
            }

            val defaultsObj = jsonCodec.encodeToJsonElement(AppConfig()).jsonObject
            val repaired = repairObject("", defaultsObj, incoming, warnings)
            val decoded = try {
                jsonCodec.decodeFromJsonElement<AppConfig>(repaired)
            } catch (ex: Exception) {
                warnings.add("Unexpected config recovery fallback: ${ex.message}")
                AppConfig()
            }
            val validated = decoded.validated()
            warnings.addAll(validated.fixes)
            return validated.config to warnings
        }

        private fun repairObject(
            prefix: String,
            defaultObj: JsonObject,
            incomingObj: JsonObject,
            warnings: MutableList<String>,
        ): JsonObject {
            val merged = LinkedHashMap<String, JsonElement>(defaultObj)
            for ((key, incomingVal) in incomingObj.entries) {
                if (key !in defaultObj) {
                    // Ignore unknown keys cleanly.
                    continue
                }
                val defaultVal = defaultObj.getValue(key)
                val fieldPath = if (prefix.isEmpty()) key else "$prefix.$key"

                if (incomingVal is JsonNull) {
                    warnings.add("Field '$fieldPath' was null; reset to default")
                    continue
                }

                if (defaultVal is JsonObject && incomingVal is JsonObject) {
                    merged[key] = repairObject(fieldPath, defaultVal, incomingVal, warnings)
                    continue
                }

                val trial = LinkedHashMap(merged)
                trial[key] = incomingVal
                val canDecode = try {
                    val candidateRoot = if (prefix.isEmpty()) {
                        JsonObject(trial)
                    } else {
                        buildTrialRoot(prefix, JsonObject(trial))
                    }
                    jsonCodec.decodeFromJsonElement<AppConfig>(candidateRoot)
                    true
                } catch (_: Exception) {
                    false
                }

                if (canDecode) {
                    merged[key] = incomingVal
                } else {
                    warnings.add("Field '$fieldPath' had invalid value $incomingVal; reset to default")
                    merged[key] = defaultVal
                }
            }
            return JsonObject(merged)
        }

        private fun buildTrialRoot(path: String, leafObj: JsonObject): JsonObject {
            val parts = path.split('.')
            var current: JsonElement = leafObj
            val rootDefaults = jsonCodec.encodeToJsonElement(AppConfig()).jsonObject
            for (i in parts.indices.reversed()) {
                val parentDefaults = if (i == 0) {
                    rootDefaults
                } else {
                    var cursor: JsonObject = rootDefaults
                    for (j in 0 until i) {
                        cursor = cursor[parts[j]] as? JsonObject ?: JsonObject(emptyMap())
                    }
                    cursor
                }
                val copy = LinkedHashMap<String, JsonElement>(parentDefaults)
                copy[parts[i]] = current
                current = JsonObject(copy)
            }
            return current as JsonObject
        }
    }

    private val writeLock = Any()
    private val dirty = AtomicBoolean(false)
    private val pendingNotice = AtomicReference<String?>(null)
    private val schedulerLock = Any()

    @Volatile
    private var scheduler: ScheduledExecutorService? = null

    @Volatile
    private var pendingFuture: ScheduledFuture<*>? = null

    @Volatile
    var current: AppConfig = AppConfig()
        private set

    @Volatile
    var lastWarnings: List<String> = emptyList()
        private set

    @Volatile
    var lastMigrationReport: MigrationReport? = null
        private set

    fun load(): AppConfig {
        if (!Files.exists(path)) {
            val defaults = AppConfig()
            current = defaults
            lastWarnings = emptyList()
            lastMigrationReport = null
            saveNow(defaults)
            return defaults
        }

        val rawJson = try {
            Files.readString(path, StandardCharsets.UTF_8)
        } catch (ex: IOException) {
            logger.warn("Failed to read config from {}; backing up and loading defaults", path, ex)
            val backup = backupCorruptFile()
            val defaults = AppConfig()
            current = defaults
            lastWarnings = listOf("Unreadable config backed up to ${backup?.fileName ?: "backup"}; loaded defaults")
            pendingNotice.set(lastWarnings.first())
            return defaults
        }

        return try {
            val parsed = jsonCodec.parseToJsonElement(rawJson)
            if (parsed !is JsonObject) {
                throw IllegalArgumentException("Config root must be a JSON object")
            }

            val migration = LegacyConfigMigrator.migrateIfNeeded(
                rawRoot = parsed,
                sourcePath = path,
                rawFileContent = rawJson,
            )
            lastMigrationReport = migration.report

            val warnings = ArrayList<String>(migration.report.warnings)
            val (decoded, decodeWarnings) = decodeObjectResilient(migration.json, warnings)
            current = decoded
            lastWarnings = decodeWarnings

            for (w in decodeWarnings) {
                logger.warn("[config] {}", w)
            }

            if (migration.migrated) {
                saveNow(decoded)
                val dropNote = if (migration.report.droppedKeys.isNotEmpty()) {
                    " Dropped unused: ${migration.report.droppedKeys.joinToString(", ")}."
                } else {
                    ""
                }
                val bakName = migration.report.backupPath?.fileName?.toString() ?: "config.json.v${migration.report.fromVersion}.bak"
                val summaryNote = migration.report.warnings.filter { it.isNotBlank() }.distinct().takeIf { it.isNotEmpty() }?.joinToString("; ")?.let { " $it." }.orEmpty()
                val notice = "Migrated config v${migration.report.fromVersion}->v${migration.report.toVersion} (backup: $bakName).$summaryNote$dropNote"
                pendingNotice.set(notice)
                logger.info("[config] {}", notice)
            } else if (decodeWarnings.isNotEmpty()) {
                val notice = "Config had ${decodeWarnings.size} repaired field(s); check logs."
                pendingNotice.set(notice)
            }
            decoded
        } catch (ex: Exception) {
            logger.warn("Corrupt config at {}; preserving as .bak and loading defaults", path, ex)
            val backup = backupCorruptFile()
            val defaults = AppConfig()
            current = defaults
            val bakName = backup?.fileName?.toString() ?: "${path.fileName}.bak"
            val notice = "Corrupt config backed up to $bakName; defaults loaded."
            lastWarnings = listOf(notice)
            pendingNotice.set(notice)
            saveNow(defaults)
            defaults
        }
    }

    fun update(transform: (AppConfig) -> AppConfig): AppConfig {
        val transformed = transform(current).validated()
        current = transformed.config
        if (transformed.fixes.isNotEmpty()) {
            lastWarnings = transformed.fixes
            for (fix in transformed.fixes) {
                logger.warn("[config] {}", fix)
            }
        }
        scheduleDebouncedSave()
        return current
    }

    fun saveNow(config: AppConfig = current) {
        val validated = config.validated()
        current = validated.config
        synchronized(schedulerLock) {
            pendingFuture?.cancel(false)
            pendingFuture = null
        }
        dirty.set(false)
        writeAtomic(validated.config)
    }

    /**
     * Applies [transform] onto the last persisted [current] snapshot and saves it atomically to disk
     * without flushing any unsaved preview draft held in [liveConfig]. Returns the transformed
     * [liveConfig] (validated) so callers can keep their in-memory preview synchronized.
     */
    fun persistMetadataOnCommitted(
        liveConfig: AppConfig,
        transform: (AppConfig) -> AppConfig,
    ): AppConfig {
        val persistedBase = current
        val updatedPersisted = transform(persistedBase).validated().config
        if (updatedPersisted != persistedBase) {
            saveNow(updatedPersisted)
        }
        return transform(liveConfig).validated().config
    }

    fun flushSave() {
        synchronized(schedulerLock) {
            pendingFuture?.cancel(false)
            pendingFuture = null
        }
        if (dirty.compareAndSet(true, false)) {
            writeAtomic(current)
        }
    }

    fun consumePendingNotice(): String? = pendingNotice.getAndSet(null)

    override fun close() {
        flushSave()
        synchronized(schedulerLock) {
            scheduler?.shutdown()
            scheduler?.awaitTermination(2L, TimeUnit.SECONDS)
            scheduler = null
        }
    }

    private fun scheduleDebouncedSave() {
        dirty.set(true)
        synchronized(schedulerLock) {
            val exec = scheduler ?: Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "bzflip-config-store").apply { isDaemon = true }
            }.also { scheduler = it }
            pendingFuture?.cancel(false)
            val snapshot = current
            pendingFuture = exec.schedule(
                {
                    if (dirty.compareAndSet(true, false)) {
                        writeAtomic(snapshot)
                    }
                },
                debounceMs.coerceAtLeast(0L),
                TimeUnit.MILLISECONDS,
            )
        }
    }

    private fun writeAtomic(config: AppConfig) {
        synchronized(writeLock) {
            try {
                path.parent?.let { Files.createDirectories(it) }
                val tmp = path.resolveSibling("${path.fileName}.tmp")
                Files.writeString(tmp, encode(config), StandardCharsets.UTF_8)
                try {
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING)
                }
            } catch (ex: IOException) {
                logger.error("Failed to atomically save config to {}", path, ex)
            }
        }
    }

    private fun backupCorruptFile(): Path? {
        if (!Files.exists(path)) return null
        val backup = path.resolveSibling("${path.fileName}.bak")
        return try {
            Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING)
            backup
        } catch (ex: IOException) {
            logger.error("Failed to back up corrupt config {} to {}", path, backup, ex)
            null
        }
    }
}
