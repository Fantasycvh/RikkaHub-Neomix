package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.isStatistical
import app.androidrik.rikkahub.data.charts.histogramBins
import app.androidrik.rikkahub.data.charts.waterfallSteps
import app.androidrik.rikkahub.data.charts.exactChartValue
import app.androidrik.rikkahub.data.charts.ChartScaleType
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardThemeColors
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private fun Float.svgNum(): String = String.format(Locale.US, "%.2f", this)

private fun Long.toSvgHex(): String = "#" + (this and 0xFFFFFFL).toString(16).padStart(6, '0')

private fun String.escapeXml(): String = buildString(length) {
    for (ch in this@escapeXml) {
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

/**
 * Generates an offline, script-free, standalone vector SVG from [spec] and [seriesNames].
 */
internal fun exportChartToSvg(
    spec: ChartModel,
    seriesNames: List<String> = spec.series.mapIndexed { idx, s -> s.name ?: "Series ${idx + 1}" },
    theme: CardThemeColors = CardExportSnapshots.defaultTheme(),
    width: Int = 720,
    height: Int = 440,
): String {
    val w = width.coerceAtLeast(320).toFloat()
    val h = height.coerceAtLeast(240).toFloat()
    val bg = theme.colors["--md-surface"] ?: "#FFFFFF"
    val ink = theme.colors["--md-on-surface"] ?: "#1B1B1F"
    val muted = theme.colors["--md-on-surface-variant"] ?: "#46464F"
    val grid = theme.colors["--md-outline-variant"] ?: "#C7C5D0"
    val axisColor = theme.colors["--md-outline"] ?: "#777680"

    if (spec.style.isStatistical) return statisticalSvg(spec, w, h, bg, ink)
    val geometry = spec.buildGeometry()
    val yScale = geometry.yScale
    val xScale = geometry.xScale
    val y2Scale = geometry.y2Scale
    val yTickLabels = yScale.ticks.map { tick -> formatChartNumber(it = tick, spec = spec, y2 = false, scale = yScale) }
    val maxYLabelChars = yTickLabels.maxOfOrNull { it.length } ?: 2

    val topMargin = 20f + (if (spec.title != null) 28f else 0f) + (if (spec.yAxis.title != null || spec.y2Axis?.title != null) 18f else 0f)
    val leftMargin = when (spec.style) {
        ChartStyle.Pie, ChartStyle.Donut, ChartStyle.Radar -> 28f
        else -> (maxYLabelChars * 7.5f + 22f).coerceIn(52f, 128f)
    }
    val rightMargin = if (y2Scale != null) 60f else 28f
    val showLegend = spec.style == ChartStyle.Pie || spec.style == ChartStyle.Donut ||
        spec.series.size > 1 || spec.series.any { it.name != null }
    val legend = if (!showLegend) emptyList() else if (spec.style == ChartStyle.Pie || spec.style == ChartStyle.Donut) {
        val values = spec.series.single().values
        val total = values.sum().takeIf { it > 0.0 } ?: 1.0
        val palette = app.androidrik.rikkahub.data.charts.CHART_DEFAULT_PALETTE_ARGB
        values.mapIndexed { idx, v ->
            val pct = String.format(Locale.US, "%.0f%%", v / total * 100.0)
            "${spec.categoryLabel(idx)} ($pct)" to palette[idx % palette.size].toSvgHex()
        }
    } else spec.series.indices.map { i ->
        val label = seriesNames.getOrElse(i) { spec.series[i].name ?: "Series ${i + 1}" }
        label to spec.seriesColorArgb(i).toSvgHex()
    }
    // Retain every series, including 24-slice pies. Reserve extra rows below the plot.
    val legendWidth = w - 40f
    val cellWidth = ((legend.maxOfOrNull { it.first.length } ?: 0) * 12f + 32f).coerceIn(100f, legendWidth)
    val perRow = (legendWidth / cellWidth).toInt().coerceAtLeast(1)
    val extraHeight = (legend.lastIndex.coerceAtLeast(0) / perRow) * 22
    val outputHeight = height.coerceAtLeast(240) + extraHeight
    val bottomMargin = 42f + (if (spec.xAxis.title != null) 20f else 0f) + (if (showLegend) 28f else 0f)

    val plotLeft = leftMargin
    val plotTop = topMargin
    val plotRight = w - rightMargin
    val plotBottom = (h - bottomMargin).coerceAtLeast(plotTop + 80f)
    val plotW = plotRight - plotLeft
    val plotH = plotBottom - plotTop

    fun yToPx(value: Double): Float = plotBottom - yScale.fraction(value) * plotH

    val seriesHex = spec.series.indices.map { spec.seriesColorArgb(it).toSvgHex() }

    return buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ")
        append(width.coerceAtLeast(320)).append(' ').append(outputHeight)
        append("\" width=\"").append(width.coerceAtLeast(320))
        append("\" height=\"").append(outputHeight).append("\">\n")
        append("<rect x=\"0\" y=\"0\" width=\"100%\" height=\"100%\" fill=\"").append(bg.escapeXml()).append("\"/>\n")
        append("<defs><clipPath id=\"plotClip\"><rect x=\"").append(plotLeft.svgNum())
        append("\" y=\"").append((plotTop - 6f).svgNum())
        append("\" width=\"").append(plotW.svgNum())
        append("\" height=\"").append((plotH + 12f).svgNum()).append("\"/></clipPath></defs>\n")

        var headerY = 26f
        spec.title?.let { title ->
            append("<text x=\"").append(plotLeft.svgNum()).append("\" y=\"").append(headerY.svgNum())
            append("\" font-family=\"sans-serif\" font-size=\"17\" font-weight=\"700\" fill=\"").append(ink.escapeXml()).append("\">")
            append(title.escapeXml()).append("</text>\n")
            headerY += 22f
        }
        spec.yAxis.title?.let { yTitle ->
            append("<text x=\"").append(plotLeft.svgNum()).append("\" y=\"").append(headerY.svgNum())
            append("\" font-family=\"sans-serif\" font-size=\"12\" fill=\"").append(muted.escapeXml()).append("\">")
            append(yTitle.escapeXml()).append("</text>\n")
        }

        // Y ticks & horizontal gridlines (skipped for HorizontalBar, Pie/Donut, Radar which manage their own grid)
        if (spec.style !in setOf(ChartStyle.HorizontalBar, ChartStyle.Pie, ChartStyle.Donut, ChartStyle.Radar) &&
            (spec.style != ChartStyle.Combo || spec.series.any { it.yAxisIndex == 0 })
        ) {
            yScale.ticks.forEachIndexed { idx, tick ->
                val py = yToPx(tick)
                val gridRight = if (spec.style == ChartStyle.Combo && y2Scale != null) (plotRight - 36f).coerceAtLeast(plotLeft + 80f) else plotRight
                append("<line x1=\"").append(plotLeft.svgNum()).append("\" y1=\"").append(py.svgNum())
                append("\" x2=\"").append(gridRight.svgNum()).append("\" y2=\"").append(py.svgNum())
                append("\" stroke=\"").append(grid.escapeXml()).append("\" stroke-width=\"1\"/>\n")
                append("<text x=\"").append((plotLeft - 8f).svgNum()).append("\" y=\"").append((py + 4f).svgNum())
                append("\" text-anchor=\"end\" font-family=\"sans-serif\" font-size=\"11\" fill=\"").append(muted.escapeXml()).append("\">")
                append(yTickLabels[idx].escapeXml()).append("</text>\n")
            }
        }

        if (spec.style in setOf(
                ChartStyle.HorizontalBar, ChartStyle.Pie, ChartStyle.Donut,
                ChartStyle.StackedPercentBar, ChartStyle.Radar, ChartStyle.Combo,
            )
        ) {
            appendExtendedChartSvgBody(
                spec = spec,
                geometry = geometry,
                seriesNames = seriesNames,
                seriesHex = seriesHex,
                bg = bg,
                w = w,
                h = h,
                plotLeft = plotLeft,
                plotTop = plotTop,
                plotRight = plotRight,
                plotBottom = plotBottom,
                ink = ink,
                muted = muted,
                grid = grid,
                axisColor = axisColor,
            )
        } else if (spec.style == ChartStyle.Scatter && xScale != null) {
            fun xToPx(value: Double): Float = plotLeft + xScale.fraction(value) * plotW
            xScale.ticks.forEach { tick ->
                val px = xToPx(tick)
                val lbl = formatChartNumber(tick, spec.xAxis.format, xScale.tickDecimals)
                append("<line x1=\"").append(px.svgNum()).append("\" y1=\"").append(plotTop.svgNum())
                append("\" x2=\"").append(px.svgNum()).append("\" y2=\"").append(plotBottom.svgNum())
                append("\" stroke=\"").append(grid.escapeXml()).append("\" stroke-width=\"1\"/>\n")
                append("<text x=\"").append(px.svgNum()).append("\" y=\"").append((plotBottom + 16f).svgNum())
                append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"11\" fill=\"").append(muted.escapeXml()).append("\">")
                append(lbl.escapeXml()).append("</text>\n")
            }
            append("<line x1=\"").append(plotLeft.svgNum()).append("\" y1=\"").append(plotBottom.svgNum())
            append("\" x2=\"").append(plotRight.svgNum()).append("\" y2=\"").append(plotBottom.svgNum())
            append("\" stroke=\"").append(axisColor.escapeXml()).append("\" stroke-width=\"1.2\"/>\n")

            append("<g clip-path=\"url(#plotClip)\">\n")
            spec.series.forEachIndexed { sIdx, series ->
                val fill = seriesHex[sIdx]
                series.points.forEach { pt ->
                    if (xScale.log && pt.x <= 0 || yScale.log && pt.y <= 0) return@forEach
                    append("<circle cx=\"").append(xToPx(pt.x).svgNum()).append("\" cy=\"").append(yToPx(pt.y).svgNum())
                    append("\" r=\"4.5\" fill=\"").append(fill).append("\" fill-opacity=\"0.88\"/>\n")
                }
            }
            append("</g>\n")
        } else {
            val count = geometry.categoryCount
            if (count > 0) {
                val slot = plotW / count
                val stride = max(1, (count + 9) / 10)
                for (i in 0 until count step stride) {
                    val cx = plotLeft + slot * (i + 0.5f)
                    append("<text x=\"").append(cx.svgNum()).append("\" y=\"").append((plotBottom + 16f).svgNum())
                    append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"11\" fill=\"").append(muted.escapeXml()).append("\">")
                    append(spec.categoryLabel(i).take(14).escapeXml()).append("</text>\n")
                }

                val baseline = when {
                    spec.style == ChartStyle.Line || spec.style == ChartStyle.Step || yScale.log -> yScale.min
                    else -> 0.0.coerceIn(yScale.min, yScale.max)
                }
                val baselineY = yToPx(baseline)
                append("<line x1=\"").append(plotLeft.svgNum()).append("\" y1=\"").append(baselineY.svgNum())
                append("\" x2=\"").append(plotRight.svgNum()).append("\" y2=\"").append(baselineY.svgNum())
                append("\" stroke=\"").append(axisColor.escapeXml()).append("\" stroke-width=\"1.2\"/>\n")

                append("<g clip-path=\"url(#plotClip)\">\n")
                if (spec.style == ChartStyle.Bar || spec.style == ChartStyle.StackedBar) {
                    val stacked = spec.style == ChartStyle.StackedBar
                    val groupCount = if (stacked) 1 else spec.series.size
                    val groupW = slot * 0.72f
                    val gap = barGap(groupW, groupCount, 3f)
                    val barW = ((groupW - gap * (groupCount - 1)) / groupCount).coerceAtMost(48f)
                    val totalW = barW * groupCount + gap * (groupCount - 1)
                    for (catIdx in 0 until count) {
                        var posSum = 0.0
                        var negSum = 0.0
                        val groupLeft = plotLeft + slot * (catIdx + 0.5f) - totalW / 2f
                        spec.series.forEachIndexed { sIdx, s ->
                            val v = s.values.getOrNull(catIdx) ?: return@forEachIndexed
                            val start = if (v >= 0) posSum else negSum
                            val end = start + v
                            if (stacked) {
                                if (v >= 0) posSum = end else negSum = end
                            }
                            val baseY = if (stacked) yToPx(start) else baselineY
                            val valY = yToPx(end)
                            if (valY == baseY) return@forEachIndexed
                            val left = if (stacked) groupLeft else groupLeft + sIdx * (barW + gap)
                            val rectY = min(valY, baseY)
                            val rectH = max(0f, max(valY, baseY) - rectY)
                            val rx = if (stacked) 0f else min(4f, barW / 2f)
                            append("<rect x=\"").append(left.svgNum()).append("\" y=\"").append(rectY.svgNum())
                            append("\" width=\"").append(barW.svgNum()).append("\" height=\"").append(rectH.svgNum())
                            append("\" rx=\"").append(rx.svgNum()).append("\" fill=\"").append(seriesHex[sIdx]).append("\"/>\n")
                        }
                    }
                } else {
                    spec.series.forEachIndexed { sIdx, s ->
                        val col = seriesHex[sIdx]
                        val pts = buildString {
                            s.values.forEachIndexed { idx, v ->
                                val px = plotLeft + slot * (idx + 0.5f)
                                val py = yToPx(v)
                                if (idx == 0) {
                                    append('M').append(px.svgNum()).append(' ').append(py.svgNum())
                                } else {
                                    if (spec.style == ChartStyle.Step) {
                                        append(" L").append(px.svgNum()).append(' ').append(yToPx(s.values[idx - 1]).svgNum())
                                    }
                                    append(" L").append(px.svgNum()).append(' ').append(py.svgNum())
                                }
                            }
                        }
                        if (spec.style == ChartStyle.Area && s.values.size > 1) {
                            val firstX = plotLeft + slot * 0.5f
                            val lastX = plotLeft + slot * (s.values.size - 0.5f)
                            append("<path d=\"").append(pts)
                            append(" L").append(lastX.svgNum()).append(' ').append(baselineY.svgNum())
                            append(" L").append(firstX.svgNum()).append(' ').append(baselineY.svgNum())
                            append(" Z\" fill=\"").append(col).append("\" fill-opacity=\"0.2\"/>\n")
                        }
                        if (pts.isNotEmpty()) {
                            append("<path d=\"").append(pts).append("\" fill=\"none\" stroke=\"").append(col)
                            append("\" stroke-width=\"2.5\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/>\n")
                        }
                        if (count <= 40 || s.values.size == 1) {
                            s.values.forEachIndexed { idx, v ->
                                val px = plotLeft + slot * (idx + 0.5f)
                                val py = yToPx(v)
                                append("<circle cx=\"").append(px.svgNum()).append("\" cy=\"").append(py.svgNum())
                                append("\" r=\"3.5\" fill=\"").append(col).append("\"/>\n")
                            }
                        }
                    }
                }
                append("</g>\n")
            }
        }

        spec.xAxis.title?.let { xTitle ->
            append("<text x=\"").append(((plotLeft + plotRight) / 2f).svgNum()).append("\" y=\"").append((plotBottom + 36f).svgNum())
            append("\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"12\" fill=\"").append(muted.escapeXml()).append("\">")
            append(xTitle.escapeXml()).append("</text>\n")
        }

        legend.forEachIndexed { index, (label, fill) ->
            val lx = 20f + (index % perRow) * cellWidth
            val ly = h - 14f + (index / perRow) * 22f
            append("<rect x=\"").append(lx.svgNum()).append("\" y=\"").append((ly - 10f).svgNum())
            append("\" width=\"10\" height=\"10\" rx=\"2\" fill=\"").append(fill).append("\"/>\n")
            append("<text x=\"").append((lx + 15f).svgNum()).append("\" y=\"").append(ly.svgNum())
            if (label.length * 12f > cellWidth - 24f) {
                append("\" textLength=\"").append((cellWidth - 24f).svgNum()).append("\" lengthAdjust=\"spacingAndGlyphs")
            }
            append("\" font-family=\"sans-serif\" font-size=\"12\" fill=\"").append(ink.escapeXml()).append("\">")
            append(label.escapeXml()).append("</text>\n")
        }
        append("</svg>")
    }
}

private fun formatChartNumber(it: Double, spec: ChartModel, y2: Boolean, scale: ChartAxisScale): String =
    if (spec.style == ChartStyle.StackedPercentBar) {
        "${formatChartNumber(it, decimals = scale.tickDecimals)}%"
    } else {
        val fmt = if (y2) spec.y2Axis?.format else spec.yAxis.format
        formatChartNumber(it, fmt, scale.tickDecimals)
    }

private fun statisticalSvg(spec: ChartModel, w: Float, h: Float, bg: String, ink: String): String = buildString {
    // Render at the same logical size as a tablet preview, independent of bitmap density.
    val scale = w / 500f
    val height = max(h / scale, when (spec.style) {
        ChartStyle.Boxplot -> 114f + spec.series.size * 36f
        ChartStyle.Heatmap -> 120f + spec.series.size * 27f
        else -> 240f
    })
    val scene = spec.statisticalScene(460f, height - 82f)
    fun String.xml() = filter { it >= ' ' || it == '\n' || it == '\t' }.escapeXml()
    fun label(text: String, x: Float, y: Float, space: Float, fill: String) {
        append("<text x=\"$x\" y=\"$y\" fill=\"${fill.xml()}\" text-anchor=\"middle\" font-family=\"sans-serif\" font-size=\"11\"")
        if (text.length * 10f > space) append(" textLength=\"$space\" lengthAdjust=\"spacingAndGlyphs\"")
        append(">").append(text.xml()).append("</text>\n")
    }
    append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 500 $height\" width=\"$w\" height=\"${height * scale}\">")
    append("<rect width=\"100%\" height=\"100%\" fill=\"${bg.xml()}\"/>")
    val summary = if (spec.style == ChartStyle.Histogram) {
        "n=${spec.series.single().values.size} · k=${spec.histogramBins().size}"
    } else if (spec.style == ChartStyle.Waterfall) {
        "${exactChartValue(spec.opening)} → ${exactChartValue(requireNotNull(spec.waterfallSteps()).last().after)}"
    } else if (spec.style == ChartStyle.Bubble) {
        "n=${spec.series.sumOf { it.points.size }} · Area ∝ ${spec.sizeTitle ?: "size"}"
    } else if (spec.style == ChartStyle.Boxplot) {
        "Q1–Q3 · 1.5 × IQR · n=${spec.series.joinToString { it.values.size.toString() }}"
    } else "${spec.series.size} × ${spec.xAxis.data.size}"
    label(listOfNotNull(spec.title, spec.yAxis.title, summary).joinToString(" · "), 250f, 23f, 465f, ink)
    append("<g transform=\"translate(20 37)\">")
    for (rect in scene.rects) {
        if (rect.circle) {
            append("<circle cx=\"${rect.x + rect.width / 2}\" cy=\"${rect.y + rect.height / 2}\" r=\"${rect.width / 2}\" ")
            append("fill=\"${rect.rgb.toLong().toSvgHex()}\" fill-opacity=\"0.75\">")
            rect.readout?.let { append("<title>").append(it.xml()).append("</title>") }
            append("</circle>")
            continue
        }
        val gap = if (spec.style != ChartStyle.Boxplot && rect.readout != null && rect.width > 5f) 1f else 0f
        val rh = if (spec.style == ChartStyle.Heatmap) rect.fillHeight - gap else rect.fillHeight
        append("<rect x=\"${rect.x}\" y=\"${rect.y + rect.height - rect.fillHeight}\" width=\"${rect.width - gap}\" ")
        append("height=\"$rh\" fill=\"${rect.rgb.toLong().toSvgHex()}\">")
        rect.readout?.let { append("<title>").append(it.xml()).append("</title>") }
        append("</rect>\n")
    }
    scene.labels.forEach { label(it.text, it.x, it.y + 4, it.width, it.rgb?.toLong()?.toSvgHex() ?: ink) }
    append("</g>")
    val axis = spec.xAxis.title ?: if (spec.style == ChartStyle.Histogram) spec.series.single().name else null
    axis?.let { label(it, 250f, height - 15, 465f, ink) }
    append("</svg>")
}
