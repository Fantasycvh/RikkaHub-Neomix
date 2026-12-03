package app.androidrik.rikkahub.ui.components.richtext

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.webview.InlineWebViewSlotRegistry
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.Navigator
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Exercises the production renderer and actual Android WebViews in an isolated app. */
class CodeBlockPreviewDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: SketchTestHostActivity
    private val autoPreview = mutableStateOf(true)
    private val complete = mutableStateOf(true)
    private val languages = mutableStateOf(listOf("HTML", "SVG", "html"))

    @Before fun launchHost() {
        check(instrumentation.targetContext.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        // A shell launch also works on ROMs that block ActivityScenario's background start.
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(
            "am start -W -n ${instrumentation.targetContext.packageName}/app.androidrik.rikkahub.SketchTestHostActivity"
        )).use { it.readBytes() }
        instrumentation.runOnMainSync {
            activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<SketchTestHostActivity>().single()
        }
        InlineWebViewSlotRegistry.clearForTest()
    }

    @After fun closeHost() {
        if (::activity.isInitialized) instrumentation.runOnMainSync { activity.finish() }
        compose.waitForIdle()
    }

    private fun mount() {
        instrumentation.runOnMainSync { activity.setContent {
            CompositionLocalProvider(
                LocalSettings provides Settings(displaySetting = DisplaySetting(codeBlockAutoPreview = autoPreview.value)),
                LocalNavController provides Navigator(mutableListOf()),
            ) {
                MaterialTheme {
                    Column {
                        languages.value.forEachIndexed { index, language ->
                            HighlightCodeBlock(
                                code = if (language.equals("svg", true))
                                    "<svg xmlns=\"http://www.w3.org/2000/svg\"><circle cx=\"40\" cy=\"40\" r=\"30\" fill=\"blue\"/></svg>"
                                else "<html><body>Preview $index</body></html>",
                                language = language,
                                completeCodeBlock = complete.value,
                                modifier = Modifier.testTag("block-$index"),
                            )
                        }
                    }
                }
            }
        } }
    }

    private fun assertWebViews(expected: Int) {
        compose.waitForIdle()
        compose.runOnIdle {
            fun count(view: View): Int = (if (view is WebView) 1 else 0) +
                if (view is ViewGroup) (0 until view.childCount).sumOf { count(view.getChildAt(it)) } else 0
            assertEquals(expected, count(activity.window.decorView))
        }
        compose.onAllNodesWithContentDescription("Code").assertCountEquals(expected)
    }

    private fun toggle(index: Int, fromPreview: Boolean) {
        val description = if (fromPreview) "Code" else activity.getString(R.string.code_block_preview)
        compose.onAllNodes(
            hasContentDescription(description) and hasAnyAncestor(hasTestTag("block-$index")),
            useUnmergedTree = true,
        )[0].performClick()
    }

    @Test fun globalDefaultReleasesSlotsAndStillCapsAutomaticWebViews() {
        mount()
        assertWebViews(2)
        compose.runOnIdle { autoPreview.value = false }
        assertWebViews(0)
        compose.runOnIdle { autoPreview.value = true }
        assertWebViews(2)
    }

    @Test fun sourceDefaultAllowsManualHtmlAndSvgPreviewAndKeepsExplicitChoices() {
        autoPreview.value = false
        mount()
        assertWebViews(0)
        toggle(0, fromPreview = false)
        toggle(1, fromPreview = false)
        assertWebViews(2)
        toggle(0, fromPreview = true)
        assertWebViews(1)
        compose.runOnIdle { autoPreview.value = true }
        assertWebViews(2) // Explicit source stays source; SVG and the third block preview.
        compose.runOnIdle { autoPreview.value = false }
        assertWebViews(1) // Explicit SVG preview stays open when the default changes.
    }

    @Test fun incompleteBlocksWaitForClosureAndOtherLanguagesStaySource() {
        complete.value = false
        mount()
        assertWebViews(0)
        compose.runOnIdle { complete.value = true }
        assertWebViews(2)
        compose.runOnIdle { languages.value = listOf("javascript", "xml", "text") }
        assertWebViews(0)
    }
}
