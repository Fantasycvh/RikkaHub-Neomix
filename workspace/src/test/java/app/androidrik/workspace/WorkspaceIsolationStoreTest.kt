package app.androidrik.workspace

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceIsolationStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun storage() = temporary.newFolder()
    private fun source(base: File): File = File(base, "main/files").apply { mkdirs() }
    private fun create(store: WorkspaceIsolationStore, name: String = "task", mounts: List<WorkspaceBindMount> = emptyList()) =
        store.create("workspace-id", "main", name, mounts)
    private fun taskFiles(base: File, task: IsolatedWorkspaceTask) = File(base, "${task.id}/files")
    private fun merge(store: WorkspaceIsolationStore, task: IsolatedWorkspaceTask) =
        store.prepareMerge(task.id).use(store::commitMerge)

    @Test fun copiesFilesRootfsAndMountsWithoutSharingMutableFilesOrGitMetadata() {
        val base = storage()
        val main = source(base)
        File(main, "a.txt").writeText("original")
        File(main, ".git").mkdir()
        File(main, ".git/config").writeText("git metadata")
        val rootfs = File(base, "main/linux/root").apply { mkdirs() }
        File(rootfs, "config").writeText("root original")
        val mounted = temporary.newFolder().apply { File(this, "input").writeText("input original") }
        val store = WorkspaceIsolationStore(base)
        val task = create(store, mounts = listOf(WorkspaceBindMount(mounted, "/upload", readOnly = true)))
        File(taskFiles(base, task), "a.txt").writeText("task edit")
        File(base, "${task.id}/linux/root/config").writeText("root edit")
        File(store.mounts(task.id).single().source, "input").writeText("private input edit")
        assertEquals("original", File(main, "a.txt").readText())
        assertEquals("root original", File(rootfs, "config").readText())
        assertEquals("input original", File(mounted, "input").readText())
        assertFalse(File(taskFiles(base, task), ".git").exists())
        assertFalse(File(base, "${task.id}/.baseline/.git").exists())
        assertEquals("original", File(base, "${task.id}/.baseline/a.txt").readText())
    }

    @Test fun independentTasksMergeDisjointEditsAndKeepUnrelatedMainChanges() {
        val base = storage()
        val main = source(base)
        File(main, "a").writeText("a0"); File(main, "b").writeText("b0")
        val store = WorkspaceIsolationStore(base)
        val first = create(store, "first"); val second = create(store, "second")
        File(taskFiles(base, first), "a").writeText("a1")
        File(taskFiles(base, second), "b").writeText("b1")
        File(main, "outside").writeText("user-created")
        assertTrue(merge(store, first).conflicts.isEmpty())
        assertTrue(merge(store, second).conflicts.isEmpty())
        assertEquals("a1", File(main, "a").readText()); assertEquals("b1", File(main, "b").readText())
        assertEquals("user-created", File(main, "outside").readText())
        assertEquals(IsolatedWorkspaceTask.MERGED, store.task(first.id)!!.state)
    }

    @Test fun sameFileConflictNeverAppliesSiblingChanges() {
        val base = storage()
        val main = source(base)
        File(main, "a").writeText("old"); File(main, "b").writeText("old")
        val store = WorkspaceIsolationStore(base)
        val task = create(store)
        File(taskFiles(base, task), "a").writeText("task-a")
        File(taskFiles(base, task), "b").writeText("task-b")
        val mtime = File(main, "a").lastModified()
        File(main, "a").writeText("new")
        File(main, "a").setLastModified(mtime)
        val result = merge(store, task)
        assertEquals(listOf("a"), result.conflicts)
        assertEquals(0, result.applied)
        assertEquals("new", File(main, "a").readText()); assertEquals("old", File(main, "b").readText())
        assertEquals(IsolatedWorkspaceTask.ACTIVE, store.task(task.id)!!.state)
    }

    @Test fun additionsDeletionsEmptyDirectoriesAndFileDirectoryConversionsMerge() {
        val base = storage()
        val main = source(base)
        File(main, "folder").mkdir(); File(main, "folder/old").writeText("delete")
        File(main, "old-file").writeText("convert")
        val store = WorkspaceIsolationStore(base)
        val task = create(store)
        val files = taskFiles(base, task)
        File(files, "folder/old").delete(); File(files, "folder").delete(); File(files, "folder").writeText("now a file")
        File(files, "old-file").delete(); File(files, "old-file").mkdir(); File(files, "old-file/new").writeText("new child")
        File(files, "empty").mkdir()
        assertTrue(merge(store, task).conflicts.isEmpty())
        assertEquals("now a file", File(main, "folder").readText())
        assertEquals("new child", File(main, "old-file/new").readText())
        assertTrue(File(main, "empty").isDirectory)
    }

    @Test fun removingDirectoryCannotDeleteAFileAddedToMainAfterSnapshot() {
        val base = storage()
        val main = source(base)
        File(main, "folder").mkdir(); File(main, "folder/old").writeText("old")
        val store = WorkspaceIsolationStore(base)
        val task = create(store)
        File(taskFiles(base, task), "folder/old").delete(); File(taskFiles(base, task), "folder").delete()
        File(main, "folder/new").writeText("user")
        assertEquals(listOf("folder/new"), merge(store, task).conflicts)
        assertEquals("old", File(main, "folder/old").readText()); assertEquals("user", File(main, "folder/new").readText())
    }

    @Test fun runningProcessesAndTerminalsPreventMergeAndDiscardUntilTheirLeaseCloses() {
        val base = storage(); source(base)
        val store = WorkspaceIsolationStore(base)
        val task = create(store)
        store.acquireExecution(task.id).use {
            assertThrows(IllegalStateException::class.java) { store.prepareMerge(task.id) }
            assertThrows(IllegalStateException::class.java) { store.discard(task.id) }
        }
        store.acquireExecution("main").use {
            assertThrows(IllegalStateException::class.java) { create(store, "busy") }
            store.prepareMerge(task.id).use { plan ->
                assertThrows(IllegalStateException::class.java) { store.commitMerge(plan) }
            }
        }
        store.discard(task.id)
        assertNull(store.task(task.id))
    }

    @Test fun restartRetainsTaskBaselineAndDiff() {
        val base = storage(); File(source(base), "a").writeText("old")
        val task = create(WorkspaceIsolationStore(base))
        File(taskFiles(base, task), "a").writeText("new")
        val restarted = WorkspaceIsolationStore(base)
        assertEquals(listOf(task.id), restarted.list("main").map { it.id })
        assertEquals(listOf("a"), restarted.diff(task.id).map { it.path })
        assertTrue(merge(restarted, task).conflicts.isEmpty())
        assertEquals("new", File(source(base), "a").readText())
    }

    @Test fun failedMergeKeepsRecoveryBaselineAndRecoveryRefusesNewerUserEdits() {
        val base = storage(); val main = source(base)
        File(main, "a").writeText("old-a"); File(main, "b").writeText("old-b")
        val store = WorkspaceIsolationStore(base)
        val task = create(store)
        File(taskFiles(base, task), "a").writeText("new-a"); File(taskFiles(base, task), "b").writeText("new-b")
        var writes = 0
        store.beforePublishForTest = { if (++writes >= 2) throw IOException("injected publication failure") }
        assertThrows(IOException::class.java) { merge(store, task) }
        assertEquals(IsolatedWorkspaceTask.RECOVERY_REQUIRED, store.task(task.id)!!.state)
        assertThrows(IllegalStateException::class.java) { store.discard(task.id) }
        File(main, "a").writeText("later user edit")
        val restarted = WorkspaceIsolationStore(base)
        assertEquals(listOf("a"), restarted.recover(task.id).conflicts)
        assertEquals("later user edit", File(main, "a").readText())
        File(main, "a").writeText("new-a")
        assertTrue(restarted.recover(task.id).conflicts.isEmpty())
        assertEquals("old-a", File(main, "a").readText()); assertEquals("old-b", File(main, "b").readText())
        assertEquals(IsolatedWorkspaceTask.ACTIVE, restarted.task(task.id)!!.state)
    }

    @Test fun taskInputsReceiveNewSpilledFilesWithoutOverwritingPrivateEdits() {
        val base = storage(); source(base)
        val input = temporary.newFolder(); File(input, "old").writeText("original")
        val store = WorkspaceIsolationStore(base)
        val task = create(store, mounts = listOf(WorkspaceBindMount(input, "/tool_outputs")))
        val privateInput = store.mounts(task.id).single().source
        File(privateInput, "old").writeText("private")
        File(input, "new").writeText("new spill")
        store.refreshInputs(task.id)
        assertEquals("private", File(privateInput, "old").readText())
        assertEquals("new spill", File(privateInput, "new").readText())
        File(privateInput, "new").writeText("private spill edit")
        assertEquals("new spill", File(input, "new").readText())
    }

    @Test fun symlinkInChangedWorkingFilesIsRejectedBeforeMerge() {
        val base = storage(); val main = source(base)
        File(main, "a").writeText("original")
        val store = WorkspaceIsolationStore(base); val task = create(store)
        val outside = temporary.newFile().apply { writeText("outside") }
        try { Files.createSymbolicLink(File(taskFiles(base, task), "escape").toPath(), outside.toPath()) }
        catch (error: Exception) { assumeNoException(error) }
        assertThrows(IllegalArgumentException::class.java) { store.prepareMerge(task.id) }
        assertEquals("outside", outside.readText()); assertEquals("original", File(main, "a").readText())
    }

    @Test fun copyBudgetFailureDoesNotPublishOrLeakAnIsolatedTask() {
        val base = storage(); File(source(base), "a").writeText("123456")
        val store = WorkspaceIsolationStore(base, maxTaskBytes = 8)
        assertThrows(IllegalArgumentException::class.java) { create(store) }
        assertTrue(store.list("main").isEmpty())
        assertTrue(base.listFiles().orEmpty().none { WorkspaceIsolationStore.isTaskRoot(it.name) })
    }
}
