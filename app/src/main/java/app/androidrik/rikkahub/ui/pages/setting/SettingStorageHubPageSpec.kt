package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData
import app.androidrik.rikkahub.ui.pages.setting.search.StorageTab

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val storageHubPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingFiles,
        pageTitleRes = R.string.setting_page_storage_hub,
        supportedTabs = setOf(StorageTab.FILES, StorageTab.CACHE),
        anchorIds = setOf("SettingFiles.top", "storage.files_content", "storage.export_retention", "storage.folder_upload", "storage.folder_exports", "storage.cache_content", "storage.clean_cache"),
        items = listOf(
            SettingItemSpec(
                id = "storage.hub_overview",
                title = R.string.setting_page_storage_hub,
                keywords = SettingSearchKeywordData.KW_B5_STORAGE_HUB_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingFiles,
                    anchorId = "SettingFiles.top",
                    fallbackAnchorId = "SettingFiles.top",
                ),
            ),
            SettingItemSpec(
                id = "storage.files_title",
                title = R.string.setting_files_page_title,
                keywords = SettingSearchKeywordData.KW_B5_STORAGE_FILES_TITLE,
                target = SettingDestination(
                    route = Screen.SettingFiles,
                    tab = StorageTab.FILES,
                    anchorId = "storage.files_content",
                    fallbackAnchorId = "SettingFiles.top",
                ),
            ),
            SettingItemSpec(
                id = "storage.export_retention",
                title = R.string.setting_page_export_retention,
                description = R.string.setting_page_export_retention_desc,
                keywords = SettingSearchKeywordData.KW_B5_STORAGE_EXPORT_RETENTION,
                target = SettingDestination(
                    route = Screen.SettingFiles,
                    tab = StorageTab.FILES,
                    anchorId = "storage.export_retention",
                    fallbackAnchorId = "storage.files_content",
                ),
            ),
            SettingItemSpec(
                id = "storage.folder_upload",
                title = R.string.setting_files_page_folder_upload,
                keywords = SettingSearchKeywordData.KW_B5_STORAGE_FOLDER_UPLOAD,
                target = SettingDestination(
                    route = Screen.SettingFiles,
                    tab = StorageTab.FILES,
                    anchorId = "storage.folder_upload",
                    fallbackAnchorId = "storage.files_content",
                ),
            ),
            SettingItemSpec(
                id = "storage.folder_exports",
                title = R.string.setting_files_page_folder_exports,
                keywords = SettingSearchKeywordData.KW_B5_STORAGE_FOLDER_EXPORTS,
                target = SettingDestination(
                    route = Screen.SettingFiles,
                    tab = StorageTab.FILES,
                    anchorId = "storage.folder_exports",
                    fallbackAnchorId = "storage.files_content",
                ),
            ),
            SettingItemSpec(
                id = "storage.cache_page",
                title = R.string.setting_storage_page_title,
                keywords = SettingSearchKeywordData.KW_B5_STORAGE_CACHE_PAGE,
                target = SettingDestination(
                    route = Screen.SettingFiles,
                    tab = StorageTab.CACHE,
                    anchorId = "storage.cache_content",
                    fallbackAnchorId = "SettingFiles.top",
                ),
            ),
            SettingItemSpec(
                id = "storage.clean_cache",
                title = R.string.setting_files_page_clean_action,
                description = R.string.setting_files_page_clean_confirmation,
                keywords = SettingSearchKeywordData.KW_B5_STORAGE_CLEAN_CACHE,
                target = SettingDestination(
                    route = Screen.SettingFiles,
                    tab = StorageTab.CACHE,
                    anchorId = "storage.clean_cache",
                    fallbackAnchorId = "storage.cache_content",
                ),
            ),
        ),
    )
}
