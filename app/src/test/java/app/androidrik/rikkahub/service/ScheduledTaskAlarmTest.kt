package app.androidrik.rikkahub.service

import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.scheduled.MemoryFollowUp
import app.androidrik.rikkahub.data.scheduled.SchedulePayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 闹钟触发时刻的纯函数（docs/design/design-scheduled-ai-tasks.md §六「触发层」）。
 *
 * 钉住两件事：
 * 1. 正常任务 = `nextRunAt + slop`（早 5 秒醒来会查不到 due，空转一轮）；
 * 2. 已经过期的任务（认领后进程死了、或错过的槽位）= `now + slop`，**不能**用过去的时刻
 *    去排闹钟——AlarmManager 对过去时刻会立即投递，造成一次无意义的空跑。
 */
class ScheduledTaskAlarmTest {

    private val now = 1_793_000_000_000L

    @Test
    fun `trigger is nextRunAt plus slop for future task`() {
        val nextRunAt = now + 60_000L
        assertEquals(
            nextRunAt + ScheduledTaskAlarmScheduler.SLOP_MS,
            ScheduledTaskAlarmScheduler.alarmTriggerAt(nextRunAt, now),
        )
    }

    @Test
    fun `trigger falls back to now plus slop for overdue task`() {
        val nextRunAt = now - 120_000L
        assertEquals(
            now + ScheduledTaskAlarmScheduler.SLOP_MS,
            ScheduledTaskAlarmScheduler.alarmTriggerAt(nextRunAt, now),
        )
    }

    @Test
    fun `trigger never fires in the past`() {
        assertEquals(
            now + ScheduledTaskAlarmScheduler.SLOP_MS,
            ScheduledTaskAlarmScheduler.alarmTriggerAt(now, now),
        )
    }

    @Test
    fun `request code is stable per task and distinct across tasks`() {
        val a = "71a0ca9b-d3b0-4bdb-aa8b-26c1c01c7582"
        val b = "1dbb5d02-0c94-485e-87dc-7ab9e2d401c3"
        assertEquals(
            ScheduledTaskAlarmScheduler.alarmRequestCode(a),
            ScheduledTaskAlarmScheduler.alarmRequestCode(a),
        )
        assertNotEquals(
            ScheduledTaskAlarmScheduler.alarmRequestCode(a),
            ScheduledTaskAlarmScheduler.alarmRequestCode(b),
        )
    }

    @Test
    fun `quiet hours defer follow-up arm target to next allowed window and cap at expiresAt`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val evening = LocalDateTime.of(2026, 12, 1, 21, 30).atZone(zone).toInstant().toEpochMilli()
        val nextMorning = LocalDateTime.of(2026, 12, 2, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val expiresLater = LocalDateTime.of(2026, 12, 3, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val followUp = MemoryFollowUp("a", "s", "m", expiresLater, startHour = 9, endHour = 21)
        val task = ScheduledTaskEntity(
            id = followUp.taskId(),
            conversationId = "conv",
            title = "follow-up",
            prompt = "",
            scheduleType = ScheduleType.ONCE.name,
            schedulePayload = SchedulePayload(runAt = evening - 60_000L, memoryFollowUp = followUp).encode(),
            nextRunAt = evening - 60_000L,
            missPolicy = app.androidrik.rikkahub.data.db.entity.MissPolicy.RUN_LATE.name,
            idleOnly = true,
            enabled = true,
            createdAt = evening - 120_000L,
        )
        // Due during quiet hours -> arm at 09:00 next morning instead of now + 5s spin
        val target = effectiveArmTarget(task, now = evening, zone = zone)
        assertEquals(nextMorning, target)
        assertTrue(ScheduledTaskAlarmScheduler.alarmTriggerAt(target, evening) > evening + 60_000L)

        // If expiresAt is earlier than next morning, wake at expiresAt so it expires cleanly
        val earlyExpiry = LocalDateTime.of(2026, 12, 2, 2, 0).atZone(zone).toInstant().toEpochMilli()
        val expiringTask = task.copy(
            schedulePayload = SchedulePayload(
                runAt = evening - 60_000L,
                memoryFollowUp = followUp.copy(expiresAt = earlyExpiry),
            ).encode(),
        )
        assertEquals(earlyExpiry, effectiveArmTarget(expiringTask, now = evening, zone = zone))

        // Already past expiresAt -> arm immediately (nextRunAt) so executor claims and marks expired
        assertEquals(expiringTask.nextRunAt, effectiveArmTarget(expiringTask, now = earlyExpiry + 1_000L, zone = zone))

        // Explicit quota/busy deferral pushes target forward without exceeding expiresAt
        val busyUntil = evening + 15 * 60_000L
        val daytime = LocalDateTime.of(2026, 12, 1, 14, 0).atZone(zone).toInstant().toEpochMilli()
        val daytimeTask = task.copy(nextRunAt = daytime - 60_000L)
        assertEquals(daytime + 15 * 60_000L, effectiveArmTarget(daytimeTask, now = daytime, deferredUntil = daytime + 15 * 60_000L, zone = zone))
        assertEquals(nextMorning, effectiveArmTarget(task, now = evening, deferredUntil = busyUntil, zone = zone))
        // Even during daytime, a future task scheduled into tonight's quiet hours is deferred to next morning
        assertEquals(nextMorning, effectiveArmTarget(task, now = daytime, zone = zone))
    }
}
