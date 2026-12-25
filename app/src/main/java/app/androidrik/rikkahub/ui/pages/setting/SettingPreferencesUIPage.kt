package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchReveal
import org.koin.androidx.compose.koinViewModel

/**
 * Legacy route compatibility delegate for `Screen.SettingPreferencesUI`.
 * Splits live inside [SettingAppearancePage], [SettingAppearanceMessagePage],
 * [SettingAppearanceTypographyPage], and [SettingAppearanceInteractionPage].
 */
@Composable
fun SettingPreferencesUIPage(vm: SettingVM = koinViewModel()) {
    val targetSection = remember { SettingSearchReveal.peekRoute(Screen.SettingPreferencesUI) }
    when (targetSection) {
        SettingAdvancedSection.UI_GLASS -> SettingAppearanceInteractionPage(vm = vm)
        SettingAdvancedSection.UI_CODE_DISPLAY -> SettingAppearanceTypographyPage(vm = vm)
        else -> SettingAppearancePage(vm = vm)
    }
}
