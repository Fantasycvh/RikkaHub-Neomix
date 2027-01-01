package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.db.dao.MemoryRelationDAO
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.MemoryRelation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.uuid.Uuid

/** Scope graph observation, editing and transfers to the owner’s current library. */
internal class MemoryRelationAccess(
    private val assistantId: Uuid,
    private val settingsStore: SettingsStore,
    private val memoryRelationDao: MemoryRelationDAO,
) {
    fun observe(storeId: String): Flow<List<MemoryRelation>> =
        settingsStore.settingsFlow.map { settings ->
            val current = settings.getAssistantById(assistantId)
            current != null && current.memoryId() == storeId && current.memoryMode == MemoryMode.ENTRIES
        }.distinctUntilChanged().flatMapLatest { visible ->
            if (!visible) flowOf(emptyList())
            else memoryRelationDao.observe(storeId).map { edges -> edges.map { it.relation() } }
        }

    suspend fun change(
        storeId: String,
        before: MemoryRelation?,
        after: MemoryRelation?,
    ): Boolean {
        settingsStore.awaitLoaded()
        val current = settingsStore.settingsFlow.value.getAssistantById(assistantId) ?: return false
        if (current.memoryMode != MemoryMode.ENTRIES || current.memoryId() != storeId) return false
        return memoryRelationDao.change(storeId, before, after)
    }

    suspend fun transferOwner(storeId: String): Assistant {
        settingsStore.awaitLoaded()
        val current = requireNotNull(settingsStore.settingsFlow.value.getAssistantById(assistantId)) { "助手已删除" }
        require(current.memoryId() == storeId) { "助手已切换记忆库，请重新预览" }
        return current
    }
}
