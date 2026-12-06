package app.androidrik.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.androidrik.asr.ASRState
import app.androidrik.asr.ASRStatus
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.ui.components.message.CollapsibleTranslationText
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.expressiveMotionTokens
import org.junit.Rule
import org.junit.Test

class ChatLoadingMotionDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<SketchTestHostActivity>()

    @Test fun visibleLoadingControlsSupportZeroAndNonzeroDurations() {
        val duration = mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMotionTokens provides expressiveMotionTokens().copy(slowMs = duration.intValue)) {
                Column {
                    AsrButton(ASRState(status = ASRStatus.Connecting)) {}
                    CollapsibleTranslationText(stringResource(R.string.translating)) {}
                }
            }
        }
        for (ms in listOf(0, 180, 0)) {
            rule.runOnIdle { duration.intValue = ms }
            rule.mainClock.advanceTimeBy(600)
            rule.onNodeWithText(rule.activity.getString(R.string.translating)).assertIsDisplayed()
        }
    }
}
