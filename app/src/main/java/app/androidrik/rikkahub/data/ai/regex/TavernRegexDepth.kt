package app.androidrik.rikkahub.data.ai.regex

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.ai.ui.isGroupChatProjection

/**
 * 判定消息是否参与 ST 正则的 depth 计数（契约红线 7）：
 * 仅非 SYSTEM、非 TOOL、非压缩检查点、非合成消息、非外部通知/群聊投影消息参与。
 */
fun UIMessage.participatesInRegexDepth(): Boolean =
    role != MessageRole.SYSTEM &&
        role != MessageRole.TOOL &&
        !isContextCheckpoint &&
        !isSynthetic &&
        !isExternalNotice &&
        !isGroupChatProjection

/**
 * 为消息列表计算每条消息对应的 ST depth（0 = 最新一条参与消息；不参与的消息为 null）。
 */
fun computeRegexDepths(messages: List<UIMessage>): List<Int?> {
    val total = messages.count { it.participatesInRegexDepth() }
    if (total == 0) return List(messages.size) { null }
    var seen = 0
    return messages.map { message ->
        if (message.participatesInRegexDepth()) {
            val depth = total - 1 - seen
            seen++
            depth
        } else {
            null
        }
    }
}
