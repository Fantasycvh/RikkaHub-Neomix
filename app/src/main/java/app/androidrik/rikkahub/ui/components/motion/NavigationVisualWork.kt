package app.androidrik.rikkahub.ui.components.motion

import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import app.androidrik.rikkahub.Screen

/**
 * 计算当前屏幕上实际处于活跃态的导航项集合：
 * - 默认只有栈顶页活跃；
 * - IM 宽屏双栏下，当返回栈为 `[Screen.Home, Screen.Chat]` 时左右两栏并排可见，两者同时活跃。
 */
internal fun resolveActiveNavEntries(
    backStack: List<NavKey>,
    imMode: Boolean,
    twoPane: Boolean,
): List<NavKey> {
    val top = backStack.lastOrNull() ?: return emptyList()
    if (imMode && twoPane && backStack.size == 2 &&
        backStack[0] == Screen.Home && top is Screen.Chat
    ) {
        return listOf(backStack[0], top)
    }
    return listOf(top)
}

/** 活跃资格只影响循环动效；仍在转场中的页面必须保留绘制和玻璃材质。 */
@Composable
internal fun <T : Any> rememberPageVisualWorkNavEntryDecorator(
    activeContentKeys: State<Set<Any>>,
): NavEntryDecorator<T> = remember(activeContentKeys) {
    NavEntryDecorator(onPop = {}) { entry ->
        val activeKeys = activeContentKeys.value
        val isActive = activeKeys.isEmpty() || entry.contentKey in activeKeys
        val transition = LocalNavAnimatedContentScope.current.transition
        val visible = isActive ||
            transition.currentState == EnterExitState.Visible ||
            transition.targetState == EnterExitState.Visible ||
            transition.isRunning || transition.isSeeking
        PageVisualWorkHost(active = isActive, visible = visible) { entry.Content() }
    }
}

@Composable
internal fun PageVisualWorkHost(
    active: Boolean,
    visible: Boolean,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalPageActive provides active,
        LocalPageVisible provides visible,
    ) {
        // 保留组合、测量和编辑状态；完全隐藏时才截断整棵子树绘制。
        Box(
            modifier = Modifier.drawWithContent { if (visible) drawContent() },
            propagateMinConstraints = true,
        ) { content() }
    }
}
