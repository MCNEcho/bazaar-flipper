package com.bazaarflipper.ui.theme

import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/**
 * Pure-Kotlin catalog and path-safety helpers for client UI typefaces:
 * - Built-in Minecraft fonts (`default`, `uniform`, `alt`, `illageralt`)
 * - User-supplied `.ttf` / `.otf` fonts under `config/bazaar_flipper/themes/fonts/`
 */
object ClientFontCatalog {
    const val DEFAULT_FONT_ID = "default"
    const val FILE_PREFIX = "file:"
    val SUPPORTED_EXTENSIONS: Set<String> = setOf("ttf", "otf")
    const val MAX_FONT_FILE_BYTES: Long = 25L * 1024L * 1024L
    private const val MAX_FILENAME_LENGTH: Int = 128

    data class BuiltInFont(
        val id: String,
        val displayName: String,
        val mcNamespacePath: String?,
    )

    val BUILT_IN: List<BuiltInFont> = listOf(
        BuiltInFont("default", "Minecraft Default", null),
        BuiltInFont("uniform", "Uniform Clean", "uniform"),
        BuiltInFont("alt", "Galactic (Enchanting)", "alt"),
        BuiltInFont("illageralt", "Illager Runes", "illageralt"),
    )

    private val builtInMap: Map<String, BuiltInFont> = BUILT_IN.associateBy { it.id }

    fun fontsDir(configDir: Path): Path = configDir.resolve("themes").resolve("fonts")

    fun builtInById(id: String): BuiltInFont? = builtInMap[id.lowercase(Locale.ROOT)]

    fun sanitizeFontFileName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_FILENAME_LENGTH) return ""
        if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..")) return ""
        if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return ""
        val dotIdx = trimmed.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx >= trimmed.lastIndex) return ""
        val ext = trimmed.substring(dotIdx + 1).lowercase(Locale.ROOT)
        if (ext !in SUPPORTED_EXTENSIONS) return ""
        return trimmed
    }

    /**
     * Validates a font identifier: built-in ID (`default`, `uniform`, `alt`, `illageralt`) or
     * `file:<safeFilename.ttf|otf>`. Returns [DEFAULT_FONT_ID] if blank or invalid.
     */
    fun sanitizeFontId(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return DEFAULT_FONT_ID
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower in builtInMap) return lower
        if (trimmed.startsWith(FILE_PREFIX, ignoreCase = true)) {
            val filePart = trimmed.substring(FILE_PREFIX.length)
            val cleanFile = sanitizeFontFileName(filePart)
            if (cleanFile.isNotEmpty()) return "$FILE_PREFIX$cleanFile"
        }
        return DEFAULT_FONT_ID
    }

    fun customFileName(fontId: String): String? {
        val clean = sanitizeFontId(fontId)
        return if (clean.startsWith(FILE_PREFIX)) clean.substring(FILE_PREFIX.length) else null
    }

    fun resolveSafeFontPath(fontsDir: Path, fileName: String): Path? {
        val clean = sanitizeFontFileName(fileName)
        if (clean.isEmpty()) return null
        val normalizedDir = fontsDir.toAbsolutePath().normalize()
        val resolved = normalizedDir.resolve(clean).normalize()
        if (resolved.parent != normalizedDir) return null
        if (!Files.isRegularFile(resolved) || !Files.isReadable(resolved)) return null
        val size = runCatching { Files.size(resolved) }.getOrDefault(-1L)
        if (size <= 0L || size > MAX_FONT_FILE_BYTES) return null
        return resolved
    }

    fun listFontFiles(fontsDir: Path): List<String> {
        if (!Files.isDirectory(fontsDir)) return emptyList()
        return runCatching {
            Files.list(fontsDir).use { stream ->
                stream
                    .filter { Files.isRegularFile(it) && Files.isReadable(it) }
                    .map { it.fileName.toString() }
                    .filter { name ->
                        val clean = sanitizeFontFileName(name)
                        if (clean.isEmpty()) return@filter false
                        val size = runCatching { Files.size(fontsDir.resolve(clean)) }.getOrDefault(-1L)
                        size in 1L..MAX_FONT_FILE_BYTES
                    }
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList()
            }
        }.getOrDefault(emptyList())
    }

    fun allOptionIds(fontsDir: Path): List<String> =
        BUILT_IN.map { it.id } + listFontFiles(fontsDir).map { "$FILE_PREFIX$it" }

    fun displayLabel(fontId: String): String {
        val clean = sanitizeFontId(fontId)
        builtInMap[clean]?.let { return it.displayName }
        val file = customFileName(clean) ?: return "Minecraft Default"
        return "Custom: ${file.substringBeforeLast('.')}"
    }
}
