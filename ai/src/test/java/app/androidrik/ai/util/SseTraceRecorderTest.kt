package app.androidrik.ai.util

import app.androidrik.common.android.LogEntry
import app.androidrik.common.android.Logging
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SSE 分块轨迹（MineChat 二轮批次 5a）的四条契约：
 * 1. 门控：请求日志关闭时 [SseTraceRecorder.start] 返回 null（不打点、零开销）；
 * 2. 聚合/cap：一条流只 emit 一条 [LogEntry.SseTraceLog]，事件只记「序号/事件名/字符数」，
 *    超上限截断并标记；
 * 3. 隐私红线：任何产出（含 [Logging.getRecentLogs] 全 ring）里都没有事件正文；
 * 4. 序列化兼容：SerialName 稳定、可往返。
 */
class SseTraceRecorderTest {

    @After
    fun tearDown() {
        Logging.setRequestLoggingEnabled(false)
        Logging.clear()
    }

    @Test
    fun `start returns null when request logging is disabled`() {
        Logging.setRequestLoggingEnabled(false)
        assertNull(SseTraceRecorder.start("https://x/v1/chat?api-key=secret", "POST"))
        assertEquals(0, Logging.getRecentLogs().size)
    }

    @Test
    fun `aggregates events into one trace log on finish`() {
        Logging.setRequestLoggingEnabled(true)
        val recorder = SseTraceRecorder.start("https://x/v1/chat?api-key=secret", "POST")!!
        recorder.onEvent("message.delta", "hello")
        recorder.onEvent(null, "world")
        recorder.finish("closed")

        val logs = Logging.getRecentLogs()
        assertEquals(1, logs.size)
        val trace = logs.single() as LogEntry.SseTraceLog
        // 查询串剥掉（start 时即剥，凭据类参数不进内存）
        assertEquals("https://x/v1/chat", trace.url)
        assertEquals("POST", trace.method)
        assertEquals("closed", trace.endReason)
        assertFalse(trace.truncated)
        assertEquals(
            listOf(
                LogEntry.SseEventSummary(index = 1, event = "message.delta", chars = 5),
                LogEntry.SseEventSummary(index = 2, event = null, chars = 5),
            ),
            trace.events,
        )
    }

    @Test
    fun `caps events and marks truncated`() {
        Logging.setRequestLoggingEnabled(true)
        val recorder = SseTraceRecorder.start("https://x/v1/chat", "POST")!!
        repeat(SseTraceRecorder.MAX_EVENTS + 5) { i ->
            recorder.onEvent("e$i", "x".repeat(i + 1))
        }
        recorder.finish("failed")

        val trace = Logging.getRecentLogs().single() as LogEntry.SseTraceLog
        assertEquals(SseTraceRecorder.MAX_EVENTS, trace.events.size)
        assertTrue(trace.truncated)
        assertEquals("failed", trace.endReason)
        // index 连续且停在 MAX——上限之后的事件不进列表
        assertEquals(SseTraceRecorder.MAX_EVENTS, trace.events.last().index)
        assertEquals(SseTraceRecorder.MAX_EVENTS, trace.events.maxOf { it.index })
    }

    @Test
    fun `events after finish are ignored and double finish emits once`() {
        Logging.setRequestLoggingEnabled(true)
        val recorder = SseTraceRecorder.start("https://x/v1/chat", "POST")!!
        recorder.onEvent("a", "1")
        recorder.finish("closed")
        recorder.onEvent("b", "2") // 结束后的迟到事件：无操作
        recorder.finish("failed") // 重复 finish：无操作（否则会 emit 第二条、endReason 被改写）

        assertEquals(1, Logging.getRecentLogs().size)
        val trace = Logging.getRecentLogs().single() as LogEntry.SseTraceLog
        assertEquals(1, trace.events.size)
        assertEquals("closed", trace.endReason)
    }

    @Test
    fun `no event body content ever recorded`() {
        Logging.setRequestLoggingEnabled(true)
        val recorder = SseTraceRecorder.start("https://x/v1/chat", "POST")!!
        val secretPayload = """{"secret":"user-conversation-content"}"""
        recorder.onEvent("delta", secretPayload)
        recorder.finish("closed")

        // 隐私红线：正文不进内存日志 ring 的任何字段
        val trace = Logging.getRecentLogs().single() as LogEntry.SseTraceLog
        assertFalse(trace.toString().contains("user-conversation-content"))
        assertEquals(secretPayload.length, trace.events.single().chars)
    }

    @Test
    fun `event name is capped at 40 chars`() {
        Logging.setRequestLoggingEnabled(true)
        val recorder = SseTraceRecorder.start("https://x/v1/chat", "POST")!!
        recorder.onEvent("x".repeat(80), "d")
        recorder.finish("closed")

        val trace = Logging.getRecentLogs().single() as LogEntry.SseTraceLog
        assertEquals(40, trace.events.single().event!!.length)
    }

    @Test
    fun `serializes with stable serial name and round-trips`() {
        val entry = LogEntry.SseTraceLog(
            tag = "SseTrace",
            url = "https://x/v1/chat",
            method = "POST",
            endReason = "closed",
            events = listOf(LogEntry.SseEventSummary(index = 1, event = null, chars = 3)),
            truncated = true,
        )
        val json = Json.encodeToString<LogEntry>(entry)
        assertTrue(json.contains("app.androidrik.common.android.LogEntry.SseTraceLog"))
        val back = Json.decodeFromString<LogEntry>(json)
        assertEquals(entry, back)
    }
}
