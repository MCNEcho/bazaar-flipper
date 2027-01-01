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

object HudLayoutMath {
    const val SNAP_PX = 6

    fun scaledSize(baseW: Int, baseH: Int, scale: Double): Pair<Int, Int> {
        val s = scale.coerceIn(0.5, 2.5)
        return (baseW * s).roundToInt().coerceAtLeast(24) to (baseH * s).roundToInt().coerceAtLeast(16)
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
