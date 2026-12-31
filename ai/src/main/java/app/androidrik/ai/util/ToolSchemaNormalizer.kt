package app.androidrik.ai.util

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * 工具 schema 的**发送形状归一化**（单一真相源）。
 *
 * 各 provider 对 JSON Schema 的容忍度不同：Gemini 的 `functionDeclarations` 只接受白名单字段、
 * array 必须带 `items`；Google Interactions 不接受 `propertyNames`/`deprecated`；OpenAI 兼容路径
 * 同样需要补 `items`。这些规则同时被**真实请求体拼装**（GoogleProvider / InteractionsAPI /
 * ChatCompletionsAPI / ResponseAPI）与 **token 估算/预览**（[ToolSchemaSize]）使用——
 * 放在同一个文件、同一组函数里，避免「预览估算的形状」与「实际发出去的形状」漂移。
 *
 * 约束：`normalizeSchema` 只沿 schema 位置递归遍历，绝不把 `default`/`examples` 或与关键字
 * 同名的**用户自定义属性名**当作关键字处理。
 */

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

/** Responses 的顶层、additional_tools、延迟加载回放和预览共用扁平声明。 */
internal fun Tool.responsesDeclaration(json: Json, asSearch: Boolean): JsonObject {
    val schema = parameters() ?: InputSchema.Obj(properties = JsonObject(emptyMap()))
    return buildJsonObject {
        put("type", if (asSearch) "tool_search" else "function")
        if (asSearch) put("execution", "client") else put("name", name)
        put("description", description)
        put("parameters", json.encodeToJsonElement(InputSchema.serializer(), schema).ensureArrayItems())
        // 省略 strict 时 Responses 默认按严格模式处理，会把可选字段变成必填 (#1990)。
        if (!asSearch) put("strict", false)
    }
}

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
 * 数组类型属性必须带 `items` 声明（缺则补 `{"type":"string"}`），递归处理嵌套
 * properties 与 items——与 provider 发送时所做的归一化一致，故估算体积必须套用它。
 *
 * 原定义在 `GoogleProvider`（Gemini 校验 `missing field: ...items` 所需，上游
 * 9851d037/f7869e35 未覆盖），现提升到此处供 [ToolSchemaSize] 与各 provider 共用——
 * **只有一份实现**，避免估算与真实发送的形状漂移。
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
        is JsonArray -> typeElement.any { (it as? JsonPrimitive)?.contentOrNull == "array" }
        else -> false
    }
}
