package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.rikkahub.data.ai.prompts.TOOL_APPROVAL_REVIEW_PROMPT
import app.androidrik.rikkahub.data.ai.tools.ShellCommandRisk
import app.androidrik.rikkahub.data.ai.tools.classifyShellCommand
import app.androidrik.rikkahub.data.ai.tools.local.PHONE_USE_TOOL_NAME
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.utils.applyPlaceholders
import java.util.Locale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

const val AUTO_APPROVAL_REASON_METADATA_KEY = "auto_approval_reason"

// 参数必须完整交给模型看，截断会漏掉后面的内容；太长的直接让用户审批（与上游一致）
internal const val MAX_APPROVAL_ARGUMENTS_LENGTH = 24_000
private const val MAX_DESCRIPTION_LENGTH = 2_000
private const val MAX_DIALOGUE_ENTRIES = 16
private const val MAX_TOOL_CALL_ENTRIES = 16
private const val MAX_USER_TEXT_LENGTH = 2_000
private const val MAX_CONTEXT_TEXT_LENGTH = 500
private const val MAX_REASON_LENGTH = 300

internal const val REASON_ARGS_TOO_LONG = "Arguments exceed 24,000 characters; please review manually."
internal const val REASON_DANGEROUS_SHELL = "Destructive/privileged shell command requires manual confirmation by safety policy."
internal const val REASON_USER_INPUT = "This call needs your direct input or confirmation."

// 有的模型把思考过程写在正文里
private val ThinkBlock = Regex("^\\s*<think>.*?</think>", RegexOption.DOT_MATCHES_ALL)

data class ToolApprovalReview(
    val approved: Boolean,
    val reason: String = "",
)

/**
 * 快速模型工具自动审批器（吸收上游 `4da52bd79` 并适配本仓护栏，默认关闭、仅由调用方在开启时触发）。
 *
 * 安全设计：
 * - 只认最后一行明确的 `ALLOW`；格式不符、空回复、超时、模型异常一律 [ToolApprovalReview.approved] = false；
 * - 审核输入为单一 JSON 对象：工具输出不放进去，外部通知（[UIMessage.isExternalNotice]）不当作 `user_message`，
 *   每条记录来源只由 `type` 决定，工具参数与助手文本无法伪造用户授权；
 * - 豁免 `requiresUserInput`（如 `ask_user`）与 `phone_use`（有专属回合授权与超时流）；
 * - 本仓安全底线：静态风险分类为 `DANGEROUS` 的 shell 命令不送快速模型放行，强制留给用户手动审批。
 *
 * [callModel] 由 DI 注入（内部走 `usageRecorder` 记 `TOOL_APPROVAL` 用量）；传入 fake 即可纯 JVM 单测。
 */
class ToolApprovalReviewer(
    private val currentSettings: (() -> Settings)? = null,
    private val reviewTimeout: Duration = 30.seconds,
    private val callModel: suspend (settings: Settings, model: Model, systemPrompt: String, userPrompt: String, tag: UsageTag) -> String,
) {
    suspend fun review(
        messages: List<UIMessage>,
        tools: List<Tool>,
        calls: List<UIMessagePart.Tool>,
        settings: Settings,
        workspaceCwd: String?,
        assistantId: Uuid,
        conversationId: Uuid?,
    ): Map<String, ToolApprovalReview> {
        fun stillEnabled(): Boolean {
            val latest = currentSettings?.invoke() ?: settings
            return settings.enableToolAutoApproval && latest.enableToolAutoApproval &&
                latest.fastModelId == settings.fastModelId
        }
        fun disabled() = calls.associate { it.toolCallId to ToolApprovalReview(false, REASON_USER_INPUT) }
        if (!stillEnabled()) return disabled()
        val counts = calls.groupingBy { it.toolCallId }.eachCount()
        val fastModel = settings.fastModelId
            ?.let { settings.findModelById(it) }
            ?.copy(tools = emptySet())
            ?: return calls.associate { it.toolCallId to ToolApprovalReview(false, "No fast model configured") }
        fastModel.findProvider(settings.providers)
            ?: return calls.associate { it.toolCallId to ToolApprovalReview(false, "Fast model provider not found") }

        val transcript = buildApprovalTranscript(messages)
        val systemPrompt = TOOL_APPROVAL_REVIEW_PROMPT.applyPlaceholders(
            "locale" to Locale.getDefault().displayName,
        )
        val tag = UsageTag(UsageSource.TOOL_APPROVAL, assistantId, conversationId)

        val completed = withTimeoutOrNull(reviewTimeout) {
            coroutineScope {
                calls.map { call ->
                    async {
                        if (call.toolCallId.isBlank() || counts[call.toolCallId] != 1) {
                            return@async call.toolCallId to ToolApprovalReview(false, REASON_USER_INPUT)
                        }
                        val result = reviewSingleCall(
                            call = call,
                            transcript = transcript,
                            workspaceCwd = workspaceCwd,
                            tool = tools.singleOrNull { it.name == call.toolName },
                            systemPrompt = systemPrompt,
                            settings = settings,
                            model = fastModel,
                            tag = tag,
                        )
                        call.toolCallId to result
                    }
                }.awaitAll().toMap()
            }
        }
        if (!stillEnabled()) return disabled()
        return completed ?: calls.associate {
            it.toolCallId to ToolApprovalReview(false, "Auto-approval review timed out; please confirm manually")
        }
    }

    private suspend fun reviewSingleCall(
        call: UIMessagePart.Tool,
        transcript: JsonArray,
        workspaceCwd: String?,
        tool: Tool?,
        systemPrompt: String,
        settings: Settings,
        model: Model,
        tag: UsageTag,
    ): ToolApprovalReview {
        if (tool?.requiresUserInput == true || call.toolName == "ask_user" || call.toolName == PHONE_USE_TOOL_NAME) {
            return ToolApprovalReview(false, REASON_USER_INPUT)
        }
        if (call.input.length > MAX_APPROVAL_ARGUMENTS_LENGTH) {
            return ToolApprovalReview(false, REASON_ARGS_TOO_LONG)
        }
        if (tool == null) return ToolApprovalReview(false, REASON_USER_INPUT)
        val args = runCatching { Json.parseToJsonElement(call.input.ifBlank { "{}" }).jsonObject }
            .getOrNull() ?: return ToolApprovalReview(false, REASON_USER_INPUT)
        val command = (args["command"] as? JsonPrimitive)?.contentOrNull
        if (!command.isNullOrBlank() &&
            runCatching { classifyShellCommand(command) }.getOrDefault(ShellCommandRisk.DANGEROUS) == ShellCommandRisk.DANGEROUS
        ) {
            return ToolApprovalReview(false, REASON_DANGEROUS_SHELL)
        }
        val input = buildApprovalInput(
            transcript = transcript,
            workspaceCwd = workspaceCwd,
            tool = tool,
            call = call,
        )
        return try {
            val reply = callModel(settings, model, systemPrompt, input, tag)
            parseApprovalReview(reply)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ToolApprovalReview(false, "Auto-approval review failed; please confirm manually")
        }
    }
}

/**
 * 解析审核模型回复：最后一行是结论（`ALLOW` 或 `ASK`），前面是理由。
 * 只认单独一行的 ALLOW，格式不对、没说完或含糊都当作需要用户审批，整段回复作为理由。
 */
internal fun parseApprovalReview(reply: String): ToolApprovalReview {
    val lines = reply.replace(ThinkBlock, "").lines().map { it.trim() }.filter { it.isNotEmpty() }
    fun verdictOf(line: String) = line.removeSuffix(".").uppercase(Locale.ROOT)
    val verdict = lines.lastOrNull()?.let(::verdictOf)
    val reasonLines = if (verdict == "ALLOW" || verdict == "ASK") lines.dropLast(1) else lines
    return ToolApprovalReview(
        approved = verdict == "ALLOW" && reasonLines.none { verdictOf(it) == "ASK" } &&
            lines.none { it.contains("<think>", ignoreCase = true) },
        reason = reasonLines.joinToString(" ").ellipsize(MAX_REASON_LENGTH),
    )
}

private class TranscriptEntry(val isToolCall: Boolean, val json: JsonObject)

private fun transcriptEntry(type: String, vararg fields: Pair<String, String>) = TranscriptEntry(
    isToolCall = type == "tool_call",
    json = buildJsonObject {
        put("type", type)
        fields.forEach { (key, value) -> put(key, value) }
    },
)

/**
 * 审核用的对话摘要 JSON 数组。工具输出不放入，外部机器通知（`isExternalNotice`）不冒充用户发言；
 * 每条记录来源只由 `type` 决定，内容里的引号和换行会被 JSON 转义。
 */
internal fun buildApprovalTranscript(messages: List<UIMessage>): JsonArray {
    val dialogue = messages.filterNot { it.isContextCheckpoint || it.isExternalNotice }
    val entries = dialogue.flatMapIndexed { index, message ->
        when (message.role) {
            MessageRole.USER -> message.toText().trim().takeIf { it.isNotEmpty() }
                ?.let { listOf(transcriptEntry("user_message", "content" to it.ellipsize(MAX_USER_TEXT_LENGTH))) }
                .orEmpty()

            MessageRole.ASSISTANT -> buildList {
                // The current call is supplied separately. Do not send sibling calls
                // awaiting personal confirmation to the fast-model provider.
                message.getTools().filter { it.isExecuted }.forEach { tool ->
                    val call = arrayOf(
                        "tool" to tool.toolName,
                        "arguments" to tool.input.ellipsize(MAX_CONTEXT_TEXT_LENGTH),
                    )
                    add(transcriptEntry("tool_call", *call))
                    when (val state = tool.approvalState) {
                        is ToolApprovalState.Denied -> add(
                            transcriptEntry(
                                "user_denied",
                                *call,
                                "user_reason" to state.reason.ellipsize(MAX_USER_TEXT_LENGTH),
                            ),
                        )
                        is ToolApprovalState.Answered -> add(
                            transcriptEntry(
                                "user_answered",
                                *call,
                                "user_answer" to state.answer.ellipsize(MAX_USER_TEXT_LENGTH),
                            ),
                        )
                        else -> Unit
                    }
                }
                val text = message.parts.filterIsInstance<UIMessagePart.Text>().lastOrNull()?.text?.trim().orEmpty()
                if (text.isNotEmpty() && index < dialogue.lastIndex) {
                    add(transcriptEntry("assistant_message", "content" to text.takeLast(MAX_CONTEXT_TEXT_LENGTH)))
                }
            }

            else -> emptyList()
        }
    }
    val kept = (
        entries.filterNot { it.isToolCall }.takeLast(MAX_DIALOGUE_ENTRIES) +
            entries.filter { it.isToolCall }.takeLast(MAX_TOOL_CALL_ENTRIES)
        ).toSet()
    return JsonArray(entries.filter { it in kept }.map { it.json })
}

internal fun buildApprovalInput(
    transcript: JsonArray,
    workspaceCwd: String?,
    tool: Tool?,
    call: UIMessagePart.Tool,
): String = buildJsonObject {
    put("conversation", transcript)
    putJsonObject("call_under_review") {
        put("tool", call.toolName)
        put("tool_description", tool?.description.orEmpty().ellipsize(MAX_DESCRIPTION_LENGTH))
        if (!workspaceCwd.isNullOrBlank()) put("workspace_working_directory", workspaceCwd)
        put("arguments", call.input.ifBlank { "{}" })
    }
}.toString()

/**
 * 把审核结果应用到工具列表（纯函数）：放行的转 [ToolApprovalState.AutoApproved] 本轮直接执行；
 * 未放行/未出结果的保持 `Pending`，非空理由写入 `metadata[auto_approval_reason]` 供审批卡展示。
 */
internal fun applyAutoApprovalResults(
    tools: List<UIMessagePart.Tool>,
    results: Map<String, ToolApprovalReview>,
): List<UIMessagePart.Tool> {
    // Results are keyed by ID. Never transfer a verdict to another call, including an older pending one.
    val counts = tools.groupingBy { it.toolCallId }.eachCount()
    return tools.map { part ->
        if (!part.isPending || part.toolCallId.isBlank() || counts[part.toolCallId] != 1) return@map part
        val review = results[part.toolCallId] ?: return@map part
        if (review.approved) {
            part.copy(approvalState = ToolApprovalState.AutoApproved(reason = review.reason))
        } else if (review.reason.isNotBlank()) {
            val merged = JsonObject(part.metadata.orEmpty() + (AUTO_APPROVAL_REASON_METADATA_KEY to JsonPrimitive(review.reason)))
            part.copy(metadata = merged)
        } else {
            part
        }
    }
}

internal fun UIMessagePart.Tool.requiresPersonalMemoryConfirmation(sawSharedMemory: Boolean): Boolean =
    sawSharedMemory && toolName == ENTRY_MEMORY_TOOL && requiresSharedMemoryWriteApproval(
        permissionMode = app.androidrik.rikkahub.data.model.SessionPermissionMode.GUARDED,
        sawSharedMemory = true,
        toolName = toolName,
        action = ((inputAsJson() as? JsonObject)?.get("action") as? JsonPrimitive)?.content,
    )

private fun String.ellipsize(maxLength: Int) = if (length > maxLength) take(maxLength) + "..." else this
