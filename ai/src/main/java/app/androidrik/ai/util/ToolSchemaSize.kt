package app.androidrik.ai.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.common.tokenizer.TokenizerRegistry

/**
 * 工具 schema 在**实际发给 provider 时**占多少 token（用于排查"谁吃掉了上下文"）。
 *
 * 为什么要按 provider 分形状、而不是拿 `description.length` 粗算：四个 provider 下发的
 * tool schema **不是同一个东西**——OpenAI 用 `{type,function:{...}}` 包装、Claude 换成
 * `input_schema` 键、Google 用 `functionDeclarations` 并按白名单**剥掉** `enum`/`format`/`deprecated`/`$defs`
 * 等 Gemini Schema 不支持的字段，且前两者会经 [ensureArrayItems] 补 `items`。实测三者体积差在 10% 以内，
 * 但「精确」的定义必须绑定到具体 provider，否则数字不可解释。
 *
 * 用途是**定位大头**（例如 MCP 服务器下发的几十个工具），不是计费级精确；字符→token
 * 仍用 `cjk/1.5 + other/4` 的启发式口径（与 `ContextLength` 一致）。
 */
object ToolSchemaSize {

    /** 单个工具的 token 估算（含 provider 包装与形状变换）。 */
    fun estimate(
        tool: Tool,
        providerType: ProviderSetting?,
        json: Json,
    ): Int {
        val text = runCatching {
            json.encodeToString(JsonElement.serializer(), wireElement(tool, providerType, json))
        }.getOrNull() ?: return 0
        return estimateTextTokens(text)
    }

    /**
     * 单个工具**实际下发的 JSON 文本**（已按 provider 形状包装、并做 `ensureArrayItems` 归一化）。
     *
     * 与 [estimate] 共用同一份 [wireElement]，故「估算的字节」与「展示的字节」必然一致——
     * 拼装预览用它渲染 schema 原文，避免两处各自拼 JSON 而漂移。
     */
    fun wireJson(
        tool: Tool,
        providerType: ProviderSetting?,
        json: Json,
    ): String = runCatching {
        json.encodeToString(JsonElement.serializer(), wireElement(tool, providerType, json))
    }.getOrElse { "" }

    /** 按 provider 的**实际下发形状**包装工具（估算与展示的唯一真相源）。 */
    private fun wireElement(
        tool: Tool,
        providerType: ProviderSetting?,
        json: Json,
    ): JsonElement {
        val interactions = providerType is ProviderSetting.Google &&
            providerType.useInteractionsApi && providerType.supportsInteractionsApi
        val schemaElement = runCatching {
            val parameters = tool.parameters()
            if (providerType is ProviderSetting.Google && parameters == null) null else json.encodeToJsonElement(
                InputSchema.serializer(),
                parameters ?: InputSchema.Obj(properties = JsonObject(emptyMap()))
            )
        }.getOrNull()

        return when (providerType) {
            is ProviderSetting.Claude -> buildJsonObject {
                put("name", tool.name)
                put("description", tool.description)
                put("input_schema", schemaElement ?: JsonObject(emptyMap()))
                if (tool.deferLoading) put("defer_loading", true)
            }
            // OpenAI Responses API 与 Chat Completions 形状相同（都是 {type,function:{...}}）
            // 账号类（P4 接入）里 ChatGPT 也走 Responses 形状；Grok 复用 OpenAI 兼容形状
            is ProviderSetting.OpenAI -> if (providerType.useResponseApi && tool.isDeferredToolSearch) {
                buildJsonObject {
                    put("type", "tool_search")
                    put("execution", "client")
                    put("description", tool.description)
                    put("parameters", schemaElement?.ensureArrayItems() ?: JsonObject(emptyMap()))
                }
            } else {
                buildJsonObject {
                    put("type", "function")
                    put("function", buildJsonObject {
                        put("name", tool.name)
                        put("description", tool.description)
                        put("parameters", schemaElement?.ensureArrayItems() ?: JsonObject(emptyMap()))
                    })
                }
            }
            is ProviderSetting.Account -> buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("parameters", schemaElement?.ensureArrayItems() ?: JsonObject(emptyMap()))
                })
            }
            is ProviderSetting.Google -> buildJsonObject {
                if (interactions) put("type", "function")
                put("name", tool.name)
                put("description", tool.description)
                if (interactions) {
                    schemaElement?.let { put("parameters", it.googleInteractionSchema()) }
                } else {
                    put("parameters", schemaElement?.googleFunctionSchema() ?: JsonNull)
                }
            }
            // 未知/自定义类型：按最常见的 OpenAI 形状估（与 provider 默认 OpenAI 兼容一致）
            null -> buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("parameters", schemaElement?.ensureArrayItems() ?: JsonObject(emptyMap()))
                })
            }
        }
    }

    /** 一批工具的 token 估算合计。 */
    fun estimate(
        tools: List<Tool>,
        providerType: ProviderSetting?,
        json: Json,
    ): Int = tools.sumOf { estimate(it, providerType, json) }

    /** 首轮实际进入上下文的常驻工具 token 估算（排除延迟加载池）。 */
    fun estimateActive(
        tools: List<Tool>,
        providerType: ProviderSetting?,
        json: Json,
    ): Int = tools.filterNot { it.deferLoading }.sumOf { estimate(it, providerType, json) }

    /** 延迟加载池内工具的潜在 schema token 估算（按需检索后才进入上下文）。 */
    fun estimateDeferred(
        tools: List<Tool>,
        providerType: ProviderSetting?,
        json: Json,
    ): Int = tools.filter { it.deferLoading }.sumOf { estimate(it, providerType, json) }

}

/**
 * Gemini API 与 Vertex AI 的 `Schema` 共同支持的字段（吸收上游 `559c1dafc` 白名单，关闭 #2484 根因）。
 *
 * 出现任何未定义的字段都会让整个请求返回 400，而 MCP 工具可能携带任意 JSON Schema 关键字（`deprecated`、
 * `oneOf`、`$ref` 等），黑名单永远追不完，因此改白名单。`format` 和 `enum` 虽有定义但只接受部分取值，不发送。
 * https://ai.google.dev/api/caching#Schema
 */
private val googleSupportedKeywords = setOf(
    "type", "title", "description", "nullable", "default", "example",
    "properties", "required", "propertyOrdering", "minProperties", "maxProperties",
    "items", "minItems", "maxItems",
    "minLength", "maxLength", "pattern",
    "minimum", "maximum",
    "anyOf",
)

private val interactionsUnsupportedKeywords = setOf("propertyNames", "deprecated")

/**
 * Gemini `functionDeclarations.parameters` 白名单过滤。
 * 只递归 schema 位置（`properties` 的 value、`anyOf` 元素、`items`），因此与关键字同名的参数名以及
 * `default`/`example` 字面量原样保留；同时保留本仓既有的 array 缺 `items` 自动补齐（Gemini 必填）。
 */
internal fun JsonElement.googleFunctionSchema(): JsonElement {
    if (this !is JsonObject) return this
    return buildJsonObject {
        this@googleFunctionSchema.forEach { (key, value) ->
            if (key !in googleSupportedKeywords) return@forEach
            put(
                key,
                when {
                    key == "properties" && value is JsonObject ->
                        JsonObject(value.mapValues { it.value.googleFunctionSchema() })
                    key == "anyOf" && value is JsonArray ->
                        JsonArray(value.map { it.googleFunctionSchema() })
                    key == "items" -> value.googleFunctionSchema()
                    else -> value
                },
            )
        }
        if (isArrayTyped() && "items" !in this@googleFunctionSchema) {
            put("items", buildJsonObject { put("type", "string") })
        }
    }
}

internal fun JsonElement.googleInteractionSchema(): JsonElement = normalizeSchema(interactionsUnsupportedKeywords)

private val schemaDataKeys = setOf("type", "default", "examples", "example", "enum", "const")
private val schemaMaps = setOf("properties", "patternProperties", "definitions", "\$defs", "dependentSchemas")
private val schemaChildren = setOf(
    "items", "prefixItems", "contains", "additionalItems", "additionalProperties", "propertyNames",
    "unevaluatedItems", "unevaluatedProperties", "allOf", "anyOf", "oneOf", "not", "if", "then", "else",
    "contentSchema",
)

/** Traverse only schema positions. Never interpret defaults, examples or user-defined names as keywords. */
private fun JsonElement.normalizeSchema(unsupported: Set<String>): JsonElement = when (this) {
    is JsonArray -> JsonArray(map { it.normalizeSchema(unsupported) })
    is JsonObject -> buildJsonObject {
        this@normalizeSchema.forEach { (key, value) ->
            if (key in unsupported) return@forEach
            put(key, when {
                key in schemaMaps && value is JsonObject ->
                    JsonObject(value.mapValues { it.value.normalizeSchema(unsupported) })
                key in schemaChildren -> value.normalizeSchema(unsupported)
                else -> value
            })
        }
        if (this@normalizeSchema.isArrayTyped() && "items" !in this@normalizeSchema) {
            put("items", buildJsonObject { put("type", "string") })
        }
    }
    else -> this
}

/**
 * schema 文本的 token 数：**真 tokenizer 优先**，不可用（未预热/装载失败）时退回字符启发式
 * （CJK 1.5 字符/token、其余 4 字符/token）——与 `app` 侧 `ContextLength.estimateTokens` 同一分层：
 * 真值在 `common` 的 `TokenizerRegistry`，这里只是"取不到就退"的兜底。两处口径必须一致，
 * 否则"预览说还有空间、run 却撞墙"这类差异无法解释。
 */
private fun estimateTextTokens(text: String): Int {
    if (text.isEmpty()) return 0
    TokenizerRegistry.count(text)?.let { return it }
    var cjk = 0
    var other = 0
    for (ch in text) {
        if (ch in '\u4e00'..'\u9fff' || ch in '\u3040'..'\u30ff' || ch in '\uac00'..'\ud7af') {
            cjk++
        } else {
            other++
        }
    }
    return (cjk / 1.5 + other / 4.0).toInt().coerceAtLeast(0)
}

/**
 * 数组类型属性必须带 `items` 声明（缺则补 `{"type":"string"}`），递归处理嵌套
 * properties 与 items——与 provider 发送时所做的归一化一致，故估算体积必须套用它。
 *
 * 原定义在 `GoogleProvider`（Gemini 校验 `missing field: ...items` 所需，上游
 * 9851d037/f7869e35 未覆盖），现提升到此处供 [ToolSchemaSize] 复用——**只有一份实现**，
 * 避免估算与真实发送的形状漂移。
 */
fun JsonElement.ensureArrayItems(): JsonElement {
    // Legacy callers can also pass a bare map of property names to schemas.
    if (this is JsonObject && values.all { it is JsonObject } &&
        (this["type"] is JsonObject || keys.none { it in schemaMaps || it in schemaChildren || it in schemaDataKeys })
    ) {
        return ensurePropertyArrayItems()
    }
    return normalizeSchema(emptySet())
}

/** Explicit entry for bare property maps with names such as "default" or "properties". */
fun JsonObject.ensurePropertyArrayItems(): JsonObject =
    JsonObject(mapValues { it.value.normalizeSchema(emptySet()) })

/** type 判定：`"array"` 或 type 列表含 "array"；畸形 type 按非数组处理、不抛。 */
private fun JsonObject.isArrayTyped(): Boolean {
    val typeElement = this["type"] ?: return false
    return when (typeElement) {
        is JsonPrimitive -> typeElement.contentOrNull == "array"
        is kotlinx.serialization.json.JsonArray ->
            typeElement.any { (it as? JsonPrimitive)?.contentOrNull == "array" }
        else -> false
    }
}
