package app.androidrik.rikkahub.ui.components.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.security.AppLockSessionState
import app.androidrik.rikkahub.security.AppLockSetting
import app.androidrik.rikkahub.security.MAX_APP_LOCK_PIN_LENGTH
import app.androidrik.rikkahub.security.MIN_APP_LOCK_PIN_LENGTH
import app.androidrik.rikkahub.security.verifyAppLockPin
import app.androidrik.rikkahub.ui.components.ui.AppFilledTonalButton as FilledTonalButton
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import com.composables.icons.lucide.Delete
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldCheck

/**
 * 根级应用锁闸门：锁定时卸载业务内容及其独立 Dialog 窗口，保留可保存的页面状态。
 */
@Composable
fun AppLockGate(
    setting: AppLockSetting,
    content: @Composable () -> Unit,
) {
    var locked by rememberSaveable { mutableStateOf(setting.isActive) }
    var unlockedOnce by rememberSaveable { mutableStateOf(!setting.isActive) }
    var lastBackgroundAt by rememberSaveable { mutableLongStateOf(-1L) }
    var awaitingSystemAuth by remember { mutableStateOf(false) }

    val session = remember {
        AppLockSessionState(
            initialLocked = locked,
            initialUnlockedOnce = unlockedOnce,
            initialLastBackgroundAtMs = lastBackgroundAt.takeIf { it >= 0L },
        )
    }

    fun publishSession() {
        locked = session.isLocked
        unlockedOnce = session.hasUnlockedOnce
        lastBackgroundAt = session.lastBackgroundAtMs ?: -1L
    }

    LaunchedEffect(setting) {
        session.syncSetting(setting)
        publishSession()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, setting) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (!awaitingSystemAuth) {
                        session.onBackground(setting, System.currentTimeMillis())
                        publishSession()
                    }
                }
                Lifecycle.Event.ON_START -> {
                    if (!awaitingSystemAuth) {
                        session.onForeground(setting, System.currentTimeMillis())
                        publishSession()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val contentState = rememberSaveableStateHolder()
    Box(modifier = Modifier.fillMaxSize()) {
        if (locked && setting.isActive) {
            AppLockScreenOverlay(
                setting = setting,
                onSystemAuthPendingChange = { awaitingSystemAuth = it },
                onUnlocked = {
                    awaitingSystemAuth = false
                    session.unlock()
                    publishSession()
                },
            )
        } else {
            contentState.SaveableStateProvider("app-content") { content() }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun AppLockScreenOverlay(
    setting: AppLockSetting,
    onSystemAuthPendingChange: (Boolean) -> Unit,
    onUnlocked: () -> Unit,
) {
    BackHandler(enabled = true) { /* 锁定态禁止返回键绕过 */ }

    val context = LocalContext.current
    var enteredPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var failedAttempts by remember { mutableIntStateOf(0) }

    val keyguardManager = remember(context) {
        context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    }
    val canUseDeviceCredential = setting.allowDeviceCredential && (keyguardManager?.isDeviceSecure == true)

    val deviceCredentialLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        onSystemAuthPendingChange(false)
        if (result.resultCode == Activity.RESULT_OK) {
            onUnlocked()
        }
    }

    fun tryAppendDigit(digit: Char) {
        if (enteredPin.length >= MAX_APP_LOCK_PIN_LENGTH) return
        val next = enteredPin + digit
        enteredPin = next
        errorMessage = null
        if (next.length >= MIN_APP_LOCK_PIN_LENGTH && verifyAppLockPin(next, setting)) {
            enteredPin = ""
            onUnlocked()
        }
    }

    fun submitPin() {
        if (enteredPin.length < MIN_APP_LOCK_PIN_LENGTH) {
            errorMessage = context.getString(R.string.app_lock_gate_error_min_length, MIN_APP_LOCK_PIN_LENGTH)
            return
        }
        if (verifyAppLockPin(enteredPin, setting)) {
            enteredPin = ""
            errorMessage = null
            onUnlocked()
        } else {
            failedAttempts++
            enteredPin = ""
            errorMessage = context.getString(R.string.app_lock_gate_error_wrong, failedAttempts)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Lucide.Lock,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.app_lock_gate_locked_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.app_lock_gate_unlock_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(24.dp))

            // 密码圆点指示器（至少显示 4 位，超出动态扩展）
            val dotCount = maxOf(MIN_APP_LOCK_PIN_LENGTH, enteredPin.length)
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(dotCount) { index ->
                    val filled = index < enteredPin.length
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(
                                if (filled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant
                            )
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = errorMessage ?: " ",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )

            Spacer(modifier = Modifier.height(20.dp))

            val keypadRows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                keypadRows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        row.forEach { digit ->
                            KeypadDigitButton(
                                label = digit,
                                onClick = { tryAppendDigit(digit[0]) },
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            enteredPin = ""
                            errorMessage = null
                        },
                        modifier = Modifier.size(68.dp),
                    ) {
                        Text(stringResource(R.string.app_lock_gate_clear))
                    }
                    KeypadDigitButton(
                        label = "0",
                        onClick = { tryAppendDigit('0') },
                    )
                    TextButton(
                        onClick = {
                            if (enteredPin.isNotEmpty()) {
                                enteredPin = enteredPin.dropLast(1)
                                errorMessage = null
                            }
                        },
                        modifier = Modifier.size(68.dp),
                    ) {
                        Icon(imageVector = Lucide.Delete, contentDescription = stringResource(R.string.app_lock_gate_backspace))
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = ::submitPin,
                enabled = enteredPin.isNotEmpty(),
                modifier = Modifier.width(220.dp),
            ) {
                Text(stringResource(R.string.app_lock_gate_unlock))
            }

            if (canUseDeviceCredential) {
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        val intent = keyguardManager?.createConfirmDeviceCredentialIntent(
                            context.getString(R.string.app_lock_gate_system_dialog_title),
                            context.getString(R.string.app_lock_gate_system_dialog_desc),
                        )
                        if (intent != null) {
                            onSystemAuthPendingChange(true)
                            runCatching {
                                deviceCredentialLauncher.launch(intent)
                            }.onFailure {
                                onSystemAuthPendingChange(false)
                                errorMessage = context.getString(R.string.app_lock_gate_system_unavailable)
                            }
                        }
                    },
                ) {
                    Icon(
                        imageVector = Lucide.ShieldCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.app_lock_gate_use_system))
                }
            }
        }
    }
}

@Composable
private fun KeypadDigitButton(
    label: String,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        shape = CircleShape,
        modifier = Modifier.size(68.dp),
    ) {
        Text(text = label, style = MaterialTheme.typography.titleLarge)
    }
}
