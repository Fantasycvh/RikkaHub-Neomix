package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.exactChartValue
import app.androidrik.rikkahub.data.charts.histogramBins
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Logical coordinates shared by native drawing, hit testing and script-free export. */
internal data class StatRect(
    val x: Float, val y: Float, val width: Float, val height: Float, val rgb: Int,
    val readout: String? = null,
    val fillHeight: Float = height,
    val circle: Boolean = false,
    val hitPadding: Float = 0f,
)

internal data class StatLabel(
    val text: String, val x: Float, val y: Float, val width: Float, val rgb: Int? = null,
)

internal class StatisticalScene(val width: Float, val height: Float) {
    val rects = mutableListOf<StatRect>()
    val labels = mutableListOf<StatLabel>()

    fun hit(x: Float, y: Float, previous: StatRect? = null): StatRect? {
        val hits = rects.asReversed().filter {
            if (it.readout == null) false
            else if (it.circle) {
                val dx = x - (it.x + it.width / 2)
                val dy = y - (it.y + it.height / 2)
                val radius = max(7f, it.width / 2)
                dx * dx + dy * dy <= radius * radius
            } else x >= it.x - it.hitPadding && x < it.x + it.width + it.hitPadding &&
                y >= it.y - it.hitPadding && y < it.y + it.height + it.hitPadding
        }
        return hits.getOrNull(hits.indexOf(previous) + 1)
    }

    // Keep the text centered on the actual tick, clamping only where it would leave the image.
    fun tick(value: Double, x: Float, y: Float, space: Float) {
        val text = exactChartValue(value)
        val half = minOf(space, text.length * 7.5f + 4f) / 2
        label(text, x.coerceIn(half, width - half), y, space)
    }

    fun label(text: String, x: Float, y: Float, space: Float, color: Int? = null) {
        if (space < 8f) return
        val length = (space / 6.8f).toInt().coerceAtLeast(1)
        val display = if (text.length > length) {
            text.take((length - 1).coerceAtLeast(0)).trimEnd { it.isHighSurrogate() } + "…"
        } else text
        labels.add(StatLabel(display, x, y, space, color))
    }
}

internal class HeatScale(val low: Double, val high: Double) {
    val diverging = low < 0 && high > 0
    private val magnitude = max(abs(low), abs(high))

    fun fraction(value: Double): Double = when {
        low == high -> 0.5
        diverging -> 0.5 + 0.5 * (value / magnitude)
        else -> (value - low) / (high - low)
    }

    fun rgb(fraction: Double): Int {
        val pale = if (diverging) 0xF1F2ED else 0xDEEFF8
        val dark = when {
            !diverging -> 0x1546A0
            fraction < 0.5 -> 0xA43225
            else -> 0x006659
        }
        val weight = if (diverging) abs(2 * fraction - 1) else fraction
        fun channel(shift: Int): Int {
            val a = (pale shr shift) and 255
            val b = (dark shr shift) and 255
            return (a + (b - a) * weight).roundToInt() shl shift
        }
        return channel(16) or channel(8) or channel(0)
    }
}

internal fun ChartModel.statisticalScene(width: Float, height: Float): StatisticalScene {
    val scene = StatisticalScene(width, height)
    when (style) {
        ChartStyle.Waterfall -> scene.waterfall(this)
        ChartStyle.Bubble -> scene.bubbles(this)
        ChartStyle.Boxplot -> scene.boxes(this)
        ChartStyle.Histogram -> scene.histogram(this)
        ChartStyle.Heatmap -> scene.heatmap(this)
        else -> error("Not a statistical chart")
    }
    return scene
}

private fun StatisticalScene.heatmap(spec: ChartModel) {
    val scale = HeatScale(spec.series.minOf { it.values.min() }, spec.series.maxOf { it.values.max() })
    val left = (width * 0.24f).coerceAtMost(116f)
    val plotWidth = width - left
    val cw = plotWidth / spec.xAxis.data.size
    val rh = (height - 68f) / spec.series.size
    val stride = ceil(44f / cw).toInt().coerceAtLeast(1)
    spec.xAxis.data.forEachIndexed { col, name ->
        if (col % stride == 0) {
            val x = left + (col + 0.5f) * cw
            val space = minOf(stride * cw, (width - x) * 2)
            label(name, x, 11f, space - 2)
        }
    }
    spec.series.forEachIndexed { row, series ->
        val name = series.name.orEmpty()
        val y = 24f + row * rh
        label(name, left / 2, y + rh / 2, left - 6)
        series.values.forEachIndexed { col, value ->
            val x = left + col * cw
            val number = exactChartValue(value)
            val readout = listOfNotNull(name, spec.xAxis.data[col], number, spec.yAxis.title).joinToString(" · ")
            val rgb = scale.rgb(scale.fraction(value))
            rects += StatRect(x, y, cw, rh, rgb, readout)
            if (cw >= number.length * 7f + 8f && rh >= 17f) {
                val lightness = (rgb shr 16) * 0.299 + ((rgb shr 8) and 255) * 0.587 + (rgb and 255) * 0.114
                label(number, x + cw / 2, y + rh / 2, cw - 4, if (lightness > 137) 0x0F1C27 else 0xFFFFFF)
            }
        }
    }
    val count = if (scale.low == scale.high) 1 else 80
    repeat(count) { n ->
        val f = if (count == 1) 0.5 else n.toDouble() / (count - 1)
        rects += StatRect(left + plotWidth * n / count, height - 32, plotWidth / count + 0.1f, 7f, scale.rgb(f))
    }
    if (count == 1) {
        label(exactChartValue(scale.low), left + plotWidth / 2, height - 11, plotWidth)
    } else {
        val end = max(abs(scale.low), abs(scale.high))
        val space = plotWidth * 0.42f
        tick(if (scale.diverging) -end else scale.low, left, height - 11, space)
        tick(if (scale.diverging) end else scale.high, width, height - 11, space)
        if (scale.diverging) label("0", left + plotWidth / 2, height - 11, 14f)
    }
}

private fun StatisticalScene.histogram(spec: ChartModel) {
    val bins = spec.histogramBins()
    val maxCount = bins.maxOf { it.count }
    val left = 36f
    val bottom = height - 28f
    val plotWidth = width - left - 6f
    val plotHeight = bottom - 21f
    val ticks = minOf(4, maxCount)
    for (i in 0..ticks) {
        val value = (maxCount.toFloat() * i / ticks).roundToInt()
        val y = bottom - plotHeight * value / maxCount
        label(value.toString(), 15f, y, 30f)
        rects += StatRect(left, y, plotWidth, 0.7f, 0x98A5B3)
    }
    val low = bins.first().lower
    val span = bins.last().upper - low
    val color = spec.seriesColorArgb(0).toInt() and 0xFFFFFF
    bins.forEach { bin ->
        val x = if (span == 0.0) left else left + plotWidth * ((bin.lower - low) / span).toFloat()
        val right = if (bin.last) left + plotWidth else left + plotWidth * ((bin.upper - low) / span).toFloat()
        val h = plotHeight * bin.count / maxCount
        val readout = listOfNotNull(spec.xAxis.title, bin.label, "n=${bin.count}", bin.percent).joinToString(" · ")
        rects += StatRect(x, 21f, right - x, plotHeight, color, readout, h)
        if (right - x >= 32f) label(bin.count.toString(), (x + right) / 2, bottom - h - 10f, right - x)
    }
    if (span == 0.0) {
        tick(low, left + plotWidth / 2, height - 12, plotWidth)
        return
    }
    val high = bins.last().upper
    val spacing = minOf(plotWidth / 2, max(30f, (max(exactChartValue(low).length, exactChartValue(high).length) + 1) * 7f))
    tick(low, left, height - 12, spacing)
    var previous = left
    for (bin in bins.dropLast(1)) {
        val x = left + plotWidth * ((bin.upper - low) / span).toFloat()
        val space = (exactChartValue(bin.upper).length + 1) * 7f
        if (x - previous < max(space, spacing) || left + plotWidth - x < spacing + space / 2) continue
        tick(bin.upper, x, height - 12, space)
        previous = x
    }
    tick(high, left + plotWidth, height - 12, spacing)
}
