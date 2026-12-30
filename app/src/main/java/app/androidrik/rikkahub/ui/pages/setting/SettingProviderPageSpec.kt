package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val providerPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingProvider,
        pageTitleRes = R.string.setting_provider_page_title,
        anchorIds = setOf("SettingProvider.top", "provider.add_provider"),
        items = listOf(
            SettingItemSpec(
                id = "provider.page_overview",
                title = R.string.setting_provider_page_title,
                keywords = SettingSearchKeywordData.KW_B5_PROVIDER_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingProvider,
                    anchorId = "SettingProvider.top",
                    fallbackAnchorId = "SettingProvider.top",
                ),
            ),
            SettingItemSpec(
                id = "provider.add_provider",
                title = R.string.setting_provider_page_add_provider,
                keywords = SettingSearchKeywordData.KW_B5_PROVIDER_ADD_PROVIDER,
                target = SettingDestination(
                    route = Screen.SettingProvider,
                    anchorId = "provider.add_provider",
                    fallbackAnchorId = "SettingProvider.top",
                ),
            ),
        ),
    )
}
