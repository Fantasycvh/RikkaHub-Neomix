package app.androidrik.rikkahub.ui.pages.setting.memory

import app.androidrik.rikkahub.data.db.entity.SharedMemoryLibrary
import app.androidrik.rikkahub.data.model.LibrarySelection
import app.androidrik.rikkahub.data.model.ShareableMemory
import app.androidrik.rikkahub.data.model.SharedMemoryCatalog
import app.androidrik.rikkahub.data.model.SharingAssistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedMemoryMapTest {
    private val entry = ShareableMemory(7, "source", "public", 3, "topic", "shared", "", emptyList())
    private val first = LibrarySelection(
        SharedMemoryLibrary("a", "First"),
        setOf("source", "both", "onlyA", "paused", "deleted"),
        mapOf(entry.id to 3L),
    )
    private val second = LibrarySelection(
        SharedMemoryLibrary("b", "Second"), setOf("both", "onlyB"), mapOf(entry.id to 3L),
    )
    private val catalog = SharedMemoryCatalog(
        listOf("source", "both", "onlyA", "onlyB", "paused").associateWith {
            SharingAssistant(it, it, active = it != "paused")
        },
        mapOf(entry.id to entry, 8 to entry.copy(id = 8, publicId = "private")),
        listOf(first, second),
    )

    @Test
    fun overlappingGrantsAreGroupedAndRevocationOnlyRemovesExclusiveReaders() {
        val map = catalog.sharedEntryMaps().single()
        assertEquals(entry, map.entry)
        assertEquals(listOf(first, second), map.libraries)
        assertEquals(0, map.pending)
        assertEquals(setOf("both", "onlyA", "onlyB"), catalog.activeReaders(entry))
        assertEquals(setOf("both", "onlyB"), catalog.activeReaders(entry, first.id))
        assertEquals(setOf("both", "onlyA"), catalog.activeReaders(entry, second.id))
        assertEquals(2, catalog.grantsFor(entry.id).size)
    }

    @Test
    fun staleApprovalNeverProvidesFallbackAccessAndReapprovalIsScoped() {
        val edited = entry.copy(revision = 4)
        val stale = catalog.copy(entries = mapOf(edited.id to edited))
        assertEquals(2, stale.sharedEntryMaps().single().pending)
        assertTrue(stale.activeReaders(entry).isEmpty())
        assertTrue(stale.activeReaders(edited).isEmpty())
        val renewed = stale.replace(first.withEntries(listOf(edited), true))
        assertEquals(1, renewed.sharedEntryMaps().single().pending)
        assertEquals(setOf("onlyA", "both"), renewed.activeReaders(edited))
        assertTrue(renewed.activeReaders(edited, first.id).isEmpty())
    }

    @Test
    fun ineligibleOrMissingEntriesNeverCreateReadablePaths() {
        val task = entry.copy(kind = "task")
        val changed = catalog.copy(entries = mapOf(task.id to task))
        assertTrue(changed.activeReaders(task).isEmpty())
        assertEquals(0, changed.sharedEntryMaps().single().pending)
        assertTrue(catalog.copy(entries = emptyMap()).sharedEntryMaps().isEmpty())
        assertTrue(catalog.copy(assistants = catalog.assistants - "source").sharedEntryMaps().isEmpty())
    }
}
