package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import com.dokar.sonner.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Click the production drawer controls and verify the real Navigator's complete back stack. */
@RunWith(AndroidJUnit4::class)
class ChatDrawerNavigationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val backStack = mutableListOf<NavKey>()
    private val navigator = Navigator(backStack)

    // Explicit target-package Intent avoids AndroidX inferring the instrumentation APK as host.
    @get:Rule
    val rule = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java)),
    ) { activityRule ->
        var activity: SketchTestHostActivity? = null
        activityRule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    }

    @Test
    fun assistantCardOpensDetailAndSwitchButtonDoesNotBubble() {
        val assistant = Assistant(name = "Planner")
        var detailClicks = 0
        var switchClicks = 0
        rule.setContent {
            val toaster = rememberToasterState()
            CompositionLocalProvider(LocalToaster provides toaster) {
                MaterialTheme {
                    DrawerAssistantCard(
                        assistant = assistant,
                        modelSubtitle = "Demo Model",
                        onOpenDetail = { detailClicks++ },
                        onOpenSwitcher = { switchClicks++ },
                    )
                }
            }
        }
        rule.onNodeWithTag("drawer_assistant_switch").performClick()
        rule.runOnIdle {
            assertEquals(1, switchClicks)
            assertEquals(0, detailClicks)
        }
        rule.onNodeWithTag("drawer_assistant_card").performClick()
        rule.runOnIdle {
            assertEquals(1, detailClicks)
            assertEquals(1, switchClicks)
        }
    }

    @Test
    fun historyEntryNavigatesToHistory() {
        showTopActions()
        rule.onNodeWithText(rule.activity.getString(R.string.chat_page_history))
            .clickAndAssertDestination(Screen.History)
    }

    @Test
    fun trailingSearchNavigatesOnlyToMessageSearch() {
        showTopActions()
        // Dedicated search button on the right navigates directly to MessageSearch.
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.chat_page_search_chats))
            .clickAndAssertDestination(Screen.MessageSearch)
    }

    @Test
    fun translatorEntryNavigatesToTranslator() {
        showTopActions()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.chat_page_menu_ai_translator))
            .clickAndAssertDestination(Screen.Translator)
    }

    @Test
    fun topActionsPlaceHistoryAndTranslatorSideBySideWithSearchOnRight() {
        showTopActions()
        val historyBounds = rule.onNodeWithText(rule.activity.getString(R.string.chat_page_history))
            .fetchSemanticsNode().boundsInRoot
        val translatorBounds = rule.onNodeWithContentDescription(rule.activity.getString(R.string.chat_page_menu_ai_translator))
            .fetchSemanticsNode().boundsInRoot
        val searchBounds = rule.onNodeWithContentDescription(rule.activity.getString(R.string.chat_page_search_chats))
            .fetchSemanticsNode().boundsInRoot
        assertTrue(historyBounds.right <= translatorBounds.left)
        assertTrue(translatorBounds.right <= searchBounds.left)
    }

    @Test
    fun mediaActionNavigatesToMediaCreationSessions() {
        showBottomActions()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.media_creation_title))
            .clickAndAssertDestination(Screen.MediaCreationSessions)
    }

    @Test
    fun favoriteActionNavigatesToFavorite() {
        showBottomActions()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.favorite_page_title))
            .clickAndAssertDestination(Screen.Favorite)
    }

    @Test
    fun statsActionNavigatesToStats() {
        showBottomActions()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.chat_drawer_statistics))
            .clickAndAssertDestination(Screen.Stats)
    }

    @Test
    fun settingsActionNavigatesToSetting() {
        showBottomActions()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.settings))
            .clickAndAssertDestination(Screen.Setting)
    }

    @Test
    fun drawerChromeRendersCleanlyAtLargeFontScale() {
        val assistant = Assistant(name = "Long Assistant Name Example")
        rule.setContent {
            val base = LocalDensity.current
            val toaster = rememberToasterState()
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale = 1.6f),
                LocalToaster provides toaster,
            ) {
                MaterialTheme {
                    Column {
                        DrawerAssistantCard(
                            assistant = assistant,
                            modelSubtitle = "Long Model Subtitle",
                            onOpenDetail = {},
                            onOpenSwitcher = {},
                        )
                        DrawerActions(navController = navigator)
                        DrawerBottomActions(navController = navigator)
                    }
                }
            }
        }
        rule.onNodeWithTag("drawer_assistant_card").assertExists()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.chat_page_menu_ai_translator)).assertExists()
        rule.onNodeWithContentDescription(rule.activity.getString(R.string.settings)).assertExists()
    }

    private fun showTopActions() {
        rule.setContent {
            MaterialTheme { DrawerActions(navController = navigator) }
        }
    }

    private fun showBottomActions() {
        rule.setContent {
            MaterialTheme { DrawerBottomActions(navController = navigator) }
        }
    }

    private fun SemanticsNodeInteraction.clickAndAssertDestination(destination: Screen) {
        performClick()
        rule.runOnIdle {
            assertEquals(listOf<NavKey>(destination), backStack)
        }
    }
}
