package app.androidrik.ai.ui

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.util.json
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.uuid.Uuid

// 公共消息抽象, 具体的Provider实现会转换为API接口需要的DTO
@Serializable
data class UIMessage(
    val id: Uuid = Uuid.random(),
    val role: MessageRole,
    val parts: List<UIMessagePart>,
    val annotations: List<UIMessageAnnotation> = emptyList(),
    val createdAt: LocalDateTime = Clock.System.now()
        .toLocalDateTime(TimeZone.currentSystemDefault()),
    val finishedAt: LocalDateTime? = null,
    val modelId: Uuid? = null,
    /** App-owned group identity. Model identity alone cannot distinguish two assistants using one model. */
    val groupSpeakerId: Uuid? = null,
    val groupSpeakerName: String? = null,
    /**
     * 生成该消息时所用模型/提供商的名称快照（token 统计按名称分组用）。
     *
     * 存快照而非引用 id：模型/提供商被删除后 id 查不到（悬空），且删除后重建会得到新 UUID
     * 导致同一模型在统计里裂成两行。快照保留"当时叫什么"，旧消息为 null 时回退按 id 查找。
     */
    val modelNameSnapshot: String? = null,
    val providerNameSnapshot: String? = null,
    val usage: TokenUsage? = null,
    /**
     * **最后一次请求**自己的 usage（上游 921427f95 / Fixes #2307）。
     *
     * [usage] 是整轮口径：completionTokens 按步求和（TPS 必须用累计），prompt/cached 由
     * `TokenUsage.accumulateRound` 取最新一步；但某步没上报 usage 时它会静默沿用更早一步的值，
     * 无法区分「本步的」与「上一步的」。统计行展示上下文占用/缓存命中要读这个字段；
     * 旧消息没有它（默认 null），读取方一律回退 `lastUsage ?: usage`。
     *
     * 持久化零迁移：消息实体是 JSON blob，反序列化开了 ignoreUnknownKeys，且本字段有默认值。
     */
    val lastUsage: TokenUsage? = null,
    /**
     * 本轮工具循环实际发起 LLM 请求的步数（落本轮**最后一条** assistant 消息；
     * >1 时统计行显示步数徽标）。旧消息无此字段（缺省 0 不显示）。
     * 审批恢复是新的一次 generateText ⇒ 各自计各自的步数。
     */
    val stepCount: Int = 0,
    val translation: String? = null,
    /**
     * 本轮输出的 `finish_reason`（provider 原样值，如 `stop` / `length` / `MAX_TOKENS` /
     * `content_filter` / `SAFETY`）。`"unknown"` 是 chat/completions 侧「字段缺失」的既有占位，
     * 一律归一成 null（见 [GenerationHandler][app.androidrik.rikkahub.data.ai.GenerationHandler]）。
     *
     * 持久化（`MessageNodeEntity.messages` 是 JSON blob、反序列化开了 ignoreUnknownKeys，
     * 新增字段带默认值 ⇒ 零迁移）：用户看到的「这条回复为什么被截断」在重启后仍可解释。
     */
    val finishReason: String? = null,
    /**
     * **裸断流**标记：本轮流**没有**收到显式结束标记就关流了（网关/中转提前切连接），
     * 内容多半不完整。与 [finishReason] 正交——后者是 provider 表态，前者是「provider 根本没表态」。
     *
     * 语义是「**最后一次**流的结束状态」：续写成功后会被覆写回 false，故不需要额外的注解来
     * 清除提示（详见 `docs/research/peer-apps-benchmark.md` §四.7）。
     */
    val finishIncomplete: Boolean = false,
    /** Upstream persisted checkpoint: retain this original message as the active context boundary. */
    val isContextCheckpoint: Boolean = false,
    // 请求期间生成的内部消息；该标记仅在内存中使用
    @Transient
    val isSynthetic: Boolean = false,
    /** App-owned memory library binding for tool replay and deferred approvals. */
    val memoryContext: String? = null,
    val vertexInteraction: VertexInteractionCheckpoint? = null,
    /** The reply saw shared memory. Do not use it as evidence for autonomous memory extraction. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val sharedMemoryUsed: Boolean = false,
) {
    /**
     * 把一条**增量或完整**的 assistant 消息合并进当前消息。
     *
     * 这是旧 `UIMessage + MessageChunk` 的类型化等价物（`MessageChunk` 已随上游 #1648 移除）：
     * Text 追加到最后一段 Text、Tool/ServerTool 按 id `merge`、Image 区分 base64 拼接与完整 URL、
     * Reasoning **不合并**（非流式结果里每块已是完整块，合并会把签名/加密数据串到相邻块）。
     * 流式路径走 [StreamChunkHandler]，这里只服务非流式结果。
     */
    internal fun mergeDelta(delta: UIMessage): UIMessage {
        return delta.let { delta ->
            // Handle Parts
            var newParts = delta.parts.fold(parts) { acc, deltaPart ->
                when (deltaPart) {
                    is UIMessagePart.Text -> {
                        val lastPart = acc.lastOrNull()
                        // A signed Gemini part must stay intact, including signature-only parts.
                        if (deltaPart.metadataAs<GoogleThoughtMetadata>()?.thoughtSignature != null) {
                            acc + deltaPart
                        } else if (deltaPart.text.isEmpty()) {
                            acc
                        } else {
                            if (lastPart is UIMessagePart.Text &&
                                lastPart.metadataAs<GoogleThoughtMetadata>()?.thoughtSignature == null
                            ) {
                                // Append to the last Text part
                                acc.dropLast(1) + lastPart.copy(text = lastPart.text + deltaPart.text)
                            } else {
                                // Create new Text part
                                acc + deltaPart
                            }
                        }
                    }

                    is UIMessagePart.Image -> {
                        when {
                            // parseMessage 对 delta.images 存的是**完整 URL**（data:/http 原样存）：
                            // 这不是增量片段，直接作新图片——否则会被拼上/串进
                            // "data:image/png;base64," 前缀产生双重前缀、图片损坏
                            deltaPart.url.startsWith("data:") || deltaPart.url.startsWith("http") -> {
                                acc + deltaPart
                            }
                            acc.lastOrNull() is UIMessagePart.Image -> {
                                // Append to the last Image part (for streaming base64)
                                val lastPart = acc.last() as UIMessagePart.Image
                                acc.dropLast(1) + lastPart.copy(
                                    url = lastPart.url + deltaPart.url,
                                    metadata = deltaPart.metadata ?: lastPart.metadata
                                )
                            }
                            else -> {
                                // Create new Image part
                                acc + UIMessagePart.Image(
                                    url = "data:image/png;base64,${deltaPart.url}",
                                    metadata = deltaPart.metadata,
                                )
                            }
                        }
                    }

                    is UIMessagePart.Reasoning -> {
                        // 非流式结果里的每个推理块都是**完整块**：signature / redactedData 只对它自己那块有效，
                        // 拼到相邻块上（旧行为）再回传会让 Claude 的签名与原文不再逐字匹配 ⇒ Invalid signature 拒整请求。
                        // 判据：只有流式才需要「同一 block id 内拼接」，那条路径走 StreamChunkHandler（按 block id 聚合），
                        // 不经过这里；上游 e1667163c 同一判据。空推理块（无文本无 metadata）依旧跳过。
                        if (deltaPart.reasoning.isEmpty() && deltaPart.metadata == null) acc else acc + deltaPart
                    }

                    is UIMessagePart.Tool -> {
                        // 已执行（带结果）的分片是定稿：不带结果的同 id 片段属于另一次调用
                        //（部分中转每轮都从 call_0 重新编号），另起一条，不并进旧调用
                        val startsNewCall = { existing: UIMessagePart.Tool ->
                            existing.isExecuted && !deltaPart.isExecuted
                        }
                        if (deltaPart.toolCallId.isBlank()) {
                            // No ID yet - append to the last Tool if it also has no ID
                            val lastTool = acc.lastOrNull { it is UIMessagePart.Tool } as? UIMessagePart.Tool
                            if (lastTool != null && !startsNewCall(lastTool)) {
                                acc.map { part ->
                                    if (part === lastTool) part.merge(deltaPart) else part
                                }
                            } else {
                                acc + deltaPart.copy()
                            }
                        } else {
                            // Has ID - update the call it belongs to, or insert new.
                            // 目标限定为一条：优先进行中的调用，其次最近一条已执行的；不按 id 改写所有同名分片。
                            val targetIndex = acc.indexOfToolCallUpdateTarget(deltaPart.toolCallId)
                            val existsPart = acc.getOrNull(targetIndex) as? UIMessagePart.Tool
                            if (existsPart == null || startsNewCall(existsPart)) {
                                acc + deltaPart.copy()
                            } else {
                                acc.mapIndexed { index, part ->
                                    if (index == targetIndex) existsPart.merge(deltaPart) else part
                                }
                            }
                        }
                    }

                    is UIMessagePart.ServerTool -> {
                        // 内置工具（googleSearch/urlContext 等）整 part 到达：按 id 找到 IN_PROGRESS 则更新为 COMPLETED，否则追加
                        val existsPart = acc.find {
                            it is UIMessagePart.ServerTool && it.toolCallId == deltaPart.toolCallId
                        } as? UIMessagePart.ServerTool
                        if (existsPart == null) {
                            acc + deltaPart
                        } else {
                            acc.map { part ->
                                if (part is UIMessagePart.ServerTool && part.toolCallId == deltaPart.toolCallId) {
                                    part.copy(
                                        status = deltaPart.status,
                                        toolName = deltaPart.toolName.ifBlank { part.toolName },
                                        input = deltaPart.input ?: part.input,
                                        output = deltaPart.output ?: part.output,
                                        metadata = mergeMetadata(part.metadata, deltaPart.metadata),
                                    )
                                } else part
                            }
                        }
                    }

                    // These media parts arrive as complete URLs/files, rather than base64 fragments.
                    is UIMessagePart.Audio, is UIMessagePart.Video, is UIMessagePart.Document -> acc + deltaPart

                    else -> {
                        println("delta part append not supported: $deltaPart")
                        acc
                    }
                }
            }
            // Handle Reasoning End
            if (parts.filterIsInstance<UIMessagePart.Reasoning>()
                    .isNotEmpty() && delta.parts.filterIsInstance<UIMessagePart.Reasoning>()
                    .isEmpty()
            ) {
                newParts = newParts.map { part ->
                    if (part is UIMessagePart.Reasoning && part.finishedAt == null) {
                        part.copy(finishedAt = Clock.System.now())
                    } else part
                }
            }
            // Handle annotations
            val newAnnotations = delta.annotations.ifEmpty {
                annotations
            }
            copy(
                parts = newParts,
                annotations = newAnnotations,
                vertexInteraction = delta.vertexInteraction,
            )
        }
    }

    fun summaryAsText(maxLength: Int = Int.MAX_VALUE): String {
        val text = "[${role.name}]: " + parts.joinToString(separator = "\n") { part ->
            when (part) {
                is UIMessagePart.Text -> part.text
            is UIMessagePart.Notice -> part.text
                else -> ""
            }
        }
        return if (text.length > maxLength) text.take(maxLength) + "..." else text
    }

    fun toText() = parts.joinToString(separator = "\n") { part ->
        when (part) {
            is UIMessagePart.Text -> part.text
            is UIMessagePart.Notice -> part.text
            else -> ""
        }
    }

    fun getTools() = parts.filterIsInstance<UIMessagePart.Tool>()

    fun isValidToUpload() = parts.any { part ->
        when (part) {
            is UIMessagePart.Notice -> part.text.isNotBlank()
            is UIMessagePart.Text -> part.text.isNotBlank()
            is UIMessagePart.Image -> part.url.isNotBlank()
            is UIMessagePart.Video -> part.url.isNotBlank()
            is UIMessagePart.Audio -> part.url.isNotBlank()
            is UIMessagePart.Document -> part.url.isNotBlank()
            is UIMessagePart.Reasoning -> part.reasoning.isNotBlank()
            else -> true
        }
    }

    inline fun <reified P : UIMessagePart> hasPart(): Boolean {
        return parts.any {
            it is P
        }
    }

    fun hasBase64Part(): Boolean = parts.any {
        it is UIMessagePart.Image && it.url.startsWith("data:")
    }

    companion object {
        fun system(prompt: String) = UIMessage(
            role = MessageRole.SYSTEM,
            parts = listOf(UIMessagePart.Text(prompt))
        )

        fun user(prompt: String) = UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text(prompt))
        )

        fun assistant(prompt: String) = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text(prompt))
        )
    }
}

/**
 * 处理非流式生成结果（对齐上游 #1648 的 `TextGenerationResult` 消费方式）。
 *
 * 与流式路径 [StreamChunkHandler] 的产物形态保持一致：同角色则合并到上一条 assistant 消息
 * （复用 [UIMessage.mergeDelta] 的工具/图片合并语义；**推理块不合并**，各块保留自己的签名/加密数据），
 * 否则按新消息追加并写入模型/提供商快照。
 * `finishReason`/`usage` 由调用方（`GenerationHandler`）落库，这里不重复写。
 */
fun List<UIMessage>.handleTextGenerationResult(
    result: TextGenerationResult,
    model: Model? = null,
    providerName: String? = null,
): List<UIMessage> {
    require(this.isNotEmpty()) {
        "messages must not be empty"
    }
    val message = result.message
    return if (last().role != message.role) {
        this + UIMessage(
            modelId = model?.id,
            modelNameSnapshot = model?.displayName?.takeIf { it.isNotBlank() },
            providerNameSnapshot = providerName?.takeIf { it.isNotBlank() },
            role = message.role,
            parts = emptyList(),
        ).mergeDelta(message)
    } else {
        dropLast(1) + last().mergeDelta(message)
    }
}

/**
 * 判断这个消息是否有有任何用户**可输入内容**
 *
 * 例如: 文本，图片, 文档
 */
fun List<UIMessagePart>.isEmptyInputMessage(): Boolean {
    if (this.isEmpty()) return true
    return this.all { message ->
        when (message) {
            is UIMessagePart.Text -> message.text.isBlank()
            is UIMessagePart.Image -> message.url.isBlank()
            is UIMessagePart.Document -> message.url.isBlank()
            is UIMessagePart.Video -> message.url.isBlank()
            is UIMessagePart.Audio -> message.url.isBlank()
            else -> true
        }
    }
}

/**
 * 判断这个消息在 UI 上是否**没有任何可见内容**（为空候选 / 空占位）。
 *
 * 不变量（不静默丢弃）：任何会被渲染的分片只要带内容就必须算「非空」——否则它会在
 * 占位文案、操作栏、导出跳过（`ExportImage.ExportedChatMessage`）里被静默吞掉。
 * 曾经漏掉 [UIMessagePart.Notice]：外部任务结果落库后是 Notice-only 的 SYSTEM 消息，
 * 被判空后在长图导出里整条消失。
 *
 * 采用**穷举 when**（不写 `else`）：新增分片类型时编译期报错，强制作者显式决定可见性，
 * 而不是落进兜底分支被默认当作「空」。
 */
@Suppress("DEPRECATION")
fun List<UIMessagePart>.isEmptyUIMessage(): Boolean {
    if (this.isEmpty()) return true
    return this.all { message ->
        when (message) {
            is UIMessagePart.Text -> message.text.isBlank()
            is UIMessagePart.Notice -> message.text.isBlank()
            is UIMessagePart.Image -> message.url.isBlank()
            is UIMessagePart.Document -> message.url.isBlank()
            is UIMessagePart.Reasoning -> message.reasoning.isBlank()
            is UIMessagePart.Video -> message.url.isBlank()
            is UIMessagePart.Audio -> message.url.isBlank()
            // tool-only 消息是可见 UI 内容：操作按钮（重新生成/审批等）应保持可用（对齐 321443d8 / #1689）
            is UIMessagePart.Tool -> false
            is UIMessagePart.ServerTool -> false
            // 已废弃的旧分片：各渲染端（MessagePartsBlock / 导出）一律不展示，不构成可见内容
            is UIMessagePart.Search, is UIMessagePart.ToolCall, is UIMessagePart.ToolResult -> true
        }
    }
}

/**
 * 截断后保留的消息条数占上限的比例
 *
 * 越小则截断点前进的步幅越大, 连续命中缓存的轮数越多, 但一次丢弃的上下文也越多
 */
private const val CONTEXT_KEEP_RATIO = 0.5f

/**
 * 按阶梯式(滞回)策略限制上下文消息数量
 *
 * 与每轮平移一条的滑动窗口不同, 截断点只在消息数越过 [limit] 时才前进一大步,
 * 在此之后的连续多轮里保持不动, 使请求前缀保持稳定, 从而命中提示词缓存。
 * 截断点仅由消息条数推导, 不需要额外持久化状态, 且对追加消息天然稳定。
 *
 * 保留的条数落在 `[limit * CONTEXT_KEEP_RATIO, limit)` 区间内；安全切点回退
 * （[alignCutIndex]：轮边界对齐 + 原子配对）只会多保留，可超出上限——保留下限不受影响。
 *
 * @param limit 触发截断的消息条数上限, 小于等于 0 表示不限制
 */
fun List<UIMessage>.limitContext(limit: Int): List<UIMessage> {
    // Upstream checkpoints are real persisted messages, not synthetic summary wrappers.
    // Position (not timestamp) determines the active checkpoint, even with no size limit.
    val checkpointIndex = indexOfLast { it.isContextCheckpoint }
    if (checkpointIndex >= 0) {
        return listOf(this[checkpointIndex]) + drop(checkpointIndex + 1).limitContext(limit)
    }
    if (limit <= 0 || this.size <= limit) return this

    // 截断后回落到的目标条数, 以及两次截断之间截断点前进的步幅
    // limit 为 1 时无法构造滞回(步幅至少为 1), 此时退化为逐条平移的滑动窗口
    val target = (limit * CONTEXT_KEEP_RATIO).roundToInt().coerceIn(1, limit)
    val stride = (limit - target).coerceAtLeast(1)

    // 每越过一级台阶, 截断点前进 stride 条; 台阶之内截断点不动
    // 上界兜底保证至少保留一条消息, 正常路径(limit >= 2)不会触发
    val startIndex = (((this.size - limit) / stride + 1) * stride).coerceAtMost(this.size - 1)

    return this.subList(alignCutIndex(startIndex), this.size)
}

/**
 * Sort message parts by type priority:
 * - Reasoning (-1): shown first
 * - Text, Tool, ToolCall, ToolResult, Search (0): middle
 * - Image, Video, Audio, Document (1): shown last
 *
 * WARNING: This function is intended for migration only.
 * Do not use for new messages as it may break the semantic order
 * when a message contains multiple Reasoning/Text parts.
 */
@Deprecated(
    message = "Only use for migration. May break semantic order for messages with multiple Reasoning/Text parts.",
    level = DeprecationLevel.WARNING
)
fun List<UIMessagePart>.toSortedMessageParts(): List<UIMessagePart> {
    // Skip sorting if multiple Reasoning or Text parts exist to preserve semantic order
    val reasoningCount = count { it is UIMessagePart.Reasoning }
    val textCount = count { it is UIMessagePart.Text }
    if (reasoningCount > 1 || textCount > 1 || any { it is UIMessagePart.Notice }) {
        return this
    }
    return sortedBy { part ->
        when (part) {
            is UIMessagePart.Notice -> 0
            is UIMessagePart.Reasoning -> -1
            is UIMessagePart.Text -> 0
            is UIMessagePart.Tool -> 0
            is UIMessagePart.ToolCall -> 0
            is UIMessagePart.ToolResult -> 0
            is UIMessagePart.ServerTool -> 0
            is UIMessagePart.Search -> 0
            is UIMessagePart.Image -> 1
            is UIMessagePart.Video -> 1
            is UIMessagePart.Audio -> 1
            is UIMessagePart.Document -> 1
        }
    }
}

fun UIMessage.finishReasoning(): UIMessage {
    return copy(
        parts = parts.map { part ->
            when (part) {
                is UIMessagePart.Reasoning -> {
                    if (part.finishedAt == null) {
                        part.copy(
                            finishedAt = Clock.System.now()
                        )
                    } else {
                        part
                    }
                }

                else -> part
            }
        }
    )
}

fun UIMessage.finishPendingTools(
    transform: (UIMessagePart.Tool) -> UIMessagePart.Tool
): UIMessage {
    val updatedParts = parts.map { part ->
        if (part is UIMessagePart.Tool && !part.isExecuted) {
            transform(part)
        } else {
            part
        }
    }

    if (updatedParts == parts) {
        return this
    }

    return copy(
        parts = updatedParts,
        finishedAt = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    ).finishReasoning()
}

/**
 * Migrate legacy ToolCall parts to new Tool type within a single message.
 * This converts ToolCall parts to Tool parts with empty output.
 */
@Suppress("DEPRECATION")
private fun UIMessage.migrateToolParts(): UIMessage {
    val toolCalls = parts.filterIsInstance<UIMessagePart.ToolCall>()
    if (toolCalls.isEmpty()) {
        // Even if no ToolCall migration needed, ensure parts are sorted
        val sortedParts = parts.toSortedMessageParts()
        return if (sortedParts != parts) copy(parts = sortedParts) else this
    }

    val migratedParts = parts.map { part ->
        if (part is UIMessagePart.ToolCall) {
            UIMessagePart.Tool(
                toolCallId = part.toolCallId,
                toolName = part.toolName,
                input = part.arguments,
                output = emptyList(),
                approvalState = part.approvalState,
                metadata = part.metadata
            )
        } else {
            part
        }
    }
    return copy(parts = migratedParts.toSortedMessageParts())
}

/**
 * Migrate TOOL role messages into previous ASSISTANT messages by
 * merging ToolResult parts into corresponding Tool parts.
 * Returns the migrated list with TOOL messages removed.
 */
@Suppress("DEPRECATION")
fun List<UIMessage>.migrateToolMessages(): List<UIMessage> {
    val result = mutableListOf<UIMessage>()
    var i = 0

    while (i < size) {
        val message = this[i]

        // If this is a TOOL role message, merge its results into previous ASSISTANT message
        if (message.role == MessageRole.TOOL) {
            val toolResults = message.parts.filterIsInstance<UIMessagePart.ToolResult>()
            if (result.isNotEmpty() && result.last().role == MessageRole.ASSISTANT) {
                // Find the last ASSISTANT message and update its Tool parts with results
                val lastAssistant = result.removeAt(result.lastIndex)
                val updatedParts = lastAssistant.parts.map { part ->
                    if (part is UIMessagePart.Tool && !part.isExecuted) {
                        val matchingResult = toolResults.find { result -> result.toolCallId == part.toolCallId }
                        if (matchingResult != null) {
                            part.copy(
                                output = listOf(
                                    UIMessagePart.Text(
                                        json.encodeToString(matchingResult.content)
                                    )
                                )
                            )
                        } else {
                            part
                        }
                    } else if (part is UIMessagePart.ToolCall) {
                        // Also handle legacy ToolCall parts
                        val matchingResult = toolResults.find { result -> result.toolCallId == part.toolCallId }
                        if (matchingResult != null) {
                            UIMessagePart.Tool(
                                toolCallId = part.toolCallId,
                                toolName = part.toolName,
                                input = part.arguments,
                                output = listOf(
                                    UIMessagePart.Text(
                                        json.encodeToString(matchingResult.content)
                                    )
                                ),
                                approvalState = part.approvalState,
                                metadata = part.metadata
                            )
                        } else {
                            UIMessagePart.Tool(
                                toolCallId = part.toolCallId,
                                toolName = part.toolName,
                                input = part.arguments,
                                output = emptyList(),
                                approvalState = part.approvalState,
                                metadata = part.metadata
                            )
                        }
                    } else {
                        part
                    }
                }
                result.add(lastAssistant.copy(parts = updatedParts.toSortedMessageParts()))
            }
            // Skip the TOOL message (don't add it to result)
            i++
            continue
        }

        // For other messages, migrate their tool parts first
        result.add(message.migrateToolParts())
        i++
    }

    return result
}

/**
 * Migrate legacy TOOL role messages at the MessageNode level.
 * This handles the case where TOOL messages are stored in separate MessageNodes
 * by merging ToolResult parts into the previous ASSISTANT node's Tool parts.
 *
 * @param MessageNode A container holding one or more UIMessages for branching.
 * @return Migrated list with TOOL nodes removed and their results merged into ASSISTANT nodes.
 */
@Suppress("DEPRECATION")
fun <T> List<T>.migrateToolNodes(
    getMessages: (T) -> List<UIMessage>,
    setMessages: (T, List<UIMessage>) -> T
): List<T> {
    val result = mutableListOf<T>()
    var i = 0

    while (i < size) {
        val node = this[i]
        val messages = getMessages(node)

        // Check if this node contains TOOL role messages
        val isToolNode = messages.any { it.role == MessageRole.TOOL }

        if (isToolNode && result.isNotEmpty()) {
            // Find the previous ASSISTANT node
            val lastIndex = result.lastIndex
            val lastNode = result[lastIndex]
            val lastMessages = getMessages(lastNode)
            val isAssistantNode = lastMessages.any { it.role == MessageRole.ASSISTANT }

            if (isAssistantNode) {
                // Collect all ToolResults from the TOOL node
                val toolResults = messages.flatMap { msg ->
                    msg.parts.filterIsInstance<UIMessagePart.ToolResult>()
                }

                // Update the ASSISTANT node's messages by merging ToolResults
                val updatedMessages = lastMessages.map { assistantMsg ->
                    if (assistantMsg.role != MessageRole.ASSISTANT) return@map assistantMsg

                    val updatedParts = assistantMsg.parts.map { part ->
                        when (part) {
                            is UIMessagePart.Tool -> {
                                if (!part.isExecuted) {
                                    val matchingResult = toolResults.find { it.toolCallId == part.toolCallId }
                                    if (matchingResult != null) {
                                        part.copy(
                                            output = listOf(
                                                UIMessagePart.Text(
                                                    json.encodeToString(matchingResult.content)
                                                )
                                            )
                                        )
                                    } else part
                                } else part
                            }

                            is UIMessagePart.ToolCall -> {
                                val matchingResult = toolResults.find { it.toolCallId == part.toolCallId }
                                if (matchingResult != null) {
                                    UIMessagePart.Tool(
                                        toolCallId = part.toolCallId,
                                        toolName = part.toolName,
                                        input = part.arguments,
                                        output = listOf(
                                            UIMessagePart.Text(
                                                json.encodeToString(matchingResult.content)
                                            )
                                        ),
                                        approvalState = part.approvalState,
                                        metadata = part.metadata
                                    )
                                } else {
                                    UIMessagePart.Tool(
                                        toolCallId = part.toolCallId,
                                        toolName = part.toolName,
                                        input = part.arguments,
                                        output = emptyList(),
                                        approvalState = part.approvalState,
                                        metadata = part.metadata
                                    )
                                }
                            }

                            else -> part
                        }
                    }
                    assistantMsg.copy(parts = updatedParts.toSortedMessageParts())
                }

                result[lastIndex] = setMessages(lastNode, updatedMessages)
                // Skip the TOOL node (don't add it to result)
                i++
                continue
            }
        }

        // For non-TOOL nodes, migrate their internal tool parts
        val migratedMessages = messages.migrateToolMessages()
        result.add(setMessages(node, migratedMessages))
        i++
    }

    return result
}

/**
 * 输出是否因 **token 上限**被截断（「模型说到一半被上限掐断」，非网关断流）。
 *
 * 三家 provider 各自命名 + 常见中转别名：OpenAI chat/completions 用 `length`，
 * Anthropic 用 `max_tokens`，Responses API 用 `max_output_tokens`，Google 用 `MAX_TOKENS`，
 * 部分兼容层写作 `token_limit`。统一在此判定，避免各调用点各写一份字符串比较而漂移。
 */
fun isOutputLimitTruncation(finishReason: String?): Boolean =
    when (normalizeFinishReason(finishReason)) {
        "length", "max_tokens", "max_output_tokens", "token_limit" -> true
        else -> false
    }

/**
 * 输出是否被**内容安全策略**掐断（OpenAI `content_filter`、Anthropic `refusal`、
 * Google `SAFETY` / `PROHIBITED_CONTENT` / `RECITATION` / `BLOCKLIST` / `SPII`）。
 *
 * 语义上与 [isOutputLimitTruncation] 不同：**续写通常无意义**（同一内容会再次被拦），
 * 故 UI 只提示不提供「继续生成」。
 */
fun isContentFilterTruncation(finishReason: String?): Boolean =
    when (normalizeFinishReason(finishReason)?.uppercase()) {
        "CONTENT_FILTER", "REFUSAL", "SAFETY", "PROHIBITED_CONTENT", "RECITATION", "BLOCKLIST", "SPII" -> true
        else -> false
    }

/** A terminal refusal with no body is a visible conversation event, never a model history item. */
val UIMessage.isEmptyRefusal: Boolean
    get() = role == MessageRole.ASSISTANT && parts.isEmpty() && isContentFilterTruncation(finishReason)

/**
 * 归一化 provider 的 finish_reason：大小写不敏感、去掉 `<前缀>:`（如
 * `incomplete:max_output_tokens`，Responses API 的 `response.incomplete` 形态）。
 *
 * 返回小写串；空串/纯空白返回 null。
 */
private fun normalizeFinishReason(finishReason: String?): String? = finishReason
    ?.trim()
    ?.substringAfterLast(':')
    ?.trim()
    ?.lowercase()
    ?.takeIf { it.isNotEmpty() }

/** 外部任务结果参与主请求，但不参与标题、建议等辅助生成。 */
val UIMessage.isSubagentNotice: Boolean
    get() = annotations.any { it is UIMessageAnnotation.SubagentNotice }

/** Request-only group dialogue is plain quoted USER data, never a system reminder. */
val UIMessage.isGroupChatProjection: Boolean get() = groupSpeakerId != null && role != MessageRole.ASSISTANT

val UIMessage.isExternalNotice: Boolean
    get() = isSubagentNotice || annotations.any { it is UIMessageAnnotation.ExternalNotice } ||
        annotations.any { it is UIMessageAnnotation.ScheduledTrigger && it.proactive } ||
        (parts.all { it is UIMessagePart.Notice || (it is UIMessagePart.Text && it.text.isBlank()) } &&
            parts.any { it is UIMessagePart.Notice })

fun List<UIMessage>.messagesForAuxGeneration(): List<UIMessage> = expandNotices().filterNot { it.isExternalNotice }

/** USER 仅是兼容载体；注解决定语义角色，用户意图/导出应共用此判定。 */
val UIMessage.semanticRole: MessageRole get() = if (isExternalNotice) MessageRole.SYSTEM else role

/** 中部 SYSTEM 无法渲染/发送时的回退载体，保留 USER 但明确 framing。 */
fun List<UIMessage>.messagesForRequest(): List<UIMessage> = map { message ->
    if (!message.isExternalNotice || message.role != MessageRole.USER) message else {
        message.copy(parts = message.parts.map { part ->
            if (part !is UIMessagePart.Text || part.text.startsWith("<system-reminder>\n")) part else
                part.copy(text = "<system-reminder>\n${part.text}\n</system-reminder>")
        })
    }
}
