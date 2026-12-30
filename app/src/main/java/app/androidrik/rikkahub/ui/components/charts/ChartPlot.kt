package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartScaleType
import app.androidrik.rikkahub.data.charts.ChartSeriesKind
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.effectiveComboKind
import app.androidrik.rikkahub.data.charts.stackedBarBounds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

private val markerRadius = 3.dp

internal class ChartGeometry(
    val yScale: ChartAxisScale,
    val xScale: ChartAxisScale?, // 仅散点图
    val categoryCount: Int,
    val y2Scale: ChartAxisScale? = null, // 仅双轴组合图
)

internal fun ChartModel.buildGeometry(): ChartGeometry = when (style) {
    ChartStyle.Scatter -> {
        val points = series.flatMap { it.points }
        ChartGeometry(
            yScale = buildAxisScale(
                values = points.map { it.y },
                userMin = yAxis.min,
                userMax = yAxis.max,
                log = yAxis.scale == ChartScaleType.Log,
                includeZero = false,
            ),
            xScale = buildAxisScale(
                values = points.map { it.x },
                userMin = xAxis.min,
                userMax = xAxis.max,
                log = xAxis.scale == ChartScaleType.Log,
                includeZero = false,
            ),
            categoryCount = 0,
        )
    }

    ChartStyle.StackedPercentBar -> ChartGeometry(
        yScale = ChartAxisScale(
            min = 0.0,
            max = 100.0,
            ticks = listOf(0.0, 20.0, 40.0, 60.0, 80.0, 100.0),
            log = false,
            tickDecimals = 0,
        ),
        xScale = null,
        categoryCount = categoryCount,
    )

    ChartStyle.Pie, ChartStyle.Donut -> ChartGeometry(
        yScale = buildAxisScale(
            values = listOf(0.0, series.firstOrNull()?.values?.sum()?.coerceAtLeast(1.0) ?: 1.0),
            userMin = 0.0,
            userMax = null,
            log = false,
            includeZero = true,
        ),
        xScale = null,
        categoryCount = categoryCount,
    )

    ChartStyle.Radar -> ChartGeometry(
        yScale = buildAxisScale(
            values = series.flatMap { it.values },
            userMin = 0.0,
            userMax = yAxis.max,
            log = false,
            includeZero = true,
            targetTickCount = 5,
        ),
        xScale = null,
        categoryCount = categoryCount,
    )

    ChartStyle.Combo -> {
        val hasExplicitKind = series.any { it.kind != null }
        val leftIndices = series.indices.filter { series[it].yAxisIndex == 0 }
        val rightIndices = series.indices.filter { series[it].yAxisIndex == 1 }
        val leftValues = leftIndices.flatMap { series[it].values }.ifEmpty { series.flatMap { it.values } }
        val leftHasBar = leftIndices.any { idx ->
            series[idx].effectiveComboKind(idx, hasExplicitKind) == ChartSeriesKind.Bar
        } || leftIndices.isEmpty()
        val y2 = if (y2Axis != null && rightIndices.isNotEmpty()) {
            buildAxisScale(
                values = rightIndices.flatMap { series[it].values },
                userMin = y2Axis.min,
                userMax = y2Axis.max,
                log = y2Axis.scale == ChartScaleType.Log,
                includeZero = false,
            )
        } else null
        ChartGeometry(
            yScale = buildAxisScale(
                values = leftValues,
                userMin = if (leftHasBar) null else yAxis.min,
                userMax = if (leftHasBar) null else yAxis.max,
                log = !leftHasBar && yAxis.scale == ChartScaleType.Log,
                includeZero = leftHasBar,
            ),
            xScale = null,
            categoryCount = categoryCount,
            y2Scale = y2,
        )
    }

    else -> ChartGeometry(
        yScale = buildAxisScale(
            values = if (style == ChartStyle.StackedBar) stackedBarBounds(series) else series.flatMap { it.values },
            // 柱状图始终从 0 开始, 忽略 min/max
            userMin = if (style == ChartStyle.Bar || style == ChartStyle.HorizontalBar) null else yAxis.min,
            userMax = if (style == ChartStyle.Bar || style == ChartStyle.HorizontalBar) null else yAxis.max,
            log = yAxis.scale == ChartScaleType.Log,
            includeZero = style == ChartStyle.Bar || style == ChartStyle.HorizontalBar ||
                style == ChartStyle.StackedBar || style == ChartStyle.Area,
        ),
        xScale = null,
        categoryCount = categoryCount,
    )
}

private class ChartPlotLayoutHolder {
    var bounds: ChartPlotBounds? = null
}

/**
 * 图表绘制区域: 坐标轴刻度、网格线、数据及可选点击/长按交互高亮
 */
@Composable
internal fun ChartPlot(
    spec: ChartModel,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    interactive: Boolean = false,
    seriesNames: List<String> = emptyList(),
    selection: ChartSelection? = null,
    onSelectionChange: ((ChartSelection?) -> Unit)? = null,
) {
    val geometry = remember(spec) { spec.buildGeometry() }
    val scratch = remember { Path() }
    val textMeasurer = rememberTextMeasurer()
    val layoutHolder = remember { ChartPlotLayoutHolder() }
    val currentSpec by rememberUpdatedState(spec)
    val currentSeriesNames by rememberUpdatedState(seriesNames)
    val currentSelection by rememberUpdatedState(selection)
    val currentCallback by rememberUpdatedState(onSelectionChange)
    val densityPx = LocalDensity.current.density
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val axisColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.8f)
    val surfaceColor = MaterialTheme.colorScheme.surface
    val crosshairColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
    val inkColor = MaterialTheme.colorScheme.onSurface
    val dashEffect = remember(densityPx) {
        PathEffect.dashPathEffect(floatArrayOf(4f * densityPx, 3f * densityPx))
    }

    val interactiveModifier = if (interactive && onSelectionChange != null) {
        val suppressNextTap = remember { BooleanArray(1) }
        modifier
            .pointerInput(layoutHolder) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { start ->
                        suppressNextTap[0] = true
                        val b = layoutHolder.bounds ?: return@detectDragGesturesAfterLongPress
                        currentCallback?.invoke(
                            hitTestChartCrosshair(currentSpec, currentSeriesNames, b, start.x, start.y),
                        )
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val b = layoutHolder.bounds ?: return@detectDragGesturesAfterLongPress
                        currentCallback?.invoke(
                            hitTestChartCrosshair(currentSpec, currentSeriesNames, b, change.position.x, change.position.y),
                        )
                    },
                )
            }
            .pointerInput(layoutHolder) {
                detectTapGestures(
                    onPress = {
                        suppressNextTap[0] = false
                        tryAwaitRelease()
                    },
                    onTap = { pos ->
                        if (suppressNextTap[0]) {
                            suppressNextTap[0] = false
                            return@detectTapGestures
                        }
                        val b = layoutHolder.bounds ?: return@detectTapGestures
                        val hit = hitTestChartTap(
                            spec = currentSpec,
                            seriesNames = currentSeriesNames,
                            bounds = b,
                            tapX = pos.x,
                            tapY = pos.y,
                            density = densityPx,
                        )
                        val prev = currentSelection
                        val next = if (hit != null && prev is ChartSelection.PointSelection &&
                            prev.seriesIndex == hit.seriesIndex && prev.categoryIndex == hit.categoryIndex
                        ) null else hit
                        currentCallback?.invoke(next)
                    },
                )
            }
    } else {
        modifier
    }

    Canvas(modifier = interactiveModifier) {
        val labelGap = 8.dp.toPx()
        val yScale = geometry.yScale
        val xScale = geometry.xScale
        val y2Scale = geometry.y2Scale

        if (spec.style == ChartStyle.Pie || spec.style == ChartStyle.Donut) {
            val plot = Rect(0f, 0f, size.width, size.height)
            layoutHolder.bounds = ChartPlotBounds(plot.left, plot.top, plot.right, plot.bottom)
            val selCat = (selection as? ChartSelection.PointSelection)?.categoryIndex
            drawPieOrDonutChart(spec, plot, selCat, textMeasurer, labelStyle, surfaceColor, inkColor, scratch)
            return@Canvas
        }

        if (spec.style == ChartStyle.Radar) {
            val plot = Rect(0f, 0f, size.width, size.height)
            layoutHolder.bounds = ChartPlotBounds(plot.left, plot.top, plot.right, plot.bottom)
            drawRadarChart(spec, geometry, colors, plot, textMeasurer, labelStyle, gridColor, axisColor, scratch, selection, surfaceColor, crosshairColor)
            return@Canvas
        }

        if (spec.style == ChartStyle.HorizontalBar) {
            val (plot, xTicks, _) = computeHorizontalBarPlot(spec, geometry, textMeasurer, labelStyle, labelGap)
            if (plot.width <= 0f || plot.height <= 0f) {
                layoutHolder.bounds = null
                return@Canvas
            }
            layoutHolder.bounds = ChartPlotBounds(plot.left, plot.top, plot.right, plot.bottom)
            drawHorizontalBarsChart(spec, geometry, colors, plot, xTicks, textMeasurer, labelStyle, gridColor, axisColor, labelGap, scratch)
            if (interactive) {
                when (selection) {
                    is ChartSelection.CategoryCrosshair -> {
                        val y = selection.lineX.coerceIn(plot.top, plot.bottom)
                        drawLine(crosshairColor, Offset(plot.left, y), Offset(plot.right, y), 1.5.dp.toPx(), pathEffect = dashEffect)
                        spec.series.forEachIndexed { sIdx, s ->
                            val v = s.values.getOrNull(selection.categoryIndex) ?: return@forEachIndexed
                            val px = (plot.left + yScale.fraction(v) * plot.width).coerceIn(plot.left, plot.right)
                            val c = Offset(px, y)
                            drawCircle(surfaceColor, 5.5.dp.toPx(), c)
                            drawCircle(colors.getOrElse(sIdx) { crosshairColor }, 3.5.dp.toPx(), c)
                        }
                    }
                    is ChartSelection.PointSelection -> {
                        val c = Offset(selection.pointX.coerceIn(plot.left, plot.right), selection.pointY.coerceIn(plot.top, plot.bottom))
                        drawCircle(surfaceColor, 7.dp.toPx(), c)
                        drawCircle(Color(selection.colorArgb), 5.dp.toPx(), c, style = Stroke(2.5.dp.toPx()))
                        drawCircle(Color(selection.colorArgb), 2.5.dp.toPx(), c)
                    }
                    null -> Unit
                }
            }
            return@Canvas
        }

        val leftTicks = if (spec.style == ChartStyle.Combo && spec.series.none { it.yAxisIndex == 0 }) {
            emptyList()
        } else yScale.ticks
        val yLabels = leftTicks.map { tick ->
            val txt = if (spec.style == ChartStyle.StackedPercentBar) {
                "${formatChartNumber(tick, decimals = yScale.tickDecimals)}%"
            } else {
                formatChartNumber(tick, spec.yAxis.format, yScale.tickDecimals)
            }
            textMeasurer.measure(text = txt, style = labelStyle, maxLines = 1)
        }
        val y2RightReserve = if (y2Scale != null && spec.y2Axis != null) {
            val widestR = y2Scale.ticks.maxOfOrNull { t ->
                textMeasurer.measure(formatChartNumber(t, spec.y2Axis.format, y2Scale.tickDecimals), labelStyle, maxLines = 1).size.width
            } ?: 0
            widestR + labelGap
        } else {
            0f
        }
        val xTickLabels = xScale?.ticks?.map { tick ->
            textMeasurer.measure(
                text = formatChartNumber(tick, spec.xAxis.format, xScale.tickDecimals),
                style = labelStyle,
                maxLines = 1,
            )
        }
        val lineHeight = textMeasurer.measure("0", labelStyle).size.height.toFloat()

        val plot = Rect(
            left = (yLabels.maxOfOrNull { it.size.width } ?: 0) + labelGap,
            top = lineHeight / 2,
            right = size.width - max(y2RightReserve, xTickLabels?.lastOrNull()?.size?.width?.div(2f) ?: 0f),
            bottom = size.height - lineHeight - labelGap,
        )
        if (plot.width <= 0f || plot.height <= 0f) {
            layoutHolder.bounds = null
            return@Canvas
        }
        layoutHolder.bounds = ChartPlotBounds(plot.left, plot.top, plot.right, plot.bottom)

        fun yToPx(value: Double) = plot.bottom - yScale.fraction(value) * plot.height

        // 水平网格线与 Y 轴刻度
        leftTicks.forEachIndexed { index, tick ->
            val y = yToPx(tick)
            drawLine(gridColor, Offset(plot.left, y), Offset(plot.right, y), strokeWidth = 1.dp.toPx())
            val label = yLabels[index]
            drawText(label, topLeft = Offset(plot.left - labelGap - label.size.width, y - label.size.height / 2f))
        }

        when (spec.style) {
            ChartStyle.Bar, ChartStyle.Line, ChartStyle.Area, ChartStyle.Step, ChartStyle.StackedBar -> {
                val count = geometry.categoryCount
                if (count == 0) return@Canvas
                val slot = plot.width / count
                drawCategoryLabels(spec, textMeasurer, labelStyle, plot, slot, labelGap)

                val baseline = when {
                    spec.style == ChartStyle.Line || spec.style == ChartStyle.Step || yScale.log -> yScale.min
                    else -> 0.0.coerceIn(yScale.min, yScale.max)
                }
                val baselineY = yToPx(baseline)
                drawLine(axisColor, Offset(plot.left, baselineY), Offset(plot.right, baselineY), 1.dp.toPx())

                val bars = spec.style == ChartStyle.Bar || spec.style == ChartStyle.StackedBar
                // A point can land exactly on an automatic tick. Keep its marker inside the clip.
                val topInset = if (bars || spec.yAxis.max != null) 1.dp else markerRadius
                val bottomInset = if (bars || spec.yAxis.min != null) 1.dp else markerRadius
                clipRect(plot.left, plot.top - topInset.toPx(), plot.right, plot.bottom + bottomInset.toPx()) {
                    if (bars) {
                        drawBars(spec, colors, plot, slot, baselineY, scratch, ::yToPx)
                    } else {
                        drawLines(spec, colors, plot, slot, baselineY, scratch, ::yToPx)
                    }
                }
            }

            ChartStyle.Scatter -> {
                xScale ?: return@Canvas
                fun xToPx(value: Double) = plot.left + xScale.fraction(value) * plot.width

                // 垂直网格线与 X 轴刻度
                xScale.ticks.forEachIndexed { index, tick ->
                    val x = xToPx(tick)
                    drawLine(gridColor, Offset(x, plot.top), Offset(x, plot.bottom), 1.dp.toPx())
                    val label = xTickLabels!![index]
                    drawText(
                        label,
                        topLeft = Offset(
                            clampLabelX(x - label.size.width / 2f, label.size.width),
                            plot.bottom + labelGap,
                        )
                    )
                }
                drawLine(axisColor, Offset(plot.left, plot.bottom), Offset(plot.right, plot.bottom), 1.dp.toPx())

                val totalPoints = spec.series.sumOf { it.points.size }
                val radius = (if (totalPoints > 500) 2.5.dp else 4.dp).toPx()
                clipRect(plot.left, plot.top, plot.right, plot.bottom) {
                    spec.series.forEachIndexed { seriesIndex, series ->
                        val color = colors[seriesIndex].copy(alpha = 0.85f)
                        series.points.forEach { point ->
                            if (xScale.log && point.x <= 0 || yScale.log && point.y <= 0) return@forEach
                            drawCircle(color, radius, Offset(xToPx(point.x), yToPx(point.y)))
                        }
                    }
                }
            }

            ChartStyle.StackedPercentBar -> {
                val count = geometry.categoryCount
                if (count == 0) return@Canvas
                val slot = plot.width / count
                drawCategoryLabels(spec, textMeasurer, labelStyle, plot, slot, labelGap)
                drawLine(axisColor, Offset(plot.left, plot.bottom), Offset(plot.right, plot.bottom), 1.dp.toPx())
                clipRect(plot.left, plot.top, plot.right, plot.bottom) {
                    drawStackedPercentBarsChart(spec, geometry, colors, plot, slot, scratch, ::yToPx)
                }
            }

            ChartStyle.Combo -> {
                val count = geometry.categoryCount
                if (count == 0) return@Canvas
                val slot = plot.width / count
                drawCategoryLabels(spec, textMeasurer, labelStyle, plot, slot, labelGap)
                drawComboChart(spec, geometry, colors, plot, slot, labelGap, textMeasurer, labelStyle, axisColor, scratch)
            }

            ChartStyle.Heatmap, ChartStyle.Histogram, ChartStyle.Waterfall, ChartStyle.Bubble, ChartStyle.Boxplot,
            ChartStyle.HorizontalBar, ChartStyle.Pie, ChartStyle.Donut, ChartStyle.Radar -> Unit
        }

        if (interactive) {
            when (selection) {
                is ChartSelection.CategoryCrosshair -> {
                    val x = selection.lineX.coerceIn(plot.left, plot.right)
                    drawLine(
                        color = crosshairColor,
                        start = Offset(x, plot.top),
                        end = Offset(x, plot.bottom),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = dashEffect,
                    )
                    if (spec.style != ChartStyle.Scatter) {
                        val catIdx = selection.categoryIndex
                        var posSum = 0.0
                        var negSum = 0.0
                        val catPctSum = if (spec.style == ChartStyle.StackedPercentBar) {
                            spec.series.sumOf { (it.values.getOrNull(catIdx) ?: 0.0).coerceAtLeast(0.0) }
                        } else 0.0
                        var pctAcc = 0.0
                        spec.series.forEachIndexed { sIdx, s ->
                            val v = s.values.getOrNull(catIdx) ?: return@forEachIndexed
                            val pxY = when {
                                spec.style == ChartStyle.StackedBar -> {
                                    val yVal = if (v >= 0) { posSum += v; posSum } else { negSum += v; negSum }
                                    if (yScale.log && yVal <= 0) return@forEachIndexed
                                    yToPx(yVal)
                                }
                                spec.style == ChartStyle.StackedPercentBar && catPctSum > 0.0 -> {
                                    pctAcc = (pctAcc + v.coerceAtLeast(0.0) / catPctSum * 100.0).coerceAtMost(100.0)
                                    yToPx(pctAcc)
                                }
                                spec.style == ChartStyle.Combo && s.yAxisIndex == 1 && y2Scale != null -> {
                                    if (y2Scale.log && v <= 0) return@forEachIndexed
                                    plot.bottom - y2Scale.fraction(v) * plot.height
                                }
                                else -> {
                                    if (yScale.log && v <= 0) return@forEachIndexed
                                    yToPx(v)
                                }
                            }
                            val center = Offset(x, pxY.coerceIn(plot.top, plot.bottom))
                            drawCircle(surfaceColor, 5.5.dp.toPx(), center)
                            drawCircle(colors.getOrElse(sIdx) { crosshairColor }, 3.5.dp.toPx(), center)
                        }
                    }
                }

                is ChartSelection.PointSelection -> {
                    val center = Offset(
                        selection.pointX.coerceIn(plot.left, plot.right),
                        selection.pointY.coerceIn(plot.top, plot.bottom),
                    )
                    drawCircle(surfaceColor, 7.dp.toPx(), center)
                    drawCircle(
                        color = Color(selection.colorArgb),
                        radius = 5.dp.toPx(),
                        center = center,
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                    drawCircle(Color(selection.colorArgb), 2.5.dp.toPx(), center)
                }

                null -> Unit
            }
        }
    }
}

/** 将标签的左边界限制在画布内; 标签比画布宽时贴左对齐, 保证区间有效 */
private fun DrawScope.clampLabelX(left: Float, labelWidth: Int): Float =
    left.coerceIn(0f, max(0f, size.width - labelWidth))

private fun DrawScope.drawCategoryLabels(
    spec: ChartModel,
    textMeasurer: TextMeasurer,
    style: TextStyle,
    plot: Rect,
    slot: Float,
    labelGap: Float,
) {
    val count = spec.categoryCount
    val gap = 8.dp.toPx()
    // Bound text shaping on dense tables. The final width constraint also covers unsampled outliers.
    val sampleStep = (count + 31) / 32
    val widest = (0 until count step sampleStep).maxOf {
        textMeasurer.measure(spec.categoryLabel(it), style, maxLines = 1).size.width
    }
    val stride = max(sampleStep, ceil((widest + gap) / slot).toInt())
    // 单个标签比整个画布还宽时 stride 也无法兜住, 需再限制在画布宽度内, 否则省略号不生效
    val maxWidth = (slot * stride - gap).coerceAtMost(size.width).toInt().coerceAtLeast(1)
    for (index in 0 until count step stride) {
        val label: TextLayoutResult = textMeasurer.measure(
            text = spec.categoryLabel(index),
            style = style,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
            maxLines = 1,
            constraints = Constraints(maxWidth = maxWidth),
        )
        val centerX = plot.left + slot * (index + 0.5f)
        drawText(
            label,
            topLeft = Offset(
                clampLabelX(centerX - label.size.width / 2f, label.size.width),
                plot.bottom + labelGap,
            )
        )
    }
}

/** Fit all series in their own category even when a single bar is narrower than one pixel. */
internal fun barGap(groupWidth: Float, seriesCount: Int, preferred: Float): Float =
    if (seriesCount <= 1) 0f else min(preferred, groupWidth / (seriesCount * 4f))

private fun DrawScope.drawBars(
    spec: ChartModel,
    colors: List<Color>,
    plot: Rect,
    slot: Float,
    baselineY: Float,
    path: Path,
    yToPx: (Double) -> Float,
) {
    val stacked = spec.style == ChartStyle.StackedBar
    val seriesCount = if (stacked) 1 else spec.series.size
    val groupWidth = slot * 0.72f
    val gap = barGap(groupWidth, seriesCount, 2.dp.toPx())
    val barWidth = ((groupWidth - gap * (seriesCount - 1)) / seriesCount).coerceAtMost(40.dp.toPx())
    val totalWidth = barWidth * seriesCount + gap * (seriesCount - 1)
    val radius = if (stacked) CornerRadius.Zero else CornerRadius(min(4.dp.toPx(), barWidth / 2))

    for (index in 0 until spec.categoryCount) {
        var positiveSum = 0.0
        var negativeSum = 0.0
        val groupLeft = plot.left + slot * (index + 0.5f) - totalWidth / 2
        spec.series.forEachIndexed { seriesIndex, series ->
            val value = series.values.getOrNull(index) ?: return@forEachIndexed
            val start = if (value >= 0) positiveSum else negativeSum
            val end = start + value
            if (stacked) {
                if (value >= 0) positiveSum = end else negativeSum = end
            }
            val baseY = if (stacked) yToPx(start) else baselineY
            val valueY = yToPx(end)
            if (valueY == baseY) return@forEachIndexed
            val left = if (stacked) groupLeft else groupLeft + seriesIndex * (barWidth + gap)
            val positive = valueY < baseY
            path.reset()
            path.addRoundRect(
                RoundRect(
                    left = left,
                    top = min(valueY, baseY),
                    right = left + barWidth,
                    bottom = max(valueY, baseY),
                    // 圆角只加在远离基线的一端
                    topLeftCornerRadius = if (positive) radius else CornerRadius.Zero,
                    topRightCornerRadius = if (positive) radius else CornerRadius.Zero,
                    bottomRightCornerRadius = if (positive) CornerRadius.Zero else radius,
                    bottomLeftCornerRadius = if (positive) CornerRadius.Zero else radius,
                )
            )
            drawPath(path, colors[seriesIndex])
        }
    }
}

private fun DrawScope.drawLines(
    spec: ChartModel,
    colors: List<Color>,
    plot: Rect,
    slot: Float,
    baselineY: Float,
    path: Path,
    yToPx: (Double) -> Float,
) {
    val showDots = spec.categoryCount <= 40
    val dotRadius = markerRadius.toPx()
    val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

    spec.series.forEachIndexed { seriesIndex, series ->
        val color = colors[seriesIndex]
        path.reset()
        series.values.forEachIndexed { index, value ->
            val offset = Offset(plot.left + slot * (index + 0.5f), yToPx(value))
            if (index == 0) path.moveTo(offset.x, offset.y) else {
                if (spec.style == ChartStyle.Step) path.lineTo(offset.x, yToPx(series.values[index - 1]))
                path.lineTo(offset.x, offset.y)
            }
        }
        drawPath(path, color, style = stroke)
        if (spec.style == ChartStyle.Area && series.values.size > 1) {
            path.lineTo(plot.left + slot * (series.values.size - .5f), baselineY)
            path.lineTo(plot.left + slot * .5f, baselineY)
            path.close()
            drawPath(path, color.copy(alpha = .2f))
        }
        if (showDots || series.values.size == 1) {
            series.values.forEachIndexed { index, value ->
                drawCircle(color, dotRadius, Offset(plot.left + slot * (index + 0.5f), yToPx(value)))
            }
        }
    }
}
