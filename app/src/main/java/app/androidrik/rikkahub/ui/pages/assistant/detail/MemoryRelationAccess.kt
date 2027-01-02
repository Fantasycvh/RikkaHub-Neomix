package app.androidrik.rikkahub.ui.pages.assistant.detail

import android.os.SystemClock
import androidx.annotation.StringRes
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.PROPOSAL_TTL_MS
import app.androidrik.rikkahub.data.ai.ProposalInput
import app.androidrik.rikkahub.data.ai.ProposalTarget
import app.androidrik.rikkahub.data.ai.RELATION_PROPOSAL_PROMPT
import app.androidrik.rikkahub.data.ai.RelationProposal
import app.androidrik.rikkahub.data.ai.RelationProposalClient
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.ai.parseRelationProposals
import app.androidrik.rikkahub.data.ai.proposalPayload
import app.androidrik.rikkahub.data.ai.proposalTarget
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.db.dao.MemoryRelationDAO
import app.androidrik.rikkahub.data.db.dao.RelationEndpoint
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.MemoryRelation
import app.androidrik.rikkahub.data.repository.MemoryRepository
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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

    private fun current(storeId: String, target: ProposalTarget): Boolean =
        target.assistantId == assistantId && settingsStore.settingsFlow.value.proposalTarget(storeId) == target

    /** Re-read the selected private rows before disclosure and after the network round trip. */
    suspend fun propose(
        storeId: String, target: ProposalTarget, input: List<ProposalInput>,
        memories: MemoryRepository, client: RelationProposalClient,
    ): ProposalReview = withContext(Dispatchers.IO) {
        settingsStore.awaitLoaded()
        suspend fun validate() {
            if (!current(storeId, target)) throw StaleProposal()
            for (item in input) {
                val row = memories.getMemoryInStore(storeId, item.id) ?: throw StaleProposal()
                if (ProposalInput.from(row) != item) throw StaleProposal()
            }
            if (!current(storeId, target)) throw StaleProposal()
        }
        val payload = proposalPayload(input)
        validate()
        val started = SystemClock.elapsedRealtime()
        val raw = withTimeoutOrNull(60_000L) {
            client.generate(target, RELATION_PROPOSAL_PROMPT, payload)
        } ?: throw MemoryRelationException(R.string.memory_relation_error_timeout, "Model response timed out")
        validate()
        val existing = memoryRelationDao.list(storeId).map { it.relation() }
        val proposals = parseRelationProposals(raw, input, existing) ?: throw InvalidProposal()
        ProposalReview(storeId, target, input, started, proposals)
    }

    suspend fun accept(review: ProposalReview, candidate: RelationProposal): Boolean {
        settingsStore.awaitLoaded()
        fun valid() = review.isFresh() && current(review.storeId, review.target)
        if (!valid() || candidate !in review.candidates) return false
        val snapshot = review.input.map { RelationEndpoint(it.row, it.id, it.revision) }
        return memoryRelationDao.acceptProposal(review.storeId, candidate.edge, snapshot, ::valid)
    }

    suspend fun transferOwner(storeId: String): Assistant {
        settingsStore.awaitLoaded()
        val current = settingsStore.settingsFlow.value.getAssistantById(assistantId)
            ?: throw MemoryRelationException(
                R.string.memory_relation_error_assistant_deleted,
                "Assistant has been deleted",
            )
        if (current.memoryId() != storeId) {
            throw MemoryRelationException(
                R.string.memory_relation_error_store_switched,
                "Assistant switched memory stores; please preview again",
            )
        }
        return current
    }
}

internal class MemoryRelationException(
    @StringRes val messageRes: Int,
    fallback: String,
) : IllegalStateException(fallback)

internal class InvalidProposal : Exception()
internal class StaleProposal : Exception()

internal class ProposalReview(
    val storeId: String,
    val target: ProposalTarget,
    val input: List<ProposalInput>,
    private val started: Long,
    val candidates: List<RelationProposal>,
) {
    fun isFresh(now: Long = SystemClock.elapsedRealtime()) = now - started in 0L until PROPOSAL_TTL_MS
}
