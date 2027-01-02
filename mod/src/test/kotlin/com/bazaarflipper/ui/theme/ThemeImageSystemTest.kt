package com.bazaarflipper.ui.theme

import com.bazaarflipper.config.model.AppConfig
import com.bazaarflipper.config.model.AppearanceConfig
import com.bazaarflipper.config.model.ThemeImageFit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class ThemeImageSystemTest {
    @Test
    fun `sanitizeImageFileName and resolveSafeImagePath block traversal and unsupported extensions`(@TempDir tmp: Path) {
        val imgDir = ImagePaletteExtractor.imagesDir(tmp)
        Files.createDirectories(imgDir)

        // Valid extensions
        assertEquals("wallpaper.png", ImagePaletteExtractor.sanitizeImageFileName("  wallpaper.png  "))
        assertEquals("sunset.JPG", ImagePaletteExtractor.sanitizeImageFileName("sunset.JPG"))
        assertEquals("skyblock-bg.jpeg", ImagePaletteExtractor.sanitizeImageFileName("skyblock-bg.jpeg"))
        assertEquals("retro.bmp", ImagePaletteExtractor.sanitizeImageFileName("retro.bmp"))
        assertEquals("banner.gif", ImagePaletteExtractor.sanitizeImageFileName("banner.gif"))

        // Rejected unsafe / invalid inputs
        assertEquals("", ImagePaletteExtractor.sanitizeImageFileName(""))
        assertEquals("", ImagePaletteExtractor.sanitizeImageFileName("../secret.png"))
        assertEquals("", ImagePaletteExtractor.sanitizeImageFileName("nested/pic.png"))
        assertEquals("", ImagePaletteExtractor.sanitizeImageFileName("nested\\pic.jpg"))
        assertEquals("", ImagePaletteExtractor.sanitizeImageFileName("script.exe"))
        assertEquals("", ImagePaletteExtractor.sanitizeImageFileName(".png"))
        assertEquals("", ImagePaletteExtractor.sanitizeImageFileName("bad\u0000name.png"))

        // Directory listing & resolution
        Files.write(imgDir.resolve("Zeta.jpg"), byteArrayOf(1, 2, 3, 4))
        Files.write(imgDir.resolve("alpha.png"), byteArrayOf(1, 2, 3, 4))
        Files.write(imgDir.resolve("empty.png"), byteArrayOf())
        Files.write(imgDir.resolve("notes.txt"), "ignore me".toByteArray())
        Files.createDirectories(imgDir.resolve("subdir.png"))

        val listed = ImagePaletteExtractor.listImageFiles(imgDir)
        assertEquals(listOf("alpha.png", "Zeta.jpg"), listed)
        assertNotNull(ImagePaletteExtractor.resolveSafeImagePath(imgDir, "alpha.png"))
        assertNull(ImagePaletteExtractor.resolveSafeImagePath(imgDir, "empty.png"))
        assertNull(ImagePaletteExtractor.resolveSafeImagePath(imgDir, "../alpha.png"))
        assertNull(ImagePaletteExtractor.resolveSafeImagePath(imgDir, "missing.png"))
    }

    @Test
    fun `computeBlitPlan calculates exact geometry for COVER, CONTAIN, STRETCH, and bounded TILE`() {
        // COVER: wide 1600x800 image into 400x400 square -> crops center 800x800 (u=400, v=0)
        val coverWide = ImagePaletteExtractor.computeBlitPlan(10, 20, 400, 400, 1600, 800, ThemeImageFit.COVER)
        assertEquals(1, coverWide.size)
        assertEquals(ImagePaletteExtractor.BlitRect(10, 20, 400, 400, 400f, 0f, 800, 800), coverWide.first())

        // COVER: tall 800x1600 image into 400x400 square -> crops center 800x800 (u=0, v=400)
        val coverTall = ImagePaletteExtractor.computeBlitPlan(0, 0, 400, 400, 800, 1600, ThemeImageFit.COVER)
        assertEquals(ImagePaletteExtractor.BlitRect(0, 0, 400, 400, 0f, 400f, 800, 800), coverTall.first())

        // CONTAIN: 1600x800 image into 400x400 square -> letterboxed 400x200 centered at y=100
        val contain = ImagePaletteExtractor.computeBlitPlan(0, 0, 400, 400, 1600, 800, ThemeImageFit.CONTAIN)
        assertEquals(ImagePaletteExtractor.BlitRect(0, 100, 400, 200, 0f, 0f, 1600, 800), contain.first())

        // STRETCH: full source mapped to full destination
        val stretch = ImagePaletteExtractor.computeBlitPlan(5, 6, 300, 200, 1024, 768, ThemeImageFit.STRETCH)
        assertEquals(ImagePaletteExtractor.BlitRect(5, 6, 300, 200, 0f, 0f, 1024, 768), stretch.first())

        // TILE: 100x100 tile over 250x150 -> 3x2 = 6 tiles
        val tiled = ImagePaletteExtractor.computeBlitPlan(0, 0, 250, 150, 100, 100, ThemeImageFit.TILE)
        assertEquals(6, tiled.size)
        assertEquals(50, tiled.last().dstW)
        assertEquals(50, tiled.last().dstH)

        // Tiny 1x1 image in TILE mode stays safely bounded (never explodes into 250*150 draw calls)
        val tinyTiled = ImagePaletteExtractor.computeBlitPlan(0, 0, 640, 480, 1, 1, ThemeImageFit.TILE)
        assertTrue(tinyTiled.size in 1..(64 * 64), "Tiny tile count should be bounded, got ${tinyTiled.size}")
    }

    @Test
    fun `extractThemeFromArgbPixels generates WCAG AA compliant dark and light palettes and links backgroundImage`() {
        // 1. Dark synth/cyber image (deep indigo background + bright cyan stripe)
        val darkPixels = IntArray(64 * 64) { idx ->
            if (idx % 16 < 3) 0xFF00E5FF.toInt() else 0xFF14102A.toInt()
        }
        val darkTheme = ImagePaletteExtractor.extractThemeFromArgbPixels(
            themeName = "Cyber Wallpaper",
            imageFileName = "cyber.png",
            pixels = darkPixels,
            width = 64,
            height = 64,
        )
        assertFalse(darkTheme.builtIn)
        assertEquals("Cyber Wallpaper", darkTheme.name)
        assertEquals("cyber.png", darkTheme.backgroundImage)
        assertTrue(ContrastChecker.auditTheme(darkTheme).isEmpty(), "Auto-matched dark theme must pass WCAG AA")
        assertTrue(ContrastChecker.relativeLuminance(darkTheme.background) < 0.25)

        // 2. Bright sakura/pastel light image (soft blush pink + deep cherry accent)
        val lightPixels = IntArray(64 * 64) { idx ->
            if (idx % 12 == 0) 0xFFD81B60.toInt() else 0xFFFCE4EC.toInt()
        }
        val lightTheme = ImagePaletteExtractor.extractThemeFromArgbPixels(
            themeName = "Sakura Photo",
            imageFileName = "sakura.jpg",
            pixels = lightPixels,
            width = 64,
            height = 64,
        )
        assertEquals("sakura.jpg", lightTheme.backgroundImage)
        assertTrue(ContrastChecker.auditTheme(lightTheme).isEmpty(), "Auto-matched light theme must pass WCAG AA")
        assertTrue(ContrastChecker.relativeLuminance(lightTheme.background) > 0.65)

        // 3. ThemeManager preserves backgroundImage across save, export, and import
        val manager = ThemeManager()
        val saved = manager.saveCustom(darkTheme)
        assertEquals("cyber.png", saved.backgroundImage)
        val exported = manager.exportThemeJson(saved.id)
        val imported = manager.importThemeJson(exported)
        assertEquals("cyber.png", imported.backgroundImage)
    }

    @Test
    fun `AppConfig validates image filename, clamps tint opacity, and preserves per-surface image toggles`() {
        val bad = AppConfig(
            appearance = AppearanceConfig(
                themeImageFile = "../evil.png",
                themeImageTintOpacity = 1.5,
                themeImageFit = ThemeImageFit.CONTAIN,
                themeImageOnScreens = true,
                themeImageOnNoRender = false,
                themeImageOnHud = true,
            ),
        ).validated()

        assertEquals("", bad.config.appearance.themeImageFile)
        assertEquals(0.95, bad.config.appearance.themeImageTintOpacity, 1e-6)
        assertEquals(ThemeImageFit.CONTAIN, bad.config.appearance.themeImageFit)
        assertTrue(bad.config.appearance.themeImageOnScreens)
        assertFalse(bad.config.appearance.themeImageOnNoRender)
        assertTrue(bad.config.appearance.themeImageOnHud)
        assertTrue(bad.fixes.any { it.contains("themeImageFile") })

        val good = AppConfig(
            appearance = AppearanceConfig(
                themeImageFile = "my_wallpaper.jpg",
                themeImageTintOpacity = 0.45,
                fontId = "file:JetBrainsMono.ttf",
                flashbangPrankEnabled = true,
            ),
        ).validated()
        assertEquals("my_wallpaper.jpg", good.config.appearance.themeImageFile)
        assertEquals(0.45, good.config.appearance.themeImageTintOpacity, 1e-6)
        assertEquals("file:JetBrainsMono.ttf", good.config.appearance.fontId)
        assertTrue(good.config.appearance.flashbangPrankEnabled)

        val badFont = AppConfig(appearance = AppearanceConfig(fontId = "file:../evil.ttf")).validated()
        assertEquals(ClientFontCatalog.DEFAULT_FONT_ID, badFont.config.appearance.fontId)
    }

    @Test
    fun `FlashbangEffect holds solid white, fades over 2 seconds, and respects reduceMotion`() {
        // Trigger rules
        assertTrue(FlashbangEffect.shouldTrigger("flashbang", prankEnabled = false, reduceMotion = false))
        assertFalse(FlashbangEffect.shouldTrigger("dark", prankEnabled = false, reduceMotion = false))
        assertTrue(FlashbangEffect.shouldTrigger("dark", prankEnabled = true, reduceMotion = false))
        assertFalse(FlashbangEffect.shouldTrigger("flashbang", prankEnabled = true, reduceMotion = true))

        // Alpha curve: 0..1400ms solid white (1.0), 1700ms halfway fade (0.5), >=2000ms off (0.0)
        val start = 10_000L
        assertEquals(1.0, FlashbangEffect.alphaAt(start, start), 1e-6)
        assertEquals(1.0, FlashbangEffect.alphaAt(start + 1_400L, start), 1e-6)
        assertEquals(0.5, FlashbangEffect.alphaAt(start + 1_700L, start), 1e-6)
        assertEquals(0.0, FlashbangEffect.alphaAt(start + 2_000L, start), 1e-6)
        assertEquals(0.0, FlashbangEffect.alphaAt(start - 1L, start), 1e-6)
    }

    @Test
    fun `ClientFontCatalog validates built-in and custom ttf-otf fonts and blocks traversal`(@TempDir tmp: Path) {
        val dir = ClientFontCatalog.fontsDir(tmp)
        Files.createDirectories(dir)

        assertEquals("default", ClientFontCatalog.sanitizeFontId(""))
        assertEquals("uniform", ClientFontCatalog.sanitizeFontId("UNIFORM"))
        assertEquals("alt", ClientFontCatalog.sanitizeFontId("alt"))
        assertEquals("illageralt", ClientFontCatalog.sanitizeFontId("illageralt"))
        assertEquals("file:Roboto.ttf", ClientFontCatalog.sanitizeFontId("file:Roboto.ttf"))
        assertEquals("file:Inter.otf", ClientFontCatalog.sanitizeFontId("file:Inter.otf"))

        // Reject traversal and non-font extensions
        assertEquals("default", ClientFontCatalog.sanitizeFontId("file:../windows.ttf"))
        assertEquals("default", ClientFontCatalog.sanitizeFontId("file:sub/font.ttf"))
        assertEquals("default", ClientFontCatalog.sanitizeFontId("file:bad.exe"))
        assertEquals("default", ClientFontCatalog.sanitizeFontId("unknown_builtin"))

        Files.write(dir.resolve("ComicSans.ttf"), byteArrayOf(1, 2, 3, 4))
        Files.write(dir.resolve("Inter.otf"), byteArrayOf(1, 2, 3, 4))
        Files.write(dir.resolve("ignore.txt"), "nope".toByteArray())
        Files.write(dir.resolve("empty.ttf"), byteArrayOf())

        assertEquals(listOf("ComicSans.ttf", "Inter.otf"), ClientFontCatalog.listFontFiles(dir))
        assertEquals(
            listOf("default", "uniform", "alt", "illageralt", "file:ComicSans.ttf", "file:Inter.otf"),
            ClientFontCatalog.allOptionIds(dir),
        )
        assertEquals("Uniform Clean", ClientFontCatalog.displayLabel("uniform"))
        assertEquals("Custom: ComicSans", ClientFontCatalog.displayLabel("file:ComicSans.ttf"))
    }
}
