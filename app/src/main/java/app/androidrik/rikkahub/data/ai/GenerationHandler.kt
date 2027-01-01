package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.provider.isDeepSeekEndpoint
import app.androidrik.ai.provider.withdrawDeepSeekStreamRefusal
import app.androidrik.ai.ui.isEmptyRefusal
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingSession
import app.androidrik.rikkahub.data.repository.MemoryFileRepository
import app.androidrik.rikkahub.phoneuse.PhoneUseDisplayTarget

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import app.androidrik.ai.core.MessageRole
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.ai.core.resolveReasoningPreset
import app.androidrik.ai.core.withReasoningPreset
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.finishReasoning
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.core.accumulateRound
import app.androidrik.ai.core.merge
import app.androidrik.ai.provider.ApiKeyEntry
import app.androidrik.ai.provider.effectiveApiKeys
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.rikkahub.data.ai.tools.local.PHONE_USE_TOOL_NAME
import app.androidrik.rikkahub.data.ai.tools.local.TODO_TOOL_NAME
import app.androidrik.rikkahub.data.ai.tools.local.hasUnfinishedItems
import app.androidrik.rikkahub.data.ai.tools.local.latestTodoPlan
import app.androidrik.rikkahub.data.ai.tools.pureToolSegments
import app.androidrik.ai.ui.isOutputLimitTruncation
import app.androidrik.ai.ui.isContentFilterTruncation
import app.androidrik.ai.ui.isEmptyUIMessage
import app.androidrik.ai.ui.semanticRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.StreamChunkHandler
import app.androidrik.ai.ui.handleTextGenerationResult
import app.androidrik.rikkahub.data.ai.prompts.isCompactionCheckpointPreamble
import app.androidrik.rikkahub.data.ai.prompts.withContinuationHintFor
import app.androidrik.rikkahub.data.ai.transformers.InputMessageTransformer
import app.androidrik.rikkahub.data.ai.transformers.MessageTransformer
import app.androidrik.rikkahub.data.ai.transformers.OutputMessageTransformer
import java.io.File
import app.androidrik.rikkahub.data.ai.transformers.balancedForRequest
import app.androidrik.rikkahub.data.ai.transformers.onGenerationFinish
import app.androidrik.rikkahub.data.ai.transformers.streamOutputTransforms
import app.androidrik.rikkahub.data.ai.transformers.streamVisualTransforms
import app.androidrik.rikkahub.data.ai.transformers.transforms
import app.androidrik.rikkahub.data.ai.transformers.visualTransforms
import kotlin.time.TimeSource
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.ai.util.ToolSchemaSize
import app.androidrik.rikkahub.utils.estimateTokenCount
import app.androidrik.rikkahub.utils.estimateTokens
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.data.ai.compression.groupRequestTokens
import java.util.Locale
import kotlin.time.Clock
import kotlin.uuid.Uuid

private const val TAG = "GenerationHandler"

/**
 * 中途压缩的请求快照（见 [GenerationHandler.generateText] 的 `midTurnCompress` 参数）。
 *
 * 为什么带 [messages] 而不让调用方自己去会话里读：流式 emit 经 `coalesceMessageUpdates` 节流，
 * **会话内存态可能落后于本批工具回填**。压缩若读会话状态，压进去的是上一批的旧内容，
 * 摘要里丢掉刚执行的工具结果 ⇒ 下一步模型重复调用同一工具。本类手里的 `messages` 才是权威快照。
 */
data class MidTurnCompressionRequest(
    /** 本批工具全部回填后的 live 消息（含当前回复及其工具结果） */
    val messages: List<UIMessage>,
    /** 当前回复的消息 id（「同一条回复只试一次」的判据） */
    val replyMessageId: Uuid,
    /** 本次生成调用内已完成的模型请求数（仅用于日志与诊断） */
    val stepsExecuted: Int,
    /** 上下文占用 token（来自 [ContextBudgetGuard] 的估算；0 = 无守卫信息） */
    val usedTokens: Int,
    /** 模型上下文窗口 token */
    val windowTokens: Int,
)

/** 中途压缩的结果（见 [GenerationHandler.generateText] 的 `midTurnCompress` 参数）。 */
enum class MidTurnCompressionOutcome {
    /** 本次不需要压缩（未达阈值 / 开关关 / 同一条回复已试过 / 本轮已判定无意义）。 */
    NotNeeded,

    /** 压缩成功：检查点已插到当前回复之后，本类接下来新开一条回复继续。 */
    Compressed,

    /** 压缩失败：本轮照常继续写**当前**回复（同一条回复不重试，判据在调用方）。 */
    Failed,
}

/** 触发反应式压缩恢复的原因。 */
enum class ContextOverflowRecoveryTrigger {
    /** Provider 返回确定性上下文超限错误（零增量） */
    INPUT_OVERFLOW_ERROR,
    /** 响应因输出长度截断（finishReason=length 等）且输入上下文占比达到阈值（≥80%） */
    LENGTH_TRUNCATION_SQUEEZED,
}

/**
 * 输入超窗恢复的请求快照（见 [GenerationHandler.generateText] 的 `contextOverflowRecover` 参数）。
 *
 * 与 [MidTurnCompressionRequest] 同款理由：`messages` 是生成器手里的权威快照——流式 catch 已把
 * 内层副本回滚到请求前状态并经回调同步回外层，本类手里的列表即「失败那一步的请求基线」
 * （含当前用户输入、已执行工具结果与待审批批，正是恢复压缩要保护的现场）。
 */
data class ContextOverflowRecoveryRequest(
    /** 失败那一步的请求基线消息（零增量失败 ⇒ 与请求前逐字节一致） */
    val messages: List<UIMessage>,
    /** 本次生成调用内已完成的模型请求数（仅用于日志与诊断） */
    val stepsExecuted: Int,
    /** 失败请求所用模型（压缩的 followModel 与日志诊断用） */
    val modelId: Uuid,
    /** 失败请求所用模型的有效窗口（含全局覆盖口径，与上下文闸对齐——§3.2 预算口径统一） */
    val windowTokens: Int,
    /** 原始错误消息或截断诊断信息（已截断风险由调用方处理） */
    val errorMessage: String?,
    /** 触发原因：默认输入超窗错误；也可由上下文挤占型长度截断触发 */
    val trigger: ContextOverflowRecoveryTrigger = ContextOverflowRecoveryTrigger.INPUT_OVERFLOW_ERROR,
)

/**
 * 输入超窗恢复的保护区起点：最后一个真实 USER 轮起点的下标——恢复压缩把该起点起的全部
 * 消息留在原文侧（当前用户输入、已执行工具结果与待审批批都不进摘要，设计稿 §3.1）。
 * 外部通知由 [UIMessage.semanticRole] 归为 SYSTEM 自动排除；无 USER ⇒ null（无从保护区，
 * 调用方直接放弃恢复）。
 */
internal fun contextOverflowProtectedStart(messages: List<UIMessage>): Int? =
    messages.indexOfLast {
        it.semanticRole == MessageRole.USER && !it.isContextCheckpoint
    }.takeIf { it >= 0 }

/**
 * 请求面：裁掉末尾那条「刚为续跑新开、还没有任何 part」的 assistant 消息。
 *
 * 判据：中途压缩成功后，下一步必须写进新回复，而新回复此刻是空的——它只是**流式回填的落点**，
 * 不是要发出去的内容。各 provider 虽会按 `isValidToUpload` 过滤空消息，但「请求面 = 回写基线」
 * 的假设会因此失真（也让「检查点后面是什么」的续跑判定算错），在装配前直接裁掉更明确。
 * 返回同一实例 = 无需裁剪（正常步骤的末尾是用户消息或带 tool_call 的助手消息）。
 */
internal fun List<UIMessage>.withoutTrailingEmptyAssistantForRequest(): List<UIMessage> =
    if (lastOrNull()?.let { it.role == MessageRole.ASSISTANT && it.parts.isEmpty() } == true) {
        dropLast(1)
    } else {
        this
    }

// 上下文闸 B 的常量与三件执行体随批次 10 迁至 ToolOutputBudget.kt（闸 A 在 ToolOutputContextGate.kt）

// 搜索结果不参与截断的豁免清单随批次 10 迁至 ToolOutputBudget.kt（maybeTruncateToolOutput 同迁）

/**
 * 空回复补救提示：模型只输出思考、无可见正文也无工具调用时，向随后一次请求追加此提示
 * 要求补出可见回答。仅重试一次；不写入对话历史（Yuihub `8a3a37ac` 同源）。
 */
/**
 * 续写提示（裸断流）：网关/中转在没发终止标记的情况下提前关流。与 [CONTINUE_TRUNCATED_HINT]
 * 语义相同（从停处接着写、不重复、不重新开头），分开只为让日志/诊断能区分成因。
 */
internal const val CONTINUE_INCOMPLETE_HINT =
    "Your previous response ended unexpectedly in the middle (the stream was cut off before a " +
        "proper stop signal). Continue exactly from where it stopped, without repeating any text " +
        "you already produced and without restarting or adding a preamble."

/** 续写提示（撞输出上限）：模型被 max_tokens 掐断，语义同上。 */
internal const val CONTINUE_TRUNCATED_HINT =
    "Your previous response was cut off because it reached the output token limit. Continue " +
        "exactly from where it stopped, without repeating any text you already produced and " +
        "without restarting or adding a preamble."

private const val VISIBLE_ANSWER_RECOVERY_HINT =
    "Your previous response produced no visible output for the user (reasoning only). " +
        "Provide your visible answer now."

/**
 * 工具调用指纹，用于识别同一批里的**重复调用**（相同工具 + 等价参数）。
 *
 * 参数先解析再**按键名递归排序**后序列化，使键序/空白不同的等价 JSON 归一为同一指纹
 * （`JsonObject.toString()` 保留插入顺序，直接序列化会漏掉键序不同的等价调用）；
 * **toolCallId 不参与**——重复下发的两条 call 恰恰是 id 不同、内容相同
 * （实测 Gemini 系会这样下发，导致 memory_tool create 重复建记忆）。
 */
internal fun toolCallSignature(toolName: String, input: String, json: Json): String {
    val normalized = runCatching {
        canonicalize(json.parseToJsonElement(input.ifBlank { "{}" })).toString()
    }.getOrDefault(input)
    return toolName + "\u0000" + normalized
}

/** 递归排序对象键，保证等价 JSON 的序列化结果一致。 */
private fun canonicalize(element: JsonElement): JsonElement =
    when (element) {
        is JsonObject ->
            JsonObject(
                element.entries.sortedBy { it.key }.associate { it.key to canonicalize(it.value) }
            )

        is JsonArray ->
            JsonArray(element.map { canonicalize(it) })

        else -> element
    }

/** 无头 run 的策略拒绝文本（拒绝文本契约 §9.2.1：策略终态、明说勿重试）。 */
const val HEADLESS_DENIAL_REASON =
    "Not permitted in this run by its capability envelope. " +
        "Do not retry this tool; proceed without it or finish."

/**
 * 思考退化护栏的**调用内断流信号**（内部用，不当错误）。
 *
 * 为什么用异常：`Flow.collect` 没有「优雅停下」的返回通道——抛出会沿链取消上游
 * （provider 的 SSE 连接随之关闭，不再继续计费）；而它在**紧挨 collect 的内层**被捕获，
 * 因此不会走到外层失败处理：不回滚快照、不触发重试/fallback、不记成错误。
 * 内容照常保留，停止提示由步骤循环发出（[GenerationNotice.ThinkingDegenerationStopped]）。
 */
private object ThinkingDegenerationCut : Exception("thinking degeneration: stream cut by guard")

class GenerationHandler(
    private val context: Context,
    private val providerManager: ProviderManager,
    private val json: Json,
    /** 每次 provider 请求写一行用量流水（见 [UsageRecorder]） */
    private val usageRecorder: UsageRecorder,
    private val memoryFiles: MemoryFileRepository? = null,
    private val firstChunkIdleTimeoutMs: Long? = null,
    private val midStreamIdleTimeoutMs: Long? = null,
) {
    // 批次 10 拆出的翻译生成器（translateText 公开签名不变，委托过去；ChatService 调用面不动）
    private val translationGenerator = TranslationGenerator(context, providerManager, usageRecorder)
    private val extractionPrefixes = MemoryExtractionPrefixes()

    /** Reuse the post-transform request without rerunning dynamic prompt assembly. */
    suspend fun extractFromWarmPrefix(request: MemoryConsolidationRequest, instruction: String): String? {
        val conversation = request.extractionConversation ?: return null
        val config = request.settings.memoryExtraction
        if (!config.enabled || !config.reusePromptCache || config.modelId != null) return null
        val answer = conversation.currentMessages.lastOrNull() ?: return null
        val prefix = extractionPrefixes.takeEligible(conversation.id.toString(), answer, request.evidenceIds) ?: return null
        val provider = prefix.params.model.findProvider(request.settings.providers) ?: return null
        if (provider != prefix.provider) return null
        val params = prefix.params.copy(
            // Keep tool definitions and their ordering. The model produces data only.
            customBody = prefix.params.customBody + app.androidrik.common.http.CustomBody("tool_choice", kotlinx.serialization.json.JsonPrimitive("none")),
        )
        val result = usageRecorder.wrap(providerManager.getProviderByType(provider),
            UsageTag(UsageSource.MEMORY, conversation.assistantId, conversation.id)).generateText(
            providerSetting = provider,
            messages = prefix.messages + answer + UIMessage.user(instruction),
            params = params,
        )
        check(!result.message.finishIncomplete && result.message.getTools().isEmpty()) { "Memory extraction did not finish with text" }
        return result.message.toText()
    }
    /**
     * @param messages 会话**全量**消息（与 messageNodes 对齐），既是回写基线，也是发送上下文的来源
     * @param compressionWindow 压缩发送窗口的**可重算**描述（检查点 + 边界下标）；null = 无压缩，
     *   直接发送 [messages]。**刻意传描述而非冻结列表**：生成循环里 [messages] 会因工具调用增长，
     *   冻结列表会让模型看不到刚执行的工具结果 → 重复调用（见 [Conversation.CompressionWindow]）。
     *   仅用于构建发给 provider 的上下文——**不可**作为回写基线（否则合成消息会被持久化，
     *   且与 messageNodes 索引错位）
     */
    fun generateText(
        settings: Settings,
        model: Model,
        messages: List<UIMessage>,
        compressionWindow: Conversation.CompressionWindow? = null,
        /**
         * 中途自动压缩（上游 `bcc649abc`；本仓落点）。一批工具**全部回填之后**调用，返回
         * [MidTurnCompressionOutcome.Compressed] 时本类新开一条 assistant 回复继续下一步。
         *
         * 为什么是回调而不是在本类里做压缩：压缩要读会话内存态、写 compression_checkpoint 表、
         * 发一次独立模型请求——全是 ChatService/provider 侧的知识；本类只负责**时机**（工具批之后）
         * 与**判据输入**（本批 live messages + 上下文占用）。做不做、怎么做交给调用方。
         *
         * 线程：回调在生成流的**生产协程**里执行（本 flow 已 `flowOn(Dispatchers.IO)`），
         * 因此压缩的网络/DB 工作天然不在主线程——这正是上游把压缩放「生成任务内部」的收益。
         *
         * 默认 null：无头 run 与「重新生成」路径不启用（语义见 `ChatService.handleMessageComplete`）。
         */
        midTurnCompress: (suspend (MidTurnCompressionRequest) -> MidTurnCompressionOutcome)? = null,
        /**
         * 中途压缩成功后重新取压缩窗口（检查点边界已变）。仅在上面回调返回 Compressed 后调用；
         * 返回 null 时保留旧窗口（宁可多发一段原文，也不要拿错边界把检查点之后的内容再丢掉）。
         */
        refreshCompressionWindow: (() -> Conversation.CompressionWindow?)? = null,
        /**
         * **输入超窗反应式兜底**（design-context-boundaries-and-overflow-recovery §3.1，
         * OpenHands agent.py 溢出分支同源）：provider 报「上下文长度超限」类错误且本步**零增量**
         * （请求被拒在生成之前）时，压缩一次历史再重发**同一步**（同模型同窗口）。
         *
         * 契约：返回 true = 检查点已落盘，本类刷新压缩窗口后 `continue` 重试当前步
         * （`stepsExecuted++` 只在成功后执行，失败步不进步数徽标）；返回 false / 抛异常 ⇒
         * 原错误照常重抛（重试 → 整轮 fallback → 最终报错，行为与未启用时逐位一致）。
         * 一次生成内最多恢复一次（runLoop 内一次性旗标，镜像 `visibleAnswerRecovered` 模式）；
         * 做不做压缩（开关 / 保护区 / 预算核对 / 立即落盘）全在回调，本类只管分类、时机与重试。
         *
         * 默认 null：无头 run 与「重新生成」路径不启用（语义同 `midTurnCompress`）。
         */
        contextOverflowRecover: (suspend (ContextOverflowRecoveryRequest) -> Boolean)? = null,
        inputTransformers: List<InputMessageTransformer> = emptyList(),
        outputTransformers: List<OutputMessageTransformer> = emptyList(),
        assistant: Assistant,
        memories: List<AssistantMemory>? = null,
        /**
         * 会话级「不使用记忆」（隐身对话，见 `docs/design/design-memory-discipline.md` §4.4）：
         * 为真时**不注入记忆块**、且工具装配侧**不装配记忆工具**（两者是同一件事的两半）。
         * 由 ChatService 从 `Conversation.memoryDisabled` 传入；无头 run 恒为 false。
         */
        memoryDisabled: Boolean = false,
        /**
         * **L1 冻结的锚点 id 集合**（`docs/design/design-memory-injection-tiering.md` §5）：
         * 非 null 时只渲染这些锚点（文本仍按 [memories] 实时取）。由 ChatService 从
         * `Conversation.frozenAnchorIds` 传入 —— **本类刻意不去读会话**（它拿不到
         * Conversation，也不该为此长出第二个装配真相源）。
         *
         * 传 null = 未冻结 ⇒ 实时渲染，与改动前逐字节一致。
         */
        frozenAnchorIds: Set<String>? = null,
        frozenFileAnchorIds: Set<String>? = null,
        tools: List<Tool> = emptyList(),
        maxSteps: Int = 256,
        /**
         * 工具调用失控护栏。由调用方（ChatService）从**会话**上取，使状态跨「审批续跑」累积——
         * 见 [ToolCallLoopGuard] 类注释里真机实测的原因。默认值只服务于单测等场景。
         */
        loopGuard: ToolCallLoopGuard = ToolCallLoopGuard(),
        /**
         * **规则提醒引擎**（护栏家族，见 [RuleEngine]）：连续多次探索类工具调用且零落地时，
         * 在对话尾部注入一段自查提醒。取会话上的实例使效果窗口跨「审批续跑」累积——
         * 挂载理由与 [loopGuard] 完全同款。默认值只服务单测等场景。
         */
        ruleEngine: RuleEngine = RuleEngine(),
        /**
         * **思考退化护栏**（护栏家族第四员，见 [ThinkingDegenerationGuard]）。默认**开启**——
         * 堵的是前三员的前提都落空时的形态：零工具调用的退化（纯思考空转 / 复述上一步 /
         * 单次调用内逐字重复）。挂载理由与 [loopGuard] 同款（挂会话、跨审批续跑累积、
         * 新一轮重置）；调用内断流由本类在流消费处执行。
         */
        thinkingGuard: ThinkingDegenerationGuard = ThinkingDegenerationGuard(),
        /** 前缀分叉诊断的会话键（聊天路径传 conversationId；工具循环每一步都会记录） */
        debugKey: String? = null,
        /**
         * 请求级会话语义 id（聊天路径传 conversationId）。
         *
         * 对齐上游 #2186：Responses 协议提供商把它当 `prompt_cache_key` / `X-Session-ID`，
         * 账号类提供商（ChatGPT `session-id`、Grok `x-grok-conv-id`）也用它命中服务端提示缓存。
         * 无头 run（SubagentRunner 等）传 null ⇒ 与改动前逐字节一致。
         */
        sessionId: String? = null,
        /**
         * workspace（rootfs）工具的**单轮总预算**。挂载理由与 [loopGuard] 同款（跨审批累积、
         * 新一轮重置），堵的是 LoopGuard 防不住的形态——每步换参数的 workspace 调用。
         * 见 [WorkspaceTurnBudget] 类注释。默认值只服务于单测等场景。
         */
        workspaceBudget: WorkspaceTurnBudget = WorkspaceTurnBudget(),
        /**
         * Phone Use 的**单轮步数上限**。与 [workspaceBudget] 同款：挂在 session 上跨审批
         * 累积、新一轮重置；超限的调用结果照常回填后优雅停止本轮。
         * 见 [PhoneUseTurnBudget] 类注释。默认值只服务于单测等场景。
         */
        phoneUseBudget: PhoneUseTurnBudget = PhoneUseTurnBudget(),
        /**
         * **goal 连跑运行态**（design-minechat-round2-adoption.md 批次 1，见 [GoalRunController]）。
         * 挂会话、跨审批续跑累积（与 [loopGuard] 等护栏同款）；模型自然宣告结束（无工具调用）
         * 且目标仍在进行时，在**唯一自然出口**注入合成续跑消息自动连跑，达轮次上限发
         * [GenerationNotice.GoalRoundLimitReached] 后停止（留用户接管）。默认 null = 不启用
         * （无头 run / 重生成路径与既有单测行为逐位不变）。
         */
        goalRun: GoalRunController? = null,
        /**
         * 无头 run 的**自动拒绝**：`needsApproval=true` 的工具不进入「等用户」状态，
         * 而是直接置为策略拒绝（文本经既有 Denied 通路回给模型，见 §9.2.1）。
         * 配合 [denialGuard] 使用（聊天路径两个都走默认值，行为不变）。
         */
        autoDenyApproval: Boolean = false,
        /**
         * Phone Use 回合授权：本轮已经批准过，同一回合跨审批续跑时不再弹卡。
         * 只对 `phone_use` 生效；其他工具的审批不受影响。
         */
        phoneUseApprovedForTurn: Boolean = false,
        /**
         * 本轮某个 `phone_use` 调用刚被置为 Pending 时回调（toolCallId）。
         * ChatService 用它启动 60s 审批超时；已有的 Pending 不会重复回调。
         */
        onPhoneUseApprovalPending: ((String) -> Unit)? = null,
        /** 重复拒绝护栏（仅无头 run 传入；见 [DenialGuard] 类注释的覆盖盲区说明）。 */
        denialGuard: DenialGuard? = null,
        /**
         * 上下文预算守卫（见 [ContextBudgetGuard]）。
         *
         * 契约（design-tool-context-gate §6，修订自原「仅无头 run 传入」）：
         * 自动压缩 + `contextMessageLimit` 仍是第一道线（轮间起作用）；本守卫管的是
         * 工具循环**内部**的增长——每个工具执行前 evaluate，剩余余量 <4K 判
         * [GenerationNotice.ContextBudgetExhausted] 优雅停止。聊天路径现在也传入。
         */
        contextGuard: ContextBudgetGuard? = null,
        processingStatus: MutableStateFlow<String?> = MutableStateFlow(null),
        conversationSystemPrompt: String? = null,
        permissionMode: SessionPermissionMode = SessionPermissionMode.GUARDED,
        conversationModeInjectionIds: Set<Uuid> = emptySet(),
        conversationLorebookIds: Set<Uuid> = emptySet(),
        workspaceCwd: String? = null,
        /**
         * 收尾闸门配置（`docs/design/design-deliverable-gate.md` §三）。null = 不挂闸
         * （默认——**普通聊天路径恒为 null**，行为逐位不变）。只在工具循环的「空工具分支」
         * 自然出口生效；判定与打回语义见 [evaluateLoopGate]。由有明确任务的调用方显式传入
         * （定时任务 run / 子代理 run），本类不做任何场景反查。
         */
        loopGate: LoopGateConfig? = null,
        /**
         * 首轮的「续写/补救提示」（只进本请求的系统提示、不写入对话历史）。
         * 手动「继续生成」用它把被截断的消息接着写下去（见 [CONTINUE_INCOMPLETE_HINT]）。
         */
        initialRecoveryHint: String? = null,
        /**
         * 每次工具结果回填后的**取消安全落点**（见 `commitToolResult`）。
         *
         * 为什么不是「把 emit 包进 `NonCancellable`」就够了：发射要经过 `flow`/`flowOn`，
         * 而生成协程被取消时这条链路必然断（`flow {}` 里加 `NonCancellable` 会直接抛
         * Flow invariant，`channelFlow` 的缓冲值也不会再被已取消的 collector 取走）。
         * 回调是**同步调用**，与 `messages = applyToolOutput(...)` 在同一段不可挂起代码里，
         * 因此取消请求无法把它撕开 ⇒ 调用方（`ChatService`）能在取消/停止后拿到最后一份
         * 已完成结果，补进会话内存态再落库。
         *
         * 默认 null：无头 run（`SubagentRunner`）自己维护 `currentMessages`，无需此落点。
         */
        onMessagesCommitted: ((List<UIMessage>) -> Unit)? = null,
        /** 取消时直接交付最新流式快照，不依赖已取消的 Flow；调用方应在停止落库前合并。 */
        onStreamInterrupted: ((List<UIMessage>) -> Unit)? = null,
        consumeStepNotices: (suspend (List<UIMessage>) -> List<UIMessage>)? = null,
        /**
         * 轮中引导消费钩子：在安全步骤边界（一批工具执行完毕且无待审批后，或文本回复自然结束前）调用。
         * 有待引导消息时，调用方将其落为正式 USER 消息并追加到入参列表尾部返回；无待引导消息时原样返回入参。
         * 默认 null：无头 run、重生成与群聊不启用。
         */
        consumeMidTurnSteering: (suspend (List<UIMessage>) -> List<UIMessage>)? = null,
        /**
         * 用量流水的归属标记（来源 / 助手 / 会话）。
         *
         * 本类是所有 provider 请求的唯一出口（聊天 / 子代理 / 记忆整理都经由它），因此流水在这里
         * 统一记录：每次 `generateText` / `streamText`（含重试的每一次尝试）各记一行。
         * 聊天主流程用默认值；标题、翻译等由调用方传自己的 [UsageSource]。
         */
        usageTag: UsageTag = UsageTag(UsageSource.CHAT),
        memoryToolBinding: String? = null,
        /** True 时已落位的流式助手消息后续增量仅发射单条 `isDelta = true` 快照，由调用方按 id 合并。 */
        emitIncrementalUpdates: Boolean = false,
        /** 每次底层提供商请求结束（含重试与备用模型尝试）时的真实请求与用量观察回调。 */
        onProviderRequestFinished: ((TokenUsage?) -> Unit)? = null,
        requestObserver: ProviderRequestObserver? = null,
        worldBookTimingSession: WorldBookTimingSession? = null,
        sharedMemory: SharedMemorySession? = null,
        /** 快速模型自动审批器（null 或设置未开启/非 GUARDED 档时不触发，零行为变化；上游 4da52bd79） */
        toolApprovalReviewer: ToolApprovalReviewer? = null,
        onToolBatchStarted: (suspend () -> Unit)? = null,
    ): Flow<GenerationChunk> = flow {
        val phoneUseDisplay = if (tools.any { it.name == PHONE_USE_TOOL_NAME }) {
            phoneUseBudget.pinDisplay(settings.displaySetting.phoneUseTargetMode)
        } else null
        val provider = model.findProvider(settings.providers) ?: error("Provider not found")
        val providerImpl = usageRecorder.wrap(providerManager.getProviderByType(provider), usageTag, onProviderRequestFinished, requestObserver)

        // 跨 provider 轻量降级（fallback 模型链）：主模型整体不可用时切备用模型重跑整轮。
        // 仅限"零输出失败"（重试耗尽后仍无可见内容）——半截输出（GenerationPartialFailureException）
        // 保留草稿不 fallback（#1812 约束，避免丢已计费内容）；取消不 fallback。
        // 备用模型优先级：助手设置 > 全局默认（与主模型 chatModelId 的两级模式一致）
        // 优先级：助手级 > 全局级。助手级 ID 悬空（模型被删/重建导致 ID 失效）时
        // 回退到全局级——否则悬空的助手引用会遮蔽有效的全局配置（用户实测踩坑）。
        val groupTurnParameters = assistant.groupChatContext?.parameters
        val assistantFallbackModel = if (groupTurnParameters != null) groupTurnParameters.fallbackModelId?.let { settings.findModelById(it) }
            else assistant.fallbackChatModelId?.let { settings.findModelById(it) }
        if (assistant.fallbackChatModelId != null && assistantFallbackModel == null) {
            Log.w(TAG, "assistant fallback model ${assistant.fallbackChatModelId} not found, trying global fallback")
        }
        val fallbackModel = (if (groupTurnParameters != null) assistantFallbackModel else (assistantFallbackModel
            ?: settings.fallbackChatModelId?.let { settings.findModelById(it) }))
            ?.let { if (assistant.groupChatContext != null) it.copy(tools = emptySet()) else it.forChatRequest(assistant, settings) }
        if (fallbackModel == null &&
            (assistant.fallbackChatModelId != null || settings.fallbackChatModelId != null)
        ) {
            // 助手级与全局级都解析失败：fallback 不生效，必须可见
            Log.w(TAG, "fallback model not found in providers, fallback disabled")
        }
        val fallbackProvider = fallbackModel?.findProvider(settings.providers)
        val fallbackProviderImpl = fallbackProvider?.let {
            usageRecorder.wrap(providerManager.getProviderByType(it), usageTag, onProviderRequestFinished, requestObserver)
        }

        var committedNoticeMessages: List<UIMessage>? = null
        val loopConfig = GenerationLoopConfig(
            settings = settings,
            primaryProvider = provider,
            compressionWindow = compressionWindow,
            midTurnCompress = midTurnCompress,
            refreshCompressionWindow = refreshCompressionWindow,
            contextOverflowRecover = contextOverflowRecover,
            inputTransformers = inputTransformers,
            outputTransformers = outputTransformers,
            assistant = assistant,
            memories = memories,
            memoryDisabled = memoryDisabled,
            frozenAnchorIds = frozenAnchorIds,
            frozenFileAnchorIds = frozenFileAnchorIds,
            tools = tools,
            maxSteps = maxSteps,
            loopGuard = loopGuard,
            ruleEngine = ruleEngine,
            thinkingGuard = thinkingGuard,
            debugKey = debugKey,
            sessionId = sessionId,
            workspaceBudget = workspaceBudget,
            phoneUseBudget = phoneUseBudget,
            goalRun = goalRun,
            autoDenyApproval = autoDenyApproval,
            phoneUseApprovedForTurn = phoneUseApprovedForTurn,
            onPhoneUseApprovalPending = onPhoneUseApprovalPending,
            denialGuard = denialGuard,
            contextGuard = contextGuard,
            processingStatus = processingStatus,
            conversationSystemPrompt = conversationSystemPrompt,
            permissionMode = permissionMode,
            conversationModeInjectionIds = conversationModeInjectionIds,
            conversationLorebookIds = conversationLorebookIds,
            workspaceCwd = workspaceCwd,
            loopGate = loopGate,
            initialRecoveryHint = initialRecoveryHint,
            onMessagesCommitted = onMessagesCommitted,
            onToolBatchStarted = onToolBatchStarted,
            onStreamInterrupted = onStreamInterrupted,
            consumeStepNotices = consumeStepNotices,
            consumeMidTurnSteering = consumeMidTurnSteering,
            memoryToolBinding = memoryToolBinding,
            emitIncrementalUpdates = emitIncrementalUpdates,
            worldBookTimingSession = worldBookTimingSession,
            sharedMemory = sharedMemory,
            toolApprovalReviewer = toolApprovalReviewer,
            phoneUseDisplay = phoneUseDisplay,
            fallbackModel = fallbackModel,
        )

        // 主模型整轮失败（重试耗尽、非半截、非取消）时切 fallback 模型重跑整轮。
        // 半截输出（GenerationPartialFailureException）保留草稿不 fallback——#1812 约束。
        try {
            GenerationLoopRunner(
                config = loopConfig,
                targetModel = model,
                targetProvider = provider,
                targetProviderImpl = providerImpl,
                collector = this,
                initialMessages = committedNoticeMessages ?: messages,
                onCommittedNoticeMessages = { committedNoticeMessages = it },
            ).run()
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            if (e is GenerationPartialFailureException) throw e
            if (e is SharedMemoryChanged) throw e
            if (e.isAmbiguousGenerationTimeout()) throw e
            if (fallbackModel != null && fallbackProviderImpl != null) {
                val lockedProvider = assistant.groupChatContext?.providerLockId
                require(lockedProvider == null || settings.providers.any { it.id == lockedProvider && it.models.any { candidate -> candidate.id == fallbackModel.id } }) {
                    "该群成员的历史只能在原订阅提供商内继续，备用模型不属于该提供商"
                }
                Log.w(TAG, "primary model failed, fallback to ${fallbackModel.id}: ${e.message}")
                GenerationLoopRunner(
                    config = loopConfig,
                    targetModel = fallbackModel,
                    // Native search and function support can differ between the two models.
                    tools = if (assistant.pureRequest) {
                        pureToolSegments(settings, assistant, fallbackModel).flatMap { it.tools }
                    } else tools,
                    targetProvider = fallbackProvider,
                    targetProviderImpl = fallbackProviderImpl,
                    collector = this,
                    initialMessages = committedNoticeMessages ?: messages,
                    onCommittedNoticeMessages = { committedNoticeMessages = it },
                ).run()
            } else {
                throw e
            }
        }
    }.flowOn(Dispatchers.IO)

    private class GenerationLoopConfig(
        val settings: Settings,
        val primaryProvider: ProviderSetting,
        val compressionWindow: Conversation.CompressionWindow?,
        val midTurnCompress: (suspend (MidTurnCompressionRequest) -> MidTurnCompressionOutcome)?,
        val refreshCompressionWindow: (() -> Conversation.CompressionWindow?)?,
        val contextOverflowRecover: (suspend (ContextOverflowRecoveryRequest) -> Boolean)?,
        val inputTransformers: List<InputMessageTransformer>,
        val outputTransformers: List<OutputMessageTransformer>,
        val assistant: Assistant,
        val memories: List<AssistantMemory>?,
        val memoryDisabled: Boolean,
        val frozenAnchorIds: Set<String>?,
        val frozenFileAnchorIds: Set<String>?,
        val tools: List<Tool>,
        val maxSteps: Int,
        val loopGuard: ToolCallLoopGuard,
        val ruleEngine: RuleEngine,
        val thinkingGuard: ThinkingDegenerationGuard,
        val debugKey: String?,
        val sessionId: String?,
        val workspaceBudget: WorkspaceTurnBudget,
        val phoneUseBudget: PhoneUseTurnBudget,
        val goalRun: GoalRunController?,
        val autoDenyApproval: Boolean,
        val phoneUseApprovedForTurn: Boolean,
        val onPhoneUseApprovalPending: ((String) -> Unit)?,
        val denialGuard: DenialGuard?,
        val contextGuard: ContextBudgetGuard?,
        val processingStatus: MutableStateFlow<String?>,
        val conversationSystemPrompt: String?,
        val permissionMode: SessionPermissionMode,
        val conversationModeInjectionIds: Set<Uuid>,
        val conversationLorebookIds: Set<Uuid>,
        val workspaceCwd: String?,
        val loopGate: LoopGateConfig?,
        val initialRecoveryHint: String?,
        val onMessagesCommitted: ((List<UIMessage>) -> Unit)?,
        val onToolBatchStarted: (suspend () -> Unit)?,
        val onStreamInterrupted: ((List<UIMessage>) -> Unit)?,
        val consumeStepNotices: (suspend (List<UIMessage>) -> List<UIMessage>)?,
        val consumeMidTurnSteering: (suspend (List<UIMessage>) -> List<UIMessage>)?,
        val memoryToolBinding: String?,
        val emitIncrementalUpdates: Boolean,
        val worldBookTimingSession: WorldBookTimingSession?,
        val sharedMemory: SharedMemorySession?,
        val toolApprovalReviewer: ToolApprovalReviewer?,
        val phoneUseDisplay: PhoneUseDisplayTarget?,
        val fallbackModel: Model?,
    )

    private enum class ModelStepOutcome { COMPLETED, RETRY_STEP, HARD_STOPPED }
    private enum class NoToolOutcome { BREAK, CONTINUE }

    private inner class GenerationLoopRunner(
        private val config: GenerationLoopConfig,
        private val targetModel: Model,
        private val targetProvider: ProviderSetting,
        private val targetProviderImpl: Provider<ProviderSetting>,
        private val collector: FlowCollector<GenerationChunk>,
        initialMessages: List<UIMessage>,
        private val onCommittedNoticeMessages: (List<UIMessage>) -> Unit,
        private val tools: List<Tool> = config.tools,
    ) {
        private var messages: List<UIMessage> = initialMessages
        private val memoryBinding = config.memoryToolBinding ?: config.assistant.memoryContext(config.memoryDisabled)
        // An approval may resume after every grant was revoked. It is still the same reply.
        private val continuingSharedReply = messages.lastOrNull()?.let {
            it.role == MessageRole.ASSISTANT && it.sharedMemoryUsed
        } == true

        private fun sawSharedMemory() = continuingSharedReply || config.sharedMemory?.used == true

        // 本轮的工具调用失控护栏：**由调用方传入**（挂在会话上），跨「审批续跑」累积。
        // 这里刻意不新建实例——真机实测每次批准都会重新进入 runLoop（step #0 重来），
        // 自建实例每次都被重置，护栏对审批类工具等于失效。
        // 护栏停止提示（三个来源共用、先到先得）：同签名循环 / workspace 预算耗尽 /
        // 重复拒绝达阈值。设一次，本批结果回填后停本轮（优雅停止）。
        private var stopNotice: GenerationNotice? = null
        private var stepsExecuted = 0
        // 发送窗口：中途压缩成功后检查点边界会变（见 [refreshCompressionWindow]），
        // 故本步用的窗口是可变值；未压缩时与入参逐位相同。
        private var window: Conversation.CompressionWindow? = config.compressionWindow

        // 上下文预算的固定开销（system 正文 + 工具 schema）：每轮不变量，故只算一次。
        // 有 usage 锚点时它会被忽略（锚点已包含这些），只在第一步无锚点时才起作用。
        // 用 `tools` 而不是循环内的 `toolsInternal`：后者就是 `buildList { addAll(tools) }`。
        private val overheadTokens = if (config.contextGuard == null) {
            0
        } else {
            runCatching {
                val providerType = targetModel.findProvider(config.settings.providers, checkOverwrite = false)
                estimateTokens(config.assistant.systemPrompt) +
                    ToolSchemaSize.estimate(tools, providerType, json)
            }.getOrDefault(0)
        }

        // 空回复补救（Yuihub `8a3a37ac` 同源）：多步操作后模型可能只输出思考、
        // 无可见正文也无工具调用——直接结束会让用户看到「思考完就不回复」。
        // 只重试一次；恢复提示只作用于下一次请求的系统提示，不写入对话历史。
        private var visibleAnswerRecovered = false
        private var pendingRecoveryHint: String? = config.initialRecoveryHint
        private var autoContinuations = 0
        // 输入超窗恢复（§3.1）：一次生成内最多试一次——恢复后再撞窗说明保护区自身
        // 就装不下，再压也是白烧摘要 token，交给超窗工具结果撤回 / fallback / 最终报错。
        private var overflowRecoveryTried = false
        // 超窗撤回最大工具结果（NMoi 11-17 轮，与反应式压缩互补）：
        // 请求面投影表（toolCallId → 极简句柄桩），DB/UI 原始消息不动。
        private val overflowEvictions = linkedMapOf<String, String>()
        private var overflowEvictionCount = 0

        // 计划提醒（`plan_missing`）的两个输入，**每轮只算一次**：
        // ①本轮开始时分支里是否已有「仍在进行」的计划 —— 全完成的旧清单不算，否则同一会话里
        //   开新任务永远会被上一轮做完的清单压住；②计划工具是否可用 —— 不可用时绝不能叫模型
        //   去调一个不存在的工具（那只会白制造一次失败调用）。
        // 中途新建的计划由 `planWrittenThisTurn` 捕获，不必重扫消息。
        private val planAtTurnStart = latestTodoPlan(messages).hasUnfinishedItems()
        // "计划工具可用"要**两层都成立**：①助手启用了 `todo_write`；②**模型真的收得到工具** ——
        // 请求体里 `tools` 的发送条件正是 `model.abilities.contains(TOOL)`（ChatCompletionsAPI:526）。
        // 只查 ① 会在"模型不支持工具"时叫模型去调一个它根本看不到的工具：
        // 真机假上游复现时踩到的就是这个 —— 临时 mock 模型没有 TOOL 能力、请求里一个 tools 都没有，
        // 提醒却照样发了（**这道闸门要防的正是这件事**，只是我原先只看了助手那一侧）。
        private val planToolAvailable = tools.any { it.name == TODO_TOOL_NAME } &&
            targetModel.abilities.contains(ModelAbility.TOOL)
        private var planWrittenThisTurn = false

        private val toolExecutor = GenerationToolExecutor(
            context = context,
            json = json,
            settings = config.settings,
            targetModel = targetModel,
            pureHistoryLimit = config.assistant.contextMessageLimit.takeIf { config.assistant.pureRequest },
            memoryBinding = memoryBinding,
            sharedMemory = config.sharedMemory,
            phoneUseDisplay = config.phoneUseDisplay,
            ruleEngine = config.ruleEngine,
            loopGuard = config.loopGuard,
            denialGuard = config.denialGuard,
            contextGuard = config.contextGuard,
            overheadTokens = overheadTokens,
            workspaceBudget = config.workspaceBudget,
            phoneUseBudget = config.phoneUseBudget,
            onMessagesCommitted = config.onMessagesCommitted,
        ) { committed ->
            collector.emit(
                GenerationChunk.Messages(
                    committed.streamOutputTransforms(
                        transformers = config.outputTransformers,
                        context = context,
                        model = targetModel,
                        assistant = config.assistant,
                        settings = config.settings
                    )
                )
            )
        }

        private val deepSeekEndpoint = targetProvider.isDeepSeekEndpoint
        private val withdrawDeepSeekStreamRefusal = targetProvider.withdrawDeepSeekStreamRefusal

        // 已通过全量包建过节点/候选的助手消息 id；后续可合并增量对这些 id 仅发单条 delta。
        private val emittedAssistantIds = mutableSetOf<Uuid>()

        suspend fun run() {
            val maxSteps = config.maxSteps
            val ruleEngine = config.ruleEngine
            val workspaceBudget = config.workspaceBudget
            for (stepIndex in 0 until maxSteps) {
                // 续跑分支（else）不经过 resolveApprovalsAndExecutableTools，关闭开关/切档后遗留的
                // AutoApproved 必须先在这里撤回 Pending，否则会被当作已放行工具直接执行。
                revertStaleAutoApprovalsIfNeeded()
                Log.i(TAG, "streamText: start step #$stepIndex (${targetModel.id})")

                val toolsInternal = buildList {
                    Log.i(TAG, "generateInternal: build tools(${config.assistant})")
                    // 工具集（含记忆工具）已由 ChatToolFactory 装配后经 tools 传入。
                    // 早前记忆工具在此处内层叠加，是第二个装配点；集中到 factory 后此处只透传。
                    addAll(tools)
                }

                // A reverted automatic grant can be the only pending call. Route it through
                // the existing approval gate even when no other call is ready for execution.
                val pendingTools = messages.lastOrNull()?.getTools()?.filter {
                    it.isPending || it.canResumeExecution
                } ?: emptyList()

                val toolsToProcess: List<UIMessagePart.Tool>

                // Only between completed tool batches, never before approved tools or across an approval/guard stop.
                if (pendingTools.isEmpty() && messages.none { m -> m.getTools().any { it.isPending } }) {
                    consumeStepNoticesIfNeeded()
                }
                // Skip generation while the previous batch is awaiting user interaction.
                if (pendingTools.isEmpty()) {
                    // 规则提醒：**每一步拼装前**求值 ⇒ 作用于下一步（本仓工具循环每步重拼提示词）。
                    // 刻意放在 `if` 内：`reminder()` 有副作用（标记已提醒），算了不发等于白丢一次提醒。
                    // 三个输入都是显式传参：预算比例取自会话上的 WorkspaceTurnBudget（撞上限前的那次
                    // 提醒）、计划状态取自本轮开始时的分支 + 本轮的 todo_write、工具可用性取自工具表。
                    val ruleReminder = ruleEngine.reminder(
                        RuleSnapshot(
                            budgetRatio = workspaceBudget.usageRatio(),
                            hasActivePlan = planAtTurnStart || planWrittenThisTurn,
                            planToolAvailable = planToolAvailable,
                        ),
                    )
                    when (runModelStep(stepIndex, toolsInternal, ruleReminder)) {
                        ModelStepOutcome.HARD_STOPPED -> return
                        ModelStepOutcome.RETRY_STEP -> continue
                        ModelStepOutcome.COMPLETED -> Unit
                    }
                    // Do not parse DSML, schedule tools, or auto-continue after a safety refusal.
                    // When stream withdrawal is enabled, the step has also rolled back to its pre-step state.
                    if (deepSeekEndpoint && isContentFilterTruncation(messages.last().finishReason)) break
                    finalizeModelOutput(toolsInternal)

                    // 本步已完整发起并收完一次 LLM 请求（置于各 break 之前防 off-by-one；
                    // 审批恢复的迭代走 else 分支、不发请求，不计）
                    stepsExecuted++

                    val unexecutedTools = messages.last().getTools().filter { !it.isExecuted }
                    if (unexecutedTools.isEmpty()) {
                        when (handleNoToolCalls(stepIndex)) {
                            NoToolOutcome.BREAK -> break
                            NoToolOutcome.CONTINUE -> continue
                        }
                    }

                    toolsToProcess = resolveApprovalsAndExecutableTools(unexecutedTools, toolsInternal)
                } else {
                    // Resuming after user interaction: 执行**所有尚未执行**的调用（含 Auto）。
                    // 不能筛 `canResumeExecution`——`Auto → false`，同批里只要还有一条待审批的调用，
                    // 自动调用就会被整批漏掉（bug）。
                    Log.i(TAG, "generateText: resuming with ${pendingTools.size} resumable tools")
                    toolsToProcess = toolsToExecute(messages.last().getTools())
                }

                if (handleUnauthorizedGroupToolsIfNeeded(toolsToProcess)) {
                    break
                }
                // An execution may have side effects even if its result never reaches the stream.
                config.onToolBatchStarted?.invoke()
                val batch = toolExecutor.executeBatch(
                    messages = messages,
                    toolsInternal = toolsInternal,
                    toolsToProcess = toolsToProcess,
                    window = window,
                    overflowEvictions = overflowEvictions,
                    stopNotice = stopNotice,
                    planWrittenThisTurn = planWrittenThisTurn,
                )
                messages = batch.messages
                stopNotice = batch.stopNotice
                planWrittenThisTurn = batch.planWrittenThisTurn
                val endTurnAfterTools = batch.endTurnAfterTools

                if (!batch.hasResults) {
                    // No results to add (all tools were pending)
                    break
                }

                // 注：本批结果已在上面的执行段**逐个**回填并 emit（取消时已完成的不会丢），
                // 这里不再做整批回填。

                // 护栏命中（同签名循环 或 workspace 预算耗尽）：结果已全部回填（协议要求每个
                // toolCallId 都有结果，不能半途丢），现在提前结束本轮。**走正常结束路径**而非抛
                // 异常——抛异常会让本轮已生成内容只停留在内存（onSuccess 才落库），把护栏的
                // 「防失控」变成「丢内容」。
                stopNotice?.let { stopped ->
                    collector.emit(GenerationChunk.Notice(stopped))
                    break
                }

                // 仍有待审批的调用：本轮里不需要审批的调用已经执行完并回填，现在结束等用户批准。
                // （审批阶段不能提前 break——那正是「同批自动调用被跳过」的 bug。）
                if (messages.last().getTools().any { it.isPending }) {
                    Log.i(TAG, "generateText: waiting for tool approval")
                    break
                }
                // A successful wait releases this generation normally; completed task events resume later.
                if (endTurnAfterTools) break

                maybeRunMidTurnCompression(stepIndex)

                // 轮中引导（工具步之后）：所有工具结果已回填且无待审批，消费待引导消息落为正式 USER 节点，
                // 下一步基于该用户指导继续生成，不打断已完成工作。
                if (stepIndex < maxSteps - 1) {
                    tryConsumeMidTurnSteering()
                }
            }

            // 轮级步数（上游 660b5d65f 面）：落在最后一条 assistant 消息上，>1 时统计行显示徽标。
            // 审批恢复是新一次 runLoop ⇒ 各自计数；取消中途不落。
            if (stepsExecuted > 1) {
                val lastMessage = messages.lastOrNull()
                if (lastMessage?.role == MessageRole.ASSISTANT) {
                    messages = messages.dropLast(1) + lastMessage.copy(stepCount = stepsExecuted)
                    collector.emit(GenerationChunk.Messages(messages))
                }
            }
        }

        private suspend fun consumeStepNoticesIfNeeded() {
            config.consumeStepNotices?.let { consume ->
                val updated = consume(messages)
                if (updated != messages) {
                    messages = updated
                    onCommittedNoticeMessages(updated)
                    config.onMessagesCommitted?.invoke(messages)
                    collector.emit(GenerationChunk.Messages(messages))
                }
            }
        }

        private suspend fun runModelStep(
            stepIndex: Int,
            toolsInternal: List<Tool>,
            ruleReminder: String?,
        ): ModelStepOutcome {
            val thinkingGuard = config.thinkingGuard
            // 零增量判据（§3.1 恢复前置条件）：本步请求是否产生过文本/推理/工具调用增量。
            // 回调的 coalescible 恰好只在增量类 chunk 时为真（Usage 也标 true，但超窗 400
            // 是「无任何 chunk 直接抛错」的形态，实际不可达）；流中途失败时增量已到达 ⇒
            // 有过部分输出（回滚后重试再失败也不恢复，宁可保守）。每步重置。
            var sawRequestDelta = false
            return try {
                generateInternal(
                    assistant = config.assistant,
                    settings = config.settings,
                    messages = messages,
                    compressionWindow = window,
                    recoveryHint = pendingRecoveryHint,
                    ruleReminder = ruleReminder,
                    memoryDisabled = config.memoryDisabled,
                    memoryToolBinding = memoryBinding,
                    sharedMemory = config.sharedMemory,
                    worldBookTimingSession = config.worldBookTimingSession,
                    frozenAnchorIds = config.frozenAnchorIds,
                    frozenFileAnchorIds = config.frozenFileAnchorIds,
                    debugKey = config.debugKey,
                    sessionId = config.sessionId,
                    onStreamInterrupted = ::handleStreamInterrupted,
                    onUpdateMessages = { rawUpdated, coalescible ->
                        if (coalescible) sawRequestDelta = true
                        handleStreamUpdate(rawUpdated, coalescible, toolsInternal)
                    },
                    transformers = config.inputTransformers,
                    model = targetModel,
                    providerImpl = targetProviderImpl,
                    provider = targetProvider,
                    tools = toolsInternal,
                    memories = config.memories ?: emptyList(),
                    stream = config.assistant.streamOutput,
                    processingStatus = config.processingStatus,
                    degenerationGuard = thinkingGuard,
                    conversationSystemPrompt = config.conversationSystemPrompt,
                    permissionMode = config.permissionMode,
                    conversationModeInjectionIds = config.conversationModeInjectionIds,
                    conversationLorebookIds = config.conversationLorebookIds,
                    workspaceCwd = config.workspaceCwd,
                    overflowEvictions = overflowEvictions,
                    // 有 fallback 时压缩主模型重试预算（最多 2 次），快速切备用模型——
                    // 否则连接类故障会先等完整个延迟序列（默认可达 100s+）才降级
                    retryBudgetOverride = if (config.fallbackModel != null) 2 else null,
                )
                ModelStepOutcome.COMPLETED
            } catch (e: ContextGateHardStop) {
                // 上下文闸 B 硬限：卸载后仍 ≥90%。此异常发生在**请求发出之前**（装配期），
                // 不会进重试/fallback；本轮已生成内容都已在前面 emit，直接发停止提示收束。
                // 不走 stopNotice 变量：executedTools 为空会先 break、丢通知（见循环尾注释）。
                Log.w(
                    TAG,
                    "generateText: context gate hard stop (${e.usedTokens}/${e.windowTokens} tokens), stopping turn"
                )
                collector.emit(
                    GenerationChunk.Notice(
                        GenerationNotice.ContextBudgetExhausted(
                            usedTokens = e.usedTokens,
                            windowTokens = e.windowTokens,
                        )
                    )
                )
                ModelStepOutcome.HARD_STOPPED
            } catch (e: CancellationException) {
                throw e
            } catch (e: GenerationPartialFailureException) {
                // 半截输出已走 #1812 草稿通路：恢复重发会把已计费内容再生成一遍 ⇒ 不恢复
                throw e
            } catch (e: Throwable) {
                if (handleOverflowError(e, stepIndex, toolsInternal, sawRequestDelta)) {
                    ModelStepOutcome.RETRY_STEP
                } else {
                    throw e
                }
            }
        }

        private suspend fun handleStreamInterrupted(interrupted: List<UIMessage>) {
            val onStreamInterrupted = config.onStreamInterrupted ?: return
            val tail = interrupted.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT } ?: return
            val tagged = listOf(tail.copy(memoryContext = memoryBinding,
                sharedMemoryUsed = tail.sharedMemoryUsed || sawSharedMemory(),
                groupSpeakerId = config.assistant.groupChatContext?.speaker?.assistantId ?: tail.groupSpeakerId,
                groupSpeakerName = config.assistant.groupChatContext?.speaker?.name ?: tail.groupSpeakerName,
            ))
            if (deepSeekEndpoint && isContentFilterTruncation(tail.finishReason) &&
                (withdrawDeepSeekStreamRefusal || tail.isEmptyRefusal)
            ) {
                onStreamInterrupted(tagged)
                return
            }
            val snapshot = runCatching {
                tagged.streamOutputTransforms(config.outputTransformers, context, targetModel, config.assistant, config.settings)
                    .streamVisualTransforms(config.outputTransformers, context, targetModel, config.assistant, config.settings)
            }.getOrElse { error ->
                Log.w(TAG, "interrupted stream transform failed; keeping raw snapshot", error)
                tagged
            }
            onStreamInterrupted(snapshot)
        }

        private suspend fun handleStreamUpdate(
            rawUpdated: List<UIMessage>,
            coalescible: Boolean,
            toolsInternal: List<Tool>,
        ) {
            val updated = config.assistant.groupChatContext?.let { group ->
                val last = rawUpdated.lastOrNull()
                if (last?.role == MessageRole.ASSISTANT) rawUpdated.dropLast(1) + last.copy(
                    groupSpeakerId = group.speaker.assistantId, groupSpeakerName = group.speaker.name,
                    modelId = targetModel.id, modelNameSnapshot = targetModel.displayName, providerNameSnapshot = targetProvider.name,
                    parts = last.parts.map { part -> if (part is UIMessagePart.Tool)
                        app.androidrik.rikkahub.data.ai.tools.stampGroupToolEvidence(part, group) else part },
                ) else rawUpdated
            } ?: rawUpdated
            val last = updated.lastOrNull()
            val tagged = if (last?.role == MessageRole.ASSISTANT) {
                val sawShared = last.sharedMemoryUsed || sawSharedMemory()
                val needsMessageTag = last.memoryContext != memoryBinding || sawShared != last.sharedMemoryUsed
                val hasMemoryTools = last.parts.any { it is UIMessagePart.Tool && isMemoryTool(it.toolName) }
                if (!needsMessageTag && !hasMemoryTools) {
                    updated
                } else {
                    val newParts = if (!hasMemoryTools) {
                        last.parts
                    } else {
                        var partsChanged = false
                        val mapped = last.parts.map { part ->
                            // 已执行结果自带本次读取的授权凭据。仅给新调用绑定记忆库，
                            // 不能从另一个同 ID 调用继承或清空 sharedMemoryAccess。
                            if (part is UIMessagePart.Tool && !part.isExecuted &&
                                part.memoryContext == null && isMemoryTool(part.toolName)
                            ) {
                                partsChanged = true
                                part.copy(memoryContext = memoryBinding)
                            } else {
                                part
                            }
                        }
                        if (partsChanged) mapped else last.parts
                    }
                    if (!needsMessageTag && newParts === last.parts) {
                        updated
                    } else {
                        updated.dropLast(1) + last.copy(
                            memoryContext = memoryBinding,
                            sharedMemoryUsed = sawShared,
                            parts = newParts,
                        )
                    }
                }
            } else {
                updated
            }
            if (deepSeekEndpoint && isContentFilterTruncation(last?.finishReason) &&
                (withdrawDeepSeekStreamRefusal || !config.assistant.streamOutput || last?.isEmptyRefusal == true)
            ) {
                messages = tagged
                collector.emit(GenerationChunk.Messages(tagged))
                return
            }
            messages = tagged.streamOutputTransforms(
                transformers = config.outputTransformers,
                context = context,
                model = targetModel,
                assistant = config.assistant,
                settings = config.settings
            )
            val visualMessages = messages.streamVisualTransforms(
                transformers = config.outputTransformers,
                context = context,
                model = targetModel,
                assistant = config.assistant,
                settings = config.settings
            )
            val displayMessages = if (toolsInternal.isNotEmpty()) {
                maskStreamingDsmlInMessages(visualMessages)
            } else {
                visualMessages
            }
            val tail = displayMessages.lastOrNull()
            if (config.emitIncrementalUpdates && tail != null && tail.role == MessageRole.ASSISTANT) {
                val alreadyEmitted = tail.id in emittedAssistantIds
                if (alreadyEmitted && coalescible) {
                    collector.emit(
                        GenerationChunk.Messages(
                            messages = listOf(tail),
                            coalescible = true,
                            isDelta = true,
                        )
                    )
                } else {
                    emittedAssistantIds += tail.id
                    collector.emit(
                        GenerationChunk.Messages(
                            messages = displayMessages,
                            coalescible = coalescible && alreadyEmitted,
                            isDelta = false,
                        )
                    )
                }
            } else {
                collector.emit(
                    GenerationChunk.Messages(
                        displayMessages,
                        coalescible = coalescible,
                    )
                )
            }
        }

        private suspend fun handleOverflowError(
            e: Throwable,
            stepIndex: Int,
            toolsInternal: List<Tool>,
            sawRequestDelta: Boolean,
        ): Boolean {
            // 输入超窗两档分类（NMoi 11-17 轮）：仅确定档（DEFINITE）+ 零增量才进入恢复；
            // 也许档（POSSIBLE，如裸 413 payload too large）不盲目摘工具结果，直接透传。
            val overflowConfidence = classifyInputContextOverflow(e)
            if (overflowConfidence == OverflowConfidence.POSSIBLE && !sawRequestDelta) {
                Log.i(
                    TAG,
                    "generateText: possible overflow (payload/413, not definite context window), " +
                        "skipping eviction/compaction: ${e.message?.take(200)}",
                )
                return false
            }
            if (overflowConfidence != OverflowConfidence.DEFINITE || sawRequestDelta) {
                return false
            }
            // 第一道：反应式历史压缩（保留当前用户轮保护区，压较早历史；一次生成内最多试一次）
            val overflowRecover = config.contextOverflowRecover
            if (!overflowRecoveryTried && overflowRecover != null) {
                overflowRecoveryTried = true
                Log.w(
                    TAG,
                    "generateText: input context overflow (zero-increment), " +
                        "attempting compression recovery: ${e.message?.take(200)}"
                )
                val recovered = try {
                    overflowRecover(
                        ContextOverflowRecoveryRequest(
                            messages = messages,
                            stepsExecuted = stepsExecuted,
                            modelId = targetModel.id,
                            windowTokens = targetModel.effectiveContextLength(config.settings),
                            errorMessage = e.message,
                        )
                    )
                } catch (recoveryError: CancellationException) {
                    throw recoveryError
                } catch (recoveryError: Throwable) {
                    Log.w(TAG, "generateText: overflow recovery failed", recoveryError)
                    false
                }
                if (recovered) {
                    // 检查点已落盘：刷新压缩窗口后重试同一步（同模型；失败步不计入步数徽标）
                    window = config.refreshCompressionWindow?.invoke() ?: window
                    Log.i(TAG, "generateText: overflow recovery committed a checkpoint, retrying step #$stepIndex")
                    return true
                }
            }
            // 第二道（互补）：确定超窗且压缩未启用/无收益/压完仍超窗时，摘掉当前发送窗口里
            // 体积最大的未撤回工具结果（请求面投影为句柄桩，全文保底落盘），同轮重发。
            if (overflowEvictionCount < MAX_OVERFLOW_TOOL_EVICTIONS) {
                val activeWindowMessages = if (config.assistant.pureRequest) {
                    messages.pureHistory(targetModel, toolsInternal, window, config.assistant.contextMessageLimit)
                } else window?.applyTo(messages) ?: messages
                val candidate = findLargestEvictableToolResult(
                    messages = activeWindowMessages,
                    alreadyEvicted = overflowEvictions.keys,
                )
                if (candidate != null) {
                    val hasShellAccess = toolsInternal.any { it.name == "workspace_shell" }
                    val workspaceBound = toolsInternal.any { it.name == "workspace_read_file" }
                    val (stub, record) = evictToolResultForOverflow(
                        context = context,
                        candidate = candidate,
                        workspaceBound = workspaceBound,
                        hasShellAccess = hasShellAccess,
                    )
                    overflowEvictions[record.toolCallId] = stub
                    overflowEvictionCount++
                    Log.w(
                        TAG,
                        "generateText: definite overflow, evicted largest tool result " +
                            "tool=${record.toolName} callId=${record.toolCallId} " +
                            "shrunk=${record.originalChars - record.stubChars} chars " +
                            "(${record.originalChars} -> ${record.stubChars}, " +
                            "attempt=$overflowEvictionCount/$MAX_OVERFLOW_TOOL_EVICTIONS), retrying step #$stepIndex",
                    )
                    collector.emit(
                        GenerationChunk.Notice(
                            GenerationNotice.ToolOutputEvictedOnOverflow(
                                toolName = record.toolName,
                                toolCallId = record.toolCallId,
                                originalChars = record.originalChars,
                                shrunkChars = record.stubChars,
                                attempt = overflowEvictionCount,
                            )
                        )
                    )
                    return true
                }
            }
            return false
        }

        private suspend fun finalizeModelOutput(toolsInternal: List<Tool>) {
            val thinkingGuard = config.thinkingGuard
            messages = messages.visualTransforms(
                transformers = config.outputTransformers,
                context = context,
                model = targetModel,
                assistant = config.assistant,
                settings = config.settings
            )
            messages = messages.onGenerationFinish(
                transformers = config.outputTransformers,
                context = context,
                model = targetModel,
                assistant = config.assistant,
                settings = config.settings
            )
            messages = messages.slice(0 until messages.lastIndex) + messages.last().copy(
                finishedAt = Clock.System.now()
                    .toLocalDateTime(TimeZone.currentSystemDefault())
            )
            // 工具调用兼容（别名归一化 + DSML 文本工具调用兜底）：
            // 放在 thinkingGuard / 空回复补救 / 审批闸门之前，使提取出的工具完整走齐
            // 记忆绑定、群聊证据戳、审批与护栏链路，且对无工具/正常 function calling 零开销。
            if (toolsInternal.isNotEmpty()) {
                val availableToolNames = toolsInternal.mapTo(HashSet()) { it.name }
                val lastAssistant = messages.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }
                if (lastAssistant != null) {
                    var compatAssistant = normalizeToolCallAliases(lastAssistant, availableToolNames)
                    val dsmlResult = extractDsmlToolCallsFromMessage(
                        message = compatAssistant,
                        availableTools = availableToolNames,
                    )
                    if (dsmlResult != null) {
                        Log.w(TAG, "Parsed ${dsmlResult.extractedTools.size} DSML tool calls from text output")
                        compatAssistant = dsmlResult.message
                    }
                    if (compatAssistant !== lastAssistant) {
                        val group = config.assistant.groupChatContext
                        val stampedParts = compatAssistant.parts.map { part ->
                            if (part is UIMessagePart.Tool && !part.isExecuted) {
                                var stamped = part
                                if (isMemoryTool(stamped.toolName) && stamped.memoryContext == null) {
                                    stamped = stamped.copy(memoryContext = memoryBinding)
                                }
                                if (group != null) {
                                    stamped = app.androidrik.rikkahub.data.ai.tools.stampGroupToolEvidence(stamped, group)
                                }
                                stamped
                            } else {
                                part
                            }
                        }
                        messages = messages.dropLast(1) + compatAssistant.copy(
                            memoryContext = compatAssistant.memoryContext ?: memoryBinding,
                            parts = stampedParts,
                        )
                    }
                }
            }
            // The provider has finished sending arguments. Keep the queue marker out of replay history.
            val last = messages.last()
            val snapshot = if (last.parts.any { it is UIMessagePart.Tool && !it.isExecuted }) {
                messages.dropLast(1) + last.copy(parts = last.parts.map { part ->
                    if (part is UIMessagePart.Tool && !part.isExecuted && !part.isPending) part.copy(queued = true)
                    else part
                })
            } else messages
            collector.emit(GenerationChunk.Messages(snapshot))

            // 思考退化护栏（家族第四员）：调用内已断流，或本步属于「纯思考 / 复述上一步」的连续计数
            // 达阈值 ⇒ 记停止提示。**先于**空回复补救与续写判定生效——两者都会再发一次请求，
            // 而对一个已经退化的模型续跑只是重复计费（社区插件的同款取舍：不做 fallback/不自动重试）。
            if (stopNotice == null) {
                val cut = thinkingGuard.takeCut()
                val lastAssistant = messages.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }
                val callVerdict = lastAssistant?.let {
                    thinkingGuard.onCallFinished(
                        reasoning = it.reasoningText(),
                        hasVisibleText = it.hasVisibleTextOutput(),
                        hasToolCalls = it.hasToolCalls(),
                    )
                }
                val stalled = callVerdict as? ThinkingDegenerationGuard.Verdict.Stalled
                if (cut != null || stalled != null) {
                    Log.w(
                        TAG,
                        "streamText: thinking degeneration " +
                            "(cut=${cut?.rule}/${cut?.repeated}, stalled=${stalled?.stalledCalls}, " +
                            "restated=${stalled?.restated}), stopping this turn",
                    )
                    // §14：续写路径的复述判据存在假阳性 ⇒ 该会话的命中率不可信，标记后
                    // 从 P0 决策门口的分子/分母里整体排除（保守口径，见 store 类注释）
                    config.debugKey?.let { key ->
                        runCatching { PurgeObservationStore.markGuardStopped(context.filesDir, key) }
                    }
                    stopNotice = GenerationNotice.ThinkingDegenerationStopped(
                        stalledCalls = stalled?.stalledCalls ?: thinkingGuard.stalledCallCount,
                        restated = stalled?.restated == true,
                        cutRule = cut?.rule,
                        repeated = cut?.repeated ?: 0,
                    )
                }
            }
        }

        private suspend fun handleNoToolCalls(stepIndex: Int): NoToolOutcome {
            val loopGuard = config.loopGuard
            val loopGate = config.loopGate
            // 思考退化：不补救、不续写，直接停本轮（提示已备好）
            stopNotice?.let { stopped ->
                collector.emit(GenerationChunk.Notice(stopped))
                return NoToolOutcome.BREAK
            }
            val last = messages.lastOrNull()
            // 空回复补救：最后一次请求只产出思考、无可见正文也无工具调用时，
            // 注入一次性恢复提示再请求一轮（见循环前的注释）
            val hasVisibleOutput = last?.takeIf { it.role == MessageRole.ASSISTANT }
                ?.parts.orEmpty().any { part ->
                    when (part) {
                        is UIMessagePart.Text -> part.text.isNotBlank()
                        is UIMessagePart.Image -> part.url.isNotBlank()
                        is UIMessagePart.Audio -> part.url.isNotBlank()
                        is UIMessagePart.Video -> part.url.isNotBlank()
                        is UIMessagePart.Document -> part.url.isNotBlank()
                        else -> false
                    }
                }
            // Safety refusals are explicit outcomes, not invitations to resend the prompt.
            if (isContentFilterTruncation(last?.finishReason)) return NoToolOutcome.BREAK
            // DeepSeek 内置 web tools 官方约束（配料 01 §8 W10）：用过内置工具的回复
            // **不能续写**（续写请求 400）。本轮出现过 ServerTool 时直接放弃自动续写与截断压缩重试。
            val usedServerTool = last?.parts?.any { it is UIMessagePart.ServerTool } == true
            if (tryRecoverLengthTruncation(last, hasVisibleOutput, usedServerTool)) {
                return NoToolOutcome.CONTINUE
            }
            if (!config.assistant.pureRequest && !hasVisibleOutput && !visibleAnswerRecovered) {
                visibleAnswerRecovered = true
                pendingRecoveryHint = VISIBLE_ANSWER_RECOVERY_HINT
                Log.i(TAG, "streamText: empty visible reply, requesting visible answer once")
                return NoToolOutcome.CONTINUE
            }
            // 续写（本批新增，见 `docs/research/peer-apps-benchmark.md` §四.7 D）：输出不完整时
            // 就地从停处接着写，续写追加到**同一条助手消息**（不新建候选、不重发全轮）。
            //
            // 两类成因的策略不同（成本权衡）：
            // - 裸断流（finishIncomplete）：网关/中转提前切连接，**非模型本意** ⇒ 自动续写。
            //   每次续写都要重发整个上下文，故设上限（CONTINUE_LIMIT）防「中转一直切、
            //   一直重发」的烧费。
            // - 撞输出上限（finishReason=length 等）：模型确实写满了配额，续写多半是
            //   用户想要的长文；但连烧 3 轮的成本由用户承担 ⇒ **默认只提示、由用户手动继续**
            //   （设置里可开自动，见 RetrySetting.autoContinueOnLengthTruncation）。
            val continuationSettings = config.primaryProvider.retryOption ?: config.settings.retrySetting
            val continueHint = if (config.assistant.pureRequest || usedServerTool) {
                null
            } else {
                autoContinueHintFor(
                    finishIncomplete = last?.finishIncomplete == true,
                    finishReason = last?.finishReason,
                    autoContinueOnLengthTruncation =
                        continuationSettings.autoContinueOnLengthTruncation,
                    alreadyContinued = autoContinuations,
                    autoContinueOnIncomplete = continuationSettings.autoContinueOnIncomplete,
                    maxAutoContinuations = continuationSettings.effectiveMaxAutoContinuations,
                )
            }
            if (continueHint != null) {
                autoContinuations++
                pendingRecoveryHint = continueHint
                Log.i(
                    TAG,
                    "streamText: incomplete output (incomplete=${last?.finishIncomplete}, " +
                        "finishReason=${last?.finishReason}), auto-continuing " +
                        "($autoContinuations/${continuationSettings.effectiveMaxAutoContinuations})"
                )
                return NoToolOutcome.CONTINUE
            }
            // no tool calls — 唯一自然出口（模型宣告结束）。收尾闸门
            // （design-deliverable-gate.md §三）只挂在这一个出口：stopNotice /
            // 上下文硬限 / maxSteps 耗尽 / 待审批等**环境掐断**的出口一律不触发
            // （模型没宣告结束，打回只会雪上加霜）。普通聊天路径 loopGate 恒 null。
            if (loopGate != null) {
                when (val verdict = evaluateLoopGate(loopGate)) {
                    is LoopGateVerdict.Retry -> {
                        Log.i(TAG, "generateText: loop gate retry #${loopGate.retries}")
                        // 打回 = 一条**新的用户指令**（「补齐交付物/自检」），打回后模型
                        // 重复上一步的调用是合理复查而非失控——重置 LoopGuard 滑动窗口，
                        // 否则「闸门要求的复查」会被护栏误判成工具循环提前掐轮
                        // （2026-10-31 用户决议；详见 design-deliverable-gate.md §3.3）。
                        loopGuard.reset()
                        messages = messages + UIMessage.user(verdict.prompt)
                        collector.emit(GenerationChunk.Messages(messages))
                        return NoToolOutcome.CONTINUE // continue
                    }
                    LoopGateVerdict.Pass -> Unit
                }
            }

            // 出口审计 R1（bigeye `action_chain.py` 动作对账，见 RuleEngine.unverifiedCompletionHint）：
            // 声称完成、但最后一次写之后没有「跑一次 / 读回」的证据 ⇒ 注入一条提醒再给一轮机会。
            // 不拦截：模型可以补验证，也可以明说未验证；每轮最多一次（引擎内 latch）。
            val answerText = last?.parts.orEmpty()
                .filterIsInstance<UIMessagePart.Text>()
                .joinToString("\n") { it.text }
            val completionEvidenceHint = config.ruleEngine.unverifiedCompletionHint(answerText)
            if (completionEvidenceHint != null) {
                Log.i(TAG, "streamText: unverified completion claim, injecting verification reminder")
                // 与收尾闸门同理：提醒后的补验证不是失控，别让轮次循环护栏误判成打转
                loopGuard.reset()
                messages = messages + UIMessage.user(completionEvidenceHint)
                collector.emit(GenerationChunk.Messages(messages))
                return NoToolOutcome.CONTINUE
            }
            // 轮中引导（非工具自然出口）：模型刚完成文本输出且用户在流式期间发出了引导消息时，
            // 将引导落为正式 USER 节点后直接进入下一步继续生成（优先于自治 goal 连跑）。
            if (stepIndex < config.maxSteps - 1 && tryConsumeMidTurnSteering()) {
                return NoToolOutcome.CONTINUE
            }
            // goal 连跑（批次 1）：**唯一自然出口**上的受控自唤醒。护栏/闸门/上限之外
            // 的「环境掐断」出口（stopNotice / 上下文硬限 / maxSteps / 待审批 / 空回复）
            // 都在更早的 break/continue 处离开，到不了这里——只有模型自己宣告结束
            // 且收尾闸门与完成度证据都通过时才判定要不要续跑。
            // 不 reset LoopGuard：连跑轮之间的新工作是常态，护栏照常累计（受控自唤醒
            // ≠ 打回复查）；若护栏在续跑轮内优雅停止，走的是更早的 stopNotice 出口，
            // 目标挂起等用户接管，与「达上限」同款语义。
            val goalRun = config.goalRun
            if (goalRun != null) {
                when (val goalVerdict = goalRun.onTurnEnd()) {
                    is GoalRunController.Verdict.Continue -> {
                        Log.i(
                            TAG,
                            "generateText: goal continuation #${goalVerdict.round}/${goalVerdict.maxRounds}",
                        )
                        messages = messages + UIMessage.user(
                            goalContinuationPrompt(goalVerdict.goal, goalVerdict.round, goalVerdict.maxRounds),
                        )
                        collector.emit(GenerationChunk.Messages(messages))
                        return NoToolOutcome.CONTINUE
                    }
                    is GoalRunController.Verdict.LimitReached -> {
                        Log.w(
                            TAG,
                            "generateText: goal round limit reached " +
                                "(${goalVerdict.rounds}/${goalVerdict.maxRounds}), suspending",
                        )
                        collector.emit(
                            GenerationChunk.Notice(
                                GenerationNotice.GoalRoundLimitReached(
                                    goal = goalVerdict.goal,
                                    rounds = goalVerdict.rounds,
                                    maxRounds = goalVerdict.maxRounds,
                                )
                            )
                        )
                        return NoToolOutcome.BREAK
                    }
                    GoalRunController.Verdict.Idle -> Unit
                }
            }
            return NoToolOutcome.BREAK
        }

        private suspend fun tryRecoverLengthTruncation(
            last: UIMessage?,
            hasVisibleOutput: Boolean,
            usedServerTool: Boolean,
        ): Boolean {
            // 截断被上下文挤占时自动压缩重试（最多 1 次，与输入超窗恢复共用一次性旗标）：
            // 响应撞输出上限（finishReason=length 等）且输入上下文占比 ≥ 80% 时，先压缩较早历史
            // （保留当前用户轮保护区），刷新窗口后再续写/补答一次。放在空回复补救之前，避免
            // 思考把剩余预算耗尽导致空正文截断时，未压缩就盲目重试再次截断。
            val overflowRecover = config.contextOverflowRecover ?: return false
            if (overflowRecoveryTried) return false
            val truncationWindowTokens = targetModel.effectiveContextLength(config.settings)
            val reportedPromptTokens = last?.usage?.promptTokens?.takeIf { it > 0 } ?: 0
            val truncationInputTokens = if (reportedPromptTokens > 0) {
                reportedPromptTokens
            } else {
                val activeWindowMessages = window?.applyTo(messages) ?: messages
                val requestInputMessages = if (activeWindowMessages.lastOrNull()?.id == last?.id) {
                    activeWindowMessages.dropLast(1)
                } else {
                    activeWindowMessages
                }
                runCatching {
                    estimateTokenCount(requestInputMessages) + overheadTokens.coerceAtLeast(0)
                }.getOrDefault(0)
            }
            if (
                !shouldCompressAndRetryOnTruncation(
                    finishIncomplete = last?.finishIncomplete == true,
                    finishReason = last?.finishReason,
                    usedServerTool = usedServerTool,
                    inputTokens = truncationInputTokens,
                    windowTokens = truncationWindowTokens,
                    alreadyCompressedOnTruncation = overflowRecoveryTried,
                )
            ) {
                return false
            }
            overflowRecoveryTried = true
            Log.w(
                TAG,
                "streamText: length truncation squeezed by context " +
                    "($truncationInputTokens/$truncationWindowTokens tokens, " +
                    "finishReason=${last?.finishReason}), attempting compression recovery",
            )
            val recovered = try {
                overflowRecover(
                    ContextOverflowRecoveryRequest(
                        messages = messages,
                        stepsExecuted = stepsExecuted,
                        modelId = targetModel.id,
                        windowTokens = truncationWindowTokens,
                        errorMessage = "finish_reason=${last?.finishReason} " +
                            "($truncationInputTokens/$truncationWindowTokens input tokens)",
                        trigger = ContextOverflowRecoveryTrigger.LENGTH_TRUNCATION_SQUEEZED,
                    )
                )
            } catch (recoveryError: CancellationException) {
                throw recoveryError
            } catch (recoveryError: Throwable) {
                Log.w(TAG, "streamText: truncation overflow recovery failed", recoveryError)
                false
            }
            if (recovered) {
                window = config.refreshCompressionWindow?.invoke() ?: window
                pendingRecoveryHint = if (hasVisibleOutput) {
                    CONTINUE_TRUNCATED_HINT
                } else {
                    visibleAnswerRecovered = true
                    VISIBLE_ANSWER_RECOVERY_HINT
                }
                Log.i(
                    TAG,
                    "streamText: truncation overflow recovery committed a checkpoint, " +
                        "retrying with compressed context",
                )
                return true
            }
            return false
        }

        private fun isAutoApprovalActive(): Boolean =
            config.toolApprovalReviewer != null &&
                config.settings.enableToolAutoApproval &&
                config.permissionMode == SessionPermissionMode.GUARDED &&
                !config.autoDenyApproval &&
                config.assistant.groupChatContext == null

        /** 自动批准仅对当次审核后的直接执行有效。中断恢复时环境和参数都可能已变。 */
        private suspend fun revertStaleAutoApprovalsIfNeeded() {
            val lastMessage = messages.lastOrNull() ?: return
            if (lastMessage.parts.none { it is UIMessagePart.Tool && !it.isExecuted && it.approvalState is ToolApprovalState.AutoApproved }) return
            val updatedParts = lastMessage.parts.map { part ->
                if (part is UIMessagePart.Tool && !part.isExecuted && part.approvalState is ToolApprovalState.AutoApproved) {
                    part.copy(approvalState = ToolApprovalState.Pending, queued = false)
                } else {
                    part
                }
            }
            messages = messages.dropLast(1) + lastMessage.copy(parts = updatedParts)
            collector.emit(GenerationChunk.Messages(messages))
        }

        private suspend fun resolveApprovalsAndExecutableTools(
            unexecutedTools: List<UIMessagePart.Tool>,
            toolsInternal: List<Tool>,
        ): List<UIMessagePart.Tool> {
            // Check for tools that need approval
            // 审批判定留一条永远开着的诊断行：审批类问题（"该问却没问" / "不该问却问了"）
            // 只看结果无从判断，而这一行同时给出"工具定义在不在、要不要批、当前策略"
            var updatedTools = markPendingApprovals(
                tools = unexecutedTools,
                requiresApproval = { tool ->
                    val toolDef = toolsInternal.find { it.name == tool.toolName }
                    val args = tool.inputAsJson()
                    val sharedWrite = requiresSharedMemoryWriteApproval(
                        permissionMode = config.permissionMode,
                        sawSharedMemory = sawSharedMemory(),
                        toolName = tool.toolName,
                        action = ((args as? JsonObject)?.get("action") as? JsonPrimitive)?.content,
                    )
                    val requiresApproval = toolDef != null && (sharedWrite || toolDef.needsApproval(args)) &&
                        !(config.phoneUseApprovedForTurn && tool.toolName == PHONE_USE_TOOL_NAME)
                    if (requiresApproval) {
                        Log.i(
                            TAG,
                            "approval check: tool=${tool.toolName} state=${tool.approvalState} " +
                                "autoDeny=${config.autoDenyApproval} phoneUseGranted=${config.phoneUseApprovedForTurn}",
                        )
                    }
                    requiresApproval
                },
                autoDeny = config.autoDenyApproval,
            )

            // 自动审批（上游 4da52bd79 本仓适配）：仅在开启开关且 GUARDED 档、非无头 autoDeny、非群聊时运行。
            // 开关或档位移出自动审批范围时，把尚未执行的 AutoApproved 恢复为 Pending 交给用户。
            val autoApprovalActive = isAutoApprovalActive()
            if (!autoApprovalActive) {
                updatedTools = updatedTools.map { part ->
                    if (part.approvalState is ToolApprovalState.AutoApproved) {
                        part.copy(approvalState = ToolApprovalState.Pending)
                    } else part
                }
            } else {
                val newlyPending = updatedTools.zip(unexecutedTools).mapNotNull { (after, before) ->
                    after.takeIf {
                        it.isPending && !before.isPending && !it.requiresPersonalMemoryConfirmation(sawSharedMemory())
                    }
                }
                if (newlyPending.isNotEmpty()) {
                    val reviewer = config.toolApprovalReviewer!!
                    val previousStatus = config.processingStatus.value
                    try {
                        config.processingStatus.value = "Auto-approving tool calls…"
                        val results = try {
                            reviewer.review(
                                messages = messages,
                                tools = config.tools,
                                calls = newlyPending,
                                settings = config.settings,
                                workspaceCwd = config.workspaceCwd,
                                assistantId = config.assistant.id,
                                conversationId = runCatching { Uuid.parse(config.sessionId.orEmpty()) }.getOrNull(),
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Throwable) {
                            Log.w(TAG, "tool auto-approval review failed, falling back to manual approval", error)
                            null
                        }
                        updatedTools = if (results != null) {
                            applyAutoApprovalResults(updatedTools, results)
                        } else {
                            applyAutoApprovalResults(
                                updatedTools,
                                newlyPending.associate { it.toolCallId to ToolApprovalReview(false, "Auto-approval review failed; please confirm manually") },
                            )
                        }
                    } finally {
                        config.processingStatus.value = previousStatus
                    }
                }
            }

            // Phone Use 审批超时：只对新出现的 Pending 起计时，续跑时不重复起
            config.onPhoneUseApprovalPending?.let { notify ->
                val alreadyPending = unexecutedTools.filter { it.isPending }.map { it.toolCallId }.toSet()
                updatedTools
                    .filter {
                        it.isPending && it.toolName == PHONE_USE_TOOL_NAME &&
                            it.toolCallId !in alreadyPending
                    }
                    .forEach { notify(it.toolCallId) }
            }

            // If any tools were updated to Pending, update the message so the UI can ask
            if (updatedTools != unexecutedTools) {
                val lastMessage = messages.last()
                // 只回写尚未执行的调用：同 id 的上一轮旧调用已执行，不能被进行中调用的审批态覆盖
                val approvals = updatedTools.iterator()
                val updatedParts = lastMessage.parts.map { part ->
                    if (part is UIMessagePart.Tool && !part.isExecuted) {
                        approvals.next()
                    } else {
                        part
                    }
                }
                messages = messages.dropLast(1) + lastMessage.copy(parts = updatedParts)
                collector.emit(GenerationChunk.Messages(messages))
            }

            // **不在这里 break**：本批里不需要审批的调用必须照常在本轮执行，
            // 待审批的那些由下方的「仍有待审批」判定在结果回填**之后**收尾。
            return toolsToExecute(updatedTools)
        }

        private suspend fun handleUnauthorizedGroupToolsIfNeeded(
            toolsToProcess: List<UIMessagePart.Tool>,
        ): Boolean {
            if (config.assistant.groupChatContext != null && toolsToProcess.any { call -> config.tools.none { it.name == call.toolName } }) {
                // Permission may have been revoked during approval. End this entire batch without executing
                // any call, but commit terminal receipts instead of leaving Approved/Auto calls unresolved.
                val reason = "群工具权限已撤销或本轮不可用，已停止本轮；请重新授权后重新请求"
                val unauthorizedNames = toolsToProcess
                    .filter { call -> config.tools.none { it.name == call.toolName } }
                    .map { it.toolName }
                    .distinct()
                val committed = withContext(NonCancellable) {
                    val last = messages.last()
                    messages = messages.dropLast(1) + last.copy(parts = last.parts.map { part ->
                        if (part is UIMessagePart.Tool && !part.isExecuted) part.copy(
                            approvalState = ToolApprovalState.Denied(reason),
                            output = listOf(UIMessagePart.Text(json.encodeToString(buildJsonObject { put("error", reason) }))),
                        ) else part
                    })
                    config.onMessagesCommitted?.invoke(messages)
                    messages
                }
                collector.emit(GenerationChunk.Messages(committed))
                collector.emit(
                    GenerationChunk.Notice(
                        GenerationNotice.GroupToolUnauthorized(
                            reason = reason,
                            toolNames = unauthorizedNames,
                        )
                    )
                )
                return true
            }
            return false
        }

        private suspend fun maybeRunMidTurnCompression(stepIndex: Int) {
            // ---- 中途自动压缩（上游 bcc649abc 语义；本仓落点）----
            // 判据一：必须在一批工具**全部回填之后**。工具协议要求 tool_use 与 tool_result 成对出现，
            //   切在批中间会让发送窗口里出现「有调用没结果」的助手消息（部分 provider 直接 400），
            //   也可能让下一步的模型以为工具还没跑而重复调用。
            // 判据二：必须放在上面所有「提前结束」判定**之后**。护栏停止 / 待审批 / endTurn /
            //   最后一步都已有收尾结论，这时再花一次压缩请求毫无收益（压缩是预防手段），
            //   而且压缩请求自身也可能撞窗。
            // 判据三（做不做、压不压得动）在回调里：开关、阈值、同一条回复只试一次、防抖。
            val midTurnCompress = config.midTurnCompress ?: return
            val refreshCompressionWindow = config.refreshCompressionWindow
            if (stepIndex < config.maxSteps - 1 && messages.last().role == MessageRole.ASSISTANT) {
                val budget = config.contextGuard?.evaluate(toolBudgetMessages(messages, window, overflowEvictions), overheadTokens)
                // 占用口径：守卫的 usage 锚点是「**上一次请求**发出去的量」，不含刚回填的
                // 工具输出（它们要下一次请求才计入）。而中途压缩的触发恰恰来自这批输出——
                // 只看锚点会晚一批，若这批输出直接把窗口撞满，压缩就来不及了（请求 400）。
                // 故取「锚点」与「本地按发送窗口估算的下一请求量」的较大者：
                // 锚点准、估算能看见新增，谁更能反映真实占用就用谁（同一量纲，见 utils/ContextLength）。
                val estimatedNext = runCatching {
                    estimateTokenCount(window?.applyTo(messages) ?: messages) +
                        overheadTokens.coerceAtLeast(0)
                }.getOrDefault(0)
                val outcome = midTurnCompress(
                    MidTurnCompressionRequest(
                        messages = messages,
                        replyMessageId = messages.last().id,
                        stepsExecuted = stepsExecuted,
                        usedTokens = maxOf(budget?.usedTokens ?: 0, estimatedNext),
                        windowTokens = budget?.windowTokens ?: 0,
                    ),
                )
                when (outcome) {
                    MidTurnCompressionOutcome.Compressed -> {
                        // 检查点插在**当前回复之后**，后续步骤写进新开的一条 assistant 回复。
                        // 为什么必须新开：当前回复连同它的工具结果已经被压进摘要（否则刚撑爆窗口的
                        // 那批输出原样留着，压缩等于白做）；若继续往同一条回复里追加，这段内容会
                        // 同时存在于摘要和原文里，模型看到重复内容。新回复此刻是空消息——请求面由
                        // `withoutTrailingEmptyAssistantForRequest` 裁掉（见 [generateInternal]）。
                        messages = messages + UIMessage(role = MessageRole.ASSISTANT, parts = emptyList())
                        window = refreshCompressionWindow?.invoke() ?: window
                        // 步数按「本条回复」重新计：统计徽标与正常单回复同口径，不把压缩前的步数带过来
                        stepsExecuted = 0
                        Log.i(TAG, "generateText: mid-turn compression done, continuing in a new reply")
                    }

                    MidTurnCompressionOutcome.Failed ->
                        Log.w(TAG, "generateText: mid-turn compression failed, continuing current reply")

                    MidTurnCompressionOutcome.NotNeeded -> Unit
                }
            }
        }

        /**
         * 在安全步骤边界消费轮中引导消息：将前序助手回复收尾（结束推理并落 stepCount），
         * 追加正式 USER 引导消息节点，重置本段落步数与恢复计数，随后由下一步继续生成。
         */
        private suspend fun tryConsumeMidTurnSteering(): Boolean {
            val consume = config.consumeMidTurnSteering ?: return false
            val base = messages.withoutTrailingEmptyAssistantForRequest()
            val finalizedBase = base.lastOrNull()
                ?.takeIf { it.role == MessageRole.ASSISTANT }
                ?.let { lastAssistant ->
                    val finished = lastAssistant.finishReasoning().let { msg ->
                        if (stepsExecuted > 1) msg.copy(stepCount = stepsExecuted) else msg
                    }
                    if (finished == lastAssistant) base else base.dropLast(1) + finished
                } ?: base
            val updated = consume(finalizedBase)
            if (updated == finalizedBase || updated.size <= finalizedBase.size) return false
            messages = updated
            onCommittedNoticeMessages(updated)
            stepsExecuted = 0
            visibleAnswerRecovered = false
            autoContinuations = 0
            pendingRecoveryHint = null
            overflowRecoveryTried = false
            config.loopGuard.reset()
            config.thinkingGuard.reset()
            config.onMessagesCommitted?.invoke(messages)
            collector.emit(GenerationChunk.Messages(messages))
            Log.i(
                TAG,
                "streamText: consumed ${updated.size - finalizedBase.size} mid-turn steering message(s)",
            )
            return true
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun generateInternal(
        assistant: Assistant,
        settings: Settings,
        messages: List<UIMessage>,
        /**
         * 压缩发送窗口的可重算描述；null = 不做压缩窗口处理。
         *
         * **本步重算**（而非接收调用方的冻结列表）：工具执行会让 [messages] 在本回合内增长，
         * 重算才能把刚产生的 tool call + 结果带进上下文（否则模型重复调用同一工具）。
         * 边界之前由检查点合成消息替代、边界之后取 live——见 [Conversation.CompressionWindow.applyTo]。
         */
        compressionWindow: Conversation.CompressionWindow? = null,
        onUpdateMessages: suspend (List<UIMessage>, Boolean) -> Unit,
        onStreamInterrupted: suspend (List<UIMessage>) -> Unit,
        transformers: List<MessageTransformer>,
        model: Model,
        providerImpl: Provider<ProviderSetting>,
        provider: ProviderSetting,
        tools: List<Tool>,
        memories: List<AssistantMemory>,
        stream: Boolean,
        processingStatus: MutableStateFlow<String?> = MutableStateFlow(null),
        conversationSystemPrompt: String? = null,
        permissionMode: SessionPermissionMode = SessionPermissionMode.GUARDED,
        conversationModeInjectionIds: Set<Uuid> = emptySet(),
        conversationLorebookIds: Set<Uuid> = emptySet(),
        workspaceCwd: String? = null,
        retryBudgetOverride: Int? = null,
        /** 思考退化护栏：流消费处用它做**调用内断流**（null = 不启用） */
        degenerationGuard: ThinkingDegenerationGuard? = null,
        /** 空回复补救提示（只作用于本请求系统提示，不进入对话历史） */
        recoveryHint: String? = null,
        /** 规则提醒块（只作用于本请求，作为尾部合成消息，不进入对话历史） */
        ruleReminder: String? = null,
        /** 会话级「不使用记忆」：为真时不注入记忆块（工具侧已在装配点处理） */
        memoryDisabled: Boolean = false,
        memoryToolBinding: String? = null,
        sharedMemory: SharedMemorySession? = null,
        /** L1 冻结的锚点 id 集合：非 null 时只渲染这些锚点（见 [generateText] 同名参数）。 */
        frozenAnchorIds: Set<String>? = null,
        frozenFileAnchorIds: Set<String>? = null,
        debugKey: String? = null,
        /** 请求级会话 id（见 [generateText] 同名参数）；null = 不带。 */
        sessionId: String? = null,
        /** 本轮超窗撤回的工具结果投影（toolCallId → 极简句柄桩），仅作用于请求面。 */
        overflowEvictions: Map<String, String> = emptyMap(),
        worldBookTimingSession: WorldBookTimingSession? = null,
    ) {
        // 工具 schema 压缩（批次4，design §ToolSchemaCompactor）：只裁描述文本不改参数/required，
        // 默认 OFF。**只作用请求面**——工具执行查找走 runLoop 的 toolsInternal（未压缩原名表），
        // 两边按 name 对齐，互不影响。
        val requestTools = ToolSchemaCompactor.compact(
            tools = tools,
            level = ToolSchemaCompactor.Level.from(settings.toolSchemaCompactLevel),
        )
        // 请求面两处适配（中途压缩，见 [generateText] 的 `midTurnCompress`）：
        // ① 新开的那条回复此刻还没有任何 part——它只是**流式回填的落点**，不能当请求内容发出去；
        // ② 检查点后面不是用户消息时给检查点追加续跑提示。②必须在**应用窗口后的窗口消息**上判断
        //    （`withContinuationHintFor` 内部做）：装配产物尾部还有记忆数据/规则提醒两条合成 USER
        //    消息，拿它判断会被骗成「后面是用户消息」，续跑提示就永远不出现。
        val requestBasis = messages.withoutTrailingEmptyAssistantForRequest()
        val sendWindow = compressionWindow?.withContinuationHintFor(requestBasis)
        // 组装发送消息：**与「拼装预览」共用同一个函数**（PromptAssembly.kt）——
        // 原先此段内联实现，预览只能另写一份、必然漂移。改这里即同时改预览。
        val assembly = buildInternalMessagesWithPlan(
            assistant = assistant,
            settings = settings,
            model = model,
            messages = requestBasis,
            memories = memories,
            tools = requestTools,
            conversationSystemPrompt = conversationSystemPrompt,
            permissionMode = permissionMode,
            compressionWindow = sendWindow,
            recoveryHint = recoveryHint,
            ruleReminder = ruleReminder,
            memoryDisabled = memoryDisabled,
            memoryToolBinding = memoryToolBinding,
            sharedMemory = sharedMemory,
            frozenAnchorIds = frozenAnchorIds,
            frozenFileAnchorIds = frozenFileAnchorIds,
            memoryFiles = if (assistant.enableMemory && !memoryDisabled && assistant.memoryMode == MemoryMode.FILES) {
                memoryFiles?.list(assistant.memoryId()).orEmpty()
            } else {
                emptyList()
            },
            // 净化 P0 dry-run（design-context-purification §7/§11）：不改发送，只记报告 + 日志；
            // debugKey 为空的无头 run（SubagentRunner）天然跳过。
            purgeObserver = debugKey?.let { key ->
                { report ->
                    val flipped = PromptDebugState.recordPurge(key, report)
                    // P0 持久计数（design-context-purification §7 的持久化缺口）：内存 LRU 与
                    // Logcat 都会丢，决策门双口径需要跨进程累计。失败不影响生成（store 内部自吞）。
                    runCatching {
                        PurgeObservationStore.record(
                            filesDir = context.filesDir,
                            sessionKey = key,
                            groupKey = "${provider.name}/${model.modelId}",
                            result = report,
                            flipped = flipped,
                        )
                    }
                    if (report.decisions.isNotEmpty()) {
                        Log.i(
                            TAG, "purge.dryrun window=${report.windowCount} " +
                                "decisions=${report.decisions.size} savedChars=${report.savedChars} :: " +
                                report.decisions.joinToString("; ") {
                                    "${it.rule}@${it.messageIndex}.${it.partIndex} ${it.detail.take(60)}"
                                },
                        )
                    }
                    if (flipped) {
                        Log.w(TAG, "purge.dryrun FLIP: same window hash but decisions changed (§4.1 观察项)")
                    }
                }
            },
        )
        val internalMessages = applyOverflowEvictions(assembly.messages, overflowEvictions)
        // 上下文闸 B（design-tool-context-gate §5）：**请求前**对实发载荷做紧急卸载。
        // 挂在装配产物上而非原始会话：压缩窗口/上下文条数裁剪之后才是真正要发的东西，
        // 在原始会话上估算是白算。改写的是每请求临时物 ⇒ 天然投影、零持久化副作用；
        // DB/UI 里的全文是权威，guard 文件只是发送面备份。
        // 85% 触发卸载；卸完仍 ≥90% 抛 [ContextGateHardStop]，由步骤循环转成优雅停止
        // （不采 Yuihub 的 throw 直达失败——本仓护栏家族一律优雅停止）。
        // 无工具的请求（标题/翻译）没有 Tool part，算法自然空转，无需特判。
        val gatedMessages = enforceContextBudget(
            context = context,
            messages = internalMessages,
            model = model,
            contextLengthOverride = settings.contextLengthOverride,
            providerContextLengthOverride = provider.contextLengthOverride,
            policy = settings.toolContextBudget.policy,
        )
        if (assistant.enableMemory && !memoryDisabled) {
            val plan = assembly.memoryPlan
            Log.i(TAG, "memory.inject budget=${plan.budgetTokens} estimated=${plan.totalEstimatedTokens} " +
                "counter=${plan.estimationMode} l0=${plan.disciplineTokens} l1=${plan.anchorTokens} " +
                "tail=${plan.dataTokens} anchors=${plan.anchors.size} full=${plan.fullText.size} " +
                "index=${plan.indexed.size} omitted=${plan.omittedCount} " +
                "tasks=${plan.tasks.size} taskOmitted=${plan.taskOmittedCount}")
        }
        // 输入处理链（时间提醒 / 模式注入 / 世界书 / ST 宏 / 占位符 / 文档转提示 / OCR / 引用 /
        // 助手模板 / workspace 提醒）：**返回值必须接住**——它才是真正发给 provider 的列表。
        //
        // 2026-10-06 修复：此处曾写成裸语句 `internalMessages.transforms(...)`（`d63f649d2` 改造
        // 前缀分叉诊断时把赋值丢了），链的产物被丢弃、请求发的是**未处理**列表，而拼装预览
        // （`PromptInspector` 那一份有 `val transformed =`）照常显示注入 ⇒「预览里有、实发里没有」，
        // 注入 / 时间提醒 / 引用展开 / OCR / 文档转提示全部静默失效。
        // 守卫测试：`RequestMessagePipelineGuardTest`（源码扫描，防止再次丢赋值）。
        // 发送前护栏：工具 call / 结果数量配平（纯派生，不落库、不改 UI）——挂在链的产物上，
        // 因为这里是**所有 provider 的唯一请求出口**（chat / subagent / 记忆整理都经由本函数）。
        // 为什么链尾还要再兜一遍：`SubagentRunner` 传的是它自己的 `inputTransformers`（可能为空链），
        // 只靠 ChatService 那条链接入会漏掉它。已配平时返回**同一个实例**，零开销。
        // 见 transformers/ToolResultBalancingTransformer.kt。
        val requestMessages = gatedMessages.transforms(
            transformers = transformers,
            context = context,
            model = model,
            assistant = assistant,
            settings = settings,
            conversationModeInjectionIds = conversationModeInjectionIds,
            conversationLorebookIds = conversationLorebookIds,
            processingStatus = processingStatus,
            workspaceCwd = workspaceCwd,
            worldBookTimingSession = worldBookTimingSession,
            canReadDocuments = requestTools.any {
                it.name == app.androidrik.rikkahub.data.ai.tools.READ_DOCUMENT_TOOL
            },
        ).balancedForRequest()
        // 前缀分叉诊断：缓存**实际发送**的消息列表（即处理链之后的那份，单次请求差分才有意义）
        debugKey?.let { PromptDebugState.recordRequest(it, requestMessages) }

        var messages: List<UIMessage> = messages
        if (assistant.groupChatContext != null) {
            val reserve = assistant.maxTokens?.takeIf { it > 0 } ?: settings.toolContextBudget.effectiveReplyReserve
            val input = groupRequestTokens(requestMessages) + ToolSchemaSize.estimate(requestTools, provider, json)
            require(input.toLong() + reserve <= model.effectiveContextLength(settings).toLong()) {
                "群聊实际请求超出该成员模型预算，已停止发言；请先压缩或调整模型"
            }
        }
        val groupParameters = assistant.groupChatContext?.parameters
        val reasoningPreset = when {
            groupParameters?.modelId == model.id -> groupParameters.reasoningPreset
            groupParameters?.fallbackModelId == model.id -> groupParameters.fallbackReasoningPreset
            else -> resolveReasoningPreset(model, provider, assistant.reasoningPresetId)
        }
        val reasoningModel = when {
            groupParameters?.modelId == model.id -> model.copy(reasoningOverride = groupParameters.reasoningMapping)
            groupParameters?.fallbackModelId == model.id -> model.copy(reasoningOverride = groupParameters.fallbackReasoningMapping)
            else -> model
        }
        val params = TextGenerationParams(
            model = reasoningModel.withReasoningPreset(reasoningPreset),
            temperature = assistant.temperature,
            topP = assistant.topP,
            maxTokens = assistant.maxTokens,
            tools = requestTools,
            reasoningLevel = reasoningPreset?.level ?: assistant.reasoningLevel,
            customHeaders = buildList {
                addAll(assistant.customHeaders)
                addAll(model.customHeaders)
            },
            customBody = buildList {
                addAll(assistant.customBodies)
                addAll(model.customBodies)
            },
            sessionId = sessionId,
        )
        if (sharedMemory?.used == true || requestMessages.any { it.sharedMemoryUsed }) {
            sessionId?.let { extractionPrefixes.take(it) }
        } else if (settings.memoryExtraction.enabled && settings.memoryExtraction.reusePromptCache &&
            sessionId != null && provider is ProviderSetting.OpenAI &&
            params.effectiveCustomBody.all { it.key in setOf("enable_thinking", "thinking_budget", "reasoning_effort") } &&
            !memoryDisabled && assistant.enableMemory
        ) {
            extractionPrefixes.capture(sessionId, MemoryExtractionPrefixes.Prefix(
                provider, params, requestMessages.toList(), null, System.currentTimeMillis(),
            ))
        }
        if (stream) {
            withGenerationRetry(
                context,
                providerSetting = provider,
                settings = settings,
                processingStatus = processingStatus,
                maxRetries = retryBudgetOverride,
            ) { provider ->
                // 多步工具轮：上一步收尾写下的 finishedAt 若不清掉，实时 tok/s 的闸门
                // （loading && finishedAt == null）从这一步起恒为 false 不再显示，
                // 且 UI 会提前显示「终值」tok/s 卡片——新一步开始即清除
                messages.lastOrNull()?.takeIf { it.finishedAt != null }?.let { last ->
                    messages = messages.dropLast(1) + last.copy(finishedAt = null)
                    onUpdateMessages(messages, false)
                }
                // 快照：流中途失败时回滚已输出的部分内容，重试从干净状态重新生成
                val snapshot = messages
                // 本步 usage 单独记账（chunk 级 merge 是"新值替换"语义，只反映本步），
                // 与进入本步前的累计值相加得到全轮口径，见 TokenUsage.plus
                val roundBaseUsage = messages.last().usage ?: TokenUsage()
                var stepUsage: TokenUsage? = null
                var pendingUsageUpdate = false
                // 流结束语义：本次流是否见到 provider 的显式终止事件（[StreamChunk.Finish]：
                // `[DONE]` / `message_stop` / `response.completed` / 带 finishReason 的末块）。
                // 没有 = 裸断流（网关/中转提前切连接）——此前与「正常收尾」无法区分，整轮被当成功。
                var sawExplicitEnd = false
                var finishReason: String? = null
                var receivedAssistantContent = false
                // 每步一个 chunk 处理器（移植自上游 #1648）：内部维护 open text/reasoning/image 的
                // 索引与 toolCallId → part 的映射，通过 StringBuilder 缓冲合批后物化为不可变快照。
                val deepSeek = provider.isDeepSeekEndpoint
                val withdrawOnStreamRefusal = provider.withdrawDeepSeekStreamRefusal
                var streamRefused = false
                var withdrawn = false
                var chunkHandler = StreamChunkHandler(model = model, providerName = provider.name)
                val timeSource = TimeSource.Monotonic
                var lastDeltaFlushMark: kotlin.time.TimeMark? = null

                fun bufferedStreamSnapshot(): List<UIMessage> {
                    if (withdrawn) {
                        pendingUsageUpdate = false
                        messages = snapshot.withdrawDeepSeekReply(
                            messages.last(), model, provider.name, checkNotNull(finishReason), stepUsage,
                        )
                        return messages
                    }
                    var flushed = chunkHandler.flush(messages)
                    if (streamRefused) {
                        val last = flushed.last()
                        val clean = last.withoutRefusedToolCalls(snapshot.lastOrNull())
                        if (clean !== last) flushed = flushed.dropLast(1) + clean
                    }
                    if (pendingUsageUpdate && stepUsage != null) {
                        val last = flushed.lastOrNull()
                        if (last != null) {
                            flushed = flushed.dropLast(1) + last.copy(
                                usage = roundBaseUsage.accumulateRound(stepUsage!!),
                                // #2307：同一次写入顺带记「本步自己的 usage」——统计行的输入/
                                // 缓存要显示最近一次请求，而 usage 是整轮口径
                                lastUsage = stepUsage,
                            )
                        }
                        pendingUsageUpdate = false
                    }
                    messages = flushed
                    return flushed
                }

                suspend fun flushBufferedStream(coalescible: Boolean) {
                    onUpdateMessages(bufferedStreamSnapshot(), coalescible)
                    if (coalescible) {
                        lastDeltaFlushMark = timeSource.markNow()
                    }
                }

                // 思考退化护栏：调用内逐字重复 ⇒ 从内部中止本次流（抛出沿链取消上游 SSE 连接），
                // 已生成内容照常保留，由步骤循环收尾（见 [ThinkingDegenerationGuard]）。
                degenerationGuard?.onCallStarted()
                try {
                    try {
                        coroutineScope {
                            val input = Channel<StreamChunk>(capacity = 64)
                            val producer = launch {
                                try {
                                    sharedMemory?.verify()
                                    providerImpl.streamText(
                                        providerSetting = provider,
                                        messages = requestMessages,
                                        params = params
                                    ).collect { input.send(it) }
                                } catch (error: Throwable) {
                                    input.close(error)
                                } finally {
                                    input.close()
                                }
                            }

                            fun bufferChunk(chunk: StreamChunk) {
                                if (streamRefused) {
                                    (chunk as? StreamChunk.Usage)?.usage?.let { usage ->
                                        stepUsage = stepUsage.merge(usage)
                                        pendingUsageUpdate = true
                                    }
                                    return
                                }
                                if (deepSeek && chunk is StreamChunk.Finish &&
                                    isContentFilterTruncation(chunk.finishReason)
                                ) {
                                    streamRefused = true
                                    sawExplicitEnd = true
                                    finishReason = chunk.finishReason
                                    if (withdrawOnStreamRefusal) {
                                        withdrawn = true
                                        // Discard all pending builders, including unflushed tool arguments.
                                        chunkHandler = StreamChunkHandler(model = model, providerName = provider.name)
                                        return
                                    }
                                }
                                (chunk as? StreamChunk.Usage)?.usage?.let { usage ->
                                    stepUsage = stepUsage.merge(usage)
                                    pendingUsageUpdate = true
                                }
                                if (chunk.hasGenerationContent()) {
                                    receivedAssistantContent = true
                                }
                                // "unknown" 是 chat/completions 解析层「字段缺失」的占位，归一成 null
                                (chunk as? StreamChunk.Finish)?.finishReason
                                    ?.takeIf { it.isNotBlank() && it != "unknown" }
                                    ?.let { finishReason = it }
                                chunkHandler.accept(messages, chunk)
                                // 显式结束标记由 handler 记录（本次流已处理过 Finish）
                                if (chunkHandler.finished) sawExplicitEnd = true
                            }

                            // Once refused, a transport error after the terminal frame cannot turn
                            // this request into a retryable partial answer. Still honor cancellation.
                            fun checkStreamEnd(error: Throwable?) {
                                if (error == null) return
                                if (!streamRefused || error is CancellationException || error is SharedMemoryChanged || error is Error) {
                                    throw error
                                }
                            }

                            suspend fun processChunk(chunk: StreamChunk) {
                                val wasRefused = streamRefused
                                bufferChunk(chunk)
                                if (streamRefused) {
                                    if (!wasRefused) flushBufferedStream(coalescible = false)
                                    return
                                }
                                // 判定放在**本条已并入缓冲且遇命中即先冲刷**之后：断流不丢已生成内容
                                val deltaVerdict = degenerationGuard?.onDelta(chunk.toGuardDelta())
                                if (deltaVerdict is ThinkingDegenerationGuard.Verdict.Repeating) {
                                    flushBufferedStream(coalescible = true)
                                    Log.w(
                                        TAG,
                                        "generateInternal: thinking degeneration (${deltaVerdict.rule}, " +
                                            "repeated=${deltaVerdict.repeated}), cutting this call",
                                    )
                                    throw ThinkingDegenerationCut
                                }
                            }

                            var receivedAnyChunk = false
                            var lastActivityMark = timeSource.markNow()

                            try {
                                var open = true
                                while (open) {
                                    val intervalMs = adaptiveStreamBatchIntervalMs(chunkHandler.activeContentChars)
                                    val remaining = lastDeltaFlushMark?.let {
                                        (intervalMs - it.elapsedNow().inWholeMilliseconds).coerceAtLeast(0L)
                                    } ?: 0L
                                    val hasPending = chunkHandler.hasBufferedChanges || pendingUsageUpdate
                                    val streamSettings = provider.retryOption ?: settings.retrySetting
                                    val idleLimitMs = if (receivedAnyChunk) {
                                        midStreamIdleTimeoutMs ?: streamSettings.streamIdleTimeoutMillis
                                    } else {
                                        firstChunkIdleTimeoutMs ?: streamSettings.firstChunkTimeoutMillis
                                    }
                                    val idleRemainingMs = if (idleLimitMs > 0L) {
                                        (idleLimitMs - lastActivityMark.elapsedNow().inWholeMilliseconds).coerceAtLeast(0L)
                                    } else {
                                        Long.MAX_VALUE
                                    }
                                    select<Unit> {
                                        if (hasPending) {
                                            onTimeout(remaining) {
                                                flushBufferedStream(coalescible = true)
                                            }
                                        } else if (idleLimitMs > 0L) {
                                            onTimeout(idleRemainingMs) {
                                                val phase = if (receivedAnyChunk) "mid-stream" else "first-chunk"
                                                Log.w(
                                                    TAG,
                                                    "generateInternal: stream idle timeout during $phase (${idleLimitMs}ms)",
                                                )
                                                if (streamRefused) open = false
                                                else throw StreamIdleTimeoutException(phase = phase, timeoutMs = idleLimitMs)
                                            }
                                        }
                                        input.onReceiveCatching { received ->
                                            val first = received.getOrNull()
                                            if (first == null) {
                                                if (chunkHandler.hasBufferedChanges || pendingUsageUpdate) {
                                                    flushBufferedStream(coalescible = true)
                                                }
                                                checkStreamEnd(received.exceptionOrNull())
                                                open = false
                                                return@onReceiveCatching
                                            }

                                            var current: StreamChunk? = first
                                            while (current != null) {
                                                val chunk = current
                                                receivedAnyChunk = true
                                                lastActivityMark = timeSource.markNow()
                                                processChunk(chunk)
                                                if (chunk.isCoalescibleStreamChunk()) {
                                                    val currentInterval = adaptiveStreamBatchIntervalMs(chunkHandler.activeContentChars)
                                                    val elapsed = lastDeltaFlushMark?.elapsedNow()?.inWholeMilliseconds
                                                    if (elapsed == null || elapsed >= currentInterval) {
                                                        flushBufferedStream(coalescible = true)
                                                        current = null
                                                    } else {
                                                        val next = input.tryReceive()
                                                        current = if (next.isSuccess) {
                                                            next.getOrThrow()
                                                        } else {
                                                            if (next.isClosed) {
                                                                if (chunkHandler.hasBufferedChanges || pendingUsageUpdate) {
                                                                    flushBufferedStream(coalescible = true)
                                                                }
                                                                checkStreamEnd(next.exceptionOrNull())
                                                                open = false
                                                            }
                                                            null
                                                        }
                                                    }
                                                } else {
                                                    if (chunkHandler.hasBufferedChanges || pendingUsageUpdate) {
                                                        flushBufferedStream(coalescible = false)
                                                    }
                                                    current = null
                                                }
                                            }
                                        }
                                    }
                                }
                            } finally {
                                if (!currentCoroutineContext().isActive) {
                                    // 先停生产者，再接收其已入队的有限尾部；不再触发 emit 或护栏。
                                    withContext(NonCancellable) {
                                        producer.cancelAndJoin()
                                        while (true) {
                                            val queued = input.tryReceive().getOrNull() ?: break
                                            bufferChunk(queued)
                                        }
                                    }
                                } else {
                                    producer.cancel()
                                }
                                input.cancel()
                            }
                        }
                    } catch (e: ThinkingDegenerationCut) {
                        // 护栏主动断流：不是失败——不回滚快照、不重试、不 fallback，
                        // 与另外三个护栏的「优雅停止」同款（停止提示由步骤循环发出）
                    }
                    // Only output from THIS request counts: an earlier tool result or continuation
                    // must not turn a completely empty 200 response into success.
                    requireAssistantResponse(receivedAssistantContent, finishReason)
                    if (!receivedAssistantContent && isContentFilterTruncation(finishReason) &&
                        messages.lastOrNull()?.role != MessageRole.ASSISTANT
                    ) {
                        messages = messages + UIMessage(
                            role = MessageRole.ASSISTANT, parts = emptyList(), modelId = model.id,
                        )
                    }
                    // 流正常收尾：把「结束状态」写到末尾助手消息上（裸断流也会走到这里，
                    // 区别只在 sawExplicitEnd）。续写成功会再次覆写，故不需要额外的清除逻辑。
                    messages = messages.markLastFinish(finishReason, incomplete = !sawExplicitEnd)
                    if (!sawExplicitEnd) {
                        Log.w(
                            TAG,
                            "stream ended without explicit terminator (bare EOF)" +
                                " — content may be truncated (finishReason=$finishReason)"
                        )
                    }
                    onUpdateMessages(messages, false)
                } catch (e: Throwable) {
                    if (e is SharedMemoryChanged) throw e
                    if (e is CancellationException) {
                        // flush 到局部变量不足以保存：取消后的 emit/flowOn 无法交付。
                        // 即使最后一次 flush 已发生，快照也可能仍在 Flow channel 中。
                        messages = bufferedStreamSnapshot()
                        withContext(NonCancellable) {
                            onStreamInterrupted(messages)
                        }
                        throw e
                    }
                    if (deepSeek && e.isDeepSeekInputRejection()) {
                        messages = snapshot.withdrawDeepSeekReply(messages.last(), model, provider.name, "content_filter", stepUsage)
                        onUpdateMessages(messages, false)
                        return@withGenerationRetry
                    }
                    // 兜底：若异常处理前缓冲中仍有未物化增量（如非缓冲分支抛错），先合入 messages 以保留完整草稿
                    if (chunkHandler.hasBufferedChanges) {
                        messages = chunkHandler.flush(messages)
                    }
                    val plan = provider.retryOption ?: settings.retrySetting
                    // #1812 分流：已流式输出可见内容后断开 → 保留为草稿（不再回滚清空）；
                    // 阈值可配（partialOutputMinChars），防呆下限 1（避免误配 0/负数把零输出也当半截）
                    if (e !is EmptyGenerationResponseException && plan.keepPartialOnFailure &&
                        (!plan.retryAfterPartial || e.isAmbiguousGenerationTimeout()) &&
                        isPartialOutput(messages, plan.partialOutputMinChars.coerceAtLeast(1))
                    ) {
                        throw GenerationPartialFailureException(e, messages)
                    }
                    messages = snapshot
                    onUpdateMessages(messages, false)
                    throw e
                }
            }
        } else {
            withGenerationRetry(
                context,
                providerSetting = provider,
                settings = settings,
                processingStatus = processingStatus,
                maxRetries = retryBudgetOverride,
            ) { provider ->
                // 同流式路径：清上一步的 finishedAt + usage 按全轮口径累计
                messages.lastOrNull()?.takeIf { it.finishedAt != null }?.let { last ->
                    messages = messages.dropLast(1) + last.copy(finishedAt = null)
                    onUpdateMessages(messages, false)
                }
                val snapshot = messages
                val roundBaseUsage = messages.last().usage ?: TokenUsage()
                try {
                    sharedMemory?.verify()
                    val result = providerImpl.generateText(
                        providerSetting = provider,
                        messages = requestMessages,
                        params = params,
                    )
                    if (provider.isDeepSeekEndpoint && isContentFilterTruncation(result.finishReason)) {
                        messages = snapshot.withdrawDeepSeekReply(
                            messages.last(), model, provider.name, checkNotNull(result.finishReason), result.usage,
                        )
                        onUpdateMessages(messages, false)
                        return@withGenerationRetry
                    }
                    messages = messages.handleTextGenerationResult(
                        result = result,
                        model = model,
                        providerName = provider.name,
                    )
                    result.usage?.let { usage ->
                        messages = messages.mapIndexed { index, message ->
                            if (index == messages.lastIndex) {
                                message.copy(
                                    usage = roundBaseUsage.accumulateRound(usage),
                                    // #2307：本次请求自己的 usage（同流式路径同一语义）
                                    lastUsage = usage,
                                )
                            } else {
                                message
                            }
                        }
                    }
                    requireAssistantResponse(
                        receivedContent = result.message.role == MessageRole.ASSISTANT &&
                            result.message.parts.hasGenerationContent(),
                        finishReason = result.finishReason,
                    )
                    // 非流式：整包返回（要么完整要么抛错）⇒ 不存在裸断流，只记 finish_reason
                    messages = messages.markLastFinish(
                        reason = result.finishReason?.takeIf { it.isNotBlank() && it != "unknown" },
                        incomplete = false,
                    )
                    onUpdateMessages(messages, false)
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    if (provider.isDeepSeekEndpoint && e.isDeepSeekInputRejection()) {
                        messages = snapshot.withdrawDeepSeekReply(messages.last(), model, provider.name, "content_filter", null)
                        onUpdateMessages(messages, false)
                        return@withGenerationRetry
                    }
                    messages = snapshot
                    onUpdateMessages(messages, false)
                    throw e
                }
            }
        }
        // A new turn may append its assistant only when the first response arrives.
        // Bind after success so failed/cancelled requests never become extraction evidence.
        sessionId?.let { id ->
            messages.lastOrNull()?.takeIf {
                it.role == MessageRole.ASSISTANT && !it.finishIncomplete && !isContentFilterTruncation(it.finishReason)
            }?.let {
                extractionPrefixes.bindReply(id, it.id)
            }
        }
    }

    /**
     * 把本次流的结束状态写到**末尾助手消息**上（见 [UIMessage.finishReason] / [UIMessage.finishIncomplete]）。
     *
     * 只动末尾一条：流式期间新增的输出永远落在末尾助手消息（同角色 chunk 追加），
     * 与 [UIMessage.finishIncomplete] 的「最后一次流的结束状态」语义一致。
     */
    private fun List<UIMessage>.markLastFinish(reason: String?, incomplete: Boolean): List<UIMessage> {
        val last = lastOrNull() ?: return this
        if (last.role != MessageRole.ASSISTANT) return this
        return dropLast(1) + last.copy(finishReason = reason, finishIncomplete = incomplete)
    }


    /**
     * 翻译生成（批次 10 拆出，见 [TranslationGenerator]）：公开签名不变，
     * 唯一外部调用方 ChatService 经此委托。
     */
    fun translateText(
        settings: Settings,
        sourceText: String,
        targetLanguage: Locale,
        onStreamUpdate: ((String) -> Unit)? = null
    ): Flow<String> = translationGenerator.translateText(settings, sourceText, targetLanguage, onStreamUpdate)
}


/**
 * #1812：半截输出失败信号——以异常为载体把「已流式合并的半截消息」交给上层落草稿。
 *
 * [withGenerationRetry] 识别该类型直接上抛（不重试）；ChatService catch 后保留候选草稿。
 */
class GenerationPartialFailureException(
    cause: Throwable,
    val partialMessages: List<UIMessage>,
) : Exception(cause)

/** A valid HTTP response with no assistant output is a failure, not a successful user message. */
internal class EmptyGenerationResponseException : java.io.IOException(
    "The model returned an empty response. Please retry or choose another model."
)

/**
 * 模型发出了本回合工具表里没有的调用（来源门控装配，如重生成轮不装配 phone_use 但
 * 历史候选里带着旧调用）。不视为工具执行故障：onFailure 对它回填不带堆栈的单行错误，
 * 轮次照常继续，由 loopGuard 的 markFailed 兜住反复重试。
 */
internal class ToolNotAvailableException(message: String) : IllegalStateException(message)


private fun List<UIMessagePart>.hasGenerationContent(): Boolean =
    !isEmptyUIMessage() || any { it is UIMessagePart.Reasoning && it.metadata != null }

/** 该流式事件是否带来**可渲染内容**（用于整步「空响应」判定，口径与 `StreamChunk` 的内容事件一致）。 */
private fun StreamChunk.hasGenerationContent(): Boolean = when (this) {
    is StreamChunk.TextDelta -> text.isNotBlank()
    is StreamChunk.ReasoningDelta -> text.isNotBlank() || metadata != null
    is StreamChunk.ToolCallStart, is StreamChunk.ToolCallDelta, is StreamChunk.ToolCallEnd,
    is StreamChunk.ToolCallOutput -> true
    is StreamChunk.ServerToolStart, is StreamChunk.ServerToolInputDelta,
    is StreamChunk.ServerToolInputEnd, is StreamChunk.ServerToolEnd -> true

    is StreamChunk.ImageStart, is StreamChunk.ImageDelta, is StreamChunk.ImageSnapshot -> true
    else -> false
}

/**
 * 把流式事件归一成 [ThinkingDegenerationGuard] 认识的 delta 形态。
 *
 * 护栏只看「文本/推理增量」与「是否有工具增量」，故推理增量直接映射成 Text——
 * 两者在 `onDelta` 里被拼进同一个字符串比较，语义等价。
 */
private fun StreamChunk.toGuardDelta(): UIMessage? {
    val parts: List<UIMessagePart> = when (this) {
        is StreamChunk.TextDelta -> listOf(UIMessagePart.Text(text))
        is StreamChunk.ReasoningDelta -> listOf(UIMessagePart.Text(text))
        is StreamChunk.ToolCallStart -> listOf(
            UIMessagePart.Tool(toolCallId = id, toolName = toolName, input = "", output = emptyList())
        )

        is StreamChunk.ToolCallDelta -> listOf(
            UIMessagePart.Tool(toolCallId = id, toolName = "", input = inputDelta, output = emptyList())
        )

        is StreamChunk.ToolCallEnd -> listOf(
            UIMessagePart.Tool(toolCallId = id, toolName = "", input = "", output = emptyList())
        )

        is StreamChunk.ToolCallOutput -> listOf(
            UIMessagePart.Tool(toolCallId = id, toolName = "", input = "", output = emptyList())
        )

        is StreamChunk.ServerToolStart -> listOf(
            UIMessagePart.Tool(toolCallId = id, toolName = toolName, input = "", output = emptyList())
        )

        is StreamChunk.ServerToolInputDelta -> listOf(
            UIMessagePart.Tool(toolCallId = id, toolName = "", input = inputDelta, output = emptyList())
        )

        is StreamChunk.ServerToolInputEnd -> listOf(
            UIMessagePart.Tool(toolCallId = id, toolName = "", input = "", output = emptyList())
        )

        is StreamChunk.ServerToolEnd -> listOf(
            UIMessagePart.Tool(toolCallId = id, toolName = "", input = "", output = emptyList())
        )

        else -> return null
    }
    return UIMessage(role = MessageRole.ASSISTANT, parts = parts)
}

internal fun requireAssistantResponse(receivedContent: Boolean, finishReason: String?) {
    // Preserve explicit safety outcomes so the UI can explain them without retrying the same prompt.
    if (!receivedContent && !isContentFilterTruncation(finishReason)) throw EmptyGenerationResponseException()
}

/** 半截输出判定默认阈值：过滤 reasoning 后最后一条 assistant 消息可见 Text ≥ 该值视为「已产生有效输出」。 */
private const val PARTIAL_OUTPUT_THRESHOLD_CHAR = 50

/** 是否达到「半截输出」判定线：仅看最后一条 assistant 消息的可见 Text（reasoning 不计入）。 */
internal fun isPartialOutput(
    messages: List<UIMessage>,
    minChars: Int = PARTIAL_OUTPUT_THRESHOLD_CHAR,
): Boolean {
    val last = messages.lastOrNull() ?: return false
    if (last.role != MessageRole.ASSISTANT) return false
    val visibleChars = last.parts.sumOf { part ->
        if (part is UIMessagePart.Text) part.text.length else 0
    }
    return visibleChars >= minChars
}

/** 根据当前活跃字符规模自适应调整流前合批刷新间隔，长回复降低全链调度频率。 */
internal fun adaptiveStreamBatchIntervalMs(activeChars: Int): Long = when {
    activeChars < 4_000 -> 50L
    activeChars < 16_000 -> 80L
    else -> 120L
}

private fun StreamChunk.isCoalescibleStreamChunk(): Boolean =
    this is StreamChunk.TextDelta ||
        this is StreamChunk.ReasoningDelta ||
        this is StreamChunk.ToolCallDelta ||
        this is StreamChunk.ServerToolInputDelta ||
        this is StreamChunk.ImageDelta ||
        this is StreamChunk.Usage

internal const val DEFAULT_FIRST_CHUNK_IDLE_TIMEOUT_MS = 300_000L
internal const val DEFAULT_MID_STREAM_IDLE_TIMEOUT_MS = 90_000L

/** 流式连接长时间无任何数据到达时由分段看门狗抛出（继承 IOException 以接入重试与半截草稿保留）。 */
class StreamIdleTimeoutException(
    val phase: String,
    val timeoutMs: Long,
) : java.io.IOException("Stream stalled during $phase for ${timeoutMs}ms")

/**
 * 用工具自带的**外层上限**包一层 [withTimeout]（见 [Tool.executionTimeoutMillis]）。
 *
 * `null` = 工具自管超时（如 `dispatch_subagent` 阻塞等整轮子代理、`workspace_shell` 自带
 * 命令超时与进程树杀法），外层不介入。
 *
 * **超时转成普通异常而不是让 [TimeoutCancellationException] 逃出去**：后者**是**
 * `CancellationException` 的子类，而工具执行的 `onFailure` 里对 `CancellationException`
 * 一律**原样上抛**（那是「用户停止生成」的语义，必须传播）——若直接放行，超时会被误当成
 * 用户停止：既没有可见的错误输出给模型，也不会被 LoopGuard 记成失败。故这里主动换成
 * `IllegalStateException`，走「工具执行失败」的既有通路（错误文本回填上下文 + 记失败）。
 */
internal fun requiresSharedMemoryWriteApproval(
    permissionMode: SessionPermissionMode,
    sawSharedMemory: Boolean,
    toolName: String,
    action: String?,
): Boolean = permissionMode != SessionPermissionMode.PLAN &&
    sawSharedMemory &&
    toolName == ENTRY_MEMORY_TOOL &&
    action in setOf("create", "edit")

internal suspend fun executeToolWithTimeout(
    tool: Tool,
    args: JsonElement,
    block: suspend (JsonElement) -> List<UIMessagePart>,
): List<UIMessagePart> {
    val limit = tool.executionTimeoutMillis ?: return block(args)
    return try {
        withTimeout(limit) { block(args) }
    } catch (e: TimeoutCancellationException) {
        throw IllegalStateException(
            "Tool ${tool.name} timed out after ${limit / 1000}s without returning a result. " +
                "Narrow the request, pass a smaller timeout if the tool supports one, or retry.",
            e,
        )
    }
}
