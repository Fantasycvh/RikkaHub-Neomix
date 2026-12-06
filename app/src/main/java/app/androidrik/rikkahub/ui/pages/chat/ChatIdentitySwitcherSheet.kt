package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelType
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.openai.SubscriptionProviderLock
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.ui.hooks.readBooleanPreference
import app.androidrik.rikkahub.ui.navigation.navigateToChatPage
import app.androidrik.rikkahub.ui.context.Navigator
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import app.androidrik.rikkahub.ui.components.ai.AssistantPickerContent
import app.androidrik.rikkahub.ui.components.ai.ModelListContent
import app.androidrik.rikkahub.ui.components.ai.rememberModelListState
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.LocalToaster
import com.dokar.sonner.ToastType
import kotlinx.coroutines.flow.first
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Settings03
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

private enum class IdentityTab {
    MODEL,
    ASSISTANT,
}

@Composable
internal fun ChatIdentitySwitcherSheet(
    settings: Settings,
    assistant: Assistant,
    currentModel: Model?,
    isEmptyConversation: Boolean,
    modelProviderLock: SubscriptionProviderLock?,
    onSelectModel: (Model) -> Unit,
    onSelectAssistant: (Assistant) -> Unit,
    onOpenAssistantDetail: (Assistant) -> Unit,
    onDismiss: () -> Unit,
) {
    val toaster = LocalToaster.current
    val defaultAssistantName = stringResource(R.string.assistant_page_default_assistant)
    val assistantName = assistant.name.ifBlank { defaultAssistantName }
    var activeTab by rememberSaveable(isEmptyConversation) {
        mutableStateOf(if (isEmptyConversation) IdentityTab.ASSISTANT else IdentityTab.MODEL)
    }

    val lockNotice = if (modelProviderLock != null) {
        stringResource(R.string.chat_input_subscription_provider_locked)
    } else {
        null
    }
    val modelPickerProviders = remember(settings.providers, modelProviderLock) {
        modelProviderLock?.filterProviders(settings.providers) ?: settings.providers
    }
    val modelListState = rememberModelListState(
        modelId = currentModel?.id ?: assistant.chatModelId ?: settings.chatModelId,
        providers = modelPickerProviders,
        type = ModelType.CHAT,
    )

    AppModalBottomSheet(onDismissRequest = onDismiss) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.8f)
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SegmentedPill(
                options = IdentityTab.entries,
                selectedOption = activeTab,
                onOptionSelected = { activeTab = it },
                optionToString = { tab ->
                    when (tab) {
                        IdentityTab.MODEL -> stringResource(R.string.setting_model_page_chat_model)
                        IdentityTab.ASSISTANT -> stringResource(R.string.setting_page_assistant)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )

            when (activeTab) {
                IdentityTab.MODEL -> {
                    Surface(
                        onClick = { activeTab = IdentityTab.ASSISTANT },
                        shape = appSkinRoundedShape(14f),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            UIAvatar(
                                name = assistantName,
                                value = assistant.avatar,
                                modifier = Modifier.size(32.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = assistantName,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                currentModel?.displayName?.takeIf { it.isNotBlank() }?.let { modelName ->
                                    Text(
                                        text = modelName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    onDismiss()
                                    onOpenAssistantDetail(assistant)
                                },
                            ) {
                                Icon(
                                    imageVector = HugeIcons.Settings03,
                                    contentDescription = stringResource(R.string.setting_page_assistant),
                                )
                            }
                        }
                    }

                    ModelListContent(
                        state = modelListState,
                        notice = lockNotice,
                        onSelect = { model ->
                            if (modelProviderLock != null && !modelProviderLock.allows(model, settings.providers)) {
                                lockNotice?.let { toaster.show(message = it, duration = 3.seconds, type = ToastType.Error) }
                            } else {
                                onSelectModel(model)
                                onDismiss()
                            }
                        },
                        onDismiss = onDismiss,
                    )
                }

                IdentityTab.ASSISTANT -> {
                    AssistantPickerContent(
                        settings = settings,
                        currentAssistant = assistant,
                        onAssistantSelected = { selected ->
                            onDismiss()
                            onSelectAssistant(selected)
                        },
                        onEditAssistant = { selected ->
                            onDismiss()
                            onOpenAssistantDetail(selected)
                        },
                    )
                }
            }
        }
    }
}

internal suspend fun resolveAssistantSwitchTarget(
    repo: ConversationRepository,
    createNewOnStart: Boolean,
    isEmptyConversation: Boolean,
    assistantId: Uuid,
): Uuid {
    if (isEmptyConversation || createNewOnStart) return Uuid.random()
    return repo.getConversationsOfAssistant(assistantId)
        .first()
        .firstOrNull()
        ?.id ?: Uuid.random()
}

@Composable
internal fun ChatPageIdentityAndMetadataSheets(
    showIdentitySwitcher: Boolean,
    onDismissIdentitySwitcher: () -> Unit,
    showSystemPromptSheet: Boolean,
    onDismissSystemPromptSheet: () -> Unit,
    showGoalSheet: Boolean,
    onDismissGoalSheet: () -> Unit,
    rawSettings: Settings,
    effectiveSettings: Settings,
    assistant: Assistant,
    conversation: Conversation,
    currentModel: Model?,
    modelProviderLock: SubscriptionProviderLock?,
    vm: ChatVM,
    conversationRepo: ConversationRepository,
    navController: Navigator,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (showIdentitySwitcher) {
        ChatIdentitySwitcherSheet(
            settings = effectiveSettings,
            assistant = assistant,
            currentModel = currentModel,
            isEmptyConversation = conversation.messageNodes.isEmpty(),
            modelProviderLock = modelProviderLock,
            onSelectModel = { vm.setChatModel(assistant, it) },
            onSelectAssistant = { selected ->
                val updateJob = vm.updateSettings(rawSettings.copy(assistantId = selected.id))
                scope.launch {
                    updateJob.join()
                    val targetId = resolveAssistantSwitchTarget(
                        repo = conversationRepo,
                        createNewOnStart = context.readBooleanPreference("create_new_conversation_on_start", true),
                        isEmptyConversation = conversation.messageNodes.isEmpty(),
                        assistantId = selected.id,
                    )
                    navigateToChatPage(navigator = navController, chatId = targetId)
                }
            },
            onOpenAssistantDetail = {
                navController.navigate(app.androidrik.rikkahub.Screen.AssistantDetail(it.id.toString()))
            },
            onDismiss = onDismissIdentitySwitcher,
        )
    }

    if (showSystemPromptSheet) {
        ConversationSystemPromptSheet(
            customSystemPrompt = conversation.customSystemPrompt,
            onSave = { newPrompt ->
                vm.updateConversation(conversation.copy(customSystemPrompt = newPrompt))
                vm.saveConversationAsync()
            },
            onDismiss = onDismissSystemPromptSheet,
        )
    }

    if (showGoalSheet) {
        ConversationGoalSheet(
            goal = conversation.goal,
            onSave = { vm.updateConversationGoal(it) },
            onDismiss = onDismissGoalSheet,
        )
    }
}
