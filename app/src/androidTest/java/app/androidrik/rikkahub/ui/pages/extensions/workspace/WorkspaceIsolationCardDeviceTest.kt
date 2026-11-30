package app.androidrik.rikkahub.ui.pages.extensions.workspace

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.workspace.IsolatedWorkspaceTask
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the shipped card against the real repository, including confirmation and diff UI. */
@RunWith(AndroidJUnit4::class)
class WorkspaceIsolationCardDeviceTest {
    private val f = IsolationDeviceFixture()
    @get:Rule val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(f.context, SketchTestHostActivity::class.java)),
    ) { rule -> var host: SketchTestHostActivity? = null; rule.scenario.onActivity { host = it }; host!! }

    @Test fun createPreviewConfirmMergeAndDiscardThroughTheRealCard() {
        runBlocking { f.prepare(); f.cleanTasks() }
        f.main("ui-result.txt").writeText("before")
        var tasks by mutableStateOf<List<IsolatedWorkspaceTask>>(emptyList())
        var preview by mutableStateOf<String?>(null)
        var message by mutableStateOf<String?>(null)
        compose.setContent {
            MaterialTheme {
                val scope = rememberCoroutineScope()
                fun action(block: suspend () -> Unit) { scope.launchAction(block) }
                Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())) {
                    WorkspaceIsolationCard(tasks, false, message, preview, true,
                        onCreate = { action { f.task("UI acceptance"); tasks = f.repo.listIsolatedTasks(f.parent.id) } },
                        onPreview = { id -> action { preview = f.repo.isolatedTaskPreview(f.parent.id, id) } },
                        onMerge = { id -> action {
                            val result = f.repo.mergeIsolatedTask(f.parent.id, id)
                            message = "merged=${result.applied}, conflicts=${result.conflicts}"
                            tasks = f.repo.listIsolatedTasks(f.parent.id)
                        } },
                        onRecover = {},
                        onDiscard = { id -> action { f.repo.discardIsolatedTask(f.parent.id, id); tasks = f.repo.listIsolatedTasks(f.parent.id) } },
                        onTerminal = {}, onDismissPreview = { preview = null })
                }
            }
        }
        try {
            compose.onNodeWithText("创建独立任务").performScrollTo().performClick()
            compose.waitUntil(90_000) { tasks.size == 1 }
            f.taskFile(tasks.single(), "ui-result.txt").writeText("after")
            compose.onNodeWithText("查看差异").performScrollTo().performClick()
            compose.waitUntil(10_000) { preview != null }
            compose.onNodeWithText("工作文件差异").assertIsDisplayed()
            assertTrue(preview.orEmpty().contains("ui-result.txt"))
            screenshot("isolation-diff.png")
            compose.onNodeWithText("关闭").performClick()
            compose.onNodeWithText("合并", substring = false).performScrollTo().performClick()
            compose.onNodeWithText("合并任务变更？").assertIsDisplayed()
            assertEquals("before", f.main("ui-result.txt").readText())
            screenshot("isolation-merge-confirmation.png")
            compose.onNodeWithText("确认").performClick()
            compose.waitUntil(15_000) { tasks.single().state == IsolatedWorkspaceTask.MERGED }
            assertEquals("after", f.main("ui-result.txt").readText())
            screenshot("isolation-merged.png")
            compose.onNodeWithText("丢弃副本").performScrollTo().performClick()
            compose.onNodeWithText("确认").performClick()
            compose.waitUntil(15_000) { tasks.isEmpty() }
            assertEquals("after", f.main("ui-result.txt").readText())
            f.event("PASS production card create/diff/confirmation/merge/discard, screenshots saved")
        } finally { runBlocking { f.cleanTasks() } }
    }

    private fun screenshot(name: String) {
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        // Dialog windows also have a platform fade animation outside Compose's test clock.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        Thread.sleep(400)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(f.context.filesDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchAction(block: suspend () -> Unit) =
    launch { block() }
