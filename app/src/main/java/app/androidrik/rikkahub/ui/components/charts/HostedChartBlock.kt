package app.androidrik.rikkahub.ui.components.charts

import app.androidrik.rikkahub.data.charts.isStatistical
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.charts.ChartModel
import app.androidrik.rikkahub.data.charts.ChartParseResult
import app.androidrik.rikkahub.ui.components.cards.CardExportSnapshots
import app.androidrik.rikkahub.ui.components.cards.CardKey
import app.androidrik.rikkahub.ui.components.cards.ChatCardBlock
import app.androidrik.rikkahub.ui.components.cards.LocalHtmlCardPool
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

internal data class PreparedChart(
    val digest: String,
    val model: ChartModel?,
    val body: String?,
    val key: CardKey?,
)

internal fun prepareChart(
    raw: String,
    labels: ChartWebLabels,
    slot: String? = null,
    onValidated: (() -> Unit)? = null,
): PreparedChart {
    val digest = CardExportSnapshots.key(raw, CHART_RENDERER)
    val model = (ChartModel.parse(raw) as? ChartParseResult.Success)?.model
    // Statistical plots stay native even when the user enables Chart.js.
    if (model?.style?.isStatistical == true) return PreparedChart(digest, model, null, null)
    if (model != null) onValidated?.invoke()
    val body = try {
        model?.let { ChartWebDocument(it, labels).body() }
    } catch (_: RuntimeException) {
        null
    }
    val key = if (slot != null && body != null) CardKey.of(slot, 0, body) else null
    return PreparedChart(digest, model, body, key)
}

@Composable
internal fun HostedChartBlock(
    rawArguments: String,
    messageId: Uuid,
    partIndex: Int,
    messageDepth: Int,
    useWebCharts: Boolean,
) {
    if (!useWebCharts || LocalHtmlCardPool.current == null || LocalExportContext.current) {
        ChartBlockContent(rawArguments)
        return
    }
    val context = LocalContext.current
    val labels = remember(context, LocalConfiguration.current.locales) { ChartWebLabels.from(context) }
    // Reset the derived document immediately on edit so the previous chart is never shown for new data.
    key(messageId, partIndex, rawArguments, labels) {
        var retry by remember { mutableStateOf(false) }
        val slot = "$messageId:$partIndex:chart"
        // A retry must wait for its own startup request before a card can enter the pool.
        val prepared by key(retry) {
            produceState<PreparedChart?>(null) {
                val application = context.applicationContext
                val result = withContext(Dispatchers.Default) {
                    prepareChart(rawArguments, labels, slot) { startChartEngine(application) }
                }
                if (result.model == null) ChartDiagnostics.record(ChartEvent.INVALID, result.digest, null)
                else if (!result.model.style.isStatistical && result.body == null) ChartDiagnostics.record(ChartEvent.HOST, result.digest, result.model)
                value = result
            }
        }
        val doc = prepared
        when {
            doc == null -> Box(Modifier.fillMaxWidth().height(320.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            doc.model == null -> ChartBlockContent(rawArguments)
            doc.model.style.isStatistical -> ChartCard(spec = doc.model)
            else -> {
                var failed by remember(doc, retry) { mutableStateOf(ChartDiagnostics.failed(doc.digest)) }
                if (failed || doc.body == null) {
                    Column {
                        ChartCard(spec = doc.model)
                        Text(stringResource(R.string.chart_web_fallback), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            ChartDiagnostics.record(ChartEvent.RETRY, doc.digest, doc.model)
                            chartEngine.retryFailed()
                            retry = !retry
                        }) { Text(stringResource(R.string.chart_web_retry)) }
                    }
                } else {
                    ChatCardBlock(
                        cardKey = slot,
                        preparedKey = doc.key,
                        messageId = messageId,
                        html = doc.body,
                        title = labels.chart,
                        sourceLanguage = CHART_LANGUAGE,
                        messageDepth = messageDepth,
                        onChartEvent = { event, elapsed ->
                            if (!failed) {
                                ChartDiagnostics.record(event, doc.digest, doc.model, elapsed)
                                if (event.failed) failed = true
                            }
                        },
                    )
                }
            }
        }
    }
}
