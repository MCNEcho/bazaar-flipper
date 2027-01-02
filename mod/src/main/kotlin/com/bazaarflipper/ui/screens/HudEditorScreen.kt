package com.bazaarflipper.ui.screens

import com.bazaarflipper.config.model.HudLayoutConfig
import com.bazaarflipper.ui.FlipHudOverlay
import com.bazaarflipper.ui.HudBoxId
import com.bazaarflipper.ui.compat.CornerStyle
import com.bazaarflipper.ui.compat.McGuiCompat
import com.bazaarflipper.ui.compat.McScreenAdapter
import com.bazaarflipper.ui.hud.HudLayoutMath
import com.bazaarflipper.ui.theme.ColorMath
import com.bazaarflipper.ui.theme.ThemePalette
import com.bazaarflipper.ui.widgets.ActionButtonWidget
import com.bazaarflipper.ui.widgets.ButtonVariant
import com.bazaarflipper.ui.widgets.WidgetRenderContext
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt

class HudEditorScreen(
    parent: Screen?,
    initialLayout: HudLayoutConfig,
    private val paletteProvider: () -> ThemePalette,
    private val cornerStyle: CornerStyle,
    private val reducedMotion: Boolean,
    private val onCommit: (HudLayoutConfig) -> Unit,
) : McScreenAdapter(parent, Component.translatable("bazaar_flipper.hud_editor.title")) {
    private var draft: HudLayoutConfig = initialLayout
    private var selectedId: HudBoxId = HudBoxId.STATUS_FLIPS
    private var draggingId: HudBoxId? = null
    private var dragOffsetX: Int = 0
    private var dragOffsetY: Int = 0
    private var guideX: Int? = null
    private var guideY: Int? = null
    private var lastFrameNanos: Long = System.nanoTime()

    private val toolbarButtons = ArrayList<ActionButtonWidget>()

    private fun tr(key: String): String = Component.translatable(key).string

    override fun init() {
        super.init()
        rebuildToolbar()
    }

    private fun rebuildToolbar() {
        toolbarButtons.clear()
        val selectedCfg = FlipHudOverlay.elementConfig(draft, selectedId)
        val btnH = 18
        val y = 6
        var x = 8

        fun addBtn(w: Int, label: String, variant: ButtonVariant = ButtonVariant.SECONDARY, onClick: () -> Unit) {
            if (x + w > width - 8) return
            toolbarButtons.add(ActionButtonWidget(x, y, w, btnH, label, variant, onClick = onClick))
            x += w + 4
        }

        addBtn(56, if (selectedCfg.visible) "Vis: ON" else "Vis: OFF") {
            updateSelected { it.copy(visible = !it.visible) }
            rebuildToolbar()
        }
        addBtn(26, "-") {
            updateSelected { it.copy(scale = (it.scale - 0.1).coerceIn(0.5, 2.5)) }
        }
        addBtn(26, "+") {
            updateSelected { it.copy(scale = (it.scale + 0.1).coerceIn(0.5, 2.5)) }
        }
        addBtn(64, tr("bazaar_flipper.hud_editor.reset_element")) {
            val defaultEl = FlipHudOverlay.elementConfig(HudLayoutConfig(), selectedId)
            draft = FlipHudOverlay.withElementConfig(draft, selectedId, defaultEl)
            rebuildToolbar()
        }
        addBtn(58, tr("bazaar_flipper.hud_editor.reset_all"), ButtonVariant.DANGER) {
            val defaults = HudLayoutConfig()
            draft = draft.copy(
                refScreenWidth = 0,
                refScreenHeight = 0,
                snapEnabled = defaults.snapEnabled,
                showGrid = defaults.showGrid,
                topFlips = defaults.topFlips,
                activeOrders = defaults.activeOrders,
                sessionProfit = defaults.sessionProfit,
                dataAge = defaults.dataAge,
            )
            FlipHudOverlay.resetCircuitBreaker()
            rebuildToolbar()
        }

        val doneW = 54
        val cancelW = 56
        toolbarButtons.add(
            ActionButtonWidget(width - 8 - doneW, y, doneW, btnH, tr("bazaar_flipper.settings.done"), ButtonVariant.PRIMARY) {
                FlipHudOverlay.resetCircuitBreaker()
                onCommit(draft)
                onClose()
            },
        )
        toolbarButtons.add(
            ActionButtonWidget(width - 12 - doneW - cancelW, y, cancelW, btnH, tr("bazaar_flipper.settings.cancel"), ButtonVariant.SECONDARY) {
                onClose()
            },
        )
    }

    private fun updateSelected(transform: (com.bazaarflipper.config.model.HudElementConfig) -> com.bazaarflipper.config.model.HudElementConfig) {
        val cur = FlipHudOverlay.elementConfig(draft, selectedId)
        draft = FlipHudOverlay.withElementConfig(draft, selectedId, transform(cur))
    }

    private fun currentBoxes(p: ThemePalette) =
        FlipHudOverlay.computeBoxes(
            screenW = width,
            screenH = height,
            font = font,
            layout = draft,
            palette = p,
            includeHidden = true,
            samplePreview = true,
            allowDeOverlap = draggingId == null,
        )

    /**
     * Converts all 4 boxes from their currently drawn positions into local nearest-anchor offsets
     * for the current editor viewport `(width, height)` before applying a drag or nudge. Prevents
     * legacy cross-screen offsets (like bundle #1's `-1799, -884`) from keeping proportional
     * inference active and making the dragged box jump on drop.
     */
    private fun normalizeAllBoxesToViewport(boxes: List<com.bazaarflipper.ui.HudBoxRenderData>) {
        if (draft.refScreenWidth == width && draft.refScreenHeight == height) return
        var normalized = draft.copy(refScreenWidth = width, refScreenHeight = height)
        for (b in boxes) {
            val anchor = HudLayoutMath.nearestAnchor(b.rect.x, b.rect.y, b.rect.width, b.rect.height, width, height)
            val (ox, oy) = HudLayoutMath.offsetFromPosition(
                anchor = anchor,
                x = b.rect.x,
                y = b.rect.y,
                boxW = b.rect.width,
                boxH = b.rect.height,
                screenW = width,
                screenH = height,
            )
            val storedX = HudLayoutMath.unscaleOffset(ox, b.autoScale)
            val storedY = HudLayoutMath.unscaleOffset(oy, b.autoScale)
            normalized = FlipHudOverlay.withElementConfig(
                normalized,
                b.id,
                b.config.copy(anchor = anchor, offsetX = storedX, offsetY = storedY),
            )
        }
        draft = normalized
    }

    override fun renderContent(
        graphics: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        delta: Float,
    ) {
        val now = System.nanoTime()
        val deltaSec = ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
        lastFrameNanos = now

        val p = paletteProvider()
        val ctx = WidgetRenderContext(p, cornerStyle, reducedMotion, deltaSec, font)

        // Subtle scrim
        graphics.fill(0, 0, width, height, ColorMath.multiplyAlpha(p.background, 0.45))

        // Snap guides
        guideX?.let { gx -> graphics.fill(gx, 0, gx + 1, height, ColorMath.multiplyAlpha(p.accent, 0.75)) }
        guideY?.let { gy -> graphics.fill(0, gy, width, gy + 1, ColorMath.multiplyAlpha(p.accent, 0.75)) }

        // Render all 4 HUD boxes
        val boxes = currentBoxes(p)
        for (box in boxes) {
            FlipHudOverlay.renderBox(
                graphics = graphics,
                font = font,
                box = box,
                palette = p,
                cornerStyle = cornerStyle,
                highlightBorder = box.id == selectedId,
                dimmed = !box.config.visible,
            )
            val tag = if (box.config.visible) box.id.label else "${box.id.label} (hidden)"
            McGuiCompat.text(graphics, font, tag, box.rect.x + 2, (box.rect.y - 10).coerceAtLeast(30), p.accent, shadow = false)
        }

        // Top toolbar background
        McGuiCompat.drawRoundedRect(graphics, 4, 2, width - 8, 26, p.surface, cornerStyle)
        McGuiCompat.drawRoundedOutline(graphics, 4, 2, width - 8, 26, p.border, cornerStyle)
        for (btn in toolbarButtons) {
            btn.render(graphics, ctx, mouseX, mouseY)
        }

        // Bottom hint strip
        val autoScale = boxes.firstOrNull()?.autoScale ?: 1.0
        val autoTag = if (autoScale < 0.99) " • Auto-fit ${(autoScale * 100.0).roundToInt()}%" else ""
        val hintText = McGuiCompat.ellipsize(font, "${selectedId.label}$autoTag • ${tr("bazaar_flipper.hud_editor.hint")}", width - 16)
        McGuiCompat.centeredText(graphics, font, hintText, width / 2, height - 14, p.primaryText, shadow = false)
    }

    override fun onMouseClicked(mouseX: Double, mouseY: Double, button: Int, doubleClick: Boolean): Boolean {
        for (btn in toolbarButtons) {
            if (btn.mouseClicked(mouseX, mouseY, button)) return true
        }
        if (button != 0) return false
        val p = paletteProvider()
        val hit = currentBoxes(p).asReversed().firstOrNull { it.rect.contains(mouseX, mouseY) }
        if (hit != null) {
            selectedId = hit.id
            draggingId = hit.id
            dragOffsetX = mouseX.toInt() - hit.rect.x
            dragOffsetY = mouseY.toInt() - hit.rect.y
            rebuildToolbar()
            McGuiCompat.playClickSound()
            return true
        }
        return false
    }

    override fun onMouseDragged(mouseX: Double, mouseY: Double, button: Int, deltaX: Double, deltaY: Double): Boolean {
        val dragId = draggingId ?: return false
        val p = paletteProvider()
        val boxes = currentBoxes(p)
        normalizeAllBoxesToViewport(boxes)
        val target = boxes.firstOrNull { it.id == dragId } ?: return false
        val siblings = boxes.filter { it.id != dragId }.map { it.rect }
        val shiftHeld = isShiftHeld()
        val snapped = HudLayoutMath.snapPosition(
            x = mouseX.toInt() - dragOffsetX,
            y = mouseY.toInt() - dragOffsetY,
            boxW = target.rect.width,
            boxH = target.rect.height,
            screenW = width,
            screenH = height,
            siblings = siblings,
            shiftHeld = shiftHeld,
        )
        guideX = snapped.guideX
        guideY = snapped.guideY
        val newAnchor = HudLayoutMath.nearestAnchor(
            x = snapped.x,
            y = snapped.y,
            boxW = target.rect.width,
            boxH = target.rect.height,
            screenW = width,
            screenH = height,
        )
        val (offX, offY) = HudLayoutMath.offsetFromPosition(
            anchor = newAnchor,
            x = snapped.x,
            y = snapped.y,
            boxW = target.rect.width,
            boxH = target.rect.height,
            screenW = width,
            screenH = height,
        )
        val storedOffX = HudLayoutMath.unscaleOffset(offX, target.autoScale)
        val storedOffY = HudLayoutMath.unscaleOffset(offY, target.autoScale)
        val curCfg = FlipHudOverlay.elementConfig(draft, dragId)
        draft = FlipHudOverlay.withElementConfig(
            draft.copy(refScreenWidth = width, refScreenHeight = height),
            dragId,
            curCfg.copy(anchor = newAnchor, offsetX = storedOffX, offsetY = storedOffY),
        )
        return true
    }

    override fun onMouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val was = draggingId != null
        draggingId = null
        guideX = null
        guideY = null
        return was
    }

    override fun onKeyPressed(scancode: Int, keycode: Int, modifiers: Int): Boolean {
        val step = if ((modifiers and InputConstants.MOD_SHIFT) != 0) 5 else 1
        when (scancode) {
            InputConstants.KEY_LEFT -> {
                nudgeSelected(-step, 0)
                return true
            }
            InputConstants.KEY_RIGHT -> {
                nudgeSelected(step, 0)
                return true
            }
            InputConstants.KEY_UP -> {
                nudgeSelected(0, -step)
                return true
            }
            InputConstants.KEY_DOWN -> {
                nudgeSelected(0, step)
                return true
            }
            InputConstants.KEY_ESCAPE -> {
                onClose()
                return true
            }
        }
        return false
    }

    private fun nudgeSelected(dx: Int, dy: Int) {
        val p = paletteProvider()
        val boxes = currentBoxes(p)
        normalizeAllBoxesToViewport(boxes)
        val box = boxes.firstOrNull { it.id == selectedId } ?: return
        val (nx, ny) = HudLayoutMath.clampOnScreen(
            x = box.rect.x + dx,
            y = box.rect.y + dy,
            boxW = box.rect.width,
            boxH = box.rect.height,
            screenW = width,
            screenH = height,
        )
        val newAnchor = HudLayoutMath.nearestAnchor(
            x = nx,
            y = ny,
            boxW = box.rect.width,
            boxH = box.rect.height,
            screenW = width,
            screenH = height,
        )
        val (offX, offY) = HudLayoutMath.offsetFromPosition(
            anchor = newAnchor,
            x = nx,
            y = ny,
            boxW = box.rect.width,
            boxH = box.rect.height,
            screenW = width,
            screenH = height,
        )
        val storedOffX = HudLayoutMath.unscaleOffset(offX, box.autoScale)
        val storedOffY = HudLayoutMath.unscaleOffset(offY, box.autoScale)
        val curCfg = FlipHudOverlay.elementConfig(draft, selectedId)
        draft = FlipHudOverlay.withElementConfig(
            draft.copy(refScreenWidth = width, refScreenHeight = height),
            selectedId,
            curCfg.copy(anchor = newAnchor, offsetX = storedOffX, offsetY = storedOffY),
        )
    }

    private fun isShiftHeld(): Boolean =
        InputConstants.isKeyDown(InputConstants.KEY_LSHIFT) ||
            InputConstants.isKeyDown(InputConstants.KEY_RSHIFT)
}
