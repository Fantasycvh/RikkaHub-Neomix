package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.data.ai.regex.splitSlashPattern
import app.androidrik.rikkahub.data.model.AssistantRegex

/** Export the visible edit state, not the persisted projection delayed by the debounce window. */
internal fun regexExportDraft(
    regex: AssistantRegex,
    name: String,
    findRegex: String,
    replaceString: String,
    trimStrings: String,
    minDepth: String,
    maxDepth: String,
    baseline: AssistantRegex = regex,
): AssistantRegex {
    // Untouched imported raw patterns may intentionally start/end with literal spaces.
    val findEdited = findRegex != baseline.findRegex
    val find = if (findEdited) findRegex.trim() else regex.findRegex
    val parsed = splitSlashPattern(find)
    return regex.copy(
        name = name,
        findRegex = find,
        replaceString = replaceString,
        trimStrings = if (trimStrings == encodeTrimStringsForEditor(baseline.trimStrings)) {
            regex.trimStrings
        } else {
            decodeTrimStringsFromEditor(trimStrings)
        },
        minDepth = minDepth.trim().toIntOrNull(),
        maxDepth = maxDepth.trim().toIntOrNull(),
        replaceAll = if (findEdited && parsed.isSlashDelimited) {
            'g' in parsed.rawFlags.orEmpty()
        } else {
            regex.replaceAll
        },
    )
}
