package com.bazaarflipper.telemetry

import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Instant

object ModTelemetry {
    private const val MAX_LOG_BYTES = 2L * 1024L * 1024L
    private const val LOG_FILE_NAME = "debug.log"
    private const val ROTATED_FILE_NAME = "debug.log.1"

    private val logger = LoggerFactory.getLogger("BazaarFlipper")
    private val fileLock = Any()

    @Volatile
    private var logFilePath: Path? = null

    @Volatile
    private var debugEnabledProvider: () -> Boolean = { false }

    fun init(configDir: Path, debugEnabledProvider: () -> Boolean) {
        this.logFilePath = configDir.resolve("bazaar_flipper").resolve(LOG_FILE_NAME)
        this.debugEnabledProvider = debugEnabledProvider
        info("telemetry", "Initialized telemetry log at ${this.logFilePath}")
    }

    fun info(category: String, message: String) {
        logger.info("[{}] {}", category, message)
        if (debugEnabledProvider()) {
            appendToFile("INFO", category, message, null)
        }
    }

    fun warn(category: String, message: String, error: Throwable? = null) {
        if (error != null) {
            logger.warn("[{}] {}", category, message, error)
        } else {
            logger.warn("[{}] {}", category, message)
        }
        if (debugEnabledProvider()) {
            appendToFile("WARN", category, message, error)
        }
    }

    fun error(category: String, message: String, error: Throwable? = null) {
        if (error != null) {
            logger.error("[{}] {}", category, message, error)
        } else {
            logger.error("[{}] {}", category, message)
        }
        if (debugEnabledProvider()) {
            appendToFile("ERROR", category, message, error)
        }
    }

    fun debug(category: String, message: String) {
        if (!debugEnabledProvider()) return
        logger.debug("[{}] {}", category, message)
        appendToFile("DEBUG", category, message, null)
    }

    private fun appendToFile(level: String, category: String, message: String, error: Throwable?) {
        val path = logFilePath ?: return
        val timestamp = Instant.now().toString()
        val line = buildString {
            append('[').append(timestamp).append("] [").append(level).append("] [").append(category).append("] ")
            append(message).append('\n')
            if (error != null) {
                append(error.javaClass.name).append(": ").append(error.message ?: "").append('\n')
            }
        }

        synchronized(fileLock) {
            try {
                path.parent?.let { Files.createDirectories(it) }
                if (Files.exists(path) && Files.size(path) >= MAX_LOG_BYTES) {
                    val rotated = path.parent.resolve(ROTATED_FILE_NAME)
                    Files.move(path, rotated, StandardCopyOption.REPLACE_EXISTING)
                }
                Files.writeString(
                    path,
                    line,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND,
                )
            } catch (_: IOException) {
                // Avoid recursive telemetry loops if disk write fails.
            }
        }
    }
}
