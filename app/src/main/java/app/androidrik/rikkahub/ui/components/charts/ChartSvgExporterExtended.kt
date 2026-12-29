package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartSeriesKind
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.effectiveComboKind
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal fun Float.svgFloat(): String = String.format(Locale.US, "%.2f", this)

internal fun String.escapeSvgXml(): String = buildString(length) {
    for (ch in this@escapeSvgXml) {
        when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(ch)
        }
    }
}

internal fun StringBuilder.appendExtendedChartSvgBody(
    spec: ChartModel,
    geometry: ChartGeometry,
    seriesNames: List<String>,
    seriesHex: List<String>,
    bg: String,
    w: Float,
    h: Float,
    plotLeft: Float,
    plotTop: Float,
    plotRight: Float,
    plotBottom: Float,
    ink: String,
    muted: String,
    grid: String,
    axisColor: String,
) {
    val plotW = plotRight - plotLeft
    val plotH = plotBottom - plotTop
    val count = geometry.categoryCount
    val yScale = geometry.yScale

    when (spec.style) {
        ChartStyle.HorizontalBar -> {
            val leftMargin = max(plotLeft, min(w * 0.32f, 160f))
            val hW = plotRight - leftMargin
            fun xToPx(v: Double): Float = leftMargin + yScale.fraction(v) * hW
            yScale.ticks.forEach { tick ->
                val px = xToPx(tick)
                val lbl = formatChartNumber(tick, spec.yAxis.format, yScale.tickDecimals)
                append("<line x1=\"").append(px.svgFloat()).append("\" y1=\"").append(plotTop.svgFloat())
                append("\" x2=\"").append(px.svgFloat()).append("\" y2=\"").append(plotBottom.svgFloat())
                append("\" stroke=\"").append(grid.escapeSvgXml()).append("\" stroke-width=\"1\"/>\n")
                append("<text x=\"").append(px.svgFloat()).append("\" y=\"").append((plotBottom + 16f).svgFloat())
                append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"11\" fill=\"").append(muted.escapeSvgXml()).append("\">")
                append(lbl.escapeSvgXml()).append("</text>\n")
            }
            val baseX = xToPx(0.0.coerceIn(yScale.min, yScale.max))
            append("<line x1=\"").append(baseX.svgFloat()).append("\" y1=\"").append(plotTop.svgFloat())
            append("\" x2=\"").append(baseX.svgFloat()).append("\" y2=\"").append(plotBottom.svgFloat())
            append("\" stroke=\"").append(axisColor.escapeSvgXml()).append("\" stroke-width=\"1.2\"/>\n")
            if (count > 0) {
                val slot = plotH / count
                val groupH = slot * 0.72f
                val gap = barGap(groupH, spec.series.size, 2f)
                val barH = ((groupH - gap * (spec.series.size - 1)) / spec.series.size).coerceAtMost(28f)
                val totalH = barH * spec.series.size + gap * (spec.series.size - 1)
                for (i in 0 until count) {
                    val cy = plotTop + slot * (i + 0.5f)
                    append("<text x=\"").append((leftMargin - 8f).svgFloat()).append("\" y=\"").append((cy + 4f).svgFloat())
                    append("\" text-anchor=\"end\" font-family=\"sans-serif\" font-size=\"11\" fill=\"").append(muted.escapeSvgXml()).append("\">")
                    append(spec.categoryLabel(i).take(16).escapeSvgXml()).append("</text>\n")
                    val groupTop = cy - totalH / 2f
                    spec.series.forEachIndexed { sIdx, s ->
                        val v = s.values.getOrNull(i) ?: return@forEachIndexed
                        val vx = xToPx(v)
                        if (vx == baseX) return@forEachIndexed
                        val top = groupTop + sIdx * (barH + gap)
                        append("<rect x=\"").append(min(baseX, vx).svgFloat()).append("\" y=\"").append(top.svgFloat())
                        append("\" width=\"").append(max(0f, max(baseX, vx) - min(baseX, vx)).svgFloat())
                        append("\" height=\"").append(barH.svgFloat()).append("\" rx=\"3\" fill=\"").append(seriesHex[sIdx]).append("\"/>\n")
                    }
                }
            }
        }

        ChartStyle.Pie, ChartStyle.Donut -> {
            val values = spec.series.firstOrNull()?.values ?: return
            val total = values.sum()
            if (total <= 0.0) return
            val cx = (plotLeft + plotRight) / 2f
            val cy = (plotTop + plotBottom) / 2f
            val radius = (min(plotW, plotH) * 0.44f).coerceAtLeast(24f)
            val donut = spec.style == ChartStyle.Donut
            val innerR = if (donut) radius * DONUT_INNER_FRACTION else 0f
            var angleDeg = -90.0
            values.forEachIndexed { idx, v ->
                val frac = (v / total).coerceAtLeast(0.0)
                val sweep = frac * 360.0
                if (sweep <= 0.0) return@forEachIndexed
                val fill = "#" + (CHART_DEFAULT_HEX_LIST[idx % CHART_DEFAULT_HEX_LIST.size])
                if (sweep >= 359.95) {
                    append("<circle cx=\"").append(cx.svgFloat()).append("\" cy=\"").append(cy.svgFloat())
                    append("\" r=\"").append(radius.svgFloat()).append("\" fill=\"").append(fill).append("\"/>\n")
                    if (donut) {
                        append("<circle cx=\"").append(cx.svgFloat()).append("\" cy=\"").append(cy.svgFloat())
                        append("\" r=\"").append(innerR.svgFloat()).append("\" fill=\"").append(bg.escapeSvgXml()).append("\"/>\n")
                    }
                } else {
                    val a1 = angleDeg * PI / 180.0
                    val a2 = (angleDeg + sweep) * PI / 180.0
                    val large = if (sweep > 180.0) 1 else 0
                    val ox1 = cx + (cos(a1) * radius).toFloat()
                    val oy1 = cy + (sin(a1) * radius).toFloat()
                    val ox2 = cx + (cos(a2) * radius).toFloat()
                    val oy2 = cy + (sin(a2) * radius).toFloat()
                    append("<path d=\"")
                    if (donut) {
                        val ix1 = cx + (cos(a1) * innerR).toFloat()
                        val iy1 = cy + (sin(a1) * innerR).toFloat()
                        val ix2 = cx + (cos(a2) * innerR).toFloat()
                        val iy2 = cy + (sin(a2) * innerR).toFloat()
                        append("M").append(ox1.svgFloat()).append(' ').append(oy1.svgFloat())
                        append(" A").append(radius.svgFloat()).append(' ').append(radius.svgFloat()).append(" 0 ").append(large).append(" 1 ").append(ox2.svgFloat()).append(' ').append(oy2.svgFloat())
                        append(" L").append(ix2.svgFloat()).append(' ').append(iy2.svgFloat())
                        append(" A").append(innerR.svgFloat()).append(' ').append(innerR.svgFloat()).append(" 0 ").append(large).append(" 0 ").append(ix1.svgFloat()).append(' ').append(iy1.svgFloat())
                        append(" Z")
                    } else {
                        append("M").append(cx.svgFloat()).append(' ').append(cy.svgFloat())
                        append(" L").append(ox1.svgFloat()).append(' ').append(oy1.svgFloat())
                        append(" A").append(radius.svgFloat()).append(' ').append(radius.svgFloat()).append(" 0 ").append(large).append(" 1 ").append(ox2.svgFloat()).append(' ').append(oy2.svgFloat())
                        append(" Z")
                    }
                    append("\" fill=\"").append(fill).append("\"/>\n")
                }
                angleDeg += sweep
            }
            if (donut) {
                append("<text x=\"").append(cx.svgFloat()).append("\" y=\"").append((cy + 4f).svgFloat())
                append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"13\" font-weight=\"700\" fill=\"").append(ink.escapeSvgXml()).append("\">")
                append(formatChartNumber(total, spec.yAxis.format).escapeSvgXml()).append("</text>\n")
            }
        }

        ChartStyle.StackedPercentBar -> {
            fun yToPx(pct: Double): Float = plotBottom - yScale.fraction(pct) * plotH
            if (count > 0) {
                val slot = plotW / count
                val stride = max(1, (count + 9) / 10)
                for (i in 0 until count step stride) {
                    val cx = plotLeft + slot * (i + 0.5f)
                    append("<text x=\"").append(cx.svgFloat()).append("\" y=\"").append((plotBottom + 16f).svgFloat())
                    append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"11\" fill=\"").append(muted.escapeSvgXml()).append("\">")
                    append(spec.categoryLabel(i).take(14).escapeSvgXml()).append("</text>\n")
                }
                val barW = (slot * 0.72f).coerceAtMost(48f)
                append("<line x1=\"").append(plotLeft.svgFloat()).append("\" y1=\"").append(plotBottom.svgFloat())
                append("\" x2=\"").append(plotRight.svgFloat()).append("\" y2=\"").append(plotBottom.svgFloat())
                append("\" stroke=\"").append(axisColor.escapeSvgXml()).append("\" stroke-width=\"1.2\"/>\n")
                for (catIdx in 0 until count) {
                    val catSum = spec.series.sumOf { (it.values.getOrNull(catIdx) ?: 0.0).coerceAtLeast(0.0) }
                    if (catSum <= 0.0) continue
                    var acc = 0.0
                    val left = plotLeft + slot * (catIdx + 0.5f) - barW / 2f
                    spec.series.forEachIndexed { sIdx, s ->
                        val v = (s.values.getOrNull(catIdx) ?: return@forEachIndexed).coerceAtLeast(0.0)
                        val end = (acc + v / catSum * 100.0).coerceAtMost(100.0)
                        val yBot = yToPx(acc)
                        val yTop = yToPx(end)
                        acc = end
                        if (yBot > yTop) {
                            append("<rect x=\"").append(left.svgFloat()).append("\" y=\"").append(yTop.svgFloat())
                            append("\" width=\"").append(barW.svgFloat()).append("\" height=\"").append((yBot - yTop).svgFloat())
                            append("\" fill=\"").append(seriesHex[sIdx]).append("\"/>\n")
                        }
                    }
                }
            }
        }

        ChartStyle.Radar -> {
            if (count >= 3) {
                val cx = (plotLeft + plotRight) / 2f
                val cy = (plotTop + plotBottom) / 2f
                val radius = (min(plotW, plotH) * 0.36f).coerceAtLeast(24f)
                fun vx(idx: Int, frac: Float): Float = cx + (cos(-PI / 2.0 + 2.0 * PI * idx / count) * radius * frac).toFloat()
                fun vy(idx: Int, frac: Float): Float = cy + (sin(-PI / 2.0 + 2.0 * PI * idx / count) * radius * frac).toFloat()
                yScale.ticks.drop(1).forEach { tick ->
                    val f = yScale.fraction(tick).coerceIn(0f, 1f)
                    if (f > 0f) {
                        val pts = (0 until count).joinToString(" ") { i -> "${vx(i, f).svgFloat()},${vy(i, f).svgFloat()}" }
                        append("<polygon points=\"").append(pts).append("\" fill=\"none\" stroke=\"").append(grid.escapeSvgXml()).append("\" stroke-width=\"1\"/>\n")
                    }
                }
                for (i in 0 until count) {
                    val ex = vx(i, 1f)
                    val ey = vy(i, 1f)
                    append("<line x1=\"").append(cx.svgFloat()).append("\" y1=\"").append(cy.svgFloat())
                    append("\" x2=\"").append(ex.svgFloat()).append("\" y2=\"").append(ey.svgFloat())
                    append("\" stroke=\"").append(axisColor.escapeSvgXml()).append("\" stroke-opacity=\"0.6\" stroke-width=\"1\"/>\n")
                    val angle = -PI / 2.0 + 2.0 * PI * i / count
                    val cosA = cos(angle)
                    val anchor = when {
                        cosA > 0.2 -> "start"
                        cosA < -0.2 -> "end"
                        else -> "middle"
                    }
                    val lx = cx + (cos(angle) * (radius + 14f)).toFloat()
                    val ly = cy + (sin(angle) * (radius + 14f)).toFloat() + 4f
                    append("<text x=\"").append(lx.svgFloat()).append("\" y=\"").append(ly.svgFloat())
                    append("\" text-anchor=\"").append(anchor).append("\" font-family=\"sans-serif\" font-size=\"11\" fill=\"").append(muted.escapeSvgXml()).append("\">")
                    append(spec.categoryLabel(i).take(14).escapeSvgXml()).append("</text>\n")
                }
                spec.series.forEachIndexed { sIdx, s ->
                    val pts = (0 until count).joinToString(" ") { i ->
                        val f = yScale.fraction(s.values.getOrNull(i) ?: 0.0).coerceIn(0f, 1f)
                        "${vx(i, f).svgFloat()},${vy(i, f).svgFloat()}"
                    }
                    append("<polygon points=\"").append(pts).append("\" fill=\"").append(seriesHex[sIdx])
                    append("\" fill-opacity=\"0.20\" stroke=\"").append(seriesHex[sIdx]).append("\" stroke-width=\"2\"/>\n")
                }
            }
        }

        ChartStyle.Combo -> {
            val y2Scale = geometry.y2Scale
            val cRight = if (y2Scale != null) (plotRight - 36f).coerceAtLeast(plotLeft + 80f) else plotRight
            val cW = cRight - plotLeft
            fun yL(v: Double): Float = plotBottom - yScale.fraction(v) * plotH
            fun yR(v: Double): Float = if (y2Scale != null) plotBottom - y2Scale.fraction(v) * plotH else yL(v)
            if (y2Scale != null && spec.y2Axis != null) {
                y2Scale.ticks.forEach { tick ->
                    val py = yR(tick)
                    val lbl = formatChartNumber(tick, spec.y2Axis.format, y2Scale.tickDecimals)
                    append("<text x=\"").append((cRight + 6f).svgFloat()).append("\" y=\"").append((py + 4f).svgFloat())
                    append("\" font-family=\"sans-serif\" font-size=\"11\" fill=\"").append(muted.escapeSvgXml()).append("\">")
                    append(lbl.escapeSvgXml()).append("</text>\n")
                }
                spec.y2Axis.title?.let { rTitle ->
                    append("<text x=\"").append(cRight.svgFloat()).append("\" y=\"").append((plotTop - 8f).coerceAtLeast(16f).svgFloat())
                    append("\" text-anchor=\"end\" font-family=\"sans-serif\" font-size=\"12\" fill=\"").append(muted.escapeSvgXml()).append("\">")
                    append(rTitle.escapeSvgXml()).append("</text>\n")
                }
            }
            if (count > 0) {
                val slot = cW / count
                val stride = max(1, (count + 9) / 10)
                for (i in 0 until count step stride) {
                    val cx = plotLeft + slot * (i + 0.5f)
                    append("<text x=\"").append(cx.svgFloat()).append("\" y=\"").append((plotBottom + 16f).svgFloat())
                    append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"11\" fill=\"").append(muted.escapeSvgXml()).append("\">")
                    append(spec.categoryLabel(i).take(14).escapeSvgXml()).append("</text>\n")
                }
                val baselineY = yL(0.0.coerceIn(yScale.min, yScale.max))
                append("<line x1=\"").append(plotLeft.svgFloat()).append("\" y1=\"").append(baselineY.svgFloat())
                append("\" x2=\"").append(cRight.svgFloat()).append("\" y2=\"").append(baselineY.svgFloat())
                append("\" stroke=\"").append(axisColor.escapeSvgXml()).append("\" stroke-width=\"1.2\"/>\n")

                val hasExplicit = spec.series.any { it.kind != null }
                val barIndices = spec.series.indices.filter { spec.series[it].effectiveComboKind(it, hasExplicit) == ChartSeriesKind.Bar }
                val lineIndices = spec.series.indices.filter { spec.series[it].effectiveComboKind(it, hasExplicit) == ChartSeriesKind.Line }
                if (barIndices.isNotEmpty()) {
                    val groupW = slot * 0.68f
                    val gap = barGap(groupW, barIndices.size, 2f)
                    val barW = ((groupW - gap * (barIndices.size - 1)) / barIndices.size).coerceAtMost(40f)
                    val totalW = barW * barIndices.size + gap * (barIndices.size - 1)
                    for (catIdx in 0 until count) {
                        val gLeft = plotLeft + slot * (catIdx + 0.5f) - totalW / 2f
                        barIndices.forEachIndexed { pos, sIdx ->
                            val v = spec.series[sIdx].values.getOrNull(catIdx) ?: return@forEachIndexed
                            val vy = yL(v)
                            if (vy != baselineY) {
                                append("<rect x=\"").append((gLeft + pos * (barW + gap)).svgFloat()).append("\" y=\"").append(min(vy, baselineY).svgFloat())
                                append("\" width=\"").append(barW.svgFloat()).append("\" height=\"").append(max(0f, max(vy, baselineY) - min(vy, baselineY)).svgFloat())
                                append("\" rx=\"3\" fill=\"").append(seriesHex[sIdx]).append("\"/>\n")
                            }
                        }
                    }
                }
                lineIndices.forEach { sIdx ->
                    val s = spec.series[sIdx]
                    val col = seriesHex[sIdx]
                    val useR = s.yAxisIndex == 1 && y2Scale != null
                    val pts = buildString {
                        s.values.forEachIndexed { idx, v ->
                            val px = plotLeft + slot * (idx + 0.5f)
                            val py = if (useR) yR(v) else yL(v)
                            if (idx == 0) append('M').append(px.svgFloat()).append(' ').append(py.svgFloat())
                            else append(" L").append(px.svgFloat()).append(' ').append(py.svgFloat())
                        }
                    }
                    if (pts.isNotEmpty()) {
                        append("<path d=\"").append(pts).append("\" fill=\"none\" stroke=\"").append(col)
                        append("\" stroke-width=\"2.5\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/>\n")
                    }
                    if (count <= 40 || s.values.size == 1) {
                        s.values.forEachIndexed { idx, v ->
                            val px = plotLeft + slot * (idx + 0.5f)
                            val py = if (useR) yR(v) else yL(v)
                            append("<circle cx=\"").append(px.svgFloat()).append("\" cy=\"").append(py.svgFloat())
                            append("\" r=\"3.5\" fill=\"").append(col).append("\"/>\n")
                        }
                    }
                }
            }
        }

        else -> Unit
    }
}

private val CHART_DEFAULT_HEX_LIST = app.androidrik.rikkahub.data.charts.CHART_DEFAULT_PALETTE_ARGB.map {
    (it and 0xFFFFFFL).toString(16).padStart(6, '0')
}
