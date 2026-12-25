package app.androidrik.rikkahub.data.export

import app.androidrik.rikkahub.data.db.entity.MemoryFileEntity
import app.androidrik.rikkahub.data.model.AssistantMemory
import app.androidrik.rikkahub.data.model.MemoryKind
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.model.MemoryTaskStatus
import app.androidrik.rikkahub.data.repository.MAX_MEMORY_FILE_BYTES
import app.androidrik.rikkahub.data.repository.MemoryRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantMemoryTransferTest {

    @Test
    fun `preview pins file revisions including absence for both conflict policies`() {
        val bundle = AssistantMemoryBundle(files = listOf(
            ExportedMemoryFile("/changed.md", "replacement"),
            ExportedMemoryFile("/new.md", "new"),
        ))
        val existing = listOf(MemoryFileEntity("s", "/changed.md", "old", "r1", 1L))
        for (policy in MemoryImportConflictPolicy.entries) {
            val plan = planAssistantMemoryImport(bundle, emptyList(), existing, policy)
            val expected = plan.fileActions.associate { it.file.path to it.expectedRevision }
            assertTrue("/new.md" in expected)
            assertEquals(null, expected["/new.md"])
            if (policy == MemoryImportConflictPolicy.OVERWRITE) assertEquals("r1", expected["/changed.md"])
            else assertFalse("/changed.md" in expected)
        }
    }

    @Test
    fun `bundle round trip encodes both entries and files`() {
        val entries = listOf(
            AssistantMemory(
                id = "m1",
                content = "User prefers Kotlin",
                description = "Language preference",
                importance = 0.8f,
                aliases = listOf("kotlin", "jvm"),
                kind = MemoryKind.PROFILE,
                isAnchor = true,
                updatedAt = 100L,
            ),
            AssistantMemory(
                id = "m2",
                content = "Review release notes",
                kind = MemoryKind.TASK,
                taskStatus = MemoryTaskStatus.DONE,
                dueAt = 200L,
                isAnchor = true, // Tasks must never export as anchors
                updatedAt = 150L,
            ),
        )
        val files = listOf(
            MemoryFileEntity(
                storeId = "s1",
                path = "/profile.md",
                content = "# Profile\nKotlin dev",
                revision = "r1",
                updatedAt = 300L,
                anchorId = "a1",
            ),
        )

        val encoded = encodeAssistantMemoryBundle(
            assistantName = "Coder",
            sourceMode = MemoryMode.ENTRIES,
            entries = entries,
            files = files,
            now = 999L,
        )
        val decoded = decodeAssistantMemoryBundle(encoded)

        assertEquals(ASSISTANT_MEMORY_BUNDLE_VERSION, decoded.formatVersion)
        assertEquals(999L, decoded.exportedAt)
        assertEquals("Coder", decoded.assistantName)
        assertEquals(2, decoded.entries.size)
        assertFalse(decoded.entries[1].isAnchor)
        assertEquals(MemoryTaskStatus.DONE.storage, decoded.entries[1].taskStatus)
        assertEquals(1, decoded.files.size)
        assertEquals("/profile.md", decoded.files[0].path)
        assertTrue(decoded.files[0].pinned)
    }

    @Test
    fun `decode rejects unrecognized json and unsupported versions`() {
        assertThrows(IllegalArgumentException::class.java) {
            decodeAssistantMemoryBundle("""{"hello":"world"}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            decodeAssistantMemoryBundle("""{"formatVersion":99,"entries":[],"files":[]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            decodeAssistantMemoryBundle("""[]""")
        }
    }

    @Test
    fun `plan handles overwrite and skip policies with accurate counts`() {
        val existingEntries = listOf(
            AssistantMemory(
                id = "e1",
                content = "Same fact",
                description = "Same desc",
                importance = 0.6f,
                kind = MemoryKind.TOPIC,
            ),
            AssistantMemory(
                id = "e2",
                content = "Conflict fact",
                description = "Old desc",
                importance = 0.5f,
                kind = MemoryKind.TOPIC,
            ),
        )
        val existingFiles = listOf(
            MemoryFileEntity("s1", "/same.md", "same", "r1", 1L),
            MemoryFileEntity("s1", "/conflict.md", "old content", "r2", 1L, anchorId = null),
        )
        val bundle = AssistantMemoryBundle(
            formatVersion = 1,
            entries = listOf(
                ExportedMemoryEntry(content = "   "), // skipped empty
                ExportedMemoryEntry(content = "Same fact", description = "Same desc", importance = 0.6f), // unchanged
                ExportedMemoryEntry(content = "Conflict fact", description = "New desc", importance = 0.9f), // conflict
                ExportedMemoryEntry(content = "New task", kind = "task", isAnchor = true), // added, anchor stripped
                ExportedMemoryEntry(content = "New task", kind = "task", description = "Latest"), // dedup keeps last
            ),
            files = listOf(
                ExportedMemoryFile(path = "bad.txt", content = "nope"), // invalid extension -> skipped
                ExportedMemoryFile(path = "/huge.md", content = "x".repeat(MAX_MEMORY_FILE_BYTES + 1)), // too large -> skipped
                ExportedMemoryFile(path = "/same.md", content = "same"), // unchanged
                ExportedMemoryFile(path = "conflict.md", content = "new content", pinned = true), // conflict (normalized)
                ExportedMemoryFile(path = "/new.md", content = "hello"), // added
            ),
        )

        val overwritePlan = planAssistantMemoryImport(bundle, existingEntries, existingFiles, MemoryImportConflictPolicy.OVERWRITE)
        assertEquals(MemoryImportCounts(added = 1, updated = 1, unchanged = 1, skipped = 2), overwritePlan.entryCounts)
        assertEquals(MemoryImportCounts(added = 1, updated = 1, unchanged = 1, skipped = 2), overwritePlan.fileCounts)
        assertEquals(2, overwritePlan.conflicts.size)
        val addedTask = overwritePlan.entryActions.filterIsInstance<EntryImportAction.Add>().single().entry
        assertEquals("Latest", addedTask.description)
        assertFalse(addedTask.isAnchor)

        val skipPlan = planAssistantMemoryImport(bundle, existingEntries, existingFiles, MemoryImportConflictPolicy.SKIP)
        assertEquals(MemoryImportCounts(added = 1, updated = 0, unchanged = 1, skipped = 3), skipPlan.entryCounts)
        assertEquals(MemoryImportCounts(added = 1, updated = 0, unchanged = 1, skipped = 3), skipPlan.fileCounts)
        assertEquals(2, skipPlan.conflicts.size)
    }

    @Test
    fun `plan enforces maximum library capacity`() {
        val existingEntries = List(MemoryRepository.MAX_MEMORY_COUNT - 1) { idx ->
            AssistantMemory(id = "e$idx", content = "Existing $idx", kind = MemoryKind.TOPIC)
        }
        val bundle = AssistantMemoryBundle(
            formatVersion = 1,
            entries = listOf(
                ExportedMemoryEntry(content = "Fits"),
                ExportedMemoryEntry(content = "Over limit"),
            ),
        )
        val plan = planAssistantMemoryImport(bundle, existingEntries, emptyList())
        assertEquals(1, plan.entryCounts.added)
        assertEquals(1, plan.entryCounts.skipped)
        assertTrue(plan.warnings.any { it.contains("limit") })
    }
}
