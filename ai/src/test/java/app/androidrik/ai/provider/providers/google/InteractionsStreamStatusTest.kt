package app.androidrik.ai.provider.providers.google

import app.androidrik.ai.provider.stream.SseEvent
import app.androidrik.ai.ui.StreamChunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上游 `26c320077` 解码器部分：`status` 只取自 `interaction.completed`，`status_update` 的 `in_progress` 不污染结束原因。
 * 保留本仓既有契约：未收到 `interaction.completed` 而连接裸断开时 `onClosed()` 返回空列表（截断不提交 Finish）。
 */
class InteractionsStreamStatusTest {

    @Test
    fun `status update in_progress is not reported as finish reason on premature close`() {
        val decoder = InteractionsStreamDecoder(fallbackModel = "gemini-3.8-flash")
        decoder.accept(SseEvent(data = """{"interaction":{"id":"v1","status":"in_progress"},"event_type":"interaction.created"}"""))
        decoder.accept(SseEvent(data = """{"status":"in_progress","event_type":"interaction.status_update"}"""))

        assertTrue(decoder.onClosed().isEmpty())
    }

    @Test
    fun `completed interaction finish reason wins over earlier status update`() {
        val decoder = InteractionsStreamDecoder(fallbackModel = "gemini-3.8-flash")
        val chunks = mutableListOf<StreamChunk>()
        listOf(
            """{"interaction":{"id":"v1","status":"in_progress"},"event_type":"interaction.created"}""",
            """{"status":"in_progress","event_type":"interaction.status_update"}""",
            """{"event_type":"interaction.completed","interaction":{"id":"v1","status":"completed"}}""",
        ).forEach { chunks += decoder.accept(SseEvent(data = it)).chunks }

        assertEquals("completed", chunks.filterIsInstance<StreamChunk.Finish>().single().finishReason)
    }
}
