package app.androidrik.rikkahub.ui.components.ai.completion

import androidx.compose.ui.text.TextRange
import kotlin.uuid.Uuid
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.UserCircle

/** 群聊输入框中 `@` 触发的成员点名补全。 */
internal class GroupMentionCompletionProvider(
    private val members: List<MemberOption>,
) : ChatCompletionProvider {
    override val id: String = "group_mentions"

    data class MemberOption(
        val assistantId: Uuid,
        val name: String,
        val detail: String? = null,
    )

    override suspend fun complete(context: ChatCompletionContext): ChatCompletionList? {
        if (members.isEmpty() || context.hasSelection || context.cursor !in 1..context.text.length) {
            return null
        }
        val before = context.text.substring(0, context.cursor)
        val start = before.lastIndexOf('@')
        if (start < 0) return null
        if (start > 0 && !before[start - 1].isMentionBoundary()) return null

        val query = before.substring(start + 1)
        if (query.contains('\n') || query.contains('\r')) return null
        if (query.firstOrNull()?.isWhitespace() == true) return null

        val items = members
            .asSequence()
            .filter { member ->
                member.name.isNotBlank() &&
                    (query.isEmpty() || member.name.contains(query, ignoreCase = true))
            }
            .map { member ->
                val prefixMatch = query.isEmpty() || member.name.startsWith(query, ignoreCase = true)
                ChatCompletionItem(
                    label = member.name,
                    insertText = "@${member.name} ",
                    detail = member.detail,
                    icon = HugeIcons.UserCircle,
                    sortScore = if (prefixMatch) 100 else 50,
                    key = "$id:${member.assistantId}",
                )
            }
            .toList()

        if (items.isEmpty()) return null
        return ChatCompletionList(
            providerId = id,
            replacementRange = context.documentRange(TextRange(start, context.cursor)),
            items = items,
        )
    }

    private fun Char.isMentionBoundary(): Boolean =
        isWhitespace() || this in "([{<\"'，、"
}
