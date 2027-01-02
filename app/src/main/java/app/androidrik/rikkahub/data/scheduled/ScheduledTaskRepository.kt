package app.androidrik.rikkahub.data.scheduled

import app.androidrik.rikkahub.utils.JsonInstant

import app.androidrik.rikkahub.data.db.dao.ScheduledTaskDAO
import app.androidrik.rikkahub.data.db.entity.MissPolicy
import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskRunEntity
import app.androidrik.rikkahub.data.db.entity.TargetMode
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow

/**
 * 定时任务表的读写口（docs/design/design-scheduled-ai-tasks.md）。
 *
 * 职责刻意收窄：只管行数据与认领原子性。WorkManager 的排/撤（sweeper 队列）与执行注入
 * 分别在 [ScheduledTaskSweeperKeeper] 与执行层——增删改的调用方（UI/启动）负责在改完
 * `enabled` 后调一次 keeper 的对账。
 */
class ScheduledTaskRepository(
    private val dao: ScheduledTaskDAO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun flowFollowUpRuns(limit: Int = 100): Flow<List<ScheduledTaskRunEntity>> =
        dao.flowFollowUpRuns(limit.coerceIn(1, 100))

    fun flowAll(): Flow<List<ScheduledTaskEntity>> = dao.flowAll()

    suspend fun allTasks(): List<ScheduledTaskEntity> = dao.all()

    suspend fun byId(id: String): ScheduledTaskEntity? = dao.byId(id)

    suspend fun countEnabled(): Int = dao.countEnabled()

    suspend fun successfulFollowUpsToday(assistantId: String, since: Long): Int =
        dao.countSuccessfulFollowUps("memory-follow-up:$assistantId:", since)

    internal suspend fun globalFollowUpDelay(
        limits: FollowUpLimits,
        now: Long,
        expiresAt: Long,
        excludeRun: String? = null,
    ): Long? = limits.deferUntil(now, expiresAt) { dayStart, since ->
        dao.followUpUsage(dayStart, since, excludeRun)
    }

    /** No message was sent. Close the ledger and rearm only the exact slot that was claimed. */
    internal suspend fun deferFollowUp(slot: ScheduledTaskEntity, runId: String, next: Long): Boolean {
        val grant = requireNotNull(slot.memoryFollowUp())
        var rearmed = false
        dao.settleFollowUp(
            slot, runId, clock(), TaskRunStatus.FOLLOW_UP_DEFERRED,
            RunEvidence("no_candidate", "本轮已延期，未发送消息。", "[]"),
        ) { current ->
            rearmed = true
            current.copy(
                enabled = true, nextRunAt = minOf(next, grant.expiresAt),
                lastStatus = TaskRunStatus.FOLLOW_UP_DEFERRED,
                lastRunAt = if (grant.policy == null) null else slot.lastRunAt,
            )
        }
        return rearmed
    }

    suspend fun dueTasks(now: Long = clock()): List<ScheduledTaskEntity> = dao.due(now)

    suspend fun create(
        conversationId: String,
        title: String,
        prompt: String,
        scheduleType: ScheduleType,
        payload: SchedulePayload,
        missPolicy: MissPolicy = MissPolicy.RUN_LATE,
        idleOnly: Boolean = false,
        withGoal: Boolean = false,
        keepLastConversations: Int = 0,
        /** 交付物 JSON 数组（design-deliverable-gate.md §三.2）；null = 不设闸 */
        deliverables: String? = null,
        targetMode: TargetMode = TargetMode.EXISTING,
        assistantId: String? = null,
        /** 创建者（'user'/'ai'，design-proactive-task-management.md §三.4） */
        createdBy: String = ScheduledTaskEntity.CREATED_BY_USER,
        /** AI 建任务时的发起会话溯源 */
        sourceConversationId: String? = null,
        mediaAction: ScheduledMediaAction? = null,
        /** 任务级模型绑定（批次 2）：headless 执行覆盖助手 chatModelId；null = 跟随助手 */
        modelId: String? = null,
        checkExisting: Boolean = false,
        expectedTask: ScheduledTaskEntity? = null,
    ): ScheduledTaskEntity {
        val followUp = payload.memoryFollowUp
        require(followUp == null || (scheduleType == ScheduleType.ONCE && targetMode == TargetMode.EXISTING && mediaAction == null)) {
            "Memory follow-ups must be one-shot conversation tasks"
        }
        if (followUp != null) {
            require(assistantId == null || assistantId == followUp.assistantId)
            require(conversationId.isNotBlank() && createdBy == ScheduledTaskEntity.CREATED_BY_USER)
        }
        if (followUp?.natural != null) {
            followUp.validateNaturalTarget(conversationId)
            require(assistantId == followUp.assistantId && createdBy == ScheduledTaskEntity.CREATED_BY_USER)
            require(idleOnly && missPolicy == MissPolicy.RUN_LATE && payload.runAt > clock())
            require(payload.runAt < followUp.expiresAt && (followUp.policy != null ||
                followUp.expiresAt - payload.runAt <= 48 * 3_600_000L))
        }
        followUp?.policy?.let { policy ->
            require(assistantId == followUp.assistantId && createdBy == ScheduledTaskEntity.CREATED_BY_USER)
            require(conversationId.isNotBlank() && idleOnly && missPolicy == MissPolicy.RUN_LATE)
            policy.validateNew(payload.runAt, followUp.expiresAt)
        }
        val now = clock()
        val entity = ScheduledTaskEntity(
            // Rescheduling the same memory replaces its pending question instead of duplicating it.
            id = followUp?.taskId()
                ?: Uuid.random().toString(),
            conversationId = conversationId,
            targetMode = targetMode.name,
            assistantId = assistantId ?: followUp?.assistantId,
            lastConversationId = null,
            title = title,
            prompt = prompt,
            scheduleType = scheduleType.name,
            schedulePayload = payload.encode(),
            nextRunAt = ScheduleMath.firstRunAt(scheduleType, payload, now),
            lastRunAt = null,
            lastStatus = null,
            missPolicy = missPolicy.name,
            idleOnly = idleOnly,
            withGoal = withGoal,
            keepLastConversations = keepLastConversations,
            deliverables = deliverables?.takeIf { it.isNotBlank() },
            createdBy = createdBy,
            sourceConversationId = sourceConversationId,
            mediaAction = mediaAction?.takeIf { createdBy == ScheduledTaskEntity.CREATED_BY_USER }
                ?.let { JsonInstant.encodeToString(it) },
            modelId = modelId,
            enabled = true,
            createdAt = now,
        )
        if (checkExisting || followUp?.natural != null || followUp?.policy != null) {
            dao.confirmGrant(entity, expectedTask)
        } else dao.upsert(entity)
        return entity
    }

    suspend fun setEnabled(id: String, enabled: Boolean, expected: ScheduledTaskEntity? = null) {
        dao.editTask(id) { task ->
            check(expected == null || expected == task) { "安排已变化，请重新查看" }
            val entry = FollowUpTaskEntry.from(task)
            val grant = entry.binding
            when {
                entry.invalid -> task.copy(enabled = false)
                grant == null -> task.copy(enabled = enabled)
                task.enabled == enabled && (enabled || followUpStatus(task) != FollowUpStatus.RUNNING) -> task
                !enabled -> {
                    val paused = task.invalidate(
                        if (task.enabled || (grant.policy == null && grant.natural == null)) TaskRunStatus.CANCELLED
                        else TaskRunStatus.FOLLOW_UP_STOPPED,
                    )
                    if (grant.policy == null && task.unconsumedOneShot) paused.copy(lastRunAt = null) else paused
                }
                grant.natural != null && followUpStatus(task) != FollowUpStatus.PAUSED -> task
                grant.natural != null && clock() >= grant.expiresAt -> task
                // Deferral records a claim, not a delivery. Only a later explicit pause may be resumed.
                grant.policy == null -> if (task.lastRunAt == null ||
                    (grant.natural != null && task.createdAt > task.lastRunAt)
                ) task.copy(enabled = true, lastStatus = null) else task
                followUpStatus(task) != FollowUpStatus.PAUSED -> task
                else -> {
                    require(grant.taskId() == id && grant.assistantId == task.assistantId)
                    require(grant.policy.attempts < grant.policy.maxAttempts && clock() < grant.expiresAt) { "授权已结束" }
                    task.copy(enabled = true, lastStatus = null)
                }
            }
        }
    }

    private fun ScheduledTaskEntity.invalidate(status: String) = copy(
        enabled = false, lastStatus = status, createdAt = maxOf(clock(), createdAt + 1, (lastRunAt ?: 0) + 1),
    )

    suspend fun stopFollowUp(id: String, expected: ScheduledTaskEntity? = null): Boolean {
        var stopped = false
        dao.editTask(id) { task ->
            check(expected == null || expected == task) { "安排已变化，请重新查看" }
            val grant = task.memoryFollowUp()
            if (grant == null || (grant.policy == null && grant.natural == null) || grant.taskId() != id ||
                followUpStatus(task) !in setOf(FollowUpStatus.PENDING, FollowUpStatus.PAUSED, FollowUpStatus.RUNNING)
            ) return@editTask task
            stopped = true
            task.invalidate(TaskRunStatus.FOLLOW_UP_STOPPED)
        }
        return stopped
    }

    /** Called inside the memory write transaction. Shared stores may have several assistant grants. */
    internal suspend fun stopPoliciesForMemory(storeId: String, memoryId: String) {
        for (task in dao.all()) {
            if (!task.id.startsWith("memory-follow-up:")) continue
            val grant = runCatching { task.memoryFollowUp() }.getOrNull() ?: continue
            if (grant.natural == null && grant.policy != null && grant.storeId == storeId &&
                grant.memoryId == memoryId) stopFollowUp(task.id)
        }
    }

    /** Ledger and slot are committed together. A stale callback may only settle its own ledger. */
    internal suspend fun finishPolicyRun(
        slot: ScheduledTaskEntity, runId: String, status: String, evidence: RunEvidence, replied: Boolean,
    ) {
        val now = clock()
        dao.settleFollowUp(slot, runId, now, status, evidence) { current ->
            if (status == TaskRunStatus.OK) current.afterPolicySuccess(runId, replied, now)
            else current.copy(lastStatus = if (status == TaskRunStatus.CANCELLED) TaskRunStatus.FOLLOW_UP_STOPPED else status)
        }
    }

    /** Explicit user postponement, serialized with claims. A consumed or paused grant cannot be reused. */
    suspend fun postponeFollowUp(
        id: String, delayMillis: Long, expected: ScheduledTaskEntity? = null,
    ): Boolean = dao.editTask(id) { task ->
        check(expected == null || expected == task) { "安排已变化，请重新查看" }
        require(delayMillis in 60_000L..24 * 60 * 60_000L)
        val payload = SchedulePayload.decode(task.schedulePayload)
        val grant = requireNotNull(payload.memoryFollowUp) { "不是记忆跟进任务" }
        require(grant.taskId() == task.id && grant.assistantId == task.assistantId)
        require(task.scheduleType == ScheduleType.ONCE.name && task.targetMode == TargetMode.EXISTING.name)
        val now = clock()
        val pending = grant.natural != null || grant.policy != null || task.unconsumedOneShot
        require(task.enabled && pending && now < grant.expiresAt) {
            "任务已暂停、触发或过期，请从事项重新安排"
        }
        val next = Math.addExact(maxOf(now, task.nextRunAt), delayMillis)
        val revised = if (grant.policy == null && grant.natural == null) {
            grant.copy(expiresAt = Math.addExact(next, 48 * 60 * 60_000L))
        } else grant.also { require(next < it.expiresAt) { "推迟后将超过授权期限" } }
        task.copy(nextRunAt = next, createdAt = maxOf(now, task.createdAt + 1),
            schedulePayload = payload.copy(runAt = next, memoryFollowUp = revised).encode())
    }

    suspend fun rejectInvalidPayload(task: ScheduledTaskEntity, source: String) {
        var rejected = false
        dao.editTask(task.id) { current ->
            if (!current.enabled || current != task) return@editTask current
            rejected = true
            current.copy(enabled = false, lastRunAt = clock(), lastStatus = TaskRunStatus.FAILED)
        }
        if (!rejected) return
        val runId = startRun(task.id, source, task.conversationId.takeIf { it.isNotBlank() })
        finishWithEvidence(runId, "FAILED", RunEvidence("no_candidate", "任务参数损坏，未执行；请重新安排。", "[]"))
    }

    suspend fun delete(id: String) {
        dao.deleteById(id)
        dao.deleteRunsOfTask(id) // 账本无外键，随任务显式清理
    }

    /**
     * 编辑任务（详情页保存）。目标会话不可改（执行锚点）；标题/提示词/周期/策略/idleOnly/withGoal 可改。
     *
     * 周期字段（type/payload）变了才重算 `nextRunAt`——只改标题或提示词不该把用户的既定
     * 槽位推走；周期变了从「现在」取第一个未来槽位（旧槽位对应的是旧周期，无意义）。
     */
    suspend fun update(
        id: String,
        title: String,
        prompt: String,
        scheduleType: ScheduleType,
        payload: SchedulePayload,
        missPolicy: MissPolicy,
        idleOnly: Boolean,
        withGoal: Boolean = false,
        keepLastConversations: Int = 0,
        /** 交付物 JSON 数组；null/空 = 不设闸 */
        deliverables: String? = null,
        editMediaAction: Boolean = false,
        mediaAction: ScheduledMediaAction? = null,
        /** 任务级模型绑定（批次 2）；null = 跟随助手 */
        modelId: String? = null,
    ): Boolean = dao.editTask(id) { existing ->
        val followUp = SchedulePayload.decode(existing.schedulePayload).memoryFollowUp
        require(followUp?.natural == null && payload.memoryFollowUp?.natural == null) { "自然消息须从中心重新授权" }
        require(followUp?.policy == null && payload.memoryFollowUp?.policy == null) { "持续跟进须从待办重新授权" }
        require(followUp == null || (scheduleType == ScheduleType.ONCE && mediaAction == null)) {
            "Memory follow-ups must remain one-shot conversation tasks"
        }
        val newPayload = payload.copy(memoryFollowUp = followUp?.copy(expiresAt = payload.runAt + 48 * 60 * 60_000L)).encode()
        val scheduleChanged = existing.scheduleType != scheduleType.name || existing.schedulePayload != newPayload
        existing.copy(
            title = title.trim(),
            prompt = prompt.trim(),
            scheduleType = scheduleType.name,
            schedulePayload = newPayload,
            nextRunAt = if (scheduleChanged) {
                ScheduleMath.firstRunAt(scheduleType, payload, clock())
            } else {
                existing.nextRunAt
            },
            missPolicy = missPolicy.name,
            idleOnly = idleOnly,
            withGoal = withGoal,
            keepLastConversations = keepLastConversations,
            deliverables = deliverables?.takeIf { it.isNotBlank() },
            mediaAction = if (editMediaAction && existing.createdBy == ScheduledTaskEntity.CREATED_BY_USER) {
                mediaAction?.let { JsonInstant.encodeToString(it) }
            } else existing.mediaAction,
            modelId = modelId,
        )
    }

    suspend fun markTargetGone(id: String) = dao.markTargetGone(id)

    suspend fun linkMediaSession(runId: String, sessionId: String) = dao.linkMediaSession(runId, sessionId)

    suspend fun recordMediaStatus(taskId: String, runId: String, status: String) =
        dao.recordMediaStatus(taskId, runId, status)

    /** A previous attempt must not overwrite a newly scheduled grant's status. */
    suspend fun recordFollowUpStatus(taskId: String, runId: String, status: String) =
        dao.recordClaimStatus(taskId, runId, status)

    suspend fun markAssistantGone(id: String) = dao.markAssistantGone(id)

    suspend fun interruptOldApprovals(before: Long) = dao.interruptOldApprovals(before)

    suspend fun runById(id: String) = dao.runById(id)

    suspend fun finishWithEvidence(runId: String, status: String, evidence: RunEvidence, retries: Int = 0) =
        dao.finishWithEvidence(runId, clock(), status, retries, evidence.memorySync, evidence.summary, evidence.receipts)

    suspend fun retainedSources(taskId: String) = dao.retainedSources(taskId)

    /** NEW_EACH_RUN：记录本轮新建出来的会话 id（供列表/详情跳转） */
    suspend fun recordLastConversation(id: String, conversationId: String) =
        dao.recordLastConversation(id, conversationId)

    suspend fun recordStatus(id: String, status: String) = dao.recordStatus(id, status)

    // ---- 运行账本（P2）：执行层经这里写，UI 经这里读 ----

    /** 一轮执行开始（含 SKIP 静默跳过）。返回账本行 id，执行结束时传给 [finishRun]。 */
    suspend fun startRun(
        taskId: String,
        source: String,
        conversationId: String?,
        startedAt: Long = clock(),
    ): String {
        val run = ScheduledTaskRunEntity(
            id = Uuid.random().toString(),
            taskId = taskId,
            source = source,
            conversationId = conversationId,
            startedAt = startedAt,
            memorySyncStatus = if (source == ScheduledTaskRunEntity.RunSource.SKIP) "disabled" else "unassessed",
            runSummary = if (source == ScheduledTaskRunEntity.RunSource.SKIP) "Skipped trigger; no generation" else null,
        )
        dao.insertRun(run)
        dao.pruneRuns(taskId, RUNS_KEEP_PER_TASK)
        return run.id
    }

    /**
     * 一轮执行落终态（status 见 [TaskRunStatus]；进程死亡时这步不会发生，finished_at 留空）。
     * [gateRetries] = 收尾闸门打回次数（design-deliverable-gate.md §三.4，未挂闸传 0）。
     */
    suspend fun finishRun(
        runId: String,
        status: String,
        finishedAt: Long = clock(),
        gateRetries: Int = 0,
    ) = dao.finishRun(runId, finishedAt, status, gateRetries)

    /** NEW_EACH_RUN：会话是执行中途才建出来的，账本行补记本轮实际会话 */
    suspend fun updateRunConversation(runId: String, conversationId: String) =
        dao.updateRunConversation(runId, conversationId)

    /** 详情页运行历史（新→旧，最近 [limit] 条） */
    fun flowRuns(taskId: String, limit: Int = RUNS_KEEP_PER_TASK): Flow<List<ScheduledTaskRunEntity>> =
        dao.flowRuns(taskId, limit)

    /** 任务中心：跨任务最近运行账本（新→旧，有界；状态/时间以它为准） */
    fun flowRecentRuns(limit: Int = RECENT_RUNS_LIMIT): Flow<List<ScheduledTaskRunEntity>> =
        dao.flowRecentRuns(limit)

    /** 任务中心：未落终态的账本行（进程死亡证据，用于 INTERRUPTED 展示） */
    fun flowUnfinishedRuns(): Flow<List<ScheduledTaskRunEntity>> = dao.flowUnfinishedRuns()

    /** 任务删除时清账本（表间无外键，靠调用方显式清） */
    suspend fun deleteRunsOfTask(taskId: String) = dao.deleteRunsOfTask(taskId)

    /** 自动清理（§4.2）：全量账本行（新→旧） */
    suspend fun allRunsOfTask(taskId: String): List<ScheduledTaskRunEntity> =
        dao.allRunsOfTask(taskId)

    /**
     * 认领（乐观锁）：`seen` 必须是本次 sweep 读到的 `next_run_at`。
     * 返回是否抢到；抢到即已推进（ONCE 已禁用），调用方只管执行。
     */
    suspend fun claim(task: ScheduledTaskEntity, now: Long = clock()): Boolean {
        val entry = FollowUpTaskEntry.from(task)
        if (entry.invalid) return false
        val claimed = if (entry.binding != null) {
            dao.claimFollowUp(task.id, task.nextRunAt, task.createdAt, task.schedulePayload, task.conversationId, now)
        } else if (scheduleTypeOf(task) == ScheduleType.ONCE) {
            dao.claimOnce(task.id, task.nextRunAt, now)
        } else {
            val advanced = ScheduleMath.advance(
                scheduleTypeOf(task), SchedulePayload.decode(task.schedulePayload), task.nextRunAt, now,
            ) ?: return false
            dao.claim(task.id, task.nextRunAt, advanced, now)
        }
        return claimed == 1
    }

    private fun scheduleTypeOf(task: ScheduledTaskEntity): ScheduleType =
        runCatching { ScheduleType.valueOf(task.scheduleType) }.getOrDefault(ScheduleType.ONCE)

    companion object {
        /** 每任务保留的账本行数上限（一天一次的任务 ≈ 两个月的完整历史） */
        const val RUNS_KEEP_PER_TASK = 60

        /**
         * 任务中心一次读多少条最近账本。
         *
         * 任务中心只需要「每个任务最近一轮」；取全量会导致大历史设备首帧很重，
         * 取太小又会让久未运行的任务误显示成「从未运行」。120 条覆盖常见任务量，
         * 单任务完整历史仍在详情页（[flowRuns]）。
         */
        const val RECENT_RUNS_LIMIT = 120
    }
}
