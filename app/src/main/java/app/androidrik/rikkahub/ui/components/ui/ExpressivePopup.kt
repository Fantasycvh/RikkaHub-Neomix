package app.androidrik.rikkahub.ui.components.ui

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.androidrik.rikkahub.data.model.MenuStyle
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.SmoothCornerShape
import app.androidrik.rikkahub.ui.theme.isReduced

/** Popup 相对锚点优先出现的一侧, 空间不足时自动翻转 */
enum class ExpressivePopupPlacement { Above, Below }

/** Popup 与锚点在水平方向上的对齐方式, Start/End 跟随布局方向 */
enum class ExpressivePopupAlignment { Start, Center, End }

/**
 * MD3 Expressive 风格的锚定 Popup（吸收上游 `53f224b1`）。
 *
 * 默认外观对齐 Expressive 分组菜单（standalone group）tokens——fork 的 material3 是
 * 1.5.0-alpha25，尚无 `MenuDefaults.standaloneGroupShape/groupStandardContainerColor`
 * （alpha29 新增），故形状/容器色在默认参数里**内联同值**；升 alpha29 后可换回 MenuDefaults。
 *
 * 放在锚点组件的同一父布局中（通常用 Box 包裹锚点），以父布局边界作为锚点定位。
 * 进入时从锚点方向以空间弹簧缩放展开，退出时使用无回弹的效果弹簧收起，
 * 退出动画结束前 Popup 会一直保持存活。
 */
@Composable
fun ExpressivePopup(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    // M3 expressive（1.5.0-beta02）的 DropdownMenuItem 内置 fillMaxWidth，裸 Column 下会
    // 撑满弹窗窗口宽 ⇒ 菜单横幅占满整行；默认按 M3 菜单宽度规范收窄，需要更窄/更宽的
    // 调用点自行覆盖 modifier
    modifier: Modifier = Modifier.widthIn(min = 112.dp, max = 280.dp),
    placement: ExpressivePopupPlacement = ExpressivePopupPlacement.Below,
    alignment: ExpressivePopupAlignment = ExpressivePopupAlignment.Start,
    anchorGap: Dp? = null,
    windowMargin: Dp = 16.dp,
    shape: Shape? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    tonalElevation: Dp? = null,
    shadowElevation: Dp? = null,
    contentPadding: PaddingValues? = null,
    properties: PopupProperties = PopupProperties(focusable = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val menuStyle = LocalComponentStyle.current.menu
    val motion = LocalMotionTokens.current
    val reduceMotion = motion.isReduced
    val expandedState = remember(reduceMotion) { MutableTransitionState(reduceMotion && expanded) }
    expandedState.targetState = expanded
    if (!expanded && (reduceMotion || !expandedState.currentState)) return

    val resolvedAnchorGap = anchorGap ?: when (menuStyle) {
        MenuStyle.EXPRESSIVE -> 8.dp
        MenuStyle.HYPER_OS -> 6.dp
        MenuStyle.CLASSIC, MenuStyle.IOS, MenuStyle.MINIMAL -> 4.dp
    }
    val resolvedShape = shape ?: when (menuStyle) {
        MenuStyle.EXPRESSIVE -> appSkinRoundedShape(16f)
        MenuStyle.HYPER_OS -> SmoothCornerShape(20.dp)
        MenuStyle.IOS -> SmoothCornerShape(14.dp)
        MenuStyle.CLASSIC, MenuStyle.MINIMAL -> appSkinRoundedShape(8f)
    }
    val resolvedContainerColor = containerColor ?: when (menuStyle) {
        MenuStyle.EXPRESSIVE, MenuStyle.HYPER_OS -> MaterialTheme.colorScheme.surfaceContainerHigh
        MenuStyle.CLASSIC -> MaterialTheme.colorScheme.surfaceContainer
        MenuStyle.IOS -> MaterialTheme.colorScheme.surfaceContainerLow
        MenuStyle.MINIMAL -> MaterialTheme.colorScheme.surface
    }
    val resolvedContentColor = contentColor ?: contentColorFor(resolvedContainerColor)
    val resolvedTonalElevation = tonalElevation ?: when (menuStyle) {
        MenuStyle.EXPRESSIVE -> 3.dp
        MenuStyle.HYPER_OS, MenuStyle.CLASSIC -> 2.dp
        MenuStyle.IOS -> 1.dp
        MenuStyle.MINIMAL -> 0.dp
    }
    val resolvedShadowElevation = shadowElevation ?: when (menuStyle) {
        MenuStyle.HYPER_OS -> 10.dp
        MenuStyle.IOS -> 8.dp
        MenuStyle.EXPRESSIVE -> 6.dp
        MenuStyle.CLASSIC -> 3.dp
        MenuStyle.MINIMAL -> 1.dp
    }
    val resolvedBorder: BorderStroke? = when (menuStyle) {
        MenuStyle.EXPRESSIVE -> null
        MenuStyle.HYPER_OS -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        MenuStyle.IOS -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        MenuStyle.CLASSIC -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        MenuStyle.MINIMAL -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    val resolvedContentPadding = contentPadding ?: PaddingValues(LocalAppSkin.current.skin.spacing.pageDp.dp)

    val density = LocalDensity.current
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val transformOrigin = remember { mutableStateOf(TransformOrigin.Center) }
    val positionProvider = remember(placement, alignment, resolvedAnchorGap, windowMargin, density) {
        ExpressivePopupPositionProvider(
            placement = placement,
            alignment = alignment,
            anchorGap = with(density) { resolvedAnchorGap.roundToPx() },
            windowMargin = with(density) { windowMargin.roundToPx() },
            onPositionCalculated = { transformOrigin.value = it },
        )
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        val motionScheme = MaterialTheme.motionScheme
        val transition = if (reduceMotion) null else rememberTransition(expandedState, label = "ExpressivePopup")
        val collapsedScale = when (menuStyle) {
            MenuStyle.EXPRESSIVE -> 0.8f
            MenuStyle.HYPER_OS -> 0.92f
            MenuStyle.IOS -> 0.94f
            MenuStyle.CLASSIC -> 0.95f
            MenuStyle.MINIMAL -> 1f
        }
        val scale = transition?.animateFloat(
            transitionSpec = {
                when (menuStyle) {
                    MenuStyle.EXPRESSIVE -> if (targetState) motionScheme.fastSpatialSpec() else motionScheme.fastEffectsSpec()
                    MenuStyle.CLASSIC, MenuStyle.HYPER_OS, MenuStyle.IOS -> tween(durationMillis = motion.quickMs)
                    MenuStyle.MINIMAL -> tween(durationMillis = motion.pressMs)
                }
            },
            label = "scale",
        ) { if (it) 1f else collapsedScale }
        val alpha = transition?.animateFloat(
            transitionSpec = {
                when (menuStyle) {
                    MenuStyle.EXPRESSIVE -> motionScheme.fastEffectsSpec()
                    MenuStyle.CLASSIC, MenuStyle.HYPER_OS, MenuStyle.IOS -> tween(durationMillis = motion.quickMs)
                    MenuStyle.MINIMAL -> tween(durationMillis = motion.pressMs)
                }
            },
            label = "alpha",
        ) { if (it) 1f else 0f }

        // 结构同官方 DropdownMenuContent, 额外设置 outsets:
        // alpha < 1 时本层会走离屏合成, 离屏缓冲默认只有本层大小, 会把 Surface 投在边界外的阴影裁掉,
        // 导致动画结束 (alpha 回到 1) 的瞬间阴影突然出现
        Surface(
            modifier = modifier.graphicsLayer {
                scaleX = scale?.value ?: 1f
                scaleY = scaleX
                this.alpha = alpha?.value ?: 1f
                this.transformOrigin = transformOrigin.value
                outsets = LayerOutsets(resolvedShadowElevation * 2)
            },
            shape = resolvedShape,
            color = resolvedContainerColor,
            contentColor = resolvedContentColor,
            tonalElevation = resolvedTonalElevation,
            shadowElevation = resolvedShadowElevation,
            border = resolvedBorder,
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = (windowHeight - windowMargin * 2).coerceAtLeast(0.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(resolvedContentPadding),
                content = content,
            )
        }
    }
}

private class ExpressivePopupPositionProvider(
    private val placement: ExpressivePopupPlacement,
    private val alignment: ExpressivePopupAlignment,
    private val anchorGap: Int,
    private val windowMargin: Int,
    private val onPositionCalculated: (TransformOrigin) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val width = popupContentSize.width
        val height = popupContentSize.height

        val isLtr = layoutDirection == LayoutDirection.Ltr
        val preferredX = when (alignment) {
            ExpressivePopupAlignment.Start -> if (isLtr) anchorBounds.left else anchorBounds.right - width
            ExpressivePopupAlignment.End -> if (isLtr) anchorBounds.right - width else anchorBounds.left
            ExpressivePopupAlignment.Center -> anchorBounds.center.x - width / 2
        }
        val maxX = (windowSize.width - width - windowMargin).coerceAtLeast(windowMargin)
        val x = preferredX.coerceIn(windowMargin, maxX)

        val aboveY = anchorBounds.top - anchorGap - height
        val belowY = anchorBounds.bottom + anchorGap
        val fitsAbove = aboveY >= windowMargin
        val fitsBelow = belowY + height <= windowSize.height - windowMargin
        val showAbove = when (placement) {
            ExpressivePopupPlacement.Above -> fitsAbove || !fitsBelow && anchorBounds.top > windowSize.height - anchorBounds.bottom
            ExpressivePopupPlacement.Below -> !fitsBelow && (fitsAbove || anchorBounds.top > windowSize.height - anchorBounds.bottom)
        }
        val maxY = (windowSize.height - height - windowMargin).coerceAtLeast(windowMargin)
        val y = (if (showAbove) aboveY else belowY).coerceIn(windowMargin, maxY)

        // 从锚点中心所在的一侧展开
        val pivotX = if (width > 0) {
            ((anchorBounds.center.x - x).toFloat() / width).coerceIn(0f, 1f)
        } else {
            0.5f
        }
        onPositionCalculated(TransformOrigin(pivotX, if (showAbove) 1f else 0f))

        return IntOffset(x, y)
    }
}
