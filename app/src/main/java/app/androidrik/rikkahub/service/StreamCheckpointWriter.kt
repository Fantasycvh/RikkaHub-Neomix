package app.androidrik.rikkahub.service

import android.util.Log
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.markGeneratingNodeIncompleteById
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch

private const val TAG = "ChatService"

/**
 * 流式生成检查点的最小落库间隔。
 *
 * 为什么不每个 chunk 都落库：一个 chunk 一次事务在高速流（>50 chunk/s）下会把 IO 打满，
 * 也是 ANR 风险（与上下文占用估算那次同类的「高频 × 单次成本」乘积问题）。2 秒是
 * 「崩溃最多丢 2 秒内容」与「写放大可忽略」的折中。
 */
private const val STREAM_CHECKPOINT_INTERVAL_MS = 2_000L
internal const val STREAM_CHECKPOINT_LARGE_CHARS = 32_000
internal const val STREAM_CHECKPOINT_LARGE_INTERVAL_MS = 4_000L

internal fun streamCheckpointIntervalMs(message: UIMessage?): Long {
    if (message == null) return STREAM_CHECKPOINT_INTERVAL_MS
    val chars = message.parts.sumOf { part ->
        when (part) {
            is UIMessagePart.Text -> part.text.length
            is UIMessagePart.Reasoning -> part.reasoning.length
            else -> 0
        }
    }
    return if (chars >= STREAM_CHECKPOINT_LARGE_CHARS) {
        STREAM_CHECKPOINT_LARGE_INTERVAL_MS
    } else {
        STREAM_CHECKPOINT_INTERVAL_MS
    }
}

/** One writer per collection. All scheduling decisions are made by the collecting coroutine. */
internal class StreamCheckpointWriter(
    private val scope: CoroutineScope,
    private val save: suspend (Conversation, Uuid) -> Unit,
) {
    private var lastCheckpointAt = 0L
    private var checkpointJob: Job? = null
    private var lastCheckpointedMessage: UIMessage? = null

    fun schedule(updatedConversation: Conversation, latestMessage: UIMessage?, now: Long = System.currentTimeMillis()) {
        if (latestMessage != null &&
            latestMessage != lastCheckpointedMessage &&
            checkpointJob?.isActive != true &&
            now - lastCheckpointAt >= streamCheckpointIntervalMs(latestMessage)
        ) {
            lastCheckpointAt = now
            lastCheckpointedMessage = latestMessage
            val generatingNodeId = updatedConversation.getMessageNodeByMessageId(latestMessage.id)?.id
            if (generatingNodeId != null) {
                checkpointJob = scope.launch(Dispatchers.IO) {
                    runCatching {
                        save(
                            updatedConversation.markGeneratingNodeIncompleteById(generatingNodeId),
                            generatingNodeId,
                        )
                    }.onFailure { Log.w(TAG, "stream checkpoint failed", it) }
                }
            }
        }
    }

    suspend fun join() {
        checkpointJob?.join()
    }

    suspend fun cancelAndJoin() {
        checkpointJob?.cancelAndJoin()
    }
}
