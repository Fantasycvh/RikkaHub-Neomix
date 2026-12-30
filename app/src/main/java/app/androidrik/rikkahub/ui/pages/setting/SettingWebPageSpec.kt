package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val webPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingWeb,
        pageTitleRes = R.string.setting_page_web_server,
        anchorIds = setOf("SettingWeb.top", "web.port", "web.localhost_only", "web.jwt_enable", "web.password"),
        items = listOf(
            SettingItemSpec(
                id = "web.page_overview",
                title = R.string.setting_page_web_server,
                description = R.string.setting_page_web_server_desc,
                keywords = SettingSearchKeywordData.KW_B5_WEB_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingWeb,
                    anchorId = "SettingWeb.top",
                    fallbackAnchorId = "SettingWeb.top",
                ),
            ),
            SettingItemSpec(
                id = "web.port",
                title = R.string.setting_page_web_server_port,
                description = R.string.setting_page_web_server_port_desc,
                keywords = SettingSearchKeywordData.KW_B5_WEB_PORT,
                target = SettingDestination(
                    route = Screen.SettingWeb,
                    anchorId = "web.port",
                    fallbackAnchorId = "SettingWeb.top",
                ),
            ),
            SettingItemSpec(
                id = "web.localhost_only",
                title = R.string.setting_page_web_server_localhost_only,
                description = R.string.setting_page_web_server_localhost_only_desc,
                keywords = SettingSearchKeywordData.KW_B5_WEB_LOCALHOST_ONLY,
                target = SettingDestination(
                    route = Screen.SettingWeb,
                    anchorId = "web.localhost_only",
                    fallbackAnchorId = "SettingWeb.top",
                ),
            ),
            SettingItemSpec(
                id = "web.jwt_enable",
                title = R.string.setting_page_web_server_jwt_enable,
                description = R.string.setting_page_web_server_jwt_enable_desc,
                keywords = SettingSearchKeywordData.KW_B5_WEB_JWT_ENABLE,
                target = SettingDestination(
                    route = Screen.SettingWeb,
                    anchorId = "web.jwt_enable",
                    fallbackAnchorId = "SettingWeb.top",
                ),
            ),
            SettingItemSpec(
                id = "web.password",
                title = R.string.setting_page_web_server_password,
                description = R.string.setting_page_web_server_password_desc,
                keywords = SettingSearchKeywordData.KW_B5_WEB_PASSWORD,
                target = SettingDestination(
                    route = Screen.SettingWeb,
                    anchorId = "web.password",
                    fallbackAnchorId = "SettingWeb.top",
                ),
            ),
        ),
    )
}
