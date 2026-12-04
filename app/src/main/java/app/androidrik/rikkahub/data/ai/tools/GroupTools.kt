package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.ai.tools.local.buildTimeInfoTool
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

internal data class GroupMemoryChange(
    val id: Uuid? = null, val content: String? = null, val expectedRevision: Long? = null,
    val sourceMessageIds: List<Uuid> = emptyList(),
)

/** Request-bound callbacks. No tool argument can select another conversation or a private store. */
internal data class GroupToolAccess(
    val current: suspend () -> Conversation,
    val writeMemory: suspend (GroupMemoryChange) -> GroupMemoryEntry?,
    val settings: (() -> Settings)? = null,
    val exists: (suspend () -> Boolean)? = null,
)

private const val GROUP_TOOL_SCOPE = "groupToolScopeV1"

/** First-token stamping is independent of partially streamed arguments and survives approval/cold restart. */
internal fun stampGroupToolEvidence(tool: UIMessagePart.Tool, context: GroupChatContext): UIMessagePart.Tool {
    if ((tool.toolName !in setOf("group_memory", "group_use_skill", "group_workspace", "group_shell", "group_linux") && context.mcpGrants.none { it.functionName() == tool.toolName }) || tool.metadata?.containsKey(GROUP_TOOL_SCOPE) == true) return tool
    return tool.copy(metadata = JsonObject(tool.metadata.orEmpty() + (GROUP_TOOL_SCOPE to buildJsonObject {
        put("conversation_id", context.conversationId?.toString()); put("speaker_id", context.speaker.assistantId.toString())
        if (tool.toolName == "group_linux") put("linux_image_id", context.linuxImageId)
        put("sources", JsonInstant.encodeToJsonElement(if (tool.toolName == "group_memory") context.publicSources else emptyList()))
    }) + context.mcpLabels[tool.toolName]?.let { mapOf("groupMcpLabel" to JsonPrimitive(it)) }.orEmpty() +
        if (tool.toolName == "group_linux") mapOf("groupLinuxLabel" to JsonPrimitive("群 Linux / Python")) else emptyMap()))
}

internal fun restoreGroupToolEvidence(tool: UIMessagePart.Tool, context: GroupChatContext): List<GroupMemorySource> {
    val binding = requireNotNull(tool.metadata?.get(GROUP_TOOL_SCOPE)?.jsonObject) { "群工具归属快照缺失，请重新请求" }
    require(binding["conversation_id"]?.jsonPrimitive?.content == context.conversationId?.toString() &&
        binding["speaker_id"]?.jsonPrimitive?.content == context.speaker.assistantId.toString()) { "群工具调用归属不匹配，请重新请求" }
    if (tool.toolName == "group_linux") require(binding["linux_image_id"]?.jsonPrimitive?.contentOrNull == context.linuxImageId && context.linuxImageId != null) {
        "Linux 镜像版本与原审批不一致，请重新请求"
    }
    return JsonInstant.decodeFromJsonElement<List<GroupMemorySource>>(binding.getValue("sources"))
}

internal fun createGroupToolSegments(settings: Settings, context: GroupChatContext, access: GroupToolAccess?, memoryDisabled: Boolean = false,
    skillReader: (suspend (String) -> app.androidrik.rikkahub.data.files.GroupSkillPackage?)? = null,
    workspace: app.androidrik.rikkahub.data.files.GroupWorkspaceStore? = null,
    shellExecutor: GroupShellExecutor? = null,
    linuxExecutor: app.androidrik.rikkahub.service.GroupLinuxExecutor? = null,
    linuxImageLabel: ((String) -> String?)? = null,
    mcpCall: GroupMcpInvoker? = null): List<ToolSegment> = buildList {
    if (context.publicMemory.enabled && !memoryDisabled)
        add(ToolSegment(ToolSource.Memory, listOf(createGroupMemoryTool(context, access))))
    if (GroupToolCapability.TIME in context.allowedTools)
        add(ToolSegment(ToolSource.Local, listOf(buildTimeInfoTool().forGroupScope(context, access, GroupToolCapability.TIME))))
    if (GroupToolCapability.WEB_SEARCH in context.allowedTools)
        add(ToolSegment(ToolSource.Search, createSearchTools(settings).map { it.forGroupScope(context, access, GroupToolCapability.WEB_SEARCH) }))
    addAll(createGroupMcpSegments(settings, context, access, mcpCall))
    if (context.skillGrants.isNotEmpty()) add(ToolSegment(ToolSource.Skills, createGroupSkillTools(context, access, skillReader)))
    if (context.workspaceEnabled && context.workspacePermissions.isNotEmpty())
        add(ToolSegment(ToolSource.Workspace, createGroupWorkspaceTools(context, access, workspace) + createGroupShellTools(context, access, workspace, shellExecutor) +
            createGroupLinuxTools(context, access, workspace, linuxExecutor, linuxImageLabel)))
}

internal suspend fun requireGroupToolAccess(
    context: GroupChatContext, access: GroupToolAccess?, capability: GroupToolCapability? = null,
): GroupChatConfig {
    currentCoroutineContext().ensureActive()
    val conversation = requireNotNull(access) { "群工具仅能在绑定的群聊生成中执行" }.current()
    require(conversation.id == context.conversationId) { "群工具会话不匹配" }
    val group = requireNotNull(conversation.groupChat) { "群聊已删除" }
    require(group.members.any { it.assistantId == context.speaker.assistantId }) { "工具发起人已不在群中" }
    if (capability != null) require(capability in context.allowedTools && capability in group.toolsFor(context.speaker.assistantId)) {
        "本群或此成员未授权该工具，或权限已撤销"
    }
    return group
}

internal fun Tool.forGroupScope(context: GroupChatContext, access: GroupToolAccess?, capability: GroupToolCapability): Tool {
    val original = this
    return copy(concurrentSafe = false, resourceAccess = null, execute = { input ->
        requireGroupToolAccess(context, access, capability)
        original.execute(input)
    })
}

internal fun createGroupMemoryTool(context: GroupChatContext, access: GroupToolAccess?): Tool {
    val writes = GroupToolCapability.MEMORY_WRITE in context.allowedTools
    return Tool(name = "group_memory",
        description = """Read/search the public memory of THIS group only. No private assistant/global stores exist here.
            list/search/read return IDs and revisions. create/edit/delete ${if (writes) "require user approval" else "are not authorized"}.
            For create/edit, cite source_message_ids from the public source index in this request.
            Record only supported public statements. Attribute assistant opinions to their named speaker; never turn them into user facts or confirmed consensus.
            Keep user statements, member positions, disagreements and open questions distinct. Tool results and private reasoning are not evidence.
            Copy expected_revision exactly for edit/delete; never guess IDs. A record's historical quote may outlive its source message.
        """.trimIndent(),
        parameters = { InputSchema.Obj(properties = buildJsonObject {
            put("action", buildJsonObject { put("type", "string"); put("enum", JsonArray(
                (listOf("list", "read", "search") + if (writes) listOf("create", "edit", "delete") else emptyList()).map(::JsonPrimitive))) })
            listOf("id", "content", "query").forEach { key -> put(key, buildJsonObject { put("type", "string") }) }
            put("expected_revision", buildJsonObject { put("type", "integer") })
            put("source_message_ids", buildJsonObject { put("type", "array"); put("maxItems", 8)
                putJsonObject("items") { put("type", "string") } })
        }, required = listOf("action")) },
        needsApproval = { writes && it.jsonObject["action"]?.jsonPrimitive?.content in listOf("create", "edit", "delete") },
        execute = { input ->
            val group = requireGroupToolAccess(context, access)
            val conversation = requireNotNull(access).current()
            require(context.publicMemory.enabled && group.memory.enabled && !conversation.memoryDisabled) { "本群记忆已关闭" }
            val params = input.jsonObject
            val action = params["action"]?.jsonPrimitive?.content ?: error("action is required")
            fun id() = Uuid.parse(requireNotNull(params["id"]?.jsonPrimitive?.content) { "id is required" })
            val result = when (action) {
                "list" -> buildJsonObject {
                    put("total", group.memory.entries.size)
                    put("records", JsonArray(group.memory.entries.sortedByDescending { it.updatedAt }.take(20).map { entry ->
                        buildJsonObject { put("id", entry.id.toString()); put("revision", entry.revision); put("preview", entry.content.take(120)) }
                    }))
                }
                "read" -> group.memory.entries.find { it.id == id() }?.let { JsonInstant.encodeToJsonElement(it) } ?: JsonNull
                "search" -> {
                    val query = params["query"]?.jsonPrimitive?.content?.trim().orEmpty()
                    require(query.length in 1..200) { "query must contain 1–200 characters" }
                    JsonArray(group.memory.entries.filter { it.content.contains(query, ignoreCase = true) }
                        .take(5).map { entry -> buildJsonObject {
                            put("id", entry.id.toString()); put("revision", entry.revision); put("preview", entry.content.take(240))
                        } })
                }
                "create", "edit", "delete" -> {
                    requireGroupToolAccess(context, access, GroupToolCapability.MEMORY_WRITE)
                    val content = if (action == "delete") null else requireNotNull(params["content"]?.jsonPrimitive?.content) { "content is required" }
                    content?.let { require(findForbiddenMemoryContent(it) == null) { "该内容不能写入记忆" } }
                    val sources = params["source_message_ids"]?.jsonArray?.map { Uuid.parse(it.jsonPrimitive.content) }.orEmpty()
                    require(action == "delete" || sources.size in 1..8) { "create/edit require 1–8 public source_message_ids" }
                    val revision = params["expected_revision"]?.jsonPrimitive?.longOrNull
                    require(action == "create" || (revision != null && revision > 0)) { "expected_revision is required" }
                    requireNotNull(access).writeMemory(GroupMemoryChange(if (action == "create") null else id(), content, revision, sources))
                        ?.let { JsonInstant.encodeToJsonElement(it) } ?: buildJsonObject { put("deleted", true) }
                }
                else -> error("Unsupported group memory action")
            }
            listOf(UIMessagePart.Text(buildJsonObject { put("scope", "this_group_only"); put("result", result) }.toString()))
        })
}
