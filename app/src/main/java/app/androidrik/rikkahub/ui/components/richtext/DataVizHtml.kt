package app.androidrik.rikkahub.ui.components.richtext

import java.util.Locale
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

internal const val DATA_VIZ_CSS = """
.md-metric-good { color: #1b8a5a !important; font-weight: 600; }
.md-metric-bad { color: #c62828 !important; font-weight: 600; }
@media (prefers-color-scheme: dark) {
  .md-metric-good { color: #5cd69c !important; }
  .md-metric-bad { color: #f28b82 !important; }
}
.md-inline-spark { display: block; width: 100%; height: 28px; margin-top: 4px; }
.md-progress, .md-ranking, .md-sparkline {
  margin: 1em 0; padding: 0.8em 1em; border: 1px solid color-mix(in srgb, currentColor 15%, transparent);
  border-radius: 12px; background: color-mix(in srgb, currentColor 3%, transparent);
}
.md-progress-list, .md-ranking-list { display: flex; flex-direction: column; gap: 10px; }
.md-progress-head, .md-ranking-head { display: flex; align-items: center; gap: 8px; justify-content: space-between; margin-bottom: 4px; }
.md-progress-label, .md-ranking-label { font-weight: 600; flex: 1; min-width: 0; }
.md-progress-val, .md-ranking-val { font-weight: 650; font-variant-numeric: tabular-nums; white-space: nowrap; }
.md-progress-track, .md-ranking-track {
  width: 100%; height: 7px; border-radius: 99px; overflow: hidden;
  background: color-mix(in srgb, currentColor 12%, transparent);
}
.md-progress-fill, .md-ranking-fill { height: 100%; border-radius: 99px; background: #3574d4; }
.md-progress-fill.md-tone-good { background: #1b8a5a; }
.md-progress-fill.md-tone-bad { background: #c62828; }
.md-progress-note, .md-ranking-tag { font-size: 0.84em; opacity: 0.78; }
.md-ranking-badge {
  display: inline-block; padding: 1px 6px; border-radius: 6px; font-size: 0.78em; font-weight: 700;
  background: color-mix(in srgb, #3574d4 16%, transparent); color: #3574d4; font-variant-numeric: tabular-nums;
}
.md-sparkline-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 9.5em), 1fr)); gap: 0.65em; }
.md-sparkline-card {
  padding: 0.75em; border-radius: 0.85em; break-inside: avoid;
  background: color-mix(in srgb, currentColor 7%, transparent);
}
.md-sparkline-name { font-size: 0.86em; opacity: 0.78; margin-bottom: 2px; }
.md-sparkline-val-row { display: flex; align-items: baseline; justify-content: space-between; gap: 6px; margin-bottom: 4px; }
.md-sparkline-val { font-size: 1.28em; font-weight: 700; font-variant-numeric: tabular-nums; }
.md-sparkline-change { font-size: 0.84em; }
"""

internal fun isEnhancedMetricTable(table: Element): Boolean {
    val columns = table.select("thead th").size
    val rows = table.select("tbody tr")
    return columns in 2..4 && rows.size in 1..MAX_METRICS && rows.all {
        it.childrenSize() == columns && it.child(0).text().isNotBlank() && it.child(1).text().isNotBlank()
    }
}

internal fun enhanceMetricTableHtml(doc: Document, table: Element) {
    for (row in table.select("tbody tr")) {
        if (row.childrenSize() >= 3) {
            val changeCell = row.child(2)
            val display = parseMetricSemanticChange(changeCell.text())
            if (display.tone != MetricChangeTone.NEUTRAL) {
                changeCell.text(display.text)
                changeCell.addClass(if (display.tone == MetricChangeTone.GOOD) "md-metric-good" else "md-metric-bad")
            }
        }
        if (row.childrenSize() >= 4) {
            val extraCell = row.child(3)
            val values = parseSparklineValues(extraCell.text())
            if (values != null) {
                extraCell.empty()
                extraCell.appendChild(buildInlineSparkSvgElement(doc, values, showDots = false))
            }
        }
    }
}

internal fun tryConvertProgressHtml(
    doc: Document,
    quote: Element,
    bodyEls: List<Element>,
    appendOuterTitle: (Element) -> Unit,
): Boolean {
    val table = bodyEls.singleOrNull()?.takeIf { it.normalName() == "table" } ?: return false
    val cols = table.select("thead th").size
    val rows = table.select("tbody tr")
    if (cols !in 2..3 || rows.size !in 1..MAX_PROGRESS_ROWS) return false

    val list = doc.createElement("div").addClass("md-progress-list")
    for (row in rows) {
        if (row.childrenSize() != cols || row.child(0).text().isBlank()) return false
        val rawVal = row.child(1).text().trim()
        val ratio = parseProgressRatio(rawVal) ?: return false
        val note = if (cols >= 3 && row.child(2).text().isNotBlank()) parseMetricSemanticChange(row.child(2).text()) else null

        val item = doc.createElement("div").addClass("md-progress-item")
        val head = doc.createElement("div").addClass("md-progress-head")
        head.appendChild(doc.createElement("span").addClass("md-progress-label").text(row.child(0).text()))
        head.appendChild(doc.createElement("span").addClass("md-progress-val").text(rawVal))
        item.appendChild(head)
        item.appendChild(buildProgressSvgBar(doc, ratio, note?.tone ?: MetricChangeTone.NEUTRAL))
        if (note != null && note.text.isNotEmpty()) {
            val noteDiv = doc.createElement("div").addClass("md-progress-note").text(note.text)
            if (note.tone == MetricChangeTone.GOOD) noteDiv.addClass("md-metric-good")
            if (note.tone == MetricChangeTone.BAD) noteDiv.addClass("md-metric-bad")
            item.appendChild(noteDiv)
        }
        list.appendChild(item)
    }

    quote.tagName("div").addClass("md-progress")
    appendOuterTitle(quote)
    quote.appendChild(list)
    return true
}

internal fun tryConvertRankingHtml(
    doc: Document,
    quote: Element,
    bodyEls: List<Element>,
    appendOuterTitle: (Element) -> Unit,
): Boolean {
    val table = bodyEls.singleOrNull()?.takeIf { it.normalName() == "table" } ?: return false
    val cols = table.select("thead th").size
    val rows = table.select("tbody tr")
    if (cols !in 2..3 || rows.size !in 1..MAX_RANKING_ROWS) return false

    val parsed = ArrayList<Triple<String, String, Double>>(rows.size)
    val tags = ArrayList<String?>(rows.size)
    var maxVal = 0.0
    for (row in rows) {
        if (row.childrenSize() != cols || row.child(0).text().isBlank()) return false
        val rawVal = row.child(1).text().trim()
        val score = parseRankingScore(rawVal) ?: return false
        if (score > maxVal) maxVal = score
        parsed += Triple(row.child(0).text(), rawVal, score)
        tags += if (cols >= 3 && row.child(2).text().isNotBlank()) row.child(2).text() else null
    }
    if (maxVal <= 0.0) return false

    val list = doc.createElement("div").addClass("md-ranking-list")
    parsed.forEachIndexed { idx, (label, rawVal, score) ->
        val item = doc.createElement("div").addClass("md-ranking-item")
        val head = doc.createElement("div").addClass("md-ranking-head")
        head.appendChild(doc.createElement("span").addClass("md-ranking-badge").text(String.format(Locale.US, "%02d", idx + 1)))
        head.appendChild(doc.createElement("span").addClass("md-ranking-label").text(label))
        tags[idx]?.let { head.appendChild(doc.createElement("span").addClass("md-ranking-tag").text(it)) }
        head.appendChild(doc.createElement("span").addClass("md-ranking-val").text(rawVal))
        item.appendChild(head)
        item.appendChild(buildProgressSvgBar(doc, score / maxVal, MetricChangeTone.NEUTRAL))
        list.appendChild(item)
    }

    quote.tagName("div").addClass("md-ranking")
    appendOuterTitle(quote)
    quote.appendChild(list)
    return true
}

internal fun tryConvertSparklineHtml(
    doc: Document,
    quote: Element,
    bodyEls: List<Element>,
    appendOuterTitle: (Element) -> Unit,
): Boolean {
    val table = bodyEls.singleOrNull()?.takeIf { it.normalName() == "table" } ?: return false
    val cols = table.select("thead th").size
    val rows = table.select("tbody tr")
    if (cols !in 2..4 || rows.size !in 1..MAX_SPARKLINE_ROWS) return false

    val cards = ArrayList<Element>(rows.size)
    for (row in rows) {
        if (row.childrenSize() != cols || row.child(0).text().isBlank()) return false
        val name = row.child(0).text()
        val series: List<Double>
        val current: String
        val change: MetricChangeDisplay?
        if (cols == 2) {
            series = parseSparklineValues(row.child(1).text(), minCount = 3, maxCount = MAX_SPARKLINE_POINTS) ?: return false
            current = series.last().let { v ->
                if (v == v.toLong().toDouble()) v.toLong().toString()
                else String.format(Locale.US, "%.2f", v)
            }
            change = null
        } else {
            current = row.child(1).text().trim()
            if (current.isBlank()) return false
            series = parseSparklineValues(row.child(2).text(), minCount = 3, maxCount = MAX_SPARKLINE_POINTS) ?: return false
            change = if (cols >= 4 && row.child(3).text().isNotBlank()) parseMetricSemanticChange(row.child(3).text()) else null
        }

        val card = doc.createElement("div").addClass("md-sparkline-card")
        card.appendChild(doc.createElement("div").addClass("md-sparkline-name").text(name))
        val valRow = doc.createElement("div").addClass("md-sparkline-val-row")
        valRow.appendChild(doc.createElement("span").addClass("md-sparkline-val").text(current))
        if (change != null && change.text.isNotEmpty()) {
            val chSpan = doc.createElement("span").addClass("md-sparkline-change").text(change.text)
            if (change.tone == MetricChangeTone.GOOD) chSpan.addClass("md-metric-good")
            if (change.tone == MetricChangeTone.BAD) chSpan.addClass("md-metric-bad")
            valRow.appendChild(chSpan)
        }
        card.appendChild(valRow)
        card.appendChild(buildInlineSparkSvgElement(doc, series, showDots = true))
        cards.add(card)
    }

    val grid = doc.createElement("div").addClass("md-sparkline-grid")
    cards.forEach { grid.appendChild(it) }
    quote.tagName("div").addClass("md-sparkline")
    appendOuterTitle(quote)
    quote.appendChild(grid)
    return true
}

internal fun buildProgressSvgBar(doc: Document, ratio: Double, tone: MetricChangeTone, minimum: Double = 0.02): Element {
    val fillWidth = (ratio.coerceIn(minimum, 1.0) * 100.0)
    val fillHex = when (tone) {
        MetricChangeTone.GOOD -> "#1b8a5a"
        MetricChangeTone.BAD -> "#c62828"
        MetricChangeTone.NEUTRAL -> "#3574d4"
    }
    val wStr = String.format(Locale.US, "%.2f", fillWidth)
    val svg = "<svg viewBox=\"0 0 100 8\" preserveAspectRatio=\"none\" width=\"100%\" height=\"8\">" +
        "<rect x=\"0\" y=\"0\" width=\"100\" height=\"8\" rx=\"4\" fill=\"currentColor\" fill-opacity=\"0.14\"/>" +
        "<rect x=\"0\" y=\"0\" width=\"$wStr\" height=\"8\" rx=\"4\" fill=\"$fillHex\"/>" +
        "</svg>"
    return Jsoup.parse(svg, "", Parser.xmlParser()).child(0).also { it.remove() }
}

private fun buildInlineSparkSvgElement(doc: Document, values: List<Double>, showDots: Boolean): Element {
    val w = 160.0
    val h = 32.0
    val pad = 3.5
    val minVal = values.min()
    val maxVal = values.max()
    val span = maxVal - minVal
    val pw = w - pad * 2
    val ph = h - pad * 2
    fun xOf(idx: Int) = pad + pw * idx / (values.size - 1).coerceAtLeast(1)
    fun yOf(v: Double) = if (span == 0.0) h / 2.0 else pad + ph * (1.0 - (v - minVal) / span)

    val pts = values.mapIndexed { idx, v -> xOf(idx) to yOf(v) }
    val lineD = buildString {
        pts.forEachIndexed { idx, (x, y) ->
            append(if (idx == 0) 'M' else 'L')
            append(String.format(Locale.US, "%.2f %.2f ", x, y))
        }
    }.trim()
    val areaD = "$lineD L${String.format(Locale.US, "%.2f %.2f", pts.last().first, h - pad)} " +
        "L${String.format(Locale.US, "%.2f %.2f", pts.first().first, h - pad)} Z"

    val dots = if (showDots) {
        val last = pts.last()
        String.format(Locale.US, "<circle cx=\"%.2f\" cy=\"%.2f\" r=\"2.6\" fill=\"#3574d4\"/>", last.first, last.second)
    } else ""

    val svg = "<svg class=\"md-inline-spark\" viewBox=\"0 0 160 32\" preserveAspectRatio=\"none\">" +
        "<path d=\"$areaD\" fill=\"#3574d4\" fill-opacity=\"0.15\"/>" +
        "<path d=\"$lineD\" fill=\"none\" stroke=\"#3574d4\" stroke-width=\"2\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/>" +
        dots + "</svg>"
    return Jsoup.parse(svg, "", Parser.xmlParser()).child(0).also { it.remove() }
}
