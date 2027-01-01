package app.androidrik.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskRunEntity
import app.androidrik.rikkahub.data.scheduled.FollowUpUsage
import app.androidrik.rikkahub.data.scheduled.RunEvidence
import kotlinx.coroutines.flow.Flow

/**
 * 定时任务表（docs/design/design-scheduled-ai-tasks.md）。
 *
 * [claim] 是幂等核心：`WHERE next_run_at = :seen` 的乐观锁——认领即推进，两个 sweep 窗口
 * 同时醒来也只有一个能改到行（rowCount == 1）；认领后 Worker 被杀不回滚，任务不卡中间态。
 */
@Dao
interface ScheduledTaskDAO {
    @Query("""
        SELECT * FROM scheduled_task_runs
        WHERE task_id GLOB 'memory-follow-up:*' AND status = 'OK' AND finished_at IS NOT NULL
        ORDER BY started_at DESC, id DESC LIMIT :limit
    """)
    fun flowFollowUpRuns(limit: Int): Flow<List<ScheduledTaskRunEntity>>

    @Query("SELECT * FROM scheduled_tasks ORDER BY created_at ASC")
    fun flowAll(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks")
    suspend fun all(): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id")
    suspend fun byId(id: String): ScheduledTaskEntity?

    /** sweeper 的到期查询；索引 next_run_at */
    @Query("SELECT * FROM scheduled_tasks WHERE enabled = 1 AND next_run_at <= :now")
    suspend fun due(now: Long): List<ScheduledTaskEntity>

    @Query("SELECT COUNT(*) FROM scheduled_tasks WHERE enabled = 1")
    suspend fun countEnabled(): Int

    @Query("SELECT COUNT(*) FROM scheduled_task_runs WHERE task_id LIKE :prefix || '%' AND started_at >= :since AND (status = 'OK' OR status IS NULL)")
    suspend fun countSuccessfulFollowUps(prefix: String, since: Long): Int

    /** An in-progress run reserves a slot. Exclude only our own reservation on the send-side recheck. */
    @Query(
        """
        SELECT COUNT(CASE WHEN started_at >= :dayStart THEN 1 END) AS today,
               MAX(started_at) AS lastStartedAt
        FROM scheduled_task_runs
        WHERE task_id GLOB 'memory-follow-up:*' AND started_at >= :since
          AND (status IS NULL OR status = 'OK') AND (:excludeRun IS NULL OR id != :excludeRun)
        """
    )
    suspend fun followUpUsage(dayStart: Long, since: Long, excludeRun: String?): FollowUpUsage

    /** Only the claimed generation may rearm itself; never overwrite a newer user reschedule. */
    @Query("""
        UPDATE scheduled_tasks SET enabled = 1, next_run_at = :next
        WHERE id = :id AND enabled = 0 AND (last_status IS NULL OR last_status = 'FOLLOW_UP_DEFERRED')
          AND EXISTS (SELECT 1 FROM scheduled_task_runs WHERE id = :runId AND task_id = :id
              AND (status IS NULL OR status = 'FOLLOW_UP_DEFERRED')
              AND scheduled_tasks.created_at <= started_at AND scheduled_tasks.last_run_at <= started_at)
    """)
    suspend fun deferFollowUp(id: String, runId: String, next: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ScheduledTaskEntity)

    /** Prevent an old confirmation sheet from replacing a claimed, edited or stopped grant. */
    @Transaction
    suspend fun confirmGrant(entity: ScheduledTaskEntity, expected: ScheduledTaskEntity?) {
        require(byId(entity.id) == expected) { "跟进安排已变化，请重新打开确认" }
        upsert(entity)
    }

    @Transaction
    suspend fun settleFollowUp(
        slot: ScheduledTaskEntity, runId: String, at: Long, status: String, evidence: RunEvidence,
        advance: (ScheduledTaskEntity) -> ScheduledTaskEntity,
    ) {
        val run = runById(runId) ?: return
        if (run.finishedAt != null || run.taskId != slot.id || run.conversationId != slot.conversationId) return
        finishWithEvidence(runId, at, status, 0, evidence.memorySync, evidence.summary, evidence.receipts)
        val current = byId(slot.id) ?: return
        val claimed = current.lastRunAt ?: return
        if (current.enabled || current.lastStatus != null || claimed > run.startedAt ||
            current.createdAt != slot.createdAt || current.nextRunAt != slot.nextRunAt ||
            current.schedulePayload != slot.schedulePayload || current.conversationId != slot.conversationId) return
        upsert(advance(current))
    }

    @Transaction
    suspend fun editTask(id: String, transform: (ScheduledTaskEntity) -> ScheduledTaskEntity): Boolean {
        val existing = byId(id) ?: return false
        upsert(transform(existing))
        return true
    }

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE scheduled_tasks SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("UPDATE scheduled_tasks SET enabled = 1 WHERE id = :id AND last_run_at IS NULL")
    suspend fun enableUnfiredFollowUp(id: String)

    /** 目标会话已删：任务自失效并写明原因（管理页可见，不是静默消失） */
    @Query("UPDATE scheduled_tasks SET enabled = 0, last_status = 'TARGET_GONE' WHERE id = :id")
    suspend fun markTargetGone(id: String)

    /** 目标助手已删（NEW_EACH_RUN / DEDICATED）：与「会话没了」分开记，便于排查 */
    @Query("UPDATE scheduled_tasks SET enabled = 0, last_status = 'ASSISTANT_GONE' WHERE id = :id")
    suspend fun markAssistantGone(id: String)

    /** NEW_EACH_RUN 每轮新建的会话：记下来供列表/详情跳转看结果 */
    @Query("UPDATE scheduled_tasks SET last_conversation_id = :conversationId WHERE id = :id")
    suspend fun recordLastConversation(id: String, conversationId: String)

    /**
     * 认领：推进 next_run_at + 记 last_run_at，仅当行仍处于「看到时的状态」。
     * ONCE 任务的推进值传 null → 调用方应改用 [claimOnce]（enabled 直接落 false）。
     */
    @Query(
        "UPDATE scheduled_tasks SET next_run_at = :advanced, last_run_at = :claimedAt " +
            "WHERE id = :id AND enabled = 1 AND next_run_at = :seen"
    )
    suspend fun claim(id: String, seen: Long, advanced: Long, claimedAt: Long): Int

    /** ONCE 任务的认领变体：推进不存在，直接禁用（设计稿 §四：认领即置 enabled=false） */
    @Query(
        "UPDATE scheduled_tasks SET enabled = 0, last_run_at = :claimedAt " +
            "WHERE id = :id AND enabled = 1 AND next_run_at = :seen"
    )
    suspend fun claimOnce(id: String, seen: Long, claimedAt: Long): Int

    /** A replacement grant can keep the same time while changing its recipient. Never claim its old snapshot. */
    @Query("""
        UPDATE scheduled_tasks SET enabled = 0, last_run_at = :claimedAt, last_status = NULL
        WHERE id = :id AND enabled = 1 AND next_run_at = :seen AND created_at = :createdAt
            AND schedule_payload = :payload AND conversation_id = :conversationId
    """)
    suspend fun claimFollowUp(id: String, seen: Long, createdAt: Long, payload: String, conversationId: String, claimedAt: Long): Int

    @Query("UPDATE scheduled_tasks SET last_status = :status WHERE id = :id")
    suspend fun recordStatus(id: String, status: String)

    @Query("""
        UPDATE scheduled_tasks SET last_status = :status WHERE id = :taskId AND last_run_at <=
        (SELECT started_at FROM scheduled_task_runs WHERE id = :runId AND task_id = :taskId)
        AND created_at <= (SELECT started_at FROM scheduled_task_runs WHERE id = :runId AND task_id = :taskId)
    """)
    suspend fun recordMediaStatus(taskId: String, runId: String, status: String)

    @Transaction
    suspend fun recordClaimStatus(taskId: String, runId: String, status: String) {
        val task = byId(taskId) ?: return
        if (!task.enabled && task.lastStatus == null) recordMediaStatus(taskId, runId, status)
    }

    // ---- 运行账本（P2）：每次执行一行，终态必达；诊断「昨晚为什么没跑成」用 ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: ScheduledTaskRunEntity)

    @Query(
        "UPDATE scheduled_task_runs SET finished_at = :finishedAt, status = :status, " +
            "gate_retries = :gateRetries WHERE id = :id"
    )
    suspend fun finishRun(id: String, finishedAt: Long, status: String, gateRetries: Int = 0)

    @Query("UPDATE scheduled_task_runs SET memory_sync_status = 'interrupted' WHERE memory_sync_status IN ('pending_approval','writing') AND started_at < :before")
    suspend fun interruptOldApprovals(before: Long)

    @Query("SELECT * FROM scheduled_task_runs WHERE id = :id")
    suspend fun runById(id: String): ScheduledTaskRunEntity?

    @Query("UPDATE scheduled_task_runs SET media_session_id = :sessionId WHERE id = :id")
    suspend fun linkMediaSession(id: String, sessionId: String)

    /** In-flight progress only: never overwrite a settled (`finished_at IS NOT NULL`) run record. */
    @Query("UPDATE scheduled_task_runs SET memory_sync_status = :state, memory_receipts = :receipts WHERE id = :id AND finished_at IS NULL")
    suspend fun updateMemoryEvidence(id: String, state: String, receipts: String): Int

    @Query("UPDATE scheduled_task_runs SET finished_at = :at, status = :status, gate_retries = :retries, memory_sync_status = :memory, run_summary = :summary, memory_receipts = :receipts WHERE id = :id")
    suspend fun finishWithEvidence(id: String, at: Long, status: String, retries: Int, memory: String, summary: String, receipts: String)

    @Query("SELECT COUNT(*) FROM scheduled_task_runs WHERE task_id = :taskId AND conversation_id IS NOT NULL AND memory_sync_status NOT IN ('legacy','saved','no_candidate','disabled','unsupported','capacity_blocked')")
    suspend fun retainedSources(taskId: String): Int

    /** NEW_EACH_RUN：会话是执行中途才建出来的，账本行补记本轮实际会话 */
    @Query("UPDATE scheduled_task_runs SET conversation_id = :conversationId WHERE id = :id")
    suspend fun updateRunConversation(id: String, conversationId: String)

    /** 详情页运行历史：最近 [limit] 条（新→旧） */
    @Query(
        "SELECT * FROM scheduled_task_runs WHERE task_id = :taskId " +
            "ORDER BY started_at DESC LIMIT :limit"
    )
    fun flowRuns(taskId: String, limit: Int): Flow<List<ScheduledTaskRunEntity>>

    /** 自动清理（§4.2）：全量账本行（新→旧），不看 limit */
    @Query(
        "SELECT * FROM scheduled_task_runs WHERE task_id = :taskId ORDER BY started_at DESC"
    )
    suspend fun allRunsOfTask(taskId: String): List<ScheduledTaskRunEntity>

    /**
     * 任务中心：全局最近运行账本（新→旧，有界）。
     *
     * P4 起任务卡的状态/时间以运行账本为准（`last_status` 只是任务表摘要），
     * 需要一条跨任务、有界的流；单任务完整历史仍走 [flowRuns]。
     */
    @Query("SELECT * FROM scheduled_task_runs ORDER BY started_at DESC LIMIT :limit")
    fun flowRecentRuns(limit: Int): Flow<List<ScheduledTaskRunEntity>>

    /**
     * 未落终态的账本行：进程死亡后 `finished_at` 会永久留空（没有对账写回），
     * 任务中心据此显示 INTERRUPTED，而不是继续假装 RUNNING。
     */
    @Query(
        "SELECT * FROM scheduled_task_runs WHERE finished_at IS NULL ORDER BY started_at DESC"
    )
    fun flowUnfinishedRuns(): Flow<List<ScheduledTaskRunEntity>>

    /** 任务删除时清账本（无外键，手动清；防孤儿行无限累积） */
    @Query("DELETE FROM scheduled_task_runs WHERE task_id = :taskId")
    suspend fun deleteRunsOfTask(taskId: String)

    /** per-task 保底裁剪：只留最近 [keep] 条（insert 后调用） */
    @Query(
        "DELETE FROM scheduled_task_runs WHERE task_id = :taskId AND finished_at IS NOT NULL AND " +
            "(conversation_id IS NULL OR (run_summary IS NOT NULL AND memory_sync_status IN ('saved','no_candidate','disabled','unsupported','capacity_blocked'))) AND id NOT IN (" +
            "SELECT id FROM scheduled_task_runs WHERE task_id = :taskId " +
            "ORDER BY started_at DESC LIMIT :keep)"
    )
    suspend fun pruneRuns(taskId: String, keep: Int)
}
