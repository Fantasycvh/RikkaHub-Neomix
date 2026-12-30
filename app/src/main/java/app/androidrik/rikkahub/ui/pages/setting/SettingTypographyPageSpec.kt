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
        folds = setOf("typography.card_density", SettingAdvancedSection.UI_CODE_DISPLAY),
        anchorIds = setOf("typography.model_add_card_scale", "typography.model_manage_card_scale", "typography.model_picker_card_scale", "typography.provider_card_scale") + setOf(SettingAdvancedSection.UI_CODE_DISPLAY),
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
        ),
        ownershipKeys = setOf("typography.model_picker_card_scale", "typography.model_manage_card_scale", "typography.model_add_card_scale", "typography.provider_card_scale"),
        coveredLegacyTitles = emptySet(),
    )
}
