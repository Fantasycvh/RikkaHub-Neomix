package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.SwitchStyle
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens

enum class SwitchSize {
    Small,
    Medium,
    Large
}

@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    size: SwitchSize = SwitchSize.Medium,
    enabled: Boolean = true,
    trackColor: Color = MaterialTheme.colorScheme.primary,
    trackColorUnchecked: Color = MaterialTheme.colorScheme.surfaceVariant,
    thumbColor: Color = MaterialTheme.colorScheme.onPrimary,
    thumbColorUnchecked: Color = MaterialTheme.colorScheme.outline
) {
    val motion = LocalMotionTokens.current
    val switchStyle = LocalComponentStyle.current.switch
    val dimensions = when (size) {
        SwitchSize.Small -> SwitchDimensions(
            trackWidth = 36.dp,
            trackHeight = 20.dp,
            thumbSize = 16.dp,
            thumbPadding = 2.dp
        )

        SwitchSize.Medium -> SwitchDimensions(
            trackWidth = 44.dp,
            trackHeight = 24.dp,
            thumbSize = 20.dp,
            thumbPadding = 2.dp
        )

        SwitchSize.Large -> SwitchDimensions(
            trackWidth = 52.dp,
            trackHeight = 28.dp,
            thumbSize = 24.dp,
            thumbPadding = 2.dp
        )
    }

    val thumbOffset by animateDpAsState(
        targetValue = if (checked) {
            dimensions.trackWidth - dimensions.thumbSize - dimensions.thumbPadding * 2
        } else {
            0.dp
        },
        animationSpec = tween(durationMillis = motion.quickMs),
        label = "thumbOffset"
    )

    val isCapsulePlatform = switchStyle == SwitchStyle.IOS || switchStyle == SwitchStyle.HYPER_OS
    val currentTrackColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        checked && switchStyle == SwitchStyle.MINIMAL -> MaterialTheme.colorScheme.onSurface
        checked -> trackColor
        switchStyle == SwitchStyle.MINIMAL -> MaterialTheme.colorScheme.surface
        isCapsulePlatform -> MaterialTheme.colorScheme.surfaceContainerHighest
        else -> trackColorUnchecked
    }

    val currentThumbColor = when {
        !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        checked && switchStyle == SwitchStyle.MINIMAL -> MaterialTheme.colorScheme.surface
        isCapsulePlatform -> Color.White
        checked -> thumbColor
        else -> thumbColorUnchecked
    }

    val trackShape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .size(width = dimensions.trackWidth, height = dimensions.trackHeight)
            .clip(trackShape)
            .background(currentTrackColor)
            .then(
                if (switchStyle == SwitchStyle.MINIMAL && !checked) {
                    Modifier.border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), trackShape)
                } else {
                    Modifier
                }
            )
            .clickable(
                enabled = enabled,
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) {
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .padding(dimensions.thumbPadding)
                .offset(x = thumbOffset)
                .size(dimensions.thumbSize)
                .shadow(
                    elevation = if (enabled && switchStyle != SwitchStyle.MINIMAL) 2.dp else 0.dp,
                    shape = CircleShape
                )
                .clip(CircleShape)
                .background(currentThumbColor)
        )
    }
}

private data class SwitchDimensions(
    val trackWidth: Dp,
    val trackHeight: Dp,
    val thumbSize: Dp,
    val thumbPadding: Dp
)

@Composable
@Preview(showBackground = true)
private fun SwitchPreview() {
    Column(
        modifier = Modifier.padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        var checkedSmall by remember { mutableStateOf(true) }
        var checkedMedium by remember { mutableStateOf(true) }
        var checkedLarge by remember { mutableStateOf(true) }
        var unchecked by remember { mutableStateOf(false) }

        Text("Small", style = MaterialTheme.typography.labelMedium)
        Switch(
            checked = checkedSmall,
            onCheckedChange = { checkedSmall = it },
            size = SwitchSize.Small
        )

        Text("Medium (Default)", style = MaterialTheme.typography.labelMedium)
        Switch(
            checked = checkedMedium,
            onCheckedChange = { checkedMedium = it },
            size = SwitchSize.Medium
        )

        Text("Large", style = MaterialTheme.typography.labelMedium)
        Switch(
            checked = checkedLarge,
            onCheckedChange = { checkedLarge = it },
            size = SwitchSize.Large
        )

        Text("Unchecked", style = MaterialTheme.typography.labelMedium)
        Switch(
            checked = unchecked,
            onCheckedChange = { unchecked = it },
            size = SwitchSize.Medium
        )

        Text("Disabled", style = MaterialTheme.typography.labelMedium)
        Switch(
            checked = true,
            onCheckedChange = {},
            size = SwitchSize.Medium,
            enabled = false
        )
    }
}
