package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.loopGuardConfiguration
import app.androidrik.rikkahub.data.ai.parseLoopGuardSensitivity
import app.androidrik.rikkahub.data.ai.parseRuleReminderSensitivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 每个 ChatService 持有一份。构造时只接线，首次创建会话时才读设置。 */
internal class ChatSessionLifecycle(
    private val appScope: CoroutineScope,
    private val currentSettings: () -> Settings,
    private val getOrCreateSession: (Uuid) -> ConversationSession,
    private val onTurnCancelled: (String) -> Unit,
    private val approvalMessage: () -> String,
    private val dispatchNextQueuedMessage: (Uuid) -> Unit,
    private val notifyNoticeDelivery: () -> Unit,
    private val maybePreCompress: suspend (Uuid) -> Unit,
) {
    private val registry = ConversationSessionRegistry(::createSession)
    val sessions get() = registry.current

    /** 仅从 ChatService 的同步入口调用，引用管理也须经该入口。 */
    fun getOrCreateUnderServiceLock(conversationId: Uuid) = registry.getOrCreate(conversationId)

    fun removeSession(conversationId: Uuid) = registry.removeSession(conversationId)
    fun cleanup() = registry.cleanup()
    fun isAnyTurnProcessing() = registry.isAnyTurnProcessing()
    fun getFloatingConversationIds() = registry.getFloatingConversationIds()
    fun getConversationJobs() = registry.getConversationJobs()

    private fun createSession(id: Uuid): ConversationSession {
        val settings = currentSettings()
        return ConversationSession(
            id = id,
            initial = Conversation.ofId(
                id = id,
                assistantId = settings.getCurrentAssistant().id
            ),
            scope = appScope,
            loopGuardSensitivity = parseLoopGuardSensitivity(settings.loopGuardSensitivity),
            loopGuardRepeatLimit = settings.loopGuardRepeatLimit,
            loopGuardConfigurationProvider = { currentSettings().loopGuardConfiguration() },
            ruleReminderEnabled = settings.ruleReminderEnabled,
            ruleReminderSensitivity = parseRuleReminderSensitivity(settings.ruleReminderSensitivity),
            turnBudgetChars = settings.workspaceTurnBudgetChars,
            turnBudgetSteps = settings.workspaceTurnMaxSteps,
            phoneUseTurnMaxSteps = settings.phoneUseTurnMaxSteps,
            onIdle = ::removeSession,
            onTurnCancelled = onTurnCancelled,
            onGenerationFinished = ::onGenerationFinished,
        )
    }

    private fun onGenerationFinished(sessionId: Uuid, cause: Throwable?) {
        val session = sessions[sessionId]
        // 取消只来自停止（stopGeneration 已自行暂停）或删除会话，这里再暂停会
        // 盖掉停止后用户发送时恢复的队列（同上游 281c9525a）
        if (cause != null && cause !is CancellationException) session?.messageQueue?.pause()
        // 本轮停在工具审批：语音模式的 reply 等待者等不到文本，直接失败提示
        if (session?.state?.value?.currentMessages?.any { message ->
                message.parts.any { it is UIMessagePart.Tool && it.isPending }
            } == true) {
            session.messageQueue.failReplyWaiters(approvalMessage())
        }
        appScope.launch {
            dispatchNextQueuedMessage(sessionId)
            notifyNoticeDelivery()
            // 自动压缩提前化：本轮正常结束后若已过阈值，先在后台压好，
            // 下一次发送不再把压缩耗时算进等待里
            if (cause == null) maybePreCompress(sessionId)
        }
    }

    fun addConversationReference(conversationId: Uuid) {
        getOrCreateSession(conversationId).acquire()
        notifyNoticeDelivery()
    }

    fun removeConversationReference(conversationId: Uuid) {
        sessions[conversationId]?.release()
    }

    fun launchWithConversationReference(
        conversationId: Uuid,
        block: suspend () -> Unit
    ): Job = appScope.launch {
        addConversationReference(conversationId)
        try {
            block()
        } finally {
            removeConversationReference(conversationId)
        }
    }
}
