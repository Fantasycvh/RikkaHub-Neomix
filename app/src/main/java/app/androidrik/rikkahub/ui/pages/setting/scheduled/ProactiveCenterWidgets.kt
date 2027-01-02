package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.animation.core.*
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.Navigator
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.Lucide

@Composable
internal fun ProactiveCenterBell(
    nav: Navigator = LocalNavController.current,
    count: Int = rememberCenterState()?.getOrNull()?.unread?.size ?: 0,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(9.dp)
    val bellA11y = if (count > 0) {
        stringResource(R.string.proactive_center_bell_unread_a11y, count)
    } else {
        stringResource(R.string.proactive_center_title)
    }
    // Keep the counter outside the circular clip of Material IconButton.
    Box(
        modifier = Modifier.size(48.dp).testTag("proactive_bell")
            .clickable(role = Role.Button) { nav.navigate(Screen.ProactiveCenter) }
            .semantics {
                contentDescription = bellA11y
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(32.dp).background(colors.surface, shape).border(1.dp, colors.outlineVariant, shape)) {
            Icon(Lucide.Bell, null, Modifier.size(17.dp).align(Alignment.Center), colors.onSurfaceVariant)
            if (count > 0) {
                val pulse = remember { Animatable(1f) }
                LaunchedEffect(count) {
                    pulse.snapTo(1f)
                    pulse.animateTo(1f, keyframes {
                        durationMillis = 260
                        1.18f at 105 using LinearOutSlowInEasing
                    })
                }
                Box(
                    Modifier.align(Alignment.TopEnd).offset(5.dp, (-5).dp).scale(pulse.value)
                        .background(colors.error, CircleShape).border(2.dp, colors.surface, CircleShape)
                        .padding(2.dp).defaultMinSize(17.dp, 17.dp).padding(horizontal = 4.dp)
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (count > 99) "99+" else "$count", color = colors.onError, fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold, lineHeight = 10.5.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun CenterEmpty(filter: String?, onAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val easing = CubicBezierEasing(.2f, .8f, .25f, 1f)
    AnimatedContent(
        targetState = filter,
        modifier = Modifier.fillMaxWidth().padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite },
        transitionSpec = {
            val enter = fadeIn(tween(220, 110, easing)) + slideInVertically(tween(220, 110, easing)) {
                with(density) { 6.dp.roundToPx() }
            }
            val exit = fadeOut(tween(110)) + slideOutVertically(tween(110)) { with(density) { -5.dp.roundToPx() } }
            enter togetherWith exit
        },
    ) { label ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(52.dp).background(colors.primary.copy(.13f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(24.dp)) {
                    val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    fun point(x: Float, y: Float) = Offset(x.dp.toPx(), y.dp.toPx())
                    if (label == null) {
                        val cube = Path().apply {
                            moveTo(4.dp.toPx(), 8.5.dp.toPx())
                            lineTo(12.dp.toPx(), 4.dp.toPx())
                            lineTo(20.dp.toPx(), 8.5.dp.toPx())
                            lineTo(20.dp.toPx(), 15.5.dp.toPx())
                            lineTo(12.dp.toPx(), 20.dp.toPx())
                            lineTo(4.dp.toPx(), 15.5.dp.toPx())
                            close()
                            moveTo(4.dp.toPx(), 8.5.dp.toPx())
                            lineTo(12.dp.toPx(), 13.dp.toPx())
                            lineTo(20.dp.toPx(), 8.5.dp.toPx())
                            moveTo(12.dp.toPx(), 13.dp.toPx())
                            lineTo(12.dp.toPx(), 20.dp.toPx())
                        }
                        drawPath(cube, colors.primary, style = stroke)
                    } else {
                        drawCircle(colors.primary, 5.5.dp.toPx(), point(10.5f, 10.5f), style = stroke)
                        drawLine(colors.primary, point(15f, 15f), point(19.6f, 19.6f), stroke.width, stroke.cap)
                    }
                }
            }
            Spacer(Modifier.height(13.dp))
            Text(
                stringResource(
                    if (label == null) R.string.proactive_center_empty_title
                    else R.string.proactive_center_empty_filtered_title,
                ),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                if (label == null) {
                    stringResource(R.string.proactive_center_empty_desc)
                } else {
                    stringResource(R.string.proactive_center_empty_filtered_desc, label)
                },
                Modifier.widthIn(max = 270.dp), color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center, fontSize = 11.5.sp, lineHeight = 19.sp,
            )
            Spacer(Modifier.height(15.dp))
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) .95f else 1f, tween(100))
            val brush = Brush.linearGradient(listOf(lerp(Color.White, colors.primary, .82f), colors.primary))
            Button(
                onClick = onAction, modifier = Modifier.scale(scale), interactionSource = interaction,
                shape = RoundedCornerShape(9.dp), contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent, contentColor = colors.onPrimary,
                ),
            ) {
                Text(
                    stringResource(
                        if (label == null) R.string.proactive_center_back_to_chat
                        else R.string.proactive_center_clear_filter,
                    ),
                    Modifier.background(brush).padding(horizontal = 18.dp, vertical = 8.dp),
                    fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
