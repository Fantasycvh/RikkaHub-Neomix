package app.androidrik.rikkahub.workspace

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.workspace.FastShell
import app.androidrik.workspace.ProotShellRunner
import app.androidrik.workspace.RootfsInstaller
import app.androidrik.workspace.WorkspaceBindMount
import app.androidrik.workspace.WorkspaceCommandTrace
import app.androidrik.workspace.WorkspaceManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt in with -e shellTimingRootfs <URL>. Uses only a disposable test directory. */
class WorkspaceShellTimingInstrumentedTest {
    @Test fun measureForegroundCommands() {
        val url = InstrumentationRegistry.getArguments().getString("shellTimingRootfs")
        assumeTrue(!url.isNullOrBlank())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "shell-benchmark-${System.nanoTime()}").apply { check(mkdir()) }
        val root = "benchmark"
        val upload = File(dir, "upload")
        val manager = WorkspaceManager(
            baseDir = File(dir, "workspaces"),
            shellRunner = ProotShellRunner(File(context.applicationInfo.nativeLibraryDir)),
            bindMounts = listOf("skills", "builtin_skills", "tool_outputs", "upload").map { name ->
                WorkspaceBindMount(File(dir, name).apply { mkdirs() }, "/$name", readOnly = name == "upload")
            },
            readOnlySnapshotStorage = File(dir, "snapshots"),
        )
        try {
            RootfsInstaller(manager).install(root, requireNotNull(url)) {}
            val fast = FastShell()
            fun sample(label: String, command: String, mode: FastShell? = null, index: Int = 0) {
                val trace = WorkspaceCommandTrace()
                runBlocking(trace.contextElement()) {
                    val start = System.nanoTime()
                    val result = manager.executeCommand(root, command, fastShell = mode)
                    val elapsed = System.nanoTime() - start
                    check(result.exitCode == 0 && !result.timedOut) { "$label: " + result.stderr.take(500) }
                    if (command == "pwd") check(result.stdout.trim() == "/workspace")
                    val stages = WorkspaceCommandTrace.Stage.entries.joinToString(",") { trace.nanos(it).toString() }
                    Log.i("ShellBench", "$label,$index,$elapsed,$stages")
                }
            }
            fun compare(label: String, command: String, count: Int) {
                repeat(count) { i ->
                    // Alternate the order within pairs to limit thermal and cache bias.
                    if (i % 2 == 0) sample("$label-login", command, index = i)
                    sample("$label-fast", command, fast, i)
                    if (i % 2 != 0) sample("$label-login", command, index = i)
                }
            }
            compare("warmup", "true", 5)
            compare("true", "true", 50)
            compare("pwd", "pwd", 50)
            compare("sleep", "sleep 0.2", 10)
            repeat(1000) { File(upload, "file-$it").writeText("original") }
            sample("snapshot", "true")
            compare("large", "true", 30)
            sample("modify", "printf modified > /upload/file-0", fast)
            check(File(upload, "file-0").readText() == "original")
            sample("restore", "grep -qx original /upload/file-0", fast)
            File(upload, "file-0").writeText("updated")
            sample("source", "grep -qx updated /upload/file-0", fast)
            // Exercise the long UTF-8 record and Android ctime even when size and mtime match.
            if (android.os.Build.VERSION.SDK_INT >= 27) {
                val name = "样本".repeat(38)
                File(upload, name).writeText("before")
                sample("unicode", "grep -qx before /upload/$name", fast)
                sample("tamper", "touch -r /upload/$name stamp && printf change > /upload/$name && touch -r stamp /upload/$name", fast)
                sample("recover", "grep -qx before /upload/$name", fast)
                check(File(upload, name).readText() == "before")
            }

            // Check invalidation, including a guest edit that preserves the original mtime.
            val etc = File(manager.linuxDir(root), "etc")
            val dns = File(etc, "resolv.conf")
            val stamp = dns.lastModified()
            dns.writeText("nameserver 127.0.0.1\n")
            dns.setLastModified(stamp)
            File(etc, "hosts").writeText("")
            File(etc, "group").delete()
            val bundle = File(etc, "ssl/certs/ca-certificates.crt")
            val original = bundle.readText()
            val pem = bundle.parentFile!!.listFiles()!!.first { it.name.endsWith(".0") && it.isFile }
            val originalPem = pem.readBytes()
            val pemStamp = pem.lastModified()
            pem.writeBytes(ByteArray(originalPem.size))
            pem.setLastModified(pemStamp)
            sample("repair-pem", "true", fast)
            check(pem.readBytes().contentEquals(originalPem))
            check(pem.delete())
            bundle.writeText("broken")
            sample("repair", "true", fast)
            check(bundle.readText() == original)
            check(pem.readBytes().contentEquals(originalPem))
            check("127.0.0.1" !in dns.readText())
            check("localhost" in File(etc, "hosts").readText())
            check("root:x:0:" in File(etc, "group").readText())

            // Synthetic profile and an executable only available via that profile.
            val home = File(manager.linuxDir(root), "root")
            val tools = File(home, "custom").apply { mkdirs() }
            File(tools, "profile-tool").apply { writeText("#!/bin/sh\nexit 0\n"); check(setExecutable(true)) }
            File(home, ".bash_profile").writeText("export PROFILE_TEST=loaded PATH=/root/custom:\$PATH\n")
            sample("profile", "test \"\$PROFILE_TEST\" = loaded && profile-tool")
            sample("skip", "test -z \"\$PROFILE_TEST\" && ! command -v profile-tool", fast)
            sample("absolute", "/root/custom/profile-tool", fast)
            sample("mirror", "test \"\$GOPROXY\" = https://goproxy.cn,direct && test \"\$GOSUMDB\" = sum.golang.google.cn",
                FastShell("https://goproxy.cn"))
            sample("export", "export PREVIOUS_COMMAND=1; cd /tmp", fast)
            sample("independent", "test -z \"\$PREVIOUS_COMMAND\" && test \"\$PWD\" = /workspace", fast)
            for (mode in listOf(null, fast)) {
                sample("environment", """
                    test "${'$'}LANG" = C.UTF-8 && test "${'$'}LC_ALL" = C.UTF-8 &&
                    test "${'$'}HOME" = /root && test "${'$'}CI" = true &&
                    for bin in sh bash awk grep sed tar apt-get dpkg; do command -v "${'$'}bin" || exit 1; done
                """.trimIndent(), mode)
                val result = manager.executeCommand(root, "cat", stdin = "中文".toByteArray(), fastShell = mode)
                check(result.exitCode == 0 && result.stdout == "中文")
                val timedOut = manager.executeCommand(root, "sleep 1; touch stale", timeoutMillis = 300, fastShell = mode)
                check(timedOut.timedOut)
                val started = File(manager.filesDir(root), "started")
                runBlocking {
                    val job = launch {
                        runInterruptible(Dispatchers.IO) {
                            manager.executeCommand(root, "touch started; sleep 1; touch stale", fastShell = mode)
                        }
                    }
                    withTimeout(5_000) { while (!started.exists()) delay(10) }
                    job.cancelAndJoin()
                }
                check(started.delete())
                Thread.sleep(1_200)
                check(!File(manager.filesDir(root), "stale").exists())
                sample("reuse", "pwd", mode)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
