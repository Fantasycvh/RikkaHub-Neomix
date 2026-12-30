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
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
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
        title = { Text(stringResource(R.string.app_lock_title)) },
    ) {
        item(
            anchorId = "system.app_lock_enabled",
            headlineContent = { Text(stringResource(R.string.app_lock_enable)) },
            supportingContent = {
                Text(
                    if (appLock.isActive) {
                        stringResource(R.string.app_lock_enabled_desc)
                    } else {
                        stringResource(R.string.app_lock_disabled_desc)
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
                anchorId = "system.app_lock_timeout",
                headlineContent = { Text(stringResource(R.string.app_lock_timeout_title)) },
                supportingContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.app_lock_timeout_desc))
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
                anchorId = "system.app_lock_device_credential",
                headlineContent = { Text(stringResource(R.string.app_lock_device_credential)) },
                supportingContent = {
                    Text(stringResource(R.string.app_lock_device_credential_desc))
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
                headlineContent = { Text(stringResource(R.string.app_lock_change_pin)) },
                supportingContent = {
                    Text(
                        stringResource(
                            R.string.app_lock_change_pin_desc,
                            MIN_APP_LOCK_PIN_LENGTH,
                            MAX_APP_LOCK_PIN_LENGTH,
                        )
                    )
                },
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
    val context = LocalContext.current

    val title = when (mode) {
        AppLockSheetMode.SETUP -> stringResource(R.string.app_lock_sheet_setup)
        AppLockSheetMode.CHANGE_PIN -> stringResource(R.string.app_lock_sheet_change)
        AppLockSheetMode.DISABLE -> stringResource(R.string.app_lock_sheet_disable)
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
                    label = { Text(stringResource(R.string.app_lock_current_pin)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                )
            }

            if (mode == AppLockSheetMode.SETUP || mode == AppLockSheetMode.CHANGE_PIN) {
                OutlinedSecureTextField(
                    state = newPinState,
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            stringResource(
                                R.string.app_lock_new_pin,
                                MIN_APP_LOCK_PIN_LENGTH,
                                MAX_APP_LOCK_PIN_LENGTH,
                            )
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                )
                OutlinedSecureTextField(
                    state = confirmPinState,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.app_lock_confirm_pin)) },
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
                    Text(stringResource(R.string.common_cancel))
                }
                Button(
                    onClick = {
                        when (mode) {
                            AppLockSheetMode.DISABLE -> {
                                val current = currentPinState.text.toString().trim()
                                if (!verifyAppLockPin(current, currentSetting)) {
                                    errorText = context.getString(R.string.app_lock_error_current)
                                    return@Button
                                }
                                onCommit(AppLockSetting())
                                dismiss()
                            }
                            AppLockSheetMode.SETUP -> {
                                val pin = newPinState.text.toString().trim()
                                val confirm = confirmPinState.text.toString().trim()
                                if (!isValidAppLockPin(pin)) {
                                    errorText = context.getString(
                                        R.string.app_lock_error_invalid,
                                        MIN_APP_LOCK_PIN_LENGTH,
                                        MAX_APP_LOCK_PIN_LENGTH,
                                    )
                                    return@Button
                                }
                                if (pin != confirm) {
                                    errorText = context.getString(R.string.app_lock_error_mismatch)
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
                                    errorText = context.getString(R.string.app_lock_error_current)
                                    return@Button
                                }
                                val pin = newPinState.text.toString().trim()
                                val confirm = confirmPinState.text.toString().trim()
                                if (!isValidAppLockPin(pin)) {
                                    errorText = context.getString(
                                        R.string.app_lock_error_invalid,
                                        MIN_APP_LOCK_PIN_LENGTH,
                                        MAX_APP_LOCK_PIN_LENGTH,
                                    )
                                    return@Button
                                }
                                if (pin != confirm) {
                                    errorText = context.getString(R.string.app_lock_error_mismatch)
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
                    Text(
                        if (mode == AppLockSheetMode.DISABLE) stringResource(R.string.app_lock_confirm_disable)
                        else stringResource(R.string.common_save)
                    )
                }
            }
        }
    }
}

@Composable
private fun formatAppLockTimeout(seconds: Int): String = when (seconds) {
    0 -> stringResource(R.string.app_lock_timeout_immediate)
    else -> stringResource(R.string.app_lock_timeout_minutes, seconds / 60)
}
