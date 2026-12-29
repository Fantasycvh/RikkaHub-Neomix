package app.androidrik.rikkahub.ui.pages.chat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.deleteGroupTemplate
import app.androidrik.rikkahub.data.datastore.renameGroupTemplate
import app.androidrik.rikkahub.data.datastore.saveGroupTemplate
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ChatService
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.*
import kotlin.uuid.Uuid

/** Separate pager and navigation state: no assistant-folder viewport is reused for a group. */
class GroupChatsVM(
    private val repo: ConversationRepository,
    private val chat: ChatService,
    private val store: SettingsStore,
    private val saved: SavedStateHandle,
    private val appScope: AppScope,
) : ViewModel() {
    val query = MutableStateFlow(saved.get<String>("groupQuery").orEmpty())
    val member = MutableStateFlow(saved.get<String>("groupMember")?.let { runCatching { Uuid.parse(it) }.getOrNull() })
    val conversations = combine(query, member) { text, id -> text.trim() to id }
        .distinctUntilChanged().flatMapLatest { (text, id) -> repo.getGroupConversationsPaging(text, id) }
        .cachedIn(viewModelScope)
    val members = combine(repo.observeGroups(), store.settingsFlow) { groups, settings ->
        groups.flatMap { it.groupChat?.members.orEmpty() }.distinctBy { it.assistantId }.map { entry ->
            val current = settings.assistants.find { it.id == entry.assistantId }
            GroupChatMember(entry.assistantId, current?.name?.ifBlank { entry.name } ?: "${entry.name}（已删除）")
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setQuery(value: String) { query.value = value; saved["groupQuery"] = value }
    fun selectMember(id: Uuid?) { member.value = id; saved["groupMember"] = id?.toString() }
    fun scrollPosition(query: String, member: Uuid?): Pair<Int, Int> =
        if (saved.get<String>("scrollQuery") == query && saved.get<String>("scrollMember") == member?.toString())
            (saved.get<Int>("scrollIndex") ?: 0) to (saved.get<Int>("scrollOffset") ?: 0)
        else 0 to 0

    fun saveScrollPosition(query: String, member: Uuid?, index: Int, offset: Int) {
        saved["scrollQuery"] = query; saved["scrollMember"] = member?.toString()
        saved["scrollIndex"] = index; saved["scrollOffset"] = offset
    }
    suspend fun create(title: String, config: GroupChatConfig): Uuid = appScope.async {
        chat.createGroupConversation(title, config)
    }.await()
    suspend fun duplicate(id: Uuid): Uuid = appScope.async {
        chat.duplicateGroupConversation(id)
    }.await()
    suspend fun saveTemplate(name: String, config: GroupChatConfig) = appScope.async {
        store.saveGroupTemplate(name, config)
    }.await()
    suspend fun renameTemplate(templateId: Uuid, newName: String) = appScope.async {
        store.renameGroupTemplate(templateId, newName)
    }.await()
    suspend fun deleteTemplate(templateId: Uuid) = appScope.async {
        store.deleteGroupTemplate(templateId)
    }.await()
    suspend fun load(id: Uuid) = requireNotNull(repo.getConversationById(id)) { "群聊已删除" }
    suspend fun update(id: Uuid, title: String, config: GroupChatConfig) = appScope.async {
        check(chat.ensureConversationLoaded(id)) { "群聊已删除" }
        chat.updateGroupChat(id, config, title)
    }.await()
    suspend fun pin(id: Uuid) = appScope.async { chat.togglePinStatus(id) }.await()
    suspend fun delete(id: Uuid) = appScope.async { chat.deleteGroupConversation(id) }.await()
}
