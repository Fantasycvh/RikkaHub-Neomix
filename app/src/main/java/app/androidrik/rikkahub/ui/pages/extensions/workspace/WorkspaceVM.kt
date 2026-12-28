package app.androidrik.rikkahub.ui.pages.extensions.workspace

import app.androidrik.rikkahub.R
import android.content.Context
import androidx.lifecycle.ViewModel
import app.androidrik.rikkahub.data.sync.WorkspaceBackupHelper
import app.androidrik.rikkahub.data.sync.WorkspaceRestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.workspace.RootfsInstallProgress

class WorkspaceVM(
    context: Context,
    private val repository: WorkspaceRepository,
    private val terminalSessionManager: WorkspaceTerminalSessionManager,
) : ViewModel() {
    private val records = repository.listFlow().shareIn(viewModelScope, SharingStarted.Lazily, replay = 1)
    val workspaces = records.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val base = WorkspaceBackupHelper.workspacesDir(context)

    val restoredRoots = records.map { rows -> rows.mapTo(hashSetOf()) { it.root } }
        .distinctUntilChanged()
        .map { known ->
            withContext(Dispatchers.IO) {
                WorkspaceBackupHelper.listWorkspaceRoots(base).filter { root ->
                    root !in known && WorkspaceRestore.canRegister(base.resolve(root))
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun registerRestored(root: String, name: String, onFailure: () -> Unit) {
        viewModelScope.launch {
            try {
                if (!repository.registerRestored(root, name)) onFailure()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onFailure()
            }
        }
    }

    /** 工作区 id → 磁盘占用字节。仅本地工作区有值；SSH 不在本机，列表不标注。 */
    private val _diskSizes = MutableStateFlow<Map<String, Long>>(emptyMap())
    val diskSizes = _diskSizes.asStateFlow()

    init {
        viewModelScope.launch {
            workspaces.collect { list ->
                list.forEach { workspace ->
                    if (workspace.id !in _diskSizes.value) {
                        launch {
                            runCatching { repository.diskSize(workspace.id) }
                                .getOrNull()
                                ?.let { size -> _diskSizes.update { it + (workspace.id to size) } }
                        }
                    }
                }
            }
        }
    }

    fun create(name: String) {
        viewModelScope.launch {
            runCatching { repository.create(name) }
        }
    }

    fun rename(workspace: WorkspaceEntity, name: String) {
        viewModelScope.launch {
            runCatching { repository.rename(workspace.id, name) }
        }
    }

    private val _deleteFailure = MutableStateFlow<WorkspaceDeleteFailure?>(null)
    val deleteFailure = _deleteFailure.asStateFlow()

    fun dismissDeleteFailure() {
        _deleteFailure.value = null
    }

    fun delete(workspace: WorkspaceEntity, force: Boolean = false) {
        viewModelScope.launch {
            terminalSessionManager.closeWorkspace(workspace.root)
            try {
                repository.delete(workspace.id, force)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // 只有终止云沙箱会走到这里, 其余类型保持原来的行为
                if (!workspace.isSandbox() || force) return@launch
                _deleteFailure.value = WorkspaceDeleteFailure(
                    workspace = workspace,
                    error = error.toWorkspaceError(R.string.workspace_sandbox_delete_failed),
                )
            }
        }
    }
}

data class WorkspaceDeleteFailure(val workspace: WorkspaceEntity, val error: WorkspaceError)
