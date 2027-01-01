package app.androidrik.rikkahub.service

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import app.androidrik.rikkahub.data.ai.GoalRunController
import app.androidrik.rikkahub.data.ai.LoopGateConfig
import app.androidrik.rikkahub.data.ai.LoopGuardSensitivity
import app.androidrik.rikkahub.data.ai.RuleEngine
import app.androidrik.rikkahub.data.ai.RuleReminderSensitivity
import app.androidrik.rikkahub.data.ai.ThinkingDegenerationGuard
import app.androidrik.rikkahub.data.ai.ToolCallLoopGuard
import app.androidrik.rikkahub.data.ai.guardThresholds
import app.androidrik.rikkahub.data.datastore.DEFAULT_PHONE_USE_TURN_MAX_STEPS
import app.androidrik.rikkahub.data.datastore.DEFAULT_WORKSPACE_TURN_BUDGET_CHARS
import app.androidrik.rikkahub.data.datastore.DEFAULT_WORKSPACE_TURN_MAX_STEPS
import app.androidrik.rikkahub.data.ai.PhoneUseTurnBudget
import app.androidrik.rikkahub.data.ai.WorkspaceTurnBudget
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.worldbook.WorldBookTimingSession
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupDiscussionState
import java.util.concurrent.atomic.AtomicInteger
import kotlin.uuid.Uuid

private const val TAG = "ConversationSession"
private const val IDLE_TIMEOUT_MS = 5_000L

/** 用于列表定位的原子快照。审批可以先注册 Job 再等待上一份决策落盘，不能借用旧 Job 的回复。 */
internal data class ReplyViewport(
    val job: Job,
    val messageId: Uuid?,
    val existingReplyId: Uuid?,
) {
    val continuing: Boolean get() = messageId != null && messageId == existingReplyId
}

/** Per-turn immutable evidence deduplication key: `(runId, state, receipts)`. */
internal data class ScheduledMemoryEvidenceSnapshot(
    val runId: String,
    val state: String,
    val receipts: String,
)

/** Per-turn identity and streaming evidence cache. Reference identity (`===`) isolates late writes across turns. */
internal class ConversationTurn(
    val owner: String,
) {
    // Survives an approval resume, but never a background wake-up or a new turn.
    var interactiveReply = false

    @Volatile
    var lastScheduledMemoryEvidence: ScheduledMemoryEvidenceSnapshot? = null

    private val stoppedScheduledMemoryRunIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun isScheduledMemoryTrackingStopped(runId: String): Boolean =
        runId in stoppedScheduledMemoryRunIds

    fun stopScheduledMemoryTracking(runId: String) {
        stoppedScheduledMemoryRunIds.add(runId)
    }
}

class ConversationSession(
    val id: Uuid,
    initial: Conversation,
    private val scope: CoroutineScope,
    private val onIdle: (Uuid) -> Unit,
    private val onGenerationFinished: (Uuid, Throwable?) -> Unit = { _, _ -> },
    /**
     * 某一轮**被取消**（而不是正常结束）时回调，参数是该轮的后台任务归属令牌。
     *
     * 挂在这里而不是挂 `stopGeneration`：取消生成协程的入口不止一个（点停止、插队发送、
     * 重新生成、继续生成、`setJob(cancelPrevious = true)` 顶掉前任、会话清理），
     * 但它们**都会取消 Job**；Job 完成回调是唯一同时覆盖全部路径且发生在「确实停了之后」
     * 的挂点（在取消发起处收尾会漏掉「工具正在启动进程」那个窗口）。
     */
    private val onTurnCancelled: (String) -> Unit = {},
    /** LoopGuard 灵敏度档位（设置 → 通用 → 护栏与预算）；标准档 = 原写死行为 */
    loopGuardSensitivity: LoopGuardSensitivity = LoopGuardSensitivity.STANDARD,
    /**
     * LoopGuard「成功重复阈值」自定义覆盖（0 = 跟随档位）。用户决议 2026-10-31：
     * 档位粒度满足不了「同参数调用其实是有意重复」的使用形态，允许把成功阈值单独调高；
     * 使用自定义阈值时同步扩大窗口。
     */
    loopGuardRepeatLimit: Int = 0,
    /** 规则提醒（探索/落地守卫）开关与档位（设置 → 通用 → 护栏与预算），默认开 */
    ruleReminderEnabled: Boolean = true,
    ruleReminderSensitivity: RuleReminderSensitivity = RuleReminderSensitivity.STANDARD,
    /** workspace_* 单轮输出预算（字符）与步数上限 */
    turnBudgetChars: Int = DEFAULT_WORKSPACE_TURN_BUDGET_CHARS,
    turnBudgetSteps: Int = DEFAULT_WORKSPACE_TURN_MAX_STEPS,
    /** Phone Use 单轮步数上限 */
    phoneUseTurnMaxSteps: Int = DEFAULT_PHONE_USE_TURN_MAX_STEPS,
    /** 正式聊天提供实时配置；测试等调用方可继续使用上方固定参数。 */
    loopGuardConfigurationProvider: (() -> ToolCallLoopGuard.Configuration)? = null,
) {
    // 待发消息队列（生成期间入队，当前轮次结束后自动派发）
    val messageQueue = MessageQueue()
    @Volatile internal var groupReplyRound: GroupReplyRound? = null
    @Volatile internal var groupDiscussionSession: GroupDiscussionSession? = null
    val groupDiscussionState = MutableStateFlow<GroupDiscussionState?>(null)

    // 从队列取出到写入会话历史之间，附件仍需作为有效引用保留。
    @Volatile
    var submittingMessage: QueuedMessage? = null
        internal set

    @Volatile internal var deleting: Boolean = false
    // 会话状态
    val state = MutableStateFlow(initial)

    /**
     * **已完成工具结果的取消安全落点**（见 `GenerationHandler.generateText` 的
     * `onMessagesCommitted` 与 `ChatService.stopGeneration`）。
     *
     * 为什么需要：工具结果回填后要靠 `emit` 才能进入 [state]，而这条链路（`flow`/`flowOn`
     * 的 channel → collect 端）在生成协程被取消时必然断掉——`withContext(NonCancellable)`
     * 包 `emit` 不行（`flow {}` 会抛 Flow invariant），`channelFlow` 的缓冲值也不会再被
     * 已取消的 collector 取走。于是「工具已算完、随即被取消」的那一份结果会从内存态里消失，
     * `persistStoppedGeneration` 落库的仍是旧内容。
     *
     * 语义：**最近一次工具回填的快照**（每次回填覆盖；新一轮生成开始时清空）。
     * 停止路径把它交给 [Conversation.withRestoredToolOutputs]——那里**只补**快照里已完成、
     * 而内存态还没执行的工具结果，绝不覆盖正文，因此「快照旧 / 内存新」的混合状态也安全。
     * 所以这里不需要「送达即清空」的时序配合：快照只增补，不会把正文改回去。
     */
    val lastCommittedMessages = MutableStateFlow<List<UIMessage>?>(null)
    /** 取消后的流式尾部快照；停止路径等待生成 Job 后再合并，避免旧显示缓冲覆盖它。 */
    val interruptedStreamMessages = MutableStateFlow<List<UIMessage>?>(null)

    // 原子引用计数
    private val refCount = AtomicInteger(0)

    // 处理状态（如 OCR 识别中）
    val processingStatus = MutableStateFlow<String?>(null)

    // 按消息 id 定位本轮回复，重生成旧节点/切换分支时也不能误显示末条消息。
    val replyMessageId = MutableStateFlow<Uuid?>(null)
    internal val replyViewport = MutableStateFlow<ReplyViewport?>(null)

    /** 保留停止生成和悬浮窗使用的 replyMessageId，列表独立校验任务归属。 */
    @Synchronized
    internal fun publishReplyViewport(viewport: ReplyViewport) {
        if (viewport.job === getJob()) replyViewport.value = viewport
    }
    val generationStartedAt = MutableStateFlow<Long?>(null)
    val turnRevision = MutableStateFlow(0L)

    /** Frozen worldbook clock/effects survive approval pauses within the same user turn. */
    @Volatile private var worldBookTimingSession: WorldBookTimingSession? = null

    internal suspend fun worldBookTimingForTurn(create: suspend () -> WorldBookTimingSession): WorldBookTimingSession =
        worldBookTimingSession ?: create().also { worldBookTimingSession = it }

    /**
     * 工具调用失控护栏（见 `data/ai/ToolCallLoopGuard.kt`）。
     *
     * 放在 session 上而不是 `generateText` 内部：一次「轮」会跨多次 `generateText`——
     * 工具审批会让循环 break 等用户，点批准后是**新的**调用续跑同一轮（真机实测每次都
     * 重新 `start step #0`）。挂在 session 上才能跨审批累积，由 ChatService 在
     * **新一轮用户消息 / 重新生成**时 [ToolCallLoopGuard.reset]。
     * session 空闲回收时随之丢弃，不会跨轮残留。
     */
    val toolLoopGuard = loopGuardSensitivity.guardThresholds().let { (window, success, failure) ->
        ToolCallLoopGuard(
            windowSize = maxOf(window, loopGuardRepeatLimit.coerceIn(0, ToolCallLoopGuard.MAX_REPEAT_LIMIT)),
            // 自定义覆盖只动成功阈值：用户感知的「重复 N 次才停」就是它
            successThreshold = if (loopGuardRepeatLimit > 0) loopGuardRepeatLimit.coerceAtMost(ToolCallLoopGuard.MAX_REPEAT_LIMIT) else success,
            failureThreshold = failure,
            configurationProvider = loopGuardConfigurationProvider,
        )
    }

    /**
     * 规则提醒引擎（见 `data/ai/RuleEngine.kt`）。挂会话的理由与 [toolLoopGuard] **完全同款**：
     * 一次「轮」跨多次 `generateText`（审批续跑），效果窗口必须跨审批累积、
     * 并在**新一轮用户消息 / 重新生成**时由 ChatService [RuleEngine.reset]。
     */
    val ruleEngine = RuleEngine(
        enabled = ruleReminderEnabled,
        sensitivity = ruleReminderSensitivity,
    )

    /**
     * workspace（rootfs）工具的**单轮总预算**（见 `data/ai/WorkspaceTurnBudget.kt`）。
     *
     * 与 [toolLoopGuard] 同款挂载理由与重置时机：堵的是 LoopGuard 防不住的形态
     * （每步换参数的 workspace 调用，累计输出/步数无上限）。挂在 session 上跨审批续跑
     * 累积，由 ChatService 在**新一轮用户消息 / 重新生成**时 reset。
     */
    val workspaceTurnBudget = WorkspaceTurnBudget(
        outputBudgetChars = turnBudgetChars,
        maxSteps = turnBudgetSteps,
    )

    /**
     * Phone Use 单轮步数上限（见 `data/ai/PhoneUseTurnBudget.kt`）。与 [workspaceTurnBudget]
     * 同款挂载理由：跨审批续跑累积，新一轮由 [beginNewTurn] 清零。
     */
    val phoneUseTurnBudget = PhoneUseTurnBudget(maxSteps = phoneUseTurnMaxSteps)

    /**
     * **goal 连跑运行态**（design-minechat-round2-adoption.md 批次 1，见 [GoalRunController]）。
     *
     * 与护栏家族同款挂载理由：跨审批续跑存活；[beginNewTurn]（新一轮用户消息 / 重新生成 /
     * 续写）清空 = 用户接管即停。goal 文本的持久化在 `Conversation.goal` 列（工具经
     * ChatService 的统一元数据入口写），运行态本身刻意不持久化。
     */
    val goalRun = GoalRunController()

    /**
     * **思考退化护栏**（护栏家族第四员，见 `data/ai/ThinkingDegenerationGuard.kt`）。
     *
     * 与 [toolLoopGuard] 同款挂载理由与重置时机：一次「轮」跨多次 generateText（审批续跑），
     * 「连续几次纯思考空转」必须在同一轮内累计才有意义；新一轮用户消息 / 重新生成时 reset。
     * 堵的是家族前三员的前提都落空时的形态：**零工具调用的退化**（纯思考空转 / 复述上一步 /
     * 单次调用内逐字重复）——那次调用不结束的话，`maxSteps` 根本走不到下一步。
     */
    val thinkingGuard = ThinkingDegenerationGuard()

    /**
     * **本轮的收尾闸门**（design-deliverable-gate.md §三；null = 不挂闸）。
     *
     * 由 [ChatService.sendQueuedMessage] 在「轮」的边界从队列项带入（闸门随队列项走，
     * 见 [QueuedMessage.loopGate]），并在 [beginNewTurn] 清空——所以用户发起的下一轮
     * 普通消息必然无闸。审批续跑**不清**（那是同一轮的第二次 generateText），与三个
     * 护栏的挂载理由完全同款。
     */
    @Volatile
    var turnLoopGate: LoopGateConfig? = null
        internal set

    /**
     * **本轮后台任务归属令牌**（`workspace_run_background` 起的进程）。
     *
     * 存在理由：本轮被打断（点停止 / 插队 / 重新生成 / 继续生成都会取消生成协程）时，
     * 这一轮起的后台进程必须一起收掉——否则它们继续吃 CPU/网络、继续写文件，要等 30 分钟
     * 时长看门狗才停，而模型已经拿不到结果、用户也不知道还有东西在跑。
     *
     * 为什么不靠工具结果里的 `taskId`：任务可能在「进程已启动、结果还没回填给模型」的窗口里
     * 就被取消，那时 id 根本没进对话。归属在**启动那一刻**记下才覆盖得住。
     *
     * 换新时机 = 「轮」的边界（[beginNewTurn]）；跨审批续跑**不**换（那是同一轮的第二次
     * `generateText`），否则审批前起的任务会在审批后失去归属。
     */
    @Volatile
    internal var currentTurn: ConversationTurn = ConversationTurn(newTurnToken())
        private set

    val backgroundTaskOwner: String
        get() = currentTurn.owner

    /**
     * 「轮」的边界：重置三个护栏 + 换新后台任务归属令牌。
     *
     * 抽成一个函数，是因为这四件事原本在三个调用点各写一遍——少写一项就是一个静默缺陷
     * （护栏额度跨轮累积，或者上一轮的取消杀掉这一轮的任务）。调用点仅三处：队列派发
     * （新一轮用户消息）、[ChatService.regenerateAtMessage]、[ChatService.continueMessage]。
     * **必须在 `appScope.launch` 之前同步调用**：`setJob` 注册取消回调时要捕获令牌，
     * 令牌若在生成协程体内才换新，注册就可能先拿到上一轮的令牌。
     *
     * @param forcedTurnOwner 显式指定本轮的归属令牌（P0.5 定时取消）：定时任务执行层注入时
     *   传 `sched:<runId>`，取消入口才可能「只知道 runId」就停掉这一轮（见
     *   [QueuedMessage.turnOwner]）。null/空白 = 生成新的 turn 令牌，**所有用户发起路径都不传**，
     *   行为与过去逐位一致。显式令牌同样只在轮边界换、跨审批续跑不换。
     */
    @Volatile
    var externalNoticeRootScope: String? = null
    val scheduledMemoryDecisions = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * Phone Use 来源门控：只有 App 交互回合为 true。定时任务/Web/子代理/后台工作区续跑为 false；
     * 手动重生成/续写视同交互回合为 true（历史里的旧 phone_use 调用会被模型模仿重发）。
     * 发送路径由 [ChatService.sendQueuedMessage] 按队列项覆盖；重生成/续写在各自入口设置。
     */
    @Volatile
    var phoneUseAllowedForTurn: Boolean = false

    /** 本轮已批准 Phone Use：本轮回合内不再弹审批 */
    @Volatile
    var phoneUseApprovedForTurn: Boolean = false

    /** 本轮已拒绝 Phone Use：本轮回合内不再装配/执行 */
    @Volatile
    var phoneUseDeniedForTurn: Boolean = false

    fun beginNewTurn(forcedTurnOwner: String? = null) {
        worldBookTimingSession = null
        groupReplyRound = null
        groupDiscussionSession = null
        groupDiscussionState.value = null
        turnLoopGate = null
        externalNoticeRootScope = null
        scheduledMemoryDecisions.clear()
        phoneUseAllowedForTurn = false
        phoneUseApprovedForTurn = false
        phoneUseDeniedForTurn = false
        replyMessageId.value = null
        replyViewport.value = null
        toolLoopGuard.reset()
        workspaceTurnBudget.reset()
        phoneUseTurnBudget.reset()
        thinkingGuard.reset()
        ruleEngine.reset()
        // goal 连跑：新一轮用户消息 / 重新生成 / 续写 = 用户接管，停止自动续跑（批次 1）
        goalRun.clear()
        currentTurn = ConversationTurn(forcedTurnOwner?.takeIf { it.isNotBlank() } ?: newTurnToken())
        turnRevision.value++
    }

    /**
     * 群聊「单个发言者的一轮」的护栏清零。
     *
     * 为什么不能复用 [beginNewTurn]：群聊里**一个用户轮**包含多位发言者，循环靠
     * [groupReplyRound] / [groupDiscussionSession] 判断是否继续；对每位发言者调用
     * [beginNewTurn] 会当场清掉组的轮次状态，并换新后台任务归属令牌（前一位发言者起的
     * 后台任务会在下一位开始时失去归属）。所以这里只清**回复级**护栏——它们衡量的正是
     * 「单个发言者的一次回复」的重复下发 / 思考空转，跨发言者累计会误伤后来者。
     *
     * 刻意**不**清用户轮级的额度：[workspaceTurnBudget]、[phoneUseTurnBudget]、
     * [goalRun] 属于整个用户轮（一次群聊发言序列是同一轮），由 [beginNewTurn] 负责。
     * 审批续跑也不清：那是同一位发言者同一轮的第二次 `generateText`。
     */
    internal fun beginGroupSpeakerTurn() {
        toolLoopGuard.reset()
        thinkingGuard.reset()
        ruleEngine.reset()
    }

    // 生成任务（内聚在 session 中）
    private val _generationJob = MutableStateFlow<Job?>(null)
    val generationJob: StateFlow<Job?> = _generationJob.asStateFlow()
    val isGenerating: Boolean get() = _generationJob.value?.isActive == true

    val isInUse: Boolean
        get() = refCount.get() > 0 || isGenerating ||
                messageQueue.state.value.messages.isNotEmpty()

    // 所有活动生成/审批协程（含排队等待前任的）：stopGeneration 全链取消
    private val activeJobs = mutableSetOf<Job>()
    private val retainedTaskJobs = mutableSetOf<Job>()
    val immediateSendMutex = kotlinx.coroutines.sync.Mutex()
    @Volatile var taskHandoffInProgress: Boolean = false
        private set

    /**
     * 调用方已持有 immediateSendMutex。插队须在派发下一条之前显式解除，异常或提前退出由 finally 兜底。
     * 插队的存活检查须与解除在同一段会话锁内；权限降档不获取该锁。通知始终在会话锁外发出。
     */
    internal inline fun withTaskHandoff(
        requestDelivery: () -> Unit,
        noinline canDeliverLocked: (() -> Boolean)? = null,
        block: (releaseBeforeDispatch: () -> Unit) -> Unit,
    ) {
        val release = { taskHandoffInProgress = false }
        taskHandoffInProgress = true
        try {
            block(release)
        } finally {
            val deliver = if (canDeliverLocked == null) {
                release()
                true
            } else synchronized(this) {
                release()
                canDeliverLocked()
            }
            if (deliver) requestDelivery()
        }
    }

    internal inline fun changePermissionLocked(
        downgrade: Boolean,
        stop: () -> Unit,
        persist: () -> Unit,
        requestDelivery: () -> Unit,
    ) {
        if (!downgrade) return persist()
        // 停止流程会触发后台结果投递。等工具回执和新权限都落地后再处理它们。
        withTaskHandoff(requestDelivery) {
            stop()
            persist()
        }
    }

    // 空闲检查任务
    private var idleCheckJob: Job? = null

    fun acquire(): Int = refCount.incrementAndGet().also {
        cancelIdleCheck()
        Log.d(TAG, "acquire $id (refs=$it)")
    }

    fun release(): Int = refCount.decrementAndGet().also {
        Log.d(TAG, "release $id (refs=$it)")
        if (it <= 0) scheduleIdleCheck()
    }

    // 作用域 API - 短请求（REST）
    inline fun <T> withRef(block: () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            release()
        }
    }

    // 作用域 API - 长连接（SSE、挂起函数）
    suspend inline fun <T> withRefSuspend(block: () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            release()
        }
    }

    /**
     * 注册生成协程。连续审批/连续发送时 [cancelPrevious]=false 不清前任——
     * 审批决策要串行落地（前任的保存不被后任打断），停时由 [cancelJobs] 全链取消。
     */
    @Synchronized
    fun setJob(job: Job?, cancelPrevious: Boolean = true) {
        val previous = _generationJob.value
        if (job != null) generationStartedAt.value = System.currentTimeMillis()
        if (cancelPrevious) previous?.cancel()
        replyViewport.value = null
        _generationJob.value = job
        if (job != null) activeJobs.add(job)
        // 归属**在注册这一刻**捕获：取消回调可能晚于下一轮换新令牌才执行
        // （regenerate/continue 是先 cancel 前任、再 beginNewTurn、最后注册新 job），
        // 那时再读 backgroundTaskOwner 已经是下一轮的令牌，会漏掉真正的孤儿。
        val turnOwner = backgroundTaskOwner
        job?.invokeOnCompletion { cause ->
            val retainTasks = synchronized(this) {
                activeJobs.remove(job)
                // 排队等待前任的协程从未进入体即被取消时，把取消传播给前任——
                // 避免"等待新审批 → 前任永远留在 activeJobs / 后继不启动"的悬挂
                if (!cancelPrevious && cause is CancellationException) previous?.cancel()
                // 旧 job 的完成回调可能晚于新 job 设置执行（连续 sendMessage / approve 重启生成时）：
                // 无条件清 null 会误清新 job 的引用 → isGenerating 假 false、stopGeneration 找不到
                // job、空闲检查提前清理会话。按 identity 判断只清自己。
                // （移植自 rikkahub-turbo c897647）
                if (_generationJob.value === job) {
                    replyViewport.value = null
                    _generationJob.value = null
                    // 队列派发钩子：失败暂停队列，结束后取下一个
                    onGenerationFinished(id, cause)
                }
                retainedTaskJobs.remove(job)
            }
            // 被取消（而不是正常走完）⇒ 这一轮不再继续，收掉它起的后台任务。
            // **只在取消时收**：正常结束后后台任务继续跑正是 `workspace_run_background` 的契约。
            if (cause is CancellationException && !retainTasks) {
                runCatching { onTurnCancelled(turnOwner) }
            }
            if (refCount.get() <= 0) {
                scheduleIdleCheck()
            }
        }
    }

    fun getJob(): Job? = _generationJob.value

    /** @Synchronized 返回全部活动协程并逆序取消（先取消等待者，防止前任完成启动下一个审批） */
    @Synchronized
    fun cancelJobs(preserveTasks: Boolean = false): List<Job> = activeJobs.toList().also { jobs ->
        if (preserveTasks) retainedTaskJobs.addAll(jobs)
        jobs.asReversed().forEach { it.cancel() }
    }

    /**
     * 元数据编辑（置顶 / 移动助手 / 归属文件夹等）的**统一落地原语**。
     *
     * 为什么需要：这类编辑只改会话的几个标量字段，但历史上的写法是
     * 「从 DB 读整对象 → 改字段 → 整对象写回」。对**活跃 session** 而言那会覆盖内存态——
     * 生成中途切助手/打星标会把已在流式接收的 messageNodes 换成 DB 里的旧快照
     * （与「停止生成丢内容」同族，见 `docs/planning/upstream-analysis.md` 对 `4a3eefc1` 的评估）。
     *
     * 两条不变量：
     * 1. [update] 作用在**当前内存值**上（而非外部传入的快照）⇒ 在途内容不丢；
     * 2. [persist] 只写对应列（`updatePinStatus`/`updateConversationAssistant` 等单列 UPDATE），
     *    不整对象写回 ⇒ 落库侧也不会用旧快照盖掉新内容。
     *
     * `mutex` 串行化内存改写与落库：连续编辑（如快速连点置顶）时两次 `persist` 不会交错，
     * 落库值必然等于最后一次内存值。
     */
    private val metadataMutex = Mutex()

    suspend fun updateMetadata(
        update: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
    ) {
        metadataMutex.withLock {
            val updated = update(state.value)
            state.value = updated
            persist(updated)
        }
    }

    private fun scheduleIdleCheck() {
        idleCheckJob?.cancel()
        idleCheckJob = scope.launch {
            delay(IDLE_TIMEOUT_MS)
            if (refCount.get() <= 0 && !isGenerating) {
                onIdle(id)
            }
        }
    }

    private fun cancelIdleCheck() {
        idleCheckJob?.cancel()
        idleCheckJob = null
    }

    fun cleanup() {
        cancelJobs()
        _generationJob.value = null
        idleCheckJob?.cancel()
        idleCheckJob = null
        processingStatus.value = null
        replyMessageId.value = null
        replyViewport.value = null
        generationStartedAt.value = null
    }
}

/**
 * 元数据回写的**唯一决策点**（可单测，见 `ConversationSessionMetadataTest`）：
 * **有活跃 session 时作用在内存最新值上，没有 session 时才允许从 DB 读一次作基线。**
 *
 * 为什么必须共用一处：标题 / 聊天建议 / 置顶 / 移动助手这些回写都发生在「几秒的网络请求
 * 或一次点击之后」，基线若取 DB 快照，就会把这段时间里收到的流式内容整份盖掉——标题回来的
 * 那一刻正文当场消失（生成建议、自动起名都**每轮自动触发**，是默认路径而不是边缘）。
 *
 * 生成中（[ConversationSession.isGenerating]）不特殊处理：`update` 是从**当前内存值**出发的
 * 纯函数变换（只改一个元数据字段），因此只会改动那一个字段，`messageNodes` 原样保留。
 *
 * @param session 活跃会话；null = 该会话没有内存态，此时 `loadCurrent` 是唯一可用的基线
 * @param loadCurrent 无 session 时的基线来源（从 DB 读一次）
 * @param update 纯函数变换，只改元数据字段
 * @param persist 落库；**只写对应单列**（`updateTitle` / `updateChatSuggestions` /
 *   `updateConversationPinStatus` 等），绝不整对象写回
 */
internal suspend fun updateMetadataSafely(
    session: ConversationSession?,
    loadCurrent: suspend () -> Conversation?,
    update: (Conversation) -> Conversation,
    persist: suspend (Conversation) -> Unit,
) {
    if (session == null) {
        val current = loadCurrent() ?: return
        persist(update(current))
        return
    }
    session.updateMetadata(update, persist)
}

/** 串行化审批保存：等前任完成后再落地本决策，避免连续审批互相打断（不主动 cancel 前任）。 */
internal suspend fun afterPreviousGeneration(previous: Job?, block: suspend () -> Unit) {
    try {
        previous?.join()
        block()
    } catch (e: CancellationException) {
        // 后继被 stopGeneration 取消时不把 CancellationException 吞掉
        throw e
    }
}

/** 新一轮后台任务归属 scope。只要求「同一会话内的两轮不同」，故用随机串而非计数（无跨进程状态）。 */
private fun newTurnToken(): String = "turn:${Uuid.random()}"

/**
 * 删除会话前的同步排空：原子清空待发队列并保持 `paused = true`，防止停止在途生成触发 `onIdle`
 * 异步派发下一条待发消息；返回的队列项供落库删除后回收未引用本地附件。
 */
internal fun drainSessionForDeletion(session: ConversationSession): List<QueuedMessage> =
    synchronized(session) {
        val submitting = session.submittingMessage
        session.submittingMessage = null
        session.messageQueue.clear(paused = true) + listOfNotNull(submitting)
    }

/**
 * 落库删除完成后将内存会话状态重置为空白非群聊会话：
 * 1）让 `cleanupQueuedAttachments` 扫描活跃会话时不再把已删消息节点当作有效引用；
 * 2）让页面卸载过渡窗口（`isInUse == true`）内的观察者不再看到僵尸群聊状态。
 */
internal fun resetDeletedSessionState(
    session: ConversationSession,
    fallbackAssistantId: Uuid,
) {
    synchronized(session) {
        session.groupReplyRound = null
        session.groupDiscussionSession = null
        session.groupDiscussionState.value = null
        session.processingStatus.value = null
        session.lastCommittedMessages.value = null
        session.interruptedStreamMessages.value = null
        session.state.value = Conversation.ofId(
            id = session.id,
            assistantId = fallbackAssistantId,
            newConversation = true,
        )
    }
}
