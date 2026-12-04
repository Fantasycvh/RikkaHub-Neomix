package app.androidrik.rikkahub.service

import android.content.Context
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptSandbox
import app.androidrik.rikkahub.data.ai.tools.GroupShellResult
import app.androidrik.rikkahub.data.files.GroupLinuxImageStore
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class GroupLinuxRequest(val image: String, val command: String, val stdin: String, val timeoutSeconds: Int)
internal typealias GroupLinuxExecutor = suspend (GroupLinuxRequest) -> GroupShellResult

@Serializable
private data class LinuxReply(val id: String, val exitCode: Int, val stdoutBase64: String, val stderrBase64: String,
    val truncated: Boolean, val timedOut: Boolean)

/** Stable SDK permits one sandbox connection per app: lease it exclusively and destroy it per invocation. */
class GroupLinuxRuntime(private val context: Context, private val images: GroupLinuxImageStore) {
    private val execution = Mutex()

    fun available(): Boolean = runCatching { JavaScriptSandbox.isSupported() }.getOrDefault(false)

    suspend fun execute(request: GroupLinuxRequest): GroupShellResult = execution.withLock {
        require(available()) { "当前系统 WebView 不支持独立 Linux 运行器" }
        require(request.command.isNotBlank() && request.command.toByteArray().size <= 8192 && '\u0000' !in request.command)
        require(request.stdin.toByteArray().size <= 256 * 1024 && request.timeoutSeconds in 1..120)
        images.withInstalled(request.image) { image ->
            val bootDeadline = android.os.SystemClock.elapsedRealtime() + 120_000
            val sandbox = withTimeoutOrNull(15_000) { await(JavaScriptSandbox.createConnectedInstanceAsync(context)) }
                ?: error("连接 Linux 运行器超时")
            try {
                val required = listOf(JavaScriptSandbox.JS_FEATURE_PROMISE_RETURN, JavaScriptSandbox.JS_FEATURE_WASM_COMPILATION,
                    JavaScriptSandbox.JS_FEATURE_PROVIDE_CONSUME_ARRAY_BUFFER, JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)
                require(required.all(sandbox::isFeatureSupported)) { "系统 WebView 缺少 Linux 运行器所需的 WASM 功能" }
                val isolate = sandbox.createIsolate(IsolateStartupParameters().apply { setMaxHeapSizeBytes(256L * 1024 * 1024) })
                suspend fun eval(code: String): String = withTimeoutOrNull(15_000) { await(isolate.evaluateJavaScriptAsync(code)) }
                    ?: error("Linux 运行器无响应，客体已停止")
                val lines = StringBuilder()
                suspend fun nextLine(): String {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val end = lines.indexOf("\n")
                        if (end >= 0) return lines.substring(0, end).also { lines.delete(0, end + 1) }
                        val state = Json.parseToJsonElement(eval("rkPump()")).jsonObject
                        require(state["error"] is JsonNull) { "Linux 运行器异常：${state["error"]?.toString()?.take(300)}" }
                        lines.append(state.getValue("serial").jsonPrimitive.content)
                        require(lines.length <= 256 * 1024) { "Linux 协议输出过大" }
                        delay(1)
                    }
                }
                val ready = withTimeoutOrNull((bootDeadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0)) {
                    for (name in listOf("v86.wasm", "seabios.bin", "vgabios.bin", "bzimage.bin", "initrd.bin")) {
                        currentCoroutineContext().ensureActive()
                        isolate.provideNamedData(name, image.read(name))
                    }
                    isolate.provideNamedData("entropy.bin", ByteArray(1024 * 1024).also { SecureRandom().nextBytes(it) })
                    val adapter = context.assets.open("group-linux/runner.js").bufferedReader().use { it.readText() }
                    eval(adapter + "; 'adapter-ready'")
                    eval("rkLoad()")
                    eval(image.read("libv86.js").decodeToString() + "; 'library-ready'")
                    eval("rkBoot()")
                    while (nextLine() != "RKLX_READY_1") { /* bounded boot log, never a model message */ }
                    true
                } ?: false
                if (!ready) return@withInstalled GroupShellResult(-1, "", "Linux 启动超时", timedOut = true)
                val id = UUID.randomUUID().toString().replace("-", "")
                val input = buildJsonObject {
                    put("id", id); put("command", request.command); put("timeoutSeconds", request.timeoutSeconds)
                    put("stdinBase64", Base64.getEncoder().encodeToString(request.stdin.toByteArray()))
                }.toString().toByteArray()
                isolate.provideNamedData("request.json", input)
                eval("rkSend()")
                val reply = withTimeoutOrNull((request.timeoutSeconds + 5) * 1_000L) {
                    var result: LinuxReply? = null
                    while (result == null) {
                        val line = nextLine()
                        require(!line.startsWith("RKLX_ERROR_1:")) { "Linux 命令代理拒绝了请求" }
                        if (line.startsWith("RKLX_RESULT_1:")) {
                            result = Json.decodeFromString<LinuxReply>(line.removePrefix("RKLX_RESULT_1:"))
                            require(result.id == id) { "Linux 响应归属不匹配" }
                        }
                    }
                    result
                } ?: return@withInstalled GroupShellResult(-1, "", "Linux 命令超时，客体已停止", timedOut = true)
                val out = Base64.getDecoder().decode(reply.stdoutBase64)
                val err = Base64.getDecoder().decode(reply.stderrBase64)
                require(out.size <= 65536 && err.size <= 16384) { "Linux 输出超过约定上限" }
                fun valid(data: ByteArray) = runCatching {
                    Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data))
                }.isSuccess
                GroupShellResult(reply.exitCode, out.decodeToString(), err.decodeToString(), reply.truncated, reply.timedOut, valid(out) && valid(err))
            } finally {
                // Future cancellation alone is insufficient: close the actual out-of-process engine.
                withContext(NonCancellable) { sandbox.close() }
            }
        }
    }

    private suspend fun <T> await(future: ListenableFuture<T>): T = suspendCancellableCoroutine { continuation ->
        future.addListener({
            try {
                continuation.resume(future.get()) { _, value, _ ->
                    // A connection completing after timeout/cancellation must not leak the sandbox service.
                    if (value is AutoCloseable) value.close()
                }
            } catch (error: Exception) { continuation.resumeWithException(error.cause ?: error) }
        }, Executor { it.run() })
    }
}
