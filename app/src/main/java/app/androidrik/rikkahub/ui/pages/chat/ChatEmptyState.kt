package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getCurrentChatModel
import app.androidrik.rikkahub.data.datastore.getQuickMessagesOfAssistant
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Avatar
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.components.ui.appSkinButtonShape
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Setting07

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatEmptyState(
    assistant: Assistant?,
    conversation: Conversation,
    settings: Settings,
    onOpenIdentitySwitcher: () -> Unit,
    onQuickMessageClick: (String) -> Unit,
    onEditSystemPrompt: (() -> Unit)?,
    onEditGoal: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val defaultAssistantName = stringResource(R.string.assistant_page_default_assistant)
    val assistantName = assistant?.name?.ifBlank { defaultAssistantName } ?: defaultAssistantName
    val currentModel = remember(settings, assistant) { settings.getCurrentChatModel() }
    val quickMessages = remember(settings.quickMessages, assistant) {
        assistant?.let { settings.getQuickMessagesOfAssistant(it) }.orEmpty().take(3)
    }
    val hasSystemPrompt = assistant?.allowConversationSystemPrompt == true &&
        !conversation.customSystemPrompt.isNullOrBlank() &&
        onEditSystemPrompt != null
    val hasGoal = !conversation.goal.isNullOrBlank() && onEditGoal != null

    Column(
        modifier = modifier
            .widthIn(max = 420.dp)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UIAvatar(
            name = assistantName,
            value = assistant?.avatar ?: Avatar.Dummy,
            modifier = Modifier.size(56.dp),
            onClick = onOpenIdentitySwitcher,
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(appSkinRoundedShape(12f))
                .clickable(onClick = onOpenIdentitySwitcher)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(
                text = assistantName,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            currentModel?.displayName?.takeIf { it.isNotBlank() }?.let { modelName ->
                Text(
                    text = modelName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            assistant?.systemPrompt?.trim()?.takeIf { it.isNotEmpty() }?.let { promptPreview ->
                Text(
                    text = promptPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (quickMessages.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                quickMessages.forEach { qm ->
                    SuggestionChip(
                        onClick = { onQuickMessageClick(qm.content) },
                        shape = appSkinButtonShape(),
                        label = {
                            Text(
                                text = qm.title.ifBlank { qm.content },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 200.dp),
                            )
                        },
                    )
                }
            }
        }

        if (hasSystemPrompt || hasGoal) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (hasSystemPrompt) {
                    AssistChip(
                        onClick = onEditSystemPrompt,
                        shape = appSkinButtonShape(),
                        leadingIcon = {
                            Icon(
                                imageVector = HugeIcons.Setting07,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text(stringResource(R.string.chat_page_conversation_system_prompt)) },
                    )
                }
                if (hasGoal) {
                    AssistChip(
                        onClick = onEditGoal,
                        shape = appSkinButtonShape(),
                        leadingIcon = {
                            Icon(
                                imageVector = HugeIcons.CheckList,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text(stringResource(R.string.chat_page_conversation_goal)) },
                    )
                }
            }
        }
    }
}
