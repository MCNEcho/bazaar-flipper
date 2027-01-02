package com.bazaarflipper.ui

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.NoRenderController
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.compat.McScreenAdapter
import com.bazaarflipper.ui.hud.HudRect
import com.bazaarflipper.ui.theme.ColorMath
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen

object ContainerOverlayController {
    private const val BAR_Y = 4
    private const val BAR_H = 18
    private const val PILL_W = 84
    private const val TOGGLE_W = 54
    private const val STOP_W = 40
    private const val SETTINGS_W = 54
    private const val GAP = 3
    private const val PAD = 3
    private const val TOTAL_W = PAD * 2 + PILL_W + GAP + TOGGLE_W + GAP + STOP_W + GAP + SETTINGS_W

    private var registered = false

    fun register() {
        if (registered) return
        registered = true
        ScreenEvents.AFTER_INIT.register { client, screen, _, _ ->
            if (screen is AbstractSignEditScreen) {
                ScreenEvents.afterExtract(screen).register { s, graphics, _, _, _ ->
                    FlipHudOverlay.renderOnContainerScreen(client, s, graphics)
                }
                ScreenKeyboardEvents.allowKeyPress(screen).register { _, event ->
                    !BazaarClientController.handleSignKeyEvent(client, event)
                }
                return@register
            }
            if (screen !is AbstractContainerScreen<*>) return@register

            ScreenEvents.afterExtract(screen).register { s, graphics, mouseX, mouseY, _ ->
                val renderedHudRects = FlipHudOverlay.renderOnContainerScreen(client, s, graphics)
                renderBar(client, s, graphics, mouseX, mouseY, renderedHudRects)
            }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                val btn = McScreenAdapter.normalizeMouseButton(event.button())
                if (btn != 0) return@register true
                !handleClick(client, s, event.x(), event.y())
            }
            ScreenKeyboardEvents.allowKeyPress(screen).register { s, event ->
                if (s.focused is EditBox) return@register true
                !BazaarClientController.handleContainerKeyEvent(client, event)
            }
        }
    }

    private fun barScale(screen: Screen): Float {
        val avail = (screen.width - 8).coerceAtLeast(120)
        return if (avail >= TOTAL_W) 1.0f else (avail.toFloat() / TOTAL_W.toFloat()).coerceIn(0.5f, 1.0f)
    }

    private fun barOriginX(screen: Screen): Int {
        val scaledW = (TOTAL_W * barScale(screen)).toInt()
        return (screen.width - scaledW) / 2
    }

    private fun toLocalCoords(screen: Screen, mx: Double, my: Double): Pair<Double, Double> {
        val s = barScale(screen).toDouble()
        val ox = barOriginX(screen).toDouble()
        return ((mx - ox) / s) to ((my - BAR_Y) / s)
    }

    private fun toggleRectLocal(): HudRect = HudRect(PAD + PILL_W + GAP, 2, TOGGLE_W, BAR_H - 4)

    private fun stopRectLocal(): HudRect = HudRect(toggleRectLocal().right + GAP, 2, STOP_W, BAR_H - 4)

    private fun settingsRectLocal(): HudRect = HudRect(stopRectLocal().right + GAP, 2, SETTINGS_W, BAR_H - 4)

    private fun handleClick(client: Minecraft, screen: Screen, mx: Double, my: Double): Boolean {
        val (lx, ly) = toLocalCoords(screen, mx, my)
        if (toggleRectLocal().contains(lx, ly)) {
            McGuiCompat.playClickSound()
            val engine = BazaarClientController.automation
            if (!engine.isRunning()) {
                BazaarClientController.toggleFlippingFromAnyScreen(client)
            } else {
                BazaarClientController.togglePauseFromAnyScreen(client)
            }
            return true
        }
        if (stopRectLocal().contains(lx, ly)) {
            McGuiCompat.playClickSound()
            BazaarClientController.emergencyStopFromAnyScreen(client)
            return true
        }
        if (settingsRectLocal().contains(lx, ly)) {
            McGuiCompat.playClickSound()
            BazaarClientController.requestOpenSettings()
            return true
        }
        return false
    }

    private fun renderBar(
        client: Minecraft,
        screen: Screen,
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        renderedHudRects: List<HudRect>,
    ) {
        val p = BazaarClientController.activeThemePalette()
        val cs = if (BazaarFlipperClient.appConfig.appearance.roundedCorners) CornerStyle.ROUNDED else CornerStyle.SQUARE
        val font = client.font
        val scale = barScale(screen)
        val barX = barOriginX(screen)
        val (localMouseX, localMouseY) = toLocalCoords(screen, mouseX.toDouble(), mouseY.toDouble())

        val status = BazaarClientController.automation.status()
        val (stateText, stateCol) = when {
            !BazaarClientController.automation.isRunning() -> "STOPPED" to p.mutedText
            status.paused -> "PAUSED" to p.warning
            status.cooldownRemainingSec > 0 -> "COOLDOWN ${status.cooldownRemainingSec}s" to p.warning
            status.thinkRemainingSec > 0 -> "THINKING ${status.thinkRemainingSec}s" to p.info
            else -> "RUNNING" to p.success
        }
        val toggleLabel = when {
            !BazaarClientController.automation.isRunning() -> "Start"
            status.paused -> "Resume"
            else -> "Pause"
        }

        McGuiCompat.withPose(graphics) {
            val pose = graphics.pose()
            pose.translate(barX.toFloat(), BAR_Y.toFloat())
            pose.scale(scale, scale)

            McGuiCompat.drawRoundedRect(graphics, 0, 0, TOTAL_W, BAR_H, p.surface, cs)
            McGuiCompat.drawRoundedOutline(graphics, 0, 0, TOTAL_W, BAR_H, p.border, cs)

            // State pill
            val pillX = PAD
            McGuiCompat.drawRoundedRect(graphics, pillX, 2, PILL_W, BAR_H - 4, p.raisedSurface, cs)
            val clippedState = McGuiCompat.ellipsize(font, stateText, PILL_W - 6)
            McGuiCompat.centeredText(graphics, font, clippedState, pillX + PILL_W / 2, 5, stateCol, shadow = false)

            // Start / Pause / Resume primary button
            val tRect = toggleRectLocal()
            val tHover = tRect.contains(localMouseX, localMouseY)
            val tBg = if (tHover) ColorMath.lerp(p.accent, p.primaryText, 0.14) else p.accent
            McGuiCompat.drawRoundedRect(graphics, tRect.x, tRect.y, tRect.width, tRect.height, tBg, cs)
            McGuiCompat.centeredText(graphics, font, toggleLabel, tRect.centerX, 5, p.textOnAccent, shadow = false)

            // Stop button
            val sRect = stopRectLocal()
            val sHover = sRect.contains(localMouseX, localMouseY)
            val sBg = ColorMath.multiplyAlpha(p.error, if (sHover) 0.45 else 0.25)
            McGuiCompat.drawRoundedRect(graphics, sRect.x, sRect.y, sRect.width, sRect.height, sBg, cs)
            McGuiCompat.drawRoundedOutline(graphics, sRect.x, sRect.y, sRect.width, sRect.height, p.error, cs)
            McGuiCompat.centeredText(graphics, font, "Stop", sRect.centerX, 5, p.primaryText, shadow = false)

            // Settings button
            val gRect = settingsRectLocal()
            val gHover = gRect.contains(localMouseX, localMouseY)
            val gBg = if (gHover) ColorMath.lerp(p.raisedSurface, p.accent, 0.18) else p.raisedSurface
            McGuiCompat.drawRoundedRect(graphics, gRect.x, gRect.y, gRect.width, gRect.height, gBg, cs)
            McGuiCompat.drawRoundedOutline(graphics, gRect.x, gRect.y, gRect.width, gRect.height, p.border, cs)
            McGuiCompat.centeredText(graphics, font, "Settings", gRect.centerX, 5, p.primaryText, shadow = false)
        }

        if (NoRenderController.isRenderingSuppressed()) {
            val keyHint = BazaarClientController.noRenderKeyDisplayName()
            val nrText = if (keyHint != null) {
                "No-Render ON · [$keyHint] to restore"
            } else {
                "No-Render ON · /bzflip norender"
            }
            val pillH = font.lineHeight + 4
            val pillY = BAR_Y + (BAR_H * scale).toInt() + 3
            val clipped = McGuiCompat.ellipsize(font, nrText, (screen.width - 24).coerceAtLeast(80))
            val pillW = font.width(clipped) + 10
            val pillRect = HudRect((screen.width - pillW) / 2, pillY, pillW, pillH)
            val chestRect = FlipHudOverlay.containerExclusionRect(screen.width, screen.height, isSignScreen = false)
            if (!pillRect.intersects(chestRect) && renderedHudRects.none { it.intersects(pillRect) }) {
                McGuiCompat.drawRoundedRect(graphics, pillRect.x, pillRect.y, pillRect.width, pillRect.height, p.surface, cs)
                McGuiCompat.drawRoundedOutline(graphics, pillRect.x, pillRect.y, pillRect.width, pillRect.height, p.border, cs)
                McGuiCompat.centeredText(graphics, font, clipped, pillRect.centerX, pillRect.y + 2, p.mutedText, shadow = false)
            }
        }
    }
}
