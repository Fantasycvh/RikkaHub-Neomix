package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import kotlin.math.roundToInt

/** SPEC IA-RoundA §2.4：模型/提供商卡片大小 4 滑杆迁入字体与缩放页「列表与卡片密度」折叠。 */
internal fun CardGroupScope.modelCardScaleFoldItems(
    displaySetting: DisplaySetting,
    resetKey: Any?,
    updateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
) {
    formItem(anchorId = "typography.model_picker_card_scale") {
        SliderSettingField(
            label = stringResource(R.string.setting_model_card_scale_picker),
            value = (displaySetting.modelPickerCardScale * 100).roundToInt(),
            range = MODEL_CARD_SCALE_PERCENT_RANGE,
            resetKey = resetKey,
            onValueChange = { pct ->
                updateDisplaySetting { current -> current.copy(modelPickerCardScale = pct / 100f) }
            },
        )
    }
    formItem(anchorId = "typography.model_manage_card_scale") {
        SliderSettingField(
            label = stringResource(R.string.setting_model_card_scale_manage),
            value = (displaySetting.modelManageCardScale * 100).roundToInt(),
            range = MODEL_CARD_SCALE_PERCENT_RANGE,
            resetKey = resetKey,
            onValueChange = { pct ->
                updateDisplaySetting { current -> current.copy(modelManageCardScale = pct / 100f) }
            },
        )
    }
    formItem(anchorId = "typography.model_add_card_scale") {
        SliderSettingField(
            label = stringResource(R.string.setting_model_card_scale_add),
            value = (displaySetting.modelAddCardScale * 100).roundToInt(),
            range = MODEL_CARD_SCALE_PERCENT_RANGE,
            resetKey = resetKey,
            onValueChange = { pct ->
                updateDisplaySetting { current -> current.copy(modelAddCardScale = pct / 100f) }
            },
        )
    }
    formItem(anchorId = "typography.provider_card_scale") {
        SliderSettingField(
            label = stringResource(R.string.setting_model_card_scale_provider),
            value = (displaySetting.providerCardScale * 100).roundToInt(),
            range = MODEL_CARD_SCALE_PERCENT_RANGE,
            resetKey = resetKey,
            onValueChange = { pct ->
                updateDisplaySetting { current -> current.copy(providerCardScale = pct / 100f) }
            },
        )
    }
}
