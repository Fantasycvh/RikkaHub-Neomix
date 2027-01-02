package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.db.entity.MemoryEntity
import app.androidrik.rikkahub.data.db.entity.MemoryHistoryEntity
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.model.MemoryRelationType
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.data.repository.MemoryHistoryRecord
import app.androidrik.rikkahub.data.scheduled.MemoryFollowUp
import app.androidrik.rikkahub.data.scheduled.SchedulePayload
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class MemoryBoardProjectionTest {
    private val task = AssistantMemory(id = "m", kind = MemoryKind.TASK, dueAt = 3_000L, updatedAt = 500L)
    private val zone = ZoneId.of("America/New_York")
    private val grant = MemoryFollowUp("a", "s", "m", 3_000L, 0, 24)

    private fun scheduled(binding: MemoryFollowUp = grant) = ScheduledTaskEntity(
        id = binding.taskId(), conversationId = "c", assistantId = binding.assistantId, title = "t", prompt = "p",
        scheduleType = "ONCE", nextRunAt = 2_000L, missPolicy = "RUN_LATE", idleOnly = true,
        schedulePayload = SchedulePayload(runAt = 2_000L, memoryFollowUp = binding).encode(),
        enabled = true, createdAt = 1L,
    )

    private fun rows(
        owned: List<AssistantMemory> = listOf(task), edges: List<MemoryRelation> = emptyList(),
        follow: ScheduledTaskEntity? = null, visible: Set<String> = owned.map { it.id }.toSet(),
    ) = boardItems(owned, visible, edges, follow?.let { mapOf("m" to it) }.orEmpty(), "s", "a", 1_000L, zone)

    @Test fun localMidnightOnShortDayIsNotTwentyFourHoursAway() {
        val now = Instant.parse("2026-03-08T05:00:00Z").toEpochMilli()
        val midnight = Instant.parse("2026-03-09T04:00:00Z").toEpochMilli()
        fun lane(due: Long) = task.copy(dueAt = due).boardLane(now, zone)
        assertEquals(BoardLane.LATE, lane(now - 1))
        assertEquals(BoardLane.TODAY, lane(now))
        assertEquals(BoardLane.TODAY, lane(midnight - 1))
        assertEquals(BoardLane.LATER, lane(midnight))
        assertEquals(BoardLane.UNDATED, lane(0))
    }

    @Test fun terminalStateWinsOverDeadlineAndStaleSchedule() {
        val done = task.copy(taskStatus = MemoryTaskStatus.DONE)
        val dropped = task.copy(id = "n", taskStatus = MemoryTaskStatus.DROPPED)
        val topic = task.copy(id = "p", kind = MemoryKind.TOPIC)
        val items = rows(listOf(done, dropped, topic), follow = scheduled())
        assertEquals(listOf(BoardLane.DONE, BoardLane.DROPPED, null), items.map { it.memory.boardLane(4_000L, zone) })
        assertTrue(memoryTrail(items, emptyList(), "s", 1_000L, planned = true).isEmpty())
    }

    @Test fun onlyOwnedLiveEndpointsAndOnlyOutgoingUnresolvedDependencies() {
        val prerequisite = task.copy(id = "prerequisite")
        val done = task.copy(id = "done", taskStatus = MemoryTaskStatus.DONE)
        val shared = task.copy(id = "shared", sharedReadOnly = true)
        val owned = listOf(task, prerequisite, done, shared)
        val edges = listOf("prerequisite", "done", "shared", "missing", "m").map {
            MemoryRelation("m", it, MemoryRelationType.DEPENDS_ON)
        }
        val items = rows(owned, edges)
        assertEquals(listOf("m", "prerequisite", "done"), items.map { it.memory.id })
        assertEquals(2, items.first().related)
        assertEquals(listOf(prerequisite), items.first().dependencies)
        assertTrue(items[1].dependencies.isEmpty())
        assertEquals(items.take(1), rows(owned, edges, visible = setOf("m")))
    }

    @Test fun ignoresForeignForgedPausedAndExpiredSchedules() {
        for (foreign in listOf(grant.copy(assistantId = "b"), grant.copy(storeId = "other"),
            grant.copy(memoryId = "elsewhere"))) {
            assertNull(rows(follow = scheduled(foreign)).single().task)
        }
        assertNull(rows(follow = scheduled().copy(id = "unrelated")).single().task)
        assertNull(rows(follow = scheduled().copy(enabled = false)).single().scheduledAt)
        assertNull(rows(follow = scheduled(grant.copy(expiresAt = 1_000L))).single().scheduledAt)
        assertNull(rows(follow = scheduled(grant.copy(expiresAt = 2_000L))).single().scheduledAt)
    }

    @Test fun plannedMilestonesAreStableEvenWithIdenticalDates() {
        val items = rows(listOf(task, task.copy(id = "a")), follow = scheduled())
        val planned = memoryTrail(items, emptyList(), "s", 1_000L, planned = true)
        assertEquals(listOf("ask:m", "due:a", "due:m"), planned.map { it.key })
        assertEquals(listOf(TrailState.CURRENT, TrailState.PLANNED, TrailState.PLANNED), planned.map { it.state })
        assertEquals(planned, memoryTrail(items.reversed(), emptyList(), "s", 1_000L, planned = true))
    }

    @Test fun historyRejectsStoreSnapshotAndIdentityMismatchesAndFallsBackForOlderRows() {
        val snapshot = MemoryEntity(id = 2, assistantId = "s", publicId = "m")
        val event = MemoryHistoryEntity(id = 4L, assistantId = "s", memoryId = 2, publicId = "m",
            revision = 1, snapshot = "", operation = "TASK_STATUS", actor = "USER", reason = "", recordedAt = 990L)
        val history = listOf(
            MemoryHistoryRecord(event, snapshot),
            MemoryHistoryRecord(event.copy(id = 5, assistantId = "other"), snapshot),
            MemoryHistoryRecord(event.copy(id = 6), snapshot.copy(assistantId = "other")),
            MemoryHistoryRecord(event.copy(id = 7), snapshot.copy(id = 8)),
            MemoryHistoryRecord(event.copy(id = 8, publicId = "gone"), snapshot.copy(publicId = "gone")),
        )
        val items = rows(listOf(task, task.copy(id = "old")), follow = scheduled().copy(lastRunAt = 900L))
        val recent = memoryTrail(items, history, "s", 1_000L, planned = false)
        assertEquals(listOf("history:4", "run:m", "update:old"), recent.map { it.key })
        assertEquals(listOf(990L, 900L, 500L), recent.map { it.at })
        assertTrue(recent.all { it.state == TrailState.RECORDED })
    }
}
