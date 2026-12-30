package app.androidrik.rikkahub.data.charts

import kotlinx.serialization.json.*

/** Reconstruct chart_display arguments, never expose internal Web renderer fields. */
internal fun ChartModel.asChartArguments(): JsonObject = buildJsonObject {
    put("style", style.wireName)
    if (style == ChartStyle.Histogram && binEdges.isNotEmpty()) {
        putJsonArray("bin_edges") { binEdges.forEach { add(it) } }
    }
    if (style == ChartStyle.Waterfall) {
        if (opening != 0.0) put("opening", opening)
        if (roles.isNotEmpty()) putJsonArray("roles") { roles.forEach { add(it.wireName) } }
    }
    sizeTitle?.let { put("size_title", it) }
    title?.let { put("title", it) }
    fun axis(value: ChartAxis) = buildJsonObject {
        value.title?.let { put("title", it) }
        value.format?.let { put("format", it) }
        value.min?.let { put("min", it) }
        value.max?.let { put("max", it) }
        if (value.scale == ChartScaleType.Log) put("scale", "log")
        if (value.data.isNotEmpty()) putJsonArray("data") { value.data.forEach { add(it) } }
    }
    put("x_axis", axis(xAxis))
    put("y_axis", axis(yAxis))
    if (style == ChartStyle.Combo) {
        y2Axis?.let { put("y2_axis", axis(it)) }
    }
    putJsonArray("series") {
        series.forEach { series ->
            addJsonObject {
                if (series.sourceRows.isNotEmpty()) putJsonArray("source_rows") { series.sourceRows.forEach { add(it) } }
                series.name?.let { put("name", it) }
                series.colorArgb?.let { put("color", "#" + (it and 0xffffffL).toString(16).padStart(6, '0')) }
                if (style == ChartStyle.Combo) {
                    series.kind?.let { put("kind", it.wireName) }
                    if (series.yAxisIndex != 0) put("y_axis_index", series.yAxisIndex)
                }
                if (style == ChartStyle.Scatter || style == ChartStyle.Bubble) {
                    putJsonArray("points") {
                        series.points.forEach { point ->
                            addJsonObject {
                                put("x", point.x)
                                put("y", point.y)
                                point.size?.let { put("size", it) }
                            }
                        }
                    }
                } else putJsonArray("values") { series.values.forEach { add(it) } }
            }
        }
    }
}
