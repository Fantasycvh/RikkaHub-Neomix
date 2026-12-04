package app.androidrik.rikkahub.data.scheduled

import app.androidrik.rikkahub.data.db.entity.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class FollowUpPresentationTest {
    private fun task(assistant: String, memory: String, at: Long): ScheduledTaskEntity {
        val grant = MemoryFollowUp(assistant, "library", memory, at + 172800000)
        return ScheduledTaskEntity(id = grant.taskId(), conversationId = "conversation", assistantId = assistant,
            title = "same title", prompt = "prompt", scheduleType = "ONCE",
            schedulePayload = SchedulePayload(runAt = at, memoryFollowUp = grant).encode(), nextRunAt = at,
            missPolicy = "SKIP", idleOnly = true, enabled = true, createdAt = 1)
    }

    @Test fun `agenda separates assistants and statuses and uses the requested calendar zone`() {
        val instant = Instant.parse("2026-12-04T18:00:00Z").toEpochMilli()
        val a = task("a", "one", instant)
        val b = task("b", "two", instant).copy(enabled = false)
        val asked = task("a", "three", instant + 1).copy(enabled = false, lastRunAt = instant, lastStatus = TaskRunStatus.OK)
        val ordinary = a.copy(id = "ordinary", schedulePayload = SchedulePayload(runAt = instant).encode())
        val corrupt = a.copy(schedulePayload = "{\"memoryFollowUp\":{}}")
        val rows = listOf(b, a, asked, ordinary, corrupt)
        val agenda = followUpAgenda(rows, "a", FollowUpStatus.PENDING, ZoneId.of("Asia/Shanghai"))
        assertEquals(listOf(LocalDate.of(2026, 12, 5)), agenda.keys.toList())
        assertEquals(listOf(a), agenda.values.flatten().map { it.task })
        assertEquals(LocalDate.of(2026, 12, 4), followUpAgenda(listOf(a), zone = ZoneOffset.UTC).keys.single())
        assertEquals(FollowUpStatus.PAUSED, followUpStatus(b))
        assertEquals(FollowUpStatus.ASKED, followUpStatus(asked))
        assertEquals(FollowUpStatus.DEFERRED, followUpStatus(asked.copy(lastStatus = TaskRunStatus.FOLLOW_UP_DEFERRED)))
        assertTrue(FollowUpTaskEntry.from(corrupt).invalid)
        assertTrue(FollowUpTaskEntry.from(a.copy(assistantId = "b")).invalid)
        assertNull(FollowUpTaskEntry.from(ordinary).binding)
    }
}
