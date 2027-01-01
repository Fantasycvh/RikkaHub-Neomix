package app.androidrik.ai.provider.stream

import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.util.SseTraceRecorder
import app.androidrik.ai.util.sseFailure
import app.androidrik.common.http.sse.newEventSource
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener

/**
 * Responses 与 Claude 只在协议事件中产生 Finish，裸 EOF 仅关闭通道，不能伪造正常结束。
 * 不适用于需要在 EOF 排空解码器或在一次请求中替换事件源的协议。
 */
internal abstract class ExplicitFinishSseListener(
    private val producer: ProducerScope<StreamChunk>,
    private val trace: SseTraceRecorder?,
) : EventSourceListener() {
    final override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
        trace?.finish("failed")
        producer.close(sseFailure(t, response))
    }

    final override fun onClosed(eventSource: EventSource) {
        trace?.finish("closed")
        producer.close()
    }

    suspend fun listen(client: OkHttpClient, request: Request, logClosing: () -> Unit) {
        val source = client.newEventSource(request, this)
        producer.awaitClose {
            logClosing()
            source.cancel()
        }
    }
}
