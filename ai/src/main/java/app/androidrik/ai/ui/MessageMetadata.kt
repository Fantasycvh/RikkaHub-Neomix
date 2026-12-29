package app.androidrik.ai.ui

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import app.androidrik.ai.util.json

/**
 * [UIMessagePart.metadata] 的类型安全 schema
 *
 * metadata 在序列化层仍然是 [JsonObject], 这里只是为读写提供编译期类型:
 * - 读: `part.metadataAs<ClaudeReasoningMetadata>()?.signature`
 * - 写: `part.metadata = ClaudeReasoningMetadata(signature = ...).toMetadata()`
 *
 * 所有字段必须可空且 key 与历史数据保持一致(必要时用 [SerialName]),
 * 否则旧会话中持久化的 metadata 将无法解析
 */
/**
 * DeepSeek Chat Completions 内置工具（配料 01 §8）的原始 call JSON 所在的 metadata key。
 * UI 层据此识别 DeepSeek 内置工具步骤（它们没有类型化的 [ServerToolMetadata]）。
 */
const val DEEPSEEK_RAW_CALL_METADATA_KEY = "deepseek_raw_call"

sealed interface PartMetadata

// A single assistant message can span multiple generateContent responses. Only the
// suffix starting with the first tool needs wire positions for replay.
internal const val GOOGLE_REPLY_ID = "google_reply_id"
internal const val GOOGLE_PART_INDEX = "google_part_index"

/**
 * Claude thinking block 的元数据, 回传时需要携带 signature
 */
@Serializable
data class ClaudeReasoningMetadata(
    val signature: String? = null,
    /**
     * `redacted_thinking` 块的加密数据（本仓不可见其内容）：回传时必须原样以
     * `{"type":"redacted_thinking","data":...}` 发回，否则 Anthropic 以
     * 「Expected thinking or redacted_thinking, but found tool_use」拒绝整请求。
     * 与 [signature] 互斥（一个 thinking 块要么带签名明文、要么是 redacted 数据）。
     */
    val redactedData: String? = null,
) : PartMetadata

/**
 * OpenAI Responses API reasoning item 的元数据, 回传时需要携带 id 和 encrypted_content
 */
@Serializable
data class OpenAIReasoningMetadata(
    @SerialName("reasoning_id")
    val reasoningId: String? = null,
    @SerialName("encrypted_content")
    val encryptedContent: String? = null,
) : PartMetadata

/**
 * Google Gemini 部件(functionCall/inlineData)的 thoughtSignature, 回传时需要携带
 */
@Serializable
data class GoogleThoughtMetadata(
    val thoughtSignature: String? = null,
    /** 生成图片 inlineData 的真实 mime：Image.url 只存裸 base64，mime 单独记，回传时用 */
    val inlineDataMime: String? = null,
    /** Omit the wire ID when Google omitted it, including in history saved by older clients. */
    val googleFunctionCallId: String? = null,
) : PartMetadata

/** Signatures from the Interactions steps protocol are distinct from generateContent signatures. */
@Serializable
data class GoogleInteractionsMetadata(
    @SerialName("interactions_signature")
    val signature: String? = null,
) : PartMetadata

/**
 * 文件编辑类工具(如 workspace_edit_file)输出部件的元数据,
 * 携带 unified diff 文本供 UI 渲染 diff view, 不会发送给 API
 */
@Serializable
data class DiffMetadata(
    val diff: String? = null,
) : PartMetadata

/**
 * 服务端工具原始块所属的 wire protocol，与实际提供商品牌无关（移植自上游 #1648）。
 */
@Serializable
enum class ServerToolProtocol {
    @SerialName("openai_responses")
    OPENAI_RESPONSES,

    @SerialName("anthropic_messages")
    ANTHROPIC_MESSAGES,

    @SerialName("google_interactions")
    GOOGLE_INTERACTIONS,

    @SerialName("google_generate_content")
    GOOGLE_GENERATE_CONTENT,
}

/**
 * Provider 服务端工具的原始协议块（移植自上游 #1648）。
 *
 * 通用字段保存在 [UIMessagePart.ServerTool] 自身；这里额外保留 Provider 原始调用/结果，供多轮请求
 * 原样回传。OpenAI Responses API 通常只使用 [call]，Claude 则分别使用 [call] 和 [result]。
 */
@Serializable
data class ServerToolMetadata(
    @SerialName("server_tool_protocol")
    val protocol: ServerToolProtocol? = null,
    @SerialName("server_tool_call")
    val call: JsonObject? = null,
    @SerialName("server_tool_call_index")
    val callIndex: Int? = null,
    @SerialName("server_tool_result")
    val result: JsonObject? = null,
    @SerialName("server_tool_result_index")
    val resultIndex: Int? = null,
) : PartMetadata

/**
 * OpenRouter Chat Completions 的结构化 reasoning_details，工具调用续轮时需要原样回传
 * （移植自上游 #1648）。
 */
@Serializable
data class OpenRouterReasoningMetadata(
    @SerialName("openrouter_reasoning_details")
    val reasoningDetails: JsonArray? = null,
) : PartMetadata

/**
 * 客户端延迟工具搜索调用（如 Responses `tool_search_call`）的元数据，挂在 `UIMessagePart.Tool.metadata`。
 */
@Serializable
data class DeferredToolSearchCallMetadata(
    @SerialName("deferred_tool_search_protocol")
    val protocol: ServerToolProtocol? = null,
    @SerialName("deferred_tool_search_execution")
    val execution: String? = null,
    @SerialName("deferred_tool_search_item_id")
    val itemId: String? = null,
) : PartMetadata

/**
 * `search_tools` 命中的延迟工具列表，挂在工具输出 `UIMessagePart.Text.metadata`，
 * 供多轮无状态请求重放 `tool_reference` / `tool_search_output`。
 */
@Serializable
data class DeferredToolSearchResultMetadata(
    @SerialName("deferred_loaded_tools")
    val loadedToolNames: List<String>? = null,
) : PartMetadata

/** read_document 输出部件的元数据，入参里只有文件 ID，用来在 UI 上显示文件名，不会发送给 API */
@Serializable
data class DocumentMetadata(
    val documentName: String? = null,
) : PartMetadata

/**
 * 将 metadata 解析为类型化的 [PartMetadata], 解析失败或 metadata 为 null 时返回 null
 *
 * 由于 json 配置了 ignoreUnknownKeys, 不同 provider 的 metadata 互不干扰
 * (例如切换 provider 后, OpenAI 写入的 reasoning 元数据不会影响 Claude 的解析)
 */
inline fun <reified T : PartMetadata> UIMessagePart.metadataAs(): T? = metadata?.let {
    runCatching { json.decodeFromJsonElement<T>(it) }.getOrNull()
}

/**
 * 将类型化的 [PartMetadata] 编码为 metadata [JsonObject]
 *
 * 由于 json 配置了 explicitNulls = false, 值为 null 的字段不会写入
 */
inline fun <reified T : PartMetadata> T.toMetadata(): JsonObject =
    json.encodeToJsonElement(this).jsonObject

/**
 * 该推理块是否由**上游签名/加密**、本地编辑无效：
 * - Claude 的 `thinking` signature / `redacted_thinking` 数据；
 * - Gemini 的 `thoughtSignature`；
 * - OpenAI Responses 的加密推理（`encrypted_content`）：回传的是**密文本身**，本地改的文本不会被发送
 *   （ChatGPT/Grok 订阅后端还可能因结构不符拒绝）。
 *
 * 用途：这类块的规则是「**必须原样回传**」⇒ **禁用编辑**
 * （`ChatMessageReasoning` 的编辑入口置灰并给出原因；`updateMessageReasoningInNodes` 的纯函数核也拒绝改写）。
 * 加密推理这一条是 2026-11-02 真机定位 Codex 400 后补的：用户改的推理文本根本不会进入请求，允许编辑只会误导。
 *
 * 注意与「会回传」不等价：OpenAI 兼容路径没有签名/加密，编辑后的推理会以 `reasoning_content` 回传
 * （`includeHistoryReasoning` 默认 true）——那是另一类影响（前缀缓存 / 内容污染），不在本判据范围内。
 */
fun UIMessagePart.Reasoning.isProviderSigned(): Boolean =
    metadataAs<ClaudeReasoningMetadata>()?.let { it.signature != null || it.redactedData != null } == true ||
        metadataAs<GoogleThoughtMetadata>()?.thoughtSignature != null ||
        metadataAs<GoogleInteractionsMetadata>()?.signature != null ||
        metadataAs<OpenAIReasoningMetadata>()?.encryptedContent != null

