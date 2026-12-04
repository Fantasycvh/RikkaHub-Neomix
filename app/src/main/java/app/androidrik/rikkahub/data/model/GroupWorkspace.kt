package app.androidrik.rikkahub.data.model

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
enum class GroupWorkspacePermission { READ, WRITE, SHELL, LINUX }

fun GroupChatConfig.workspaceFor(id: Uuid): Set<GroupWorkspacePermission> =
    workspacePermissions.intersect(members.firstOrNull { it.assistantId == id }?.workspacePermissions.orEmpty())

data class GroupFileEntry(val path: String, val bytes: Long, val sha256: String)
data class GroupFileSnapshot(val path: String, val content: String, val sha256: String)
