package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/**
 * SPEC IA-RoundA §2.2 / §6.3：消息外观页 canonical 搜索目录（本轮先承接自常规页迁入的 3 个生成动效键，
 * 其余消息外观行暂保留 legacy 条目直至 B5 全量切流，故 ownershipKeys 为台账子集）。
 */
val appearanceMessagePageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingAppearanceMessage,
        pageTitleRes = R.string.setting_appearance_message_title,
        folds = setOf("appearance.generation_motion"),
        anchorIds = setOf("appearance.generation_size_animation", "appearance.app_icon_loading_indicator", "appearance.generation_haptic_effect", "SettingAppearanceMessage.top", "appearance.skin_section", "appearance.chat_appearance_section", "appearance.show_user_avatar", "appearance.show_assistant_bubble", "appearance.bubble_opacity", "appearance.model_icon", "appearance.model_name", "appearance.generation_source", "appearance.datetime_in_message", "appearance.token_usage", "appearance.thinking_content", "appearance.whole_turn_folding", "appearance.auto_collapse_thinking", "appearance.latex_rendering"),
        items = listOf(
            SettingItemSpec(
                            id = "appearance.generation_size_animation",
                            title = R.string.setting_general_generation_animation_title,
                            description = R.string.setting_general_generation_animation_desc,
                            keywords = SettingSearchKeywordData.KW_APPEARANCE_GENERATION_SIZE_ANIMATION,
                            target = SettingDestination(
                                route = Screen.SettingAppearanceMessage,
                                foldId = "appearance.generation_motion",
                                anchorId = "appearance.generation_size_animation",
                                fallbackAnchorId = "SettingAppearanceMessage.top",
                            ),
                            backingFields = setOf("DisplaySetting.enableGenerationSizeAnimation"),
                            ownershipKey = "appearance.generation_size_animation",
                        ),
            SettingItemSpec(
                            id = "appearance.app_icon_loading_indicator",
                            title = R.string.setting_display_page_use_app_icon_style_loading_indicator_title,
                            description = R.string.setting_display_page_use_app_icon_style_loading_indicator_desc,
                            keywords = SettingSearchKeywordData.KW_APPEARANCE_APP_ICON_LOADING,
                            target = SettingDestination(
                                route = Screen.SettingAppearanceMessage,
                                foldId = "appearance.generation_motion",
                                anchorId = "appearance.app_icon_loading_indicator",
                                fallbackAnchorId = "SettingAppearanceMessage.top",
                            ),
                            backingFields = setOf("DisplaySetting.useAppIconStyleLoadingIndicator"),
                            ownershipKey = "appearance.app_icon_loading_indicator",
                        ),
            SettingItemSpec(
                            id = "appearance.generation_haptic_effect",
                            title = R.string.setting_display_page_enable_message_generation_haptic_effect_title,
                            description = R.string.setting_display_page_enable_message_generation_haptic_effect_desc,
                            keywords = SettingSearchKeywordData.KW_APPEARANCE_GENERATION_HAPTIC,
                            target = SettingDestination(
                                route = Screen.SettingAppearanceMessage,
                                foldId = "appearance.generation_motion",
                                anchorId = "appearance.generation_haptic_effect",
                                fallbackAnchorId = "SettingAppearanceMessage.top",
                            ),
                            backingFields = setOf("DisplaySetting.enableMessageGenerationHapticEffect"),
                            ownershipKey = "appearance.generation_haptic_effect",
                        ),
            SettingItemSpec(
                id = "appearance.page_overview",
                title = R.string.setting_appearance_message_title,
                description = R.string.setting_appearance_message_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "SettingAppearanceMessage.top",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.skin_section",
                title = R.string.setting_design_language_title,
                description = R.string.setting_skin_global_desc_1,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_SKIN_SECTION,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.skin_section",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.chat_appearance_section",
                title = R.string.setting_chat_appearance_title,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_CHAT_APPEARANCE_SECTION,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.chat_appearance_section",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.show_user_avatar",
                title = R.string.setting_display_page_show_user_avatar_title,
                description = R.string.setting_display_page_show_user_avatar_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_SHOW_USER_AVATAR,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.show_user_avatar",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.show_assistant_bubble",
                title = R.string.setting_display_page_show_assistant_bubble_title,
                description = R.string.setting_display_page_show_assistant_bubble_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_SHOW_ASSISTANT_BUBBLE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.show_assistant_bubble",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.bubble_opacity",
                title = R.string.setting_display_page_bubble_opacity_title,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_BUBBLE_OPACITY,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.bubble_opacity",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.model_icon",
                title = R.string.setting_display_page_chat_list_model_icon_title,
                description = R.string.setting_display_page_chat_list_model_icon_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_MODEL_ICON,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.model_icon",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.model_name",
                title = R.string.setting_display_page_show_model_name_title,
                description = R.string.setting_display_page_show_model_name_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_MODEL_NAME,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.model_name",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.generation_source",
                title = R.string.setting_display_page_show_generation_source_title,
                description = R.string.setting_display_page_show_generation_source_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_GENERATION_SOURCE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.generation_source",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.datetime_in_message",
                title = R.string.setting_display_page_show_datetime_in_message_title,
                description = R.string.setting_display_page_show_datetime_in_message_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_DATETIME_IN_MESSAGE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.datetime_in_message",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.token_usage",
                title = R.string.setting_display_page_show_token_usage_title,
                description = R.string.setting_display_page_show_token_usage_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_TOKEN_USAGE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.token_usage",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.thinking_content",
                title = R.string.setting_display_page_show_thinking_content_title,
                description = R.string.setting_display_page_show_thinking_content_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_THINKING_CONTENT,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.thinking_content",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.whole_turn_folding",
                title = R.string.setting_display_page_whole_turn_folding_title,
                description = R.string.setting_display_page_whole_turn_folding_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_WHOLE_TURN_FOLDING,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.whole_turn_folding",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.auto_collapse_thinking",
                title = R.string.setting_display_page_auto_collapse_thinking_title,
                description = R.string.setting_display_page_auto_collapse_thinking_taken_over,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_AUTO_COLLAPSE_THINKING,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.auto_collapse_thinking",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
            SettingItemSpec(
                id = "appearance.latex_rendering",
                title = R.string.setting_display_page_enable_latex_rendering_title,
                description = R.string.setting_display_page_enable_latex_rendering_desc,
                keywords = SettingSearchKeywordData.KW_B5_APPEARANCE_LATEX_RENDERING,
                target = SettingDestination(
                    route = Screen.SettingAppearanceMessage,
                    anchorId = "appearance.latex_rendering",
                    fallbackAnchorId = "SettingAppearanceMessage.top",
                ),
            ),
        ),
        ownershipKeys = setOf(
            "appearance.generation_size_animation",
            "appearance.app_icon_loading_indicator",
            "appearance.generation_haptic_effect",
        ),
    )
}
