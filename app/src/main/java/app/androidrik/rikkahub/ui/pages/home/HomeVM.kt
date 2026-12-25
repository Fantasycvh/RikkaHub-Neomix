package app.androidrik.rikkahub.ui.pages.home

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.ai.UsageSource
import app.androidrik.rikkahub.data.db.dao.UsageRecordDAO
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.task.TaskCenter
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.ui.pages.chat.ConversationListItem
import app.androidrik.rikkahub.ui.pages.chat.conversationDateLabel
import app.androidrik.rikkahub.ui.pages.chat.withConversationHeaders
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

enum class HomeConversationFilter(val kind: String?) {
    ALL(null),
    DIRECT("direct"),
    GROUP("group"),
}

data class HomeTodayUsage(
    val requests: Int = 0,
    val totalTokens: Long = 0L,
    val loaded: Boolean = false,
)

class HomeVM(
    private val context: Application,
    private val conversationRepo: ConversationRepository,
    private val chatService: ChatService,
    private val taskCenter: TaskCenter,
    private val usageRecordDAO: UsageRecordDAO,
    chatDraftStore: ChatDraftStore,
    private val appScope: AppScope,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    val activeTaskCount: StateFlow<Int> = taskCenter.observeTasks()
        .map { cards -> cards.count { !it.state.isTerminal } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _todayUsage = MutableStateFlow(HomeTodayUsage())
    val todayUsage: StateFlow<HomeTodayUsage> = _todayUsage.asStateFlow()

    init {
        refreshTodayUsage()
    }

    fun refreshTodayUsage() {
        viewModelScope.launch {
            val today = LocalDate.now(ZoneId.systemDefault())
            val since = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val totals = runCatching { usageRecordDAO.getTotals(since = since) }.getOrNull()
            val requests = runCatching {
                usageRecordDAO.getRequestCountPerDay(UsageSource.CHAT.name, since)
                    .sumOf { it.count }
            }.getOrDefault(0)
            _todayUsage.value = HomeTodayUsage(
                requests = requests,
                totalTokens = (totals?.promptTokens ?: 0L) + (totals?.completionTokens ?: 0L),
                loaded = true,
            )
        }
    }
    val hasGroupChats: StateFlow<Boolean> = conversationRepo.observeHasGroupConversations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val rawFilter: StateFlow<HomeConversationFilter> = savedStateHandle
        .getStateFlow(KEY_FILTER, HomeConversationFilter.ALL.name)
        .map { name -> HomeConversationFilter.entries.find { it.name == name } ?: HomeConversationFilter.ALL }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeConversationFilter.ALL)

    val filter: StateFlow<HomeConversationFilter> = combine(rawFilter, hasGroupChats) { selected, hasGroups ->
        if (hasGroups) selected else HomeConversationFilter.ALL
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeConversationFilter.ALL)

    /** 跨助手全量时间流（hidden = 0，固定 CONVERSATION_ORDER_BY_TIME）。 */
    val conversations: Flow<PagingData<ConversationListItem>> = combine(rawFilter, hasGroupChats) { selected, hasGroups ->
        if (hasGroups) selected.kind else null
    }
        .distinctUntilChanged()
        .flatMapLatest { kind ->
            conversationRepo.getAllLightConversationsPaging(kind).map { pagingData ->
                pagingData.withConversationHeaders(wantDateHeader = true) { date ->
                    context.conversationDateLabel(date)
                }
            }
        }
        .cachedIn(viewModelScope)

    val generatingIds: StateFlow<Set<Uuid>> = chatService.getConversationJobs()
        .map { it.keys }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val draftConversationIds: StateFlow<Set<Uuid>> = chatDraftStore.draftConversationIds
    val draftPreviews: StateFlow<Map<Uuid, String>> = chatDraftStore.draftPreviews

    fun selectFilter(value: HomeConversationFilter) {
        savedStateHandle[KEY_FILTER] = value.name
    }

    fun togglePinned(conversation: Conversation) {
        viewModelScope.launch {
            chatService.togglePinStatus(conversation.id)
        }
    }

    suspend fun regenerateTitle(conversation: Conversation): Boolean {
        val full = conversationRepo.getConversationById(conversation.id) ?: return false
        return chatService.generateTitle(full.id, full, force = true)
    }

    suspend fun deleteConversation(conversation: Conversation) {
        appScope.async {
            if (conversation.groupChat != null) {
                chatService.deleteGroupConversation(conversation.id)
            } else {
                chatService.deleteDirectConversation(conversation.id)
            }
        }.await()
    }

    suspend fun createGroup(title: String, config: GroupChatConfig): Uuid = appScope.async {
        chatService.createGroupConversation(title, config.members.map { it.assistantId })
    }.await()

    suspend fun loadConversation(id: Uuid): Conversation? =
        conversationRepo.getConversationById(id)

    suspend fun updateGroup(id: Uuid, title: String, config: GroupChatConfig) {
        appScope.async {
            if (chatService.ensureConversationLoaded(id)) {
                chatService.updateGroupChat(id, config, title)
            }
        }.await()
    }

    private companion object {
        const val KEY_FILTER = "homeConversationFilter"
    }
}
