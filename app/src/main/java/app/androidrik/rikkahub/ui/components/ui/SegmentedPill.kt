package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.shapeForRadius

/** Inline single-choice control with selected semantics and 48dp minimum touch targets. */
@Composable
fun <T> SegmentedPill(
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    optionToString: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (options.isEmpty()) return

    // 同心圆角（设计稿 D1-2）：外层取皮肤按钮半径（缺省 24dp），内层比外层小一个 2dp 内边距，
    // 保证选中块与外框曲率同心，不再出现「外圆内方」的错位
    val shapes = LocalAppSkin.current.skin.shapes
    val outerRadius = shapes.buttonDp ?: shapes.scaledCornerRadius(24f)
    val gap = 2
    val outerShape = shapes.shapeForRadius(outerRadius)
    val innerShape = shapes.shapeForRadius((outerRadius - gap).coerceAtLeast(0f))
    val motion = LocalMotionTokens.current

    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.38f)
            .selectableGroup()
            .clip(outerShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(gap.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val isSelected = option == selectedOption
            val container by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHighest,
                animationSpec = tween(durationMillis = motion.quickMs),
                label = "segmented_pill_container",
            )
            val contentColor by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(durationMillis = motion.quickMs),
                label = "segmented_pill_content",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(innerShape)
                    .background(container)
                    .selectable(
                        selected = isSelected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { if (!isSelected) onOptionSelected(option) },
                    )
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = optionToString(option),
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
