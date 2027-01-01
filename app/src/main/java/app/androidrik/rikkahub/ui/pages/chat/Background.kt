package app.androidrik.rikkahub.ui.pages.chat

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.BitmapImage
import coil3.imageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.data.files.BubbleTextureStore

internal data class RoleplayEdgeColors(val topArgb: Int, val bottomArgb: Int)

private val roleplayEdgeColorCache = LruCache<Pair<String, Int>, RoleplayEdgeColors>(12)

@Composable
fun AssistantBackground(setting: Settings, modifier: Modifier, roleplayStage: Boolean = false) {
    val assistant = setting.getCurrentAssistant()
    val packageBackground = LocalAppSkin.current.skin.resources.chatBackground?.let {
        BubbleTextureStore(LocalContext.current).file(it)
    }
    if (assistant.useGradientBackground) {
        MeshGradientBackground(modifier = modifier)
        return
    }
    val backgroundModel = assistant.background ?: packageBackground
    if (roleplayStage && backgroundModel != null) {
        val context = LocalContext.current
        val fallbackColor = MaterialTheme.colorScheme.background
        val fallbackArgb = fallbackColor.toArgb()
        // 透明边缘的采样值取决于当前主题的底色。
        val cacheKey = backgroundModel.toString() to fallbackArgb
        var edgeColors by remember(cacheKey) {
            mutableStateOf(roleplayEdgeColorCache.get(cacheKey))
        }
        LaunchedEffect(cacheKey, backgroundModel) {
            roleplayEdgeColorCache.get(cacheKey)?.let {
                edgeColors = it
                return@LaunchedEffect
            }
            val loaded = loadRoleplayEdgeColors(context, backgroundModel, fallbackArgb)
            if (loaded != null) {
                roleplayEdgeColorCache.put(cacheKey, loaded)
                edgeColors = loaded
            }
        }
        val topColor by animateColorAsState(
            targetValue = edgeColors?.let { Color(it.topArgb) } ?: fallbackColor,
            label = "RoleplayBackgroundTopColor",
        )
        val bottomColor by animateColorAsState(
            targetValue = edgeColors?.let { Color(it.bottomArgb) } ?: fallbackColor,
            label = "RoleplayBackgroundBottomColor",
        )
        // 过渡段放在中间 0.44~0.56（被居中原图遮住），上下补齐区呈现纯净边缘主色。
        Box(
            modifier = modifier.background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to topColor,
                        0.44f to topColor,
                        0.56f to bottomColor,
                        1f to bottomColor,
                    )
                )
            )
        ) {
            AsyncImage(
                model = backgroundModel,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }
    if (backgroundModel != null) {
        val backgroundColor = MaterialTheme.colorScheme.background
        val backgroundOpacity = assistant.backgroundOpacity.coerceIn(0f, 1f)
        Box(modifier = modifier) {
            AsyncImage(
                model = backgroundModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(backgroundOpacity)
            )

            // 全屏渐变遮罩
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                backgroundColor.copy(alpha = 0.2f),
                                backgroundColor.copy(alpha = 0.5f)
                            )
                        )
                    )
            )
        }
    }
}

private suspend fun loadRoleplayEdgeColors(
    context: Context,
    model: Any,
    fallbackArgb: Int,
): RoleplayEdgeColors? = withContext(Dispatchers.IO) {
    runCatching {
        val request = ImageRequest.Builder(context)
            .data(model)
            .allowHardware(false)
            .size(96, 96)
            .scale(Scale.FIT)
            .precision(Precision.EXACT)
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult
            ?: return@runCatching null
        val bitmap: Bitmap = (result.image as? BitmapImage)?.bitmap
            ?: return@runCatching null
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return@runCatching null
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        sampleRoleplayEdgeColors(pixels, width, height, fallbackArgb)
    }.getOrNull()
}

/**
 * 采样上下边缘带（各取高度的 1/8）的饱和度加权平均色，作为补齐色。
 * 纯 Int 位运算实现，便于 JVM 单测直接验证；`0xAARRGGBB` 格式。
 */
internal fun sampleRoleplayEdgeColors(
    pixels: IntArray,
    width: Int,
    height: Int,
    fallbackArgb: Int,
): RoleplayEdgeColors {
    require(width > 0 && height > 0) { "width and height must be positive" }
    require(pixels.size >= width * height) { "pixels buffer smaller than width * height" }
    val bandRows = (height / 8).coerceAtLeast(1)
    return RoleplayEdgeColors(
        topArgb = weightedBandAverage(pixels, width, 0, bandRows, fallbackArgb),
        bottomArgb = weightedBandAverage(
            pixels,
            width,
            (height - bandRows).coerceAtLeast(0),
            height,
            fallbackArgb,
        ),
    )
}

private fun weightedBandAverage(
    pixels: IntArray,
    width: Int,
    fromRow: Int,
    toRow: Int,
    fallbackArgb: Int,
): Int {
    var sumR = 0.0
    var sumG = 0.0
    var sumB = 0.0
    var sumW = 0.0
    for (y in fromRow until toRow) {
        val rowStart = y * width
        for (x in 0 until width) {
            val argb = pixels[rowStart + x]
            val alpha = (argb ushr 24) and 0xFF
            if (alpha < 32) continue
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            val max = maxOf(r, maxOf(g, b))
            val min = minOf(r, minOf(g, b))
            val saturation = if (max == 0) 0.0 else (max - min).toDouble() / max
            val weight = (alpha / 255.0) * (0.5 + saturation)
            sumR += r * weight
            sumG += g * weight
            sumB += b * weight
            sumW += weight
        }
    }
    if (sumW <= 0.0) return fallbackArgb or (0xFF shl 24).toInt()
    val r = (sumR / sumW).roundToInt().coerceIn(0, 255)
    val g = (sumG / sumW).roundToInt().coerceIn(0, 255)
    val b = (sumB / sumW).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
