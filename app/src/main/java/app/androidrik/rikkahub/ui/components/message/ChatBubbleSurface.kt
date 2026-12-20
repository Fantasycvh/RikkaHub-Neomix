package app.androidrik.rikkahub.ui.components.message

import android.os.Build

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalUserBubbleColor
import app.androidrik.rikkahub.data.model.ThemePaletteStyle
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt
import app.androidrik.rikkahub.data.model.ChatBubble
import app.androidrik.rikkahub.data.model.BubbleMaterial
import app.androidrik.rikkahub.data.model.BubbleLayerKind
import app.androidrik.rikkahub.data.model.effectiveStack
import app.androidrik.rikkahub.ui.components.haze.LocalBubbleBackdrop
import app.androidrik.rikkahub.ui.components.haze.LocalGlassThermalTier
import app.androidrik.rikkahub.ui.components.haze.BubbleGlassBackend
import app.androidrik.rikkahub.ui.components.haze.bubbleGlassBackend
import app.androidrik.rikkahub.ui.components.haze.bubbleGlassEffect
import app.androidrik.rikkahub.ui.components.haze.recoverableBlurEnabled
import app.androidrik.rikkahub.ui.theme.adaptiveContentColor
import app.androidrik.rikkahub.ui.theme.toComposeColorOrNull

/** Keep neutral chat bubbles readable on both the light and dark monochrome palettes. */
@Composable
internal fun chatBubbleBaseColor(user: Boolean): Color {
    val colors = MaterialTheme.colorScheme
    if (!user) return colors.surfaceContainerHigh
    LocalUserBubbleColor.current?.let { return it }
    return if (LocalAppSkin.current.skin.palette?.paletteStyle == ThemePaletteStyle.MONOCHROME) {
        colors.surfaceContainerHigh
    } else colors.primaryContainer
}

/** Shared bubble host for chat and image export. Material rendering is isolated from message content. */
data class BubbleSegment(val first: Boolean, val last: Boolean, val spacing: Dp,
    val group: Any? = null, val unitId: Any? = null)

@Composable
fun ChatBubbleSurface(
    style: ChatBubble,
    defaultColor: Color,
    modifier: Modifier = Modifier,
    defaultContentColor: Color = MaterialTheme.colorScheme.onSurface,
    padWhenHidden: Boolean = false,
    onClick: (() -> Unit)? = null,
    segment: BubbleSegment? = null,
    /** 尾角落在对齐侧的下角：userAlignEnd 时 user 气泡传 true、assistant 传 false。 */
    tailAtEnd: Boolean = true,
    content: @Composable () -> Unit,
) {
    val bubble = style.normalized()
    val override = bubble.colorHex.toComposeColorOrNull()
    val stack = bubble.stack?.normalized()
    val fill = stack?.layers?.lastOrNull { it.enabled && it.opacity >= 0.5f &&
        (it.kind == BubbleLayerKind.SOLID || it.kind == BubbleLayerKind.GRADIENT || it.kind == BubbleLayerKind.SHADER) }
    // Hidden bubbles still host edge-to-edge markdown and progress tracks.
    val radius = if (bubble.visible) bubble.geometry.radiusDp.dp else 0.dp
    val tail = if (bubble.visible) bubble.geometry.tailCornerDp?.dp else null
    val shape = when {
        segment == null && tail != null -> if (tailAtEnd) RoundedCornerShape(
            topStart = radius, topEnd = radius, bottomStart = radius, bottomEnd = tail,
        ) else RoundedCornerShape(
            topStart = radius, topEnd = radius, bottomStart = tail, bottomEnd = radius,
        )
        segment == null -> RoundedCornerShape(radius)
        else -> RoundedCornerShape(
            topStart = if (segment.first) radius else 0.dp, topEnd = if (segment.first) radius else 0.dp,
            bottomStart = if (segment.last) radius else 0.dp, bottomEnd = if (segment.last) radius else 0.dp,
        )
    }
    val contentColor = when {
        !bubble.visible -> MaterialTheme.colorScheme.onSurface
        fill?.kind == BubbleLayerKind.SHADER -> adaptiveContentColor(
            fill.shader.colors[1].toComposeColorOrNull() ?: defaultColor)
        fill?.kind == BubbleLayerKind.GRADIENT -> adaptiveContentColor(
            fill.gradient.colors[fill.gradient.colors.size / 2].toComposeColorOrNull() ?: defaultColor)
        fill?.colorHex != null -> adaptiveContentColor(fill.colorHex.toComposeColorOrNull() ?: defaultColor)
        stack != null -> override?.let { adaptiveContentColor(it) } ?: defaultContentColor
        bubble.material == BubbleMaterial.GRADIENT -> adaptiveContentColor(
            bubble.gradient.colors[bubble.gradient.colors.size / 2].toComposeColorOrNull() ?: defaultColor)
        override != null -> adaptiveContentColor(override)
        else -> defaultContentColor
    }
    val backdrop = LocalBubbleBackdrop.current
    val liveGlass = bubble.visible && bubble.opacity > 0f && bubble.effectiveStack().glass && backdrop != null &&
        bubbleGlassBackend(
            sdkInt = Build.VERSION.SDK_INT,
            hasActiveBackdrop = recoverableBlurEnabled(backdrop),
            thermalTier = LocalGlassThermalTier.current.value,
        ) != BubbleGlassBackend.STATIC
    val glass = if (liveGlass) Modifier.bubbleGlassEffect(requireNotNull(backdrop), override ?: defaultColor, bubble.opacity, shape) else Modifier
    val (coordinateModifier, coordinates) = rememberBubbleCoordinates(segment.takeIf { stack != null })
    // 气泡级限宽：只在测量时收紧最大约束（不改增量渲染管线），与全局正文宽度相乘生效
    val maxWidth = if (bubble.geometry.maxWidthFraction < 1f) {
        Modifier.bubbleMaxWidthFraction(bubble.geometry.maxWidthFraction)
    } else Modifier
    val background = if (stack == null) maxWidth.then(modifier).clip(shape).then(glass)
        .bubbleMaterialBackground(bubble, override ?: defaultColor, contentColor, liveGlass)
    else maxWidth.then(modifier).then(coordinateModifier).clip(shape).then(glass)
        .bubbleLayerBackground(bubble, override ?: defaultColor, contentColor, liveGlass, coordinates)
    val body: @Composable () -> Unit = {
        val shown = bubble.visible || padWhenHidden
        val paddingH = if (shown) bubble.geometry.paddingHorizontalDp.dp else 0.dp
        val paddingV = if (shown) bubble.geometry.paddingVerticalDp.dp else 0.dp
        Column(if (segment == null) Modifier.padding(horizontal = paddingH, vertical = paddingV) else Modifier.padding(
            start = paddingH, end = paddingH, top = if (segment.first) paddingV else segment.spacing,
            bottom = if (segment.last) paddingV else 0.dp,
        )) {
            content()
        }
    }
    if (onClick == null) {
        Surface(modifier = background, shape = shape,
            color = Color.Transparent, contentColor = contentColor, content = body)
    } else {
        Surface(onClick = onClick, modifier = background, shape = shape,
            color = Color.Transparent, contentColor = contentColor, content = body)
    }
}

/** 气泡内容宽度上限：按比例收紧测量约束，气泡仍保持 wrap-content 宽度。 */
private fun Modifier.bubbleMaxWidthFraction(fraction: Float): Modifier = layout { measurable, constraints ->
    val capped = if (constraints.hasBoundedWidth) {
        constraints.copy(maxWidth = (constraints.maxWidth * fraction).roundToInt().coerceAtLeast(0))
    } else {
        constraints
    }
    val placeable = measurable.measure(capped)
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}
