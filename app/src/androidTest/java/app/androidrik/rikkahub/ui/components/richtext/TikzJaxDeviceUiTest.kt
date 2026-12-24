package app.androidrik.rikkahub.ui.components.richtext

import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.tikz.TikzSvgCache
import app.androidrik.rikkahub.ui.components.ui.LocalExportContext
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.theme.LocalDarkMode
import com.dokar.sonner.rememberToasterState
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Exercises TikzJax UX (source toggle, dark paper, fullscreen preview, diagnostics, export mode). */
class TikzJaxDeviceUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: SketchTestHostActivity

    @Before
    fun launchHost() {
        check(instrumentation.targetContext.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        // Shell start avoids ROM background-launch blocks on HyperOS/Android 15.
        ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(
                "am start -W -n ${instrumentation.targetContext.packageName}/app.androidrik.rikkahub.SketchTestHostActivity",
            ),
        ).use { it.readBytes() }
        instrumentation.runOnMainSync {
            activity = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<SketchTestHostActivity>()
                .single()
        }
    }

    @After
    fun closeHost() {
        if (::activity.isInitialized) {
            instrumentation.runOnMainSync { activity.finish() }
        }
        compose.waitForIdle()
    }

    private fun mountContent(
        darkMode: Boolean = false,
        exportContext: Boolean = false,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        instrumentation.runOnMainSync {
            activity.setContent {
                val toasterState = rememberToasterState()
                CompositionLocalProvider(
                    LocalSettings provides Settings(
                        displaySetting = DisplaySetting(enableDiagramRendering = true),
                    ),
                    LocalNavController provides Navigator(mutableListOf()),
                    LocalToaster provides toasterState,
                    LocalDarkMode provides darkMode,
                    LocalExportContext provides exportContext,
                ) {
                    MaterialTheme(
                        colorScheme = if (darkMode) darkColorScheme() else lightColorScheme(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                        ) {
                            content()
                        }
                    }
                }
            }
        }
    }

    private fun waitForTag(tag: String, timeoutMillis: Long = 30_000L) {
        compose.waitUntil(timeoutMillis) {
            compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun validTikzRendersTogglesSourceDarkPaperAndFullscreen() {
        val code = """\begin{tikzpicture}\draw (0,0) rectangle (2,1);\end{tikzpicture}"""
        mountContent(darkMode = true) {
            TikzJax(code = code, modifier = Modifier.fillMaxWidth())
        }

        waitForTag(TikzTestTags.DIAGRAM_CANVAS)
        compose.onNodeWithTag(TikzTestTags.TOOLBAR, useUnmergedTree = true).assertIsDisplayed()

        // Starts in dark-adapted mode -> button offers switching to light paper.
        val lightPaperDesc = activity.getString(R.string.tikz_light_paper)
        val darkPaperDesc = activity.getString(R.string.tikz_dark_paper)
        compose.onNode(
            hasContentDescription(lightPaperDesc) and hasAnyAncestor(hasTestTag(TikzTestTags.PAPER_TOGGLE)),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        compose.onNodeWithTag(TikzTestTags.PAPER_TOGGLE, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNode(
            hasContentDescription(darkPaperDesc) and hasAnyAncestor(hasTestTag(TikzTestTags.PAPER_TOGGLE)),
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // Tap diagram opens fullscreen vector preview; close dismisses it.
        compose.onNodeWithTag(TikzTestTags.DIAGRAM_CANVAS, useUnmergedTree = true).performClick()
        waitForTag(TikzTestTags.PREVIEW_DIALOG)
        val badge = compose.onNodeWithTag(TikzTestTags.ZOOM_BADGE, useUnmergedTree = true)
        badge.assertTextEquals("100%")
        compose.onNodeWithTag(TikzTestTags.PREVIEW_DIALOG, useUnmergedTree = true).performTouchInput {
            val focus = center + Offset(width * 0.1f, 0f)
            down(0, focus - Offset(width * 0.08f, 0f))
            down(1, focus + Offset(width * 0.08f, 0f))
            for (step in 1..6) {
                val delta = Offset(width * (0.08f + step * 0.04f), 0f)
                updatePointerTo(0, focus - delta)
                updatePointerTo(1, focus + delta)
                move()
            }
            up(1)
            up(0)
        }
        badge.assert(hasText("100%").not()).performClick()
        badge.assertTextEquals("100%")
        compose.onNodeWithContentDescription(activity.getString(R.string.close), useUnmergedTree = true)
            .performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(TikzTestTags.PREVIEW_DIALOG, useUnmergedTree = true).assertCountEquals(0)

        // Toggle source -> diagram and back.
        compose.onNodeWithContentDescription(activity.getString(R.string.tikz_view_source), useUnmergedTree = true)
            .performClick()
        waitForTag(TikzTestTags.SOURCE_VIEW)
        compose.onAllNodesWithTag(TikzTestTags.DIAGRAM_CANVAS, useUnmergedTree = true).assertCountEquals(0)

        compose.onNodeWithContentDescription(activity.getString(R.string.tikz_view_diagram), useUnmergedTree = true)
            .performClick()
        waitForTag(TikzTestTags.DIAGRAM_CANVAS)
    }

    @Test
    fun invalidTikzShowsReadableErrorExpandableDetailAndRetry() {
        val invalidCode = """\begin{tikzpicture}\undefinedtikzmacrotest\end{tikzpicture}"""
        mountContent(darkMode = false) {
            TikzJax(code = invalidCode, modifier = Modifier.fillMaxWidth())
        }

        waitForTag(TikzTestTags.ERROR_BANNER)
        compose.onNodeWithTag(TikzTestTags.SOURCE_VIEW, useUnmergedTree = true).assertIsDisplayed()
        val expectedMacroSummary = activity.getString(R.string.tikz_error_undefined_macro, "\\undefinedtikzmacrotest")
        compose.onNode(
            hasText(expectedMacroSummary) and hasAnyAncestor(hasTestTag(TikzTestTags.ERROR_BANNER)),
            useUnmergedTree = true,
        ).assertIsDisplayed()

        compose.onNodeWithTag(TikzTestTags.ERROR_TOGGLE, useUnmergedTree = true).performClick()
        waitForTag(TikzTestTags.ERROR_DETAIL)
        compose.onNodeWithTag(TikzTestTags.ERROR_DETAIL, useUnmergedTree = true)
            .assert(hasText("l.", substring = true))

        compose.onNodeWithTag(TikzTestTags.RETRY_BUTTON, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        waitForTag(TikzTestTags.ERROR_BANNER)
        compose.onNodeWithTag(TikzTestTags.ERROR_BANNER, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun highlightCodeBlockTikzTogglesViaHeaderWithoutDuplicateToggle() {
        val code = """\begin{tikzpicture}\draw (0,0) -- (2,0);\end{tikzpicture}"""
        mountContent(darkMode = false) {
            HighlightCodeBlock(
                code = code,
                language = "tikz",
                completeCodeBlock = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        waitForTag(TikzTestTags.DIAGRAM_CANVAS)
        compose.onAllNodesWithContentDescription(
            activity.getString(R.string.tikz_view_source),
            useUnmergedTree = true,
        ).assertCountEquals(0)

        compose.onNodeWithContentDescription("Code", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(TikzTestTags.DIAGRAM_CANVAS, useUnmergedTree = true).assertCountEquals(0)

        compose.onNodeWithContentDescription(
            activity.getString(R.string.code_block_preview),
            useUnmergedTree = true,
        ).performClick()
        waitForTag(TikzTestTags.DIAGRAM_CANVAS)
    }

    @Test
    fun exportCacheMissShowsSourceWithoutProgressOrHeader() {
        mountContent(darkMode = false, exportContext = true) {
            HighlightCodeBlock(
                code = """\begin{tikzpicture}\missingExportCommand\end{tikzpicture}""",
                language = "tikz",
                completeCodeBlock = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        compose.onNodeWithTag(TikzTestTags.SOURCE_VIEW, useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithTag(TikzTestTags.COMPILING, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag(TikzTestTags.TOOLBAR, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Code", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun exportContextHidesToolbarAndRendersCachedDiagramSynchronously() {
        val cachedCode = """\begin{tikzpicture}\draw (0,0) -- (1,1);\end{tikzpicture}"""
        val sampleSvg = """<svg xmlns="http://www.w3.org/2000/svg" width="120" height="80" viewBox="0 0 120 80"><rect width="120" height="80" fill="white"/><line x1="10" y1="70" x2="110" y2="10" stroke="black" stroke-width="2"/></svg>"""
        TikzSvgCache.put(activity, cachedCode, sampleSvg)

        mountContent(darkMode = false, exportContext = true) {
            TikzJax(code = cachedCode, modifier = Modifier.fillMaxWidth())
        }

        // Frame-1 synchronous cache hit must be present immediately without waiting for IO.
        compose.onNodeWithTag(TikzTestTags.DIAGRAM_CANVAS, useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithTag(TikzTestTags.TOOLBAR, useUnmergedTree = true).assertCountEquals(0)
    }
}
