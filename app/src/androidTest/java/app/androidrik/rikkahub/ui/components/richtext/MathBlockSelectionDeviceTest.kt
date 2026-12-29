package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.espresso.IdlingPolicies
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.context.LocalSettings
import me.rerere.bettertext.text.BetterSelectionContainer
import me.rerere.bettertext.text.BetterText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * 验证上游 fa19282c3（选区空闲不再持续重组）与 e9ced3b54（块级公式接入 BetterText 选中复制，#2441）。
 */
@RunWith(AndroidJUnit4::class)
class MathBlockSelectionDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<SketchTestHostActivity>()

    private val toolbar = FakeToolbar()
    private val clipboard = FakeClipboard()
    private var previousTimeoutMillis: Long = 60_000L

    @Before
    fun configureTimeout() {
        previousTimeoutMillis = IdlingPolicies.getMasterIdlingPolicy().idleTimeout
        IdlingPolicies.setMasterPolicyTimeout(10, TimeUnit.SECONDS)
    }

    @After
    fun restoreTimeout() {
        IdlingPolicies.setMasterPolicyTimeout(previousTimeoutMillis, TimeUnit.MILLISECONDS)
    }

    @Test
    fun selectionSettlesWithoutEndlessRecomposition() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalTextToolbar provides toolbar,
                    LocalClipboard provides clipboard,
                ) {
                    BetterSelectionContainer {
                        BetterText("Hello world")
                    }
                }
            }
        }
        compose.onNodeWithText("Hello world").performTouchInput { longClick() }
        compose.waitForIdle()
    }

    @Test
    fun longPressCopiesBlockFormulaSource() {
        setMarkdown("Before\n\n$$\nE = mc^2\n$$\n\nAfter")
        compose.onNodeWithText("$\$E = mc^2$$").longPress()
        assertEquals("$\$E = mc^2$$", copy())
    }

    @Test
    fun selectAllIncludesBlockFormula() {
        setMarkdown("Before\n\n$$\nE = mc^2\n$$\n\nAfter")
        compose.onNodeWithText("Before").longPress()
        compose.runOnIdle { toolbar.selectAll!!() }
        compose.waitForIdle()
        assertEquals("Before\n$\$E = mc^2$$\nAfter", copy())
    }

    @Test
    fun wideFormulaScrollsAndCopies() {
        val formula = (1..20).joinToString(" + ") { "x_{$it}" } + " \\tag{1}"
        setMarkdown("Before\n\n$$\n$formula\n$$\n\n$$\na = b \\tag{2}\n$$\n\nAfter")
        compose.onNodeWithText("$$$formula$$").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("$$$formula$$").longPress()
        assertEquals("$$$formula$$", copy())
    }

    private fun setMarkdown(content: String) = compose.setContent {
        MaterialTheme {
            CompositionLocalProvider(
                LocalSettings provides Settings(),
                LocalTextToolbar provides toolbar,
                LocalClipboard provides clipboard,
            ) {
                Column(Modifier.width(320.dp)) {
                    SelectableContent { MarkdownBlock(content) }
                }
            }
        }
    }

    private fun SemanticsNodeInteraction.longPress() {
        performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun copy(): String? {
        compose.runOnIdle { toolbar.copy!!() }
        compose.waitForIdle()
        return clipboard.entry?.clipData?.getItemAt(0)?.text?.toString()
    }

    private class FakeToolbar : TextToolbar {
        @Volatile
        var copy: (() -> Unit)? = null

        @Volatile
        var selectAll: (() -> Unit)? = null

        @Volatile
        override var status = TextToolbarStatus.Hidden
            private set

        override fun showMenu(
            rect: Rect,
            onCopyRequested: (() -> Unit)?,
            onPasteRequested: (() -> Unit)?,
            onCutRequested: (() -> Unit)?,
            onSelectAllRequested: (() -> Unit)?,
        ) {
            copy = onCopyRequested
            selectAll = onSelectAllRequested
            status = TextToolbarStatus.Shown
        }

        override fun hide() {
            status = TextToolbarStatus.Hidden
            copy = null
            selectAll = null
        }
    }

    private class FakeClipboard : Clipboard {
        @Volatile
        var entry: ClipEntry? = null
        override suspend fun getClipEntry() = entry
        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            entry = clipEntry
        }
    }
}
