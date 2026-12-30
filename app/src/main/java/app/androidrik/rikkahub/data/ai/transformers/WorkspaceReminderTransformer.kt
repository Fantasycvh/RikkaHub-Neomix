package app.androidrik.rikkahub.data.ai.transformers

import app.androidrik.rikkahub.data.model.SandboxWorkspaceSettings
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.workspace.PackageMirrorCatalog
import app.androidrik.workspace.PackageMirrorSetup
import app.androidrik.workspace.WorkspaceLayout
import app.androidrik.rikkahub.data.ai.tools.BoundWorkspace
import app.androidrik.rikkahub.data.ai.tools.readyWorkspacesOf
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.file.Paths
import java.util.concurrent.ConcurrentHashMap

/**
 * Workspace 系统提示注入转换器
 *
 * 当助手绑定了一个 shell 已就绪的 workspace 时, 在系统提示词中追加一段引导,
 * 让模型了解 workspace 环境与 workspace_* 工具的使用方式。
 * 本地工作区同时读取 ~/.agents、/workspace 和会话当前目录中的 AGENTS.md 作为工作区指令。
 * 云沙箱只使用本地配置，避免探测触发计费。SSH 不读取 AGENTS.md, shell 与发行版读到一次后缓存 (见 [RemoteEnvironmentCache]),
 * 连不上时只注入一段说明, 不阻塞对话。
 */
class WorkspaceReminderTransformer(
    private val workspaceRepository: WorkspaceRepository,
) : InputMessageTransformer {
    private val remoteEnvironments = RemoteEnvironmentCache()

    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        val workspaces = workspaceRepository.readyWorkspacesOf(ctx.assistant, ctx.workspaceCwd)
        if (workspaces.isEmpty()) return messages
        val primaryId = ctx.assistant.workspaceId?.toString()
        if (workspaces.size == 1) {
            val single = workspaces.single()
            return messages.withPrompt(promptFor(single, primary = single.id == primaryId))
        }
        val local = workspaces.firstOrNull { !it.entity.isRemote() }
        val annotated = if (local == null) messages else messages.map { message ->
            if (message.parts.none { it is UIMessagePart.Tool }) return@map message
            message.copy(parts = message.parts.map { part ->
                if (part !is UIMessagePart.Tool) part else part.copy(output = part.output.map { output ->
                    if (output !is UIMessagePart.Text) output
                    else output.copy(text = labelSavedOutput(output.text, local.label))
                })
            })
        }
        // Probe independent SSH hosts concurrently, but keep the binding order in the prompt.
        // 界面只在主工作区里找链接指向的文件
        val prompts = coroutineScope {
            workspaces.map { bound -> async { promptFor(bound, primary = bound.id == primaryId) } }.awaitAll()
        }
        return annotated.withPrompt(buildString {
            appendLine("Multiple workspaces are available. Every workspace_* call requires the exact workspace label from the tool enum.")
            appendLine("Paths, permissions, instructions and task IDs apply only to the selected workspace. Never guess a target.")
            appendLine("Use isolation_task_id only locally. Use workspace_stage_skill only on SSH if available.")
            if (local != null) {
                appendLine("Full tool outputs saved under /tool_outputs/ can be read only in workspace \"${local.label}\".")
            } else {
                appendLine("App-local /tool_outputs/ files are not accessible on remote hosts.")
            }
            workspaces.forEachIndexed { index, bound ->
                appendLine()
                appendLine("Workspace label: ${bound.label}")
                appendLine(prompts[index])
            }
        })
    }

    private suspend fun promptFor(bound: BoundWorkspace, primary: Boolean): String {
        val (workspace, layout, cwd) = bound
        val workspaceId = bound.id
        if (workspace.isSandbox()) return buildSandboxWorkspacePrompt(bound, workspace.name, primary)
        return if (workspace.isSsh()) {
            val masker = workspaceRepository.pathMasker(workspace, layout)
            val environment = remoteEnvironments.get(workspaceId, workspace.sshConfig) {
                // shell 探测需要连接, 失败时不再读发行版, 以免再等一次超时
                RemoteEnvironment(
                    shell = workspaceRepository.rootfsShell(workspaceId),
                    distro = readDistroName(workspaceId),
                )
            }.getOrElse { e ->
                Log.w("WorkspaceReminder", "Workspace unreachable: $workspaceId", e)
                return buildUnreachablePrompt(workspace, layout, masker, e)
            }
            buildSshWorkspacePrompt(workspace, layout, masker, environment.shell, environment.distro, cwd, primary)
        } else {
            val masker = workspaceRepository.pathMasker(workspace, layout)
            buildWorkspacePrompt(
                workspace = workspace,
                primary = primary,
                shell = workspaceRepository.rootfsShell(workspaceId),
                distro = readDistroName(workspaceId),
                cwd = cwd?.let(masker::maskPath),
            ) + buildAgentsPrompt(workspaceId, cwd) +
                buildPackageMirrorPrompt(workspace.packageMirrorSetup())
        }
    }

    // 追加到第一条 system 消息; 若不存在则插入一条
    private fun List<UIMessage>.withPrompt(prompt: String): List<UIMessage> {
        val systemIndex = indexOfFirst { it.role == MessageRole.SYSTEM }
        return if (systemIndex >= 0) {
            toMutableList().apply {
                this[systemIndex] = this[systemIndex]
                    .appendText("\n\n$prompt")
                    .copy(isSynthetic = true)
            }
        } else {
            listOf(UIMessage.system(prompt).copy(isSynthetic = true)) + this
        }
    }

    private suspend fun buildAgentsPrompt(workspaceId: String, cwd: String?): String {
        // ProotShellRunner 将 HOME 固定为 /root；相对 PWD 按 /workspace 解析。
        val workingDirectory = Paths.get("/workspace")
            .resolve(cwd?.takeIf { it.isNotBlank() } ?: ".")
            .normalize()
        val paths = linkedSetOf(
            "/root/.agents/AGENTS.md",
            "/workspace/AGENTS.md",
            workingDirectory.resolve("AGENTS.md").toString(),
        )
        val instructions = paths.mapNotNull { path ->
            readRootfsText(workspaceId, path, MAX_AGENTS_BYTES)?.let { path to it }
        }
        if (instructions.isEmpty()) return ""
        return buildString {
            appendLine()
            appendLine()
            appendLine("<workspace_instructions>")
            appendLine("Follow the AGENTS.md instructions below.")
            instructions.forEach { (path, content) ->
                appendLine()
                appendLine("AGENTS.md source: $path")
                appendLine(content)
            }
            append("</workspace_instructions>")
        }
    }

    /**
     * 从 Rootfs 的 `os-release` 读发行版名（对齐上游 `298e2771`）。
     *
     * 为什么值得告诉模型：提示词本身**不含** bash/apt 字样，于是模型只能**猜**——它会按最常见
     * 的 Ubuntu + apt 写命令。遇到非 Debian 系的 Rootfs（用户自制的精简/Alpine 等）时，
     * `apt-get` 一律失败。告知实际发行版能把这轮试错省掉。
     */
    private suspend fun readDistroName(workspaceId: String): String? =
        OS_RELEASE_PATHS.firstNotNullOfOrNull { path ->
            readRootfsText(workspaceId, path, MAX_OS_RELEASE_BYTES)?.let(::parseOsReleaseName)
        }

    /** 读 Rootfs 内文本文件；不存在、过大或不可读一律返回 null（提示词其余部分不受影响）。 */
    private suspend fun readRootfsText(workspaceId: String, path: String, maxBytes: Long): String? =
        try {
            val size = workspaceRepository.rootfsFileSize(workspaceId, path)
            require(size <= maxBytes) { "$path exceeds $maxBytes bytes" }
            val content = ByteArrayOutputStream().use { output ->
                workspaceRepository.exportRootfsFile(workspaceId, path, output)
                output.toString(Charsets.UTF_8.name())
            }
            content.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("WorkspaceReminder", "Skipping workspace file: $path", e)
            null
        }

    private companion object {
        const val MAX_AGENTS_BYTES = 64L * 1024
        const val MAX_OS_RELEASE_BYTES = 16L * 1024
        val OS_RELEASE_PATHS = listOf("/etc/os-release", "/usr/lib/os-release")
    }
}

private val savedOutputLine = Regex("""(?m)^Full output saved to: /tool_outputs/\S+$""")

/** Annotate generated envelopes only, on the request copy. Persisted tool results keep their original form. */
internal fun labelSavedOutput(text: String, label: String): String {
    if (!text.startsWith("[Tool output truncated:") && !text.startsWith("[Context guard: output offloaded]") &&
        !text.startsWith(app.androidrik.rikkahub.data.ai.OVERFLOW_EVICTED_MARKER)) return text
    val line = savedOutputLine.find(text) ?: return text
    return text.replaceRange(line.range, "${line.value} in workspace \"$label\"")
}

/** 远程工作区提示词里描述的执行环境 */
internal data class RemoteEnvironment(val shell: String, val distro: String?)

/**
 * 按工作区缓存远程执行环境。
 *
 * 读一次要好几次网络往返, 而每一步请求都要构建提示词; 远程环境很少变化, 读到后就一直沿用, 直到连接配置改变。
 * 连不上的结果只保留 [failureTtlMillis]: 期间的后续步骤不必每步都等连接超时, 过期后再重新尝试。
 */
internal class RemoteEnvironmentCache(
    private val failureTtlMillis: Long = DEFAULT_FAILURE_TTL_MS,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private class Entry(val config: String?, val result: Result<RemoteEnvironment>, val loadedAt: Long)

    private val entries = ConcurrentHashMap<String, Entry>()

    suspend fun get(
        workspaceId: String,
        config: String?,
        load: suspend () -> RemoteEnvironment,
    ): Result<RemoteEnvironment> {
        entries[workspaceId]
            ?.takeIf { it.config == config && (it.result.isSuccess || now() - it.loadedAt < failureTtlMillis) }
            ?.let { return it.result }
        val result = try {
            Result.success(load())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        entries[workspaceId] = Entry(config, result, now())
        return result
    }

    private companion object {
        const val DEFAULT_FAILURE_TTL_MS = 60_000L
    }
}

/** 发行版名长度上限：内容取自 Rootfs 内的文件，拼进系统提示前必须设界。 */
private const val MAX_DISTRO_NAME_LENGTH = 80

/**
 * 从 `os-release` 内容解析发行版名：优先 `PRETTY_NAME`，其次 `NAME` + `VERSION_ID`。
 *
 * 内容来自 Rootfs 内的文件（**外部可写**）⇒ 拼进系统提示前去掉控制字符并截断长度，
 * 避免被塞进换行/转义把提示词结构搅乱。
 */
internal fun parseOsReleaseName(content: String): String? {
    val values = content.lineSequence()
        .map { it.trim() }
        .filter { !it.startsWith("#") && it.indexOf('=') > 0 }
        .associate { line ->
            // 键**也** trim：真实 os-release 写作 PRETTY_NAME="..."（无空格），但用户可手改
            // Rootfs 里的这个文件，`PRETTY_NAME = "..."` 这种写法不该解析不出（上游未 trim 键）
            // 值两侧的引号：`removeSurrounding` 处理成对引号；末尾 `trim` 兜住「值被换行截断、
            // 引号不成对」的情形（否则会把一个孤引号拼进系统提示）
            line.substringBefore('=').trim() to line.substringAfter('=')
                .trim()
                .removeSurrounding("\"")
                .removeSurrounding("'")
                .trim('"', '\'')
        }
    val name = values["PRETTY_NAME"]?.takeIf { it.isNotBlank() }
        ?: listOfNotNull(values["NAME"], values["VERSION_ID"]).joinToString(" ")
    return name.filterNot { it.isISOControl() }.trim().take(MAX_DISTRO_NAME_LENGTH).ifBlank { null }
}

private fun buildWorkspacePrompt(
    workspace: WorkspaceEntity,
    primary: Boolean,
    shell: String,
    distro: String?,
    cwd: String? = null,
): String = buildString {
    appendLine("<workspace>")
    appendLine("You have access to a persistent Linux workspace named \"${workspace.name}\", running in a sandboxed proot rootfs environment.")
    // 告知实际的 shell 与发行版：模型默认会按 Ubuntu + bash + apt 猜，遇到别的发行版就一路试错
    appendLine("- Shell: `$shell`. Commands run as root inside the Rootfs.")
    if (workspace.fastShell) {
        appendLine("- `workspace_shell` skips login profiles. Use absolute paths for tools installed outside the standard PATH.")
    }
    if (distro != null) {
        appendLine("- Distribution: $distro. Use that distribution's package manager and tools; do not assume another one.")
    }
    appendLine("- The workspace files area is mounted at `/workspace`. Use it as your working directory; files written there persist across turns of this conversation.")
    appendLine("- All paths passed to workspace tools must be absolute and inside the Rootfs (for example `/workspace/notes.md`).")
    appendLine("- Available tools:")
    appendLine("  - `workspace_read_file`: read file contents.")
    appendLine("  - `workspace_write_file` / `workspace_edit_file`: create files, or make precise edits to existing files.")
    appendLine("  - `workspace_shell`: run shell commands (the files area is mounted at /workspace).")
    appendLine("- Prefer `workspace_shell` for tasks that standard Unix tools handle well, and prefer `workspace_edit_file` for targeted edits over rewriting whole files.")
    appendLine(fileLinksLine("/workspace", canOpen = primary, showsImages = true))
    appendLine("- The skills directory is mounted at `/skills`. Each skill is a subdirectory `/skills/<skill-name>/` containing a `SKILL.md` (with `name` and `description` frontmatter) plus any supporting files. Read a skill's `SKILL.md` before using it, and follow its instructions.")
    appendLine("- Built-in skills shipped with the app are mounted at `/builtin_skills/<skill-name>/` with the same layout. Treat `/builtin_skills` as READ-ONLY: you may read files and run scripts there, but never modify, overwrite, or delete anything. A skill in `/skills` with the same name overrides the built-in one.")
    appendLine("- Files the user uploaded are mounted at `/upload`. Treat `/upload` as READ-ONLY: read uploaded files from `/upload/<file-name>`, but never modify, overwrite, or delete anything there. If you need to change an uploaded file, copy it into `/workspace` first and edit the copy.")
    val storageMounts = workspace.storageMountList()
    if (storageMounts.isNotEmpty()) {
        appendLine(
            "- The user mounted these directories from the phone's shared storage at the same paths, so files there are the user's real files (also visible to other apps). Be careful when modifying or deleting anything there:"
        )
        storageMounts.forEach { mount ->
            appendLine("  - `${mount.path}`")
        }
        // 实测: 共享存储 (FUSE) 拒绝建软链接, PRoot 的 link2symlink 用软链接模拟硬链接, 所以两种链接都会失败;
        // git 建硬链接失败后会改用重命名, 可以正常提交
        appendLine(
            "  These directories are on Android shared storage, which supports neither symbolic nor hard links. `ln` fails there with a permission error. Tools that rely on links (such as package managers that create symlinks) can break there, so run them in `/workspace` and copy the results back."
        )
    }
    if (!cwd.isNullOrBlank()) {
        appendLine("- Current working directory: `$cwd`. Use this as the default context for file operations and shell commands.")
    }
    append("</workspace>")
}

internal fun buildSshWorkspacePrompt(
    workspace: WorkspaceEntity,
    layout: WorkspaceLayout,
    masker: app.androidrik.rikkahub.data.ai.tools.WorkspacePathMasker,
    shell: String,
    distro: String?,
    cwd: String?,
    primary: Boolean = true,
): String = buildString {
    val address = workspace.sshSettings()?.let { "${it.username}@${it.host}" } ?: "the remote host"
    val displayWorkspaceDir = masker.maskPath(layout.workspaceDir)
    val displayCwd = cwd?.let(masker::maskPath)
    appendLine("<workspace>")
    appendLine("You have access to a persistent remote workspace named \"${workspace.name}\" on a real machine, reached over SSH as `$address`.")
    appendLine("- The workspace directory is `$displayWorkspaceDir`. Use it as your working directory; files written there persist across turns of this conversation.")
    appendLine("- All paths passed to workspace tools must be absolute paths (or `~/...` home-relative paths) on the remote machine (for example `$displayWorkspaceDir/notes.md`).")
    appendLine("- This is not a sandbox: commands run with the SSH user's real permissions and can affect other data and services on the machine. Avoid destructive or system-wide changes unless the user asks for them.")
    if (distro != null) {
        appendLine("- The remote operating system is $distro.")
    }
    appendShellLine(shell)
    appendSshSkillGuidance()
    appendLine("- Available tools:")
    appendLine("  - `workspace_read_file`: read file contents.")
    appendLine("  - `workspace_write_file` / `workspace_edit_file`: create files or make targeted edits directly over SFTP.")
    appendLine("  - When available, call `workspace_present_file` for each finished file the user should receive. Keep regular files under `$displayWorkspaceDir` without symlinks. The card downloads on demand, so leave the file in place.")
    appendLine("  - `workspace_shell`: run shell commands on the remote machine (defaults to the workspace directory).")
    appendLine("  - `workspace_run_background` / `workspace_task_status` / `workspace_kill_task`: run long-running commands in the background on the remote machine, inspect their stdout/stderr tail, or stop them.")
    appendLine("- Prefer `workspace_edit_file` for targeted edits over rewriting whole files, and use `workspace_run_background` for long builds, downloads, or scripts that should not block this turn.")
    appendLine(fileLinksLine(displayWorkspaceDir, canOpen = primary, showsImages = false))
    if (!displayCwd.isNullOrBlank()) {
        appendLine("- Current working directory: `$displayCwd`. Use this as the default context for file operations and shell commands.")
    }
    append("</workspace>")
}

private fun buildSandboxWorkspacePrompt(workspace: BoundWorkspace, name: String, primary: Boolean): String = buildString {
    val dir = workspace.layout.workspaceDir
    val keepsFiles = workspace.entity.sandboxSettings()?.autoPause ?: true
    appendLine("<workspace>")
    appendLine(
        "You have access to a Linux workspace named \"$name\", running in an isolated cloud sandbox. It is separate from the user's phone and computers, so you can install packages and experiment freely."
    )
    appendLine("- The workspace directory is `$dir`. Use it as your working directory.")
    appendLine(
        "- All paths passed to workspace tools must be absolute paths inside the sandbox (for example `$dir/notes.md`)."
    )
    appendLine(
        "- The sandbox starts when you first use a workspace tool, so do not call tools just to check on it: the user pays for the time it runs."
    )
    appendLine(
        if (keepsFiles) {
            "- It is paused after a few idle minutes and resumes on the next call with its files and running processes. While it is paused nothing runs, and servers in it are unreachable."
        } else {
            "- It is deleted after a few idle minutes together with all its files. Finish and deliver results in the same turn, and do not rely on files from earlier turns."
        }
    )
    appendLine(
        "- If a tool reports that the previous sandbox no longer exists, its files are lost. Tell the user, and recreate what is needed."
    )
    appendShellLine("/bin/bash")
    appendLine("- Available tools:")
    appendLine("  - `workspace_read_file`: read file contents.")
    appendLine(
        "  - `workspace_write_file` / `workspace_edit_file`: create files, or make precise edits to existing files."
    )
    appendLine("  - `workspace_shell`: run shell commands (defaults to the workspace directory).")
    appendLine(
        "- To keep a long-running process alive, redirect its output and detach it (`nohup cmd > out.log 2>&1 &`); without the redirection the call waits until it times out."
    )
    appendLine("- Local app directories including /skills, /builtin_skills and /tool_outputs are not mounted here. File cards and background task management are unavailable.")
    appendLine(fileLinksLine(dir, canOpen = primary, showsImages = false))
    workspace.entity.sandboxSettings()?.let { appendLine(sandboxPortsLine(it)) }
    val cwd = workspace.cwd
    if (!cwd.isNullOrBlank()) {
        appendLine(
            "- Current working directory: `$cwd`. Use this as the default context for file operations and shell commands."
        )
    }
    append("</workspace>")
}

/**
 * 告诉模型怎么在回复里引用工作区文件，要和界面实际支持的写法一致。
 *
 * @param canOpen 界面能否打开这个工作区里的文件，目前只有主工作区可以
 * @param showsImages 图片从宿主机文件加载，远程工作区没有本地文件，只能给链接
 */
internal fun fileLinksLine(dir: String, canOpen: Boolean, showsImages: Boolean): String {
    if (!canOpen) {
        return "- The user cannot open links to files in this workspace, so do not write any. Mention the file path as plain text instead."
    }
    val images = if (showsImages) {
        "Show images inline with `![description]($dir/chart.png)`."
    } else {
        "Images in this workspace cannot be shown inline, so link to them as well."
    }
    return "- To hand a file to the user, link to it in your reply with its absolute path, for example `[report.html]($dir/report.html)`. " +
        "The user can tap the link to open the file. " +
        "Put paths that contain spaces in angle brackets: `[my report](<$dir/my report.html>)`. $images"
}

internal fun sandboxPortsLine(settings: SandboxWorkspaceSettings): String = if (settings.publicAccess) {
    "- Only expose a server if the user requests it. A server listening on a port in the sandbox can be opened at `https://<port>-<sandbox host>`. " +
        "Get the host with `echo \$SANDBOX_HOST`, make the server listen on 0.0.0.0, and give the user the complete link. " +
        "Anyone who has the link can open it, so never serve secrets or an unprotected admin interface. " +
        "The link stops working about ${settings.idleMinutes} minutes after your last tool call, because visits do not keep the sandbox running. Tell the user this."
} else {
    "- Servers in the sandbox cannot be reached from outside it, so do not give the user links to them. " +
        "If the user wants to open one, tell them to turn on public port access in the settings of this workspace. " +
        "An existing sandbox has to be reset first, which deletes its files."
}

private fun buildUnreachablePrompt(
    workspace: WorkspaceEntity,
    layout: WorkspaceLayout,
    masker: app.androidrik.rikkahub.data.ai.tools.WorkspacePathMasker,
    error: Throwable,
): String =
    buildString {
        val address = workspace.sshSettings()?.let { "${it.username}@${it.host}" }
        val displayWorkspaceDir = masker.maskPath(layout.workspaceDir)
        val maskedError = error.message?.let(masker::maskText)
        appendLine("<workspace>")
        appendLine(
            "You are bound to a workspace named \"${workspace.name}\"" +
                (address?.let { " on `$it`" } ?: "") +
                " with directory `$displayWorkspaceDir`, but it is currently unreachable: $maskedError"
        )
        appendLine("- Workspace tools will fail until the connection is restored. If the user asks you to work in the workspace, tell them it is unreachable.")
        appendSshSkillGuidance()
        append("</workspace>")
    }

private fun StringBuilder.appendSshSkillGuidance() {
    appendLine("- User and built-in skills live in the app. Their directories are not mounted on the SSH host. Ignore local mount paths in skill instructions.")
    appendLine("- Use only available tools. Read enabled or user-selected skills with `use_skill` by name, adding a skill-relative `path` for linked text files. Reading requires no remote copy.")
    appendLine("- To create a reusable app skill use `save_skill`, or import one from GitHub with `install_skill`. Ask the user to enable it afterwards. Creating a remote folder will not register a skill.")
}

private fun StringBuilder.appendShellLine(shell: String) {
    if (shell.substringAfterLast('/') == "bash") {
        appendLine("- `workspace_shell` runs commands with `$shell`.")
    } else {
        appendLine("- `workspace_shell` runs commands with `$shell`, a POSIX shell. Bash is not installed, so avoid bash-only syntax such as arrays, here-strings (`<<<`) and brace expansion.")
    }
}

/**
 * 国内镜像源已配置时追加的提示词（仅本地 rootfs 工作区；SSH 工作区 packageMirrors 恒为空配置）。
 *
 * 光告诉模型「源换好了」不够：没被自动覆盖到的下载（GitHub Release 预编译二进制、
 * Maven 依赖等）依旧会卡住，模型容易因此报「环境不可用」。这里把「慢/连不上就先换国内源
 * 重试」写成可执行的指令，并给出各管理器的具体写法与备选站。
 */
internal fun buildPackageMirrorPrompt(setup: PackageMirrorSetup): String {
    if (!setup.active) return ""
    return buildString {
        appendLine()
        appendLine("<package_mirrors>")
        appendLine("This workspace's package managers already point at fast domestic (China) mirrors — keep them; never switch a working install back to official endpoints.")
        if (setup.aptRepoUrl.isNotBlank()) {
            appendLine("- apt: `${setup.aptRepoUrl}` (already rewritten in the sources list; run `apt-get update` before the first install of a session)")
        }
        if (setup.npmRegistry.isNotBlank()) {
            appendLine("- npm: `${setup.npmRegistry}` (already in `/root/.npmrc`, mirrors prebuilt binaries too)")
        }
        if (setup.pipIndexUrl.isNotBlank()) {
            appendLine("- pip: `${setup.pipIndexUrl}` (already in `/etc/pip.conf`)")
        }
        if (setup.goProxy.isNotBlank()) {
            appendLine("- Go: `GOPROXY=${setup.goProxy},direct` (already exported)")
        }
        appendLine("A slow, hanging or unreachable download is a mirror problem, NOT a broken environment — retry once against a domestic mirror (see redirects below) with a raised timeout; if it still fails, report the exact error to the user instead of retrying further.")
        appendLine("One-off redirects: GitHub release/archive hangs → prefix `https://gh-proxy.com/`; npm `--registry=https://registry.npmmirror.com`; pip `-i ${setup.pipIndexUrl.ifBlank { "https://pypi.tuna.tsinghua.edu.cn/simple" }}`; Maven/Gradle deps → add `maven.aliyun.com/repository/public`; Gradle wrapper → rewrite the host to `mirrors.cloud.tencent.com`; apt → swap the `URIs:` line in `/etc/apt/sources.list.d/ubuntu.sources` then `apt-get update` (other mirrors: ${otherAptMirrors(setup)}).")
        appendLine("The base image ships without `ca-certificates`: on TLS errors run `apt-get install -y ca-certificates` first, then retry.")
        append("</package_mirrors>")
    }
}

/** 备选 apt 站：从候选清单里取，排除当前已生效的主机。 */
private fun otherAptMirrors(setup: PackageMirrorSetup): String {
    val currentHost = runCatching { URI(setup.aptRepoUrl).host }.getOrNull()
    return PackageMirrorCatalog.APT_SITES
        .asSequence()
        .map { it.host.removePrefix("http://").removePrefix("https://") }
        .distinct()
        .filter { it != currentHost }
        .joinToString(", ") { "http://$it" }
}

private fun UIMessage.appendText(extra: String): UIMessage {
    val updatedParts = parts.toMutableList()
    val firstTextIndex = updatedParts.indexOfFirst { it is UIMessagePart.Text }
    if (firstTextIndex >= 0) {
        val text = updatedParts[firstTextIndex] as UIMessagePart.Text
        updatedParts[firstTextIndex] = text.copy(text = text.text + extra)
    } else {
        updatedParts.add(UIMessagePart.Text(extra))
    }
    return copy(parts = updatedParts)
}
