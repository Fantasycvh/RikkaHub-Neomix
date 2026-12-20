package app.androidrik.rikkahub.ui.components.ui

import android.content.Intent
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.ui.overlay.DraggableOverlay
import app.androidrik.ui.overlay.OverlayAnimation
import app.androidrik.ui.overlay.OverlayPlacement
import app.androidrik.ui.overlay.OverlayWindow
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 覆盖 ui 模块自研悬浮窗与页面内可拖动浮层的核心生命周期。 */
@RunWith(AndroidJUnit4::class)
class OverlayWindowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @get:Rule
    val composeRule = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java)),
    ) { rule ->
        var activity: SketchTestHostActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    @Test
    fun draggableOverlayRendersContent() {
        composeRule.setContent {
            Box {
                DraggableOverlay(alignment = Alignment.BottomStart) {
                    Text("TTS 浮层", modifier = Modifier.testTag("tts-overlay"))
                }
            }
        }
        composeRule.onNodeWithTag("tts-overlay").assertIsDisplayed()
    }

    @Test
    fun systemOverlayShowsUpdatesHidesAndDisposes() = withOverlayPermission("allow") {
        val value = mutableStateOf(1)
        val rendered = AtomicInteger()
        var window: OverlayWindow? = null
        composeRule.runOnIdle {
            window = OverlayWindow(
                context = context,
                placement = OverlayPlacement.Top(offset = 8.dp),
                animation = OverlayAnimation.Fade,
            ) {
                Text("Overlay ${value.value}")
                SideEffect { rendered.set(value.value) }
            }.also { it.show() }
        }
        composeRule.waitUntil(10_000) { rendered.get() == 1 }
        assertTrue(window?.isShowing == true)
        composeRule.runOnIdle { value.value = 2 }
        composeRule.waitUntil(10_000) { rendered.get() == 2 }
        composeRule.runOnIdle { window?.hide() }
        composeRule.waitForIdle()
        assertFalse(window?.isShowing == true)
        composeRule.runOnIdle { window?.show() }
        composeRule.waitUntil(10_000) { window?.isShowing == true }
        composeRule.runOnIdle { window?.dispose() }
    }

    @Test
    fun freePlacementOverlayRendersAndMoves() = withOverlayPermission("allow") {
        val rendered = AtomicInteger()
        var window: OverlayWindow? = null
        composeRule.runOnIdle {
            window = OverlayWindow(
                context = context,
                placement = OverlayPlacement.Free,
            ) {
                Text("Free panel")
                SideEffect { rendered.incrementAndGet() }
            }.also { it.show() }
        }
        composeRule.waitUntil(10_000) { rendered.get() > 0 }
        composeRule.runOnIdle { window?.moveTo(24, 48) }
        assertTrue(window?.isShowing == true)
        composeRule.runOnIdle { window?.dispose() }
    }

    @Test
    fun deniedPermissionDoesNotShowOrCrash() = withOverlayPermission("deny") {
        var window: OverlayWindow? = null
        composeRule.runOnIdle {
            window = OverlayWindow(
                context = context,
                placement = OverlayPlacement.Top(offset = 8.dp),
            ) {
                Text("Denied overlay")
            }
            window?.show()
        }
        composeRule.waitForIdle()
        assertFalse(window?.isShowing == true)
        composeRule.runOnIdle { window?.dispose() }
    }

    private fun withOverlayPermission(mode: String, block: () -> Unit) {
        val command = "appops get ${context.packageName} SYSTEM_ALERT_WINDOW"
        val original = shell(command)
        val previous = Regex("SYSTEM_ALERT_WINDOW: (\\w+)").find(original)?.groupValues?.get(1) ?: "default"
        try {
            shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW $mode")
            block()
        } finally {
            shell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW $previous")
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }
}
