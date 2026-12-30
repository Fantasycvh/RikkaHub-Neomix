package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val aboutPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingAbout,
        pageTitleRes = R.string.about_page_title,
        anchorIds = setOf("SettingAbout.top", "about.github", "about.license", "about.request_logs"),
        items = listOf(
            SettingItemSpec(
                id = "about.page_overview",
                title = R.string.about_page_title,
                description = R.string.setting_page_about_desc,
                keywords = SettingSearchKeywordData.KW_B5_ABOUT_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingAbout,
                    anchorId = "SettingAbout.top",
                    fallbackAnchorId = "SettingAbout.top",
                ),
            ),
            SettingItemSpec(
                id = "about.github",
                title = R.string.about_page_github,
                keywords = SettingSearchKeywordData.KW_B5_ABOUT_GITHUB,
                target = SettingDestination(
                    route = Screen.SettingAbout,
                    anchorId = "about.github",
                    fallbackAnchorId = "SettingAbout.top",
                ),
            ),
            SettingItemSpec(
                id = "about.license",
                title = R.string.about_page_license,
                keywords = SettingSearchKeywordData.KW_B5_ABOUT_LICENSE,
                target = SettingDestination(
                    route = Screen.SettingAbout,
                    anchorId = "about.license",
                    fallbackAnchorId = "SettingAbout.top",
                ),
            ),
            SettingItemSpec(
                id = "about.request_logs",
                title = R.string.setting_page_request_logs,
                description = R.string.setting_page_request_logs_desc,
                keywords = SettingSearchKeywordData.KW_B5_ABOUT_REQUEST_LOGS,
                target = SettingDestination(
                    route = Screen.SettingAbout,
                    anchorId = "about.request_logs",
                    fallbackAnchorId = "SettingAbout.top",
                ),
            ),
        ),
    )
}
