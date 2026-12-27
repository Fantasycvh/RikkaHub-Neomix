package app.androidrik.rikkahub.ui.components.richtext

import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.uuid.Uuid

/**
 * 当前消息内单块历史 TikZ「固化到消息」动作。
 * 由 `ChatMessage` 提供（复用消息编辑的 `onUpdate` 落库与生成中守卫）；预览页/导出宿主为 null 时不显示入口。
 */
class TikzInlineSolidifyAction(
    val nodeId: Uuid,
    val onSolidify: suspend (tikzCode: String) -> Boolean,
)

val LocalTikzInlineSolidifyAction = staticCompositionLocalOf<TikzInlineSolidifyAction?> { null }
