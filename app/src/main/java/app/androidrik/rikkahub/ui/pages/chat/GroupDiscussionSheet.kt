package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.*
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupDiscussionSheet(
    group: GroupChatConfig,
    assistants: List<Assistant>,
    initialMode: GroupReplyMode,
    onDismiss: () -> Unit,
    onSave: (GroupReplyMode, GroupDiscussionConfig) -> Unit,
    locked: Boolean,
) {
    val startMode = if (initialMode == GroupReplyMode.MODERATED) GroupReplyMode.MODERATED else GroupReplyMode.ROUND_ROBIN
    var mode by rememberSaveable { mutableStateOf(startMode) }
    val initialDiscussion = group.discussion
    val defaultModerator = initialDiscussion.moderatorId
        ?.takeIf { id -> group.members.any { it.assistantId == id } && assistants.any { it.id == id } }
        ?: group.members.firstOrNull { member -> assistants.any { it.id == member.assistantId } }?.assistantId
        ?: group.members.first().assistantId
    var moderatorIdText by rememberSaveable { mutableStateOf(defaultModerator.toString()) }
    var moderatorCanSpeak by rememberSaveable { mutableStateOf(initialDiscussion.moderatorCanSpeak) }
    var moderatorClosingSummary by rememberSaveable { mutableStateOf(initialDiscussion.moderatorClosingSummary) }
    var participants by rememberSaveable {
        mutableStateOf(
            initialDiscussion.participants.ifEmpty { group.members.map { it.assistantId } }
                .map { it.toString() }
        )
    }

    val cyclesState = rememberTextFieldState(initialDiscussion.roundRobinCycles.toString())
    val maxTurnsState = rememberTextFieldState(initialDiscussion.budget.maxTurns.toString())
    val maxRequestsState = rememberTextFieldState(initialDiscussion.budget.maxRequests.toString())
    val maxTokensState = rememberTextFieldState(initialDiscussion.budget.maxTotalTokens.toString())
    val maxDurationState = rememberTextFieldState(initialDiscussion.budget.maxDurationSeconds.toString())

    val parsedModeratorId = runCatching { Uuid.parse(moderatorIdText) }.getOrNull()
    val parsedParticipants = participants.mapNotNull { runCatching { Uuid.parse(it) }.getOrNull() }
    val allMemberIds = group.members.map { it.assistantId }
    val effectiveParticipantsToSave = if (parsedParticipants == allMemberIds) emptyList() else parsedParticipants

    val cycles = cyclesState.text.toString().trim().toIntOrNull()
    val maxTurns = maxTurnsState.text.toString().trim().toIntOrNull()
    val maxRequests = maxRequestsState.text.toString().trim().toIntOrNull()
    val maxTokens = maxTokensState.text.toString().trim().toIntOrNull()
    val maxDuration = maxDurationState.text.toString().trim().toIntOrNull()

    val candidateConfig = if (cycles != null && maxTurns != null && maxRequests != null && maxTokens != null && maxDuration != null) {
        GroupDiscussionConfig(
            moderatorId = if (mode == GroupReplyMode.MODERATED) parsedModeratorId else initialDiscussion.moderatorId,
            moderatorCanSpeak = moderatorCanSpeak,
            moderatorClosingSummary = moderatorClosingSummary,
            roundRobinCycles = cycles,
            participants = effectiveParticipantsToSave,
            maxConsecutiveSameSpeaker = initialDiscussion.maxConsecutiveSameSpeaker,
            budget = GroupDiscussionBudget(
                maxTurns = maxTurns,
                maxRequests = maxRequests,
                maxTotalTokens = maxTokens,
                maxDurationSeconds = maxDuration,
            ),
        )
    } else null

    val validationError = when {
        cycles == null -> "请输入合法的轮询轮数（$GROUP_DISCUSSION_MIN_CYCLES–$GROUP_DISCUSSION_MAX_CYCLES）"
        maxTurns == null -> "请输入合法的发言次数上限（$GROUP_DISCUSSION_MIN_TURNS–$GROUP_DISCUSSION_MAX_TURNS）"
        maxRequests == null -> "请输入合法的总请求上限（$GROUP_DISCUSSION_MIN_REQUESTS–$GROUP_DISCUSSION_MAX_REQUESTS）"
        maxTokens == null -> "请输入合法的总 Token 上限（$GROUP_DISCUSSION_MIN_TOKENS–$GROUP_DISCUSSION_MAX_TOKENS）"
        maxDuration == null -> "请输入合法的最长活跃时长（$GROUP_DISCUSSION_MIN_DURATION_SECONDS–$GROUP_DISCUSSION_MAX_DURATION_SECONDS 秒）"
        parsedParticipants.isEmpty() -> "请至少保留一位参与讨论的成员"
        parsedParticipants.any { id -> assistants.none { it.id == id } } -> "请先移除已删除的参与成员"
        mode == GroupReplyMode.MODERATED && (parsedModeratorId == null || assistants.none { it.id == parsedModeratorId }) ->
            "请选择一位仍在群中的可用主持人"
        else -> candidateConfig?.validationError(group.members, mode)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
                .testTag("group_discussion_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("讨论发言策略与预算", style = MaterialTheme.typography.titleLarge)
            Text(
                "仅对下一次发送的新讨论生效，不影响正在执行或已排队的轮次。无需开启群记忆或群工具即可使用。",
                style = MaterialTheme.typography.bodySmall,
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = mode == GroupReplyMode.ROUND_ROBIN,
                    enabled = !locked,
                    onClick = { mode = GroupReplyMode.ROUND_ROBIN },
                    label = { Text("有界轮询") },
                    modifier = Modifier.testTag("group_discussion_mode_round_robin"),
                )
                FilterChip(
                    selected = mode == GroupReplyMode.MODERATED,
                    enabled = !locked,
                    onClick = { mode = GroupReplyMode.MODERATED },
                    label = { Text("主持人模式") },
                    modifier = Modifier.testTag("group_discussion_mode_moderated"),
                )
            }

            if (mode == GroupReplyMode.ROUND_ROBIN) {
                Text(
                    "按参与成员顺序循环固定轮数，不产生额外路由请求；到达轮数或任一硬上限即自然停止。",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    state = cyclesState,
                    enabled = !locked,
                    label = { Text("轮询轮数 ($GROUP_DISCUSSION_MIN_CYCLES–$GROUP_DISCUSSION_MAX_CYCLES)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("group_discussion_cycles"),
                )
            } else {
                Text(
                    "由指定群成员担任主持人，仅依据本群公开消息决定下一位发言者或结束讨论；单次格式错误最多纠正重试 1 次。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("指定主持人", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    group.members.forEach { member ->
                        val actual = assistants.find { it.id == member.assistantId }
                        FilterChip(
                            selected = parsedModeratorId == member.assistantId,
                            enabled = !locked && actual != null,
                            onClick = { moderatorIdText = member.assistantId.toString() },
                            label = {
                                Text(actual?.name?.ifBlank { member.name } ?: "${member.name}（已删除）")
                            },
                            modifier = Modifier.testTag("group_discussion_mod_${member.assistantId}"),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("允许主持人参与发言", style = MaterialTheme.typography.bodyMedium)
                        Text("关闭时主持人仅负责点名调度，不占用常规发言位", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = moderatorCanSpeak,
                        enabled = !locked,
                        onCheckedChange = { moderatorCanSpeak = it },
                        modifier = Modifier.testTag("group_discussion_mod_can_speak"),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("结束前允许主持人总结收尾", style = MaterialTheme.typography.bodyMedium)
                        Text("主持人宣布收束且预算尚有余量时，补充一条公开总结", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = moderatorClosingSummary,
                        enabled = !locked,
                        onCheckedChange = { moderatorClosingSummary = it },
                        modifier = Modifier.testTag("group_discussion_mod_summary"),
                    )
                }
            }

            HorizontalDivider()
            Text(
                if (mode == GroupReplyMode.ROUND_ROBIN) "轮询成员与顺序" else "候选发言成员范围",
                style = MaterialTheme.typography.titleSmall,
            )
            participants.forEachIndexed { index, raw ->
                key(raw) {
                    val id = Uuid.parse(raw)
                    val member = group.members.find { it.assistantId == id }
                    val actual = assistants.find { it.id == id }
                    val name = actual?.name?.ifBlank { "未命名助手" } ?: "${member?.name ?: "已移除成员"}（已删除）"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("${index + 1}. $name", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        if (mode == GroupReplyMode.ROUND_ROBIN) {
                            TextButton(enabled = !locked && index > 0, onClick = {
                                participants = participants.toMutableList().apply { add(index - 1, removeAt(index)) }
                            }) { Text("上移") }
                            TextButton(enabled = !locked && index < participants.lastIndex, onClick = {
                                participants = participants.toMutableList().apply { add(index + 1, removeAt(index)) }
                            }) { Text("下移") }
                        }
                        TextButton(enabled = !locked, onClick = { participants = participants - raw }) { Text("移除") }
                    }
                }
            }
            group.members.filter { it.assistantId !in parsedParticipants }.forEach { member ->
                val actual = assistants.find { it.id == member.assistantId }
                TextButton(
                    enabled = !locked && actual != null,
                    onClick = { participants = participants + member.assistantId.toString() },
                ) {
                    Text("＋ ${actual?.name?.ifBlank { member.name } ?: "${member.name}（已删除）"}")
                }
            }

            HorizontalDivider()
            Text("讨论硬预算上限", style = MaterialTheme.typography.titleSmall)
            Text(
                "跨发言者、工具调用与轮间压缩累计；等待工具审批期间暂停计时；任一上限到达、停止或出错时立即终止整个讨论。",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    state = maxTurnsState,
                    enabled = !locked,
                    label = { Text("最多发言 ($GROUP_DISCUSSION_MIN_TURNS–$GROUP_DISCUSSION_MAX_TURNS)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("group_discussion_max_turns"),
                )
                OutlinedTextField(
                    state = maxRequestsState,
                    enabled = !locked,
                    label = { Text("最多请求 ($GROUP_DISCUSSION_MIN_REQUESTS–$GROUP_DISCUSSION_MAX_REQUESTS)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("group_discussion_max_requests"),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    state = maxTokensState,
                    enabled = !locked,
                    label = { Text("总 Token 上限") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("group_discussion_max_tokens"),
                )
                OutlinedTextField(
                    state = maxDurationState,
                    enabled = !locked,
                    label = { Text("最长时长（秒）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f).testTag("group_discussion_max_duration"),
                )
            }

            validationError?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Button(
                enabled = !locked && validationError == null && candidateConfig != null,
                onClick = {
                    if (candidateConfig != null) {
                        onSave(mode, candidateConfig)
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("group_discussion_save"),
            ) {
                Text("应用讨论策略")
            }
        }
    }
}
