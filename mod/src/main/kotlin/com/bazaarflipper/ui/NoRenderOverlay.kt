package com.bazaarflipper.ui

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.client.AutomationMode
import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.NoRenderController
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.hud.HudRect
import com.bazaarflipper.ui.theme.ThemeImageManager
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.resources.Identifier

/**
 * Lightweight 2D dark status overlay rendered while Low-Power No-Render AFK mode suppresses 3D
 * world rendering. Replaces the world viewport with a clean dark backdrop and a centered status
 * card when no automated Bazaar container screen is open.
 */
object NoRenderOverlay {
    private const val BACKDROP_COLOR = 0xFF0D0F14.toInt()
    private var registered = false

    fun register() {
        if (registered) return
        registered = true
        val id = Identifier.fromNamespaceAndPath(BazaarFlipperClient.MOD_ID, "no_render_overlay")
        HudElementRegistry.addLast(id, HudElement { graphics, _ -> render(graphics) })
    }

    private fun render(graphics: GuiGraphicsExtractor) {
        if (!NoRenderController.isRenderingSuppressed()) return
        val client = Minecraft.getInstance()
        if (client.player == null) return

        val screenW = client.window.guiScaledWidth
        val screenH = client.window.guiScaledHeight
        val palette = BazaarClientController.activeThemePalette()
        val appearance = BazaarFlipperClient.appConfig.appearance
        val drewImage = appearance.themeImageOnNoRender &&
            appearance.themeImageFile.isNotBlank() &&
            ThemeImageManager.renderImageBackground(
                graphics = graphics,
                x = 0,
                y = 0,
                width = screenW,
                height = screenH,
                appearance = appearance,
                scrimBaseColor = BACKDROP_COLOR,
                cornerStyle = CornerStyle.SQUARE,
            )
        if (!drewImage) {
            graphics.fill(0, 0, screenW, screenH, BACKDROP_COLOR)
        }

        // When an automated Bazaar chest/sign screen is open, keep the dark backdrop behind it;
        // ContainerOverlayController renders the HUD trackers and top bar cleanly on top.
        if (client.gui.screen() != null) return

        val font = McGuiCompat.activeFont(client.font)
        val keyHint = BazaarClientController.noRenderKeyDisplayName()
        val restoreHint = if (keyHint != null) {
            "Press [$keyHint] or run /bzflip norender to restore rendering"
        } else {
            "Run /bzflip norender (or bind Toggle No-Render) to restore rendering"
        }

        // When at least one corner HUD panel is actively rendering on top of this backdrop, draw
        // only a compact restore pill in guaranteed free space (between top or bottom HUD boxes).
        val hudCfg = BazaarFlipperClient.appConfig.hud
        if (FlipHudOverlay.shouldRenderBaseHud(client) && FlipHudOverlay.hasAnyVisibleActiveBox(hudCfg)) {
            val hudRects = FlipHudOverlay.computeCurrentBaseBoxRects(client)
            val compactText = if (keyHint != null) {
                "No-Render ON · [$keyHint] to restore"
            } else {
                "No-Render ON · /bzflip norender"
            }
            val topBand = HudRect(0, 4, screenW, 24)
            val topLeftRight = hudRects.filter { it.intersects(topBand) && it.centerX < screenW / 2 }
                .maxOfOrNull { it.right } ?: 0
            val topRightLeft = hudRects.filter { it.intersects(topBand) && it.centerX >= screenW / 2 }
                .minOfOrNull { it.x } ?: screenW
            val topGap = topRightLeft - topLeftRight - 12

            val bottomBand = HudRect(0, screenH - 26, screenW, 22)
            val botLeftRight = hudRects.filter { it.intersects(bottomBand) && it.centerX < screenW / 2 }
                .maxOfOrNull { it.right } ?: 0
            val botRightLeft = hudRects.filter { it.intersects(bottomBand) && it.centerX >= screenW / 2 }
                .minOfOrNull { it.x } ?: screenW
            val botGap = botRightLeft - botLeftRight - 12

            val placement = when {
                topGap >= 110 -> Triple(topLeftRight + 6, 8, topGap)
                botGap >= 110 -> Triple(botLeftRight + 6, screenH - 22, botGap)
                else -> null
            }
            if (placement != null) {
                val (slotX, pillY, availW) = placement
                val clipped = McGuiCompat.ellipsize(font, compactText, (availW - 12).coerceAtLeast(60))
                val pillW = (font.width(clipped) + 12).coerceAtMost(availW)
                val pillX = slotX + (availW - pillW) / 2
                val pillH = font.lineHeight + 6
                val cs = if (BazaarFlipperClient.appConfig.appearance.roundedCorners) CornerStyle.ROUNDED else CornerStyle.SQUARE
                McGuiCompat.drawRoundedRect(graphics, pillX, pillY, pillW, pillH, palette.surface, cs)
                McGuiCompat.drawRoundedOutline(graphics, pillX, pillY, pillW, pillH, palette.border, cs)
                McGuiCompat.centeredText(graphics, font, clipped, pillX + pillW / 2, pillY + 3, palette.mutedText, shadow = false)
            }
            return
        }

        val cfg = BazaarFlipperClient.config
        val autoStatus = BazaarClientController.automation.status()
        val profit = BazaarClientController.profitLedger.snapshot(cfg.dailyBazaarLimitCoins)
        val (buyCnt, sellCnt) = BazaarClientController.automation.activeBuyAndSellCounts()
        val slotCap = if (cfg.dynamicSlotScalingEnabled) {
            cfg.bazaarFlipperUpgrade.maxBazaarOrderSlots
        } else {
            cfg.effectiveMaxActiveOrders
        }
        val purseLabel = BazaarClientController.livePurse()?.let { BazaarClientController.formatCompact(it) } ?: "?"
        val capSnap = BazaarClientController.capitalUtilizationSnapshot()

        val modeText = when {
            autoStatus.paused -> "PAUSED — ${autoStatus.lastMessage}"
            autoStatus.mode == AutomationMode.IDLE -> "IDLE (Manual No-Render)"
            else -> "${autoStatus.mode.name} · ${autoStatus.step}"
        }
        val rateLabel = if (profit.activeRunSeconds >= 10.0) {
            "${BazaarClientController.formatSignedCompact(profit.realizedProfitPerHour)}/h"
        } else {
            "0/h"
        }
        val runtimeLabel = FlipHudOverlay.formatDuration(profit.activeRunSeconds)
        val deployedLine = if (capSnap != null) {
            val dep = BazaarClientController.formatCompact(capSnap.deployedCoins)
            val tot = BazaarClientController.formatCompact(capSnap.totalPortfolioCoins)
            val cap = if (capSnap.bindingLimiter.isNotBlank()) " · Cap: ${capSnap.bindingLimiter}" else ""
            "Purse: $purseLabel  |  Deployed: $dep/$tot (${capSnap.utilizationPercent.toInt()}%)$cap"
        } else {
            "Purse: $purseLabel"
        }

        val lines = listOf(
            "BAZAAR FLIPPER — LOW-POWER AFK MODE" to palette.accent,
            "Status: $modeText" to if (autoStatus.paused) palette.warning else palette.primaryText,
            "Profit: ${BazaarClientController.formatSignedCompact(profit.sessionRealizedProfit)} ($rateLabel) · Runtime: $runtimeLabel" to
                if (profit.sessionRealizedProfit < 0.0) palette.error else palette.bazaarProfit,
            "Orders: ${autoStatus.activeOrdersCount}/$slotCap slots (${buyCnt}B · ${sellCnt}S)" to palette.info,
            deployedLine to palette.primaryText,
            restoreHint to palette.mutedText,
        )

        val maxTextW = lines.maxOf { font.width(it.first) }.coerceAtMost((screenW - 40).coerceAtLeast(140))
        val cardW = maxTextW + 28
        val cardH = lines.size * (font.lineHeight + 5) + 20
        val cardScale = minOf(
            1.0f,
            ((screenW - 12).coerceAtLeast(80).toFloat() / cardW.toFloat()),
            ((screenH - 12).coerceAtLeast(60).toFloat() / cardH.toFloat()),
        ).coerceAtLeast(0.45f)
        val scaledW = (cardW * cardScale).toInt()
        val scaledH = (cardH * cardScale).toInt()
        val cardX = (screenW - scaledW) / 2
        val cardY = (screenH - scaledH) / 2

        McGuiCompat.withPose(graphics) {
            val pose = graphics.pose()
            pose.translate(cardX.toFloat(), cardY.toFloat())
            pose.scale(cardScale, cardScale)
            McGuiCompat.drawRoundedRect(graphics, 0, 0, cardW, cardH, palette.surface, CornerStyle.ROUNDED)
            McGuiCompat.drawRoundedOutline(graphics, 0, 0, cardW, cardH, palette.border, CornerStyle.ROUNDED)

            var y = 12
            for ((idx, pair) in lines.withIndex()) {
                val clipped = McGuiCompat.ellipsize(font, pair.first, cardW - 24)
                if (idx == 0 || idx == lines.lastIndex) {
                    McGuiCompat.centeredText(graphics, font, clipped, cardW / 2, y, pair.second)
                } else {
                    McGuiCompat.text(graphics, font, clipped, 14, y, pair.second)
                }
                y += font.lineHeight + 5
            }
        }
    }
}
