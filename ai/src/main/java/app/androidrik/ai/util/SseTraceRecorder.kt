package app.androidrik.ai.util

import app.androidrik.common.android.LogEntry
import app.androidrik.common.android.Logging

/**
 * SSE 流式分块轨迹聚合器（MineChat 二轮批次 5a，design-minechat-round2-adoption.md §六.5a）。
 *
 * **接缝**：SSE 事件的切分发生在 okhttp-sse 库层，[app.androidrik.rikkahub.data.ai.RequestLoggingInterceptor]
 * 读不到响应体（旁路）——所以打点只能长在 5 个 provider 的 `EventSourceListener` 收口处
 * （ChatCompletionsAPI / ResponseAPI / ClaudeProvider / GoogleProvider / InteractionsAPI），
 * 统一喂给本类，流结束（onClosed / onFailure）聚合 emit 一条 [LogEntry.SseTraceLog]。
 *
 * **隐私红线**（沿用 [summarizeSseEvent] 的口径）：只记 `(event 名, 序号, 字符数)`，
 * 绝不记录事件正文——正文就是用户对话内容本身。
 *
 * 门控：`Logging.isRequestLoggingEnabled()` 关闭时 [start] 返回 null，调用方全程零开销。
 * 线程：OkHttp 回调来自任意线程，内部锁串行；重发（结构校验 400 重试）的第二次连接
 * 事件继续追加进同一条轨迹（同一逻辑流），endReason 记录最终出口。
 */
class SseTraceRecorder private constructor(
    private val url: String,
    private val method: String,
) {
    private val lock = Any()
    private val events = mutableListOf<LogEntry.SseEventSummary>()
    private var truncated = false
    private var finished = false

    companion object {
        /** 单条轨迹的事件上限（防超长流撑爆内存日志的 100 条 ring） */
        const val MAX_EVENTS = 200

        /** 请求日志关闭时返回 null（不打点）；url 只留 host+path，查询串剥掉（可能带 key 类参数）。 */
        fun start(url: String, method: String): SseTraceRecorder? =
            if (Logging.isRequestLoggingEnabled()) {
                SseTraceRecorder(url.substringBefore("?"), method)
            } else {
                null
            }
    }

    fun onEvent(type: String?, data: String) {
        synchronized(lock) {
            if (finished) return
            if (events.size >= MAX_EVENTS) {
                truncated = true
                return
            }
            // 红线：事件名截 40 字符、只记长度，不记 data 内容
            events += LogEntry.SseEventSummary(
                index = events.size + 1,
                event = type?.take(40),
                chars = data.length,
            )
        }
    }

    /** 流出口（closed = 正常 / failed = 失败）；重复调用与之后的 onEvent 都是无操作。 */
    fun finish(endReason: String) {
        synchronized(lock) {
            if (finished) return
            finished = true
        }
        // addLog 自身有锁；在实例锁外调用，避免日志回调里再进本类时自锁
        Logging.logSseTrace(
            LogEntry.SseTraceLog(
                tag = "SseTrace",
                url = url,
                method = method,
                endReason = endReason,
                events = events.toList(),
                truncated = truncated,
            ),
        )
    }
}
