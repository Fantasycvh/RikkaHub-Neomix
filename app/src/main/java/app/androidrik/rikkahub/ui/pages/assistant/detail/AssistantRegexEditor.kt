package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Download
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.regex.RegexPlacement
import app.androidrik.rikkahub.data.ai.regex.RegexSubstitute
import app.androidrik.rikkahub.data.ai.regex.splitSlashPattern
import app.androidrik.rikkahub.data.ai.regex.syncSlashPatternGlobalFlag
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.RegexDiagnosisIssue
import app.androidrik.rikkahub.data.model.diagnoseRegexRuleDetails
import app.androidrik.rikkahub.data.model.effectiveMarkdownOnly
import app.androidrik.rikkahub.data.model.effectivePlacement
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.hooks.rememberPersistedTextFieldState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.DragDropVertical
import kotlin.uuid.Uuid

@Composable
internal fun AssistantRegexCard(
    regex: AssistantRegex,
    onDeleteRegex: (Uuid) -> Unit,
    onExportRegex: (AssistantRegex) -> Unit,
    exportEnabled: Boolean,
    onRegisterExportDraft: (Uuid, (() -> AssistantRegex)?) -> Unit,
    onRegexNameChange: (Uuid, String) -> Unit,
    onRegexFindRegexChange: (Uuid, String) -> Unit,
    onRegexReplaceStringChange: (Uuid, String) -> Unit,
    onRegexTrimStringsChange: (Uuid, String) -> Unit,
    onRegexMinDepthChange: (Uuid, String) -> Unit,
    onRegexMaxDepthChange: (Uuid, String) -> Unit,
    onRegexTransform: (Uuid, (AssistantRegex) -> AssistantRegex) -> Unit,
    modifier: Modifier = Modifier,
    dragHandleModifier: Modifier = Modifier,
) {
    var expanded by remember {
        mutableStateOf(false)
    }
    val initialRegex = remember(regex.id) { regex }
    val latestRegex by rememberUpdatedState(regex)
    val registerExportDraft by rememberUpdatedState(onRegisterExportDraft)
    DisposableEffect(regex.id) {
        // Unregister only when the stable card leaves composition, never on collapse.
        onDispose { registerExportDraft(regex.id, null) }
    }
    // TextFieldState lives as long as the stable card, including collapse/reopen before persistence.
    // Imported fields can be megabytes long. Persist drafts through onCommit, never in the Activity Bundle.
    // 所有文本域统一走本地权威 + 去抖单向写出，resetKey 使用稳定 id（禁止用值或下标）
    val nameState = rememberPersistedTextFieldState(
        externalValue = regex.name,
        saveable = false,
        resetKey = regex.id,
        onCommit = { name -> onRegexNameChange(regex.id, name) },
    )
    val findRegexState = rememberPersistedTextFieldState(
        externalValue = regex.findRegex,
        saveable = false,
        resetKey = regex.id,
        onCommit = { findRegex -> onRegexFindRegexChange(regex.id, findRegex) },
    )
    val replaceStringState = rememberPersistedTextFieldState(
        externalValue = regex.replaceString,
        saveable = false,
        resetKey = regex.id,
        onCommit = { replaceString -> onRegexReplaceStringChange(regex.id, replaceString) },
    )
    val trimStringsState = rememberPersistedTextFieldState(
        externalValue = encodeTrimStringsForEditor(regex.trimStrings),
        saveable = false,
        resetKey = regex.id,
        onCommit = { lines -> onRegexTrimStringsChange(regex.id, lines) },
    )
    val minDepthState = rememberPersistedTextFieldState(
        externalValue = regex.minDepth?.toString().orEmpty(),
        resetKey = regex.id,
        onCommit = { raw -> onRegexMinDepthChange(regex.id, raw) },
    )
    val maxDepthState = rememberPersistedTextFieldState(
        externalValue = regex.maxDepth?.toString().orEmpty(),
        resetKey = regex.id,
        onCommit = { raw -> onRegexMaxDepthChange(regex.id, raw) },
    )

    val exportDraft = {
        regexExportDraft(
            regex = latestRegex,
            name = nameState.text.toString(),
            findRegex = findRegexState.text.toString(),
            replaceString = replaceStringState.text.toString(),
            trimStrings = trimStringsState.text.toString(),
            minDepth = minDepthState.text.toString(),
            maxDepth = maxDepthState.text.toString(),
            baseline = initialRegex,
        )
    }
    SideEffect { registerExportDraft(regex.id, exportDraft) }


    ElevatedCard(
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .padding(12.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = dragHandleModifier,
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = HugeIcons.DragDropVertical,
                        contentDescription = null,
                    )
                }
                Text(
                    text = regex.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(max = 200.dp)
                )
                Switch(
                    checked = regex.enabled,
                    onCheckedChange = { enabled ->
                        onRegexTransform(regex.id) { it.copy(enabled = enabled) }
                    },
                    modifier = Modifier.padding(start = 8.dp)
                )
                IconButton(
                    onClick = {
                        expanded = !expanded
                    }
                ) {
                    Icon(
                        imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                        contentDescription = null
                    )
                }
            }

            if (expanded) {
                OutlinedTextField(
                    state = nameState,
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    label = { Text(stringResource(R.string.assistant_page_regex_name)) }
                )

                OutlinedTextField(
                    state = findRegexState,
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 8),
                    label = { Text(stringResource(R.string.assistant_page_regex_find_regex)) },
                    placeholder = { Text("e.g., /\\b\\w+@\\w+\\.\\w+\\b/gi") },
                )

                OutlinedTextField(
                    state = replaceStringState,
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 8),
                    label = { Text(stringResource(R.string.assistant_page_regex_replace_string)) },
                    placeholder = { Text("e.g., [EMAIL] or {{match}}") },
                )

                OutlinedTextField(
                    state = trimStringsState,
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                    label = { Text(stringResource(R.string.assistant_page_regex_trim_strings)) },
                    placeholder = { Text(stringResource(R.string.assistant_page_regex_trim_strings_placeholder)) },
                )

                // 配置体检（只在编辑期提示，不改运行时行为）
                RegexDiagnosisWarnings(regex)

                val effectivePlacements = regex.effectivePlacement()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.assistant_page_regex_affecting_scopes),
                        style = MaterialTheme.typography.labelMedium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val editablePlacements = listOf(
                            RegexPlacement.USER_INPUT to R.string.assistant_page_regex_placement_user,
                            RegexPlacement.AI_OUTPUT to R.string.assistant_page_regex_placement_ai,
                            RegexPlacement.REASONING to R.string.assistant_page_regex_placement_reasoning,
                            RegexPlacement.WORLD_INFO to R.string.assistant_page_regex_placement_world_info,
                        )
                        editablePlacements.forEach { (placement, labelRes) ->
                            val selected = placement in effectivePlacements
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val next = if (selected) {
                                        effectivePlacements - placement
                                    } else {
                                        effectivePlacements + placement
                                    }
                                    onRegexTransform(regex.id) { current ->
                                        @Suppress("DEPRECATION")
                                        current.copy(
                                            placement = next,
                                            affectingScope = emptySet(),
                                        )
                                    }
                                },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                        if (RegexPlacement.SLASH_COMMAND in effectivePlacements) {
                            FilterChip(
                                selected = true,
                                enabled = false,
                                onClick = {},
                                label = { Text(stringResource(R.string.assistant_page_regex_placement_slash_inert)) },
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val isMarkdownOnly = regex.effectiveMarkdownOnly()
                    RegexCheckRow(
                        checked = isMarkdownOnly,
                        label = stringResource(R.string.assistant_page_regex_markdown_only),
                        onCheckedChange = { checked ->
                            onRegexTransform(regex.id) { current ->
                                @Suppress("DEPRECATION")
                                current.copy(markdownOnly = checked, visualOnly = false)
                            }
                        },
                    )
                    RegexCheckRow(
                        checked = regex.promptOnly,
                        label = stringResource(R.string.assistant_page_regex_prompt_only),
                        onCheckedChange = { checked ->
                            onRegexTransform(regex.id) { it.copy(promptOnly = checked) }
                        },
                    )
                    val currentFindTrimmed = findRegexState.text.toString().trim()
                    val currentFindParsed = splitSlashPattern(currentFindTrimmed)
                    val effectiveReplaceAll = if (currentFindParsed.isSlashDelimited) {
                        'g' in currentFindParsed.rawFlags.orEmpty()
                    } else {
                        regex.replaceAll
                    }
                    RegexCheckRow(
                        checked = effectiveReplaceAll,
                        label = stringResource(R.string.assistant_page_regex_replace_all),
                        onCheckedChange = { checked ->
                            val latestTrimmed = findRegexState.text.toString().trim()
                            val syncedFind = syncSlashPatternGlobalFlag(latestTrimmed, checked)
                            if (syncedFind != latestTrimmed && findRegexState.text.toString() != syncedFind) {
                                findRegexState.setTextAndPlaceCursorAtEnd(syncedFind)
                            }
                            onRegexTransform(regex.id) { current ->
                                val targetFind = if (syncedFind != latestTrimmed) {
                                    syncedFind
                                } else {
                                    syncSlashPatternGlobalFlag(current.findRegex, checked)
                                }
                                current.copy(findRegex = targetFind, replaceAll = checked)
                            }
                        },
                    )
                    RegexCheckRow(
                        checked = regex.runOnEdit,
                        label = stringResource(R.string.assistant_page_regex_run_on_edit),
                        onCheckedChange = { checked ->
                            onRegexTransform(regex.id) { it.copy(runOnEdit = checked) }
                        },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.assistant_page_regex_substitute_label),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            RegexSubstitute.NONE to R.string.assistant_page_regex_substitute_none,
                            RegexSubstitute.RAW to R.string.assistant_page_regex_substitute_raw,
                            RegexSubstitute.ESCAPED to R.string.assistant_page_regex_substitute_escaped,
                        ).forEach { (mode, labelRes) ->
                            FilterChip(
                                selected = regex.substituteRegex == mode,
                                onClick = {
                                    onRegexTransform(regex.id) { it.copy(substituteRegex = mode) }
                                },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        state = minDepthState,
                        modifier = Modifier.weight(1f),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(R.string.assistant_page_regex_min_depth)) },
                    )
                    OutlinedTextField(
                        state = maxDepthState,
                        modifier = Modifier.weight(1f),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(R.string.assistant_page_regex_max_depth)) },
                    )
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { onExportRegex(exportDraft()) },
                        enabled = exportEnabled,
                    ) {
                        Icon(Lucide.Download, contentDescription = null)
                        Text(stringResource(R.string.regex_export_json), modifier = Modifier.padding(start = 4.dp))
                    }
                    TextButton(onClick = { onDeleteRegex(regex.id) }) {
                        Icon(HugeIcons.Delete01, null)
                        Text(stringResource(R.string.delete), modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RegexCheckRow(
    checked: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/**
 * 一条正则规则的**编辑期提示**（见 [diagnoseRegexRuleDetails]）。
 * 只有展开编辑时才组合（调用点在 `if (expanded)` 内）；没有问题时整块不占位。
 */
@Composable
internal fun RegexDiagnosisWarnings(regex: AssistantRegex) {
    val diagnostics = remember(regex) { diagnoseRegexRuleDetails(regex) }
    if (diagnostics.isEmpty()) return
    val byIssue = diagnostics.groupBy { it.issue.name }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            RegexDiagnosisIssue.INVALID_FLAGS to R.string.assistant_page_regex_issue_invalid_flags,
            RegexDiagnosisIssue.INVALID_PATTERN to R.string.assistant_page_regex_issue_invalid,
            RegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX to R.string.assistant_page_regex_issue_unsupported_js,
            RegexDiagnosisIssue.NO_SCOPE to R.string.assistant_page_regex_issue_no_scope,
            RegexDiagnosisIssue.INERT_SLASH_COMMAND to R.string.assistant_page_regex_issue_inert_slash,
            RegexDiagnosisIssue.INVALID_DEPTH_RANGE to R.string.assistant_page_regex_issue_invalid_depth,
            RegexDiagnosisIssue.AMPLIFIES_OUTPUT to R.string.assistant_page_regex_issue_amplifies,
        ).forEach { (issue, textRes) ->
            val items = byIssue[issue.name] ?: return@forEach
            val baseText = stringResource(textRes)
            items.forEach { diag ->
                val fullText = if (!diag.detail.isNullOrBlank()) "$baseText (${diag.detail})" else baseText
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = HugeIcons.Alert02,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = fullText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/**
 * 将 `trimStrings` 编码为多行编辑器文本（每行一条；条目内部的 `\`、`\n`、`\r` 分别转义为 `\\`、`\n`、`\r`），
 * 防止 ST 常见的 `"trimStrings": ["\n"]` 在多行文本框中被拆成空行吞掉。
 */
internal fun encodeTrimStringsForEditor(items: List<String>): String =
    items.joinToString("\n", transform = ::encodeTrimStringItem)

internal fun decodeTrimStringsFromEditor(rawLines: String): List<String> =
    rawLines.split('\n')
        .map { line -> line.trimEnd('\r') }
        .filter { line -> line.isNotEmpty() }
        .map(::decodeTrimStringItem)

private fun encodeTrimStringItem(item: String): String {
    if ('\\' !in item && '\n' !in item && '\r' !in item) return item
    val sb = StringBuilder(item.length + 4)
    for (ch in item) {
        when (ch) {
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

private fun decodeTrimStringItem(line: String): String {
    if ('\\' !in line) return line
    val sb = StringBuilder(line.length)
    var i = 0
    while (i < line.length) {
        val ch = line[i]
        if (ch == '\\' && i + 1 < line.length) {
            when (line[i + 1]) {
                '\\' -> {
                    sb.append('\\')
                    i += 2
                    continue
                }
                'n' -> {
                    sb.append('\n')
                    i += 2
                    continue
                }
                'r' -> {
                    sb.append('\r')
                    i += 2
                    continue
                }
            }
        }
        sb.append(ch)
        i++
    }
    return sb.toString()
}
