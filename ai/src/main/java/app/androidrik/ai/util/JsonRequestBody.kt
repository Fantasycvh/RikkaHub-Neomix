package app.androidrik.ai.util

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.encodeToStream
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer

private val JSON_MEDIA_TYPE = "application/json".toMediaType()

/**
 * 把 JSON 直接编码成 UTF-8 请求体，不经过完整的字符串（吸收上游 `7b028a40c`）。
 * 编码器与 `encodeToString` 共用同一个 `json`，保证发出字节完全一致。
 */
@OptIn(ExperimentalSerializationApi::class)
internal fun JsonElement.toJsonRequestBody(): RequestBody {
    val buffer = Buffer()
    json.encodeToStream(JsonElement.serializer(), this, buffer.outputStream())
    return buffer.snapshot().toRequestBody(JSON_MEDIA_TYPE)
}
