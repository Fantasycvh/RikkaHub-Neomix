package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.rikkahub.data.files.SkillMetadata
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.workspace.ExecutionScope
import app.androidrik.workspace.WorkspaceTaskNoticeTarget
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Select from the targets supporting this tool. Even a local-only tool must be explicit in a mixed session. */
internal class WorkspaceTargets(
    private val workspaces: List<BoundWorkspace>,
    private val selectable: Boolean,
) {
    fun resolve(input: JsonElement): BoundWorkspace {
        val args = input as? JsonObject ?: error("Expected a workspace tool argument object")
        val label = args["workspace"]
        val bound = if (label == null && !selectable) {
            workspaces.singleOrNull() ?: error("Workspace unavailable")
        } else {
            workspaces.singleOrNull { label == JsonPrimitive(it.label) }
                ?: error("Specify an unambiguous workspace from: ${workspaces.joinToString { it.label }}")
        }
        if (bound.entity.isRemote() && args["isolation_task_id"] != null && args["isolation_task_id"] != JsonNull) {
            error("isolation_task_id is only supported in a local workspace")
        }
        return bound
    }

    fun required(vararg keys: String) = if (selectable) listOf("workspace", *keys) else keys.toList()

    fun putWorkspaceProperty(builder: JsonObjectBuilder) {
        if (selectable) builder.putJsonObject("workspace") {
            put("type", "string")
            put("description", "Exact target workspace label including its ID suffix")
            putJsonArray("enum") { workspaces.forEach { add(it.label) } }
        }
    }

    private fun schemaFor(template: Tool): InputSchema.Obj {
        val schema = template.parameters() as InputSchema.Obj
        return schema.copy(
            properties = buildJsonObject {
                putWorkspaceProperty(this)
                schema.properties.forEach { (key, value) ->
                    val hint = when (key) {
                        "path" -> "Absolute path in the selected workspace (~/ also supported locally and on SSH)"
                        "cwd" -> "Directory relative to the selected workspace root"
                        "isolation_task_id" -> "Local only. Run in this isolated task's private workspace"
                        else -> null
                    }
                    if (hint == null || workspaces.size == 1) put(key, value)
                    else put(key, JsonObject(value.jsonObject + ("description" to JsonPrimitive(hint))))
                }
            },
            required = required(*schema.required.orEmpty().toTypedArray()),
        )
    }

    /** The same per-target closures enforce approval, scheduler locks, masking and execution. */
    fun route(tools: Map<String, Tool>, verify: suspend (BoundWorkspace) -> Unit = {}): Tool {
        val template = tools.values.first()
        fun target(input: JsonElement) = try {
            resolve(input)
        } catch (_: IllegalStateException) {
            null
        }
        return template.copy(
            description = if (workspaces.size > 1) template.sharedDescription() else template.description,
            parameters = if (selectable) ({ schemaFor(template) }) else template.parameters,
            needsApproval = { input -> target(input)?.let { tools.getValue(it.id).needsApproval(input) } ?: false },
            resourceAccess = if (tools.values.none { it.resourceAccess != null }) null else ({ input ->
                target(input)?.let { tools.getValue(it.id).resourceAccess?.invoke(input) }
            }),
            execute = { input ->
                val bound = resolve(input)
                verify(bound)
                tools.getValue(bound.id).execute(input)
            },
        )
    }
}

internal fun createWorkspaceTools(
    workspaces: List<BoundWorkspace>,
    workspaceRepository: WorkspaceRepository,
    turnOwner: ExecutionScope?,
    noticeTarget: WorkspaceTaskNoticeTarget?,
    sshSkills: List<SkillMetadata>,
): List<Tool> {
    val byTool = workspaces.flatMap { bound ->
        createBoundTools(
            bound, workspaceRepository, turnOwner, noticeTarget?.copy(workspaceId = bound.id), sshSkills,
            multiple = workspaces.size > 1,
        ).map { bound to it }
    }.groupBy { it.second.name }
    return byTool.values.map { entries ->
        val targets = WorkspaceTargets(entries.map { it.first }, selectable = workspaces.size > 1)
        targets.route(entries.associate { (bound, tool) -> bound.id to tool }) { bound ->
            val current = workspaceRepository.getById(bound.id)
            check(current != null && current.name == bound.entity.name && current.type == bound.entity.type &&
                current.sandboxConfig == bound.entity.sandboxConfig &&
                current.sshConfig == bound.entity.sshConfig && current.shellStatus == bound.entity.shellStatus &&
                current.toolApprovals == bound.entity.toolApprovals) {
                "Workspace changed. Refresh the available workspaces and retry."
            }
        }
    }
}

// A single host's absolute paths, default cwd or installed tools do not describe another target.
private fun Tool.sharedDescription(): String = when (name) {
    "workspace_read_file" -> "Read UTF-8 text or images. Use offset (1-based) and limit to page through large text. " +
        "Local workspaces also support PDF, DOCX, PPTX and EPUB extraction."
    "workspace_write_file" -> "Write UTF-8 text. Use expectedSha256 or expectedMtimeMs to guard against stale writes."
    "workspace_edit_file" -> "Replace old_text with new_text in a UTF-8 file. Match exactly once unless replace_all is true."
    "workspace_present_file" -> "Send a completed file as a visible chat card. On SSH use a regular file under the " +
        "workspace directory without symlinks. The user downloads it on demand."
    "workspace_shell" -> "Run a command in the chosen workspace. SSH commands run with the remote user's real permissions. " +
        "Check available interpreters before use."
    else -> description
}
