package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.ProxyType
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val networkPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingPreferencesNetwork,
        pageTitleRes = R.string.setting_page_preferences_network,
        anchorIds = setOf("SettingPreferencesNetwork.top", "network.user_agent", "network.proxy", "network.proxy_host", "network.proxy_port", "network.proxy_username", "network.proxy_password"),
        items = listOf(
            SettingItemSpec(
                id = "network.page_overview",
                title = R.string.setting_page_preferences_network,
                keywords = SettingSearchKeywordData.KW_B5_NETWORK_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingPreferencesNetwork,
                    anchorId = "SettingPreferencesNetwork.top",
                    fallbackAnchorId = "SettingPreferencesNetwork.top",
                ),
            ),
            SettingItemSpec(
                id = "network.user_agent",
                title = R.string.setting_network_user_agent_title,
                keywords = SettingSearchKeywordData.KW_B5_NETWORK_USER_AGENT,
                target = SettingDestination(
                    route = Screen.SettingPreferencesNetwork,
                    anchorId = "network.user_agent",
                    fallbackAnchorId = "SettingPreferencesNetwork.top",
                ),
            ),
            SettingItemSpec(
                id = "network.proxy",
                title = R.string.setting_network_proxy_title,
                keywords = SettingSearchKeywordData.KW_B5_NETWORK_PROXY,
                target = SettingDestination(
                    route = Screen.SettingPreferencesNetwork,
                    anchorId = "network.proxy",
                    fallbackAnchorId = "SettingPreferencesNetwork.top",
                ),
            ),
            SettingItemSpec(
                id = "network.proxy_host",
                title = R.string.setting_provider_page_proxy_host,
                keywords = SettingSearchKeywordData.KW_B5_NETWORK_PROXY_HOST,
                target = SettingDestination(
                    route = Screen.SettingPreferencesNetwork,
                    anchorId = "network.proxy_host",
                    fallbackAnchorId = "network.proxy",
                ),
                visibleWhen = { it.globalProxy.type != ProxyType.NONE },
                parentSwitchTitle = R.string.setting_network_proxy_title,
            ),
            SettingItemSpec(
                id = "network.proxy_port",
                title = R.string.setting_provider_page_proxy_port,
                keywords = SettingSearchKeywordData.KW_B5_NETWORK_PROXY_PORT,
                target = SettingDestination(
                    route = Screen.SettingPreferencesNetwork,
                    anchorId = "network.proxy_port",
                    fallbackAnchorId = "network.proxy",
                ),
                visibleWhen = { it.globalProxy.type != ProxyType.NONE },
                parentSwitchTitle = R.string.setting_network_proxy_title,
            ),
            SettingItemSpec(
                id = "network.proxy_username",
                title = R.string.setting_provider_page_proxy_username,
                keywords = SettingSearchKeywordData.KW_B5_NETWORK_PROXY_USERNAME,
                target = SettingDestination(
                    route = Screen.SettingPreferencesNetwork,
                    anchorId = "network.proxy_username",
                    fallbackAnchorId = "network.proxy",
                ),
                visibleWhen = { it.globalProxy.type != ProxyType.NONE },
                parentSwitchTitle = R.string.setting_network_proxy_title,
            ),
            SettingItemSpec(
                id = "network.proxy_password",
                title = R.string.setting_provider_page_proxy_password,
                keywords = SettingSearchKeywordData.KW_B5_NETWORK_PROXY_PASSWORD,
                target = SettingDestination(
                    route = Screen.SettingPreferencesNetwork,
                    anchorId = "network.proxy_password",
                    fallbackAnchorId = "network.proxy",
                ),
                visibleWhen = { it.globalProxy.type != ProxyType.NONE },
                parentSwitchTitle = R.string.setting_network_proxy_title,
            ),
        ),
    )
}
