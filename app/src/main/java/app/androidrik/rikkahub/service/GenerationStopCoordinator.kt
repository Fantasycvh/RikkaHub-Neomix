package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.finishReasoning
import app.androidrik.common.android.Logging
import app.androidrik.rikkahub.data.ai.GenerationChunk
import app.androidrik.rikkahub.data.model.GroupDiscussionPhase
import app.androidrik.rikkahub.data.model.GroupDiscussionStopReason
import app.androidrik.rikkahub.data.model.applyGenerationChunk
import app.androidrik.rikkahub.data.task.selectedSubagentRunIds
import app.androidrik.rikkahub.data.task.selectedWorkspaceCompletionEvents
import app.androidrik.workspace.WorkspaceTaskSnapshot
import kotlin.uuid.Uuid
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

private const val TAG = "ChatService"

/** 发送前清理、定时记忆取消和持锁停止共用。这里的保存失败仍向调用方传播。 */
internal suspend fun ChatSessionStore.finishInterruptedPendingTools(
    conversationId: Uuid,
    reason: InterruptReason,
    retainedRuns: List<String> = emptyList(),
    retainedShellTasks: List<WorkspaceTaskSnapshot> = emptyList(),
) {
    val current = currentConversation(conversationId)
    val updated = current.withFinishedInterruptedTools(reason, retainedRuns, retainedShellTasks)
    if (updated !== current) saveConversation(conversationId, updated)
}

/** 生成退出和停止等待结束后均可能有未送达的流尾。 */
internal fun ChatSessionStore.restoreInterruptedStream(session: ConversationSession) {
    session.interruptedStreamMessages.value?.let { interrupted ->
        putConversation(session.id, session.state.value.applyGenerationChunk(
            GenerationChunk.Messages(interrupted, isDelta = true),
        ))
        session.interruptedStreamMessages.value = null
    }
}

/** 入口负责持有 immediateSendMutex 和会话引用。删除入口在进入前已经设置 deleting。 */
internal class GenerationStopCoordinator(
    private val sessions: ChatSessionStore,
    private val turnTasks: TurnTaskHandoff,
    private val suppressNotices: (String) -> Unit,
    private val suppressAndPersist: suspend (String) -> Unit,
    private val requestNoticeDelivery: () -> Unit,
    private val killBackgroundTasksOfCancelledTurn: (String) -> Unit,
    private val interruptionNotice: () -> String,
    private val convertInlineImage: suspend (UIMessage) -> UIMessage,
) {
    /**
     * 最后一个节点里是否还有待审批工具（= 本轮停在审批上、且**没有活跃生成协程**）。
     *
     * 口径与 [finishInterruptedPendingTools] 一致（待审批工具总是挂在最后一步的回填上）。
     * 只服务 [ChatService.stopGeneration] 的一个判断：这种状态下取消 Job 是空操作，本轮起的后台任务
     * 只能靠这条分支收掉。
     */
    private fun hasPendingToolApproval(conversationId: Uuid): Boolean =
        sessions.currentConversation(conversationId).messageNodes.lastOrNull()
            ?.currentMessage?.parts?.any { it is UIMessagePart.Tool && it.isPending } == true

    suspend fun stopForPermissionDowngradeLocked(session: ConversationSession) {
        if (session.getJob() == null && !hasPendingToolApproval(session.id)) return
        stopGenerationLocked(
            session, persistStoppedContent = true, reason = InterruptReason.UserCancelled, preserveTasks = true,
        )
    }

    // 插队、删除及手动停止共用同一把非重入锁，保护整个停止流程（含待审批工具落库）。
    suspend fun stopGenerationLocked(
        session: ConversationSession,
        persistStoppedContent: Boolean,
        reason: InterruptReason,
        preserveTasks: Boolean,
    ) {
        val conversationId = session.id
        session.groupReplyRound = null
        val activeDiscussion = session.groupDiscussionSession
        session.groupDiscussionSession = null
        if (activeDiscussion != null && !activeDiscussion.finished) {
            activeDiscussion.ledger.pauseClock()
            activeDiscussion.finished = true
            session.groupDiscussionState.value = activeDiscussion.snapshot(
                phase = GroupDiscussionPhase.FINISHED,
                active = false,
                speakerName = null,
                stopReason = GroupDiscussionStopReason.USER_STOPPED,
                stopDetail = GroupDiscussionStopReason.USER_STOPPED.label,
            )
        }
        session.phoneUseTurnBudget.closeDisplay()
        // 「停在工具审批上」也是被打断的一轮，但它**没有活跃 Job**（等用户决定时生成协程已经
        // 正常结束）⇒ 取消回调不会触发。这个状态要在收尾之前判定，收尾之后就看不到了。
        val stoppedRoot = session.externalNoticeRootScope ?: session.backgroundTaskOwner
        val stoppedOwner = session.backgroundTaskOwner
        suppressNotices(stoppedRoot)
        val awaitingApproval = hasPendingToolApproval(conversationId)
        var retainedRuns = emptyList<String>()
        val jobs = synchronized(session) {
            // 停止 = 用户介入，队列有意暂停（「继续发送」按钮兜底）。此前这个暂停靠
            // onGenerationFinished 的取消路径「顺便」实现；那里改为不因取消暂停后
            // （同上游 281c9525a），必须在这里显式补上，否则停止后队列会继续自动派发。
            session.messageQueue.pause()
            if (preserveTasks) retainedRuns = turnTasks.markRetained(stoppedOwner)
            session.cancelJobs(preserveTasks)
        }
        suppressAndPersist(stoppedRoot)
        if (jobs.isNotEmpty()) {
            jobs.forEach { it.join() }
        }
        val retainedShellTasks = if (preserveTasks) {
            val tasks = turnTasks.retainNotices(stoppedOwner)
            requestNoticeDelivery()
            tasks
        } else emptyList()
        // 已完成、但没送达 collect 端的工具结果（见 GenerationHandler 的 `onMessagesCommitted`）：
        // 回填走的是 `emit` → flow/flowOn 的 channel → collect 端，而这三段都在被取消的
        // 生成 job 里 ⇒ 取消那一下正在回填的那一份结果会从内存态里消失。
        // 这里在**取消之后、落库之前**把快照里**已完成的结果**补进内存态（只补 output，
        // 不覆盖正文——快照与内存态可能各有胜负，见 withRestoredToolOutputs）；
        // 不补的话下面 persistStoppedGeneration 落库的就是缺了最后一个工具结果的旧内容。
        val pendingCommit = session.lastCommittedMessages.value
        session.lastCommittedMessages.value = null
        pendingCommit?.let { committed ->
            val current = sessions.currentConversation(conversationId)
            val restored = current.withRestoredToolOutputs(committed)
            if (restored !== current) sessions.putConversation(conversationId, restored)
        }
        sessions.restoreInterruptedStream(session)
        // 注意：不因 jobs 为空而早退——生成可能刚结束而收尾保存尚未落库，
        // 此时同样需要下面的持久化（见 persistStoppedGeneration 的说明）。
        val receiptedEvents = selectedWorkspaceCompletionEvents(
            sessions.currentConversation(conversationId).currentMessages)
        if (preserveTasks) {
            val receiptedRuns = selectedSubagentRunIds(
                sessions.currentConversation(conversationId).currentMessages)
            retainedRuns = turnTasks.unreceiptedRuns(stoppedOwner, retainedRuns, receiptedRuns)
        }
        sessions.finishInterruptedPendingTools(conversationId, reason, retainedRuns,
            retainedShellTasks.filter { it.noticeEventId !in receiptedEvents })
        // 审批中被放弃的这一轮同样收掉它起的后台任务（有活跃 Job 时取消回调已经收过了，
        // 这里只补「没有 Job 可取消」的那条路径；两次都调也安全——killByOwner 幂等）。
        if (!preserveTasks && jobs.isEmpty() && awaitingApproval) {
            killBackgroundTasksOfCancelledTurn(session.backgroundTaskOwner)
        }
        // 用户主动停止：把**已生成的部分**落库（吸收上游 4a3eefc1 的 finishGeneration 语义）。
        //
        // 为什么必需：流式内容只走 updateConversation（**纯内存**），落库点只有两处——
        // onSuccess（正常完成）与 GenerationPartialFailureException（#1812，重试耗尽且配置门控）。
        // 取消走的是 onFailure，拿到的 CancellationException 被 addError 直接 return，
        // 于是**没有任何写库**；而 session 在离开页面 5s 后即被回收，
        // 再次打开时 initializeConversation 会无条件用 DB 覆盖内存 ⇒ 半截内容静默消失。
        //
        // 真机复现（2026-09-20）：生成中途停止，内存里是新的半截内容（屏幕可见），
        // DB 仍是上一次的旧内容；退到桌面再进入，界面回到旧内容。
        // 修复后同一操作：DB 里 node 1 的候选数 1→2、select_index 指向新候选，内容保留。
        //
        // 必须放在 finishInterruptedPendingTools 之后：那一步把 pending 工具标记为「已取消」，
        // 若先落库会把未执行工具原样持久化。
        if (persistStoppedContent) persistStoppedGeneration(session, preserveTasks)
    }

    /**
     * 把当前内存态落库。
     *
     * `NonCancellable`：调用方（UI / undo / web）的 scope 可能同时被取消，
     * 不能因「取消在飞」把这次写入一并丢掉——那正是本方法要修的问题。
     */
    private suspend fun persistStoppedGeneration(session: ConversationSession, preserveTasks: Boolean) {
        val conversationId = session.id
        if (session.deleting || sessions.sessionOrNull(conversationId) !== session) return
        val conversation = session.state.value
        withContext(NonCancellable) {
            runCatching {
                // 收尾未结束的推理块（与正常完成的 onCompletion 一致）：用户停止时推理块常常
                // 还带 finishedAt=null，落库后重进会话，思考卡片会按「进行中」渲染并在一条
                // 已死的消息上永远走计时器（每 50ms 自增）。
                // 生成被打断：给半截回复追加**可见**提示（幂等）——否则回看时那段戛然而止的
                // 回复看起来就像「卡住了」，用户无从判断是模型抽风、网络断了还是自己点了停止。
                // 提示带 uiNotice 元数据 ⇒ 发请求前会被过滤掉，不污染模型上下文。
                val withNotice = conversation.messageNodesWithInterruptionNotice(
                    session.replyMessageId.value, preserveTasks, interruptionNotice,
                )
                sessions.saveConversation(
                    conversationId,
                    conversation.copy(
                        messageNodes = withNotice.map { node ->
                            node.copy(messages = node.messages.map {
                                convertInlineImage(it.finishReasoning())
                            })
                        },
                    ),
                )
            }.onFailure { Logging.log(TAG, "persistStoppedGeneration failed: $it") }
        }
    }
}
