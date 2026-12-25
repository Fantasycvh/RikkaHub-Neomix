package app.androidrik.rikkahub.ui.context

import androidx.compose.runtime.compositionLocalOf
import androidx.navigation3.runtime.NavKey
import app.androidrik.rikkahub.Screen
import kotlin.uuid.Uuid

class Navigator(private val backStack: MutableList<NavKey>) {
    fun navigate(screen: Screen, builder: NavigateOptionsBuilder.() -> Unit = {}) {
        val options = NavigateOptionsBuilder().apply(builder)

        options.popUpToScreen?.let { target ->
            val targetIndex = backStack.indexOfLast { it == target }
            if (targetIndex != -1) {
                val removeFromIndex = if (options.popUpToInclusive) targetIndex else targetIndex + 1
                repeat(backStack.size - removeFromIndex) {
                    backStack.removeLastOrNull()
                }
            }
        }

        val existingIndex = backStack.indexOfLast { it == screen }
        if (backStack.lastOrNull() == screen) {
            return
        }
        if (existingIndex == 0) {
            while (backStack.size > 1) backStack.removeLastOrNull()
            return
        }
        if (existingIndex > 0) {
            backStack.removeAt(existingIndex)
        }

        backStack.add(screen)
    }

    /** IM 模式下 [Screen.Home] 固定在栈底，聊天页压在它上面；经典模式下聊天页本身就是栈底。 */
    val isImMode: Boolean get() = backStack.firstOrNull() == Screen.Home

    /** 栈顶的聊天页。 */
    val currentChat: Screen.Chat? get() = backStack.lastOrNull() as? Screen.Chat

    /** 按会话 ID 匹配当前页，保留首页和上层入口，不依赖新建助手、分享或定位参数。 */
    fun replaceCurrentChat(sourceId: String, destination: Screen.Chat): Boolean {
        if (currentChat?.id != sourceId) return false
        backStack[backStack.lastIndex] = destination
        return true
    }

    /** IM 模式下聊天页是否直接紧贴在首页之上（用于宽屏双栏判断；深层设置页压入的聊天页返回 false）。 */
    val isChatDirectlyOverHome: Boolean
        get() = backStack.size == 2 && backStack[0] == Screen.Home && backStack[1] is Screen.Chat

    /** 打开聊天页：经典模式清空整个栈，IM 模式保留栈底的 [Screen.Home] 以保住其状态。 */
    fun navigateToChat(screen: Screen.Chat) {
        if (!isImMode) {
            clearAndNavigate(screen)
            return
        }
        while (backStack.size > 1) backStack.removeLastOrNull()
        backStack.add(screen)
    }

    /** 设置里切换 IM 模式时直接改栈底，免重启生效。 */
    fun applyImMode(enabled: Boolean) {
        if (enabled == isImMode) return
        if (enabled) {
            backStack.add(0, Screen.Home)
        } else {
            backStack.removeAt(0)
            if (backStack.firstOrNull() !is Screen.Chat) {
                backStack.add(0, Screen.Chat(id = Uuid.random().toString()))
            }
        }
    }

    fun clearAndNavigate(screen: Screen) {
        backStack.clear()
        backStack.add(screen)
    }

    fun popBackStack() {
        if (backStack.size > 1) backStack.removeLastOrNull()
    }

    /**
     * 将已删除会话对应的 [Screen.Chat] 条目从返回栈中清理：
     * - IM 模式直接移除对应聊天页，保留栈底 [Screen.Home]（不补空白会话）；
     * - 经典模式替换为回退空白会话，防止退回到已删除的僵尸聊天页。
     */
    fun replaceDeletedConversationInBackStack(
        deletedId: String,
        fallback: () -> Screen = { Screen.Chat(id = Uuid.random().toString()) },
    ): Boolean {
        if (backStack.none { (it as? Screen.Chat)?.id == deletedId }) return false
        if (isImMode) {
            val updated = backStack.filterNot { (it as? Screen.Chat)?.id == deletedId }
            backStack.clear()
            backStack.addAll(updated.ifEmpty { listOf(Screen.Home) })
            return true
        }
        var replacedFirst = false
        val updated = buildList {
            for (entry in backStack) {
                if ((entry as? Screen.Chat)?.id == deletedId) {
                    if (!replacedFirst) {
                        add(fallback())
                        replacedFirst = true
                    }
                } else {
                    add(entry)
                }
            }
        }
        backStack.clear()
        backStack.addAll(updated.ifEmpty { listOf(fallback()) })
        return true
    }
}

/**
 * 恢复期空 backstack 修复（nav3 空栈崩溃的第三道防线，见 `RouteActivity` 的注释）。
 *
 * `NavDisplay` 对空 backstack 直接 `require(isNotEmpty())` 抛异常；而**崩溃现场会被写进
 * saved state**，Activity 重建时 `rememberNavBackStack` 原样还原空栈 ⇒ 崩溃循环。
 * 存量用户（崩过一次、saved state 里躺着空列表）不修就会每次开屏都崩，故这里在进入
 * `NavDisplay` 组合之前把栈补回 start 页。
 *
 * @return 是否发生了修复（幂等：仅空栈时写一次；返回值为真只用于断言与日志）
 */
fun <T> MutableList<T>.repairIfEmpty(fallback: T): Boolean =
    if (isEmpty()) {
        add(fallback)
        true
    } else {
        false
    }

class NavigateOptionsBuilder {
    internal var popUpToScreen: Screen? = null
    internal var popUpToInclusive: Boolean = false
    var launchSingleTop: Boolean = false

    fun popUpTo(screen: Screen, builder: PopUpToBuilder.() -> Unit = {}) {
        val options = PopUpToBuilder().apply(builder)
        popUpToScreen = screen
        popUpToInclusive = options.inclusive
    }
}

class PopUpToBuilder {
    var inclusive: Boolean = false
}

val LocalNavController = compositionLocalOf<Navigator> {
    error("No Navigator provided")
}
