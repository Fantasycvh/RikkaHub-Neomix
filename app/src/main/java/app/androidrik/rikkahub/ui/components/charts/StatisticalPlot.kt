package app.androidrik.rikkahub.ui.components.charts

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartStyle
import app.androidrik.rikkahub.data.charts.histogramBins
import app.androidrik.rikkahub.data.charts.waterfallSteps
import app.androidrik.rikkahub.data.charts.exactChartValue

@Composable
internal fun StatisticalPlot(spec: ChartModel, interactive: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface
    val heat = spec.style == ChartStyle.Heatmap
    val box = spec.style == ChartStyle.Boxplot
    val height = if (box) 32 + spec.series.size * 40 else if (heat) (68 + spec.series.size * 32).coerceIn(132, 452) else 210
    val description = if (spec.style == ChartStyle.Waterfall) {
        val steps = remember(spec) { requireNotNull(spec.waterfallSteps()) }
        stringResource(R.string.chart_waterfall_summary, exactChartValue(spec.opening), exactChartValue(steps.last().after), steps.size)
    } else if (spec.style == ChartStyle.Bubble) {
        stringResource(R.string.chart_bubble_method, spec.sizeTitle ?: stringResource(R.string.chart_size), spec.series.sumOf { it.points.size })
    } else if (box) {
        val method = stringResource(R.string.chart_box_method, spec.series.sumOf { it.values.size })
        if (spec.series.any { it.values.size == 1 }) "$method · ${stringResource(R.string.chart_box_small)}" else method
    } else if (heat) {
        stringResource(R.string.chart_matrix_summary, spec.series.size, spec.xAxis.data.size)
    } else {
        val bins = remember(spec) { spec.histogramBins().size }
        val method = stringResource(if (spec.binEdges.isEmpty()) R.string.chart_bins_auto else R.string.chart_bins_manual)
        stringResource(R.string.chart_histogram_summary, spec.series.single().values.size, bins, method)
    }
    Text(description, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scene = remember(spec, maxWidth) { spec.statisticalScene(maxWidth.value.coerceAtLeast(210f), height.toFloat()) }
        var selected by remember(scene, interactive) { mutableStateOf<StatRect?>(null) }
        val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
        val tap = if (interactive) Modifier.pointerInput(scene) {
            detectTapGestures { pos ->
                val hit = scene.hit(pos.x * scene.width / size.width, pos.y * scene.height / size.height, selected)
                selected = hit
            }
        } else Modifier
        androidx.compose.foundation.layout.Column {
            Canvas(
                Modifier.fillMaxWidth().height(height.dp).then(tap)
                    .testTag("stat-${spec.style.wireName}").semantics { contentDescription = description },
            ) {
                scale(size.width / scene.width, size.height / scene.height, Offset.Zero) {
                    for (rect in scene.rects) {
                        if (rect.circle) {
                            drawCircle(
                                Color(rect.rgb or 0xFF000000.toInt()), rect.width / 2,
                                Offset(rect.x + rect.width / 2, rect.y + rect.height / 2), alpha = .75f,
                            )
                            continue
                        }
                        val gap = if (rect.readout != null && !box && rect.width > 5f) 1f else 0f
                        drawRect(
                            Color(rect.rgb or 0xFF000000.toInt()),
                            Offset(rect.x, rect.y + rect.height - rect.fillHeight),
                            Size(rect.width - gap, (rect.fillHeight - if (heat) gap else 0f).coerceAtLeast(0f)),
                        )
                    }
                    for (label in scene.labels) {
                        paint.color = label.rgb?.or(0xFF000000.toInt()) ?: ink.toArgb()
                        paint.textSize = 11f
                        val length = paint.measureText(label.text)
                        if (length > label.width) paint.textSize *= label.width / length
                        drawContext.canvas.nativeCanvas.drawText(
                            label.text, label.x, label.y - (paint.ascent() + paint.descent()) / 2, paint,
                        )
                    }
                    selected?.let {
                        if (it.circle) {
                            val center = Offset(it.x + it.width / 2, it.y + it.height / 2)
                            val radius = it.width / 2 + 1.5f
                            drawCircle(Color.White, radius, center, style = Stroke(3f))
                            drawCircle(Color.Black, radius, center, style = Stroke(1.5f))
                            return@let
                        }
                        val h = it.fillHeight.coerceAtLeast(2f)
                        val pos = Offset(it.x, it.y + it.height - h)
                        val bounds = Size(it.width, h)
                        drawRect(Color.White, pos, bounds, style = Stroke(3f))
                        drawRect(Color.Black, pos, bounds, style = Stroke(1.5f))
                    }
                }
            }
            selected?.readout?.let { Text(it, Modifier.testTag("stat-readout"), style = MaterialTheme.typography.bodyMedium) }
        }
    }
    val axis = if (spec.style != ChartStyle.Histogram || spec.title != null) spec.xAxis.title else null
    if (axis != null) Text(axis, style = MaterialTheme.typography.labelMedium)
}
