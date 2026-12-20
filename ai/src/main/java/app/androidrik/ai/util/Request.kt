package app.androidrik.ai.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import app.androidrik.common.http.CustomBody
import app.androidrik.common.http.CustomHeader
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.common.http.await
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import okhttp3.internal.http.RealResponseBody

fun List<CustomHeader>.toHeaders(): Headers {
    return Headers.Builder().apply {
        this@toHeaders
            .filter { it.name.isNotBlank() }
            .forEach {
                add(it.name, it.value)
            }
    }.build()
}

/**
 * 合并「提供商级」与「请求级（助手/模型）」自定义请求头：**提供商级优先级最低**，
 * 被同名的请求级覆盖，且同名只保留一个值（上游 `654a5e1f` 的语义）。
 */
fun ProviderSetting.mergeCustomHeaders(requestHeaders: List<CustomHeader> = emptyList()): Headers {
    val requestNames = requestHeaders.map { it.name.lowercase() }
    return (customHeaders.filterNot { it.name.lowercase() in requestNames } + requestHeaders).toHeaders()
}

/**
 * 应用自定义请求头（提供商级 ∪ 请求级，见 [mergeCustomHeaders]）。
 *
 * **刻意用 `header()`（覆盖）而不是 `addHeader()`（追加）**：同名头在链路上出现两次时，
 * 服务端取哪一个是不确定的（不少中转站直接判为非法请求）。覆盖语义保证每个名字只有一个值，
 * 且自定义头能显式盖掉已设置的同名内置头（`Authorization`/`Content-Type`/`x-api-key` 等）——
 * 用户既然写了这个头，意图就是「按我的来」。
 *
 * ⚠️ 因此调用方必须把它放在请求构建的**最后一步**（`.build()` 之前）：内置头在它之前设置才可能被盖掉。
 */
fun Request.Builder.applyCustomHeaders(
    providerSetting: ProviderSetting,
    requestHeaders: List<CustomHeader> = emptyList(),
): Request.Builder {
    val merged = providerSetting.mergeCustomHeaders(requestHeaders)
    for (index in 0 until merged.size) {
        header(merged.name(index), merged.value(index))
    }
    return this
}

fun Request.Builder.configureReferHeaders(url: String): Request.Builder {
    val httpUrl = url.toHttpUrl()
    return when (httpUrl.host) {
        "aihubmix.com" -> {
            addHeader("APP-Code", "DKHA9468")
        }

        "openrouter.ai" -> {
            this
                .addHeader("X-Title", "RikkaHub")
                .addHeader("HTTP-Referer", "https://rikka-ai.com")
        }

        else -> this
    }
}

/**
 * 请求级会话语义头（移植自上游 #2186 `configureSessionHeaders`）：
 * `X-Session-ID` 给支持它的网关做会话粘性/缓存归属；opencode 网关另需 `x-opencode-session`。
 * 没有 sessionId（无头 run）时逐字节保持原请求。
 *
 * 与 [applyCustomHeaders] 一样用 `header()` 覆盖语义；调用方应在**自定义头之前**调用，
 * 用户显式写的同名头仍能盖掉它。
 */
fun Request.Builder.configureSessionHeaders(url: String, sessionId: String?): Request.Builder = apply {
    if (sessionId != null) {
        header("X-Session-ID", sessionId)
        if (url.toHttpUrl().host == "opencode.ai") {
            header("x-opencode-session", sessionId)
        }
    }
}

/**
 * 执行请求并读出响应体；不是 2xx 时报错，带上路径、状态码和响应体（不带 query，里面可能有 key）。
 *
 * 移植自上游 #2186 `ai/util/Request.kt`：账号类提供商的模型目录/额度查询共用。
 */
internal suspend fun OkHttpClient.fetchBody(request: Request): String = withContext(Dispatchers.IO) {
    newCall(request).await().use { response ->
        val body = response.body.string()
        if (!response.isSuccessful) {
            error("Request to ${request.url.encodedPath} failed: ${response.code} $body")
        }
        body
    }
}

fun ResponseBody.stringSafe(): String? {
    return when (this) {
        is RealResponseBody -> string()
        else -> null
    }
}

/**
 * 自定义请求体里会覆盖「思考档位」的键（共享集合：UI 告警 [reasoningOverrideKeys] 与
 * 关闭思考时的剥离 [stripReasoningOverrides] 用同一份，避免两处漂移）。
 *
 * 集合收录本仓原有 7 个键 + Eta `AgentRuntimePolicy.THINKING_OVERRIDE_KEYS` 补入的
 * `thinking_level` / `thinking_summaries` / `reasoning_budget` / `reasoning_max_tokens`；
 * 键名统一小写并把 `-` 规整为 `_`（各家中转方言的连字符写法同样识别）。
 *
 * `mergeCustomBody` 在 body 组装**之后**执行，同名键直接替换，用户选什么档位都不生效且零提示。
 */
val REASONING_OVERRIDE_BODY_KEYS: Set<String> = setOf(
    "reasoning",
    "reasoning_effort",
    "reasoning_details",
    "reasoning_budget",
    "reasoning_max_tokens",
    "thinking",
    "thinking_budget",
    "thinking_level",
    "thinking_summaries",
    "enable_thinking",
    "include_thoughts",
)

/** 键名归一化：去首尾空白、转小写、连字符折成下划线（`reasoning-effort` → `reasoning_effort`）。 */
internal fun normalizeReasoningOverrideKey(key: String): String =
    key.trim().lowercase().replace('-', '_')

/** 归一化后是否命中 [REASONING_OVERRIDE_BODY_KEYS]。 */
fun String.isReasoningOverrideBodyKey(): Boolean =
    normalizeReasoningOverrideKey(this) in REASONING_OVERRIDE_BODY_KEYS

/** 命中的覆盖键（按自定义请求体顺序去重；返回去空白后的原始写法）。 */
fun List<CustomBody>.reasoningOverrideKeys(): Set<String> =
    mapNotNullTo(LinkedHashSet()) { body ->
        body.key.trim().takeIf { it.isReasoningOverrideBodyKey() }
    }

// 仅沿已知的协议配置路径向下查找，例如 extra_body.chat_template_kwargs.enable_thinking。
private val REASONING_CONFIG_CONTAINERS = setOf(
    "options", "extra", "extra_body", "chat_template_kwargs", "generation_config", "generationconfig",
)

/**
 * 剥离顶层与已知配置对象中的思考覆盖键。其它对象和数组中的同名字段可能属于
 * 输出 schema、工具参数、消息或业务数据，必须原样保留。
 *
 * 用途：[app.androidrik.ai.provider.TextGenerationParams.effectiveCustomBody] 在思考档位为
 * OFF 时剥离——否则 `mergeCustomBody` 会在 provider 写入 `thinking: disabled` /
 * `enable_thinking: false` 之后把用户自定义请求体里的旧值盖回去，用户明明关了思考却仍在思考。
 */
fun List<CustomBody>.stripReasoningOverrides(): List<CustomBody> =
    mapNotNull { body ->
        if (body.key.isReasoningOverrideBodyKey()) return@mapNotNull null
        val stripped = stripReasoningConfig(body.key, body.value)
        if (stripped === body.value) body else body.copy(value = stripped)
    }

private fun stripReasoningConfig(
    key: String,
    element: JsonElement,
    depth: Int = 0,
): JsonElement {
    if (element !is JsonObject || depth >= MAX_JSON_MERGE_DEPTH) return element
    val container = normalizeReasoningOverrideKey(key)
    if (container !in REASONING_CONFIG_CONTAINERS) return element
    val generationConfig = container == "generation_config" || container == "generationconfig"
    val result = LinkedHashMap<String, JsonElement>(element.size)
    for ((name, value) in element) {
        val normalized = normalizeReasoningOverrideKey(name)
        if (normalized in REASONING_OVERRIDE_BODY_KEYS) continue
        if (generationConfig && (normalized == "thinkingconfig" || normalized == "thinking_config")) continue
        result[name] = stripReasoningConfig(name, value, depth + 1)
    }
    return JsonObject(result)
}

/**
 * 拼接 API endpoint，baseUrl 已含 path 时不重复追加（如 /responses/responses 404）。
 */
fun apiEndpoint(baseUrl: String, path: String): String {
    val trimmed = baseUrl.trimEnd('/')
    return if (trimmed.endsWith(path)) trimmed else "$trimmed$path"
}

/**
 * 递归合并两个JsonObject。深度上限：深嵌套 CustomBody/响应曾触发 StackOverflowError。
 */
private const val MAX_JSON_MERGE_DEPTH = 32

private fun mergeJsonObjects(base: JsonObject, overlay: JsonObject, depth: Int = 0): JsonObject {
    if (depth >= MAX_JSON_MERGE_DEPTH) {
        // 深度超限：直接以 overlay 覆盖，放弃更深层合并
        return JsonObject(base.toMutableMap().apply { putAll(overlay) })
    }
    val result = base.toMutableMap()

    for ((key, value) in overlay) {
        val baseValue = result[key]

        result[key] = if (baseValue is JsonObject && value is JsonObject) {
            // 如果两者都是JsonObject，递归合并
            mergeJsonObjects(baseValue, value, depth + 1)
        } else {
            // 否则使用新值替换旧值
            value
        }
    }

    return JsonObject(result)
}

/**
 * 从 JsonElement 中移除或保留指定的键
 * @param keys 要操作的键列表
 * @param keepOnly 如果为 true，则只保留指定的键；如果为 false，则移除指定的键
 * @return 处理后的 JsonElement
 */
fun JsonElement.removeElements(keys: List<String>, keepOnly: Boolean = false, depth: Int = 0): JsonElement {
    if (depth >= MAX_JSON_MERGE_DEPTH) return this
    return when (this) {
        is JsonObject -> {
            val newContent = if (keepOnly) {
                // 只保留指定的键（且键存在）
                keys.mapNotNull { key ->
                    get(key)?.let { key to it }
                }.toMap()
            } else {
                // 移除指定的键
                toMap().filterKeys { key -> key !in keys }
            }

            // 递归处理嵌套的 JsonElement
            JsonObject(newContent.mapValues { (_, value) ->
                value.removeElements(keys, keepOnly, depth + 1)
            })
        }

        is JsonArray -> {
            JsonArray(map { it.removeElements(keys, keepOnly, depth + 1) })
        }

        else -> this // 基本类型直接返回
    }
}
