package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.data.charts.isStatistical
import app.androidrik.rikkahub.data.charts.ResolvedChartContent
import app.androidrik.rikkahub.data.charts.resolveChartContent
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardThemeColors
import app.androidrik.rikkahub.ui.components.charts.CHART_LIBRARY
import app.androidrik.rikkahub.ui.components.charts.ChartWebDocument
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import app.androidrik.rikkahub.ui.components.charts.exportChartToSvg
import app.androidrik.rikkahub.utils.escapeHtml

/** Only successful chart_display calls reach this slot. No network or chat bridge, even for opted-in users. */
internal fun renderChartExport(
    raw: String,
    labels: ChartWebLabels,
    enabled: Boolean,
    theme: CardThemeColors = CardExportSnapshots.defaultTheme(),
    library: () -> ByteArray?,
): String = buildString {
    append("<section class=\"chart-display\">")
    when (val content = resolveChartContent(raw)) {
        is ResolvedChartContent.Unavailable -> {
            append("<strong>").append(labels.unavailable.escapeHtml()).append("</strong>")
            append("<p>").append(content.message.escapeHtml()).append("</p>")
            append("<pre>").append(raw.escapeHtml()).append("</pre>")
        }
        is ResolvedChartContent.Renderable -> {
            val chart = ChartWebDocument(content.model, labels)
            val native = content.model.style.isStatistical
            val bytes = if (enabled && !native) library() else null
            val frame = if (bytes == null || bytes.isEmpty()) null else runCatching {
                val document = inlineCardLocalAssets(chart.document(theme)) { path ->
                    bytes.takeIf { path == CHART_LIBRARY }
                }
                buildCardExportIframe(document, content.model.title ?: labels.chart, chart = true)
            }.getOrNull()
            if (native) {
                append("<div style=\"overflow:auto\">")
                append(exportChartToSvg(content.model, theme = theme))
                append(chart.tableHtml()).append("</div>")
            } else if (frame == null) {
                if (enabled) append("<strong>").append(labels.unavailable.escapeHtml()).append("</strong>")
                append("<div style=\"overflow:auto\">").append(chart.tableHtml()).append("</div>")
            } else append(frame)
            // Keep full precision and the original v1 fields even if the format hint rounds a table cell.
            append("<details><summary>").append(labels.savedData.escapeHtml()).append("</summary><pre>")
            append(raw.escapeHtml()).append("</pre></details>")
        }
    }
    append("</section>\n")
}
