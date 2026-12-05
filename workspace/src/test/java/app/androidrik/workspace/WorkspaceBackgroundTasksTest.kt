package app.androidrik.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 后台任务三件套的 JVM 单测：尾部缓冲、流泵、注册表（启动/查询/终止/并发上限/淘汰）。
 *
 * 真实进程启动被隔离在 [WorkspaceTaskLauncher] 之后，这里用 [FakeLauncher] 替代，
 * 于是「调度与状态机」可以在 JVM 上确定性地验证，不需要 rootfs 与真机。
 */
class WorkspaceBackgroundTasksTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ---------- TailBuffer ----------

    @Test
    fun `tail buffer keeps everything under capacity`() {
        val buffer = TailBuffer(capacityChars = 100)
        buffer.append("hello ")
        buffer.append("world")

        val snapshot = buffer.snapshot()
        assertEquals("hello world", snapshot.text)
        assertEquals(11L, snapshot.totalChars)
        assertFalse(snapshot.truncated)
        assertEquals(100, snapshot.capacity)
    }

    @Test
    fun `tail buffer keeps only the tail when overflowing`() {
        val buffer = TailBuffer(capacityChars = 10)
        buffer.append("0123456789")
        buffer.append("abc")

        val snapshot = buffer.snapshot()
        // 容量 10: 丢掉前 3 个字符, 保留最后 10 个
        assertEquals("3456789abc", snapshot.text)
        assertEquals(10, snapshot.text.length)
        // 累计规模要如实记录，否则模型无法判断输出到底有多大
        assertEquals(13L, snapshot.totalChars)
        assertTrue(snapshot.truncated)
    }

    @Test
    fun `tail buffer handles a single batch larger than capacity`() {
        val buffer = TailBuffer(capacityChars = 5)
        buffer.append("0123456789")

        val snapshot = buffer.snapshot()
        assertEquals("56789", snapshot.text)
        assertEquals(10L, snapshot.totalChars)
        assertTrue(snapshot.truncated)
    }

    @Test
    fun `tail buffer rejects non positive capacity`() {
        try {
            TailBuffer(capacityChars = 0)
            fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("capacityChars"))
        }
    }

    // ---------- pumpText ----------

    @Test
    fun `pump text copies a stream into the tail buffer`() {
        val buffer = TailBuffer(capacityChars = 1024)
        pumpText("构建完成 ✅ done".byteInputStream(Charsets.UTF_8), buffer)

        assertEquals("构建完成 ✅ done", buffer.snapshot().text)
    }

    @Test
    fun `pump text keeps what was read when the stream breaks`() {
        val buffer = TailBuffer(capacityChars = 1024)
        // 进程被强杀时流会中途抛 IOException：已读内容必须保留, 异常不能逃逸
        pumpText(
            object : InputStream() {
                private val head = "partial output".byteInputStream(Charsets.UTF_8)
                override fun read(): Int = head.read().let { if (it < 0) throw IOException("killed") else it }
            },
            buffer,
        )

        assertEquals("partial output", buffer.snapshot().text)
    }

    // ---------- 注册表 ----------

    @Test
    fun `start returns a running task that the launcher feeds`() {
        val launcher = FakeLauncher().apply {
            enqueue(stdout = "building", stderr = "")
        }
        val registry = WorkspaceTaskRegistry(launcher)

        val task = registry.start(context(command = "make -j4"))

        assertEquals(WorkspaceTaskStatus.RUNNING, task.status)
        assertEquals("make -j4", task.command)
        assertEquals("demo", task.root)
        assertTrue(task.isRunning)
        assertEquals("building", registry.snapshot(task.id)!!.stdout)
        assertTrue(launcher.startedProcesses.single().awaitCalled.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun `snapshot flow publishes start and kill`() {
        // P0 任务中心读模型：注册表是任务状态的唯一变更源，快照流必须覆盖「开始 / 终止」，
        // 否则任务中心要自己轮询，且会看到「已 kill 但仍显示 RUNNING」的旧版本。
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        assertTrue("初始应为空", registry.snapshotFlow.value.isEmpty())

        val task = registry.start(context(command = "make -j4"))
        assertEquals(1, registry.snapshotFlow.value.size)
        assertEquals(WorkspaceTaskStatus.RUNNING, registry.snapshotFlow.value.single().status)

        registry.kill(task.id)
        assertEquals(WorkspaceTaskStatus.KILLED, registry.snapshotFlow.value.single().status)
    }

    @Test
    fun `snapshot flow publishes natural exit`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val task = registry.start(context(command = "./train.sh"))

        launcher.startedProcesses.single().finish(exitCode = 0)

        val deadline = System.currentTimeMillis() + 2_000
        var status: WorkspaceTaskStatus? = null
        while (System.currentTimeMillis() < deadline) {
            status = registry.snapshotFlow.value.singleOrNull()?.status
            if (status == WorkspaceTaskStatus.EXITED) break
            Thread.sleep(10)
        }
        assertEquals("回收线程收尾后必须把终态推给任务中心", WorkspaceTaskStatus.EXITED, status)
        assertEquals(0, registry.snapshotFlow.value.single().exitCode)
        assertNotNull(registry.snapshotFlow.value.single().finishedAtMillis)
        assertTrue(registry.snapshotFlow.value.single().id == task.id)
    }

    @Test
    fun `exit code and status are recorded when the process ends`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val task = registry.start(context(command = "./train.sh"))

        launcher.startedProcesses.single().finish(exitCode = 3)

        val done = awaitFinished(registry, task.id)
        assertEquals(WorkspaceTaskStatus.EXITED, done.status)
        assertEquals(3, done.exitCode)
        assertFalse(done.isRunning)
        assertNotNull(done.finishedAtMillis)
        assertTrue(done.durationMillis(System.currentTimeMillis()) >= 0)
    }

    @Test
    fun `kill stops a running task and marks it killed`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val task = registry.start(context(command = "sleep 1000"))

        assertEquals(WorkspaceKillResult.KILLED, registry.kill(task.id))

        val process = launcher.startedProcesses.single()
        assertTrue(process.killed)
        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, task.id).status)
    }

    @Test
    fun `kill reports finished and unknown tasks without throwing`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val task = registry.start(context(command = "true"))
        launcher.startedProcesses.single().finish(0)
        awaitFinished(registry, task.id)

        assertEquals(WorkspaceKillResult.ALREADY_FINISHED, registry.kill(task.id))
        assertEquals(WorkspaceKillResult.NOT_FOUND, registry.kill("missing"))
    }

    @Test
    fun `concurrent task limit rejects extra tasks and frees a slot after kill`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher, maxConcurrent = 2)
        val first = registry.start(context(command = "a", root = "ws-1"))
        val second = registry.start(context(command = "b", root = "ws-1"))

        try {
            registry.start(context(command = "c", root = "ws-1"))
            fail("expected IllegalStateException")
        } catch (e: IllegalStateException) {
            // 错误文案要能让模型自行恢复：说明上限并指出用哪个工具腾位置
            assertTrue(e.message!!, e.message!!.contains("max 2"))
            assertTrue(e.message!!, e.message!!.contains("workspace_kill_task"))
        }
        assertEquals(2, registry.runningCount())

        registry.kill(first.id)
        awaitFinished(registry, first.id)
        assertEquals(1, registry.runningCount())

        val third = registry.start(context(command = "c", root = "ws-1"))
        assertEquals(WorkspaceTaskStatus.RUNNING, third.status)
        assertEquals(2, registry.runningCount())
        assertNotNull(registry.snapshot(second.id))
    }

    @Test
    fun `launcher failure becomes a failed task carrying the reason`() {
        val launcher = FakeLauncher().apply { failWith = "Rootfs is not installed" }
        val registry = WorkspaceTaskRegistry(launcher, maxConcurrent = 1)

        val task = registry.start(context(command = "make"))

        assertEquals(WorkspaceTaskStatus.FAILED, task.status)
        assertNull(task.exitCode)
        assertTrue(task.stderr.contains("Rootfs is not installed"))
        // 启动失败不应占着并发名额（否则连续几次失败就会把工作空间锁死）
        assertEquals(0, registry.runningCount())
        assertNotNull(registry.start(context(command = "make again")))
    }

    @Test
    fun `launcher exception becomes a failed task instead of crashing`() {
        val launcher = FakeLauncher().apply { throwOnLaunch = IOException("no such file") }
        val registry = WorkspaceTaskRegistry(launcher)

        val task = registry.start(context(command = "make"))

        assertEquals(WorkspaceTaskStatus.FAILED, task.status)
        assertTrue(task.stderr.contains("no such file"))
    }

    @Test
    fun `finished tasks are evicted but running ones are kept`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher, maxFinished = 2)

        val longRunning = registry.start(context(command = "keep-running"))
        val finished = (1..3).map { index ->
            val task = registry.start(context(command = "job-$index"))
            launcher.startedProcesses.last().finish(0)
            awaitFinished(registry, task.id)
            task
        }

        val ids = registry.list().map { it.id }
        assertTrue("运行中的任务永不被淘汰", ids.contains(longRunning.id))
        assertNull("最旧的已完成任务应被淘汰", registry.snapshot(finished.first().id))
        assertNotNull(registry.snapshot(finished.last().id))
        assertEquals(3, ids.size)
    }

    @Test
    fun `list and killAll are scoped per workspace root`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val one = registry.start(context(command = "a", root = "ws-1"))
        val other = registry.start(context(command = "b", root = "ws-2"))

        assertEquals(listOf(one.id), registry.list("ws-1").map { it.id })
        assertEquals(2, registry.list().size)
        assertEquals(1, registry.runningCount("ws-2"))

        assertEquals(1, registry.killAll("ws-1"))

        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, one.id).status)
        assertEquals(WorkspaceTaskStatus.RUNNING, registry.snapshot(other.id)!!.status)
    }

    // ---------- 时长上限（必须有：并发上限只管数量，不管时长） ----------

    @Test
    fun `task that outlives the lifetime limit is killed and marked timed out`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher, maxLifetimeMillis = 200)

        val task = registry.start(context(command = "sleep 100000"))
        // 看门狗到点后：先杀进程，再把状态记成 TIMED_OUT（与用户主动 kill 的 KILLED 区分开）
        val finished = awaitFinished(registry, task.id, timeoutMillis = 5_000)

        assertEquals(WorkspaceTaskStatus.TIMED_OUT, finished.status)
        assertTrue("到点必须真的杀进程，而不是只改状态", launcher.startedProcesses.single().killed)
        assertEquals(200L, finished.lifetimeLimitMillis)
    }

    @Test
    fun `task finishing before the limit is untouched`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher, maxLifetimeMillis = 60_000)
        val task = registry.start(context(command = "true"))
        launcher.startedProcesses.single().finish(0)

        assertEquals(WorkspaceTaskStatus.EXITED, awaitFinished(registry, task.id).status)
        assertFalse("正常结束的任务不该被看门狗杀", launcher.startedProcesses.single().killed)
    }

    @Test
    fun `zero lifetime means unlimited and reports no remaining time`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher, maxLifetimeMillis = 0)

        val task = registry.start(context(command = "sleep 100000"))

        assertEquals(0L, task.lifetimeLimitMillis)
        assertNull("不限制时限时不该报剩余时间", task.remainingMillis(System.currentTimeMillis()))
        assertTrue(task.isRunning)
    }

    @Test
    fun `remaining time counts down for a limited task`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher, maxLifetimeMillis = 60_000)

        val task = registry.start(context(command = "sleep 100000"))
        val remaining = task.remainingMillis(task.startedAtMillis + 10_000)

        assertEquals(50_000L, remaining)
    }

    // ---------- 归属（本轮被打断时只收这一轮起的任务） ----------

    @Test
    fun `kill by owner only stops the tasks that owner started`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val thisTurn = registry.start(context(command = "make"), owner = ExecutionScope.parse("turn-1"))
        val earlierTurn = registry.start(context(command = "sleep 1000"), owner = ExecutionScope.parse("turn-0"))
        assertEquals("turn-1", thisTurn.owner)
        assertEquals("turn-0", earlierTurn.owner)
        val unowned = registry.start(context(command = "tail -f log"))

        assertEquals(1, registry.killByOwner("turn-1"))

        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, thisTurn.id).status)
        // 更早轮次起的任务必须活着：它已经写进对话，模型可能还在轮询，正是后台任务的意义
        assertEquals(WorkspaceTaskStatus.RUNNING, registry.snapshot(earlierTurn.id)!!.status)
        assertEquals(WorkspaceTaskStatus.RUNNING, registry.snapshot(unowned.id)!!.status)
    }

    @Test
    fun `kill by owner is idempotent and ignores finished or blank owners`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val task = registry.start(context(command = "make"), owner = ExecutionScope.parse("turn-1"))

        assertEquals(1, registry.killByOwner("turn-1"))
        awaitFinished(registry, task.id)
        // 收尾路径可能被调用两次（多入口取消），第二次必须安静返回 0
        assertEquals(0, registry.killByOwner("turn-1"))
        assertEquals(0, registry.killByOwner("turn-unknown"))
        // 空 owner 绝不能当成「无归属的那一批」一起杀
        val unowned = registry.start(context(command = "tail -f log"))
        assertEquals(0, registry.killByOwner(""))
        assertEquals(WorkspaceTaskStatus.RUNNING, registry.snapshot(unowned.id)!!.status)
    }

    @Test
    fun `kill by scope cascades to child scope but not siblings`() {
        // P3：turn 取消要收掉它名下的 run 再收掉 shell；但另一轮（兄弟 scope）必须活着。
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val turn = ExecutionScope.turn("t1")
        val childRun = ExecutionScope.run("r1").let { turn.child(it.wire) }
        val sibling = ExecutionScope.turn("t2")

        val own = registry.start(context(command = "make"), owner = turn)
        val child = registry.start(context(command = "sleep 1000"), owner = childRun)
        val other = registry.start(context(command = "tail -f log"), owner = sibling)

        assertEquals(2, registry.killByScope(turn))

        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, own.id).status)
        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, child.id).status)
        assertEquals(WorkspaceTaskStatus.RUNNING, registry.snapshot(other.id)!!.status)
    }

    @Test
    fun `scope matching is not string prefix matching`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val short = registry.start(context(command = "a"), owner = ExecutionScope.parse("run:ab"))
        val long = registry.start(context(command = "b"), owner = ExecutionScope.parse("run:abc"))

        // run:abc 不能被 run:ab 误伤（旧实现若用 startsWith 就会踩这个坑）
        assertEquals(1, registry.killByScope(ExecutionScope.parse("run:ab")!!))
        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, short.id).status)
        assertEquals(WorkspaceTaskStatus.RUNNING, registry.snapshot(long.id)!!.status)
        assertEquals(1, registry.killByScope(ExecutionScope.parse("run:abc")!!))
        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, long.id).status)
    }

    @Test
    fun `orphan scan reports markers the registry no longer knows`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        registry.start(context(command = "make"))

        // 真实 marker 不在快照里：直接从启动器参数取（与注册表内部生成的一致）
        val knownMarker = launcher.lastMarker!!
        val fs = FakeProcFs(
            nodes = listOf(ProcNode(1, 0), ProcNode(100, 1), ProcNode(101, 1)),
            cmdlines = mapOf(
                100 to "sh $knownMarker",
                101 to "sh ${TASK_MARKER_PREFIX}deadbeef-12345678",
            ),
        )

        assertEquals(
            "注册表认识的任务不算孤儿，只报告已丢失的",
            listOf("${TASK_MARKER_PREFIX}deadbeef-12345678"),
            registry.findOrphanMarkers(fs),
        )
    }

    @Test
    fun `kill by owner spans workspace roots`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        // 同一个助手可能绑了多个工作空间；取消一轮生成时这一轮起的所有任务都要收
        val one = registry.start(context(command = "a", root = "ws-1"), owner = ExecutionScope.parse("turn-9"))
        val other = registry.start(context(command = "b", root = "ws-2"), owner = ExecutionScope.parse("turn-9"))

        assertEquals(2, registry.killByOwner("turn-9"))

        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, one.id).status)
        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, other.id).status)
    }

    // ---------- 生命周期结束回调（用于释放调用方为任务持有的资源） ----------

    @Test
    fun `finished callback runs exactly once after the process ends`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val count = AtomicInteger(0)
        val called = CountDownLatch(1)
        val task = registry.start(context(command = "true"), onFinished = {
            count.incrementAndGet()
            called.countDown()
        })

        launcher.startedProcesses.single().finish(exitCode = 0)

        assertTrue("回调必须在任务结束后发生", called.await(2, TimeUnit.SECONDS))
        awaitFinished(registry, task.id)
        // 给潜在的重复调用留一个窗口：多调一次就会把租约引用计数减错
        Thread.sleep(50)
        assertEquals(1, count.get())
    }

    @Test
    fun `finished callback runs when launching fails`() {
        val launcher = FakeLauncher().apply { failWith = "rootfs missing" }
        val registry = WorkspaceTaskRegistry(launcher)
        val count = AtomicInteger(0)

        val task = registry.start(context(command = "true"), onFinished = { count.incrementAndGet() })

        assertEquals(WorkspaceTaskStatus.FAILED, task.status)
        assertEquals("没有 reaper 线程的失败路径也必须释放", 1, count.get())
    }

    // ---------- 完整日志落盘 ----------

    @Test
    fun `log sink writes to both the tail and the file`() {
        val file = File(tempFolder.root, ".tasks/demo.stdout.log")
        val tail = TailBuffer(capacityChars = 16)
        val sink = TaskLogSink(tail, file)

        sink.append("first chunk ")
        sink.append("second chunk that overflows the tail")
        sink.close()

        assertTrue(sink.isEnabled)
        assertEquals(
            "first chunk second chunk that overflows the tail",
            file.readText(),
        )
        // 尾部缓冲照旧只留尾部：日志是「补回被丢弃内容」的手段，不改变上下文口径
        assertTrue(tail.snapshot().truncated)
        assertTrue(tail.snapshot().text.endsWith("the tail"))
    }

    @Test
    fun `log sink degrades to tail only when the file cannot be written`() {
        // 目标是目录 ⇒ 打不开文件：任务本身不能被影响，尾部缓冲照常工作
        val directory = File(tempFolder.root, "not-a-file").apply { mkdirs() }
        val tail = TailBuffer()
        val sink = TaskLogSink(tail, directory)

        assertFalse(sink.isEnabled)
        sink.append("still buffered")
        sink.close()

        assertEquals("still buffered", tail.snapshot().text)
    }

    @Test
    fun `log sink works without a file`() {
        val tail = TailBuffer()
        val sink = TaskLogSink(tail, null)

        assertFalse(sink.isEnabled)
        sink.append("no file here")
        sink.close()

        assertEquals("no file here", tail.snapshot().text)
    }

    @Test
    fun `old task logs are pruned and fresh ones are kept`() {
        val dir = taskLogDir(tempFolder.root).apply { mkdirs() }
        val old = File(dir, "old.stdout.log").apply { writeText("old") }
        val fresh = File(dir, "fresh.stdout.log").apply { writeText("fresh") }
        val nowMillis = 1_000_000_000L
        old.setLastModified(nowMillis - 48 * 60 * 60 * 1000L)
        fresh.setLastModified(nowMillis - 60 * 1000L)

        val removed = pruneTaskLogs(tempFolder.root, DEFAULT_TASK_LOG_RETENTION_MS, nowMillis)

        assertEquals(1, removed)
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }

    @Test
    fun `log file paths are derived from the task id`() {
        val logs = taskLogsFor(tempFolder.root, "abc123")

        assertEquals(File(taskLogDir(tempFolder.root), "abc123.stdout.log"), logs.stdout)
        assertEquals(File(taskLogDir(tempFolder.root), "abc123.stderr.log"), logs.stderr)
    }

    private val noticeTarget = WorkspaceTaskNoticeTarget("conversation", "assistant", "workspace", "anchor", "turn:root", true)

    @Test fun `handoff activates dormant completion notices only for the original task scope`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher)
        val owner = ExecutionScope.turn("old")
        val finished = CountDownLatch(1)
        val first = registry.start(context("echo old"), owner = owner,
            noticeTarget = noticeTarget.copy(deliveryEnabled = false), onFinished = { finished.countDown() })
        val other = registry.start(context("echo other"), owner = ExecutionScope.turn("new"),
            noticeTarget = noticeTarget.copy(deliveryEnabled = false))
        assertTrue(registry.pendingTerminals.value.isEmpty())
        assertEquals(listOf(first.id), registry.retainNoticesByScope(owner).map { it.id })
        launcher.startedProcesses[0].finish(0)
        assertTrue(finished.await(2, TimeUnit.SECONDS))
        val event = registry.pendingTerminals.value.single()
        assertEquals(first.noticeEventId, event.id)
        assertFalse(event.target.allowWake)
        assertTrue(event.target.deliveryEnabled)
        assertTrue(registry.snapshot(other.id)!!.isRunning)
        registry.kill(other.id)
    }

    @Test fun `handoff retains an already finished dormant result without restarting the command`() {
        val launcher = FakeLauncher().apply { failWith = "cannot launch" }
        val registry = WorkspaceTaskRegistry(launcher)
        val owner = ExecutionScope.turn("old")
        val task = registry.start(context("fail"), owner = owner,
            noticeTarget = noticeTarget.copy(deliveryEnabled = false))
        assertTrue(registry.pendingTerminals.value.isEmpty())
        registry.retainNoticesByScope(owner)
        assertEquals(task.noticeEventId, registry.pendingTerminals.value.single().id)
        assertEquals(WorkspaceTaskStatus.FAILED, registry.pendingTerminals.value.single().task.status)
    }

    @Test fun `failed launch is retained until durable acknowledgement even with zero finished capacity`() {
        val launcher = FakeLauncher().apply { failWith = "could not launch" }
        val registry = WorkspaceTaskRegistry(launcher, maxFinished = 0)
        val task = registry.start(context("fail"), noticeTarget = noticeTarget)
        val event = registry.pendingTerminals.value.single()
        assertEquals(task.noticeEventId, event.id)
        assertEquals(WorkspaceTaskStatus.FAILED, event.task.status)
        assertEquals("could not launch", event.task.stderr)
        assertNotNull(registry.snapshot(task.id))
        registry.acknowledgeTerminal(event.id)
        registry.acknowledgeTerminal(event.id)
        assertTrue(registry.pendingTerminals.value.isEmpty())
        assertNull(registry.snapshot(task.id))
        assertTrue(registry.snapshotFlow.value.isEmpty())
    }

    @Test fun `fast completions are not conflated or evicted before acknowledgement`() {
        val launcher = FakeLauncher()
        val registry = WorkspaceTaskRegistry(launcher, maxFinished = 0)
        repeat(25) {
            val finished = CountDownLatch(1)
            registry.start(context("echo result"), noticeTarget = noticeTarget, onFinished = { finished.countDown() })
            launcher.startedProcesses.last().finish(it)
            assertTrue(finished.await(2, TimeUnit.SECONDS))
        }
        assertEquals(25, registry.pendingTerminals.value.size)
        assertEquals((0..24).toList(), registry.pendingTerminals.value.map { it.task.exitCode })
        assertEquals(25, registry.list().size)
        val ids = registry.pendingTerminals.value.map { it.id }
        assertEquals(25, ids.toSet().size)
        ids.forEach(registry::acknowledgeTerminal)
        assertTrue(registry.list().isEmpty())
    }

    @Test fun `short task id reuse does not reuse completion event identity`() {
        val launcher = FakeLauncher().apply { failWith = "failed" }
        val registry = WorkspaceTaskRegistry(launcher, maxFinished = 0, newId = { "reused" })
        val first = registry.start(context("one"), noticeTarget = noticeTarget)
        registry.acknowledgeTerminal(registry.pendingTerminals.value.single().id)
        val second = registry.start(context("two"), noticeTarget = noticeTarget)
        assertEquals(first.id, second.id)
        assertTrue(first.noticeEventId != second.noticeEventId)
    }

    @Test fun `unacknowledged outbox applies backpressure before launching more processes`() {
        val launcher = FakeLauncher().apply { failWith = "failed" }
        val registry = WorkspaceTaskRegistry(launcher, maxFinished = 0)
        repeat(128) { registry.start(context("fail"), noticeTarget = noticeTarget) }
        try {
            registry.start(context("overflow"), noticeTarget = noticeTarget)
            fail("should reject an overflowing inbox")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("inbox is full"))
        }
        registry.start(context("dormant destination"), noticeTarget = noticeTarget.copy(deliveryEnabled = false))
        assertEquals(128, registry.pendingTerminals.value.size)
        registry.acknowledgeTerminal(registry.pendingTerminals.value.first().id)
        registry.start(context("has capacity"), noticeTarget = noticeTarget)
        assertEquals(128, registry.pendingTerminals.value.size)
    }

    // ---------- helpers ----------

    private fun context(command: String, root: String = "demo") = WorkspaceShellContext(
        root = root,
        command = command,
        cwd = "",
        filesDir = tempFolder.root,
        linuxDir = tempFolder.root,
        tempDir = tempFolder.root,
        workingDir = tempFolder.root,
        timeoutMillis = 0L,
    )

    /** 回收线程是异步的：轮询到终态（或超时失败）为止。 */
    private fun awaitFinished(
        registry: WorkspaceTaskRegistry,
        id: String,
        timeoutMillis: Long = 2_000,
    ): WorkspaceTaskSnapshot {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val snapshot = registry.snapshot(id)
            if (snapshot != null && !snapshot.isRunning) return snapshot
            Thread.sleep(10)
        }
        fail("task $id did not reach a terminal status within ${timeoutMillis}ms")
        error("unreachable")
    }

    private class FakeProcess : WorkspaceBackgroundHandle {
        private val done = CountDownLatch(1)

        @Volatile
        var killed: Boolean = false
            private set

        @Volatile
        private var exitCode: Int = 0

        val awaitCalled = CountDownLatch(1)

        fun finish(exitCode: Int) {
            this.exitCode = exitCode
            done.countDown()
        }

        override fun kill() {
            killed = true
            exitCode = 137
            done.countDown()
        }

        override fun awaitExit(timeoutMillis: Long): Int? {
            awaitCalled.countDown()
            // 真实现是 Process.waitFor(timeout)：超时返回 null，这里同语义（时限看门狗依赖它）
            return if (done.await(timeoutMillis, TimeUnit.MILLISECONDS)) exitCode else null
        }
    }

    @Test
    fun `launcherOverride runs external tasks without touching local logs and supports scope kill`() {
        val defaultLauncher = FakeLauncher()
        val externalLauncher = FakeLauncher().apply {
            enqueue(stdout = "remote stdout line", stderr = "remote stderr line")
        }
        val registry = WorkspaceTaskRegistry(defaultLauncher)
        val nonExistentDir = File(System.getProperty("java.io.tmpdir"), "ssh-no-local-dir-${System.nanoTime()}")
        val ctx = WorkspaceShellContext(
            root = "ssh-root",
            command = "make build",
            cwd = "sub",
            filesDir = nonExistentDir,
            linuxDir = nonExistentDir,
            tempDir = nonExistentDir,
            workingDir = nonExistentDir,
            timeoutMillis = 0L,
            stdin = null,
        )
        val turn = ExecutionScope.turn("ssh-turn-1")

        val started = registry.start(
            context = ctx,
            owner = turn,
            launcherOverride = externalLauncher,
            writeLocalLogs = false,
        )

        assertTrue("default launcher must not be called", defaultLauncher.startedProcesses.isEmpty())
        assertEquals(1, externalLauncher.startedProcesses.size)
        assertEquals("remote stdout line", started.stdout)
        assertEquals("remote stderr line", started.stderr)
        assertNull(started.stdoutLogPath)
        assertNull(started.stderrLogPath)
        assertFalse("writeLocalLogs=false must not create local filesDir", nonExistentDir.exists())
        assertEquals(1, registry.list("ssh-root").size)

        assertEquals(1, registry.killByScope(turn))
        assertEquals(WorkspaceTaskStatus.KILLED, awaitFinished(registry, started.id).status)
    }

    /** 假 `/proc`：只提供孤儿扫描需要的 pid/ppid/cmdline。 */
    private class FakeProcFs(
        private val nodes: List<ProcNode>,
        private val cmdlines: Map<Int, String>,
    ) : ProcFs {
        override fun nodes(): List<ProcNode> = nodes
        override fun cmdline(pid: Int): String? = cmdlines[pid]
        override fun kill(pid: Int): Boolean = false
    }

    private class FakeLauncher : WorkspaceTaskLauncher {        val startedProcesses = mutableListOf<FakeProcess>()

        var failWith: String? = null
        var throwOnLaunch: Exception? = null

        private val pending = ArrayDeque<Pair<String, String>>()

        fun enqueue(stdout: String, stderr: String) {
            pending.addLast(stdout to stderr)
        }

        var lastLogs: WorkspaceTaskLogs? = null
        var lastMarker: String? = null

        override fun launch(
            context: WorkspaceShellContext,
            marker: String,
            logs: WorkspaceTaskLogs,
            stdout: TailBuffer,
            stderr: TailBuffer,
        ): WorkspaceBackgroundHandle? {
            lastLogs = logs
            lastMarker = marker
            throwOnLaunch?.let { throw it }
            failWith?.let {
                stderr.append(it)
                return null
            }
            val (out, err) = if (pending.isEmpty()) "" to "" else pending.removeFirst()
            stdout.append(out)
            stderr.append(err)
            return FakeProcess().also { startedProcesses += it }
        }
    }
}
