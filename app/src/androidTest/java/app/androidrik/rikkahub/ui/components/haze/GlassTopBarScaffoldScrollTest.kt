package app.androidrik.rikkahub.ui.components.haze

import android.content.Intent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Round 4 §3.1: the caller's nestedScroll modifier must survive both scaffold modes. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
class GlassTopBarScaffoldScrollTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val rule = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java)),
    ) { activityRule ->
        var activity: SketchTestHostActivity? = null
        activityRule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    @Test fun normalBarCollapses() = assertCollapses(false)
    @Test fun glassBarCollapses() = assertCollapses(true)

    private fun assertCollapses(glass: Boolean) {
        lateinit var scroll: TopAppBarScrollBehavior
        rule.setContent {
            scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
            GlassTopBarScaffold(
                displaySetting = DisplaySetting(enablePageGlassTheme = glass),
                modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
                topBar = { LargeTopAppBar(title = { Text("Title") }, scrollBehavior = scroll) },
            ) { padding ->
                LazyColumn(Modifier.fillMaxSize().testTag("rows"), contentPadding = padding) {
                    items(200) { Text("Row $it") }
                }
            }
        }
        rule.onNodeWithTag("rows").performTouchInput { swipeUp() }
        rule.runOnIdle { assertTrue(scroll.state.collapsedFraction > 0.5f) }
    }
}
