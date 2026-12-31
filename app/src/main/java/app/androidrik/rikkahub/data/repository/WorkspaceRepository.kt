package app.androidrik.rikkahub.data.repository

import app.androidrik.rikkahub.data.model.QWEN_MIN_IDLE_MINUTES
import app.androidrik.rikkahub.data.model.SandboxProvider
import app.androidrik.rikkahub.data.model.SandboxService
import app.androidrik.rikkahub.data.model.SandboxWorkspaceDraft
import app.androidrik.rikkahub.data.model.SandboxWorkspaceSettings
import app.androidrik.workspace.sandbox.validateSandboxAddress
import app.androidrik.workspace.sandbox.SandboxConnectionConfig
import app.androidrik.workspace.sandbox.SandboxDialect
import app.androidrik.workspace.sandbox.SandboxSessions
import app.androidrik.workspace.sandbox.SandboxStatus
import app.androidrik.workspace.sandbox.SandboxWorkspaceBackend
import android.net.Uri
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import app.androidrik.ai.core.ToolResourceAccess
import app.androidrik.rikkahub.data.ai.ToolResourceCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.model.SshJumpSettings
import app.androidrik.rikkahub.data.model.SshWorkspaceDraft
import app.androidrik.rikkahub.data.model.SshWorkspaceSettings
import app.androidrik.rikkahub.data.model.WorkspaceStorageMount
import app.androidrik.rikkahub.data.model.normalizeStorageMountPath
import app.androidrik.rikkahub.data.export.WorkspaceBatchResult
import app.androidrik.rikkahub.data.export.ExportTreeWriter
import app.androidrik.rikkahub.data.export.collectWorkspaceExportPlan
import app.androidrik.rikkahub.data.export.exportPlanToTree
import app.androidrik.rikkahub.data.export.writeWorkspaceZip
import app.androidrik.rikkahub.data.db.dao.WorkspaceDAO
import app.androidrik.rikkahub.data.sync.WorkspaceRestore
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.SecretCipher
import app.androidrik.workspace.PackageMirrorConfigurator
import app.androidrik.workspace.PackageMirrorOutcome
import app.androidrik.workspace.PackageMirrorSetup
import app.androidrik.workspace.RootfsInstallProgress
import app.androidrik.workspace.RootfsInstaller
import app.androidrik.workspace.WorkspaceBackend
import app.androidrik.workspace.WorkspaceCommandResult
import app.androidrik.workspace.WorkspaceFileEntry
import app.androidrik.workspace.WorkspaceSearchMatch
import app.androidrik.workspace.RootfsLineWindow
import app.androidrik.workspace.WorkspaceLayout
import app.androidrik.workspace.FastShell
import app.androidrik.workspace.WorkspaceManager
import app.androidrik.workspace.WorkspaceKillResult
import app.androidrik.workspace.WorkspaceShellStatus
import app.androidrik.workspace.WorkspaceStorageArea
import app.androidrik.workspace.WorkspaceTaskSnapshot
import app.androidrik.workspace.WorkspaceType
import app.androidrik.workspace.ssh.SshAuthType
import app.androidrik.workspace.ssh.SshConnectionConfig
import app.androidrik.workspace.ssh.SshJumpConfig
import app.androidrik.workspace.ssh.SshConnectionPool
import app.androidrik.workspace.ssh.SshProbeResult
import app.androidrik.workspace.RemoteShell
import app.androidrik.workspace.ssh.SshWorkspaceBackend
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import app.androidrik.rikkahub.data.model.withoutWorkspace
import app.androidrik.rikkahub.ui.components.ai.completion.WorkspaceCompletionProvider
import kotlin.uuid.Uuid

class WorkspaceRepository(
    private val dao: WorkspaceDAO,
    private val manager: WorkspaceManager,
    private val rootfsInstaller: RootfsInstaller,
    private val settingsStore: SettingsStore,
    private val sshPool: SshConnectionPool,
    private val sandboxSessions: SandboxSessions = sandboxSessions(dao, okhttp3.OkHttpClient()),
) {
    private val mirrorConfigurator = PackageMirrorConfigurator()
    private val fileAccess = ToolResourceCoordinator()
    private class TerminalGroup(val access: AutoCloseable, var users: Int = 1)
    private val terminalGroups = mutableMapOf<String, TerminalGroup>()
    private val terminalAdmission = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    suspend fun listIsolatedTasks(id: String): List<app.androidrik.workspace.IsolatedWorkspaceTask> = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().localFiles && !id.startsWith(ISOLATED_ID_PREFIX)) { "Task isolation requires a main local workspace" }
        manager.isolatedTasks.list(workspace.root)
    }

    suspend fun createIsolatedTask(id: String, name: String): app.androidrik.workspace.IsolatedWorkspaceTask {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().localFiles && !id.startsWith(ISOLATED_ID_PREFIX)) { "Task isolation requires a main local workspace" }
        withContext(Dispatchers.IO) { manager.isolatedTasks.withIdleWorkspace(workspace.root) {} }
        return withFileAccess(ToolResourceAccess(reads = workspaceAccess(id).writes)) {
            runInterruptible(Dispatchers.IO) {
                require(workspace.extraBindMounts().all { it.source.isDirectory }) { "A workspace mount is unavailable" }
                manager.isolatedTasks.create(id, workspace.root, name, manager.taskSourceMounts(workspace.extraBindMounts()))
            }
        }
    }

    suspend fun isolatedTaskWorkspace(id: String, taskId: String): String {
        val parent = getById(id) ?: error("Workspace not found: $id")
        val task = withContext(Dispatchers.IO) { manager.isolatedTasks.task(taskId) } ?: error("Isolated task not found: $taskId")
        require(task.parentWorkspaceId == id && task.parentRoot == parent.root) { "Task belongs to a different workspace" }
        return isolatedWorkspaceId(taskId)
    }

    suspend fun isolatedTaskDiff(id: String, taskId: String): List<app.androidrik.workspace.WorkspaceTaskChange> {
        isolatedTaskWorkspace(id, taskId)
        return runInterruptible(Dispatchers.IO) { manager.isolatedTasks.diff(taskId) }
    }

    suspend fun isolatedTaskPreview(id: String, taskId: String): String {
        isolatedTaskWorkspace(id, taskId)
        return runInterruptible(Dispatchers.IO) {
            buildString {
                for (change in manager.isolatedTasks.diff(taskId).take(100)) {
                    appendLine("${change.path}: ${change.before?.kind ?: "absent"} → ${change.after?.kind ?: "absent"}")
                    val before = manager.isolatedTasks.text(taskId, change.path, before = true)
                    val after = manager.isolatedTasks.text(taskId, change.path, before = false)
                    if (before != null || after != null) {
                        appendLine(app.androidrik.rikkahub.utils.generateUnifiedDiff(before.orEmpty(), after.orEmpty(), change.path).orEmpty())
                    }
                    if (length >= 60_000) { appendLine("预览已截断，请查看任务文件。"); break }
                }
            }.take(65_000).ifBlank { "没有工作文件变更。" }
        }
    }

    suspend fun mergeIsolatedTask(id: String, taskId: String): app.androidrik.workspace.WorkspaceTaskMergeResult {
        isolatedTaskWorkspace(id, taskId)
        val parent = getById(id) ?: error("Workspace not found: $id")
        withContext(Dispatchers.IO) { manager.isolatedTasks.withIdleWorkspace(parent.root) {} }
        var prepared: app.androidrik.workspace.WorkspaceIsolationStore.MergePlan? = null
        return try {
            val plan = runInterruptible(Dispatchers.IO) { manager.isolatedTasks.prepareMerge(taskId).also { prepared = it } }
            withFileAccess(ToolResourceAccess(writes = setOf(fileResourceKey(id, WorkspaceManager.ROOTFS_WORKSPACE_DIR)))) {
                runInterruptible(Dispatchers.IO) { manager.isolatedTasks.commitMerge(plan) }
            }.also { bumpFileMutation(id) }
        } finally { withContext(NonCancellable + Dispatchers.IO) { prepared?.close() } }
    }

    suspend fun recoverIsolatedTask(id: String, taskId: String): app.androidrik.workspace.WorkspaceTaskMergeResult {
        isolatedTaskWorkspace(id, taskId)
        val parent = getById(id) ?: error("Workspace not found: $id")
        withContext(Dispatchers.IO) { manager.isolatedTasks.withIdleWorkspace(parent.root) {} }
        return withFileAccess(ToolResourceAccess(writes = setOf(fileResourceKey(id, WorkspaceManager.ROOTFS_WORKSPACE_DIR)))) {
            runInterruptible(Dispatchers.IO) { manager.isolatedTasks.recover(taskId) }
        }.also { bumpFileMutation(id) }
    }

    suspend fun discardIsolatedTask(id: String, taskId: String) {
        isolatedTaskWorkspace(id, taskId)
        runInterruptible(Dispatchers.IO) { manager.isolatedTasks.discard(taskId) }
    }

    suspend fun acquireWorkspaceExecution(id: String): AutoCloseable {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        var acquired: AutoCloseable? = null
        return try {
            runInterruptible(Dispatchers.IO) {
                manager.isolatedTasks.acquireExecution(workspace.root).also {
                    acquired = it
                    if (idIsIsolated(id)) manager.isolatedTasks.refreshInputs(workspace.root)
                }
            }
        } catch (error: Throwable) { acquired?.close(); throw error }
    }

    suspend fun terminalMounts(workspace: WorkspaceEntity): List<app.androidrik.workspace.WorkspaceBindMount> = withContext(Dispatchers.IO) {
        if (idIsIsolated(workspace.id)) manager.isolatedTasks.mounts(workspace.root) else workspace.extraBindMounts()
    }

    /** Terminal tabs share a lease; AI file/shell calls wait until the last process exits. */
    suspend fun acquireTerminalExecution(id: String): AutoCloseable {
        val execution = acquireWorkspaceExecution(id)
        try {
            val admission = terminalAdmission.computeIfAbsent(id) { kotlinx.coroutines.sync.Mutex() }
            admission.lock()
            val group = try {
                val existing = synchronized(terminalGroups) { terminalGroups[id]?.also { it.users++ } }
                existing ?: TerminalGroup(fileAccess.acquire(workspaceAccess(id))).also {
                    synchronized(terminalGroups) { terminalGroups[id] = it }
                }
            } finally { admission.unlock() }
            val closed = java.util.concurrent.atomic.AtomicBoolean()
            return AutoCloseable {
                if (closed.compareAndSet(false, true)) {
                    execution.close()
                    val release = synchronized(terminalGroups) {
                        group.users--
                        if (group.users == 0) { terminalGroups.remove(id); true } else false
                    }
                    if (release) group.access.close()
                }
            }
        } catch (error: Throwable) { execution.close(); throw error }
    }

    fun idIsIsolated(id: String): Boolean = id.startsWith(ISOLATED_ID_PREFIX)

    suspend fun workspaceAccess(id: String): ToolResourceAccess {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        if (workspace.isRemote()) return ToolResourceAccess(writes = setOf("${workspace.type.lowercase()}/$id"))
        return withContext(Dispatchers.IO) {
            val mounts = if (idIsIsolated(id)) manager.isolatedTasks.mounts(workspace.root)
                else manager.taskSourceMounts(workspace.extraBindMounts())
            val paths = listOf(manager.workspaceDir(workspace.root)) + mounts.map { it.source }
            ToolResourceAccess(writes = paths.mapTo(mutableSetOf()) { "file/" + it.canonicalPath.replace('\\', '/') })
        }
    }

    /** Canonical host identity also joins aliases and mounts shared by different workspaces. */
    suspend fun fileResourceKey(id: String, path: String): String = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        if (workspace.isRemote()) {
            "${workspace.type.lowercase()}/$id/" + java.nio.file.Paths.get(path).normalize().toString().replace('\\', '/').trimStart('/')
        } else {
            val file = manager.rootfsFileIdentity(workspace.root, path, workspace.extraBindMounts())
            "file/" + file.canonicalPath.replace('\\', '/')
        }
    }

    suspend fun <T> withFileAccess(
        access: ToolResourceAccess,
        block: suspend () -> T,
    ): T = fileAccess.withAccess(access, block)

    fun listFlow(): Flow<List<WorkspaceEntity>> = dao.listFlow()

    // ---- 磁盘占用标注（列表/详情页展示，进程内缓存） ----

    /** 工作区 id → 最近一次计算的占用字节；进程内缓存，删除/重装 rootfs 时失效。 */
    private val diskSizeCache = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // 进程级文件变更版本号：工作区 @ 文件补全缓存据此按工作区精准失效。
    private val fileMutationVersions = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val nextFileVersion = java.util.concurrent.atomic.AtomicLong()

    // A scan started before deletion must not match a recreated workspace's version.
    fun fileMutationVersion(id: String): Long =
        fileMutationVersions.computeIfAbsent(id) { nextFileVersion.incrementAndGet() }

    internal fun bumpFileMutation(id: String) {
        fileMutationVersions.compute(id) { _, _ -> nextFileVersion.incrementAndGet() }
    }

    /**
     * 工作区占用的宿主磁盘大小（递归累加文件长度，Dispatchers.IO）。
     *
     * 仅本地工作区可算：SSH 工作区数据在远端，`du` 要占一条连接、
     * 且列表页逐行连 SSH 的成本不成比例（v1 不做）。缓存未命中时才走文件树，
     * [force] 供详情页显式刷新。
     */
    suspend fun diskSize(id: String, force: Boolean = false): Long? = withContext(Dispatchers.IO) {
        if (!force) diskSizeCache[id]?.let { return@withContext it }
        val workspace = getById(id) ?: return@withContext null
        if (workspace.type != WorkspaceType.LOCAL.name) return@withContext null
        // entity.root 是相对名（WorkspaceManager.workspaceDir = File(baseDir, root)），
        // 不能直接当路径用——直接 File(root).isDirectory 恒 false（真机实测踩过）
        val root = runCatching { manager.workspaceDir(workspace.root) }.getOrNull()
        if (root == null || !root.isDirectory) return@withContext null
        runCatching {
            root.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
        }.getOrNull()?.also { diskSizeCache[id] = it }
    }

    fun invalidateDiskSize(id: String) {
        diskSizeCache.remove(id)
    }


    suspend fun checkIntegrity() = withContext(Dispatchers.IO) {
        val workspaces = dao.getAll()
        for (workspace in workspaces) {
            // 文件不在本机的工作区（如远程）没有本地目录和 Rootfs
            if (!workspace.capabilities().localFiles) continue
            val dir = manager.workspaceDir(workspace.root)
            if (!dir.exists()) {
                // 目录缺失时不删除记录(例如恢复备份后工作区文件未随数据库一起恢复),
                // 仅标记为 BROKEN 以保留记录与助手绑定, 避免误删用户工作区
                Log.w(TAG, "Workspace directory missing, marking as broken: id=${workspace.id}, root=${workspace.root}")
                if (workspace.shellStatus != WorkspaceShellStatus.BROKEN.name) {
                    updateShellState(workspace.id, WorkspaceShellStatus.BROKEN.name)
                }
                continue
            }
            val statusName = workspace.shellStatus
            if ((statusName == WorkspaceShellStatus.READY.name || statusName == WorkspaceShellStatus.INSTALLING.name)
                && !manager.hasRootfs(workspace.root)
            ) {
                Log.w(TAG, "Rootfs missing, resetting shell status: id=${workspace.id}")
                updateShellState(workspace.id, WorkspaceShellStatus.DISABLED.name)
            }
        }
    }

    suspend fun getById(id: String): WorkspaceEntity? {
        if (!id.startsWith(ISOLATED_ID_PREFIX)) return dao.getById(id)
        val task = withContext(Dispatchers.IO) { manager.isolatedTasks.task(id.removePrefix(ISOLATED_ID_PREFIX)) } ?: return null
        val parent = dao.getById(task.parentWorkspaceId) ?: return null
        if (parent.root != task.parentRoot || parent.isRemote()) return null
        return parent.copy(id = id, root = task.id, name = "${parent.name} / ${task.name}", storageMounts = "[]",
            shellStatus = if (manager.hasRootfs(task.id)) WorkspaceShellStatus.READY.name else WorkspaceShellStatus.DISABLED.name)
    }

    /** 任务中心：后台命令快照只有 root，跳工作区详情前用它反查 id。 */
    suspend fun getByRoot(root: String): WorkspaceEntity? =
        if (app.androidrik.workspace.WorkspaceIsolationStore.isTaskRoot(root)) getById(isolatedWorkspaceId(root))
        else withContext(Dispatchers.IO) { dao.getByRoot(root) }

    suspend fun registerRestored(root: String, name: String): Boolean = withContext(Dispatchers.IO) {
        if (name.isBlank() || !WorkspaceRestore.canRegister(manager.workspaceDir(root)) || manager.hasRootfs(root)) {
            return@withContext false
        }
        val now = System.currentTimeMillis()
        dao.registerRestored(WorkspaceEntity(
            id = Uuid.random().toString(), name = name.trim(), root = root, createdAt = now, updatedAt = now,
        ))
    }

    suspend fun create(name: String): WorkspaceEntity {
        val id = Uuid.random().toString()
        val now = System.currentTimeMillis()
        val finalName = name.trim().ifBlank { "Workspace" }
        if (isNameTaken(finalName, excludeId = null)) throw WorkspaceNameTakenException(finalName)
        val workspace = WorkspaceEntity(
            id = id,
            name = finalName,
            root = id,
            createdAt = now,
            updatedAt = now,
            lastAccessAt = null,
        )
        manager.ensureWorkspace(workspace.root)
        dao.upsert(workspace)
        return workspace
    }

    /** 用一条临时连接测试 SSH 配置；[id] 不为空时，表单里留空的凭据沿用该工作区已保存的值 */
    suspend fun probeSsh(id: String?, draft: SshWorkspaceDraft): SshProbeResult {
        val previous = id?.let { dao.getById(it)?.sshSettings() }
        return runInterruptible(Dispatchers.IO) {
            sshPool.probe(draft.toSettings(previous).toConnectionConfig())
        }
    }

    /** 新建（[id] 为 null）或更新 SSH 工作区 */
    suspend fun saveSsh(id: String?, draft: SshWorkspaceDraft): WorkspaceEntity {
        val existing = id?.let { dao.getById(it) ?: error("Workspace not found: $it") }
        require(existing == null || existing.isSsh()) { "Not an SSH workspace: $id" }
        val finalName = draft.name.trim().ifBlank { "Workspace" }
        if (isNameTaken(finalName, excludeId = id)) throw WorkspaceNameTakenException(finalName)
        val settings = withContext(Dispatchers.IO) { draft.toSettings(existing?.sshSettings()) }
        val now = System.currentTimeMillis()
        val config = JsonInstant.encodeToString(settings)
        val workspace = if (existing != null) {
            check(dao.updateSsh(existing.id, finalName, config, now) == 1) { "Workspace not found: $id" }
            bumpFileMutation(existing.id)
            dao.getById(existing.id) ?: error("Workspace not found: $id")
        } else {
            val newId = Uuid.random().toString()
            WorkspaceEntity(
                id = newId,
                name = finalName,
                root = newId,
                // 远程工作区不需要安装 Rootfs, 视为 shell 已就绪
                shellStatus = WorkspaceShellStatus.READY.name,
                createdAt = now,
                updatedAt = now,
                type = WorkspaceType.SSH.name,
                sshConfig = config,
            ).also { dao.upsert(it) }
        }
        try {
            withContext(Dispatchers.IO) { sshPool.close(workspace.id) }
        } finally {
            // A scan could have used the previous connection between the DB write and pool close.
            bumpFileMutation(workspace.id)
            WorkspaceCompletionProvider.evictWorkspace(workspace.id)
        }
        return workspace
    }

    suspend fun probeSandbox(id: String?, draft: SandboxWorkspaceDraft) {
        val previous = id?.let { dao.getById(it)?.sandboxSettings() }
        runInterruptible(Dispatchers.IO) {
            sandboxSessions.verify(draft.toSettings(previous).toConnectionConfig())
        }
    }

    suspend fun saveSandbox(id: String?, draft: SandboxWorkspaceDraft): WorkspaceEntity {
        val existing = id?.let { dao.getById(it) ?: error("Workspace not found: $it") }
        require(existing == null || existing.isSandbox()) { "Not a sandbox workspace: $id" }
        val finalName = draft.name.trim().ifBlank { "Workspace" }
        if (isNameTaken(finalName, excludeId = id)) throw WorkspaceNameTakenException(finalName)
        val now = System.currentTimeMillis()
        if (existing != null) return updateSandbox(existing, finalName, draft, now)

        val settings = withContext(Dispatchers.IO) { draft.toSettings(previous = null) }
        val newId = Uuid.random().toString()
        return WorkspaceEntity(
            id = newId,
            name = finalName,
            root = newId,
            // 首次使用时才创建 sandbox, 不需要安装, 视为 shell 已就绪
            shellStatus = WorkspaceShellStatus.READY.name,
            createdAt = now,
            updatedAt = now,
            type = WorkspaceType.SANDBOX.name,
            sandboxConfig = JsonInstant.encodeToString(settings),
        ).also { dao.upsert(it) }
    }

    private suspend fun updateSandbox(
        existing: WorkspaceEntity,
        name: String,
        draft: SandboxWorkspaceDraft,
        now: Long,
    ): WorkspaceEntity = runInterruptible(Dispatchers.IO) {
        val previous = existing.sandboxSettings()
        val settings = draft.toSettings(previous)
        val config = JsonInstant.encodeToString(settings)
        // 可能正在创建 sandbox, 等它结束后再判断能不能改
        sandboxSessions.exclusive(existing.id) {
            check(dao.getSandboxConfig(existing.id) == existing.sandboxConfig) { "Sandbox configuration changed" }
            // 这些只在创建时生效, 换了服务商还会找不到原来的 sandbox, 留下没人管的
            if (dao.getSandboxId(existing.id) != null && previous != null && !settings.sameSandboxAs(previous)) {
                throw SandboxLockedException()
            }
            check(dao.updateSandbox(existing.id, name, config, now) > 0) { "Workspace not found: ${existing.id}" }
            bumpFileMutation(existing.id)
        }
        existing.copy(name = name, sandboxConfig = config, updatedAt = now, sandboxId = dao.getSandboxId(existing.id))
    }

    suspend fun sandboxStatus(id: String): SandboxStatus = withSandbox(id) { sandboxSessions.status(id, it) }

    suspend fun pauseSandbox(id: String) = withSandbox(id) { sandboxSessions.pause(id, it) }

    suspend fun resetSandbox(id: String) = withSandbox(id) { sandboxSessions.kill(id, it) }

    private suspend fun <T> withSandbox(id: String, block: (SandboxConnectionConfig) -> T): T {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        return runInterruptible(Dispatchers.IO) { block(workspace.sandboxConnection()) }
    }

    suspend fun rename(id: String, name: String): Boolean {
        val workspace = getById(id) ?: return false
        val finalName = name.trim().ifBlank { workspace.name }
        if (isNameTaken(finalName, excludeId = id)) throw WorkspaceNameTakenException(finalName)
        val updated = dao.updateName(id, finalName, System.currentTimeMillis()) == 1
        if (updated) bumpFileMutation(id)
        return updated
    }

    /** 名字是否已被其他 workspace 占用（trim 后精确匹配，排除 [excludeId] 自身） */
    suspend fun isNameTaken(name: String, excludeId: String?): Boolean {
        val target = name.trim()
        return dao.getAll().any { it.id != excludeId && it.name.trim() == target }
    }

    /** 设置工作区的单次读取上限（字节）；非正值忽略（用 `DEFAULT_MAX_READ_FILE_BYTES`） */
    suspend fun setMaxReadFileBytes(id: String, bytes: Long): Boolean {
        if (bytes <= 0) return false
        return dao.updateMaxReadFileBytes(id, bytes, System.currentTimeMillis()) == 1
    }

    suspend fun setToolApproval(id: String, toolName: String, needsApproval: Boolean): Boolean =
        dao.setToolApproval(id, toolName, needsApproval)

    suspend fun setShellBlockRules(
        id: String,
        rules: List<app.androidrik.rikkahub.data.ai.tools.ShellCommandBlockRule>,
    ): Boolean {
        val normalized = rules.map { rule ->
            val trimmedPattern = rule.pattern.trim()
            val error = app.androidrik.rikkahub.data.ai.tools.validateShellBlockRule(trimmedPattern, rule.kind)
            require(error == null) { error ?: "Invalid block rule" }
            rule.copy(pattern = trimmedPattern, note = rule.note.trim())
        }
        return dao.updateShellBlockRules(id, JsonInstant.encodeToString(normalized), System.currentTimeMillis()) == 1
    }

    suspend fun installRootfs(
        id: String,
        url: String,
        onProgress: (RootfsInstallProgress) -> Unit = {},
    ): Boolean {
        val workspace = getById(id) ?: return false
        require(workspace.capabilities().rootfs) { "Rootfs is not available for ${workspace.type} workspaces" }
        return withFileAccess(workspaceAccess(id)) {
        updateShellState(workspace, WorkspaceShellStatus.INSTALLING.name)
        try {
            // runInterruptible 让协程取消转成线程中断, 打断 install 内阻塞的下载/解压循环
            runInterruptible(Dispatchers.IO) {
                rootfsInstaller.install(workspace.root, url, onProgress)
            }
            updateShellState(workspace, WorkspaceShellStatus.READY.name)
            // rootfs 重装会整体替换占用内容，占用缓存必须失效
            diskSizeCache.remove(id)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                restoreShellState(workspace)
            }
            throw e
        } catch (e: InterruptedException) {
            withContext(NonCancellable) {
                restoreShellState(workspace)
            }
            throw CancellationException("Rootfs install cancelled").also { it.initCause(e) }
        } catch (e: Throwable) {
            Log.e(TAG, "installRootfs failed: workspace=${workspace.id}, root=${workspace.root}, url=$url", e)
            updateShellState(workspace, WorkspaceShellStatus.BROKEN.name)
            throw e
        }
        // 重新安装会换掉整个 rootfs，之前写进去的镜像配置随之消失，
        // 摘要不清空会让系统提示词继续告诉 AI「源已经配好」。
        clearPackageMirrors(workspace.id)
        true
        }
    }

    /**
     * 一键配置国内镜像源：并行测速→每个包管理器挑最快的一家→写进 rootfs。
     *
     * 写完后额外刷一次 apt 索引：新装的 rootfs 里 apt 连包列表都没有，只改源不 update，
     * AI 第一次 `apt-get install` 仍会失败。刷索引失败（比如离线）不抽销已写入的配置，
     * 因此结果里单独回传状态让 UI 区分。仅限本地 rootfs 工作区（SSH 工作区无 rootfs 可写）。
     */
    suspend fun configurePackageMirrors(id: String): PackageMirrorApplyResult {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().rootfs) { "Package mirrors require a local workspace" }
        require(manager.hasRootfs(workspace.root)) { "Rootfs is not installed" }
        val outcome = mirrorConfigurator.configure(manager.linuxDir(workspace.root))
        val (aptIndex, aptIndexDetail) = if (outcome.setup.aptRepoUrl.isNotBlank()) {
            refreshAptIndex(id)
        } else {
            AptIndexRefresh.SKIPPED to null
        }
        check(dao.updatePackageMirrors(id, JsonInstant.encodeToString(outcome.setup), System.currentTimeMillis()) == 1) {
            "Workspace not found: $id"
        }
        return PackageMirrorApplyResult(outcome, aptIndex, aptIndexDetail)
    }

    /** 清除记录里的镜像源摘要（rootfs 里的配置文件保留，重新安装时会回到默认源）。 */
    suspend fun clearPackageMirrors(id: String) {
        dao.updatePackageMirrors(id, JsonInstant.encodeToString(PackageMirrorSetup()), System.currentTimeMillis())
    }

    /** @return 索引刷新状态与失败原因文本 */
    private suspend fun refreshAptIndex(id: String): Pair<AptIndexRefresh, String?> = try {
        val result = executeCommand(id, APT_LOCK_RETRY_SNIPPET, timeoutMillis = APT_INDEX_TIMEOUT_MS)
        when {
            result.timedOut -> AptIndexRefresh.TIMEOUT to null
            result.exitCode != 0 -> {
                val detail = (result.stderr.ifBlank { result.stdout }).lines().lastOrNull()?.take(MAX_ERROR_DETAIL_CHARS)
                AptIndexRefresh.FAILED to (detail ?: "exit ${result.exitCode}")
            }

            else -> AptIndexRefresh.SUCCESS to null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AptIndexRefresh.FAILED to e.message
    }

    suspend fun listFiles(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): List<WorkspaceFileEntry> = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: return@withContext emptyList()
        runInterruptible { backendOf(workspace).listFiles(area, path) }
    }

    /**
     * 按文件名搜索（BFS 遍历 + limit），供侧滑文件面板等场景使用。
     *
     * 搜索 FILES 区（/workspace）；大小写不敏感，命中文件名（不含目录）；limit 防止超大 rootfs 拖垮查询。
     */
    suspend fun searchFilesByName(
        id: String,
        query: String,
        limit: Int = 80,
    ): List<WorkspaceFileEntry> = withContext(Dispatchers.IO) {
        if (query.trim().isEmpty()) return@withContext emptyList()
        val workspace = getById(id) ?: return@withContext emptyList()
        val backend = backendOf(workspace)
        searchFilesByNameBfs(query, limit) { dir ->
            runInterruptible { backend.listFiles(WorkspaceStorageArea.FILES, dir) }
        }
    }

    /**
     * glob/glob 检索（MineChat 二轮批次 5b）：FILES 区走 [WorkspaceManager] 的 **Kotlin 实现**
     * （glob 递归 + grep 逐行 regex，受 maxListEntries/maxSearchResults/512KB 每文件上限约束），
     * 不经 rootfs shell——镜像里有没有 rg 与此无关。
     */
    suspend fun globFiles(
        id: String,
        pattern: String,
        path: String = "",
    ): List<WorkspaceFileEntry> = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: return@withContext emptyList()
        require(workspace.capabilities().localFiles) { "Local file search is not available for ${workspace.type} workspaces" }
        runInterruptible { manager.glob(workspace.root, pattern, path) }
    }

    suspend fun grepFiles(
        id: String,
        query: String,
        path: String = "",
        regex: Boolean = false,
        ignoreCase: Boolean = true,
        includeGlob: String? = null,
    ): List<WorkspaceSearchMatch> = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: return@withContext emptyList()
        require(workspace.capabilities().localFiles) { "Local file search is not available for ${workspace.type} workspaces" }
        runInterruptible { manager.grep(workspace.root, query, path, regex, ignoreCase, includeGlob) }
    }

    suspend fun readText(
        id: String,
        path: String,
    ): String = readFromBackend(id) { it.readText(path) }

    suspend fun writeText(
        id: String,
        path: String,
        text: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry {
        val absolute = (layout(id) ?: error("Workspace not found: $id"))
            .absolutePath(WorkspaceStorageArea.FILES, path)
        val key = fileResourceKey(id, absolute)
        return withFileAccess(ToolResourceAccess(writes = setOf(key))) {
            withBackend(id) { it.writeText(path, text, overwrite) }
        }.also { bumpFileMutation(id) }
    }

    /**
     * 读取文本用于应用内预览/编辑, 支持两个存储区.
     * FILES 区走 [WorkspaceManager.readText] (自带大小保护); LINUX 区通过 exportFile 读入内存,
     * 因此这里对 LINUX 区显式做大小限制, 避免大文件撑爆内存.
     */
    suspend fun readTextForPreview(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): String = readFromBackend(id) { backend ->
        when (area) {
            WorkspaceStorageArea.FILES -> backend.readText(path)
            WorkspaceStorageArea.LINUX -> {
                val size = backend.fileSize(area, path)
                require(size <= MAX_PREVIEW_BYTES) {
                    "文件过大, 无法预览 (${size} bytes)"
                }
                ByteArrayOutputStream().use { out ->
                    backend.exportFile(area, path, out)
                    out.toString(Charsets.UTF_8.name())
                }
            }
        }
    }

    internal suspend fun presentSshFile(id: String, source: String, path: String): WorkspaceFileEntry {
        val workspace = requireNotNull(getById(id))
        require(workspace.sshDeliverySource() == source) { "SSH workspace changed" }
        return runInterruptible(Dispatchers.IO) { (backendOf(workspace) as SshWorkspaceBackend).presentedFile(path) }
    }

    internal suspend fun downloadSshFile(
        file: SshFileDelivery,
        output: OutputStream,
        onProgress: (Long) -> Unit,
    ) {
        val workspace = requireNotNull(getById(file.workspaceId))
        require(workspace.sshDeliverySource() == file.source) { "SSH workspace changed" }
        val layout = SshWorkspaceBackend.layoutOf(requireNotNull(workspace.sshSettings()).remoteDir)
        val path = pathMasker(workspace, layout).expandPath(file.path)
        val access = ToolResourceAccess(reads = setOf(fileResourceKey(workspace.id, path)))
        withFileAccess(access) {
            val current = requireNotNull(getById(file.workspaceId))
            require(current.sshDeliverySource() == file.source) { "SSH workspace changed" }
            val coroutine = currentCoroutineContext()
            runInterruptible(Dispatchers.IO) {
                val backend = backendOf(current) as SshWorkspaceBackend
                backend.downloadPresentedFile(path, file.sizeBytes, file.updatedAt, output) {
                    coroutine.ensureActive()
                    onProgress(it)
                }
            }
        }
    }

    /** Keep this transfer on the selected SSH backend even if the workspace is edited during the turn. */
    internal suspend fun stageSkillFiles(workspace: WorkspaceEntity, files: Map<String, ByteArray>): String =
        withFileAccess(workspaceAccess(workspace.id)) {
            withContext(Dispatchers.IO) {
                val current = getById(workspace.id)
                require(current != null && current.isSsh() && current.sshConfig == workspace.sshConfig &&
                    current.shellStatus == WorkspaceShellStatus.READY.name) { "SSH workspace changed or unavailable" }
                val backend = backendOf(current) as SshWorkspaceBackend
                backend.stageSkillFiles(files)
            }
        }

    suspend fun createDirectory(
        id: String,
        area: WorkspaceStorageArea,
        parentPath: String,
        name: String,
    ): WorkspaceFileEntry {
        val folderName = normalizeNewFolderName(name)
        val base = parentPath.trim('/')
        val relativePath = if (base.isEmpty()) folderName else "$base/$folderName"
        return withAreaMutation(id, area, listOf(relativePath)) {
            it.createDirectory(area, relativePath)
        }
    }

    suspend fun importFile(
        id: String,
        area: WorkspaceStorageArea,
        destinationPath: String,
        fileName: String,
        inputStream: InputStream,
    ): WorkspaceFileEntry = withAreaMutation(id, area, listOf(destinationPath)) {
        it.importFile(area, destinationPath, fileName, inputStream)
    }

    suspend fun renameFile(id: String, area: WorkspaceStorageArea, path: String, name: String): WorkspaceFileEntry =
        withContext(Dispatchers.IO) {
            val workspace = getById(id) ?: error("Workspace not found: $id")
            require(workspace.capabilities().localFiles) { "Rename is not available for ${workspace.type} workspaces" }
            val destination = path.substringBeforeLast('/', "").let { if (it.isBlank()) name else "$it/$name" }
            withAreaMutation(id, area, listOf(path, destination)) {
                manager.renameFile(workspace.root, path, name, area)
            }
        }

    /** Sequential, per-item failures; cancellation is never converted into a failed item. */
    suspend fun renameFiles(id: String, area: WorkspaceStorageArea, names: Map<String, String>): List<String> {
        val failed = mutableListOf<String>()
        for ((path, name) in names) {
            try {
                renameFile(id, area, path, name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed += "$path: ${error.message}"
            }
        }
        return failed
    }

    suspend fun fileSize(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): Long = readFromBackend(id) { it.fileSize(area, path) }

    suspend fun exportFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
        outputStream: OutputStream,
    ) = readFromBackend(id) { it.exportFile(area, path, outputStream) }

    /** 按 Rootfs 内绝对路径读取文件大小, 支持 /workspace、bind mount 与 Rootfs 内部路径 */
    suspend fun rootfsFileSize(
        id: String,
        path: String,
    ): Long = readFromBackend(id) { it.absoluteFileSize(path) }

    /**
     * 取 Rootfs 内文件的真实路径（给 PDF 等需要 `File` 的解析器；解析本身在调用方做，
     * 这样 workspace 模块不必认识文档格式）。
     *
     * 只有文件在本机的工作区才有真实路径；SSH 工作区由调用方按能力跳过。
     */
    suspend fun rootfsReadableFile(id: String, path: String): File = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().localFiles) {
            "Local file access is not available for ${workspace.type} workspaces"
        }
        manager.ensureWorkspace(workspace.root)
        manager.resolveReadableRootfsFile(workspace.root, path, workspace.extraBindMounts())
    }

    /**
     * 按行窗口读取 Rootfs 内文件。
     *
     * 本地工作区走流式读取；SSH 工作区没有本地 `File`，退化为按 backend 允许的大小整读后切窗口。
     */
    suspend fun readRootfsLineWindow(
        id: String,
        path: String,
        startLine: Long,
        limit: Int,
    ): RootfsLineWindow = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        if (workspace.capabilities().localFiles) {
            manager.ensureWorkspace(workspace.root)
            manager.readRootfsLineWindow(workspace.root, path, startLine, limit, workspace.extraBindMounts())
        } else {
            // 远程没有本地 File 可流式读：按绝对路径整读后再切窗口，
            // 上限沿用工作区的单次读取上限，避免窗口请求顺手把大文件全拉进内存。
            val backend = backendOf(workspace)
            val maxBytes = workspace.maxReadFileBytes.takeIf { it > 0 }
                ?: WorkspaceEntity.DEFAULT_MAX_READ_FILE_BYTES
            val size = backend.absoluteFileSize(path)
            require(size <= maxBytes) {
                "File is too large for a remote window read: $path (${size / 1024 / 1024}MB, " +
                    "max ${maxBytes / 1024 / 1024}MB). Use shell commands like sed or head instead."
            }
            val content = ByteArrayOutputStream(size.toInt()).use { output ->
                backend.exportAbsoluteFile(path, output)
                output.toString(Charsets.UTF_8.name())
            }
            val lines = content.lineSequence().toList()
            val from = (startLine - 1).coerceAtLeast(0).coerceAtMost(lines.size.toLong()).toInt()
            val window = lines.drop(from).take(limit)
            RootfsLineWindow(
                lines = window,
                moreLines = from + window.size < lines.size,
            )
        }
    }

    /**
     * Rootfs 内**实际可用**的 shell（`/bin/bash` 或回退 `/bin/sh`）。
     *
     * 系统提示与执行点共用它：模型按提示里的 shell 写命令，若这里与实际启动的不一致，
     * 命令会以「提示说 bash、实际起的是 sh」的方式莫名其妙地失败。
     */
    suspend fun rootfsShell(id: String): String = readFromBackend(id) { it.shell() }

    /** 环境内文件的最后修改时间（毫秒）；不存在或不是文件时返回 null（本地与 SSH 均支持写入冲突检测） */
    suspend fun rootfsFileMtime(
        id: String,
        path: String,
    ): Long? = readFromBackend(id) { it.absoluteFileMtime(path) }

    /** 按 Rootfs 内绝对路径导出文件内容, 支持 /workspace、bind mount 与 Rootfs 内部路径 */
    suspend fun exportRootfsFile(
        id: String,
        path: String,
        outputStream: OutputStream,
    ) = readFromBackend(id) { it.exportAbsoluteFile(path, outputStream) }

    /**
     * 选中集体量预览（文件数, 总字节）。**只读遍历**，供"导出前先提示"用。
     */
    suspend fun previewSelectionSize(
        id: String,
        area: WorkspaceStorageArea,
        basePath: String,
        selection: List<WorkspaceFileEntry>,
    ): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().localFiles) {
            "Batch export is not available for ${workspace.type} workspaces"
        }
        manager.ensureWorkspace(workspace.root)
        val (plan, _) = collectWorkspaceExportPlan(
            root = areaRootDir(workspace.root, area),
            selection = selection,
            basePath = basePath,
        )
        plan.fileCount to plan.totalBytes
    }

    /**
     * 批量导出为 **zip 单文档**（设计 `docs/design/design-workspace-multiselect-export.md` §六.1）。
     *
     * 遍历与写出都在 `data/export/WorkspaceExport.kt`（纯逻辑 + 流式写出，可单测），
     * 仓库只负责"把区域根目录交出去"。**不落临时文件**：直接写宿主给的 OutputStream。
     */
    suspend fun exportSelectionAsZip(
        id: String,
        area: WorkspaceStorageArea,
        basePath: String,
        selection: List<WorkspaceFileEntry>,
        outputStream: OutputStream,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): WorkspaceBatchResult = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().localFiles) {
            "Batch export is not available for ${workspace.type} workspaces"
        }
        manager.ensureWorkspace(workspace.root)
        val (plan, skipped) = collectWorkspaceExportPlan(
            root = areaRootDir(workspace.root, area),
            selection = selection,
            basePath = basePath,
        )
        val written = writeWorkspaceZip(outputStream, plan, onProgress)
        WorkspaceBatchResult.ofTree(
            succeeded = written,
            skippedNames = skipped,
            // zip 是"一个文档"：写出即成功；条目级问题只可能出现在遍历期（已计入 skipped）
            failedNames = emptyList(),
        )
    }

    /**
     * 批量导出到 **SAF 授权目录**（逐个写文件、保留原目录结构）。
     *
     * 遍历与写入规则都在 `data/export/WorkspaceExport.kt` 的 [exportPlanToTree] 里（writer 抽象，
     * **可用内存假实现完整单测**）；本层只做两件事：把区域根目录交出去、把 `DocumentFile` 适配成 writer。
     *
     * 与 zip 的差别不只是"多文件"：这里会出现**部分成功**（写了 7 个、第 8 个失败），
     * 所以要分别计"跳过/失败"并带上名字回给 UI（用户决议 §6.1）。
     */
    suspend fun exportSelectionToTree(
        id: String,
        area: WorkspaceStorageArea,
        basePath: String,
        selection: List<WorkspaceFileEntry>,
        tree: DocumentFile,
        /**
         * 把 SAF 文档写成流的通道。
         *
         * **为什么由调用方给**：`DocumentFile` 只有"建/找/删"这些结构操作，**没有写流**的 API
         * （1.0.x 连 `openOutputStream` 都没有）⇒ 写这一半必须走 `ContentResolver`，
         * 而仓库层没有 Context。与其把 Context 灌进数据层，不如让页面把这一小段能力传进来。
         */
        openOutputStream: (Uri) -> OutputStream?,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): WorkspaceBatchResult = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().localFiles) {
            "Batch export is not available for ${workspace.type} workspaces"
        }
        manager.ensureWorkspace(workspace.root)
        val (plan, skipped) = collectWorkspaceExportPlan(
            root = areaRootDir(workspace.root, area),
            selection = selection,
            basePath = basePath,
        )
        val result = exportPlanToTree(
            plan = plan,
            writer = DocumentFileTreeWriter(tree, openOutputStream),
            onProgress = onProgress,
        )
        // 遍历期的跳过（不在基目录下 / 选中后被删）与写入期的分档合并汇报
        result.copy(
            skipped = result.skipped + skipped.size,
            skippedNames = result.skippedNames + skipped,
        )
    }

    /**
     * `DocumentFile` → [ExportTreeWriter] 的适配层（生产实现；逻辑在 writer 抽象之外，故不需要单测）。
     *
     * mime 由扩展名派生：SAF 的 `createFile` 必须给 mime，未知一律 `application/octet-stream`。
     */
    private class DocumentFileTreeWriter(
        override val root: DocumentFile,
        private val openOutputStream: (Uri) -> OutputStream?,
    ) : ExportTreeWriter<DocumentFile> {
        override fun findChild(parent: DocumentFile, name: String): DocumentFile? = parent.findFile(name)

        override fun isDirectory(handle: DocumentFile): Boolean = handle.isDirectory

        override fun isFile(handle: DocumentFile): Boolean = handle.isFile

        override fun createDirectory(parent: DocumentFile, name: String): DocumentFile? =
            parent.createDirectory(name)

        override fun createFile(parent: DocumentFile, name: String): DocumentFile? =
            parent.createFile(mimeTypeOf(name), name)

        override fun openOutputStream(handle: DocumentFile): OutputStream? =
            openOutputStream(handle.uri)
    }

    suspend fun deleteFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
        recursive: Boolean,
    ): Boolean = withAreaMutation(id, area, listOf(path)) { it.deleteFile(area, path, recursive) }

    suspend fun moveFile(
        id: String,
        source: String,
        target: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().localFiles) { "Move is not available for ${workspace.type} workspaces" }
        manager.ensureWorkspace(workspace.root)
        withAreaMutation(id, WorkspaceStorageArea.FILES, listOf(source, target)) {
            manager.moveFile(workspace.root, source, target, overwrite)
        }
    }

    suspend fun setFastShell(id: String, enabled: Boolean) {
        check(dao.setFastShell(id, enabled, System.currentTimeMillis()) == 1) {
            "Local workspace not found: $id"
        }
    }

    suspend fun setShellCompatibilityMode(id: String, enabled: Boolean) {
        val workspace = getById(id) ?: return
        require(workspace.capabilities().rootfs) {
            "Shell compatibility mode is not available for ${workspace.type} workspaces"
        }
        dao.setShellCompatibilityMode(id, enabled, System.currentTimeMillis())
    }

    /**
     * 保存共享存储挂载列表, 路径规范化后按路径去重; 只对下次执行的命令和新开的终端生效。
     * 新加入的路径必须是可访问的目录, 已保存的路径不再校验, 这样 SD 卡拔出后仍能删除或修改其他条目。
     */
    suspend fun setStorageMounts(id: String, mounts: List<WorkspaceStorageMount>) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().rootfs) { "Storage mounts are only available for local workspaces" }
        val savedPaths = workspace.storageMountList().mapTo(HashSet()) { it.path }
        val normalized = mounts
            .map { it.copy(path = normalizeStorageMountPath(it.path)) }
            .distinctBy { it.path }
        withContext(Dispatchers.IO) {
            normalized.filterNot { it.path in savedPaths }.forEach { mount ->
                require(File(mount.path).isDirectory) {
                    "Folder does not exist, or all files access is not granted: ${mount.path}"
                }
            }
        }
        check(dao.updateStorageMounts(id, JsonInstant.encodeToString(normalized), System.currentTimeMillis()) == 1) {
            "Workspace not found: $id"
        }
        bumpFileMutation(id)
    }

    suspend fun executeCommand(
        id: String,
        command: String,
        cwd: String = "",
        timeoutMillis: Long = WorkspaceManager.DEFAULT_COMMAND_TIMEOUT_MS,
        stdin: ByteArray? = null,
        fromShellTool: Boolean = false,
    ): WorkspaceCommandResult = withFileAccess(workspaceAccess(id)) {
        executeFileCommand(id, command, cwd, timeoutMillis, stdin, fromShellTool)
    }

    /** Only for built-in file tools which already own the precise file access lease. */
    internal suspend fun executeFileCommand(
        id: String,
        command: String,
        cwd: String = "",
        timeoutMillis: Long = WorkspaceManager.DEFAULT_COMMAND_TIMEOUT_MS,
        stdin: ByteArray? = null,
        fromShellTool: Boolean = false,
    ): WorkspaceCommandResult {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        // runInterruptible 让协程取消转化为线程中断，从而打断阻塞的 Process.waitFor 并杀掉进程
        return try {
            runInterruptible(Dispatchers.IO) {
                backendOf(workspace, fromShellTool).executeCommand(command, cwd, timeoutMillis, stdin)
            }
        } finally {
            bumpFileMutation(id)
        }
    }

    /**
     * 启动后台命令（不阻塞对话轮）。任务表在 `WorkspaceManager` 内存里，进程重启即丢失。
     *
     * @param owner 启动方 scope（P3，本轮生成/run 的归属）。只用于
     *   [killBackgroundTasksByScope]：本轮被打断时把这一轮起的任务一起收掉。
     *   **不改并发上限、不改工具可见性**。
     */
    suspend fun startBackgroundCommand(
        id: String,
        command: String,
        cwd: String = "",
        owner: app.androidrik.workspace.ExecutionScope? = null,
        noticeTarget: app.androidrik.workspace.WorkspaceTaskNoticeTarget? = null,
    ): WorkspaceTaskSnapshot = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        require(workspace.capabilities().backgroundTasks) {
            "Background tasks are not available for ${workspace.type} workspaces"
        }
        if (workspace.isSsh()) {
            val sshBackend = backendOf(workspace) as SshWorkspaceBackend
            return@withContext manager.startExternalBackgroundCommand(
                root = workspace.root,
                command = command,
                cwd = cwd,
                launcher = sshBackend.backgroundLauncher(),
                owner = owner,
                noticeTarget = noticeTarget,
                onFinished = { bumpFileMutation(id) },
            )
        }
        manager.ensureWorkspace(workspace.root)
        val access = fileAccess.acquire(workspaceAccess(id))
        try {
            manager.startBackgroundCommand(
                workspace.root, command, cwd,
                shellCompatibilityMode = workspace.shellCompatibilityMode,
                owner = owner,
                noticeTarget = noticeTarget,
                extraMounts = workspace.extraBindMounts(),
                onFinished = {
                    try {
                        access.close()
                    } finally {
                        bumpFileMutation(id)
                    }
                },
            )
        } catch (error: Throwable) {
            access.close()
            throw error
        }
    }

    /**
     * 全部工作空间的后台任务快照流（P0 任务中心读模型）。
     *
     * 直接透传 [WorkspaceManager.backgroundTaskSnapshots]：任务表的变更源只有注册表，
     * 这里不再加一层轮询；任务卡自带 `root`，需要工作区名字时由 UI 侧按 root 映射。
     * 未配置后台启动器时是空流（不会抛错，任务中心照常显示另外两段）。
     */
    fun observePendingTaskTerminals() = manager.pendingTaskTerminals
    fun acknowledgeTaskTerminal(id: String) = manager.acknowledgeTaskTerminal(id)

    fun observeBackgroundTasks(): Flow<List<WorkspaceTaskSnapshot>> =
        manager.backgroundTaskSnapshots

    /** 该工作空间的后台任务列表（内存态，只含本次进程启动后创建的）。 */
    suspend fun listBackgroundTasks(id: String): List<WorkspaceTaskSnapshot> = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: return@withContext emptyList()
        if (!workspace.capabilities().backgroundTasks) return@withContext emptyList()
        manager.backgroundTasks(workspace.root)
    }

    suspend fun getBackgroundTask(id: String, taskId: String): WorkspaceTaskSnapshot? =
        withContext(Dispatchers.IO) {
            val workspace = getById(id) ?: return@withContext null
            if (!workspace.capabilities().backgroundTasks) return@withContext null
            manager.backgroundTask(taskId)?.takeIf { it.root == workspace.root }
        }

    /**
     * 按 taskId 终止后台任务（任务中心用；任务 id 全局唯一，不需要先知道工作区）。
     *
     * 与 [killBackgroundTask] 的区别：后者要求「工作区存在且支持后台任务」再做根归属校验；
     * 任务中心手里只有快照里的 `root/taskId`，没有工作区 UUID，因此直接落到注册表。
     * 找不到（进程重启后内存表清空）返回 NOT_FOUND，调用方如实提示。
     */
    suspend fun killBackgroundTaskByTaskId(taskId: String): WorkspaceKillResult =
        withContext(Dispatchers.IO) { manager.killBackgroundTask(taskId) }

    suspend fun killBackgroundTask(id: String, taskId: String): WorkspaceKillResult =
        withContext(Dispatchers.IO) {
            val workspace = getById(id) ?: return@withContext WorkspaceKillResult.NOT_FOUND
            if (!workspace.capabilities().backgroundTasks) return@withContext WorkspaceKillResult.NOT_FOUND
            // 归属校验：只允许终止本工作空间的任务，避免跨工作空间误杀
            val task = manager.backgroundTask(taskId)
                ?: return@withContext WorkspaceKillResult.NOT_FOUND
            if (task.root != workspace.root) return@withContext WorkspaceKillResult.NOT_FOUND
            manager.killBackgroundTask(taskId)
        }

    /**
     * 终止 [scope]（含子 scope）启动的全部后台任务（跨工作空间），返回终止数量。
     *
     * **不走 [killBackgroundTask] 的根归属校验**：scope 令牌由本轮/本 run 独占，命中的任务
     * 天然属于它，而调用方（[app.androidrik.rikkahub.service.ChatService.stopGeneration] 等）
     * 手上只有会话 id、不一定持有 workspace 行——为了一个「已经确定是这轮起的」集合再去查
     * 一次工作区只会多一次可能失败的 IO。
     */
    suspend fun killBackgroundTasksByScope(scope: app.androidrik.workspace.ExecutionScope): Int =
        withContext(Dispatchers.IO) {
            manager.killBackgroundTasksByScope(scope)
        }

    fun retainBackgroundTaskNotices(scope: app.androidrik.workspace.ExecutionScope): List<app.androidrik.workspace.WorkspaceTaskSnapshot> =
        manager.retainBackgroundTaskNotices(scope)

    /** 兼容入口：按 wire 字符串终止（历史调用/测试仍可传字符串）。 */
    suspend fun killBackgroundTasksByOwner(owner: String): Int = withContext(Dispatchers.IO) {
        manager.killBackgroundTasksByOwner(owner)
    }

    /**
     * 扫描注册表不认识的旧任务进程标记（P3 孤儿进程扫描，默认只报告，不自动杀）。
     *
     * 返回的是进程标记（含随机后缀），不是 taskId；日志/诊断用，不要拿它当任务键。
     */
    suspend fun findOrphanBackgroundTaskMarkers(): List<String> = withContext(Dispatchers.IO) {
        manager.findOrphanBackgroundTaskMarkers()
    }

    /** 工作区在执行环境内的目录约定；工作区不存在时返回 null */
    suspend fun layout(id: String): WorkspaceLayout? = getById(id)?.let { workspace ->
        // 只需要目录约定, 不解密凭据也不建立连接
        if (workspace.isSsh()) {
            workspace.sshSettings()?.let { SshWorkspaceBackend.layoutOf(it.remoteDir) }
        } else if (workspace.isSandbox()) {
            workspace.sandboxSettings()?.let { SandboxWorkspaceBackend.layoutOf(it.workspaceDir) }
        } else {
            manager.layout(workspace.extraBindMounts(), workspace.root)
        }
    }

    /** 构造工作区双向路径掩盖器（无网络阻塞；SSH 自动从远端目录推断 $HOME，本地掩盖宿主机私有前缀与 /root）。 */
    internal fun pathMasker(
        workspace: WorkspaceEntity,
        layout: WorkspaceLayout,
    ): app.androidrik.rikkahub.data.ai.tools.WorkspacePathMasker {
        if (workspace.isRemote()) {
            return app.androidrik.rikkahub.data.ai.tools.buildWorkspacePathMasker(
                workspace = workspace,
                layout = layout,
            )
        }
        val hostWorkspaceDir = runCatching { manager.workspaceDir(workspace.root) }.getOrNull()
        val appFilesDir = hostWorkspaceDir?.parentFile?.parentFile
        return app.androidrik.rikkahub.data.ai.tools.buildWorkspacePathMasker(
            workspace = workspace,
            layout = layout,
            hostWorkspaceDir = hostWorkspaceDir,
            appDataDir = appFilesDir,
        )
    }

    /** 按环境内绝对路径写入文本；本地工作区在 Rootfs 内执行 shell 写入，SSH 工作区经 SFTP 写入。 */
    suspend fun writeAbsoluteText(
        id: String,
        path: String,
        text: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry {
        val key = try {
            fileResourceKey(id, path)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Some absolute Rootfs symlinks are only resolvable inside PRoot.
            "file"
        }
        return withFileAccess(ToolResourceAccess(writes = setOf(key))) {
            writeAbsoluteTextUnderLease(id, path, text, overwrite)
        }
    }

    /** Only for built-in file tools which already own the precise file access lease (avoids non-reentrant lock deadlock). */
    internal suspend fun writeAbsoluteTextUnderLease(
        id: String,
        path: String,
        text: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_ABSOLUTE_WRITE_BYTES) {
            "File content exceeds ${MAX_ABSOLUTE_WRITE_BYTES / 1024 / 1024}MB limit"
        }
        return runInterruptible(Dispatchers.IO) {
            backendOf(workspace).writeAbsoluteText(path, text, overwrite)
        }.also { bumpFileMutation(id) }
    }

    /** 按环境内绝对路径解析宿主机上的文件；没有本地落点时返回 null */
    suspend fun resolveAbsoluteFile(
        id: String,
        path: String,
    ): File? = withContext(Dispatchers.IO) {
        val workspace = getById(id) ?: return@withContext null
        runCatching { backendOf(workspace).localAbsoluteFile(path) }
            .getOrNull()
            ?.takeIf { it.isFile }
    }

    /** 打开远程工作区的交互式 shell，阻塞到连接和 shell 都建立好，不能在主线程调用 */
    fun openRemoteShell(workspace: WorkspaceEntity, columns: Int, rows: Int): RemoteShell =
        when (val backend = backendOf(workspace)) {
            is SshWorkspaceBackend -> backend.openShell(columns, rows)
            is SandboxWorkspaceBackend -> backend.openShell(columns, rows)
            else -> error("Not a remote workspace: ${workspace.id}")
        }

    private fun backendOf(workspace: WorkspaceEntity, fromShellTool: Boolean = false): WorkspaceBackend =
        when {
            workspace.isSsh() -> {
                val settings = workspace.sshSettings() ?: error("SSH workspace config is missing: ${workspace.id}")
                SshWorkspaceBackend(sshPool, workspace.id, settings.toConnectionConfig())
            }

            workspace.isSandbox() ->
                SandboxWorkspaceBackend(sandboxSessions, workspace.id, workspace.sandboxConnection())

            else -> manager.backend(
                workspace.root, workspace.shellCompatibilityMode, workspace.extraBindMounts(),
                fastShell = if (fromShellTool && workspace.fastShell && workspace.type == WorkspaceType.LOCAL.name) {
                    FastShell(workspace.packageMirrorSetup().goProxy)
                } else null,
            )
        }

    private fun WorkspaceEntity.sandboxConnection(): SandboxConnectionConfig =
        (sandboxSettings() ?: error("Sandbox workspace config is missing: $id")).toConnectionConfig()
            .copy(revision = sandboxConfig.orEmpty())

    private fun SandboxWorkspaceSettings.toConnectionConfig(): SandboxConnectionConfig = when (provider) {
        SandboxProvider.E2B -> SandboxConnectionConfig(
            apiUrl = apiUrl,
            domain = domain,
            apiKey = encryptedApiKey?.let { try { SecretCipher.decrypt(it) } catch (e: Exception) { throw WorkspaceCredentialsException(e) } } ?: throw SandboxApiKeyMissingException(),
            template = template,
            workspaceDir = workspaceDir,
            idleTimeoutSeconds = idleMinutes * 60,
            autoPause = autoPause,
            publicAccess = publicAccess,
            dialect = if (service == SandboxService.QWEN) SandboxDialect.QWEN else SandboxDialect.E2B,
        )
    }

    private fun SandboxWorkspaceSettings.sameSandboxAs(other: SandboxWorkspaceSettings): Boolean =
        service == other.service && provider == other.provider && apiUrl == other.apiUrl && domain == other.domain &&
            template == other.template && autoPause == other.autoPause &&
            publicAccess == other.publicAccess

    private fun SandboxWorkspaceDraft.toSettings(previous: SandboxWorkspaceSettings?): SandboxWorkspaceSettings {
        require(workspaceDir.isNotBlank() && workspaceDir.none { it.isISOControl() }) { "Invalid directory" }
        val workspaceDir = workspaceDir.trim().trimEnd('/').ifEmpty { "/" }
        require(workspaceDir.startsWith("/")) { "Working directory must be an absolute path" }
        val isQwen = service == SandboxService.QWEN
        require(apiUrl.isNotBlank() && (isQwen || domain.isNotBlank())) { "API URL and domain are required" }
        require(template.isNotBlank()) { "Template is required" }
        require(idleMinutes >= if (isQwen) QWEN_MIN_IDLE_MINUTES else 1) { "Invalid idle time: $idleMinutes" }
        val apiUrl = apiUrl.trim().trimEnd('/')
        validateSandboxAddress(apiUrl, domain.trim())
        require(idleMinutes <= 24 * 60) { "Idle time must not exceed 24 hours" }
        require(workspaceDir.split('/').none { it == ".." || it == "." }) { "Invalid sandbox directory" }
        return SandboxWorkspaceSettings(
            service = service,
            apiUrl = apiUrl,
            domain = domain.trim(),
            template = template.trim(),
            workspaceDir = workspaceDir,
            idleMinutes = idleMinutes,
            autoPause = autoPause,
            publicAccess = publicAccess,
            encryptedApiKey = apiKey.trim().takeIf { it.isNotEmpty() }?.let(SecretCipher::encrypt)
                // 换了地址就不沿用, 避免把原来的 API Key 发给别的服务
                ?: previous?.takeIf { it.apiUrl == apiUrl }?.encryptedApiKey,
        )
    }

    private fun SshWorkspaceSettings.toConnectionConfig() = SshConnectionConfig(
        host = host,
        port = port,
        username = username,
        authType = authType,
        password = encryptedPassword?.let(::decryptSecret),
        privateKey = encryptedPrivateKey?.let(::decryptSecret),
        passphrase = encryptedPassphrase?.let(::decryptSecret),
        remoteDir = remoteDir,
        hostKey = hostKey,
        jump = jump?.let {
            SshJumpConfig(
                host = it.host,
                port = it.port,
                username = it.username,
                authType = it.authType,
                password = it.encryptedPassword?.let(::decryptSecret),
                privateKey = it.encryptedPrivateKey?.let(::decryptSecret),
                passphrase = it.encryptedPassphrase?.let(::decryptSecret),
                hostKey = it.hostKey,
            )
        },
    )

    /**
     * 表单转成持久化配置并加密凭据。编辑时留空的凭据沿用 [previous] 的密文；
     * 私钥口令跟随私钥：换了新私钥就以表单为准，沿用旧私钥时口令留空也沿用。
     */
    private fun SshWorkspaceDraft.toSettings(previous: SshWorkspaceSettings?): SshWorkspaceSettings {
        val normalizedRemoteDir = remoteDir.trim().trimEnd('/').ifEmpty { "/" }
        require(normalizedRemoteDir.startsWith("/")) { "Remote directory must be an absolute path" }
        require(host.isNotBlank()) { "Host is required" }
        require(username.isNotBlank()) { "Username is required" }
        require(port in 1..65535) { "Invalid port: $port" }
        val keepPrivateKey = privateKey.isBlank()
        return SshWorkspaceSettings(
            host = host.trim(),
            port = port,
            username = username.trim(),
            authType = authType,
            remoteDir = normalizedRemoteDir,
            hostKey = hostKey,
            encryptedPassword = if (authType == SshAuthType.PASSWORD) {
                password.takeIf { it.isNotEmpty() }?.let(SecretCipher::encrypt) ?: previous?.encryptedPassword
            } else {
                null
            },
            encryptedPrivateKey = if (authType == SshAuthType.PRIVATE_KEY) {
                privateKey.takeIf { it.isNotBlank() }?.let { SecretCipher.encrypt(it.trim()) }
                    ?: previous?.encryptedPrivateKey
            } else {
                null
            },
            encryptedPassphrase = when {
                authType != SshAuthType.PRIVATE_KEY -> null
                passphrase.isNotEmpty() -> SecretCipher.encrypt(passphrase)
                keepPrivateKey -> previous?.encryptedPassphrase
                else -> null
            },
            jump = jump?.let { jumpDraft ->
                require(jumpDraft.host.isNotBlank()) { "Jump host is required" }
                require(jumpDraft.username.isNotBlank()) { "Jump username is required" }
                require(jumpDraft.port in 1..65535) { "Invalid jump port: ${jumpDraft.port}" }
                val previousJump = previous?.jump
                // 跳板机端点或认证方式变化后不再沿用旧凭据密文, 必须重新填写
                val sameJumpEndpoint = previousJump != null && previousJump.host == jumpDraft.host.trim() &&
                    previousJump.port == jumpDraft.port && previousJump.username == jumpDraft.username.trim() &&
                    previousJump.authType == jumpDraft.authType
                val keepJumpPrivateKey = jumpDraft.privateKey.isBlank() && sameJumpEndpoint
                SshJumpSettings(
                    host = jumpDraft.host.trim(),
                    port = jumpDraft.port,
                    username = jumpDraft.username.trim(),
                    authType = jumpDraft.authType,
                    hostKey = jumpDraft.hostKey,
                    encryptedPassword = if (jumpDraft.authType == SshAuthType.PASSWORD) {
                        jumpDraft.password.takeIf { it.isNotEmpty() }?.let(SecretCipher::encrypt)
                            ?: previousJump?.encryptedPassword?.takeIf { sameJumpEndpoint }
                    } else {
                        null
                    },
                    encryptedPrivateKey = if (jumpDraft.authType == SshAuthType.PRIVATE_KEY) {
                        jumpDraft.privateKey.takeIf { it.isNotBlank() }?.let { SecretCipher.encrypt(it.trim()) }
                            ?: previousJump?.encryptedPrivateKey?.takeIf { sameJumpEndpoint }
                    } else {
                        null
                    },
                    encryptedPassphrase = when {
                        jumpDraft.authType != SshAuthType.PRIVATE_KEY -> null
                        jumpDraft.passphrase.isNotEmpty() -> SecretCipher.encrypt(jumpDraft.passphrase)
                        keepJumpPrivateKey -> previousJump?.encryptedPassphrase?.takeIf { sameJumpEndpoint }
                        else -> null
                    },
                )
            },
        )
    }

    private fun decryptSecret(value: String): String = try {
        SecretCipher.decrypt(value)
    } catch (e: Exception) {
        throw IOException(
            "Saved SSH credentials cannot be decrypted (for example after restoring a backup on another device). " +
                "Re-enter them in the workspace settings.",
            e,
        )
    }

    /**
     * 读操作：取消时中断线程，远程读取卡在网络上时也能及时返回。
     * 中途放弃没有副作用；写操作被打断会留下写了一半的文件，走 [withBackend] 照常执行完。
     */
    private suspend fun <T> readFromBackend(id: String, block: (WorkspaceBackend) -> T): T {
        val workspace = getById(id) ?: error("Workspace not found: $id")
        return try {
            runInterruptible(Dispatchers.IO) { block(backendOf(workspace)) }
        } catch (e: Exception) {
            // 被中断的读取会抛出 JSch 包装过的 IO 异常, 已取消时统一按取消处理, 免得被当成连接失败
            currentCoroutineContext().ensureActive()
            throw e
        }
    }

    private suspend fun <T> withBackend(id: String, block: (WorkspaceBackend) -> T): T =
        withContext(Dispatchers.IO) {
            val workspace = getById(id) ?: error("Workspace not found: $id")
            manager.isolatedTasks.acquireExecution(workspace.root).use { block(backendOf(workspace)) }
        }

    private suspend fun <T> withAreaMutation(
        id: String, area: WorkspaceStorageArea, paths: List<String>, block: (WorkspaceBackend) -> T,
    ): T {
        val layout = layout(id) ?: error("Workspace not found: $id")
        val keys = paths.map { fileResourceKey(id, layout.absolutePath(area, it)) }.toSet()
        return withFileAccess(ToolResourceAccess(writes = keys)) { withBackend(id, block) }
            .also { bumpFileMutation(id) }
    }

    suspend fun delete(id: String, force: Boolean = false): Boolean {
        val workspace = getById(id) ?: return false
        if (workspace.isSandbox()) {
            runInterruptible(Dispatchers.IO) {
                sandboxSessions.delete(
                    workspaceId = id,
                    config = { if (force) null else workspace.sandboxConnection() },
                    remove = { check(dao.deleteByIdBlocking(id) == 1) { "Workspace not found: $id" } },
                )
            }
            fileMutationVersions.remove(id)
            WorkspaceCompletionProvider.evictWorkspace(id)
            cleanupAssistantReferences(id)
            return true
        }
        withContext(Dispatchers.IO) {
            // 先按 root 终止仍在运行的后台任务（SSH 任务需在关闭连接池前发出终止信号）
            manager.killBackgroundTasks(workspace.root)
            sshPool.close(id)
            if (!workspace.isSsh()) {
                manager.deleteWorkspace(workspace.root)
            }
        }
        dao.deleteById(id)
        diskSizeCache.remove(id)
        fileMutationVersions.remove(id)
        WorkspaceCompletionProvider.evictWorkspace(id)
        cleanupAssistantReferences(id)
        return true
    }

    /**
     * 存储区 → 宿主根目录。
     *
     * `WorkspaceManager.areaDir` 是 private，这里按同样的映射重写一份——**只映射两个公开目录**，
     * 不复制其它语义（少一个需要同步的实现）。
     */
    private fun areaRootDir(root: String, area: WorkspaceStorageArea): File = when (area) {
        WorkspaceStorageArea.FILES -> manager.filesDir(root)
        WorkspaceStorageArea.LINUX -> manager.linuxDir(root)
    }

    private suspend fun cleanupAssistantReferences(workspaceId: String) {
        val id = Uuid.parseOrNull(workspaceId) ?: return
        settingsStore.update { settings ->
            settings.copy(
                assistants = settings.assistants.map { it.withoutWorkspace(id) },
                subagentPresets = settings.subagentPresets.map {
                    if (it.workspaceId == id) it.copy(workspaceId = null) else it
                },
            )
        }
    }

    private suspend fun restoreShellState(workspace: WorkspaceEntity) {
        updateShellState(workspace.id, workspace.shellStatus)
    }

    private suspend fun updateShellState(
        workspace: WorkspaceEntity,
        shellStatus: String,
    ) = updateShellState(workspace.id, shellStatus)

    private suspend fun updateShellState(
        workspaceId: String,
        shellStatus: String,
    ) {
        dao.updateShellStatus(
            id = workspaceId,
            shellStatus = shellStatus,
            updatedAt = System.currentTimeMillis(),
        )
    }

    companion object {
        private const val ISOLATED_ID_PREFIX = "isolation:"
        fun isolatedWorkspaceId(taskId: String): String = ISOLATED_ID_PREFIX + taskId
        private const val TAG = "WorkspaceRepository"
        private const val MAX_PREVIEW_BYTES = 512L * 1024
        private const val MAX_ABSOLUTE_WRITE_BYTES = 2 * 1024 * 1024
        private const val APT_INDEX_TIMEOUT_MS = 300_000L
        private const val MAX_ERROR_DETAIL_CHARS = 300

        /**
         * apt 锁冲突重试：锁被其它 apt 进程持有时 update 会立即 rc=100（E: Unable to lock），
         * 重试最多 6 次 x 2s。只对锁类错误重试，网络/源错误照常立即失败上报。
         * 用 apt 自身的报错做判断，不依赖 fuser/lsof 等 base 镜像没有的工具。
         */
        private const val APT_LOCK_RETRY_SNIPPET =
            "try=0; while :; do " +
                "err=\$(apt-get update -qq 2>&1); rc=\$?; " +
                "if [ \$rc -eq 0 ]; then break; fi; " +
                "try=\$((try+1)); " +
                "if [ \$try -ge 6 ] || ! printf '%s' \"\$err\" | grep -Eiq 'unable to lock|locked by another'; then " +
                "printf '%s\\n' \"\$err\" >&2; exit \$rc; fi; sleep 2; done"
    }
}

/** apt 索引刷新结果，UI 据此提示「配置已写入但当前网络刷不动索引」。 */
enum class AptIndexRefresh { SUCCESS, FAILED, TIMEOUT, SKIPPED }

data class PackageMirrorApplyResult(
    val outcome: PackageMirrorOutcome,
    val aptIndex: AptIndexRefresh,
    val aptIndexDetail: String? = null,
)

/**
 * 扩展名 → mime；未知一律 `application/octet-stream`（SAF 的 `createFile` 需要它）。
 *
 * **文件级而不是类成员**：[WorkspaceRepository.DocumentFileTreeWriter] 是嵌套类，
 * 拿不到外部类实例的成员（Kotlin 的嵌套类非 inner）——而这个函数本来也不需要实例状态。
 */
internal fun normalizeNewFolderName(raw: String): String {
    val name = raw.trim()
    require(name.isNotEmpty() && name != "." && name != ".." && name.length <= 255) {
        "Invalid folder name: $raw"
    }
    require(name.none { it == '/' || it == '\\' || it == '\u0000' || it.code < 32 }) {
        "Invalid folder name: $raw"
    }
    require(!name.startsWith(".l2s.")) { "Invalid folder name: $raw" }
    return name
}

internal suspend fun searchFilesByNameBfs(
    query: String,
    limit: Int = 80,
    listDir: suspend (String) -> List<WorkspaceFileEntry>,
): List<WorkspaceFileEntry> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty() || limit <= 0) return emptyList()
    val results = mutableListOf<WorkspaceFileEntry>()
    val pending = ArrayDeque<String>()
    pending.add("")
    while (pending.isNotEmpty() && results.size < limit) {
        val dir = pending.removeFirst()
        currentCoroutineContext().ensureActive()
        val entries = try {
            listDir(dir)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            // A failed root listing is not an empty search. Still skip inaccessible subdirectories.
            if (dir.isEmpty()) throw error
            continue
        }
        for (entry in entries) {
            if (results.size >= limit) break
            if (entry.isDirectory) {
                pending.add(entry.path)
            } else if (entry.name.lowercase().contains(needle)) {
                results.add(entry)
            }
        }
    }
    return results
}

private fun mimeTypeOf(fileName: String): String {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    if (ext.isEmpty()) return "application/octet-stream"
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
}
