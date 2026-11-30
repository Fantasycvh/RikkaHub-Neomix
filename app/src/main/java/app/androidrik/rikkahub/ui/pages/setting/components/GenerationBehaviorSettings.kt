package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.androidrik.ai.provider.RetrySetting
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
        Text("等待上限与续写独立于失败重试开关。续写会再次发送上下文并产生费用。")
        PersistedIntSetting("首段等待上限（秒）", setting.firstChunkTimeoutSeconds, 5..600, resetKey,
            onCommit = { value -> onUpdate { it.copy(firstChunkTimeoutSeconds = value) } },
            description = "从请求开始到收到首个流事件，默认 300 秒。", debounceMillis = debounceMillis)
        PersistedIntSetting("流中等待上限（秒）", setting.streamIdleTimeoutSeconds, 5..600, resetKey,
            onCommit = { value -> onUpdate { it.copy(streamIdleTimeoutSeconds = value) } },
            description = "收到流事件后，连续没有新事件的最长等待，默认 90 秒。", debounceMillis = debounceMillis)
        BehaviorSwitch("断流后自动续写", setting.autoContinueOnIncomplete) { value ->
            onUpdate { it.copy(autoContinueOnIncomplete = value) }
        }
        BehaviorSwitch("达到输出上限后自动续写", setting.autoContinueOnLengthTruncation) { value ->
            onUpdate { it.copy(autoContinueOnLengthTruncation = value) }
        }
        PersistedIntSetting("每轮自动续写上限", setting.maxAutoContinuations, 0..20, resetKey,
            onCommit = { value -> onUpdate { it.copy(maxAutoContinuations = value) } },
            description = "两类续写共用此额度；0 关闭自动续写，手动继续仍可使用。", debounceMillis = debounceMillis)
    }
}

@Composable
private fun BehaviorSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
