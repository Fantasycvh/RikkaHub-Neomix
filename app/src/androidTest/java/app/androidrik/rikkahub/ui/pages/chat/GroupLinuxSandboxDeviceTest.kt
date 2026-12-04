package app.androidrik.rikkahub.ui.pages.chat

import android.os.SystemClock
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptSandbox
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.RikkaHubApp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/** Alternate backend experiments only; none of these dependencies are in the ordinary application. */
@RunWith(AndroidJUnit4::class)
class GroupLinuxSandboxDeviceTest {
    private suspend fun ready() = InstrumentationRegistry.getInstrumentation().targetContext.also {
        check(it.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((it.applicationContext as RikkaHubApp).awaitBootReady(30_000))
    }

    @Test
    fun wasmIsolationAndForcedClose() = runBlocking(Dispatchers.IO) {
        val context = ready()
        val output = File(context.filesDir, "group-linux-sandbox").apply { mkdirs() }
        val supported = JavaScriptSandbox.isSupported()
        File(output, "supported.json").writeText("{\"supported\":$supported}")
        assertTrue("Current WebView has no JavaScriptSandbox", supported)
        val sandbox = JavaScriptSandbox.createConnectedInstanceAsync(context).get(15, TimeUnit.SECONDS)
        var closed = false
        try {
            val names = listOf(JavaScriptSandbox.JS_FEATURE_PROMISE_RETURN,
                JavaScriptSandbox.JS_FEATURE_WASM_COMPILATION,
                JavaScriptSandbox.JS_FEATURE_PROVIDE_CONSUME_ARRAY_BUFFER,
                JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)
            val features = names.associateWith(sandbox::isFeatureSupported)
            File(output, "features.json").writeText(Json.encodeToString(features))
            assertTrue(features.values.all { it })
            val isolate = sandbox.createIsolate(IsolateStartupParameters().apply { setMaxHeapSizeBytes(64L * 1024 * 1024) })
            val wasm = byteArrayOf(0,97,115,109,1,0,0,0,1,7,1,96,2,127,127,1,127,3,2,1,0,
                7,7,1,3,97,100,100,0,0,10,9,1,7,0,32,0,32,1,106,11)
            isolate.provideNamedData("test-wasm", wasm)
            val value = isolate.evaluateJavaScriptAsync("""(async () => {
                const bytes = await android.consumeNamedDataAsArrayBuffer('test-wasm');
                const {instance} = await WebAssembly.instantiate(bytes);
                return String(instance.exports.add(20,22));
            })()""").get(10, TimeUnit.SECONDS)
            assertEquals("42", value)
            val globals = isolate.evaluateJavaScriptAsync("JSON.stringify({fetch:typeof fetch,require:typeof require,WebSocket:typeof WebSocket,setTimeout:typeof setTimeout,TextDecoder:typeof TextDecoder})")
                .get(5, TimeUnit.SECONDS)
            isolate.evaluateJavaScriptAsync("globalThis.privateMarker='one'; 'set'").get(5, TimeUnit.SECONDS)
            sandbox.createIsolate().use { other ->
                assertEquals("undefined", other.evaluateJavaScriptAsync("typeof privateMarker").get(5, TimeUnit.SECONDS))
            }
            val infinite = isolate.evaluateJavaScriptAsync("while(true){}")
            delay(300)
            val start = SystemClock.elapsedRealtime()
            sandbox.close(); closed = true
            val failure = runCatching { infinite.get(10, TimeUnit.SECONDS) }.exceptionOrNull()
            val closeMs = SystemClock.elapsedRealtime() - start
            assertNotNull(failure)
            assertTrue("close took ${closeMs}ms", closeMs < 5_000)
            File(output, "capability.json").writeText(buildJsonObject {
                put("wasmResult", value); put("globals", Json.parseToJsonElement(globals))
                put("closeMs", closeMs); put("closeException", failure?.cause?.javaClass?.simpleName ?: failure?.javaClass?.simpleName)
            }.toString())
        } finally { if (!closed) sandbox.close() }
    }

    @Test
    fun linuxPythonWithoutWebView() = runLinuxProbe(fresh = false)

    @Test
    fun freshLinuxGuestHasNoPreviousFiles() = runLinuxProbe(fresh = true)

    private fun runLinuxProbe(fresh: Boolean) = runBlocking(Dispatchers.IO) {
        val context = ready()
        check(JavaScriptSandbox.isSupported())
        val output = File(context.filesDir, "group-linux-sandbox").apply { mkdirs() }
        val passed = File(output, if (fresh) "fresh-passed" else "linux-passed")
        passed.delete()
        val started = SystemClock.elapsedRealtime()
        val sandbox = JavaScriptSandbox.createConnectedInstanceAsync(context).get(15, TimeUnit.SECONDS)
        var closed = false
        try {
            check(sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_WASM_COMPILATION))
            check(sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_PROVIDE_CONSUME_ARRAY_BUFFER))
            check(sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_PROMISE_RETURN))
            val isolate = sandbox.createIsolate(IsolateStartupParameters().apply {
                if (sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)) setMaxHeapSizeBytes(256L * 1024 * 1024)
            })
            for (name in listOf("v86.wasm", "seabios.bin", "vgabios.bin", "bzimage.bin", "initrd.bin")) {
                isolate.provideNamedData(name, context.assets.open("linux-probe/$name").use { it.readBytes() })
            }
            val entropy = ByteArray(1024 * 1024).also { SecureRandom().nextBytes(it) }
            isolate.provideNamedData("entropy.bin", entropy)
            fun eval(code: String, seconds: Long = 10): String = isolate.evaluateJavaScriptAsync(code).get(seconds, TimeUnit.SECONDS)
            val adapter = context.assets.open("sandbox-adapter.js").bufferedReader().use { it.readText() }
            eval(adapter + "; 'adapter-ready'")
            eval("startGuest().then(assets => {globalThis.guestAssets=assets; return 'assets-ready';})", 30)
            val library = context.assets.open("linux-probe/libv86.js").bufferedReader().use { it.readText() }
            eval(library + "; 'library-ready'", 30)
            eval("bootGuest(guestAssets); 'boot-requested'")
            val serial = StringBuilder()
            suspend fun pumpUntil(marker: String, timeoutMs: Long) = withTimeout(timeoutMs) {
                while (marker !in serial) {
                    val value = Json.parseToJsonElement(eval("pumpAndDrain()", 15)).jsonObject
                    val chunk = value.getValue("serial").jsonPrimitive.content
                    serial.append(chunk)
                    check(serial.length <= 256 * 1024)
                    File(output, if (fresh) "fresh-serial.txt" else "serial.txt").writeText(serial.toString())
                    check(value["error"] is JsonNull) { "Sandbox adapter error: ${value["error"]}" }
                    delay(1)
                }
            }
            pumpUntil("LOCAL_LINUX_READY", 120_000)
            val readyMs = SystemClock.elapsedRealtime() - started
            val command = "test ! -e /workspace/sandbox-private.txt || exit 97; " +
                "test ! -e /data/user/0 || exit 98; " +
                "echo FRESH_FILES_OK; echo private-probe > /workspace/sandbox-private.txt; " +
                "python3 -c 'import json,sqlite3,ssl; print(\"SANDBOX_PYTHON_OK\",json.dumps({\"answer\":6*7}))'"
            eval("emulator.serial0_send(JSON.stringify({command:${JsonPrimitive(command)}})+'\\n'); 'sent'")
            pumpUntil("COMMAND_EXIT_0", 60_000)
            assertTrue(serial.toString().contains("SANDBOX_PYTHON_OK"))
            assertTrue(serial.toString().contains("FRESH_FILES_OK"))
            val spin = "python3 -u -c 'print(\"SANDBOX_SPINNING\",flush=True);exec(\"while True: pass\")'"
            eval("emulator.serial0_send(JSON.stringify({command:${JsonPrimitive(spin)}})+'\\n'); 'sent'")
            pumpUntil("SANDBOX_SPINNING", 30_000)
            val stopStarted = SystemClock.elapsedRealtime()
            sandbox.close(); closed = true
            val stopMs = SystemClock.elapsedRealtime() - stopStarted
            assertTrue("Guest stop took ${stopMs}ms", stopMs < 5_000)
            assertTrue(runCatching { eval("'cannot-run-after-stop'") }.isFailure)
            passed.writeText("PASS: V8 sandbox v86 Linux/Python/SSL/SQLite without WebView; fresh=$fresh ready_ms=$readyMs stop_ms=$stopMs total_ms=${SystemClock.elapsedRealtime()-started}")
        } finally { if (!closed) sandbox.close() }
    }
}
