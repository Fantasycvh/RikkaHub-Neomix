package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.GenerationChunk
import app.androidrik.rikkahub.data.ai.GenerationHandler
import app.androidrik.rikkahub.data.ai.MidTurnCompressionOutcome
import app.androidrik.rikkahub.data.ai.MidTurnCompressionRequest
import app.androidrik.rikkahub.data.ai.ProviderRequestObserver
import app.androidrik.rikkahub.data.ai.UsageSource
import app.androidrik.rikkahub.data.ai.UsageTag
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow

/** Only invocation-local state belongs here. The caller owns the Job and handles the result. */
internal class ChatGenerationRunner(
    private val sessionStore: ChatSessionStore,
    private val generationHandler: GenerationHandler,
    private val generationRequestFactory: ChatGenerationRequestFactory,
    private val workspaceNoticeInbox: WorkspaceNoticeInbox,
    private val schedulePhoneUseApprovalTimeout: (Uuid, String) -> Unit,
    private val consumeSteering: suspend (ConversationSession, String, List<UIMessage>) -> List<UIMessage>,
) {
    suspend fun generate(
        session: ConversationSession,
        base: PreparedGenerationBase,
        options: ChatGenerationOptions,
        prepared: PreparedChatGeneration,
        turnCompression: TurnCompression,
        groupRequestObserver: ProviderRequestObserver?,
    ): Flow<GenerationChunk> {
        val conversationId = session.id
        val conversation = prepared.conversation
        val generationOwner = prepared.generationOwner
        val messageRange = options.messageRange
        val groupContext = base.groupContext
        val assistant = base.assistant
        // 重新生成走「候选分支」语义：基线不含目标节点，而中途压缩要改写压缩边界，
        // 与分支回退/候选替换互相干扰。有明确范围的重生成关闭中途压缩
        // （轮前自动压缩同样已跳过，见上面的 maybeAutoCompress 调用处）。
        val midTurnCompress: (suspend (MidTurnCompressionRequest) -> MidTurnCompressionOutcome)? =
            if (messageRange != null || groupContext != null) null else turnCompression::compressMidTurn

        return generationHandler.generateText(
            settings = base.settings,
            model = base.model,
            debugKey = conversationId.toString(),
            // 提示缓存/账号类提供商的会话键（对齐上游 #2186 的 prompt_cache_key 语义）
            sessionId = conversationId.toString(),
            // Phone Use 回合授权：同一轮跨审批续跑时不再弹卡
            phoneUseApprovedForTurn = session.phoneUseApprovedForTurn,
            onPhoneUseApprovalPending = { toolCallId ->
                schedulePhoneUseApprovalTimeout(conversationId, toolCallId)
            },
            processingStatus = session.processingStatus,
            // 护栏取自 session（不是在此处新建）：一次「轮」会跨多次 generateText——
            // 工具审批让循环 break 等用户，批准后是新的调用续跑同一轮。挂在 session 上才能
            // 跨审批累积，并在新一轮用户消息/重新生成时由会话 reset（见 ToolCallLoopGuard）。
            loopGuard = session.toolLoopGuard,
            ruleEngine = session.ruleEngine,
            workspaceBudget = session.workspaceTurnBudget,
            // Phone Use 单轮步数：与 workspace 同款挂 session，跨审批续跑累积
            phoneUseBudget = session.phoneUseTurnBudget,
            // goal 连跑（批次 1）：与护栏家族同款挂 session，跨审批续跑累积；
            // 轮末自唤醒与上限判定在 GenerationHandler 的唯一自然出口
            goalRun = session.goalRun,
            // 思考退化护栏（家族第四员）：同上取 session 上的实例，跨审批续跑累积
            thinkingGuard = session.thinkingGuard,
            // 上下文预算守卫（design-tool-context-gate §6）：无累积状态，调用点直接新建。
            // 自动压缩/条数上限仍是第一道线；本守卫只管工具循环内部增长撞到
            // 「剩余 <4K」的优雅停止（与 B 闸 90% 硬限互补：B 管请求前，C 管执行中）
            contextGuard = prepared.contextGuard,
            // 回写基线：**全量**消息（与 messageNodes 索引对齐，updateCurrentMessages 依赖此对齐）；
            // 重生成历史时取指定范围。注意不要把「发送窗口」当基线——检查点合成消息会被误持久化，
            // 且窗口与 messageNodes 索引错位会覆盖边界内的历史节点。
            messages = prepared.generationMessages,
            worldBookTimingSession = prepared.worldBookTimingSession,
            // 发送窗口：压缩时 = 检查点合成消息 + 边界后原文（design §4.1 三边界对齐）；
            // 重生成历史时传 null（= 与 messages 相同）——保持原始轨迹，压缩不改变重生成语义。
            // 传「可重算的窗口描述」而非冻结列表：生成循环内每步对 live messages 重算，
            // 本回合工具调用的结果才能进入上下文（否则模型重复调用同一工具）。
            // 重生成历史时传 null（走完整轨迹，压缩不改变重生成语义）。
            compressionWindow = prepared.compressionWindow,
            // 中途自动压缩（上游 bcc649abc）：普通发送路径才启用，重生成一律 null（见闭包定义）。
            midTurnCompress = midTurnCompress,
            // 输入超窗反应式兜底（§3.1）：普通发送路径才启用，重生成一律 null（同款理由）
            contextOverflowRecover = if (messageRange != null || groupContext != null) null else turnCompression::recoverContextOverflow,
            // 压缩成功后检查点边界变了：窗口按会话内存态重算（压缩的提交段是同步写：
            // updateConversationState 已生效，故这里一定拿得到新检查点）。null 时框架保留旧窗口。
            refreshCompressionWindow = if (messageRange != null) {
                null
            } else {
                { sessionStore.currentConversation(conversationId).compressionWindow() }
            },
            assistant = assistant,
            conversationSystemPrompt = conversation.customSystemPrompt,
            conversationModeInjectionIds = conversation.modeInjectionIds,
            conversationLorebookIds = conversation.lorebookIds,
            workspaceCwd = conversation.workspaceCwd,
            // 收尾闸门：随本轮队列项带入（sendQueuedMessage），用户发起的轮次恒为 null
            loopGate = session.turnLoopGate,
            memoryDisabled = conversation.memoryDisabled,
            frozenAnchorIds = prepared.frozenAnchorIds,
            frozenFileAnchorIds = generationRequestFactory.freezeFileAnchors(assistant, conversation),
            // GenerationHandler logs the actual shared plan; no second selection/tokenization for logs.
            memories = prepared.loadedMemories + prepared.sharedMemory?.entries.orEmpty(),
            sharedMemory = prepared.sharedMemory,
            inputTransformers = prepared.transformerChains.inputTransformers,
            outputTransformers = prepared.transformerChains.outputTransformers,
            // 工具装配集中到 ChatToolFactory（记忆 + 搜索 + 本地 + 对话 + 工作区 + 技能 + MCP）；
            // 已在上面取好并计时（assembledTools）
            tools = prepared.assembledTools,
            maxSteps = prepared.maxSteps,
            initialRecoveryHint = options.initialRecoveryHint,
            // 已完成工具结果的**取消安全落点**（见 GenerationHandler 的 `onMessagesCommitted`）：
            // emit 走 flow/flowOn，生成协程一被取消就送不到本方法的 collect 端
            // ⇒ 把「已回填」的快照先记在 session 上，停止路径能补进内存态。
            consumeStepNotices = if (messageRange == null && groupContext == null) {
                { live -> if (session.backgroundTaskOwner == generationOwner) workspaceNoticeInbox.atStep(session, live) else live }
            } else null,
            consumeMidTurnSteering = if (messageRange == null && groupContext == null) {
                { live -> consumeSteering(session, generationOwner, live) }
            } else null,
            onMessagesCommitted = { committed ->
                session.lastCommittedMessages.value = committed
            },
            onStreamInterrupted = { interrupted ->
                session.interruptedStreamMessages.value = interrupted
            },
            // 用量流水的归属：聊天主流程（含工具调用的每一步、每次重试）
            usageTag = UsageTag(
                UsageSource.CHAT,
                assistantId = assistant.id,
                conversationId = conversationId,
            ),
            emitIncrementalUpdates = true,
            requestObserver = groupRequestObserver,
        )
    }
}
