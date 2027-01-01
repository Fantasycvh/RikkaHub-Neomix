@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.androidrik.rikkahub.ui.components.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.asr.ASRState
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.KeepScreenOn
import app.androidrik.rikkahub.ui.components.ui.ToggleSurface
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.isReduced
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowUp02
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.SlidersHorizontal
import me.rerere.hugeicons.stroke.Zap

/**
 * 会话配置盒入口按钮（Batch B2）：
 * 有活跃配置覆写时展开为紧凑可点状态胶囊；无覆写时退回纯滑块图标保持克制。
 */
@Composable
internal fun ChatConfigEntryButton(
    summary: ChatConfigSummary,
    showConfigDot: Boolean,
    onClick: () -> Unit,
) {
    val description = stringResource(R.string.chat_config_sheet_title)
    if (!summary.isEmpty) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 2.dp),
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = HugeIcons.SlidersHorizontal,
                    contentDescription = description,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = summary.format(),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 156.dp),
                )
            }
        }
        return
    }

    ToggleSurface(checked = false, onClick = onClick) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Icon(
                    imageVector = HugeIcons.SlidersHorizontal,
                    contentDescription = description,
                    modifier = Modifier.size(24.dp),
                )
                if (showConfigDot) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }
}

/**
 * 输入栏底部动作行（自 `ChatInput.kt` 抽出）：
 * 左侧可横滚能力/状态组 + 右侧加号、语音、插队发送与发送/停止主钮（统一 `40.dp` 触控热区）。
 */
@Composable
internal fun ChatInputActionRow(
    inputFadeItems: List<@Composable () -> Unit>,
    inputAlwaysItems: List<@Composable () -> Unit>,
    amplitudes: () -> List<Float>,
    iconFadeHidden: Boolean,
    asrState: ASRState,
    loading: Boolean,
    hasPendingInteraction: Boolean,
    canSend: Boolean,
    onMoreClick: () -> Unit,
    onAsrClick: () -> Unit,
    onInterruptSendClick: () -> Unit,
    onSendClick: () -> Unit,
    onLongSendClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            // 低频组（模型/搜索/思考强度）：pill 非输入态淡出时同步屏蔽点击与语义树
            val iconFadeAlpha = animateFloatAsState(
                targetValue = if (iconFadeHidden) 0f else 1f,
                animationSpec = tween(durationMillis = LocalMotionTokens.current.quickMs),
                label = "chat_input_icon_fade",
            )
            Row(
                modifier = Modifier
                    .graphicsLayer { alpha = iconFadeAlpha.value }
                    .then(
                        if (iconFadeHidden) {
                            Modifier
                                .pointerInput(Unit) { detectTapGestures { } }
                                .clearAndSetSemantics { }
                        } else {
                            Modifier
                        }
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                inputFadeItems.forEach { it() }
            }

            // 常驻组（配置盒胶囊/上下文圆环/记忆）
            inputAlwaysItems.forEach { it() }
        }

        ActionIconButton(onClick = onMoreClick) {
            Icon(
                imageVector = HugeIcons.Add01,
                contentDescription = stringResource(R.string.more_options),
            )
        }

        if (asrState.isAvailable || asrState.isRecording) {
            AsrButton(
                state = asrState,
                amplitudes = amplitudes,
                onClick = onAsrClick,
            )
        }

        ChatSendActionControls(
            asrRecording = asrState.isRecording,
            loading = loading,
            hasPendingInteraction = hasPendingInteraction,
            canSend = canSend,
            onInterruptSendClick = onInterruptSendClick,
            onSendClick = onSendClick,
            onLongSendClick = onLongSendClick,
        )
    }
}

/**
 * 输入栏右侧「插队/跳过提问 + 发送/入队/停止变形主钮」（标准模式与 `HUB_RING` 共用）。
 */
@Composable
internal fun ChatSendActionControls(
    asrRecording: Boolean,
    loading: Boolean,
    hasPendingInteraction: Boolean,
    canSend: Boolean,
    onInterruptSendClick: () -> Unit,
    onSendClick: () -> Unit,
    onLongSendClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        AnimatedVisibility(
            visible = (loading || hasPendingInteraction) && canSend && !asrRecording,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
        ) {
            ActionIconButton(onClick = onInterruptSendClick) {
                Icon(
                    imageVector = HugeIcons.Zap,
                    contentDescription = stringResource(
                        if (!loading && hasPendingInteraction) R.string.chat_skip_question_and_send
                        else R.string.chat_interrupt_and_send
                    ),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = !asrRecording,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .testTag("chat_send_button")
                    .clip(CircleShape)
                    .combinedClickable(
                        enabled = loading || canSend,
                        onClick = onSendClick,
                        onLongClick = onLongSendClick,
                    ),
            ) {
                val showStop = loading && !canSend
                val reduced = LocalMotionTokens.current.isReduced
                val morphProgress by animateFloatAsState(
                    targetValue = if (showStop) 1f else 0f,
                    animationSpec = if (reduced) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "send_stop_shape_morph",
                )
                val buttonShape = chatSendShape(morphProgress)
                val containerColor = when {
                    showStop -> MaterialTheme.colorScheme.errorContainer
                    !canSend -> MaterialTheme.colorScheme.surfaceContainerHigh
                    else -> MaterialTheme.colorScheme.primary
                }
                val contentColor = when {
                    showStop -> MaterialTheme.colorScheme.onErrorContainer
                    !canSend -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    else -> MaterialTheme.colorScheme.onPrimary
                }
                Surface(
                    modifier = Modifier.size(32.dp),
                    shape = buttonShape,
                    color = containerColor,
                    content = {},
                )
                // 录音中/生成中复用同一 KeepScreenOn，避免切换分支时清掉亮屏标记
                if (showStop || asrRecording) {
                    KeepScreenOn()
                }
                if (showStop) {
                    Icon(
                        imageVector = HugeIcons.Cancel01,
                        contentDescription = stringResource(R.string.stop),
                        tint = contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        imageVector = HugeIcons.ArrowUp02,
                        contentDescription = stringResource(R.string.send),
                        tint = contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionIconButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(40.dp),
        shape = CircleShape,
        tonalElevation = 0.dp,
        color = Color.Transparent,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
