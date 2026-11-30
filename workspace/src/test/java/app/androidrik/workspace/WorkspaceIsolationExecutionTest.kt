package app.androidrik.workspace

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceIsolationExecutionTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun foregroundAndBackgroundUseTheSamePrivateFilesRootfsAndTemporaryDirectory() {
        val exit = CountDownLatch(1)
        var foreground: WorkspaceShellContext? = null
        var background: WorkspaceShellContext? = null
        val manager = WorkspaceManager(temporary.newFolder(), shellRunner = object : WorkspaceShellRunner {
            override fun execute(context: WorkspaceShellContext): WorkspaceCommandResult {
                foreground = context
                File(context.filesDir, "result").writeText("private")
                return WorkspaceCommandResult(0, "", "")
            }
        }, backgroundLauncher = object : WorkspaceTaskLauncher {
            override fun launch(context: WorkspaceShellContext, marker: String, logs: WorkspaceTaskLogs,
                stdout: TailBuffer, stderr: TailBuffer): WorkspaceBackgroundHandle {
                background = context
                return object : WorkspaceBackgroundHandle {
                    override fun kill() { exit.countDown() }
                    override fun awaitExit(timeoutMillis: Long): Int? = if (exit.await(timeoutMillis, TimeUnit.MILLISECONDS)) 0 else null
                }
            }
        })
        manager.ensureWorkspace("main")
        File(manager.filesDir("main"), "result").writeText("main")
        val task = manager.isolatedTasks.create("workspace", "main", "private", emptyList())
        manager.executeCommand(task.id, "build")
        val job = manager.startBackgroundCommand(task.id, "continue", owner = ExecutionScope.run("test"))
        try {
            assertEquals(manager.filesDir(task.id), foreground!!.filesDir)
            assertEquals(foreground!!.filesDir, background!!.filesDir)
            assertEquals(manager.linuxDir(task.id), background!!.linuxDir)
            assertEquals(manager.tempDir(task.id), background!!.tempDir)
            assertNotEquals(manager.linuxDir("main"), background!!.linuxDir)
            assertEquals("main", File(manager.filesDir("main"), "result").readText())
            assertThrows(IllegalStateException::class.java) { manager.isolatedTasks.prepareMerge(task.id) }
            assertThrows(IllegalStateException::class.java) { manager.isolatedTasks.discard(task.id) }
        } finally { manager.killBackgroundTask(job.id); exit.countDown() }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        var plan: WorkspaceIsolationStore.MergePlan? = null
        while (plan == null && System.nanoTime() < deadline) {
            plan = runCatching { manager.isolatedTasks.prepareMerge(task.id) }.getOrNull()
            if (plan == null) Thread.sleep(10)
        }
        assertNotNull("process exit must release the task lease", plan)
        plan!!.use { assertTrue(manager.isolatedTasks.commitMerge(it).conflicts.isEmpty()) }
        assertEquals("private", File(manager.filesDir("main"), "result").readText())
    }
}
