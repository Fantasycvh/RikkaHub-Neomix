package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.GlobalSearch
import me.rerere.hugeicons.stroke.Notification01
import me.rerere.hugeicons.stroke.PaintBoard
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.hugeicons.stroke.Sun01
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.theme.AppSkinRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchBar
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.data.i18n.LanguagePackRuntime
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide

@Composable
fun SettingPreferencesPage() {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val settings = LocalSettings.current
    val skins by AppSkinRegistry.shared.skins.collectAsState()
    val langSnapshot by LanguagePackRuntime.activeSnapshot.collectAsState()
    val skinName = skins.firstOrNull { it.id == settings.displaySetting.appSkinId }?.localizedName()
        ?: stringResource(R.string.app_skin_builtin_default)
    val languageChipLabel = langSnapshot.pack?.nativeName
        ?: stringResource(R.string.language_pack_builtin_label)

    GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.setting_page_preferences))
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors)
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding + appSkinPagePadding(),
            verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing())
        ) {
            item {
                SettingSearchBar(
                    onClick = { navController.navigate(Screen.SettingGlobalSearch) },
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }

            item {
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    item(
                        onClick = { navController.navigate(Screen.SettingPreferencesTheme) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Sun01, null) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences_theme)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_theme_desc)) },
                        trailingValue = {
                            CardGroupValueChip(
                                stringResource(
                                    if (settings.dynamicColor) R.string.setting_preferences_chip_dynamic_color
                                    else R.string.setting_preferences_chip_fixed_theme
                                )
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingPreferencesNotification) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Notification01, null) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences_notification)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_notification_desc)) },
                        trailingValue = {
                            CardGroupValueChip(
                                stringResource(
                                    if (settings.displaySetting.enableNotificationOnMessageGeneration) {
                                        R.string.setting_preferences_chip_enabled
                                    } else {
                                        R.string.setting_preferences_chip_disabled
                                    }
                                ),
                                emphasized = settings.displaySetting.enableNotificationOnMessageGeneration,
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingPreferencesGeneral) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.Settings03, null) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences_general)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_general_desc)) },
                        trailingValue = {
                            CardGroupValueChip(
                                stringResource(
                                    if (settings.displaySetting.sendOnEnter) {
                                        R.string.setting_preferences_chip_enter_to_send
                                    } else {
                                        R.string.setting_preferences_chip_enter_newline
                                    }
                                )
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingPreferencesUI) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.PaintBoard, null) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences_ui)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_ui_desc)) },
                        trailingValue = { CardGroupValueChip(skinName) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingPreferencesAppIdentity) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.SmartPhone01, null) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences_app_identity)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_app_identity_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingPreferencesLanguage) },
                        leadingContent = { AppSkinListItemIcon(Lucide.Languages, null) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences_language)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_language_desc)) },
                        trailingValue = {
                            CardGroupValueChip(
                                languageChipLabel,
                                emphasized = langSnapshot.pack != null,
                            )
                        },
                    )
                    item(
                        onClick = { navController.navigate(Screen.SettingPreferencesNetwork) },
                        leadingContent = { AppSkinListItemIcon(HugeIcons.GlobalSearch, null) },
                        headlineContent = { Text(stringResource(R.string.setting_page_preferences_network)) },
                        supportingContent = { Text(stringResource(R.string.setting_page_preferences_network_desc)) },
                        trailingValue = {
                            CardGroupValueChip(
                                stringResource(
                                    if (settings.globalProxy.isConfigured) {
                                        R.string.setting_preferences_chip_configured
                                    } else {
                                        R.string.setting_preferences_chip_direct
                                    }
                                ),
                                emphasized = settings.globalProxy.isConfigured,
                            )
                        },
                    )
                }
            }
        }
    }
}
