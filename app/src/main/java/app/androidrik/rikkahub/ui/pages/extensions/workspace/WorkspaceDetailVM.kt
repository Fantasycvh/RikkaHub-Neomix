package app.androidrik.rikkahub.ui.pages.extensions.workspace

import androidx.annotation.StringRes
import app.androidrik.rikkahub.data.repository.SandboxApiKeyMissingException
import app.androidrik.rikkahub.data.repository.SandboxLockedException
import app.androidrik.rikkahub.data.repository.WorkspaceCredentialsException
import app.androidrik.rikkahub.data.repository.WorkspaceNameTakenException
import app.androidrik.workspace.WorkspacePathExistsException
import app.androidrik.workspace.sandbox.SandboxAddressException
import app.androidrik.workspace.sandbox.SandboxAuthException
import app.androidrik.workspace.sandbox.SandboxBusyException
import app.androidrik.workspace.sandbox.SandboxLostException
import app.androidrik.workspace.sandbox.SandboxRedirectException
import app.androidrik.workspace.sandbox.SandboxRequestException
import app.androidrik.workspace.sandbox.SandboxStatus
import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.export.WorkspaceBatchResult
import app.androidrik.rikkahub.data.repository.AptIndexRefresh
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.data.model.WorkspaceStorageMount
import app.androidrik.rikkahub.utils.openTruncatingOutputStream
import app.androidrik.workspace.PackageMirrorPick
import app.androidrik.workspace.RootfsCatalog
import app.androidrik.workspace.RootfsInstallProgress
import app.androidrik.workspace.RootfsInstallStage
import app.androidrik.workspace.RootfsMirrorSelector
import app.androidrik.workspace.RootfsMirrorSpeed
import app.androidrik.workspace.WorkspaceFileEntry
import app.androidrik.workspace.WorkspaceCommandResult
import app.androidrik.workspace.WorkspaceManager
import app.androidrik.workspace.WorkspaceStorageArea
import app.androidrik.workspace.WorkspaceTaskSnapshot

class WorkspaceDetailVM(
    private val id: String,
    private val repository: WorkspaceRepository,
    private val terminalSessionManager: WorkspaceTerminalSessionManager,
    private val context: Application,
) : ViewModel() {
    private val _state = MutableStateFlow(WorkspaceDetailState())
    val state = _state.asStateFlow()

    private val _terminalState = MutableStateFlow(WorkspaceTerminalState())
    val terminalState = _terminalState.asStateFlow()

    private val _installProgress = MutableStateFlow<RootfsInstallProgress?>(null)
    val installProgress = _installProgress.asStateFlow()

    private val _installError = MutableStateFlow<String?>(null)
    val installError = _installError.asStateFlow()

    /**
     * 后台任务（AI 用 `workspace_run_background` 起的命令）。
     *
     * 注册表是**进程内内存态**、没有 Flow 可订阅，所以这里靠页面定时 [refreshTasks] 拉取
     * （有任务 2s、空闲 10s）。任务的存在与输出都不在文件系统之外，页面是用户唯一的「看得见」入口。
     */
    private val _tasks = MutableStateFlow<List<WorkspaceTaskSnapshot>>(emptyList())
    val tasks = _tasks.asStateFlow()
    private val _isolatedTasks = MutableStateFlow<List<app.androidrik.workspace.IsolatedWorkspaceTask>>(emptyList())
    val isolatedTasks = _isolatedTasks.asStateFlow()
    private val _isolationBusy = MutableStateFlow(false)
    val isolationBusy = _isolationBusy.asStateFlow()
    private val _isolationMessage = MutableStateFlow<String?>(null)
    val isolationMessage = _isolationMessage.asStateFlow()
    private val _isolationPreview = MutableStateFlow<String?>(null)
    val isolationPreview = _isolationPreview.asStateFlow()

    private fun isolationOperation(operation: suspend () -> Unit) {
        if (_isolationBusy.value) return
        _isolationBusy.value = true
        _isolationMessage.value = null
        viewModelScope.launch {
            try { operation() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { _isolationMessage.value = error.message ?: "任务操作失败" }
            finally {
                _isolationBusy.value = false
                refreshTasks()
            }
        }
    }

    fun createIsolatedTask() = isolationOperation {
        repository.createIsolatedTask(id, "任务 ${_isolatedTasks.value.size + 1}")
        _isolationMessage.value = "已创建独立任务副本。"
    }
    fun previewIsolatedTask(taskId: String) = isolationOperation {
        _isolationPreview.value = repository.isolatedTaskPreview(id, taskId)
    }
    fun dismissIsolationPreview() { _isolationPreview.value = null }
    fun mergeIsolatedTask(taskId: String, recover: Boolean = false) = isolationOperation {
        val result = if (recover) repository.recoverIsolatedTask(id, taskId) else repository.mergeIsolatedTask(id, taskId)
        _isolationMessage.value = if (result.conflicts.isEmpty()) "已${if (recover) "恢复" else "合并"} ${result.applied} 项变更。"
            else "存在冲突，未覆盖主工作区：\n${result.conflicts.take(20).joinToString("\n")}"
        refresh()
    }
    fun discardIsolatedTask(taskId: String) = isolationOperation {
        repository.discardIsolatedTask(id, taskId)
        _isolationMessage.value = "已丢弃任务副本。"
    }

    private val mirrorSelector = RootfsMirrorSelector()

    /** rootfs 候选镜像的测速结果（装机对话框用）；仅本次会话有效。 */
    private val _mirrorSpeeds = MutableStateFlow<List<RootfsMirrorSpeed>>(emptyList())
    val mirrorSpeeds = _mirrorSpeeds.asStateFlow()

    private val _mirrorSetupRunning = MutableStateFlow(false)
    val mirrorSetupRunning = _mirrorSetupRunning.asStateFlow()

    /** 最近一次「一键配置」测速选中的站点及其吞吐；持久化的摘要看 workspace.packageMirrorSetup() */
    private val _mirrorPicks = MutableStateFlow<List<PackageMirrorPick>>(emptyList())
    val mirrorPicks = _mirrorPicks.asStateFlow()

    private val _mirrorError = MutableStateFlow<String?>(null)
    val mirrorError = _mirrorError.asStateFlow()

    /** 最近一次「一键配置」后的 apt 索引刷新状态与失败原因（配置已写入、只影响提示口径）。 */
    private val _aptIndexRefresh = MutableStateFlow<AptIndexRefresh?>(null)
    val aptIndexRefresh = _aptIndexRefresh.asStateFlow()

    private val _aptIndexDetail = MutableStateFlow<String?>(null)
    val aptIndexDetail = _aptIndexDetail.asStateFlow()

    /** 磁盘占用（仅本地工作区；SSH 在远端不标注）。null = 计算中/不可用。 */
    private val _diskSize = MutableStateFlow<Long?>(null)
    val diskSize = _diskSize.asStateFlow()

    init {
        loadWorkspace()
        viewModelScope.launch {
            if (repository.getById(id)?.capabilities()?.startsOnAccess == false) refresh()
        }
        viewModelScope.launch {
            runCatching { repository.diskSize(id) }
                .getOrNull()
                ?.let { _diskSize.value = it }
        }
    }

    /** 显式重算磁盘占用（rootfs 装删、批量导入后可在详情页手动刷） */
    fun refreshDiskSize() {
        viewModelScope.launch {
            runCatching { repository.diskSize(id, force = true) }
                .getOrNull()
                ?.let { _diskSize.value = it }
        }
    }

    fun selectArea(area: WorkspaceStorageArea) {
        _state.update {
            it.copy(
                area = area,
                path = "",
                entries = emptyList(),
                error = null,
            )
        }
        refresh()
    }

    fun open(entry: WorkspaceFileEntry) {
        if (!entry.isDirectory) return
        _state.update { it.copy(path = entry.path, entries = emptyList(), error = null) }
        refresh()
    }

    fun goUp() {
        val path = state.value.path
        if (path.isBlank()) return
        _state.update {
            it.copy(
                path = path.substringBeforeLast('/', missingDelimiterValue = ""),
                entries = emptyList(),
                error = null,
            )
        }
        refresh()
    }

    /** 拉取后台任务列表；失败按空处理（内存态查询极少失败，页面不该因此报错）。 */
    fun refreshTasks() {
        viewModelScope.launch {
            _tasks.value = runCatching { repository.listBackgroundTasks(id) }.getOrDefault(emptyList())
            if (_state.value.workspace?.capabilities()?.localFiles == true && !repository.idIsIsolated(id)) {
                try { _isolatedTasks.value = repository.listIsolatedTasks(id) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { _isolationMessage.value = error.message }
            }
        }
    }

    /** 终止后台任务；无论结果如何都重新拉一次，让界面立刻反映真实状态。 */
    fun killTask(taskId: String) {
        viewModelScope.launch {
            runCatching { repository.killBackgroundTask(id, taskId) }
            _tasks.value = runCatching { repository.listBackgroundTasks(id) }.getOrDefault(emptyList())
        }
    }

    private val _sandboxState = MutableStateFlow(SandboxUiState())
    val sandboxState = _sandboxState.asStateFlow()

    /** 页面回到前台时调用: 可能刚在编辑页改过配置, sandbox 也可能已经自动暂停 */
    fun onResume() {
        loadWorkspace()
        refreshSandboxStatus()
    }

    fun refreshSandboxStatus() = updateSandbox {}

    fun pauseSandbox() = updateSandbox { repository.pauseSandbox(id) }

    fun resetSandbox() = updateSandbox {
        repository.resetSandbox(id)
        state.value.workspace?.let { terminalSessionManager.closeWorkspace(it.root) }
        _state.update { it.copy(path = "", entries = emptyList(), error = null) }
        filesRequested = false
    }

    private fun updateSandbox(action: suspend () -> Unit) {
        if (sandboxState.value.busy) return
        _sandboxState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                if (repository.getById(id)?.isSandbox() != true) return@launch
                action()
                val status = repository.sandboxStatus(id)
                _sandboxState.update { it.copy(status = status) }
                loadWorkspace()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _sandboxState.update { it.copy(error = error.toWorkspaceError(R.string.workspace_detail_load_failed)) }
            } finally {
                _sandboxState.update { it.copy(busy = false) }
            }
        }
    }

    private var filesRequested = false

    /** 列文件会启动沙箱并开始计费, 所以这类工作区等用户打开文件页才加载 */
    fun onFilesTabOpened() {
        if (!filesRequested && state.value.workspace?.isSandbox() == true) refresh()
        filesRequested = true
    }

    fun refresh() {
        val location = state.value
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val entries = repository.listFiles(id, location.area, location.path)
                _state.update {
                    if (it.area == location.area && it.path == location.path) it.copy(entries = entries, loading = false) else it
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    if (it.area == location.area && it.path == location.path)
                        it.copy(entries = emptyList(), loading = false, error = error.toWorkspaceError(R.string.workspace_detail_load_files_failed).text(context)) else it
                }
            }
        }
    }

    fun delete(entry: WorkspaceFileEntry, area: WorkspaceStorageArea = state.value.area) {
        viewModelScope.launch {
            runCatching {
                check(repository.deleteFile(id, area, entry.path, entry.isDirectory)) { context.getString(R.string.workspace_detail_delete_failed_path, entry.path) }
            }.onSuccess {
                refresh()
            }.onFailure { error ->
                if (error is CancellationException) throw error
                _state.update { it.copy(error = error.message ?: context.getString(R.string.setting_files_page_delete_failed_toast)) }
            }
        }
    }

    fun importFile(inputStream: InputStream, fileName: String) {
        val location = state.value
        viewModelScope.launch {
            runCatching {
                repository.importFile(
                    id = id,
                    area = location.area,
                    destinationPath = location.path,
                    fileName = fileName,
                    inputStream = inputStream,
                )
            }.onSuccess {
                refresh()
            }.onFailure { error ->
                if (error is CancellationException) throw error
                _state.update { it.copy(error = error.message ?: context.getString(R.string.text_area_import_failed)) }
            }
        }
    }

    fun exportFile(entry: WorkspaceFileEntry, outputStream: OutputStream, area: WorkspaceStorageArea = state.value.area) {
        viewModelScope.launch {
            runCatching {
                repository.exportFile(
                    id = id,
                    area = area,
                    path = entry.path,
                    outputStream = outputStream,
                )
            }.onFailure { error ->
                if (error is CancellationException) throw error
                _state.update { it.copy(error = error.message ?: context.getString(R.string.workspace_detail_export_file_failed)) }
            }
        }
    }

    /** 在 IO 线程通过截断式 SAF 流导出工作区单文件，避免主线程裸开流崩溃与覆写残留。 */
    fun exportFileToUri(entry: WorkspaceFileEntry, uri: Uri, area: WorkspaceStorageArea = state.value.area) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val outputStream = context.contentResolver.openTruncatingOutputStream(uri)
                        ?: error(context.getString(R.string.workspace_detail_export_file_failed))
                    outputStream.use { output ->
                        repository.exportFile(
                            id = id,
                            area = area,
                            path = entry.path,
                            outputStream = output,
                        )
                    }
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                _state.update { it.copy(error = error.message ?: context.getString(R.string.workspace_detail_export_file_failed)) }
            }
        }
    }

    /**
     * 把当前区域下的文件导出到 cacheDir 的临时文件, 完成后回调 [onReady].
     * 供分享 / 图片预览 / 交给系统应用打开等复用 (它们都需要一个 FileProvider 可访问的真实 File).
     *
     * 文件名走 [workspaceCacheFileName]（**按路径**而不是只按 `entry.name`）：工作区是目录树，
     * 不同子目录下的同名文件曾落到同一个 cache 路径互相覆盖——表现是 #2126「预览第二张同名图片
     * 看到的是第一张的内容」（Coil 以绝对路径为缓存键，路径没变就直接命中上次的字节）。
     */
    fun exportToCacheFile(entry: WorkspaceFileEntry, cacheDir: File, onReady: (File) -> Unit) {
        val location = state.value
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                val dir = File(cacheDir, "workspace_share").apply { mkdirs() }
                val file = File(dir, workspaceCacheFileName(entry.path))
                file.outputStream().use { output ->
                    repository.exportFile(
                        id = id,
                        area = location.area,
                        path = entry.path,
                        outputStream = output,
                    )
                }
                file
                }
            }.onSuccess(onReady).onFailure { error ->
                if (error is CancellationException) throw error
                _state.update { it.copy(error = error.message ?: context.getString(R.string.workspace_detail_export_file_failed)) }
            }
        }
    }

    /**
     * 把当前区域下的文件导出到指定目录, 完成后回调 [onReady].
     * 供列表内 SVG 缩略图渲染等复用 (与 [exportToCacheFile] 的 share 目录分离避免互相覆盖).
     */
    fun exportToCacheDir(entry: WorkspaceFileEntry, dir: File, onReady: (File) -> Unit) {
        val location = state.value
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                dir.mkdirs()
                // 同名文件在不同子目录会碰撞, 用路径替换分隔符保证唯一（判据与 exportToCacheFile 共用）
                val file = File(dir, workspaceCacheFileName(entry.path))
                file.outputStream().use { output ->
                    repository.exportFile(
                        id = id,
                        area = location.area,
                        path = entry.path,
                        outputStream = output,
                    )
                }
                file
                }
            }.onSuccess(onReady).onFailure { if (it is CancellationException) throw it }
        }
    }

    /**
     * 批量删除（多选）。返回**失败项的路径**（空 = 全成功）。
     *
     * 逐项删除而不是"一把梭"：单项失败（权限、被占用）不该让其余项也不删——
     * 与导出那边"部分成功"是同一类现实（用户决议 §6.1）。
     */
    suspend fun deleteSelection(entries: List<WorkspaceFileEntry>, area: WorkspaceStorageArea = state.value.area): List<String> {
        val failed = mutableListOf<String>()
        entries.forEach { entry ->
            runCatching {
                repository.deleteFile(
                    id = id,
                    area = area,
                    path = entry.path,
                    recursive = entry.isDirectory,
                )
                .also { check(it) { "Delete returned false" } }
            }.onFailure {
                if (it is CancellationException) throw it
                failed += entry.path
            }
        }
        refresh()
        return failed
    }

    /**
     * 选中集的**体量预览**（走一次遍历，只读）。
     *
     * 用途：大目录导出前先告诉用户"这批有多少"（设计 §五.5 的阈值提示），
     * 而不是点完才发现要压几 GB。**只在选择较大或含文件夹时调用**——小选择没必要多走一次树。
     */
    suspend fun previewSelection(
        entries: List<WorkspaceFileEntry>,
        area: WorkspaceStorageArea = state.value.area,
        basePath: String = state.value.path,
    ): Pair<Int, Long>? = runCatching {
        repository.previewSelectionSize(
            id = id,
            area = area,
            basePath = basePath,
            selection = entries,
        )
    }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    /** 打包为 zip（流式写宿主给的流；返回 null = 失败，异常已落到 state.error）。 */
    suspend fun exportSelectionAsZip(
        entries: List<WorkspaceFileEntry>,
        outputStream: OutputStream,
        area: WorkspaceStorageArea = state.value.area,
        basePath: String = state.value.path,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): WorkspaceBatchResult? = runCatching {
        repository.exportSelectionAsZip(
            id = id,
            area = area,
            basePath = basePath,
            selection = entries,
            outputStream = outputStream,
            onProgress = onProgress,
        )
    }.onFailure { error ->
        if (error is CancellationException) throw error
        _state.update { it.copy(error = error.message ?: context.getString(R.string.workspace_export_failed)) }
    }.getOrNull()

    /** 在 IO 线程通过截断式 SAF 流打包导出选中工作区条目。 */
    suspend fun exportSelectionAsZipToUri(
        entries: List<WorkspaceFileEntry>,
        uri: Uri,
        area: WorkspaceStorageArea = state.value.area,
        basePath: String = state.value.path,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): WorkspaceBatchResult? = runCatching {
        withContext(Dispatchers.IO) {
            val outputStream = context.contentResolver.openTruncatingOutputStream(uri)
                ?: error(context.getString(R.string.workspace_export_failed))
            outputStream.use { output ->
                repository.exportSelectionAsZip(
                    id = id,
                    area = area,
                    basePath = basePath,
                    selection = entries,
                    outputStream = output,
                    onProgress = onProgress,
                )
            }
        }
    }.onFailure { error ->
        if (error is CancellationException) throw error
        _state.update { it.copy(error = error.message ?: context.getString(R.string.workspace_export_failed)) }
    }.getOrNull()

    /** 逐个导出到 SAF 授权目录（保留原目录结构）。 */
    suspend fun exportSelectionToTree(
        entries: List<WorkspaceFileEntry>,
        tree: DocumentFile,
        openOutputStream: (Uri) -> OutputStream?,
        area: WorkspaceStorageArea = state.value.area,
        basePath: String = state.value.path,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): WorkspaceBatchResult? = runCatching {
        repository.exportSelectionToTree(
            id = id,
            area = area,
            basePath = basePath,
            selection = entries,
            tree = tree,
            openOutputStream = openOutputStream,
            onProgress = onProgress,
        )
    }.onFailure { error ->
                if (error is CancellationException) throw error
        _state.update { it.copy(error = error.message ?: context.getString(R.string.workspace_export_failed)) }
    }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    /** 单次读取上限（字节）。窗口读（offset/limit）不受它约束，所以调大它只是为了"整文件读大文件"。 */
    fun setMaxReadFileBytes(bytes: Long) {
        viewModelScope.launch {
            val workspace = state.value.workspace ?: return@launch
            repository.setMaxReadFileBytes(workspace.id, bytes)
            loadWorkspace()
        }
    }

    fun setToolApproval(toolName: String, needsApproval: Boolean) {
        viewModelScope.launch {
            val workspace = state.value.workspace ?: return@launch
            repository.setToolApproval(workspace.id, toolName, needsApproval)
            loadWorkspace()
        }
    }

    fun setShellBlockRules(rules: List<app.androidrik.rikkahub.data.ai.tools.ShellCommandBlockRule>) {
        viewModelScope.launch {
            try {
                val workspace = state.value.workspace ?: return@launch
                repository.setShellBlockRules(workspace.id, rules)
                loadWorkspace()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _installError.value = error.message ?: "Failed to save shell block rules"
            }
        }
    }

    fun setFastShell(enabled: Boolean) {
        val workspace = state.value.workspace ?: return
        viewModelScope.launch {
            try {
                repository.setFastShell(workspace.id, enabled)
                loadWorkspace()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _installError.value = context.getString(R.string.workspace_detail_fast_shell_save_failed)
            }
        }
    }

    // Shell 兼容模式（上游 03246406）：开关只落库，新开的终端/命令生效；已有终端需重开
    fun setShellCompatibilityMode(enabled: Boolean) {
        viewModelScope.launch {
            try {
                val workspace = state.value.workspace ?: return@launch
                repository.setShellCompatibilityMode(workspace.id, enabled)
                loadWorkspace()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _installError.value = error.message ?: context.getString(R.string.workspace_detail_shell_compat_save_failed)
            }
        }
    }

    // 共享存储挂载（上游 fab0c077d）：保存失败（路径不合法/目录不可访问）只弹提示，不改状态
    fun setStorageMounts(mounts: List<WorkspaceStorageMount>) {
        viewModelScope.launch {
            try {
                val workspace = state.value.workspace ?: return@launch
                repository.setStorageMounts(workspace.id, mounts)
                loadWorkspace()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _installError.value = error.message ?: context.getString(R.string.workspace_detail_storage_save_failed)
            }
        }
    }

    /**
     * 一键配置国内镜像源。
     *
     * 失败（包括刷索引超时）不影响已写入的配置，所以错误只弹提示、不回滚状态。
     */
    fun configurePackageMirrors() {
        if (_mirrorSetupRunning.value) return
        _mirrorSetupRunning.value = true
        _mirrorError.value = null
        _aptIndexRefresh.value = null
        _aptIndexDetail.value = null
        viewModelScope.launch {
            try {
                val result = repository.configurePackageMirrors(id)
                _mirrorPicks.value = result.outcome.picks
                _aptIndexRefresh.value = result.aptIndex
                _aptIndexDetail.value = result.aptIndexDetail
                // 终端标签的 proot 参数与已 source 的环境变量不会自动更新，重开才能拿到新 GOPROXY
                state.value.workspace?.let { terminalSessionManager.closeWorkspace(it.root) }
                loadWorkspace()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _mirrorError.value = error.message ?: context.getString(R.string.workspace_detail_package_mirrors_failed)
            } finally {
                _mirrorSetupRunning.value = false
            }
        }
    }

    fun dismissMirrorError() {
        _mirrorError.value = null
    }

    /** 当前设备 ABI 对应的 rootfs 文件名，不支持的架构返回 null */
    fun rootfsFileName(): String? = RootfsCatalog.fileNameForAbi(Build.SUPPORTED_ABIS.firstOrNull() ?: "")

    /**
     * 对候选镜像测速，返回按速度降序的结果；首个即推荐源。
     *
     * 重复点击时直接复用上次结果，避免反复对镜像站发压测流量。
     */
    fun testRootfsMirrors(force: Boolean = false): List<RootfsMirrorSpeed> {
        if (!force && _mirrorSpeeds.value.isNotEmpty()) return _mirrorSpeeds.value
        val fileName = rootfsFileName() ?: return emptyList()
        viewModelScope.launch {
            _mirrorSpeeds.value = emptyList()
            _mirrorSpeeds.value = runCatching { mirrorSelector.select(fileName) }
                .getOrDefault(emptyList())
        }
        return _mirrorSpeeds.value
    }

    fun clearMirrorSpeeds() {
        _mirrorSpeeds.value = emptyList()
    }

    fun installRootfs(url: String) {
        viewModelScope.launch {
            _installError.value = null
            val workspace = state.value.workspace ?: return@launch
            _installProgress.value = RootfsInstallProgress(stage = RootfsInstallStage.DOWNLOADING)
            // 候选源: 用户确认的 URL 优先, 之后按测速可用的镜像依次回退。
            // 部分镜像站/CDN 会对特定网络环境回 403/限流, 单源失败不应让用户干着急。
            val candidates = buildList {
                add(url)
                _mirrorSpeeds.value.filter { it.usable }.forEach { speed ->
                    if (speed.url !in this) add(speed.url)
                }
            }
            var lastError: Throwable? = null
            try {
                terminalSessionManager.closeWorkspace(workspace.root)
                for (candidate in candidates) {
                    try {
                        repository.installRootfs(workspace.id, candidate) { progress ->
                            _installProgress.value = progress
                        }
                        loadWorkspace()
                        refresh()
                        return@launch
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        lastError = e
                        // 只有下载阶段的错误才值得换源重试; 解压/移动阶段失败换源也一样
                        if (e.message?.startsWith("Rootfs download failed") != true) break
                    }
                }
                _installError.value = lastError?.message ?: context.getString(R.string.workspace_detail_rootfs_install_failed)
            } finally {
                _installProgress.value = null
            }
        }
    }

    fun dismissInstallError() {
        _installError.value = null
    }

    fun executeTerminalCommand(command: String) {
        val trimmed = command.trim()
        if (trimmed.isBlank()) return
        // 原子地完成「检查 running」与「置 running=true」, 避免两次快速提交并发启动两条命令
        val previous = _terminalState.getAndUpdate { state ->
            if (state.running) {
                state
            } else {
                state.copy(
                    running = true,
                    input = "",
                    history = state.history + WorkspaceTerminalEntry.Command(trimmed),
                )
            }
        }
        if (previous.running) return
        viewModelScope.launch {
            runCatching {
                repository.executeCommand(id, trimmed)
            }.onSuccess { result ->
                _terminalState.update {
                    it.copy(
                        running = false,
                        history = it.history + WorkspaceTerminalEntry.Result(result),
                    )
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                _terminalState.update {
                    it.copy(
                        running = false,
                        history = it.history + WorkspaceTerminalEntry.Error(error.message ?: context.getString(R.string.workspace_detail_command_failed)),
                    )
                }
            }
        }
    }

    fun updateTerminalInput(input: String) {
        _terminalState.update { it.copy(input = input) }
    }

    fun clearTerminal() {
        _terminalState.update { it.copy(history = emptyList()) }
    }

    private fun loadWorkspace() {
        viewModelScope.launch {
            val workspace = repository.getById(id)
            val layout = repository.layout(id)
            _state.update {
                it.copy(
                    workspace = workspace,
                    workspaceDir = layout?.workspaceDir ?: WorkspaceManager.ROOTFS_WORKSPACE_DIR,
                )
            }
        }
    }
}

data class WorkspaceDetailState(
    val workspace: WorkspaceEntity? = null,
    /** 文件区在执行环境内的绝对路径（本地 /workspace，远程为配置的目录） */
    val workspaceDir: String = WorkspaceManager.ROOTFS_WORKSPACE_DIR,
    val area: WorkspaceStorageArea = WorkspaceStorageArea.FILES,
    val path: String = "",
    val entries: List<WorkspaceFileEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

data class SandboxUiState(
    /** 查询到之前为 null */
    val status: SandboxStatus? = null,
    val busy: Boolean = false,
    val error: WorkspaceError? = null,
)

/** 界面展示的错误: 有 [detail] 时原样显示 (系统或远端给出的原因), 否则显示 [messageRes], [args] 是它的参数 */
data class WorkspaceError(
    @param:StringRes val messageRes: Int,
    val detail: String? = null,
    val args: List<Any> = emptyList(),
)

internal fun Throwable.toWorkspaceError(@StringRes fallback: Int): WorkspaceError = when (this) {
    is SandboxLostException -> WorkspaceError(R.string.workspace_sandbox_lost)
    is SandboxBusyException -> WorkspaceError(R.string.workspace_sandbox_error_busy)
    is SandboxAuthException -> WorkspaceError(R.string.workspace_sandbox_error_auth, args = listOf(detail))
    is SandboxRequestException -> WorkspaceError(R.string.workspace_sandbox_error_request, args = listOf(code, detail))
    is SandboxAddressException -> WorkspaceError(R.string.workspace_sandbox_error_address, args = listOf(address))
    is SandboxRedirectException ->
        WorkspaceError(R.string.workspace_sandbox_error_redirect, args = listOf(target ?: "HTTP $code"))

    is SandboxLockedException -> WorkspaceError(R.string.workspace_sandbox_locked)
    is SandboxApiKeyMissingException -> WorkspaceError(R.string.workspace_sandbox_error_key_missing)
    is WorkspaceCredentialsException -> WorkspaceError(R.string.workspace_error_credentials)
    is WorkspaceNameTakenException -> WorkspaceError(R.string.workspace_page_name_duplicate)
    is WorkspacePathExistsException -> WorkspaceError(R.string.workspace_detail_name_exists)
    else -> WorkspaceError(fallback, message)
}

data class WorkspaceTerminalState(
    val input: String = "",
    val running: Boolean = false,
    val history: List<WorkspaceTerminalEntry> = emptyList(),
)

sealed interface WorkspaceTerminalEntry {
    data class Command(val command: String) : WorkspaceTerminalEntry
    data class Result(val result: WorkspaceCommandResult) : WorkspaceTerminalEntry
    data class Error(val message: String) : WorkspaceTerminalEntry
}

/**
 * 任务时长的紧凑展示（`1h02m` / `5m30s` / `12s`）。
 *
 * 纯函数放在 VM 文件里，便于 JVM 单测；界面只负责展示，不做时间计算。**向上取整**：剩余 0.4 秒时
 * 显示 `1s` 而不是 `0s`——「0 秒后自动终止」会让用户以为已经停了。
 */
internal fun formatTaskDuration(millis: Long): String {
    val totalSeconds = (millis.coerceAtLeast(0L) + 999L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = totalSeconds % 3600L / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L -> "${hours}h%02dm".format(minutes)
        minutes > 0L -> "${minutes}m%02ds".format(seconds)
        else -> "${seconds}s"
    }
}
