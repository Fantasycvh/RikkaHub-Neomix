package app.androidrik.rikkahub.ui.hooks

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.androidrik.rikkahub.data.model.ShapeMorphStyle
import app.androidrik.rikkahub.ui.components.motion.rememberSystemReduceMotion
import app.androidrik.rikkahub.ui.components.motion.rememberVisualWorkActive
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.isReduced
import kotlin.math.roundToInt

/** Surface 自带静态裁剪；仅旋转时由外层图层裁剪轮廓，不旋转头像内容。 */
internal class AvatarOutline(val surfaceShape: Shape, val surfaceClip: Modifier = Modifier) {
    val boxClip = if (surfaceClip === Modifier) Modifier.clip(surfaceShape) else surfaceClip
}

private val CircleOutline = AvatarOutline(CircleShape)

@Composable
internal fun rememberAvatarShape(
    loading: Boolean,
    animated: Boolean? = null,
    fixedShape: Shape? = null,
): AvatarOutline {
    if (fixedShape != null) return remember(fixedShape) { AvatarOutline(fixedShape) }
    if (!loading || LocalComponentStyle.current.shapeMorph != ShapeMorphStyle.EXPRESSIVE) return CircleOutline
    val shouldAnimate = animated ?: (rememberVisualWorkActive() && !rememberSystemReduceMotion() &&
        !LocalMotionTokens.current.isReduced)
    val resting = MaterialShapes.Cookie6Sided.toShape(0)
    if (!shouldAnimate) return remember(resting) { AvatarOutline(resting) }
    val infiniteTransition = rememberInfiniteTransition(label = "avatar_loading")
    val rotateAngle = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = 3000,
                easing = LinearEasing
            ),
        ),
        label = "avatar_rotate",
    )
    // M3 的 toShape 是 @Composable，不能在图层里调用。0° 表示原始轮廓，360° 则对齐到正 X 轴。
    val aligned = MaterialShapes.Cookie6Sided.toPath(360)
    return remember(rotateAngle, resting, aligned) {
        AvatarOutline(RectangleShape, Modifier.graphicsLayer {
            val degrees = rotateAngle.value.roundToInt()
            shape = if (degrees == 0) resting else RotatedCookie(aligned, degrees)
            clip = true
        })
    }
}

/** 与 Material3.toShape 一样，先改变起始角，再按尺寸缩放并居中。只读缓存的归一化路径。 */
private class RotatedCookie(private val source: Path, private val degrees: Int) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path().apply { addPath(source) }
        path.transform(Matrix().apply {
            scale(size.width, size.height)
            rotateZ(degrees.toFloat())
        })
        path.translate(size.center - path.getBounds().center)
        return Outline.Generic(path)
    }
}
