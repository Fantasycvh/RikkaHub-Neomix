package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.exactChartValue
import app.androidrik.rikkahub.data.charts.sourceRow
import kotlin.math.sqrt

internal fun ChartModel.maxBubbleSize() = bubbleMaximum ?: series.maxOf { s -> s.points.maxOf { requireNotNull(it.size) } }

internal fun StatisticalScene.bubbles(spec: ChartModel) {
    val points = spec.series.flatMap { it.points }
    val xmin = points.minOf { it.x }
    val xmax = points.maxOf { it.x }
    val ymin = points.minOf { it.y }
    val ymax = points.maxOf { it.y }
    val maximum = spec.maxBubbleSize()
    val radius = minOf(15f, height * .08f)
    val left = 56f + radius
    val bottom = height - 56f - radius
    val top = radius + 6f
    fun fraction(v: Double, lo: Double, hi: Double) = if (lo == hi) .5f else ((v - lo) / (hi - lo)).toFloat()
    fun x(v: Double) = left + (width - radius - left - 4) * fraction(v, xmin, xmax)
    fun y(v: Double) = bottom - (bottom - top) * fraction(v, ymin, ymax)
    listOf(ymin, ymax).distinct().forEach {
        label(exactChartValue(it), 25f, y(it), 49f)
        rects += StatRect(53f, y(it), width - 56f, .7f, 0x8693A5)
    }
    listOf(xmin, xmax).distinct().forEach { tick(it, x(it), height - 44, (width - left) * .42f) }
    val circles = mutableListOf<StatRect>()
    spec.series.forEachIndexed { index, s ->
        val name = s.name ?: "#${index + 1}"
        s.points.forEachIndexed { row, point ->
            val size = requireNotNull(point.size)
            if (size > 0.0) {
                val r = radius * (sqrt(size) / sqrt(maximum)).toFloat()
                val readout = listOf(
                    name, "#${s.sourceRow(row)}",
                    "${spec.xAxis.title ?: "X"}=${exactChartValue(point.x)}",
                    "${spec.yAxis.title ?: "Y"}=${exactChartValue(point.y)}",
                    "${spec.sizeTitle ?: "Size"}=${exactChartValue(size)}",
                ).joinToString(" · ")
                circles += StatRect(x(point.x) - r, y(point.y) - r, 2 * r, 2 * r,
                    spec.seriesColorArgb(index).toInt() and 0xffffff, readout, circle = true)
            }
        }
    }
    rects += circles.sortedByDescending { it.width }
    if (maximum > 0) {
        val values = listOf(maximum / 4, maximum).filter { it > 0 }
        val step = width / values.size
        values.forEachIndexed { index, value ->
            val r = radius * sqrt(value / maximum).toFloat()
            val cx = step * index + radius + 2
            rects += StatRect(cx - r, height - 17 - r, r * 2, r * 2, 0x647C9D, circle = true)
            label(exactChartValue(value), cx + step / 2, height - 17, step - 2 * radius - 8)
        }
    }
}
