package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/**
 * SPEC IA-RoundA §2.2 / §6.3 / §7.1：「聊天与输入」canonical 搜索目录。
 * ownershipKeys 覆盖台账 SettingPreferencesGeneral 全部 16 键；
 * 其中 chat.im_mode_link 为 readOnly 摘要跳转行（台账 searchableInGlobal=false），只挂锚点与 ownershipKeys，不进全局搜索 items。
 */
val chatInputPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingPreferencesGeneral,
        pageTitleRes = R.string.setting_chat_input_title,
        folds = setOf("chat.reading_details", "chat.input_mode_shell"),
        anchorIds = setOf("SettingPreferencesGeneral.top", "chat.send_on_enter", "chat.config_box", "chat.auto_scroll_mode", "chat.show_message_jumper", "chat.message_jumper_on_left", "chat.paste_long_text_as_file", "chat.paste_long_text_threshold", "chat.skip_crop_image", "chat.lazy_long_message", "chat.volume_key_scroll", "chat.volume_key_scroll_ratio", "chat.create_new_conversation_on_start", "chat.input_interaction_mode", "chat.hub_ring_double_tap", "chat.im_mode_link"),
        items = listOf(
            SettingItemSpec(
                            id = "chat.input_overview",
                            title = R.string.setting_chat_input_title,
                            description = R.string.setting_page_preferences_general_desc,
                            keywords = (SettingSearchKeywordData.KW_CHAT_INPUT_PAGE) + SettingSearchKeywordData.KW_B5_EXTRA_CHAT_INPUT_OVERVIEW,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                anchorId = "SettingPreferencesGeneral.top",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                        ),
            SettingItemSpec(
                            id = "chat.send_on_enter",
                            title = R.string.setting_display_page_send_on_enter_title,
                            description = R.string.setting_display_page_send_on_enter_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_SEND_ON_ENTER,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                anchorId = "chat.send_on_enter",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.sendOnEnter"),
                            ownershipKey = "chat.send_on_enter",
                        ),
            SettingItemSpec(
                            id = "chat.config_box",
                            title = R.string.setting_display_page_chat_config_box_title,
                            description = R.string.setting_display_page_chat_config_box_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_CONFIG_BOX,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                anchorId = "chat.config_box",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.chatInputConfigBox"),
                            ownershipKey = "chat.config_box",
                        ),
            SettingItemSpec(
                            id = "chat.auto_scroll_mode",
                            title = R.string.setting_display_page_enable_auto_scroll_title,
                            description = R.string.setting_display_page_enable_auto_scroll_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_AUTO_SCROLL_MODE,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                anchorId = "chat.auto_scroll_mode",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.chatListScrollMode", "DisplaySetting.enableAutoScroll"),
                            ownershipKey = "chat.auto_scroll_mode",
                        ),
            SettingItemSpec(
                            id = "chat.show_message_jumper",
                            title = R.string.setting_display_page_show_message_jumper_title,
                            description = R.string.setting_display_page_show_message_jumper_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_SHOW_MESSAGE_JUMPER,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                anchorId = "chat.show_message_jumper",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.showMessageJumper"),
                            ownershipKey = "chat.show_message_jumper",
                        ),
            SettingItemSpec(
                            id = "chat.message_jumper_on_left",
                            title = R.string.setting_display_page_message_jumper_position_title,
                            description = R.string.setting_display_page_message_jumper_position_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_MESSAGE_JUMPER_ON_LEFT,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                anchorId = "chat.message_jumper_on_left",
                                fallbackAnchorId = "chat.show_message_jumper",
                            ),
                            backingFields = setOf("DisplaySetting.messageJumperOnLeft"),
                            visibleWhen = { it.displaySetting.showMessageJumper },
                            parentSwitchTitle = R.string.setting_display_page_show_message_jumper_title,
                            ownershipKey = "chat.message_jumper_on_left",
                        ),
            SettingItemSpec(
                            id = "chat.paste_long_text_as_file",
                            title = R.string.setting_display_page_paste_long_text_as_file_title,
                            description = R.string.setting_display_page_paste_long_text_as_file_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_PASTE_LONG_TEXT_AS_FILE,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                anchorId = "chat.paste_long_text_as_file",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.pasteLongTextAsFile"),
                            ownershipKey = "chat.paste_long_text_as_file",
                        ),
            SettingItemSpec(
                            id = "chat.paste_long_text_threshold",
                            title = R.string.setting_display_page_paste_long_text_threshold_title,
                            keywords = SettingSearchKeywordData.KW_CHAT_PASTE_LONG_TEXT_THRESHOLD,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                anchorId = "chat.paste_long_text_threshold",
                                fallbackAnchorId = "chat.paste_long_text_as_file",
                            ),
                            backingFields = setOf("DisplaySetting.pasteLongTextThreshold"),
                            visibleWhen = { it.displaySetting.pasteLongTextAsFile },
                            parentSwitchTitle = R.string.setting_display_page_paste_long_text_as_file_title,
                            ownershipKey = "chat.paste_long_text_threshold",
                        ),
            SettingItemSpec(
                            id = "chat.skip_crop_image",
                            title = R.string.setting_display_page_skip_crop_image_title,
                            description = R.string.setting_display_page_skip_crop_image_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_SKIP_CROP_IMAGE,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                foldId = "chat.reading_details",
                                anchorId = "chat.skip_crop_image",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.skipCropImage"),
                            ownershipKey = "chat.skip_crop_image",
                        ),
            SettingItemSpec(
                            id = "chat.lazy_long_message",
                            title = R.string.setting_general_lazy_long_message_title,
                            description = R.string.setting_general_lazy_long_message_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_LAZY_LONG_MESSAGE,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                foldId = "chat.reading_details",
                                anchorId = "chat.lazy_long_message",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.enableLongMessageLazyRendering"),
                            ownershipKey = "chat.lazy_long_message",
                        ),
            SettingItemSpec(
                            id = "chat.volume_key_scroll",
                            title = R.string.setting_display_page_volume_key_scroll_title,
                            description = R.string.setting_display_page_volume_key_scroll_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_VOLUME_KEY_SCROLL,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                foldId = "chat.reading_details",
                                anchorId = "chat.volume_key_scroll",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.enableVolumeKeyScroll"),
                            ownershipKey = "chat.volume_key_scroll",
                        ),
            SettingItemSpec(
                            id = "chat.volume_key_scroll_ratio",
                            title = R.string.setting_display_page_volume_key_scroll_ratio,
                            keywords = SettingSearchKeywordData.KW_CHAT_VOLUME_KEY_SCROLL_RATIO,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                foldId = "chat.reading_details",
                                anchorId = "chat.volume_key_scroll_ratio",
                                fallbackAnchorId = "chat.volume_key_scroll",
                            ),
                            backingFields = setOf("DisplaySetting.volumeKeyScrollRatio"),
                            visibleWhen = { it.displaySetting.enableVolumeKeyScroll },
                            parentSwitchTitle = R.string.setting_display_page_volume_key_scroll_title,
                            ownershipKey = "chat.volume_key_scroll_ratio",
                        ),
            SettingItemSpec(
                            id = "chat.create_new_conversation_on_start",
                            title = R.string.setting_display_page_create_new_conversation_on_start_title,
                            description = R.string.setting_display_page_create_new_conversation_on_start_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_CREATE_NEW_ON_START,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                foldId = "chat.reading_details",
                                anchorId = "chat.create_new_conversation_on_start",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = emptySet(),
                            ownershipKey = "chat.create_new_conversation_on_start",
                        ),
            SettingItemSpec(
                            id = "chat.input_interaction_mode",
                            title = R.string.setting_display_page_chat_input_interaction_mode_title,
                            description = R.string.setting_display_page_chat_input_interaction_mode_desc,
                            keywords = (SettingSearchKeywordData.KW_CHAT_INPUT_INTERACTION_MODE) + SettingSearchKeywordData.KW_B5_EXTRA_CHAT_INPUT_INTERACTION_MODE,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                foldId = "chat.input_mode_shell",
                                anchorId = "chat.input_interaction_mode",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.chatInputInteractionMode"),
                            ownershipKey = "chat.input_interaction_mode",
                        ),
            SettingItemSpec(
                            id = "chat.hub_ring_double_tap",
                            title = R.string.setting_display_page_hub_ring_double_tap_title,
                            description = R.string.setting_display_page_hub_ring_double_tap_desc,
                            keywords = SettingSearchKeywordData.KW_CHAT_HUB_RING_DOUBLE_TAP,
                            target = SettingDestination(
                                route = Screen.SettingPreferencesGeneral,
                                foldId = "chat.input_mode_shell",
                                anchorId = "chat.hub_ring_double_tap",
                                fallbackAnchorId = "SettingPreferencesGeneral.top",
                            ),
                            backingFields = setOf("DisplaySetting.hubRingDoubleTapEnabled"),
                            visibleWhen = { it.displaySetting.chatInputInteractionMode == ChatInputInteractionMode.HUB_RING },
                            parentSwitchTitle = R.string.setting_display_page_chat_input_interaction_mode_title,
                            ownershipKey = "chat.hub_ring_double_tap",
                        ),
        ),
        ownershipKeys = setOf(
            "chat.send_on_enter", "chat.config_box", "chat.auto_scroll_mode",
            "chat.show_message_jumper", "chat.message_jumper_on_left",
            "chat.paste_long_text_as_file", "chat.paste_long_text_threshold",
            "chat.skip_crop_image", "chat.lazy_long_message",
            "chat.volume_key_scroll", "chat.volume_key_scroll_ratio",
            "chat.create_new_conversation_on_start",
            "chat.input_interaction_mode", "chat.hub_ring_double_tap", "chat.im_mode_link",
        ),
    )
}
