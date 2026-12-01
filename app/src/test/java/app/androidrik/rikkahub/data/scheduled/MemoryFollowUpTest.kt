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
        assertTrue(runCatching { binding.copy(startHour = 21, endHour = 9) }.isFailure)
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
