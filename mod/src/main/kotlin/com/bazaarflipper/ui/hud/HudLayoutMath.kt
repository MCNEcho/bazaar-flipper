package com.bazaarflipper.ui.hud

import com.bazaarflipper.config.model.HudAnchor
import kotlin.math.abs
import kotlin.math.roundToInt

data class HudRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
) {
    val right: Int get() = x + width
    val bottom: Int get() = y + height
    val centerX: Int get() = x + width / 2
    val centerY: Int get() = y + height / 2

    fun contains(px: Double, py: Double): Boolean =
        px >= x && px < right && py >= y && py < bottom

    fun intersects(other: HudRect): Boolean =
        x < other.right && right > other.x && y < other.bottom && bottom > other.y
}

data class HudSnapResult(
    val x: Int,
    val y: Int,
    val guideX: Int?,
    val guideY: Int?,
)

data class HudBoxMeasure(
    val anchor: HudAnchor,
    val offsetX: Int,
    val offsetY: Int,
    val baseWidth: Int,
    val baseHeight: Int,
    val userScale: Double = 1.0,
    val visible: Boolean = true,
)

data class ResolvedHudBoxLayout(
    val rect: HudRect,
    val effectiveScale: Double,
    val autoScale: Double,
)

object HudLayoutMath {
    const val SNAP_PX = 6
    const val MIN_USER_SCALE = 0.5
    const val MAX_USER_SCALE = 2.5
    const val MIN_AUTO_SCALE = 0.30
    const val REF_SCREEN_WIDTH = 640
    const val REF_SCREEN_HEIGHT = 360

    fun scaledSize(
        baseW: Int,
        baseH: Int,
        scale: Double,
        minScale: Double = MIN_USER_SCALE,
    ): Pair<Int, Int> {
        val lo = minScale.coerceIn(0.1, MAX_USER_SCALE)
        val s = scale.coerceIn(lo, MAX_USER_SCALE)
        val minW = if (lo < MIN_USER_SCALE) 16 else 24
        val minH = if (lo < MIN_USER_SCALE) 12 else 16
        return (baseW * s).roundToInt().coerceAtLeast(minW) to (baseH * s).roundToInt().coerceAtLeast(minH)
    }

    fun scaleOffset(offset: Int, autoScale: Double): Int =
        if (autoScale >= 0.999) offset else (offset * autoScale).roundToInt()

    fun unscaleOffset(scaledOffset: Int, autoScale: Double): Int =
        if (autoScale >= 0.999 || autoScale <= 0.0) scaledOffset else (scaledOffset / autoScale).roundToInt()

    /**
     * Picks the nearest of the 9 screen anchors for a box placed at `(x, y)` so dragging a box
     * across the screen stores a small local offset instead of a huge cross-screen pixel offset
     * that would clamp to (0, 0) when the Minecraft window shrinks.
     */
    fun nearestAnchor(
        x: Int,
        y: Int,
        boxW: Int,
        boxH: Int,
        screenW: Int,
        screenH: Int,
    ): HudAnchor {
        val w = screenW.coerceAtLeast(1).toDouble()
        val h = screenH.coerceAtLeast(1).toDouble()
        val cx = (x + boxW / 2.0) / w
        val cy = (y + boxH / 2.0) / h
        val col = when {
            cx < 1.0 / 3.0 -> 0
            cx > 2.0 / 3.0 -> 2
            else -> 1
        }
        val row = when {
            cy < 1.0 / 3.0 -> 0
            cy > 2.0 / 3.0 -> 2
            else -> 1
        }
        return when (row * 3 + col) {
            0 -> HudAnchor.TOP_LEFT
            1 -> HudAnchor.TOP_CENTER
            2 -> HudAnchor.TOP_RIGHT
            3 -> HudAnchor.MIDDLE_LEFT
            4 -> HudAnchor.CENTER
            5 -> HudAnchor.MIDDLE_RIGHT
            6 -> HudAnchor.BOTTOM_LEFT
            7 -> HudAnchor.BOTTOM_CENTER
            else -> HudAnchor.BOTTOM_RIGHT
        }
    }

    private fun anchorCol(anchor: HudAnchor): Int = when (anchor) {
        HudAnchor.TOP_LEFT, HudAnchor.MIDDLE_LEFT, HudAnchor.BOTTOM_LEFT -> 0
        HudAnchor.TOP_CENTER, HudAnchor.CENTER, HudAnchor.BOTTOM_CENTER -> 1
        HudAnchor.TOP_RIGHT, HudAnchor.MIDDLE_RIGHT, HudAnchor.BOTTOM_RIGHT -> 2
    }

    private fun anchorRow(anchor: HudAnchor): Int = when (anchor) {
        HudAnchor.TOP_LEFT, HudAnchor.TOP_CENTER, HudAnchor.TOP_RIGHT -> 0
        HudAnchor.MIDDLE_LEFT, HudAnchor.CENTER, HudAnchor.MIDDLE_RIGHT -> 1
        HudAnchor.BOTTOM_LEFT, HudAnchor.BOTTOM_CENTER, HudAnchor.BOTTOM_RIGHT -> 2
    }

    /**
     * Infers the reference viewport that a saved HUD layout was authored on when explicit
     * `refScreenW`/`refScreenH` aren't recorded (e.g. legacy configs with large cross-screen
     * offsets like `offsetX = -1799, offsetY = -884`).
     */
    fun inferReferenceViewport(
        boxes: List<HudBoxMeasure>,
        screenW: Int,
        screenH: Int,
        refScreenW: Int = 0,
        refScreenH: Int = 0,
    ): Pair<Int, Int> {
        var rw = maxOf(screenW, refScreenW)
        var rh = maxOf(screenH, refScreenH)
        for (b in boxes) {
            val (uw, uh) = scaledSize(b.baseWidth, b.baseHeight, b.userScale)
            when (anchorCol(b.anchor)) {
                0 -> if (b.offsetX > 0) rw = maxOf(rw, b.offsetX + uw + 8)
                2 -> if (b.offsetX < 0) rw = maxOf(rw, -b.offsetX + uw + 8)
                1 -> if (abs(b.offsetX) > 0) rw = maxOf(rw, abs(b.offsetX) * 2 + uw + 16)
            }
            when (anchorRow(b.anchor)) {
                0 -> if (b.offsetY > 0) rh = maxOf(rh, b.offsetY + uh + 8)
                2 -> if (b.offsetY < 0) rh = maxOf(rh, -b.offsetY + uh + 8)
                1 -> if (abs(b.offsetY) > 0) rh = maxOf(rh, abs(b.offsetY) * 2 + uh + 16)
            }
        }
        return rw to rh
    }

    private fun resolveBoxOrigin(
        box: HudBoxMeasure,
        boxW: Int,
        boxH: Int,
        screenW: Int,
        screenH: Int,
        autoScale: Double,
        useProportionalRef: Boolean,
        refW: Int,
        refH: Int,
    ): Pair<Int, Int> {
        if (!useProportionalRef) {
            return resolvePosition(
                anchor = box.anchor,
                offsetX = scaleOffset(box.offsetX, autoScale),
                offsetY = scaleOffset(box.offsetY, autoScale),
                boxW = boxW,
                boxH = boxH,
                screenW = screenW,
                screenH = screenH,
            )
        }
        val (uw, uh) = scaledSize(box.baseWidth, box.baseHeight, box.userScale)
        val (origX, origY) = resolvePosition(
            anchor = box.anchor,
            offsetX = box.offsetX,
            offsetY = box.offsetY,
            boxW = uw,
            boxH = uh,
            screenW = refW,
            screenH = refH,
        )
        val refSpanX = (refW - uw).coerceAtLeast(1)
        val refSpanY = (refH - uh).coerceAtLeast(1)
        val normX = (origX.toDouble() / refSpanX.toDouble()).coerceIn(0.0, 1.0)
        val normY = (origY.toDouble() / refSpanY.toDouble()).coerceIn(0.0, 1.0)
        val targetX = (normX * (screenW - boxW).coerceAtLeast(0)).roundToInt()
        val targetY = (normY * (screenH - boxH).coerceAtLeast(0)).roundToInt()
        return clampOnScreen(targetX, targetY, boxW, boxH, screenW, screenH)
    }

    /**
     * Computes a unified responsive scale factor in [MIN_AUTO_SCALE, 1.0] for the visible HUD boxes
     * so panels keep full size on standard/fullscreen viewports (>= 640x360 GUI-scaled px) and
     * automatically shrink proportionally on smaller Minecraft windows without clumping together.
     */
    fun computeAutoScale(
        boxes: List<HudBoxMeasure>,
        screenW: Int,
        screenH: Int,
        enabled: Boolean = true,
        refScreenW: Int = 0,
        refScreenH: Int = 0,
    ): Double {
        if (!enabled || boxes.isEmpty() || screenW <= 0 || screenH <= 0) return 1.0

        val activeBoxes = boxes.filter { it.visible }.ifEmpty { boxes }
        val (inferredW, inferredH) = inferReferenceViewport(activeBoxes, screenW, screenH, refScreenW, refScreenH)
        val useProportionalRef = inferredW > screenW || inferredH > screenH
        val isShrunkViewport = useProportionalRef || screenW < REF_SCREEN_WIDTH || screenH < REF_SCREEN_HEIGHT

        var scale = minOf(
            1.0,
            screenW.toDouble() / REF_SCREEN_WIDTH.toDouble(),
            screenH.toDouble() / REF_SCREEN_HEIGHT.toDouble(),
        )

        val cellMaxW = Array(3) { IntArray(3) }
        val cellMaxH = Array(3) { IntArray(3) }
        for (box in activeBoxes) {
            val (uw, uh) = scaledSize(box.baseWidth, box.baseHeight, box.userScale)
            val r = anchorRow(box.anchor)
            val c = anchorCol(box.anchor)
            if (uw > cellMaxW[r][c]) cellMaxW[r][c] = uw
            if (uh > cellMaxH[r][c]) cellMaxH[r][c] = uh
        }

        // Fit each horizontal band (top / middle / bottom) with breathing room so opposite corners don't clump.
        for (r in 0..2) {
            val occupied = (0..2).count { cellMaxW[r][it] > 0 }
            val sumW = cellMaxW[r][0] + cellMaxW[r][1] + cellMaxW[r][2]
            if (sumW > 0) {
                val budgetW = if (occupied >= 2) screenW * 0.86 else screenW * 0.92
                scale = minOf(scale, budgetW / sumW.toDouble())
            }
        }

        // Fit each vertical column (left / center / right) so top & bottom boxes stay cleanly separated.
        for (c in 0..2) {
            val occupied = (0..2).count { cellMaxH[it][c] > 0 }
            val sumH = cellMaxH[0][c] + cellMaxH[1][c] + cellMaxH[2][c]
            if (sumH > 0) {
                val budgetH = if (occupied >= 2) screenH * 0.86 else screenH * 0.92
                scale = minOf(scale, budgetH / sumH.toDouble())
            }
        }

        scale = scale.coerceIn(MIN_AUTO_SCALE, 1.0)

        // Collision guard runs ONLY on genuinely shrunk viewports so intentional box overlaps on a
        // full-size screen never shrink the whole HUD. If shrinking still cannot separate the boxes,
        // keep preGuardScale instead of crushing everything to MIN_AUTO_SCALE.
        if (isShrunkViewport && activeBoxes.size >= 2) {
            val preGuardScale = scale
            var candidate = scale
            var resolvedCollision = false
            repeat(10) {
                val rects = activeBoxes.map { b ->
                    val eff = (b.userScale.coerceIn(MIN_USER_SCALE, MAX_USER_SCALE) * candidate)
                        .coerceIn(MIN_AUTO_SCALE, MAX_USER_SCALE)
                    val (w, h) = scaledSize(b.baseWidth, b.baseHeight, eff, minScale = MIN_AUTO_SCALE)
                    val (rx, ry) = resolveBoxOrigin(b, w, h, screenW, screenH, candidate, useProportionalRef, inferredW, inferredH)
                    HudRect(rx, ry, w, h)
                }
                var hasCollision = false
                outer@ for (i in rects.indices) {
                    for (j in i + 1 until rects.size) {
                        if (rects[i].intersects(rects[j])) {
                            hasCollision = true
                            break@outer
                        }
                    }
                }
                if (!hasCollision) {
                    resolvedCollision = true
                    return candidate
                }
                if (candidate <= MIN_AUTO_SCALE) return@repeat
                candidate = (candidate * 0.90).coerceAtLeast(MIN_AUTO_SCALE)
            }
            if (!resolvedCollision) {
                return preGuardScale
            }
        }

        return scale.coerceIn(MIN_AUTO_SCALE, 1.0)
    }

    /**
     * Resolves all visible HUD boxes with responsive scaling, proportional remapping for layouts
     * authored on larger screens (including legacy huge cross-screen offsets), and a final
     * anti-clump de-overlap pass on shrunk viewports so panels never stack onto (0, 0).
     */
    fun resolveResponsiveLayout(
        boxes: List<HudBoxMeasure>,
        screenW: Int,
        screenH: Int,
        autoResize: Boolean = true,
        refScreenW: Int = 0,
        refScreenH: Int = 0,
        allowDeOverlap: Boolean = true,
    ): List<ResolvedHudBoxLayout> {
        if (boxes.isEmpty()) return emptyList()
        val activeBoxes = boxes.filter { it.visible }.ifEmpty { boxes }
        val (inferredW, inferredH) = inferReferenceViewport(activeBoxes, screenW, screenH, refScreenW, refScreenH)
        val useProportionalRef = autoResize && (inferredW > screenW || inferredH > screenH)
        val isShrunkViewport = useProportionalRef || screenW < REF_SCREEN_WIDTH || screenH < REF_SCREEN_HEIGHT
        val autoScale = computeAutoScale(
            boxes = boxes,
            screenW = screenW,
            screenH = screenH,
            enabled = autoResize,
            refScreenW = refScreenW,
            refScreenH = refScreenH,
        )

        val resolved = ArrayList<ResolvedHudBoxLayout>(boxes.size)
        for (b in boxes) {
            val eff = (b.userScale.coerceIn(MIN_USER_SCALE, MAX_USER_SCALE) * autoScale)
                .coerceIn(if (autoResize) MIN_AUTO_SCALE else MIN_USER_SCALE, MAX_USER_SCALE)
            val (w, h) = scaledSize(
                baseW = b.baseWidth,
                baseH = b.baseHeight,
                scale = eff,
                minScale = if (autoResize) MIN_AUTO_SCALE else MIN_USER_SCALE,
            )
            val (rx, ry) = resolveBoxOrigin(b, w, h, screenW, screenH, autoScale, useProportionalRef, inferredW, inferredH)
            resolved.add(ResolvedHudBoxLayout(HudRect(rx, ry, w, h), effectiveScale = eff, autoScale = autoScale))
        }

        if (!autoResize || !allowDeOverlap || !isShrunkViewport || resolved.size < 2) return resolved

        // Anti-clump de-overlap pass runs only on visible boxes on shrunk viewports so intentional
        // placement on full-size windows (or hidden boxes in the editor) are never pushed around.
        val visibleIndices = boxes.indices.filter { boxes[it].visible }
        val order = visibleIndices.sortedWith(compareBy<Int> { resolved[it].rect.y }.thenBy { resolved[it].rect.x })
        val placed = ArrayList<HudRect>(visibleIndices.size)
        val gap = if (autoScale < 0.7) 2 else 4
        for (idx in order) {
            val cur = resolved[idx]
            var rect = cur.rect
            if (placed.any { it.intersects(rect) }) {
                var resolvedRect: HudRect? = null
                // Try nudging downward below any colliding box first (preserves vertical stacks).
                var candY = rect.y
                for (attempt in 0 until 8) {
                    val blocker = placed.firstOrNull { it.intersects(HudRect(rect.x, candY, rect.width, rect.height)) }
                        ?: run {
                            resolvedRect = HudRect(rect.x, candY, rect.width, rect.height)
                            break
                        }
                    val nextY = blocker.bottom + gap
                    if (nextY + rect.height <= screenH) {
                        candY = nextY
                    } else {
                        break
                    }
                }
                // Fallback: try placing to the right of the colliding box on the same band.
                if (resolvedRect == null) {
                    var candX = rect.x
                    for (attempt in 0 until 8) {
                        val blocker = placed.firstOrNull { it.intersects(HudRect(candX, rect.y, rect.width, rect.height)) }
                            ?: run {
                                resolvedRect = HudRect(candX, rect.y, rect.width, rect.height)
                                break
                            }
                        val nextX = blocker.right + gap
                        if (nextX + rect.width <= screenW) {
                            candX = nextX
                        } else {
                            break
                        }
                    }
                }
                // Fallback: try upward above the colliding box.
                if (resolvedRect == null) {
                    var candUpY = rect.y
                    for (attempt in 0 until 8) {
                        val blocker = placed.firstOrNull { it.intersects(HudRect(rect.x, candUpY, rect.width, rect.height)) }
                            ?: run {
                                resolvedRect = HudRect(rect.x, candUpY, rect.width, rect.height)
                                break
                            }
                        val nextY = blocker.y - gap - rect.height
                        if (nextY >= 0) {
                            candUpY = nextY
                        } else {
                            break
                        }
                    }
                }
                if (resolvedRect != null) {
                    rect = resolvedRect
                    resolved[idx] = cur.copy(rect = rect)
                }
            }
            placed.add(rect)
        }
        return resolved
    }

    fun clampOnScreen(
        x: Int,
        y: Int,
        boxW: Int,
        boxH: Int,
        screenW: Int,
        screenH: Int,
    ): Pair<Int, Int> {
        val maxX = (screenW - boxW).coerceAtLeast(0)
        val maxY = (screenH - boxH).coerceAtLeast(0)
        return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
    }

    fun resolvePosition(
        anchor: HudAnchor,
        offsetX: Int,
        offsetY: Int,
        boxW: Int,
        boxH: Int,
        screenW: Int,
        screenH: Int,
    ): Pair<Int, Int> {
        val baseX = when (anchor) {
            HudAnchor.TOP_LEFT, HudAnchor.MIDDLE_LEFT, HudAnchor.BOTTOM_LEFT -> 0
            HudAnchor.TOP_CENTER, HudAnchor.CENTER, HudAnchor.BOTTOM_CENTER -> (screenW - boxW) / 2
            HudAnchor.TOP_RIGHT, HudAnchor.MIDDLE_RIGHT, HudAnchor.BOTTOM_RIGHT -> screenW - boxW
        }
        val baseY = when (anchor) {
            HudAnchor.TOP_LEFT, HudAnchor.TOP_CENTER, HudAnchor.TOP_RIGHT -> 0
            HudAnchor.MIDDLE_LEFT, HudAnchor.CENTER, HudAnchor.MIDDLE_RIGHT -> (screenH - boxH) / 2
            HudAnchor.BOTTOM_LEFT, HudAnchor.BOTTOM_CENTER, HudAnchor.BOTTOM_RIGHT -> screenH - boxH
        }
        return clampOnScreen(baseX + offsetX, baseY + offsetY, boxW, boxH, screenW, screenH)
    }

    fun offsetFromPosition(
        anchor: HudAnchor,
        x: Int,
        y: Int,
        boxW: Int,
        boxH: Int,
        screenW: Int,
        screenH: Int,
    ): Pair<Int, Int> {
        val baseX = when (anchor) {
            HudAnchor.TOP_LEFT, HudAnchor.MIDDLE_LEFT, HudAnchor.BOTTOM_LEFT -> 0
            HudAnchor.TOP_CENTER, HudAnchor.CENTER, HudAnchor.BOTTOM_CENTER -> (screenW - boxW) / 2
            HudAnchor.TOP_RIGHT, HudAnchor.MIDDLE_RIGHT, HudAnchor.BOTTOM_RIGHT -> screenW - boxW
        }
        val baseY = when (anchor) {
            HudAnchor.TOP_LEFT, HudAnchor.TOP_CENTER, HudAnchor.TOP_RIGHT -> 0
            HudAnchor.MIDDLE_LEFT, HudAnchor.CENTER, HudAnchor.MIDDLE_RIGHT -> (screenH - boxH) / 2
            HudAnchor.BOTTOM_LEFT, HudAnchor.BOTTOM_CENTER, HudAnchor.BOTTOM_RIGHT -> screenH - boxH
        }
        return (x - baseX) to (y - baseY)
    }

    fun snapPosition(
        x: Int,
        y: Int,
        boxW: Int,
        boxH: Int,
        screenW: Int,
        screenH: Int,
        siblings: List<HudRect> = emptyList(),
        snapPx: Int = SNAP_PX,
        shiftHeld: Boolean = false,
    ): HudSnapResult {
        val (clampedX, clampedY) = clampOnScreen(x, y, boxW, boxH, screenW, screenH)
        if (shiftHeld || snapPx <= 0) {
            return HudSnapResult(clampedX, clampedY, null, null)
        }

        val xTargets = ArrayList<Int>(6 + siblings.size * 3)
        xTargets.add(0)
        xTargets.add(SNAP_PX)
        xTargets.add(screenW / 2)
        xTargets.add(screenW - SNAP_PX)
        xTargets.add(screenW)
        for (sib in siblings) {
            xTargets.add(sib.x)
            xTargets.add(sib.centerX)
            xTargets.add(sib.right)
        }

        val yTargets = ArrayList<Int>(6 + siblings.size * 3)
        yTargets.add(0)
        yTargets.add(SNAP_PX)
        yTargets.add(screenH / 2)
        yTargets.add(screenH - SNAP_PX)
        yTargets.add(screenH)
        for (sib in siblings) {
            yTargets.add(sib.y)
            yTargets.add(sib.centerY)
            yTargets.add(sib.bottom)
        }

        var bestX = clampedX
        var bestDx = snapPx + 1
        var guideX: Int? = null
        for (target in xTargets) {
            // Left edge, center, right edge
            val dxLeft = abs(clampedX - target)
            if (dxLeft < bestDx) {
                bestDx = dxLeft
                bestX = target
                guideX = target
            }
            val dxCenter = abs((clampedX + boxW / 2) - target)
            if (dxCenter < bestDx) {
                bestDx = dxCenter
                bestX = target - boxW / 2
                guideX = target
            }
            val dxRight = abs((clampedX + boxW) - target)
            if (dxRight < bestDx) {
                bestDx = dxRight
                bestX = target - boxW
                guideX = target
            }
        }

        var bestY = clampedY
        var bestDy = snapPx + 1
        var guideY: Int? = null
        for (target in yTargets) {
            val dyTop = abs(clampedY - target)
            if (dyTop < bestDy) {
                bestDy = dyTop
                bestY = target
                guideY = target
            }
            val dyCenter = abs((clampedY + boxH / 2) - target)
            if (dyCenter < bestDy) {
                bestDy = dyCenter
                bestY = target - boxH / 2
                guideY = target
            }
            val dyBottom = abs((clampedY + boxH) - target)
            if (dyBottom < bestDy) {
                bestDy = dyBottom
                bestY = target - boxH
                guideY = target
            }
        }

        val (finalX, finalY) = clampOnScreen(bestX, bestY, boxW, boxH, screenW, screenH)
        return HudSnapResult(finalX, finalY, guideX, guideY)
    }
}

data class SparklineSegment(
    val x0: Int,
    val y0: Int,
    val x1: Int,
    val y1: Int,
    val isPositive: Boolean,
)

data class SparklineLayout(
    val baselineY: Int,
    val segments: List<SparklineSegment>,
    val minValue: Double,
    val maxValue: Double,
)

/**
 * Pure headless layout math for the compact Session Profit HUD sparkline.
 */
object ProfitSparklineMath {
    fun compute(series: List<Double>, width: Int, height: Int): SparklineLayout {
        val w = width.coerceAtLeast(4)
        val h = height.coerceAtLeast(4)
        val clean = series.filter { it.isFinite() }
        if (clean.isEmpty()) {
            return SparklineLayout(baselineY = h / 2, segments = emptyList(), minValue = 0.0, maxValue = 0.0)
        }
        var minVal = minOf(0.0, clean.min())
        var maxVal = maxOf(0.0, clean.max())
        val span = maxVal - minVal
        if (span < 1e-6) {
            minVal -= 1.0
            maxVal += 1.0
        }
        val effectiveSpan = maxVal - minVal
        val padY = 1
        val drawH = (h - padY * 2).coerceAtLeast(1)

        fun mapY(v: Double): Int {
            val norm = ((v - minVal) / effectiveSpan).coerceIn(0.0, 1.0)
            return (padY + ((1.0 - norm) * drawH)).roundToInt().coerceIn(0, h - 1)
        }

        val baselineY = mapY(0.0)
        if (clean.size == 1) {
            val y = mapY(clean[0])
            return SparklineLayout(
                baselineY = baselineY,
                segments = listOf(SparklineSegment(0, y, w - 1, y, clean[0] >= 0.0)),
                minValue = minVal,
                maxValue = maxVal,
            )
        }

        val segments = ArrayList<SparklineSegment>(clean.size - 1)
        val lastIdx = clean.size - 1
        for (i in 0 until lastIdx) {
            val x0 = ((i.toDouble() / lastIdx.toDouble()) * (w - 1)).roundToInt().coerceIn(0, w - 1)
            val x1 = (((i + 1).toDouble() / lastIdx.toDouble()) * (w - 1)).roundToInt().coerceIn(0, w - 1)
            val y0 = mapY(clean[i])
            val y1 = mapY(clean[i + 1])
            segments.add(
                SparklineSegment(
                    x0 = x0,
                    y0 = y0,
                    x1 = x1,
                    y1 = y1,
                    isPositive = clean[i + 1] >= clean[i],
                ),
            )
        }
        return SparklineLayout(
            baselineY = baselineY,
            segments = segments,
            minValue = minVal,
            maxValue = maxVal,
        )
    }
}
