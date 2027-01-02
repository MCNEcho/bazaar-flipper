package com.bazaarflipper.ui.theme

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.config.model.AppearanceConfig
import com.bazaarflipper.config.model.ThemeImageFit
import com.bazaarflipper.telemetry.ModTelemetry
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.Identifier
import org.lwjgl.stb.STBImage
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Loads user-supplied PNG/JPG/BMP/GIF theme images from `config/bazaar_flipper/themes/images/`
 * via LWJGL [STBImage] into a bounded Minecraft [DynamicTexture], manages GPU texture lifecycle,
 * and renders aspect-fitted backgrounds with protective tint scrims.
 */
object ThemeImageManager {
    private val TEXTURE_ID: Identifier = Identifier.fromNamespaceAndPath(
        BazaarFlipperClient.MOD_ID,
        "dynamic/theme_image",
    )

    private data class CacheKey(
        val fileName: String,
        val modifiedMs: Long,
        val fileSize: Long,
    )

    private var activeKey: CacheKey? = null
    private var failedKey: CacheKey? = null
    private var activeTexture: DynamicTexture? = null
    private var activeTexWidth: Int = 0
    private var activeTexHeight: Int = 0
    private var lastErrorMessage: String? = null

    fun imagesDir(configDir: Path = BazaarFlipperClient.configDirPath()): Path =
        ImagePaletteExtractor.imagesDir(configDir)

    fun ensureImagesDir(configDir: Path = BazaarFlipperClient.configDirPath()): Path {
        val dir = imagesDir(configDir)
        try {
            Files.createDirectories(dir)
        } catch (_: Exception) {
            // Directory creation errors surface when listing or loading
        }
        return dir
    }

    fun listAvailableImages(configDir: Path = BazaarFlipperClient.configDirPath()): List<String> =
        ImagePaletteExtractor.listImageFiles(imagesDir(configDir))

    fun lastError(): String? = lastErrorMessage

    fun invalidate() {
        releaseActiveTexture()
        activeKey = null
        failedKey = null
        lastErrorMessage = null
    }

    fun releaseActiveTexture() {
        val tex = activeTexture
        activeTexture = null
        activeTexWidth = 0
        activeTexHeight = 0
        if (tex != null) {
            try {
                val client = Minecraft.getInstance()
                client.textureManager.release(TEXTURE_ID)
            } catch (_: Exception) {
                // Ignore if GL context is already torn down
            }
            try {
                tex.close()
            } catch (_: Exception) {
                // DynamicTexture.close() is idempotent
            }
        }
    }

    /**
     * Ensures the GPU texture for [fileName] is loaded and up-to-date. Must be called on the
     * Minecraft render thread. Returns true when a valid texture is ready to blit.
     */
    fun ensureLoaded(
        fileName: String,
        configDir: Path = BazaarFlipperClient.configDirPath(),
    ): Boolean {
        val clean = ImagePaletteExtractor.sanitizeImageFileName(fileName)
        if (clean.isEmpty()) {
            if (activeTexture != null || activeKey != null) {
                releaseActiveTexture()
                activeKey = null
                failedKey = null
            }
            return false
        }
        val path = ImagePaletteExtractor.resolveSafeImagePath(imagesDir(configDir), clean) ?: run {
            if (activeTexture != null) {
                releaseActiveTexture()
                activeKey = null
            }
            lastErrorMessage = "Image not found or >20 MB: $clean"
            return false
        }
        val modifiedMs = runCatching { Files.getLastModifiedTime(path).toMillis() }.getOrDefault(0L)
        val fileSize = runCatching { Files.size(path) }.getOrDefault(0L)
        val key = CacheKey(clean, modifiedMs, fileSize)

        if (activeKey == key && activeTexture != null && activeTexWidth > 0 && activeTexHeight > 0) {
            return true
        }
        if (failedKey == key) {
            return false
        }

        releaseActiveTexture()
        activeKey = null
        failedKey = null

        val decoded = decodeToNativeImage(path, ImagePaletteExtractor.MAX_TEXTURE_DIMENSION)
        if (decoded == null) {
            failedKey = key
            return false
        }

        return try {
            val w = decoded.width
            val h = decoded.height
            val dyn = DynamicTexture({ "bazaar_flipper_theme_image:$clean" }, decoded)
            Minecraft.getInstance().textureManager.register(TEXTURE_ID, dyn)
            activeTexture = dyn
            activeTexWidth = w
            activeTexHeight = h
            activeKey = key
            lastErrorMessage = null
            ModTelemetry.info("theme-image", "Loaded custom theme image '$clean' (${w}x${h})")
            true
        } catch (ex: Exception) {
            try {
                decoded.close()
            } catch (_: Exception) {
                // Ignore cleanup failure
            }
            failedKey = key
            lastErrorMessage = "GPU upload failed: ${ex.message ?: ex.javaClass.simpleName}"
            ModTelemetry.warn("theme-image", "Failed to register theme image '$clean': ${ex.message}")
            false
        }
    }

    /**
     * Renders the active theme image inside `(x, y, width, height)` with scissor clipping,
     * [fit] geometry, and a protective tint scrim derived from [scrimBaseColor] and [tintOpacity].
     * Returns true if the image was rendered, false if no active image is ready (caller should
     * draw its normal solid background).
     */
    fun renderImageBackground(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        appearance: AppearanceConfig,
        scrimBaseColor: Int,
        cornerStyle: CornerStyle = CornerStyle.ROUNDED,
        imageAlpha: Double = 1.0,
    ): Boolean {
        if (width <= 0 || height <= 0) return false
        if (!ensureLoaded(appearance.themeImageFile)) return false
        val texW = activeTexWidth
        val texH = activeTexHeight
        if (texW <= 0 || texH <= 0) return false

        val clampedAlpha = imageAlpha.coerceIn(0.0, 1.0)
        val blitColor = ((clampedAlpha * 255.0).roundToInt().coerceIn(0, 255) shl 24) or 0x00FFFFFF
        val plan = ImagePaletteExtractor.computeBlitPlan(
            dstX = x,
            dstY = y,
            dstW = width,
            dstH = height,
            texW = texW,
            texH = texH,
            fit = appearance.themeImageFit,
        )

        // Base fill behind CONTAIN letterboxing
        if (appearance.themeImageFit == ThemeImageFit.CONTAIN) {
            val baseFill = ColorMath.multiplyAlpha(scrimBaseColor, clampedAlpha)
            McGuiCompat.drawRoundedRect(graphics, x, y, width, height, baseFill, cornerStyle)
        }

        McGuiCompat.withScissor(graphics, x, y, x + width, y + height) {
            for (rect in plan) {
                graphics.blit(
                    RenderPipelines.GUI_TEXTURED,
                    TEXTURE_ID,
                    rect.dstX,
                    rect.dstY,
                    rect.srcU,
                    rect.srcV,
                    rect.dstW,
                    rect.dstH,
                    rect.srcW,
                    rect.srcH,
                    texW,
                    texH,
                    blitColor,
                )
            }
        }

        val tintStrength = appearance.themeImageTintOpacity.coerceIn(0.0, 0.95)
        if (tintStrength > 0.005) {
            val scrimAlpha = (tintStrength * clampedAlpha * 255.0).roundToInt().coerceIn(0, 255)
            val scrimColor = ColorMath.withAlpha(scrimBaseColor, scrimAlpha)
            McGuiCompat.drawRoundedRect(graphics, x, y, width, height, scrimColor, cornerStyle)
        }
        return true
    }

    /**
     * Convenience helper for modal screens (`ModernSettingsScreen`, `ThemeEditorScreen`,
     * `ChangelogScreen`, `RiskAgreementScreen`, `FancyMenuWarningScreen`).
     */
    fun renderScreenPanelBackground(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        palette: ThemePalette,
        cornerStyle: CornerStyle,
        appearance: AppearanceConfig = BazaarFlipperClient.appConfig.appearance,
    ): Boolean {
        if (!appearance.themeImageOnScreens || appearance.themeImageFile.isBlank()) {
            McGuiCompat.drawRoundedRect(graphics, x, y, width, height, palette.background, cornerStyle)
            return false
        }
        val rendered = renderImageBackground(
            graphics = graphics,
            x = x,
            y = y,
            width = width,
            height = height,
            appearance = appearance,
            scrimBaseColor = palette.background,
            cornerStyle = cornerStyle,
        )
        if (!rendered) {
            McGuiCompat.drawRoundedRect(graphics, x, y, width, height, palette.background, cornerStyle)
        }
        return rendered
    }

    /**
     * Softens inner sub-panel surfaces when a screen image background is active so the custom
     * image remains cleanly visible across the whole Settings/Editor panel without hurting legibility.
     */
    fun screenSubSurface(
        palette: ThemePalette,
        imageActive: Boolean,
        appearance: AppearanceConfig = BazaarFlipperClient.appConfig.appearance,
    ): Int {
        if (!imageActive) return palette.surface
        val factor = (0.38 + appearance.themeImageTintOpacity.coerceIn(0.0, 0.95) * 0.52).coerceIn(0.35, 0.88)
        return ColorMath.multiplyAlpha(palette.surface, factor)
    }

    /**
     * Decodes [fileName] into a downsampled ARGB pixel array (<= 128px) for Auto-Match Colors,
     * independent of OpenGL.
     */
    fun decodeSampledArgb(
        fileName: String,
        configDir: Path = BazaarFlipperClient.configDirPath(),
        maxDim: Int = 128,
    ): Triple<IntArray, Int, Int>? {
        val path = ImagePaletteExtractor.resolveSafeImagePath(imagesDir(configDir), fileName) ?: return null
        val raw = decodeRawRgba(path) ?: return null
        val srcW = raw.width
        val srcH = raw.height
        val scale = min(1.0, maxDim.toDouble() / max(srcW, srcH).toDouble())
        val dstW = (srcW * scale).roundToInt().coerceAtLeast(1)
        val dstH = (srcH * scale).roundToInt().coerceAtLeast(1)
        val out = IntArray(dstW * dstH)
        for (dy in 0 until dstH) {
            val sy = ((dy.toLong() * srcH) / dstH).toInt().coerceIn(0, srcH - 1)
            for (dx in 0 until dstW) {
                val sx = ((dx.toLong() * srcW) / dstW).toInt().coerceIn(0, srcW - 1)
                val srcIdx = (sy * srcW + sx) * 4
                val r = raw.rgba[srcIdx].toInt() and 0xFF
                val g = raw.rgba[srcIdx + 1].toInt() and 0xFF
                val b = raw.rgba[srcIdx + 2].toInt() and 0xFF
                val a = raw.rgba[srcIdx + 3].toInt() and 0xFF
                out[dy * dstW + dx] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Triple(out, dstW, dstH)
    }

    private data class DecodedRgba(val rgba: ByteArray, val width: Int, val height: Int)

    private fun decodeRawRgba(path: Path): DecodedRgba? {
        val bytes = try {
            val size = Files.size(path)
            if (size <= 0L || size > ImagePaletteExtractor.MAX_IMAGE_FILE_BYTES) {
                lastErrorMessage = "Image size out of range (max 20 MB)"
                return null
            }
            Files.readAllBytes(path)
        } catch (ex: Exception) {
            lastErrorMessage = "Failed to read image: ${ex.message}"
            return null
        }

        val directBuf = MemoryUtil.memAlloc(bytes.size)
        try {
            directBuf.put(bytes).flip()
            MemoryStack.stackPush().use { stack ->
                val wBuf = stack.mallocInt(1)
                val hBuf = stack.mallocInt(1)
                val cBuf = stack.mallocInt(1)
                val decodedBuf = STBImage.stbi_load_from_memory(directBuf, wBuf, hBuf, cBuf, 4)
                if (decodedBuf == null) {
                    val reason = STBImage.stbi_failure_reason() ?: "unsupported or corrupt image"
                    lastErrorMessage = "Decode failed: $reason"
                    ModTelemetry.warn("theme-image", "STBImage failed on '${path.fileName}': $reason")
                    return null
                }
                try {
                    val w = wBuf.get(0)
                    val h = hBuf.get(0)
                    if (w <= 0 || h <= 0) {
                        lastErrorMessage = "Invalid image dimensions (${w}x${h})"
                        return null
                    }
                    val totalBytes = w.toLong() * h.toLong() * 4L
                    if (totalBytes > Int.MAX_VALUE.toLong() || totalBytes > 256L * 1024L * 1024L) {
                        lastErrorMessage = "Decoded image too large (${w}x${h})"
                        return null
                    }
                    val rgba = ByteArray(totalBytes.toInt())
                    decodedBuf.get(rgba)
                    return DecodedRgba(rgba, w, h)
                } finally {
                    STBImage.stbi_image_free(decodedBuf)
                }
            }
        } catch (ex: Exception) {
            lastErrorMessage = "Image decode error: ${ex.message ?: ex.javaClass.simpleName}"
            ModTelemetry.warn("theme-image", "Image decode exception on '${path.fileName}': ${ex.message}")
            return null
        } finally {
            MemoryUtil.memFree(directBuf)
        }
    }

    private fun decodeToNativeImage(path: Path, maxDim: Int): NativeImage? {
        val raw = decodeRawRgba(path) ?: return null
        val srcW = raw.width
        val srcH = raw.height
        val scale = min(1.0, maxDim.toDouble() / max(srcW, srcH).toDouble())
        val dstW = (srcW * scale).roundToInt().coerceAtLeast(1)
        val dstH = (srcH * scale).roundToInt().coerceAtLeast(1)
        val nativeImg = NativeImage(dstW, dstH, false)
        try {
            for (dy in 0 until dstH) {
                val sy = ((dy.toLong() * srcH) / dstH).toInt().coerceIn(0, srcH - 1)
                for (dx in 0 until dstW) {
                    val sx = ((dx.toLong() * srcW) / dstW).toInt().coerceIn(0, srcW - 1)
                    val idx = (sy * srcW + sx) * 4
                    val r = raw.rgba[idx].toInt() and 0xFF
                    val g = raw.rgba[idx + 1].toInt() and 0xFF
                    val b = raw.rgba[idx + 2].toInt() and 0xFF
                    val a = raw.rgba[idx + 3].toInt() and 0xFF
                    // NativeImage.setPixel takes ARGB in MC 26.3
                    val argb = (a shl 24) or (r shl 16) or (g shl 8) or b
                    nativeImg.setPixel(dx, dy, argb)
                }
            }
            return nativeImg
        } catch (ex: Exception) {
            try {
                nativeImg.close()
            } catch (_: Exception) {
                // Ignore cleanup failure
            }
            lastErrorMessage = "NativeImage creation failed: ${ex.message}"
            return null
        }
    }
}
