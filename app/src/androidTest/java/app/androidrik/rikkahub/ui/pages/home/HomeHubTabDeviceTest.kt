package app.androidrik.rikkahub.ui.pages.home

import android.content.Intent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.SketchTestHostActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real-device acceptance tests for the IM 4-Tab Hub workbench (`HomeHubTab`).
 */
@RunWith(AndroidJUnit4::class)
class HomeHubTabDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val rule = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java)),
    ) { activityRule ->
        var activity: SketchTestHostActivity? = null
        activityRule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    @Test
    fun hubTabDisplaysUsageActiveBadgeAndNavigatesAllShortcuts() {
        val navigated = mutableListOf<Screen>()
        rule.setContent {
            MaterialTheme {
                HomeHubTab(
                    todayUsage = HomeTodayUsage(requests = 12, totalTokens = 4500L, loaded = true),
                    activeTaskCount = 2,
                    taskCenterEnabled = true,
                    listState = rememberLazyListState(),
                    contentPadding = PaddingValues(0.dp),
                    onNavigate = { navigated += it },
                )
            }
        }

        val liveBadge = rule.activity.getString(R.string.home_hub_active_badge, 2)
        rule.onNodeWithText("12").assertExists()
        rule.onNodeWithText(liveBadge).assertExists()

        val expected = listOf(
            "home_hub_tile_media" to Screen.MediaCreationSessions,
            "home_hub_tile_tasks" to Screen.TaskCenter,
            "home_hub_tile_translator" to Screen.Translator,
            "home_hub_tile_history" to Screen.History,
            "home_hub_tile_favorite" to Screen.Favorite,
            "home_hub_tile_stats" to Screen.Stats,
        )
        expected.forEach { (tag, _) ->
            rule.onNodeWithTag(tag).performScrollTo().performClick()
        }
        rule.runOnIdle {
            assertEquals(expected.map { it.second }, navigated)
        }
    }

    @Test
    fun hubTabRendersCleanlyAtLargeFontScale() {
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.6f)) {
                MaterialTheme {
                    HomeHubTab(
                        todayUsage = HomeTodayUsage(requests = 128, totalTokens = 125000L, loaded = true),
                        activeTaskCount = 3,
                        taskCenterEnabled = true,
                        listState = rememberLazyListState(),
                        contentPadding = PaddingValues(0.dp),
                        onNavigate = {},
                    )
                }
            }
        }

        rule.onNodeWithTag("home_hub_tile_media").assertExists()
        rule.onNodeWithTag("home_hub_tile_tasks").assertExists()
        rule.onNodeWithTag("home_hub_tile_stats").performScrollTo().assertExists()
    }
}
