package app.androidrik.rikkahub.service

import android.util.Log
import app.androidrik.common.android.Logging
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.data.task.AgentNoticeTarget
import app.androidrik.rikkahub.data.task.selectedSubagentRunIds
import app.androidrik.rikkahub.data.task.selectedWorkspaceCompletionEvents
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.workspace.ExecutionScope
import app.androidrik.workspace.WorkspaceTaskSnapshot
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "ChatService"

/** 交接分三个时点。只有标记在会话监视器内执行，持久化和回执查询都在释放监视器后执行。 */
internal interface TurnTaskHandoff {
    fun markRetained(owner: String): List<String>
    suspend fun retainNotices(owner: String): List<WorkspaceTaskSnapshot>
    suspend fun unreceiptedRuns(owner: String, retained: List<String>, receipted: Set<String>): List<String>
}

internal class ChatTurnTasks(
    private val appScope: CoroutineScope,
    private val database: AppDatabase,
    private val workspaceRepository: WorkspaceRepository,
    private val taskHandoffs: TaskHandoffRegistry,
) : TurnTaskHandoff {
    fun observePendingTaskTerminals() = workspaceRepository.observePendingTaskTerminals()

    fun acknowledgeTaskTerminal(id: String) = workspaceRepository.acknowledgeTaskTerminal(id)

    suspend fun collectAwaitableBackgroundTasks(
        conversationId: Uuid,
        session: ConversationSession,
    ): List<String> {
        val root = session.externalNoticeRootScope ?: session.backgroundTaskOwner
        check(database.externalNoticeDao().wakeCount(root) < 8) {
            "Automatic continuation limit reached. Summarize available results and let the user continue explicitly."
        }
        val live = session.lastCommittedMessages.value ?: session.state.value.currentMessages
        val runs = selectedSubagentRunIds(live)
        val events = selectedWorkspaceCompletionEvents(live)
        return buildList {
            for (id in runs) {
                val run = database.agentRunDao().getRun(id)
                if (run?.parentConversationId == conversationId.toString() && run.finishedAt == null &&
                    run.deliveryMode == AgentRunEntity.DELIVERY_MODE_RESUME && run.noticeTarget?.let {
                        JsonInstant.decodeFromString<AgentNoticeTarget>(it).rootScope == root
                    } == true
                ) add("run:$id")
            }
            workspaceRepository.observeBackgroundTasks().first().filter {
                it.isRunning && it.noticeEventId in events && it.noticeRootScope == root
            }.forEach { add("task:${it.id}") }
        }
    }

    /**
     * 收掉「被打断的那一轮」起的后台任务（挂点见 `ConversationSession.onTurnCancelled`）。
     *
     * **为什么必须收**：`workspace_run_background` 的契约是「比一轮对话活得久」，所以它没有
     * 命令级超时；本轮被取消后模型再也拿不到它的输出、也不会再轮询，进程却在设备上继续跑
     * （吃 CPU/网络、继续写文件），最长要等 30 分钟时长看门狗才停。取消的语义是「这一轮停」，
     * 本轮起的进程属于这一轮，就该一起停。
     *
     * **只按 owner 收**：更早轮次起的任务（已经写进对话、模型还在 `workspace_task_status`
     * 轮询的）不受影响——那正是后台任务存在的意义。归属在任务启动那一刻记下，因此也覆盖
     * 「进程已启动、工具结果还没回填就被取消」这个靠 taskId 覆盖不到的窗口。
     */
    fun killBackgroundTasksOfCancelledTurn(owner: String) {
        // 回调层仍传 wire 字符串（ConversationSession 还承载 forced turn owner 的历史格式），
        // 到控制面边界才还原成 ExecutionScope；解析失败=无归属，宁可不动手。
        val scope = ExecutionScope.parse(owner) ?: return
        appScope.launch {
            runCatching { workspaceRepository.killBackgroundTasksByScope(scope) }
                .onSuccess { count ->
                    if (count > 0) {
                        Log.i(TAG, "cancelled turn killed $count background task(s) of ${scope.wire}")
                    }
                }
                .onFailure { Logging.log(TAG, "killBackgroundTasksOfCancelledTurn failed: $it") }
        }
    }

    override fun markRetained(owner: String): List<String> = taskHandoffs.retain(owner)

    override suspend fun retainNotices(owner: String): List<WorkspaceTaskSnapshot> {
        database.agentRunDao().retainScopeRuns(owner)
        return ExecutionScope.parse(owner)?.let {
            workspaceRepository.retainBackgroundTaskNotices(it)
        }.orEmpty()
    }

    override suspend fun unreceiptedRuns(
        owner: String,
        retained: List<String>,
        receipted: Set<String>,
    ): List<String> {
        val runs = database.agentRunDao().observeRunsByScope(owner).first()
            .filter { it.deliveryMode in setOf(AgentRunEntity.DELIVERY_MODE_NOTICE,
                AgentRunEntity.DELIVERY_MODE_HANDOFF, AgentRunEntity.DELIVERY_MODE_RESUME) }
            .map { it.id }
        return (retained + runs).distinct().filter { it !in receipted }
    }
}
