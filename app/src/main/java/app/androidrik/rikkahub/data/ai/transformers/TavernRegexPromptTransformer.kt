package app.androidrik.rikkahub.data.ai.transformers

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isProviderSigned
import app.androidrik.rikkahub.data.ai.regex.RegexMacroResolver
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.ai.regex.computeRegexDepths
import app.androidrik.rikkahub.data.ai.regex.participatesInRegexDepth
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.effectiveRegexes
import app.androidrik.rikkahub.data.model.runAssistantRegexes

/**
 * 请求侧 `promptOnly` 正则旁路（InputMessageTransformer）：
 * 只改动发往模型前的请求消息副本，绝不写回会话历史。
 *
 * 注册在 `builtin.placeholder` 与 `builtin.tavern_macro` 之后、`builtin.workspace_reminder` 之前，
 * 并仅对参与 depth 计数的非 SYSTEM / 非 TOOL / 非检查点 / 非合成消息处理其 Text 与 Reasoning part，
 * 保留图片/文档/工具调用等其他 part 完整无损。
 */
object TavernRegexPromptTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> = transformPromptRegexMessages(
        messages = messages,
        assistant = ctx.assistant,
        macroResolver = buildRequestRegexMacroResolver(ctx),
        promptPresets = ctx.settings.promptPresets,
    )
}

internal fun transformPromptRegexMessages(
    messages: List<UIMessage>,
    assistant: Assistant,
    macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
    promptPresets: List<PromptPreset> = emptyList(),
): List<UIMessage> {
    if (assistant.effectiveRegexes(promptPresets).isEmpty()) return messages
    val depths = computeRegexDepths(messages)
    var anyChanged = false

    val mapped = messages.mapIndexed { index, message ->
        if (!message.participatesInRegexDepth()) return@mapIndexed message
        val textPlacement = when (message.role) {
            MessageRole.USER -> RegexPlacement.USER_INPUT
            MessageRole.ASSISTANT -> RegexPlacement.AI_OUTPUT
            else -> return@mapIndexed message
        }
        val depth = depths[index]
        var partsChanged = false
        val newParts = message.parts.map { part ->
            when {
                part is UIMessagePart.Text -> {
                    val updated = part.text.runAssistantRegexes(
                        assistant = assistant,
                        placement = textPlacement,
                        isMarkdown = false,
                        isPrompt = true,
                        depth = depth,
                        macroResolver = macroResolver,
                        promptPresets = promptPresets,
                    )
                    if (updated != part.text) {
                        partsChanged = true
                        part.copy(text = updated)
                    } else {
                        part
                    }
                }

                part is UIMessagePart.Reasoning && message.role == MessageRole.ASSISTANT &&
                    !part.isProviderSigned() -> {
                    val updated = part.reasoning.runAssistantRegexes(
                        assistant = assistant,
                        placement = RegexPlacement.REASONING,
                        isMarkdown = false,
                        isPrompt = true,
                        depth = depth,
                        macroResolver = macroResolver,
                        promptPresets = promptPresets,
                    )
                    if (updated != part.reasoning) {
                        partsChanged = true
                        part.copy(reasoning = updated)
                    } else {
                        part
                    }
                }

                else -> part
            }
        }
        if (partsChanged) {
            anyChanged = true
            message.copy(parts = newParts)
        } else {
            message
        }
    }

    return if (anyChanged) mapped else messages
}
