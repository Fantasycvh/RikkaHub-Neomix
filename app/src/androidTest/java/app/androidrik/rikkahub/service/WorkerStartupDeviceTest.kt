package app.androidrik.rikkahub.service

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.androidrik.rikkahub.RikkaHubApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/** Run with -e bootPhase prepare and then -e bootPhase recover in separate instrumentation processes. */
@RunWith(AndroidJUnit4::class)
class WorkerStartupDeviceTest {
    @Test fun workBeforeKoinAndRecovery() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        val app = context.applicationContext as RikkaHubApp
        val phase = InstrumentationRegistry.getArguments().getString("bootPhase")
        if (phase == "prepare") {
            withContext(Dispatchers.Main) { app.resumeAfterCrashRecovery() }
            assertTrue(app.awaitBootReady(30_000))
            check(app.getSharedPreferences("crash_handler", Context.MODE_PRIVATE).edit()
                .putBoolean("crashed", true).commit())
            return@runBlocking
        }
        if (phase == "recover") {
            assertTrue(app.crashRecoveryPending)
            assertNull(GlobalContext.getOrNull())
        }
        val manager = WorkManager.getInstance(app)
        if (phase == "recover") {
            val sweep = OneTimeWorkRequestBuilder<ScheduledTaskSweeperWorker>().build()
            val skills = OneTimeWorkRequestBuilder<SkillUpdateCheckWorker>().build()
            try {
                manager.enqueue(listOf(sweep, skills)).result.get()
                withTimeout(45_000) {
                    for (request in listOf(sweep, skills)) {
                        val state = manager.getWorkInfoByIdFlow(request.id).first { info ->
                            info != null && (info.state.isFinished ||
                                (info.runAttemptCount > 0 && info.state == WorkInfo.State.ENQUEUED))
                        }
                        assertEquals(WorkInfo.State.ENQUEUED, state?.state)
                    }
                }
                assertNull(GlobalContext.getOrNull())
            } finally {
                manager.cancelWorkById(sweep.id).result.get()
                manager.cancelWorkById(skills.id).result.get()
                withContext(Dispatchers.Main) { app.resumeAfterCrashRecovery() }
            }
        }
        assertTrue(app.awaitBootReady(30_000))
        assertSame(manager, WorkManager.getInstance(app))
        assertNotNull(GlobalContext.getOrNull())
    }
}
