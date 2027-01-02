package com.bazaarflipper.ui.theme

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.telemetry.ModTelemetry
import com.mojang.blaze3d.font.GlyphProvider
import com.mojang.blaze3d.font.TrueTypeGlyphProvider
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GlyphSource
import net.minecraft.client.gui.font.FontOption
import net.minecraft.client.gui.font.FontSet
import net.minecraft.client.gui.font.GlyphStitcher
import net.minecraft.client.gui.font.glyphs.EffectGlyph
import net.minecraft.client.gui.font.providers.FreeTypeUtil
import net.minecraft.network.chat.FontDescription
import net.minecraft.resources.Identifier
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.util.freetype.FT_Face
import org.lwjgl.util.freetype.FreeType
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path

/**
 * Resolves the user's selected client UI font:
 * - Built-in Minecraft fonts (`default`, `uniform`, `alt`, `illageralt`) via [FontDescription.Resource]
 * - Custom `.ttf` / `.otf` files in `config/bazaar_flipper/themes/fonts/` loaded natively via
 *   Minecraft 26.3's [FreeTypeUtil] + [TrueTypeGlyphProvider] + [GlyphStitcher] + [FontSet].
 */
object ClientFontManager {
    private val CUSTOM_FONT_ATLAS_ID: Identifier = Identifier.fromNamespaceAndPath(
        BazaarFlipperClient.MOD_ID,
        "dynamic/custom_font",
    )

    private data class CacheKey(
        val fileName: String,
        val modifiedMs: Long,
        val fileSize: Long,
    )

    private var activeKey: CacheKey? = null
    private var failedKey: CacheKey? = null
    private var activeStitcher: GlyphStitcher? = null
    private var activeFontSet: FontSet? = null
    private var activeCustomFont: Font? = null
    private var lastErrorMessage: String? = null

    fun fontsDir(configDir: Path = BazaarFlipperClient.configDirPath()): Path =
        ClientFontCatalog.fontsDir(configDir)

    fun ensureFontsDir(configDir: Path = BazaarFlipperClient.configDirPath()): Path {
        val dir = fontsDir(configDir)
        try {
            Files.createDirectories(dir)
        } catch (_: Exception) {
            // Errors surface on list/load
        }
        return dir
    }

    fun lastError(): String? = lastErrorMessage

    fun invalidate() {
        releaseCustomFont()
        activeKey = null
        failedKey = null
        lastErrorMessage = null
    }

    fun releaseCustomFont() {
        activeCustomFont = null
        val fs = activeFontSet
        activeFontSet = null
        val stitcher = activeStitcher
        activeStitcher = null
        if (fs != null) {
            try {
                fs.close()
            } catch (_: Exception) {
                // Ignore if already closed
            }
        }
        if (stitcher != null) {
            try {
                stitcher.close()
            } catch (_: Exception) {
                // Ignore if GL context torn down
            }
        }
    }

    /**
     * Returns the built-in [FontDescription.Resource] when a non-default Minecraft built-in font
     * (`uniform`, `alt`, `illageralt`) is selected; returns null for `default` or custom `.ttf`/`.otf`.
     */
    fun activeBuiltInFontDescription(): FontDescription? {
        val fontId = ClientFontCatalog.sanitizeFontId(BazaarFlipperClient.appConfig.appearance.fontId)
        val builtIn = ClientFontCatalog.builtInById(fontId) ?: return null
        val nsPath = builtIn.mcNamespacePath ?: return null
        return FontDescription.Resource(Identifier.withDefaultNamespace(nsPath))
    }

    /**
     * Returns the custom TrueType [Font] if a valid `.ttf`/`.otf` font is active and loaded,
     * otherwise returns [fallbackFont]. Must be called on the Minecraft render thread.
     */
    fun resolveFont(
        fallbackFont: Font,
        configDir: Path = BazaarFlipperClient.configDirPath(),
    ): Font {
        val fontId = ClientFontCatalog.sanitizeFontId(BazaarFlipperClient.appConfig.appearance.fontId)
        val customFile = ClientFontCatalog.customFileName(fontId)
        if (customFile == null) {
            if (activeCustomFont != null || activeKey != null) {
                releaseCustomFont()
                activeKey = null
                failedKey = null
            }
            return fallbackFont
        }
        return ensureCustomFontLoaded(customFile, configDir) ?: fallbackFont
    }

    private fun ensureCustomFontLoaded(fileName: String, configDir: Path): Font? {
        val path = ClientFontCatalog.resolveSafeFontPath(fontsDir(configDir), fileName) ?: run {
            if (activeCustomFont != null) {
                releaseCustomFont()
                activeKey = null
            }
            lastErrorMessage = "Font file not found or >25 MB: $fileName"
            return null
        }
        val modifiedMs = runCatching { Files.getLastModifiedTime(path).toMillis() }.getOrDefault(0L)
        val fileSize = runCatching { Files.size(path) }.getOrDefault(0L)
        val key = CacheKey(fileName, modifiedMs, fileSize)

        if (activeKey == key && activeCustomFont != null) {
            return activeCustomFont
        }
        if (failedKey == key) {
            return null
        }

        releaseCustomFont()
        activeKey = null
        failedKey = null

        val bytes = try {
            Files.readAllBytes(path)
        } catch (ex: Exception) {
            failedKey = key
            lastErrorMessage = "Failed to read font: ${ex.message}"
            return null
        }

        var directBuf: ByteBuffer? = null
        var face: FT_Face? = null
        var provider: TrueTypeGlyphProvider? = null
        var stitcher: GlyphStitcher? = null
        var fontSet: FontSet? = null

        return try {
            directBuf = MemoryUtil.memAlloc(bytes.size)
            directBuf.put(bytes).flip()

            synchronized(FreeTypeUtil.LIBRARY_LOCK) {
                MemoryStack.stackPush().use { stack ->
                    val ptrBuf = stack.mallocPointer(1)
                    val err = FreeType.FT_New_Memory_Face(FreeTypeUtil.getLibrary(), directBuf, 0L, ptrBuf)
                    FreeTypeUtil.assertError(err, "Initializing custom font face '$fileName'")
                    face = FT_Face.create(ptrBuf.get())
                }
            }

            // TrueTypeGlyphProvider takes ownership of directBuf and face once constructed
            val ownedBuf = directBuf
            val ownedFace = face!!
            directBuf = null
            face = null
            provider = TrueTypeGlyphProvider(ownedBuf, ownedFace, 10.5f, 2.0f, 0.0f, 0.5f, "")

            stitcher = GlyphStitcher(Minecraft.getInstance().textureManager, CUSTOM_FONT_ATLAS_ID)
            fontSet = FontSet(stitcher)
            fontSet.reload(
                listOf(GlyphProvider.Conditional(provider, FontOption.Filter.ALWAYS_PASS)),
                emptySet(),
            )
            // FontSet now owns provider; clear local reference so catch won't double-close
            provider = null

            val capturedFontSet = fontSet
            val customFont = Font(
                object : Font.Provider {
                    override fun glyphs(description: FontDescription): GlyphSource = capturedFontSet.source(false)
                    override fun effect(): EffectGlyph = capturedFontSet.whiteGlyph()
                },
            )

            activeStitcher = stitcher
            activeFontSet = fontSet
            activeCustomFont = customFont
            activeKey = key
            lastErrorMessage = null
            ModTelemetry.info("theme-font", "Loaded custom font '$fileName'")
            customFont
        } catch (ex: Exception) {
            if (fontSet != null) {
                try { fontSet.close() } catch (_: Exception) {}
            } else if (provider != null) {
                try { provider.close() } catch (_: Exception) {}
            } else {
                if (face != null) {
                    synchronized(FreeTypeUtil.LIBRARY_LOCK) {
                        try { FreeType.FT_Done_Face(face!!) } catch (_: Exception) {}
                    }
                }
                if (directBuf != null) {
                    MemoryUtil.memFree(directBuf)
                }
            }
            if (stitcher != null && fontSet == null) {
                try { stitcher.close() } catch (_: Exception) {}
            }
            failedKey = key
            lastErrorMessage = "Font load failed: ${ex.message ?: ex.javaClass.simpleName}"
            ModTelemetry.warn("theme-font", "Failed to load custom font '$fileName': ${ex.message}")
            null
        }
    }
}
