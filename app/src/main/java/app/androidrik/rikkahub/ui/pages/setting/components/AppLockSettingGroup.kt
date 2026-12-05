package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.security.APP_LOCK_TIMEOUT_OPTIONS
import app.androidrik.rikkahub.security.AppLockSetting
import app.androidrik.rikkahub.security.MAX_APP_LOCK_PIN_LENGTH
import app.androidrik.rikkahub.security.MIN_APP_LOCK_PIN_LENGTH
import app.androidrik.rikkahub.security.createAppLockSetting
import app.androidrik.rikkahub.security.isValidAppLockPin
import app.androidrik.rikkahub.security.verifyAppLockPin
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup

private enum class AppLockSheetMode {
    SETUP,
    CHANGE_PIN,
    DISABLE,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppLockSettingGroup(
    appLock: AppLockSetting,
    onUpdate: ((AppLockSetting) -> AppLockSetting) -> Unit,
) {
    var sheetMode by remember { mutableStateOf<AppLockSheetMode?>(null) }

    CardGroup(
        modifier = Modifier.padding(horizontal = 8.dp),
        title = { Text("应用锁") },
    ) {
        item(
            headlineContent = { Text("启用应用锁") },
            supportingContent = {
                Text(
                    if (appLock.isActive) {
                        "已开启本地 PIN 锁定（不随跨设备备份迁移）"
                    } else {
                        "打开应用或切回前台超时后需验证 PIN 或系统锁屏"
                    }
                )
            },
            trailingContent = {
                Switch(
                    checked = appLock.isActive,
                    onCheckedChange = { wantEnable ->
                        if (wantEnable) {
                            if (appLock.isConfigured) {
                                onUpdate { it.copy(enabled = true) }
                            } else {
                                sheetMode = AppLockSheetMode.SETUP
                            }
                        } else {
                            if (appLock.isConfigured) {
                                sheetMode = AppLockSheetMode.DISABLE
                            } else {
                                onUpdate { AppLockSetting() }
                            }
                        }
                    },
                )
            },
        )

        if (appLock.isActive) {
            item(
                headlineContent = { Text("后台重新锁定时间") },
                supportingContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("切到后台超过此时长后，返回应用需重新验证")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            APP_LOCK_TIMEOUT_OPTIONS.forEach { seconds ->
                                FilterChip(
                                    selected = appLock.timeoutSeconds == seconds,
                                    onClick = { onUpdate { it.copy(timeoutSeconds = seconds) } },
                                    label = { Text(formatAppLockTimeout(seconds)) },
                                )
                            }
                        }
                    }
                },
            )
            item(
                headlineContent = { Text("允许系统锁屏验证") },
                supportingContent = {
                    Text("设备已启用指纹、人脸或系统密码时，可在解锁页直接调用系统验证")
                },
                trailingContent = {
                    Switch(
                        checked = appLock.allowDeviceCredential,
                        onCheckedChange = { allow ->
                            onUpdate { it.copy(allowDeviceCredential = allow) }
                        },
                    )
                },
            )
            item(
                onClick = { sheetMode = AppLockSheetMode.CHANGE_PIN },
                headlineContent = { Text("修改 PIN 码") },
                supportingContent = { Text("验证当前 PIN 后设置新的 $MIN_APP_LOCK_PIN_LENGTH–$MAX_APP_LOCK_PIN_LENGTH 位数字密码") },
            )
        }
    }

    sheetMode?.let { mode ->
        AppLockPinSheet(
            mode = mode,
            currentSetting = appLock,
            onDismiss = { sheetMode = null },
            onCommit = { updated ->
                onUpdate { updated }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppLockPinSheet(
    mode: AppLockSheetMode,
    currentSetting: AppLockSetting,
    onDismiss: () -> Unit,
    onCommit: (AppLockSetting) -> Unit,
) {
    val currentPinState = rememberTextFieldState()
    val newPinState = rememberTextFieldState()
    val confirmPinState = rememberTextFieldState()
    var errorText by remember { mutableStateOf<String?>(null) }

    val title = when (mode) {
        AppLockSheetMode.SETUP -> "设置应用锁 PIN"
        AppLockSheetMode.CHANGE_PIN -> "修改应用锁 PIN"
        AppLockSheetMode.DISABLE -> "关闭应用锁"
    }

    AppModalBottomSheet(onDismissRequest = onDismiss) { dismiss ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleLarge)

            if (mode == AppLockSheetMode.CHANGE_PIN || mode == AppLockSheetMode.DISABLE) {
                OutlinedSecureTextField(
                    state = currentPinState,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("当前 PIN 码") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                )
            }

            if (mode == AppLockSheetMode.SETUP || mode == AppLockSheetMode.CHANGE_PIN) {
                OutlinedSecureTextField(
                    state = newPinState,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("新 PIN 码（$MIN_APP_LOCK_PIN_LENGTH–$MAX_APP_LOCK_PIN_LENGTH 位数字）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                )
                OutlinedSecureTextField(
                    state = confirmPinState,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("再次输入新 PIN 码") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                )
            }

            errorText?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = dismiss) {
                    Text("取消")
                }
                Button(
                    onClick = {
                        when (mode) {
                            AppLockSheetMode.DISABLE -> {
                                val current = currentPinState.text.toString().trim()
                                if (!verifyAppLockPin(current, currentSetting)) {
                                    errorText = "当前 PIN 码不正确"
                                    return@Button
                                }
                                onCommit(AppLockSetting())
                                dismiss()
                            }
                            AppLockSheetMode.SETUP -> {
                                val pin = newPinState.text.toString().trim()
                                val confirm = confirmPinState.text.toString().trim()
                                if (!isValidAppLockPin(pin)) {
                                    errorText = "请输入 $MIN_APP_LOCK_PIN_LENGTH–$MAX_APP_LOCK_PIN_LENGTH 位纯数字 PIN"
                                    return@Button
                                }
                                if (pin != confirm) {
                                    errorText = "两次输入的 PIN 码不一致"
                                    return@Button
                                }
                                onCommit(
                                    createAppLockSetting(
                                        pin = pin,
                                        timeoutSeconds = currentSetting.timeoutSeconds,
                                        allowDeviceCredential = currentSetting.allowDeviceCredential,
                                    )
                                )
                                dismiss()
                            }
                            AppLockSheetMode.CHANGE_PIN -> {
                                val current = currentPinState.text.toString().trim()
                                if (!verifyAppLockPin(current, currentSetting)) {
                                    errorText = "当前 PIN 码不正确"
                                    return@Button
                                }
                                val pin = newPinState.text.toString().trim()
                                val confirm = confirmPinState.text.toString().trim()
                                if (!isValidAppLockPin(pin)) {
                                    errorText = "请输入 $MIN_APP_LOCK_PIN_LENGTH–$MAX_APP_LOCK_PIN_LENGTH 位纯数字 PIN"
                                    return@Button
                                }
                                if (pin != confirm) {
                                    errorText = "两次输入的 PIN 码不一致"
                                    return@Button
                                }
                                onCommit(
                                    createAppLockSetting(
                                        pin = pin,
                                        timeoutSeconds = currentSetting.timeoutSeconds,
                                        allowDeviceCredential = currentSetting.allowDeviceCredential,
                                    )
                                )
                                dismiss()
                            }
                        }
                    },
                ) {
                    Text(if (mode == AppLockSheetMode.DISABLE) "确认关闭" else "保存")
                }
            }
        }
    }
}

private fun formatAppLockTimeout(seconds: Int): String = when (seconds) {
    0 -> "立即"
    else -> "${seconds / 60} 分钟"
}
