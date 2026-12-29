package app.androidrik.rikkahub.data.model

import app.androidrik.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

private val MENTION_BOUNDARY_PUNCTUATION = setOf(
    ':', '：', ',', '，', '、', ';', '；', '.', '。', '!', '！', '?', '？',
)

/**
 * 解析群聊消息开头连续的前导 `@成员名` 点名路由（如 `@Alice 你好` 或 `@Alice @Bob 你们说说`）。
 *
 * - 支持带空格的成员名（按候选名称长度降序匹配最长前缀）；
 * - 匹配后紧跟字符必须是末尾、空白或常见分隔标点，避免 `@Al` 误匹配 `@Alice`；
 * - 仅当整条文本以 `@` 开头时触发，文中普通提及不会改写群聊默认轮次；
 * - 当全局助手尚未加载完（`assistants` 为空，如冷启动）时，回退匹配 `member.name`。
 */
fun resolveDirectGroupMentions(
    parts: List<UIMessagePart>,
    members: List<GroupChatMember>,
    assistants: List<Assistant>,
): List<Uuid> {
    if (members.isEmpty()) return emptyList()
    val rawText = parts.filterIsInstance<UIMessagePart.Text>()
        .joinToString("\n") { it.text }
        .trimStart()
    if (!rawText.startsWith("@")) return emptyList()

    val candidates = members.mapNotNull { member ->
        val name = if (assistants.isNotEmpty()) {
            val assistant = assistants.find { it.id == member.assistantId } ?: return@mapNotNull null
            assistant.name.ifBlank { member.name }
        } else {
            member.name
        }.trim()
        name.takeIf { it.isNotEmpty() }?.let { member.assistantId to it }
    }.sortedByDescending { (_, name) -> name.length }

    if (candidates.isEmpty()) return emptyList()

    val matched = LinkedHashSet<Uuid>()
    var index = 0
    while (index < rawText.length && rawText[index] == '@') {
        val afterAt = index + 1
        if (afterAt >= rawText.length) break
        val hit = candidates.firstOrNull { (_, name) ->
            if (!rawText.regionMatches(afterAt, name, 0, name.length, ignoreCase = true)) {
                return@firstOrNull false
            }
            val nextIndex = afterAt + name.length
            nextIndex == rawText.length ||
                rawText[nextIndex].isWhitespace() ||
                rawText[nextIndex] in MENTION_BOUNDARY_PUNCTUATION
        } ?: break

        matched.add(hit.first)
        index = afterAt + hit.second.length
        while (index < rawText.length && (rawText[index].isWhitespace() || rawText[index] in MENTION_BOUNDARY_PUNCTUATION)) {
            index++
        }
    }
    return matched.toList()
}
