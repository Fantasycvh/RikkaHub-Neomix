package app.androidrik.rikkahub.data.ai.regex

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.uuid.Uuid

data class ParsedRegexScript(
    val script: TavernRegexScript,
    val warnings: List<String> = emptyList(),
    val inert: Boolean = false,
)

/**
 * SillyTavern 正则脚本 JSON 编解码器（结构化映射，不保留 `raw_json`）。
 */
object RegexScriptJson {

    private val PLACEMENT_CODES: Map<RegexPlacement, Int> = mapOf(
        RegexPlacement.USER_INPUT to 1,
        RegexPlacement.AI_OUTPUT to 2,
        RegexPlacement.SLASH_COMMAND to 3,
        RegexPlacement.WORLD_INFO to 5,
        RegexPlacement.REASONING to 6,
    )

    fun parse(node: JsonObject): ParsedRegexScript {
        val warnings = mutableListOf<String>()

        val id = node.stringField("id")?.let { rawId ->
            runCatching { Uuid.parse(rawId) }.getOrNull()
        } ?: Uuid.random()

        val name = node.stringField("scriptName", "script_name", "name").orEmpty()

        val disabled = node.booleanField("disabled")
        val enabled = when {
            disabled != null -> !disabled
            else -> node.booleanField("enabled") ?: true
        }

        val findRegex = node.stringField("findRegex", "find_regex").orEmpty()
        val replaceString = node.stringField("replaceString", "replace_string").orEmpty()

        val trimStrings = node.arrayField("trimStrings", "trim_strings")
            ?.mapNotNull { element -> (element as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull }
            ?: emptyList()

        val placements = linkedSetOf<RegexPlacement>()
        node.arrayField("placement")?.forEach { element ->
            val prim = element as? JsonPrimitive
            val intCode = prim?.intOrNull ?: prim?.contentOrNull?.trim()?.toIntOrNull()
            val textCode = prim?.contentOrNull?.trim()?.uppercase()
            when {
                intCode == 1 || textCode == "USER_INPUT" -> placements += RegexPlacement.USER_INPUT
                intCode == 2 || textCode == "AI_OUTPUT" -> placements += RegexPlacement.AI_OUTPUT
                intCode == 3 || textCode == "SLASH_COMMAND" -> placements += RegexPlacement.SLASH_COMMAND
                intCode == 5 || textCode == "WORLD_INFO" -> placements += RegexPlacement.WORLD_INFO
                intCode == 6 || textCode == "REASONING" -> placements += RegexPlacement.REASONING
                // 旧整数 0 (MD_DISPLAY) 与 4 (旧 SEND_AS) 在 ST 中已废弃，静默忽略
                intCode == 0 || intCode == 4 -> Unit
                else -> warnings += "未知 placement 值已忽略: ${prim?.contentOrNull ?: element.toString()}"
            }
        }

        val markdownOnly = node.booleanField("markdownOnly", "markdown_only", "only_format_display") ?: false
        val promptOnly = node.booleanField("promptOnly", "prompt_only", "only_format_prompt") ?: false
        val runOnEdit = node.booleanField("runOnEdit", "run_on_edit") ?: false

        val substituteRegex = parseSubstituteRegex(node.field("substituteRegex", "substitute_regex"), warnings)

        val minDepth = parseDepth(node.field("minDepth", "min_depth"), "minDepth", warnings)
        val maxDepth = parseDepth(node.field("maxDepth", "max_depth"), "maxDepth", warnings)

        val parsedPattern = splitSlashPattern(findRegex)
        val replaceAll = if (parsedPattern.isSlashDelimited) {
            'g' in parsedPattern.rawFlags.orEmpty()
        } else {
            node.booleanField("replaceAll", "replace_all") ?: false
        }

        val script = TavernRegexScript(
            id = id,
            name = name,
            enabled = enabled,
            findRegex = findRegex,
            replaceString = replaceString,
            trimStrings = trimStrings,
            placement = placements.toSet(),
            markdownOnly = markdownOnly,
            promptOnly = promptOnly,
            substituteRegex = substituteRegex,
            runOnEdit = runOnEdit,
            minDepth = minDepth,
            maxDepth = maxDepth,
            replaceAll = replaceAll,
            legacyJavaReplacement = node.booleanField("rikkaLegacyJavaReplacement") ?: false,
        )
        return ParsedRegexScript(
            script = script,
            warnings = warnings,
            inert = script.placement == setOf(RegexPlacement.SLASH_COMMAND),
        )
    }

    fun parseList(array: JsonArray): List<ParsedRegexScript> =
        array.mapNotNull { element ->
            (element as? JsonObject)?.let(::parse)
        }

    fun serialize(script: TavernRegexScript): JsonObject {
        val serializedFindRegex = syncGlobalFlag(script.findRegex, script.replaceAll)
        val placementCodes = script.placement
            .mapNotNull { PLACEMENT_CODES[it] }
            .sorted()
            .map { JsonPrimitive(it) }
        val substituteCode = when (script.substituteRegex) {
            RegexSubstitute.NONE -> 0
            RegexSubstitute.RAW -> 1
            RegexSubstitute.ESCAPED -> 2
        }

        return JsonObject(
            mapOf(
                "id" to JsonPrimitive(script.id.toString()),
                "scriptName" to JsonPrimitive(script.name),
                "findRegex" to JsonPrimitive(serializedFindRegex),
                "replaceString" to JsonPrimitive(script.replaceString),
                "trimStrings" to JsonArray(script.trimStrings.map(::JsonPrimitive)),
                "placement" to JsonArray(placementCodes),
                "disabled" to JsonPrimitive(!script.enabled),
                "markdownOnly" to JsonPrimitive(script.markdownOnly),
                "promptOnly" to JsonPrimitive(script.promptOnly),
                "runOnEdit" to JsonPrimitive(script.runOnEdit),
                "substituteRegex" to JsonPrimitive(substituteCode),
                "minDepth" to (script.minDepth?.let(::JsonPrimitive) ?: JsonNull),
                "maxDepth" to (script.maxDepth?.let(::JsonPrimitive) ?: JsonNull),
            ) + if (script.legacyJavaReplacement) {
                mapOf("rikkaLegacyJavaReplacement" to JsonPrimitive(true))
            } else emptyMap()
        )
    }

    /**
     * 导入去重键 = `name + findRegex + replaceString + placement`（序列化为无歧义 JSON 数组文本）。
     */
    fun dedupKey(script: TavernRegexScript): String {
        val placementNames = script.placement.map { it.name }.sorted()
        return JsonArray(
            listOf(
                JsonPrimitive(script.name),
                JsonPrimitive(script.findRegex),
                JsonPrimitive(script.replaceString),
                JsonArray(placementNames.map(::JsonPrimitive)),
                JsonPrimitive(script.legacyJavaReplacement),
            )
        ).toString()
    }

    private fun syncGlobalFlag(rawPattern: String, replaceAll: Boolean): String {
        if (rawPattern.isEmpty()) return ""
        val parsed = splitSlashPattern(rawPattern)
        if (parsed.isSlashDelimited) {
            return syncSlashPatternGlobalFlag(rawPattern, replaceAll)
        }
        val escapedBody = escapeUnescapedForwardSlashes(rawPattern)
        return if (replaceAll) "/$escapedBody/g" else "/$escapedBody/"
    }

    private fun escapeUnescapedForwardSlashes(pattern: String): String {
        if ('/' !in pattern) return pattern
        val sb = StringBuilder(pattern.length + 4)
        var backslashes = 0
        for (ch in pattern) {
            if (ch == '\\') {
                backslashes++
                sb.append(ch)
            } else {
                if (ch == '/' && (backslashes and 1) == 0) {
                    sb.append('\\')
                }
                backslashes = 0
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun parseSubstituteRegex(element: JsonElement?, warnings: MutableList<String>): RegexSubstitute {
        val prim = element as? JsonPrimitive ?: return RegexSubstitute.NONE
        val intVal = prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
        val textVal = prim.contentOrNull?.trim()?.uppercase()
        return when {
            intVal == 0 || textVal == "NONE" -> RegexSubstitute.NONE
            intVal == 1 || textVal == "RAW" -> RegexSubstitute.RAW
            intVal == 2 || textVal == "ESCAPED" -> RegexSubstitute.ESCAPED
            element is JsonNull -> RegexSubstitute.NONE
            else -> {
                warnings += "未知 substituteRegex 值已降级为 NONE: ${prim.contentOrNull ?: element}"
                RegexSubstitute.NONE
            }
        }
    }

    private fun parseDepth(element: JsonElement?, fieldName: String, warnings: MutableList<String>): Int? {
        if (element == null || element is JsonNull) return null
        val prim = element as? JsonPrimitive
        if (prim == null) {
            warnings += "$fieldName 不是有效整数，已忽略"
            return null
        }
        prim.intOrNull?.let { return it }
        val text = prim.contentOrNull?.trim()
        if (text.isNullOrEmpty()) return null
        return text.toIntOrNull().also { parsed ->
            if (parsed == null) {
                warnings += "$fieldName 无法解析为整数 ($text)，已忽略"
            }
        }
    }

    private fun JsonObject.field(vararg names: String): JsonElement? {
        for (name in names) {
            this[name]?.let { return it }
        }
        return null
    }

    private fun JsonObject.stringField(vararg names: String): String? =
        (field(*names) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.booleanField(vararg names: String): Boolean? {
        val prim = field(*names) as? JsonPrimitive ?: return null
        prim.booleanOrNull?.let { return it }
        return when (prim.contentOrNull?.trim()?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    private fun JsonObject.arrayField(vararg names: String): JsonArray? =
        field(*names) as? JsonArray
}
