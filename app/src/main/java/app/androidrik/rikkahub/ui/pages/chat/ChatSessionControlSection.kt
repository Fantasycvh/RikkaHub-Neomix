package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.SettingScopeBadge
import app.androidrik.rikkahub.ui.components.ui.SettingScopeKind
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape

@Composable
internal fun sessionPermissionModeLabel(mode: SessionPermissionMode): String = when (mode) {
    SessionPermissionMode.PLAN -> stringResource(R.string.permission_mode_plan)
    SessionPermissionMode.GUARDED -> stringResource(R.string.permission_mode_guarded)
    SessionPermissionMode.FULL -> stringResource(R.string.permission_mode_full)
}

@Composable
internal fun sessionPermissionModeDescription(mode: SessionPermissionMode): String = when (mode) {
    SessionPermissionMode.PLAN -> stringResource(R.string.permission_mode_plan_desc)
    SessionPermissionMode.GUARDED -> stringResource(R.string.permission_mode_guarded_desc)
    SessionPermissionMode.FULL -> stringResource(R.string.permission_mode_full_desc)
}

@Composable
internal fun sessionPermissionModeAccentColor(mode: SessionPermissionMode): Color = when (mode) {
    SessionPermissionMode.PLAN -> MaterialTheme.colorScheme.primary
    SessionPermissionMode.GUARDED -> MaterialTheme.colorScheme.onSurfaceVariant
    SessionPermissionMode.FULL -> MaterialTheme.colorScheme.error
}

/**
 * 覆写状态操作条（仅当存在任意单聊覆写项时渲染）：
 * - 默认修改只作用于当前会话；
 * - 「恢复助手默认」一键清空 `session_overrides`；
 * - 「同步写回助手」需二次确认，避免误污染同助手其他会话。
 */
@Composable
internal fun SessionOverrideActionBanner(
    overrideCount: Int,
    assistantName: String,
    onResetToAssistant: () -> Unit,
    onSyncToAssistant: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmSync by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = appSkinRoundedShape(16f),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.session_control_override_banner_title, overrideCount),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = stringResource(R.string.session_control_override_banner_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                AppOutlinedButton(onClick = onResetToAssistant) {
                    Text(stringResource(R.string.session_control_reset_to_assistant))
                }
                AppTextButton(onClick = { confirmSync = true }) {
                    Text(stringResource(R.string.session_control_sync_to_assistant))
                }
            }
        }
    }

    if (confirmSync) {
        AlertDialog(
            onDismissRequest = { confirmSync = false },
            title = { Text(stringResource(R.string.session_control_sync_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.session_control_sync_confirm_desc,
                        assistantName.ifBlank { stringResource(R.string.assistant_page_default_assistant) },
                    )
                )
            },
            confirmButton = {
                AppTextButton(
                    onClick = {
                        confirmSync = false
                        onSyncToAssistant()
                    },
                ) {
                    Text(stringResource(R.string.session_control_sync_to_assistant))
                }
            },
            dismissButton = {
                AppTextButton(onClick = { confirmSync = false }) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            },
        )
    }
}

/**
 * 会话级权限三档卡片（`PLAN / GUARDED / FULL`）：
 * - 空会话锁档（发送首条消息前不可切换，防无感知全放行）；
 * - 升档弹一次风险确认，降档免确认并立即终止在跑生成。
 */
@Composable
internal fun SessionPermissionModeCard(
    mode: SessionPermissionMode,
    isEmptySession: Boolean,
    onSelectMode: (SessionPermissionMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingUpgrade by remember { mutableStateOf<SessionPermissionMode?>(null) }

    val handleSelect: (SessionPermissionMode) -> Unit = { target ->
        when {
            isEmptySession || target == mode -> Unit
            mode.isUpgradeTo(target) -> pendingUpgrade = target
            else -> onSelectMode(target)
        }
    }

    CardGroup(modifier = modifier) {
        item(
            headlineContent = { Text(stringResource(R.string.permission_mode_title)) },
            supportingContent = {
                // CardGroup/ListItem supportingContent 只渲染首个直接子节点，多块内容必包 Column。
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingScopeBadge(kind = SettingScopeKind.SESSION_LOCAL)
                    SegmentedPill(
                        options = SessionPermissionMode.entries,
                        selectedOption = mode,
                        onOptionSelected = handleSelect,
                        optionToString = { sessionPermissionModeLabel(it) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isEmptySession,
                    )
                    Text(
                        text = if (isEmptySession) {
                            stringResource(R.string.permission_mode_empty_locked)
                        } else {
                            sessionPermissionModeDescription(mode)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isEmptySession) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            sessionPermissionModeAccentColor(mode)
                        },
                    )
                }
            },
        )
    }

    pendingUpgrade?.let { target ->
        SessionPermissionUpgradeDialog(
            targetMode = target,
            onConfirm = {
                pendingUpgrade = null
                onSelectMode(target)
            },
            onDismiss = { pendingUpgrade = null },
        )
    }
}

/** 升档风险确认弹窗（权限卡片与 `/guarded` `/full` 斜杠命令共用）。 */
@Composable
internal fun SessionPermissionUpgradeDialog(
    targetMode: SessionPermissionMode,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val targetLabel = sessionPermissionModeLabel(targetMode)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.permission_mode_upgrade_title, targetLabel)) },
        text = { Text(stringResource(R.string.permission_mode_upgrade_desc)) },
        confirmButton = {
            AppTextButton(onClick = onConfirm) {
                Text(stringResource(R.string.permission_mode_upgrade_confirm))
            }
        },
        dismissButton = {
            AppTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.chat_page_cancel))
            }
        },
    )
}
