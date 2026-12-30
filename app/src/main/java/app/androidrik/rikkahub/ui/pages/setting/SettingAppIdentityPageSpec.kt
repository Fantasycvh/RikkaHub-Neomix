package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val appIdentityPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingPreferencesAppIdentity,
        pageTitleRes = R.string.setting_page_preferences_app_identity,
        anchorIds = setOf("SettingPreferencesAppIdentity.top", "app_identity.display_name", "app_identity.launcher", "app_identity.shortcut"),
        items = listOf(
            SettingItemSpec(
                id = "app_identity.page_overview",
                title = R.string.setting_page_preferences_app_identity,
                keywords = SettingSearchKeywordData.KW_B5_APP_IDENTITY_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingPreferencesAppIdentity,
                    anchorId = "SettingPreferencesAppIdentity.top",
                    fallbackAnchorId = "SettingPreferencesAppIdentity.top",
                ),
            ),
            SettingItemSpec(
                id = "app_identity.display_name",
                title = R.string.setting_page_app_identity_display_name,
                description = R.string.setting_page_app_identity_display_name_desc,
                keywords = SettingSearchKeywordData.KW_B5_APP_IDENTITY_DISPLAY_NAME,
                target = SettingDestination(
                    route = Screen.SettingPreferencesAppIdentity,
                    anchorId = "app_identity.display_name",
                    fallbackAnchorId = "SettingPreferencesAppIdentity.top",
                ),
            ),
            SettingItemSpec(
                id = "app_identity.launcher",
                title = R.string.setting_page_app_identity_launcher,
                keywords = SettingSearchKeywordData.KW_B5_APP_IDENTITY_LAUNCHER,
                target = SettingDestination(
                    route = Screen.SettingPreferencesAppIdentity,
                    anchorId = "app_identity.launcher",
                    fallbackAnchorId = "SettingPreferencesAppIdentity.top",
                ),
            ),
            SettingItemSpec(
                id = "app_identity.shortcut",
                title = R.string.setting_page_app_identity_shortcut,
                description = R.string.setting_page_app_identity_shortcut_desc,
                keywords = SettingSearchKeywordData.KW_B5_APP_IDENTITY_SHORTCUT,
                target = SettingDestination(
                    route = Screen.SettingPreferencesAppIdentity,
                    anchorId = "app_identity.shortcut",
                    fallbackAnchorId = "SettingPreferencesAppIdentity.top",
                ),
            ),
        ),
    )
}
