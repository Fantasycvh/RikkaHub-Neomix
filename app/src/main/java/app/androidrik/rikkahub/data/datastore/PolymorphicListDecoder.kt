package app.androidrik.rikkahub.data.datastore

import android.util.Log
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val TAG = "PolymorphicListDecoder"

internal data class LenientListDecodeResult<T>(
    val items: List<T>,
    val droppedCount: Int = 0,
    val droppedIds: Set<String> = emptySet(),
    val isValidArray: Boolean = true,
)

/**
 * 逐条宽容解码多态 JSON 数组（防止单条未知/退役/损坏的提供商或服务配置拖垮整个设置启动流）。
 *
 * - 空/null：返回空列表（[LenientListDecodeResult.isValidArray] = true）；
 * - 非 JSON 数组或整体语法损坏：记告警并返回空列表（`isValidArray = false`），不抛异常阻塞启动；
 * - 单条元素解码失败（未知 `@SerialName`、缺失必填字段、非法值等）：仅跳过该条并记录下标与
 *   `type` 字段（绝不输出原始 JSON，避免 apiKey/token 泄露到日志），其余合法条目照常保留。
 */
internal fun <T> decodePolymorphicListLeniently(
    raw: String?,
    serializer: KSerializer<T>,
    fieldName: String,
    json: Json = JsonInstant,
    shouldSkip: (JsonElement) -> Boolean = { false },
    onElementOutcome: ((index: Int, kept: Boolean) -> Unit)? = null,
): LenientListDecodeResult<T> {
    if (raw.isNullOrBlank()) return LenientListDecodeResult(emptyList())

    val array = try {
        json.parseToJsonElement(raw) as? JsonArray
    } catch (e: SerializationException) {
        Log.w(TAG, "Failed to parse $fieldName JSON array: ${e.message}")
        return LenientListDecodeResult(emptyList(), isValidArray = false)
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Failed to parse $fieldName JSON array: ${e.message}")
        return LenientListDecodeResult(emptyList(), isValidArray = false)
    } ?: run {
        Log.w(TAG, "Expected JSON array for $fieldName")
        return LenientListDecodeResult(emptyList(), isValidArray = false)
    }

    val items = ArrayList<T>(array.size)
    val droppedIds = LinkedHashSet<String>()
    var droppedCount = 0

    array.forEachIndexed { index, element ->
        if (shouldSkip(element)) {
            droppedCount++
            element.extractStringField("id")?.let(droppedIds::add)
            onElementOutcome?.invoke(index, false)
            return@forEachIndexed
        }
        try {
            items.add(json.decodeFromJsonElement(serializer, element))
            onElementOutcome?.invoke(index, true)
        } catch (e: SerializationException) {
            droppedCount++
            element.extractStringField("id")?.let(droppedIds::add)
            val type = element.extractStringField("type") ?: "<unknown>"
            Log.w(TAG, "Skipped undecodable $fieldName[$index] (type=$type): ${e.message}")
            onElementOutcome?.invoke(index, false)
        } catch (e: IllegalArgumentException) {
            droppedCount++
            element.extractStringField("id")?.let(droppedIds::add)
            val type = element.extractStringField("type") ?: "<unknown>"
            Log.w(TAG, "Skipped invalid $fieldName[$index] (type=$type): ${e.message}")
            onElementOutcome?.invoke(index, false)
        }
    }

    return LenientListDecodeResult(
        items = items,
        droppedCount = droppedCount,
        droppedIds = droppedIds,
        isValidArray = true,
    )
}

private fun JsonElement.extractStringField(key: String): String? =
    (this as? JsonObject)?.get(key)?.let { (it as? JsonPrimitive)?.contentOrNull }
