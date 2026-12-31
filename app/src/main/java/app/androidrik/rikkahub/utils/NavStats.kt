package app.androidrik.rikkahub.utils

import app.androidrik.rikkahub.data.files.writeFileAtomically
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors

@Serializable
data class NavStatsData(
    val startedAt: Long = System.currentTimeMillis(),
    /** 路由类名 -> 进入次数（只记类名，不记实例参数，无会话 id 等 PII） */
    val pageCounts: Map<String, Long> = emptyMap(),
    /** 相邻两页转移 "From>To" -> 次数；back（pop）同样算一次进入 */
    val transitions: Map<String, Long> = emptyMap(),
)

/**
 * 页面进入统计（P0-4 埋点，docs/design/completed/design-nav-stats.md）。
 *
 * 为什么不走 [app.androidrik.common.android.Logging]：那是排查用的环形日志（内存上限 100 条，
 * 与请求日志共享），页面事件会把请求日志挤掉；这里要的是**累计频次**，语义是计数器不是日志，
 * 故独立成 JSON 文件（filesDir/nav_stats.json），单线程后台合并写、失败静默。
 *
 * 纯本地、无上报通道；只记 `Screen::class.simpleName`（路由身份，不含 id 等实例参数）。
 */
object NavStats {
    private val json = Json
    private var file: File? = null
    private var data = NavStatsData()
    private var lastPage: String? = null
    // 文件读写按 ioLock 串行化。需要两把锁时先取 ioLock，再取状态锁 this。
    private val ioLock = Any()
    private var writePending = false
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nav-stats").apply { isDaemon = true }
    }

    /** App 启动时调用一次；文件损坏或为空按全新统计处理（丢弃重建，等价于重置）。 */
    fun init(file: File) = synchronized(ioLock) {
        synchronized(this) {
            // Activity 重建也会调用 init。先把尚未取走的快照写回原文件，再切换或重读。
            writeSnapshot()
            this.file = if (file.isAbsolute) file else file.absoluteFile
            this.data = runCatching {
                file.takeIf { it.exists() && it.length() > 0 }
                    ?.let { json.decodeFromString<NavStatsData>(it.readText()) }
            }.getOrNull() ?: NavStatsData()
            this.lastPage = null
        }
    }

    /**
     * 记录一次页面进入。同名连续调用去重（nav3 手势补投/实例重建会把同一页连投多次，
     * 呼应 RouteActivity 空栈防线注释里的重复派发问题）；跨页往返会重新计数。
     */
    fun recordPageEnter(name: String?) {
        if (name.isNullOrBlank()) return
        synchronized(this) {
            if (name == lastPage) return
            val from = lastPage
            lastPage = name
            data = data.copy(
                pageCounts = data.pageCounts + (name to (data.pageCounts[name] ?: 0L) + 1L),
                transitions = if (from == null) data.transitions else data.transitions +
                    ("$from>$name" to (data.transitions["$from>$name"] ?: 0L) + 1L),
            )
            scheduleFlushLocked()
        }
    }

    fun snapshot(): NavStatsData = synchronized(this) { data }

    fun reset() {
        synchronized(this) {
            data = NavStatsData()
            lastPage = null
            scheduleFlushLocked()
        }
    }

    /** 同步落盘（测试与需要即时持久化的场景用）。 */
    fun flush() = synchronized(ioLock) {
        writeSnapshot(force = true)
    }

    /** 在状态锁内调用。等待取快照的任务只需一个，它会取最新计数。 */
    private fun scheduleFlushLocked() {
        if (file == null || writePending) return
        writePending = true
        executor.execute {
            synchronized(ioLock) { writeSnapshot() }
        }
    }

    /** 在 ioLock 内取快照并写盘，避免旧快照晚于同步 flush 发布。 */
    private fun writeSnapshot(force: Boolean = false) {
        val (target, snapshot) = synchronized(this) {
            if (!writePending && !force) return
            // 取走快照时即允许下一次排队，后台 IO 期间的变化不能被这次写入吞掉。
            writePending = false
            (file ?: return) to data
        }
        runCatching {
            writeFileAtomically(target, json.encodeToString(snapshot))
        }
    }
}
