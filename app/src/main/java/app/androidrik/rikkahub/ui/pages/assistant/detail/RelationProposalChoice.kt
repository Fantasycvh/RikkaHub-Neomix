package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.ai.ProposalInput

@Composable
internal fun RelationProposalChoice(
    item: ProposalInput, checked: Boolean, enabled: Boolean, toggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val brand = colors.primary
    val fill by animateFloatAsState(if (checked) 1f else 0f,
        tween(220, easing = CubicBezierEasing(.2f, .8f, .25f, 1f)))
    val tick by animateFloatAsState(if (checked) 1f else 0f,
        tween(280, 40, CubicBezierEasing(.22f, 1f, .36f, 1f)))
    val scale = remember { Animatable(1f) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(checked) {
        scale.snapTo(1f)
        if (checked) scale.animateTo(1f, keyframes {
            durationMillis = 280
            1f at 0 using LinearOutSlowInEasing
            .84f at 93 using LinearOutSlowInEasing
            1.12f at 187 using LinearOutSlowInEasing
            1f at 280
        })
    }
    val label by animateColorAsState(if (checked || !enabled) colors.onSurfaceVariant else colors.onSurface, tween(200))
    val card = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("memory_proposal_pick_${item.id}")
            .background(lerp(colors.surface, colors.onSurface, .04f), card)
            .border(if (focused) 2.dp else 1.dp, if (focused) brand else colors.onSurface.copy(alpha = .10f), card)
            .onFocusChanged { focused = it.isFocused }
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { toggle() })
            .padding(horizontal = 15.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = RoundedCornerShape(6.dp)
        Canvas(Modifier.size(20.dp).scale(scale.value).clip(shape)
            .border(1.5.dp, if (checked) brand else colors.onSurface.copy(alpha = .26f), shape)) {
            val u = size.width / 20f
            drawRect(brand, size = Size(size.width * fill, size.height))
            if (tick > 0) drawPath(Path().apply {
                moveTo(4.6f * u, 10.2f * u)
                lineTo(8.1f * u, 13.7f * u)
                lineTo(15.4f * u, 6.1f * u)
            }, colors.surface, style = Stroke(2.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(18 * u, 18 * u), 18 * u * (1 - tick))))
        }
        Text(item.text, maxLines = 2, overflow = TextOverflow.Ellipsis, color = label,
            textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None)
    }
}
