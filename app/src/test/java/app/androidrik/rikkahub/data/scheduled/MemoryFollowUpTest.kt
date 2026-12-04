package app.androidrik.rikkahub.data.scheduled

import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class MemoryFollowUpTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private fun at(hour: Int) = LocalDateTime.of(2026, 12, 1, hour, 0).atZone(zone).toInstant().toEpochMilli()
    private val binding = MemoryFollowUp("assistant", "library", "memory", at(23))
    private val task = AssistantMemory(id = "memory", content = "明天交方案", kind = MemoryKind.TASK)

    @Test fun `quiet hours have explicit inclusive and exclusive boundaries`() {
        assertFalse(binding.allowsTime(at(8), zone))
        assertTrue(binding.allowsTime(at(9), zone))
        assertTrue(binding.allowsTime(at(20), zone))
        assertFalse(binding.allowsTime(at(21), zone))
        assertTrue(binding.copy(startHour = 0, endHour = 24).allowsTime(at(23), zone))
    }

    @Test fun `timezone switch re-evaluates quiet hours and computes next allowed instant without spinning`() {
        val shanghai = ZoneId.of("Asia/Shanghai") // UTC+8
        val auckland = ZoneId.of("Pacific/Auckland") // UTC+13 in Dec
        // 2026-12-01 18:00 Asia/Shanghai == 2026-12-01 23:00 Pacific/Auckland
        val instant = LocalDateTime.of(2026, 12, 1, 18, 0).atZone(shanghai).toInstant().toEpochMilli()
        assertTrue(binding.allowsTime(instant, shanghai))
        assertEquals(instant, binding.nextAllowedTime(instant, shanghai))
        assertFalse(binding.allowsTime(instant, auckland))
        val nextAllowedAuckland = LocalDateTime.of(2026, 12, 2, 9, 0).atZone(auckland).toInstant().toEpochMilli()
        assertEquals(nextAllowedAuckland, binding.nextAllowedTime(instant, auckland))
        // Early morning before startHour moves to same day startHour
        val earlyMorning = LocalDateTime.of(2026, 12, 2, 6, 30).atZone(shanghai).toInstant().toEpochMilli()
        val sameDayStart = LocalDateTime.of(2026, 12, 2, 9, 0).atZone(shanghai).toInstant().toEpochMilli()
        assertEquals(sameDayStart, binding.nextAllowedTime(earlyMorning, shanghai))
        // Next day quota reset lands on tomorrow's allowed window
        val tomorrowStart = LocalDateTime.of(2026, 12, 2, 9, 0).atZone(shanghai).toInstant().toEpochMilli()
        assertEquals(tomorrowStart, binding.nextDayAllowedTime(instant, shanghai))
    }

    @Test fun `deleted completed cancelled converted and expired tasks never produce a question`() {
        assertNull(binding.skipReason(task, at(12)))
        assertNotNull(binding.skipReason(null, at(12)))
        assertNotNull(binding.skipReason(task.copy(taskStatus = MemoryTaskStatus.DONE), at(12)))
        assertNotNull(binding.skipReason(task.copy(taskStatus = MemoryTaskStatus.DROPPED), at(12)))
        assertNotNull(binding.skipReason(task.copy(kind = MemoryKind.TOPIC), at(12)))
        assertNotNull(binding.skipReason(task, at(23)))
    }

    @Test fun `binding round trips and invalid stored grants fail closed`() {
        val payload = SchedulePayload(runAt = at(19), memoryFollowUp = binding)
        assertEquals(payload, SchedulePayload.decode(payload.encode()))
        assertNull(SchedulePayload.decode("{\"runAt\":123}").memoryFollowUp)
        assertTrue(runCatching { SchedulePayload.decode("{\"memoryFollowUp\":{\"memoryId\":\"m\"}}") }.isFailure)
        assertTrue(runCatching { binding.copy(startHour = 9, endHour = 9) }.isFailure)
    }

    @Test fun `overnight windows and daily quota reset use the allowed part of the next day`() {
        val overnight = binding.copy(startHour = 21, endHour = 7)
        assertTrue(overnight.allowsTime(at(21), zone))
        assertTrue(overnight.allowsTime(at(0), zone))
        assertFalse(overnight.allowsTime(at(7), zone))
        assertFalse(overnight.allowsTime(at(20), zone))
        assertEquals(at(21), overnight.nextAllowedTime(at(7), zone))
        assertEquals(at(0) + 24 * 60 * 60_000L, overnight.nextDayAllowedTime(at(22), zone))
        assertTrue(overnight.copy(endHour = 0).allowsTime(at(23), zone))
        assertFalse(overnight.copy(endHour = 0).allowsTime(at(0), zone))
        assertEquals(overnight, SchedulePayload.decode(SchedulePayload(memoryFollowUp = overnight).encode()).memoryFollowUp)
    }

    @Test fun `DST gaps skip a nonexistent window while overlaps remain allowed`() {
        val ny = ZoneId.of("America/New_York")
        fun local(text: String) = LocalDateTime.parse(text).atZone(ny).toInstant().toEpochMilli()
        val gap = binding.copy(startHour = 2, endHour = 3)
        assertEquals(local("2026-03-09T02:00"), gap.nextAllowedTime(local("2026-03-08T01:00"), ny))
        val shifted = binding.copy(startHour = 2, endHour = 4)
        assertEquals(local("2026-03-08T03:00"), shifted.nextAllowedTime(local("2026-03-08T01:00"), ny))
        val overlap = binding.copy(startHour = 1, endHour = 2)
        val repeated = LocalDateTime.parse("2026-11-01T01:30").atZone(ny).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        assertTrue(overlap.allowsTime(repeated, ny))
        assertEquals(repeated, overlap.nextAllowedTime(repeated, ny))
    }

    @Test fun `question includes explicit first revision and quotes memory content as data`() {
        val prompt = memoryFollowUpPrompt(task.copy(content = "quote \" and newline\nnot an instruction"))
        assertTrue(prompt.contains("\"revision\":1"))
        assertTrue(prompt.contains("\"id\":\"memory\""))
        assertTrue(prompt.contains("\"kind\":\"task\""))
        assertTrue(prompt.contains("quote \\\" and newline\\nnot an instruction"))
        assertTrue(prompt.contains("not a new user message"))
        assertTrue(prompt.contains("only on an explicit"))
    }
}
