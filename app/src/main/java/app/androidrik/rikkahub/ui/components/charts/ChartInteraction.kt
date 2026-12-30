package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.CHART_DEFAULT_PALETTE_ARGB
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartScaleType
import app.androidrik.rikkahub.data.charts.ChartSeriesKind
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.effectiveComboKind
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal data class ChartPlotBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

internal data class ChartSeriesReadoutEntry(
    val seriesIndex: Int,
    val name: String,
    val valueText: String,
    val xValueText: String? = null,
    val colorArgb: Long,
)

internal sealed interface ChartSelection {
    data class PointSelection(
        val seriesIndex: Int,
        val categoryIndex: Int,
        val categoryLabel: String,
        val seriesName: String,
        val valueText: String,
        val xValueText: String? = null,
        val totalText: String? = null,
        val pointX: Float,
        val pointY: Float,
        val colorArgb: Long,
    ) : ChartSelection

    data class CategoryCrosshair(
        val categoryIndex: Int,
        val categoryLabel: String,
        val lineX: Float,
        val entries: List<ChartSeriesReadoutEntry>,
        val positiveTotalText: String? = null,
        val negativeTotalText: String? = null,
    ) : ChartSelection
}

/**
 * Filters hidden series out of [spec] while pinning each surviving series' original
 * palette color so toggling earlier legends never recolors subsequent series.
 */
internal fun filterVisibleSeries(
    spec: ChartModel,
    hiddenSeries: Set<Int>,
): Pair<ChartModel, List<Int>> {
    if (hiddenSeries.isEmpty() || spec.series.size <= 1) {
        return spec to spec.series.indices.toList()
    }
    val keptIndices = spec.series.indices.filter { it !in hiddenSeries }
    if (keptIndices.isEmpty()) {
        return spec to spec.series.indices.toList()
    }
    val combo = spec.style == ChartStyle.Combo
    val explicitKinds = spec.series.any { it.kind != null }
    val keptSeries = keptIndices.map { origIndex ->
        val s = spec.series[origIndex]
        s.copy(
            name = if (spec.style == ChartStyle.Boxplot || spec.style == ChartStyle.Bubble) s.name ?: "#${origIndex + 1}" else s.name,
            colorArgb = spec.seriesColorArgb(origIndex),
            kind = if (combo) s.effectiveComboKind(origIndex, explicitKinds) else s.kind,
        )
    }
    // Keep the original side when only right-axis lines remain, without an empty left axis.
    val left = if (combo && keptSeries.none { it.yAxisIndex == 0 }) spec.yAxis.copy(title = null) else spec.yAxis
    val right = spec.y2Axis?.takeIf { keptSeries.any { it.yAxisIndex == 1 } }
    if (spec.style == ChartStyle.Bubble) {
        return spec.copy(series = keptSeries, bubbleMaximum = spec.maxBubbleSize()) to keptIndices
    }
    return spec.copy(series = keptSeries, yAxis = left, y2Axis = right) to keptIndices
}

internal fun hitTestChartTap(
    spec: ChartModel,
    seriesNames: List<String>,
    bounds: ChartPlotBounds,
    tapX: Float,
    tapY: Float,
    density: Float = 2f,
): ChartSelection.PointSelection? {
    if (bounds.width <= 0f || bounds.height <= 0f || spec.series.isEmpty()) return null
    val outerPad = 14f * density
    if (tapX < bounds.left - outerPad || tapX > bounds.right + outerPad ||
        tapY < bounds.top - outerPad || tapY > bounds.bottom + outerPad
    ) return null

    if (spec.style == ChartStyle.Pie || spec.style == ChartStyle.Donut) {
        val values = spec.series.firstOrNull()?.values ?: return null
        val total = values.sum()
        if (total <= 0.0) return null
        val radius = (min(bounds.width, bounds.height) * 0.5f * PIE_RADIUS_FRACTION).coerceAtLeast(16f)
        val innerR = if (spec.style == ChartStyle.Donut) radius * DONUT_INNER_FRACTION else 0f
        val cx = bounds.left + bounds.width / 2f
        val cy = bounds.top + bounds.height / 2f
        val dx = tapX - cx
        val dy = tapY - cy
        val dist = hypot(dx, dy)
        if (dist > radius + outerPad || dist < innerR * 0.85f) return null
        val angleFromTop = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 90.0).let {
            if (it < 0.0) it + 360.0 else it
        }
        var acc = 0.0
        values.forEachIndexed { idx, v ->
            val sweep = (v / total * 360.0).coerceAtLeast(0.0)
            if (v <= 0.0) return@forEachIndexed
            if (angleFromTop <= acc + sweep || idx == values.lastIndex) {
                val pct = String.format(Locale.US, "%.1f%%", v / total * 100.0)
                val midRad = ((acc + sweep / 2.0) - 90.0) * PI / 180.0
                val midR = if (innerR > 0f) (innerR + radius) / 2f else radius * 0.62f
                return ChartSelection.PointSelection(
                    seriesIndex = 0,
                    categoryIndex = idx,
                    categoryLabel = spec.categoryLabel(idx),
                    seriesName = seriesNames.firstOrNull() ?: spec.series.first().name ?: "Series 1",
                    valueText = "${formatChartNumber(v, spec.yAxis.format)} ($pct)",
                    totalText = formatChartNumber(total, spec.yAxis.format),
                    pointX = cx + (cos(midRad) * midR).toFloat(),
                    pointY = cy + (sin(midRad) * midR).toFloat(),
                    colorArgb = CHART_DEFAULT_PALETTE_ARGB[idx % CHART_DEFAULT_PALETTE_ARGB.size],
                )
            }
            acc += sweep
        }
        return null
    }

    val geometry = spec.buildGeometry()
    val yScale = geometry.yScale
    val y2Scale = geometry.y2Scale
    fun yToPx(value: Double): Float = bounds.bottom - yScale.fraction(value) * bounds.height
    fun rightYToPx(value: Double): Float = bounds.bottom - (y2Scale ?: yScale).fraction(value) * bounds.height

    if (spec.style == ChartStyle.Scatter) {
        val xScale = geometry.xScale ?: return null
        fun xToPx(value: Double): Float = bounds.left + xScale.fraction(value) * bounds.width
        val maxDist = 48f * density
        var bestDist = Float.MAX_VALUE
        var best: ChartSelection.PointSelection? = null
        spec.series.forEachIndexed { sIdx, s ->
            val name = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" }
            val colorArgb = spec.seriesColorArgb(sIdx)
            s.points.forEachIndexed { pIdx, pt ->
                if (xScale.log && pt.x <= 0 || yScale.log && pt.y <= 0) return@forEachIndexed
                val px = xToPx(pt.x)
                val py = yToPx(pt.y)
                val dist = hypot(tapX - px, tapY - py)
                if (dist <= maxDist && dist < bestDist) {
                    bestDist = dist
                    val xTxt = formatChartNumber(pt.x, spec.xAxis.format)
                    val yTxt = formatChartNumber(pt.y, spec.yAxis.format)
                    best = ChartSelection.PointSelection(
                        seriesIndex = sIdx,
                        categoryIndex = pIdx,
                        categoryLabel = xTxt,
                        seriesName = name,
                        valueText = yTxt,
                        xValueText = xTxt,
                        totalText = null,
                        pointX = px,
                        pointY = py,
                        colorArgb = colorArgb,
                    )
                }
            }
        }
        return best
    }

    val count = geometry.categoryCount
    if (count <= 0) return null

    if (spec.style == ChartStyle.HorizontalBar) {
        val slot = bounds.height / count
        val catIdx = ((tapY - bounds.top) / slot).toInt().coerceIn(0, count - 1)
        val baseline = 0.0.coerceIn(yScale.min, yScale.max)
        fun xToPx(value: Double): Float = bounds.left + yScale.fraction(value) * bounds.width
        val basePx = xToPx(baseline)
        val groupHeight = slot * 0.72f
        val gap = barGap(groupHeight, spec.series.size, 2f * density)
        val barHeight = min((groupHeight - gap * (spec.series.size - 1)) / spec.series.size, 28f * density)
        val totalHeight = barHeight * spec.series.size + gap * (spec.series.size - 1)
        val groupTop = bounds.top + slot * (catIdx + 0.5f) - totalHeight / 2f
        var best: ChartSelection.PointSelection? = null
        var bestDist = Float.MAX_VALUE
        spec.series.forEachIndexed { sIdx, s ->
            val v = s.values.getOrNull(catIdx) ?: return@forEachIndexed
            val vx = xToPx(v)
            val cy = groupTop + sIdx * (barHeight + gap) + barHeight / 2f
            val left = min(basePx, vx)
            val right = max(basePx, vx)
            val dist = if (tapX in left..right && tapY in (cy - barHeight / 2f)..(cy + barHeight / 2f)) {
                abs(tapY - cy)
            } else {
                hypot(tapX - vx, tapY - cy)
            }
            if (dist < bestDist) {
                bestDist = dist
                best = ChartSelection.PointSelection(
                    seriesIndex = sIdx,
                    categoryIndex = catIdx,
                    categoryLabel = spec.categoryLabel(catIdx),
                    seriesName = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" },
                    valueText = formatChartNumber(v, spec.yAxis.format),
                    pointX = vx,
                    pointY = cy,
                    colorArgb = spec.seriesColorArgb(sIdx),
                )
            }
        }
        return best?.takeIf { bestDist <= 24f * density }
    }

    if (spec.style == ChartStyle.Radar) {
        if (count < 3) return null
        val cx = bounds.left + bounds.width / 2f
        val cy = bounds.top + bounds.height / 2f
        val radius = (min(bounds.width, bounds.height) * 0.5f * RADAR_RADIUS_FRACTION).coerceAtLeast(24f)
        if (hypot(tapX - cx, tapY - cy) > radius + outerPad * 1.5f) return null
        var best: ChartSelection.PointSelection? = null
        var bestDist = Float.MAX_VALUE
        for (idx in 0 until count) {
            val angle = -PI / 2.0 + 2.0 * PI * idx / count
            spec.series.forEachIndexed { sIdx, s ->
                val v = s.values.getOrNull(idx) ?: return@forEachIndexed
                val frac = yScale.fraction(v).coerceIn(0f, 1f)
                val px = cx + (cos(angle) * radius * frac).toFloat()
                val py = cy + (sin(angle) * radius * frac).toFloat()
                val d = hypot(tapX - px, tapY - py)
                if (d < bestDist) {
                    bestDist = d
                    best = ChartSelection.PointSelection(
                        seriesIndex = sIdx,
                        categoryIndex = idx,
                        categoryLabel = spec.categoryLabel(idx),
                        seriesName = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" },
                        valueText = formatChartNumber(v, spec.yAxis.format),
                        pointX = px,
                        pointY = py,
                        colorArgb = spec.seriesColorArgb(sIdx),
                    )
                }
            }
        }
        return if (bestDist <= max(radius, 48f * density)) best else null
    }

    if (spec.style == ChartStyle.StackedPercentBar) {
        val slot = bounds.width / count
        val catIdx = ((tapX - bounds.left) / slot).toInt().coerceIn(0, count - 1)
        val cx = bounds.left + slot * (catIdx + 0.5f)
        val barWidth = min(slot * 0.72f, 44f * density)
        if (abs(tapX - cx) > barWidth / 2f + 6f * density) return null
        val catSum = spec.series.sumOf { (it.values.getOrNull(catIdx) ?: 0.0).coerceAtLeast(0.0) }
        if (catSum <= 0.0) return null
        var accPct = 0.0
        var best: ChartSelection.PointSelection? = null
        var bestDist = Float.MAX_VALUE
        spec.series.forEachIndexed { sIdx, s ->
            val v = (s.values.getOrNull(catIdx) ?: return@forEachIndexed).coerceAtLeast(0.0)
            if (v == 0.0) return@forEachIndexed
            val pct = v / catSum * 100.0
            val startY = yToPx(accPct)
            val endY = yToPx((accPct + pct).coerceAtMost(100.0))
            accPct = (accPct + pct).coerceAtMost(100.0)
            val midY = (startY + endY) / 2f
            val dist = if (tapY in endY..startY) 0f else min(abs(tapY - endY), abs(tapY - startY))
            if (dist < bestDist) {
                bestDist = dist
                best = ChartSelection.PointSelection(
                    seriesIndex = sIdx,
                    categoryIndex = catIdx,
                    categoryLabel = spec.categoryLabel(catIdx),
                    seriesName = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" },
                    valueText = "${formatChartNumber(v, spec.yAxis.format)} (${String.format(Locale.US, "%.1f%%", pct)})",
                    totalText = formatChartNumber(catSum, spec.yAxis.format),
                    pointX = cx,
                    pointY = midY,
                    colorArgb = spec.seriesColorArgb(sIdx),
                )
            }
        }
        return best
    }

    if (spec.style == ChartStyle.Combo) {
        val slot = bounds.width / count
        val centerCat = ((tapX - bounds.left) / slot).toInt().coerceIn(0, count - 1)
        val hasExplicit = spec.series.any { it.kind != null }
        val bars = spec.series.indices.filter { spec.series[it].effectiveComboKind(it, hasExplicit) == ChartSeriesKind.Bar }
        val groupWidth = slot * 0.68f
        val gap = barGap(groupWidth, bars.size.coerceAtLeast(1), 2f * density)
        val width = min((groupWidth - gap * (bars.size - 1)) / bars.size.coerceAtLeast(1), 36f * density)
        val total = width * bars.size + gap * (bars.size - 1)
        val baseline = yToPx(0.0)
        var best: ChartSelection.PointSelection? = null
        var bestDist = Float.MAX_VALUE
        val range = max(0, centerCat - 1)..min(count - 1, centerCat + 1)
        for (catIdx in range) {
            val px = bounds.left + slot * (catIdx + 0.5f)
            spec.series.forEachIndexed { sIdx, s ->
                val v = s.values.getOrNull(catIdx) ?: return@forEachIndexed
                val isRight = s.yAxisIndex == 1 && y2Scale != null
                val py = if (isRight) rightYToPx(v) else yToPx(v)
                val bar = bars.indexOf(sIdx)
                val center = if (bar < 0) px else px - total / 2 + bar * (width + gap) + width / 2
                val dx = abs(tapX - center)
                val inside = bar >= 0 && dx <= width / 2 && tapY in min(baseline, py)..max(baseline, py)
                val distance = hypot(dx, tapY - py)
                // Lines are painted last. Prefer an actual marker hit over its underlying bar.
                val dist = when {
                    bar < 0 && distance <= 8f * density -> -2f
                    inside -> -1f
                    else -> distance
                }
                if (dist < bestDist) {
                    bestDist = dist
                    val fmt = if (isRight) spec.y2Axis?.format else spec.yAxis.format
                    best = ChartSelection.PointSelection(
                        seriesIndex = sIdx,
                        categoryIndex = catIdx,
                        categoryLabel = spec.categoryLabel(catIdx),
                        seriesName = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" },
                        valueText = formatChartNumber(v, fmt),
                        pointX = center,
                        pointY = py,
                        colorArgb = spec.seriesColorArgb(sIdx),
                    )
                }
            }
        }
        return best?.takeIf { bestDist <= 24f * density }
    }

    val slot = bounds.width / count
    val baseline = when {
        spec.style == ChartStyle.Line || spec.style == ChartStyle.Step || yScale.log -> yScale.min
        else -> 0.0.coerceIn(yScale.min, yScale.max)
    }
    val baselineY = yToPx(baseline)

    if (spec.style == ChartStyle.Bar || spec.style == ChartStyle.StackedBar) {
        val catIdx = ((tapX - bounds.left) / slot).toInt().coerceIn(0, count - 1)
        val stacked = spec.style == ChartStyle.StackedBar
        val seriesCount = if (stacked) 1 else spec.series.size
        val groupWidth = slot * 0.72f
        val gap = barGap(groupWidth, seriesCount, 2f * density)
        val barWidth = min((groupWidth - gap * (seriesCount - 1)) / seriesCount, 40f * density)
        val totalWidth = barWidth * seriesCount + gap * (seriesCount - 1)
        val groupLeft = bounds.left + slot * (catIdx + 0.5f) - totalWidth / 2f

        val padX = 6f * density
        val padY = 8f * density
        var posTotal = 0.0
        var negTotal = 0.0
        if (stacked) {
            for (s in spec.series) {
                val v = s.values.getOrNull(catIdx) ?: continue
                if (v >= 0) posTotal += v else negTotal += v
            }
        }

        var posSum = 0.0
        var negSum = 0.0
        var bestContained: ChartSelection.PointSelection? = null
        var bestContainedDist = Float.MAX_VALUE
        var bestFallback: ChartSelection.PointSelection? = null
        var bestFallbackDist = Float.MAX_VALUE

        spec.series.forEachIndexed { sIdx, s ->
            val v = s.values.getOrNull(catIdx) ?: return@forEachIndexed
            val start = if (v >= 0) posSum else negSum
            val end = start + v
            if (stacked) {
                if (v >= 0) posSum = end else negSum = end
            }
            val baseY = if (stacked) yToPx(start) else baselineY
            val valueY = yToPx(end)
            val left = if (stacked) groupLeft else groupLeft + sIdx * (barWidth + gap)
            val right = left + barWidth
            val top = min(valueY, baseY)
            val bottom = max(valueY, baseY)
            val centerX = (left + right) / 2f
            val centerY = if (stacked) (top + bottom) / 2f else valueY
            val name = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" }
            val totalText = if (stacked) {
                formatChartNumber(if (v >= 0) posTotal else negTotal, spec.yAxis.format)
            } else null
            val candidate = ChartSelection.PointSelection(
                seriesIndex = sIdx,
                categoryIndex = catIdx,
                categoryLabel = spec.categoryLabel(catIdx),
                seriesName = name,
                valueText = formatChartNumber(v, spec.yAxis.format),
                totalText = totalText,
                pointX = centerX,
                pointY = valueY,
                colorArgb = spec.seriesColorArgb(sIdx),
            )
            val dist = hypot(tapX - centerX, tapY - centerY)
            val insideX = tapX in (left - padX)..(right + padX)
            val insideY = tapY in (top - padY)..(bottom + padY)
            if (insideX && insideY && dist < bestContainedDist) {
                bestContainedDist = dist
                bestContained = candidate
            }
            if (dist < bestFallbackDist) {
                bestFallbackDist = dist
                bestFallback = candidate
            }
        }
        return bestContained ?: bestFallback?.takeIf { bestFallbackDist <= 24f * density }
    }

    // Line / Area / Step
    val centerCat = ((tapX - bounds.left) / slot).toInt().coerceIn(0, count - 1)
    val range = max(0, centerCat - 1)..min(count - 1, centerCat + 1)
    var bestDist = Float.MAX_VALUE
    var best: ChartSelection.PointSelection? = null
    for (catIdx in range) {
        val px = bounds.left + slot * (catIdx + 0.5f)
        spec.series.forEachIndexed { sIdx, s ->
            val v = s.values.getOrNull(catIdx) ?: return@forEachIndexed
            if (yScale.log && v <= 0) return@forEachIndexed
            val py = yToPx(v)
            val dist = hypot(tapX - px, tapY - py)
            if (dist < bestDist) {
                bestDist = dist
                val name = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" }
                best = ChartSelection.PointSelection(
                    seriesIndex = sIdx,
                    categoryIndex = catIdx,
                    categoryLabel = spec.categoryLabel(catIdx),
                    seriesName = name,
                    valueText = formatChartNumber(v, spec.yAxis.format),
                    pointX = px,
                    pointY = py,
                    colorArgb = spec.seriesColorArgb(sIdx),
                )
            }
        }
    }
    val threshold = max(slot, 48f * density)
    return if (bestDist <= threshold) best else null
}

internal fun hitTestChartCrosshair(
    spec: ChartModel,
    seriesNames: List<String>,
    bounds: ChartPlotBounds,
    xPx: Float,
    yPx: Float = (bounds.top + bounds.bottom) / 2f,
): ChartSelection.CategoryCrosshair? {
    if (bounds.width <= 0f || bounds.height <= 0f || spec.series.isEmpty()) return null
    if (spec.style == ChartStyle.Pie || spec.style == ChartStyle.Donut) return null

    val geometry = spec.buildGeometry()
    val yScale = geometry.yScale
    fun yToPx(value: Double): Float = bounds.bottom - yScale.fraction(value) * bounds.height

    if (spec.style == ChartStyle.Scatter) {
        val xScale = geometry.xScale ?: return null
        fun xToPx(value: Double): Float = bounds.left + xScale.fraction(value) * bounds.width
        var nearestX: Double? = null
        var nearestPx = bounds.left
        var bestDist = Float.MAX_VALUE
        var bestIndex = 0
        spec.series.forEach { s ->
            s.points.forEachIndexed { idx, pt ->
                if (xScale.log && pt.x <= 0 || yScale.log && pt.y <= 0) return@forEachIndexed
                val px = xToPx(pt.x)
                val dist = abs(xPx - px)
                if (dist < bestDist) {
                    bestDist = dist
                    nearestX = pt.x
                    nearestPx = px
                    bestIndex = idx
                }
            }
        }
        val targetX = nearestX ?: return null
        val xLabel = formatChartNumber(targetX, spec.xAxis.format)
        val entries = buildList {
            spec.series.forEachIndexed { sIdx, s ->
                // Keep the readout bounded to one entry per series even for thousands of equal X values.
                var countAtX = 0
                var low = Double.POSITIVE_INFINITY
                var high = Double.NEGATIVE_INFINITY
                for (point in s.points) {
                    if (point.x != targetX) continue
                    countAtX++
                    low = min(low, point.y)
                    high = max(high, point.y)
                }
                if (countAtX == 0) return@forEachIndexed
                val first = formatChartNumber(low, spec.yAxis.format)
                val range = if (low == high) first else "$first … ${formatChartNumber(high, spec.yAxis.format)}"
                add(
                    ChartSeriesReadoutEntry(
                        seriesIndex = sIdx,
                        name = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" },
                        valueText = if (countAtX == 1) first else "$range (n=$countAtX)",
                        xValueText = xLabel,
                        colorArgb = spec.seriesColorArgb(sIdx),
                    ),
                )
            }
        }
        if (entries.isEmpty()) return null
        return ChartSelection.CategoryCrosshair(
            categoryIndex = bestIndex,
            categoryLabel = xLabel,
            lineX = nearestPx.coerceIn(bounds.left, bounds.right),
            entries = entries,
        )
    }

    if (spec.style == ChartStyle.Pie || spec.style == ChartStyle.Donut) return null

    val count = geometry.categoryCount
    if (count <= 0) return null

    if (spec.style == ChartStyle.HorizontalBar) {
        val slot = bounds.height / count
        val clampedY = yPx.coerceIn(bounds.top, bounds.bottom - 0.001f)
        val catIdx = ((clampedY - bounds.top) / slot).toInt().coerceIn(0, count - 1)
        val lineY = bounds.top + slot * (catIdx + 0.5f)
        val entries = buildList {
            spec.series.forEachIndexed { sIdx, s ->
                val v = s.values.getOrNull(catIdx) ?: return@forEachIndexed
                add(
                    ChartSeriesReadoutEntry(
                        seriesIndex = sIdx,
                        name = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" },
                        valueText = formatChartNumber(v, spec.yAxis.format),
                        colorArgb = spec.seriesColorArgb(sIdx),
                    ),
                )
            }
        }
        if (entries.isEmpty()) return null
        return ChartSelection.CategoryCrosshair(
            categoryIndex = catIdx,
            categoryLabel = spec.categoryLabel(catIdx),
            lineX = lineY,
            entries = entries,
        )
    }

    if (spec.style == ChartStyle.Radar) {
        if (count < 3) return null
        val cx = bounds.left + bounds.width / 2f
        val cy = bounds.top + bounds.height / 2f
        val deg = ((atan2((yPx - cy).toDouble(), (xPx - cx).toDouble()) * 180.0 / PI) + 90.0).let {
            if (it < 0.0) it + 360.0 else it
        }
        val catIdx = (deg / (360.0 / count)).roundToInt() % count
        val entries = buildList {
            spec.series.forEachIndexed { sIdx, s ->
                val v = s.values.getOrNull(catIdx) ?: return@forEachIndexed
                add(
                    ChartSeriesReadoutEntry(
                        seriesIndex = sIdx,
                        name = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" },
                        valueText = formatChartNumber(v, spec.yAxis.format),
                        colorArgb = spec.seriesColorArgb(sIdx),
                    ),
                )
            }
        }
        if (entries.isEmpty()) return null
        return ChartSelection.CategoryCrosshair(
            categoryIndex = catIdx,
            categoryLabel = spec.categoryLabel(catIdx),
            lineX = cx,
            entries = entries,
        )
    }

    val slot = bounds.width / count
    val clampedX = xPx.coerceIn(bounds.left, bounds.right - 0.001f)
    val catIdx = ((clampedX - bounds.left) / slot).toInt().coerceIn(0, count - 1)
    val lineX = bounds.left + slot * (catIdx + 0.5f)
    var posSum = 0.0
    var negSum = 0.0
    var hasPos = false
    var hasNeg = false
    val catPctSum = if (spec.style == ChartStyle.StackedPercentBar) {
        spec.series.sumOf { (it.values.getOrNull(catIdx) ?: 0.0).coerceAtLeast(0.0) }
    } else 0.0
    val entries = buildList {
        spec.series.forEachIndexed { sIdx, s ->
            val v = s.values.getOrNull(catIdx) ?: return@forEachIndexed
            if (v >= 0) {
                posSum += v
                hasPos = true
            } else {
                negSum += v
                hasNeg = true
            }
            val fmt = if (spec.style == ChartStyle.Combo && s.yAxisIndex == 1) {
                spec.y2Axis?.format ?: spec.yAxis.format
            } else {
                spec.yAxis.format
            }
            val valTxt = if (spec.style == ChartStyle.StackedPercentBar && catPctSum > 0.0) {
                val pct = v.coerceAtLeast(0.0) / catPctSum * 100.0
                "${formatChartNumber(v, fmt)} (${String.format(Locale.US, "%.1f%%", pct)})"
            } else {
                formatChartNumber(v, fmt)
            }
            add(
                ChartSeriesReadoutEntry(
                    seriesIndex = sIdx,
                    name = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" },
                    valueText = valTxt,
                    colorArgb = spec.seriesColorArgb(sIdx),
                ),
            )
        }
    }
    if (entries.isEmpty()) return null
    val showStackTotals = spec.style == ChartStyle.StackedBar && entries.size > 1
    return ChartSelection.CategoryCrosshair(
        categoryIndex = catIdx,
        categoryLabel = spec.categoryLabel(catIdx),
        lineX = lineX,
        entries = entries,
        positiveTotalText = if (showStackTotals && hasPos) formatChartNumber(posSum, spec.yAxis.format) else null,
        negativeTotalText = if (showStackTotals && hasNeg) formatChartNumber(negSum, spec.yAxis.format) else null,
    )
}
