package app.androidrik.rikkahub.data.model

import app.androidrik.rikkahub.data.db.entity.SharedMemoryLibrary

internal fun Assistant.acceptsSharedMemory(): Boolean =
    enabled && enableMemory && !useGlobalMemory && memoryMode == MemoryMode.ENTRIES && groupChatContext == null

/** Settings projection used for confirmation. A permission must not silently move to a different assistant. */
internal data class SharingAssistant(val id: String, val name: String, val active: Boolean)

internal data class ShareableMemory(
    val id: Int,
    val sourceId: String,
    val publicId: String,
    val revision: Long,
    val kind: String,
    val content: String,
    val description: String,
    val aliases: List<String>,
) {
    val eligible get() = kind == MemoryKind.TOPIC.storage || kind == MemoryKind.PROFILE.storage
}

/** The value of each grant is the version the user actually approved. */
internal data class LibrarySelection(
    val library: SharedMemoryLibrary,
    val members: Set<String> = emptySet(),
    val grants: Map<Int, Long> = emptyMap(),
) {
    val id get() = library.id
    val name get() = library.name

    fun withMember(assistantId: String, add: Boolean) = copy(
        members = if (add) members + assistantId else members - assistantId,
    )

    fun withEntries(entries: Collection<ShareableMemory>, add: Boolean) = copy(
        grants = if (add) grants + entries.associate { it.id to it.revision } else grants - entries.map { it.id }.toSet(),
    )
}

internal data class SharedMemoryCatalog(
    val assistants: Map<String, SharingAssistant>,
    val entries: Map<Int, ShareableMemory>,
    val libraries: List<LibrarySelection>,
) {
    val duplicateNames by lazy { assistants.values.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys }
    private val grantsByEntry by lazy {
        buildMap<Int, MutableList<LibrarySelection>> {
            libraries.forEach { library ->
                library.grants.keys.forEach { id -> getOrPut(id) { mutableListOf() }.add(library) }
            }
        }
    }

    fun grantsFor(id: Int): List<LibrarySelection> = grantsByEntry[id].orEmpty()

    fun isApproved(library: LibrarySelection, entry: ShareableMemory) =
        entry.eligible && library.grants[entry.id] == entry.revision

    fun validIds(library: LibrarySelection): Set<Int> =
        library.grants.keys.filterTo(linkedSetOf()) { id -> entries[id]?.let { isApproved(library, it) } == true }

    /** Union across libraries, excluding the assistant's own entries. Also useful to preview paused memberships. */
    fun receivedBy(assistantId: String): Set<Int> = libraries.asSequence()
        .filter { assistantId in it.members }
        .flatMap { validIds(it).asSequence() }
        .filter { entries[it]?.sourceId != assistantId }
        .toCollection(linkedSetOf())

    fun recipientsOf(entry: ShareableMemory): Set<String> = grantsFor(entry.id).asSequence()
        .filter { isApproved(it, entry) }
        .flatMap { it.members.asSequence() }
        .filter { it in assistants && it != entry.sourceId }
        .toCollection(linkedSetOf())

    fun replace(updated: LibrarySelection) = copy(libraries = libraries.map { if (it.id == updated.id) updated else it })
}
