package app.androidrik.rikkahub.ui.components.charts

import android.content.Context
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.ChartAxis
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.ui.components.cards.CARD_ASSET_BASE_URL
import app.androidrik.rikkahub.ui.components.cards.CardDocumentBuilder
import app.androidrik.rikkahub.ui.components.cards.CardThemeColors
import app.androidrik.rikkahub.utils.escapeHtml
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class ChartWebLabels(
    val language: String,
    val chart: String,
    val table: String,
    val series: String,
    val unavailable: String,
    val savedData: String,
    val defaultName: (Int) -> String,
) {
    companion object {
        fun from(context: Context) = ChartWebLabels(
            language = context.resources.configuration.locales[0].toLanguageTag(),
            chart = context.getString(R.string.chart_mode_chart),
            table = context.getString(R.string.chart_mode_table),
            series = context.getString(R.string.chart_series),
            unavailable = context.getString(R.string.chart_unavailable_title),
            savedData = context.getString(R.string.chart_saved_arguments_show),
            defaultName = { context.getString(R.string.chart_series_name, it) },
        )
    }
}

internal const val CHART_LIBRARY = "chart.umd.min.js"

/** C1. The only dynamic script input is inert JSON, never source code or Chart.js options. */
internal class ChartWebDocument(private val model: ChartModel, private val labels: ChartWebLabels) {
    private val names = model.series.mapIndexed { i, s -> s.name ?: labels.defaultName(i + 1) }
    private fun color(i: Int) = "#" + (model.seriesColorArgb(i) and 0xffffff).toString(16).padStart(6, '0')

    fun tableHtml(): String = buildString {
        val data = model.buildTableData(model.seriesColors(), names, labels.series)
        append("<table><caption>").append((model.title ?: labels.table).escapeHtml()).append("</caption>")
        append("<thead><tr>")
        data.columns.forEach { append("<th scope=\"col\">").append(it.title.escapeHtml()).append("</th>") }
        append("</tr></thead><tbody>")
        data.rows.forEach { row ->
            append("<tr>")
            row.forEachIndexed { i, value ->
                if (i == 0) append("<th scope=\"row\">").append(value.escapeHtml()).append("</th>")
                else append("<td>").append(value.escapeHtml()).append("</td>")
            }
            append("</tr>")
        }
        append("</tbody></table>")
    }

    private fun axis(axis: ChartAxis, scale: ChartAxisScale?) = buildJsonObject {
        put("title", axis.title.orEmpty())
        if (scale == null) {
            put("type", "category")
        } else {
            put("type", if (scale.log) "logarithmic" else "linear")
            put("min", scale.min)
            put("max", scale.max)
            put("ticks", buildJsonArray {
                scale.ticks.forEach { tick ->
                    add(buildJsonObject {
                        put("value", tick)
                        put("text", formatChartNumber(tick, axis.format, scale.tickDecimals))
                    })
                }
            })
        }
    }

    internal fun payload(): String {
        val geometry = model.buildGeometry()
        return buildJsonObject {
            put("type", model.style.wireName)
            put("x", axis(model.xAxis, geometry.xScale))
            put("y", axis(model.yAxis, geometry.yScale))
            put("labels", buildJsonArray {
                repeat(geometry.categoryCount) { add(model.categoryLabel(it)) }
            })
            put("series", buildJsonArray {
                model.series.forEachIndexed { i, series ->
                    add(buildJsonObject {
                        put("label", names[i])
                        put("color", color(i))
                        put("data", buildJsonArray {
                            if (model.style == ChartStyle.Scatter) {
                                series.points.forEach { point ->
                                    add(buildJsonObject {
                                        put("x", point.x)
                                        put("y", point.y)
                                    })
                                }
                            } else series.values.forEach { add(JsonPrimitive(it)) }
                        })
                    })
                }
            })
        }.toString().replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026")
            .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
    }

    /** Pass this body to CardWebView in the verification host. Never enable external assets or RPC. */
    fun body(): String = buildString {
        append("<body lang=\"").append(labels.language.escapeHtml()).append("\"><style>")
        append(CHART_STYLE).append("</style><main>")
        model.title?.let { append("<h2>").append(it.escapeHtml()).append("</h2>") }
        append("<div id=\"modes\" hidden>")
        append("<button id=\"chart\" aria-controls=\"plot\">").append(labels.chart.escapeHtml()).append("</button>")
        append("<button id=\"table\" aria-controls=\"values\">").append(labels.table.escapeHtml()).append("</button></div>")
        append("<div id=\"plot\"><div id=\"frame\"><canvas role=\"img\" aria-label=\"")
        append((model.title ?: labels.chart).escapeHtml()).append("\"></canvas></div>")
        if (names.size > 1 || model.series.single().name != null) {
            append("<ul>")
            names.forEachIndexed { i, name ->
                append("<li><i style=\"background:").append(color(i)).append("\"></i>")
                append(name.escapeHtml()).append("</li>")
            }
            append("</ul>")
        }
        append("</div><p role=\"status\">").append(labels.unavailable.escapeHtml()).append("</p>")
        append("<div id=\"values\" tabindex=\"0\" role=\"region\" aria-label=\"")
        append(labels.table.escapeHtml()).append("\">").append(tableHtml()).append("</div></main>")
        append("<script type=\"application/json\" id=\"data\">").append(payload()).append("</script>")
        append("<script src=\"").append(CARD_ASSET_BASE_URL).append(CHART_LIBRARY).append("\"></script>")
        append("<script>").append(CHART_SCRIPT).append("</script></body>")
    }

    fun document(theme: CardThemeColors): String = CardDocumentBuilder.buildDocument(
        rawHtml = body(),
        theme = theme,
        allowExternalResources = false,
        enableInteraction = false,
        enableCommunityCompat = false,
    )
}
