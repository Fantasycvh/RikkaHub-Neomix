package app.androidrik.rikkahub.ui.pages.extensions.workspace

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.ai.tools.createWorkspaceTools
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.data.sync.WorkspaceBackupHelper
import app.androidrik.rikkahub.service.TaskHandoffRegistry
import app.androidrik.workspace.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real DI, PRoot, Android filesystem and PTY; refuses to touch a user's application profile. */
internal class IsolationDeviceFixture {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val koin get() = org.koin.core.context.GlobalContext.get()
    val repo get() = koin.get<WorkspaceRepository>()
    val manager get() = koin.get<WorkspaceManager>()
    lateinit var parent: WorkspaceEntity
    private val marker get() = File(context.filesDir, "isolation-acceptance-parent")

    suspend fun prepare() {
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        parent = marker.takeIf { it.isFile }?.readText()?.let { repo.getById(it) }
            ?: repo.create("Isolation device acceptance").also { marker.writeText(it.id) }
        if (!manager.hasRootfs(parent.root)) {
            val url = RootfsCatalog.defaultUrlForAbi(android.os.Build.SUPPORTED_ABIS.first())!!
            Log.i(TAG, "Installing fresh rootfs: $url")
            repo.installRootfs(parent.id, url)
        }
        parent = repo.getById(parent.id)!!
        val probe = repo.executeCommand(parent.id, "printf native-ready", timeoutMillis = 30_000)
        check(probe.exitCode == 0 && "native-ready" in probe.stdout) { "Native probe: $probe" }
    }

    fun main(name: String) = File(manager.filesDir(parent.root), name)
    fun taskFile(task: IsolatedWorkspaceTask, name: String) = File(manager.filesDir(task.id), name)
    fun id(task: IsolatedWorkspaceTask) = WorkspaceRepository.isolatedWorkspaceId(task.id)
    suspend fun task(name: String) = repo.createIsolatedTask(parent.id, name)
    suspend fun cleanTasks() {
        repo.listIsolatedTasks(parent.id).forEach { task ->
            manager.killBackgroundTasks(task.id)
            eventually { manager.backgroundTasks(task.id).none { it.isRunning } }
            if (task.state == IsolatedWorkspaceTask.RECOVERY_REQUIRED) repo.recoverIsolatedTask(parent.id, task.id)
            repo.discardIsolatedTask(parent.id, task.id)
        }
        manager.filesDir(parent.root).listFiles().orEmpty().forEach { it.deleteRecursively() }
    }
    suspend fun eventually(timeout: Long = 30_000, predicate: suspend () -> Boolean) = withTimeout(timeout) {
        while (!predicate()) delay(50)
    }
    suspend fun busy(block: suspend () -> Unit) {
        val failure = runCatching { withTimeout(2_000) { block() } }.exceptionOrNull()
        assertTrue("Expected immediate busy rejection, got $failure", failure is IllegalStateException && "busy" in failure.message.orEmpty())
    }
    fun event(text: String) { Log.i(TAG, text); File(context.filesDir, "isolation-acceptance.log").appendText("${System.currentTimeMillis()} $text\n") }
    companion object { const val TAG = "IsolationAcceptance" }
}

@RunWith(AndroidJUnit4::class)
class WorkspaceIsolationDeviceTest {
    private val f = IsolationDeviceFixture()
    @Before fun prepare() = runBlocking { f.prepare(); f.cleanTasks() }

    @Test fun privateShellCopiesFilesHomeRootfsAndMountsAndExportsCorrectSource() = runBlocking {
        f.main("result.txt").writeText("main")
        val task = f.task("private paths")
        try {
            val result = f.repo.executeCommand(f.id(task), "printf task > /workspace/result.txt; printf home > /root/isolation-proof; printf runtime > /etc/isolation-proof; printf skill > /skills/isolation-proof; printf spill > /tool_outputs/isolation-proof; printf upload > /upload/isolation-proof")
            assertEquals(result.toString(), 0, result.exitCode)
            assertEquals("main", f.main("result.txt").readText())
            assertFalse(File(f.manager.linuxDir(f.parent.root), "root/isolation-proof").exists())
            assertFalse(File(f.manager.linuxDir(f.parent.root), "etc/isolation-proof").exists())
            for (mount in f.manager.taskSourceMounts(emptyList()).filter { it.target in setOf("/skills", "/tool_outputs", "/upload") }) {
                assertFalse("Original mount changed: ${mount.target}", File(mount.source, "isolation-proof").exists())
            }
            val exported = ByteArrayOutputStream()
            f.repo.exportFile(f.id(task), WorkspaceStorageArea.FILES, "result.txt", exported)
            assertEquals("task", exported.toString("UTF-8"))
            val reader = createWorkspaceTools(f.parent.id, f.repo).first { it.name == "workspace_read_file" }
            val output = reader.execute(buildJsonObject { put("path", "/workspace/result.txt"); put("isolation_task_id", task.id) })
            val json = Json.parseToJsonElement((output.first() as UIMessagePart.Text).text).jsonObject
            assertEquals(f.id(task), json.getValue("workspaceId").jsonPrimitive.content)
            assertEquals("task", json.getValue("text").jsonPrimitive.content)
            assertTrue(f.repo.mergeIsolatedTask(f.parent.id, task.id).conflicts.isEmpty())
            assertEquals("task", f.main("result.txt").readText())
            assertFalse(File(f.manager.linuxDir(f.parent.root), "etc/isolation-proof").exists())
            f.event("PASS private shell/files/HOME/rootfs/mounts, tool routing, export, files-only merge")
        } finally { f.repo.discardIsolatedTask(f.parent.id, task.id) }
    }

    @Test fun twoRealShellsOverlapAndDisjointMergesRetainBothResults() = runBlocking {
        val a = f.task("parallel a"); val b = f.task("parallel b")
        try {
            suspend fun command(task: IsolatedWorkspaceTask, name: String): Pair<Long, Long> {
                val start = android.os.SystemClock.elapsedRealtime()
                val result = f.repo.executeCommand(f.id(task), "printf started > /workspace/started; sleep 3; printf '$name' > /workspace/$name")
                assertEquals(result.toString(), 0, result.exitCode)
                return start to android.os.SystemClock.elapsedRealtime()
            }
            val first = async(Dispatchers.IO) { command(a, "a") }
            val second = async(Dispatchers.IO) { command(b, "b") }
            f.eventually { f.taskFile(a, "started").exists() && f.taskFile(b, "started").exists() }
            assertTrue("Both guest shells must be alive together", first.isActive && second.isActive)
            val x = first.await(); val y = second.await()
            assertTrue(maxOf(x.first, y.first) < minOf(x.second, y.second))
            f.taskFile(a, "started").delete(); f.taskFile(b, "started").delete()
            assertTrue(f.repo.mergeIsolatedTask(f.parent.id, a.id).conflicts.isEmpty())
            assertTrue(f.repo.mergeIsolatedTask(f.parent.id, b.id).conflicts.isEmpty())
            assertEquals("a", f.main("a").readText()); assertEquals("b", f.main("b").readText())
            f.event("PASS actual PRoot overlap: a=$x b=$y; disjoint merges retained a+b")
        } finally { f.repo.discardIsolatedTask(f.parent.id, a.id); f.repo.discardIsolatedTask(f.parent.id, b.id) }
    }

    @Test fun conflictIsAtomicEvenWithIdenticalSizeAndMtime() = runBlocking {
        f.main("conflict").writeText("old"); f.main("other").writeText("old")
        val task = f.task("conflict")
        try {
            f.taskFile(task, "conflict").writeText("new"); f.taskFile(task, "other").writeText("new")
            val stamp = f.main("conflict").lastModified()
            f.main("conflict").writeText("usr"); check(f.main("conflict").setLastModified(stamp))
            val result = f.repo.mergeIsolatedTask(f.parent.id, task.id)
            assertEquals(listOf("conflict"), result.conflicts)
            assertEquals("usr", f.main("conflict").readText()); assertEquals("old", f.main("other").readText())
            f.event("PASS same-size/same-mtime conflict refused; no partial publication")
        } finally { f.repo.discardIsolatedTask(f.parent.id, task.id) }
    }

    @Test fun backgroundKillRetainsLeaseUntilRealProcessExit() = runBlocking {
        val task = f.task("background")
        try {
            val job = f.repo.startBackgroundCommand(f.id(task), "printf ready > /workspace/ready; sleep 293; printf leaked > /workspace/leaked")
            f.eventually { f.taskFile(task, "ready").isFile }
            f.busy { f.repo.mergeIsolatedTask(f.parent.id, task.id) }
            f.busy { f.repo.discardIsolatedTask(f.parent.id, task.id) }
            val queued = async { f.repo.executeCommand(f.id(task), "printf released") }
            delay(200); assertFalse(queued.isCompleted)
            f.repo.killBackgroundTask(f.id(task), job.id)
            val result = withTimeout(30_000) { queued.await() }
            assertEquals(result.toString(), 0, result.exitCode)
            assertFalse(f.taskFile(task, "leaked").exists())
            assertTrue(f.repo.mergeIsolatedTask(f.parent.id, task.id).conflicts.isEmpty())
            f.event("PASS real background kill, blocked merge/discard and queued shell released")
        } finally { f.manager.killBackgroundTasks(task.id); f.repo.discardIsolatedTask(f.parent.id, task.id) }
    }

    @Test fun realPtyTabsRetainLeaseWithoutAViewAndReleaseAfterLastExit() = runBlocking {
        val task = f.task("PTY")
        val parallel = f.task("PTY parallel")
        val terminals = f.koin.get<WorkspaceTerminalSessionManager>()
        try {
            val entity = f.repo.getById(f.id(task))!!
            suspend fun tabs() = terminals.observeWorkspace(task.id).first().tabs
            withContext(Dispatchers.Main) { terminals.createTab(entity) }
            f.eventually { tabs().size == 1 }
            val first = tabs().single()
            // Never attached to TerminalView: quick-close must release its lease too.
            withContext(Dispatchers.Main) { terminals.closeTab(task.id, first.id) }
            f.eventually { runCatching { f.manager.isolatedTasks.withIdleWorkspace(task.id) {} }.isSuccess }
            repeat(2) { count ->
                withContext(Dispatchers.Main) { terminals.createTab(entity) }
                f.eventually { tabs().size == count + 1 }
            }
            val active = tabs()
            withContext(Dispatchers.Main) {
                active.forEachIndexed { i, tab ->
                    tab.session.updateSize(80, 24)
                    val bytes = "printf pty > /workspace/pty-$i\n".toByteArray()
                    tab.session.write(bytes, 0, bytes.size)
                }
            }
            f.eventually { f.taskFile(task, "pty-0").isFile && f.taskFile(task, "pty-1").isFile }
            // No View or Activity owns these sessions: navigation cannot release them.
            f.busy { f.repo.mergeIsolatedTask(f.parent.id, task.id) }
            assertEquals(0, withTimeout(5_000) { f.repo.executeCommand(f.id(parallel), "printf independent") }.exitCode)
            val queued = async { f.repo.executeCommand(f.id(task), "printf after-pty") }
            delay(200); assertFalse(queued.isCompleted)
            withContext(Dispatchers.Main) { terminals.closeTab(task.id, active.first().id) }
            delay(300); assertFalse("One remaining PTY must still block AI", queued.isCompleted)
            withContext(Dispatchers.Main) { terminals.closeTab(task.id, active.last().id) }
            assertEquals(0, withTimeout(30_000) { queued.await() }.exitCode)
            assertTrue(f.repo.mergeIsolatedTask(f.parent.id, task.id).conflicts.isEmpty())
            f.event("PASS real PTY quick-close, two tabs, detached view lifetime, last-exit release")
        } finally {
            terminals.closeWorkspace(task.id)
            f.eventually { runCatching { f.manager.isolatedTasks.withIdleWorkspace(task.id) {} }.isSuccess }
            f.repo.discardIsolatedTask(f.parent.id, task.id)
            f.repo.discardIsolatedTask(f.parent.id, parallel.id)
        }
    }

    @Test fun discardTraversesPrivateModeZeroDirectoriesWithoutFollowingSymlinks() = runBlocking {
        val task = f.task("permissions cleanup")
        val external = File(f.context.cacheDir, "isolation-external-proof").apply { writeText("preserved") }
        val locked = File(f.manager.linuxDir(task.id), "locked/nested").apply { mkdirs() }
        File(locked, "content").writeText("private")
        java.nio.file.Files.createSymbolicLink(File(f.manager.linuxDir(task.id), "outside-link").toPath(), external.toPath())
        android.system.Os.chmod(locked.absolutePath, 0)
        android.system.Os.chmod(locked.parentFile!!.absolutePath, 0)
        f.repo.discardIsolatedTask(f.parent.id, task.id)
        assertFalse(f.manager.workspaceDir(task.id).exists())
        assertEquals("preserved", external.readText())
        external.delete()
        f.event("PASS discard mode-000 private directories; external symlink target preserved")
    }

    @Test fun sharedMainPtyBlocksMainWritesButOtherTaskRunsAndMainCanBeClonedAfterExit() = runBlocking {
        val task = f.task("independent during main terminal")
        val terminals = f.koin.get<WorkspaceTerminalSessionManager>()
        try {
            withContext(Dispatchers.Main) { terminals.createTab(f.parent) }
            f.eventually { terminals.observeWorkspace(f.parent.root).first().tabs.size == 1 }
            val tab = terminals.observeWorkspace(f.parent.root).first().tabs.single()
            withContext(Dispatchers.Main) {
                tab.session.updateSize(80, 24)
                val bytes = "printf ready > /workspace/main-pty-ready\n".toByteArray()
                tab.session.write(bytes, 0, bytes.size)
            }
            f.eventually { f.main("main-pty-ready").exists() }
            f.busy { f.repo.createIsolatedTask(f.parent.id, "blocked") }
            f.busy { f.repo.mergeIsolatedTask(f.parent.id, task.id) }
            assertEquals(0, withTimeout(5_000) { f.repo.executeCommand(f.id(task), "printf independent") }.exitCode)
            val queued = async { f.repo.executeCommand(f.parent.id, "printf after-main-pty") }
            delay(200); assertFalse(queued.isCompleted)
            withContext(Dispatchers.Main) { terminals.closeTab(f.parent.root, tab.id) }
            assertEquals(0, withTimeout(30_000) { queued.await() }.exitCode)
            val clone = f.task("clone after killed main terminal")
            f.repo.discardIsolatedTask(f.parent.id, clone.id)
            f.event("PASS shared main PTY blocks main/copy/merge; independent task runs; clone after exit")
        } finally {
            terminals.closeWorkspace(f.parent.root)
            f.eventually { runCatching { f.manager.isolatedTasks.withIdleWorkspace(f.parent.root) {} }.isSuccess }
            f.repo.discardIsolatedTask(f.parent.id, task.id)
        }
    }

    @Test fun retainedAgentLeaseSurvivesWaiterCancellationAndTaskCopiesStayOutOfBackup() = runBlocking {
        val task = f.task("agent lease")
        val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val registry = TaskHandoffRegistry()
            val entered = CompletableDeferred<Unit>(); val finish = CompletableDeferred<Unit>()
            val lease = f.repo.acquireWorkspaceExecution(f.id(task))
            val waiter = launch {
                registry.await("acceptance", "agent", workerScope, {}, { lease.close() }) {
                    entered.complete(Unit); finish.await()
                }
            }
            entered.await(); registry.retain("acceptance"); waiter.cancelAndJoin()
            f.busy { f.repo.mergeIsolatedTask(f.parent.id, task.id) }
            val zip = ByteArrayOutputStream()
            ZipOutputStream(zip).use { WorkspaceBackupHelper.addWorkspaceFilesToZip(it,
                WorkspaceBackupHelper.workspacesDir(f.context), listOf(f.parent.root, task.id)) }
            val entries = mutableListOf<String>()
            ZipInputStream(zip.toByteArray().inputStream()).use { input ->
                while (true) entries += (input.nextEntry ?: break).name
            }
            assertTrue(entries.none { task.id in it })
            assertFalse(WorkspaceBackupHelper.listWorkspaceRoots(WorkspaceBackupHelper.workspacesDir(f.context)).contains(task.id))
            finish.complete(Unit)
            f.eventually { runCatching { f.manager.isolatedTasks.withIdleWorkspace(task.id) {} }.isSuccess }
            f.event("PASS retained worker lease after waiter cancellation; ZIP+enumeration exclude task")
        } finally { workerScope.cancel(); f.repo.discardIsolatedTask(f.parent.id, task.id) }
    }

    @Test fun pendingAndRunningWorkerCancellationReleaseTaskReservations() = runBlocking {
        val task = f.task("worker cancellation")
        val canceledScope = CoroutineScope(SupervisorJob().also { it.cancel() } + Dispatchers.Default)
        val runningScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val registry = TaskHandoffRegistry()
            val pending = f.repo.acquireWorkspaceExecution(f.id(task))
            f.busy { f.repo.discardIsolatedTask(f.parent.id, task.id) }
            val canceled = runCatching {
                registry.await("pending", "never-started", canceledScope, {}, { pending.close() }) {
                    error("Canceled worker must never start")
                }
            }.exceptionOrNull()
            assertTrue(canceled is CancellationException)
            f.eventually { runCatching { f.manager.isolatedTasks.withIdleWorkspace(task.id) {} }.isSuccess }
            val entered = CompletableDeferred<Unit>(); val stopped = CompletableDeferred<Unit>()
            val running = f.repo.acquireWorkspaceExecution(f.id(task))
            val waiter = launch {
                registry.await("running", "worker", runningScope, {}, { running.close() }) {
                    try { entered.complete(Unit); awaitCancellation() }
                    finally { stopped.complete(Unit) }
                }
            }
            entered.await()
            f.busy { f.repo.mergeIsolatedTask(f.parent.id, task.id) }
            waiter.cancelAndJoin(); stopped.await()
            f.eventually { runCatching { f.manager.isolatedTasks.withIdleWorkspace(task.id) {} }.isSuccess }
            f.event("PASS reserved pending worker never starts after cancellation; running cancellation joins and releases")
        } finally { canceledScope.cancel(); runningScope.cancel(); f.repo.discardIsolatedTask(f.parent.id, task.id) }
    }
}

/** Invoked as two separate instrumentation runs with adb force-stop between them. */
@RunWith(AndroidJUnit4::class)
class WorkspaceIsolationRestartDeviceTest {
    private val f = IsolationDeviceFixture()
    @Before fun prepare() = runBlocking { f.prepare() }

    @Test fun seedInterruptedMergeAndLiveBackgroundProcess() = runBlocking<Unit> {
        f.cleanTasks()
        f.main("a").writeText("old-a"); f.main("b").writeText("old-b")
        val task = f.task("restart recovery")
        f.taskFile(task, "a").writeText("new-a"); f.taskFile(task, "b").writeText("new-b")
        var writes = 0
        val hook = f.manager.isolatedTasks.javaClass.declaredMethods.single { it.name.startsWith("setBeforePublishForTest") }
        hook.isAccessible = true
        hook.invoke(f.manager.isolatedTasks, { _: String -> if (++writes >= 2) throw IOException("device injected publish/rollback failure"); Unit })
        try { assertTrue(runCatching { f.repo.mergeIsolatedTask(f.parent.id, task.id) }.exceptionOrNull() is IOException) }
        finally { hook.invoke(f.manager.isolatedTasks, { _: String -> Unit }) }
        assertEquals(IsolatedWorkspaceTask.RECOVERY_REQUIRED, f.manager.isolatedTasks.task(task.id)!!.state)
        val live = f.task("restart live process")
        f.repo.startBackgroundCommand(f.id(live), "printf ready > /workspace/restart-ready; sleep 17; printf orphan > /workspace/restart-orphan")
        f.eventually { f.taskFile(live, "restart-ready").exists() }
        File(f.context.filesDir, "isolation-restart-tasks").writeText("${task.id}\n${live.id}")
        f.event("SEEDED recovery=${task.id}, live=${live.id}; force-stop this package next")
        // The driver force-stops us while instrumentation AND the guest are still alive.
        delay(60_000)
        error("Device driver did not force-stop the seeded live process")
    }

    @Test fun verifyRecoveryAfterApplicationForceStop() = runBlocking {
        val ids = File(f.context.filesDir, "isolation-restart-tasks").readLines()
        val task = f.manager.isolatedTasks.task(ids[0])!!
        val live = f.manager.isolatedTasks.task(ids[1])!!
        assertEquals(IsolatedWorkspaceTask.RECOVERY_REQUIRED, task.state)
        f.main("a").writeText("later-user-edit")
        assertEquals(listOf("a"), f.repo.recoverIsolatedTask(f.parent.id, task.id).conflicts)
        assertEquals("later-user-edit", f.main("a").readText())
        f.main("a").writeText("new-a")
        assertTrue(f.repo.recoverIsolatedTask(f.parent.id, task.id).conflicts.isEmpty())
        assertEquals("old-a", f.main("a").readText()); assertEquals("old-b", f.main("b").readText())
        delay(18_000)
        assertFalse("Guest process survived force-stop and wrote after restart", f.taskFile(live, "restart-orphan").exists())
        assertTrue(f.repo.mergeIsolatedTask(f.parent.id, live.id).conflicts.isEmpty())
        f.repo.discardIsolatedTask(f.parent.id, task.id); f.repo.discardIsolatedTask(f.parent.id, live.id)
        f.event("PASS force-stop/restart recovery, newer edits protected, no late orphan write")
    }
}
