package app.androidrik.rikkahub.ui.components.richtext

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.X
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import kotlin.math.abs

internal const val MIN_CODE_READER_FONT_SP = 8f
internal const val MAX_CODE_READER_FONT_SP = 32f
internal const val CODE_READER_STEP_SP = 1f

internal const val MIN_TABLE_READER_SCALE = 0.6f
internal const val MAX_TABLE_READER_SCALE = 2.2f
internal const val TABLE_READER_STEP = 0.15f

internal fun stepCodeReaderFontSizeSp(currentSp: Float, deltaSp: Float): Float {
    val base = if (currentSp.isFinite()) currentSp else 12f
    val delta = if (deltaSp.isFinite()) deltaSp else 0f
    return (base + delta).coerceIn(MIN_CODE_READER_FONT_SP, MAX_CODE_READER_FONT_SP)
}

internal fun stepTableReaderScale(currentScale: Float, delta: Float): Float {
    val base = if (currentScale.isFinite()) currentScale else 1f
    val step = if (delta.isFinite()) delta else 0f
    return (base + step).coerceIn(MIN_TABLE_READER_SCALE, MAX_TABLE_READER_SCALE)
}

internal fun applyPinchZoom(
    current: Float,
    zoomFactor: Float,
    minValue: Float,
    maxValue: Float,
): Float {
    if (!current.isFinite() || !zoomFactor.isFinite() || zoomFactor <= 0f) {
        return if (current.isFinite()) current.coerceIn(minValue, maxValue) else minValue
    }
    return (current * zoomFactor).coerceIn(minValue, maxValue)
}

internal fun toggleReaderOrientationOverride(
    currentOverride: Int?,
    isCurrentlyLandscape: Boolean,
): Int? = if (currentOverride == null) {
    if (isCurrentlyLandscape) {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    } else {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
} else {
    null
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
internal fun ReaderOrientationEffect(
    activity: Activity?,
    orientationOverride: Int?,
) {
    val originalOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    LaunchedEffect(activity, orientationOverride) {
        if (activity != null) {
            activity.requestedOrientation = orientationOverride ?: originalOrientation
        }
    }
    DisposableEffect(activity) {
        onDispose {
            if (activity != null) {
                activity.requestedOrientation = originalOrientation
            }
        }
    }
}

@Composable
internal fun rememberIsLandscape(): Boolean =
    LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

/**
 * Multi-touch pinch zoom that leaves single-finger drags untouched so inner scroll containers
 * and text selection continue working normally.
 */
@Composable
internal fun Modifier.pinchToZoom(onZoomFactor: (Float) -> Unit): Modifier {
    val currentOnZoomFactor by rememberUpdatedState(onZoomFactor)
    return this.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val event = awaitPointerEvent()
                val pressedCount = event.changes.count { it.pressed }
                if (pressedCount >= 2) {
                    val zoom = event.calculateZoom()
                    if (zoom.isFinite() && zoom > 0f && abs(zoom - 1f) > 0.001f) {
                        currentOnZoomFactor(zoom)
                        event.changes.forEach { it.consume() }
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

@Composable
internal fun FullscreenReaderTopBar(
    title: String,
    subtitle: String,
    zoomLabel: String,
    canZoomOut: Boolean,
    canZoomIn: Boolean,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onResetZoom: () -> Unit,
    showRotate: Boolean,
    onToggleOrientation: () -> Unit,
    onCopy: () -> Unit,
    onSave: (() -> Unit)?,
    onDismiss: () -> Unit,
    extraActions: @Composable RowScope.() -> Unit = {},
) {
    val currentOnResetZoom by rememberUpdatedState(onResetZoom)
    val resetZoomDesc = stringResource(R.string.reader_reset_zoom)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .statusBarsPadding()
            .displayCutoutPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = zoomLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(appSkinRoundedShape(4f))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                            .clickable { currentOnResetZoom() }
                            .semantics { contentDescription = resetZoomDesc }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ReaderIconAction(
                    icon = Lucide.ZoomOut,
                    contentDescription = stringResource(R.string.reader_zoom_out),
                    enabled = canZoomOut,
                    onClick = onZoomOut,
                )
                ReaderIconAction(
                    icon = Lucide.ZoomIn,
                    contentDescription = stringResource(R.string.reader_zoom_in),
                    enabled = canZoomIn,
                    onClick = onZoomIn,
                )
                extraActions()
                if (showRotate) {
                    ReaderIconAction(
                        icon = Lucide.RotateCw,
                        contentDescription = stringResource(R.string.reader_toggle_orientation),
                        onClick = onToggleOrientation,
                    )
                }
                ReaderIconAction(
                    icon = Lucide.Copy,
                    contentDescription = stringResource(R.string.code_block_copy),
                    onClick = onCopy,
                )
                if (onSave != null) {
                    ReaderIconAction(
                        icon = Lucide.Download,
                        contentDescription = stringResource(R.string.chat_page_save),
                        onClick = onSave,
                    )
                }
                ReaderIconAction(
                    icon = Lucide.X,
                    contentDescription = stringResource(R.string.close),
                    onClick = onDismiss,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
internal fun ReaderIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    tint: androidx.compose.ui.graphics.Color? = null,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(36.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: if (enabled) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
            },
            modifier = Modifier.size(18.dp),
        )
    }
}
