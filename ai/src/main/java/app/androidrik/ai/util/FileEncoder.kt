package app.androidrik.ai.util

import android.media.ExifInterface
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Base64
import android.util.Base64OutputStream
import androidx.core.net.toUri
import app.androidrik.ai.ui.UIMessagePart
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.sqrt

private val supportedTypes = setOf(
    "image/jpeg",
    "image/png",
    "image/gif",
    "image/webp",
)

data class EncodedImage(
    val base64: String,
    val mimeType: String
)

/**
 * 媒体编码缓存（design-tool-context-gate §7，移植自 Yuihub 3.0.0 `MediaEncodingCache`）。
 *
 * 动机：多轮会话的历史图片每轮请求都重新「解码→EXIF→缩放→JPEG→Base64」，
 * 首字延迟随轮次线性恶化。key = 媒体类型:withPrefix:绝对路径:length:lastModified ——
 * 文件更新自动失效，无需失效钩子。
 *
 * 字节预算 LRU（总 8MB / 单条 2MB）：条目按 base64 实际字节计账，超单条上限拒存，
 * 超总量从最旧逐出。`@Synchronized`：编码发生在请求路径上，串行化可接受。
 */
internal class MediaEncodingCache(
    private val maxBytes: Int = 8 * 1024 * 1024,
    private val maxEntryBytes: Int = 2 * 1024 * 1024,
) {
    private val entries = LinkedHashMap<String, EncodedImage>(16, 0.75f, true)
    internal var sizeBytes: Int = 0
        private set

    private fun size(key: String, value: EncodedImage): Long =
        (key.length.toLong() + value.base64.length + value.mimeType.length) * 2

    @Synchronized
    fun get(key: String): EncodedImage? = entries[key]

    @Synchronized
    fun put(key: String, value: EncodedImage) {
        entries.remove(key)?.let { sizeBytes -= size(key, it).toInt() }
        val bytes = size(key, value)
        if (bytes > maxEntryBytes || bytes > maxBytes) return
        entries[key] = value
        sizeBytes += bytes.toInt()
        val iterator = entries.iterator()
        while (sizeBytes > maxBytes && iterator.hasNext()) {
            val entry = iterator.next()
            sizeBytes -= size(entry.key, entry.value).toInt()
            iterator.remove()
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        sizeBytes = 0
    }
}

private val mediaEncodeCache = MediaEncodingCache()

fun clearMediaEncodingCache() = mediaEncodeCache.clear()

private fun mediaCacheKey(kind: String, withPrefix: Boolean, file: File): String =
    "$kind:$withPrefix:${file.absolutePath}:${file.length()}:${file.lastModified()}"

internal enum class ExifTransformType {
    NONE,
    FLIP_HORIZONTAL,
    ROTATE_180,
    FLIP_VERTICAL,
    TRANSPOSE,
    ROTATE_90,
    TRANSVERSE,
    ROTATE_270,
}

internal fun mapExifOrientationToTransform(orientation: Int): ExifTransformType = when (orientation) {
    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifTransformType.FLIP_HORIZONTAL
    ExifInterface.ORIENTATION_ROTATE_180 -> ExifTransformType.ROTATE_180
    ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifTransformType.FLIP_VERTICAL
    ExifInterface.ORIENTATION_TRANSPOSE -> ExifTransformType.TRANSPOSE
    ExifInterface.ORIENTATION_ROTATE_90 -> ExifTransformType.ROTATE_90
    ExifInterface.ORIENTATION_TRANSVERSE -> ExifTransformType.TRANSVERSE
    ExifInterface.ORIENTATION_ROTATE_270 -> ExifTransformType.ROTATE_270
    ExifInterface.ORIENTATION_NORMAL,
    ExifInterface.ORIENTATION_UNDEFINED
    -> ExifTransformType.NONE

    else -> ExifTransformType.NONE
}

fun UIMessagePart.Image.encodeBase64(withPrefix: Boolean = true): Result<EncodedImage> = runCatching {
    when {
        this.url.startsWith("file://") -> {
            val filePath =
                this.url.toUri().path ?: throw IllegalArgumentException("Invalid file URI: ${this.url}")
            val file = File(filePath)
            if (!file.exists()) {
                throw IllegalArgumentException("File does not exist: ${this.url}")
            }
            AttachmentLimits.requireSize(file.length())
            val mimeType = file.guessMimeType().getOrThrow()
            val cacheKey = mediaCacheKey("img", withPrefix, file)
            mediaEncodeCache.get(cacheKey)?.let { return Result.success(it) }
            // 统一进行压缩处理
            val (encoded, outputMimeType) = file.compressAndEncode(mimeType)
            EncodedImage(
                base64 = if (withPrefix) "data:$outputMimeType;base64,$encoded" else encoded,
                mimeType = outputMimeType
            ).also { mediaEncodeCache.put(cacheKey, it) }
        }

        this.url.startsWith("data:") -> {
            // 从 data URL 提取 mime type
            val rawPayload = url.substringAfter(";base64,", missingDelimiterValue = "")
            require(rawPayload.isNotEmpty()) { "Non-base64 image data URL is not supported" }
            requireImagePayloadSize(rawPayload)
            val mimeType = url.substringAfter("data:").substringBefore(";")
            // withPrefix=false（Claude/Google 直传裸 base64）时必须剥掉前缀，否则发出
            // "data:image/png;base64,data:image/..." 服务端必拒
            val payload = if (withPrefix) url else {
                if (!url.contains(";base64,")) {
                    throw IllegalArgumentException("Non-base64 data URL is not supported: ${url.take(64)}")
                }
                url.substringAfter(";base64,")
            }
            EncodedImage(base64 = payload, mimeType = mimeType)
        }
        this.url.startsWith("http") -> {
            // HTTP URL 无法确定 mime type，默认使用 image/png
            EncodedImage(base64 = url, mimeType = "image/png")
        }
        // 裸 base64 直通：Gemini 等把生成图片的 inlineData.data（裸 base64）原样存进 Image.url，
        // 不再包 data: 前缀。此前落到 else 抛异常，图片被静默从上下文丢弃。
        // mime 无法从内容反推，按最常见形态给 image/png。
        url.isNotBlank() && url.length % 4 == 0 && url.all { it in "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/=" } -> {
            requireImagePayloadSize(url)
            EncodedImage(
                base64 = if (withPrefix) "data:image/png;base64,$url" else url,
                mimeType = "image/png",
            )
        }
        else -> throw IllegalArgumentException("Unsupported URL format: $url")
    }
}

fun UIMessagePart.Video.encodeBase64(withPrefix: Boolean = true): Result<String> = runCatching {
    when {
        this.url.startsWith("file://") -> {
            val filePath =
                this.url.toUri().path ?: throw IllegalArgumentException("Invalid file URI: ${this.url}")
            val file = File(filePath)
            if (!file.exists()) {
                throw IllegalArgumentException("File does not exist: ${this.url}")
            }
            AttachmentLimits.requireSize(file.length())
            val cacheKey = mediaCacheKey("video", withPrefix, file)
            mediaEncodeCache.get(cacheKey)?.let { return Result.success(it.base64) }
            val encoded = file.encodeToBase64Streaming()
            val base64 = if (withPrefix) "data:video/mp4;base64,$encoded" else encoded
            mediaEncodeCache.put(cacheKey, EncodedImage(base64, "video/mp4"))
            base64
        }

        else -> throw IllegalArgumentException("Unsupported URL format: $url")
    }
}

fun UIMessagePart.Audio.encodeBase64(withPrefix: Boolean = true): Result<String> = runCatching {
    when {
        this.url.startsWith("file://") -> {
            val filePath =
                this.url.toUri().path ?: throw IllegalArgumentException("Invalid file URI: ${this.url}")
            val file = File(filePath)
            if (!file.exists()) {
                throw IllegalArgumentException("File does not exist: ${this.url}")
            }
            AttachmentLimits.requireSize(file.length())
            val cacheKey = mediaCacheKey("audio", withPrefix, file)
            mediaEncodeCache.get(cacheKey)?.let { return Result.success(it.base64) }
            val encoded = file.encodeToBase64Streaming()
            val base64 = if (withPrefix) "data:audio/mp3;base64,$encoded" else encoded
            mediaEncodeCache.put(cacheKey, EncodedImage(base64, "audio/mp3"))
            base64
        }

        else -> throw IllegalArgumentException("Unsupported URL format: $url")
    }
}

private fun File.compressAndEncode(
    mimeType: String,
    maxDimension: Int = AttachmentLimits.IMAGE_MAX_DIMENSION,
    maxPixels: Long = AttachmentLimits.IMAGE_MAX_PIXELS,
    quality: Int = 85
): Pair<String, String> {
    // GIF 保持原样（可能是动图）
    if (mimeType == "image/gif") {
        AttachmentLimits.requireSize(length(), AttachmentLimits.MAX_IMAGE_BYTES)
        return Pair(encodeToBase64Streaming(AttachmentLimits.MAX_IMAGE_BYTES), mimeType)
    }

    // 读取图片尺寸
    val options = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeFile(absolutePath, options)

    // 上游 #2365（f37f66b31）两段式解码：先算精确目标尺寸，再用不越过目标的 2 幂次
    // 采样省解码内存，最后 createScaledBitmap 补齐到目标——避免只按 2 幂采样时
    // 「缩过头」（比如目标 2309 宽被采到 2000）
    val target = calculateImageTargetSize(
        width = options.outWidth,
        height = options.outHeight,
        maxDimension = maxDimension,
        maxPixels = maxPixels
    )
    options.inSampleSize = calculateImageInSampleSize(
        width = options.outWidth,
        height = options.outHeight,
        targetWidth = target.width,
        targetHeight = target.height
    )
    options.inJustDecodeBounds = false

    val decoded = BitmapFactory.decodeFile(absolutePath, options)
        ?: throw IllegalArgumentException("Failed to decode image: $absolutePath")
    // 采样后尺寸可能和 outWidth/outHeight 的整除结果差一两像素，以实际解码结果为准
    val bitmap = if (decoded.width > target.width || decoded.height > target.height) {
        Bitmap.createScaledBitmap(decoded, target.width, target.height, true).also {
            if (it !== decoded) decoded.recycle()
        }
    } else {
        decoded
    }
    val normalizedBitmap = normalizeByExif(bitmap)

    return try {
        var output = normalizedBitmap
        try {
            repeat(12) {
                for (jpegQuality in listOf(quality, 70, 55, 40)) {
                    val bytes = ByteArrayOutputStream()
                    check(output.compress(Bitmap.CompressFormat.JPEG, jpegQuality, bytes)) { "Failed to encode image" }
                    if (bytes.size() <= AttachmentLimits.MAX_IMAGE_BYTES) {
                        return Pair(Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP), "image/jpeg")
                    }
                }
                if (output.width <= 1 || output.height <= 1) {
                    throw AttachmentLimitException("Image cannot fit the 5 MiB sending limit")
                }
                val smaller = Bitmap.createScaledBitmap(output, maxOf(1, output.width * 3 / 4), maxOf(1, output.height * 3 / 4), true)
                if (output !== normalizedBitmap) output.recycle()
                output = smaller
            }
            throw AttachmentLimitException("Image cannot fit the 5 MiB sending limit")
        } finally {
            if (output !== normalizedBitmap) output.recycle()
        }
    } finally {
        if (normalizedBitmap !== bitmap) {
            normalizedBitmap.recycle()
        }
        bitmap.recycle()
    }
}

private fun File.normalizeByExif(bitmap: Bitmap): Bitmap {
    val orientation = runCatching {
        ExifInterface(absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val transform = mapExifOrientationToTransform(orientation)
    return applyExifTransform(bitmap, transform)
}

private fun applyExifTransform(bitmap: Bitmap, transform: ExifTransformType): Bitmap {
    if (transform == ExifTransformType.NONE) return bitmap

    val matrix = Matrix()
    when (transform) {
        ExifTransformType.NONE -> return bitmap
        ExifTransformType.FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifTransformType.ROTATE_180 -> matrix.setRotate(180f)
        ExifTransformType.FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifTransformType.TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifTransformType.ROTATE_90 -> matrix.setRotate(90f)
        ExifTransformType.TRANSVERSE -> {
            matrix.setRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        ExifTransformType.ROTATE_270 -> matrix.setRotate(270f)
    }

    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrElse { bitmap }
}

private fun File.encodeToBase64Streaming(maxBytes: Long = AttachmentLimits.MAX_ATTACHMENT_BYTES): String {
    val byteArrayOutputStream = ByteArrayOutputStream()
    Base64OutputStream(byteArrayOutputStream, Base64.NO_WRAP).use { base64Stream ->
        inputStream().use { input ->
            AttachmentLimits.bounded(input, maxBytes).copyTo(base64Stream, bufferSize = 8 * 1024)
        }
    }
    return byteArrayOutputStream.toString(Charsets.ISO_8859_1.name())
}

internal data class ImageSize(val width: Int, val height: Int)

/** 等比缩放到长边不超过 [maxDimension]、总像素不超过 [maxPixels]，已在限制内时保持原尺寸 */
internal fun calculateImageTargetSize(
    width: Int,
    height: Int,
    maxDimension: Int,
    maxPixels: Long
): ImageSize {
    if (width <= 0 || height <= 0) return ImageSize(width, height)

    val pixelScale = sqrt(maxPixels.toDouble() / (width.toLong() * height))
    val dimensionScale = maxDimension.toDouble() / max(width, height)
    val scale = minOf(1.0, pixelScale, dimensionScale)
    if (scale >= 1.0) return ImageSize(width, height)

    return ImageSize(
        width = (width * scale).toInt().coerceAtLeast(1),
        height = (height * scale).toInt().coerceAtLeast(1)
    )
}

/** 不让采样后的尺寸小于目标尺寸的最大 2 的幂次采样率 */
internal fun calculateImageInSampleSize(
    width: Int,
    height: Int,
    targetWidth: Int,
    targetHeight: Int
): Int {
    if (width <= 0 || height <= 0) return 1

    var inSampleSize = 1
    while (width / (inSampleSize * 2) >= targetWidth && height / (inSampleSize * 2) >= targetHeight) {
        inSampleSize *= 2
    }
    return inSampleSize
}

private fun File.guessMimeType(): Result<String> = runCatching {
    inputStream().use { input ->
        val bytes = ByteArray(16)
        val read = input.read(bytes)
        if (read < 12) error("File too short to determine MIME type")

        // 判断 HEIF/HEIC/AVIF 格式：ISO-BMFF 容器，"ftyp" box 位于字节 4..8，主品牌码位于 8..12
        // 新手机的 HDR HEIF 照片常用 heix/hevc/mif1/msf1 等品牌码，而非仅 heic，需全部识别
        if (bytes.copyOfRange(4, 8).toString(Charsets.US_ASCII) == "ftyp") {
            when (bytes.copyOfRange(8, 12).toString(Charsets.US_ASCII)) {
                "heic", "heix", "heim", "heis",
                "hevc", "hevx", "hevm", "hevs",
                "mif1", "msf1", "heif",
                    -> return@runCatching "image/heic"

                "avif", "avis" -> return@runCatching "image/avif"
            }
        }

        // 判断 JPEG 格式：开头为 0xFF 0xD8
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
            return@runCatching "image/jpeg"
        }

        // 判断 PNG 格式：开头为 89 50 4E 47 0D 0A 1A 0A
        if (bytes.copyOfRange(0, 8).contentEquals(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            )
        ) {
            return@runCatching "image/png"
        }

        // 判断WebP格式：开头为 "RIFF" + 4字节长度 + "WEBP"
        if (bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" && bytes.copyOfRange(8, 12)
                .toString(Charsets.US_ASCII) == "WEBP"
        ) {
            return@runCatching "image/webp"
        }

        // 判断 GIF 格式：开头为 "GIF89a" 或 "GIF87a"
        val header = bytes.copyOfRange(0, 6).toString(Charsets.US_ASCII)
        if (header == "GIF89a" || header == "GIF87a") {
            return@runCatching "image/gif"
        }

        error(
            "Failed to guess MIME type: $header, ${
                bytes.joinToString(",") {
                    it.toUByte().toString()
                }
            }"
        )
    }
}

internal fun requireImagePayloadSize(base64: String) {
    // NO_WRAP wire size, minus final padding; checked without allocating decoded bytes.
    val padding = base64.takeLast(2).count { it == '=' }
    AttachmentLimits.requireSize((base64.length.toLong() * 3 / 4) - padding, AttachmentLimits.MAX_IMAGE_BYTES)
}
