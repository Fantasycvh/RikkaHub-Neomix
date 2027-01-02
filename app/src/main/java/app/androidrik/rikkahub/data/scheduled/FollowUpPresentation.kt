package app.androidrik.rikkahub.data.scheduled

import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class FollowUpStatus { PENDING, PAUSED, ASKED, SKIPPED, DEFERRED, RUNNING, STOPPED, FAILED }

// Older versions kept the claim timestamp even after a busy deferral rearmed the one-shot slot.
internal val ScheduledTaskEntity.unconsumedOneShot: Boolean
    get() = lastRunAt == null || (enabled && lastStatus == TaskRunStatus.FOLLOW_UP_DEFERRED)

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
    val canToggle: Boolean get() = if (invalid) task.enabled else binding == null || task.unconsumedOneShot

    companion object {
        fun from(task: ScheduledTaskEntity): FollowUpTaskEntry = try {
            val binding = task.memoryFollowUp()
            // A missing grant in this namespace must never fall back to an ordinary scheduled prompt.
            require(binding != null || !task.id.startsWith("memory-follow-up:"))
            if (binding?.natural != null) binding.validateNaturalTarget(task.conversationId)
            require(binding == null || (binding.taskId() == task.id && binding.assistantId == task.assistantId &&
                task.scheduleType == "ONCE" && task.targetMode == "EXISTING" && task.conversationId.isNotBlank() &&
                task.mediaAction == null && task.createdBy == ScheduledTaskEntity.CREATED_BY_USER))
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
