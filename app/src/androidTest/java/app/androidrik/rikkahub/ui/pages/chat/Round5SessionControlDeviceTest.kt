package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.appEntryProvider
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupIcon
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Settings03
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real-device verification for Round 5 session override banner, permission mode lock/upgrade
 * confirmation, and Nav3 route resolution across IM/classic motion configurations.
 */
@RunWith(AndroidJUnit4::class)
class Round5SessionControlDeviceTest {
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
    fun overrideBannerResetAndConfirmedSync() {
        var resetCount = 0
        var syncCount = 0
        rule.setContent {
            MaterialTheme {
                SessionOverrideActionBanner(
                    overrideCount = 2,
                    assistantName = "Planner",
                    onResetToAssistant = { resetCount++ },
                    onSyncToAssistant = { syncCount++ },
                )
            }
        }

        val resetLabel = rule.activity.getString(R.string.session_control_reset_to_assistant)
        val syncLabel = rule.activity.getString(R.string.session_control_sync_to_assistant)
        val confirmTitle = rule.activity.getString(R.string.session_control_sync_confirm_title)

        rule.onNodeWithText(resetLabel).performClick()
        rule.runOnIdle { assertEquals(1, resetCount) }

        rule.onNodeWithText(syncLabel).performClick()
        rule.onNodeWithText(confirmTitle).assertExists()
        rule.runOnIdle { assertEquals(0, syncCount) }

        rule.onNode(hasText(syncLabel) and hasAnyAncestor(isDialog())).performClick()
        rule.runOnIdle { assertEquals(1, syncCount) }
    }

    @Test
    fun permissionModeEmptyLockedAndUpgradeRequiresConfirm() {
        var empty by mutableStateOf(true)
        var mode by mutableStateOf(SessionPermissionMode.GUARDED)
        val selected = mutableListOf<SessionPermissionMode>()

        rule.setContent {
            MaterialTheme {
                SessionPermissionModeCard(
                    mode = mode,
                    isEmptySession = empty,
                    onSelectMode = { target ->
                        selected += target
                        mode = target
                    },
                )
            }
        }

        val lockedHint = rule.activity.getString(R.string.permission_mode_empty_locked)
        val planLabel = rule.activity.getString(R.string.permission_mode_plan)
        val fullLabel = rule.activity.getString(R.string.permission_mode_full)
        val upgradeConfirm = rule.activity.getString(R.string.permission_mode_upgrade_confirm)

        rule.onNodeWithText(lockedHint).assertExists()
        rule.onNodeWithText(fullLabel).performClick()
        rule.runOnIdle { assertEquals(emptyList<SessionPermissionMode>(), selected) }
        rule.onNodeWithText(upgradeConfirm).assertDoesNotExist()

        rule.runOnIdle { empty = false }
        rule.waitForIdle()

        // Downgrading GUARDED -> PLAN must apply immediately without confirmation dialog.
        rule.onNodeWithText(planLabel).performClick()
        rule.runOnIdle {
            assertEquals(listOf(SessionPermissionMode.PLAN), selected)
            assertEquals(SessionPermissionMode.PLAN, mode)
        }
        rule.onNodeWithText(upgradeConfirm).assertDoesNotExist()

        // Upgrading PLAN -> FULL must require explicit confirmation.
        rule.onNodeWithText(fullLabel).performClick()
        rule.onNodeWithText(upgradeConfirm).assertExists()
        rule.runOnIdle { assertEquals(SessionPermissionMode.PLAN, mode) }

        rule.onNodeWithText(upgradeConfirm).performClick()
        rule.runOnIdle {
            assertEquals(listOf(SessionPermissionMode.PLAN, SessionPermissionMode.FULL), selected)
            assertEquals(SessionPermissionMode.FULL, mode)
        }
    }

    @Test
    fun appEntryProviderResolvesAllRound5RoutesOnDevice() {
        val routes = listOf(
            Screen.Home,
            Screen.Profile,
            Screen.SettingAppearance,
            Screen.SettingAppearanceMessage,
            Screen.SettingAppearanceTypography,
            Screen.SettingAppearanceInteraction,
            Screen.SettingPreferencesUI,
            Screen.SettingTheme,
            Screen.SettingGlobalSearch,
        )
        listOf(true to false, false to true).forEach { (imMode, reduceMotion) ->
            val provider = appEntryProvider(imMode = imMode, reduceMotion = reduceMotion)
            routes.forEach { route ->
                assertNotNull("Missing NavEntry for $route (imMode=$imMode, reduceMotion=$reduceMotion)", provider(route))
            }
        }
    }

    @Test
    fun cardGroupLongValueChipDoesNotSqueezeHeadlineVertically() {
        val longModel = "deepseek-ai/DeepSeek-R1-0528-Distill-Qwen-32B"
        val supporting = "配置名称、头像、模型和参数"
        val supportingWithArrow = "配置名称、头像、模型和参数（带箭头）"
        rule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    CardGroup {
                        item(
                            onClick = {},
                            leadingContent = { CardGroupIcon(HugeIcons.Settings03) },
                            headlineContent = { Text("基础设定") },
                            supportingContent = { Text(supporting) },
                            trailingValue = { CardGroupValueChip(longModel, emphasized = true) },
                        )
                        item(
                            onClick = {},
                            leadingContent = { CardGroupIcon(HugeIcons.Settings03) },
                            headlineContent = { Text("权限设定") },
                            supportingContent = { Text(supportingWithArrow) },
                            trailingValue = { CardGroupValueChip(longModel, emphasized = true) },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                        )
                    }
                }
            }
        }

        val h1Node = rule.onNodeWithText("基础设定", useUnmergedTree = true)
        val s1Node = rule.onNodeWithText(supporting, useUnmergedTree = true)
        val h2Node = rule.onNodeWithText("权限设定", useUnmergedTree = true)
        val s2Node = rule.onNodeWithText(supportingWithArrow, useUnmergedTree = true)

        val h1 = h1Node.getUnclippedBoundsInRoot()
        val s1 = s1Node.getUnclippedBoundsInRoot()
        val h2 = h2Node.getUnclippedBoundsInRoot()
        val s2 = s2Node.getUnclippedBoundsInRoot()

        val h1Layouts = mutableListOf<TextLayoutResult>()
        h1Node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(h1Layouts) }
        val h2Layouts = mutableListOf<TextLayoutResult>()
        h2Node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(h2Layouts) }

        assertTrue("Chip-only headline width too narrow: ${h1.width}", h1.width >= 60.dp)
        assertTrue("Chip-only headline height too tall (wrapped vertically): ${h1.height}", h1.height <= 36.dp)
        assertEquals("Chip-only headline should stay single line", 1, h1Layouts.firstOrNull()?.lineCount)
        assertTrue("Chip-only supporting width too narrow: ${s1.width}", s1.width >= 90.dp)

        assertTrue("Chip+arrow headline width too narrow: ${h2.width}", h2.width >= 60.dp)
        assertTrue("Chip+arrow headline height too tall (wrapped vertically): ${h2.height}", h2.height <= 36.dp)
        assertEquals("Chip+arrow headline should stay single line", 1, h2Layouts.firstOrNull()?.lineCount)
        assertTrue("Chip+arrow supporting width too narrow: ${s2.width}", s2.width >= 90.dp)
    }
}
