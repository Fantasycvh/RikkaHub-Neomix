package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isEmptyInputMessage
import app.androidrik.rikkahub.data.ai.LoopGateConfig
import app.androidrik.rikkahub.data.ai.transformers.buildActionRegexMacroResolver
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupDiscussionConfig
import app.androidrik.rikkahub.data.model.GroupReplyMode
import app.androidrik.rikkahub.data.model.GroupTurnParameters
import app.androidrik.rikkahub.data.model.captureParameters
import app.androidrik.rikkahub.data.model.capturePlan
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.resolveDirectGroupMentions
import app.androidrik.rikkahub.data.model.localFileUrls
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.model.pendingToolCalls
import app.androidrik.rikkahub.data.model.toMessageNode
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface MessageDispatcherAttachmentStore {
    suspend fun hasDraft(conversationId: Uuid): Boolean
    fun hasDraftImmediate(conversationId: Uuid): Boolean
    suspend fun hasPersistedFileReference(url: String): Boolean
    fun allDraftReferencedLocalFileUrls(): Set<String>
    fun deleteChatFileUrls(urls: List<String>)
}

internal interface MessageDispatcherTurnHooks {
    /** The dispatcher already holds the session's immediateSendMutex. */
    suspend fun stopGeneration(
        session: ConversationSession,
        persistStoppedContent: Boolean = true,
        reason: InterruptReason = InterruptReason.UserCancelled,
        preserveTasks: Boolean = false,
    )

    suspend fun finishInterruptedPendingTools(conversationId: Uuid, reason: InterruptReason)
    suspend fun beforeUserTurn(session: ConversationSession)
    fun requestNoticeDelivery()
    suspend fun completeSingleReply(conversationId: Uuid, interactive: Boolean)
    suspend fun executeQueuedGroupReply(
        conversationId: Uuid,
        settings: Settings,
        group: GroupChatConfig,
        queued: QueuedMessage,
    )

    suspend fun bridgeScheduledMemoryApprovals(session: ConversationSession, turnOwner: String)
    suspend fun onGenerationDone(conversationId: Uuid)
}

internal interface MessageDispatcherStrings {
    val voiceEmpty: String
    val voiceResumeQueue: String
    val voiceToolsBeforeResume: String
    val voiceGenerationFailed: String
    val voiceToolApproval: String
    val sendMessageErrorTitle: String
}

/**
 * 消息发送、插队/保任务打断、队列调度与轮中引导控制器（P14 从 `ChatService` 拆出）。
 */
internal class ChatMessageDispatcher(
    private val appScope: CoroutineScope,
    private val awaitSettings: suspend () -> Settings,
    private val currentSettings: () -> Settings,
    private val sessions: ChatSessionStore,
    private val attachments: MessageDispatcherAttachmentStore,
    private val turnHooks: MessageDispatcherTurnHooks,
    private val errorReporter: ChatErrorReporter,
    private val strings: MessageDispatcherStrings,
    private val manualCompressRegistry: ManualCompressionRegistry,
    private val auxJobs: AuxJobRegistry,
    private val steeringDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val logWarn: (String, Throwable) -> Unit = { _, _ -> },
) {
    private data class GroupEnqueuePlan(
        val speakers: List<Uuid> = emptyList(),
        val parameters: List<GroupTurnParameters> = emptyList(),
        val replyMode: GroupReplyMode? = null,
        val discussion: GroupDiscussionConfig? = null,
    )

    private fun resolveGroupEnqueuePlan(
        session: ConversationSession,
        content: List<UIMessagePart>,
    ): GroupEnqueuePlan {
        val group = session.state.value.groupChat ?: return GroupEnqueuePlan()
        val settings = currentSettings()
        val mentioned = resolveDirectGroupMentions(content, group.members, settings.assistants)
        if (mentioned.isNotEmpty()) {
            return GroupEnqueuePlan(
                speakers = mentioned,
                parameters = if (settings.init) emptyList() else mentioned.map { group.captureParameters(settings, it) },
                replyMode = if (mentioned.size == 1) GroupReplyMode.SELECTED else GroupReplyMode.CUSTOM,
                discussion = group.discussion,
            )
        }
        return GroupEnqueuePlan(
            speakers = group.replyPlan(),
            parameters = group.capturePlan(settings),
            replyMode = group.replyMode,
            discussion = group.discussion,
        )
    }

    // Waiting on the mutex can outlive the session that originally accepted the input.
    private fun canSend(session: ConversationSession): Boolean =
        !session.deleting && sessions.sessionOrNull(session.id) === session

    fun sendInterrupting(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
        annotations: List<UIMessageAnnotation> = emptyList(),
        reason: InterruptReason = InterruptReason.QueueJumped,
        allowPhoneUse: Boolean = true,
    ) {
        if (content.isEmptyInputMessage()) return

        val session = sessions.getOrCreateSession(conversationId)
        appScope.launch {
            session.immediateSendMutex.withLock {
                if (!canSend(session)) return@withLock
                session.withRefSuspend {
                    // 先打断（含半截落库与待审批收尾），完成后再入队派发
                    turnHooks.stopGeneration(
                        session = session,
                        persistStoppedContent = true,
                        reason = reason,
                    )
                    synchronized(session) {
                        if (!canSend(session)) return@synchronized
                        if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
                        val groupPlan = resolveGroupEnqueuePlan(session, content)
                        session.messageQueue.enqueue(
                            content,
                            answer,
                            annotations = annotations,
                            allowPhoneUse = allowPhoneUse,
                            groupSpeakers = groupPlan.speakers,
                            groupParameters = groupPlan.parameters,
                            groupReplyMode = groupPlan.replyMode,
                            groupDiscussion = groupPlan.discussion,
                        )
                        dispatchNextQueuedMessage(conversationId)
                    }
                }
            }
        }
    }

    /** Yield the parent reply; already-started independent tasks retain their original ownership. */
    fun sendRetainingTasks(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
        annotations: List<UIMessageAnnotation> = emptyList(),
        allowPhoneUse: Boolean = true,
    ) {
        if (content.isEmptyInputMessage()) return
        val session = sessions.getOrCreateSession(conversationId)
        appScope.launch {
            session.immediateSendMutex.withLock {
                if (!canSend(session)) return@withLock
                session.withRefSuspend {
                    session.withTaskHandoff(
                        requestDelivery = { turnHooks.requestNoticeDelivery() },
                        canDeliverLocked = { canSend(session) },
                    ) { releaseBeforeDispatch ->
                        try {
                            val enqueued = synchronized(session) {
                                if (session.deleting) return@synchronized false
                                val groupPlan = resolveGroupEnqueuePlan(session, content)
                                session.messageQueue.enqueueFirst(
                                    content,
                                    answer,
                                    annotations,
                                    allowPhoneUse = allowPhoneUse,
                                    groupSpeakers = groupPlan.speakers,
                                    groupParameters = groupPlan.parameters,
                                    groupReplyMode = groupPlan.replyMode,
                                    groupDiscussion = groupPlan.discussion,
                                )
                                true
                            }
                            if (!enqueued) return@withRefSuspend
                            turnHooks.stopGeneration(
                                session, reason = InterruptReason.QueueJumped, preserveTasks = true,
                            )
                            synchronized(session) {
                                if (!canSend(session)) {
                                    releaseBeforeDispatch()
                                    return@synchronized
                                }
                                session.messageQueue.resume()
                                releaseBeforeDispatch()
                                dispatchNextQueuedMessage(conversationId)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // Input remains in the paused queue if durable handoff cannot be completed.
                            errorReporter.addError(e, conversationId)
                        }
                    }
                }
            }
        }
    }

    fun sendMessage(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
        annotations: List<UIMessageAnnotation> = emptyList(),
        loopGate: LoopGateConfig? = null,
        turnOwner: String? = null,
        allowPhoneUse: Boolean = true,
    ) {
        if (content.isEmptyInputMessage()) return

        val session = sessions.getOrCreateSession(conversationId)
        synchronized(session) {
            if (session.deleting) return
            if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
            val groupPlan = resolveGroupEnqueuePlan(session, content)
            session.messageQueue.enqueue(
                content,
                answer,
                annotations = annotations,
                loopGate = loopGate,
                turnOwner = turnOwner,
                allowPhoneUse = allowPhoneUse,
                groupSpeakers = groupPlan.speakers,
                groupParameters = groupPlan.parameters,
                groupReplyMode = groupPlan.replyMode,
                groupDiscussion = groupPlan.discussion,
            )
            dispatchNextQueuedMessage(conversationId)
        }
    }

    fun sendSteeringMessage(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        annotations: List<UIMessageAnnotation> = emptyList(),
        allowPhoneUse: Boolean = true,
    ) {
        if (content.isEmptyInputMessage()) return
        val session = sessions.getOrCreateSession(conversationId)
        synchronized(session) {
            if (session.deleting) return
            if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
            val groupPlan = resolveGroupEnqueuePlan(session, content)
            session.messageQueue.enqueue(
                parts = content,
                answer = true,
                annotations = annotations,
                allowPhoneUse = allowPhoneUse,
                groupSpeakers = groupPlan.speakers,
                groupParameters = groupPlan.parameters,
                groupReplyMode = groupPlan.replyMode,
                groupDiscussion = groupPlan.discussion,
                steer = true,
            )
            dispatchNextQueuedMessage(conversationId)
        }
    }

    fun setQueuedMessageSteer(conversationId: Uuid, messageId: Uuid, steer: Boolean) {
        sessions.sessionOrNull(conversationId)?.messageQueue?.setSteer(messageId, steer)
    }

    /**
     * 在安全步骤边界消费轮中引导消息，合并并立即持久化为正式 USER 消息节点。
     * 返回追加后的 live 消息列表；无待引导消息或状态不满足时原样返回 [live]。
     */
    suspend fun consumeMidTurnSteeringAtStep(
        session: ConversationSession,
        generationOwner: String,
        live: List<UIMessage>,
    ): List<UIMessage> = withContext(steeringDispatcher) {
        if (session.backgroundTaskOwner != generationOwner ||
            session.messageQueue.state.value.paused ||
            session.state.value.groupChat != null ||
            live.any { m -> m.parts.any { it is UIMessagePart.Tool && (it.isPending || it.canResumeExecution) } }
        ) {
            return@withContext live
        }
        val settings = awaitSettings()
        val assistant = settings.getAssistantById(session.state.value.assistantId) ?: settings.getCurrentAssistant()
        val steering = session.messageQueue.takeSteering()
        if (steering.isEmpty()) return@withContext live
        val updated = appendMidTurnSteeringMessages(
            live = live,
            steering = steering,
            assistant = assistant,
            macroResolver = buildActionRegexMacroResolver(assistant, settings.displaySetting.userNickname),
            promptPresets = settings.promptPresets,
        )
        val merged = session.state.value.mergeGenerationMessages(updated)
        sessions.putStreamingConversation(session.id, merged)
        session.replyMessageId.value = null
        session.replyViewport.value = null
        withContext(NonCancellable) {
            runCatching { sessions.saveConversation(session.id, merged) }
                .onFailure { logWarn("Failed to persist mid-turn steering message", it) }
        }
        updated
    }

    /** Proactive turns never resume a stopped queue or compete with a user's draft. */
    suspend fun memoryFollowUpBlocked(conversationId: Uuid): Boolean {
        if (attachments.hasDraft(conversationId)) return true
        val session = sessions.getOrCreateSession(conversationId)
        return synchronized(session) { memoryFollowUpBlockedNow(session) }
    }

    private fun memoryFollowUpBlockedNow(session: ConversationSession): Boolean =
        session.getJob() != null || session.submittingMessage != null ||
            session.messageQueue.state.value.let { it.paused || it.messages.isNotEmpty() } ||
            session.state.value.pendingToolCalls.isNotEmpty() ||
            attachments.hasDraftImmediate(session.id)

    fun trySendMemoryFollowUp(
        conversationId: Uuid,
        prompt: String,
        annotation: UIMessageAnnotation.ScheduledTrigger,
        turnOwner: String,
    ): Boolean {
        val session = sessions.getOrCreateSession(conversationId)
        return synchronized(session) {
            if (memoryFollowUpBlockedNow(session)) false else {
                sendMessage(
                    conversationId,
                    listOf(UIMessagePart.Text(prompt)),
                    annotations = listOf(annotation),
                    turnOwner = turnOwner,
                    allowPhoneUse = false,
                )
                true
            }
        }
    }

    /** 语音模式：立即入队，返回的 Deferred 在本轮生成完成后 resolve 为新增的 assistant 文本。 */
    fun enqueueVoiceMessage(conversationId: Uuid, text: String): Deferred<String?> {
        val session = sessions.getOrCreateSession(conversationId)
        val reply = CompletableDeferred<String?>()
        synchronized(session) {
            if (session.deleting) {
                reply.complete(null)
                return reply
            }
            check(text.isNotBlank()) { strings.voiceEmpty }
            check(!session.messageQueue.state.value.paused || session.messageQueue.state.value.messages.isEmpty()) {
                strings.voiceResumeQueue
            }
            check(session.state.value.currentMessages.none { message ->
                message.parts.any { it is UIMessagePart.Tool && it.isPending }
            }) { strings.voiceToolsBeforeResume }
            if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
            val voiceParts = listOf(UIMessagePart.Text(text))
            val groupPlan = resolveGroupEnqueuePlan(session, voiceParts)
            session.messageQueue.enqueue(
                voiceParts,
                reply = reply,
                groupSpeakers = groupPlan.speakers,
                groupParameters = groupPlan.parameters,
                groupReplyMode = groupPlan.replyMode,
                groupDiscussion = groupPlan.discussion,
            )
            dispatchNextQueuedMessage(conversationId)
        }
        return reply
    }

    fun getMessageQueueFlow(conversationId: Uuid): StateFlow<MessageQueueState> =
        sessions.getOrCreateSession(conversationId).messageQueue.state

    fun removeQueuedMessage(conversationId: Uuid, messageId: Uuid) {
        sessions.sessionOrNull(conversationId)?.messageQueue?.remove(messageId)?.let(::cleanupQueuedAttachments)
        dispatchNextQueuedMessage(conversationId)
    }

    fun removeQueuedMessagesOfTurn(conversationId: Uuid, turnOwner: String): Int {
        if (turnOwner.isBlank()) return 0
        val session = sessions.sessionOrNull(conversationId) ?: return 0
        val ids = session.messageQueue.state.value.messages
            .filter { it.turnOwner == turnOwner }
            .map { it.id }
        ids.forEach { id -> session.messageQueue.remove(id)?.let(::cleanupQueuedAttachments) }
        if (ids.isNotEmpty()) dispatchNextQueuedMessage(conversationId)
        return ids.size
    }

    fun beginEditQueuedMessage(conversationId: Uuid, messageId: Uuid): QueuedMessage? =
        sessions.sessionOrNull(conversationId)?.messageQueue?.beginEdit(messageId)

    fun moveQueuedMessageToFront(conversationId: Uuid, messageId: Uuid) {
        sessions.sessionOrNull(conversationId)?.messageQueue?.moveToFront(messageId)
        dispatchNextQueuedMessage(conversationId)
    }

    fun finishEditQueuedMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>? = null,
        annotations: List<UIMessageAnnotation>? = null,
    ) {
        sessions.sessionOrNull(conversationId)?.messageQueue?.finishEdit(messageId, parts, annotations)
            ?.let(::cleanupQueuedAttachments)
        dispatchNextQueuedMessage(conversationId)
    }

    fun resumeMessageQueue(conversationId: Uuid) {
        sessions.sessionOrNull(conversationId)?.messageQueue?.resume()
        dispatchNextQueuedMessage(conversationId)
    }

    fun cleanupQueuedAttachments(previous: QueuedMessage) {
        val candidates = previous.parts.localFileUrls()
        if (candidates.isEmpty()) return
        appScope.launch {
            try {
                // 未打开的会话及未选中的分支也可能引用同一附件。
                val persistedReferences = buildSet {
                    for (candidate in candidates) {
                        if (attachments.hasPersistedFileReference(candidate)) add(candidate)
                    }
                }
                // 数据库查询挂起期间队列可能已推进，删除前重新读取内存引用。
                val currentSessions = sessions.allSessions()
                val unusedFiles = unreferencedQueuedAttachmentUrls(
                    previous = previous,
                    conversations = currentSessions.map { it.state.value },
                    pendingMessages = currentSessions.flatMap {
                        it.messageQueue.state.value.messages + listOfNotNull(it.submittingMessage)
                    },
                ) - persistedReferences - attachments.allDraftReferencedLocalFileUrls()
                if (unusedFiles.isNotEmpty()) {
                    attachments.deleteChatFileUrls(unusedFiles.toList())
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // 无法确认引用时保留文件，避免误删。
                logWarn("Failed to clean queued attachments", e)
            }
        }
    }

    /** 当前无生成任务且无待审批工具时才派发下一条（与审批串行化天然对齐）。返回派发的 Job（供语音模式观测）。 */
    fun dispatchNextQueuedMessage(conversationId: Uuid): Job? {
        val session = sessions.sessionOrNull(conversationId) ?: return null
        synchronized(session) {
            if (session.deleting ||
                (session.state.value.groupChat != null && manualCompressRegistry.isActive(conversationId)) ||
                session.getJob() != null ||
                session.state.value.currentMessages.any { message ->
                    message.parts.any { it is UIMessagePart.Tool && it.isPending }
                }
            ) return null
            val next = session.messageQueue.takeNext() ?: return null
            session.submittingMessage = next
            return sendQueuedMessage(session, next)
        }
    }

    private fun sendQueuedMessage(session: ConversationSession, queued: QueuedMessage): Job {
        val conversationId = session.id
        // 新一轮开始：上一轮还在飞的标题/建议直接作废（用户已经在发新消息，旧结果没有意义）
        auxJobs.cancelAll(conversationId)
        val content = queued.parts
        val answer = queued.answer
        val previousAssistantIds = session.state.value.currentMessages.map { it.id }.toSet()
        // 新一轮开始（新的用户消息）：重置三个护栏 + 换新后台任务归属令牌。
        // 这是「轮」的真正边界——工具审批的续跑不走这里，故护栏的历史跨审批保留。
        // **必须在这里同步调用**（不能挪进下面的生成协程体）：`setJob` 注册取消回调时要捕获
        // 令牌，而协程体可能晚于 `session.setJob(job)` 才开始执行。
        // 归属令牌随队列项带入（P0.5 定时取消）：`sched:<runId>` 让取消入口只凭 runId 就能停；
        // 用户路径恒为 null ⇒ 换新随机令牌，与过去逐位一致。
        session.beginNewTurn(queued.turnOwner)
        // 闸门随本轮队列项带入（beginNewTurn 已清空，这里覆盖；用户发起的轮次恒为 null）
        session.turnLoopGate = queued.loopGate
        // Phone Use 来源门控随本轮队列项带入：只有 App 交互回合允许。重生成/续写在各自
        // 入口同样置 true（用户手动发起），后台工作区续跑保持 false。
        session.phoneUseAllowedForTurn = queued.allowPhoneUse
        val job = appScope.launch {
            try {
                // 派发新消息前的兜底收尾：正常情况下闸门（getJob() != null / pending 工具）已经保证
                // 不该有残留 pending，这里防的是「gate 检查之后、派发之前」新出现的。
                // 用默认理由（UserCancelled）——这类残留不是插队造成的。
                turnHooks.finishInterruptedPendingTools(conversationId, InterruptReason.UserCancelled)

                val settings = awaitSettings()
                turnHooks.beforeUserTurn(session)
                val currentConversation = session.state.value
                // 冷启动（尤其后台进程刚被拉起）时 settingsFlow 仍是 dummy：用 awaitSettings 等真实配置
                val assistant = settings.getAssistantById(currentConversation.assistantId)
                    ?: settings.getCurrentAssistant()
                val proactive = queued.annotations.filterIsInstance<UIMessageAnnotation.ScheduledTrigger>()
                    .any { it.proactive }
                val processedContent = if (proactive || currentConversation.groupChat != null) {
                    content
                } else {
                    preprocessUserInputParts(
                        parts = content,
                        assistant = assistant,
                        macroResolver = buildActionRegexMacroResolver(assistant, settings.displaySetting.userNickname),
                        promptPresets = settings.promptPresets,
                    )
                }

                // 添加消息：挂到**激活叶子**之下（树形分支 P1——不是列表尾，而是路径尾），
                // 并把激活叶子推进到新节点（路径延伸）
                val pathTailId = currentConversation.pathNodes().lastOrNull()?.id
                    ?: currentConversation.activeLeafNodeId?.takeIf { it in currentConversation.missingNodeParents }
                val userNode = UIMessage(
                    role = if (proactive) MessageRole.SYSTEM else MessageRole.USER,
                    isSynthetic = queued.annotations.any { it is UIMessageAnnotation.ScheduledTrigger },
                    parts = processedContent,
                    // #1906：引用随队列项一起落地成注解（展开成请求文本在 QuoteTransformer）
                    annotations = queued.annotations,
                ).toMessageNode().copy(parentId = pathTailId)
                val newConversation = currentConversation.copy(
                    messageNodes = currentConversation.messageNodes + userNode,
                    activeLeafNodeId = userNode.id,
                )
                sessions.saveConversation(conversationId, newConversation)
                session.submittingMessage = null

                // 开始补全
                if (answer) {
                    val group = currentConversation.groupChat
                    if (group == null) turnHooks.completeSingleReply(conversationId, queued.isInteractiveReply())
                    else turnHooks.executeQueuedGroupReply(conversationId, settings, group, queued)
                    if (queued.turnOwner?.startsWith("sched:") == true) {
                        turnHooks.bridgeScheduledMemoryApprovals(session, queued.turnOwner)
                    }
                }

                turnHooks.onGenerationDone(conversationId)
                // 语音模式：等本轮生成真正落库后，把新增的 assistant 文本 resolve 给 reply。
                queued.reply?.completeWith(runCatching {
                    val messages = session.state.value.currentMessages
                    check(!session.messageQueue.state.value.paused) {
                        strings.voiceGenerationFailed
                    }
                    check(messages.none { message ->
                        message.parts.any { it is UIMessagePart.Tool && it.isPending }
                    }) { strings.voiceToolApproval }
                    messages
                        .filter { it.id !in previousAssistantIds && it.role == MessageRole.ASSISTANT }
                        .joinToString("\n") { it.toText() }
                })
            } catch (e: Exception) {
                e.printStackTrace()
                if (e is CancellationException) throw e
                session.messageQueue.pause()
                errorReporter.addError(e, conversationId, title = strings.sendMessageErrorTitle)
            }
        }
        job.invokeOnCompletion { cause ->
            synchronized(session) {
                if (session.submittingMessage?.id == queued.id) session.submittingMessage = null
            }
            if (cause != null) queued.reply?.completeExceptionally(cause)
            if (!session.deleting) appScope.launch { dispatchNextQueuedMessage(conversationId) }
        }
        session.setJob(job)
        return job
    }
}
