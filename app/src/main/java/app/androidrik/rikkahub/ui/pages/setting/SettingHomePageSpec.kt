package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val homePageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.Setting,
        pageTitleRes = R.string.settings,
        folds = setOf("user_profile"),
        anchorIds = setOf("Setting.top", "home.user_profile", "home.assistant", "home.models", "home.providers", "home.search_service", "home.kb", "home.extensions", "home.task_or_schedule", "home.backup"),
        items = listOf(
            SettingItemSpec(
                id = "home.page_overview",
                title = R.string.settings,
                keywords = SettingSearchKeywordData.KW_B5_HOME_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.Setting,
                    anchorId = "Setting.top",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
            SettingItemSpec(
                id = "home.user_profile",
                title = R.string.setting_page_user_profile,
                description = R.string.setting_page_user_profile_desc,
                keywords = SettingSearchKeywordData.KW_B5_HOME_USER_PROFILE,
                target = SettingDestination(
                    route = Screen.Setting,
                    foldId = "user_profile",
                    anchorId = "home.user_profile",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
            SettingItemSpec(
                id = "home.assistant",
                title = R.string.setting_page_assistant,
                description = R.string.setting_page_assistant_desc,
                keywords = SettingSearchKeywordData.KW_B5_HOME_ASSISTANT,
                target = SettingDestination(
                    route = Screen.Setting,
                    anchorId = "home.assistant",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
            SettingItemSpec(
                id = "home.models",
                title = R.string.setting_page_default_model,
                description = R.string.setting_page_default_model_desc,
                keywords = SettingSearchKeywordData.KW_B5_HOME_MODELS,
                target = SettingDestination(
                    route = Screen.Setting,
                    anchorId = "home.models",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
            SettingItemSpec(
                id = "home.providers",
                title = R.string.setting_page_providers,
                description = R.string.setting_page_providers_desc,
                keywords = SettingSearchKeywordData.KW_B5_HOME_PROVIDERS,
                target = SettingDestination(
                    route = Screen.Setting,
                    anchorId = "home.providers",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
            SettingItemSpec(
                id = "home.search_service",
                title = R.string.setting_page_search_service,
                description = R.string.setting_page_search_service_desc,
                keywords = SettingSearchKeywordData.KW_B5_HOME_SEARCH_SERVICE,
                target = SettingDestination(
                    route = Screen.Setting,
                    anchorId = "home.search_service",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
            SettingItemSpec(
                id = "home.kb",
                title = R.string.setting_page_kb,
                description = R.string.setting_page_kb_desc,
                keywords = SettingSearchKeywordData.KW_B5_HOME_KB,
                target = SettingDestination(
                    route = Screen.Setting,
                    anchorId = "home.kb",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
            SettingItemSpec(
                id = "home.extensions",
                title = R.string.extensions_page_title,
                description = R.string.setting_page_extensions_desc,
                keywords = SettingSearchKeywordData.KW_B5_HOME_EXTENSIONS,
                target = SettingDestination(
                    route = Screen.Setting,
                    anchorId = "home.extensions",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
            SettingItemSpec(
                id = "home.task_or_schedule",
                title = R.string.task_center_title,
                description = R.string.task_center_desc,
                keywords = SettingSearchKeywordData.KW_B5_HOME_TASK_OR_SCHEDULE,
                target = SettingDestination(
                    route = Screen.Setting,
                    anchorId = "home.task_or_schedule",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
            SettingItemSpec(
                id = "home.backup",
                title = R.string.setting_page_data_backup,
                description = R.string.setting_page_data_backup_desc,
                keywords = SettingSearchKeywordData.KW_B5_HOME_BACKUP,
                target = SettingDestination(
                    route = Screen.Setting,
                    anchorId = "home.backup",
                    fallbackAnchorId = "Setting.top",
                ),
            ),
        ),
    )
}
