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

@Composable
internal fun CardPartsCard(
    assistant: Assistant,
    onUpdate: (Assistant) -> Unit,
    onCardSlotTextChange: (CardSlot, String) -> Unit,
    onRebuildPrompt: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val diverged = assistant.cardPartsDivergeFromSystemPrompt()

    Card(
        modifier = modifier,
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.assistant_page_card_parts),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                Icon(
                    imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(R.string.assistant_page_card_parts_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // 漂移提示：字段改了但 systemPrompt 还没重建 —— 不提示的话用户会以为改了没生效
            if (diverged) {
                Text(
                    text = stringResource(R.string.assistant_page_card_parts_diverged),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // 槽位视图：顺序 + 开关 + 内容，对齐 ST 的 prompt_order 槽位概念。
                    // 用 ReorderableColumn（与本页正则区同款）——该组件已解决嵌套滚动问题。
                    ReorderableColumn(
                        list = assistant.effectiveCardSlotOrder,
                        onSettle = { fromIndex, toIndex ->
                            onUpdate(assistant.moveCardSlot(fromIndex, toIndex))
                        },
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { index, slot, isDragging ->
                        key(slot) {
                            ReorderableItem(modifier = Modifier.fillMaxWidth()) {
                                CardSlotRow(
                                    slot = slot,
                                    index = index,
                                    assistant = assistant,
                                    onUpdate = onUpdate,
                                    onCardSlotTextChange = onCardSlotTextChange,
                                    modifier = Modifier.scale(if (isDragging) 0.95f else 1f),
                                    dragHandleModifier = Modifier
                                        .size(40.dp)
                                        .longPressDraggableHandle(
                                            enabled = assistant.effectiveCardSlotOrder.size > 1,
                                            onDragStarted = {
                                                haptic.performHapticFeedback(
                                                    HapticFeedbackType.GestureThresholdActivate
                                                )
                                            },
                                            onDragStopped = {
                                                haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                            }
                                        ),
                                )
                            }
                        }
                    }

                    // 零件 → 发送文本的单向重建：零件是源，systemPrompt 是产物。
                    // 用户手改 systemPrompt 后想要「回到卡片原文」时用。
                    Button(
                        onClick = onRebuildPrompt,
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
}

/** 角色卡槽位的展示名。 */
@Composable
internal fun CardSlot.label(): String = when (this) {
    CardSlot.GREETING -> stringResource(R.string.assistant_page_card_slot_greeting)
    CardSlot.SYSTEM_PROMPT -> stringResource(R.string.assistant_page_card_system_prompt)
    CardSlot.DESCRIPTION -> stringResource(R.string.assistant_page_card_description)
    CardSlot.PERSONALITY -> stringResource(R.string.assistant_page_card_personality)
    CardSlot.SCENARIO -> stringResource(R.string.assistant_page_card_scenario)
    CardSlot.EXAMPLE -> stringResource(R.string.assistant_page_card_example)
}

/**
 * 单个槽位：拖拽手柄 + 开关 + （开关打开时）内容编辑框。
 *
 * 开场白（[CardSlot.GREETING]）内容由姓名插值，故只给开关、不给编辑框。
 */
@Composable
internal fun CardSlotRow(
    slot: CardSlot,
    index: Int,
    assistant: Assistant,
    onUpdate: (Assistant) -> Unit,
    onCardSlotTextChange: (CardSlot, String) -> Unit,
    modifier: Modifier = Modifier,
    dragHandleModifier: Modifier = Modifier,
) {
    val enabled = slot !in assistant.disabledCardSlots

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = HugeIcons.DragDropVertical,
                contentDescription = stringResource(R.string.assistant_page_card_slot_drag),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = dragHandleModifier,
            )
            Text(
                text = "${index + 1}. ${slot.label()}",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
            )
            Switch(
                checked = enabled,
                onCheckedChange = { on ->
                    onUpdate(
                        assistant.copy(
                            disabledCardSlots = if (on) {
                                assistant.disabledCardSlots - slot
                            } else {
                                assistant.disabledCardSlots + slot
                            }
                        )
                    )
                },
            )
        }

        // 内容编辑：开场白无独立内容（由姓名生成），其余槽位按类型读写对应字段
        CardSlotValueField(
            slot = slot,
            assistant = assistant,
            enabled = enabled,
            onCardSlotTextChange = onCardSlotTextChange,
        )
    }
}

/**
 * 槽位内容编辑框；[CardSlot.GREETING] 渲染为只读说明（内容由姓名插值）。
 */
@Composable
internal fun CardSlotValueField(
    slot: CardSlot,
    assistant: Assistant,
    enabled: Boolean,
    onCardSlotTextChange: (CardSlot, String) -> Unit,
) {
    if (slot == CardSlot.GREETING) {
        Text(
            text = stringResource(R.string.assistant_page_card_slot_greeting_value, assistant.name),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    val value = when (slot) {
        CardSlot.SYSTEM_PROMPT -> assistant.cardSystemPrompt
        CardSlot.DESCRIPTION -> assistant.cardDescription
        CardSlot.PERSONALITY -> assistant.cardPersonality
        CardSlot.SCENARIO -> assistant.cardScenario
        CardSlot.EXAMPLE -> assistant.cardExampleDialogue
        CardSlot.GREETING -> null
    }

    // 关掉的槽位不要求编辑；但仍允许查看内容（灰显），避免「关了以后看不到原先写了什么」
    CardPartField(
        slot = slot,
        label = slot.label(),
        value = value,
        onCommit = { text -> onCardSlotTextChange(slot, text) },
        enabled = enabled,
    )
}

@Composable
internal fun CardPartField(
    slot: CardSlot,
    label: String,
    value: String?,
    onCommit: (String) -> Unit,
    enabled: Boolean = true,
) {
    // 旧写法 `var text by remember(value)` 把持久态当 key：每次落盘回灌就重建缓冲
    // （打字中被重置）。改成本地权威 + 去抖写出；resetKey 用槽位本身（唯一且稳定）。
    val state = rememberPersistedTextFieldState(
        externalValue = value.orEmpty(),
        resetKey = slot,
        onCommit = onCommit,
        saveable = false,
    )

    OutlinedTextField(
        state = state,
        label = { Text(label) },
        enabled = enabled,
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 6),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 备用开场白单选（批次 5c）：与导入侧同款形态（AlertDialog + RadioButton，无文本编辑，IME 安全）。
 * 选中的条目替换 presetMessages[0]，原首条并入备用池尾部——池不丢条目，可反复换。
 */
@Composable
internal fun GreetingPickerDialog(
    greetings: List<String>,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    var picked by remember { mutableStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.assistant_page_replace_from_alternate_greetings)) },
        text = {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                greetings.forEachIndexed { index, greeting ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { picked = index },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadioButton(selected = picked == index, onClick = { picked = index })
                        Text(
                            text = greeting.take(80) + if (greeting.length > 80) "..." else "",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(picked) }) {
                Text(stringResource(R.string.assistant_importer_pick_greeting_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}
