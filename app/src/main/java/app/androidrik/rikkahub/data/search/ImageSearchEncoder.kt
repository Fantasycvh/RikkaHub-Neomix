package app.androidrik.rikkahub.data.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import app.androidrik.rikkahub.utils.normalizeGeneratedImagePath
import app.androidrik.rikkahub.utils.normalizeLocalFileUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * DeepSeek 以图搜图本地图片合规编码器。
 *
 * 契约对齐 DeepSeek 文档：
 * - 支持格式：JPEG / PNG / GIF（首帧）/ WebP；
 * - 尺寸要求：单边 10～8192 px；
 * - 体积要求：纯标准 Base64（禁止 `data:` 前缀），解码后 ≤ 32 MiB（本实现压到 ≤ 4 MiB 以兼顾移动网络）；
 * - **EXIF 方向对齐**：裁剪框画布按 EXIF 摆正显示，故凡带旋转/镜像标记的图片必须先摆正再重新编码，
 *   避免 `region` 归一化坐标与原始未旋转像素错位。
 */
@OptIn(ExperimentalEncodingApi::class)
object ImageSearchEncoder {
    internal const val MIN_DIMENSION = 10
    internal const val MAX_API_DIMENSION = 8192
    internal const val TARGET_MAX_DIMENSION = 2048
    internal const val TARGET_MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_READ_BYTES = 32 * 1024 * 1024

    suspend fun encodeForSearch(context: Context, imageSource: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val trimmed = imageSource.trim()
                require(trimmed.isNotEmpty()) { "图片地址不能为空" }

                if (trimmed.startsWith("data:", ignoreCase = true)) {
                    val payload = trimmed.substringAfter(";base64,", missingDelimiterValue = "")
                    require(payload.isNotEmpty()) { "仅支持 base64 编码的 data 图片" }
                    val decodedBytes = Base64.Default.decode(payload)
                    return@runCatching encodeBytes(decodedBytes)
                }

                val normalized = normalizeSource(context, trimmed)
                when {
                    normalized.startsWith("content://") -> {
                        val uri = normalized.toUri()
                        val bytes = context.contentResolver.openInputStream(uri)?.use {
                            readBoundedBytes(it)
                        } ?: error("无法读取所选图片：$trimmed")
                        encodeBytes(bytes)
                    }

                    normalized.startsWith("file://") -> {
                        val path = normalized.toUri().path ?: error("无效的本地图片路径：$trimmed")
                        encodeFile(File(path))
                    }

                    else -> encodeFile(File(normalized))
                }
            }
        }

    internal fun normalizeSource(context: Context, source: String): String {
        if (source.startsWith("content://") || source.startsWith("http://") || source.startsWith("https://")) {
            return source
        }
        val chatNormalized = context.normalizeLocalFileUrl(source)
        if (chatNormalized != source) return chatNormalized
        return context.normalizeGeneratedImagePath(source)
    }

    internal fun encodeFile(file: File): String {
        require(file.exists() && file.isFile) { "本地图片不存在：${file.name}" }
        val fileBytes = file.inputStream().use { readBoundedBytes(it) }
        return encodeBytes(fileBytes)
    }

    internal fun encodeBytes(rawBytes: ByteArray): String {
        require(rawBytes.isNotEmpty()) { "图片文件为空" }

        val supportedMime = guessSupportedSearchMimeType(rawBytes)
        val hasExifTransform = readExifTransformNeeded(rawBytes)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val outWidth = bounds.outWidth
        val outHeight = bounds.outHeight

        if (outWidth > 0 && outHeight > 0) {
            if (outWidth < MIN_DIMENSION || outHeight < MIN_DIMENSION) {
                error("图片尺寸过小（${outWidth}×${outHeight}），要求单边不少于 $MIN_DIMENSION 像素")
            }
            if (supportedMime != null &&
                !hasExifTransform &&
                outWidth <= TARGET_MAX_DIMENSION &&
                outHeight <= TARGET_MAX_DIMENSION &&
                rawBytes.size <= TARGET_MAX_BYTES
            ) {
                return Base64.Default.encode(rawBytes)
            }
        }

        val decoded = decodeUprightBitmap(rawBytes)
            ?: error("无法解码图片（支持 JPEG、PNG、GIF、WebP、HEIC 等常见格式）")
        try {
            if (decoded.width < MIN_DIMENSION || decoded.height < MIN_DIMENSION) {
                error("图片尺寸过小（${decoded.width}×${decoded.height}），要求单边不少于 $MIN_DIMENSION 像素")
            }
            val scaled = scaleDownToTarget(decoded, TARGET_MAX_DIMENSION)
            try {
                if (scaled.width < MIN_DIMENSION || scaled.height < MIN_DIMENSION) {
                    error("缩放后图片尺寸过小（${scaled.width}×${scaled.height}），无法满足单边 ≥ $MIN_DIMENSION px")
                }
                val jpegBytes = compressJpegToBudget(scaled, TARGET_MAX_BYTES)
                return Base64.Default.encode(jpegBytes)
            } finally {
                if (scaled !== decoded) scaled.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }

    private fun readBoundedBytes(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > MAX_READ_BYTES) {
                error("图片文件过大（超过 32 MiB 限制）")
            }
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }

    private fun readExifTransformNeeded(rawBytes: ByteArray): Boolean = runCatching {
        val exif = ExifInterface(ByteArrayInputStream(rawBytes))
        exif.rotationDegrees != 0 || exif.isFlipped
    }.getOrDefault(false)

    private fun decodeUprightBitmap(rawBytes: ByteArray): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { return decodeWithImageDecoder(rawBytes) }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        var sampleSize = 1
        while (max(bounds.outWidth, bounds.outHeight) / sampleSize > TARGET_MAX_DIMENSION * 2) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val rawBitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, options) ?: return null
        val exif = runCatching { ExifInterface(ByteArrayInputStream(rawBytes)) }.getOrNull()
        val upright = if (exif != null && (exif.rotationDegrees != 0 || exif.isFlipped)) {
            val matrix = Matrix().apply {
                if (exif.isFlipped) postScale(-1f, 1f)
                postRotate(exif.rotationDegrees.toFloat())
            }
            val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
            if (rotated !== rawBitmap) rawBitmap.recycle()
            rotated
        } else {
            rawBitmap
        }
        return ensureSoftwareArgb8888(upright)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(rawBytes: ByteArray): Bitmap {
        val source = ImageDecoder.createSource(ByteBuffer.wrap(rawBytes))
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val longest = max(w, h)
            if (longest > TARGET_MAX_DIMENSION) {
                val ratio = TARGET_MAX_DIMENSION.toFloat() / longest
                decoder.setTargetSize(
                    (w * ratio).roundToInt().coerceAtLeast(1),
                    (h * ratio).roundToInt().coerceAtLeast(1),
                )
            }
        }
        return ensureSoftwareArgb8888(decoded)
    }

    private fun ensureSoftwareArgb8888(bitmap: Bitmap): Bitmap {
        if (bitmap.config == Bitmap.Config.ARGB_8888) return bitmap
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
        bitmap.recycle()
        return copy
    }

    private fun scaleDownToTarget(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / longest
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun compressJpegToBudget(bitmap: Bitmap, maxBytes: Int): ByteArray {
        var current = bitmap
        try {
            repeat(8) {
                for (quality in intArrayOf(90, 80, 68, 52, 38)) {
                    val bytes = ByteArrayOutputStream()
                    check(current.compress(Bitmap.CompressFormat.JPEG, quality, bytes)) {
                        "JPEG 压缩失败"
                    }
                    val array = bytes.toByteArray()
                    if (array.size <= maxBytes) return array
                }
                val nextW = (current.width * 0.75f).roundToInt()
                val nextH = (current.height * 0.75f).roundToInt()
                if (min(nextW, nextH) < MIN_DIMENSION) {
                    error("图片压缩后仍超出体积限制")
                }
                val smaller = Bitmap.createScaledBitmap(current, nextW, nextH, true)
                if (current !== bitmap) current.recycle()
                current = smaller
            }
            error("图片无法压缩至目标大小以内")
        } finally {
            if (current !== bitmap) current.recycle()
        }
    }
}

internal fun guessSupportedSearchMimeType(bytes: ByteArray): String? {
    if (bytes.size < 12) return null
    if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
        return "image/jpeg"
    }
    if (bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte()
    ) {
        return "image/png"
    }
    val riff = bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII)
    val webp = bytes.copyOfRange(8, 12).toString(Charsets.US_ASCII)
    if (riff == "RIFF" && webp == "WEBP") {
        return "image/webp"
    }
    val gif = bytes.copyOfRange(0, 6).toString(Charsets.US_ASCII)
    if (gif == "GIF89a" || gif == "GIF87a") {
        return "image/gif"
    }
    return null
}
