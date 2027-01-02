package app.androidrik.rikkahub.ui.pages.setting.scheduled

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskRunEntity
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.scheduled.FollowUpStatus
import app.androidrik.rikkahub.data.scheduled.canReceiveNaturalContact
import app.androidrik.rikkahub.data.scheduled.FollowUpTaskEntry
import app.androidrik.rikkahub.data.scheduled.followUpStatus
import app.androidrik.rikkahub.data.scheduled.followUpText
import java.time.Instant
import java.time.ZoneId
import kotlin.uuid.Uuid

internal data class CenterNotice(
    val run: ScheduledTaskRunEntity,
    val chatId: Uuid,
    val owner: Assistant,
    val natural: Boolean = false,
)

internal data class CenterLedger(
    val entries: List<FollowUpTaskEntry>,
    val notices: List<CenterNotice>,
    val restricted: Boolean,
    val windowIds: Set<String>,
)

/** The center counts successful delivery records, not jobs, suggestions or chat unread messages. */
internal fun centerLedger(
    tasks: List<ScheduledTaskEntity>,
    runs: List<ScheduledTaskRunEntity>,
    assistants: List<Assistant>,
): CenterLedger {
    val owners = assistants.filter { it.enabled && it.enableMemory && it.memoryMode == MemoryMode.ENTRIES }
        .associateBy { it.id.toString() }
    val grants = tasks.filter { it.id.startsWith("memory-follow-up:") }.map(FollowUpTaskEntry::from)
    val visible = grants.filter { entry ->
        val grant = entry.binding ?: return@filter false
        val owner = owners[grant.assistantId] ?: return@filter false
        owner.memoryId() == grant.storeId && (grant.natural == null || owner.canReceiveNaturalContact())
    }.sortedBy { it.task.nextRunAt }
    val byTask = visible.associateBy { it.task.id }
    val notices = runs.mapNotNull { run ->
        if (run.status != TaskRunStatus.OK || run.finishedAt == null || run.id.isBlank()) return@mapNotNull null
        val entry = byTask[run.taskId] ?: return@mapNotNull null
        val grant = entry.binding ?: return@mapNotNull null
        // A later authorization of the same memory can target a different chat. Never use that new target.
        val destination = run.conversationId ?: return@mapNotNull null
        // A natural grant, unlike a task, can never be moved to a different conversation.
        if (grant.natural != null && destination != entry.task.conversationId) return@mapNotNull null
        val id = Uuid.parseOrNull(destination) ?: return@mapNotNull null
        CenterNotice(run, id, owners.getValue(grant.assistantId), natural = grant.natural != null)
    }.distinctBy { it.run.id }.sortedByDescending { it.run.startedAt }
    return CenterLedger(visible, notices, grants.size != visible.size, runs.map { it.id }.toSet())
}

internal enum class CenterGroup { TODAY, ACTIVE, FUTURE, HISTORY }

internal data class CenterTask(
    val entry: FollowUpTaskEntry,
    val group: CenterGroup,
    val activePolicy: Boolean,
    val expired: Boolean,
)

internal fun CenterLedger.agenda(now: Long, zone: ZoneId): List<CenterTask> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return entries.map { entry ->
        val grant = checkNotNull(entry.binding)
        val task = entry.task
        val status = followUpStatus(task)
        val policy = grant.policy
        val finished = status == FollowUpStatus.ASKED || status == FollowUpStatus.STOPPED ||
            (policy != null && policy.attempts >= policy.maxAttempts)
        val expired = !finished && now >= grant.expiresAt && status != FollowUpStatus.RUNNING
        val active = !finished && !expired && (task.enabled || status == FollowUpStatus.RUNNING)
        val date = Instant.ofEpochMilli(task.nextRunAt).atZone(zone).toLocalDate()
        val group = when {
            !active -> CenterGroup.HISTORY
            date == today -> CenterGroup.TODAY
            policy != null -> CenterGroup.ACTIVE
            else -> CenterGroup.FUTURE
        }
        CenterTask(entry, group, active && policy != null, expired)
    }
}

internal data class CenterReply(val nodeId: Uuid, val text: String)

/** Only the selected branch and this exact scheduled turn may be used as a navigation target. */
internal fun CenterNotice.replyIn(chat: Conversation): CenterReply? {
    if (chat.id != chatId || chat.assistantId != owner.id || chat.groupChat != null ||
        chat.memoryDisabled || chat.hidden) return null
    var matched = false
    var reply: CenterReply? = null
    for (node in chat.pathNodes()) {
        val message = node.messages.getOrNull(node.safeSelectIndex) ?: continue
        // ChatMessageDispatcher emits a synthetic SYSTEM marker. Older user-role markers also exist.
        val marker = message.annotations.filterIsInstance<UIMessageAnnotation.ScheduledTrigger>().singleOrNull()
        if (message.role == MessageRole.USER || (message.role == MessageRole.SYSTEM && marker != null)) {
            if (matched) break
            matched = marker?.proactive == true && marker.runId == run.id
        } else if (matched && message.role == MessageRole.ASSISTANT) {
            val text = message.followUpText()
            if (text.isNotBlank()) reply = CenterReply(node.id, text.take(200))
        }
    }
    return reply
}
