package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val searchPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingSearch,
        pageTitleRes = R.string.setting_page_search_title,
        anchorIds = setOf("SettingSearch.top", "search.add_provider", "search.result_size"),
        items = listOf(
            SettingItemSpec(
                id = "search.page_overview",
                title = R.string.setting_page_search_title,
                keywords = SettingSearchKeywordData.KW_B5_SEARCH_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingSearch,
                    anchorId = "SettingSearch.top",
                    fallbackAnchorId = "SettingSearch.top",
                ),
            ),
            SettingItemSpec(
                id = "search.add_provider",
                title = R.string.setting_page_search_add_provider,
                keywords = SettingSearchKeywordData.KW_B5_SEARCH_ADD_PROVIDER,
                target = SettingDestination(
                    route = Screen.SettingSearch,
                    anchorId = "search.add_provider",
                    fallbackAnchorId = "SettingSearch.top",
                ),
            ),
            SettingItemSpec(
                id = "search.result_size",
                title = R.string.setting_page_search_result_size,
                keywords = SettingSearchKeywordData.KW_B5_SEARCH_RESULT_SIZE,
                target = SettingDestination(
                    route = Screen.SettingSearch,
                    anchorId = "search.result_size",
                    fallbackAnchorId = "SettingSearch.top",
                ),
            ),
        ),
    )
}
