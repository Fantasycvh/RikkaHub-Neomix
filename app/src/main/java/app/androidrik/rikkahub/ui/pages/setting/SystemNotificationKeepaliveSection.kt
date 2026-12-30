package app.androidrik.rikkahub.ui.pages.setting

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.DisplaySetting
import app.androidrik.rikkahub.ui.components.ui.CardGroupScope
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch

/**
 * SPEC IA-RoundA §2.3：「通知与后台保活」折叠成员（原通知页 3 开关 + 悬浮窗权限提示 + 常规页后台保活组）。
 * 权限状态、保活开关本地态与生命周期刷新由宿主页面持有，这里只发纯值与回调。
 */
internal fun CardGroupScope.notificationKeepaliveFoldItems(
    displaySetting: DisplaySetting,
    onUpdateDisplaySetting: ((DisplaySetting) -> DisplaySetting) -> Unit,
    notificationPermissionGranted: Boolean,
    onRequestNotificationPermission: () -> Unit,
    canDrawOverlays: Boolean,
    onRequestOverlayPermission: () -> Unit,
    keepAliveEnabled: Boolean,
    keepAliveNotificationGranted: Boolean,
    keepAliveBatteryIgnored: Boolean,
    onToggleKeepAlive: (Boolean) -> Unit,
    onRequestBatteryOptimization: () -> Unit,
) {
    item(
        anchorId = "system.notification_message_generated",
        headlineContent = { Text(stringResource(R.string.setting_display_page_notification_message_generated)) },
        supportingContent = { Text(stringResource(R.string.setting_display_page_notification_message_generated_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.enableNotificationOnMessageGeneration,
                onCheckedChange = { enabled ->
                    if (enabled && !notificationPermissionGranted) {
                        onRequestNotificationPermission()
                    }
                    onUpdateDisplaySetting { current -> current.copy(enableNotificationOnMessageGeneration = enabled) }
                },
            )
        },
    )
    if (displaySetting.enableNotificationOnMessageGeneration) {
        item(
            anchorId = "system.live_update_notification",
            headlineContent = { Text(stringResource(R.string.setting_display_page_live_update_notification)) },
            supportingContent = { Text(stringResource(R.string.setting_display_page_live_update_notification_desc)) },
            trailingContent = {
                Switch(
                    checked = displaySetting.enableLiveUpdateNotification,
                    onCheckedChange = { enabled ->
                        onUpdateDisplaySetting { current -> current.copy(enableLiveUpdateNotification = enabled) }
                    },
                )
            },
        )
    }
    item(
        anchorId = "system.floating_chat_window",
        headlineContent = { Text(stringResource(R.string.setting_page_preferences_notification_floating_window)) },
        supportingContent = { Text(stringResource(R.string.setting_page_preferences_notification_floating_window_desc)) },
        trailingContent = {
            Switch(
                checked = displaySetting.enableFloatingChatWindow,
                onCheckedChange = { enabled ->
                    if (enabled && !canDrawOverlays) onRequestOverlayPermission()
                    onUpdateDisplaySetting { current -> current.copy(enableFloatingChatWindow = enabled) }
                },
            )
        },
    )
    if (displaySetting.enableFloatingChatWindow && !canDrawOverlays) {
        item(
            onClick = onRequestOverlayPermission,
            headlineContent = { Text(stringResource(R.string.setting_page_preferences_notification_overlay_permission)) },
            supportingContent = { Text(stringResource(R.string.setting_page_preferences_notification_overlay_permission_desc)) },
        )
    }

    item(
        anchorId = "system.keep_alive",
        headlineContent = { Text(stringResource(R.string.setting_keep_alive_title)) },
        supportingContent = { Text(stringResource(R.string.setting_keep_alive_desc)) },
        trailingContent = {
            Switch(
                checked = keepAliveEnabled,
                onCheckedChange = onToggleKeepAlive,
            )
        },
    )
    if (keepAliveEnabled && !keepAliveNotificationGranted) {
        item(
            headlineContent = {
                Text(
                    stringResource(R.string.setting_keep_alive_notification_missing),
                    color = MaterialTheme.colorScheme.error,
                )
            },
        )
    }
    if (keepAliveEnabled && keepAliveNotificationGranted && !keepAliveBatteryIgnored) {
        item(
            onClick = onRequestBatteryOptimization,
            headlineContent = { Text(stringResource(R.string.setting_keep_alive_battery_request)) },
        )
    }
    if (keepAliveEnabled && keepAliveBatteryIgnored) {
        item(
            headlineContent = { Text(stringResource(R.string.setting_keep_alive_battery_ok)) },
        )
    }
}
