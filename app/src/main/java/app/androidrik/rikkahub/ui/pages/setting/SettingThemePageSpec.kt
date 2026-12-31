package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val themePageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingTheme,
        pageTitleRes = R.string.setting_page_theme_setting,
        anchorIds = setOf("SettingTheme.top", "theme.dynamic_color", "theme.amoled_dark", "theme.preset_list", "theme.import_theme", "theme.add_theme"),
        items = listOf(
            SettingItemSpec(
                id = "theme.page_overview",
                title = R.string.setting_page_theme_setting,
                keywords = SettingSearchKeywordData.KW_B5_THEME_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingTheme,
                    anchorId = "SettingTheme.top",
                    fallbackAnchorId = "SettingTheme.top",
                ),
            ),
            SettingItemSpec(
                id = "theme.dynamic_color",
                title = R.string.setting_page_dynamic_color,
                description = R.string.setting_page_dynamic_color_desc,
                keywords = SettingSearchKeywordData.KW_B5_THEME_DYNAMIC_COLOR,
                target = SettingDestination(
                    route = Screen.SettingTheme,
                    anchorId = "theme.dynamic_color",
                    fallbackAnchorId = "SettingTheme.top",
                ),
            ),
            SettingItemSpec(
                id = "theme.amoled_dark",
                title = R.string.setting_display_page_amoled_dark_mode_title,
                description = R.string.setting_display_page_amoled_dark_mode_desc,
                keywords = SettingSearchKeywordData.KW_B5_THEME_AMOLED_DARK,
                target = SettingDestination(
                    route = Screen.SettingTheme,
                    anchorId = "theme.amoled_dark",
                    fallbackAnchorId = "SettingTheme.top",
                ),
            ),
            SettingItemSpec(
                id = "theme.preset_list",
                title = R.string.setting_theme_page_preset_themes,
                keywords = SettingSearchKeywordData.KW_B5_THEME_PRESET_LIST,
                target = SettingDestination(
                    route = Screen.SettingTheme,
                    anchorId = "theme.preset_list",
                    fallbackAnchorId = "theme.dynamic_color",
                ),
                visibleWhen = { !it.dynamicColor },
                parentSwitchTitle = R.string.setting_page_dynamic_color,
            ),
            SettingItemSpec(
                id = "theme.import_theme",
                title = R.string.setting_theme_page_import_theme,
                keywords = SettingSearchKeywordData.KW_B5_THEME_IMPORT_THEME,
                target = SettingDestination(
                    route = Screen.SettingTheme,
                    anchorId = "theme.import_theme",
                    fallbackAnchorId = "theme.dynamic_color",
                ),
                visibleWhen = { !it.dynamicColor },
                parentSwitchTitle = R.string.setting_page_dynamic_color,
            ),
            SettingItemSpec(
                id = "theme.add_theme",
                title = R.string.setting_theme_page_add_theme,
                keywords = SettingSearchKeywordData.KW_B5_THEME_ADD_THEME,
                target = SettingDestination(
                    route = Screen.SettingTheme,
                    anchorId = "theme.add_theme",
                    fallbackAnchorId = "theme.dynamic_color",
                ),
                visibleWhen = { !it.dynamicColor },
                parentSwitchTitle = R.string.setting_page_dynamic_color,
            ),
        ),
    )
}
