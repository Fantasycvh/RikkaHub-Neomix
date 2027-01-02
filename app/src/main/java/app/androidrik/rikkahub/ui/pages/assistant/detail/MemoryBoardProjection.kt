package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.annotation.StringRes
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.model.MemoryRelationType
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.data.repository.MemoryHistoryRecord
import app.androidrik.rikkahub.data.scheduled.FollowUpTaskEntry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class BoardLane(@StringRes val labelRes: Int) {
    LATE(R.string.memory_board_lane_late),
    TODAY(R.string.memory_board_lane_today),
    LATER(R.string.memory_board_lane_later),
    UNDATED(R.string.memory_board_lane_undated),
    DONE(R.string.memory_board_lane_done),
    DROPPED(R.string.memory_board_lane_dropped),
}

internal fun AssistantMemory.boardLane(now: Long, zone: ZoneId): BoardLane? = when {
    sharedReadOnly || kind != MemoryKind.TASK -> null
    taskStatus == MemoryTaskStatus.DONE -> BoardLane.DONE
    taskStatus == MemoryTaskStatus.DROPPED -> BoardLane.DROPPED
    dueAt <= 0 -> BoardLane.UNDATED
    dueAt < now -> BoardLane.LATE
    dueAt.dateAt(zone) == now.dateAt(zone) -> BoardLane.TODAY
    else -> BoardLane.LATER
}

internal fun Long.dateAt(zone: ZoneId): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

internal data class BoardItem(
    val memory: AssistantMemory,
    val lane: BoardLane?,
    val task: ScheduledTaskEntity?,
    val scheduledAt: Long?,
    val related: Int,
    val dependencies: List<AssistantMemory>,
) {
    val open get() = memory.kind == MemoryKind.TASK && memory.taskStatus == MemoryTaskStatus.OPEN
}

/** Only live, owned endpoints. Dependencies are descriptive, never inferred from due dates. */
internal fun boardItems(
    owned: List<AssistantMemory>, visibleIds: Set<String>, edges: List<MemoryRelation>,
    tasks: Map<String, ScheduledTaskEntity>, storeId: String, assistantId: String, now: Long, zone: ZoneId,
): List<BoardItem> {
    val live = owned.filter { !it.sharedReadOnly && it.id.isNotBlank() }.associateBy { it.id }
    val relations = edges.filter { it.fromId in live && it.toId in live && it.fromId != it.toId }
    val adjacent = relations.flatMap { listOf(it.fromId, it.toId) }.groupingBy { it }.eachCount()
    val requirements = relations.filter { it.type == MemoryRelationType.DEPENDS_ON }.groupBy { it.fromId }
    return live.values.filter { it.id in visibleIds }.map { memory ->
        val entry = tasks[memory.id]?.let { FollowUpTaskEntry.from(it) }?.takeIf { row ->
            val binding = row.binding
            !row.invalid && binding != null && binding.storeId == storeId && binding.assistantId == assistantId &&
                binding.memoryId == memory.id
        }
        val scheduled = entry?.task?.takeIf {
            it.enabled && it.nextRunAt > 0 && maxOf(now, it.nextRunAt) < checkNotNull(entry.binding).expiresAt &&
                memory.kind == MemoryKind.TASK && memory.taskStatus == MemoryTaskStatus.OPEN
        }
        BoardItem(memory, memory.boardLane(now, zone), entry?.task, scheduled?.nextRunAt, adjacent[memory.id] ?: 0,
            requirements[memory.id].orEmpty().mapNotNull { edge ->
                live[edge.toId]?.takeIf { it.kind == MemoryKind.TASK && it.taskStatus != MemoryTaskStatus.DONE }
            })
    }
}

internal enum class TrailState { RECORDED, CURRENT, PLANNED }

internal data class TrailEvent(
    val key: String,
    val at: Long,
    val item: BoardItem,
    @StringRes val labelRes: Int,
    val state: TrailState,
    val overdue: Boolean = false,
)

/** Audit entries are before-images. Do not infer the result of a past transition from today’s status. */
internal fun memoryTrail(
    items: List<BoardItem>, history: List<MemoryHistoryRecord>, storeId: String, now: Long, planned: Boolean,
): List<TrailEvent> {
    val events = mutableListOf<TrailEvent>()
    if (planned) {
        items.filter { it.open }.forEach { item ->
            val memory = item.memory
            fun milestone(kind: String, at: Long, @StringRes titleRes: Int) {
                if (at > 0L) events += TrailEvent(
                    "$kind:${memory.id}", at, item, titleRes, TrailState.PLANNED, overdue = at < now,
                )
            }
            milestone("due", memory.dueAt, R.string.memory_trail_event_due)
            item.scheduledAt?.let { milestone("ask", it, R.string.memory_trail_event_follow_up) }
        }
        events.sortWith(compareBy<TrailEvent> { it.at }.thenBy { it.key })
        if (events.isNotEmpty()) events[0] = events.first().copy(state = TrailState.CURRENT)
    } else {
        val live = items.associateBy { it.memory.id }
        val recorded = mutableSetOf<String>()
        for ((event, snapshot) in history) {
            if (event.assistantId != storeId || snapshot.assistantId != storeId || event.recordedAt <= 0 ||
                event.memoryId != snapshot.id || event.publicId != snapshot.publicId) continue
            val id = event.publicId.ifBlank { event.memoryId.toString() }
            val item = live[id] ?: continue
            recorded += id
            val labelRes = when (event.operation) {
                "CREATE" -> R.string.memory_trail_op_create
                "TASK_STATUS" -> R.string.memory_trail_op_task_status
                "RESTORE_TRASH", "RESTORE" -> R.string.memory_trail_op_restore
                "DELETE", "EVICT" -> R.string.memory_trail_op_trash
                "ANCHOR" -> R.string.memory_trail_op_anchor
                "IMPORTANCE" -> R.string.memory_trail_op_importance
                else -> R.string.memory_trail_op_update
            }
            events += TrailEvent("history:${event.id}", event.recordedAt, item, labelRes, TrailState.RECORDED)
        }
        for (item in items) {
            val memory = item.memory
            if (memory.id !in recorded && memory.updatedAt > 0) {
                events += TrailEvent(
                    "update:${memory.id}", memory.updatedAt, item,
                    R.string.memory_trail_event_recent_update, TrailState.RECORDED,
                )
            }
            item.task?.lastRunAt?.takeIf { it > 0 }?.let {
                events += TrailEvent(
                    "run:${memory.id}", it, item,
                    R.string.memory_trail_event_recent_followup, TrailState.RECORDED,
                )
            }
        }
        events.sortWith(compareByDescending<TrailEvent> { it.at }.thenBy { it.key })
    }
    return events
}
