package app.androidrik.workspace

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.Writer
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 工作空间**后台任务**：让长命令（构建、下载、训练脚本）不再阻塞一轮对话。
 *
 * 出处：`docs/research/peer-apps-benchmark.md` 的 `workspace_run_background` /
 * `workspace_task_status` / `workspace_kill_task` 三件套 + `TailBuffer`，以及
 * `docs/planning/roadmap.md` 工作空间条目 ④「长任务不阻塞对话」。
 *
 * 设计要点（与同步 `workspace_shell` 的差别）：
 *
 * 1. **输出不进上下文**：同步 shell 把 stdout 直接回填给模型，长命令的输出会挤爆窗口；
 *    后台任务只把输出写进**尾部环形缓冲**（[TailBuffer]），模型按需轮询最后若干字符。
 * 2. **无超时**：后台任务的定义就是「比一轮对话活得更久」，超时参数对它没有意义；
 *    失控任务由**并发上限**（[WorkspaceTaskRegistry]）+ `workspace_kill_task` 约束。
 * 3. **内存态、进程内**：任务表不持久化，应用进程结束即全部消失（子进程随之被杀）。
 *    v1 明确不做「进程重启后接管旧任务」——那需要脱离应用进程的常驻服务，收益不足。
 * 4. **可测**：本文件除了 [ProotBackgroundLauncher] 全是纯逻辑/接口，可上 JVM 单测
 *    （`WorkspaceTaskRegistryTest`）；真实进程启动被隔离在 [WorkspaceTaskLauncher] 接口之后。
 */

/** 单个流尾部保留的默认字符数。8K 字符 ≈ 2K token，够看清编译/下载的结尾。 */
const val DEFAULT_TASK_TAIL_CHARS = 8 * 1024

/** 同时运行的后台任务数上限。 */
const val DEFAULT_MAX_CONCURRENT_TASKS = 4

/** 已结束任务在内存中保留的条数上限（超出时淘汰最旧的已结束任务）。 */
const val DEFAULT_MAX_FINISHED_TASKS = 20

/**
 * 后台任务的默认最长存活时长（30 分钟）。
 *
 * **必须有上限**：后台任务刻意没有命令级超时（那是它存在的理由），于是「模型起了 4 个长命令后本轮
 * 结束」会让手机一直跑下去。并发上限只管数量、不管时长，两者互补。[WorkspaceTaskRegistry] 在
 * 到点时按同一条终止路径杀整棵树并把状态记为 [WorkspaceTaskStatus.TIMED_OUT]。
 * `<= 0` 表示不限制（仅测试/特殊配置用）。
 */
const val DEFAULT_MAX_TASK_LIFETIME_MS = 30 * 60 * 1000L

/** 超时终止后额外等待回收的时间（收尸用；进程已收到 SIGKILL，通常毫秒级返回）。 */
private const val TIMED_OUT_REAP_GRACE_MS = 5_000L

/** 不设时长上限时的等待分片（只用一次极长等待怕平台实现把毫秒换算成纳秒溢出）。 */
private const val UNLIMITED_WAIT_SLICE_MS = 60 * 60 * 1000L

/** 任务日志的保留时长：按修改时间淘汰更旧的文件（任务表重启即丢，日志不该无限堆积）。 */
const val DEFAULT_TASK_LOG_RETENTION_MS = 24 * 60 * 60 * 1000L

/** 孤儿扫描用的标记匹配（[TASK_MARKER_PREFIX] + 任务 id/随机后缀，in `/proc/<pid>/cmdline`）。 */
private val TASK_MARKER_REGEX = Regex(Regex.escape(TASK_MARKER_PREFIX) + "[0-9A-Za-z_-]+")

/** 尾部缓冲快照。 */
data class TailSnapshot(
    /** 保留的尾部文本（最多 [capacity] 字符）。 */
    val text: String,
    /** 累计写入的字符总数（含被丢弃的部分），用于判断输出规模。 */
    val totalChars: Long,
    /** 是否发生过丢弃（前面还有更多输出）。 */
    val truncated: Boolean,
    val capacity: Int,
)

/**
 * 尾部环形缓冲：只保留**最近** [capacityChars] 个字符，同时记住累计规模与是否截断。
 *
 * 用尾部而非头部，是因为「构建失败原因」「下载进度结尾」都在输出的最后；而同步 shell 的
 * `StreamCollector` 保留的是头部（那里适合一次性命令，不适合长任务）。
 *
 * 线程安全：读（[snapshot]）写（[append]）会从采集线程/调用线程并发发生，故全部同步。
 */
class TailBuffer(val capacityChars: Int = DEFAULT_TASK_TAIL_CHARS) {
    init {
        require(capacityChars > 0) { "capacityChars must be positive: $capacityChars" }
    }

    private val builder = StringBuilder()
    private var total = 0L
    private var dropped = false

    fun append(text: CharSequence) {
        if (text.isEmpty()) return
        synchronized(builder) {
            total += text.length
            if (text.length >= capacityChars) {
                // 单批就超过容量：只留这批的尾部，之前的内容全部丢弃
                builder.setLength(0)
                builder.append(text, text.length - capacityChars, text.length)
                dropped = true
                return
            }
            val overflow = builder.length + text.length - capacityChars
            if (overflow > 0) {
                builder.delete(0, overflow)
                dropped = true
            }
            builder.append(text)
        }
    }

    fun snapshot(): TailSnapshot = synchronized(builder) {
        TailSnapshot(
            text = builder.toString(),
            totalChars = total,
            truncated = dropped,
            capacity = capacityChars,
        )
    }
}

/**
 * 把 [stream] 的文本泵入 [sink]，直到 EOF。
 *
 * 流在进程被强杀时会抛出 `IOException`（`InterruptedIOException` 等），此时保留已读内容即可；
 * 异常不能逃逸，否则线程默认异常处理会崩掉应用（与 `StreamCollector` 同因）。
 */
fun pumpText(
    stream: InputStream,
    sink: TailBuffer,
    charset: Charset = StandardCharsets.UTF_8,
) = pumpText(stream, charset) { sink.append(it) }

/**
 * 同上，但输出交给任意 [sink]（后台任务用它做**双写**：尾部缓冲给上下文，文件给完整日志）。
 */
fun pumpText(
    stream: InputStream,
    charset: Charset = StandardCharsets.UTF_8,
    sink: (CharSequence) -> Unit,
) {
    try {
        stream.reader(charset).use { reader ->
            val buffer = CharArray(4096)
            while (true) {
                val read = reader.read(buffer)
                if (read < 0) break
                sink(buffer.concatToString(0, read))
            }
        }
    } catch (_: IOException) {
        // 进程被强杀/超时终止导致流关闭，保留已读内容
    }
}

/** 任务日志目录（工作区文件区下）。用点前缀是为了和用户文件区分，但仍可在文件浏览器里看到。 */
const val TASK_LOG_DIR_NAME = ".tasks"

/** 一个任务的完整输出日志（宿主路径）。 */
data class WorkspaceTaskLogs(val stdout: File, val stderr: File)

fun taskLogDir(filesDir: File): File = File(filesDir, TASK_LOG_DIR_NAME)

fun taskLogsFor(filesDir: File, id: String): WorkspaceTaskLogs = WorkspaceTaskLogs(
    stdout = File(taskLogDir(filesDir), "$id.stdout.log"),
    stderr = File(taskLogDir(filesDir), "$id.stderr.log"),
)

/**
 * 删除 [retentionMillis] 之前修改过的任务日志，返回删除数量。
 *
 * 为什么需要：任务表是内存态（重启即丢），日志却在磁盘上——不清就永远堆着。日志按任务 id 命名，
 * 任务一旦重启就再也引用不到，所以按**修改时间**淘汰是最简单且不会误删正在写的新日志的做法。
 */
fun pruneTaskLogs(filesDir: File, retentionMillis: Long, nowMillis: Long): Int {
    if (retentionMillis <= 0L) return 0
    val cutoff = nowMillis - retentionMillis
    return taskLogDir(filesDir).listFiles().orEmpty().count { file ->
        file.isFile && file.lastModified() > 0L && file.lastModified() < cutoff && file.delete()
    }
}

/**
 * 双写 sink：尾部缓冲（给上下文/轮询）+ 完整日志文件（给事后回看）。
 *
 * 后台任务刻意不让输出进上下文，但**尾部 8KB 之外的内容不该凭空消失**——长编译的失败原因常在早期，
 * 模型需要时用 `workspace_read_file` 读日志文件即可。写入失败（磁盘满等）只降级为「没有日志」，
 * 不影响任务本身与尾部缓冲。
 */
class TaskLogSink(private val tail: TailBuffer, private val file: File?) {
    private val writer: Writer? = file?.let { target ->
        runCatching {
            target.parentFile?.mkdirs()
            target.bufferedWriter(StandardCharsets.UTF_8)
        }.getOrNull()
    }

    /** 日志是否真的落盘（写不进去时为 false，调用方据此决定要不要把路径告诉模型）。 */
    val isEnabled: Boolean get() = writer != null

    fun append(text: CharSequence) {
        tail.append(text)
        val target = writer ?: return
        runCatching {
            target.write(text.toString())
            // 每块都 flush：任务可能跑很久，用户/模型读日志时不该只看到缓冲里的内容
            target.flush()
        }.onFailure { close() }
    }

    fun close() {
        runCatching { writer?.close() }
    }
}

/** 后台任务的运行状态。 */
enum class WorkspaceTaskStatus {
    /** 仍在运行。 */
    RUNNING,

    /** 已自行结束（[WorkspaceTaskSnapshot.exitCode] 可能为 0 也可能非 0）。 */
    EXITED,

    /** 被 `workspace_kill_task` 终止。 */
    KILLED,

    /** 超过任务时长上限被自动终止（[WorkspaceTaskSnapshot.lifetimeLimitMillis]）。 */
    TIMED_OUT,

    /** 启动失败或进程无法回收（原因见 [WorkspaceTaskSnapshot.stderr]）。 */
    FAILED,
}

/** 后台任务的可读快照（跨线程安全：一次性拷贝，不暴露内部可变状态）。 */
data class WorkspaceTaskSnapshot(
    val id: String,
    val root: String,
    val command: String,
    val cwd: String,
    val status: WorkspaceTaskStatus,
    val exitCode: Int?,
    val stdout: String,
    val stderr: String,
    val stdoutTotalChars: Long,
    val stderrTotalChars: Long,
    val outputTruncated: Boolean,
    val startedAtMillis: Long,
    val finishedAtMillis: Long?,
    /** 任务时长上限；`0` 表示不限制。 */
    val lifetimeLimitMillis: Long = 0L,
    /** 完整输出的落盘位置（**rootfs 内可见路径**，模型可用 `workspace_read_file` 读）；失败时为 null。 */
    val stdoutLogPath: String? = null,
    val stderrLogPath: String? = null,
    /** Immutable ownership snapshot for the conversation task tree. */
    val owner: String? = null,
    val noticeEventId: String? = null,
    val noticeRootScope: String? = null,
) {
    val isRunning: Boolean get() = status == WorkspaceTaskStatus.RUNNING

    /** 运行时长（毫秒）；未结束时按 [nowMillis] 计算。 */
    fun durationMillis(nowMillis: Long): Long = (finishedAtMillis ?: nowMillis) - startedAtMillis

    /** 距被自动终止还剩多少毫秒；不限制时返回 null，已结束时返回 null。 */
    fun remainingMillis(nowMillis: Long): Long? {
        if (!isRunning || lifetimeLimitMillis <= 0L) return null
        return (startedAtMillis + lifetimeLimitMillis - nowMillis).coerceAtLeast(0L)
    }
}

/** `workspace_kill_task` 的结果，便于工具层给出精确文案。 */
enum class WorkspaceKillResult {
    /** 已下发终止信号（状态随后由回收线程改写为 KILLED）。 */
    KILLED,

    /** 任务已自行结束，无需终止。 */
    ALREADY_FINISHED,

    /** 任务 id 不存在（可能是已被淘汰，或进程重启后任务表丢失）。 */
    NOT_FOUND,
}

/** 已启动的后台进程句柄；真实实现包装 `java.lang.Process`，单测用假实现。 */
interface WorkspaceBackgroundHandle {
    /** 完整 stdout 日志的**rootfs 内可见路径**（未落盘时为 null）。 */
    val stdoutLogPath: String?
        get() = null

    /** 完整 stderr 日志的 **rootfs 内可见路径**（未落盘时为 null）。 */
    val stderrLogPath: String?
        get() = null

    /** 强制终止**整棵**进程树（不是只杀直接子进程，否则孙进程会变孤儿继续跑）。 */
    fun kill()

    /**
     * 等待退出。
     *
     * @param timeoutMillis 最长等待时间；超时返回 null（进程仍在跑）
     * @return 退出码，或超时时的 null
     */
    fun awaitExit(timeoutMillis: Long): Int?
}

/**
 * 后台命令启动器。
 *
 * 实现负责：启动进程、把两个输出流泵入给定 sink（daemon 线程）、返回 kill/等待句柄。
 * 启动失败（rootfs 未安装、proot 缺失、进程创建异常）时，把原因写入 [stderr] 并返回 `null`，
 * 由注册表记成一条 [WorkspaceTaskStatus.FAILED] 任务——模型能通过 `_status` 看到原因，
 * 而不是收到一个不透明的异常。
 */
interface WorkspaceTaskLauncher {
    /**
     * @param marker 该任务的唯一进程树标记（进 argv 的 `$0` 槽位）。终止时靠它在 `/proc` 里定位
     *   整棵进程树——`Process.destroyForcibly()` 在 Android 上无效，见 [ProcessSignals] 的类注释。
     */
    fun launch(
        context: WorkspaceShellContext,
        marker: String,
        logs: WorkspaceTaskLogs,
        stdout: TailBuffer,
        stderr: TailBuffer,
    ): WorkspaceBackgroundHandle?
}

/**
 * 后台任务注册表：启动 / 查询 / 终止，并约束并发数与内存占用。
 *
 * 并发上限而不是队列：命令被排队会带来「为什么还没开始跑」的困惑，直接拒绝并让模型
 * 先处理运行中的任务更可解释（工具错误文案里会列出正在运行的任务）。
 */
class WorkspaceTaskRegistry(
    private val launcher: WorkspaceTaskLauncher,
    private val maxConcurrent: Int = DEFAULT_MAX_CONCURRENT_TASKS,
    private val maxFinished: Int = DEFAULT_MAX_FINISHED_TASKS,
    val tailChars: Int = DEFAULT_TASK_TAIL_CHARS,
    /** 任务最长存活时长；`<= 0` 表示不限制。到点按同一条终止路径杀整棵树并记 `TIMED_OUT`。 */
    val maxLifetimeMillis: Long = DEFAULT_MAX_TASK_LIFETIME_MS,
    private val logRetentionMillis: Long = DEFAULT_TASK_LOG_RETENTION_MS,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString().take(8) },
) {
    private class Entry(
        val id: String,
        val root: String,
        val command: String,
        val cwd: String,
        val startedAtMillis: Long,
        val marker: String,
        val stdout: TailBuffer,
        val stderr: TailBuffer,
        /** 启动方 scope（P3）；null = 无归属。 */
        val scope: ExecutionScope? = null,
        var noticeTarget: WorkspaceTaskNoticeTarget? = null,
        val noticeId: String = UUID.randomUUID().toString(),
    ) {
        @Volatile
        var status: WorkspaceTaskStatus = WorkspaceTaskStatus.RUNNING

        @Volatile
        var exitCode: Int? = null

        @Volatile
        var finishedAtMillis: Long? = null

        /** 是否已下发过 kill（决定回收线程把状态写成 KILLED 还是 EXITED）。 */
        @Volatile
        var killRequested: Boolean = false

        /** 是否由时长看门狗终止（优先于 killRequested：用户没动手，别记成 KILLED）。 */
        @Volatile
        var timedOut: Boolean = false

        /** 完整日志的**rootfs 内可见路径**（写盘失败时为 null）。 */
        @Volatile
        var stdoutLogPath: String? = null

        @Volatile
        var stderrLogPath: String? = null

        /** 日志文件的宿主路径，用于淘汰任务时一并删除（SSH 等无本地日志的任务为 null）。 */
        var logFiles: WorkspaceTaskLogs? = null

        @Volatile
        var handle: WorkspaceBackgroundHandle? = null
    }

    private val lock = Any()
    private val tasks = LinkedHashMap<String, Entry>()
    private val terminalOutbox = LinkedHashMap<String, WorkspaceTaskTerminal>()
    private val _pendingTerminals = MutableStateFlow<List<WorkspaceTaskTerminal>>(emptyList())
    val pendingTerminals: StateFlow<List<WorkspaceTaskTerminal>> = _pendingTerminals.asStateFlow()

    fun acknowledgeTerminal(id: String) = synchronized(lock) {
        terminalOutbox.remove(id)
        _pendingTerminals.value = terminalOutbox.values.toList()
        evictFinishedLocked()
        publishSnapshotsLocked()
    }

    private fun retainTerminalLocked(entry: Entry) {
        val target = entry.noticeTarget ?: return
        if (!target.deliveryEnabled) return
        terminalOutbox.putIfAbsent(entry.noticeId, WorkspaceTaskTerminal(entry.noticeId, target, snapshotOf(entry)))
        _pendingTerminals.value = terminalOutbox.values.toList()
    }

    private val _snapshots = MutableStateFlow<List<WorkspaceTaskSnapshot>>(emptyList())

    /** Explicit handoff activates dormant destinations; ownership and task execution stay unchanged. */
    fun retainNoticesByScope(scope: ExecutionScope): List<WorkspaceTaskSnapshot> = synchronized(lock) {
        val retained = tasks.values.filter { it.scope == scope && it.noticeTarget != null }
        retained.forEach { entry ->
            entry.noticeTarget = entry.noticeTarget!!.copy(deliveryEnabled = true, allowWake = false)
            if (entry.status != WorkspaceTaskStatus.RUNNING) retainTerminalLocked(entry)
        }
        retained.map(::snapshotOf)
    }

    /**
     * 后台任务快照流（P0，design-agent-task-runtime §4.2）：每次任务表变化发一版**不可变**列表。
     *
     * 为什么在注册表里发而不是让 UI 轮询：状态变化的真实来源只有注册表自己（启动、kill、
     * 回收线程收尾、淘汰），在这里发不会漏；轮询既有延迟也有「查的两次跨越状态变化」的
     * 不一致。集合是 [WorkspaceTaskSnapshot] 拷贝，不暴露内部可变 [Entry]。
     */
    val snapshotFlow: StateFlow<List<WorkspaceTaskSnapshot>> = _snapshots.asStateFlow()

    /**
     * 启动一个后台任务；超出并发上限时抛 [IllegalStateException]（工具层转成可见错误）。
     *
     * @param owner 启动方 scope（模型侧传「本轮生成」的令牌，P3 起是 [ExecutionScope]）。
     *   用途只有一个：本轮被打断时 [killByScope] 能把**这一轮起的任务**一起终止。为什么按
     *   scope 而不是按「工具结果里的 taskId」：任务可能在「进程已启动、结果还没回填给模型」
     *   的窗口里就被取消，那时 taskId 根本没进对话，只有启动时就记下的归属能找到它。
     * @param onFinished 任务生命周期结束（进程退出被 reaper 收尾，或启动失败被置为
     *   [WorkspaceTaskStatus.FAILED]）后**恰好调用一次**的回调；用于释放调用方为任务持有的资源
     *   （本仓：只读快照代的租约，见 [ReadOnlyMountSnapshots.prepareLeased]）。回调异常被吞掉，
     *   不能影响任务状态机。`start` 自身在登记任务之前抛错时不会调用该回调，由调用方兜底。
     */
    fun start(
        context: WorkspaceShellContext,
        owner: ExecutionScope? = null,
        onFinished: (() -> Unit)? = null,
        noticeTarget: WorkspaceTaskNoticeTarget? = null,
        launcherOverride: WorkspaceTaskLauncher? = null,
        writeLocalLogs: Boolean = true,
    ): WorkspaceTaskSnapshot {
        // 释放回调必须**恰好**调用一次：成功路径由 reaper 线程 finally 调用，启动失败路径在返回前
        // 调用（两条路径互斥，这里再用 AtomicBoolean 兜底重复/并发调用）。
        val finished = AtomicBoolean(false)
        fun notifyFinished() {
            if (finished.compareAndSet(false, true)) {
                runCatching { onFinished?.invoke() }
            }
        }
        val entry: Entry
        synchronized(lock) {
            evictFinishedLocked()
            check(noticeTarget?.deliveryEnabled != true || terminalOutbox.size < 128) {
                "Background task result inbox is full; pending results must be saved before starting more tasks."
            }
            val running = tasks.values.count { it.status == WorkspaceTaskStatus.RUNNING }
            check(running < maxConcurrent) {
                "Background task limit reached ($running running, max $maxConcurrent). " +
                    "Inspect them with workspace_task_status, then free a slot with workspace_kill_task."
            }
            // id 碰撞概率极低（8 位十六进制），撞了就重取，避免覆盖已有任务
            var id = newId()
            while (tasks.containsKey(id)) id = newId()
            entry = Entry(
                id = id,
                root = context.root,
                command = context.command,
                cwd = context.cwd,
                startedAtMillis = now(),
                marker = newTaskMarker(id),
                stdout = TailBuffer(tailChars),
                stderr = TailBuffer(tailChars),
                scope = owner,
                noticeTarget = noticeTarget,
            ).apply {
                logFiles = if (writeLocalLogs) taskLogsFor(context.filesDir, id) else null
            }
            tasks[id] = entry
            // 新任务进入任务表：立刻发一版，任务中心不用等一次轮询才看见"开始跑了"
            publishSnapshotsLocked()
        }

        // 过期日志清理放在锁外：只是目录列举 + 删除，不影响任务表；每个新任务顺带清一次即可
        if (writeLocalLogs) {
            runCatching { pruneTaskLogs(context.filesDir, logRetentionMillis, now()) }
        }

        // 启动在锁外：launch 会做进程创建/网络建连等重操作，不应占着注册表锁
        val activeLauncher = launcherOverride ?: launcher
        val launchLogs = entry.logFiles ?: taskLogsFor(context.filesDir, entry.id)
        val handle = try {
            activeLauncher.launch(context, entry.marker, launchLogs, entry.stdout, entry.stderr)
        } catch (e: Exception) {
            entry.stderr.append("启动失败: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
        if (handle == null) {
            if (entry.stderr.snapshot().text.isEmpty()) {
                entry.stderr.append("启动失败：后台任务启动器未返回句柄")
            }
            entry.status = WorkspaceTaskStatus.FAILED
            entry.finishedAtMillis = now()
            // 启动失败路径没有 reaper 线程，置终态之后必须在这里回调释放任务资源
            notifyFinished()
            synchronized(lock) { retainTerminalLocked(entry); publishSnapshotsLocked() }
            return snapshotOf(entry)
        }

        entry.handle = handle
        entry.stdoutLogPath = handle.stdoutLogPath
        entry.stderrLogPath = handle.stderrLogPath
        // 日志路径就绪：再发一版，任务卡能直接给出"完整日志在哪"
        synchronized(lock) { publishSnapshotsLocked() }
        // kill 可能在 handle 赋值前就被下发（见 kill()）：这里补一次，避免终止请求丢失
        if (entry.killRequested) handle.kill()
        startReaper(entry, handle) { notifyFinished() }
        return snapshotOf(entry)
    }

    /** 列出任务；[root] 非空时只列该工作空间的。按启动时间正序（旧任务在前）。 */
    fun list(root: String? = null): List<WorkspaceTaskSnapshot> = synchronized(lock) {
        tasks.values
            .filter { root == null || it.root == root }
            .map { snapshotOf(it) }
            .sortedBy { it.startedAtMillis }
    }

    /** 运行中的任务数。 */
    fun runningCount(root: String? = null): Int = synchronized(lock) {
        tasks.values.count { it.status == WorkspaceTaskStatus.RUNNING && (root == null || it.root == root) }
    }

    fun snapshot(id: String): WorkspaceTaskSnapshot? = synchronized(lock) {
        tasks[id]?.let { snapshotOf(it) }
    }

    /** 终止任务。[id] 不存在返回 [WorkspaceKillResult.NOT_FOUND]，已结束返回 ALREADY_FINISHED。 */
    fun kill(id: String): WorkspaceKillResult {
        val entry = synchronized(lock) { tasks[id] } ?: return WorkspaceKillResult.NOT_FOUND
        if (entry.status != WorkspaceTaskStatus.RUNNING) return WorkspaceKillResult.ALREADY_FINISHED
        entry.killRequested = true
        // handle 可能尚未赋值（launch 在注册表锁外执行）：此时终止请求由 start() 收尾下发
        entry.handle?.kill()
        // 状态**立即**置终态：信号已经发出，把「已下发终止」当作终态上报，避免调用方轮询等一个
        // 可能永远不会返回的 waitFor（真机实测的教训）。回收线程随后只补 exitCode。
        if (entry.status == WorkspaceTaskStatus.RUNNING) {
            entry.status = WorkspaceTaskStatus.KILLED
            entry.finishedAtMillis = now()
            synchronized(lock) {
                evictFinishedLocked()
                publishSnapshotsLocked()
            }
        }
        return WorkspaceKillResult.KILLED
    }

    /** 终止某工作空间下所有运行中的任务，返回终止数量（删除工作区前调用）。 */
    fun killAll(root: String? = null): Int = synchronized(lock) {
        tasks.values
            .filter { it.status == WorkspaceTaskStatus.RUNNING && (root == null || it.root == root) }
            .map { it.id }
    }.count { kill(it) == WorkspaceKillResult.KILLED }

    /**
     * 终止 [scope] 及其**所有子 scope** 启动、且仍在运行的任务，返回终止数量（P3 级联）。
     *
     * 用途：**本轮/本 run 被打断时，把它名下的后台任务一并收掉**。否则它们会在设备上继续跑
     * （吃 CPU/网络、继续写文件），直到 30 分钟时长看门狗才停——而模型已经拿不到结果、
     * 用户也不知道还有东西在跑。归属在 [start] 时记下（不是靠工具结果里的 taskId），
     * 才能覆盖「进程已启动、结果还没回填就被取消」这个窗口。
     *
     * 只按 scope 的父链判断，不按 wire 字符串前缀：`run:abc` 不能被 `run:ab` 误伤，
     * 也不能让「字符串刚好是前缀」的无关 scope 被级联。无父链的旧 scope 只匹配自身。
     */
    fun killByScope(scope: ExecutionScope): Int {
        val ids = synchronized(lock) {
            tasks.values
                .filter { it.status == WorkspaceTaskStatus.RUNNING && scope.covers(it.scope) }
                .map { it.id }
        }
        return ids.count { kill(it) == WorkspaceKillResult.KILLED }
    }

    /**
     * 按 wire 字符串终止任务（兼容入口；内部走 [killByScope]）。
     *
     * 空 owner 直接返回 0：宁可什么都不杀，也不能把「无归属」的任务当成一批误杀。
     */
    fun killByOwner(owner: String): Int {
        val scope = ExecutionScope.parse(owner) ?: return 0
        return killByScope(scope)
    }

    /**
     * 扫描 `/proc` 里带本注册表任务标记、但注册表已不认识（进程重启 / 任务表丢失）的进程（P3）。
     *
     * **只报告不擅自杀**：进程可能是用户此刻还在用的长任务，注册表丢失不等于它该终止；
     * 自动终止必须由用户开关决定（P3 先提供可见性与日志，默认不动手）。
     *
     * 必须扫全表而不是只看本进程后代：应用进程重启后，旧任务进程会被 reparent 到 init，
     * 在新进程里已经不在 `descendantsOf(self)` 里——只扫后代永远发现不了它们。
     */
    fun findOrphanMarkers(fs: ProcFs = RealProcFs): List<String> {
        val known = synchronized(lock) { tasks.values.map { it.marker }.toSet() }
        return fs.nodes().asSequence()
            .mapNotNull { fs.cmdline(it.pid) }
            .flatMap { line -> TASK_MARKER_REGEX.findAll(line) }
            .map { it.value }
            .filter { it !in known }
            .distinct()
            .toList()
    }

    private fun startReaper(entry: Entry, handle: WorkspaceBackgroundHandle, onFinished: () -> Unit) {
        Thread {
            // 释放任务资源（本仓：只读快照代租约）必须覆盖所有收尾路径：正常退出、时长看门狗、
            // kill、以及 awaitExit 抛异常——都走最外层 finally
            try {
                var code: Int? = null
                try {
                    val limit = maxLifetimeMillis
                    if (limit <= 0L) {
                        // 不限制：分片等待，避免把超大 timeout 交给平台实现（nanos 溢出风险）
                        while (code == null) code = handle.awaitExit(UNLIMITED_WAIT_SLICE_MS)
                    } else {
                        val deadline = entry.startedAtMillis + limit
                        code = handle.awaitExit((deadline - now()).coerceAtLeast(0L))
                        if (code == null) {
                            // 到点仍在跑：按同一条终止路径杀整棵树；状态记 TIMED_OUT（用户没动手）
                            entry.timedOut = true
                            handle.kill()
                            code = handle.awaitExit(TIMED_OUT_REAP_GRACE_MS)
                        }
                    }
                } catch (_: Throwable) {
                    code = null
                }
                entry.exitCode = code
                if (entry.finishedAtMillis == null) entry.finishedAtMillis = now()
                // 先写终态的赢（kill() / 看门狗 / 正常退出三选一），回收线程只补 exitCode
                if (entry.status == WorkspaceTaskStatus.RUNNING) {
                    entry.status = when {
                        entry.timedOut -> WorkspaceTaskStatus.TIMED_OUT
                        entry.killRequested -> WorkspaceTaskStatus.KILLED
                        code == null -> WorkspaceTaskStatus.FAILED
                        else -> WorkspaceTaskStatus.EXITED
                    }
                }
                // 结束即淘汰：只在 start() 里淘汰会有一段时间超限（连续完成的旧任务还留着占内存）
                synchronized(lock) {
                    retainTerminalLocked(entry)
                    evictFinishedLocked()
                    publishSnapshotsLocked()
                }
            } finally {
                // 终态与退出码写完之后才释放：调用方按终态收尾时资源已经不再需要了
                onFinished()
            }
        }.apply {
            isDaemon = true
            name = "workspace-task-reaper-${entry.id}"
            start()
        }
    }

    /** 淘汰最旧的已结束任务，保证任务表不会无限增长（运行中的任务永不淘汰）。 */
    private fun evictFinishedLocked() {
        val finished = tasks.values
            .filter { it.status != WorkspaceTaskStatus.RUNNING && it.noticeId !in terminalOutbox }
            .sortedBy { it.finishedAtMillis ?: it.startedAtMillis }
        val excess = finished.size - maxFinished
        if (excess > 0) {
            for (index in 0 until excess) {
                val evicted = tasks.remove(finished[index].id) ?: continue
                // 日志与被淘汰的任务同寿：任务表都不再引用它们了，留着只会占磁盘
                evicted.logFiles?.let { logs ->
                    runCatching {
                        logs.stdout.delete()
                        logs.stderr.delete()
                    }
                }
            }
        }
    }

    /**
     * 必须在持 [lock] 时调用：把任务表投影成不可变快照列表并推给 [snapshotFlow]。
     *
     * 不单独加锁是刻意的：所有调用点本来就在状态变更的临界区里，再嵌一层只会让
     * 「状态已改、版本已发」之间出现窗口。StateFlow 赋值不阻塞，不会把锁持有时间拉长。
     */
    private fun publishSnapshotsLocked() {
        _snapshots.value = tasks.values
            .map { snapshotOf(it) }
            .sortedBy { it.startedAtMillis }
    }

    private fun snapshotOf(entry: Entry): WorkspaceTaskSnapshot {
        val stdout = entry.stdout.snapshot()
        val stderr = entry.stderr.snapshot()
        return WorkspaceTaskSnapshot(
            id = entry.id,
            root = entry.root,
            command = entry.command,
            cwd = entry.cwd,
            status = entry.status,
            exitCode = entry.exitCode,
            stdout = stdout.text,
            stderr = stderr.text,
            stdoutTotalChars = stdout.totalChars,
            stderrTotalChars = stderr.totalChars,
            outputTruncated = stdout.truncated || stderr.truncated,
            startedAtMillis = entry.startedAtMillis,
            finishedAtMillis = entry.finishedAtMillis,
            lifetimeLimitMillis = maxLifetimeMillis.coerceAtLeast(0L),
            stdoutLogPath = entry.stdoutLogPath,
            stderrLogPath = entry.stderrLogPath,
            owner = entry.scope?.wire,
            noticeEventId = if (entry.noticeTarget != null) entry.noticeId else null,
            noticeRootScope = entry.noticeTarget?.rootScope,
        )
    }
}

/**
 * 真实实现：复用 [ProotShellRunner] 的预检与命令行构造，启动后立即返回句柄。
 *
 * 只支持 PRoot rootfs 路径——后台任务的意义在于「跑 rootfs 里的长命令」；宿主机 shell
 * （[HostShellRunner]，兼容模式）无需 rootfs，本轮不提供后台变体。
 */
class ProotBackgroundLauncher(private val runner: ProotShellRunner) : WorkspaceTaskLauncher {
    override fun launch(
        context: WorkspaceShellContext,
        marker: String,
        logs: WorkspaceTaskLogs,
        stdout: TailBuffer,
        stderr: TailBuffer,
    ): WorkspaceBackgroundHandle? {
        val started = try {
            runner.start(context, marker)
        } catch (e: Exception) {
            stderr.append("启动失败: ${e.javaClass.simpleName}: ${e.message}")
            return null
        }
        if (started is ProotStart.Failed) {
            stderr.append(started.message)
            return null
        }
        val process = (started as ProotStart.Started).process

        // 后台任务暂不接收 stdin：立即关闭管道，否则按 isatty 判断的工具会永久等输入
        try {
            process.outputStream.close()
        } catch (_: IOException) {
            // 进程已提前退出，忽略
        }

        val outSink = TaskLogSink(stdout, logs.stdout)
        val errSink = TaskLogSink(stderr, logs.stderr)
        pumpAsync(process.inputStream, outSink, "workspace-task-out")
        pumpAsync(process.errorStream, errSink, "workspace-task-err")

        // 日志路径以 **rootfs 内可见路径** 上报（模型用 workspace_read_file 读的就是这个路径）；
        // 写盘失败时给 null，让上层如实告诉模型「没有完整日志」而不是给一个不存在的路径
        val outPath = if (outSink.isEnabled) guestLogPath(logs.stdout) else null
        val errPath = if (errSink.isEnabled) guestLogPath(logs.stderr) else null

        return object : WorkspaceBackgroundHandle {
            override val stdoutLogPath: String? = outPath
            override val stderrLogPath: String? = errPath

            override fun kill() {
                // 必须按 marker 找回整棵进程树再逐个 SIGKILL：实测 destroyForcibly() 对本机 proot
                // 子进程无效，而只杀 proot 又会让 guest 的子孙变孤儿继续跑（见 ProcessSignals 类注释）
                val killed = runCatching {
                    killProcessTreeByMarker(RealProcFs, currentPid(), marker)
                }.getOrDefault(0)
                if (killed == 0) {
                    // 进程表没找到（命令已自行结束/读 /proc 失败）：退回平台常规做法
                    process.destroyForcibly()
                }
            }

            override fun awaitExit(timeoutMillis: Long): Int? =
                if (process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) process.exitValue() else null
        }
    }

    /** 工作区文件区的宿主路径 → rootfs 内的可见路径（模型/用户在 rootfs 里用的路径）。 */
    private fun guestLogPath(file: File): String =
        "${WorkspaceManager.ROOTFS_WORKSPACE_DIR}/${TASK_LOG_DIR_NAME}/${file.name}"

    private fun pumpAsync(stream: InputStream, sink: TaskLogSink, threadName: String) {
        Thread {
            try {
                pumpText(stream) { sink.append(it) }
            } finally {
                // 流到 EOF 就收尾：把日志 flush 落盘，否则最后一块可能留在缓冲里
                sink.close()
            }
        }.apply {
            // daemon：即使 proot 孙进程残留 fd 让 read() 永久阻塞，也不阻止 JVM 退出
            isDaemon = true
            name = threadName
            start()
        }
    }
}
