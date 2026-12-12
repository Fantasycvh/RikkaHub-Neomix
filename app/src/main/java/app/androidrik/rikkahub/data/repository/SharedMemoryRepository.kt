package app.androidrik.rikkahub.data.repository

import androidx.room.withTransaction
import app.androidrik.rikkahub.data.ai.SharedMemorySession
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.dao.SharedMemoryPath
import app.androidrik.rikkahub.data.db.entity.SharedMemoryGrant
import app.androidrik.rikkahub.data.db.entity.SharedMemoryLibrary
import app.androidrik.rikkahub.data.db.entity.SharedMemoryMember
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.LibrarySelection
import app.androidrik.rikkahub.data.model.ShareableMemory
import app.androidrik.rikkahub.data.model.SharedMemoryCatalog
import app.androidrik.rikkahub.data.model.SharingAssistant
import app.androidrik.rikkahub.data.model.acceptsSharedMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** The catalog is only for the human-operated management UI. Chat never receives the catalog. */
class SharedMemoryRepository(
    private val database: AppDatabase,
    private val memories: MemoryRepository,
    assistants: Flow<List<Assistant>>,
) {
    private val dao = database.sharedMemoryDao()
    private val people = assistants.map { list ->
        list.associate { it.id.toString() to SharingAssistant(it.id.toString(), it.name, it.acceptsSharedMemory()) }
    }.distinctUntilChanged()

    internal fun observeCatalog(): Flow<SharedMemoryCatalog> = combine(
        people,
        database.invalidationTracker.createFlow(
            "shared_memory_library", "shared_memory_member", "shared_memory_grant", "MemoryEntity",
        ),
    ) { current, _ ->
        database.withTransaction { catalog(current) }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private suspend fun catalog(current: Map<String, SharingAssistant>): SharedMemoryCatalog {
        val entries = dao.candidates().filter { it.assistantId in current }.associate { row ->
            row.id to ShareableMemory(
                row.id, row.assistantId, row.publicId, row.revision, row.kind,
                row.content, row.description, memories.decodeAliases(row.aliases),
            )
        }
        val grants = dao.grants().filter { grant ->
            val source = entries[grant.memoryId]
            source != null && source.publicId == grant.sourcePublicId && source.sourceId == grant.sourceStoreId
        }.groupBy { it.libraryId }
        val members = dao.members().filter { it.assistantId in current }.groupBy { it.libraryId }
        val libraries = dao.libraries().map { library ->
            LibrarySelection(
                library,
                members[library.id].orEmpty().mapTo(linkedSetOf()) { it.assistantId },
                grants[library.id].orEmpty().associate { it.memoryId to it.approvedRevision },
            )
        }
        return SharedMemoryCatalog(current, entries, libraries)
    }

    internal suspend fun create(name: String): SharedMemoryLibrary {
        val library = SharedMemoryLibrary(name = name.trim())
        require(library.name.isNotEmpty())
        dao.insert(library)
        return library
    }

    /**
     * Re-read the exact selection shown to the user. In particular, a deleted entry can cascade away
     * without incrementing library.revision, and changing an entry makes a grant pending. Neither
     * change may broaden a preview in flight. Read counters and display order are deliberately absent.
     */
    internal suspend fun applyChanges(before: SharedMemoryCatalog, after: SharedMemoryCatalog): Boolean {
        require(before.assistants == after.assistants && before.entries == after.entries)
        val proposed = after.libraries.associateBy { it.id }
        require(proposed.size == after.libraries.size && before.libraries.map { it.id }.containsAll(proposed.keys))
        val current = people.first()
        return database.withTransaction {
            val fresh = catalog(current)
            if (fresh.assistants != before.assistants || fresh.libraries != before.libraries) return@withTransaction false
            val relevant = (before.libraries + after.libraries).flatMapTo(hashSetOf()) { it.grants.keys }
            if (relevant.any { fresh.entries[it] != before.entries[it] }) return@withTransaction false

            for (old in before.libraries) {
                val next = proposed[old.id]
                if (next == old) continue
                if (next == null) {
                    check(dao.delete(old.id, old.library.revision) == 1)
                    continue
                }
                require(next.name.isNotBlank() && next.members.all { it in current })
                check(dao.update(old.id, next.name.trim(), old.library.revision) == 1)
                (old.members - next.members).chunked(500).forEach { dao.removeMembers(old.id, it) }
                val joined = (next.members - old.members).map { SharedMemoryMember(old.id, it) }
                if (joined.isNotEmpty()) dao.addMembers(joined)
                val changed = next.grants.filter { (id, revision) -> old.grants[id] != revision }
                (old.grants.keys - next.grants.keys + changed.keys).chunked(500).forEach { dao.removeGrants(old.id, it) }
                val approved = changed.map { (id, revision) ->
                    val source = fresh.entries.getValue(id)
                    require(source.eligible && revision == source.revision)
                    SharedMemoryGrant(old.id, id, source.sourceId, source.publicId, revision)
                }
                if (approved.isNotEmpty()) dao.addGrants(approved)
            }
            true
        }
    }

    suspend fun forgetAssistant(id: String) = dao.forgetAssistants(setOf(id))

    private suspend fun paths(recipient: String, current: Map<String, SharingAssistant>): List<SharedMemoryPath> {
        if (current[recipient]?.active != true) return emptyList()
        return dao.paths(recipient).filter { it.sourceId in current }
    }

    /** Start with the intersection of the request's permissions and the live assistant configuration. */
    internal suspend fun openSession(
        assistant: Assistant,
        disabled: Boolean,
        scheduled: Boolean,
        ownPublicIds: Set<String>,
        stillEnabled: () -> Boolean = { true },
    ): SharedMemorySession? {
        if (disabled || scheduled || !assistant.acceptsSharedMemory()) return null
        val recipient = assistant.id.toString()
        val current = people.first()
        return database.withTransaction {
            val authorized = paths(recipient, current).filterNot { it.publicId in ownPublicIds }
            if (authorized.isEmpty()) return@withTransaction null
            val rows = authorized.map { it.memoryId }.distinct().chunked(500).flatMap { dao.rows(it) }
            SharedMemorySession(
                entries = rows.map(memories::sharedProjection),
                paths = authorized,
                refresh = { if (stillEnabled()) paths(recipient, people.first()) else emptyList() },
            )
        }
    }
}
