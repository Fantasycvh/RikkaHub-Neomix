package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.transformers.DefaultPlaceholderProvider
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.CardSlot
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.Tag
import app.androidrik.rikkahub.ui.components.ui.TextAreaActions
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.insertAtCursor
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide

/** Keep a single buffer per slot, including when the advanced group is collapsed or reordered. */
@Composable
internal fun rememberCardEditors(
    assistant: Assistant,
    onCommit: (CardSlot, String) -> Unit,
): Map<CardSlot, TextFieldState> = buildMap {
    for (slot in CardSlot.entries) {
        val value = when (slot) {
            CardSlot.DESCRIPTION -> assistant.cardDescription
            CardSlot.PERSONALITY -> assistant.cardPersonality
            CardSlot.SYSTEM_PROMPT -> assistant.cardSystemPrompt
            CardSlot.SCENARIO -> assistant.cardScenario
            CardSlot.EXAMPLE -> assistant.cardExampleDialogue
            CardSlot.GREETING -> continue // Generated from the name, not the first chat message.
        }
        put(slot, rememberPersistedTextFieldState(
            externalValue = value.orEmpty(),
            resetKey = assistant.id to slot,
            onCommit = { onCommit(slot, it) },
            saveable = false,
        ))
    }
}

/** Snapshot only on an explicit rebuild, including keystrokes still inside the debounce window. */
internal fun Assistant.withCardDrafts(editors: Map<CardSlot, TextFieldState>): Assistant {
    fun draft(slot: CardSlot, original: String?): String? =
        editors.getValue(slot).text.toString().takeUnless { it.isEmpty() && original == null }
    return copy(
        cardDescription = draft(CardSlot.DESCRIPTION, cardDescription),
        cardPersonality = draft(CardSlot.PERSONALITY, cardPersonality),
        cardSystemPrompt = draft(CardSlot.SYSTEM_PROMPT, cardSystemPrompt),
        cardScenario = draft(CardSlot.SCENARIO, cardScenario),
        cardExampleDialogue = draft(CardSlot.EXAMPLE, cardExampleDialogue),
    )
}

@Composable
internal fun PersonaCard(
    assistant: Assistant,
    editors: Map<CardSlot, TextFieldState>,
    opening: TextFieldState?,
    onRebuild: () -> Unit,
) {
    val description = editors.getValue(CardSlot.DESCRIPTION)
    val personality = editors.getValue(CardSlot.PERSONALITY)
    Card(colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PromptTitle(stringResource(R.string.assistant_prompt_persona))
            PromptField(
                state = description,
                label = stringResource(R.string.assistant_prompt_identity),
                enabled = CardSlot.DESCRIPTION !in assistant.disabledCardSlots,
            )
            PromptField(
                state = personality,
                label = stringResource(R.string.assistant_prompt_voice),
                enabled = CardSlot.PERSONALITY !in assistant.disabledCardSlots,
            )
            if (opening != null) {
                PromptField(opening, stringResource(R.string.assistant_prompt_opening))
            } else {
                PromptNote(stringResource(R.string.assistant_prompt_user_first))
            }
            if (description.text.isNotBlank() || personality.text.isNotBlank()) {
                PromptNote(stringResource(R.string.assistant_prompt_persona_hint))
                AppTextButton(onClick = onRebuild, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.assistant_prompt_apply_persona))
                }
            }
        }
    }
}

@Composable
internal fun SystemPromptCard(state: TextFieldState, modifier: Modifier = Modifier) {
    var showVariables by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.assistant_page_system_prompt)
    Card(modifier = modifier, colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PromptTitle(stringResource(R.string.assistant_prompt_unified), Modifier.weight(1f))
                TextAreaActions(state = state, label = label)
            }
            PromptField(state, label, maxLines = 10)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PromptNote(
                    stringResource(R.string.assistant_detail_summary_prompt_chars, state.text.length),
                    Modifier.weight(1f),
                )
                AppTextButton(onClick = { showVariables = !showVariables }) {
                    Text(stringResource(R.string.assistant_prompt_variables))
                    Icon(if (showVariables) Lucide.ChevronUp else Lucide.ChevronDown, null)
                }
            }
            if (showVariables) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DefaultPlaceholderProvider.placeholders.forEach { (k, info) ->
                        Tag(onClick = { state.insertAtCursor("{{$k}}") }) {
                            info.displayName()
                            Text(": {{$k}}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun PromptNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun PromptField(state: TextFieldState, label: String, enabled: Boolean = true, maxLines: Int = 6) {
    val colors = MaterialTheme.colorScheme
    val fill = lerp(colors.surface, colors.onSurface, 0.04f)
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val halo by animateColorAsState(colors.primary.copy(alpha = if (focused) 0.16f else 0f), tween(150))
    val scroll = rememberScrollState()
    AppOutlinedTextField(
        state = state,
        enabled = enabled,
        labelPosition = TextFieldLabelPosition.Inside(isAlwaysMinimized = true),
        label = { Text(label) },
        interactionSource = interactions,
        scrollState = scroll,
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = maxLines),
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 23.sp),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = fill,
            unfocusedContainerColor = fill,
            unfocusedBorderColor = colors.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth().drawBehind {
            val pad = 3.dp.toPx()
            drawRoundRect(halo, Offset(-pad, -pad), Size(size.width + 2 * pad, size.height + 2 * pad),
                CornerRadius(13.dp.toPx()))
        },
    )
    if (focused && scroll.maxValue in 1 until Int.MAX_VALUE) {
        Text(
            stringResource(R.string.assistant_prompt_scroll),
            style = MaterialTheme.typography.labelSmall,
            color = colors.primary,
        )
    }
}
