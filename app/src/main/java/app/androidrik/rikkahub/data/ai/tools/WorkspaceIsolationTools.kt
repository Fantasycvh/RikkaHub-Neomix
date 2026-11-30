package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.workspace.IsolatedWorkspaceTask
import kotlinx.serialization.json.*

internal fun createWorkspaceIsolationTool(id: String, repository: WorkspaceRepository): Tool = Tool(
    name = "workspace_isolation",
    description = "Create independent local task copies before parallel shell/subagent work. Each copy has private " +
        "working files, Rootfs, HOME, temporary files and user-space mounts; .git metadata is excluded. " +
        "Use isolation_task_id on workspace tools, or workspace_task_id when dispatching a subagent. " +
        "Actions: create(name), list, diff(task_id), merge(task_id), recover(task_id), discard(task_id). " +
        "Merge only publishes working-file changes after checking their original content versions; conflicts leave the main workspace unchanged. " +
        "Close task terminals and finish/stop task jobs before merging. Rootfs/mount edits are never merged. " +
        "Copies use disk space (up to 1 GiB initial copy, 4 tasks). This is filesystem separation, not a security boundary against hostile PRoot escape.",
    parameters = { InputSchema.Obj(buildJsonObject {
        put("action", buildJsonObject {
            put("type", "string")
            putJsonArray("enum") { listOf("create", "list", "diff", "merge", "recover", "discard").forEach { add(it) } }
        })
        put("name", buildJsonObject { put("type", "string"); put("description", "Name for a new isolated task") })
        put("task_id", buildJsonObject { put("type", "string"); put("description", "Isolated task id returned by create/list") })
    }, required = listOf("action")) },
    executionTimeoutMillis = 5 * 60_000L,
    needsApproval = { it.jsonObject["action"]?.jsonPrimitive?.content in setOf("merge", "recover", "discard") },
    execute = { args ->
        val input = args.jsonObject
        val taskId = input["task_id"]?.jsonPrimitive?.content.orEmpty()
        val result = when (val action = input["action"]?.jsonPrimitive?.content) {
            "create" -> taskJson(repository.createIsolatedTask(id, input["name"]?.jsonPrimitive?.content ?: error("name is required")))
            "list" -> buildJsonObject { put("tasks", JsonArray(repository.listIsolatedTasks(id).map(::taskJson))) }
            "diff" -> buildJsonObject {
                put("task_id", taskId)
                put("changes", JsonInstant.encodeToJsonElement(repository.isolatedTaskDiff(id, taskId)))
                put("preview", repository.isolatedTaskPreview(id, taskId))
            }
            "merge", "recover" -> {
                val merged = if (action == "merge") repository.mergeIsolatedTask(id, taskId) else repository.recoverIsolatedTask(id, taskId)
                buildJsonObject {
                    put("task_id", taskId); put("applied", merged.applied)
                    put("conflicts", JsonArray(merged.conflicts.map(::JsonPrimitive)))
                    if (merged.conflicts.isNotEmpty()) put("error", "Conflicting files were preserved. Review the main workspace changes before retrying.")
                }
            }
            "discard" -> { repository.discardIsolatedTask(id, taskId); buildJsonObject { put("discarded", taskId) } }
            else -> error("Unknown isolation action: $action")
        }
        listOf(UIMessagePart.Text(result.toString()))
    },
)

private fun taskJson(task: IsolatedWorkspaceTask) = buildJsonObject {
    put("task_id", task.id); put("name", task.name); put("state", task.state); put("createdAt", task.createdAt)
}

/** Routes an explicit task selection to a separately bound tool set; no mutable global cwd. */
internal fun withWorkspaceTaskSelection(
    tools: List<Tool>, id: String, repository: WorkspaceRepository,
    loadTaskTools: suspend (String) -> List<Tool>,
): List<Tool> = tools.map { original ->
    if (original.name == "workspace_isolation") return@map original
    suspend fun selected(args: JsonElement): Tool? {
        val taskId = args.jsonObject["isolation_task_id"]?.jsonPrimitive?.contentOrNull ?: return null
        val workspaceId = repository.isolatedTaskWorkspace(id, taskId)
        return loadTaskTools(workspaceId).first { it.name == original.name }
    }
    original.copy(
        parameters = {
            val schema = original.parameters() as? InputSchema.Obj
            schema?.copy(properties = buildJsonObject {
                schema.properties.forEach { (key, value) -> put(key, value) }
                put("isolation_task_id", buildJsonObject {
                    put("type", "string"); put("description", "Run in this isolated task's private workspace instead of the shared main workspace")
                })
            })
        },
        resourceAccess = { args ->
            val tool = selected(args)
            if (tool != null) tool.resourceAccess?.invoke(args)
            else if (original.resourceAccess != null) original.resourceAccess?.invoke(args)
            else if (original.concurrentSafe) app.androidrik.ai.core.ToolResourceAccess() else null
        },
        execute = { args -> (selected(args) ?: original).execute(args) },
    )
}
