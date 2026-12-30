package app.androidrik.rikkahub.data.charts

import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

internal val ChartStyle.isStatistical: Boolean
    get() = this == ChartStyle.Boxplot || this == ChartStyle.Bubble || this == ChartStyle.Waterfall || this == ChartStyle.Heatmap || this == ChartStyle.Histogram

/** Common checks for table projections and the tool. No missing observations are imputed. */
internal fun ChartModel.statisticsError(): String? {
    if (!style.isStatistical) return null
    if (series.size !in 1..ChartModel.MAX_SERIES) return "Invalid statistical series count"
    if (style == ChartStyle.Bubble) {
        if (xAxis.data.isNotEmpty() || (sizeTitle?.length ?: 0) > 256) return "Invalid bubble axis"
        if (series.any { s ->
                s.points.size !in 1..ChartModel.MAX_SERIES_POINTS || s.points.any {
                    it.size == null || it.size !in 0.0..ChartModel.MAX_ABS_VALUE ||
                        abs(it.x) !in 0.0..ChartModel.MAX_ABS_VALUE || abs(it.y) !in 0.0..ChartModel.MAX_ABS_VALUE
                }
            }) return "bubble requires numeric x, y and nonnegative size"
    } else if (series.any { row ->
            row.values.size !in 1..ChartModel.MAX_SERIES_POINTS ||
                row.values.any { !it.isFinite() || abs(it) > ChartModel.MAX_ABS_VALUE }
        }) return "Invalid statistical series"
    // Row names and units are repeated in cell tooltips, including standalone SVG.
    if (series.any { (it.name?.length ?: 0) > 256 } || xAxis.data.any { it.length > 256 } ||
        (xAxis.title?.length ?: 0) > 256 || (yAxis.title?.length ?: 0) > 256
    ) return "Statistical row and axis labels must not exceed 256 characters"
    if (series.any { it.sourceRows.isNotEmpty() &&
            (it.sourceRows.size != maxOf(it.values.size, it.points.size) || it.sourceRows.distinct().size != it.sourceRows.size || it.sourceRows.any { row -> row <= 0 })
        }) return "source_rows must contain one unique positive row per observation"
    if (style == ChartStyle.Waterfall) {
        if (series.size != 1 || xAxis.data.isNotEmpty() && xAxis.data.size != series.single().values.size) {
            return "waterfall requires one series with aligned labels"
        }
        if (waterfallSteps() == null) return "Invalid waterfall balance or roles"
        return null
    }
    if (style == ChartStyle.Bubble) return null
    if (style == ChartStyle.Boxplot) return if (xAxis.data.isEmpty()) null else "boxplot does not accept x_axis.data"
    if (style == ChartStyle.Heatmap) {
        return when {
            xAxis.data.isEmpty() || xAxis.data.any(String::isBlank) -> "heatmap requires x_axis.data column labels"
            series.any { it.name.isNullOrBlank() } -> "heatmap requires named rows"
            series.any { it.values.size != xAxis.data.size } -> "heatmap requires a rectangular matrix"
            xAxis.data.size * series.size > ChartModel.MAX_HEAT_CELLS -> "heatmap exceeds 4096 cells"
            else -> null
        }
    }
    if (series.size != 1 || xAxis.data.isNotEmpty()) return "histogram requires one raw sample series without x_axis.data"
    if (binEdges.isEmpty()) return null
    if (binEdges.size !in 2..ChartModel.MAX_BINS + 1 ||
        binEdges.any { !it.isFinite() || abs(it) > ChartModel.MAX_ABS_VALUE } ||
        binEdges.zipWithNext().any { (a, b) -> a >= b }
    ) return "bin_edges must be strictly increasing, with at most 40 bins"
    if (series.single().values.any { it < binEdges.first() || it > binEdges.last() }) {
        return "bin_edges must cover every sample"
    }
    return null
}

internal fun exactChartValue(v: Double): String = when {
    v == 0.0 -> "0"
    else -> v.toString().removeSuffix(".0")
}

internal data class HistogramBin(
    val lower: Double,
    val upper: Double,
    val last: Boolean,
    val sampleIndices: List<Int>,
    val total: Int,
) {
    val count get() = sampleIndices.size
    val percent get() = String.format(Locale.ROOT, "%.1f%%", count * 100.0 / total)
    val label get() = "[${exactChartValue(lower)}, ${exactChartValue(upper)}" + if (last) "]" else ")"
}

/** Compute equal-width edges in decimal to avoid moving a sample on e.g. 0.3 to the preceding bin. */
internal fun ChartModel.histogramBins(): List<HistogramBin> {
    val samples = series.single().values
    val edges = binEdges.ifEmpty {
        val lo = samples.min()
        val hi = samples.max()
        if (lo == hi) return listOf(HistogramBin(lo, hi, true, samples.indices.toList(), samples.size))
        val n = ceil(sqrt(samples.size.toDouble())).toInt().coerceIn(1, ChartModel.MAX_BINS)
        val base = BigDecimal.valueOf(lo)
        val span = BigDecimal.valueOf(hi) - base
        buildList {
            add(lo)
            for (i in 1 until n) {
                val edge = (base + (span * i.toBigDecimal()).divide(n.toBigDecimal(), MathContext.DECIMAL128)).toDouble()
                if (edge > last() && edge < hi) add(edge)
            }
            add(hi)
        }
    }
    val groups = List(edges.lastIndex) { mutableListOf<Int>() }
    samples.forEachIndexed { index, sample ->
        val right = edges.indexOfFirst { it > sample }
        groups[if (right < 0) groups.lastIndex else right - 1].add(index)
    }
    return groups.mapIndexed { i, items -> HistogramBin(edges[i], edges[i + 1], i == groups.lastIndex, items, samples.size) }
}
