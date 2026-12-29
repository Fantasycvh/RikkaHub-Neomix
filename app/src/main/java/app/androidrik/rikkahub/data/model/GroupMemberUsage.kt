package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import java.util.Locale
import kotlin.uuid.Uuid

/** 群聊单成员 Token 用量汇总。 */
data class GroupMemberUsageSummary(
    val assistantId: Uuid,
    val name: String,
    val replyCount: Int,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val totalTokens: Long,
    val deleted: Boolean = false,
)

private class MutableUsageAccumulator(var name: String) {
    var replyCount: Int = 0
    var promptTokens: Long = 0L
    var completionTokens: Long = 0L
    var cachedTokens: Long = 0L
    var totalTokens: Long = 0L
}

/**
 * 汇总群聊各成员的 Token 用量。
 *
 * 口径显式可配：默认 `allBranches = false` 只统计当前活跃分支（`currentMessages`），
 * `allBranches = true` 时统计全部消息节点上的所有候选分支（花费口径）。
 */
fun Conversation.summarizeGroupMemberUsage(
    assistants: List<Assistant>,
    allBranches: Boolean = false,
    unnamedLabel: String = "未命名助手",
): List<GroupMemberUsageSummary> {
    val group = groupChat ?: return emptyList()
    val messages: Sequence<UIMessage> = if (allBranches) {
        messageNodes.asSequence().flatMap { it.messages.asSequence() }
    } else {
        currentMessages.asSequence()
    }

    val accumulators = LinkedHashMap<Uuid, MutableUsageAccumulator>()
    group.members.forEach { member ->
        val displayName = assistants.find { it.id == member.assistantId }?.name?.ifBlank { member.name }
            ?: member.name
        accumulators[member.assistantId] = MutableUsageAccumulator(displayName.ifBlank { unnamedLabel })
    }

    messages.forEach { message ->
        if (message.role != MessageRole.ASSISTANT) return@forEach
        val speakerId = message.groupSpeakerId ?: return@forEach
        val acc = accumulators.getOrPut(speakerId) {
            val liveName = assistants.find { it.id == speakerId }?.name
            val resolvedName = liveName?.ifBlank { message.groupSpeakerName.orEmpty() }
                ?: message.groupSpeakerName
                ?: unnamedLabel
            MutableUsageAccumulator(resolvedName.ifBlank { unnamedLabel })
        }
        acc.replyCount += 1
        val usage = message.usage ?: message.lastUsage ?: return@forEach
        val prompt = usage.promptTokens.coerceAtLeast(0).toLong()
        val completion = usage.completionTokens.coerceAtLeast(0).toLong()
        val cached = usage.cachedTokens.coerceAtLeast(0).toLong()
        acc.promptTokens += prompt
        acc.completionTokens += completion
        acc.cachedTokens += cached
        val messageTotal = usage.totalTokens.takeIf { it > 0 }?.toLong()
            ?: (prompt + completion)
        acc.totalTokens += messageTotal.coerceAtLeast(0L)
    }

    val activeMemberIds = group.members.mapTo(HashSet()) { it.assistantId }
    return accumulators.entries.map { (id, acc) ->
        GroupMemberUsageSummary(
            assistantId = id,
            name = acc.name,
            replyCount = acc.replyCount,
            promptTokens = acc.promptTokens,
            completionTokens = acc.completionTokens,
            cachedTokens = acc.cachedTokens,
            totalTokens = acc.totalTokens,
            deleted = id !in activeMemberIds,
        )
    }
}

fun formatCompactTokenCount(tokens: Long): String = when {
    tokens >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", tokens / 1_000_000_000.0)
    tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format(Locale.US, "%.1fK", tokens / 1_000.0)
    else -> tokens.toString()
}
