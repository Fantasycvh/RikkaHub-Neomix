package app.androidrik.rikkahub.data.scheduled

import app.androidrik.rikkahub.data.db.dao.ScheduledTaskDAO
import app.androidrik.rikkahub.data.db.entity.MissPolicy
import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskRunEntity
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 仓储层认领语义测试（docs/design/design-scheduled-ai-tasks.md §五）。
 *
 * 没有给 SQLite 用 Robolectric——[FakeScheduledTaskDAO] 在内存里**复刻** claim 的
 * `WHERE next_run_at = :seen` 语义，测的是仓储层的调用形状；SQL 本身由 Room 编译期校验
 * + 真机验证兜底。若日后引入 Robolectric，应把本文件的 FAKE 换成 in-memory Room。
 */
class ScheduledTaskRepositoryTest {
    @Test fun `busy deferrals do not consume the one shot or retain unresolved sources`() = runTest {
        var now = 1000L
        val repo = ScheduledTaskRepository(FakeScheduledTaskDAO()) { now }
        val grant = MemoryFollowUp("a", "s", "m", 200_000L)
        var task = repo.create("c", "t", "p", ScheduleType.ONCE,
            SchedulePayload(runAt = 2000L, memoryFollowUp = grant), assistantId = "a")
        repeat(65) {
            now = task.nextRunAt
            assertTrue(repo.claim(task))
            val run = repo.startRun(task.id, "busy", "c")
            assertTrue(repo.deferFollowUp(task, run, now + 1000L))
            assertFalse(repo.deferFollowUp(task, run, now + 2000L))
            assertEquals("FOLLOW_UP_DEFERRED", repo.runById(run)!!.status)
            assertEquals(0, repo.retainedSources(task.id))
            task = repo.byId(task.id)!!
            assertTrue(task.enabled)
            assertNull(task.lastRunAt)
        }
        repo.setEnabled(task.id, false, task)
        repo.setEnabled(task.id, true)
        assertTrue(repo.postponeFollowUp(task.id, 60_000L))
    }

    @Test fun `legacy deferred one shot can be managed but a cancelled claim cannot be replayed`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, 3000L)
        val task = repo.create("c", "t", "p", ScheduleType.ONCE,
            SchedulePayload(runAt = 4000L, memoryFollowUp = MemoryFollowUp("a", "s", "m", 100_000L)))
        val old = task.copy(lastRunAt = 2000L, lastStatus = "FOLLOW_UP_DEFERRED")
        dao.upsert(old)
        assertTrue(FollowUpTaskEntry.from(old).canToggle)
        assertTrue(repo.postponeFollowUp(old.id, 60_000L, old))
        repo.setEnabled(old.id, false)
        assertTrue(FollowUpTaskEntry.from(repo.byId(old.id)!!).canToggle)
        repo.setEnabled(old.id, true)
        assertTrue(repo.byId(old.id)!!.enabled)
        val cancelled = old.copy(enabled = false, lastStatus = "CANCELLED")
        dao.upsert(cancelled)
        assertFalse(FollowUpTaskEntry.from(cancelled).canToggle)
        repo.setEnabled(old.id, true)
        assertFalse(repo.byId(old.id)!!.enabled)
    }

    @Test fun `damaged grant cannot run as an ordinary task or disable a replacement at the same time`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, 1000L)
        val grant = MemoryFollowUp("a", "s", "m", 100_000L)
        val valid = repo.create("c", "t", "p", ScheduleType.ONCE,
            SchedulePayload(runAt = 2000L, memoryFollowUp = grant), assistantId = "a")
        val invalid = valid.copy(schedulePayload = "{}")
        for (row in listOf(invalid, valid.copy(assistantId = "b"), valid.copy(scheduleType = "DAILY"),
            valid.copy(createdBy = "ai"), valid.copy(mediaAction = "{}"))) {
            dao.upsert(row)
            assertTrue(FollowUpTaskEntry.from(row).invalid)
            assertFalse(repo.claim(row, 2000L))
        }
        dao.upsert(valid)
        repo.rejectInvalidPayload(invalid, "test")
        assertEquals(valid, repo.byId(valid.id))
        assertTrue(repo.allRunsOfTask(valid.id).isEmpty())
        dao.upsert(invalid)
        repo.rejectInvalidPayload(invalid, "test")
        assertFalse(repo.byId(valid.id)!!.enabled)
        assertEquals("FAILED", repo.allRunsOfTask(valid.id).single().status)
    }

    @Test fun `natural grants require private target user consent and a fresh snapshot`() = runTest {
        val repo = ScheduledTaskRepository(FakeScheduledTaskDAO()) { 1000L }
        val id = kotlin.uuid.Uuid.random().toString()
        val chat = kotlin.uuid.Uuid.random()
        val grant = MemoryFollowUp(id, id, naturalKey(chat), 100_000L, 0, 24,
            natural = NaturalContact("旅行", NaturalStyle.CONVERSATION))
        val payload = SchedulePayload(runAt = 10_000L, memoryFollowUp = grant)
        suspend fun create(target: String = chat.toString(), by: String = ScheduledTaskEntity.CREATED_BY_USER) =
            repo.create(target, "主题", "授权说明", ScheduleType.ONCE, payload, idleOnly = true,
                assistantId = id, createdBy = by)
        assertTrue(runCatching { create(target = id) }.isFailure)
        assertTrue(runCatching { create(by = "ai") }.isFailure)
        assertTrue(repo.allTasks().isEmpty())
        val initial = create()
        assertEquals(grant, initial.memoryFollowUp())
        assertTrue(FollowUpTaskEntry.from(initial.copy(conversationId = id)).invalid)
        assertTrue(runCatching { create() }.isFailure)
        assertTrue(runCatching {
            repo.update(initial.id, "edit", "prompt", ScheduleType.ONCE, payload, MissPolicy.RUN_LATE, true)
        }.isFailure)
        assertTrue(repo.claim(initial, 10_000L))
        val run = repo.startRun(initial.id, "test", chat.toString(), startedAt = 10_000L)
        assertTrue(repo.deferFollowUp(initial, run, 15_000L))
        val deferred = repo.byId(initial.id)!!
        assertTrue(runCatching { repo.postponeFollowUp(initial.id, 60_000L, initial) }.isFailure)
        assertTrue(repo.postponeFollowUp(initial.id, 60_000L, deferred))
        val later = repo.byId(initial.id)!!
        assertEquals(75_000L, later.nextRunAt)
        assertEquals(grant, later.memoryFollowUp())
        assertTrue(runCatching { repo.postponeFollowUp(initial.id, 60_000L, later) }.isFailure)
        assertTrue(runCatching { repo.stopFollowUp(initial.id, initial) }.isFailure)
        repo.setEnabled(initial.id, false, later)
        assertEquals(FollowUpStatus.PAUSED, followUpStatus(repo.byId(initial.id)!!))
        repo.setEnabled(initial.id, true)
        assertTrue(repo.byId(initial.id)!!.enabled)
        assertTrue(repo.stopFollowUp(initial.id))
        repo.setEnabled(initial.id, true)
        assertEquals(FollowUpStatus.STOPPED, followUpStatus(repo.byId(initial.id)!!))
    }

    @Test fun `global cooldown spans assistants and excludes non follow ups and declined runs`() = runTest {
        val now = 1_800_000_000_000L
        val repo = ScheduledTaskRepository(FakeScheduledTaskDAO()) { now }
        val limits = FollowUpLimits(cooldownMinutes = 30, dailyMax = 5)
        val expires = now + 24 * 60 * 60_000L
        val ok = repo.startRun("memory-follow-up:a:item", "alarm", null, now - 60_000L)
        repo.finishRun(ok, "OK")
        repo.startRun("ordinary", "alarm", null)
        val skip = repo.startRun("memory-follow-up:b:skip", "alarm", null)
        repo.finishRun(skip, "FOLLOW_UP_SKIPPED")
        val current = repo.startRun("memory-follow-up:b:next", "worker", null)
        assertEquals(now + 30 * 60_000L, repo.globalFollowUpDelay(limits, now, expires))
        assertEquals(now + 29 * 60_000L, repo.globalFollowUpDelay(limits, now, expires, current))
        assertNull(repo.globalFollowUpDelay(limits, now + 29 * 60_000L, expires, current))
    }

    @Test fun `paused grants wait for expiry without blocking the expired skip`() = runTest {
        val paused = FollowUpLimits(paused = true)
        assertEquals(5_000L, paused.deferUntil(1_000, 5_000) { _, _ -> error("no ledger read") })
        assertNull(paused.deferUntil(5_000, 5_000) { _, _ -> error("no ledger read") })
    }

    @Test fun `global day uses local midnight not a fixed duration and cannot extend a grant`() = runTest {
        val zone = java.time.ZoneId.of("America/New_York")
        val now = java.time.Instant.parse("2026-03-08T05:15:00Z").toEpochMilli()
        val reset = java.time.Instant.parse("2026-03-09T04:00:00Z").toEpochMilli()
        val limits = FollowUpLimits(cooldownMinutes = 30, dailyMax = 2)
        assertEquals(reset, limits.deferUntil(now, reset + 1, zone) { day, since ->
            assertEquals(now - 15 * 60_000L, day)
            assertEquals(now - 30 * 60_000L, since)
            FollowUpUsage(2, now)
        })
        assertEquals(reset - 1, limits.deferUntil(now, reset - 1, zone) { _, _ -> FollowUpUsage(2, now) })
        assertEquals(now + 10 * 60_000L, limits.deferUntil(now, reset, zone) { _, _ ->
            FollowUpUsage(0, now - 20 * 60_000L)
        })
    }

    @Test fun `user pause prevents an already claimed worker from rearming its grant`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = ScheduledTaskRepository(dao) { 3000L }
        val grant = MemoryFollowUp("a", "s", "m", 100_000L)
        val task = repo.create("c", "t", "p", ScheduleType.ONCE, SchedulePayload(runAt = 4000, memoryFollowUp = grant), assistantId = "a")
        assertTrue(repo.claim(task, 4000))
        val run = repo.startRun(task.id, "test", conversationId = "c", startedAt = 4000)
        repo.setEnabled(task.id, false)
        assertFalse(repo.deferFollowUp(task, run, 5000))
        assertFalse(repo.byId(task.id)!!.enabled)
        repo.setEnabled(task.id, true)
        assertFalse(repo.byId(task.id)!!.enabled)
    }
    @Test fun `postpone preserves one grant and rejects stale claims paused consumed and expired tasks`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = ScheduledTaskRepository(dao) { 1000L }
        val grant = MemoryFollowUp("a", "s", "m", 100_000L)
        val before = repo.create(conversationId = "c", assistantId = "a", title = "follow", prompt = "question", scheduleType = ScheduleType.ONCE,
            payload = SchedulePayload(runAt = 10_000L, memoryFollowUp = grant))
        assertTrue(repo.postponeFollowUp(before.id, 60_000))
        val after = repo.byId(before.id)!!
        assertEquals(70_000L, after.nextRunAt)
        assertEquals(before.id, after.id)
        assertEquals(grant.copy(expiresAt = 70_000L + 48 * 60 * 60_000L), after.memoryFollowUp())
        assertEquals(0, dao.claimFollowUp(before.id, before.nextRunAt, before.createdAt, before.schedulePayload, before.conversationId, 1000))
        dao.rows[before.id] = after.copy(enabled = false)
        assertTrue(runCatching { repo.postponeFollowUp(before.id, 60_000) }.isFailure)
        dao.rows[before.id] = after.copy(lastRunAt = 900)
        assertTrue(runCatching { repo.postponeFollowUp(before.id, 60_000) }.isFailure)
        dao.rows[before.id] = before.copy(schedulePayload = SchedulePayload(runAt = 10_000, memoryFollowUp = grant.copy(expiresAt = 999)).encode())
        assertTrue(runCatching { repo.postponeFollowUp(before.id, 60_000) }.isFailure)
    }
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millis(date: String): Long =
        LocalDateTime.parse(date).atZone(zone).toInstant().toEpochMilli()

    private class FakeScheduledTaskDAO : ScheduledTaskDAO {
        val rows = ConcurrentHashMap<String, ScheduledTaskEntity>()
        private val flow = MutableStateFlow(0L)

        private fun bump() { flow.value += 1 }

        override fun flowAll(): Flow<List<ScheduledTaskEntity>> =
            flow.map { rows.values.sortedBy { it.createdAt } }

        override suspend fun byId(id: String): ScheduledTaskEntity? = rows[id]

        override suspend fun all(): List<ScheduledTaskEntity> = rows.values.sortedBy { it.createdAt }

        override suspend fun due(now: Long): List<ScheduledTaskEntity> =
            rows.values.filter { it.enabled && it.nextRunAt <= now }

        override suspend fun countEnabled(): Int = rows.values.count { it.enabled }

        override suspend fun countSuccessfulFollowUps(prefix: String, since: Long): Int =
            runs.values.count { it.taskId.startsWith(prefix) && it.startedAt >= since && (it.status == null || it.status == "OK") }

        override suspend fun followUpUsage(dayStart: Long, since: Long, excludeRun: String?): FollowUpUsage {
            val counted = runs.values.filter {
                it.taskId.startsWith("memory-follow-up:") && it.startedAt >= since &&
                    (it.status == null || it.status == "OK") && it.id != excludeRun
            }
            return FollowUpUsage(counted.count { it.startedAt >= dayStart }, counted.maxOfOrNull { it.startedAt })
        }

        override suspend fun upsert(entity: ScheduledTaskEntity) {
            rows[entity.id] = entity
            bump()
        }

        override suspend fun deleteById(id: String) {
            rows.remove(id)
            bump()
        }

        override suspend fun setEnabled(id: String, enabled: Boolean) {
            rows[id] = rows[id]!!.copy(enabled = enabled)
            bump()
        }

        override suspend fun enableUnfiredFollowUp(id: String) {
            rows[id]?.takeIf { it.lastRunAt == null }?.let { rows[id] = it.copy(enabled = true); bump() }
        }

        override suspend fun markTargetGone(id: String) {
            rows[id] = rows[id]!!.copy(enabled = false, lastStatus = "TARGET_GONE")
            bump()
        }

        override suspend fun markAssistantGone(id: String) {
            rows[id] = rows[id]!!.copy(enabled = false, lastStatus = "ASSISTANT_GONE")
            bump()
        }

        override suspend fun recordLastConversation(id: String, conversationId: String) {
            rows[id] = rows[id]!!.copy(lastConversationId = conversationId)
            bump()
        }

        override suspend fun claim(id: String, seen: Long, advanced: Long, claimedAt: Long): Int {
            val current = rows[id] ?: return 0
            if (!current.enabled || current.nextRunAt != seen) return 0
            rows[id] = current.copy(nextRunAt = advanced, lastRunAt = claimedAt)
            bump()
            return 1
        }

        override suspend fun claimOnce(id: String, seen: Long, claimedAt: Long): Int {
            val current = rows[id] ?: return 0
            if (!current.enabled || current.nextRunAt != seen) return 0
            rows[id] = current.copy(enabled = false, lastRunAt = claimedAt)
            bump()
            return 1
        }

        override suspend fun claimFollowUp(id: String, seen: Long, createdAt: Long, payload: String, conversationId: String, claimedAt: Long): Int {
            val row = rows[id] ?: return 0
            if (row.createdAt != createdAt || row.schedulePayload != payload || row.conversationId != conversationId) return 0
            return claimOnce(id, seen, claimedAt).also { if (it == 1) recordStatusForClaim(id) }
        }

        private fun recordStatusForClaim(id: String) {
            rows[id] = rows.getValue(id).copy(lastStatus = null)
        }

        override suspend fun recordStatus(id: String, status: String) {
            rows[id] = rows[id]!!.copy(lastStatus = status)
            bump()
        }

        // ---- 运行账本（Fake：内存 map，供 Repository 层测试的调用形状）----

        val runs = ConcurrentHashMap<String, ScheduledTaskRunEntity>()

        override suspend fun insertRun(run: ScheduledTaskRunEntity) {
            runs[run.id] = run
            bump()
        }

        override suspend fun finishRun(id: String, finishedAt: Long, status: String, gateRetries: Int) {
            runs[id] = runs[id]!!.copy(finishedAt = finishedAt, status = status, gateRetries = gateRetries)
            bump()
        }

        override suspend fun interruptOldApprovals(before: Long) { runs.replaceAll { _, row ->
            if (row.memorySyncStatus in setOf("pending_approval", "writing") && row.startedAt < before) row.copy(memorySyncStatus = "interrupted") else row }; bump() }
        override suspend fun runById(id: String) = runs[id]

        override suspend fun linkMediaSession(id: String, sessionId: String) {
            runs[id]?.let { runs[id] = it.copy(mediaSessionId = sessionId) }
        }

        override suspend fun recordMediaStatus(taskId: String, runId: String, status: String) {
            val run = runs[runId] ?: return
            val task = rows[taskId] ?: return
            if (run.taskId == taskId && task.createdAt <= run.startedAt && (task.lastRunAt ?: Long.MAX_VALUE) <= run.startedAt) recordStatus(taskId, status)
        }
        override suspend fun updateMemoryEvidence(id: String, state: String, receipts: String): Int {
            val row = runs[id] ?: return 0
            if (row.finishedAt != null) return 0
            runs[id] = row.copy(memorySyncStatus = state, memoryReceipts = receipts)
            bump()
            return 1
        }
        override suspend fun finishWithEvidence(id: String, at: Long, status: String, retries: Int, memory: String, summary: String, receipts: String) {
            runs[id] = runs[id]!!.copy(finishedAt = at, status = status, gateRetries = retries, memorySyncStatus = memory, runSummary = summary, memoryReceipts = receipts); bump()
        }
        override suspend fun retainedSources(taskId: String) = runs.values.count { it.taskId == taskId && it.conversationId != null &&
            it.memorySyncStatus !in setOf("legacy", "saved", "no_candidate", "disabled", "unsupported", "capacity_blocked") }

        override suspend fun updateRunConversation(id: String, conversationId: String) {
            runs[id] = runs[id]!!.copy(conversationId = conversationId)
            bump()
        }

        override fun flowRuns(taskId: String, limit: Int): Flow<List<ScheduledTaskRunEntity>> =
            flow.map {
                runs.values.filter { it.taskId == taskId }
                    .sortedByDescending { it.startedAt }
                    .take(limit)
            }

        override fun flowFollowUpRuns(limit: Int): Flow<List<ScheduledTaskRunEntity>> =
            flow.map {
                runs.values.filter { it.taskId.startsWith("memory-follow-up:") && it.status == "OK" && it.finishedAt != null }
                    .sortedWith(compareByDescending<ScheduledTaskRunEntity> { it.startedAt }.thenByDescending { it.id })
                    .take(limit)
            }

        override fun flowRecentRuns(limit: Int): Flow<List<ScheduledTaskRunEntity>> =
            flow.map {
                runs.values.sortedByDescending { it.startedAt }.take(limit)
            }

        override fun flowUnfinishedRuns(): Flow<List<ScheduledTaskRunEntity>> =
            flow.map {
                runs.values.filter { it.finishedAt == null }.sortedByDescending { it.startedAt }
            }

        override suspend fun allRunsOfTask(taskId: String): List<ScheduledTaskRunEntity> =
            runs.values.filter { it.taskId == taskId }.sortedByDescending { it.startedAt }

        override suspend fun deleteRunsOfTask(taskId: String) {
            runs.values.removeAll { it.taskId == taskId }
        }

        override suspend fun pruneRuns(taskId: String, keep: Int) {
            runs.values.filter { it.taskId == taskId }
                .sortedByDescending { it.startedAt }
                .drop(keep)
                .forEach { runs.remove(it.id) }
        }
    }

    private fun repository(dao: FakeScheduledTaskDAO, now: Long) =
        ScheduledTaskRepository(dao, clock = { now })

    private var seedCounter = 0

    private suspend fun ScheduledTaskRepository.policyTask(
        max: Int = 4, expires: Long = 400_000_000L, expected: ScheduledTaskEntity? = null,
    ): ScheduledTaskEntity = create("c", "t", "p", ScheduleType.ONCE, SchedulePayload(runAt = 2000L,
        memoryFollowUp = MemoryFollowUp("a", "s", "m", expires, 0, 24, FollowUpPolicy(max, 6))),
        assistantId = "a", idleOnly = true, expectedTask = expected)

    @Test fun `successful runs settle once and only consume the authorized number of slots`() = runTest {
        val dao = FakeScheduledTaskDAO()
        var now = 1000L
        val repo = ScheduledTaskRepository(dao) { now }
        var slot = repo.policyTask()
        for ((index, gap) in listOf(6, 12, 6, 0).withIndex()) {
            now = slot.nextRunAt
            assertTrue(repo.claim(slot, now))
            assertFalse(repo.claim(slot, now))
            assertEquals(FollowUpStatus.RUNNING, followUpStatus(repo.byId(slot.id)!!))
            val run = repo.startRun(slot.id, "test", "c")
            now += 4000
            repeat(2) {
                repo.finishPolicyRun(slot, run, "OK", RunEvidence("saved", "", "[]"), replied = index == 2)
            }
            slot = repo.byId(slot.id)!!
            val policy = slot.memoryFollowUp()!!.policy!!
            assertEquals(index + 1, policy.attempts)
            assertEquals(run, policy.lastRunId)
            assertEquals(gap > 0, slot.enabled)
            if (gap > 0) assertEquals(now + gap * 3_600_000L, slot.nextRunAt)
        }
        repo.setEnabled(slot.id, true)
        assertEquals(FollowUpStatus.ASKED, followUpStatus(repo.byId(slot.id)!!))
        assertEquals(4, dao.runs.size)
    }

    @Test fun `postpone pause and replace cannot extend or silently reset a policy`() = runTest {
        val repo = repository(FakeScheduledTaskDAO(), 1000L)
        val first = repo.policyTask(expires = 30_000_000L)
        assertTrue(repo.postponeFollowUp(first.id, 60_000L))
        assertEquals(first.memoryFollowUp(), repo.byId(first.id)!!.memoryFollowUp())
        assertTrue(runCatching { repo.postponeFollowUp(first.id, 31_000_000L) }.isFailure)
        repo.setEnabled(first.id, false)
        val paused = repo.byId(first.id)!!
        assertEquals(FollowUpStatus.PAUSED, followUpStatus(paused))
        assertTrue(runCatching { repo.stopFollowUp(first.id, first) }.isFailure)
        assertTrue(runCatching { repo.setEnabled(first.id, true, first) }.isFailure)
        assertTrue(runCatching { repo.policyTask(expected = first) }.isFailure)
        assertTrue(runCatching { repo.update(first.id, "t", "p", ScheduleType.ONCE,
            SchedulePayload(runAt = 3000), MissPolicy.RUN_LATE, true) }.isFailure)
        repo.setEnabled(first.id, true)
        assertTrue(repo.byId(first.id)!!.enabled)
        assertTrue(repo.stopFollowUp(first.id))
        repo.setEnabled(first.id, true)
        val stopped = repo.byId(first.id)!!
        assertEquals(FollowUpStatus.STOPPED, followUpStatus(stopped))
        assertTrue(repo.policyTask(expected = stopped).enabled)
    }

    @Test fun `completion during a claim settles the ledger without reviving the policy`() = runTest {
        val dao = FakeScheduledTaskDAO()
        var now = 1000L
        val repo = ScheduledTaskRepository(dao) { now }
        val slot = repo.policyTask()
        now = 2000L
        assertTrue(repo.claim(slot, now))
        val run = repo.startRun(slot.id, "test", "c")
        repo.stopPoliciesForMemory("other", "m")
        assertEquals(FollowUpStatus.RUNNING, followUpStatus(repo.byId(slot.id)!!))
        repo.stopPoliciesForMemory("s", "m")
        repo.finishPolicyRun(slot, run, "OK", RunEvidence("saved", "", "[]"), false)
        assertEquals("OK", repo.runById(run)!!.status)
        assertEquals(FollowUpStatus.STOPPED, followUpStatus(repo.byId(slot.id)!!))
        assertFalse(repo.deferFollowUp(slot, run, 5000))
    }

    @Test fun `failed and late runs are never rearmed`() = runTest {
        for (status in listOf("FAILED", "CANCELLED", "OK")) {
            var now = 1000L
            val repo = ScheduledTaskRepository(FakeScheduledTaskDAO()) { now }
            val slot = repo.policyTask(expires = 22_000_000L)
            now = 2000L
            assertTrue(repo.claim(slot, now))
            val run = repo.startRun(slot.id, "test", "c")
            if (status == "OK") now += 500_000L
            repo.finishPolicyRun(slot, run, status, RunEvidence("no_candidate", "", "[]"), false)
            repo.setEnabled(slot.id, true)
            val closed = repo.byId(slot.id)!!
            assertFalse(closed.enabled)
            assertFalse(repo.deferFollowUp(slot, run, now + 1000L))
            assertEquals(if (status == "OK") 1 else 0, closed.memoryFollowUp()!!.policy!!.attempts)
        }
    }

    @Test fun `old follow up snapshot cannot consume a replacement with a different recipient at the same time`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, 1000L)
        val payload = SchedulePayload(runAt = 10_000L, memoryFollowUp = MemoryFollowUp("a", "s", "m", 100_000L))
        val old = repo.create("old-recipient", "t", "p", ScheduleType.ONCE, payload)
        val latest = repo.create("new-recipient", "t", "p", ScheduleType.ONCE, payload)
        assertFalse(repo.claim(old, 10_000L))
        assertTrue(repo.byId(latest.id)!!.enabled)
        assertTrue(repo.claim(latest, 10_000L))
    }

    @Test fun `rescheduling a memory replaces its pending follow up and preserves library binding on edit`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, 1000L)
        val binding = MemoryFollowUp("assistant", "library", "memory", 200_000_000L)
        suspend fun create(at: Long) = repo.create("conversation", "Follow up", "placeholder", ScheduleType.ONCE,
            SchedulePayload(runAt = at, memoryFollowUp = binding), idleOnly = true)
        val first = create(10_000L)
        val replacement = create(20_000L)
        assertEquals(first.id, replacement.id)
        assertEquals(1, repo.allTasks().size)
        assertTrue(repo.update(first.id, "new title", "changed placeholder", ScheduleType.ONCE,
            SchedulePayload(runAt = 30_000L), MissPolicy.RUN_LATE, true))
        val edited = repo.byId(first.id)!!
        assertEquals("library", edited.memoryFollowUp()!!.storeId)
        assertEquals("memory", edited.memoryFollowUp()!!.memoryId)
        assertEquals(30_000L, edited.nextRunAt)
        assertTrue(runCatching { repo.update(first.id, "t", "p", ScheduleType.DAILY,
            SchedulePayload(), MissPolicy.RUN_LATE, true) }.isFailure)
    }

    @Test fun `deferred check in cannot overwrite a newer user reschedule`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, 1000L)
        val first = repo.create("conversation", "t", "p", ScheduleType.ONCE,
            SchedulePayload(runAt = 2000L, memoryFollowUp = MemoryFollowUp("a", "s", "m", 100_000L)))
        assertEquals(1, dao.claimOnce(first.id, first.nextRunAt, 2000L))
        val runId = repo.startRun(first.id, "test", conversationId = first.conversationId, startedAt = 2001L)
        assertTrue(repo.deferFollowUp(first, runId, 3000L))
        assertEquals(3000L, repo.byId(first.id)!!.nextRunAt)
        assertEquals(1, dao.claimOnce(first.id, 3000L, 3001L))
        assertFalse(repo.deferFollowUp(first, runId, 9999L))
        assertFalse(repo.byId(first.id)!!.enabled)
        repo.setEnabled(first.id, true)
        assertFalse("An already triggered one-shot grant cannot be re-enabled", repo.byId(first.id)!!.enabled)
    }

    private suspend fun seed(
        dao: FakeScheduledTaskDAO,
        type: ScheduleType,
        nextRunAt: Long,
    ): ScheduledTaskEntity {
        val entity = ScheduledTaskEntity(
            id = "task-${type.name}-${seedCounter++}",
            conversationId = "00000000-0000-0000-0000-000000000001",
            title = "t",
            prompt = "p",
            scheduleType = type.name,
            schedulePayload = SchedulePayload(hour = 8, minute = 0, intervalMinutes = 60).encode(),
            nextRunAt = nextRunAt,
            missPolicy = MissPolicy.RUN_LATE.name,
            idleOnly = false,
            enabled = true,
            createdAt = 0,
        )
        dao.upsert(entity)
        return entity
    }

    @Test
    fun `claim advances nextRunAt and rejects the second concurrent claim`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val task = seed(dao, ScheduleType.DAILY, nextRunAt = millis("2026-10-30T08:00"))
        val repo = repository(dao, now = millis("2026-10-30T08:05"))

        assertTrue(repo.claim(task))
        val after = dao.rows[task.id]!!
        assertEquals(millis("2026-10-31T08:00"), after.nextRunAt)

        // 用「看到时」的旧 next_run_at 再认领一次：乐观锁拒绝
        assertFalse(repo.claim(task))
    }

    @Test
    fun `claim ONCE disables the task`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val task = seed(dao, ScheduleType.ONCE, nextRunAt = millis("2026-10-30T08:00"))
        val repo = repository(dao, now = millis("2026-10-30T08:05"))

        assertTrue(repo.claim(task))
        val after = dao.rows[task.id]!!
        assertFalse(after.enabled)
        assertEquals(millis("2026-10-30T08:00"), after.nextRunAt)
    }

    @Test
    fun `claim skips disabled rows`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val task = seed(dao, ScheduleType.DAILY, nextRunAt = millis("2026-10-30T08:00"))
        dao.setEnabled(task.id, false)
        val repo = repository(dao, now = millis("2026-10-30T08:05"))

        assertFalse(repo.claim(task))
    }

    @Test
    fun `dueTasks only returns enabled and due rows`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val due = seed(dao, ScheduleType.DAILY, nextRunAt = millis("2026-10-30T08:00"))
        val future = seed(dao, ScheduleType.DAILY, nextRunAt = millis("2026-11-30T08:00"))
        val disabled = seed(dao, ScheduleType.DAILY, nextRunAt = millis("2026-10-30T07:00"))
        dao.setEnabled(disabled.id, false)
        val repo = repository(dao, now = millis("2026-10-30T09:00"))

        assertEquals(listOf(due.id), repo.dueTasks().map { it.id })
        assertNotNull(dao.byId(future.id))
    }

    @Test
    fun `create computes a future first run and persists the payload`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, now = millis("2026-10-30T09:00"))

        val created = repo.create(
            conversationId = "00000000-0000-0000-0000-000000000002",
            title = "digest",
            prompt = "summarize",
            scheduleType = ScheduleType.DAILY,
            payload = SchedulePayload(hour = 8, minute = 0),
        )

        assertEquals("2026-10-31T08:00", LocalDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(created.nextRunAt), zone,
        ).toString())
        assertEquals(SchedulePayload(hour = 8, minute = 0), SchedulePayload.decode(created.schedulePayload))
        assertTrue(created.enabled)
    }

    @Test
    fun `update keeps nextRunAt when only text fields change`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, now = millis("2026-10-30T09:00"))
        val created = repo.create(
            conversationId = "c",
            title = "t",
            prompt = "p",
            scheduleType = ScheduleType.DAILY,
            payload = SchedulePayload(hour = 8, minute = 0),
        )
        val before = dao.byId(created.id)!!

        repo.update(created.id, title = "renamed", prompt = "new prompt", scheduleType = ScheduleType.DAILY,
            payload = SchedulePayload(hour = 8, minute = 0), missPolicy = MissPolicy.RUN_LATE, idleOnly = false)

        val after = dao.byId(created.id)!!
        assertEquals(before.nextRunAt, after.nextRunAt)
        assertEquals("renamed", after.title)
        assertEquals("new prompt", after.prompt)
    }

    @Test
    fun `update recomputes nextRunAt when the schedule changes`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, now = millis("2026-10-30T09:00"))
        val created = repo.create(
            conversationId = "c",
            title = "t",
            prompt = "p",
            scheduleType = ScheduleType.DAILY,
            payload = SchedulePayload(hour = 8, minute = 0),
        )
        val before = dao.byId(created.id)!!

        // 改成每周三 22:00：nextRunAt 必须重算（今天是周四 → 下个周三）
        repo.update(created.id, title = "t", prompt = "p", scheduleType = ScheduleType.WEEKLY,
            payload = SchedulePayload(hour = 22, minute = 0, dayOfWeek = 3),
            missPolicy = MissPolicy.SKIP, idleOnly = true)

        val after = dao.byId(created.id)!!
        assertTrue(after.nextRunAt != before.nextRunAt)
        assertEquals("2026-11-04T22:00", LocalDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(after.nextRunAt), zone,
        ).toString())
        assertEquals(MissPolicy.SKIP.name, after.missPolicy)
        assertTrue(after.idleOnly)
    }


    // ---- 运行账本（P2）----

    @Test
    fun `startRun and finishRun write ledger with terminal status`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, now = millis("2026-10-30T08:00"))
        val runId = repo.startRun("task-1", source = "alarm", conversationId = null)
        val started = dao.runs[runId]!!
        assertEquals(null, started.status)
        assertEquals(null, started.finishedAt)

        repo.finishRun(runId, status = "OK")
        val finished = dao.runs[runId]!!
        assertEquals("OK", finished.status)
        assertEquals(millis("2026-10-30T08:00"), finished.finishedAt)
    }

    @Test
    fun `task center ledger flows expose recent runs and unfinished runs separately`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, now = millis("2026-10-30T08:00"))

        val finished = repo.startRun("task-1", source = "alarm", conversationId = "c", startedAt = 100L)
        repo.finishRun(finished, status = "OK", finishedAt = 150L)
        val unfinished = repo.startRun("task-2", source = "worker", conversationId = null, startedAt = 200L)

        // 最近账本：跨任务、新→旧，供任务中心取「每任务最近一轮」。
        assertEquals(
            listOf(unfinished, finished),
            repo.flowRecentRuns().first().map { it.id },
        )
        // 未终态账本：只含 finished_at 留空的行；任务中心据此显示 INTERRUPTED，
        // 而不是把「进程死亡」误画成 RUNNING（注册表重启后为空）。
        assertEquals(listOf(unfinished), repo.flowUnfinishedRuns().first().map { it.id })
    }

    @Test fun `restart invalidates old approval waits but leaves current process waits alone`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, now = 100L)
        val old = repo.startRun("task", "alarm", "source", startedAt = 10L)
        val current = repo.startRun("task", "alarm", "source", startedAt = 200L)
        assertEquals(1, dao.updateMemoryEvidence(old, "pending_approval", "[]"))
        assertEquals(1, dao.updateMemoryEvidence(current, "pending_approval", "[]"))
        repo.interruptOldApprovals(100L)
        assertEquals("interrupted", dao.runs[old]!!.memorySyncStatus)
        assertEquals("pending_approval", dao.runs[current]!!.memorySyncStatus)
    }

    @Test
    fun `delete removes task and its run history`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, now = millis("2026-10-30T08:00"))
        val created = repo.create(
            conversationId = "c", title = "t", prompt = "p",
            scheduleType = ScheduleType.DAILY, payload = SchedulePayload(hour = 8, minute = 0),
        )
        repo.startRun(created.id, source = "alarm", conversationId = "c")
        assertTrue(dao.runs.isNotEmpty())

        repo.delete(created.id)
        assertNull(dao.byId(created.id))
        assertTrue(dao.runs.values.none { it.taskId == created.id })
    }

    @Test
    fun `settled runs reject in-flight evidence updates while crash-interrupted runs stay updatable`() = runTest {
        val dao = FakeScheduledTaskDAO()
        val repo = repository(dao, now = 1_000L)
        val settled = repo.startRun("task", "alarm", "conv-1", startedAt = 100L)
        val crashed = repo.startRun("task", "alarm", "conv-2", startedAt = 200L)

        // Settled row (finished_at IS NOT NULL) rejects subsequent in-flight updates.
        repo.finishWithEvidence(settled, "OK", RunEvidence("saved", "final-summary", """[{"id":"m1"}]"""))
        assertEquals(0, dao.updateMemoryEvidence(settled, "writing", "[]"))
        val settledRow = dao.runById(settled)!!
        assertEquals("saved", settledRow.memorySyncStatus)
        assertEquals("""[{"id":"m1"}]""", settledRow.memoryReceipts)
        assertEquals("final-summary", settledRow.runSummary)
        assertEquals("OK", settledRow.status)
        assertEquals(1_000L, settledRow.finishedAt)

        // Missing runId also returns 0.
        assertEquals(0, dao.updateMemoryEvidence("missing-run", "disabled", "[]"))

        // Crash-recovery row (interruptOldApprovals keeps finished_at == null) stays updatable.
        assertEquals(1, dao.updateMemoryEvidence(crashed, "pending_approval", """[{"id":"pending"}]"""))
        repo.interruptOldApprovals(before = 500L)
        assertEquals("interrupted", dao.runById(crashed)!!.memorySyncStatus)
        assertNull(dao.runById(crashed)!!.finishedAt)
        assertEquals(1, dao.updateMemoryEvidence(crashed, "saved", """[{"id":"recovered"}]"""))
        assertEquals("saved", dao.runById(crashed)!!.memorySyncStatus)
        assertEquals("""[{"id":"recovered"}]""", dao.runById(crashed)!!.memoryReceipts)

        // Source guard on real ScheduledTaskDAO SQL.
        val daoFile = listOf(
            File("src/main/java/app/androidrik/rikkahub/data/db/dao/ScheduledTaskDAO.kt"),
            File("app/src/main/java/app/androidrik/rikkahub/data/db/dao/ScheduledTaskDAO.kt"),
        ).first { it.isFile }.readText()
        assertTrue(
            "ScheduledTaskDAO.updateMemoryEvidence must guard finished_at IS NULL and return Int",
            "UPDATE scheduled_task_runs SET memory_sync_status = :state, memory_receipts = :receipts WHERE id = :id AND finished_at IS NULL" in daoFile &&
                "suspend fun updateMemoryEvidence(id: String, state: String, receipts: String): Int" in daoFile,
        )
        assertFalse(
            "ScheduledTaskDAO must not expose unguarded updateMemorySync",
            "fun updateMemorySync(" in daoFile,
        )
    }
}
