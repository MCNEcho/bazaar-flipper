package com.bazaarflipper.client

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CapturedSlot(
    val slotIndex: Int,
    val containerSlot: Int,
    val inPlayerInventory: Boolean,
    val itemId: String,
    val count: Int,
    val displayName: String,
    val lore: List<String>,
)

data class ScreenCaptureDump(
    val capturedAtUtc: String,
    val label: String,
    val title: String,
    val screenClass: String,
    val containerId: Int,
    val totalSlots: Int,
    val containerSlotCount: Int,
    val slots: List<CapturedSlot>,
)

object ScreenCaptureCodec {
    const val DEFAULT_LABEL = "bazaar"
    const val DEFAULT_TITLE = "screen"
    const val MAX_LABEL_LENGTH = 48

    private val timestampFormatter: DateTimeFormatter = DateTimeFormatter
        .ofPattern("yyyyMMdd-HHmmss")
        .withZone(ZoneOffset.UTC)

    private val invalidSlugChars = Regex("[^a-z0-9_]+")
    private val trimEdgeSeparators = Regex("^[-_]+|[-_]+$")

    private val gson: Gson = GsonBuilder()
        .setPrettyPrinting()
        .disableHtmlEscaping()
        .create()

    fun sanitizeLabel(raw: String?): String = sanitizeSlug(raw, DEFAULT_LABEL)

    fun sanitizeTitle(raw: String?): String = sanitizeSlug(raw, DEFAULT_TITLE)

    fun buildSessionDirName(instant: Instant = Instant.now()): String =
        "session-${timestampFormatter.format(instant)}"

    fun buildOrderedFilename(sequenceNumber: Int, title: String?): String =
        "%03d-%s.json".format(Locale.ROOT, sequenceNumber, sanitizeTitle(title))

    fun toJson(dump: ScreenCaptureDump): String = gson.toJson(dump) + "\n"

    fun fromJson(json: String): ScreenCaptureDump =
        gson.fromJson(json, ScreenCaptureDump::class.java)

    fun writeToPath(outputPath: Path, dump: ScreenCaptureDump): Path {
        outputPath.parent?.let { Files.createDirectories(it) }
        Files.writeString(outputPath, toJson(dump), StandardCharsets.UTF_8)
        return outputPath
    }

    private fun sanitizeSlug(raw: String?, fallback: String): String {
        if (raw.isNullOrBlank()) {
            return fallback
        }
        val normalized = raw
            .trim()
            .lowercase(Locale.ROOT)
            .replace(invalidSlugChars, "-")
            .replace(trimEdgeSeparators, "")
            .take(MAX_LABEL_LENGTH)
            .replace(trimEdgeSeparators, "")
        return normalized.ifEmpty { fallback }
    }
}
