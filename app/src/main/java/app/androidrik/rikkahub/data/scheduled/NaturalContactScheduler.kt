package app.androidrik.rikkahub.data.scheduled

import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ScheduledRunRegistry
import app.androidrik.rikkahub.service.ScheduledTaskSweeperKeeper
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlin.uuid.Uuid

internal class NaturalContactScheduler(
    private val scope: AppScope,
    private val settings: SettingsStore,
    private val chats: ConversationRepository,
    private val tasks: ScheduledTaskRepository,
    private val runs: ScheduledRunRegistry,
    private val keeper: ScheduledTaskSweeperKeeper,
) {
    suspend fun conversations(assistantId: Uuid): List<Conversation> {
        settings.awaitLoaded()
        val current = settings.settingsFlow.value
        if (current.pureRequestEnabled || current.getAssistantById(assistantId)?.canReceiveNaturalContact() != true) {
            return emptyList()
        }
        return chats.getConversationsOfAssistant(assistantId).first().filter { it.isNaturalTarget(assistantId) }
    }

    suspend fun schedule(
        assistantId: Uuid, conversationId: Uuid, contact: NaturalContact, runAt: Long,
        startHour: Int, endHour: Int, policy: FollowUpPolicy?, expiresAt: Long?, expected: ScheduledTaskEntity?,
    ): Unit = scope.async {
        settings.awaitLoaded()
        val chat = chats.getConversationForAssistant(conversationId, assistantId)
        require(chat?.isNaturalTarget(assistantId) == true) { "原私聊已改变或不可用" }
        val current = settings.settingsFlow.value
        val owner = requireNotNull(current.getAssistantById(assistantId)) { "助手不存在" }
        require(!current.pureRequestEnabled && owner.canReceiveNaturalContact()) { "当前助手不可主动联系" }
        require(current.allowsNaturalModel(current.findModelById(owner.chatModelId ?: current.chatModelId))) {
            "请先启用聊天模型与服务商"
        }
        val now = System.currentTimeMillis()
        require(runAt > now && runAt - now <= 90L * 86_400_000) { "请选择未来 90 天内的首次时间" }
        val end = if (policy == null) runAt + 48 * 3_600_000L else requireNotNull(expiresAt)
        val id = assistantId.toString()
        val grant = MemoryFollowUp(id, id, naturalKey(conversationId), end, startHour, endHour, policy, contact)
        require(expected == null || (expected.id == grant.taskId() && expected.memoryFollowUp()?.natural != null))
        require(runs.activeRunIdOfTask(grant.taskId()) == null) { "当前消息正在发送，请稍后再调整" }
        tasks.create(
            conversationId.toString(), "自然消息 · ${contact.topic.take(48)}", "仅按用户授权的主题发送私聊。",
            ScheduleType.ONCE, SchedulePayload(runAt = runAt, memoryFollowUp = grant),
            idleOnly = true, assistantId = id, checkExisting = true, expectedTask = expected,
        )
        keeper.rearm(tasks)
        Unit
    }.await()
}
