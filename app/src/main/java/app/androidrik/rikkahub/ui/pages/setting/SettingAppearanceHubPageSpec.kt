package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val appearanceHubPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingAppearance,
        pageTitleRes = R.string.setting_appearance_title,
        anchorIds = setOf("SettingAppearance.top", "appearance_hub.color_mode"),
        items = listOf(
            SettingItemSpec(
                id = "appearance_hub.page_overview",
                title = R.string.setting_appearance_title,
                description = R.string.setting_appearance_entry_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_HUB_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingAppearance,
                    anchorId = "SettingAppearance.top",
                    fallbackAnchorId = "SettingAppearance.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance_hub.color_mode",
                title = R.string.setting_page_color_mode,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_HUB_COLOR_MODE,
                target = SettingDestination(
                    route = Screen.SettingAppearance,
                    anchorId = "appearance_hub.color_mode",
                    fallbackAnchorId = "SettingAppearance.top",
                ),
            ),
        ),
    )
}
