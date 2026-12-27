package app.androidrik.rikkahub.ui.pages.setting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.androidrik.rikkahub.data.DataOperation
import app.androidrik.rikkahub.data.DataOperationLock
import app.androidrik.rikkahub.data.storage.ClearResult
import app.androidrik.rikkahub.data.storage.StorageCategory
import app.androidrik.rikkahub.data.storage.StorageCategoryId
import app.androidrik.rikkahub.data.storage.StorageDetail
import app.androidrik.rikkahub.data.storage.StorageUsageManager
import app.androidrik.rikkahub.tikz.TikzCacheSolidifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StorageUiState(
    val categories: List<StorageCategory> = emptyList(),
    val loading: Boolean = true,
    val clearingId: StorageCategoryId? = null,
    val error: String? = null,
    val expanded: Set<StorageCategoryId> = emptySet(),
    val details: Map<StorageCategoryId, List<StorageDetail>> = emptyMap(),
    val detailsLoading: StorageCategoryId? = null,
    /** 非空 = 备份/恢复正在进行，清理需禁用。清理自身不算阻塞。 */
    val blockingOperation: DataOperation? = null,
    val tikzSolidifying: Boolean = false,
    val tikzProgressProcessed: Int = 0,
    val tikzProgressTotal: Int = 0,
    val tikzProgressBlocks: Int = 0,
    val tikzArchiveCount: Int = 0,
) {
    val totalBytes: Long get() = categories.sumOf { it.sizeBytes }
    val busy: Boolean get() = loading || clearingId != null
    val blocked: Boolean get() = blockingOperation != null
}

sealed interface StorageEvent {
    data class Cleared(val result: ClearResult) : StorageEvent
    data class TikzSolidified(val summary: TikzCacheSolidifier.SolidifySummary, val clearResult: ClearResult?) : StorageEvent
    data object Busy : StorageEvent
}

class StorageVM(
    private val manager: StorageUsageManager,
    private val tikzSolidifier: TikzCacheSolidifier,
) : ViewModel() {

    private val _state = MutableStateFlow(StorageUiState())
    val state: StateFlow<StorageUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<StorageEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<StorageEvent> = _events.asSharedFlow()

    init {
        refresh()
        viewModelScope.launch {
            DataOperationLock.active.collect { operation ->
                _state.update {
                    it.copy(
                        blockingOperation = operation?.takeIf { op -> op != DataOperation.STORAGE_CLEANUP },
                    )
                }
            }
        }
    }

    fun refresh() {
        if (_state.value.clearingId != null) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                // 进入存储页即顺手把所有缓存 SVG 硬链接归档（幂等、零额外磁盘），再读取归档计数
                val archiveCount = runCatching { tikzSolidifier.protectArchiveAndCount() }.getOrDefault(0)
                val categories = manager.scan()
                val details = loadDetailsFor(_state.value.expanded)
                _state.update {
                    it.copy(
                        categories = categories,
                        details = it.details + details,
                        loading = false,
                        tikzArchiveCount = archiveCount,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.update {
                    it.copy(loading = false, error = failure.message ?: failure.javaClass.simpleName)
                }
            }
        }
    }

    fun toggleExpand(id: StorageCategoryId) {
        val category = _state.value.categories.firstOrNull { it.id == id } ?: return
        if (!category.canExpand) return

        if (id in _state.value.expanded) {
            _state.update { it.copy(expanded = it.expanded - id) }
            return
        }

        _state.update { it.copy(expanded = it.expanded + id, detailsLoading = id) }
        viewModelScope.launch {
            val items = try {
                manager.details(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            _state.update {
                it.copy(
                    details = it.details + (id to items),
                    detailsLoading = if (it.detailsLoading == id) null else it.detailsLoading,
                )
            }
        }
    }

    fun clear(id: StorageCategoryId) {
        val snapshot = _state.value
        if (snapshot.busy) return
        if (snapshot.blocked) {
            viewModelScope.launch { _events.emit(StorageEvent.Busy) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(clearingId = id, error = null) }
            val result = try {
                DataOperationLock.runImmediate(DataOperation.STORAGE_CLEANUP) { manager.clear(id) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.update {
                    it.copy(
                        clearingId = null,
                        error = failure.message ?: failure.javaClass.simpleName,
                    )
                }
                return@launch
            }

            if (result == null) {
                _state.update { it.copy(clearingId = null) }
                _events.emit(StorageEvent.Busy)
                return@launch
            }

            _state.update { it.copy(clearingId = null) }
            try {
                val categories = manager.scan()
                val details = loadDetailsFor(_state.value.expanded)
                _state.update { it.copy(categories = categories, details = it.details + details) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 清理已成功；重扫失败下次刷新会补上，不覆盖清理结果
            }
            _events.emit(StorageEvent.Cleared(result))
        }
    }

    /**
     * 离线固化 `tikz_cache` 已缓存的历史 TikZ 预览为正文 `svg` 卡片；可选固化成功后立即清理缓存。
     * 全程持有存储清理互斥锁，避免与备份/恢复或其他清理并发。
     */
    fun solidifyTikzCache(clearAfter: Boolean) {
        val snapshot = _state.value
        if (snapshot.busy || snapshot.tikzSolidifying) return
        if (snapshot.blocked) {
            viewModelScope.launch { _events.emit(StorageEvent.Busy) }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    tikzSolidifying = true,
                    tikzProgressProcessed = 0,
                    tikzProgressTotal = 0,
                    tikzProgressBlocks = 0,
                    error = null,
                )
            }
            try {
                val outcome = DataOperationLock.runWaiting(DataOperation.STORAGE_CLEANUP) {
                    val summary = tikzSolidifier.solidifyAll { processed, total, blocks ->
                        _state.update { current ->
                            current.copy(
                                tikzProgressProcessed = processed,
                                tikzProgressTotal = total,
                                tikzProgressBlocks = blocks,
                            )
                        }
                    }
                    val clearResult = if (clearAfter) manager.clear(StorageCategoryId.TIKZ_CACHE) else null
                    summary to clearResult
                }
                _state.update { it.copy(tikzSolidifying = false) }
                try {
                    val archiveCount = tikzSolidifier.protectArchiveAndCount()
                    val categories = manager.scan()
                    val details = loadDetailsFor(_state.value.expanded)
                    _state.update { it.copy(categories = categories, details = it.details + details, tikzArchiveCount = archiveCount) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // 重扫失败不覆盖已完成的固化/清理结果
                }
                _events.emit(StorageEvent.TikzSolidified(outcome.first, outcome.second))
            } catch (cancelled: CancellationException) {
                _state.update { it.copy(tikzSolidifying = false) }
                throw cancelled
            } catch (failure: Exception) {
                _state.update {
                    it.copy(tikzSolidifying = false, error = failure.message ?: failure.javaClass.simpleName)
                }
            }
        }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    private suspend fun loadDetailsFor(
        ids: Set<StorageCategoryId>,
    ): Map<StorageCategoryId, List<StorageDetail>> =
        ids.filter { it.canExpand }.associateWith { manager.details(it) }
}
