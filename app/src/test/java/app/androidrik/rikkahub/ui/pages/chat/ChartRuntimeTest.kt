package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.ChartBackendPreference
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantHtmlCardMode
import app.androidrik.rikkahub.ui.components.cards.resolveCardRenderConfig
import app.androidrik.rikkahub.ui.components.charts.ChartDiagnostics
import app.androidrik.rikkahub.ui.components.charts.ChartEvent
import app.androidrik.rikkahub.ui.components.charts.ChartWebLabels
import app.androidrik.rikkahub.ui.components.charts.prepareChart
import org.junit.Assert.*
import org.junit.Test

class ChartRuntimeTest {
    private val raw = """{"title":"private-title","style":"bar","series":[{"name":"private-name","values":[1,2]}]}"""
    private val labels = ChartWebLabels("en", "Chart", "Table", "Series", "Unavailable", "Saved") { "Series $it" }

    @Test
    fun sameSpecFailureIsRememberedUntilManualRetryWithoutLoggingContent() {
        val doc = prepareChart(raw, labels)
        assertNotNull(doc.body)
        assertNull(prepareChart("broken", labels).body)
        val before = ChartDiagnostics.counts
        fun record(event: ChartEvent) = ChartDiagnostics.record(event, doc.digest, doc.model, 120)
        record(ChartEvent.MOUNT)
        record(ChartEvent.TIMEOUT)
        assertTrue(ChartDiagnostics.failed(prepareChart(raw, labels).digest))
        assertFalse(ChartDiagnostics.failed(prepareChart(raw.replace("1,2", "1,3"), labels).digest))
        record(ChartEvent.RETRY)
        assertFalse(ChartDiagnostics.failed(doc.digest))
        record(ChartEvent.READY)
        record(ChartEvent.EXPORT_FAILED)
        assertEquals(before.ready + 1, ChartDiagnostics.counts.ready)
        assertEquals(before.fallback + 1, ChartDiagnostics.counts.fallback)
        val sample = ChartDiagnostics.samples().last()
        assertEquals(2, sample.points)
        assertFalse(sample.toString().contains(doc.digest))
        assertFalse(sample.toString().contains("private"))
        assertEquals(setOf(ChartEvent.SCRIPT, ChartEvent.TIMEOUT, ChartEvent.HOST), ChartEvent.entries.filter { it.failed }.toSet())
    }

    @Test
    fun pngOnlySchedulesSuccessfulAllowedChartsAndDeduplicatesInputs() {
        val call = UIMessagePart.Tool(
            toolCallId = "a", toolName = "chart_display", input = raw,
            output = listOf(UIMessagePart.Text("""{"success":true}""")),
        )
        val message = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(
            call, call.copy(toolCallId = "b"), call.copy(input = "other", toolName = "other"),
            call.copy(input = "pending", output = emptyList()),
        ))
        val blocked = Assistant(htmlCardMode = AssistantHtmlCardMode.DISABLED)
        val speaker = message.copy(groupSpeakerId = blocked.id)
        val web = resolveCardRenderConfig(DisplaySetting(chartBackend = ChartBackendPreference.WEB))
        assertEquals(listOf(raw), chartInputs(listOf(message, speaker), web, listOf(blocked)))
        assertTrue(chartInputs(listOf(speaker), web, listOf(blocked)).isEmpty())
        assertTrue(chartInputs(listOf(message), web.copy(useWebCharts = false), emptyList()).isEmpty())
        assertTrue(chartInputs(listOf(message), web.copy(enabled = false), emptyList()).isEmpty())
    }
}
