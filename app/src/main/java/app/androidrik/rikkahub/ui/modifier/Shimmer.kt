package app.androidrik.rikkahub.ui.modifier

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import app.androidrik.rikkahub.ui.components.motion.rememberDecorativeAnimationGate
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 为 Composable 添加 Shimmer 加载效果的 Modifier.
 *
 * 使用 `drawWithCache` 仅在尺寸或配色变化时分配单个 [LinearGradient] 与 [Matrix]，
 * 每帧仅更新平移矩阵（`setLocalMatrix`），避免逐帧新建 Skia Shader 和 `onGloballyPositioned` 重组。
 *
 * @param isLoading 是否显示 Shimmer 效果。
 * @param shimmerColor 闪光的亮色部分。
 * @param backgroundColor Shimmer 渐变的背景色（通常是半透明的，以混合原始内容）。
 * @param durationMillis 动画完成一次扫描的时长（毫秒）。
 * @param angle 闪光效果的角度（度）。0 度是从左到右，90 度是从上到下。
 * @param gradientWidthRatio 闪光渐变宽度相对于组件尺寸的比例。例如，0.5f 表示闪光宽度为组件宽度的一半。
 */
@Composable
fun Modifier.shimmer(
    isLoading: Boolean,
    shimmerColor: Color = LocalContentColor.current.copy(alpha = 0.3f), // 较亮的闪光颜色
    backgroundColor: Color = LocalContentColor.current.copy(alpha = 0.9f), // 较暗的背景/基础颜色
    durationMillis: Int = 1200,
    angle: Float = 20f, // 稍微倾斜的角度
    gradientWidthRatio: Float = 0.5f // 闪光宽度为组件宽度的一半
): Modifier = composed {
    if (!isLoading) {
        this
    } else {
        val gate = rememberDecorativeAnimationGate()
        if (!gate.active) {
            // 仍必须挂载可见性监测，滚入视口/恢复活跃时立即唤醒；期间不创建 rememberInfiniteTransition。
            this.then(gate.modifier)
        } else {
            val transition = rememberInfiniteTransition(label = "ShimmerTransition")
            val translateAnimation = transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = durationMillis, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "ShimmerTranslate"
            )
            val angleRad = remember(angle) { Math.toRadians(angle.toDouble()).toFloat() }
            val cosA = remember(angleRad) { cos(angleRad) }
            val sinA = remember(angleRad) { sin(angleRad) }
            val colorInts = remember(shimmerColor, backgroundColor) {
                intArrayOf(
                    backgroundColor.toArgb(),
                    shimmerColor.toArgb(),
                    backgroundColor.toArgb(),
                )
            }
            this
                .then(gate.modifier)
                .graphicsLayer { alpha = 0.99f }
                .drawWithCache {
                    if (size.width <= 0f || size.height <= 0f) {
                        onDrawWithContent { drawContent() }
                    } else {
                        val diagonal = sqrt(size.width * size.width + size.height * size.height)
                        val gradientWidth = diagonal * gradientWidthRatio
                        val totalDistance = diagonal + gradientWidth
                        val shader = LinearGradient(
                            0f,
                            0f,
                            gradientWidth * cosA,
                            gradientWidth * sinA,
                            colorInts,
                            null,
                            Shader.TileMode.CLAMP,
                        )
                        val matrix = Matrix()
                        val brush = object : ShaderBrush() {
                            override fun createShader(size: Size): Shader = shader
                        }
                        onDrawWithContent {
                            val currentOffset = translateAnimation.value * totalDistance - gradientWidth
                            matrix.setTranslate(currentOffset * cosA, currentOffset * sinA)
                            shader.setLocalMatrix(matrix)
                            drawContent()
                            drawRect(
                                brush = brush,
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    }
                }
        }
    }
}
