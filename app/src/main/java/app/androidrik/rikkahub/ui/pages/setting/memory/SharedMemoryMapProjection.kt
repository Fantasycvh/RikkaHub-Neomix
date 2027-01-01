package app.androidrik.rikkahub.ui.pages.setting.memory

import app.androidrik.rikkahub.data.model.LibrarySelection
import app.androidrik.rikkahub.data.model.ShareableMemory
import app.androidrik.rikkahub.data.model.SharedMemoryCatalog

/** Management-only view of the current catalog. Never treat a preview as a grant. */
internal data class SharedEntryMap(
    val entry: ShareableMemory,
    val libraries: List<LibrarySelection>,
    val pending: Int,
)

internal fun SharedMemoryCatalog.sharedEntryMaps(): List<SharedEntryMap> = libraries.asSequence()
    .flatMap { it.grants.keys.asSequence() }
    .distinct()
    .mapNotNull { entries[it] }
    .filter { it.sourceId in assistants }
    .map { entry ->
        val paths = grantsFor(entry.id)
        SharedEntryMap(entry, paths, paths.count { entry.eligible && !isApproved(it, entry) })
    }
    .sortedWith(compareByDescending<SharedEntryMap> { it.pending }.thenByDescending { it.libraries.size })
    .toList()

/** A paused recipient still has membership but cannot currently read via a private chat. */
internal fun SharedMemoryCatalog.activeReaders(entry: ShareableMemory, excludingLibrary: String? = null): Set<String> {
    if (entries[entry.id] != entry || entry.sourceId !in assistants) return emptySet()
    return grantsFor(entry.id).asSequence()
        .filter { it.id != excludingLibrary && isApproved(it, entry) }
        .flatMap { it.members.asSequence() }
        .filter { it != entry.sourceId && assistants[it]?.active == true }
        .toCollection(linkedSetOf())
}
