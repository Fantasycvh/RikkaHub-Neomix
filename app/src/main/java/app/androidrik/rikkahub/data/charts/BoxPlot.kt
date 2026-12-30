package app.androidrik.rikkahub.data.charts

internal fun ChartSeries.sourceRow(index: Int) = sourceRows.getOrNull(index) ?: index + 1

internal data class BoxSummary(
    val low: Double, val q1: Double, val median: Double, val q3: Double, val high: Double,
    val outliers: List<IndexedValue<Double>>,
) {
    fun fields() = listOf(low, q1, median, q3, high).map(::exactChartValue)
}

/** Interpolate at (n - 1)p. Whiskers are observed values, never the theoretical fences. */
internal fun ChartSeries.boxSummary(): BoxSummary {
    val sorted = values.sorted()
    fun quantile(p: Double): Double {
        val at = sorted.lastIndex * p
        val i = at.toInt()
        val f = at - i
        val a = sorted[i]
        if (f == 0.0) return a
        val b = sorted[i + 1]
        return if (a < 0 && b > 0) a * (1 - f) + b * f else a + (b - a) * f
    }
    val q1 = quantile(.25)
    val q3 = quantile(.75)
    val fence = 1.5 * (q3 - q1)
    val low = sorted.first { it >= q1 - fence }
    val high = sorted.last { it <= q3 + fence }
    return BoxSummary(low, q1, quantile(.5), q3, high, values.withIndex().filter { it.value !in low..high })
}
