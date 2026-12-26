package app.androidrik.rikkahub.data.charts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 历史坏数据只用于“把已保存的内容读出来”，绝不参与 ChartModel 或原生/Web 绘制。 */
sealed interface ChartRecovery {
    val title: String?
    val displayedRowCount: Int
    val totalRowCount: Int

    /** 折线/柱状图形态：按类目对齐的原始 values。 */
    data class Values(
        override val title: String?,
        val xAxisTitle: String?,
        val xLabels: List<String?>?,
        val series: List<RecoveredValueSeries>,
        override val displayedRowCount: Int,
        override val totalRowCount: Int,
    ) : ChartRecovery

    /** 散点图形态：按系列分组的原始 points。 */
    data class Points(
        override val title: String?,
        val xAxisTitle: String?,
        val yAxisTitle: String?,
        val series: List<RecoveredPointSeries>,
        override val displayedRowCount: Int,
        override val totalRowCount: Int,
    ) : ChartRecovery
}

data class RecoveredValueSeries(val name: String?, val values: List<String?>)

data class RecoveredPointSeries(val name: String?, val points: List<RecoveredPoint>)

data class RecoveredPoint(val x: String?, val y: String?)

/** 展示层对原始参数的处理结果：二选一，永不为“成功但无内容”。 */
sealed interface ResolvedChartContent {
    data class Renderable(val model: ChartModel) : ResolvedChartContent
    data class Unavailable(
        val message: String,
        val rawArguments: String,
        val recovery: ChartRecovery?,
    ) : ResolvedChartContent
}

/**
 * 历史消息的读路径。合法的 success 输入进入唯一模型；其余一律进入可见的 Unavailable，
 * 不返回 null 让调用方静默跳过，也不把部分合法数据伪装成可绘制图表。
 */
fun resolveChartContent(rawArguments: String): ResolvedChartContent {
    val element = try {
        Json.parseToJsonElement(rawArguments.ifBlank { "{}" })
    } catch (_: Exception) {
        return ResolvedChartContent.Unavailable(
            message = "chart arguments must be valid JSON",
            rawArguments = rawArguments,
            recovery = null,
        )
    }
    return when (val parsed = ChartModel.parse(element)) {
        is ChartParseResult.Success -> ResolvedChartContent.Renderable(parsed.model)
        is ChartParseResult.Failure -> ResolvedChartContent.Unavailable(
            message = parsed.message,
            rawArguments = rawArguments,
            recovery = ChartRecoveryReader.fromJson(element),
        )
    }
}

object ChartRecoveryReader {
    /** 单表最多展示的行数；完整原文仍由调用方从 rawArguments 提供。 */
    const val MAX_DISPLAYED_ROWS: Int = 200
    private const val MAX_PREVIEW_CELLS = 800
    private const val MAX_CELL_CHARS: Int = 160

    fun fromArguments(rawArguments: String): ChartRecovery? = try {
        fromJson(Json.parseToJsonElement(rawArguments.ifBlank { "{}" }))
    } catch (_: Exception) {
        null
    }

    fun fromJson(element: JsonElement?): ChartRecovery? {
        val root = element as? JsonObject ?: return null
        val title = root.stringValue("title")
        val rawSeries = root["series"] as? JsonArray ?: return null
        // Never silently select a subset of columns: show the complete raw arguments instead.
        if (rawSeries.size > ChartModel.MAX_SERIES) return null
        val valuesSeries = mutableListOf<Pair<String?, JsonArray>>()
        val pointsSeries = mutableListOf<Pair<String?, JsonArray>>()
        for (raw in rawSeries) {
            val item = raw as? JsonObject ?: continue
            val name = item.stringValue("name")
            val values = item["values"] as? JsonArray
            val points = item["points"] as? JsonArray
            val valueArray = values?.takeIf { it.isNotEmpty() }
            val pointArray = points?.takeIf { it.isNotEmpty() }
            // 同时出现两种数据形状时无法判断哪一份才是模型本意，只用原始 JSON 兜底，不擅自二选一。
            if (valueArray != null && pointArray != null) return null
            when {
                valueArray != null -> valuesSeries += name to valueArray
                pointArray != null -> pointsSeries += name to pointArray
            }
        }
        if (valuesSeries.isNotEmpty() && pointsSeries.isNotEmpty()) return null
        if (valuesSeries.isNotEmpty()) return recoverValues(root, title, valuesSeries)
        if (pointsSeries.isNotEmpty()) return recoverPoints(root, title, pointsSeries)
        return null
    }

    private fun recoverValues(
        root: JsonObject,
        title: String?,
        allSeries: List<Pair<String?, JsonArray>>,
    ): ChartRecovery.Values? {
        val rawLabels = (root["x_axis"] as? JsonObject)?.get("data") as? JsonArray
        val labels = rawLabels?.take(MAX_DISPLAYED_ROWS)?.map(::rawCell)
        val totalRows = maxOf(rawLabels?.size ?: 0, allSeries.maxOfOrNull { it.second.size } ?: 0)
        if (totalRows == 0) return null
        val displayed = minOf(totalRows, MAX_DISPLAYED_ROWS, MAX_PREVIEW_CELLS / (1 + allSeries.size))
        return ChartRecovery.Values(
            title = title,
            xAxisTitle = (root["x_axis"] as? JsonObject)?.stringValue("title"),
            xLabels = labels?.take(displayed),
            series = allSeries.map { (name, values) ->
                RecoveredValueSeries(
                    name = name,
                    values = List(displayed) { index -> values.getOrNull(index)?.let(::rawCell) },
                )
            },
            displayedRowCount = displayed,
            totalRowCount = totalRows,
        )
    }

    private fun recoverPoints(
        root: JsonObject,
        title: String?,
        allSeries: List<Pair<String?, JsonArray>>,
    ): ChartRecovery.Points? {
        val totalRows = allSeries.sumOf { it.second.size }
        if (totalRows == 0) return null
        var remaining = MAX_DISPLAYED_ROWS
        var displayed = 0
        val displayedSeries = buildList {
            for ((name, points) in allSeries) {
                if (remaining <= 0) break
                val shown = points.take(remaining).map { point ->
                    if (point is JsonObject) {
                        RecoveredPoint(point["x"]?.let(::rawCell), point["y"]?.let(::rawCell))
                    } else {
                        RecoveredPoint(x = rawCell(point), y = null)
                    }
                }
                remaining -= shown.size
                displayed += shown.size
                add(RecoveredPointSeries(name, shown))
            }
        }
        return ChartRecovery.Points(
            title = title,
            xAxisTitle = (root["x_axis"] as? JsonObject)?.stringValue("title"),
            yAxisTitle = (root["y_axis"] as? JsonObject)?.stringValue("title"),
            series = displayedSeries,
            displayedRowCount = displayed,
            totalRowCount = totalRows,
        )
    }

    private fun JsonObject.stringValue(key: String): String? {
        val raw = get(key)
        if (raw !is JsonPrimitive || raw is JsonNull || !raw.isString) return null
        return raw.content.take(MAX_CELL_CHARS).ifBlank { null }
    }

    /** 保留原始 token 的可读形式；字符串不额外包引号，null/布尔/数字按原样显示。 */
    private fun rawCell(element: JsonElement): String {
        val text = when (element) {
            is JsonNull -> "null"
            is JsonPrimitive -> element.content
            else -> element.toString()
        }
        return if (text.length > MAX_CELL_CHARS) text.take(MAX_CELL_CHARS - 1) + "…" else text
    }
}
