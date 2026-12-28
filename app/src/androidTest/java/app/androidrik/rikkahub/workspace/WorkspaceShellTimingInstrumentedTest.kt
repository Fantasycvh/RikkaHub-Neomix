package app.androidrik.rikkahub.workspace

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.workspace.ProotShellRunner
import app.androidrik.workspace.RootfsInstaller
import app.androidrik.workspace.WorkspaceBindMount
import app.androidrik.workspace.WorkspaceCommandTrace
import app.androidrik.workspace.WorkspaceManager
import java.io.File
import kotlinx.coroutines.runBlocking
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
            fun sample(label: String, command: String, count: Int) {
                repeat(count) { index ->
                    val trace = WorkspaceCommandTrace()
                    runBlocking(trace.contextElement()) {
                        val start = System.nanoTime()
                        val result = manager.executeCommand(root, command)
                        val elapsed = System.nanoTime() - start
                        check(result.exitCode == 0 && !result.timedOut) { result.stderr.take(500) }
                        if (command == "pwd") check(result.stdout.trim() == "/workspace")
                        val stages = WorkspaceCommandTrace.Stage.entries.joinToString(",") { trace.nanos(it).toString() }
                        Log.i("ShellBench", "$label,$index,$elapsed,$stages")
                    }
                }
            }
            sample("warmup", "true", 5)
            sample("true", "true", 50)
            sample("pwd", "pwd", 50)
            sample("sleep", "sleep 0.2", 10)
            repeat(1000) { File(upload, "file-$it").writeText("original") }
            sample("snapshot", "true", 1)
            sample("large", "true", 25)
            sample("modify", "echo altered > /upload/file-0", 1)
            check(File(upload, "file-0").readText() == "original")
            sample("restore", "grep -qx original /upload/file-0", 1)
            File(upload, "file-0").writeText("updated")
            sample("source", "grep -qx updated /upload/file-0", 1)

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
            bundle.writeText("broken")
            sample("repair", "true", 1)
            check(bundle.readText() == original)
            check("127.0.0.1" !in dns.readText())
            check("localhost" in File(etc, "hosts").readText())
            check("root:x:0:" in File(etc, "group").readText())

            // Isolate login script overhead with paired child bash invocations in a single PRoot.
            repeat(5) {
                sample("login", "for i in {1..10}; do /bin/bash -l -c true; done", 1)
                sample("plain", "for i in {1..10}; do /bin/bash -c true; done", 1)
            }
            val timedOut = manager.executeCommand(root, "sleep 1; touch stale", timeoutMillis = 300)
            check(timedOut.timedOut)
            Thread.sleep(1_200)
            check(!File(manager.filesDir(root), "stale").exists())
            sample("reuse", "pwd", 1)
        } finally {
            dir.deleteRecursively()
        }
    }
}
