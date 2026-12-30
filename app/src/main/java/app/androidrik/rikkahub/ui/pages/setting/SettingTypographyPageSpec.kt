package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.OcrBackend
import app.androidrik.rikkahub.ui.pages.setting.search.SettingAdvancedSection
import app.androidrik.rikkahub.ui.pages.setting.search.SettingDestination
import app.androidrik.rikkahub.ui.pages.setting.search.SettingItemSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingPageSpec
import app.androidrik.rikkahub.ui.pages.setting.search.SettingSearchKeywordData

/** SPEC IA-RoundA §2.4 / §6.3 / §7.1：页面 canonical 搜索目录声明（与所有权台账逐键对齐）。 */
val typographyPageSpec: SettingPageSpec by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
    SettingPageSpec(
        route = Screen.SettingAppearanceTypography,
        pageTitleRes = R.string.setting_appearance_typography_title,
        folds = setOf("typography.card_density", "ui_code_display"),
        anchorIds = setOf("typography.model_add_card_scale", "typography.model_manage_card_scale", "typography.model_picker_card_scale", "typography.provider_card_scale", "ui_code_display", "SettingAppearanceTypography.top", "typography.ui_scale", "typography.export_model", "typography.chat_font_family", "typography.custom_font", "typography.font_split_cjk", "typography.font_split_latin", "typography.font_size", "typography.code_font_size", "typography.terminal_font_size", "typography.html_cards", "typography.code_auto_preview", "typography.chart_backend", "typography.max_active_html_cards", "typography.allow_external_resources", "typography.visual_guidance", "typography.card_interaction", "typography.card_community_compat", "typography.code_auto_wrap", "typography.code_auto_collapse", "typography.show_line_numbers"),
        items = listOf(
            SettingItemSpec(
                            id = "typography.model_picker_card_scale",
                            title = R.string.setting_model_card_scale_picker,
                            keywords = SettingSearchKeywordData.KW_TYPOGRAPHY_MODEL_PICKER_CARD_SCALE,
                            target = SettingDestination(
                                route = Screen.SettingAppearanceTypography,
                                foldId = "typography.card_density",
                                anchorId = "typography.model_picker_card_scale",
                                fallbackAnchorId = "SettingAppearanceTypography.top",
                            ),
                            backingFields = setOf("DisplaySetting.modelPickerCardScale"),
                            ownershipKey = "typography.model_picker_card_scale",
                        ),
            SettingItemSpec(
                            id = "typography.model_manage_card_scale",
                            title = R.string.setting_model_card_scale_manage,
                            keywords = SettingSearchKeywordData.KW_TYPOGRAPHY_MODEL_MANAGE_CARD_SCALE,
                            target = SettingDestination(
                                route = Screen.SettingAppearanceTypography,
                                foldId = "typography.card_density",
                                anchorId = "typography.model_manage_card_scale",
                                fallbackAnchorId = "SettingAppearanceTypography.top",
                            ),
                            backingFields = setOf("DisplaySetting.modelManageCardScale"),
                            ownershipKey = "typography.model_manage_card_scale",
                        ),
            SettingItemSpec(
                            id = "typography.model_add_card_scale",
                            title = R.string.setting_model_card_scale_add,
                            keywords = SettingSearchKeywordData.KW_TYPOGRAPHY_MODEL_ADD_CARD_SCALE,
                            target = SettingDestination(
                                route = Screen.SettingAppearanceTypography,
                                foldId = "typography.card_density",
                                anchorId = "typography.model_add_card_scale",
                                fallbackAnchorId = "SettingAppearanceTypography.top",
                            ),
                            backingFields = setOf("DisplaySetting.modelAddCardScale"),
                            ownershipKey = "typography.model_add_card_scale",
                        ),
            SettingItemSpec(
                            id = "typography.provider_card_scale",
                            title = R.string.setting_model_card_scale_provider,
                            keywords = SettingSearchKeywordData.KW_TYPOGRAPHY_PROVIDER_CARD_SCALE,
                            target = SettingDestination(
                                route = Screen.SettingAppearanceTypography,
                                foldId = "typography.card_density",
                                anchorId = "typography.provider_card_scale",
                                fallbackAnchorId = "SettingAppearanceTypography.top",
                            ),
                            backingFields = setOf("DisplaySetting.providerCardScale"),
                            ownershipKey = "typography.provider_card_scale",
                        ),
            SettingItemSpec(
                id = "typography.page_overview",
                title = R.string.setting_appearance_typography_title,
                description = R.string.setting_appearance_typography_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_PAGE_OVERVIEW,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "SettingAppearanceTypography.top",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.ui_scale",
                title = R.string.setting_ui_scale_title,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_UI_SCALE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "typography.ui_scale",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.export_model",
                title = R.string.setting_display_page_export_model_title,
                description = R.string.setting_display_page_export_model_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_EXPORT_MODEL,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "typography.export_model",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.chat_font_family",
                title = R.string.setting_display_page_chat_font_family_title,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_CHAT_FONT_FAMILY,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "typography.chat_font_family",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.custom_font",
                title = R.string.setting_display_page_custom_font_title,
                description = R.string.setting_display_page_custom_font_not_imported,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_CUSTOM_FONT,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "typography.custom_font",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.font_split_cjk",
                title = R.string.setting_font_split_cjk_title,
                description = R.string.setting_font_split_slot_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_FONT_SPLIT_CJK,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "typography.font_split_cjk",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.font_split_latin",
                title = R.string.setting_font_split_latin_title,
                description = R.string.setting_font_split_slot_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_FONT_SPLIT_LATIN,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "typography.font_split_latin",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.font_size",
                title = R.string.setting_display_page_font_size_title,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_FONT_SIZE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "typography.font_size",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.code_font_size",
                title = R.string.setting_display_page_code_font_size_title,
                description = R.string.setting_display_page_code_font_size_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_CODE_FONT_SIZE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "typography.code_font_size",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.terminal_font_size",
                title = R.string.setting_display_page_terminal_font_size_title,
                description = R.string.setting_display_page_terminal_font_size_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_TERMINAL_FONT_SIZE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    anchorId = "typography.terminal_font_size",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.html_cards",
                title = R.string.setting_display_page_enable_html_cards_title,
                description = R.string.setting_display_page_enable_html_cards_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_HTML_CARDS,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.html_cards",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.code_auto_preview",
                title = R.string.setting_display_page_code_block_auto_preview_title,
                description = R.string.setting_display_page_code_block_auto_preview_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_CODE_AUTO_PREVIEW,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.code_auto_preview",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.chart_backend",
                title = R.string.setting_chart_backend,
                description = R.string.setting_chart_backend_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_CHART_BACKEND,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.chart_backend",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.max_active_html_cards",
                title = R.string.setting_display_page_max_active_html_cards_title,
                description = R.string.setting_display_page_max_active_html_cards_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_MAX_ACTIVE_HTML_CARDS,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.max_active_html_cards",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.allow_external_resources",
                title = R.string.setting_display_page_allow_card_external_resources_title,
                description = R.string.setting_display_page_allow_card_external_resources_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_ALLOW_EXTERNAL_RESOURCES,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.allow_external_resources",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.visual_guidance",
                title = R.string.visual_guidance_title,
                description = R.string.visual_guidance_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_VISUAL_GUIDANCE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.visual_guidance",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.card_interaction",
                title = R.string.setting_display_page_enable_card_interaction_title,
                description = R.string.setting_display_page_enable_card_interaction_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_CARD_INTERACTION,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.card_interaction",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.card_community_compat",
                title = R.string.setting_display_page_enable_card_community_compat_title,
                description = R.string.setting_display_page_enable_card_community_compat_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_CARD_COMMUNITY_COMPAT,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.card_community_compat",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.code_auto_wrap",
                title = R.string.setting_display_page_code_block_auto_wrap_title,
                description = R.string.setting_display_page_code_block_auto_wrap_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_CODE_AUTO_WRAP,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.code_auto_wrap",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.code_auto_collapse",
                title = R.string.setting_display_page_code_block_auto_collapse_title,
                description = R.string.setting_display_page_code_block_auto_collapse_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_CODE_AUTO_COLLAPSE,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.code_auto_collapse",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
            SettingItemSpec(
                id = "typography.show_line_numbers",
                title = R.string.setting_display_page_show_line_numbers_title,
                description = R.string.setting_display_page_show_line_numbers_desc,
                keywords = SettingSearchKeywordData.KW_B5_TYPOGRAPHY_SHOW_LINE_NUMBERS,
                target = SettingDestination(
                    route = Screen.SettingAppearanceTypography,
                    foldId = "ui_code_display",
                    anchorId = "typography.show_line_numbers",
                    fallbackAnchorId = "SettingAppearanceTypography.top",
                ),
            ),
        ),
        ownershipKeys = setOf("typography.model_picker_card_scale", "typography.model_manage_card_scale", "typography.model_add_card_scale", "typography.provider_card_scale"),
    )
}
