package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import app.androidrik.rikkahub.ui.components.ui.PersistedIntSetting
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState

/**
 * SPEC IA-RoundA §2.4 折叠 6「重试、超时与请求兼容」：原常规页拆开的 RetrySetting 两半 + GenerationBehaviorSettings
 * + 纯净请求合回同一折叠；字段级 `vm.updateSettings { it.copy(retrySetting = ...) }` 与原写回目标一致。
 */
internal fun CardGroupScope.retryRequestCompatFoldItems(
    settings: Settings,
    vm: SettingVM,
) {
    item(
        anchorId = "model.retry.enabled",
        headlineContent = { Text(stringResource(R.string.setting_retry_title)) },
        supportingContent = { Text(stringResource(R.string.setting_retry_desc)) },
        trailingContent = {
            Switch(
                checked = settings.retrySetting.enabled,
                onCheckedChange = { enabled ->
                    vm.updateSettings { it.copy(retrySetting = it.retrySetting.copy(enabled = enabled)) }
                },
            )
        },
    )
    if (settings.retrySetting.enabled) {
        formItem(
            anchorId = "model.retry.delays",
            headlineContent = { Text(stringResource(R.string.setting_retry_delays_title)) },
            supportingContent = { Text(stringResource(R.string.setting_retry_delays_desc)) },
        ) {
            val delaysState = rememberPersistedTextFieldState(
                externalValue = settings.retrySetting.delaysSeconds.joinToString(","),
                resetKey = settings.init,
                onCommit = { text ->
                    RetrySetting.parseDelays(text)?.let { delays ->
                        vm.updateSettings {
                            it.copy(retrySetting = it.retrySetting.copy(delaysSeconds = delays))
                        }
                    }
                },
            )
            val parsed = RetrySetting.parseDelays(delaysState.text.toString())
            OutlinedTextField(
                state = delaysState,
                isError = parsed == null,
                supportingText = if (parsed == null) {
                    { Text(stringResource(R.string.setting_retry_delays_invalid)) }
                } else {
                    {
                        Text(
                            stringResource(R.string.setting_retry_delays_title) +
                                ": ${parsed.size} · " + parsed.sum().toString() + "s"
                        )
                    }
                },
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(
            anchorId = "model.retry.keep_partial",
            headlineContent = { Text(stringResource(R.string.setting_retry_keep_partial_title)) },
            supportingContent = { Text(stringResource(R.string.setting_retry_keep_partial_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.retrySetting.keepPartialOnFailure,
                    onCheckedChange = { keep ->
                        vm.updateSettings {
                            it.copy(retrySetting = it.retrySetting.copy(keepPartialOnFailure = keep))
                        }
                    },
                )
            },
        )
        item(
            anchorId = "model.retry.after_partial",
            headlineContent = { Text(stringResource(R.string.setting_retry_after_partial_title)) },
            supportingContent = { Text(stringResource(R.string.setting_retry_after_partial_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.retrySetting.retryAfterPartial,
                    onCheckedChange = { retry ->
                        vm.updateSettings {
                            it.copy(retrySetting = it.retrySetting.copy(retryAfterPartial = retry))
                        }
                    },
                )
            },
        )
        formItem(
            anchorId = "model.retry.partial_min_chars",
            headlineContent = { Text(stringResource(R.string.setting_retry_partial_chars_title)) },
            supportingContent = { Text(stringResource(R.string.setting_retry_partial_chars_desc)) },
        ) {
            val partialCharsState = rememberPersistedTextFieldState(
                externalValue = settings.retrySetting.partialOutputMinChars.toString(),
                resetKey = settings.init,
                onCommit = { text ->
                    text.toIntOrNull()?.let { parsedChars ->
                        vm.updateSettings {
                            it.copy(
                                retrySetting = it.retrySetting.copy(
                                    partialOutputMinChars = parsedChars.coerceAtLeast(1)
                                )
                            )
                        }
                    }
                },
            )
            OutlinedTextField(
                state = partialCharsState,
                inputTransformation = InputTransformation {
                    if (length > 5 || !asCharSequence().all(Char::isDigit)) {
                        revertAllChanges()
                    }
                },
                supportingText = {
                    val applied = partialCharsState.text.toString()
                        .toIntOrNull()?.coerceAtLeast(1)
                        ?: settings.retrySetting.partialOutputMinChars
                    Text(stringResource(R.string.setting_retry_partial_chars_applied, applied))
                },
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    item(
        headlineContent = {
            Text(
                text = stringResource(R.string.setting_gen_behavior_desc),
                style = MaterialTheme.typography.bodySmall,
            )
        },
    )
    formItem(anchorId = "model.retry.first_chunk_timeout") {
        PersistedIntSetting(
            label = stringResource(R.string.setting_gen_behavior_first_chunk_label),
            value = settings.retrySetting.firstChunkTimeoutSeconds,
            range = 5..600,
            resetKey = settings.init,
            onCommit = { value ->
                vm.updateSettings {
                    it.copy(retrySetting = it.retrySetting.copy(firstChunkTimeoutSeconds = value))
                }
            },
            description = stringResource(R.string.setting_gen_behavior_first_chunk_desc),
        )
    }
    formItem(anchorId = "model.retry.stream_idle_timeout") {
        PersistedIntSetting(
            label = stringResource(R.string.setting_gen_behavior_stream_idle_label),
            value = settings.retrySetting.streamIdleTimeoutSeconds,
            range = 5..600,
            resetKey = settings.init,
            onCommit = { value ->
                vm.updateSettings {
                    it.copy(retrySetting = it.retrySetting.copy(streamIdleTimeoutSeconds = value))
                }
            },
            description = stringResource(R.string.setting_gen_behavior_stream_idle_desc),
        )
    }
    item(
        anchorId = "model.retry.auto_continue_incomplete",
        headlineContent = { Text(stringResource(R.string.setting_gen_behavior_continue_incomplete)) },
        trailingContent = {
            Switch(
                checked = settings.retrySetting.autoContinueOnIncomplete,
                onCheckedChange = { value ->
                    vm.updateSettings {
                        it.copy(retrySetting = it.retrySetting.copy(autoContinueOnIncomplete = value))
                    }
                },
            )
        },
    )
    item(
        anchorId = "model.retry.auto_continue_length",
        headlineContent = { Text(stringResource(R.string.setting_gen_behavior_continue_length)) },
        supportingContent = { Text(stringResource(R.string.setting_retry_auto_continue_desc)) },
        trailingContent = {
            Switch(
                checked = settings.retrySetting.autoContinueOnLengthTruncation,
                onCheckedChange = { value ->
                    vm.updateSettings {
                        it.copy(retrySetting = it.retrySetting.copy(autoContinueOnLengthTruncation = value))
                    }
                },
            )
        },
    )
    formItem(anchorId = "model.retry.max_auto_continuations") {
        PersistedIntSetting(
            label = stringResource(R.string.setting_gen_behavior_max_continuations_label),
            value = settings.retrySetting.maxAutoContinuations,
            range = 0..20,
            resetKey = settings.init,
            onCommit = { value ->
                vm.updateSettings {
                    it.copy(retrySetting = it.retrySetting.copy(maxAutoContinuations = value))
                }
            },
            description = stringResource(R.string.setting_gen_behavior_max_continuations_desc),
        )
    }
    item(
        anchorId = "model.pure_request",
        headlineContent = { Text(stringResource(R.string.setting_pure_request)) },
        supportingContent = { Text(stringResource(R.string.setting_pure_request_desc)) },
        trailingContent = {
            Switch(
                checked = settings.pureRequestEnabled,
                onCheckedChange = { enabled ->
                    vm.updateSettings { it.copy(pureRequestEnabled = enabled) }
                },
            )
        },
    )
    if (settings.pureRequestEnabled) {
        item(
            anchorId = "model.pure_request_keep_tools",
            headlineContent = { Text(stringResource(R.string.setting_pure_request_keep_tools)) },
            supportingContent = { Text(stringResource(R.string.setting_pure_request_keep_tools_desc)) },
            trailingContent = {
                Switch(
                    checked = settings.pureRequestKeepTools,
                    onCheckedChange = { keep ->
                        vm.updateSettings { it.copy(pureRequestKeepTools = keep) }
                    },
                )
            },
        )
    }
}
