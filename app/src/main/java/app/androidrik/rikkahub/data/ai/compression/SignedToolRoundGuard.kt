package app.androidrik.rikkahub.data.ai.compression

import app.androidrik.ai.ui.ClaudeReasoningMetadata
import app.androidrik.ai.ui.GoogleInteractionsMetadata
import app.androidrik.ai.ui.GoogleThoughtMetadata
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.metadataAs

/**
 * 带签名的工具回合所属协议（Eta `SignedToolContext` 移植）。
 *
 * 思考签名/加密块绑定发送时的原始上下文：带签名的工具回合尚未被模型消费完之前压掉前缀，
 * 下一轮回传签名会失效（Anthropic 报 thinking / tool_use 不匹配，Gemini thoughtSignature 失配）。
 * 自动压缩与中途压缩遇到它静默跳过，手动压缩给出明确锁定错误。
 */
enum class SignedToolKind(val code: String) {
    ANTHROPIC("ANTHROPIC_THINKING_CONTEXT_LOCKED"),
    GEMINI("GEMINI_THINKING_CONTEXT_LOCKED"),
}

/** 签名工具回合锁定压缩；[code] 对齐 Eta 的错误码，[message] 为用户可见文案。 */
class ThinkingContextLockedException(
    val code: String,
    message: String,
) : IllegalStateException(message)

/**
 * 检查最新一条 assistant 消息是否处于「带签名的工具回合尚未收尾」状态。
 *
 * 判定（对齐 Eta `SignedToolContext` / `AnthropicEphemeralState` / `GeminiEphemeralState`）：
 * 1. 从后往前找最新 assistant 消息（其后可能跟着用户插话或工具结果）；
 * 2. 该消息里必须有工具调用（`UIMessagePart.Tool`）；纯文本/仅思考的收尾回复不算；
 * 3. 该消息带以下任一签名元数据：
 *    - Claude：`ClaudeReasoningMetadata.signature` 或 `redactedData`（挂在 Reasoning 分片）；
 *    - Gemini：`GoogleThoughtMetadata.thoughtSignature`（Text/Reasoning/Tool/Image 分片均可）或
 *      `GoogleInteractionsMetadata.signature`（Interactions 协议，挂在 Tool 分片）。
 *
 * 不要求工具已经执行出结果：结果已回填但下一轮 assistant 回复还没产生的窗口同样锁定——
 * 此时压缩改写的正是下一轮请求前缀。新 assistant 收尾回复（无工具调用）到来后自动解除。
 */
fun pendingSignedToolKind(messages: List<UIMessage>): SignedToolKind? {
    val lastAssistant = messages.lastOrNull { it.role == MessageRole.ASSISTANT } ?: return null
    if (lastAssistant.parts.none { it is UIMessagePart.Tool }) return null

    // Eta 的 compactionFailure 优先报 Gemini；同一消息不会同时来自两家，顺序保持一致
    val geminiSigned = lastAssistant.parts.any { part ->
        part.metadataAs<GoogleThoughtMetadata>()?.thoughtSignature != null ||
            part.metadataAs<GoogleInteractionsMetadata>()?.signature != null
    }
    if (geminiSigned) return SignedToolKind.GEMINI

    val anthropicSigned = lastAssistant.parts.any { part ->
        part is UIMessagePart.Reasoning &&
            part.metadataAs<ClaudeReasoningMetadata>()?.let { it.signature != null || it.redactedData != null } == true
    }
    return if (anthropicSigned) SignedToolKind.ANTHROPIC else null
}
