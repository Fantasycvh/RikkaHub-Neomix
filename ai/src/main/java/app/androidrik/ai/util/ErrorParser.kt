package app.androidrik.ai.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import java.io.IOException
import java.net.ProtocolException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class HttpException(
    message: String,
    val statusCode: Int? = null,
    val retryAfterSeconds: Long? = null,
    val limitSource: String? = null,
    val errorCode: String? = null,
) : RuntimeException(message)

internal fun parseRetryAfterSeconds(header: String?, nowMillis: Long = System.currentTimeMillis()): Long? {
    val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (value.all { it in '0'..'9' }) return value.toLongOrNull() ?: Long.MAX_VALUE
    val date = runCatching {
        ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    }.getOrNull() ?: return null
    return ((date - nowMillis).coerceAtLeast(0) + 999) / 1000
}

/** 非 2xx 的 HTTP 状态优先于错误页中的文字、数字及读取错误。 */
internal fun Response.generationHttpError(): HttpException {
    val raw = use { runCatching { peekBody(64 * 1024L).string() }.getOrNull().orEmpty().trim() }
    val element = raw.takeIf { it.startsWith('{') || it.startsWith('[') }
        ?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
    val root = element as? JsonObject
    val error = root?.get("error") as? JsonObject ?: root
    val metadata = error?.get("metadata") as? JsonObject
    val detail = (element?.parseErrorDetail()?.message ?: raw).take(1024)
    return HttpException(
        message = if (detail.isBlank()) "HTTP $code" else "HTTP $code: $detail",
        statusCode = code,
        retryAfterSeconds = parseRetryAfterSeconds(header("Retry-After")),
        limitSource = (metadata?.get("limit_source") as? JsonPrimitive)?.contentOrNull,
        errorCode = (error?.get("code") as? JsonPrimitive)?.contentOrNull
            ?: (error?.get("type") as? JsonPrimitive)?.contentOrNull,
    )
}

/** close(null) 是正常结束。建连被拒和已建连后的中断必须分开处理。 */
internal fun sseFailure(error: Throwable?, response: Response?): Throwable {
    if (response != null && !response.isSuccessful) return response.generationHttpError()
    val type = response?.body?.contentType()
    if (response != null && (type?.subtype == "json" || (type == null && error is ProtocolException))) {
        val raw = runCatching { response.peekBody(64 * 1024L).string() }.getOrNull()
        if (!raw.isNullOrBlank()) {
            runCatching { Json.parseToJsonElement(raw).parseErrorDetail() }.getOrNull()?.let { return it }
        }
    }
    return error ?: IOException("SSE stream failed without exception (HTTP ${response?.code ?: "?"})")
}

/** 递归解析深度上限：恶意/异常 API 深嵌套错误 JSON 曾触发 StackOverflowError */
private const val MAX_ERROR_DEPTH = 32

fun JsonElement.parseErrorDetail(depth: Int = 0): HttpException {
    if (depth > MAX_ERROR_DEPTH) {
        return HttpException("Error detail too deeply nested")
    }
    return when (this) {
        is JsonObject -> {
            // 尝试获取常见的错误字段
            val errorFields = listOf("error", "detail", "message", "description")

            // 查找第一个存在的错误字段
            val foundField = errorFields.firstOrNull { this[it] != null }

            if (foundField != null) {
                // 递归解析找到的字段值
                this[foundField]!!.parseErrorDetail(depth + 1)
            } else {
                // 如果没有找到任何错误字段，序列化整个对象
                HttpException(Json.encodeToString(JsonElement.serializer(), this))
            }
        }

        is JsonArray -> {
            if (this.isEmpty()) {
                HttpException("Unknown error: Empty JSON array")
            } else {
                // 递归解析数组的第一个元素
                this.first().parseErrorDetail(depth + 1)
            }
        }

        is JsonPrimitive -> {
            // 对于基本类型，直接使用其内容
            HttpException(this.jsonPrimitive.content)
        }

        else -> {
            // 其他情况，序列化整个元素
            HttpException(Json.encodeToString(JsonElement.serializer(), this))
        }
    }
}
