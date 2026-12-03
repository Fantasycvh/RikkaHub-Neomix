package app.androidrik.rikkahub.ui.pages.chat

import android.annotation.SuppressLint
import android.webkit.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.RikkaHubApp
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.Base64
import java.net.ServerSocket
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class GroupLinuxPrototypeDeviceTest {
    class Bridge {
        internal var network: GroupLinuxPrototypeNetwork? = null
        internal var logFile: File? = null
        val output = StringBuilder(); val errors = CopyOnWriteArrayList<String>(); val stopped = CompletableDeferred<Unit>()
        @JavascriptInterface fun event(type: String, value: String) {
            if (value.length > 16384) { errors += "oversized event"; return }
            when(type) {
                "serial" -> synchronized(output) { if (output.length < 256 * 1024) output.append(value);logFile?.writeText(output.toString()) }
                "error" -> errors += value
                "stopped" -> stopped.complete(Unit)
            }
        }
        fun text() = synchronized(output) { output.toString() }
        @JavascriptInterface fun networkFrame(encoded: String) {
            if (encoded.length > 24000) return
            runCatching { network?.receive(Base64.getDecoder().decode(encoded)) }.onFailure { errors += it.toString() }
        }
    }
    @Test fun linuxPythonNetworkRevocationAndStop() = runProbe(false)
    @Test fun freshGuestDoesNotInheritVmFiles() = runProbe(true)

    @SuppressLint("SetJavaScriptEnabled")
    private fun runProbe(fresh: Boolean) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30000))
        val out = File(context.filesDir, "group-linux-probe").apply { mkdirs() }
        val fixture = ServerSocket(0,2,InetAddress.getByName("127.0.0.1"))
        val hits = AtomicInteger(); val fixtureClosed = AtomicBoolean(); val hold = CountDownLatch(1); val release = CountDownLatch(1)
        thread(isDaemon=true, name="Linux-probe-fixture") {
            while(!fixtureClosed.get()) try { fixture.accept().use { socket ->
                socket.soTimeout=10000; val reader=socket.getInputStream().bufferedReader()
                val first=reader.readLine().orEmpty(); var line=reader.readLine();while(!line.isNullOrEmpty()) line=reader.readLine()
                hits.incrementAndGet()
                if (first.contains("/hold")) { hold.countDown();release.await(20,TimeUnit.SECONDS) }
                val body="LOCAL_NETWORK_OK".toByteArray()
                socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()+body)
            } } catch (_: Exception) { }
        }
        val serialName=if(fresh) "fresh-serial.txt" else "serial.txt"
        File(out,if(fresh) "fresh-passed" else "passed").delete()
        if(!fresh) File(out,"network-passed").delete()
        val viewClosed=AtomicBoolean()
        val phases=linkedMapOf<String,Long>()
        val bridge = Bridge().apply { logFile=File(out,serialName) }; val denied = CopyOnWriteArrayList<String>(); val started = System.currentTimeMillis()
        val view = withContext(Dispatchers.Main) {
            WebView(context).apply {
                settings.javaScriptEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false
                settings.domStorageEnabled = false; settings.databaseEnabled = false
                settings.cacheMode = WebSettings.LOAD_NO_CACHE; settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.javaScriptCanOpenWindowsAutomatically = false; settings.setSupportMultipleWindows(false)
                addJavascriptInterface(bridge, "Native")
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(message: ConsoleMessage): Boolean { if(message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) bridge.errors += message.message();return true }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = true
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                        val name = request.url.path.orEmpty().removePrefix("/")
                        val allowed = setOf("index.html","runner.js","libv86.js","v86.wasm","bzimage.bin","initrd.bin","seabios.bin","vgabios.bin")
                        if(request.url.scheme == "https" && request.url.host == "linux-probe.invalid" && name in allowed && request.method == "GET") {
                            val mime = when { name.endsWith("html") -> "text/html";name.endsWith("js") -> "application/javascript";name.endsWith("wasm") -> "application/wasm";else -> "application/octet-stream" }
                            val stream=runCatching { context.assets.open("linux-probe/$name") }.getOrElse {
                                bridge.errors += "Missing prototype asset: $name"
                                return WebResourceResponse("text/plain","utf-8",500,"Missing asset",emptyMap(),byteArrayOf().inputStream())
                            }
                            return WebResourceResponse(mime, null, stream)
                        }
                        denied += request.url.toString();return WebResourceResponse("text/plain","utf-8",403,"Blocked", emptyMap(),byteArrayOf().inputStream())
                    }
                }
                loadUrl("https://linux-probe.invalid/index.html")
            }
        }
        val network=GroupLinuxPrototypeNetwork(fixture.localPort) { data ->
            val encoded=Base64.getEncoder().encodeToString(data)
            android.os.Handler(android.os.Looper.getMainLooper()).post { if(!viewClosed.get()) view.evaluateJavascript("guestPacket(${JsonPrimitive(encoded)})",null) }
        }
        bridge.network=network
        try {
            withTimeout(180000) { var tick = 0; while(!bridge.text().contains("LOCAL_LINUX_READY")) { check(bridge.errors.isEmpty()) { bridge.errors.joinToString() };delay(100);if (++tick % 20 == 0) File(out,serialName).writeText(bridge.text()) } }
            val boot = System.currentTimeMillis()-started
            phases["boot_ms"]=boot
            if(fresh) {
                val check="python3 -c 'import os; assert not os.path.exists(\"/workspace/a.txt\"); assert not os.path.exists(\"/data/user/0\"); print(\"FRESH_VM_ROOT_OK\")'"
                withContext(Dispatchers.Main) { view.evaluateJavascript("sendCommand(${JsonPrimitive(check)})",null) }
                withTimeout(45000) { while(!bridge.text().contains("\nFRESH_VM_ROOT_OK\n")) delay(100) }
                withContext(Dispatchers.Main) { view.evaluateJavascript("stopGuest()",null) }
                withTimeout(5000) { bridge.stopped.await() }
                File(out,"fresh-passed").writeText("PASS fresh VM did not inherit prior guest file or Android data; boot_ms=$boot")
                return@runBlocking
            }
            val command = "uname -a; python3 -c 'import sys,ssl,sqlite3,json; print(\"REAL_PYTHON\",sys.version); print(json.dumps({\"answer\":6*7})); open(\"/workspace/a.txt\",\"w\").write(\"VM_ONLY\")'; cat /workspace/a.txt; test ! -e /data/user/0 && echo HOST_DATA_ABSENT; printf '\\nPYTHON_PROBE_DONE\\n'"
            withContext(Dispatchers.Main) { view.evaluateJavascript("sendCommand(${JsonPrimitive(command)})", null) }
            withTimeout(90000) { while(!bridge.text().contains("\nPYTHON_PROBE_DONE\n")) { check(bridge.errors.isEmpty()) { bridge.errors.joinToString() };delay(100) } }
            val text = bridge.text()
            assertTrue(text.contains("REAL_PYTHON")); assertTrue(text.contains("\"answer\": 42")); assertTrue(text.contains("VM_ONLY"));assertTrue(text.contains("HOST_DATA_ABSENT"))
            phases["core_ms"]=System.currentTimeMillis()-started
            val netCode = """
                print("NETWORK_SCRIPT_STARTED",flush=True)
                import urllib.request,time
                print("NETWORK_IMPORTS_READY",flush=True)
                try:
                    urllib.request.urlopen("http://fixture.invalid/",timeout=3)
                    print("WRONG_NETWORK_ALLOWED",flush=True)
                except Exception:
                    print("NETWORK_DISABLED_OK",flush=True)
                time.sleep(1)
                print(urllib.request.urlopen("http://fixture.invalid/",timeout=5).read().decode(),flush=True)
                try:
                    urllib.request.urlopen("http://192.0.2.3/",timeout=3)
                    print("WRONG_DESTINATION_ALLOWED",flush=True)
                except Exception:
                    print("DESTINATION_BLOCKED_OK",flush=True)
                response=urllib.request.urlopen("https://example.com/",timeout=30)
                assert response.status==200
                print("PUBLIC_TLS_VERIFIED",flush=True)
                try:
                    urllib.request.urlopen("http://fixture.invalid/hold",timeout=10).read()
                    print("WRONG_HOLD_SUCCEEDED",flush=True)
                except Exception:
                    print("LIVE_NETWORK_REVOKED",flush=True)
                print("CPU_LOOP_STARTED",flush=True)
                while True: pass
            """.trimIndent()
            val netCommand="python3 -u -c '"+netCode.replace("'","'\"'\"'")+"'"
            val sent=CompletableDeferred<String?>()
            withContext(Dispatchers.Main) { view.evaluateJavascript("sendCommand(${JsonPrimitive(netCommand)})") { sent.complete(it) } }
            withTimeout(5000) { sent.await() }
            suspend fun marker(value: String, seconds: Long=90) {
                withTimeout(seconds*1000) { while(!bridge.text().contains("\n$value\n")) { check(bridge.errors.isEmpty()) { bridge.errors.joinToString() };delay(100) } }
                phases[value]=System.currentTimeMillis()-started
            }
            marker("NETWORK_DISABLED_OK");assertEquals(0,hits.get());assertTrue(network.denied.get()>0)
            network.setEnabled(true)
            marker("LOCAL_NETWORK_OK");assertEquals(1,hits.get())
            marker("DESTINATION_BLOCKED_OK")
            marker("PUBLIC_TLS_VERIFIED")
            withTimeout(15000) { while(hold.count>0) delay(100) }
            val revoke=System.currentTimeMillis();network.setEnabled(false);release.countDown()
            marker("LIVE_NETWORK_REVOKED",5);marker("CPU_LOOP_STARTED",5)
            assertEquals(0,network.active)
            File(out,"network-passed").writeText("PASS default deny; explicit TCP allowlist; real public HTTPS certificate verification; live socket revoke_ms=${System.currentTimeMillis()-revoke}; established=${network.established.get()}")
            delay(500)
            val stop = System.currentTimeMillis();withContext(Dispatchers.Main) { view.evaluateJavascript("stopGuest()",null) }
            withTimeout(5000) { bridge.stopped.await() }
            File(out,"passed").writeText("PASS Linux/Python/guest files/no host mounts/stop; boot_ms=$boot stop_ms=${System.currentTimeMillis()-stop}")
        } finally {
            viewClosed.set(true);network.close();bridge.network=null;
            File(out,if(fresh) "fresh-timings.json" else "timings.json").writeText(buildJsonObject {
                phases.forEach { (name,value) -> put(name,value) };put("webview",WebView.getCurrentWebViewPackage()?.versionName)
            }.toString())
            fixtureClosed.set(true);release.countDown();fixture.close()
            File(out,serialName).writeText(bridge.text());File(out,"errors.txt").writeText(bridge.errors.joinToString("\n"));File(out,"denied.txt").writeText(denied.joinToString("\n"))
            withContext(Dispatchers.Main) { view.removeJavascriptInterface("Native");view.destroy() }
        }
    }
}
