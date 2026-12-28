package app.androidrik.common.http

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import app.androidrik.common.http.sse.newEventSource
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener

/**
 * 代表 SSE 连接中的各种事件
 */
sealed class SseEvent {
    /**
     * 连接成功打开
     */
    data object Open : SseEvent()

    /**
     * 收到一个具体事件
     * @param id 事件ID
     * @param type 事件类型
     * @param data 事件数据
     */
    data class Event(val id: String?, val type: String?, val data: String) : SseEvent()

    /**
     * 连接被关闭
     */
    data object Closed : SseEvent()

    /**
     * 发生错误
     * @param throwable 异常信息
     * @param response 错误时的响应（可能为null）
     */
    data class Failure(val throwable: Throwable?, val response: Response?) : SseEvent()
}


/**
 * 为 OkHttpClient 创建 SSE (Server-Sent Events) 连接的扩展函数
 * 
 * 将 OkHttp 的 EventSource 封装成 Kotlin Flow，提供响应式的 SSE 事件流
 * 
 * @param request HTTP 请求，用于建立 SSE 连接
 * @return Flow<SseEvent> 包含 SSE 事件的响应式流
 */
fun OkHttpClient.sseFlow(request: Request): Flow<SseEvent> {
    return callbackFlow {
        // OkHttp invokes these callbacks on its I/O thread. Backpressure must reach the reader:
        // trySend alone silently dropped audio and even the final Closed event on a full channel.
        fun deliver(source: EventSource, event: SseEvent): Boolean {
            val result = trySendBlocking(event)
            if (result.isFailure) source.cancel()
            return result.isSuccess
        }

        val listener = object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                deliver(eventSource, SseEvent.Open)
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                deliver(eventSource, SseEvent.Event(id, type, data))
            }

            override fun onClosed(eventSource: EventSource) {
                if (deliver(eventSource, SseEvent.Closed)) channel.close()
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                if (deliver(eventSource, SseEvent.Failure(t, response))) channel.close(t)
            }
        }
        val eventSource = this@sseFlow.newEventSource(request, listener)
        awaitClose { eventSource.cancel() }
    }.buffer(capacity = 64)
}
