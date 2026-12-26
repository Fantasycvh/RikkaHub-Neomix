package app.androidrik.rikkahub.ui.components.richtext

import android.content.ClipData
import android.content.ClipboardManager
import android.os.ParcelFileDescriptor
import android.view.ActionMode
import android.view.Menu
import android.view.Window
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import me.rerere.bettertext.text.BetterText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale
import kotlin.uuid.Uuid

/**
 * Verifies Package 1 floating ActionMode selection-quote end-to-end on a physical device
 * in the isolated `nativeverification.debug` package.
 */
class SelectionQuoteDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: SketchTestHostActivity

    @Volatile
    private var activeActionMode: ActionMode? = null

    @Volatile
    private var activeMenuTitles: List<String> = emptyList()

    @Before
    fun launchHost() {
        check(instrumentation.targetContext.packageName == "app.androidrik.rikkahub.nativeverification.debug")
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
            val original = activity.window.callback
            activity.window.callback = object : Window.Callback by original {
                override fun onWindowStartingActionMode(
                    callback: ActionMode.Callback,
                    type: Int,
                ): ActionMode? {
                    val mode = original.onWindowStartingActionMode(callback, type)
                    if (mode != null) recordMode(mode)
                    return mode
                }

                override fun onActionModeStarted(mode: ActionMode) {
                    recordMode(mode)
                    original.onActionModeStarted(mode)
                }

                override fun onActionModeFinished(mode: ActionMode) {
                    if (activeActionMode === mode) {
                        activeActionMode = null
                    }
                    original.onActionModeFinished(mode)
                }
            }
        }
    }

    private fun recordMode(mode: ActionMode) {
        activeActionMode = mode
        activeMenuTitles = readMenuTitles(mode.menu)
    }

    private fun readMenuTitles(menu: Menu): List<String> =
        (0 until menu.size()).map { index -> menu.getItem(index).title?.toString().orEmpty() }

    @After
    fun closeHost() {
        if (::activity.isInitialized) {
            instrumentation.runOnMainSync {
                activeActionMode?.finish()
                activity.finish()
            }
        }
        compose.waitForIdle()
    }

    private fun waitForCondition(timeoutMs: Long = 10_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            compose.waitForIdle()
            if (predicate()) return
            Thread.sleep(60)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    @Test
    fun floatingActionModeQuotesSelectionWithGroupWithoutMutatingClipboard() {
        val msgId = Uuid.random()
        val expectedGroup = MessageSelectionGroup(msgId, "text:0")
        val fullText = "Alpha beta gamma delta epsilon zeta"
        var capturedGroup: Any? = null
        var capturedText: String? = null

        val clipboard = activity.getSystemService(ClipboardManager::class.java)
        instrumentation.runOnMainSync {
            clipboard.setPrimaryClip(ClipData.newPlainText("sentinel", "SENTINEL_CLIP_KEEP"))
            activity.setContent {
                MaterialTheme {
                    SharedSelectableContent(
                        documentText = { fullText },
                        onQuoteSelection = { group, selected ->
                            capturedGroup = group
                            capturedText = selected
                        },
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
                            SelectableContent(group = expectedGroup) {
                                BetterText(
                                    text = fullText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp)
                                        .testTag("quote_target"),
                                )
                            }
                        }
                    }
                }
            }
        }

        compose.waitForIdle()
        compose.onNodeWithTag("quote_target").performTouchInput {
            longClick(Offset(centerLeft.x + width * 0.25f, centerY))
        }

        val copyLabel = activity.getString(android.R.string.copy)
        val quoteLabel = activity.getString(R.string.chat_message_quote_and_ask)
        waitForCondition {
            val mode = activeActionMode ?: return@waitForCondition false
            var titles: List<String> = emptyList()
            instrumentation.runOnMainSync { titles = readMenuTitles(mode.menu) }
            titles.contains(copyLabel) && titles.contains(quoteLabel)
        }

        instrumentation.runOnMainSync {
            val mode = requireNotNull(activeActionMode)
            val menu = mode.menu
            val quoteItem = (0 until menu.size())
                .map { menu.getItem(it) }
                .first { it.title?.toString() == quoteLabel }
            assertTrue(menu.performIdentifierAction(quoteItem.itemId, 0))
        }

        waitForCondition { capturedText != null && activeActionMode == null }
        assertEquals(expectedGroup, capturedGroup)
        val selected = requireNotNull(capturedText)
        assertTrue("Selected text was blank", selected.isNotBlank())
        assertTrue(
            "Expected '$selected' to come from '$fullText'",
            fullText.lowercase(Locale.ROOT).contains(selected.trim().lowercase(Locale.ROOT)),
        )
        assertNotNull(clipboard.primaryClip)
        assertEquals(
            "Clipboard must remain untouched on quote action",
            "SENTINEL_CLIP_KEEP",
            clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
        )
    }

    @Test
    fun disallowedGroupOmitsQuoteActionInRealActionMode() {
        val msgId = Uuid.random()
        val fullText = "Forbidden selection group sample words"
        var quoteCalled = false

        instrumentation.runOnMainSync {
            activity.setContent {
                MaterialTheme {
                    SharedSelectableContent(
                        documentText = { fullText },
                        onQuoteSelection = { _, _ -> quoteCalled = true },
                        canQuoteGroup = { false },
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
                            SelectableContent(group = MessageSelectionGroup(msgId, "text:0")) {
                                Text(
                                    text = "",
                                )
                                BetterText(
                                    text = fullText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp)
                                        .testTag("quote_blocked_target"),
                                )
                            }
                        }
                    }
                }
            }
        }

        compose.waitForIdle()
        compose.onNodeWithTag("quote_blocked_target").performTouchInput {
            longClick(Offset(centerLeft.x + width * 0.25f, centerY))
        }

        val copyLabel = activity.getString(android.R.string.copy)
        val quoteLabel = activity.getString(R.string.chat_message_quote_and_ask)
        waitForCondition {
            val mode = activeActionMode ?: return@waitForCondition false
            var titles: List<String> = emptyList()
            instrumentation.runOnMainSync { titles = readMenuTitles(mode.menu) }
            titles.contains(copyLabel)
        }

        var finalTitles: List<String> = emptyList()
        instrumentation.runOnMainSync {
            finalTitles = readMenuTitles(requireNotNull(activeActionMode).menu)
        }
        assertFalse(
            "Disallowed group must not expose Quote & ask action: $finalTitles",
            finalTitles.contains(quoteLabel),
        )
        assertFalse(quoteCalled)
    }
}
