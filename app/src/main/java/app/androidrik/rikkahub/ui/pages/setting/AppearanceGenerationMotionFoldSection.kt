package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope

/** SPEC IA-RoundA §2.2：自常规页迁入消息外观页的「生成动效与反馈」折叠成员（3 项 DisplaySetting 开关）。 */
internal fun CardGroupScope.appearanceGenerationMotionFoldItems(
    displaySetting: DisplaySetting,
    onUpdateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
) {
    item(
        anchorId = "appearance.generation_size_animation",
        headlineContent = { Text(stringResource(R.string.setting_general_generation_animation_title)) },
        supportingContent = { Text(stringResource(R.string.setting_general_generation_animation_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.enableGenerationSizeAnimation,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(enableGenerationSizeAnimation = enabled) }
                },
            )
        },
    )
    item(
        anchorId = "appearance.app_icon_loading_indicator",
        headlineContent = { Text(stringResource(R.string.setting_display_page_use_app_icon_style_loading_indicator_title)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_use_app_icon_style_loading_indicator_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.useAppIconStyleLoadingIndicator,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(useAppIconStyleLoadingIndicator = enabled) }
                },
            )
        },
    )
    item(
        anchorId = "appearance.generation_haptic_effect",
        headlineContent = { Text(stringResource(R.string.setting_display_page_enable_message_generation_haptic_effect_title)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_enable_message_generation_haptic_effect_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.enableMessageGenerationHapticEffect,
                onCheckedChange = { enabled ->
                    onUpdateDisplaySetting { current -> current.copy(enableMessageGenerationHapticEffect = enabled) }
                },
            )
        },
    )
}
