package app.androidrik.rikkahub.ui.pages.setting.search

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/**
 * SPEC IA-RoundA §5.3：页内锚点注册表（CompositionLocal 传递，不污染 testTag 或读屏文本）。
 * 使用 Compose snapshot state map，`snapshotFlow { registry.get(anchorId) }` 可直接观察注册/注销。
 */
class SettingAnchorRegistry {
    private val requesters = mutableStateMapOf<String, BringIntoViewRequester>()

    fun get(anchorId: String): BringIntoViewRequester? = requesters[anchorId]

    fun registeredAnchors(): Set<String> = requesters.keys.toSet()

    fun register(anchorId: String, requester: BringIntoViewRequester) {
        requesters[anchorId] = requester
    }

    fun unregister(anchorId: String, requester: BringIntoViewRequester) {
        if (requesters[anchorId] === requester) {
            requesters.remove(anchorId)
        }
    }
}

val LocalSettingAnchorRegistry = compositionLocalOf<SettingAnchorRegistry?> { null }

/** 当前处于高亮态的主锚点 ID（1200ms 后由执行器清空）。 */
val LocalActiveSettingAnchorHighlight = compositionLocalOf<String?> { null }

/** 把真实 `CardGroup.item` 行注册为定位锚点；页面未提供 registry 时安全降级为空 modifier。 */
@Composable
fun Modifier.settingAnchor(anchorId: String): Modifier {
    val registry = LocalSettingAnchorRegistry.current ?: return this
    val requester = remember(anchorId) { BringIntoViewRequester() }
    DisposableEffect(registry, anchorId, requester) {
        registry.register(anchorId, requester)
        onDispose { registry.unregister(anchorId, requester) }
    }
    return this.bringIntoViewRequester(requester)
}

/** 原生 `ListItem.colors` 高亮通道：命中活动高亮锚点返回 primaryContainer 半透明色，否则返回 null。 */
@Composable
fun settingAnchorColors(anchorId: String): ListItemColors? {
    val active = LocalActiveSettingAnchorHighlight.current
    return if (active == anchorId) {
        ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
    } else {
        null
    }
}
