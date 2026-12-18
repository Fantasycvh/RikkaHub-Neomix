package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.ai.provider.ProviderGuardConfig
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.formatRemainingLockDuration
import app.androidrik.ai.provider.parseHourMinute
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val LOCK_TIME_FORMATTER = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 提供商详情页的「请求守卫（RPM / TPM / 允许时间窗 / 定时锁定）」配置卡片。
 * 所有文本输入均使用 `remember(provider.id)` 本地缓冲，避免 IME 编辑回灌抖动。
 */
@Composable
fun ProviderGuardOption(
    provider: ProviderSetting,
    onEdit: (ProviderSetting) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = provider.guardOption ?: ProviderGuardConfig()
    var rpmText by remember(provider.id) {
        mutableStateOf(current.maxRpm.takeIf { it > 0 }?.toString() ?: "")
    }
    var tpmText by remember(provider.id) {
        mutableStateOf(current.maxTpm.takeIf { it > 0 }?.toString() ?: "")
    }
    var startText by remember(provider.id) {
        mutableStateOf(current.allowedWindowStart)
    }
    var endText by remember(provider.id) {
        mutableStateOf(current.allowedWindowEnd)
    }

    fun updateGuard(updated: ProviderGuardConfig) {
        onEdit(provider.copyProvider(guardOption = updated))
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.provider_guard_title))
                    Text(
                        stringResource(R.string.provider_guard_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = current.enabled,
                    onCheckedChange = { enabled ->
                        updateGuard(current.copy(enabled = enabled))
                    },
                )
            }

            if (!current.enabled) return@Column

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = rpmText,
                    onValueChange = { raw ->
                        val digits = raw.filter(Char::isDigit).take(6)
                        rpmText = digits
                        updateGuard(current.copy(maxRpm = digits.toIntOrNull() ?: 0))
                    },
                    label = { Text(stringResource(R.string.provider_guard_rpm)) },
                    placeholder = { Text(stringResource(R.string.provider_guard_unlimited)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = tpmText,
                    onValueChange = { raw ->
                        val digits = raw.filter(Char::isDigit).take(9)
                        tpmText = digits
                        updateGuard(current.copy(maxTpm = digits.toIntOrNull() ?: 0))
                    },
                    label = { Text(stringResource(R.string.provider_guard_tpm)) },
                    placeholder = { Text(stringResource(R.string.provider_guard_unlimited)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }

            val startInvalid = startText.isNotBlank() && parseHourMinute(startText) == null
            val endInvalid = endText.isNotBlank() && parseHourMinute(endText) == null
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = startText,
                    onValueChange = { raw ->
                        startText = raw.take(5)
                        updateGuard(current.copy(allowedWindowStart = startText.trim()))
                    },
                    label = { Text(stringResource(R.string.provider_guard_window_start)) },
                    placeholder = { Text("09:00") },
                    isError = startInvalid,
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = endText,
                    onValueChange = { raw ->
                        endText = raw.take(5)
                        updateGuard(current.copy(allowedWindowEnd = endText.trim()))
                    },
                    label = { Text(stringResource(R.string.provider_guard_window_end)) },
                    placeholder = { Text("23:00") },
                    isError = endInvalid,
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            if (startInvalid || endInvalid) {
                Text(
                    text = stringResource(R.string.provider_guard_window_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.provider_guard_wait))
                    Text(
                        stringResource(R.string.provider_guard_wait_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = current.waitOnRateLimit,
                    onCheckedChange = { wait ->
                        updateGuard(current.copy(waitOnRateLimit = wait))
                    },
                )
            }

            val now = System.currentTimeMillis()
            val lockedUntil = current.lockedUntilEpochMs
            val isLocked = lockedUntil != null && lockedUntil > now
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isLocked) {
                            val formattedUntil = Instant.ofEpochMilli(lockedUntil)
                                .atZone(ZoneId.systemDefault())
                                .format(LOCK_TIME_FORMATTER)
                            stringResource(
                                R.string.provider_guard_locked_until,
                                formattedUntil,
                                formatRemainingLockDuration(lockedUntil - now),
                            )
                        } else {
                            stringResource(R.string.provider_guard_not_locked)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (isLocked) {
                        TextButton(onClick = { updateGuard(current.copy(lockedUntilEpochMs = null)) }) {
                            Text(stringResource(R.string.provider_guard_unlock_now))
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        R.string.provider_guard_lock_15m to 15 * 60_000L,
                        R.string.provider_guard_lock_1h to 60 * 60_000L,
                        R.string.provider_guard_lock_4h to 4 * 60 * 60_000L,
                        R.string.provider_guard_lock_24h to 24 * 60 * 60_000L,
                    ).forEach { (labelRes, durationMs) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                updateGuard(current.copy(lockedUntilEpochMs = System.currentTimeMillis() + durationMs))
                            },
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }
            }
        }
    }
}
