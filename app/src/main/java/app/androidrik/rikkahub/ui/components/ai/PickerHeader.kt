@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.androidrik.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlin.math.floor

/**
 * 选择器 sheet 的紧凑头部：左侧依次是小标题（可省略）、当前值和说明，右侧放随选项变形的形状。
 *
 * 与上游 `2b0d882d5a` 的版本同构；fork 差异只在于「当前值」多支持一层 null 兜底标签，
 * 调用方（如思考档位）选中自定义预设时可以把预设名当作值展示。
 */
@Composable
internal fun <T : Comparable<T>> PickerValueHeader(
    title: String?,
    value: T,
    hint: String?,
    modifier: Modifier = Modifier,
    label: @Composable (T) -> String,
    hero: @Composable () -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PickerValueLabel(value = value, label = label)
            if (hint != null) {
                Text(
                    text = hint,
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        hero()
    }
}

/**
 * 形状随 [position] 连续变形：相邻形状之间用 [Morph] 插值，整体随位置轻微旋转，
 * 让「档位越高、形状越激烈」在视觉上连成一条曲线，而不是七个图标跳变。
 *
 * [position] 是**连续值**（0..shapes.lastIndex，可带小数），组件内部不再自己做动画——
 * 拖动时调用方直接传滑块的实时位置，形状就严格跟手；松手回弹、外部切档这些
 * 「非拖动」的变化，由调用方把位置本身动画过去（见 ReasoningSliderState.glideTo）。
 * 这样拇指、形状、旋转永远读同一个值，不会出现拇指先到、形状慢慢追的错位。
 */
@Composable
internal fun PickerHero(
    shapes: List<RoundedPolygon>,
    position: Float,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    heroSize: Dp = 72.dp,
    iconSize: Dp = 32.dp,
) {
    val morphs = remember(shapes) { shapes.zipWithNext { from, to -> Morph(from, to) } }
    val path = remember { Path() }
    val animatedContainerColor by animateColorAsState(
        targetValue = containerColor,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    )
    val animatedContentColor by animateColorAsState(
        targetValue = contentColor,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    )
    val iconSpatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val iconEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    Box(
        modifier = modifier
            .size(heroSize)
            .drawBehind {
                if (morphs.isEmpty()) return@drawBehind
                // 回弹会过冲，position 可能略微越界
                val segment = floor(position).toInt().coerceIn(0, morphs.lastIndex)
                morphs[segment].toPath(
                    progress = (position - segment).coerceIn(0f, 1f),
                    path = path,
                )
                withTransform({
                    rotate(position * 30f)
                    // MaterialShapes 是归一化到 1x1 的
                    scale(this.size.width, this.size.height, pivot = Offset.Zero)
                }) {
                    drawPath(path, animatedContainerColor)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = icon,
            transitionSpec = {
                (fadeIn(iconEffectsSpec) + scaleIn(iconSpatialSpec, initialScale = 0.6f)) togetherWith
                    (fadeOut(iconEffectsSpec) + scaleOut(iconSpatialSpec, targetScale = 0.6f))
            },
        ) { target ->
            Icon(
                imageVector = target,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = animatedContentColor,
            )
        }
    }
}

// 当前选项的名称，切换时上下滚动；[compact] 给嵌在设置行里的薄版用（单行、小字）
@Composable
internal fun <T : Comparable<T>> PickerValueLabel(
    value: T,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    label: @Composable (T) -> String,
) {
    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedContent(
        targetState = value,
        modifier = modifier,
        transitionSpec = {
            // 值变大时向上滚动，变小时向下滚动
            val direction = if (targetState > initialState) 1 else -1
            (slideInVertically(spatialSpec) { it * direction / 2 } + fadeIn(effectsSpec)) togetherWith
                (slideOutVertically(spatialSpec) { -it * direction / 2 } + fadeOut(effectsSpec)) using
                SizeTransform(clip = false)
        },
    ) {
        Text(
            text = label(it),
            // 个别语言的选项名很长，放不下时自动缩小字号
            autoSize = if (compact) {
                TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = 16.sp)
            } else {
                TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 24.sp)
            },
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            style = if (compact) {
                MaterialTheme.typography.titleMedium
            } else {
                MaterialTheme.typography.headlineSmallEmphasized.copy(
                    fontWeight = FontWeight.Black,
                    lineHeight = 1.2.em,
                    lineBreak = LineBreak.Heading,
                )
            },
        )
    }
}
