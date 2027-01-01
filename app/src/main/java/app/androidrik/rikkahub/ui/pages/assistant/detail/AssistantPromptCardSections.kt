package app.androidrik.rikkahub.ui.pages.assistant.detail

import me.rerere.hugeicons.HugeIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.key
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import sh.calvin.reorderable.ReorderableColumn
import sh.calvin.reorderable.ReorderableItem
import me.rerere.hugeicons.stroke.DragDropVertical
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.CardSlot
import app.androidrik.rikkahub.data.model.effectiveCardSlotOrder
import app.androidrik.rikkahub.data.model.moveCardSlot

/**
 * SPEC IA-RoundA §3.2：角色卡槽位排序与开关的内联编辑器（外层已是 `settingAdvancedGroup` 折叠，不再内嵌二级折叠）。
 * 「用这些字段重新生成系统提示词」动作由调用方放在折叠底部独立动作区。
 */
@Composable
internal fun CardSlotsReorderableEditor(
    assistant: Assistant,
    onUpdate: ((Assistant) -> Assistant) -> Unit,
    editors: Map<CardSlot, TextFieldState>,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    ReorderableColumn(
        list = assistant.effectiveCardSlotOrder,
        onSettle = { fromIndex, toIndex ->
            onUpdate { it.moveCardSlot(fromIndex, toIndex) }
        },
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) { index, slot, isDragging ->
        key(slot) {
            ReorderableItem(modifier = Modifier.fillMaxWidth()) {
                CardSlotRow(
                    slot = slot,
                    index = index,
                    assistant = assistant,
                    onUpdate = onUpdate,
                    editor = editors[slot],
                    modifier = Modifier.scale(if (isDragging) 0.95f else 1f),
                    dragHandleModifier = Modifier
                        .size(40.dp)
                        .longPressDraggableHandle(
                            enabled = assistant.effectiveCardSlotOrder.size > 1,
                            onDragStarted = {
                                haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            },
                            onDragStopped = {
                                haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
                            }
                        ),
                )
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
    onUpdate: ((Assistant) -> Assistant) -> Unit,
    editor: TextFieldState?,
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
                    onUpdate { current ->
                        val disabled = current.disabledCardSlots
                        current.copy(disabledCardSlots = if (on) disabled - slot else disabled + slot)
                    }
                },
            )
        }

        when (slot) {
            CardSlot.GREETING -> Text(
                text = stringResource(R.string.assistant_page_card_slot_greeting_value, assistant.name),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // The two main fields stay mounted in PersonaCard; never mount a second editor.
            CardSlot.DESCRIPTION, CardSlot.PERSONALITY -> Unit
            else -> PromptField(checkNotNull(editor), slot.label(), enabled)
        }
    }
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
    var picked by remember(greetings) { mutableStateOf(0) }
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
