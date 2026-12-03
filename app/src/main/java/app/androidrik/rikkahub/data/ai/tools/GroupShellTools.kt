package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.files.GroupWorkspaceStore
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

data class GroupShellRequest(val command: String, val stdin: String, val timeoutSeconds: Int)
data class GroupShellResult(val exitCode: Int, val stdout: String, val stderr: String,
    val truncated: Boolean = false, val timedOut: Boolean = false, val utf8: Boolean = true)
internal typealias GroupShellExecutor = suspend (GroupShellRequest) -> GroupShellResult

internal fun createGroupShellTools(context: GroupChatContext, access: GroupToolAccess?, store: GroupWorkspaceStore?,
    executor: GroupShellExecutor?): List<Tool> {
    if (!context.workspaceEnabled || GroupWorkspacePermission.SHELL !in context.workspacePermissions) return emptyList()
    return listOf(Tool(name = "group_shell", description = """
        Run Android /system/bin/sh in a fresh isolated UID, with pipes, loops and system Toybox utilities.
        EVERY call requires user approval. No Linux rootfs, network permission, writable directory, private files, mounts or background tasks.
        Files are NOT mounted: stdin_path reads exactly one THIS-group UTF-8 file into stdin (requires READ).
        stdout_path saves complete UTF-8 stdout only on exit 0 without timeout/truncation (requires WRITE).
        Existing output files require their exact expected_sha256; omit it for a new file. Failed/stopped commands do not save output.
        Use stdin/stdout, not relative file commands. cwd=/, PATH=/system/bin; Python, Bash and installed packages are unavailable.
        timeout_seconds defaults to 15 (1–60); stdout limited to 64 KiB, stderr 16 KiB. Android 10+ required.
    """.trimIndent(), parameters = { InputSchema.Obj(buildJsonObject {
        listOf("command", "stdin_path", "stdout_path", "expected_sha256").forEach { key -> putJsonObject(key) { put("type", "string") } }
        putJsonObject("timeout_seconds") { put("type", "integer"); put("minimum", 1); put("maximum", 60) }
    }, required = listOf("command")) }, needsApproval = { true }, execute = { input ->
        val args = input.jsonObject
        val command = args.getValue("command").jsonPrimitive.content
        require(command.isNotBlank() && command.toByteArray().size <= 8192 && '\u0000' !in command) { "Shell 命令须为 1–8192 字节" }
        val timeout = args["timeout_seconds"]?.jsonPrimitive?.int ?: 15
        require(timeout in 1..60)
        val source = args["stdin_path"]?.jsonPrimitive?.content
        val destination = args["stdout_path"]?.jsonPrimitive?.content
        val expected = args["expected_sha256"]?.jsonPrimitive?.content
        require(expected == null || destination != null) { "expected_sha256 必须对应 stdout_path" }
        val needed = buildSet {
            add(GroupWorkspacePermission.SHELL)
            if (source != null) add(GroupWorkspacePermission.READ)
            if (destination != null) add(GroupWorkspacePermission.WRITE)
        }
        require(context.workspacePermissions.containsAll(needed)) { "本轮未授权 Shell 所需的文件权限" }
        suspend fun authorize() {
            val group = requireGroupToolAccess(context, access)
            require(group.workspaceEnabled && group.workspaceFor(context.speaker.assistantId).containsAll(needed)) { "群 Shell 或文件权限已撤销" }
            require(requireNotNull(access?.exists) { "缺少群 Shell 归属检查" }.invoke()) { "群聊已删除" }
        }
        authorize()
        val id = requireNotNull(context.conversationId)
        val files = requireNotNull(store)
        // Validate the approved destination/version before starting any command, and again at commit.
        if (destination != null) files.checkWriteVersion(id, destination, expected, ::authorize)
        val stdin = source?.let { files.read(id, it, ::authorize).content }.orEmpty()
        val result = coroutineScope {
            val running = async { requireNotNull(executor) { "隔离 Shell 不可用；需要 Android 10 或更高版本" }(GroupShellRequest(command, stdin, timeout)) }
            val watcher = launch { while (true) { delay(250); authorize() } }
            try { running.await() } finally { watcher.cancel() }
        }
        authorize(); currentCoroutineContext().ensureActive()
        val saved = if (destination != null && result.exitCode == 0 && !result.timedOut && !result.truncated && result.utf8)
            files.write(id, destination, result.stdout, expected, ::authorize) else null
        listOf(UIMessagePart.Text(buildJsonObject {
            put("scope", "this_group_only"); put("exit_code", result.exitCode); put("stdout", result.stdout); put("stderr", result.stderr)
            put("timed_out", result.timedOut); put("truncated", result.truncated); put("valid_utf8", result.utf8)
            put("output_saved", saved != null)
            saved?.let { put("path", it.path); put("sha256", it.sha256) }
        }.toString()))
    }))
}
