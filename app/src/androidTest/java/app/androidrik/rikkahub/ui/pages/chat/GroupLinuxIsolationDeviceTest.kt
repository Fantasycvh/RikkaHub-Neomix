package app.androidrik.rikkahub.ui.pages.chat

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.*
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.RikkaHubApp
import kotlinx.coroutines.*
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Records capability, not a claim that a production runtime has passed isolation review. */
@RunWith(AndroidJUnit4::class)
class GroupLinuxIsolationDeviceTest {
    @Test
    fun reportWebViewCapabilityAndParentFileIsolation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        val result = CompletableDeferred<Bundle>()
        val sentinel = File(context.noBackupFilesDir, "linux-isolation-${UUID.randomUUID()}.txt")
        sentinel.writeText("parent-private-probe")
        val receiver = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) { result.complete(msg.data) }
        })
        var remote: Messenger? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                remote = Messenger(binder)
                remote!!.send(Message.obtain().apply {
                    replyTo = receiver
                    data = Bundle().apply { putString("sentinel", sentinel.absolutePath) }
                })
            }
            override fun onServiceDisconnected(name: ComponentName) {
                result.completeExceptionally(IllegalStateException("Isolated probe disconnected before reporting"))
            }
            override fun onNullBinding(name: ComponentName) {
                result.completeExceptionally(IllegalStateException("Isolated probe refused binding"))
            }
        }
        var bound = false
        try {
            withContext(Dispatchers.Main) {
                bound = context.bindIsolatedService(Intent(context, GroupLinuxIsolationProbeService::class.java),
                    Context.BIND_AUTO_CREATE, "linux_probe_${UUID.randomUUID().toString().replace("-", "")}",
                    context.mainExecutor, connection)
                check(bound)
            }
            val report = withTimeout(30_000) { result.await() }
            val uid = report.getInt("uid")
            assertTrue("uid=$uid", uid % 100000 in 99000..99999)
            assertFalse("Isolated service read parent-private sentinel", report.getBoolean("parentReadable"))
            val json = buildJsonObject {
                put("api", Build.VERSION.SDK_INT); put("parentUid", android.os.Process.myUid()); put("isolatedUid", uid)
                put("parentFileReadable", report.getBoolean("parentReadable"))
                put("webViewCreated", report.getBoolean("created"))
                put("wasmType", report.getString("wasmType"))
                put("error", report.getString("error"))
                put("stack", report.getString("stack"))
            }
            File(context.filesDir, "group-linux-isolation").apply { mkdirs() }
                .resolve("capability.json").writeText(json.toString())
            println("LINUX_ISOLATION_CAPABILITY=$json")
            assertTrue("Probe produced neither a result nor an error", report.getBoolean("created") || !report.getString("error").isNullOrEmpty())
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                runCatching { remote?.send(Message.obtain().apply { what = 2 }) }
                if (bound) context.unbindService(connection)
            }
            sentinel.delete()
        }
    }
}

/** Exists only in the dedicated verification host, never the ordinary application manifest. */
class GroupLinuxIsolationProbeService : Service() {
    private var view: WebView? = null
    private var started = false
    private val handler: Handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            check(android.os.Process.myUid() % 100000 in 99000..99999)
            if (msg.what == 2) { terminate(); return }
            if (started) return
            started = true
            val reply = requireNotNull(msg.replyTo)
            val result = Bundle().apply {
                putInt("uid", android.os.Process.myUid())
                putBoolean("parentReadable", runCatching { File(msg.data.getString("sentinel")!!).readText() }.isSuccess)
            }
            fun send() {
                runCatching { reply.send(Message.obtain().apply { data = result }) }
                handler.postDelayed({ terminate() }, 2_000)
            }
            try {
                view = WebView(this@GroupLinuxIsolationProbeService)
                result.putBoolean("created", true)
                view!!.settings.javaScriptEnabled = true
                view!!.evaluateJavascript("typeof WebAssembly") {
                    result.putString("wasmType", it)
                    send()
                }
            } catch (failure: Throwable) {
                result.putString("error", failure.toString())
                result.putString("stack", failure.stackTraceToString().take(12_000))
                send()
            }
        }
    }
    override fun onBind(intent: Intent?): IBinder = Messenger(handler).binder
    private fun terminate() {
        view?.destroy(); view = null
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}
