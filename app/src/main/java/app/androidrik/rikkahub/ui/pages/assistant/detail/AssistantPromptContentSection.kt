package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Refresh03
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.key
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import sh.calvin.reorderable.ReorderableColumn
import sh.calvin.reorderable.ReorderableItem
import me.rerere.hugeicons.stroke.DragDropVertical
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.transformers.DefaultPlaceholderProvider
import app.androidrik.rikkahub.data.ai.transformers.TemplateTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerContext
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.CardSlot
import app.androidrik.rikkahub.data.model.cardPartsDivergeFromSystemPrompt
import app.androidrik.rikkahub.data.model.effectiveCardSlotOrder
import app.androidrik.rikkahub.data.model.hasCardParts
import app.androidrik.rikkahub.data.model.moveCardSlot
import app.androidrik.rikkahub.data.model.rebuildSystemPromptFromCardParts
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.toMessageNode
import app.androidrik.rikkahub.ui.components.message.ChatMessage
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.FormItem
import app.androidrik.rikkahub.ui.components.ui.Select
import app.androidrik.rikkahub.ui.components.ui.Tag
import app.androidrik.rikkahub.ui.components.ui.TextArea
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.theme.ChatFontProvider
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import app.androidrik.rikkahub.utils.UiState
import app.androidrik.rikkahub.utils.insertAtCursor
import app.androidrik.rikkahub.utils.onError
import app.androidrik.rikkahub.utils.onSuccess
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Upload

import androidx.compose.runtime.saveable.rememberSaveable
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor
@Composable
internal fun AssistantPromptContent(
    innerPadding: PaddingValues,
    assistant: Assistant,
    settings: Settings,
    onUpdate: (Assistant) -> Unit,
    onSystemPromptChange: (String) -> Unit,
    onMessageTemplateChange: (String) -> Unit,
    onSystemMessageTemplateChange: (String) -> Unit,
    onPresetMessageTextChange: (Uuid, String) -> Unit,
    onCardSlotTextChange: (CardSlot, String) -> Unit,
    onRegexNameChange: (Uuid, String) -> Unit,
    onRegexFindRegexChange: (Uuid, String) -> Unit,
    onRegexReplaceStringChange: (Uuid, String) -> Unit,
    onRegexTrimStringsChange: (Uuid, String) -> Unit,
    onRegexMinDepthChange: (Uuid, String) -> Unit,
    onRegexMaxDepthChange: (Uuid, String) -> Unit,
    onRegexTransform: (Uuid, (AssistantRegex) -> AssistantRegex) -> Unit,
    onAddRegex: () -> Unit,
    onDeleteRegex: (Uuid) -> Unit,
    onMoveRegex: (Int, Int) -> Unit,
    regexFileActions: RegexFileActions,
) {
    val context = LocalContext.current
    val templateTransformer = koinInject<TemplateTransformer>()
    val regexExportDrafts = remember(assistant.id) { mutableMapOf<Uuid, () -> AssistantRegex>() }
    var activeFold by rememberSaveable(assistant.id) { mutableStateOf<String?>(null) }

    // 所有持久文本编辑态统一上提到非 Lazy Column 之前：折叠展开/收起不会 dispose 正在编辑的缓冲。
    val systemPromptValue = rememberPersistedTextFieldState(
        externalValue = assistant.systemPrompt,
        resetKey = assistant.id,
        onCommit = onSystemPromptChange,
        saveable = false,
    )
    val messageTemplateState = rememberPersistedTextFieldState(
        externalValue = assistant.messageTemplate,
        resetKey = assistant.id,
        onCommit = onMessageTemplateChange,
        saveable = false,
    )
    val systemMessageTemplateState = rememberPersistedTextFieldState(
        externalValue = assistant.systemMessageTemplate,
        resetKey = assistant.id,
        onCommit = onSystemMessageTemplateChange,
        saveable = false,
    )

    val messageTemplateText = messageTemplateState.text
    val missingMessage = "{{ message }}" !in messageTemplateText
    val systemMessageTemplateText = systemMessageTemplateState.text
    val systemMessageMissingMessage =
        systemMessageTemplateText.isNotBlank() && "{{ message }}" !in systemMessageTemplateText

    val enabledChip = stringResource(R.string.setting_preferences_chip_enabled)
    val disabledChip = stringResource(R.string.setting_preferences_chip_disabled)
    val convFoldTitle = stringResource(R.string.assistant_prompt_fold_conversation)
    val convFoldHint = buildFoldHint(
        listOf(
            stringResource(R.string.assistant_page_allow_conversation_system_prompt) + ": " +
                (if (assistant.allowConversationSystemPrompt) enabledChip else disabledChip),
            stringResource(R.string.assistant_page_allow_conversation_prompt_injection) + ": " +
                (if (assistant.allowConversationPromptInjection) enabledChip else disabledChip),
        ),
        fallback = convFoldTitle,
    )
    val templatesFoldTitle = stringResource(R.string.assistant_prompt_fold_templates)
    val templatesFoldHint = buildFoldHint(
        listOf(
            stringResource(R.string.assistant_page_message_template) + ": " +
                (if (missingMessage) stringResource(R.string.assistant_page_message_template_missing_message) else enabledChip),
        ),
        fallback = templatesFoldTitle,
    )
    val greetingsFoldTitle = stringResource(R.string.assistant_prompt_fold_greetings_cards)
    val greetingsFoldHint = buildFoldHint(
        listOf(
            stringResource(R.string.assistant_page_preset_messages) + ": " + assistant.presetMessages.size,
            if (assistant.hasCardParts) {
                stringResource(
                    R.string.assistant_prompt_regex_hint,
                    CardSlot.entries.size - assistant.disabledCardSlots.size,
                    CardSlot.entries.size,
                )
            } else "",
        ),
        fallback = greetingsFoldTitle,
    )
    val regexFoldTitle = stringResource(R.string.assistant_prompt_fold_regex)
    val regexFoldHint = stringResource(
        R.string.assistant_prompt_regex_hint,
        assistant.regexes.count { it.enabled },
        assistant.regexes.size,
    )

    // 显式用户动作：零件 -> systemPrompt 单向重建；先比较再回填活跃编辑框（AGENTS 第 4 条）。
    val rebuildPromptAction: () -> Unit = {
        val rebuilt = assistant.rebuildSystemPromptFromCardParts()
        if (rebuilt.systemPrompt != systemPromptValue.text.toString()) {
            systemPromptValue.setTextAndPlaceCursorAtEnd(rebuilt.systemPrompt)
        }
        onSystemPromptChange(rebuilt.systemPrompt)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // imePadding 在 verticalScroll 之前（视口侧）：键盘弹起先收缩视口。
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(innerPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.settingAnchor("assistant.prompt.system_prompt"),
            colors = CustomColors.cardColorsOnSurfaceContainer,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.assistant_detail_summary_prompt_chars, systemPromptValue.text.length),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextArea(
                    state = systemPromptValue,
                    label = stringResource(R.string.assistant_page_system_prompt),
                    minLines = 5,
                    maxLines = 10
                )
                Column {
                    Text(
                        text = stringResource(R.string.assistant_page_available_variables),
                        style = MaterialTheme.typography.labelSmall
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        DefaultPlaceholderProvider.placeholders.forEach { (k, info) ->
                            Tag(
                                onClick = { systemPromptValue.insertAtCursor("{{$k}}") }
                            ) {
                                info.displayName()
                                Text(": {{$k}}")
                            }
                        }
                    }
                }
            }
        }

        CardGroup {
            settingAdvancedGroup(
                title = convFoldTitle,
                hint = convFoldHint,
                foldId = "assistant.prompt.conversation_overrides",
                expanded = activeFold == "assistant.prompt.conversation_overrides",
                onToggle = { open -> activeFold = if (open) "assistant.prompt.conversation_overrides" else null },
            ) {
                item(
                    anchorId = "assistant.prompt.allow_conv_system",
                    headlineContent = { Text(stringResource(R.string.assistant_page_allow_conversation_system_prompt)) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.assistant_page_allow_conversation_system_prompt_desc))
                            Text(stringResource(R.string.assistant_prompt_conv_panel_note))
                        }
                    },
                    trailingContent = {
                        Switch(
                            checked = assistant.allowConversationSystemPrompt,
                            onCheckedChange = { enabled -> onUpdate(assistant.copy(allowConversationSystemPrompt = enabled)) },
                        )
                    },
                )
                item(
                    anchorId = "assistant.prompt.allow_conv_injection",
                    headlineContent = { Text(stringResource(R.string.assistant_page_allow_conversation_prompt_injection)) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.assistant_page_allow_conversation_prompt_injection_desc))
                            Text(stringResource(R.string.assistant_prompt_conv_injection_off_note))
                        }
                    },
                    trailingContent = {
                        Switch(
                            checked = assistant.allowConversationPromptInjection,
                            onCheckedChange = { enabled -> onUpdate(assistant.copy(allowConversationPromptInjection = enabled)) },
                        )
                    },
                )
            }
        }

        CardGroup {
            settingAdvancedGroup(
                title = templatesFoldTitle,
                hint = templatesFoldHint,
                foldId = "assistant.prompt.templates",
                expanded = activeFold == "assistant.prompt.templates",
                onToggle = { open -> activeFold = if (open) "assistant.prompt.templates" else null },
            ) {
                formItem(
                    anchorId = "assistant.prompt.message_template",
                    headlineContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.assistant_page_message_template))
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { messageTemplateState.setTextAndPlaceCursorAtEnd("{{ message }}") },
                                enabled = messageTemplateText.toString() != "{{ message }}",
                            ) {
                                Icon(imageVector = HugeIcons.Refresh03, contentDescription = null)
                            }
                        }
                    },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.assistant_page_message_template_desc))
                            Text(
                                text = stringResource(R.string.assistant_page_template_variables_label) + " " +
                                    "{{ role }}, {{ message }}, {{ time }}, {{ date }}"
                            )
                        }
                    },
                ) {
                    OutlinedTextField(
                        state = messageTemplateState,
                        modifier = Modifier.fillMaxWidth(),
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5, maxHeightInLines = 15),
                        isError = missingMessage,
                        supportingText = if (missingMessage) {
                            { Text(stringResource(R.string.assistant_page_message_template_missing_message)) }
                        } else null,
                        textStyle = LocalTextStyle.current.copy(
                            fontSize = appSkinTextSize(12.sp),
                            fontFamily = JetbrainsMono,
                            lineHeight = appSkinTextSize(16.sp)
                        )
                    )
                }
                formItem(
                    anchorId = "assistant.prompt.system_template",
                    headlineContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.assistant_page_system_message_template))
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { systemMessageTemplateState.setTextAndPlaceCursorAtEnd("") },
                                enabled = systemMessageTemplateText.isNotEmpty(),
                            ) {
                                Icon(imageVector = HugeIcons.Refresh03, contentDescription = null)
                            }
                        }
                    },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.assistant_page_system_message_template_desc))
                            Text(stringResource(R.string.assistant_page_system_message_template_variables))
                        }
                    },
                ) {
                    OutlinedTextField(
                        state = systemMessageTemplateState,
                        modifier = Modifier.fillMaxWidth(),
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 10),
                        isError = systemMessageMissingMessage,
                        supportingText = if (systemMessageMissingMessage) {
                            { Text(stringResource(R.string.assistant_page_system_message_template_missing_message)) }
                        } else null,
                        placeholder = { Text("<|{{ role }}|>\n{{ message }}") },
                        textStyle = LocalTextStyle.current.copy(
                            fontSize = appSkinTextSize(12.sp),
                            fontFamily = JetbrainsMono,
                            lineHeight = appSkinTextSize(16.sp)
                        )
                    )
                }
                formItem(
                    headlineContent = { Text(stringResource(R.string.assistant_page_template_preview)) },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.background)
                            .padding(8.dp)
                    ) {
                        val rawMessages = buildList {
                            add(UIMessage.user(stringResource(R.string.assistant_prompt_preview_sample_user)))
                            add(UIMessage.assistant(stringResource(R.string.assistant_prompt_preview_sample_assistant)))
                            if (assistant.systemMessageTemplate.isNotBlank()) {
                                add(UIMessage.system(stringResource(R.string.assistant_prompt_preview_sample_system)).copy(isSynthetic = true))
                            }
                        }
                        val preview by produceState<UiState<List<UIMessage>>>(
                            UiState.Success(rawMessages),
                            assistant,
                        ) {
                            value = runCatching {
                                UiState.Success(
                                    templateTransformer.transform(
                                        ctx = TransformerContext(
                                            context = context,
                                            model = Model(modelId = "gpt-4o", displayName = "GPT-4o"),
                                            assistant = assistant,
                                            settings = settings
                                        ),
                                        messages = rawMessages
                                    )
                                )
                            }.getOrElse { UiState.Error(it) }
                        }
                        preview.onError {
                            Text(text = it.message ?: it.javaClass.name, color = MaterialTheme.colorScheme.error)
                        }
                        preview.onSuccess {
                            ChatFontProvider(displaySetting = settings.displaySetting) {
                                it.fastForEach { message ->
                                    ChatMessage(
                                        node = message.toMessageNode(),
                                        onFork = {},
                                        onRegenerate = {},
                                        onEdit = {},
                                        onShare = {},
                                        onDelete = {},
                                        onUpdate = {},
                                        lastMessage = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        CardGroup {
            settingAdvancedGroup(
                title = greetingsFoldTitle,
                hint = greetingsFoldHint,
                foldId = "assistant.prompt.greetings_cards",
                expanded = activeFold == "assistant.prompt.greetings_cards",
                onToggle = { open -> activeFold = if (open) "assistant.prompt.greetings_cards" else null },
            ) {
                formItem(
                    anchorId = "assistant.prompt.preset_messages",
                    headlineContent = { Text(stringResource(R.string.assistant_page_preset_messages)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_preset_messages_desc)) },
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (assistant.alternateGreetings.isNotEmpty()) {
                            var showGreetingPicker by remember { mutableStateOf(false) }
                            TextButton(onClick = { showGreetingPicker = true }) {
                                Text(stringResource(R.string.assistant_page_replace_from_alternate_greetings))
                            }
                            if (showGreetingPicker) {
                                GreetingPickerDialog(
                                    greetings = assistant.alternateGreetings,
                                    onDismiss = { showGreetingPicker = false },
                                    onPick = { index ->
                                        showGreetingPicker = false
                                        val chosen = assistant.alternateGreetings[index]
                                        val originalFirst = assistant.presetMessages.firstOrNull()
                                            ?.parts?.filterIsInstance<UIMessagePart.Text>()?.firstOrNull()?.text
                                        onUpdate(
                                            assistant.copy(
                                                presetMessages = listOf(UIMessage.assistant(chosen)) +
                                                    assistant.presetMessages.drop(1),
                                                alternateGreetings = assistant.alternateGreetings
                                                    .filterIndexed { i, _ -> i != index } +
                                                    listOfNotNull(originalFirst),
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                        assistant.presetMessages.fastForEachIndexed { index, presetMessage ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Select(
                                        options = listOf(MessageRole.USER, MessageRole.ASSISTANT),
                                        selectedOption = presetMessage.role,
                                        onOptionSelected = { role ->
                                            onUpdate(
                                                assistant.copy(
                                                    presetMessages = assistant.presetMessages.mapIndexed { i, msg ->
                                                        if (i == index) msg.copy(role = role) else msg
                                                    }
                                                )
                                            )
                                        },
                                        modifier = Modifier.width(160.dp)
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    IconButton(
                                        onClick = {
                                            onUpdate(
                                                assistant.copy(
                                                    presetMessages = assistant.presetMessages.filterIndexed { i, _ ->
                                                        i != index
                                                    }
                                                )
                                            )
                                        }
                                    ) {
                                        Icon(HugeIcons.Cancel01, null)
                                    }
                                }
                                val presetMessageState = rememberPersistedTextFieldState(
                                    externalValue = presetMessage.toText(),
                                    resetKey = presetMessage.id,
                                    onCommit = { text -> onPresetMessageTextChange(presetMessage.id, text) },
                                    saveable = false,
                                )
                                OutlinedTextField(
                                    state = presetMessageState,
                                    modifier = Modifier.fillMaxWidth(),
                                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                                )
                            }
                        }
                        Button(
                            onClick = {
                                val lastRole = assistant.presetMessages.lastOrNull()?.role ?: MessageRole.ASSISTANT
                                val nextRole = when (lastRole) {
                                    MessageRole.USER -> MessageRole.ASSISTANT
                                    MessageRole.ASSISTANT -> MessageRole.USER
                                    else -> MessageRole.USER
                                }
                                onUpdate(
                                    assistant.copy(
                                        presetMessages = assistant.presetMessages + UIMessage(
                                            role = nextRole,
                                            parts = listOf(UIMessagePart.Text(""))
                                        )
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(HugeIcons.Add01, null)
                        }
                    }
                }
                if (assistant.hasCardParts) {
                    formItem(
                        anchorId = "assistant.prompt.card_slots",
                        headlineContent = { Text(stringResource(R.string.assistant_page_card_parts)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.assistant_page_card_parts_desc))
                                if (assistant.cardPartsDivergeFromSystemPrompt()) {
                                    Text(
                                        text = stringResource(R.string.assistant_page_card_parts_diverged),
                                        color = MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                            }
                        },
                    ) {
                        CardSlotsReorderableEditor(
                            assistant = assistant,
                            onUpdate = onUpdate,
                            onCardSlotTextChange = onCardSlotTextChange,
                        )
                    }
                    // 覆盖动作区：单独放折叠底部，与持久字段视觉分开（按钮样式 + 说明）。
                    formItem(
                        headlineContent = { Text(stringResource(R.string.assistant_page_rebuild_prompt)) },
                        supportingContent = { Text(stringResource(R.string.assistant_prompt_rebuild_action_hint)) },
                    ) {
                        androidx.compose.material3.HorizontalDivider()
                        Spacer(Modifier.size(8.dp))
                        Button(
                            onClick = rebuildPromptAction,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(HugeIcons.Refresh03, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.assistant_page_rebuild_prompt))
                        }
                    }
                }
            }
        }

        CardGroup {
            settingAdvancedGroup(
                title = regexFoldTitle,
                hint = regexFoldHint,
                foldId = "assistant.prompt.regex",
                expanded = activeFold == "assistant.prompt.regex",
                onToggle = { open -> activeFold = if (open) "assistant.prompt.regex" else null },
            ) {
                formItem(
                    anchorId = "assistant.prompt.regexes",
                    headlineContent = { Text(stringResource(R.string.assistant_page_regex_title)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_regex_desc)) },
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = regexFileActions::importFromFile,
                                enabled = !regexFileActions.busy,
                            ) {
                                Icon(Lucide.Upload, contentDescription = null)
                                Text(stringResource(R.string.regex_import_json), modifier = Modifier.padding(start = 4.dp))
                            }
                            TextButton(
                                onClick = {
                                    regexFileActions.exportAll(assistant.regexes.map { regex ->
                                        regexExportDrafts[regex.id]?.invoke() ?: regex
                                    })
                                },
                                enabled = !regexFileActions.busy && assistant.regexes.isNotEmpty(),
                            ) {
                                Icon(Lucide.Download, contentDescription = null)
                                Text(stringResource(R.string.regex_export_all_json), modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                        Text(
                            text = stringResource(R.string.regex_import_export_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val haptic = LocalHapticFeedback.current
                        ReorderableColumn(
                            list = assistant.regexes,
                            onSettle = { fromIndex, toIndex -> onMoveRegex(fromIndex, toIndex) },
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) { _, regex, isDragging ->
                            key(regex.id) {
                                ReorderableItem(modifier = Modifier.fillMaxWidth()) {
                                    AssistantRegexCard(
                                        regex = regex,
                                        onDeleteRegex = onDeleteRegex,
                                        onExportRegex = regexFileActions::exportSingle,
                                        exportEnabled = !regexFileActions.busy,
                                        onRegisterExportDraft = { regexId, provider ->
                                            if (provider == null) regexExportDrafts.remove(regexId)
                                            else regexExportDrafts[regexId] = provider
                                        },
                                        onRegexNameChange = onRegexNameChange,
                                        onRegexFindRegexChange = onRegexFindRegexChange,
                                        onRegexReplaceStringChange = onRegexReplaceStringChange,
                                        onRegexTrimStringsChange = onRegexTrimStringsChange,
                                        onRegexMinDepthChange = onRegexMinDepthChange,
                                        onRegexMaxDepthChange = onRegexMaxDepthChange,
                                        onRegexTransform = onRegexTransform,
                                        modifier = Modifier.scale(if (isDragging) 0.95f else 1f),
                                        dragHandleModifier = Modifier
                                            .size(48.dp)
                                            .longPressDraggableHandle(
                                                enabled = assistant.regexes.size > 1,
                                                onDragStarted = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                                },
                                                onDragStopped = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                                }
                                            )
                                    )
                                }
                            }
                        }
                        Button(
                            onClick = onAddRegex,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(HugeIcons.Add01, null)
                        }
                    }
                }
            }
        }
    }
}
