package app.androidrik.ai.ui

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.datetime.LocalDateTime
import app.androidrik.ai.util.json
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * 推理内容的语义类型（对齐上游 #1648）。
 *
 * - [REASONING_TEXT]：模型的「思考正文」（OpenAI Responses 的 `reasoning_text`、
 *   Anthropic 的 `thinking`、Google 的 `thought`）
 * - [SUMMARY_TEXT]：供应商生成的**摘要**（OpenAI Responses 的 `reasoning_summary_text`）
 *
 * 两类内容在 UI 上分开渲染；旧数据无此字段时按 [REASONING_TEXT] 处理。
 */
@Serializable
enum class ReasoningType {
    @SerialName("reasoning_text")
    REASONING_TEXT,

    @SerialName("summary_text")
    SUMMARY_TEXT,
}

@Serializable
sealed class ToolApprovalState {
    @Serializable
    @SerialName("auto")
    data object Auto : ToolApprovalState()

    @Serializable
    @SerialName("pending")
    data object Pending : ToolApprovalState()

    @Serializable
    @SerialName("approved")
    data object Approved : ToolApprovalState()

    /** 自动审核放行，没有经过用户手动点击（上游 4da52bd79） */
    @Serializable
    @SerialName("auto_approved")
    data class AutoApproved(val reason: String = "") : ToolApprovalState()

    @Serializable
    @SerialName("denied")
    data class Denied(val reason: String = "") : ToolApprovalState()

    @Serializable
    @SerialName("answered")
    data class Answered(val answer: String) : ToolApprovalState()
}

fun ToolApprovalState.canResumeToolExecution(): Boolean {
    return when (this) {
        ToolApprovalState.Approved -> true
        is ToolApprovalState.AutoApproved -> true
        is ToolApprovalState.Denied -> true
        is ToolApprovalState.Answered -> true
        ToolApprovalState.Auto,
        ToolApprovalState.Pending,
            -> false
    }
}

@Serializable
sealed class UIMessagePart {
    abstract val metadata: JsonObject?

    @Serializable
    @SerialName("notice")
    data class Notice(val eventId: String, val text: String, override val metadata: JsonObject? = null) : UIMessagePart()


    @Serializable
    @SerialName("text")
    data class Text(
        val text: String,
        override var metadata: JsonObject? = null
    ) : UIMessagePart()

    @Serializable
    @SerialName("image")
    data class Image(
        val url: String,
        override var metadata: JsonObject? = null
    ) : UIMessagePart()

    @Serializable
    @SerialName("video")
    data class Video(
        val url: String,
        override var metadata: JsonObject? = null
    ) : UIMessagePart()

    @Serializable
    @SerialName("audio")
    data class Audio(
        val url: String,
        override var metadata: JsonObject? = null
    ) : UIMessagePart()

    @Serializable
    @SerialName("document")
    data class Document(
        val url: String,
        val fileName: String,
        val mime: String = "text/*",
        override var metadata: JsonObject? = null
    ) : UIMessagePart()

    @Serializable
    @SerialName("reasoning")
    data class Reasoning(
        val reasoning: String,
        val createdAt: Instant = Clock.System.now(),
        val finishedAt: Instant? = Clock.System.now(),
        override var metadata: JsonObject? = null,
        /** 推理语义类型（#1648 移植）：摘要与正文分开展示；旧数据缺省为正文。 */
        val reasoningType: ReasoningType = ReasoningType.REASONING_TEXT,
    ) : UIMessagePart()

    @Deprecated("Deprecated")
    @Serializable
    @SerialName("search")
    data object Search : UIMessagePart() {
        override var metadata: JsonObject? = null
    }

    @Deprecated("Use UIMessagePart.Tool instead")
    @Serializable
    @SerialName("tool_call")
    data class ToolCall(
        val toolCallId: String,
        val toolName: String,
        val arguments: String,
        val approvalState: ToolApprovalState = ToolApprovalState.Auto,
        override var metadata: JsonObject? = null
    ) : UIMessagePart() {
        fun merge(other: ToolCall): ToolCall {
            return ToolCall(
                toolCallId = toolCallId,
                toolName = toolName + other.toolName,
                arguments = arguments + other.arguments,
                approvalState = approvalState,
                metadata = if (other.metadata != null) other.metadata else metadata,
            )
        }
    }

    @Deprecated("Use UIMessagePart.Tool instead")
    @Serializable
    @SerialName("tool_result")
    data class ToolResult(
        val toolCallId: String,
        val toolName: String,
        val content: JsonElement,
        val arguments: JsonElement,
        override var metadata: JsonObject? = null
    ) : UIMessagePart()

    @Serializable
    @SerialName("server_tool")
    data class ServerTool(
        val toolCallId: String,
        val toolName: String,
        val input: JsonElement? = null,
        val output: JsonElement? = null,
        val status: ServerToolStatus = ServerToolStatus.IN_PROGRESS,
        override var metadata: JsonObject? = null,
    ) : UIMessagePart()

    @Serializable
    @SerialName("tool")
    data class Tool(
        val toolCallId: String,
        val toolName: String,
        val input: String,
        val output: List<UIMessagePart> = emptyList(),
        val approvalState: ToolApprovalState = ToolApprovalState.Auto,
        // 执行窗口（不含审批等待；denied/answered 路径不记）。旧消息 JSON 无此字段 ⇒ 可空缺省兼容
        val startedAt: LocalDateTime? = null,
        val finishedAt: LocalDateTime? = null,
        override var metadata: JsonObject? = null,
        val memoryContext: String? = null,
        /** App-owned replay permissions per returned shared entry. Absent on legacy/private tools. */
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val sharedMemoryAccess: Map<String, List<String>> = emptyMap(),
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val timing: ToolTiming? = null,
        // Presentation only. Never restore a running clock or queued state from disk.
        @kotlinx.serialization.Transient val queued: Boolean = false,
        @kotlinx.serialization.Transient val runningSinceNanos: Long? = null,
    ) : UIMessagePart() {
        /** Whether the tool has been executed (has output) */
        val isExecuted: Boolean get() = output.isNotEmpty()

        /** Whether the tool is pending user approval (已执行/已取消的工具不再等待审批) */
        val isPending: Boolean get() = !isExecuted && approvalState is ToolApprovalState.Pending

        /** Whether generation can resume and handle this tool immediately */
        val canResumeExecution: Boolean get() = !isExecuted && approvalState.canResumeToolExecution()

        /** Parse input string as JsonElement */
        fun inputAsJson(): JsonElement = try {
            json.parseToJsonElement(input.ifBlank { "{}" })
        } catch (t: Throwable) {
            // Throwable：深嵌套输入抛 StackOverflowError（Error），runCatching/catch(Exception) 捕不到
            JsonObject(emptyMap())
        }

        fun merge(other: Tool): Tool {
            // Responses API 的 function_call_output 在 output_item.added / done 两个事件各携带
            // 一份**完整**结果（非增量流式）：内容相同时幂等去重，否则工具输出/回传上下文翻倍
            val mergedOutput =
                if (output.size == 1 && other.output.size == 1 && output.first() == other.output.first()) {
                    output
                } else {
                    output + other.output
                }
            return Tool(
                toolCallId = toolCallId,
                toolName = toolName + other.toolName,
                input = input + other.input,
                output = mergedOutput,
                approvalState = approvalState,
                memoryContext = memoryContext ?: other.memoryContext,
                sharedMemoryAccess = sharedMemoryAccess.ifEmpty { other.sharedMemoryAccess },
                startedAt = other.startedAt ?: startedAt,
                finishedAt = other.finishedAt ?: finishedAt,
                timing = other.timing ?: timing,
                metadata = if (other.metadata != null) other.metadata else metadata,
            )
        }
    }
}

/**
 * 这条分片是不是 [toolCallId] 对应的「进行中的调用」。
 *
 * 协议 ID 不是本地地址：部分中转与本地推理服务每一轮都从 `call_0` 重新编号，同一条助手消息里
 * 会出现同 id 的多次调用。已执行（带结果）的分片是定稿，按 id 定位进行中的调用时必须把它排除，
 * 否则新调用的参数片段、审批与结果会落到上一轮的旧调用上。
 */
fun UIMessagePart.isUnexecutedToolCall(toolCallId: String): Boolean =
    this is UIMessagePart.Tool && this.toolCallId == toolCallId && !isExecuted

/**
 * 按 [toolCallId] 定位**要改写**的那一条 Tool 分片的下标，找不到返回 -1。
 *
 * 优先最后一条尚未执行的（进行中的调用）；没有才取最后一条已执行的（对同一条调用补写结果）。
 * 只返回一个下标，调用方不要按 id 替换所有同名分片。
 */
fun List<UIMessagePart>.indexOfToolCallUpdateTarget(toolCallId: String): Int {
    val open = indexOfLast { it.isUnexecutedToolCall(toolCallId) }
    if (open >= 0) return open
    return indexOfLast { it is UIMessagePart.Tool && it.toolCallId == toolCallId }
}

/**
 * 服务端内置工具的执行状态。
 *
 * [FAILED] 来自上游 3.1.0（`ServerToolStatus.FAILED`）：原版备份里带 `"status":"failed"` 的
 * `server_tool` 分片在导入后必须能解码，否则整个会话打不开（见 `design-backup-legacy-import.md`
 * 的 3.1.0 兼容矩阵）。本应用自己的生成流程不会产生该状态，只做展示与兼容。
 */
@Serializable
enum class ServerToolStatus {
    @SerialName("in_progress")
    IN_PROGRESS,

    @SerialName("completed")
    COMPLETED,

    @SerialName("failed")
    FAILED,
}
