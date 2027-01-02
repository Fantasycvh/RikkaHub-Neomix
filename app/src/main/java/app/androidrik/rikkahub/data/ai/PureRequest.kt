package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.BuiltInTools
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.ai.ui.limitContext
import app.androidrik.common.http.CustomBody
import app.androidrik.rikkahub.data.ai.transformers.TransformerChains
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation

// Applied after conversation overrides, before memory lookup and tool construction.
internal fun Assistant.forChatRequest(settings: Settings, scheduled: Boolean): Assistant {
    if (!settings.pureRequestEnabled || scheduled || groupChatContext != null) return this
    return copy(
        pureRequest = true,
        enableMemory = false,
        enableWebSearch = enableWebSearch && settings.pureRequestKeepTools,
        customBodies = customBodies.withoutToolOverrides(),
    )
}

// Custom JSON is merged after the provider builds its tools, so it could restore disabled tools.
private val toolOverrideKeys = setOf(
    "tools", "tool_choice", "parallel_tool_calls", "functions", "function_call",
    "toolConfig", "tool_config", "web_search_options", "max_tool_calls",
)

private fun List<CustomBody>.withoutToolOverrides() = filterNot { it.key in toolOverrideKeys }

internal fun Model.forChatRequest(assistant: Assistant, settings: Settings): Model {
    if (!assistant.pureRequest) return this
    return copy(
        tools = if (settings.pureRequestKeepTools) tools.intersect(webTools) else emptySet(),
        customBodies = customBodies.withoutToolOverrides(),
    )
}

private val webTools = setOf(
    BuiltInTools.Search, BuiltInTools.UrlContext, BuiltInTools.DeepSeekWebSearch, BuiltInTools.DeepSeekReadUrl,
)

private fun Model.canReplayWebTool(name: String): Boolean = when (name.lowercase().removeSuffix("_call")) {
    "web_search", "google_search", "googlesearch" -> BuiltInTools.Search in tools
    "url_context", "urlcontext" -> BuiltInTools.UrlContext in tools
    "deepseek_web_search" -> BuiltInTools.DeepSeekWebSearch in tools
    "deepseek_read_url" -> BuiltInTools.DeepSeekReadUrl in tools
    else -> false
}

// Explicit content (including attached documents and quotes) and mandatory protocol balancing.
// Opt in by id so newly installed plugins and future automatic injections stay out by default.
private val pureInputs = setOf(
    "builtin.prompt_injection", "builtin.tavern_macro", "builtin.placeholder", "builtin.tavern_regex_prompt",
    "builtin.document_prompt", "builtin.context_image_eviction", "builtin.quote", "builtin.tool_result_balancing",
)

internal fun TransformerChains.forChatRequest(assistant: Assistant): TransformerChains =
    if (!assistant.pureRequest) this else TransformerChains(inputs.filter { it.id in pureInputs }, outputs)

internal val UIMessage.isNaturalInvitation: Boolean
    get() = isSynthetic && role == MessageRole.SYSTEM && annotations.any {
        it is UIMessageAnnotation.ScheduledTrigger && it.proactive && it.naturalContact
    }

/**
 * Respect existing compression boundaries even if a user scrolls up and loads older nodes.
 * Omit the summary, then filter tool-only turns before applying the message limit.
 * Never replace the live generation baseline or write this projection back to the conversation.
 */
@Suppress("DEPRECATION")
internal fun List<UIMessage>.pureHistory(
    model: Model,
    tools: List<Tool>,
    window: Conversation.CompressionWindow?,
    limit: Int,
): List<UIMessage> {
    val allowed = tools.mapTo(hashSetOf()) { it.name }
    val boundary = window?.boundaryIndex?.takeIf { it in indices } ?: indexOfLast { it.isContextCheckpoint }
    return subList(boundary + 1, size).mapNotNull { message ->
        // The invitation is the actual request for this turn. Other notices and older invitations stay out.
        val invitation = message === lastOrNull() && message.isNaturalInvitation
        if (message.isContextCheckpoint || (message.isExternalNotice && !invitation) ||
            message.role == MessageRole.TOOL) {
            return@mapNotNull null
        }
        val parts = message.parts.filterNot { part ->
            when (part) {
                is UIMessagePart.Notice, is UIMessagePart.ToolCall, is UIMessagePart.ToolResult -> true
                is UIMessagePart.Tool -> part.toolName !in allowed || part.sharedMemoryAccess.isNotEmpty()
                is UIMessagePart.ServerTool -> !model.canReplayWebTool(part.toolName)
                else -> false
            }
        }
        when {
            parts.size == message.parts.size && message.vertexInteraction == null -> message
            parts.all { it is UIMessagePart.Reasoning || (it is UIMessagePart.Text && it.text.isBlank()) } -> null
            // Do not continue an opaque server session that may contain previous injections.
            else -> message.copy(parts = parts, vertexInteraction = null)
        }
    }.limitContext(limit)
}
