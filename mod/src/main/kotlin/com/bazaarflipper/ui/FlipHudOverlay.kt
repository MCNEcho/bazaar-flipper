package com.bazaarflipper.ui

import com.bazaarflipper.BazaarFlipperClient
import com.bazaarflipper.client.AutomationMode
import com.bazaarflipper.client.BazaarClientController
import com.bazaarflipper.client.NoRenderController
import com.bazaarflipper.config.BazaarNavigationMode
import com.bazaarflipper.config.model.HudElementConfig
import com.bazaarflipper.config.model.HudLayoutConfig
import com.bazaarflipper.telemetry.ModTelemetry
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.hud.HudBoxMeasure
import com.bazaarflipper.ui.hud.HudLayoutMath
import com.bazaarflipper.ui.hud.HudRect
import com.bazaarflipper.ui.hud.ProfitSparklineMath
import com.bazaarflipper.ui.theme.ColorMath
import com.bazaarflipper.ui.theme.ThemeImageManager
import com.bazaarflipper.ui.theme.ThemePalette
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen
import net.minecraft.resources.Identifier
import java.util.Locale

enum class HudBoxId(val label: String) {
    STATUS_FLIPS("Status & Flips"),
    ACTIVE_ORDERS("Active Orders"),
    SESSION_PROFIT("Profit & Limit"),
    DATA_AGE("Data Age"),
}

data class HudBoxRenderData(
    val id: HudBoxId,
    val baseWidth: Int,
    val baseHeight: Int,
    val lines: List<Pair<String, Int>>,
    val config: HudElementConfig,
    val rect: HudRect,
    val sparklineSeries: List<Double> = emptyList(),
    val effectiveScale: Double = config.scale,
    val autoScale: Double = 1.0,
)

object FlipHudOverlay {
    private const val PADDING = 5
    private const val SPARKLINE_HEIGHT = 18
    private const val SPARKLINE_GAP = 4
    private val SAMPLE_SPARKLINE = listOf(0.0, 220_000.0, 180_000.0, 540_000.0, 890_000.0, 1_120_000.0, 1_650_000.0)
    private var registered = false
    private val failedElements = HashSet<HudBoxId>()

    fun register() {
        if (registered) return
        registered = true
        val id = Identifier.fromNamespaceAndPath(BazaarFlipperClient.MOD_ID, "flip_hud")
        HudElementRegistry.addLast(id, HudElement { graphics, _ -> render(graphics) })
    }

    fun resetCircuitBreaker() {
        failedElements.clear()
    }

    fun elementConfig(layout: HudLayoutConfig, id: HudBoxId): HudElementConfig = when (id) {
        HudBoxId.STATUS_FLIPS -> layout.topFlips
        HudBoxId.ACTIVE_ORDERS -> layout.activeOrders
        HudBoxId.SESSION_PROFIT -> layout.sessionProfit
        HudBoxId.DATA_AGE -> layout.dataAge
    }

    fun withElementConfig(layout: HudLayoutConfig, id: HudBoxId, updated: HudElementConfig): HudLayoutConfig = when (id) {
        HudBoxId.STATUS_FLIPS -> layout.copy(topFlips = updated)
        HudBoxId.ACTIVE_ORDERS -> layout.copy(activeOrders = updated)
        HudBoxId.SESSION_PROFIT -> layout.copy(sessionProfit = updated)
        HudBoxId.DATA_AGE -> layout.copy(dataAge = updated)
    }

    private data class DraftBox(
        val id: HudBoxId,
        val config: HudElementConfig,
        val lines: List<Pair<String, Int>>,
        val sparklineSeries: List<Double>,
        val baseWidth: Int,
        val baseHeight: Int,
    )

    fun computeBoxes(
        screenW: Int,
        screenH: Int,
        font: Font,
        layout: HudLayoutConfig,
        palette: ThemePalette,
        includeHidden: Boolean = false,
        samplePreview: Boolean = false,
        allowDeOverlap: Boolean = true,
    ): List<HudBoxRenderData> {
        val drafts = ArrayList<DraftBox>(4)
        for (id in HudBoxId.entries) {
            val elCfg = elementConfig(layout, id)
            if (!includeHidden && !elCfg.visible) continue
            val lines = buildLines(id, palette, elCfg, samplePreview)
            val sparklineSeries = if (id == HudBoxId.SESSION_PROFIT && layout.showProfitSparkline) {
                val liveSeries = BazaarClientController.profitLedger.sessionProfitSeries(32)
                if (liveSeries.size <= 1 && samplePreview) SAMPLE_SPARKLINE else liveSeries
            } else {
                emptyList()
            }
            val showSpark = sparklineSeries.isNotEmpty()
            val contentW = lines.maxOfOrNull { font.width(it.first) } ?: 64
            val baseW = (contentW + PADDING * 2).coerceIn(if (showSpark) 120 else 96, 268)
            val lineStep = font.lineHeight + 2
            val sparkExtra = if (showSpark) SPARKLINE_HEIGHT + SPARKLINE_GAP else 0
            val baseH = PADDING * 2 + lines.size * lineStep - 2 + sparkExtra
            drafts.add(DraftBox(id, elCfg, lines, sparklineSeries, baseW, baseH))
        }

        val measures = drafts.map { d ->
            HudBoxMeasure(
                anchor = d.config.anchor,
                offsetX = d.config.offsetX,
                offsetY = d.config.offsetY,
                baseWidth = d.baseWidth,
                baseHeight = d.baseHeight,
                userScale = d.config.scale,
                visible = d.config.visible,
            )
        }
        val resolvedLayouts = HudLayoutMath.resolveResponsiveLayout(
            boxes = measures,
            screenW = screenW,
            screenH = screenH,
            autoResize = layout.autoResize,
            refScreenW = layout.refScreenWidth,
            refScreenH = layout.refScreenHeight,
            allowDeOverlap = allowDeOverlap,
        )

        val result = ArrayList<HudBoxRenderData>(drafts.size)
        for (i in drafts.indices) {
            val draft = drafts[i]
            val resolved = resolvedLayouts[i]
            result.add(
                HudBoxRenderData(
                    id = draft.id,
                    baseWidth = draft.baseWidth,
                    baseHeight = draft.baseHeight,
                    lines = draft.lines,
                    config = draft.config,
                    rect = resolved.rect,
                    sparklineSeries = draft.sparklineSeries,
                    effectiveScale = resolved.effectiveScale,
                    autoScale = resolved.autoScale,
                ),
            )
        }
        return result
    }

    fun renderBox(
        graphics: GuiGraphicsExtractor,
        font: Font,
        box: HudBoxRenderData,
        palette: ThemePalette,
        cornerStyle: CornerStyle,
        highlightBorder: Boolean = false,
        dimmed: Boolean = false,
    ) {
        val bgAlpha = if (dimmed) (box.config.opacity * 0.45) else box.config.opacity
        val bg = ColorMath.multiplyAlpha(palette.surface, bgAlpha)
        val border = when {
            highlightBorder -> palette.accent
            dimmed -> ColorMath.multiplyAlpha(palette.border, 0.5)
            else -> palette.border
        }
        val scale = box.effectiveScale.coerceIn(HudLayoutMath.MIN_AUTO_SCALE, HudLayoutMath.MAX_USER_SCALE).toFloat()
        val lineStep = font.lineHeight + 2
        val appearance = BazaarFlipperClient.appConfig.appearance

        // Draw HUD box theme image in untransformed screen coordinates so scissor clipping stays exact
        val drewHudImage = appearance.themeImageOnHud &&
            appearance.themeImageFile.isNotBlank() &&
            ThemeImageManager.renderImageBackground(
                graphics = graphics,
                x = box.rect.x,
                y = box.rect.y,
                width = box.rect.width,
                height = box.rect.height,
                appearance = appearance,
                scrimBaseColor = palette.surface,
                cornerStyle = cornerStyle,
                imageAlpha = bgAlpha,
            )

        McGuiCompat.withPose(graphics) {
            val pose = graphics.pose()
            pose.translate(box.rect.x.toFloat(), box.rect.y.toFloat())
            pose.scale(scale, scale)
            if (!drewHudImage) {
                McGuiCompat.drawRoundedRect(graphics, 0, 0, box.baseWidth, box.baseHeight, bg, cornerStyle)
            }
            if (box.config.showBorder || highlightBorder) {
                McGuiCompat.drawRoundedOutline(graphics, 0, 0, box.baseWidth, box.baseHeight, border, cornerStyle)
            }
            var textY = PADDING
            for ((text, color) in box.lines) {
                val drawCol = if (dimmed) ColorMath.multiplyAlpha(color, 0.5) else color
                val clipped = McGuiCompat.ellipsize(font, text, box.baseWidth - PADDING * 2)
                McGuiCompat.text(graphics, font, clipped, PADDING, textY, drawCol, shadow = false)
                textY += lineStep
            }
            if (box.sparklineSeries.isNotEmpty()) {
                val sparkX = PADDING
                val sparkY = textY + SPARKLINE_GAP - 2
                val sparkW = (box.baseWidth - PADDING * 2).coerceAtLeast(16)
                val sparkH = SPARKLINE_HEIGHT
                val sparkBg = ColorMath.multiplyAlpha(palette.raisedSurface, if (dimmed) 0.25 else 0.55)
                graphics.fill(sparkX, sparkY, sparkX + sparkW, sparkY + sparkH, sparkBg)
                val layout = ProfitSparklineMath.compute(box.sparklineSeries, sparkW, sparkH)
                val baseCol = ColorMath.multiplyAlpha(palette.border, if (dimmed) 0.3 else 0.65)
                graphics.fill(sparkX, sparkY + layout.baselineY, sparkX + sparkW, sparkY + layout.baselineY + 1, baseCol)
                val upCol = if (dimmed) ColorMath.multiplyAlpha(palette.bazaarProfit, 0.5) else palette.bazaarProfit
                val downCol = if (dimmed) ColorMath.multiplyAlpha(palette.error, 0.5) else palette.error
                for (seg in layout.segments) {
                    drawPixelLine(
                        graphics = graphics,
                        x0 = sparkX + seg.x0,
                        y0 = sparkY + seg.y0,
                        x1 = sparkX + seg.x1,
                        y1 = sparkY + seg.y1,
                        color = if (seg.isPositive) upCol else downCol,
                    )
                }
            }
        }
    }

    private fun drawPixelLine(
        graphics: GuiGraphicsExtractor,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        color: Int,
    ) {
        var cx = x0
        var cy = y0
        val dx = kotlin.math.abs(x1 - x0)
        val dy = kotlin.math.abs(y1 - y0)
        val sx = if (x0 < x1) 1 else -1
        val sy = if (y0 < y1) 1 else -1
        var err = dx - dy
        while (true) {
            graphics.fill(cx, cy, cx + 1, cy + 1, color)
            if (cx == x1 && cy == y1) break
            val e2 = 2 * err
            if (e2 > -dy) {
                err -= dy
                cx += sx
            }
            if (e2 < dx) {
                err += dx
                cy += sy
            }
        }
    }

    fun formatDuration(seconds: Double): String {
        val totalSec = if (seconds.isFinite() && seconds > 0.0) seconds.toLong() else 0L
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return when {
            hrs > 0L -> String.format(Locale.US, "%dh %02dm %02ds", hrs, mins, secs)
            mins > 0L -> String.format(Locale.US, "%dm %02ds", mins, secs)
            else -> "${secs}s"
        }
    }

    fun isContainerOverlayScreen(screen: Screen?): Boolean =
        screen is AbstractContainerScreen<*> || screen is AbstractSignEditScreen

    /**
     * Returns true when HUD boxes should be rendered on top of an open container/sign screen via
     * [ContainerOverlayController] instead of underneath on the base HUD layer: only during
     * active unpaused automation or while No-Render is suppressing the 3D world.
     */
    fun shouldUseContainerOverlay(
        isContainerOrSignScreen: Boolean,
        isAutomationRunning: Boolean,
        isAutomationPaused: Boolean,
        isNoRenderSuppressed: Boolean,
    ): Boolean = isContainerOrSignScreen && (isNoRenderSuppressed || (isAutomationRunning && !isAutomationPaused))

    /** Safe centered exclusion rect for a container chest (up to 6 rows) or sign edit screen. */
    fun containerExclusionRect(screenW: Int, screenH: Int, isSignScreen: Boolean): HudRect =
        if (isSignScreen) {
            val w = 148
            val h = 124
            HudRect((screenW - w) / 2, 34, w, h)
        } else {
            val w = 184
            val h = 226
            HudRect((screenW - w) / 2, (screenH - h) / 2, w, h)
        }

    fun filterNonOverlappingBoxes(
        boxes: List<HudBoxRenderData>,
        exclusion: HudRect,
    ): List<HudBoxRenderData> = boxes.filterNot { it.rect.intersects(exclusion) }

    fun hasAnyVisibleActiveBox(hudCfg: HudLayoutConfig): Boolean =
        HudBoxId.entries.any { id -> id !in failedElements && elementConfig(hudCfg, id).visible }

    fun shouldRenderOverlay(
        hudCfg: HudLayoutConfig,
        isHudHidden: Boolean,
        isDebugScreenShown: Boolean,
        hasOpenScreen: Boolean,
        isAutomationRunning: Boolean,
    ): Boolean {
        if (!hudCfg.enabled) return false
        if (hudCfg.hideInF1 && isHudHidden) return false
        if (hudCfg.hideInF3 && isDebugScreenShown) return false
        if (hudCfg.hideInMenus && hasOpenScreen) return false
        if (hudCfg.hideWhenIdle && !isAutomationRunning) return false
        return true
    }

    fun shouldRenderBaseHud(client: Minecraft): Boolean {
        if (client.player == null) return false
        val screen = client.gui.screen()
        val isRunning = BazaarClientController.automation.isRunning()
        val isPaused = BazaarClientController.isPaused()
        if (shouldUseContainerOverlay(
                isContainerOrSignScreen = isContainerOverlayScreen(screen),
                isAutomationRunning = isRunning,
                isAutomationPaused = isPaused,
                isNoRenderSuppressed = NoRenderController.isRenderingSuppressed(),
            )
        ) {
            return false
        }
        return shouldRenderOverlay(
            hudCfg = BazaarFlipperClient.appConfig.hud,
            isHudHidden = McGuiCompat.isHudHidden(client),
            isDebugScreenShown = McGuiCompat.isDebugScreenShown(client),
            hasOpenScreen = screen != null,
            isAutomationRunning = isRunning,
        )
    }

    /**
     * Renders non-overlapping HUD panels on top of an open container/sign screen when active
     * unpaused automation or No-Render is running. Returns the rects actually rendered so callers
     * can avoid placing hints over them.
     */
    fun renderOnContainerScreen(
        client: Minecraft,
        screen: Screen,
        graphics: GuiGraphicsExtractor,
    ): List<HudRect> {
        if (client.player == null) return emptyList()
        val isRunning = BazaarClientController.automation.isRunning()
        val isPaused = BazaarClientController.isPaused()
        if (!shouldUseContainerOverlay(
                isContainerOrSignScreen = isContainerOverlayScreen(screen),
                isAutomationRunning = isRunning,
                isAutomationPaused = isPaused,
                isNoRenderSuppressed = NoRenderController.isRenderingSuppressed(),
            )
        ) {
            return emptyList()
        }
        val hudCfg = BazaarFlipperClient.appConfig.hud
        if (!shouldRenderOverlay(
                hudCfg = hudCfg,
                isHudHidden = McGuiCompat.isHudHidden(client),
                isDebugScreenShown = McGuiCompat.isDebugScreenShown(client),
                hasOpenScreen = true,
                isAutomationRunning = isRunning,
            )
        ) {
            return emptyList()
        }
        val exclusion = containerExclusionRect(
            screenW = client.window.guiScaledWidth,
            screenH = client.window.guiScaledHeight,
            isSignScreen = screen is AbstractSignEditScreen,
        )
        return renderVisibleBoxes(client, graphics, hudCfg, exclusion = exclusion)
    }

    fun computeCurrentBaseBoxRects(client: Minecraft): List<HudRect> {
        if (!shouldRenderBaseHud(client)) return emptyList()
        val hudCfg = BazaarFlipperClient.appConfig.hud
        val palette = BazaarClientController.activeThemePalette()
        return computeBoxes(
            screenW = client.window.guiScaledWidth,
            screenH = client.window.guiScaledHeight,
            font = McGuiCompat.activeFont(client.font),
            layout = hudCfg,
            palette = palette,
            includeHidden = false,
            samplePreview = false,
        ).filter { it.id !in failedElements }.map { it.rect }
    }

    private fun render(graphics: GuiGraphicsExtractor) {
        val client = Minecraft.getInstance()
        if (!shouldRenderBaseHud(client)) return
        renderVisibleBoxes(client, graphics, BazaarFlipperClient.appConfig.hud, exclusion = null)
    }

    private fun renderVisibleBoxes(
        client: Minecraft,
        graphics: GuiGraphicsExtractor,
        hudCfg: HudLayoutConfig,
        exclusion: HudRect?,
    ): List<HudRect> {
        val appCfg = BazaarFlipperClient.appConfig
        val palette = BazaarClientController.activeThemePalette()
        val cornerStyle = if (appCfg.appearance.roundedCorners) CornerStyle.ROUNDED else CornerStyle.SQUARE
        val font = McGuiCompat.activeFont(client.font)
        val screenW = client.window.guiScaledWidth
        val screenH = client.window.guiScaledHeight

        val allBoxes = computeBoxes(screenW, screenH, font, hudCfg, palette, includeHidden = false, samplePreview = false)
        val boxes = if (exclusion != null) filterNonOverlappingBoxes(allBoxes, exclusion) else allBoxes
        val rendered = ArrayList<HudRect>(boxes.size)
        for (box in boxes) {
            if (box.id in failedElements) continue
            try {
                renderBox(graphics, font, box, palette, cornerStyle)
                rendered.add(box.rect)
            } catch (ex: Exception) {
                failedElements.add(box.id)
                ModTelemetry.error("hud", "Disabled failing HUD element ${box.id}: ${ex.message}", ex)
            }
        }
        return rendered
    }

    private fun buildLines(
        id: HudBoxId,
        palette: ThemePalette,
        elCfg: HudElementConfig,
        samplePreview: Boolean,
    ): List<Pair<String, Int>> {
        val cfg = BazaarFlipperClient.config
        val analysis = BazaarClientController.latestAnalysis()
        val autoStatus = BazaarClientController.automation.status()
        val profit = BazaarClientController.profitLedger.snapshot(cfg.dailyBazaarLimitCoins)
        val pred = BazaarClientController.latestPrediction()
        val purseLabel = BazaarClientController.livePurse()?.let { BazaarClientController.formatCompact(it) } ?: if (samplePreview) "120M" else "?"
        val navShort = when (cfg.bazaarNavigationMode) {
            BazaarNavigationMode.DIRECT_COMMAND -> "DIR"
            BazaarNavigationMode.MENU_TRAVERSAL -> "MENU"
            BazaarNavigationMode.SEARCH_SIGN -> "SRCH"
        }

        return when (id) {
            HudBoxId.STATUS_FLIPS -> {
                val lines = ArrayList<Pair<String, Int>>(elCfg.rowCount + 2)
                val stateTag = when {
                    autoStatus.paused -> "PAUSED"
                    autoStatus.thinkRemainingSec > 0 -> "THINK ${autoStatus.thinkRemainingSec}s"
                    autoStatus.cooldownRemainingSec > 0 -> "CD ${autoStatus.cooldownRemainingSec}s"
                    autoStatus.mode == AutomationMode.IDLE -> "IDLE"
                    else -> autoStatus.mode.name
                }
                lines.add("Bazaar [$stateTag] | $purseLabel | ${cfg.flipStyle}" to palette.accent)
                val top = analysis?.passingCandidates?.take(elCfg.rowCount.coerceIn(1, 8)).orEmpty()
                if (top.isEmpty() && samplePreview) {
                    lines.add("1. Booster Cookie 560k 4% 32M/h" to palette.bazaarProfit)
                    lines.add("2. Griffin Feather 6.2k 5% 6.1M/h" to palette.primaryText)
                } else if (top.isEmpty()) {
                    lines.add("Waiting for verified quotes..." to palette.mutedText)
                } else {
                    top.forEachIndexed { idx, c ->
                        val est = c.estimatedProfitPerHour?.let { "${BazaarClientController.formatCompact(it)}/h" } ?: "?"
                        val row = String.format(Locale.US, "%d. %s %.1f%% %s", idx + 1, c.displayName, c.netMarginPercent, est)
                        lines.add(row to if (idx == 0) palette.bazaarProfit else palette.primaryText)
                    }
                }
                lines.add("[G] Start/Stop  [P] Pause  [K] Stop  [B] Menu" to palette.mutedText)
                lines
            }
            HudBoxId.ACTIVE_ORDERS -> {
                val lines = ArrayList<Pair<String, Int>>(5)
                val (buyCnt, sellCnt) = BazaarClientController.automation.activeBuyAndSellCounts()
                val quarCnt = BazaarClientController.automation.orderTracker.activeQuarantinedCount()
                val slotCap = if (cfg.dynamicSlotScalingEnabled) {
                    cfg.bazaarFlipperUpgrade.maxBazaarOrderSlots
                } else {
                    cfg.effectiveMaxActiveOrders
                }
                val ordersHeader = if (samplePreview && autoStatus.activeOrdersCount == 0) {
                    "16/$slotCap slots · 9B · 7S · 2 quar"
                } else {
                    val quarPart = if (quarCnt > 0) " · $quarCnt quar" else ""
                    "${autoStatus.activeOrdersCount}/$slotCap slots · ${buyCnt}B · ${sellCnt}S$quarPart"
                }
                lines.add(ordersHeader to palette.accent)
                val remUnwindMin = BazaarClientController.autoUnwindGuard.remainingMinutes(cfg.sessionAutoUnwindMinutes)
                when {
                    BazaarClientController.autoRecovery.isActive() -> {
                        val recWait = BazaarClientController.autoRecovery.remainingWaitSeconds()
                        val recText = if (recWait > 0) "Auto-recovery in ${recWait}s" else "Auto-recovering (${BazaarClientController.autoRecovery.state.name.lowercase()})"
                        lines.add(recText to palette.info)
                    }
                    autoStatus.dailyLimitPaused -> lines.add("Daily limit reached" to palette.warning)
                    autoStatus.marketDataStale -> lines.add("Market data stale (buys paused)" to palette.staleData)
                    autoStatus.paused -> lines.add("Paused — orders kept open" to palette.warning)
                    autoStatus.cooldownRemainingSec > 0 -> lines.add("Cooldown: ${autoStatus.cooldownRemainingSec}s" to palette.warning)
                    autoStatus.thinkRemainingSec > 0 -> lines.add("Thinking: ${autoStatus.thinkRemainingSec}s" to palette.info)
                    remUnwindMin != null -> lines.add("Auto-unwind in ${remUnwindMin}m · ${autoStatus.step}" to palette.primaryText)
                    else -> lines.add("Step: ${autoStatus.step}" to palette.primaryText)
                }
                val slots = BazaarClientController.freeInventorySlots()
                lines.add(
                    if (slots <= 0) "Inventory full (buys paused)" to palette.error
                    else "Free slots: $slots/36" to palette.mutedText,
                )
                val outdated = BazaarClientController.outdatedOrders().take(2)
                for (o in outdated) {
                    val side = if (o.side.equals("BUY", ignoreCase = true)) "B" else "S"
                    lines.add(String.format(Locale.US, "OUTDATED %s %s -%.1fc (#%d)", side, o.itemName, o.outbidByCoins, o.ordersAhead) to palette.warning)
                }
                lines
            }
            HudBoxId.SESSION_PROFIT -> {
                val lines = ArrayList<Pair<String, Int>>(6)
                val profitCol = when {
                    profit.sessionRealizedProfit < 0.0 -> palette.error
                    profit.sessionRealizedProfit > 0.0 -> palette.bazaarProfit
                    else -> palette.mutedText
                }
                val rateLabel = if (profit.activeRunSeconds >= 10.0) {
                    "${BazaarClientController.formatSignedCompact(profit.realizedProfitPerHour)}/h"
                } else {
                    "0/h"
                }
                val runtimeStr = if (samplePreview && profit.activeRunSeconds < 1.0) {
                    "42m 18s"
                } else {
                    formatDuration(profit.activeRunSeconds)
                }
                lines.add("Profit: ${BazaarClientController.formatSignedCompact(profit.sessionRealizedProfit)} ($rateLabel)" to profitCol)
                lines.add("Runtime: $runtimeStr" to palette.primaryText)
                lines.add("Est: ${BazaarClientController.formatCompact(pred.conservativeCoinsPerHour)}-${BazaarClientController.formatCompact(pred.optimisticCoinsPerHour)}/h" to palette.info)
                val capSnap = BazaarClientController.capitalUtilizationSnapshot()
                if (capSnap != null) {
                    val deployedStr = BazaarClientController.formatCompact(capSnap.deployedCoins)
                    val totalStr = BazaarClientController.formatCompact(capSnap.totalPortfolioCoins)
                    val pctInt = capSnap.utilizationPercent.toInt()
                    lines.add("Deployed: $deployedStr/$totalStr ($pctInt%)" to palette.primaryText)
                    if (capSnap.bindingLimiter.isNotBlank()) {
                        lines.add("Cap: ${capSnap.bindingLimiter}" to palette.mutedText)
                    }
                } else if (samplePreview) {
                    lines.add("Deployed: 210M/1.0B (21%)" to palette.primaryText)
                    lines.add("Cap: 50M max/order" to palette.mutedText)
                }
                val hrsLeft = profit.estimatedHoursToDailyLimit?.let { String.format(Locale.US, " ~%.1fh", it) } ?: ""
                lines.add("Limit: ${BazaarClientController.formatCompact(profit.dailyLimitRemainingCoins)}$hrsLeft" to palette.mutedText)
                lines
            }
            HudBoxId.DATA_AGE -> {
                val snap = BazaarClientController.latestSnapshot()
                val ageText = snap?.let { "${it.ageMillis() / 1_000L}s ago" } ?: if (samplePreview) "4s ago" else "none"
                val stale = snap?.isStale(staleThresholdSec = BazaarFlipperClient.appConfig.dataSource.effectiveStaleDataThresholdSec) == true
                val syncSec = BazaarClientController.secondsUntilNextApiSync()
                val out = ArrayList<Pair<String, Int>>(3)
                out.add("${cfg.marketSourceMode}/$navShort • ${cfg.bazaarFlipperUpgrade.taxPercent}%" to palette.accent)
                out.add("BZ:${BazaarClientController.bazaarCount()} • $ageText" to if (stale) palette.staleData else palette.mutedText)
                if (syncSec > 0 || samplePreview) {
                    val s = if (syncSec > 0) syncSec else 11
                    out.add("Next API sync in ${s}s" to palette.info)
                }
                out
            }
        }
    }
}
