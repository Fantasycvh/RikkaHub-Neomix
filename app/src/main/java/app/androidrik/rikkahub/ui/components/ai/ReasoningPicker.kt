@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.androidrik.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.ReasoningPreset
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.ToggleSurface
import app.androidrik.rikkahub.ui.components.ui.icons.ReasoningHigh
import app.androidrik.rikkahub.ui.components.ui.icons.ReasoningLow
import app.androidrik.rikkahub.ui.components.ui.icons.ReasoningMedium
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.Idea
import me.rerere.hugeicons.stroke.Idea01
import kotlin.math.roundToInt

private val levels = ReasoningLevel.entries
private val levelCount = levels.size

// 档位越高形状越「激烈」：圆 → 四面曲奇 → … → 软爆裂，配合 PickerHero 的连续变形
private val levelShapes = levels.map { it.shape() }

/**
 * 思考档位滑块的共享状态。**连续位置 `slider.value` 是唯一数据源**：
 * 拇指、变形形状、旋转都直接读它，档位名/描述/颜色由它四舍五入派生。
 *
 * - 拖动：调用方把手指位置原样写进 `slider.value`，形状严格跟手，没有「等档位跳了再追」的迟滞。
 * - 非拖动的变化（松手回弹、点预设、别处切档）：一律走 [glideTo]，位置本身动画过去，
 *   于是拇指和形状天然同步。完整面板与会话配置盒薄版共用这一套，观感一致。
 */
@Stable
private class ReasoningSliderState(
    private val scope: CoroutineScope,
    initialIndex: Int,
) {
    val slider = SliderState(
        value = initialIndex.toFloat(),
        trackRange = 0f..(levelCount - 1).toFloat(),
        steps = levelCount - 2,
    )

    /** 当前吸附到的档位下标（拖动中按四舍五入预览） */
    val index: Int get() = slider.value.roundToInt().coerceIn(0, levelCount - 1)
    val level: ReasoningLevel get() = levels[index]

    private var glideJob: Job? = null
    private var glideTarget: Float? = null

    /** 位置滑动到目标档位；同一目标正在滑时不重启（否则弹簧丢速度，会顿一下） */
    fun glideTo(targetIndex: Int, animationSpec: AnimationSpec<Float>) {
        val target = targetIndex.coerceIn(0, levelCount - 1).toFloat()
        if (glideJob?.isActive == true && glideTarget == target) return
        glideJob?.cancel()
        glideTarget = target
        if (slider.value == target) return
        glideJob = scope.launch {
            animate(
                initialValue = slider.value,
                targetValue = target,
                animationSpec = animationSpec,
            ) { value, _ -> slider.value = value }
        }
    }

    /** 手指重新按下滑块时打断进行中的滑动，把控制权交还给拖动 */
    fun cancelGlide() {
        glideJob?.cancel()
        glideJob = null
        glideTarget = null
    }
}

@Composable
private fun rememberReasoningSliderState(level: ReasoningLevel): ReasoningSliderState {
    val scope = rememberCoroutineScope()
    val motionScheme = MaterialTheme.motionScheme
    val state = remember { ReasoningSliderState(scope, levels.indexOf(level).coerceAtLeast(0)) }
    // 外部改动（别处切档、预设绑定变化）→ 平滑滑过去，而不是瞬移。
    // key 必须是稳定的 motionScheme 而不是每次新建的 spec 对象：否则拖动时每帧重组都会
    // 重启这个 effect，把正在拖的滑块拽回原档。
    LaunchedEffect(level, motionScheme) {
        state.glideTo(levels.indexOf(level).coerceAtLeast(0), motionScheme.fastSpatialSpec())
    }
    return state
}

/**
 * 档位滑块：粗轨道 + 竖条拇指（像推杆）。拖动中位置原样跟手；松手回弹到最近档位。
 * [compact] 给嵌在设置行里的薄版用（轨道与拇指更矮）。
 */
@Composable
private fun ReasoningSlider(
    state: ReasoningSliderState,
    onCommit: (ReasoningLevel) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hapticFeedback = LocalHapticFeedback.current
    val glideSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val pressed by interactionSource.collectIsPressedAsState()
    val slider = state.slider
    val trackHeight = if (compact) 24.dp else 40.dp
    val thumbSize = if (compact) DpSize(4.dp, 36.dp) else DpSize(4.dp, 52.dp)

    // 只在手指按住时给触感：松手后的回弹、点预设的远距离滑动不连震
    LaunchedEffect(pressed) {
        if (!pressed) return@LaunchedEffect
        snapshotFlow { state.index }
            .drop(1)
            .collect { hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }

    Slider(
        state = slider,
        onValueChange = {
            state.cancelGlide()
            slider.value = it
        },
        onValueChangeFinished = {
            val snappedIndex = state.index
            state.glideTo(snappedIndex, glideSpec)
            onCommit(levels[snappedIndex])
        },
        modifier = modifier,
        interactionSource = interactionSource,
        thumb = {
            SliderDefaults.Thumb(
                interactionSource = interactionSource,
                isVertical = false,
                thumbSize = thumbSize,
            )
        },
        track = { trackState ->
            if (compact) {
                // 薄版轨道太矮，刻度点挤成一排杂点，直接不画；完整面板的粗轨道才留得下
                SliderDefaults.Track(
                    sliderState = trackState,
                    trackCornerSize = trackHeight / 2,
                    modifier = Modifier.height(trackHeight),
                    drawStopIndicator = null,
                )
            } else {
                SliderDefaults.Track(
                    sliderState = trackState,
                    trackCornerSize = trackHeight / 2,
                    modifier = Modifier.height(trackHeight),
                )
            }
        }
    )
}

@Composable
private fun heroContainerColor(level: ReasoningLevel): Color = when {
    // 关闭 = 中性；低中档 = 柔和容器色；高档以上 = 主色，强度一眼可辨
    !level.isEnabled -> MaterialTheme.colorScheme.surfaceContainerHighest
    level >= ReasoningLevel.HIGH -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.primaryContainer
}

@Composable
private fun heroContentColor(level: ReasoningLevel): Color = when {
    !level.isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
    level >= ReasoningLevel.HIGH -> MaterialTheme.colorScheme.onPrimary
    else -> MaterialTheme.colorScheme.onPrimaryContainer
}

@Composable
fun ReasoningButton(
    modifier: Modifier = Modifier,
    onlyIcon: Boolean = false,
    reasoningLevel: ReasoningLevel,
    onUpdateReasoningLevel: (ReasoningLevel) -> Unit,
    presets: List<ReasoningPreset> = emptyList(),
    selectedPresetId: String? = null,
    onSelectPreset: (ReasoningPreset?) -> Unit = {},
    overrideKeys: Set<String> = emptySet(),
) {
    var showPicker by remember { mutableStateOf(false) }
    val iconSpatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val iconEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    if (showPicker) {
        ReasoningPicker(
            reasoningLevel = reasoningLevel,
            onDismissRequest = { showPicker = false },
            onUpdateReasoningLevel = onUpdateReasoningLevel,
            presets = presets,
            selectedPresetId = selectedPresetId,
            onSelectPreset = onSelectPreset,
            overrideKeys = overrideKeys,
        )
    }

    ToggleSurface(
        checked = reasoningLevel.isEnabled,
        onClick = { showPicker = true },
        modifier = modifier,
    ) {
        Row(
            // 水平内边距 4dp：与相邻 picker 图标保持 ~8dp 视觉间距（历史 8dp 偏松）
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                // 输入栏按钮是切档后的第一反馈：图标跟着档位淡入缩放，而不是硬切
                AnimatedContent(
                    targetState = reasoningLevel,
                    transitionSpec = {
                        (fadeIn(iconEffectsSpec) + scaleIn(iconSpatialSpec, initialScale = 0.7f)) togetherWith
                            (fadeOut(iconEffectsSpec) + scaleOut(iconSpatialSpec, targetScale = 0.7f))
                    },
                ) { level ->
                    Icon(level.icon(), null)
                }
            }
            if (!onlyIcon) Text(presets.find { it.id == selectedPresetId }?.name
                ?: stringResource(R.string.setting_provider_page_reasoning))
        }
    }
}

@Composable
fun ReasoningPicker(
    reasoningLevel: ReasoningLevel,
    onDismissRequest: () -> Unit = {},
    onUpdateReasoningLevel: (ReasoningLevel) -> Unit,
    presets: List<ReasoningPreset> = emptyList(),
    selectedPresetId: String? = null,
    onSelectPreset: (ReasoningPreset?) -> Unit = {},
    /** 自定义请求体里会覆盖档位的键；非空时在面板顶部提示（不拦选择）。 */
    overrideKeys: Set<String> = emptySet(),
) {
    val currentIndex = levels.indexOf(reasoningLevel).coerceAtLeast(0)
    val state = rememberReasoningSliderState(reasoningLevel)
    // 拖动过程中就跟随滑块预览，松手后才真正提交
    val previewIndex = state.index
    val previewLevel = state.level
    // 头部「当前值」：绑着自定义预设、且滑块没被拖动时显示预设名，拖动/选档时显示档位名
    val selectedPreset = presets.find { it.id == selectedPresetId }
    val headerLabel = selectedPreset?.takeIf { previewIndex == currentIndex }?.name

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PickerValueHeader(
                title = stringResource(R.string.reasoning_picker_title),
                value = previewLevel,
                hint = stringResource(R.string.reasoning_picker_hint),
                label = { level -> headerLabel ?: level.label() },
            ) {
                // 位置直接取滑块的连续值：拖动时形状严格跟手，回弹时与拇指同一段动画
                PickerHero(
                    shapes = levelShapes,
                    position = state.slider.value,
                    icon = previewLevel.icon(),
                    containerColor = heroContainerColor(previewLevel),
                    contentColor = heroContentColor(previewLevel),
                )
            }

            // 自定义请求体覆盖提示：档位会被静默盖掉，必须显式告知（不拦选择）
            if (overrideKeys.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = HugeIcons.Alert02,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            text = stringResource(
                                R.string.reasoning_picker_custom_body_conflict,
                                overrideKeys.joinToString(" / "),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            ReasoningSlider(
                state = state,
                // 拖回原档不算切换：否则会顺手把自定义预设的绑定解掉
                onCommit = { level -> if (level != reasoningLevel) onUpdateReasoningLevel(level) },
                modifier = Modifier.fillMaxWidth(),
            )

            // 档位语义：拖动时跟着换，光看名字猜不出「高」到底意味着什么
            Crossfade(
                targetState = previewLevel,
                animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                modifier = Modifier.fillMaxWidth(),
            ) { level ->
                Text(
                    text = level.description(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (presets.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.setting_reasoning_custom_presets_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        presets.forEach { preset ->
                            FilterChip(
                                selected = selectedPresetId == preset.id,
                                onClick = { onSelectPreset(preset) },
                                label = {
                                    Text(
                                        text = preset.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.widthIn(max = 220.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 会话配置盒薄版：与完整面板同一套「变形形状 + 滑块」，补齐自定义预设与请求体冲突警示。
 * 盒里空间紧，不放档位长描述（仍在完整面板里）。
 */
@Composable
internal fun ReasoningInlinePicker(
    selectedLevel: ReasoningLevel,
    onSelect: (ReasoningLevel) -> Unit,
    presets: List<ReasoningPreset> = emptyList(),
    selectedPresetId: String? = null,
    onSelectPreset: (ReasoningPreset?) -> Unit = {},
    overrideKeys: Set<String> = emptySet(),
) {
    val currentIndex = levels.indexOf(selectedLevel).coerceAtLeast(0)
    val state = rememberReasoningSliderState(selectedLevel)
    val selectedPreset = presets.find { it.id == selectedPresetId }
    val headerLabel = selectedPreset?.takeIf { state.index == currentIndex }?.name

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (overrideKeys.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = HugeIcons.Alert02,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text = stringResource(
                            R.string.reasoning_picker_custom_body_conflict,
                            overrideKeys.joinToString(" / "),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PickerHero(
                shapes = levelShapes,
                position = state.slider.value,
                icon = state.level.icon(),
                containerColor = heroContainerColor(state.level),
                contentColor = heroContentColor(state.level),
                heroSize = 44.dp,
                iconSize = 24.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                PickerValueLabel(
                    value = state.level,
                    compact = true,
                    label = { level -> headerLabel ?: level.label() },
                )
                ReasoningSlider(
                    state = state,
                    onCommit = { level -> if (level != selectedLevel) onSelect(level) },
                    modifier = Modifier.fillMaxWidth(),
                    compact = true,
                )
            }
        }

        if (presets.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                presets.forEach { preset ->
                    FilterChip(
                        selected = selectedPresetId == preset.id,
                        onClick = { onSelectPreset(preset) },
                        label = {
                            Text(
                                text = preset.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.widthIn(max = 200.dp),
                    )
                }
            }
        }
    }
}

private fun ReasoningLevel.icon(): ImageVector = when (this) {
    ReasoningLevel.OFF -> HugeIcons.Idea
    ReasoningLevel.AUTO -> HugeIcons.Idea01
    ReasoningLevel.LOW -> ReasoningLow
    ReasoningLevel.MEDIUM -> ReasoningMedium
    ReasoningLevel.HIGH -> ReasoningHigh
    ReasoningLevel.XHIGH -> ReasoningHigh
    ReasoningLevel.MAX -> ReasoningHigh
}

private fun ReasoningLevel.shape(): RoundedPolygon = when (this) {
    ReasoningLevel.OFF -> MaterialShapes.Circle
    ReasoningLevel.AUTO -> MaterialShapes.Cookie4Sided
    ReasoningLevel.LOW -> MaterialShapes.Cookie6Sided
    ReasoningLevel.MEDIUM -> MaterialShapes.Cookie7Sided
    ReasoningLevel.HIGH -> MaterialShapes.Cookie9Sided
    ReasoningLevel.XHIGH -> MaterialShapes.Cookie12Sided
    ReasoningLevel.MAX -> MaterialShapes.SoftBurst
}

@Composable
internal fun ReasoningLevel.label(): String = when (this) {
    ReasoningLevel.OFF -> stringResource(R.string.reasoning_off)
    ReasoningLevel.AUTO -> stringResource(R.string.reasoning_auto)
    ReasoningLevel.LOW -> stringResource(R.string.reasoning_light)
    ReasoningLevel.MEDIUM -> stringResource(R.string.reasoning_medium)
    ReasoningLevel.HIGH -> stringResource(R.string.reasoning_heavy)
    ReasoningLevel.XHIGH -> stringResource(R.string.reasoning_xhigh)
    ReasoningLevel.MAX -> stringResource(R.string.reasoning_max)
}

@Composable
private fun ReasoningLevel.description(): String = when (this) {
    ReasoningLevel.OFF -> stringResource(R.string.reasoning_off_desc)
    ReasoningLevel.AUTO -> stringResource(R.string.reasoning_auto_desc)
    ReasoningLevel.LOW -> stringResource(R.string.reasoning_light_desc)
    ReasoningLevel.MEDIUM -> stringResource(R.string.reasoning_medium_desc)
    ReasoningLevel.HIGH -> stringResource(R.string.reasoning_heavy_desc)
    ReasoningLevel.XHIGH -> stringResource(R.string.reasoning_xhigh_desc)
    ReasoningLevel.MAX -> stringResource(R.string.reasoning_max_desc)
}

@Composable
@Preview(showBackground = true)
private fun ReasoningPickerPreview() {
    MaterialTheme {
        var level by remember { mutableStateOf(ReasoningLevel.AUTO) }
        ReasoningPicker(
            reasoningLevel = level,
            onUpdateReasoningLevel = { level = it }
        )
    }
}

@Composable
@Preview(showBackground = true)
private fun ReasoningInlinePickerPreview() {
    MaterialTheme {
        var level by remember { mutableStateOf(ReasoningLevel.HIGH) }
        ReasoningInlinePicker(selectedLevel = level, onSelect = { level = it })
    }
}
