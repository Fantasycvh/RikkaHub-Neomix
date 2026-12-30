package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.data.charts.isStatistical
import android.app.Activity
import android.os.SystemClock
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantHtmlCardMode
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardRenderConfig
import app.androidrik.rikkahub.ui.components.cards.renderCardSnapshot
import app.androidrik.rikkahub.ui.components.charts.CHART_LANGUAGE
import app.androidrik.rikkahub.ui.components.charts.ChartDiagnostics
import app.androidrik.rikkahub.ui.components.charts.ChartEvent
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import app.androidrik.rikkahub.ui.components.charts.prepareChart
import app.androidrik.rikkahub.ui.components.message.isSuccessfulChartDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Scoped to this export. A miss (including a timeout) always takes the existing native path.
internal val LocalChartSnapshots = staticCompositionLocalOf<Map<String, ImageBitmap>> { emptyMap() }

internal fun UIMessage.allowsSpeakerCharts(assistants: List<Assistant>): Boolean {
    val speaker = groupSpeakerId ?: return true
    return assistants.find { it.id == speaker }?.htmlCardMode != AssistantHtmlCardMode.DISABLED
}

internal fun chartInputs(messages: List<UIMessage>, config: CardRenderConfig, assistants: List<Assistant>): List<String> {
    if (!config.enabled || !config.useWebCharts) return emptyList()
    return messages.asSequence().filter { it.allowsSpeakerCharts(assistants) }.flatMap { it.parts.asSequence() }
        .filterIsInstance<UIMessagePart.Tool>().filter { it.isSuccessfulChartDisplay() }
        .map { it.input }.distinct().toList()
}

internal suspend fun chartSnapshots(
    activity: Activity,
    messages: List<UIMessage>,
    config: CardRenderConfig,
    assistants: List<Assistant>,
    widthPx: Int = activity.resources.displayMetrics.widthPixels,
): Map<String, ImageBitmap> = withContext(Dispatchers.Main.immediate) {
    val inputs = chartInputs(messages, config, assistants)
    if (inputs.isEmpty()) return@withContext emptyMap()
    val labels = ChartWebLabels.from(activity)
    val images = mutableMapOf<String, ImageBitmap>()
    for (raw in inputs) {
        val start = SystemClock.elapsedRealtime()
        val (doc, request) = withContext(Dispatchers.Default) {
            val doc = prepareChart(raw, labels)
            doc to doc.body?.let { CardExportSnapshots.request(it, CHART_LANGUAGE, false) }
        }
        if (doc.model?.style?.isStatistical == true) continue // Long images use the native ChartBlockContent.
        val bitmap = request?.let {
            renderCardSnapshot(
                activity, it, widthPx,
                CardExportSnapshots.defaultTheme(),
            )
        }
        if (bitmap != null) images[raw] = bitmap.asImageBitmap()
        ChartDiagnostics.record(
            if (bitmap == null) ChartEvent.EXPORT_FAILED else ChartEvent.EXPORT_READY,
            doc.digest, doc.model, SystemClock.elapsedRealtime() - start,
        )
    }
    images
}
