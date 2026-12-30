package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.padding
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.ui.CardGroup

/**
 * TTS 朗读过滤与自动播报规则（自 `SettingPreferencesGeneralPage` 迁入 `SettingSpeechPage` Tab 0 顶部）。
 */
@Composable
internal fun SettingSpeechTtsRulesSection(
    displaySetting: DisplaySetting,
    onUpdateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
    modifier: Modifier = Modifier,
) {
    CardGroup(
        modifier = modifier.padding(horizontal = 8.dp),
        title = { Text(stringResource(R.string.setting_page_tts_settings)) },
    ) {
        item(anchorId = "media.tts_only_quoted", 
            headlineContent = { Text(stringResource(R.string.setting_display_page_tts_only_read_quoted_title)) },
            supportingContent = { Text(stringResource(R.string.setting_display_page_tts_only_read_quoted_desc)) },
            trailingContent = {
                Switch(
                    checked = displaySetting.ttsOnlyReadQuoted,
                    onCheckedChange = { enabled ->
                        onUpdateDisplaySetting { it.copy(ttsOnlyReadQuoted = enabled) }
                    },
                )
            },
        )
        item(anchorId = "media.tts_outside_brackets", 
            headlineContent = { Text(stringResource(R.string.setting_display_page_tts_read_outside_brackets_title)) },
            supportingContent = { Text(stringResource(R.string.setting_display_page_tts_read_outside_brackets_desc)) },
            trailingContent = {
                Switch(
                    checked = displaySetting.ttsOnlyReadOutsideBrackets,
                    onCheckedChange = { enabled ->
                        onUpdateDisplaySetting { it.copy(ttsOnlyReadOutsideBrackets = enabled) }
                    },
                )
            },
        )
        item(anchorId = "media.tts_auto_play", 
            headlineContent = { Text(stringResource(R.string.setting_display_page_auto_play_tts_title)) },
            supportingContent = { Text(stringResource(R.string.setting_display_page_auto_play_tts_desc)) },
            trailingContent = {
                Switch(
                    checked = displaySetting.autoPlayTTSAfterGeneration,
                    onCheckedChange = { enabled ->
                        onUpdateDisplaySetting { it.copy(autoPlayTTSAfterGeneration = enabled) }
                    },
                )
            },
        )
    }
}
