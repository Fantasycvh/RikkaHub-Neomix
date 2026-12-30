package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupMemberOverrides
import app.androidrik.rikkahub.data.model.GroupMemoryBank
import app.androidrik.rikkahub.data.model.formatCompactTokenCount
import app.androidrik.rikkahub.data.model.summarizeGroupMemberUsage
import app.androidrik.rikkahub.ui.components.ai.ConfigTileGrid
import app.androidrik.rikkahub.ui.components.ai.ConfigTileSpec
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Codesandbox
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.SlidersHorizontal
import me.rerere.hugeicons.stroke.Tools
import me.rerere.hugeicons.stroke.UserGroup

internal fun hasGroupConfigOverrides(group: GroupChatConfig): Boolean {
    val hasMemberOverrides = group.members.any { member ->
        member.overrides != GroupMemberOverrides() ||
            member.allowedTools.isNotEmpty() ||
            member.mcpGrants.isNotEmpty() ||
            member.skillGrants.isNotEmpty() ||
            member.workspacePermissions.isNotEmpty()
    }
    return hasMemberOverrides ||
        group.memory != GroupMemoryBank() ||
        group.allowedTools.isNotEmpty() ||
        group.mcpGrants.isNotEmpty() ||
        group.skillGrants.isNotEmpty() ||
        group.workspaceEnabled
}

/**
 * 群聊统一配置面板（Batch B3，对齐单聊配置盒范式）：
 * 收纳原 `GroupChatControls` 横滚条外溢出的 6 项群配置，每项点击先收起本面板再拉起对应动作，不叠二层 Sheet。
 */
@Composable
internal fun GroupConfigSheet(
    conversation: Conversation,
    group: GroupChatConfig,
    assistants: List<Assistant>,
    busy: Boolean,
    onManage: () -> Unit,
    onParameters: () -> Unit,
    onMemory: () -> Unit,
    onCapabilities: () -> Unit,
    onWorkspace: () -> Unit,
    onCompress: () -> Unit,
    onDismiss: () -> Unit,
) {
    val overrides = group.members.firstOrNull { it.assistantId == group.selectedSpeakerId }?.overrides
        ?: GroupMemberOverrides()
    val modelScopeLabel = stringResource(
        when {
            overrides.model == null -> R.string.group_controls_scope_inherit
            overrides.model.modelId == null -> R.string.group_controls_scope_global_default
            else -> R.string.group_controls_scope_group_only
        }
    )
    val reasoningScopeLabel = stringResource(
        if (overrides.reasoning == null) R.string.group_controls_scope_inherit
        else R.string.group_controls_scope_group_only
    )
    val summaryLine = stringResource(R.string.group_controls_summary_line, modelScopeLabel, reasoningScopeLabel)
    val enabledLabel = stringResource(R.string.group_controls_status_enabled)
    val disabledLabel = stringResource(R.string.group_controls_status_disabled)

    AppModalBottomSheet(onDismissRequest = onDismiss) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.group_config_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ConfigTileGrid(
                specs = listOf(
                    ConfigTileSpec(
                        icon = HugeIcons.UserGroup,
                        label = stringResource(R.string.group_controls_members),
                        supporting = stringResource(R.string.group_controls_member_count, group.members.size),
                        enabled = !busy,
                        onClick = {
                            onDismiss()
                            onManage()
                        },
                    ),
                    ConfigTileSpec(
                        icon = HugeIcons.SlidersHorizontal,
                        label = stringResource(R.string.group_controls_parameters),
                        supporting = modelScopeLabel,
                        testTag = "group_parameters_open",
                        onClick = {
                            onDismiss()
                            onParameters()
                        },
                    ),
                    ConfigTileSpec(
                        icon = HugeIcons.Brain02,
                        label = stringResource(R.string.group_controls_memory),
                        supporting = if (group.memory.enabled) enabledLabel else disabledLabel,
                        testTag = "group_memory_open",
                        onClick = {
                            onDismiss()
                            onMemory()
                        },
                    ),
                    ConfigTileSpec(
                        icon = HugeIcons.Tools,
                        label = stringResource(R.string.group_controls_capabilities),
                        testTag = "group_capabilities_open",
                        onClick = {
                            onDismiss()
                            onCapabilities()
                        },
                    ),
                    ConfigTileSpec(
                        icon = HugeIcons.Codesandbox,
                        label = stringResource(R.string.group_controls_workspace),
                        supporting = if (group.workspaceEnabled) enabledLabel else disabledLabel,
                        testTag = "group_workspace_open",
                        onClick = {
                            onDismiss()
                            onWorkspace()
                        },
                    ),
                    ConfigTileSpec(
                        icon = HugeIcons.Package01,
                        label = stringResource(R.string.group_controls_compress),
                        enabled = !busy,
                        testTag = "group_compress_open",
                        onClick = {
                            onDismiss()
                            onCompress()
                        },
                    ),
                ),
            )

            val unnamedLabel = stringResource(R.string.group_sheet_unnamed_assistant)
            val usageSummaries = remember(conversation, assistants, unnamedLabel) {
                conversation.summarizeGroupMemberUsage(
                    assistants = assistants,
                    allBranches = false,
                    unnamedLabel = unnamedLabel,
                )
            }
            val totalReplies = usageSummaries.sumOf { it.replyCount }
            val totalTokens = usageSummaries.sumOf { it.totalTokens }

            HorizontalDivider()
            Column(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.group_member_usage_title),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (totalReplies > 0 || totalTokens > 0L) {
                        Text(
                            text = stringResource(
                                R.string.group_member_usage_total,
                                totalReplies,
                                formatCompactTokenCount(totalTokens),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (usageSummaries.all { it.replyCount == 0 && it.totalTokens == 0L }) {
                    Text(
                        text = stringResource(R.string.group_member_usage_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            usageSummaries.forEach { summary ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (summary.deleted) {
                                                stringResource(R.string.group_chats_member_deleted, summary.name)
                                            } else {
                                                summary.name
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.group_member_usage_summary,
                                                summary.replyCount,
                                                formatCompactTokenCount(summary.totalTokens),
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    Text(
                                        text = stringResource(
                                            R.string.group_member_usage_breakdown,
                                            formatCompactTokenCount(summary.promptTokens),
                                            formatCompactTokenCount(summary.completionTokens),
                                            formatCompactTokenCount(summary.cachedTokens),
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
            Text(
                text = stringResource(R.string.group_config_sheet_other_entry_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
    }
}
