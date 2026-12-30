package app.androidrik.rikkahub.data.charts

import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * v1 结构化图表契约的唯一模型。
 *
 * 本文件只依赖 Kotlin 与 kotlinx.serialization：工具执行、原生渲染、导出与后续 Web 派生视图
 * 都必须消费 [ChartModel.parse] 的同一个结果，不得各自再扫描原始 JSON 或静默丢弃字段。
 */
enum class ChartStyle(val wireName: String) {
    Line("line"),
    Bar("bar"),
    Scatter("scatter"),
    Area("area"),
    Step("step"),
    StackedBar("stacked_bar"),
    HorizontalBar("horizontal_bar"),
    Pie("pie"),
    Donut("donut"),
    StackedPercentBar("stacked_percent_bar"),
    Radar("radar"),
    Combo("combo"),
    Heatmap("heatmap"),
    Histogram("histogram"),
    Waterfall("waterfall"),
    Bubble("bubble"),
    Boxplot("boxplot"),
}

enum class ChartSeriesKind(val wireName: String) {
    Bar("bar"),
    Line("line"),
}

enum class ChartScaleType { Linear, Log }

data class ChartAxis(
    val title: String? = null,
    val data: List<String> = emptyList(),
    val min: Double? = null,
    val max: Double? = null,
    val scale: ChartScaleType = ChartScaleType.Linear,
    /** 展示建议：原生实现不认识时回退默认数字格式，不参与任何数据/值域判断。 */
    val format: String? = null,
)

data class ChartPoint(val x: Double, val y: Double, val size: Double? = null)

data class ChartSeries(
    val name: String? = null,
    /** 已规范化的不透明 ARGB 颜色（例如 #F80 -> 0xFFFF8800L）；null 表示使用客户端调色板。 */
    val colorArgb: Long? = null,
    val values: List<Double> = emptyList(),
    val points: List<ChartPoint> = emptyList(),
    val kind: ChartSeriesKind? = null,
    val yAxisIndex: Int = 0,
    val sourceRows: List<Int> = emptyList(),
)

internal fun ChartSeries.effectiveComboKind(index: Int, hasExplicitKind: Boolean = false): ChartSeriesKind =
    kind ?: if (!hasExplicitKind && index == 0) ChartSeriesKind.Bar else ChartSeriesKind.Line

data class ChartModel(
    val style: ChartStyle,
    val title: String? = null,
    val xAxis: ChartAxis = ChartAxis(),
    val yAxis: ChartAxis = ChartAxis(),
    val series: List<ChartSeries>,
    val y2Axis: ChartAxis? = null,
    val binEdges: List<Double> = emptyList(),
    val sizeTitle: String? = null,
    /** Preserve the area scale when hiding another series. Not a tool parameter. */
    internal val bubbleMaximum: Double? = null,
    val opening: Double = 0.0,
    val roles: List<WaterfallRole> = emptyList(),
) {
    /** 类目数量，取 x_axis.data 与最长系列的较大值。 */
    val categoryCount: Int
        get() = maxOf(xAxis.data.size, series.maxOfOrNull { it.values.size } ?: 0)

    fun categoryLabel(index: Int): String = xAxis.data.getOrNull(index) ?: (index + 1).toString()

    fun seriesColorArgb(index: Int): Long =
        series[index].colorArgb ?: CHART_DEFAULT_PALETTE_ARGB[index % CHART_DEFAULT_PALETTE_ARGB.size]

    companion object {
        const val CONTRACT_VERSION: Int = 1
        const val MAX_HEAT_CELLS = 4096
        const val MAX_BINS = 40
        const val MAX_SERIES: Int = 12
        const val MAX_SERIES_POINTS: Int = 2000
        const val MAX_PIE_SLICES: Int = 24
        const val MIN_RADAR_AXES: Int = 3
        const val MAX_RADAR_AXES: Int = 16
        const val MAX_RADAR_SERIES: Int = 6

        /**
         * 允许的有限数值幅值。Math 上所有 Double 都有限，但接近 Double.MAX_VALUE 时
         * 原生线性刻度的 high-low、padding 与 tick*k 会溢出甚至失控；±1e300 留足余量且远超实际统计用途。
         */
        const val MAX_ABS_VALUE: Double = 1e300

        val supportedStyles: List<String> = ChartStyle.entries.map { it.wireName }
        val supportedAxisScales: List<String> = listOf("linear", "log")

        /** 解析已解码的 JSON 参数；这是工具执行与所有视图的共同入口。 */
        fun parse(element: JsonElement): ChartParseResult = try {
            ChartParseResult.Success(parseChartModel(element))
        } catch (invalid: InvalidChart) {
            ChartParseResult.Failure(invalid.message.orEmpty())
        }

        /** 解析持久化的原始参数文本；语法损坏同样产生明确的 Failure，而不是吞成空对象。 */
        fun parse(rawArguments: String): ChartParseResult = try {
            parse(Json.parseToJsonElement(rawArguments))
        } catch (_: Exception) {
            ChartParseResult.Failure("chart arguments must be valid JSON")
        }

        /** 兼容旧调用点的只读便捷方法；新代码应使用 [parse] 并区分成功/失败。 */
        fun fromJson(element: JsonElement): ChartModel? = (parse(element) as? ChartParseResult.Success)?.model
    }
}

sealed interface ChartParseResult {
    data class Success(val model: ChartModel) : ChartParseResult
    data class Failure(val message: String) : ChartParseResult
}

/** 与原生 ChartScale 的调色板保持同一组 ARGB 值；纯逻辑层是唯一来源。 */
val CHART_DEFAULT_PALETTE_ARGB: List<Long> = listOf(
    0xFF4A7FD6L,
    0xFFE2774AL,
    0xFF4FAE7BL,
    0xFF9B6FD1L,
    0xFFD9A93AL,
    0xFFD65C8AL,
    0xFF3FA7B5L,
    0xFFB0694EL,
    0xFF7D9A3EL,
    0xFF5F7896L,
    0xFFE0605FL,
    0xFF8C8C8CL,
)

private class InvalidChart(message: String) : RuntimeException(message)

private fun invalid(message: String): Nothing = throw InvalidChart(message)

private val TOP_LEVEL_FIELDS = setOf("style", "title", "x_axis", "y_axis", "y2_axis", "series", "bin_edges", "size_title", "opening", "roles")
private val AXIS_FIELDS = setOf("title", "data", "min", "max", "scale", "format")
private val SERIES_FIELDS = setOf("name", "color", "values", "points", "kind", "y_axis_index", "source_rows")
private val POINT_FIELDS = setOf("x", "y")
private val BUBBLE_FIELDS = POINT_FIELDS + "size"
private val HEX_COLOR_REGEX = Regex("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")

private fun rejectUnknownFields(obj: JsonObject, allowed: Set<String>, path: String) {
    val unknown = obj.keys.filter { it !in allowed }.sorted()
    if (unknown.isNotEmpty()) {
        val prefix = if (path.isEmpty()) "" else "$path."
        invalid("unsupported field(s) in chart_display v1: " + unknown.joinToString { "$prefix$it" })
    }
}

private fun JsonObject.optionalString(key: String, path: String): String? {
    if (key !in this) return null
    val raw = getValue(key)
    if (raw is JsonNull || raw !is JsonPrimitive || !raw.isString) invalid("$path must be a string")
    return raw.content.ifBlank { null }
}

/** 数字必须是 JSON number（不是字符串/布尔/null），且有限并处于可渲染范围。 */
private fun finiteNumber(raw: JsonElement?, path: String, missingMessage: String = "$path must be a number"): Double {
    if (raw == null || raw is JsonNull || raw !is JsonPrimitive || raw.isString) invalid(missingMessage)
    val value = raw.doubleOrNull ?: invalid(missingMessage)
    if (!value.isFinite() || abs(value) > ChartModel.MAX_ABS_VALUE) {
        invalid("$path must be a finite number within ±${ChartModel.MAX_ABS_VALUE}")
    }
    return value
}

private fun parseStyle(raw: JsonElement?): ChartStyle {
    val name = (raw as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.contentOrNull
    return ChartStyle.entries.firstOrNull { it.wireName == name }
        ?: invalid("style must be one of ${ChartModel.supportedStyles.joinToString()}")
}

private fun parseColor(raw: JsonElement?, path: String): Long? {
    if (raw == null) return null
    val text = (raw as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.contentOrNull
    if (text == null || !HEX_COLOR_REGEX.matches(text)) {
        invalid("$path must be a hex color like '#F80' or '#FF8800'")
    }
    val hex = text.drop(1).let { rawHex ->
        if (rawHex.length == 3) rawHex.map { "$it$it" }.joinToString("") else rawHex
    }
    return 0xFF000000L or hex.toLong(16)
}

private fun parseChartModel(element: JsonElement): ChartModel {
    val obj = element as? JsonObject ?: invalid("chart arguments must be a JSON object")
    rejectUnknownFields(obj, TOP_LEVEL_FIELDS, "")
    val style = parseStyle(obj["style"])
    val edges = obj["bin_edges"]?.let { raw ->
        if (style != ChartStyle.Histogram) invalid("bin_edges is only supported for histogram")
        val array = raw as? JsonArray ?: invalid("bin_edges must be an array")
        if (array.size !in 2..ChartModel.MAX_BINS + 1) invalid("bin_edges must contain 2 to 41 boundaries")
        array.mapIndexed { index, value -> finiteNumber(value, "bin_edges[$index]") }
    }.orEmpty()
    val title = obj.optionalString("title", "title")
    if ("y2_axis" in obj && style != ChartStyle.Combo) {
        invalid("y2_axis is only supported for combo charts")
    }
    val xAxis = obj["x_axis"]?.let { parseAxis("x_axis", it, style) } ?: ChartAxis()
    val yAxis = obj["y_axis"]?.let { parseAxis("y_axis", it, style) } ?: ChartAxis()
    val y2Axis = obj["y2_axis"]?.let { parseAxis("y2_axis", it, style) }
    val series = parseSeries(obj["series"], style, xAxis, yAxis, y2Axis)
    when (style) {
        ChartStyle.StackedBar -> {
            if (series.any { it.values.size != series.first().values.size }) {
                invalid("stacked_bar requires equal series lengths")
            }
            if (stackedBarBounds(series).any { abs(it) > ChartModel.MAX_ABS_VALUE }) {
                invalid("stacked_bar totals exceed the supported range")
            }
        }
        ChartStyle.Pie, ChartStyle.Donut -> {
            if (series.size != 1) {
                invalid("${style.wireName} requires exactly 1 series")
            }
            val vals = series.single().values
            if (vals.size > ChartModel.MAX_PIE_SLICES) {
                invalid("${style.wireName} can contain at most ${ChartModel.MAX_PIE_SLICES} slices")
            }
            if (vals.any { it < 0.0 }) {
                invalid("${style.wireName} values must be >= 0")
            }
            val total = vals.sum()
            if (!total.isFinite() || total <= 0.0 || total > ChartModel.MAX_ABS_VALUE) {
                invalid("${style.wireName} total must be > 0 and within supported range")
            }
        }
        ChartStyle.StackedPercentBar -> {
            if (series.size < 2) {
                invalid("stacked_percent_bar requires at least 2 series")
            }
            val len = series.first().values.size
            if (series.any { it.values.size != len }) {
                invalid("stacked_percent_bar requires equal series lengths")
            }
            if (series.any { s -> s.values.any { it < 0.0 } }) {
                invalid("stacked_percent_bar values must be >= 0")
            }
            for (idx in 0 until len) {
                val colSum = series.sumOf { it.values[idx] }
                if (!colSum.isFinite() || colSum <= 0.0 || colSum > ChartModel.MAX_ABS_VALUE) {
                    invalid("stacked_percent_bar category total at index $idx must be > 0 and within supported range")
                }
            }
        }
        ChartStyle.Radar -> {
            if (series.size > ChartModel.MAX_RADAR_SERIES) {
                invalid("radar can contain at most ${ChartModel.MAX_RADAR_SERIES} series")
            }
            val len = series.first().values.size
            if (len !in ChartModel.MIN_RADAR_AXES..ChartModel.MAX_RADAR_AXES) {
                invalid("radar requires ${ChartModel.MIN_RADAR_AXES}..${ChartModel.MAX_RADAR_AXES} dimensions")
            }
            if (series.any { it.values.size != len }) {
                invalid("radar requires equal series lengths")
            }
            if (series.any { s -> s.values.any { it < 0.0 } }) {
                invalid("radar values must be >= 0")
            }
        }
        ChartStyle.Combo -> {
            if (series.size < 2) {
                invalid("combo requires at least 2 series")
            }
            val len = series.first().values.size
            if (series.any { it.values.size != len }) {
                invalid("combo requires equal series lengths")
            }
            val hasExplicitKind = series.any { it.kind != null }
            val resolvedKinds = series.mapIndexed { idx, s -> s.effectiveComboKind(idx, hasExplicitKind) }
            if (resolvedKinds.none { it == ChartSeriesKind.Bar } || resolvedKinds.none { it == ChartSeriesKind.Line }) {
                invalid("combo requires at least one bar series and one line series")
            }
            series.forEachIndexed { idx, s ->
                if (s.yAxisIndex == 1 && resolvedKinds[idx] != ChartSeriesKind.Line) {
                    invalid("y_axis_index=1 is only allowed for line series in combo charts")
                }
            }
            if (y2Axis != null && series.none { it.yAxisIndex == 1 }) {
                invalid("y2_axis requires at least one series with y_axis_index=1")
            }
        }
        else -> Unit
    }
    // A lone bound beyond all data leaves no axis to infer. Equality is valid:
    // the renderer pads only the free end so the boundary point stays visible.
    fun checkRange(name: String, axis: ChartAxis, values: Sequence<Double>) {
        if (axis.min != null && axis.max == null && values.none { it >= axis.min }) {
            invalid("$name.min exceeds all data")
        }
        if (axis.max != null && axis.min == null && values.none { it <= axis.max }) {
            invalid("$name.max is below all data")
        }
    }
    when (style) {
        ChartStyle.Scatter -> {
            val points = series.asSequence().flatMap { it.points }
            checkRange("x_axis", xAxis, points.map { it.x })
            checkRange("y_axis", yAxis, points.map { it.y })
        }
        ChartStyle.Combo -> {
            checkRange("y_axis", yAxis, series.asSequence().filter { it.yAxisIndex == 0 }.flatMap { it.values })
            if (y2Axis != null) {
                checkRange("y2_axis", y2Axis, series.asSequence().filter { it.yAxisIndex == 1 }.flatMap { it.values })
            }
        }
        else -> checkRange("y_axis", yAxis, series.asSequence().flatMap { it.values })
    }
    if ("size_title" in obj && style != ChartStyle.Bubble) invalid("size_title is only supported for bubble")
    if (style != ChartStyle.Waterfall && ("opening" in obj || "roles" in obj)) {
        invalid("opening and roles are only supported for waterfall")
    }
    val roles = obj["roles"]?.let { raw ->
        if (raw !is JsonArray || raw.size !in 1..ChartModel.MAX_SERIES_POINTS) invalid("Invalid roles array")
        raw.map { role ->
            if (role !is JsonPrimitive || !role.isString) invalid("Expected a waterfall role string")
            WaterfallRole.parse(role.content) ?: invalid("Unknown waterfall role")
        }
    }.orEmpty()
    val model = ChartModel(
        style, title, xAxis, yAxis, series, y2Axis, edges, obj.optionalString("size_title", "size_title"),
        opening = obj["opening"]?.let { finiteNumber(it, "opening") } ?: 0.0, roles = roles,
    )
    model.statisticsError()?.let { invalid(it) }
    return model
}

/** Each category grows away from zero in both directions. Opposite signs never cancel. */
internal fun stackedBarBounds(series: List<ChartSeries>): List<Double> {
    var lower = 0.0
    var upper = 0.0
    for (index in 0 until (series.maxOfOrNull { it.values.size } ?: 0)) {
        var positive = 0.0
        var negative = 0.0
        for (row in series) {
            val value = row.values.getOrNull(index) ?: continue
            if (value > 0) positive += value else negative += value
        }
        upper = maxOf(upper, positive)
        lower = minOf(lower, negative)
    }
    return listOf(lower, upper)
}

private fun parseAxis(axisName: String, element: JsonElement, style: ChartStyle): ChartAxis {
    val axis = element as? JsonObject ?: invalid("$axisName must be an object")
    rejectUnknownFields(axis, AXIS_FIELDS, axisName)
    val categorical = axisName == "x_axis" && style != ChartStyle.Scatter
    val hasMin = "min" in axis
    val hasMax = "max" in axis

    // data 是已知字段，但只在折线/柱状图的 X 轴有意义；其余位置显式拒绝，不能静默忽略。
    val labels: List<String> = when {
        (axisName == "y_axis" || axisName == "y2_axis") && "data" in axis ->
            invalid("$axisName.data is not supported; category labels belong to x_axis.data")
        axisName == "x_axis" && style == ChartStyle.Scatter && "data" in axis ->
            invalid("x_axis.data is not supported for scatter charts (the X axis is numeric); use points[].x")
        "data" in axis -> {
            val raw = axis.getValue("data")
            val array = raw as? JsonArray ?: invalid("$axisName.data must be an array of strings")
            if (array.isEmpty()) invalid("$axisName.data must contain at least one label")
            array.map { label ->
                val text = (label as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.contentOrNull
                text ?: invalid("$axisName.data must be an array of strings")
            }
        }
        else -> emptyList()
    }

    val title = axis.optionalString("title", "$axisName.title")
    val format = axis.optionalString("format", "$axisName.format")
    val scale: ChartScaleType = if ("scale" in axis) {
        val rawScale = axis.getValue("scale")
        val name = (rawScale as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.contentOrNull
        when (name) {
            "linear" -> ChartScaleType.Linear
            "log" -> ChartScaleType.Log
            else -> invalid("$axisName.scale must be one of ${ChartModel.supportedAxisScales.joinToString()}")
        }
    } else {
        ChartScaleType.Linear
    }

    if (style.isStatistical && (hasMin || hasMax || scale == ChartScaleType.Log)) {
        invalid("Statistical charts require linear axes with automatic bounds")
    }
    if (categorical && (hasMin || hasMax || scale == ChartScaleType.Log)) {
        invalid("x_axis.min/max and log scale are not supported for ${style.wireName} charts (the X axis is categorical); use y_axis for range and log scale")
    }
    if (axisName == "y_axis" && (style == ChartStyle.Area || style == ChartStyle.StackedBar ||
            style == ChartStyle.StackedPercentBar || style == ChartStyle.Pie || style == ChartStyle.Donut) &&
        (hasMin || hasMax || scale == ChartScaleType.Log)
    ) {
        invalid("${style.wireName} requires a linear y_axis with automatic bounds")
    }
    if (axisName == "y_axis" && style == ChartStyle.Radar && (hasMin || scale == ChartScaleType.Log)) {
        invalid("radar only supports optional positive y_axis.max on a linear scale")
    }
    if (axisName == "y_axis" && (style == ChartStyle.HorizontalBar || style == ChartStyle.Combo) &&
        (hasMin || hasMax || scale == ChartScaleType.Log)
    ) {
        invalid("${style.wireName} requires a linear y_axis starting from 0 with automatic bounds")
    }
    if (style == ChartStyle.Bar && (hasMin || hasMax)) {
        invalid("$axisName.min/max are not supported for bar charts (bars always start from 0)")
    }

    val min = if (hasMin) finiteNumber(axis.getValue("min"), "$axisName.min") else null
    val max = if (hasMax) finiteNumber(axis.getValue("max"), "$axisName.max") else null
    if (style == ChartStyle.Radar && axisName == "y_axis" && max != null && max <= 0.0) {
        invalid("y_axis.max must be > 0 for radar charts")
    }
    if (min != null && max != null && min >= max) invalid("$axisName.min must be less than $axisName.max")
    if (scale == ChartScaleType.Log) {
        if (min != null && min <= 0) invalid("$axisName.min must be > 0 on a log scale")
        if (max != null && max <= 0) invalid("$axisName.max must be > 0 on a log scale")
        if (max == Double.MIN_VALUE) invalid("$axisName.max leaves no smaller positive value on a log scale")
    }
    return ChartAxis(title = title, data = labels, min = min, max = max, scale = scale, format = format)
}

private fun parseSeries(
    element: JsonElement?,
    style: ChartStyle,
    xAxis: ChartAxis,
    yAxis: ChartAxis,
    y2Axis: ChartAxis?,
): List<ChartSeries> {
    val array = element as? JsonArray ?: invalid("series must be a non-empty array")
    if (array.isEmpty()) invalid("series must be a non-empty array")
    if (array.size > ChartModel.MAX_SERIES) invalid("series can contain at most ${ChartModel.MAX_SERIES} items")
    val yLog = yAxis.scale == ChartScaleType.Log
    val y2Log = y2Axis?.scale == ChartScaleType.Log
    val xLog = xAxis.scale == ChartScaleType.Log
    val labels = xAxis.data.takeIf { style != ChartStyle.Scatter && it.isNotEmpty() }
    return array.mapIndexed { index, rawSeries ->
        val path = "series[$index]"
        val item = rawSeries as? JsonObject ?: invalid("$path must be an object")
        rejectUnknownFields(item, SERIES_FIELDS, path)
        if ("kind" in item && style != ChartStyle.Combo) {
            invalid("$path.kind is only supported for combo charts")
        }
        if ("y_axis_index" in item && style != ChartStyle.Combo) {
            invalid("$path.y_axis_index is only supported for combo charts")
        }
        val kind = if ("kind" in item) {
            val rawKind = (item["kind"] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.contentOrNull
            ChartSeriesKind.entries.firstOrNull { it.wireName == rawKind }
                ?: invalid("$path.kind must be 'bar' or 'line'")
        } else null
        val yAxisIndex = if ("y_axis_index" in item) {
            val rawIdx = item["y_axis_index"]
            if (rawIdx !is JsonPrimitive || rawIdx is JsonNull || rawIdx.isString) {
                invalid("$path.y_axis_index must be integer 0 or 1")
            }
            val parsedIdx = rawIdx.content.toIntOrNull()
                ?: invalid("$path.y_axis_index must be integer 0 or 1")
            if (parsedIdx != 0 && parsedIdx != 1) invalid("$path.y_axis_index must be 0 or 1")
            if (parsedIdx == 1 && y2Axis == null) {
                invalid("$path.y_axis_index=1 requires y2_axis to be defined")
            }
            parsedIdx
        } else 0
        val sourceRows = item["source_rows"]?.let { rows ->
            if (style != ChartStyle.Boxplot && style != ChartStyle.Bubble && style != ChartStyle.Waterfall) invalid("$path.source_rows is unsupported for ${style.wireName}")
            if (rows !is JsonArray || rows.size !in 1..ChartModel.MAX_SERIES_POINTS) invalid("Invalid $path.source_rows")
            rows.map {
                if (it !is JsonPrimitive || it.isString) invalid("Expected integer source row")
                it.content.toIntOrNull()?.takeIf { row -> row > 0 } ?: invalid("Expected positive source row")
            }
        }.orEmpty()
        val name = item.optionalString("name", "$path.name")
        val colorArgb = parseColor(item["color"], "$path.color")
        if (style == ChartStyle.Scatter || style == ChartStyle.Bubble) {
            if ("values" in item) invalid("$path must not use 'values' for ${style.wireName} charts; use 'points'")
            val rawPoints = item["points"] ?: invalid("$path.points is required for ${style.wireName} charts")
            val points = rawPoints as? JsonArray ?: invalid("$path.points is required for ${style.wireName} charts")
            if (points.isEmpty()) invalid("$path.points must contain at least one point")
            if (points.size > ChartModel.MAX_SERIES_POINTS) {
                invalid("$path.points can contain at most ${ChartModel.MAX_SERIES_POINTS} items")
            }
            val parsedPoints = points.mapIndexed { pointIndex, rawPoint ->
                val pointPath = "$path.points[$pointIndex]"
                val point = rawPoint as? JsonObject ?: invalid("$pointPath must be an object with numeric x and y")
                rejectUnknownFields(point, if (style == ChartStyle.Bubble) BUBBLE_FIELDS else POINT_FIELDS, pointPath)
                val x = finiteNumber(point["x"], "$pointPath.x", "$pointPath must have numeric x and y")
                val y = finiteNumber(point["y"], "$pointPath.y", "$pointPath must have numeric x and y")
                if (xLog && x <= 0) invalid("$path.points[$pointIndex].x must be > 0 on a log x_axis")
                if (yLog && y <= 0) invalid("$path.points[$pointIndex].y must be > 0 on a log y_axis")
                ChartPoint(x, y, if (style == ChartStyle.Bubble) finiteNumber(point["size"], "$pointPath.size") else null)
            }
            ChartSeries(name = name, colorArgb = colorArgb, points = parsedPoints, sourceRows = sourceRows)
        } else {
            if ("points" in item) invalid("$path must not use 'points' for ${style.wireName} charts; use 'values'")
            val rawValues = item["values"] ?: invalid("$path.values is required for ${style.wireName} charts")
            val values = rawValues as? JsonArray ?: invalid("$path.values is required for ${style.wireName} charts")
            if (values.isEmpty()) invalid("$path.values must contain at least one value")
            if (values.size > ChartModel.MAX_SERIES_POINTS) {
                invalid("$path.values can contain at most ${ChartModel.MAX_SERIES_POINTS} items")
            }
            val axisLog = if (yAxisIndex == 1) y2Log else yLog
            val axisLabel = if (yAxisIndex == 1) "y2_axis" else "y_axis"
            val parsedValues = values.mapIndexed { valueIndex, rawValue ->
                val value = finiteNumber(rawValue, "$path.values[$valueIndex]")
                if (axisLog && value <= 0) invalid("$path.values[$valueIndex] must be > 0 on a log $axisLabel")
                value
            }
            if (labels != null && labels.size != parsedValues.size) {
                invalid("$path.values has ${parsedValues.size} items but x_axis.data has ${labels.size}")
            }
            ChartSeries(
                name = name,
                colorArgb = colorArgb,
                values = parsedValues,
                kind = kind,
                yAxisIndex = yAxisIndex,
                sourceRows = sourceRows,
            )
        }
    }
}
