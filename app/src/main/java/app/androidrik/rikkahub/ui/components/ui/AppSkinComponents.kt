package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import app.androidrik.rikkahub.data.model.ButtonStyle
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.isReduced
import app.androidrik.rikkahub.ui.theme.shapeForRadius

@Composable
fun appSkinPagePadding(
    extraHorizontal: Dp = 0.dp,
    extraTop: Dp = 0.dp,
    extraBottom: Dp = 0.dp,
): PaddingValues {
    val base = LocalAppSkin.current.skin.spacing.pageDp.dp
    return PaddingValues(
        start = base + extraHorizontal,
        top = base + extraTop,
        end = base + extraHorizontal,
        bottom = base + extraBottom,
    )
}

@Composable
fun appSkinSectionSpacing(): Dp = LocalAppSkin.current.skin.spacing.sectionDp.dp

@Composable
fun appSkinButtonShape(fallback: Shape = ButtonDefaults.shape): Shape =
    LocalAppSkin.current.skin.shapes.let { shapes ->
        shapes.buttonDp?.let { shapes.shapeForRadius(it) } ?: fallback
    }

/** Host-specific radii keep their default appearance and interpolate between the Material tokens. */
@Composable
fun appSkinRoundedShape(defaultDp: Float): CornerBasedShape =
    LocalAppSkin.current.skin.shapes.let { shapes ->
        shapes.shapeForRadius(shapes.scaledCornerRadius(defaultDp))
    }

/** Size for compact host text (code, counters); em/unspecified already inherit their surrounding style. */
@Composable
fun appSkinTextSize(defaultSize: TextUnit): TextUnit =
    if (defaultSize.isSp) defaultSize * LocalAppSkin.current.skin.typography.sizeRatio else defaultSize

@Composable
fun appSkinInputShape(): Shape =
    LocalAppSkin.current.skin.shapes.let { shapes -> shapes.shapeForRadius(shapes.inputDp) }

/** Filled fields retain Material's square bottom edge for the indicator line. */
@Composable
fun appSkinFilledInputShape(): Shape = LocalAppSkin.current.skin.shapes.let { shapes ->
    shapes.shapeForRadius(shapes.inputDp).copy(
        bottomStart = CornerSize(0.dp),
        bottomEnd = CornerSize(0.dp),
    )
}

/** Retains the host's size-dependent pressed morph when no button override is selected. */
@Composable
fun appSkinButtonShapes(height: Dp? = null): ButtonShapes {
    val radius = LocalAppSkin.current.skin.shapes.buttonDp
    return if (radius == null) {
        if (height == null) ButtonDefaults.shapes() else ButtonDefaults.shapesFor(height)
    } else ButtonShapes(RoundedCornerShape(radius.dp), RoundedCornerShape((radius * .7f).dp))
}

/** Host-owned behavior and accessibility stay in Material; skins choose visual defaults and component style. */
@Composable
fun AppButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape? = null, colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(), border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null, content: @Composable RowScope.() -> Unit,
) {
    val buttonStyle = LocalComponentStyle.current.button
    val reduced = LocalMotionTokens.current.isReduced
    when {
        shape != null -> Button(onClick, modifier, enabled, shape, colors, elevation, border, contentPadding, interactionSource, content)
        buttonStyle == ButtonStyle.EXPRESSIVE && !reduced ->
            Button(onClick, appSkinButtonShapes(), modifier, enabled, colors, elevation, border, contentPadding, interactionSource, content)
        buttonStyle == ButtonStyle.MINIMAL ->
            Button(onClick, modifier, enabled, appSkinButtonShape(MaterialTheme.shapes.small), colors, null, border, contentPadding, interactionSource, content)
        else -> Button(onClick, modifier, enabled, appSkinButtonShape(), colors, elevation, border, contentPadding, interactionSource, content)
    }
}

@Composable
fun AppOutlinedButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape? = null, colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    elevation: ButtonElevation? = null, border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null, content: @Composable RowScope.() -> Unit,
) {
    val buttonStyle = LocalComponentStyle.current.button
    val reduced = LocalMotionTokens.current.isReduced
    when {
        shape != null -> OutlinedButton(onClick, modifier, enabled, shape, colors, elevation, border, contentPadding, interactionSource, content)
        buttonStyle == ButtonStyle.EXPRESSIVE && !reduced ->
            OutlinedButton(onClick, appSkinButtonShapes(), modifier, enabled, colors, elevation, border, contentPadding, interactionSource, content)
        buttonStyle == ButtonStyle.MINIMAL ->
            OutlinedButton(onClick, modifier, enabled, appSkinButtonShape(MaterialTheme.shapes.small), colors, null, border, contentPadding, interactionSource, content)
        else -> OutlinedButton(onClick, modifier, enabled, appSkinButtonShape(), colors, elevation, border, contentPadding, interactionSource, content)
    }
}

@Composable
fun AppTextButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape? = null, colors: ButtonColors = ButtonDefaults.textButtonColors(),
    elevation: ButtonElevation? = null, border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null, content: @Composable RowScope.() -> Unit,
) {
    val buttonStyle = LocalComponentStyle.current.button
    val reduced = LocalMotionTokens.current.isReduced
    when {
        shape != null -> TextButton(onClick, modifier, enabled, shape, colors, elevation, border, contentPadding, interactionSource, content)
        buttonStyle == ButtonStyle.EXPRESSIVE && !reduced ->
            TextButton(onClick, appSkinButtonShapes(), modifier, enabled, colors, elevation, border, contentPadding, interactionSource, content)
        buttonStyle == ButtonStyle.MINIMAL ->
            TextButton(onClick, modifier, enabled, appSkinButtonShape(MaterialTheme.shapes.small), colors, null, border, contentPadding, interactionSource, content)
        else -> TextButton(onClick, modifier, enabled, appSkinButtonShape(), colors, elevation, border, contentPadding, interactionSource, content)
    }
}

@Composable
fun AppFilledTonalButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape? = null, colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    elevation: ButtonElevation? = ButtonDefaults.filledTonalButtonElevation(), border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null, content: @Composable RowScope.() -> Unit,
) {
    val buttonStyle = LocalComponentStyle.current.button
    val reduced = LocalMotionTokens.current.isReduced
    when {
        shape != null -> FilledTonalButton(onClick, modifier, enabled, shape, colors, elevation, border, contentPadding, interactionSource, content)
        buttonStyle == ButtonStyle.EXPRESSIVE && !reduced ->
            FilledTonalButton(onClick, appSkinButtonShapes(), modifier, enabled, colors, elevation, border, contentPadding, interactionSource, content)
        buttonStyle == ButtonStyle.MINIMAL -> {
            val minimalBorder = border ?: if (enabled) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null
            FilledTonalButton(onClick, modifier, enabled, appSkinButtonShape(MaterialTheme.shapes.small), colors, null, minimalBorder, contentPadding, interactionSource, content)
        }
        else -> FilledTonalButton(onClick, modifier, enabled, appSkinButtonShape(), colors, elevation, border, contentPadding, interactionSource, content)
    }
}

@Composable
fun AppOutlinedTextField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, readOnly: Boolean = false, textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null, placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null, suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null, isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null, shape: Shape = appSkinInputShape(),
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
) = OutlinedTextField(value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled,
    readOnly = readOnly, textStyle = textStyle, label = label, placeholder = placeholder, leadingIcon = leadingIcon,
    trailingIcon = trailingIcon, prefix = prefix, suffix = suffix, supportingText = supportingText, isError = isError,
    visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
    singleLine = singleLine, maxLines = maxLines, minLines = minLines, interactionSource = interactionSource, shape = shape, colors = colors)

@Composable
fun AppOutlinedTextField(
    value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, readOnly: Boolean = false, textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null, placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null, suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null, isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null, shape: Shape = appSkinInputShape(),
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
) = OutlinedTextField(value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled,
    readOnly = readOnly, textStyle = textStyle, label = label, placeholder = placeholder, leadingIcon = leadingIcon,
    trailingIcon = trailingIcon, prefix = prefix, suffix = suffix, supportingText = supportingText, isError = isError,
    visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
    singleLine = singleLine, maxLines = maxLines, minLines = minLines, interactionSource = interactionSource, shape = shape, colors = colors)

@Composable
fun AppTextField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, readOnly: Boolean = false, textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null, placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null, suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null, isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null, shape: Shape = appSkinFilledInputShape(),
    colors: TextFieldColors = TextFieldDefaults.colors(),
) = TextField(value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled,
    readOnly = readOnly, textStyle = textStyle, label = label, placeholder = placeholder, leadingIcon = leadingIcon,
    trailingIcon = trailingIcon, prefix = prefix, suffix = suffix, supportingText = supportingText, isError = isError,
    visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
    singleLine = singleLine, maxLines = maxLines, minLines = minLines, interactionSource = interactionSource, shape = shape, colors = colors)

@Composable
fun AppTextField(
    value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, readOnly: Boolean = false, textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null, placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null, suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null, isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1,
    interactionSource: MutableInteractionSource? = null, shape: Shape = appSkinFilledInputShape(),
    colors: TextFieldColors = TextFieldDefaults.colors(),
) = TextField(value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled,
    readOnly = readOnly, textStyle = textStyle, label = label, placeholder = placeholder, leadingIcon = leadingIcon,
    trailingIcon = trailingIcon, prefix = prefix, suffix = suffix, supportingText = supportingText, isError = isError,
    visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
    singleLine = singleLine, maxLines = maxLines, minLines = minLines, interactionSource = interactionSource, shape = shape, colors = colors)


@Composable
fun AppButton(
    onClick: () -> Unit, shapes: ButtonShapes, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(), elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null, contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null, content: @Composable RowScope.() -> Unit,
) {
    val buttonStyle = LocalComponentStyle.current.button
    val reduced = LocalMotionTokens.current.isReduced
    if (buttonStyle == ButtonStyle.EXPRESSIVE && !reduced) {
        Button(onClick, shapes, modifier, enabled, colors, elevation, border, contentPadding, interactionSource, content)
    } else {
        val fallbackShape = if (buttonStyle == ButtonStyle.MINIMAL) appSkinButtonShape(MaterialTheme.shapes.small) else shapes.shape
        Button(onClick, modifier, enabled, fallbackShape, colors, if (buttonStyle == ButtonStyle.MINIMAL) null else elevation, border, contentPadding, interactionSource, content)
    }
}

@Composable
fun AppFilledTonalButton(
    onClick: () -> Unit, shapes: ButtonShapes, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(), elevation: ButtonElevation? = ButtonDefaults.filledTonalButtonElevation(),
    border: BorderStroke? = null, contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null, content: @Composable RowScope.() -> Unit,
) {
    val buttonStyle = LocalComponentStyle.current.button
    val reduced = LocalMotionTokens.current.isReduced
    if (buttonStyle == ButtonStyle.EXPRESSIVE && !reduced) {
        FilledTonalButton(onClick, shapes, modifier, enabled, colors, elevation, border, contentPadding, interactionSource, content)
    } else {
        val fallbackShape = if (buttonStyle == ButtonStyle.MINIMAL) appSkinButtonShape(MaterialTheme.shapes.small) else shapes.shape
        val minimalBorder = border ?: if (buttonStyle == ButtonStyle.MINIMAL && enabled) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null
        FilledTonalButton(onClick, modifier, enabled, fallbackShape, colors, if (buttonStyle == ButtonStyle.MINIMAL) null else elevation, minimalBorder, contentPadding, interactionSource, content)
    }
}

@Composable
fun AppOutlinedButton(
    onClick: () -> Unit, shapes: ButtonShapes, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(), elevation: ButtonElevation? = null,
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled), contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null, content: @Composable RowScope.() -> Unit,
) {
    val buttonStyle = LocalComponentStyle.current.button
    val reduced = LocalMotionTokens.current.isReduced
    if (buttonStyle == ButtonStyle.EXPRESSIVE && !reduced) {
        OutlinedButton(onClick, shapes, modifier, enabled, colors, elevation, border, contentPadding, interactionSource, content)
    } else {
        val fallbackShape = if (buttonStyle == ButtonStyle.MINIMAL) appSkinButtonShape(MaterialTheme.shapes.small) else shapes.shape
        OutlinedButton(onClick, modifier, enabled, fallbackShape, colors, if (buttonStyle == ButtonStyle.MINIMAL) null else elevation, border, contentPadding, interactionSource, content)
    }
}

@Composable
fun AppTextButton(
    onClick: () -> Unit, shapes: ButtonShapes, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(), elevation: ButtonElevation? = null,
    border: BorderStroke? = null, contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null, content: @Composable RowScope.() -> Unit,
) {
    val buttonStyle = LocalComponentStyle.current.button
    val reduced = LocalMotionTokens.current.isReduced
    if (buttonStyle == ButtonStyle.EXPRESSIVE && !reduced) {
        TextButton(onClick, shapes, modifier, enabled, colors, elevation, border, contentPadding, interactionSource, content)
    } else {
        val fallbackShape = if (buttonStyle == ButtonStyle.MINIMAL) appSkinButtonShape(MaterialTheme.shapes.small) else shapes.shape
        TextButton(onClick, modifier, enabled, fallbackShape, colors, if (buttonStyle == ButtonStyle.MINIMAL) null else elevation, border, contentPadding, interactionSource, content)
    }
}

/** The caller's editing state, transformations, scroll and IME callbacks pass through unchanged. */
@Composable
fun AppOutlinedTextField(
    state: TextFieldState, modifier: Modifier = Modifier, enabled: Boolean = true, readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    labelPosition: TextFieldLabelPosition = TextFieldLabelPosition.Cutout(),
    label: @Composable (TextFieldLabelScope.() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null, leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null, prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null, supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false, inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null, keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null, lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default,
    onTextLayout: (Density.(() -> TextLayoutResult?) -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(), shape: Shape = appSkinInputShape(),
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors(),
    contentPadding: PaddingValues = if (label != null && labelPosition is TextFieldLabelPosition.Inside)
        OutlinedTextFieldDefaults.contentPaddingWithLabel() else OutlinedTextFieldDefaults.contentPaddingWithoutLabel(),
    interactionSource: MutableInteractionSource? = null,
) = OutlinedTextField(state = state, modifier = modifier, enabled = enabled, readOnly = readOnly,
    textStyle = textStyle, labelPosition = labelPosition, label = label, placeholder = placeholder,
    leadingIcon = leadingIcon, trailingIcon = trailingIcon, prefix = prefix, suffix = suffix,
    supportingText = supportingText, isError = isError, inputTransformation = inputTransformation,
    outputTransformation = outputTransformation, keyboardOptions = keyboardOptions, onKeyboardAction = onKeyboardAction,
    lineLimits = lineLimits, onTextLayout = onTextLayout, scrollState = scrollState, shape = shape,
    colors = colors, contentPadding = contentPadding, interactionSource = interactionSource)

/** The caller's editing state, transformations, scroll and IME callbacks pass through unchanged. */
@Composable
fun AppTextField(
    state: TextFieldState, modifier: Modifier = Modifier, enabled: Boolean = true, readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    labelPosition: TextFieldLabelPosition = TextFieldLabelPosition.Inside(),
    label: @Composable (TextFieldLabelScope.() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null, leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null, prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null, supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false, inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null, keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null, lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default,
    onTextLayout: (Density.(() -> TextLayoutResult?) -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(), shape: Shape = appSkinFilledInputShape(),
    colors: TextFieldColors = TextFieldDefaults.colors(),
    contentPadding: PaddingValues = if (label != null && (labelPosition is TextFieldLabelPosition.Inside ||
        labelPosition is TextFieldLabelPosition.Attached)) TextFieldDefaults.contentPaddingWithLabel()
        else TextFieldDefaults.contentPaddingWithoutLabel(),
    interactionSource: MutableInteractionSource? = null,
) = TextField(state = state, modifier = modifier, enabled = enabled, readOnly = readOnly,
    textStyle = textStyle, labelPosition = labelPosition, label = label, placeholder = placeholder,
    leadingIcon = leadingIcon, trailingIcon = trailingIcon, prefix = prefix, suffix = suffix,
    supportingText = supportingText, isError = isError, inputTransformation = inputTransformation,
    outputTransformation = outputTransformation, keyboardOptions = keyboardOptions, onKeyboardAction = onKeyboardAction,
    lineLimits = lineLimits, onTextLayout = onTextLayout, scrollState = scrollState, shape = shape,
    colors = colors, contentPadding = contentPadding, interactionSource = interactionSource)
