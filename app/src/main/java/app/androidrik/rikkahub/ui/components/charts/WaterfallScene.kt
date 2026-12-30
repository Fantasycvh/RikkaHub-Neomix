package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.WaterfallRole
import app.androidrik.rikkahub.data.charts.exactChartValue
import app.androidrik.rikkahub.data.charts.sourceRow
import app.androidrik.rikkahub.data.charts.waterfallSteps
import kotlin.math.abs
import kotlin.math.ceil

internal fun StatisticalScene.waterfall(spec: ChartModel) {
    val steps = requireNotNull(spec.waterfallSteps())
    val low = minOf(0.0, spec.opening, steps.minOf { it.after })
    val high = maxOf(0.0, spec.opening, steps.maxOf { it.after })
    val left = 53f
    val slot = (width - left) / steps.size
    val stride = ceil(36 / slot).toInt().coerceAtLeast(1)
    fun y(v: Double) = 10f + (height - 40f) * if (high == low) .5f else ((high - v) / (high - low)).toFloat()
    listOf(low, high).distinct().forEach { label(exactChartValue(it), 25f, y(it), 48f) }
    if (minOf(y(low) - y(0.0), y(0.0) - y(high)) > 14f) label("0", 25f, y(0.0), 48f)
    rects += StatRect(left, y(0.0), width - left, 1f, 0x8391A3)
    steps.forEachIndexed { i, step ->
        val x = left + i * slot
        val start = y(step.base)
        val end = y(step.after)
        val color = when {
            step.role != WaterfallRole.Delta -> 0x527ED5
            step.value < 0 -> 0xD86240
            else -> 0x14977E
        }
        val name = spec.categoryLabel(i)
        val readout = listOfNotNull("#${spec.series.single().sourceRow(i)}", name, step.role.wireName,
            exactChartValue(step.value), "${exactChartValue(step.before)} → ${exactChartValue(step.after)}",
            spec.yAxis.title).joinToString(" · ")
        if (i > 0) rects += StatRect(x - .14f * slot, y(step.before), .28f * slot, 1f, 0x8496AE)
        rects += StatRect(x + .12f * slot, minOf(start, end), .76f * slot, maxOf(abs(start - end), 1.5f), color, readout,
            hitPadding = minOf(.1f * slot, 5f))
        val cx = x + slot / 2
        if (i % stride == 0) label(name, cx, height - 12, minOf(stride * slot - 3, 2 * (width - cx)))
    }
}
