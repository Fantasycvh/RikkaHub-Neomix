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
import androidx.compose.material3.Switch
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
                    Text("请求守卫（限流与锁定）")
                    Text(
                        "限制 RPM/TPM、允许时段或定时锁定该供应商",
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
                    label = { Text("RPM 上限") },
                    placeholder = { Text("不限") },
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
                    label = { Text("TPM 上限") },
                    placeholder = { Text("不限") },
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
                    label = { Text("允许开始 (HH:mm)") },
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
                    label = { Text("允许结束 (HH:mm)") },
                    placeholder = { Text("23:00") },
                    isError = endInvalid,
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            if (startInvalid || endInvalid) {
                Text(
                    text = "请使用 24 小时制 HH:mm 格式（支持跨午夜，如 22:00 至 06:00）",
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
                    Text("触发限流时自动等待")
                    Text(
                        "关闭后命中 RPM/TPM 将立即拦截报错（可触发备用模型降级）",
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
                            "定时锁定：已锁定至 $formattedUntil（剩 ${formatRemainingLockDuration(lockedUntil - now)}）"
                        } else {
                            "定时锁定：未锁定"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (isLocked) {
                        TextButton(onClick = { updateGuard(current.copy(lockedUntilEpochMs = null)) }) {
                            Text("立即解锁")
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        "锁 15 分钟" to 15 * 60_000L,
                        "锁 1 小时" to 60 * 60_000L,
                        "锁 4 小时" to 4 * 60 * 60_000L,
                        "锁 24 小时" to 24 * 60 * 60_000L,
                    ).forEach { (label, durationMs) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                updateGuard(current.copy(lockedUntilEpochMs = System.currentTimeMillis() + durationMs))
                            },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
    }
}
