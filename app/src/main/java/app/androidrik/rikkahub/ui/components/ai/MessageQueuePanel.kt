package app.androidrik.rikkahub.ui.components.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.service.MessageQueueState
import app.androidrik.rikkahub.service.QueuedMessage
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.context.LocalSettings
import kotlin.uuid.Uuid

/**
 * 消息发送队列面板：生成期间发送的消息在此排队，等当前轮次（含待审批工具）结束后自动派发。
 * 支持编辑/撤销；出错后队列暂停，可手动继续。
 */
@Composable
internal fun MessageQueuePanel(
    state: MessageQueueState,
    /** AI 反问/审批待答：队列被 pending 闸堵住不派发，头部给出可见提示（design-ask-user-interrupt §3.3） */
    waitingForInteraction: Boolean = false,
    loading: Boolean = false,
    showSteerAction: Boolean = false,
    onRemove: (Uuid) -> Unit,
    onBeginEdit: (Uuid) -> QueuedMessage?,
    onFinishEdit: (Uuid, List<UIMessagePart>?) -> Unit,
    onResume: () -> Unit,
    /** 把某条挪到队首（下一条就发它）；只改队列顺序，不打断当前轮次。 */
    onMoveToFront: (Uuid) -> Unit = {},
    /** 切换某条待发消息的「轮中引导」标记（下一步边界立即介入）。 */
    onToggleSteer: (Uuid, Boolean) -> Unit = { _, _ -> },
) {
    var editing by remember { mutableStateOf<QueuedMessage?>(null) }
    val settings = LocalSettings.current
    if (state.messages.isNotEmpty()) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when {
                            state.paused -> stringResource(R.string.chat_message_queue_paused, state.messages.size)
                            waitingForInteraction ->
                                stringResource(R.string.chat_message_queue_waiting_reply, state.messages.size)
                            else -> stringResource(R.string.chat_message_queue_pending, state.messages.size)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 8.dp),
                    )
                    if (state.paused) {
                        TextButton(onClick = onResume) {
                            Text(stringResource(R.string.chat_message_queue_resume))
                        }
                    }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 180.dp)) {
                    itemsIndexed(
                        state.messages,
                        key = { _, message -> message.id }) { index, message ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val imageLabel = stringResource(R.string.chat_message_queue_image)
                            val fileLabel = stringResource(R.string.chat_message_queue_file)
                            val audioLabel = stringResource(R.string.chat_message_queue_audio)
                            val videoLabel = stringResource(R.string.chat_message_queue_video)
                            val steerPrefix = stringResource(R.string.chat_message_queue_steer_prefix)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "${index + 1}. " +
                                        (if (message.steer) steerPrefix else "") +
                                        message.parts.joinToString(" ") {
                                        when (it) {
                                            is UIMessagePart.Text -> it.text
                                            is UIMessagePart.Image -> imageLabel
                                            is UIMessagePart.Document -> fileLabel
                                            is UIMessagePart.Audio -> audioLabel
                                            is UIMessagePart.Video -> videoLabel
                                            else -> ""
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                message.groupParameters.forEach { parameters ->
                                    val name = settings.getAssistantById(parameters.assistantId)?.name ?: stringResource(R.string.chat_queue_deleted_member)
                                    val model = settings.findModelById(parameters.modelId)?.displayName ?: stringResource(R.string.chat_queue_deleted_model)
                                    Text(
                                        stringResource(
                                            R.string.chat_queue_turn_summary,
                                            name,
                                            model,
                                            parameters.reasoningPreset?.name ?: parameters.reasoningLevel.label(),
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (loading && showSteerAction && message.answer && message.reply == null) {
                                TextButton(
                                    enabled = !message.isEditing,
                                    onClick = { onToggleSteer(message.id, !message.steer) },
                                ) {
                                    Text(
                                        stringResource(
                                            if (message.steer) R.string.chat_message_queue_to_queue
                                            else R.string.chat_message_queue_to_steer
                                        )
                                    )
                                }
                            }
                            // 置顶 = 下一条就发它。已在队首（index == 0）时置灰并改文案，
                            // 避免点了没反应。编辑中的项不许置顶（与编辑/撤销同一保护）。
                            TextButton(
                                enabled = !message.isEditing && index > 0,
                                onClick = { onMoveToFront(message.id) },
                            ) {
                                Text(
                                    stringResource(
                                        if (index == 0) R.string.chat_message_queue_at_front
                                        else R.string.chat_message_queue_move_to_front
                                    )
                                )
                            }
                            TextButton(
                                enabled = !message.isEditing,
                                onClick = { editing = onBeginEdit(message.id) },
                            ) {
                                Text(
                                    if (message.isEditing) {
                                        stringResource(R.string.chat_message_queue_editing)
                                    } else {
                                        stringResource(R.string.chat_message_queue_edit)
                                    }
                                )
                            }
                            TextButton(
                                enabled = !message.isEditing,
                                onClick = { onRemove(message.id) },
                            ) {
                                Text(stringResource(R.string.chat_message_queue_remove))
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { message ->
        val finishEdit by rememberUpdatedState(onFinishEdit)
        var submitted by remember(message.id) { mutableStateOf(false) }
        // Leaving the page or dismissing the sheet must release the queue item.
        DisposableEffect(message.id) {
            onDispose {
                if (!submitted) finishEdit(message.id, null)
            }
        }
        val textState = key(message.id) {
            rememberTextFieldState(
                initialText = message.parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
            )
        }
        AppModalBottomSheet(onDismissRequest = { editing = null }) { _ ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.chat_message_queue_edit_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                AppOutlinedTextField(
                    state = textState,
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { editing = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                    AppButton(
                        enabled = textState.text.isNotBlank(),
                        onClick = {
                            submitted = true
                            onFinishEdit(message.id, listOf(UIMessagePart.Text(textState.text.toString())))
                            editing = null
                        },
                    ) {
                        Text(stringResource(R.string.chat_message_queue_save))
                    }
                }
            }
        }
    }
}
