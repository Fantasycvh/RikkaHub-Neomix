package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.core.merge
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.utils.estimateTokenCount
import app.androidrik.rikkahub.utils.estimateTokens
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json

/** Admission and accounting for each actual attempt, including retries and fallback providers. */
interface ProviderRequestObserver {
    fun beforeRequest()
    fun afterRequest(usage: TokenUsage?, estimatedTokens: Int)
}

internal fun <T : ProviderSetting> observeProviderRequests(
    provider: Provider<T>,
    observer: ProviderRequestObserver?,
): Provider<T> = if (observer == null) provider else object : Provider<T> by provider {
    override suspend fun generateText(
        providerSetting: T,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): TextGenerationResult {
        observer.beforeRequest()
        var result: TextGenerationResult? = null
        try {
            return provider.generateText(providerSetting, messages, params).also { result = it }
        } finally {
            observer.afterRequest(
                result?.usage,
                result?.let { estimateRequest(messages, params) + estimateMessage(it.message) } ?: 0,
            )
        }
    }

    override suspend fun streamText(
        providerSetting: T,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): Flow<StreamChunk> = flow {
        // Admission belongs inside collection: creating a cold flow is not a request.
        observer.beforeRequest()
        var usage: TokenUsage? = null
        var completed = false
        val output = StringBuilder()
        try {
            provider.streamText(providerSetting, messages, params).collect { chunk ->
                when (chunk) {
                    is StreamChunk.Usage -> usage = usage.merge(chunk.usage)
                    is StreamChunk.TextDelta -> output.append(chunk.text)
                    is StreamChunk.ReasoningDelta -> output.append(chunk.text)
                    is StreamChunk.ToolCallStart -> output.append(chunk.toolName)
                    is StreamChunk.ToolCallDelta -> output.append(chunk.toolNameDelta).append(chunk.inputDelta)
                    else -> Unit
                }
                emit(chunk)
            }
            completed = true
        } finally {
            observer.afterRequest(
                usage,
                if (completed || output.isNotEmpty() || usage != null) {
                    estimateRequest(messages, params) + estimateTokens(output.toString())
                } else 0,
            )
        }
    }
}

private fun estimateMessage(message: UIMessage): Int = estimateTokenCount(listOf(message)) +
    message.parts.sumOf { part ->
        when (part) {
            is UIMessagePart.Reasoning -> estimateTokens(part.reasoning)
            is UIMessagePart.Tool -> estimateTokens(part.toolName + part.input)
            else -> 0
        }
    }

private fun estimateRequest(messages: List<UIMessage>, params: TextGenerationParams): Int =
    messages.sumOf(::estimateMessage) +
        params.tools.sumOf { tool ->
            estimateTokens(tool.name + tool.description + tool.parameters()?.let { Json.encodeToString(it) }.orEmpty())
        }
