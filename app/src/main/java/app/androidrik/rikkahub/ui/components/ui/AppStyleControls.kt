package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FloatingActionButtonElevation
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.data.model.SliderStyle
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape

@Composable
fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val style = LocalComponentStyle.current.slider
    val resolvedColors = colors ?: SliderDefaults.colors()
    if (style == SliderStyle.EXPRESSIVE) {
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            colors = resolvedColors,
            interactionSource = interactionSource,
        )
        return
    }
    val trackHeight = when (style) {
        SliderStyle.CLASSIC -> 4.dp
        SliderStyle.HYPER_OS -> 6.dp
        SliderStyle.IOS, SliderStyle.ENGINEERING -> 3.dp
        SliderStyle.MINIMAL -> 2.dp
        SliderStyle.EXPRESSIVE -> 4.dp
    }
    val trackShape: Shape = when (style) {
        SliderStyle.ENGINEERING -> appSkinRoundedShape(1f)
        SliderStyle.CLASSIC, SliderStyle.HYPER_OS, SliderStyle.IOS, SliderStyle.MINIMAL, SliderStyle.EXPRESSIVE -> CircleShape
    }
    val activeColor = when {
        colors != null -> if (enabled) colors.activeTrackColor else colors.disabledActiveTrackColor
        style == SliderStyle.MINIMAL -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.primary
    }
    val inactiveColor = when {
        colors != null -> if (enabled) colors.inactiveTrackColor else colors.disabledInactiveTrackColor
        style == SliderStyle.IOS -> MaterialTheme.colorScheme.surfaceContainerHighest
        style == SliderStyle.HYPER_OS -> MaterialTheme.colorScheme.surfaceContainerHigh
        style == SliderStyle.MINIMAL || style == SliderStyle.ENGINEERING -> MaterialTheme.colorScheme.outlineVariant
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val thumbColor = when {
        colors != null -> if (enabled) colors.thumbColor else colors.disabledThumbColor
        style == SliderStyle.MINIMAL || style == SliderStyle.ENGINEERING -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.primary
    }
    val sliderState = remember(steps, valueRange) {
        SliderState(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            steps = steps,
            trackRange = valueRange,
        )
    }
    LaunchedEffect(value, sliderState) {
        val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
        if (!sliderState.isDragging && sliderState.value != clamped) {
            sliderState.value = clamped
        }
    }

    Slider(
        state = sliderState,
        onValueChange = { next ->
            sliderState.value = next
            onValueChange(next)
        },
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = resolvedColors,
        interactionSource = interactionSource,
        thumb = {
            StyledSliderThumb(
                style = style,
                enabled = enabled,
                thumbColor = thumbColor,
            )
        },
        track = { trackState ->
            val range = trackState.trackRange
            val span = range.endInclusive - range.start
            val trackFraction = if (span > 0f) {
                ((trackState.value - range.start) / span).coerceIn(0f, 1f)
            } else 0f
            StyledSliderTrack(
                fraction = trackFraction,
                enabled = enabled,
                height = trackHeight,
                shape = trackShape,
                activeColor = activeColor,
                inactiveColor = inactiveColor,
            )
        },
    )
}

@Composable
private fun StyledSliderThumb(
    style: SliderStyle,
    enabled: Boolean,
    thumbColor: Color,
) {
    val alpha = if (enabled) 1f else 0.38f
    when (style) {
        SliderStyle.IOS -> Box(
            modifier = Modifier
                .alpha(alpha)
                .size(24.dp)
                .shadow(if (enabled) 2.dp else 0.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), CircleShape),
        )
        SliderStyle.HYPER_OS -> Box(
            modifier = Modifier
                .alpha(alpha)
                .size(20.dp)
                .shadow(if (enabled) 1.dp else 0.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
                .border(2.dp, thumbColor, CircleShape),
        )
        SliderStyle.MINIMAL -> Box(
            modifier = Modifier
                .alpha(alpha)
                .size(14.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
        SliderStyle.ENGINEERING -> Box(
            modifier = Modifier
                .alpha(alpha)
                .size(width = 6.dp, height = 18.dp)
                .clip(appSkinRoundedShape(2f))
                .background(thumbColor),
        )
        SliderStyle.CLASSIC, SliderStyle.EXPRESSIVE -> Box(
            modifier = Modifier
                .alpha(alpha)
                .size(18.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

@Composable
private fun StyledSliderTrack(
    fraction: Float,
    enabled: Boolean,
    height: Dp,
    shape: Shape,
    activeColor: Color,
    inactiveColor: Color,
) {
    Box(
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.38f)
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(inactiveColor),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(height)
                    .clip(shape)
                    .background(activeColor),
            )
        }
    }
}

@Composable
fun AppFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    elevation: FloatingActionButtonElevation? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val chrome = LocalComponentStyle.current.chrome
    val resolvedShape = shape ?: fabShapeForChrome(chrome)
    val resolvedContainer = containerColor ?: fabContainerColorForChrome(chrome)
    val resolvedContent = contentColor ?: fabContentColorForChrome(chrome, resolvedContainer)
    val resolvedElevation = elevation ?: fabElevationForChrome(chrome)
    val borderModifier = fabBorderModifierForChrome(chrome, resolvedShape)
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier.then(borderModifier),
        shape = resolvedShape,
        containerColor = resolvedContainer,
        contentColor = resolvedContent,
        elevation = resolvedElevation,
        interactionSource = interactionSource,
        content = content,
    )
}

@Composable
fun AppExtendedFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    elevation: FloatingActionButtonElevation? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val chrome = LocalComponentStyle.current.chrome
    val resolvedShape = shape ?: fabShapeForChrome(chrome, extended = true)
    val resolvedContainer = containerColor ?: fabContainerColorForChrome(chrome)
    val resolvedContent = contentColor ?: fabContentColorForChrome(chrome, resolvedContainer)
    val resolvedElevation = elevation ?: fabElevationForChrome(chrome)
    val borderModifier = fabBorderModifierForChrome(chrome, resolvedShape)
    ExtendedFloatingActionButton(
        onClick = onClick,
        modifier = modifier.then(borderModifier),
        shape = resolvedShape,
        containerColor = resolvedContainer,
        contentColor = resolvedContent,
        elevation = resolvedElevation,
        interactionSource = interactionSource,
        content = content,
    )
}

@Composable
fun AppExtendedFloatingActionButton(
    text: @Composable () -> Unit,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    shape: Shape? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    elevation: FloatingActionButtonElevation? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val chrome = LocalComponentStyle.current.chrome
    val resolvedShape = shape ?: fabShapeForChrome(chrome, extended = true)
    val resolvedContainer = containerColor ?: fabContainerColorForChrome(chrome)
    val resolvedContent = contentColor ?: fabContentColorForChrome(chrome, resolvedContainer)
    val resolvedElevation = elevation ?: fabElevationForChrome(chrome)
    val borderModifier = fabBorderModifierForChrome(chrome, resolvedShape)
    ExtendedFloatingActionButton(
        text = text,
        icon = icon,
        onClick = onClick,
        modifier = modifier.then(borderModifier),
        expanded = expanded,
        shape = resolvedShape,
        containerColor = resolvedContainer,
        contentColor = resolvedContent,
        elevation = resolvedElevation,
        interactionSource = interactionSource,
    )
}

@Composable
private fun fabShapeForChrome(chrome: ChromeStyle, extended: Boolean = false): Shape = when (chrome) {
    ChromeStyle.EXPRESSIVE -> if (extended) FloatingActionButtonDefaults.extendedFabShape else FloatingActionButtonDefaults.shape
    ChromeStyle.CLASSIC -> appSkinRoundedShape(16f)
    ChromeStyle.HYPER_OS -> SmoothCornerShape(18.dp)
    ChromeStyle.IOS -> CircleShape
    ChromeStyle.MINIMAL -> appSkinRoundedShape(12f)
    ChromeStyle.ENGINEERING -> appSkinRoundedShape(4f)
}

@Composable
private fun fabContainerColorForChrome(chrome: ChromeStyle): Color = when (chrome) {
    ChromeStyle.IOS -> MaterialTheme.colorScheme.primary
    ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> MaterialTheme.colorScheme.surface
    ChromeStyle.EXPRESSIVE, ChromeStyle.CLASSIC, ChromeStyle.HYPER_OS -> FloatingActionButtonDefaults.containerColor
}

@Composable
private fun fabContentColorForChrome(chrome: ChromeStyle, containerColor: Color): Color = when (chrome) {
    ChromeStyle.IOS -> MaterialTheme.colorScheme.onPrimary
    ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> MaterialTheme.colorScheme.onSurface
    ChromeStyle.EXPRESSIVE, ChromeStyle.CLASSIC, ChromeStyle.HYPER_OS -> contentColorFor(containerColor)
}

@Composable
private fun fabElevationForChrome(chrome: ChromeStyle): FloatingActionButtonElevation = when (chrome) {
    ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> FloatingActionButtonDefaults.elevation(
        defaultElevation = 0.dp,
        pressedElevation = 0.dp,
        focusedElevation = 0.dp,
        hoveredElevation = 0.dp,
    )
    ChromeStyle.IOS -> FloatingActionButtonDefaults.elevation(
        defaultElevation = 4.dp,
        pressedElevation = 2.dp,
    )
    ChromeStyle.EXPRESSIVE, ChromeStyle.CLASSIC, ChromeStyle.HYPER_OS -> FloatingActionButtonDefaults.elevation()
}

@Composable
private fun fabBorderModifierForChrome(chrome: ChromeStyle, shape: Shape): Modifier = when (chrome) {
    ChromeStyle.MINIMAL -> Modifier.border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shape)
    ChromeStyle.ENGINEERING -> Modifier.border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), shape)
    else -> Modifier
}
