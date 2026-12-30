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
        anchorIds = setOf(
            "appearance.generation_size_animation",
            "appearance.app_icon_loading_indicator",
            "appearance.generation_haptic_effect",
        ),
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
        ),
        ownershipKeys = setOf(
            "appearance.generation_size_animation",
            "appearance.app_icon_loading_indicator",
            "appearance.generation_haptic_effect",
        ),
    )
}
