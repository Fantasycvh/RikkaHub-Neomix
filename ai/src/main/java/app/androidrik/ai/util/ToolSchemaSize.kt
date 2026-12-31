package app.androidrik.ai.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.common.tokenizer.TokenizerRegistry

/**
 * 工具 schema 在**实际发给 provider 时**占多少 token（用于排查"谁吃掉了上下文"）。
 *
 * Chat Completions 用 `{type,function:{...}}` 包装，Responses 用扁平声明，Claude 用
 * `input_schema`，Google 的 `functionDeclarations` 还会按白名单剥掉不支持的字段。
 *
 * 用途是**定位大头**（例如 MCP 服务器下发的几十个工具），不是计费级精确；字符→token
 * 优先使用 tokenizer，不可用时按 `cjk/1.5 + other/4` 估算（与 `ContextLength` 一致）。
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
        if (providerType is ProviderSetting.OpenAI && providerType.useResponseApi) {
            return tool.responsesDeclaration(json, asSearch = tool.isDeferredToolSearch)
        }
        val interactions = providerType is ProviderSetting.Google &&
            providerType.useInteractionsApi && providerType.supportsInteractionsApi
        fun schemaElement() = runCatching {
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
                put("input_schema", schemaElement() ?: JsonObject(emptyMap()))
                if (tool.deferLoading) put("defer_loading", true)
            }
            is ProviderSetting.Google -> buildJsonObject {
                if (interactions) put("type", "function")
                put("name", tool.name)
                put("description", tool.description)
                if (interactions) {
                    schemaElement()?.let { put("parameters", it.googleInteractionSchema()) }
                } else {
                    put("parameters", schemaElement()?.googleFunctionSchema() ?: JsonNull)
                }
            }
            // 普通 OpenAI 和未知类型采用 Chat Completions。
            is ProviderSetting.OpenAI, null -> buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("parameters", schemaElement()?.ensureArrayItems() ?: JsonObject(emptyMap()))
                })
            }
            is ProviderSetting.Account -> tool.responsesDeclaration(json, asSearch = false)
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
