package app.androidrik.rikkahub.data.search

import android.content.Context
import android.net.Uri
import android.util.Log
import app.androidrik.rikkahub.data.ai.isKeySwitchingError
import app.androidrik.search.ImageSearchInput
import app.androidrik.search.ImageSearchRegion
import app.androidrik.search.ImageSearchRequest
import app.androidrik.search.ImageSearchType
import app.androidrik.search.SearchCommonOptions
import app.androidrik.search.SearchKeyFailure
import app.androidrik.search.SearchResult
import app.androidrik.search.SearchService
import app.androidrik.search.SearchServiceOptions
import app.androidrik.search.effectiveApiKeys
import app.androidrik.search.splitSearchApiKeys
import app.androidrik.search.withNextKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "SearchImageExecutor"

sealed interface ImageSearchQueryImage {
    data class Url(val url: String) : ImageSearchQueryImage
    data class LocalSource(val uriOrPath: String) : ImageSearchQueryImage
}

data class ImageSearchExecutionRequest(
    val type: ImageSearchType,
    val query: String? = null,
    val image: ImageSearchQueryImage? = null,
    val region: ImageSearchRegion? = null,
    val originalQuestion: String? = null,
)

/**
 * 搜图共享执行器：统一封装本地图片合规编码、SearchService 调用、Key 故障转移与可选本地结果图缓存。
 *
 * 由 AI 工具（`search_image`）、聊天区手动搜图弹层与设置测试区共用，保证校验、重试与缓存策略完全一致。
 */
class SearchImageExecutor(
    private val context: Context,
    private val cache: SearchImageCache,
    private val appScope: CoroutineScope? = null,
    private val encodeLocalImage: suspend (Context, String) -> Result<String> = { ctx, src ->
        ImageSearchEncoder.encodeForSearch(ctx, src)
    },
) {
    suspend fun execute(
        options: SearchServiceOptions,
        commonOptions: SearchCommonOptions,
        request: ImageSearchExecutionRequest,
    ): Result<SearchResult> {
        val service = SearchService.getService(options)
        if (!service.supportsImageSearch(options)) {
            return Result.failure(UnsupportedOperationException("${service.name} 不支持图片搜索"))
        }

        val apiInput: ImageSearchInput? = when (val img = request.image) {
            null -> null
            is ImageSearchQueryImage.Url -> ImageSearchInput.Url(img.url)
            is ImageSearchQueryImage.LocalSource -> {
                val encoded = encodeLocalImage(context, img.uriOrPath)
                    .getOrElse { return Result.failure(it) }
                ImageSearchInput.Base64(encoded)
            }
        }

        val serviceRequest = ImageSearchRequest(
            type = request.type,
            query = request.query?.trim()?.ifBlank { null },
            image = apiInput,
            region = request.region,
            originalQuestion = request.originalQuestion?.trim()?.ifBlank { null },
        )

        val result = withSearchKeyFailover(options) { current ->
            service.searchImages(
                request = serviceRequest,
                commonOptions = commonOptions,
                serviceOptions = current,
            )
        }

        val success = result.getOrNull()
        if (success != null &&
            options is SearchServiceOptions.DeepSeekOptions &&
            options.cacheResultImages &&
            success.items.isNotEmpty()
        ) {
            if (appScope != null) {
                appScope.launch {
                    runCatching { cache.cacheResultImages(success) }
                        .onFailure {
                            if (it is CancellationException) throw it
                            Log.w(TAG, "cacheResultImages failed", it)
                        }
                }
            } else {
                runCatching { cache.cacheResultImages(success) }
                    .onFailure {
                        if (it is CancellationException) throw it
                        Log.w(TAG, "cacheResultImages failed", it)
                    }
            }
        }

        return result
    }

    suspend fun prepareRegionPickerSource(imageSource: String): Result<String> {
        val trimmed = imageSource.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return cache.getOrDownloadTempFile(trimmed).map { Uri.fromFile(it).toString() }
        }
        val normalized = ImageSearchEncoder.normalizeSource(context, trimmed)
        val uriString = if (
            normalized.startsWith("content://", ignoreCase = true) ||
            normalized.startsWith("file://", ignoreCase = true)
        ) {
            normalized
        } else {
            Uri.fromFile(File(normalized)).toString()
        }
        return Result.success(uriString)
    }
}

/**
 * 搜索 key 失败转移（与 [app.androidrik.rikkahub.data.ai.tools.SearchTools] 共用）。
 *
 * DeepSeek 的 429 为账号级 100 QPS 限流，换 key 无效，因此显式排除。
 */
internal suspend fun <T : SearchServiceOptions, R> withSearchKeyFailover(
    options: T,
    block: suspend (T) -> Result<R>,
): Result<R> {
    var current = options
    while (true) {
        val result = block(current)
        val error = result.exceptionOrNull()
        if (error != null && isSearchKeySwitchable(current, error)) {
            val rotated = current.withNextKey((error as? SearchKeyFailure)?.keyIndex ?: 0) ?: return result
            Log.w(
                TAG,
                "search key error, switching key (${splitSearchApiKeys(rotated.effectiveApiKeys).size} left): ${error.message}",
            )
            current = rotated
            continue
        }
        return result
    }
}

internal fun <T : SearchServiceOptions> isSearchKeySwitchable(options: T, error: Throwable): Boolean {
    if (options is SearchServiceOptions.DeepSeekOptions && isDeepSeekAccountRateLimit(error)) {
        return false
    }
    if (!isKeySwitchingError(error)) return false
    return splitSearchApiKeys(options.effectiveApiKeys).size > 1
}

private fun isDeepSeekAccountRateLimit(error: Throwable): Boolean {
    val msg = error.message.orEmpty()
    return msg.contains("HTTP 429", ignoreCase = true) ||
        msg.contains("QPS", ignoreCase = true) ||
        msg.contains("rate limit", ignoreCase = true)
}
