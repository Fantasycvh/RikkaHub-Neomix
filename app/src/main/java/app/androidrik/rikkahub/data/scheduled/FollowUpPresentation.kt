package app.androidrik.rikkahub.data.scheduled

import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class FollowUpStatus { PENDING, PAUSED, ASKED, SKIPPED, DEFERRED, RUNNING, STOPPED, FAILED }

fun followUpStatus(task: ScheduledTaskEntity): FollowUpStatus = when {
    task.enabled -> FollowUpStatus.PENDING
    task.lastStatus == TaskRunStatus.FOLLOW_UP_STOPPED -> FollowUpStatus.STOPPED
    task.lastStatus == TaskRunStatus.CANCELLED -> FollowUpStatus.PAUSED
    task.lastRunAt == null -> FollowUpStatus.PAUSED
    task.lastStatus == TaskRunStatus.OK -> FollowUpStatus.ASKED
    task.lastStatus == TaskRunStatus.FOLLOW_UP_SKIPPED -> FollowUpStatus.SKIPPED
    task.lastStatus == TaskRunStatus.FOLLOW_UP_DEFERRED -> FollowUpStatus.DEFERRED
    task.lastStatus == null -> FollowUpStatus.RUNNING
    else -> FollowUpStatus.FAILED
}

data class FollowUpTaskEntry(val task: ScheduledTaskEntity, val binding: MemoryFollowUp?, val invalid: Boolean) {
    companion object {
        fun from(task: ScheduledTaskEntity): FollowUpTaskEntry = try {
            val binding = task.memoryFollowUp()
            if (binding?.natural != null) binding.validateNaturalTarget(task.conversationId)
            require(binding == null || (binding.taskId() == task.id && binding.assistantId == task.assistantId &&
                task.scheduleType == "ONCE" && task.targetMode == "EXISTING"))
            FollowUpTaskEntry(task, binding, false)
        } catch (_: IllegalArgumentException) { FollowUpTaskEntry(task, null, true) }
    }
}

/** Projection only: never changes a task or treats its scheduled time as a delivery guarantee. */
fun followUpAgenda(tasks: List<ScheduledTaskEntity>, assistantId: String? = null, status: FollowUpStatus? = null,
    zone: ZoneId = ZoneId.systemDefault()): Map<LocalDate, List<FollowUpTaskEntry>> = tasks.map(FollowUpTaskEntry::from)
    .filter { it.binding != null && (assistantId == null || it.binding.assistantId == assistantId) &&
        (status == null || followUpStatus(it.task) == status) }
    .sortedWith(compareBy<FollowUpTaskEntry> { it.task.nextRunAt }.thenBy { it.task.id })
    .groupBy { Instant.ofEpochMilli(it.task.nextRunAt).atZone(zone).toLocalDate() }
