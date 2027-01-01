package app.androidrik.rikkahub.ui.components.ai

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.asr.ASRState
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.expressiveMotionTokens
import app.androidrik.rikkahub.ui.theme.zeroed
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/**
 * Verifies that switching `STANDARD` <-> `HUB_RING` and opening the radial menu in pinned mode
 * keep the persistent `TextFieldState` draft and input focus intact.
 */
@RunWith(AndroidJUnit4::class)
class HubRingImePreservationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    // Explicit target-package Intent keeps SketchTestHostActivity in-process under isolated test IDs.
    @get:Rule
    val composeRule = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java)),
    ) { activityRule ->
        var activity: SketchTestHostActivity? = null
        activityRule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    @Test
    fun releaseUsesTheLastPositionWithoutAnInterveningFrame() {
        val events = mutableListOf<String>()
        val id = Uuid.random()
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalMotionTokens provides expressiveMotionTokens().zeroed()) {
                    ChatHubRing(
                        bindings = ChatHubRingBindings(
                            conversationId = id, modelLabel = "Demo", permissionMode = SessionPermissionMode.GUARDED,
                            hasSessionOverrides = false, hasActiveRuntimeTasks = false, groupChat = false,
                            isReturnToHome = false, doubleTapEnabled = false, showFirstRunHint = false,
                            onDismissFirstRunHint = {}, onOpenIdentitySwitcher = {},
                            onOpenConfig = { events += "config" }, onOpenRuntimeConsole = { events += "runtime" },
                            onSpaceReturn = {}, onOpenSpeechSettings = {},
                        ),
                        contextUsage = null, asrState = ASRState(),
                        onOpenAttachments = { events += "tap" }, onStartVoiceSlide = { events += "start" },
                        onFinishVoiceSlide = { events += "finish" }, onCancelVoiceSlide = { events += "cancel" },
                        onStopRecordingTap = {},
                    )
                }
            }
        }
        val ring = composeRule.onNodeWithTag("chat_hub_ring")
        composeRule.mainClock.autoAdvance = false
        try {
            ring.performTouchInput { down(center); up() }
            ring.performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(HUB_RING_LONG_PRESS_MS + 100)
            ring.performTouchInput {
                moveTo(center + Offset(0f, -height * 1.5f))
                moveTo(center)
                up()
            }
            ring.performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(HUB_RING_LONG_PRESS_MS + 100)
            ring.performTouchInput {
                moveTo(center + Offset(-width * 1.5f, -height.toFloat()))
                moveTo(center + Offset(width * 1.5f, -height.toFloat()))
                up()
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.runOnIdle { assertEquals(listOf("tap", "start", "cancel", "runtime"), events) }
    }

    @Test
    fun switchingModeAndPinningRadialMenuPreserveDraftAndFocus() {
        var mode by mutableStateOf(ChatInputInteractionMode.STANDARD)
        val conversationId = Uuid.random()
        lateinit var capturedText: () -> String

        composeRule.setContent {
            val textState = rememberTextFieldState()
            capturedText = { textState.text.toString() }
            MaterialTheme {
                CompositionLocalProvider(
                    LocalMotionTokens provides expressiveMotionTokens().zeroed(),
                ) {
                    Column {
                        TextField(
                            state = textState,
                            modifier = Modifier.testTag("test_composer_input"),
                        )
                        ChatComposerActionBar(
                            interactionMode = mode,
                            hubRingBindings = ChatHubRingBindings(
                                conversationId = conversationId,
                                modelLabel = "Demo",
                                permissionMode = SessionPermissionMode.GUARDED,
                                hasSessionOverrides = false,
                                hasActiveRuntimeTasks = false,
                                groupChat = false,
                                isReturnToHome = false,
                                doubleTapEnabled = true,
                                showFirstRunHint = false,
                                onDismissFirstRunHint = {},
                                onOpenIdentitySwitcher = {},
                                onOpenConfig = {},
                                onOpenRuntimeConsole = {},
                                onSpaceReturn = {},
                                onOpenSpeechSettings = {},
                            ),
                            inputFadeItems = emptyList(),
                            inputAlwaysItems = emptyList(),
                            amplitudes = { emptyList() },
                            iconFadeHidden = false,
                            contextUsage = ContextUsage(100, 1000),
                            asrState = ASRState(),
                            loading = false,
                            hasPendingInteraction = false,
                            canSend = true,
                            onMoreClick = {},
                            onStartAsr = {},
                            onStopAsr = {},
                            onCancelAsrSlide = {},
                            onAsrNotConfigured = {},
                            onInterruptSendClick = {},
                            onSendClick = {},
                            onLongSendClick = {},
                        )
                    }
                }
            }
        }

        val input = composeRule.onNodeWithTag("test_composer_input")
        input.performClick()
        input.performTextInput("draft-keep")
        input.assertIsFocused()

        composeRule.runOnIdle { mode = ChatInputInteractionMode.HUB_RING }
        composeRule.waitForIdle()
        assertEquals("draft-keep", capturedText())
        input.assertIsFocused()

        composeRule.onNodeWithTag("chat_hub_ring").performTouchInput { longClick(durationMillis = 600L) }
        composeRule.waitForIdle()
        assertEquals("draft-keep", capturedText())
        input.assertIsFocused()
        composeRule.onNodeWithTag("hub_ring_sector_config").assertExists()

        composeRule.runOnIdle { mode = ChatInputInteractionMode.STANDARD }
        composeRule.waitForIdle()
        assertEquals("draft-keep", capturedText())
        input.assertIsFocused()

        input.performTextInput("中文草稿-keep")
        composeRule.waitForIdle()
        assertEquals("draft-keep中文草稿-keep", capturedText())
        composeRule.runOnIdle { mode = ChatInputInteractionMode.HUB_RING }
        composeRule.waitForIdle()
        assertEquals("draft-keep中文草稿-keep", capturedText())
        input.assertIsFocused()
    }
}
