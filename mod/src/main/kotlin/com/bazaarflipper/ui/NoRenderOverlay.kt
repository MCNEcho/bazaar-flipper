package com.bazaarflipper.ui

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.client.AutomationMode
import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.NoRenderController
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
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
        graphics.fill(0, 0, screenW, screenH, BACKDROP_COLOR)

        // When an automated Bazaar chest/sign screen is open, keep the dark backdrop behind it
        // without drawing the centered card underneath container slots.
        if (client.gui.screen() != null) return

        val font = client.font
        val palette = BazaarClientController.activeThemePalette()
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
        val deployedLine = if (capSnap != null) {
            val dep = BazaarClientController.formatCompact(capSnap.deployedCoins)
            val tot = BazaarClientController.formatCompact(capSnap.totalPortfolioCoins)
            val cap = if (capSnap.bindingLimiter.isNotBlank()) " · Cap: ${capSnap.bindingLimiter}" else ""
            "Purse: $purseLabel  |  Deployed: $dep/$tot (${capSnap.utilizationPercent.toInt()}%)$cap"
        } else {
            "Purse: $purseLabel"
        }
        val keyHint = BazaarClientController.noRenderKeyDisplayName()
        val restoreHint = if (keyHint != null) {
            "Press [$keyHint] or run /bzflip norender to restore rendering"
        } else {
            "Run /bzflip norender (or bind Toggle No-Render) to restore rendering"
        }

        val lines = listOf(
            "BAZAAR FLIPPER — LOW-POWER AFK MODE" to palette.accent,
            "Status: $modeText" to if (autoStatus.paused) palette.warning else palette.primaryText,
            "Profit: ${BazaarClientController.formatSignedCompact(profit.sessionRealizedProfit)} ($rateLabel)" to
                if (profit.sessionRealizedProfit < 0.0) palette.error else palette.bazaarProfit,
            "Orders: ${autoStatus.activeOrdersCount}/$slotCap slots (${buyCnt}B · ${sellCnt}S)" to palette.info,
            deployedLine to palette.primaryText,
            restoreHint to palette.mutedText,
        )

        val maxTextW = lines.maxOf { font.width(it.first) }.coerceAtMost((screenW - 40).coerceAtLeast(140))
        val cardW = maxTextW + 28
        val cardH = lines.size * (font.lineHeight + 5) + 20
        val cardX = (screenW - cardW) / 2
        val cardY = (screenH - cardH) / 2

        McGuiCompat.drawRoundedRect(graphics, cardX, cardY, cardW, cardH, palette.surface, CornerStyle.ROUNDED)
        McGuiCompat.drawRoundedOutline(graphics, cardX, cardY, cardW, cardH, palette.border, CornerStyle.ROUNDED)

        var y = cardY + 12
        for ((idx, pair) in lines.withIndex()) {
            val clipped = McGuiCompat.ellipsize(font, pair.first, cardW - 24)
            if (idx == 0 || idx == lines.lastIndex) {
                McGuiCompat.centeredText(graphics, font, clipped, screenW / 2, y, pair.second)
            } else {
                McGuiCompat.text(graphics, font, clipped, cardX + 14, y, pair.second)
            }
            y += font.lineHeight + 5
        }
    }
}
