package app.androidrik.rikkahub.ui.pages.setting.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.androidrik.rikkahub.data.model.LibrarySelection
import app.androidrik.rikkahub.data.model.ShareableMemory
import app.androidrik.rikkahub.data.model.SharedMemoryCatalog
import app.androidrik.rikkahub.data.repository.SharedMemoryRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

internal class SharedMemoryVM(private val repository: SharedMemoryRepository) : ViewModel() {
    val catalog = repository.observeCatalog().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun create(name: String) = repository.create(name)

    suspend fun save(change: SharingChange) = repository.applyChanges(change.before, change.after)
}

/** A frozen confirmation view. Changing a checkbox never writes to the database. */
internal data class SharingChange(val before: SharedMemoryCatalog, val after: SharedMemoryCatalog) {
    private val updated = after.libraries.associateBy { it.id }
    val libraries = before.libraries.mapNotNull { old ->
        val next = updated[old.id]
        if (old == next) null else old to next
    }

    val affected = libraries.flatMapTo(linkedSetOf()) { (old, next) -> old.members + next?.members.orEmpty() }
        .mapNotNull { id ->
            val had = before.receivedBy(id)
            val has = after.receivedBy(id)
            // Include overlap in both directions: joining a second library and leaving one of two.
            val changedPaths = libraries.flatMapTo(hashSetOf()) { (old, next) ->
                val previous = if (id in old.members) before.validIds(old) else emptySet()
                val proposed = if (next != null && id in next.members) after.validIds(next) else emptySet()
                (previous - proposed) + (proposed - previous)
            }
            VisibilityChange(id, has - had, had - has, changedPaths intersect had intersect has)
                .takeIf { it.gained.isNotEmpty() || it.lost.isNotEmpty() || it.retained.isNotEmpty() }
        }
}

internal data class VisibilityChange(
    val assistantId: String,
    val gained: Set<Int>,
    val lost: Set<Int>,
    val retained: Set<Int>,
)

internal sealed interface SharingTarget {
    data class Members(val library: LibrarySelection) : SharingTarget
    data class Entries(val library: LibrarySelection) : SharingTarget
    data class Memberships(val assistantId: String) : SharingTarget
    data class Grants(val entries: List<ShareableMemory>) : SharingTarget
}

/** Keep untouched mixed/pending selections exactly as they were. */
internal fun SharedMemoryCatalog.change(target: SharingTarget, edits: Map<String, Boolean>): SharingChange {
    val updated = when (target) {
        is SharingTarget.Members -> replace(edits.entries.fold(target.library) { selection, (id, add) ->
            selection.withMember(id, add)
        })
        is SharingTarget.Entries -> {
            val (added, removed) = edits.entries.partition { it.value }
            replace(target.library
                .withEntries(removed.map { entries.getValue(it.key.toInt()) }, false)
                .withEntries(added.map { entries.getValue(it.key.toInt()) }, true))
        }
        is SharingTarget.Memberships -> copy(libraries = libraries.map { library ->
            edits[library.id]?.let { library.withMember(target.assistantId, it) } ?: library
        })
        is SharingTarget.Grants -> copy(libraries = libraries.map { library ->
            edits[library.id]?.let { library.withEntries(target.entries, it) } ?: library
        })
    }
    return SharingChange(this, updated)
}
