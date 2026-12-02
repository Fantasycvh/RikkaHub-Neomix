package app.androidrik.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.isEmptyUIMessage
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Avatar
import app.androidrik.rikkahub.ui.components.ui.AutoAIIcon
import app.androidrik.rikkahub.ui.components.ui.AvatarFrameBox
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import app.androidrik.rikkahub.ui.context.LocalSettings

@Composable
fun ChatMessageUserAvatar(
    message: UIMessage,
    avatar: Avatar,
    nickname: String,
    modifier: Modifier = Modifier,
) {
    val settings = LocalSettings.current
    val appearance = rememberChatAppearance(settings.displaySetting)
    if (message.role == MessageRole.USER && !message.parts.isEmptyUIMessage() && settings.displaySetting.showUserAvatar) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp, if (appearance.layout.userAlignEnd) Alignment.End else Alignment.Start),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = nickname.ifEmpty { stringResource(R.string.user_default_name) },
                style = MaterialTheme.typography.labelLargeEmphasized,
                maxLines = 1,
            )
            UIAvatar(
                name = nickname,
                modifier = Modifier.size(28.dp),
                value = avatar,
                loading = false,
                frame = settings.displaySetting.avatarFrameStyle,
                frameImagePath = settings.displaySetting.avatarFrameImagePath,
                frameParams = settings.displaySetting.avatarFrameParams,
            )
        }
    }
}

@Composable
fun ChatMessageAssistantAvatar(
    message: UIMessage,
    loading: Boolean,
    model: Model?,
    assistant: Assistant?,
    modifier: Modifier = Modifier,
) {
    val settings = LocalSettings.current
    if (message.role == MessageRole.ASSISTANT && message.groupSpeakerId != null) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            UIAvatar(name = message.groupSpeakerName.orEmpty(), value = assistant?.avatar ?: Avatar.Dummy,
                loading = loading, modifier = Modifier.size(28.dp))
            Text(message.groupSpeakerName ?: assistant?.name ?: stringResource(R.string.chat_message_group_member_fallback), style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    val showIcon = settings.displaySetting.showModelIcon
    val useAssistantAvatar = assistant?.useAssistantAvatar == true
    // 模型/提供商被删除后 `model` 查不到，但消息上**存着当时的名称快照**（#1991 现象 A：
    // 此前整块头部被跳过 ⇒ 历史对话里「谁生成的」直接消失）。有快照就按快照显示：
    // 图标是 `AutoAIIcon(name)` 按名字生成的，快照同样能喂进去。
    val snapshotName = message.modelNameSnapshot?.takeIf { it.isNotBlank() }
    val iconSeed = model?.modelId ?: snapshotName
    val displayName = model?.displayName ?: snapshotName
    if (message.role == MessageRole.ASSISTANT && (iconSeed != null || useAssistantAvatar)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
        ) {
            if (useAssistantAvatar) {
                if (showIcon) {
                    UIAvatar(
                        name = assistant.name,
                        modifier = Modifier.size(28.dp),
                        value = assistant.avatar,
                        loading = loading,
                        frame = settings.displaySetting.avatarFrameStyle,
                frameImagePath = settings.displaySetting.avatarFrameImagePath,
                frameParams = settings.displaySetting.avatarFrameParams,
                    )
                }
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (settings.displaySetting.showModelName) {
                        Text(
                            text = assistant.name.ifEmpty { stringResource(R.string.assistant_page_default_assistant) },
                            style = MaterialTheme.typography.labelLargeEmphasized,
                            maxLines = 1,
                        )
                    }
                }
            } else if (iconSeed != null) {
                if (showIcon) {
                    AvatarFrameBox(
                        style = settings.displaySetting.avatarFrameStyle,
                        primary = MaterialTheme.colorScheme.primary,
                        tertiary = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(28.dp),
                    ) {
                        AutoAIIcon(
                            name = iconSeed,
                            modifier = Modifier.matchParentSize(),
                            loading = loading
                        )
                    }
                }
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (settings.displaySetting.showModelName && displayName != null) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.labelLargeEmphasized,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
