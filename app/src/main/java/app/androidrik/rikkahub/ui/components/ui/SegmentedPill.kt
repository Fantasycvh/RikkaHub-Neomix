package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.model.SegmentedStyle
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import app.androidrik.rikkahub.ui.theme.isReduced
import app.androidrik.rikkahub.ui.theme.shapeForRadius

/** Inline single-choice control with selected semantics and 48dp minimum touch targets. */
@Composable
fun <T> SegmentedPill(
    options: List<T>,
    selectedOption: T?,
    onOptionSelected: (T) -> Unit,
    optionToString: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    optionModifier: (T) -> Modifier = { Modifier },
) {
    if (options.isEmpty()) return

    val shapes = LocalAppSkin.current.skin.shapes
    val segmentedStyle = LocalComponentStyle.current.segmented
    val motion = LocalMotionTokens.current

    when (segmentedStyle) {
        SegmentedStyle.EXPRESSIVE -> {
            // 同心圆角（设计稿 D1-2）：选中块趋近全胶囊、未选中块收紧内角，按空间弹簧切换
            val outerRadius = shapes.buttonDp ?: shapes.scaledCornerRadius(24f)
            val gap = 2
            val outerShape = shapes.shapeForRadius(outerRadius)
            val innerFullRadius = (outerRadius - gap).coerceAtLeast(0f)
            val innerRestRadius = shapes.scaledCornerRadius(8f).coerceAtMost(innerFullRadius)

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
                    val cornerDp by animateDpAsState(
                        targetValue = if (isSelected) innerFullRadius.dp else innerRestRadius.dp,
                        animationSpec = if (motion.isReduced) tween(0) else MaterialTheme.motionScheme.fastSpatialSpec(),
                        label = "segmented_pill_corner",
                    )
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
                        modifier = optionModifier(option)
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(shapes.shapeForRadius(cornerDp.value))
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
                            style = MaterialTheme.typography.labelMediumEmphasized,
                            color = contentColor,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        SegmentedStyle.CLASSIC -> {
            // Material You 经典分段按钮：细描边外框 + 吨位容器填充 + 段落分割线
            val outerRadius = shapes.buttonDp ?: shapes.scaledCornerRadius(24f)
            val outerShape = shapes.shapeForRadius(outerRadius)

            Row(
                modifier = modifier
                    .alpha(if (enabled) 1f else 0.38f)
                    .selectableGroup()
                    .clip(outerShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, outerShape),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEachIndexed { index, option ->
                    val isSelected = option == selectedOption
                    val nextSelected = index + 1 < options.size && options[index + 1] == selectedOption
                    val container by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                        else Color.Transparent,
                        animationSpec = tween(durationMillis = motion.quickMs),
                        label = "segmented_classic_container",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurface,
                        animationSpec = tween(durationMillis = motion.quickMs),
                        label = "segmented_classic_content",
                    )
                    Box(
                        modifier = optionModifier(option)
                            .weight(1f)
                            .heightIn(min = 48.dp)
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
                    if (index != options.lastIndex) {
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(if (!isSelected && !nextSelected) 24.dp else 0.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                    }
                }
            }
        }

        SegmentedStyle.HYPER_OS -> {
            val outerShape = SmoothCornerShape(16.dp)
            val thumbShape = SmoothCornerShape(13.dp)
            Row(
                modifier = modifier
                    .alpha(if (enabled) 1f else 0.38f)
                    .selectableGroup()
                    .clip(outerShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEach { option ->
                    val isSelected = option == selectedOption
                    val container by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.surfaceContainerLowest
                        else Color.Transparent,
                        animationSpec = tween(durationMillis = motion.quickMs),
                        label = "segmented_hyperos_container",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(durationMillis = motion.quickMs),
                        label = "segmented_hyperos_content",
                    )
                    Box(
                        modifier = optionModifier(option)
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .then(if (isSelected) Modifier.shadow(1.dp, thumbShape) else Modifier)
                            .clip(thumbShape)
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
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = contentColor,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        SegmentedStyle.IOS -> {
            val outerShape = SmoothCornerShape(10.dp)
            val thumbShape = SmoothCornerShape(8.dp)
            Row(
                modifier = modifier
                    .alpha(if (enabled) 1f else 0.38f)
                    .selectableGroup()
                    .clip(outerShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEachIndexed { index, option ->
                    val isSelected = option == selectedOption
                    val nextSelected = index + 1 < options.size && options[index + 1] == selectedOption
                    val container by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.surface
                        else Color.Transparent,
                        animationSpec = tween(durationMillis = motion.quickMs),
                        label = "segmented_ios_container",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(durationMillis = motion.quickMs),
                        label = "segmented_ios_content",
                    )
                    Box(
                        modifier = optionModifier(option)
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .then(
                                if (isSelected) {
                                    Modifier
                                        .shadow(1.5.dp, thumbShape)
                                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), thumbShape)
                                } else {
                                    Modifier
                                }
                            )
                            .clip(thumbShape)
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
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = contentColor,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (index != options.lastIndex) {
                        Box(
                            modifier = Modifier
                                .width(0.5.dp)
                                .height(if (!isSelected && !nextSelected) 16.dp else 0.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                    }
                }
            }
        }

        SegmentedStyle.ENGINEERING -> {
            val outerShape = shapes.shapeForRadius(4f)
            Row(
                modifier = modifier
                    .alpha(if (enabled) 1f else 0.38f)
                    .selectableGroup()
                    .clip(outerShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, outerShape),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEachIndexed { index, option ->
                    val isSelected = option == selectedOption
                    val container by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else Color.Transparent,
                        animationSpec = tween(durationMillis = motion.pressMs),
                        label = "segmented_engineering_container",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.surface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(durationMillis = motion.pressMs),
                        label = "segmented_engineering_content",
                    )
                    Box(
                        modifier = optionModifier(option)
                            .weight(1f)
                            .heightIn(min = 48.dp)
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
                    if (index != options.lastIndex) {
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(48.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                    }
                }
            }
        }

        SegmentedStyle.MINIMAL -> {
            // 极简线框分段：明暗反差突出选中态
            val outerRadius = shapes.buttonDp ?: shapes.smallDp
            val gap = 2
            val outerShape = shapes.shapeForRadius(outerRadius)
            val innerShape = shapes.shapeForRadius((outerRadius - gap).coerceAtLeast(0f))

            Row(
                modifier = modifier
                    .alpha(if (enabled) 1f else 0.38f)
                    .selectableGroup()
                    .clip(outerShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, outerShape)
                    .padding(gap.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                options.forEach { option ->
                    val isSelected = option == selectedOption
                    val container by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        animationSpec = tween(durationMillis = motion.pressMs),
                        label = "segmented_minimal_container",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.surface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(durationMillis = motion.pressMs),
                        label = "segmented_minimal_content",
                    )
                    Box(
                        modifier = optionModifier(option)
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
    }
}
