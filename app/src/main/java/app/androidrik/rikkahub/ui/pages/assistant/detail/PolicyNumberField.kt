package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The editor owns raw input, including intermediate empty values; never mirror a Room emission. */
internal class PolicyNumber(initial: Int, val range: IntRange) {
    val input = TextFieldState(initial.toString())
    val parsed: Int? get() = input.text.trim().toString().toIntOrNull()?.takeIf { it in range }
    private var accepted by mutableIntStateOf(initial)
    var error by mutableIntStateOf(0)
    var repeats by mutableIntStateOf(0)
    val current: Int get() = parsed ?: accepted

    fun commit() {
        val valid = parsed
        if (valid == null) error++ else error = 0
        set(valid ?: accepted)
    }

    fun bump(delta: Int, repeat: Boolean): Boolean {
        val next = current + delta
        if (next !in range) return false
        set(next)
        error = 0
        if (repeat) repeats++
        return true
    }

    private fun set(value: Int) {
        accepted = value
        if (input.text.toString() != value.toString()) input.setTextAndPlaceCursorAtEnd(value.toString())
    }
}

@Composable
internal fun PolicyNumberField(
    number: PolicyNumber, title: String, unit: String, tag: String, hint: String, enabled: Boolean,
) {
    val compact = LocalConfiguration.current.screenHeightDp <= 420
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurface
    val card = RoundedCornerShape(14.dp)
    val shape = RoundedCornerShape(if (compact) 8.dp else 10.dp)
    val size = if (compact) 32.dp else 38.dp
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val pulse = remember { Animatable(1f) }
    val bad = number.error != 0
    val tint = if (bad) colors.error else colors.primary
    val outline by animateColorAsState(when {
        bad -> colors.error
        focused -> tint.copy(alpha = .55f)
        else -> ink.copy(alpha = .15f)
    }, tween(160))
    val halo by animateColorAsState(tint.copy(alpha = if (bad || focused) .12f else 0f), tween(160))
    LaunchedEffect(number.error) {
        shake.snapTo(0f)
        if (bad) {
            launch {
                shake.animateTo(-2f, tween(60))
                shake.animateTo(2f, tween(60))
                shake.animateTo(0f, tween(60))
            }
            delay(1500)
            number.error = 0
        }
    }
    LaunchedEffect(number.repeats) {
        if (number.repeats > 0) {
            pulse.snapTo(1f)
            pulse.animateTo(1.06f, tween(50))
            pulse.animateTo(1f, tween(50))
        }
    }
    val padding = if (compact) PaddingValues(13.dp, 10.dp, 13.dp, 9.dp) else PaddingValues(15.dp, 13.dp, 15.dp, 12.dp)
    val limits = "${number.range.first}–${number.range.last}"
    Column(
        Modifier.widthIn(max = 300.dp).fillMaxWidth().border(1.dp, ink.copy(alpha = .10f), card)
            .background(ink.copy(alpha = .04f).compositeOver(colors.surface), card).padding(padding),
        verticalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 11.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f).alignByBaseline(), fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 11.sp else 12.sp)
            Text("$limits $unit", Modifier.alignByBaseline(), color = colors.onSurfaceVariant,
                fontSize = if (compact) 9.5.sp else 10.sp)
        }
        Box(Modifier.offset(x = shake.value.dp)) {
            Box(Modifier.matchParentSize().wrapContentSize(unbounded = true)) {
                val width = size * 2 + if (compact) 48.dp else 56.dp
                Box(Modifier.size(width + 6.dp, size + 6.dp).background(halo, RoundedCornerShape(13.dp)))
            }
            Row(Modifier.height(size).clip(shape).border(1.dp, outline, shape).background(colors.surface),
                verticalAlignment = Alignment.CenterVertically) {
                Adjust(number, -1, title, tag, enabled, compact)
                val divider = ink.copy(alpha = .12f)
                Box(Modifier.width(if (compact) 48.dp else 56.dp).fillMaxHeight().drawWithContent {
                    drawContent()
                    drawLine(divider, Offset.Zero, Offset(0f, this.size.height), 1.dp.toPx())
                    val x = this.size.width
                    drawLine(divider, Offset(x, 0f), Offset(x, this.size.height), 1.dp.toPx())
                }, contentAlignment = Alignment.Center) {
                    CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(
                        colors.primary, colors.primary.copy(alpha = .22f),
                    )) {
                        BasicTextField(
                            state = number.input,
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth().scale(pulse.value).testTag(tag)
                                .semantics { contentDescription = title }
                                .onFocusChanged {
                                    if (focused && !it.isFocused) number.commit()
                                    focused = it.isFocused
                                }.onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (event.key) {
                                        Key.DirectionUp -> number.bump(1, false)
                                        Key.DirectionDown -> number.bump(-1, false)
                                        Key.Enter, Key.NumPadEnter -> focus.clearFocus()
                                        else -> return@onPreviewKeyEvent false
                                    }
                                    true
                                },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = TextStyle(color = ink, fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center, fontSize = if (compact) 13.sp else 15.sp,
                                fontFeatureSettings = "tnum"),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done),
                            onKeyboardAction = { focus.clearFocus() },
                            cursorBrush = SolidColor(colors.primary),
                        )
                    }
                }
                Adjust(number, 1, title, tag, enabled, compact)
            }
        }
        val fontSize = if (compact) 9.5.sp else 10.5.sp
        Text(
            if (bad) stringResource(R.string.follow_up_policy_number_invalid, limits) else hint,
            modifier = Modifier.heightIn(min = if (compact) 13.dp else 15.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            fontSize = fontSize, lineHeight = fontSize * 1.4f,
            color = if (bad) colors.error else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun Adjust(number: PolicyNumber, delta: Int, title: String, tag: String, enabled: Boolean, compact: Boolean) {
    val active = enabled && number.current + delta in number.range
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) .94f else 1f, tween(100))
    val ink = MaterialTheme.colorScheme.onSurface
    val bg by animateColorAsState(if (active && (hovered || pressed)) ink.copy(alpha = .06f) else Color.Transparent,
        tween(120))
    val label = stringResource(
        if (delta < 0) R.string.follow_up_policy_decrease_label else R.string.follow_up_policy_increase_label,
        title,
    )
    val suffix = if (delta < 0) "minus" else "plus"
    Box(Modifier.size(if (compact) 32.dp else 38.dp).scale(scale).background(bg)
        .testTag("${tag}_$suffix").semantics { contentDescription = label }
        .pointerInput(active, number) {
            if (!active) return@pointerInput
            coroutineScope {
                awaitEachGesture {
                    // Consume before clickable sees the press. Its onClick is for keyboard/TalkBack only.
                    val down = awaitFirstDown(pass = PointerEventPass.Initial)
                    down.consume()
                    pressed = true
                    number.bump(delta, false)
                    val repeat = launch {
                        delay(420)
                        do { delay(90) } while (number.bump(delta, true))
                    }
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val (x, y) = change.position
                            if (!change.pressed || change.isConsumed || x < 0 || y < 0 ||
                                x >= size.width || y >= size.height) break
                        }
                    } finally {
                        repeat.cancel()
                        pressed = false
                    }
                }
            }
        }.clickable(interactionSource = interactions, indication = null, enabled = active, role = Role.Button) {
            number.bump(delta, false)
        }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(if (compact) 11.dp else 12.dp)) {
            val color = if (active) ink else ink.copy(alpha = .28f)
            val stroke = 2.2.dp.toPx()
            val cap = androidx.compose.ui.graphics.StrokeCap.Round
            drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), stroke, cap)
            if (delta > 0) drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), stroke, cap)
        }
    }
}
