package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.PersistedIntSetting
import app.androidrik.rikkahub.ui.hooks.PERSISTED_TEXT_COMMIT_DEBOUNCE_MS

/** Independent from the retry toggle; the provider override replaces this entire policy. */
@Composable
fun GenerationBehaviorSettings(
    setting: RetrySetting,
    resetKey: Any?,
    debounceMillis: Long = PERSISTED_TEXT_COMMIT_DEBOUNCE_MS,
    onUpdate: ((RetrySetting) -> RetrySetting) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.setting_gen_behavior_desc))
        PersistedIntSetting(stringResource(R.string.setting_gen_behavior_first_chunk_label), setting.firstChunkTimeoutSeconds, 5..600, resetKey,
            onCommit = { value -> onUpdate { it.copy(firstChunkTimeoutSeconds = value) } },
            description = stringResource(R.string.setting_gen_behavior_first_chunk_desc), debounceMillis = debounceMillis)
        PersistedIntSetting(stringResource(R.string.setting_gen_behavior_stream_idle_label), setting.streamIdleTimeoutSeconds, 5..600, resetKey,
            onCommit = { value -> onUpdate { it.copy(streamIdleTimeoutSeconds = value) } },
            description = stringResource(R.string.setting_gen_behavior_stream_idle_desc), debounceMillis = debounceMillis)
        BehaviorSwitch(stringResource(R.string.setting_gen_behavior_continue_incomplete), setting.autoContinueOnIncomplete) { value ->
            onUpdate { it.copy(autoContinueOnIncomplete = value) }
        }
        BehaviorSwitch(stringResource(R.string.setting_gen_behavior_continue_length), setting.autoContinueOnLengthTruncation) { value ->
            onUpdate { it.copy(autoContinueOnLengthTruncation = value) }
        }
        PersistedIntSetting(stringResource(R.string.setting_gen_behavior_max_continuations_label), setting.maxAutoContinuations, 0..20, resetKey,
            onCommit = { value -> onUpdate { it.copy(maxAutoContinuations = value) } },
            description = stringResource(R.string.setting_gen_behavior_max_continuations_desc), debounceMillis = debounceMillis)
    }
}

@Composable
private fun BehaviorSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
