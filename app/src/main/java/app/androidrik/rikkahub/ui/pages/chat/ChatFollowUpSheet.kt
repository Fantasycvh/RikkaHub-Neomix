package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.scheduled.ChatFollowUpDraft
import app.androidrik.rikkahub.data.scheduled.FollowUpInbox
import app.androidrik.rikkahub.data.scheduled.FollowUpSuggestion
import app.androidrik.rikkahub.data.scheduled.canDraftFollowUp
import app.androidrik.rikkahub.data.scheduled.followUpDraft
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.assistant.detail.FollowUpTimeControls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

internal val LocalChatFollowUp = compositionLocalOf<((UIMessage) -> Unit)?> { null }

/** The sheet must outlive its LazyColumn row, even when the keyboard covers that row. */
@Composable
internal fun chatFollowUpAction(
    conversation: Conversation,
    assistant: Assistant,
    available: Boolean,
): ((UIMessage) -> Unit)? {
    var editing by remember(conversation.id, assistant.id) { mutableStateOf<ChatFollowUpDraft?>(null) }
    val toaster = LocalToaster.current
    editing?.let { draft ->
        ChatFollowUpSheet(draft, assistant.useGlobalMemory, onDismiss = { editing = null }) {
            editing = null
            toaster.show("已安排一次跟进")
        }
    }
    if (!available || !conversation.canDraftFollowUp(assistant)) return null
    return { message ->
        editing = conversation.followUpDraft(assistant, message)
        if (editing == null) toaster.show("原消息已变化，请重新打开")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatFollowUpSheet(
    draft: ChatFollowUpDraft,
    global: Boolean,
    onDismiss: () -> Unit,
    suggestion: FollowUpSuggestion? = null,
    fromCenter: Boolean = false,
    onSaved: () -> Unit,
) {
    val inbox = koinInject<FollowUpInbox>()
    val topic = rememberTextFieldState(draft.topic)
    var at by remember { mutableLongStateOf(draft.runAt) }
    var start by remember { mutableIntStateOf(draft.startHour) }
    var end by remember { mutableIntStateOf(draft.endHour) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("跟进草稿", style = MaterialTheme.typography.titleLarge)
            Text(if (fromCenter) "来源：对话建议 · 仅在原私聊跟进一次" else "来源：所选消息 · 仅在当前会话跟进一次")
            Text(if (global) "确认后将保存为全局记忆待办，使用全局库的其他助手也可读取。"
                else "确认后将保存为此助手的记忆待办。")
            OutlinedTextField(
                state = topic, enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("follow_up_topic"),
                label = { Text("待办内容（最多 500 字）") },
            )
            FollowUpTimeControls(at, !saving, { at = it }, start, end) { a, b -> start = a; end = b }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    modifier = Modifier.testTag("confirm_chat_follow_up"),
                    enabled = !saving && topic.text.isNotBlank() && topic.text.length <= 500 && start != end,
                    onClick = {
                        saving = true
                        val confirmed = draft.copy(topic = topic.text.toString(),
                            runAt = at, startHour = start, endHour = end)
                        scope.launch {
                            try {
                                inbox.confirm(confirmed, suggestion, fromCenter)
                                onSaved()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message ?: "安排失败，请重试"
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) { Text("安排跟进") }
                TextButton(enabled = !saving, onClick = onDismiss) { Text("取消") }
            }
        }
    }
}
