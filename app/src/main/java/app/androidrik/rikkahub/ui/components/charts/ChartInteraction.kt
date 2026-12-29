package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartScaleType
import app.androidrik.rikkahub.data.charts.ChartStyle
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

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
    val keptSeries = keptIndices.map { origIndex ->
        val s = spec.series[origIndex]
        s.copy(colorArgb = s.colorArgb ?: spec.seriesColorArgb(origIndex))
    }
    return spec.copy(series = keptSeries) to keptIndices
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

    val geometry = spec.buildGeometry()
    val yScale = geometry.yScale
    fun yToPx(value: Double): Float = bounds.bottom - yScale.fraction(value) * bounds.height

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
        return bestContained ?: bestFallback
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
                val py = yToPx(pt.y)
                val dist = hypot(xPx - px, yPx - py)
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
                val match = s.points.minByOrNull { abs(it.x - targetX) }
                if (match != null && abs(xToPx(match.x) - nearestPx) <= 2f) {
                    add(
                        ChartSeriesReadoutEntry(
                            seriesIndex = sIdx,
                            name = seriesNames.getOrElse(sIdx) { s.name ?: "Series ${sIdx + 1}" },
                            valueText = formatChartNumber(match.y, spec.yAxis.format),
                            xValueText = formatChartNumber(match.x, spec.xAxis.format),
                            colorArgb = spec.seriesColorArgb(sIdx),
                        ),
                    )
                }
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

    val count = geometry.categoryCount
    if (count <= 0) return null
    val slot = bounds.width / count
    val clampedX = xPx.coerceIn(bounds.left, bounds.right - 0.001f)
    val catIdx = ((clampedX - bounds.left) / slot).toInt().coerceIn(0, count - 1)
    val lineX = bounds.left + slot * (catIdx + 0.5f)
    var posSum = 0.0
    var negSum = 0.0
    var hasPos = false
    var hasNeg = false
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
