package app.androidrik.rikkahub.data.scheduled

import android.content.Context
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.repository.MemoryTransactionRunner
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.ScheduledRunRegistry
import app.androidrik.rikkahub.service.ScheduledTaskSweeperKeeper
import kotlinx.coroutines.async
import kotlin.uuid.Uuid

internal class ChatFollowUpScheduler(
    private val context: Context,
    private val appScope: AppScope,
    private val settingsStore: SettingsStore,
    private val chat: ChatService,
    private val transactions: MemoryTransactionRunner,
    private val memories: MemoryRepository,
    private val tasks: ScheduledTaskRepository,
    private val runs: ScheduledRunRegistry,
    private val keeper: ScheduledTaskSweeperKeeper,
) {
    suspend fun confirm(draft: ChatFollowUpDraft) = appScope.async {
        val topic = draft.topic.trim()
        require(topic.length in 1..500) { "请输入 1 至 500 字的待办" }
        val (assistantId, conversationId) = draft.source
        settingsStore.awaitLoaded()
        require(chat.ensureConversationLoaded(conversationId)) { "原会话已删除" }
        val flow = chat.getConversationFlow(conversationId)
        transactions.run {
            val settings = settingsStore.settingsFlow.value
            val assistant = requireNotNull(settings.getAssistantById(assistantId)) { "助手已删除" }
            val model = settings.findModelById(assistant.chatModelId ?: settings.chatModelId)
            require(model?.abilities?.contains(ModelAbility.TOOL) == true) { "请先选择支持工具的聊天模型" }
            require(draft.stillValid(flow.value, assistant)) { "消息或记忆设置已变化，请重新生成草稿" }
            val memory = memories.createMemoryInStore(
                storeId = draft.storeId, content = topic, kind = MemoryKind.TASK, chatSource = draft.source,
            )
            enqueueFollowUp(context, tasks, runs, assistantId, conversationId, draft.storeId, memory,
                draft.runAt, draft.startHour, draft.endHour, replace = false)
        }
        keeper.rearm(tasks)
    }.await()
}

/** Only the existing memory detail editor may replace a prior grant. */
internal suspend fun enqueueFollowUp(
    context: Context,
    scheduledTasks: ScheduledTaskRepository,
    scheduledRuns: ScheduledRunRegistry,
    assistantId: Uuid,
    conversationId: Uuid,
    storeId: String,
    latest: AssistantMemory,
    runAt: Long,
    startHour: Int,
    endHour: Int,
    replace: Boolean,
    policy: FollowUpPolicy? = null,
    expiresAt: Long? = null,
    expectedTask: ScheduledTaskEntity? = null,
) {
    require(latest.kind == MemoryKind.TASK && latest.taskStatus == MemoryTaskStatus.OPEN) { "只能跟进未完成的待办" }
    require(runAt > System.currentTimeMillis()) { context.getString(R.string.memory_followup_future_time_required) }
    val deadline = if (policy == null) Math.addExact(runAt, 48 * 60 * 60_000L)
        else requireNotNull(expiresAt) { "持续跟进需要明确有效期" }
    val followUp = MemoryFollowUp(assistantId.toString(), storeId, latest.id, deadline, startHour, endHour, policy)
    require(scheduledRuns.activeRunIdOfTask(followUp.taskId()) == null) { "该事项正在跟进，请等待本轮结束后再安排" }
    if (!replace) {
        require(scheduledTasks.byId(followUp.taskId()) == null) { "该待办已有跟进记录，请从记忆详情调整" }
    }
    scheduledTasks.create(conversationId = conversationId.toString(),
        assistantId = assistantId.toString(), title = context.getString(
            R.string.memory_followup_task_title,
            latest.description.ifBlank { latest.content }.take(48),
        ),
        prompt = "根据最新记忆对该事项发起一次简短跟进。", scheduleType = ScheduleType.ONCE,
        payload = SchedulePayload(runAt = runAt, memoryFollowUp = followUp), idleOnly = true,
        checkExisting = true, expectedTask = if (replace) expectedTask else null,
    )
}
