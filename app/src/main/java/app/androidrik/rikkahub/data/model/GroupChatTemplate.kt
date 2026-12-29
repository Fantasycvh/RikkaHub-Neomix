package app.androidrik.rikkahub.data.model

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

/**
 * 群聊模板：只保留成员构成、发言模式与成员生成参数覆盖，
 * 严禁继承公开记忆、工具授权、MCP/Skill 授权、工作区与 Linux 镜像等敏感或有状态资源。
 */
@Serializable
data class GroupChatTemplate(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val memberIds: List<Uuid> = emptyList(),
    val memberNames: Map<Uuid, String> = emptyMap(),
    val selectedSpeakerId: Uuid? = null,
    val replyMode: GroupReplyMode = GroupReplyMode.SELECTED,
    val replyOrder: List<Uuid> = emptyList(),
    val discussion: GroupDiscussionConfig = GroupDiscussionConfig(),
    val memberOverrides: Map<Uuid, GroupMemberOverrides> = emptyMap(),
)

/** 从当前群聊导出模板，仅提取成员、发言编排与模型/参数覆盖，剥离全部敏感授权。 */
fun GroupChatConfig.toTemplate(
    name: String,
    assistants: List<Assistant>,
    id: Uuid = Uuid.random(),
): GroupChatTemplate {
    val cleanName = name.trim()
    require(cleanName.isNotEmpty()) { "模板名称不能为空" }
    val names = members.associate { member ->
        val currentName = assistants.find { it.id == member.assistantId }?.name?.ifBlank { member.name } ?: member.name
        member.assistantId to currentName.ifBlank { "未命名助手" }
    }
    val overrides = members
        .filter { it.overrides != GroupMemberOverrides() }
        .associate { it.assistantId to it.overrides }
    return GroupChatTemplate(
        id = id,
        name = cleanName,
        memberIds = members.map { it.assistantId },
        memberNames = names,
        selectedSpeakerId = selectedSpeakerId,
        replyMode = replyMode,
        replyOrder = replyOrder,
        discussion = discussion,
        memberOverrides = overrides,
    )
}

/** 将模板还原为可创建群聊的配置；自动过滤已删除助手，不足 2 人拒绝创建，且不携带任何敏感授权。 */
fun GroupChatTemplate.toGroupChatConfig(assistants: List<Assistant>): GroupChatConfig =
    applyToSelection(assistants, memberIds)

/** 按当前已选成员列表套用模板的发言模式与安全参数覆盖，自动剥离全部敏感授权。 */
fun GroupChatTemplate.applyToSelection(
    assistants: List<Assistant>,
    selectedAssistantIds: List<Uuid>,
    fallbackUnnamed: String = "未命名助手",
): GroupChatConfig {
    val resolvedMembers = selectedAssistantIds.distinct().mapNotNull { assistantId ->
        val assistant = assistants.find { it.id == assistantId } ?: return@mapNotNull null
        val displayName = assistant.name.ifBlank { memberNames[assistantId]?.ifBlank { fallbackUnnamed } ?: fallbackUnnamed }
        GroupChatMember(
            assistantId = assistantId,
            name = displayName,
            overrides = memberOverrides[assistantId] ?: GroupMemberOverrides(),
        )
    }
    require(resolvedMembers.size in 2..8) { "模板中有效助手不足 2 位，请调整或重新选择成员" }
    return sanitizeGroupConfig(
        members = resolvedMembers,
        selectedSpeakerId = selectedSpeakerId,
        replyMode = replyMode,
        replyOrder = replyOrder,
        discussion = discussion,
    )
}

/** 复制群聊配置：刷新有效成员与安全参数覆盖，强制剥离记忆、工具、MCP/Skill、工作区与 Linux 镜像。 */
fun GroupChatConfig.duplicateSanitized(assistants: List<Assistant>): GroupChatConfig {
    val resolvedMembers = members.mapNotNull { member ->
        val assistant = assistants.find { it.id == member.assistantId } ?: return@mapNotNull null
        GroupChatMember(
            assistantId = member.assistantId,
            name = assistant.name.ifBlank { member.name.ifBlank { "未命名助手" } },
            overrides = member.overrides,
        )
    }
    require(resolvedMembers.size in 2..8) { "有效群成员不足 2 位，无法复制群聊" }
    return sanitizeGroupConfig(
        members = resolvedMembers,
        selectedSpeakerId = selectedSpeakerId,
        replyMode = replyMode,
        replyOrder = replyOrder,
        discussion = discussion,
    )
}

private fun sanitizeGroupConfig(
    members: List<GroupChatMember>,
    selectedSpeakerId: Uuid?,
    replyMode: GroupReplyMode,
    replyOrder: List<Uuid>,
    discussion: GroupDiscussionConfig,
): GroupChatConfig {
    val validIds = members.map { it.assistantId }.toSet()
    val safeSelected = selectedSpeakerId?.takeIf { it in validIds } ?: members.first().assistantId
    val safeOrder = replyOrder.filter { it in validIds }.distinct()
    val prunedParticipants = discussion.participants.filter { it in validIds }.distinct()
    val explicitModeratorRemoved = discussion.moderatorId != null && discussion.moderatorId !in validIds
    val updatedModeratorId = discussion.moderatorId.takeUnless { explicitModeratorRemoved }
    val sanitizedParticipants = if (
        !discussion.moderatorCanSpeak &&
        prunedParticipants.isNotEmpty() &&
        prunedParticipants.all { it == (updatedModeratorId ?: members.first().assistantId) }
    ) {
        emptyList()
    } else {
        prunedParticipants
    }
    val safeDiscussion = discussion.copy(
        moderatorId = updatedModeratorId,
        participants = sanitizedParticipants,
    )
    var safeMode = when {
        replyMode == GroupReplyMode.CUSTOM && safeOrder.isEmpty() -> GroupReplyMode.SELECTED
        replyMode == GroupReplyMode.ROUND_ROBIN && discussion.participants.isNotEmpty() && prunedParticipants.isEmpty() ->
            GroupReplyMode.SELECTED
        replyMode == GroupReplyMode.MODERATED && explicitModeratorRemoved -> GroupReplyMode.SELECTED
        else -> replyMode
    }
    if (safeDiscussion.validationError(members, safeMode) != null) {
        safeMode = GroupReplyMode.SELECTED
    }
    val finalDiscussion = if (safeDiscussion.validationError(members, safeMode) == null) {
        safeDiscussion
    } else {
        GroupDiscussionConfig()
    }
    return GroupChatConfig(
        members = members,
        selectedSpeakerId = safeSelected,
        replyMode = safeMode,
        replyOrder = safeOrder,
        discussion = finalDiscussion,
    )
}
