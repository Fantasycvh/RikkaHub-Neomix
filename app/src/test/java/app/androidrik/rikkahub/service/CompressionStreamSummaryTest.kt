package app.androidrik.rikkahub.service

import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.uuid.Uuid

/** 上游 `179cf36be`+`26c320077` 压缩流式化、半截摘要拒绝与失败重试状态提示测试。 */
class CompressionStreamSummaryTest {

    private val model = Model(modelId = "primary-model", contextLength = 32_000)
    private val provider = ProviderSetting.OpenAI(models = listOf(model), apiKey = "sk-test")

    @Test
    fun `only complete text can become a checkpoint`() = runTest {
        for (reason in listOf("length", "MAX_TOKENS", "incomplete:max_output_tokens", "SAFETY", "content_filter", "failed", "UNKNOWN", "tool_calls")) {
            val result = runCatching {
                flowOf(StreamChunk.TextDelta("t", "partial"), StreamChunk.Finish(finishReason = reason))
                    .collectCompressionReply(model)
            }
            assertTrue(reason, result.exceptionOrNull() is IOException)
        }
        val reasoningOnly = runCatching {
            flowOf(StreamChunk.ReasoningDelta("r", "planning"), StreamChunk.Finish(finishReason = "end_turn"))
                .collectCompressionReply(model)
        }
        assertTrue(reasoningOnly.exceptionOrNull() is IOException)
    }

    @Test
    fun `streamed reply is merged into summary and receiving callback fires once`() = runTest {
        var received = 0
        val reply = flowOf(
            StreamChunk.ReasoningDelta("r", "planning"),
            StreamChunk.TextDelta("t", "摘要前半 "),
            StreamChunk.TextDelta("t", "后半"),
            StreamChunk.Finish(finishReason = "stop"),
        ).collectCompressionReply(model) { received++ }

        assertEquals("摘要前半 后半", reply.toText())
        assertEquals(1, received)
    }

    @Test
    fun `stream closed without explicit finish reason is rejected as IOException`() = runTest {
        for (chunks in listOf(
            listOf(StreamChunk.TextDelta("t", "半截"), StreamChunk.Finish(finishReason = null)),
            listOf(StreamChunk.TextDelta("t", "半截"), StreamChunk.Finish(finishReason = "unknown")),
            listOf(StreamChunk.TextDelta("t", "半截")), // 连接裸断开，没有 Finish 事件
        )) {
            val result = runCatching { flowOf(*chunks.toTypedArray()).collectCompressionReply(model) }
            assertTrue("expected IOException, got ${result.exceptionOrNull()}", result.exceptionOrNull() is IOException)
        }
    }

    @Test
    fun `runner uses streamText and retries IO failures reporting progress and recovery`() = runTest {
        var streamCalls = 0
        var generateCalls = 0
        val retries = mutableListOf<Pair<Int, String>>()
        var receivingCount = 0

        val handler = object : CompressionTextHandler {
            override suspend fun generateText(
                provider: ProviderSetting,
                messages: List<UIMessage>,
                params: TextGenerationParams,
            ): TextGenerationResult {
                generateCalls++
                return TextGenerationResult(message = UIMessage.assistant("fallback non-stream"))
            }

            override suspend fun streamText(
                provider: ProviderSetting,
                messages: List<UIMessage>,
                params: TextGenerationParams,
                onReceiving: () -> Unit,
            ): UIMessage = flow {
                streamCalls++
                if (streamCalls == 1) {
                    // 第一次还没收到内容就断流（IOException 可重试）
                    throw IOException("connection reset by gateway")
                }
                emit(StreamChunk.TextDelta("t", "summary after retry"))
                emit(StreamChunk.Finish(finishReason = "stop"))
            }.collectCompressionReply(params.model, onReceiving)
        }

        val runner = CompressionSummaryRunner { _, _, _, _ -> handler }
        val result = runner.summarize(
            CompressionSummaryRequest(
                conversationId = Uuid.random(),
                settings = Settings(compressModelId = model.id, fastModelId = null, providers = listOf(provider)),
                model = model,
                provider = provider,
                followModel = null,
                messagesToCompress = listOf(UIMessage.user("record a fact")),
                priorSummary = "",
                additionalPrompt = "",
                targetTokens = 256,
                midTurn = false,
                groupCompression = false,
                onRetry = { attempt, _, cause -> retries += attempt to (cause.message.orEmpty()) },
                onReceiving = { receivingCount++ },
            ),
        )

        assertTrue(result.contains("summary after retry"))
        assertTrue(streamCalls >= 2)
        assertEquals(0, generateCalls)
        assertEquals(1, retries.size)
        assertEquals(1, retries.single().first)
        assertTrue(receivingCount >= 1)
    }

    @Test
    fun `user cancellation is never retried`() = runTest {
        var calls = 0
        val runner = CompressionSummaryRunner { _, _, _, _ ->
            object : CompressionTextHandler {
                override suspend fun generateText(
                    provider: ProviderSetting,
                    messages: List<UIMessage>,
                    params: TextGenerationParams,
                ) = error("should use streamText")

                override suspend fun streamText(
                    provider: ProviderSetting,
                    messages: List<UIMessage>,
                    params: TextGenerationParams,
                    onReceiving: () -> Unit,
                ): UIMessage {
                    calls++
                    throw CancellationException("user pressed stop")
                }
            }
        }
        try {
            runner.summarize(
                CompressionSummaryRequest(
                    conversationId = Uuid.random(),
                    settings = Settings(compressModelId = model.id, fastModelId = null, providers = listOf(provider)),
                    model = model,
                    provider = provider,
                    followModel = null,
                    messagesToCompress = listOf(UIMessage.user("record a fact")),
                    priorSummary = "",
                    additionalPrompt = "",
                    targetTokens = 256,
                    midTurn = false,
                    groupCompression = false,
                ),
            )
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            // 阶梯内部不吞 CancellationException 为降级文本
        }
        assertEquals(1, calls)
    }
}
