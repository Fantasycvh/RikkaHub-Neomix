package app.androidrik.rikkahub.utils

import android.content.Context
import android.os.Build
import android.util.Log
import app.androidrik.common.android.LogEntry
import app.androidrik.common.android.Logging
import androidx.core.content.edit
import app.androidrik.common.android.sanitizeSensitiveText
import app.androidrik.rikkahub.BuildConfig
import app.androidrik.rikkahub.data.files.FileFolders
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "CrashHandler"
private const val PREFS_NAME = "crash_handler"
private const val KEY_CRASHED = "crashed"
private const val KEY_STACKTRACE = "stacktrace"
private const val MAX_STACKTRACE_LENGTH = 8000

/**
 * 崩溃文件保留数量：日志目录里的 crash-*.txt 超过则删最旧。
 * 本地留存最近几次崩溃，替代 Crashlytics 移除后的云端聚合。
 */
private const val MAX_CRASH_FILES = 5

internal data class CrashEnvironment(
    val brand: String,
    val model: String,
    val device: String,
    val androidRelease: String,
    val sdkInt: Int,
    val abis: List<String>,
    val packageName: String,
    val versionName: String,
    val versionCode: String,
) {
    companion object {
        fun current(context: Context? = null): CrashEnvironment = CrashEnvironment(
            brand = Build.BRAND.orEmpty().trim().ifBlank { "unknown" },
            model = Build.MODEL.orEmpty().trim().ifBlank { "unknown" },
            device = Build.DEVICE.orEmpty().trim().ifBlank { "unknown" },
            androidRelease = Build.VERSION.RELEASE.orEmpty().trim().ifBlank { "unknown" },
            sdkInt = Build.VERSION.SDK_INT,
            abis = Build.SUPPORTED_ABIS?.mapNotNull { it?.trim()?.takeIf { abi -> abi.isNotEmpty() } }.orEmpty(),
            packageName = context?.packageName?.takeIf { it.isNotBlank() } ?: BuildConfig.APPLICATION_ID,
            versionName = BuildConfig.VERSION_NAME.ifBlank { "unknown" },
            versionCode = BuildConfig.VERSION_CODE.ifBlank { "unknown" },
        )
    }
}

object CrashHandler {
    fun install(context: Context) {
        val appContext = context.applicationContext
        // 与 Logging.initLogDirectory 同目录（logs/），崩溃报告和诊断日志放一起
        val crashDir = File(appContext.filesDir, FileFolders.LOGS)
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e(TAG, "Uncaught exception on thread ${thread.name}", throwable)
            markCrashed(appContext, thread, throwable)
            writeCrashFile(crashDir, thread, throwable, CrashEnvironment.current(appContext))
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }

    fun hasCrashed(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CRASHED, false)
    }

    fun getStackTrace(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_STACKTRACE, null)
    }

    fun clearCrashed(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { remove(KEY_CRASHED).remove(KEY_STACKTRACE) }
    }

    private fun markCrashed(context: Context, thread: Thread, throwable: Throwable) {
        val stackTrace = buildString {
            appendLine("Thread: ${thread.name}")
            appendLine(throwable.stackTraceToString())
        }.take(MAX_STACKTRACE_LENGTH)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit(commit = true) {
                putBoolean(KEY_CRASHED, true)
                putString(KEY_STACKTRACE, stackTrace)
            } // commit() 同步写入，确保崩溃前写完
    }

    /**
     * 完整堆栈落盘（脱敏后）+ **当次内存日志分节**（MineChat 二轮批次 5d）：
     * 崩溃时刻的 [Logging] 内存 ring（≤100 条）追加进同一文件——崩溃前的行为轨迹
     * 只有这一次机会带出来，logcat 重启后就没了。uncaught handler 内零外部依赖约束保持：
     * [Logging] 是 common 的内存 ring 读取，无 IO 无锁等待；整体 runCatching 兜底。
     * prefs 里的单条记录是截断版，SafeModeActivity 用它做兜底展示。internal 供单测（本区零测试首建）。
     */
    internal fun writeCrashFile(
        dir: File,
        thread: Thread,
        throwable: Throwable,
        environment: CrashEnvironment = CrashEnvironment.current(),
    ) {
        runCatching {
            dir.mkdirs()
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            val fileName = "crash-" + time.replace(" ", "_").replace(":", "-") + ".txt"
            File(dir, fileName).writeText(
                buildString {
                    appendLine("===== crash @ $time | thread: ${thread.name} =====")
                    appendLine("===== environment =====")
                    appendLine("Device: ${environment.brand} ${environment.model} (${environment.device})")
                    appendLine("Android: ${environment.androidRelease} (API ${environment.sdkInt})")
                    appendLine("ABI: ${environment.abis.joinToString(", ").ifBlank { "unknown" }}")
                    appendLine("Package: ${environment.packageName}")
                    appendLine("Version: ${environment.versionName} (${environment.versionCode})")
                    appendLine(sanitizeSensitiveText(throwable.stackTraceToString()))
                    appendLine()
                    appendLine("===== recent logs =====")
                    appendLine(formatRecentLogsForCrash())
                }
            )
            pruneOldCrashFiles(dir)
        }
    }

    /** 内存 ring 的极简文本投影；RequestLog 只记方法+URL+状态码（完整请求日志另有落盘页）。 */
    private fun formatRecentLogsForCrash(): String =
        Logging.getRecentLogs().joinToString("\n") { entry ->
            val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(entry.timestamp))
            when (entry) {
                is LogEntry.TextLog -> "$time ${entry.tag}: ${entry.message.take(2000)}"
                is LogEntry.RequestLog ->
                    "$time ${entry.tag}: ${entry.method} ${entry.url} -> ${entry.responseCode ?: "?"}"
                is LogEntry.SseTraceLog ->
                    "$time ${entry.tag}: ${entry.method} ${entry.url} ${entry.endReason} " +
                        "(${entry.events.size} events)"
            }
        }.ifBlank { "(no recent logs)" }

    private fun pruneOldCrashFiles(dir: File) {
        val files = dir.listFiles { f -> f.name.startsWith("crash-") && f.name.endsWith(".txt") } ?: return
        files.sortedByDescending { it.name }
            .drop(MAX_CRASH_FILES)
            .forEach { it.delete() }
    }
}
