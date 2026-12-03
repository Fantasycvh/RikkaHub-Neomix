package app.androidrik.rikkahub.service

import android.app.Service
import android.content.*
import android.os.*
import android.system.Os
import android.system.OsConstants
import app.androidrik.rikkahub.data.ai.tools.*
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One bindIsolatedService instance per command. Never fall back to the application's UID. */
class GroupShellService : Service() {
    private var started = false
    private var worker: Thread? = null
    private val handler: Handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            checkIsolated()
            if (msg.what == CANCEL) { terminate(); return }
            if (msg.what != RUN || started) return
            started = true
            val reply = msg.replyTo ?: return
            reply.binder.linkToDeath({ terminate() }, 0)
            val data = msg.data
            worker = thread(name = "GroupShell") {
                val result = runCatching { runCommand(data) }.getOrElse { Bundle().apply { putString("error", it.message ?: "Shell 执行失败") } }
                // kill(-1) excludes this service, but includes reparented/setsid descendants with this unique UID.
                killChildren()
                runCatching { reply.send(Message.obtain().apply { what = RESULT; this.data = result }) }
                handler.postDelayed({ terminate() }, 1000)
            }
        }
    }
    override fun onBind(intent: Intent?): IBinder { checkIsolated(); return Messenger(handler).binder }
    override fun onDestroy() { terminate(); super.onDestroy() }

    private fun checkIsolated() { check(android.os.Process.myUid() % 100000 in 99000..99999) { "Shell requires an isolated UID" } }
    private fun killChildren() { checkIsolated(); repeat(3) { runCatching { Os.kill(-1, OsConstants.SIGKILL) } } }
    private fun terminate() {
        checkIsolated(); worker?.interrupt(); killChildren(); android.os.Process.killProcess(android.os.Process.myPid())
    }

    private fun runCommand(data: Bundle): Bundle {
        val command = requireNotNull(data.getString("command"))
        val stdin = data.getString("stdin").orEmpty()
        val seconds = data.getInt("seconds")
        require(command.isNotBlank() && command.toByteArray().size <= 8192 && '\u0000' !in command)
        require(stdin.toByteArray().size <= 256 * 1024 && seconds in 1..60)
        // Limits are lowered in the child shell, never in the ART service process.
        // Android mksh uses -p for RLIMIT_NPROC (-u is a Bash option).
        val bootstrap = "ulimit -t 10 && ulimit -f 256 && ulimit -n 64 && ulimit -p 64 && ulimit -d 262144 && exec /system/bin/sh -c \"\$1\""
        val process = ProcessBuilder("/system/bin/sh", "-c", bootstrap, "group-shell", command).directory(File("/")).apply {
            environment().clear(); environment().putAll(mapOf("PATH" to "/system/bin", "HOME" to "/", "TMPDIR" to "/nonexistent", "LANG" to "C.UTF-8"))
        }.start()
        val stdout = Collector(process.inputStream, 64 * 1024)
        val stderr = Collector(process.errorStream, 16 * 1024)
        val readers = listOf(thread(name = "GroupShell-out", block = stdout::read), thread(name = "GroupShell-err", block = stderr::read))
        val writer = thread(name = "GroupShell-in") { runCatching { process.outputStream.use { it.write(stdin.toByteArray(Charsets.UTF_8)) } } }
        val timeout: Boolean
        try { timeout = !process.waitFor(seconds.toLong(), TimeUnit.SECONDS) }
        finally { killChildren(); runCatching { process.outputStream.close() } }
        // Descendants holding the pipes cannot survive cleanup; no unbounded drain after shell exit.
        (readers + writer).forEach { it.join(1500) }
        check(readers.none { it.isAlive }) { "Shell 输出未能关闭" }
        val out = stdout.bytes(); val err = stderr.bytes()
        fun valid(bytes: ByteArray) = runCatching { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)) }.isSuccess
        return Bundle().apply {
            putInt("exit", if (timeout) -1 else process.exitValue()); putString("stdout", out.toString(Charsets.UTF_8)); putString("stderr", err.toString(Charsets.UTF_8))
            putBoolean("timeout", timeout); putBoolean("truncated", stdout.truncated || stderr.truncated)
            putBoolean("utf8", valid(out) && valid(err)); putInt("uid", android.os.Process.myUid())
        }
    }
    private class Collector(private val input: InputStream, private val limit: Int) {
        private val output = ByteArrayOutputStream()
        var truncated = false; private set
        fun read() { runCatching { input.use { stream ->
            val buffer = ByteArray(4096)
            while (true) { val n = stream.read(buffer); if (n < 0) break
                val accepted = minOf(n, limit - output.size()); output.write(buffer, 0, accepted); if (accepted < n) truncated = true
            }
        } }.onFailure { truncated = true } }
        fun bytes(): ByteArray = output.toByteArray()
    }
    internal companion object { const val RUN = 1; const val CANCEL = 2; const val RESULT = 3 }
}

/** Cancellation requests descendant cleanup and drops this invocation's isolated binding. */
internal class GroupShellClient(private val context: Context) {
    suspend fun execute(request: GroupShellRequest): GroupShellResult {
        check(Build.VERSION.SDK_INT >= 29) { "隔离群 Shell 需要 Android 10 或更高版本" }
        val response = CompletableDeferred<Bundle>()
        var remote: Messenger? = null
        val receiver = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) { if (msg.what == GroupShellService.RESULT) response.complete(msg.data) }
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                runCatching {
                    remote = Messenger(binder)
                    remote.send(Message.obtain().apply { what = GroupShellService.RUN; replyTo = receiver; data = Bundle().apply {
                        putString("command", request.command); putString("stdin", request.stdin); putInt("seconds", request.timeoutSeconds)
                    } })
                }.onFailure { response.completeExceptionally(it) }
            }
            override fun onServiceDisconnected(name: ComponentName) { response.completeExceptionally(IllegalStateException("隔离 Shell 进程已退出，未写回输出")) }
            override fun onBindingDied(name: ComponentName) { response.completeExceptionally(IllegalStateException("隔离 Shell 连接已失效")) }
            override fun onNullBinding(name: ComponentName) { response.completeExceptionally(IllegalStateException("隔离 Shell 无法启动")) }
        }
        var bound = false
        try {
            withContext(Dispatchers.Main.immediate) {
                bound = context.bindIsolatedService(Intent(context, GroupShellService::class.java), Context.BIND_AUTO_CREATE,
                    "group_${java.util.UUID.randomUUID().toString().replace("-", "")}", context.mainExecutor, connection)
                check(bound) { "无法绑定隔离 Shell" }
            }
            val result = withTimeout((request.timeoutSeconds + 15).toLong() * 1000) { response.await() }
            result.getString("error")?.let { error(it) }
            check(result.getInt("uid") % 100000 in 99000..99999)
            return GroupShellResult(result.getInt("exit"), result.getString("stdout").orEmpty(), result.getString("stderr").orEmpty(),
                result.getBoolean("truncated"), result.getBoolean("timeout"), result.getBoolean("utf8"))
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                runCatching { remote?.send(Message.obtain().apply { what = GroupShellService.CANCEL }) }
                if (bound) context.unbindService(connection)
            }
        }
    }
}
