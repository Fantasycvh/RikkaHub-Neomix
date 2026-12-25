package app.androidrik.rikkahub.ui.pages.setting.search

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingSearchIndexIntegrityTest {

    @Test
    fun `all entry ids are unique`() {
        val ids = SettingSearchIndex.entries.map { it.id }
        val duplicates = ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertTrue("Duplicate entry ids found: $duplicates", duplicates.isEmpty())
    }

    @Test
    fun `core setting routes preferences subpages and extensions subpages are indexed`() {
        val indexedRoutes = SettingSearchIndex.entries.map { it.route }.toSet()
        val requiredRoutes = listOf(
            Screen.Setting,
            Screen.SettingPreferences,
            Screen.SettingPreferencesNotification,
            Screen.SettingPreferencesGeneral,
            Screen.SettingAppearance,
            Screen.SettingAppearanceMessage,
            Screen.SettingAppearanceTypography,
            Screen.SettingAppearanceInteraction,
            Screen.SettingPreferencesAppIdentity,
            Screen.SettingPreferencesLanguage,
            Screen.SettingPreferencesNetwork,
            Screen.SettingTheme,
            Screen.SettingModels,
            Screen.SettingProvider,
            Screen.SettingMedia,
            Screen.SettingSpeech,
            Screen.SettingSearch,
            Screen.SettingKnowledgeBase,
            Screen.SettingScheduledTasks,
            Screen.SettingMemoryTrigger,
            Screen.SettingMcp,
            Screen.SettingWeb,
            Screen.SettingFiles,
            Screen.SettingStorage,
            Screen.SettingAbout,
            Screen.Extensions,
            Screen.TaskCenter,
            Screen.Plugins,
            Screen.Workspaces,
            Screen.Skills,
            Screen.SubagentPresets,
            Screen.QuickMessages,
            Screen.Prompts,
            Screen.Worldbooks,
        )
        val missing = requiredRoutes.filterNot { it in indexedRoutes }
        assertEquals("Missing routes in SettingSearchIndex: $missing", emptyList<Screen>(), missing)
    }

    @Test
    fun `preferences route does not duplicate child page titles`() {
        val childTitles = setOf(
            R.string.setting_page_preferences_theme,
            R.string.setting_page_preferences_notification,
            R.string.setting_page_preferences_general,
            R.string.setting_page_preferences_ui,
            R.string.setting_page_preferences_network,
        )
        val duplicates = SettingSearchIndex.entries.filter {
            it.route == Screen.SettingPreferences && it.title in childTitles
        }
        assertTrue("Redundant preference proxy entries found: $duplicates", duplicates.isEmpty())
    }

    @Test
    fun `all advanced sections match SettingAdvancedSection constants`() {
        val validSections = setOf(
            SettingAdvancedSection.USER_PROFILE,
            SettingAdvancedSection.UI_GLASS,
            SettingAdvancedSection.UI_CODE_DISPLAY,
            SettingAdvancedSection.MODEL_CONTEXT_LENGTH_OVERRIDE,
            SettingAdvancedSection.MODEL_OCR_BACKEND,
        )
        val invalid = SettingSearchIndex.entries.mapNotNull { entry ->
            entry.advancedSection?.takeIf { it !in validSections }?.let { "${entry.id}:$it" }
        }
        assertTrue("Unknown advancedSection values: $invalid", invalid.isEmpty())
    }

    @Test
    fun `session-only permission mode is not indexed as a global settings page item`() {
        assertTrue(
            "Session-scoped permission_mode_title must not point to global settings search",
            SettingSearchIndex.entries.none { it.title == R.string.permission_mode_title },
        )
    }

    @Test
    fun `user profile entry targets setting root with user profile reveal`() {
        val entry = SettingSearchIndex.entries.single { it.title == R.string.setting_page_user_profile }
        assertEquals(Screen.Setting, entry.route)
        assertEquals(SettingAdvancedSection.USER_PROFILE, entry.advancedSection)
    }
}
