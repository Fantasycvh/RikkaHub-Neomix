package app.androidrik.rikkahub.data.files

import android.content.ContextWrapper
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SkillInvalidDirectoryCleanupTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private lateinit var manager: SkillManager
    private lateinit var appScope: AppScope
    private val validContent = "---\nname: demo\ndescription: valid skill\n---\nnew body\n"

    @Before fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        appScope = AppScope().also { it.cancel() }
        val context = object : ContextWrapper(null) {
            override fun getFilesDir(): File = temporaryFolder.root
        }
        manager = SkillManager(context, SettingsStore(context, appScope,
            File(temporaryFolder.root, "settings.preferences_pb")))
    }

    @After fun tearDown() {
        appScope.cancel()
        Dispatchers.resetMain()
    }

    @Test fun invalidDirectoryIsRemoved(): Unit = runBlocking {
        val dir = manager.getSkillsDir().resolve("demo").apply { mkdirs() }
        dir.resolve("SKILL.md").writeText("---\nname: demo\n---\nunfinished")
        assertTrue(manager.deleteInvalidSkillDir("demo"))
        assertFalse(dir.exists())
    }

    @Test fun directoryCompletedSinceScanIsPreserved(): Unit = runBlocking {
        val dir = manager.getSkillsDir().resolve("demo").apply { mkdirs() }
        assertEquals(listOf("demo"), manager.listInvalidSkillDirs().map { it.dirName })
        assertTrue(manager.saveSkillFileBytesAtomically("demo", mapOf("SKILL.md" to validContent.toByteArray())))
        assertFalse(manager.deleteInvalidSkillDir("demo"))
        assertEquals(validContent, dir.resolve("SKILL.md").readText())
    }

    @Test fun cleanupWaitsForInstallationAndRevalidatesTheCommittedDirectory(): Unit = runBlocking {
        val dir = manager.getSkillsDir().resolve("demo").apply { mkdirs() }
        dir.resolve("SKILL.md").writeText("---\nname: demo\n---\nunfinished")
        val lockHeld = CountDownLatch(1)
        val releaseWriter = CountDownLatch(1)
        val installed = AtomicBoolean()
        val writerFailure = AtomicReference<Throwable?>()
        val writer = thread(isDaemon = true, name = "skill-install-regression") {
            try {
                // The installer holds this same monitor across its read/commit transaction.
                synchronized(manager) {
                    lockHeld.countDown()
                    check(releaseWriter.await(10, TimeUnit.SECONDS))
                    installed.set(manager.saveSkillFileBytesAtomically("demo",
                        mapOf("SKILL.md" to validContent.toByteArray())))
                }
            } catch (error: Throwable) {
                writerFailure.set(error)
            }
        }
        assertTrue(lockHeld.await(10, TimeUnit.SECONDS))
        val cleanupThread = CompletableDeferred<Thread>()
        val cleanup = async(Dispatchers.IO) {
            cleanupThread.complete(Thread.currentThread())
            manager.deleteInvalidSkillDir("demo")
        }
        try {
            val worker = cleanupThread.await()
            withTimeout(5_000) {
                while (!cleanup.isCompleted && worker.state != Thread.State.BLOCKED) delay(10)
            }
            assertFalse("Cleanup must wait for the in-flight install", cleanup.isCompleted)
        } finally {
            releaseWriter.countDown()
            writer.join(10_000)
        }
        assertFalse("Installer thread must finish", writer.isAlive)
        writerFailure.get()?.let { throw it }
        assertTrue(installed.get())
        assertFalse("The newly valid skill must not be deleted", cleanup.await())
        assertEquals(validContent, dir.resolve("SKILL.md").readText())
    }
}
