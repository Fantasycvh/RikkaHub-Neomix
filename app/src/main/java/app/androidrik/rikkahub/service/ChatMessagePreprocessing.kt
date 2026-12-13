package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.regex.RegexMacroResolver
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.ai.transformers.buildActionRegexMacroResolver
import app.androidrik.rikkahub.data.ai.transformers.replaceRegexesGuarded
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.runAssistantRegexes

/** 用户消息单点最大字符数：超长消息存库膨胀 + 上下文爆表 + API 413 */
private const val MAX_USER_INPUT_CHARS = 200_000

/**
 * 将待消费的轮中引导队列项转为正式（非合成）USER [UIMessage] 并追加到当前消息链尾部。
 * 纯函数，便于单测验证节点拓扑与消息语义。
 */
internal fun appendMidTurnSteeringMessages(
    live: List<UIMessage>,
    steering: List<QueuedMessage>,
    assistant: Assistant,
    macroResolver: RegexMacroResolver = buildActionRegexMacroResolver(assistant, userNickname = ""),
    promptPresets: List<PromptPreset> = emptyList(),
): List<UIMessage> {
    if (steering.isEmpty()) return live
    val steeringMessages = steering.map { queued ->
        UIMessage(
            role = MessageRole.USER,
            parts = preprocessUserInputParts(
                parts = queued.parts,
                assistant = assistant,
                macroResolver = macroResolver,
                promptPresets = promptPresets,
            ),
            annotations = queued.annotations.toList(),
        )
    }
    return live + steeringMessages
}

/** Apply submission-time USER transforms once, for both ordinary and steering messages. */
internal fun preprocessUserInputParts(
    parts: List<UIMessagePart>,
    assistant: Assistant,
    macroResolver: RegexMacroResolver = buildActionRegexMacroResolver(assistant, userNickname = ""),
    promptPresets: List<PromptPreset> = emptyList(),
): List<UIMessagePart> =
    parts.map { part ->
        if (part is UIMessagePart.Text) part.copy(
            text = part.text.runAssistantRegexes(
                assistant = assistant,
                placement = RegexPlacement.USER_INPUT,
                isMarkdown = false,
                isPrompt = false,
                macroResolver = macroResolver,
                promptPresets = promptPresets,
            ).take(MAX_USER_INPUT_CHARS)
        ) else part
    }

/** Apply edit-time (`runOnEdit = true`) regex transforms for USER or ASSISTANT messages. */
internal fun preprocessEditedMessageParts(
    parts: List<UIMessagePart>,
    role: MessageRole,
    assistant: Assistant,
    macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
    promptPresets: List<PromptPreset> = emptyList(),
): List<UIMessagePart> = when (role) {
    MessageRole.USER -> parts.map { part ->
        if (part is UIMessagePart.Text) part.copy(
            text = part.text.runAssistantRegexes(
                assistant = assistant,
                placement = RegexPlacement.USER_INPUT,
                isMarkdown = false,
                isPrompt = false,
                isEdit = true,
                macroResolver = macroResolver,
                promptPresets = promptPresets,
            ).take(MAX_USER_INPUT_CHARS)
        ) else part
    }

    MessageRole.ASSISTANT -> parts.map { part ->
        when (part) {
            is UIMessagePart.Text -> part.copy(
                text = replaceRegexesGuarded(part.text) {
                    it.runAssistantRegexes(
                        assistant = assistant,
                        placement = RegexPlacement.AI_OUTPUT,
                        isMarkdown = false,
                        isPrompt = false,
                        isEdit = true,
                        macroResolver = macroResolver,
                        promptPresets = promptPresets,
                    )
                }
            )

            is UIMessagePart.Reasoning -> part.copy(
                reasoning = replaceRegexesGuarded(part.reasoning) {
                    it.runAssistantRegexes(
                        assistant = assistant,
                        placement = RegexPlacement.REASONING,
                        isMarkdown = false,
                        isPrompt = false,
                        isEdit = true,
                        macroResolver = macroResolver,
                        promptPresets = promptPresets,
                    )
                }
            )

            else -> part
        }
    }

    else -> parts
}

internal fun applyEditReasoningRegex(
    reasoningText: String,
    assistant: Assistant,
    macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
    promptPresets: List<PromptPreset> = emptyList(),
): String = replaceRegexesGuarded(reasoningText) {
    it.runAssistantRegexes(
        assistant = assistant,
        placement = RegexPlacement.REASONING,
        isMarkdown = false,
        isPrompt = false,
        isEdit = true,
        macroResolver = macroResolver,
        promptPresets = promptPresets,
    )
}
