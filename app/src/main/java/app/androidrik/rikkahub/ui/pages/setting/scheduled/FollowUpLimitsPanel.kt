package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.scheduled.FollowUpLimits
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Plus

@Composable
internal fun FollowUpLimitsPanel(limits: FollowUpLimits, update: ((FollowUpLimits) -> FollowUpLimits) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurface
    val shape = RoundedCornerShape(14.dp)
    val compact = LocalConfiguration.current.screenHeightDp <= 420
    val steps = remember { listOf(0, 5, 10, 15, 30, 45, 60, 90, 120, 180, 240, 360, 480, 720, 1440) }
    Column(
        Modifier.fillMaxWidth().background(ink.copy(.04f).compositeOver(colors.surface), shape)
            .border(1.dp, ink.copy(.10f), shape)
            .padding(if (compact) 13.dp else 16.dp, if (compact) 4.dp else 8.dp),
    ) {
        Text(
            stringResource(R.string.follow_up_limits_title),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
        )
        PauseRow(limits.paused, compact) { update { it.copy(paused = !it.paused) } }
        HorizontalDivider(color = ink.copy(.08f))
        LimitRow(
            stringResource(R.string.follow_up_limits_cooldown_label),
            if (limits.cooldownMinutes == 0) stringResource(R.string.follow_up_limits_unlimited)
            else stringResource(R.string.follow_up_limits_minutes, limits.cooldownMinutes),
            limits.cooldownMinutes > 0, limits.cooldownMinutes < steps.last(),
        ) { more ->
            update { current ->
                val minutes = if (more) steps.firstOrNull { it > current.cooldownMinutes }
                    else steps.lastOrNull { it < current.cooldownMinutes }
                current.copy(cooldownMinutes = minutes ?: current.cooldownMinutes)
            }
        }
        HorizontalDivider(color = ink.copy(.08f))
        LimitRow(
            stringResource(R.string.follow_up_limits_daily_max_label),
            stringResource(R.string.follow_up_limits_times, limits.dailyMax),
            limits.dailyMax > 1, limits.dailyMax < 50,
        ) { more ->
            update { it.copy(dailyMax = it.dailyMax + if (more) 1 else -1) }
        }
        Text(
            stringResource(R.string.follow_up_limits_note),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun LimitRow(label: String, value: String, less: Boolean, more: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        IconButton(onClick = { onChange(false) }, enabled = less) {
            Icon(Lucide.Minus, stringResource(R.string.follow_up_policy_decrease_label, label))
        }
        Text(value, style = MaterialTheme.typography.bodySmall)
        IconButton(onClick = { onChange(true) }, enabled = more) {
            Icon(Lucide.Plus, stringResource(R.string.follow_up_policy_increase_label, label))
        }
    }
}

@Composable
private fun PauseRow(checked: Boolean, compact: Boolean, toggle: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val ease = CubicBezierEasing(.25f, .1f, .25f, 1f)
    val scale by animateFloatAsState(if (pressed) .96f else 1f, tween(120, easing = ease))
    val track by animateColorAsState(
        if (checked) colors.primary else colors.onSurface.copy(.14f).compositeOver(colors.surface),
        tween(260, easing = ease),
    )
    val offset by animateFloatAsState(
        if (checked) (if (compact) 16f else 18f) else 0f,
        tween(300, easing = CubicBezierEasing(.34f, 1.56f, .64f, 1f)),
    )
    val state by animateColorAsState(if (checked) colors.onSurface else colors.onSurfaceVariant, tween(240))
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
            value = checked, role = Role.Switch, interactionSource = interactions, indication = null,
            onValueChange = { toggle() },
        ),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.follow_up_limits_pause_all),
            Modifier.weight(1f),
            fontSize = if (compact) 12.sp else 13.sp,
        )
        Text(
            stringResource(if (checked) R.string.follow_up_limits_state_on else R.string.follow_up_limits_state_off),
            Modifier.clearAndSetSemantics { },
            state,
            fontSize = if (compact) 10.sp else 11.sp,
        )
        Box(
            Modifier.scale(scale).border(2.dp, if (focused) colors.primary.copy(.45f) else Color.Transparent, CircleShape)
                .padding(5.dp).then(if (compact) Modifier.size(40.dp, 24.dp) else Modifier.size(44.dp, 26.dp))
                .background(track, CircleShape).padding(3.dp),
        ) {
            Box(Modifier.offset(x = offset.dp).size(if (compact) 18.dp else 20.dp)
                .shadow(3.dp, CircleShape).background(colors.surface, CircleShape))
        }
    }
}
