package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.files.GroupWorkspaceStore
import app.androidrik.rikkahub.data.model.*
import kotlinx.serialization.json.*

internal fun createGroupWorkspaceTools(context: GroupChatContext, access: GroupToolAccess?, store: GroupWorkspaceStore?): List<Tool> {
    if (!context.workspaceEnabled || context.workspacePermissions.none { it == GroupWorkspacePermission.READ || it == GroupWorkspacePermission.WRITE }) return emptyList()
    val actions = buildList {
        if (GroupWorkspacePermission.READ in context.workspacePermissions) addAll(listOf("list", "read", "search"))
        if (GroupWorkspacePermission.WRITE in context.workspacePermissions) addAll(listOf("write", "delete"))
        if (context.workspacePermissions.containsAll(setOf(GroupWorkspacePermission.READ, GroupWorkspacePermission.WRITE))) add("edit")
    }
    return listOf(Tool(name = "group_workspace", description = """
        Work only in THIS group's independent file space. Relative paths only; no shell, mounts or assistant workspaces.
        list/read/search need READ; write/delete need WRITE; edit needs both. Writes always require user approval.
        read returns the full-file sha256 and a text window. Copy expected_sha256 exactly for existing files.
        New files omit expected_sha256 and cannot overwrite existing files. edit replaces one unique old_text.
        Limit: 128 files, 16 MiB total, 256 KiB per UTF-8 file. No hidden paths or symlinks.
    """.trimIndent(), parameters = { InputSchema.Obj(buildJsonObject {
        putJsonObject("action") { put("type", "string"); put("enum", JsonArray(actions.map(::JsonPrimitive))) }
        listOf("path", "content", "expected_sha256", "old_text", "new_text", "query").forEach { key -> putJsonObject(key) { put("type", "string") } }
        putJsonObject("offset") { put("type", "integer"); put("minimum", 0); put("description", "List entry offset or read text offset; defaults to 0") }
    }, required = listOf("action")) }, needsApproval = { it.jsonObject["action"]?.jsonPrimitive?.content in listOf("write", "edit", "delete") }, execute = { input ->
        val args = input.jsonObject; val action = args.getValue("action").jsonPrimitive.content
        require(action in actions) { "本轮未授权此文件操作" }
        val needed = if (action in listOf("write", "delete", "edit")) GroupWorkspacePermission.WRITE else GroupWorkspacePermission.READ
        suspend fun authorize() {
            val current = requireGroupToolAccess(context, access)
            require(current.workspaceEnabled && needed in current.workspaceFor(context.speaker.assistantId)) { "群工作区已关闭或权限已撤销" }
            if (action == "edit") require(GroupWorkspacePermission.READ in current.workspaceFor(context.speaker.assistantId))
            require(requireNotNull(access?.exists) { "缺少群工作区归属检查" }.invoke()) { "群聊已删除" }
        }
        authorize()
        val files = requireNotNull(store); val id = requireNotNull(context.conversationId)
        val path = args["path"]?.jsonPrimitive?.content.orEmpty()
        val offset = args["offset"]?.jsonPrimitive?.intOrNull ?: 0; require(offset >= 0)
        val result: JsonElement = when (action) {
            "list" -> {
                val entries = files.list(id, ::authorize)
                buildJsonObject { put("total", entries.size); putJsonArray("files") { entries.drop(offset).take(32).forEach { entry ->
                    add(buildJsonObject { put("path", entry.path); put("bytes", entry.bytes); put("sha256", entry.sha256) })
                } } }
            }
            "read" -> files.read(id, path, ::authorize).let { file -> buildJsonObject {
                put("path", file.path); put("sha256", file.sha256); put("total_characters", file.content.length)
                put("offset", offset); put("content", file.content.drop(offset).take(8000)); put("truncated", file.content.length.toLong() > offset.toLong() + 8000)
            } }
            "search" -> JsonArray(files.search(id, args.getValue("query").jsonPrimitive.content, ::authorize).map {
                buildJsonObject { put("path", it.first); put("preview", it.second) }
            })
            else -> {
                val version = args["expected_sha256"]?.jsonPrimitive?.contentOrNull
                val content = when (action) {
                    "delete" -> null
                    "edit" -> {
                        require(!version.isNullOrBlank()) { "编辑必须提供原文件 sha256" }
                        val file = files.read(id, path, ::authorize)
                        require(file.sha256 == version) { "文件已变化，请重新读取" }
                        val old = args.getValue("old_text").jsonPrimitive.content
                        require(old.isNotEmpty() && file.content.indexOf(old) >= 0 && file.content.indexOf(old) == file.content.lastIndexOf(old)) { "old_text 必须唯一匹配" }
                        file.content.replace(old, args.getValue("new_text").jsonPrimitive.content)
                    }
                    else -> args.getValue("content").jsonPrimitive.content
                }
                files.write(id, path, content, version, ::authorize)?.let { entry -> buildJsonObject {
                    put("path", entry.path); put("bytes", entry.bytes); put("sha256", entry.sha256)
                } } ?: buildJsonObject { put("deleted", true) }
            }
        }
        listOf(UIMessagePart.Text(buildJsonObject { put("scope", "this_group_only"); put("result", result) }.toString()))
    }))
}
