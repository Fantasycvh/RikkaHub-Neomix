package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartSeriesKind
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.effectiveComboKind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal const val PIE_RADIUS_FRACTION = 0.88f
internal const val DONUT_INNER_FRACTION = 0.54f
internal const val RADAR_RADIUS_FRACTION = 0.64f

internal fun DrawScope.computeHorizontalBarPlot(
    spec: ChartModel,
    geometry: ChartGeometry,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    labelGap: Float,
): Triple<Rect, List<TextLayoutResult>, Float> {
    val xTicks = geometry.yScale.ticks.map { tick ->
        textMeasurer.measure(
            text = formatChartNumber(tick, spec.yAxis.format, geometry.yScale.tickDecimals),
            style = labelStyle,
            maxLines = 1,
        )
    }
    val count = geometry.categoryCount
    val sampleStep = max(1, (count + 23) / 24)
    val widestCat = if (count > 0) {
        (0 until count step sampleStep).maxOf { idx ->
            textMeasurer.measure(spec.categoryLabel(idx), labelStyle, maxLines = 1).size.width
        }
    } else 0
    val leftReserve = min(size.width * 0.36f, widestCat.toFloat() + labelGap).coerceAtLeast(36f)
    val lineHeight = textMeasurer.measure("0", labelStyle).size.height.toFloat()
    val rightPad = (xTicks.lastOrNull()?.size?.width?.div(2f) ?: 8f).coerceAtLeast(8f)
    val plot = Rect(
        left = leftReserve,
        top = 4.dp.toPx(),
        right = (size.width - rightPad).coerceAtLeast(leftReserve + 40f),
        bottom = (size.height - lineHeight - labelGap).coerceAtLeast(24f),
    )
    return Triple(plot, xTicks, leftReserve)
}

internal fun DrawScope.drawHorizontalBarsChart(
    spec: ChartModel,
    geometry: ChartGeometry,
    colors: List<Color>,
    plot: Rect,
    xTicks: List<TextLayoutResult>,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    gridColor: Color,
    axisColor: Color,
    labelGap: Float,
    path: Path,
) {
    val yScale = geometry.yScale
    fun xToPx(value: Double): Float = plot.left + yScale.fraction(value) * plot.width

    // Vertical gridlines & bottom value ticks
    yScale.ticks.forEachIndexed { idx, tick ->
        val x = xToPx(tick)
        drawLine(gridColor, Offset(x, plot.top), Offset(x, plot.bottom), 1.dp.toPx())
        val label = xTicks[idx]
        drawText(
            label,
            topLeft = Offset(
                (x - label.size.width / 2f).coerceIn(0f, max(0f, size.width - label.size.width)),
                plot.bottom + labelGap,
            ),
        )
    }

    val baseline = 0.0.coerceIn(yScale.min, yScale.max)
    val baselineX = xToPx(baseline)
    drawLine(axisColor, Offset(baselineX, plot.top), Offset(baselineX, plot.bottom), 1.dp.toPx())

    val count = geometry.categoryCount
    if (count <= 0) return
    val slot = plot.height / count
    val maxCatWidth = (plot.left - labelGap).toInt().coerceAtLeast(1)
    val stride = max(1, ceil(textMeasurer.measure("Ag", labelStyle).size.height * 1.15f / slot).toInt())

    for (idx in 0 until count step stride) {
        val label = textMeasurer.measure(
            text = spec.categoryLabel(idx),
            style = labelStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = maxCatWidth),
        )
        val centerY = plot.top + slot * (idx + 0.5f)
        drawText(
            label,
            topLeft = Offset(
                max(0f, plot.left - labelGap - label.size.width),
                (centerY - label.size.height / 2f).coerceIn(0f, max(0f, size.height - label.size.height)),
            ),
        )
    }

    val seriesCount = spec.series.size
    val groupHeight = slot * 0.72f
    val gap = barGap(groupHeight, seriesCount, 2.dp.toPx())
    val barHeight = ((groupHeight - gap * (seriesCount - 1)) / seriesCount).coerceAtMost(28.dp.toPx())
    val totalHeight = barHeight * seriesCount + gap * (seriesCount - 1)
    val corner = CornerRadius(min(4.dp.toPx(), barHeight / 2f))

    clipRect(plot.left, plot.top, plot.right, plot.bottom) {
        for (catIdx in 0 until count) {
            val groupTop = plot.top + slot * (catIdx + 0.5f) - totalHeight / 2f
            spec.series.forEachIndexed { sIdx, series ->
                val value = series.values.getOrNull(catIdx) ?: return@forEachIndexed
                val valueX = xToPx(value)
                if (valueX == baselineX) return@forEachIndexed
                val top = groupTop + sIdx * (barHeight + gap)
                val positive = valueX >= baselineX
                path.reset()
                path.addRoundRect(
                    RoundRect(
                        left = min(baselineX, valueX),
                        top = top,
                        right = max(baselineX, valueX),
                        bottom = top + barHeight,
                        topLeftCornerRadius = if (positive) CornerRadius.Zero else corner,
                        bottomLeftCornerRadius = if (positive) CornerRadius.Zero else corner,
                        topRightCornerRadius = if (positive) corner else CornerRadius.Zero,
                        bottomRightCornerRadius = if (positive) corner else CornerRadius.Zero,
                    ),
                )
                drawPath(path, colors.getOrElse(sIdx) { ChartPalette[sIdx % ChartPalette.size] })
            }
        }
    }
}

internal fun DrawScope.drawPieOrDonutChart(
    spec: ChartModel,
    plot: Rect,
    selectedCategoryIndex: Int?,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    surfaceColor: Color,
    inkColor: Color,
    path: Path,
) {
    val values = spec.series.firstOrNull()?.values ?: return
    val total = values.sum()
    if (total <= 0.0) return
    val radius = (min(plot.width, plot.height) * 0.5f * PIE_RADIUS_FRACTION).coerceAtLeast(16f)
    val donut = spec.style == ChartStyle.Donut
    val innerRadius = if (donut) radius * DONUT_INNER_FRACTION else 0f
    val cx = plot.left + plot.width / 2f
    val cy = plot.top + plot.height / 2f
    val popOut = 6.dp.toPx()

    var angle = -90f
    values.forEachIndexed { idx, v ->
        val fraction = (v / total).coerceAtLeast(0.0)
        val sweep = (fraction * 360.0).toFloat()
        if (sweep <= 0f) return@forEachIndexed
        val color = ChartPalette[idx % ChartPalette.size]
        val midAngle = angle + sweep / 2f
        val midRad = midAngle * PI / 180.0
        val selected = selectedCategoryIndex == idx
        val shift = if (selected) popOut else 0f
        val scx = cx + (cos(midRad) * shift).toFloat()
        val scy = cy + (sin(midRad) * shift).toFloat()

        if (sweep >= 359.95f) {
            if (donut) {
                path.reset()
                path.fillType = PathFillType.EvenOdd
                path.addOval(Rect(scx - radius, scy - radius, scx + radius, scy + radius))
                path.addOval(Rect(scx - innerRadius, scy - innerRadius, scx + innerRadius, scy + innerRadius))
                drawPath(path, color)
            } else {
                drawCircle(color, radius, Offset(scx, scy))
            }
        } else {
            path.reset()
            val outerRect = Rect(scx - radius, scy - radius, scx + radius, scy + radius)
            if (donut) {
                val innerRect = Rect(scx - innerRadius, scy - innerRadius, scx + innerRadius, scy + innerRadius)
                path.arcTo(outerRect, angle, sweep, true)
                path.arcTo(innerRect, angle + sweep, -sweep, false)
                path.close()
            } else {
                path.moveTo(scx, scy)
                path.arcTo(outerRect, angle, sweep, false)
                path.close()
            }
            drawPath(path, color)
            drawPath(path, surfaceColor, style = Stroke(width = 1.5.dp.toPx()))
        }

        if (fraction >= 0.08 && radius >= 44.dp.toPx()) {
            val labelR = if (donut) (innerRadius + radius) / 2f else radius * 0.62f
            val lx = scx + (cos(midRad) * labelR).toFloat()
            val ly = scy + (sin(midRad) * labelR).toFloat()
            val pctText = String.format(Locale.US, "%.0f%%", fraction * 100.0)
            val measured = textMeasurer.measure(
                pctText,
                labelStyle.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
            drawText(measured, topLeft = Offset(lx - measured.size.width / 2f, ly - measured.size.height / 2f))
        }
        angle += sweep
    }

    if (donut && innerRadius >= 24.dp.toPx()) {
        val maxCenterW = (innerRadius * 1.55f).toInt().coerceAtLeast(1)
        val centerTitle = if (selectedCategoryIndex != null && selectedCategoryIndex in values.indices) {
            val pct = values[selectedCategoryIndex] / total * 100.0
            "${spec.categoryLabel(selectedCategoryIndex)}\n${String.format(Locale.US, "%.1f%%", pct)}"
        } else {
            formatChartNumber(total, spec.yAxis.format)
        }
        val measured = textMeasurer.measure(
            text = centerTitle,
            style = labelStyle.copy(color = inkColor, fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = maxCenterW),
        )
        drawText(measured, topLeft = Offset(cx - measured.size.width / 2f, cy - measured.size.height / 2f))
    }
}

internal fun DrawScope.drawStackedPercentBarsChart(
    spec: ChartModel,
    geometry: ChartGeometry,
    colors: List<Color>,
    plot: Rect,
    slot: Float,
    path: Path,
    yToPx: (Double) -> Float,
) {
    val count = geometry.categoryCount
    val groupWidth = slot * 0.72f
    val barWidth = groupWidth.coerceAtMost(44.dp.toPx())
    for (catIdx in 0 until count) {
        val total = spec.series.sumOf { (it.values.getOrNull(catIdx) ?: 0.0).coerceAtLeast(0.0) }
        if (total <= 0.0) continue
        var accPct = 0.0
        val left = plot.left + slot * (catIdx + 0.5f) - barWidth / 2f
        spec.series.forEachIndexed { sIdx, s ->
            val v = (s.values.getOrNull(catIdx) ?: return@forEachIndexed).coerceAtLeast(0.0)
            if (v <= 0.0) return@forEachIndexed
            val endPct = (accPct + v / total * 100.0).coerceAtMost(100.0)
            val bottomY = yToPx(accPct)
            val topY = yToPx(endPct)
            accPct = endPct
            if (bottomY <= topY) return@forEachIndexed
            path.reset()
            path.addRect(Rect(left, topY, left + barWidth, bottomY))
            drawPath(path, colors[sIdx])
        }
    }
}

internal fun DrawScope.drawRadarChart(
    spec: ChartModel,
    geometry: ChartGeometry,
    colors: List<Color>,
    plot: Rect,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    gridColor: Color,
    axisColor: Color,
    path: Path,
    selection: ChartSelection?,
    surfaceColor: Color,
    crosshairColor: Color,
) {
    val count = geometry.categoryCount
    if (count < 3) return
    val cx = plot.left + plot.width / 2f
    val cy = plot.top + plot.height / 2f
    val radius = (min(plot.width, plot.height) * 0.5f * RADAR_RADIUS_FRACTION).coerceAtLeast(24f)
    val yScale = geometry.yScale

    fun vertex(axisIdx: Int, frac: Float): Offset {
        val angle = -PI / 2.0 + 2.0 * PI * axisIdx / count
        return Offset(
            cx + (cos(angle) * radius * frac).toFloat(),
            cy + (sin(angle) * radius * frac).toFloat(),
        )
    }

    // Concentric rings
    yScale.ticks.drop(1).forEach { tick ->
        val frac = yScale.fraction(tick).coerceIn(0f, 1f)
        if (frac <= 0f) return@forEach
        path.reset()
        for (i in 0 until count) {
            val pt = vertex(i, frac)
            if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
        }
        path.close()
        drawPath(path, gridColor, style = Stroke(width = 1.dp.toPx()))
    }

    // Radial spokes + outer labels
    val maxLabelW = (size.width * 0.28f).toInt().coerceAtLeast(1)
    val labelOffset = radius + 10.dp.toPx()
    for (i in 0 until count) {
        val edge = vertex(i, 1f)
        val isHighlightedSpoke = (selection is ChartSelection.CategoryCrosshair && selection.categoryIndex == i) ||
            (selection is ChartSelection.PointSelection && selection.categoryIndex == i)
        drawLine(
            color = if (isHighlightedSpoke) crosshairColor else axisColor.copy(alpha = 0.55f),
            start = Offset(cx, cy),
            end = edge,
            strokeWidth = if (isHighlightedSpoke) 2.dp.toPx() else 1.dp.toPx(),
        )
        val angle = -PI / 2.0 + 2.0 * PI * i / count
        val label = textMeasurer.measure(
            text = spec.categoryLabel(i),
            style = labelStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = maxLabelW),
        )
        val cosA = cos(angle).toFloat()
        val sinA = sin(angle).toFloat()
        val anchorX = cx + cosA * labelOffset
        val anchorY = cy + sinA * labelOffset
        val lx = when {
            cosA > 0.2f -> anchorX
            cosA < -0.2f -> anchorX - label.size.width
            else -> anchorX - label.size.width / 2f
        }.coerceIn(2f, max(2f, size.width - label.size.width - 2f))
        val ly = (anchorY - label.size.height / 2f).coerceIn(2f, max(2f, size.height - label.size.height - 2f))
        drawText(label, topLeft = Offset(lx, ly))
    }

    // Series polygons
    val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val dotR = 3.dp.toPx()
    spec.series.forEachIndexed { sIdx, s ->
        val color = colors[sIdx]
        path.reset()
        val pts = (0 until count).map { idx ->
            val v = s.values.getOrNull(idx) ?: 0.0
            vertex(idx, yScale.fraction(v).coerceIn(0f, 1f))
        }
        pts.forEachIndexed { idx, pt ->
            if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
        }
        path.close()
        drawPath(path, color.copy(alpha = 0.20f))
        drawPath(path, color, style = stroke)
        pts.forEach { pt -> drawCircle(color, dotR, pt) }
        if (selection is ChartSelection.CategoryCrosshair) {
            pts.getOrNull(selection.categoryIndex)?.let { center ->
                drawCircle(surfaceColor, 5.5.dp.toPx(), center)
                drawCircle(color, 3.5.dp.toPx(), center)
            }
        }
    }
}

internal fun DrawScope.drawComboChart(
    spec: ChartModel,
    geometry: ChartGeometry,
    colors: List<Color>,
    plot: Rect,
    slot: Float,
    labelGap: Float,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    axisColor: Color,
    path: Path,
) {
    val yScale = geometry.yScale
    val y2Scale = geometry.y2Scale
    fun leftYToPx(value: Double): Float = plot.bottom - yScale.fraction(value) * plot.height
    fun rightYToPx(value: Double): Float {
        val s2 = y2Scale ?: return leftYToPx(value)
        return plot.bottom - s2.fraction(value) * plot.height
    }

    if (y2Scale != null && spec.y2Axis != null) {
        drawLine(axisColor, Offset(plot.right, plot.top), Offset(plot.right, plot.bottom), 1.dp.toPx())
        y2Scale.ticks.forEach { tick ->
            val py = rightYToPx(tick)
            val lbl = textMeasurer.measure(
                text = formatChartNumber(tick, spec.y2Axis.format, y2Scale.tickDecimals),
                style = labelStyle,
                maxLines = 1,
            )
            drawText(lbl, topLeft = Offset(plot.right + labelGap, (py - lbl.size.height / 2f).coerceIn(0f, max(0f, size.height - lbl.size.height))))
        }
    }

    val baseline = 0.0.coerceIn(yScale.min, yScale.max)
    val baselineY = leftYToPx(baseline)
    drawLine(axisColor, Offset(plot.left, baselineY), Offset(plot.right, baselineY), 1.dp.toPx())

    val hasExplicitKind = spec.series.any { it.kind != null }
    val barIndices = spec.series.indices.filter { spec.series[it].effectiveComboKind(it, hasExplicitKind) == ChartSeriesKind.Bar }
    val lineIndices = spec.series.indices.filter { spec.series[it].effectiveComboKind(it, hasExplicitKind) == ChartSeriesKind.Line }

    clipRect(plot.left, plot.top - markerRadiusPx(this), plot.right, plot.bottom + markerRadiusPx(this)) {
        // Draw bars first
        if (barIndices.isNotEmpty()) {
            val groupW = slot * 0.68f
            val gap = barGap(groupW, barIndices.size, 2.dp.toPx())
            val barW = ((groupW - gap * (barIndices.size - 1)) / barIndices.size).coerceAtMost(36.dp.toPx())
            val totalW = barW * barIndices.size + gap * (barIndices.size - 1)
            val corner = CornerRadius(min(4.dp.toPx(), barW / 2f))
            for (catIdx in 0 until geometry.categoryCount) {
                val groupLeft = plot.left + slot * (catIdx + 0.5f) - totalW / 2f
                barIndices.forEachIndexed { posIdx, sIdx ->
                    val v = spec.series[sIdx].values.getOrNull(catIdx) ?: return@forEachIndexed
                    val vy = leftYToPx(v)
                    if (vy == baselineY) return@forEachIndexed
                    val left = groupLeft + posIdx * (barW + gap)
                    val positive = vy < baselineY
                    path.reset()
                    path.addRoundRect(
                        RoundRect(
                            left = left,
                            top = min(vy, baselineY),
                            right = left + barW,
                            bottom = max(vy, baselineY),
                            topLeftCornerRadius = if (positive) corner else CornerRadius.Zero,
                            topRightCornerRadius = if (positive) corner else CornerRadius.Zero,
                            bottomRightCornerRadius = if (positive) CornerRadius.Zero else corner,
                            bottomLeftCornerRadius = if (positive) CornerRadius.Zero else corner,
                        ),
                    )
                    drawPath(path, colors[sIdx])
                }
            }
        }

        // Draw lines above bars
        val stroke = Stroke(width = 2.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val dotR = 3.25.dp.toPx()
        val showDots = geometry.categoryCount <= 40
        lineIndices.forEach { sIdx ->
            val s = spec.series[sIdx]
            val color = colors[sIdx]
            val useRight = s.yAxisIndex == 1 && y2Scale != null
            val scaleLog = if (s.yAxisIndex == 1 && y2Scale != null) y2Scale.log else yScale.log
            path.reset()
            var started = false
            s.values.forEachIndexed { idx, v ->
                if (scaleLog && v <= 0) return@forEachIndexed
                val pt = Offset(plot.left + slot * (idx + 0.5f), if (useRight) rightYToPx(v) else leftYToPx(v))
                if (!started) {
                    path.moveTo(pt.x, pt.y)
                    started = true
                } else {
                    path.lineTo(pt.x, pt.y)
                }
            }
            if (started) drawPath(path, color, style = stroke)
            if (showDots || s.values.size == 1) {
                s.values.forEachIndexed { idx, v ->
                    if (scaleLog && v <= 0) return@forEachIndexed
                    val pt = Offset(plot.left + slot * (idx + 0.5f), if (useRight) rightYToPx(v) else leftYToPx(v))
                    drawCircle(color, dotR, pt)
                }
            }
        }
    }
}

private fun markerRadiusPx(scope: DrawScope): Float = with(scope) { 3.5.dp.toPx() }
