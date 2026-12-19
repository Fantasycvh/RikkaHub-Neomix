package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.LoadingStyle
import app.androidrik.rikkahub.data.model.ProgressStyle
import app.androidrik.rikkahub.data.model.SwitchStyle
import app.androidrik.rikkahub.data.model.ToolbarStyle
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.isReduced
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Tick01

@Composable
fun AppCircularProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.circularColor,
    trackColor: Color? = null,
    strokeWidth: Dp? = null,
) {
    val style = LocalComponentStyle.current.progress
    val reduced = LocalMotionTokens.current.isReduced
    when {
        style == ProgressStyle.EXPRESSIVE && !reduced -> CircularWavyProgressIndicator(
            modifier = modifier,
            color = color,
            trackColor = trackColor ?: ProgressIndicatorDefaults.circularIndeterminateTrackColor,
        )
        style == ProgressStyle.ENGINEERING -> CircularProgressIndicator(
            modifier = modifier,
            color = color,
            strokeWidth = strokeWidth ?: 2.dp,
            strokeCap = StrokeCap.Butt,
            trackColor = trackColor ?: MaterialTheme.colorScheme.outlineVariant,
        )
        style == ProgressStyle.MINIMAL -> CircularProgressIndicator(
            modifier = modifier,
            color = color,
            strokeWidth = strokeWidth ?: 2.dp,
            trackColor = trackColor ?: color.copy(alpha = 0.16f),
        )
        else -> CircularProgressIndicator(
            modifier = modifier,
            color = color,
            strokeWidth = strokeWidth ?: ProgressIndicatorDefaults.CircularStrokeWidth,
            trackColor = trackColor ?: ProgressIndicatorDefaults.circularIndeterminateTrackColor,
        )
    }
}

@Composable
fun AppCircularProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.circularColor,
    trackColor: Color? = null,
    strokeWidth: Dp? = null,
) {
    val style = LocalComponentStyle.current.progress
    val reduced = LocalMotionTokens.current.isReduced
    when {
        style == ProgressStyle.EXPRESSIVE && !reduced -> CircularWavyProgressIndicator(
            progress = progress,
            modifier = modifier,
            color = color,
            trackColor = trackColor ?: ProgressIndicatorDefaults.circularDeterminateTrackColor,
        )
        style == ProgressStyle.ENGINEERING -> CircularProgressIndicator(
            progress = progress,
            modifier = modifier,
            color = color,
            strokeWidth = strokeWidth ?: 2.dp,
            strokeCap = StrokeCap.Butt,
            trackColor = trackColor ?: MaterialTheme.colorScheme.outlineVariant,
        )
        style == ProgressStyle.MINIMAL -> CircularProgressIndicator(
            progress = progress,
            modifier = modifier,
            color = color,
            strokeWidth = strokeWidth ?: 2.dp,
            trackColor = trackColor ?: color.copy(alpha = 0.16f),
        )
        else -> CircularProgressIndicator(
            progress = progress,
            modifier = modifier,
            color = color,
            strokeWidth = strokeWidth ?: ProgressIndicatorDefaults.CircularStrokeWidth,
            trackColor = trackColor ?: ProgressIndicatorDefaults.circularDeterminateTrackColor,
        )
    }
}

@Composable
fun AppLinearProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.linearColor,
    trackColor: Color? = null,
) {
    val style = LocalComponentStyle.current.progress
    val reduced = LocalMotionTokens.current.isReduced
    when {
        style == ProgressStyle.EXPRESSIVE && !reduced -> LinearWavyProgressIndicator(
            modifier = modifier,
            color = color,
            trackColor = trackColor ?: ProgressIndicatorDefaults.linearTrackColor,
        )
        style == ProgressStyle.ENGINEERING -> {
            val frameShape = appSkinRoundedShape(2f)
            Box(
                modifier = modifier
                    .clip(frameShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, frameShape),
            ) {
                LinearProgressIndicator(
                    modifier = Modifier.height(5.dp),
                    color = color,
                    trackColor = trackColor ?: MaterialTheme.colorScheme.surfaceContainerLow,
                    strokeCap = StrokeCap.Butt,
                    gapSize = 0.dp,
                )
            }
        }
        style == ProgressStyle.MINIMAL -> LinearProgressIndicator(
            modifier = modifier.height(2.dp),
            color = color,
            trackColor = trackColor ?: color.copy(alpha = 0.16f),
            gapSize = 0.dp,
        )
        else -> LinearProgressIndicator(
            modifier = modifier,
            color = color,
            trackColor = trackColor ?: ProgressIndicatorDefaults.linearTrackColor,
        )
    }
}

@Composable
fun AppLinearProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = ProgressIndicatorDefaults.linearColor,
    trackColor: Color? = null,
) {
    val style = LocalComponentStyle.current.progress
    val reduced = LocalMotionTokens.current.isReduced
    when {
        style == ProgressStyle.EXPRESSIVE && !reduced -> LinearWavyProgressIndicator(
            progress = progress,
            modifier = modifier,
            color = color,
            trackColor = trackColor ?: ProgressIndicatorDefaults.linearTrackColor,
        )
        style == ProgressStyle.ENGINEERING -> {
            val frameShape = appSkinRoundedShape(2f)
            Box(
                modifier = modifier
                    .clip(frameShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, frameShape),
            ) {
                LinearProgressIndicator(
                    progress = progress,
                    modifier = Modifier.height(5.dp),
                    color = color,
                    trackColor = trackColor ?: MaterialTheme.colorScheme.surfaceContainerLow,
                    strokeCap = StrokeCap.Butt,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
        style == ProgressStyle.MINIMAL -> LinearProgressIndicator(
            progress = progress,
            modifier = modifier.height(2.dp),
            color = color,
            trackColor = trackColor ?: color.copy(alpha = 0.16f),
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        else -> LinearProgressIndicator(
            progress = progress,
            modifier = modifier,
            color = color,
            trackColor = trackColor ?: ProgressIndicatorDefaults.linearTrackColor,
        )
    }
}

@Composable
fun AppLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = LoadingIndicatorDefaults.indicatorColor,
) {
    val style = LocalComponentStyle.current.loading
    val reduced = LocalMotionTokens.current.isReduced
    when {
        style == LoadingStyle.EXPRESSIVE && !reduced -> LoadingIndicator(
            modifier = modifier,
            color = color,
        )
        style == LoadingStyle.MINIMAL -> BoxWithConstraints(
            modifier = modifier.size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            val minSide = minOf(maxWidth, maxHeight)
            val stroke = (minSide * 0.08f).coerceIn(1.25.dp, 2.dp)
            CircularProgressIndicator(
                modifier = Modifier.fillMaxSize(0.75f),
                color = color,
                strokeWidth = stroke,
                trackColor = color.copy(alpha = 0.14f),
            )
        }
        else -> BoxWithConstraints(
            modifier = modifier.size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            val minSide = minOf(maxWidth, maxHeight)
            val stroke = (minSide * 0.10f).coerceIn(1.75.dp, 3.dp)
            CircularProgressIndicator(
                modifier = Modifier.fillMaxSize(0.75f),
                color = color,
                strokeWidth = stroke,
            )
        }
    }
}

@Composable
fun AppContainedLoadingIndicator(
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    indicatorColor: Color? = null,
) {
    val style = LocalComponentStyle.current.loading
    val reduced = LocalMotionTokens.current.isReduced
    val resolvedContainer = containerColor ?: LoadingIndicatorDefaults.containedContainerColor
    val resolvedIndicator = indicatorColor ?: LoadingIndicatorDefaults.containedIndicatorColor
    when {
        style == LoadingStyle.EXPRESSIVE && !reduced -> ContainedLoadingIndicator(
            modifier = modifier,
            containerColor = resolvedContainer,
            indicatorColor = resolvedIndicator,
        )
        style == LoadingStyle.MINIMAL -> {
            val minimalIndicator = indicatorColor ?: MaterialTheme.colorScheme.primary
            Surface(
                modifier = modifier.size(LoadingIndicatorDefaults.ContainerWidth),
                shape = CircleShape,
                color = containerColor ?: Color.Transparent,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                BoxWithConstraints(contentAlignment = Alignment.Center) {
                    val minSide = minOf(maxWidth, maxHeight)
                    val stroke = (minSide * 0.065f).coerceIn(1.25.dp, 2.dp)
                    CircularProgressIndicator(
                        modifier = Modifier.fillMaxSize(0.58f),
                        color = minimalIndicator,
                        strokeWidth = stroke,
                        trackColor = minimalIndicator.copy(alpha = 0.14f),
                    )
                }
            }
        }
        else -> Surface(
            modifier = modifier.size(LoadingIndicatorDefaults.ContainerWidth),
            shape = CircleShape,
            color = resolvedContainer,
        ) {
            BoxWithConstraints(contentAlignment = Alignment.Center) {
                val minSide = minOf(maxWidth, maxHeight)
                val stroke = (minSide * 0.08f).coerceIn(1.5.dp, 2.75.dp)
                CircularProgressIndicator(
                    modifier = Modifier.fillMaxSize(0.58f),
                    color = resolvedIndicator,
                    strokeWidth = stroke,
                )
            }
        }
    }
}

@Composable
fun AppFloatingToolbar(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable RowScope.() -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val motion = LocalMotionTokens.current
    when (LocalComponentStyle.current.toolbar) {
        ToolbarStyle.EXPRESSIVE -> HorizontalFloatingToolbar(
            expanded = expanded,
            modifier = modifier,
            leadingContent = leadingContent,
            trailingContent = trailingContent,
            content = content,
        )
        ToolbarStyle.CLASSIC -> Surface(
            modifier = modifier,
            shape = appSkinRoundedShape(16f),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp,
            shadowElevation = 3.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        ) {
            ToolbarRowContent(
                expanded = expanded,
                durationMs = motion.quickMs,
                leadingContent = leadingContent,
                trailingContent = trailingContent,
                content = content,
            )
        }
        ToolbarStyle.MINIMAL -> Surface(
            modifier = modifier,
            shape = appSkinRoundedShape(12f),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            ToolbarRowContent(
                expanded = expanded,
                durationMs = motion.pressMs,
                leadingContent = leadingContent,
                trailingContent = trailingContent,
                content = content,
            )
        }
    }
}

@Composable
private fun ToolbarRowContent(
    expanded: Boolean,
    durationMs: Int,
    leadingContent: (@Composable RowScope.() -> Unit)?,
    trailingContent: (@Composable RowScope.() -> Unit)?,
    content: @Composable RowScope.() -> Unit,
) {
    val enter = fadeIn(tween(durationMs)) + expandHorizontally(tween(durationMs))
    val exit = fadeOut(tween(durationMs)) + shrinkHorizontally(tween(durationMs))
    Row(
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingContent != null) {
            AnimatedVisibility(visible = expanded, enter = enter, exit = exit) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = leadingContent,
                )
            }
        }
        content()
        if (trailingContent != null) {
            AnimatedVisibility(visible = expanded, enter = enter, exit = exit) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = trailingContent,
                )
            }
        }
    }
}

@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: SwitchColors? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val style = LocalComponentStyle.current.switch
    if ((style == SwitchStyle.IOS || style == SwitchStyle.HYPER_OS) && thumbContent == null && colors == null) {
        CapsuleStyleSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
            isIos = style == SwitchStyle.IOS,
            interactionSource = interactionSource,
        )
        return
    }
    val resolvedThumbContent: (@Composable () -> Unit)? = when {
        thumbContent != null -> thumbContent
        style == SwitchStyle.EXPRESSIVE && checked -> {
            {
                Icon(
                    imageVector = HugeIcons.Tick01,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                )
            }
        }
        else -> null
    }
    val resolvedColors = colors ?: when (style) {
        SwitchStyle.MINIMAL -> SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.surface,
            checkedTrackColor = MaterialTheme.colorScheme.onSurface,
            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
            uncheckedTrackColor = MaterialTheme.colorScheme.surface,
            uncheckedBorderColor = MaterialTheme.colorScheme.outline,
        )
        SwitchStyle.CLASSIC, SwitchStyle.EXPRESSIVE, SwitchStyle.HYPER_OS, SwitchStyle.IOS -> SwitchDefaults.colors()
    }
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        thumbContent = resolvedThumbContent,
        enabled = enabled,
        colors = resolvedColors,
        interactionSource = interactionSource,
    )
}

@Composable
private fun CapsuleStyleSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier,
    enabled: Boolean,
    isIos: Boolean,
    interactionSource: MutableInteractionSource?,
) {
    val motion = LocalMotionTokens.current
    val trackWidth = if (isIos) 51.dp else 48.dp
    val trackHeight = if (isIos) 31.dp else 28.dp
    val thumbSize = if (isIos) 27.dp else 22.dp
    val thumbInset = if (isIos) 2.dp else 3.dp
    val thumbShadow = if (isIos) 2.dp else 1.dp
    val trackColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.surfaceContainerHighest,
        animationSpec = tween(durationMillis = motion.quickMs),
        label = "capsule_switch_track",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) trackWidth - thumbSize - thumbInset * 2 else 0.dp,
        animationSpec = tween(durationMillis = motion.quickMs),
        label = "capsule_switch_thumb",
    )
    val resolvedInteraction = interactionSource ?: remember { MutableInteractionSource() }
    val toggleModifier = if (onCheckedChange != null) {
        Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            interactionSource = resolvedInteraction,
            indication = null,
            onValueChange = onCheckedChange,
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.38f)
            .then(toggleModifier)
            .minimumInteractiveComponentSize()
            .size(width = trackWidth, height = trackHeight)
            .clip(CircleShape)
            .background(trackColor),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(thumbInset)
                .offset(x = thumbOffset)
                .size(thumbSize)
                .shadow(elevation = if (enabled) thumbShadow else 0.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}
