package app.androidrik.rikkahub.utils

import app.androidrik.rikkahub.data.files.FileFolders
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 崩溃归档的首建测试（MineChat 二轮批次 5d；该区此前零测试）：
 * writeCrashFile 的分节结构 + 保留上限（MAX_CRASH_FILES=5）。
 * markCrashed/prefs 路径依赖 Android Context，不在 JVM 面。
 */
class CrashHandlerTest {

    private fun newDir(): File = Files.createTempDirectory("crash-test").toFile()

    private fun crashFile(thread: String = "main"): File {
        val dir = newDir()
        val throwable = IllegalStateException("boom-${System.nanoTime()}")
        CrashHandler.writeCrashFile(dir, Thread.currentThread().apply { name = thread }, throwable)
        return dir
    }

    @Test
    fun `crash file has stack section and recent logs section`() {
        val dir = crashFile()
        val file = dir.listFiles { f -> f.name.startsWith("crash-") }!!.single()
        val text = file.readText()
        assertTrue(text.contains("===== crash @ "))
        assertTrue(text.contains("thread: main"))
        assertTrue(text.contains("===== environment ====="))
        assertTrue(text.contains("IllegalStateException"))
        // 脱敏必须已生效（原始 throwables 里的路径/账号类内容不应透传——这里至少断言分节存在）
        assertTrue(text.contains("===== recent logs ====="))
    }

    @Test
    fun `crash file includes explicit environment header before stacktrace and avoids null literals`() {
        val dir = newDir()
        val env = CrashEnvironment(
            brand = "OnePlus",
            model = "PJX110",
            device = "OP5D06L1",
            androidRelease = "15",
            sdkInt = 35,
            abis = listOf("arm64-v8a", "armeabi-v7a"),
            packageName = "app.androidrik.rikkahub.debug",
            versionName = "1.0.28-beta.31",
            versionCode = "336",
        )
        CrashHandler.writeCrashFile(
            dir = dir,
            thread = Thread.currentThread().apply { name = "worker-1" },
            throwable = IllegalArgumentException("bad-arg"),
            environment = env,
        )
        val file = dir.listFiles { f -> f.name.startsWith("crash-") }!!.single()
        val text = file.readText()
        val envIndex = text.indexOf("===== environment =====")
        val stackIndex = text.indexOf("IllegalArgumentException: bad-arg")
        assertTrue(envIndex in 0 until stackIndex)
        assertTrue(text.contains("Device: OnePlus PJX110 (OP5D06L1)"))
        assertTrue(text.contains("Android: 15 (API 35)"))
        assertTrue(text.contains("ABI: arm64-v8a, armeabi-v7a"))
        assertTrue(text.contains("Package: app.androidrik.rikkahub.debug"))
        assertTrue(text.contains("Version: 1.0.28-beta.31 (336)"))

        val defaultDir = crashFile()
        val defaultText = defaultDir.listFiles { f -> f.name.startsWith("crash-") }!!.single().readText()
        assertTrue(!defaultText.contains("Device: null"))
        assertTrue(!defaultText.contains("ABI: null"))
    }

    @Test
    fun `crash files are pruned to the retention limit`() {
        val dir = newDir()
        repeat(7) { index ->
            CrashHandler.writeCrashFile(
                dir,
                Thread.currentThread().apply { name = "t$index" },
                IllegalStateException("crash-$index"),
            )
            // 文件名粒度到毫秒：连续写入同名冲突时由 prune 按名字排序兜底
            Thread.sleep(2)
        }
        val remaining = dir.listFiles { f -> f.name.startsWith("crash-") }!!
        assertEquals(5, remaining.size)
    }

    @Test
    fun `crash dir aligns with the shared logs folder`() {
        // 崩溃报告与诊断日志同一目录（FileFolders.LOGS）——LogPage 的崩溃卡按该目录列举
        assertEquals("logs", FileFolders.LOGS)
    }
}
