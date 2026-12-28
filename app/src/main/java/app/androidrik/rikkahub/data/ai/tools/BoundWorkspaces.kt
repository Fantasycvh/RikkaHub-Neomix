package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.workspaceIds
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.workspace.WorkspaceLayout
import app.androidrik.workspace.WorkspaceShellStatus

data class BoundWorkspace(
    val entity: WorkspaceEntity,
    val layout: WorkspaceLayout,
    /** 只有主工作区可以设置 */
    val cwd: String? = null,
) {
    val id: String get() = entity.id

    /**
     * 模型用来指代这个工作区的标识。带上 ID 是因为名称在改名或删除后可以被别的工作区使用，
     * 只用名称的话，历史消息和等待审批的调用会落到另一台机器上。
     */
    val label: String get() = "${entity.name}#${entity.id.take(LABEL_ID_LENGTH)}"
}

private const val LABEL_ID_LENGTH = 8
private val LABEL_ID_SUFFIX = Regex("#[0-9a-f]{$LABEL_ID_LENGTH}$")

fun workspaceNameOfLabel(label: String): String = label.replace(LABEL_ID_SUFFIX, "")

/** 主工作区在前。工具和系统提示都从这里取，保证两边一致。 */
suspend fun WorkspaceRepository.readyWorkspacesOf(
    assistant: Assistant,
    workspaceCwd: String?,
    workspaceOverrideId: String? = null,
): List<BoundWorkspace> {
    // An isolated task uses a synthetic ID and must never fall back to the parent bindings.
    val ids = workspaceOverrideId?.let { listOf(it) } ?: assistant.workspaceIds.map { it.toString() }
    return ids.mapNotNull { id ->
        val workspace = getById(id) ?: return@mapNotNull null
        val primary = workspaceOverrideId != null || id == assistant.workspaceId?.toString()
        if (!primary && !workspace.isRemote()) return@mapNotNull null
        if (workspace.shellStatus != WorkspaceShellStatus.READY.name) return@mapNotNull null
        if (workspace.isSandbox() && workspace.sandboxSettings()?.encryptedApiKey.isNullOrBlank()) return@mapNotNull null
        val layout = layout(workspace.id) ?: return@mapNotNull null
        BoundWorkspace(entity = workspace, layout = layout, cwd = workspaceCwd.takeIf { primary })
    }
}
