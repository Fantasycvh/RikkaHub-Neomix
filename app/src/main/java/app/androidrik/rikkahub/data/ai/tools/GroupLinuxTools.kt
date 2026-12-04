package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.files.GroupWorkspaceStore
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.service.GroupLinuxExecutor
import app.androidrik.rikkahub.service.GroupLinuxRequest
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal fun createGroupLinuxTools(context: GroupChatContext, access: GroupToolAccess?, files: GroupWorkspaceStore?,
    execute: GroupLinuxExecutor?, imageLabel: ((String) -> String?)? = null): List<Tool> {
    val image = context.linuxImageId ?: return emptyList()
    if (!context.workspaceEnabled || GroupWorkspacePermission.LINUX !in context.workspacePermissions) return emptyList()
    val label = imageLabel?.invoke(image) ?: "已选择的 Linux 镜像"
    return listOf(Tool(name = "group_linux", description = """
        Run /bin/sh or Python in a fresh, disposable i686 Linux guest ($label).
        EVERY invocation requires user approval. No host directories, private files, credentials or network access are provided.
        Optional stdin_path reads one THIS-group UTF-8 file into command stdin (requires READ).
        Optional stdout_path saves stdout to THIS-group files on exit 0 only, without timeout/truncation/invalid UTF-8 (requires WRITE).
        To replace an existing output file, provide its exact expected_sha256. Guest /workspace files are temporary and not host files.
        The image must already be installed by the user. Startup may take about a minute, with a separate 120-second startup deadline.
        timeout_seconds limits the command after startup: 1–120, default 30. stdout 64 KiB, stderr 16 KiB. Group discussion budgets may stop execution sooner.
    """.trimIndent(), parameters = { InputSchema.Obj(buildJsonObject {
        listOf("command", "stdin_path", "stdout_path", "expected_sha256").forEach { name -> putJsonObject(name) { put("type", "string") } }
        putJsonObject("timeout_seconds") { put("type", "integer"); put("minimum", 1); put("maximum", 120) }
    }, required = listOf("command")) }, needsApproval = { true }, executionTimeoutMillis = 330_000, execute = { input ->
        val args = input.jsonObject
        val command = args.getValue("command").jsonPrimitive.content
        require(command.isNotBlank() && command.toByteArray().size <= 8192 && '\u0000' !in command) { "命令须为 1–8192 字节" }
        val timeout = args["timeout_seconds"]?.jsonPrimitive?.int ?: 30
        require(timeout in 1..120)
        val source = args["stdin_path"]?.jsonPrimitive?.content
        val destination = args["stdout_path"]?.jsonPrimitive?.content
        val expected = args["expected_sha256"]?.jsonPrimitive?.content
        require(expected == null || destination != null) { "expected_sha256 必须对应 stdout_path" }
        val needed = buildSet {
            add(GroupWorkspacePermission.LINUX)
            if (source != null) add(GroupWorkspacePermission.READ)
            if (destination != null) add(GroupWorkspacePermission.WRITE)
        }
        require(context.workspacePermissions.containsAll(needed)) { "本轮未授权 Linux 所需文件权限" }
        suspend fun authorize() {
            val live = requireGroupToolAccess(context, access)
            require(live.workspaceEnabled && live.workspaceFor(context.speaker.assistantId).containsAll(needed)) { "群 Linux 或文件权限已撤销" }
            require(requireNotNull(access?.exists) { "缺少群归属检查" }.invoke()) { "群聊已删除" }
        }
        authorize()
        val id = requireNotNull(context.conversationId)
        val store = requireNotNull(files)
        if (destination != null) store.checkWriteVersion(id, destination, expected, ::authorize)
        val stdin = source?.let { store.read(id, it, ::authorize).content }.orEmpty()
        val result = coroutineScope {
            val running = async { requireNotNull(execute) { "Linux 运行器不可用" }(GroupLinuxRequest(image, command, stdin, timeout)) }
            val watcher = launch { while (true) { delay(250); authorize() } }
            try { running.await() } finally { watcher.cancel() }
        }
        authorize(); currentCoroutineContext().ensureActive()
        val saved = if (destination != null && result.exitCode == 0 && !result.timedOut && !result.truncated && result.utf8)
            store.write(id, destination, result.stdout, expected, ::authorize) else null
        listOf(UIMessagePart.Text(buildJsonObject {
            put("scope", "this_group_only"); put("environment", label); put("image_id", image)
            put("exit_code", result.exitCode); put("stdout", result.stdout); put("stderr", result.stderr)
            put("timed_out", result.timedOut); put("truncated", result.truncated); put("valid_utf8", result.utf8)
            put("output_saved", saved != null)
            saved?.let { put("path", it.path); put("sha256", it.sha256) }
        }.toString()))
    }))
}
