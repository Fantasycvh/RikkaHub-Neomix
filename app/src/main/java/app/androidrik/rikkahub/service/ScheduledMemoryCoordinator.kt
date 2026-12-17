package app.androidrik.rikkahub.service

import android.content.Context
import android.os.SystemClock
import app.androidrik.ai.ui.ToolApprovalState
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.SubagentApprovalQueue
import app.androidrik.rikkahub.data.ai.USER_DENIED_REASON
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.task.applyScheduledMemoryDecisions
import app.androidrik.rikkahub.data.task.awaitRunApproval
import app.androidrik.rikkahub.data.task.bridgeScheduledMemoryApprovals
import app.androidrik.rikkahub.data.task.pendingScheduledMemoryTools
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal class ScheduledMemoryNotifications(
    val routeAvailable: () -> Boolean,
    val post: (String, String, List<UIMessagePart.Tool>, String) -> Boolean,
    val cancel: (String) -> Unit,
)

internal fun scheduledMemoryNotifications(context: Context, settingsStore: SettingsStore): ScheduledMemoryNotifications {
    val notifications = RunNotifications(context)
    val approvals = SubagentApprovalNotifications(context, settingsStore, notifications)
    return ScheduledMemoryNotifications(
        notifications::approvalRouteAvailable,
        approvals::postApprovalNotification,
        approvals::cancelApprovalNotification,
    )
}

/** The scheduled Job owns both the wait and every continuation. */
internal class ScheduledMemoryCoordinator(
    private val sessions: ChatSessionStore,
    private val createNotifications: () -> ScheduledMemoryNotifications,
    private val onLimit: (Uuid) -> Unit,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
) {
    fun resolve(session: ConversationSession, key: String, approved: Boolean) {
        // 覆盖通知尚未注册时的提前点击。键和等待队列一致，不能跨轮沿用审批决定。
        val decision = session.scheduledMemoryDecisions.putIfAbsent(key, approved) ?: approved
        SubagentApprovalQueue.resolve(key, decision)
    }

    suspend fun bridge(
        session: ConversationSession,
        owner: String,
        resumeGeneration: suspend (Uuid) -> Unit,
    ) {
        val notifications = createNotifications()
        val started = elapsedRealtime()
        bridgeScheduledMemoryApprovals(
            pending = {
                if (session.backgroundTaskOwner != owner) emptyList()
                else pendingScheduledMemoryTools(session.state.value.currentMessages, owner)
            },
            decide = { tools ->
                val early = tools.mapNotNull { tool -> session.scheduledMemoryDecisions[tool.toolCallId]?.let {
                    tool.toolCallId to if (it) ToolApprovalState.Approved else ToolApprovalState.Denied(USER_DENIED_REASON)
                } }.toMap()
                val waiting = tools.filterNot { it.toolCallId in early }
                try {
                    early + if (waiting.isEmpty()) emptyMap() else awaitRunApproval(
                        owner, "定时任务记忆写入", waiting, session.id.toString(), true,
                        (SubagentRunner.APPROVAL_TIMEOUT_MS - (elapsedRealtime() - started)).coerceAtLeast(1L),
                        routeAvailable = notifications.routeAvailable,
                        postNotification = {
                            waiting.forEach { tool -> session.scheduledMemoryDecisions[tool.toolCallId]?.let {
                                SubagentApprovalQueue.resolve(tool.toolCallId, it)
                            } }
                            notifications.post(owner, "定时任务记忆写入", waiting, session.id.toString())
                        },
                        cancelNotification = { notifications.cancel(owner) },
                    )
                } catch (e: CancellationException) {
                    // Scheduled cancellation must release pending tools without pausing unrelated user input.
                    withContext(NonCancellable) {
                        if (session.backgroundTaskOwner == owner) sessions.finishInterruptedPendingTools(session.id, InterruptReason.UserCancelled)
                    }
                    throw e
                }
            },
            apply = { decisions ->
                if (session.backgroundTaskOwner == owner) {
                    val current = session.state.value
                    sessions.saveConversation(session.id, current.mergeGenerationMessages(
                        applyScheduledMemoryDecisions(current.currentMessages, owner, decisions)))
                    decisions.keys.forEach { session.scheduledMemoryDecisions.remove(it) }
                }
            },
            resume = { if (session.backgroundTaskOwner == owner) resumeGeneration(session.id) },
            onLimit = { onLimit(session.id) },
        )
    }
}
