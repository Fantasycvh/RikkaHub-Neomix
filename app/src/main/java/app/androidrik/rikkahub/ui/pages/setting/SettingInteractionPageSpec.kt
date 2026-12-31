package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §6.3 / §6.4 / §6.5：页面 canonical 搜索目录（由 PageSpec 同源聚合，替代旧手抄索引）。 */
val interactionPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingAppearanceInteraction,
        pageTitleRes = R.string.setting_appearance_interaction_title,
        folds = setOf("ui_glass"),
        anchorIds = setOf("SettingAppearanceInteraction.top", "interaction.blur_effect", "interaction.chat_input_pill", "ui_glass", "interaction.chat_input_icon_fade", "interaction.glass_theme", "interaction.top_bar_blur", "interaction.page_glass_theme", "interaction.shell_mode"),
        items = listOf(
            SettingItemSpec(
                id = "interaction.page_overview",
                title = R.string.setting_appearance_interaction_title,
                description = R.string.setting_appearance_interaction_desc,
                keywords = SettingSearchKeywordData.KW_B5_INTERACTION_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingAppearanceInteraction,
                    anchorId = "SettingAppearanceInteraction.top",
                    fallbackAnchorId = "SettingAppearanceInteraction.top",
                ),
            ),
            SettingItemSpec(
                id = "interaction.blur_effect",
                title = R.string.setting_display_page_enable_blur_effect_title,
                description = R.string.setting_display_page_enable_blur_effect_desc,
                keywords = SettingSearchKeywordData.KW_B5_INTERACTION_BLUR_EFFECT,
                target = SettingDestination(
                    route = Screen.SettingAppearanceInteraction,
                    anchorId = "interaction.blur_effect",
                    fallbackAnchorId = "SettingAppearanceInteraction.top",
                ),
            ),
            SettingItemSpec(
                id = "interaction.chat_input_pill",
                title = R.string.setting_display_page_chat_input_pill_title,
                description = R.string.setting_display_page_chat_input_pill_desc,
                keywords = SettingSearchKeywordData.KW_B5_INTERACTION_CHAT_INPUT_PILL,
                target = SettingDestination(
                    route = Screen.SettingAppearanceInteraction,
                    foldId = "ui_glass",
                    anchorId = "interaction.chat_input_pill",
                    fallbackAnchorId = "ui_glass",
                ),
            ),
            SettingItemSpec(
                id = "interaction.chat_input_icon_fade",
                title = R.string.setting_display_page_chat_input_icon_fade_title,
                description = R.string.setting_display_page_chat_input_icon_fade_desc,
                keywords = SettingSearchKeywordData.KW_B5_INTERACTION_CHAT_INPUT_ICON_FADE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceInteraction,
                    foldId = "ui_glass",
                    anchorId = "interaction.chat_input_icon_fade",
                    fallbackAnchorId = "interaction.chat_input_pill",
                ),
                visibleWhen = { it.displaySetting.chatInputFloatingPill },
                parentSwitchTitle = R.string.setting_display_page_chat_input_pill_title,
            ),
            SettingItemSpec(
                id = "interaction.glass_theme",
                title = R.string.setting_display_page_enable_glass_theme_title,
                description = R.string.setting_display_page_enable_glass_theme_desc,
                keywords = SettingSearchKeywordData.KW_B5_INTERACTION_GLASS_THEME,
                target = SettingDestination(
                    route = Screen.SettingAppearanceInteraction,
                    foldId = "ui_glass",
                    anchorId = "interaction.glass_theme",
                    fallbackAnchorId = "ui_glass",
                ),
            ),
            SettingItemSpec(
                id = "interaction.top_bar_blur",
                title = R.string.setting_display_page_enable_top_bar_blur_title,
                description = R.string.setting_display_page_enable_top_bar_blur_desc,
                keywords = SettingSearchKeywordData.KW_B5_INTERACTION_TOP_BAR_BLUR,
                target = SettingDestination(
                    route = Screen.SettingAppearanceInteraction,
                    foldId = "ui_glass",
                    anchorId = "interaction.top_bar_blur",
                    fallbackAnchorId = "ui_glass",
                ),
            ),
            SettingItemSpec(
                id = "interaction.page_glass_theme",
                title = R.string.setting_display_page_enable_page_glass_theme_title,
                description = R.string.setting_display_page_enable_page_glass_theme_desc,
                keywords = SettingSearchKeywordData.KW_B5_INTERACTION_PAGE_GLASS_THEME,
                target = SettingDestination(
                    route = Screen.SettingAppearanceInteraction,
                    foldId = "ui_glass",
                    anchorId = "interaction.page_glass_theme",
                    fallbackAnchorId = "ui_glass",
                ),
            ),
            SettingItemSpec(
                id = "interaction.shell_mode",
                title = R.string.setting_appearance_shell_mode_title,
                description = R.string.setting_page_im_mode_desc,
                keywords = SettingSearchKeywordData.KW_B5_INTERACTION_SHELL_MODE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceInteraction,
                    anchorId = "interaction.shell_mode",
                    fallbackAnchorId = "SettingAppearanceInteraction.top",
                ),
            ),
        ),
    )
}
