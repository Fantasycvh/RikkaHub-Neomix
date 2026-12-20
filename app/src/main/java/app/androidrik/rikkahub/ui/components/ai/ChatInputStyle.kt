package app.androidrik.rikkahub.ui.components.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.data.model.ShapeMorphStyle
import app.androidrik.rikkahub.data.model.UiDesignLanguage
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.rememberMorphShape
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.shapeForRadius

internal data class ChatInputStyle(val shape: Shape, val color: Color, val border: BorderStroke?)

@Composable
internal fun chatInputStyle(floating: Boolean, imeVisible: Boolean): ChatInputStyle {
    val style = LocalComponentStyle.current
    val colors = MaterialTheme.colorScheme
    val legacy = style.designLanguage == UiDesignLanguage.LEGACY
    val base = when {
        floating -> LocalAppSkin.current.skin.shapes.shapeForRadius(28f)
        style.chrome == ChromeStyle.HYPER_OS -> appSkinRoundedShape(20f)
        style.chrome == ChromeStyle.IOS -> appSkinRoundedShape(18f)
        style.chrome == ChromeStyle.ENGINEERING -> appSkinRoundedShape(10f)
        style.chrome == ChromeStyle.MINIMAL -> appSkinRoundedShape(10f)
        style.chrome == ChromeStyle.CLASSIC -> appSkinRoundedShape(16f)
        else -> MaterialTheme.shapes.largeIncreased
    }
    val shape = if (imeVisible && !floating) {
        base.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))
    } else base
    val color = when (style.chrome) {
        ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> colors.surface
        ChromeStyle.IOS -> colors.surfaceContainerLowest
        ChromeStyle.HYPER_OS -> colors.surfaceContainerHigh
        ChromeStyle.CLASSIC -> colors.surfaceContainer
        ChromeStyle.EXPRESSIVE -> if (legacy) colors.surfaceContainerLow else colors.surfaceBright
    }
    val border = when (style.chrome) {
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, colors.outline)
        ChromeStyle.MINIMAL -> BorderStroke(1.dp, colors.outlineVariant)
        ChromeStyle.IOS -> BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.7f))
        ChromeStyle.HYPER_OS -> BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.35f))
        ChromeStyle.CLASSIC -> null
        ChromeStyle.EXPRESSIVE -> if (legacy) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f))
            else BorderStroke(0.5.dp, colors.primary.copy(alpha = 0.22f))
    }
    return ChatInputStyle(shape, color, border)
}

/** Reduced motion snaps the same silhouette to the stop state instead of changing its design. */
@Composable
internal fun chatSendShape(progress: Float): Shape {
    val style = LocalComponentStyle.current
    val fraction = progress.coerceIn(0f, 1f)
    return when (style.shapeMorph) {
        ShapeMorphStyle.EXPRESSIVE -> rememberMorphShape(
            if (style.designLanguage == UiDesignLanguage.LEGACY) MaterialShapes.Circle else MaterialShapes.Cookie6Sided,
            MaterialShapes.Square,
            progress,
        )
        ShapeMorphStyle.CLASSIC -> when {
            style.chrome == ChromeStyle.HYPER_OS -> appSkinRoundedShape(11f - 5f * fraction)
            fraction == 0f -> CircleShape
            else -> appSkinRoundedShape(16f - 8f * fraction)
        }
        ShapeMorphStyle.MINIMAL -> when (style.chrome) {
            ChromeStyle.IOS -> CircleShape
            ChromeStyle.ENGINEERING -> appSkinRoundedShape(4f)
            else -> appSkinRoundedShape(8f)
        }
    }
}
