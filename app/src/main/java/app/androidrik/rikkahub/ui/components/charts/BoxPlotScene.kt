package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.boxSummary
import app.androidrik.rikkahub.data.charts.exactChartValue
import app.androidrik.rikkahub.data.charts.sourceRow

internal fun StatisticalScene.boxes(spec: ChartModel) {
    val low = spec.series.minOf { it.values.min() }
    val high = spec.series.maxOf { it.values.max() }
    val left = minOf(100f, width * .30f)
    val span = width - left - 10f
    fun x(v: Double) = left + span * (if (low == high) .5f else ((v - low) / (high - low)).toFloat())
    val row = (height - 25f) / spec.series.size
    spec.series.forEachIndexed { index, s ->
        val b = s.boxSummary()
        val y = row * (index + .5f)
        val color = spec.seriesColorArgb(index).toInt() and 0xffffff
        val name = s.name ?: "#${index + 1}"
        label(name, left / 2 - 2, y - 7, left - 10)
        label("n=${s.values.size}", left / 2 - 2, y + 7, left - 10)
        val unit = spec.yAxis.title.orEmpty()
        val summary = "$name · n=${s.values.size} · [${b.fields().joinToString()}] $unit"
        rects += StatRect(x(b.low), y - 1, x(b.high) - x(b.low), 2f, color)
        for (v in listOf(b.low, b.high)) rects += StatRect(x(v) - 1, y - 6, 2f, 12f, color)
        val w = maxOf(4f, x(b.q3) - x(b.q1))
        rects += StatRect((x(b.q1) + x(b.q3) - w) / 2, y - 10, w, 20f, color, summary, hitPadding = 6f)
        rects += StatRect(x(b.median) - 1, y - 10, 2f, 20f, 0xFFFFFF)
        for ((i, value) in b.outliers) {
            rects += StatRect(x(value) - 3, y - 3, 6f, 6f, color,
                "$name · #${s.sourceRow(i)} · ${exactChartValue(value)} $unit", circle = true)
        }
    }
    tick(low, x(low), height - 10, span * .46f)
    if (low != high) tick(high, x(high), height - 10, span * .46f)
}
