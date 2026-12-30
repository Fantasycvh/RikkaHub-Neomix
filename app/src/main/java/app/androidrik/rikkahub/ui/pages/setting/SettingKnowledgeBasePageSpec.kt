package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val knowledgeBasePageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingKnowledgeBase,
        pageTitleRes = R.string.setting_page_kb_title,
        anchorIds = setOf("SettingKnowledgeBase.top", "kb.add"),
        items = listOf(
            SettingItemSpec(
                id = "kb.page_overview",
                title = R.string.setting_page_kb_title,
                keywords = SettingSearchKeywordData.KW_B5_KB_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingKnowledgeBase,
                    anchorId = "SettingKnowledgeBase.top",
                    fallbackAnchorId = "SettingKnowledgeBase.top",
                ),
            ),
            SettingItemSpec(
                id = "kb.add",
                title = R.string.setting_page_kb_add,
                keywords = SettingSearchKeywordData.KW_B5_KB_ADD,
                target = SettingDestination(
                    route = Screen.SettingKnowledgeBase,
                    anchorId = "kb.add",
                    fallbackAnchorId = "SettingKnowledgeBase.top",
                ),
            ),
        ),
    )
}
