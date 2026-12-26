package app.androidrik.rikkahub.ui.components.charts

import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal const val CHART_RENDERER = "chart-v1/chart.js-4.4.8"
internal const val CHART_LANGUAGE = "rikka-chart"

internal enum class ChartEvent {
    MOUNT, READY, INVALID, SCRIPT, TIMEOUT, HOST, RETRY, EXPORT_READY, EXPORT_FAILED;

    val failed get() = this == SCRIPT || this == TIMEOUT || this == HOST
}

internal data class ChartSample(
    val event: ChartEvent,
    val style: ChartStyle?,
    val points: Int,
    val elapsedMs: Long,
    val renderer: String = CHART_RENDERER,
)

internal data class ChartCounts(val ready: Int = 0, val fallback: Int = 0)

/** Main thread, process-local. Digests are never part of a sample or written to disk. */
internal object ChartDiagnostics {
    private val failures = LinkedHashSet<String>()
    private val recent = ArrayDeque<ChartSample>()
    var counts by mutableStateOf(ChartCounts())
        private set

    fun failed(key: String) = key in failures

    fun record(event: ChartEvent, key: String, model: ChartModel?, elapsedMs: Long = 0) {
        if (recent.size >= 128) recent.removeFirst()
        recent.addLast(ChartSample(event, model?.style, model?.series?.sumOf { it.values.size + it.points.size } ?: 0, elapsedMs))
        when {
            event.failed -> {
                counts = counts.copy(fallback = counts.fallback + 1)
                failures.add(key)
                if (failures.size > 64) failures.remove(failures.first())
            }
            event == ChartEvent.READY -> counts = counts.copy(ready = counts.ready + 1)
            event == ChartEvent.RETRY -> failures.remove(key)
        }
    }

    fun samples() = recent.toList()
}

internal data class ChartPaint(val event: ChartEvent, val heightCss: Int = 0)

// Only probe the app-owned template. No additional script interface is exposed to card authors.
// A positive result means the template checked the datasets and chart area, and the WebView
// compositor confirmed the frame. Page load and the initial fallback table's size are insufficient.
internal suspend fun WebView.awaitChartPaint(timeoutMs: Long = 3000L, snapshot: Boolean = false): ChartPaint = try {
    withTimeoutOrNull(timeoutMs) {
        var height = 0
        while (height == 0) {
            height = suspendCancellableCoroutine { continuation ->
                evaluateJavascript(
                    """(() => {
                        const state = document.body?.dataset.chart;
                        if (state === 'failed') return -1;
                        if (state !== 'ready') return 0;
                        const canvas = document.querySelector('canvas');
                        if (!canvas || !canvas.width || !canvas.height) return -1;
                        if ($snapshot) {
                            const sample = document.createElement('canvas');
                            sample.width = sample.height = 64;
                            const ctx = sample.getContext('2d');
                            ctx.drawImage(canvas, 0, 0, 64, 64);
                            const pixels = ctx.getImageData(0, 0, 64, 64).data;
                            if (!pixels.some((v,i) => i % 4 === 3 && v > 0)) return -1;
                        }
                        return Math.ceil(document.body.getBoundingClientRect().height);
                    })()""".trimIndent(),
                ) { continuation.resume(it.toIntOrNull() ?: 0) }
            }
            if (height < 0) return@withTimeoutOrNull ChartPaint(ChartEvent.SCRIPT)
            if (height == 0) delay(40)
        }
        suspendCancellableCoroutine { continuation ->
            postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    continuation.resume(ChartPaint(ChartEvent.READY, height))
                }
            })
        }
    } ?: ChartPaint(ChartEvent.TIMEOUT)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: RuntimeException) {
    ChartPaint(ChartEvent.HOST)
}
