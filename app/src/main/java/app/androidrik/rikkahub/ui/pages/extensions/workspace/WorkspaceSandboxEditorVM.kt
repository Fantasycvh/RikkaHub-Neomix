package app.androidrik.rikkahub.ui.pages.extensions.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.model.DEFAULT_SANDBOX_DIR
import app.androidrik.rikkahub.data.model.DEFAULT_SANDBOX_IDLE_MINUTES
import app.androidrik.rikkahub.data.model.E2B_API_URL
import app.androidrik.rikkahub.data.model.E2B_DOMAIN
import app.androidrik.rikkahub.data.model.QWEN_MIN_IDLE_MINUTES
import app.androidrik.rikkahub.data.model.QWEN_SANDBOX_API_URL
import app.androidrik.rikkahub.data.model.SandboxService
import app.androidrik.rikkahub.data.model.SandboxWorkspaceDraft
import app.androidrik.rikkahub.data.repository.WorkspaceRepository

class WorkspaceSandboxEditorVM(
    private val id: String?,
    private val repository: WorkspaceRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(WorkspaceSandboxEditorState(loading = id != null))
    val state = _state.asStateFlow()

    val isNew: Boolean = id == null

    init {
        if (id != null) viewModelScope.launch { load(id) }
    }

    private suspend fun load(id: String) {
        val workspace = repository.getById(id)
        val settings = workspace?.sandboxSettings()
        _state.update { state ->
            if (workspace == null || settings == null) {
                state.copy(loading = false, error = WorkspaceError(R.string.workspace_sandbox_not_found))
            } else {
                state.copy(
                    loading = false,
                    hasSandbox = workspace.sandboxId != null,
                    name = workspace.name,
                    service = settings.service,
                    apiUrl = settings.apiUrl,
                    domain = settings.domain,
                    template = settings.template,
                    savedApiKeyUrl = settings.apiUrl.takeIf { settings.encryptedApiKey != null },
                    workspaceDir = settings.workspaceDir,
                    idleMinutes = settings.idleMinutes,
                    autoPause = settings.autoPause,
                    publicAccess = settings.publicAccess,
                )
            }
        }
    }

    fun update(transform: (WorkspaceSandboxEditorState) -> WorkspaceSandboxEditorState) {
        // 测试和保存针对的是开始时的表单快照, 期间不接受修改
        _state.update { current ->
            if (current.busy) return@update current
            val next = transform(current)
            next.copy(
                verified = false,
                apiKey = if (next.effectiveApiUrl == current.effectiveApiUrl) next.apiKey else "",
                saveAnywayDraft = null,
            )
        }
    }

    fun selectService(service: SandboxService) = update { it.withService(service) }

    fun testConnection() = runProbe(saveAfter = false)

    /** 保存前先检查地址和 API Key; 失败时询问是否仍然保存 */
    fun save() = runProbe(saveAfter = true)

    fun saveAnyway() {
        val draft = state.value.saveAnywayDraft ?: return
        dismissError()
        persist(draft)
    }

    fun dismissError() {
        _state.update { it.copy(error = null, saveAnywayDraft = null) }
    }

    private fun runProbe(saveAfter: Boolean) {
        val current = state.value
        if (current.busy) return
        val draft = current.toDraft()
        if (!current.isComplete(draft)) {
            _state.update { it.copy(error = WorkspaceError(R.string.workspace_sandbox_missing_fields)) }
            return
        }
        _state.update { it.copy(testing = true, error = null, saveAnywayDraft = null) }
        viewModelScope.launch {
            try {
                repository.probeSandbox(id, draft)
                _state.update { it.copy(testing = false, verified = true) }
                if (saveAfter) persist(draft)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        testing = false,
                        verified = false,
                        error = e.toWorkspaceError(R.string.workspace_ssh_editor_connect_failed),
                        saveAnywayDraft = draft.takeIf { saveAfter },
                    )
                }
            }
        }
    }

    private fun persist(draft: SandboxWorkspaceDraft) {
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                repository.saveSandbox(id, draft)
                _state.update { it.copy(saving = false, saved = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(saving = false, error = e.toWorkspaceError(R.string.workspace_ssh_editor_save_failed))
                }
            }
        }
    }

    private fun WorkspaceSandboxEditorState.isComplete(draft: SandboxWorkspaceDraft): Boolean =
        draft.apiUrl.isNotBlank() && (service == SandboxService.QWEN || draft.domain.isNotBlank()) &&
            draft.template.isNotBlank() &&
            draft.workspaceDir.startsWith("/") && (draft.apiKey.isNotBlank() || hasSavedApiKey)

    private fun WorkspaceSandboxEditorState.toDraft() = SandboxWorkspaceDraft(
        name = name,
        service = service,
        apiUrl = effectiveApiUrl,
        domain = when (service) {
            SandboxService.E2B -> E2B_DOMAIN
            SandboxService.QWEN -> ""
            SandboxService.CUSTOM -> domain
        },
        template = template,
        workspaceDir = workspaceDir,
        idleMinutes = idleMinutes,
        autoPause = autoPause,
        publicAccess = publicAccess,
        apiKey = apiKey,
    )
}

data class WorkspaceSandboxEditorState(
    val loading: Boolean = false,
    /** 已经创建过 sandbox: 服务商、模板、暂停方式和公网访问只在创建时生效, 要先重置才能改 */
    val hasSandbox: Boolean = false,
    val name: String = "",
    val service: SandboxService = SandboxService.E2B,
    val apiUrl: String = "",
    val domain: String = "",
    val template: String = SandboxService.E2B.defaultTemplate,
    val apiKey: String = "",
    /** 已保存的 API Key 对应的地址; 地址没变时可以留空沿用 */
    val savedApiKeyUrl: String? = null,
    val workspaceDir: String = DEFAULT_SANDBOX_DIR,
    val idleMinutes: Int = DEFAULT_SANDBOX_IDLE_MINUTES,
    val autoPause: Boolean = true,
    val publicAccess: Boolean = false,
    val testing: Boolean = false,
    val saving: Boolean = false,
    val verified: Boolean = false,
    val error: WorkspaceError? = null,
    val saveAnywayDraft: SandboxWorkspaceDraft? = null,
    val saved: Boolean = false,
) {
    override fun toString() = "WorkspaceSandboxEditorState(service=$service)"

    val busy: Boolean
        get() = loading || testing || saving

    val effectiveApiUrl: String
        get() = when (service) {
            SandboxService.E2B -> E2B_API_URL
            SandboxService.QWEN -> QWEN_SANDBOX_API_URL
            SandboxService.CUSTOM -> apiUrl.trim().trimEnd('/')
        }

    val hasSavedApiKey: Boolean
        get() = savedApiKeyUrl == effectiveApiUrl

    val minIdleMinutes: Int
        get() = if (service == SandboxService.QWEN) QWEN_MIN_IDLE_MINUTES else 1

    fun withService(service: SandboxService): WorkspaceSandboxEditorState {
        val untouched = template.isBlank() || template == this.service.defaultTemplate
        val updated = copy(service = service, template = if (untouched) service.defaultTemplate else template)
        return updated.copy(idleMinutes = idleMinutes.coerceAtLeast(updated.minIdleMinutes))
    }
}
