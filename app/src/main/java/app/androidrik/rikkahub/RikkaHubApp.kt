package app.androidrik.rikkahub

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.content.res.Configuration
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.work.Configuration as WorkConfiguration
import app.androidrik.common.i18n.withLocalizedResources
import android.os.Build
import app.androidrik.rikkahub.data.i18n.LanguagePackRuntime
import app.androidrik.rikkahub.data.i18n.LanguagePackStore
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.runtime.Composer
import androidx.compose.runtime.tooling.ComposeStackTraceMode
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import app.androidrik.rikkahub.data.files.FileFolders
import app.androidrik.workspace.deleteRecursivelyNoFollow
import app.androidrik.common.android.Logging
import java.io.File
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import app.androidrik.rikkahub.data.DataOperation
import app.androidrik.rikkahub.data.DataOperationLock
import app.androidrik.rikkahub.data.files.EXPORT_TEMP_PREFIX
import app.androidrik.rikkahub.data.files.exportRetentionCutoff
import app.androidrik.rikkahub.data.files.isExportExpired
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.dao.AgentRunDAO
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import app.androidrik.rikkahub.data.task.AgentRunReconciler
import app.androidrik.rikkahub.data.task.ProcessStartClock
import app.androidrik.rikkahub.data.sync.DowngradeQuarantineStore
import app.androidrik.rikkahub.data.sync.DatabaseFingerprint
import app.androidrik.rikkahub.data.sync.PendingRestoreStore
import app.androidrik.rikkahub.data.sync.ArchiveRestoreTransaction
import app.androidrik.rikkahub.data.sync.repo.FtsRebuildPending
import app.androidrik.rikkahub.data.db.fts.SearchIndexRebuildSignal
import app.androidrik.rikkahub.data.files.FileConversationScanner
import app.androidrik.rikkahub.data.files.FileRefBackfillPending
import app.androidrik.rikkahub.data.files.FileRefSync
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.GenerationFailureStore
import app.androidrik.rikkahub.ui.pages.backup.components.RestoreRestartSignal
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import android.database.sqlite.SQLiteDatabase
import app.androidrik.rikkahub.di.appModule
import app.androidrik.rikkahub.di.dataSourceModule
import app.androidrik.rikkahub.di.repositoryModule
import app.androidrik.rikkahub.di.viewModelModule
import app.androidrik.rikkahub.data.ai.MemoryConsolidationRuntime
import app.androidrik.rikkahub.data.ai.tools.local.QuickJsInit
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.files.AvatarMigration
import app.androidrik.rikkahub.data.files.BackgroundsMigration
import app.androidrik.rikkahub.data.files.SkillManager
import app.androidrik.rikkahub.data.storage.StorageUsageManager
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.remote.ModelsDevUpdater
import app.androidrik.rikkahub.data.plugin.installBuiltInPlugins
import app.androidrik.rikkahub.ui.theme.ChatAppearanceRegistry
import app.androidrik.rikkahub.ui.theme.BuiltinChatAppearancePlugin
import app.androidrik.rikkahub.ui.theme.installPluginChatAppearanceBridge
import app.androidrik.rikkahub.ui.components.message.tools.installPluginToolUIBridge
import app.androidrik.plugin.manager.PluginManager
import app.androidrik.rikkahub.service.MediaCreationService
import app.androidrik.rikkahub.service.ScheduledMediaRunner
import app.androidrik.rikkahub.service.MemoryTriggerScheduleManager
import app.androidrik.rikkahub.service.WebServerService
import app.androidrik.rikkahub.service.KeepAliveService
import app.androidrik.rikkahub.service.ScheduledTaskSweeperKeeper
import app.androidrik.rikkahub.utils.BackgroundMemoryTrimController
import app.androidrik.rikkahub.utils.CrashHandler
import app.androidrik.rikkahub.utils.DatabaseUtil
import app.androidrik.rikkahub.utils.TokenCountDiskCache
import app.androidrik.rikkahub.utils.schedulePostReadyStaggered
import okhttp3.OkHttpClient
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.workspace.WorkspaceManager
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import app.androidrik.common.tokenizer.TokenizerRegistry
import org.koin.core.context.startKoin

private const val TAG = "RikkaHubApp"

const val CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID = "chat_completed"
const val CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID = "chat_live_update"
const val WEB_SERVER_NOTIFICATION_CHANNEL_ID = "web_server"
const val KEEP_ALIVE_NOTIFICATION_CHANNEL_ID = "keep_alive"
const val PHONE_USE_DISPLAY_NOTIFICATION_CHANNEL_ID = "phone_use_display"
const val MEDIA_CREATION_NOTIFICATION_CHANNEL_ID = "media_creation"

/**
 * 定时任务终态通知渠道（评估稿 ③ 渠道拆分）：从复用的 chat_completed 独立出来——
 * 用户对聊天完成通知做的设置（静音/降级）不应连带吞掉定时任务的到点提醒。
 * 注意：已存在的用户通知偏好不会迁移，定时通知将以本渠道默认值出现（一次性变化）。
 */
const val SCHEDULED_RUN_NOTIFICATION_CHANNEL_ID = "scheduled_run"

/** 备份/恢复长任务的通知渠道：进度常驻、静默（前台服务需要可见通知）。 */
const val BACKUP_NOTIFICATION_CHANNEL_ID = "backup"

/**
 * 子代理「需要批准」通知渠道（设计 §十一）。
 *
 * IMPORTANCE_HIGH：这是**会阻塞一个正在跑的 run** 的请求，必须能弹出来（否则 run 只能等到超时）。
 */
const val SUBAGENT_APPROVAL_NOTIFICATION_CHANNEL_ID = "subagent_approval"

/**
 * B 档备份恢复的启动期状态（design-backup-staged-restore §4）。
 *
 * 初值恒为 [Restoring]：RouteActivity 在非 Ready 时全屏阻塞，内容页（及其 ViewModel
 * 的 Koin 解析/DAO 访问）不得提前开始——换库发生在 startKoin 之前，Ready 即
 * 「换库 + Koin 都已成功」。[Failed] 的 canRetry 只在 Koin 尚未启动时为 true。
 */
sealed interface StartupState {
    data object Restoring : StartupState
    data object Ready : StartupState
    data class Failed(val message: String, val canRetry: Boolean) : StartupState
}

class RikkaHubApp : Application(), app.androidrik.common.i18n.LocalizedResourcesProvider, WorkConfiguration.Provider {
    // SystemJobService can start before restore or while crash recovery is waiting for consent.
    // WorkManager owns its own database. Neither construction nor configuration may start Koin.
    override val workManagerConfiguration: WorkConfiguration by lazy { WorkConfiguration.Builder().build() }

    @Volatile
    var crashRecoveryPending: Boolean = false
        private set

    private val startupScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineName("Startup")
    )
    private val _startupState = MutableStateFlow<StartupState>(StartupState.Restoring)
    val startupState: StateFlow<StartupState> = _startupState.asStateFlow()

    private val _restoreExpiredNotice = MutableStateFlow(false)
    /** merge 恢复在导入后本机库又变了：启动时已作废这次换库，Ready 后一次性告知重新导入（D596 ⑤）。 */
    val restoreExpiredNotice: StateFlow<Boolean> = _restoreExpiredNotice.asStateFlow()

    fun acknowledgeRestoreExpiredNotice() {
        _restoreExpiredNotice.value = false
    }

    // boot 重入闸：Ready/不可重试时拒绝，防止重试按钮连点造成 startKoin 二次启动
    private val startupRunning = AtomicBoolean(false)

    @Volatile
    private var memoryTrimController: BackgroundMemoryTrimController? = null

    override fun attachBaseContext(base: Context) {
        // ActivityThread's receiver dispatch casts Application.baseContext to ContextImpl.
        // Preserve that framework-owned base and wrap only the contexts derived from it.
        super.attachBaseContext(base)
        runCatching { LanguagePackRuntime.init(base) }
            .onFailure { Log.w(TAG, "LanguagePackRuntime init failed", it) }
    }

    override fun getResources(): Resources {
        val base = super.getResources()
        return LanguagePackRuntime.wrapResources(base)
    }

    override fun localizeResources(base: Resources): Resources =
        LanguagePackRuntime.wrapResources(base)

    override fun createConfigurationContext(overrideConfiguration: Configuration): Context =
        super.createConfigurationContext(overrideConfiguration).withLocalizedResources(this)

    override fun createDisplayContext(display: Display): Context =
        super.createDisplayContext(display).withLocalizedResources(this)

    @RequiresApi(30)
    override fun createWindowContext(type: Int, options: android.os.Bundle?): Context =
        super.createWindowContext(type, options).withLocalizedResources(this)

    @RequiresApi(31)
    override fun createWindowContext(display: Display, type: Int, options: android.os.Bundle?): Context =
        super.createWindowContext(display, type, options).withLocalizedResources(this)

    @RequiresApi(30)
    override fun createAttributionContext(attributionTag: String?): Context =
        super.createAttributionContext(attributionTag).withLocalizedResources(this)

    override fun onCreate() {
        super.onCreate()

        ProcessStartClock.markStarted()
        CrashHandler.install(this)
        crashRecoveryPending = CrashHandler.hasCrashed(this)
        if (!crashRecoveryPending) startNormalStartup()
    }

    private fun startNormalStartup() {
        Thread { runCatching { app.androidrik.rikkahub.data.files.SkinPackageStore(this).reload() } }.start()
        // 内置聊天外观方案（第三轮皮肤档位的聊天域配套）：内存注册，随进程生命周期
        ChatAppearanceRegistry.installBuiltins()

        createNotificationChannel()
        DatabaseUtil.setCursorWindowSize(32 * 1024 * 1024)
        boot()
    }

    fun resumeAfterCrashRecovery() {
        if (!crashRecoveryPending) return
        CrashHandler.clearCrashed(this)
        crashRecoveryPending = false
        startNormalStartup()
    }

    /**
     * 启动编排：换库（如有）→ startKoin → Room 打开确认 → Ready → 其余初始化。
     *
     * **startKoin 被推迟到换库成功之后**——换库失败时 Koin/Room/后台写者都不存在，
     * fail-closed 的重试才是无损的（设计稿 §1 的动机）。
     */
    private fun boot(): Boolean {
        if (!startupRunning.compareAndSet(false, true)) return false
        startupScope.launch {
            try {
                DataOperationLock.runWaiting(DataOperation.RESTORE) { doBoot() }
            } finally {
                startupRunning.set(false)
            }
        }
        return true
    }

    /**
     * 等待 boot Ready（换库 + startKoin 都完成）；超时返回 false——调用方应放弃本轮，
     * 留给下次 onResume 重试。**任何在 Ready 前就要解析 Koin 的路径都必须先过这里**：
     * boot 在 IO 上异步执行，Activity 的 onResume 可能抢在 startKoin 之前
     * （R3 真机实证：早期 inject<AppScope> 对未启动的空根作用域抛 NoDefinitionFound，
     * 经 CrashHandler 记录后下次启动进安全模式）。
     */
    suspend fun awaitBootReady(timeoutMs: Long = 10_000L): Boolean =
        withTimeoutOrNull(timeoutMs) {
            startupState.first { it is StartupState.Ready }
        } != null

    private suspend fun doBoot() {
        val dbFile = getDatabasePath(AppDatabase.NAME)
        try {
            ArchiveRestoreTransaction.recover(filesDir) {
                app.androidrik.rikkahub.data.datastore.RecoverySettings(this).lastRestoreCommit()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Interrupted archive restore could not be reconciled", e)
            _startupState.value = StartupState.Failed(e.message ?: "Archive recovery failed", canRetry = true)
            return
        }
        // 第 0 步：降级隔离（design-db-downgrade-rebuild.md §4.3）。现库版本高于本应用可开
        // 版本时 copy 三件套到 downgrade_pending/ 并删原件，让 Room 全新建库。失败进
        // Failed(retry)——隔离是 copy 语义、原件未动（fail-closed），磁盘满等瞬时故障重试即可。
        val downgraded = runCatching {
            DowngradeQuarantineStore.quarantineIfDowngraded(
                filesDir, dbFile, AppDatabase.SCHEMA_VERSION, ::readDbVersionReadonly,
            )
        }.getOrElse { e ->
            Log.e(TAG, "downgrade quarantine failed", e)
            _startupState.value = StartupState.Failed(e.message ?: "Quarantine failed", canRetry = true)
            return
        }
        if (downgraded != null) GenerationFailureStore.clearForDatabaseChange(noBackupFilesDir)
        val applied = try {
            PendingRestoreStore.applyIfPending(
                filesDir,
                dbFile,
                ::validateStagedDatabase,
                ::fingerprintDatabase,
            )
        } catch (e: PendingRestoreStore.PendingRestoreExpiredException) {
            // 合并导入后本机库又变过：pending 已在 applyIfPending 内清掉，不换库，照常启动旧库并告知
            Log.w(TAG, "PendingRestoreStore.applyIfPending expired: ${e.message}", e)
            _restoreExpiredNotice.value = true
            false
        } catch (e: Exception) {
            Log.e(TAG, "PendingRestoreStore.applyIfPending failed", e)
            _startupState.value = StartupState.Failed(e.message ?: "Restore failed", canRetry = true)
            return
        }
        // 失败提示仅属于产生它的本机库。回滚会删除 applied 标记，需在回滚之前读取。
        val databaseChanged = applied || PendingRestoreStore.hasApplied(filesDir)
        if (!applied) {
            // 上次启动换库成功但没活着确认（Room 打开失败/进程早死）：自动回滚
            runCatching { PendingRestoreStore.rollbackIfUnconfirmed(filesDir, dbFile) }
                .onFailure { Log.e(TAG, "rollbackIfUnconfirmed failed", it) }
        }
        if (databaseChanged && downgraded == null) GenerationFailureStore.clearForDatabaseChange(noBackupFilesDir)
        // 第 0.5 步：升级前快照（借鉴 NMoi `65e13bf`，台账 nmoi-agent.md §13.4 候选 4）。
        // 版本落后时 VACUUM INTO 一份完整库到 migration_snapshots/，给升级迁移链兜底。
        // **fail-open**：快照失败只记警告不拦启动——失败快照+成功迁移无损，拦启动反而把
        // 增强变故障（与降级隔离的 fail-closed 语义不同：隔离失败继续开机是数据风险，
        // 快照失败继续开机至多等于没有快照）。
        runCatching {
            app.androidrik.rikkahub.data.sync.MigrationSnapshotStore.snapshotBeforeUpgrade(
                filesDir, dbFile, AppDatabase.SCHEMA_VERSION, ::readDbVersionReadonly,
            ) { source, target ->
                val escaped = target.replace("'", "''")
                openStartupDatabase(source).use { db ->
                    db.execSQL("VACUUM INTO '$escaped'")
                }
            }
        }.onFailure { Log.w(TAG, "pre-migration snapshot failed (continuing)", it) }
        runCatching {
            ensureKoinStarted()
        }.getOrElse { e ->
            Log.e(TAG, "startKoin failed", e)
            _startupState.value = StartupState.Failed(e.message ?: "Init failed", canRetry = false)
            return
        }
        if (PendingRestoreStore.hasApplied(filesDir)) {
            // 用 Koin 里的 AppDatabase 强制打开（含迁移链）：SELECT 1 通过才确认换库
            val dbOpened = runCatching {
                get<AppDatabase>().openHelper.writableDatabase
                    .query("SELECT 1").use { it.moveToFirst() }
            }.getOrElse { e ->
                Log.e(TAG, "restore confirmation: database failed to open", e)
                false
            }
            if (!dbOpened) {
                // 不清 applied/rollback：进程重启后 rollbackIfUnconfirmed 自动回滚到旧库
                _startupState.value = StartupState.Failed(
                    getString(R.string.startup_restore_db_open_failed),
                    canRetry = false,
                )
                return
            }
            PendingRestoreStore.confirmApplied(filesDir)
        }
        // 降级告知/恢复提示的状态源（RouteActivity Ready 分支消费）：
        // 本次启动发生了隔离 → 一次性告知弹窗；否则扫可恢复隔离件 → 恢复提示弹窗。
        _downgradeState.value = DowngradeState(
            quarantined = downgraded,
            recoverable = if (downgraded == null) {
                runCatching {
                    DowngradeQuarantineStore.recoverableEntries(filesDir, AppDatabase.SCHEMA_VERSION)
                }.getOrElse { emptyList() }
            } else emptyList(),
        )
        // Ready 之后裁剪图片和 PRoot 都可能立即写入临时目录，只允许延迟清理已移开的旧目录。
        runCatching {
            val workspaceDirs = get<WorkspaceManager>().startupTempDirs()
            val failures = get<StorageUsageManager>().retireStartupTemps(workspaceDirs)
            if (failures.isNotEmpty()) Log.w(TAG, "Skipped ${failures.size} busy startup temp directories")
        }.onFailure { Log.w(TAG, "Failed to retire startup temp directories", it) }
        val readyAt = System.currentTimeMillis()
        _startupState.value = StartupState.Ready
        // 同步外置语言包设置（含安全模式重置与备份恢复后的状态对齐）
        get<AppScope>().launch(Dispatchers.IO) {
            val settingsStore = get<SettingsStore>()
            if (LanguagePackStore.consumeSafeModeReset(this@RikkaHubApp)) {
                runCatching { settingsStore.clearActiveLanguagePackId() }
            }
            // 使用 settingsFlowRaw 而非异步缓流的 settingsFlow，避免安全模式清零后旧快照短暂回灌重新启用坏包
            settingsStore.settingsFlowRaw
                .distinctUntilChanged { old, new ->
                    old.init == new.init &&
                        old.activeLanguagePackId == new.activeLanguagePackId &&
                        old.languagePackFallbackBuiltin == new.languagePackFallbackBuiltin
                }
                .collect { s ->
                    if (!s.init) {
                        LanguagePackRuntime.syncFromSettings(
                            context = this@RikkaHubApp,
                            activePackId = s.activeLanguagePackId,
                            fallbackCode = s.languagePackFallbackBuiltin,
                        )
                    }
                }
        }
        // P2：逻辑对象快照恢复后 FTS 需要按当前数据重建（不阻塞 Ready，失败保留标记下轮重试）。
        rebuildSearchIndexIfPending()
        // 文件→会话关联表存量回填（design-file-conversation-link.md §4.4）：不阻塞 Ready，
        // 失败不置 done 标记，冷启动自然重试。
        backfillFileRefsIfPending()
        // 原 onCreate 里 startKoin 之后的所有步骤原样后移（依赖 Koin 或 Ready 语义）
        withContext(Dispatchers.Main) { postReadyInit(readyAt) }
    }

    /** 逻辑对象快照不含 FTS，恢复换库后由这里全量重建搜索索引；状态经 [SearchIndexRebuildSignal] 上报 UI。 */
    private fun rebuildSearchIndexIfPending() {
        if (!FtsRebuildPending.isPending(filesDir)) return
        get<AppScope>().launch(Dispatchers.IO) {
            SearchIndexRebuildSignal.started(0)
            var total = 0
            runCatching {
                get<ConversationRepository>().rebuildAllIndexes { done, count ->
                    total = count
                    SearchIndexRebuildSignal.progress(done, count)
                }
            }
                .onSuccess {
                    FtsRebuildPending.clear(filesDir)
                    SearchIndexRebuildSignal.succeeded(total)
                    Log.i(TAG, "search index rebuilt after snapshot restore: $total conversations")
                }
                .onFailure {
                    SearchIndexRebuildSignal.failed(it.message ?: "search index rebuild failed")
                    Log.e(TAG, "search index rebuild after snapshot restore failed", it)
                }
        }
    }

    /** 备份页「重试」入口：仅在已 Ready 且标记仍在时重新触发（失败标记保留，冷启动也会重试）。 */
    fun retrySearchIndexRebuild(): Boolean {
        if (_startupState.value !is StartupState.Ready) return false
        SearchIndexRebuildSignal.reset()
        rebuildSearchIndexIfPending()
        return true
    }

    /**
     * message_file_ref 存量回填：首次进入 v80（或恢复换库后标记被清）时跑一次。
     * 扫描器全量重写灌库（单事务幂等），成功置 done 标记；失败静默，冷启动重试。
     */
    private fun backfillFileRefsIfPending() {
        val filesDir = filesDir
        if (FileRefBackfillPending.isDone(filesDir)) return
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                val scanner = get<FileConversationScanner>()
                val sync = get<FileRefSync>()
                sync.rewriteFromScan(scanner.scan())
            }
                .onSuccess {
                    FileRefBackfillPending.markDone(filesDir)
                    Log.i(TAG, "file refs backfilled")
                }
                .onFailure {
                    Log.e(TAG, "file refs backfill failed", it)
                }
        }
    }

    /**
     * Koin 幂等启动（B 档的 startKoin 唯一入口）。
     *
     */
    fun ensureKoinStarted() {
        if (org.koin.core.context.GlobalContext.getOrNull() != null) return
        startKoin {
            androidLogger()
            androidContext(this@RikkaHubApp)
            modules(appModule, viewModelModule, dataSourceModule, repositoryModule)
        }
    }

    /** RouteActivity 的重试按钮：仅 applyIfPending 可重试（Koin 未启动，重试无损）。 */
    fun retryPendingRestore() {
        val current = _startupState.value
        if (current is StartupState.Ready) return
        if (current is StartupState.Failed && !current.canRetry) return
        _startupState.value = StartupState.Restoring
        if (!boot()) {
            // 上一轮 boot 协程还没跑到 finally 清 startupRunning（微秒窗口）：
            // 回退 UI，等它的 finally 落定状态，否则永远转圈
            _startupState.value = current
        }
    }

    /** staged 主库入库校验：版本可迁移 + 完整性（Android SQLiteDatabase，生产专用）。 */
    private fun validateStagedDatabase(dbFile: File) {
        openStartupDatabase(dbFile.absolutePath).use { db ->
            val version = db.rawQuery("PRAGMA user_version", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            check(version in 1..AppDatabase.SCHEMA_VERSION) {
                "Pending database is from an incompatible app version ($version)"
            }
            db.rawQuery("PRAGMA integrity_check", null).use { c ->
                check(c.moveToFirst() && c.getString(0) == "ok") { "Pending database failed integrity check" }
            }
        }
    }

    /** 当前库的一致性快照摘要（换库前核对 merge 基准，D596 ⑤）。 */
    private fun fingerprintDatabase(dbFile: File): String = DatabaseFingerprint.digest(dbFile, cacheDir)

    /** 只读打开现库读 user_version（降级检测用；此刻 Room 尚未打开，只读不写）。 */
    private fun readDbVersionReadonly(file: File): Int =
        openStartupDatabase(file.absolutePath).use { db ->
            db.rawQuery("PRAGMA user_version", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        }

    // 启动检查在 Room 之前执行，系统默认错误处理器即使只读打开也可能删除原库。
    private fun openStartupDatabase(path: String): SQLiteDatabase =
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY) {
            throw android.database.sqlite.SQLiteDatabaseCorruptException("Corrupt database during startup check")
        }

    // ---------- 降级隔离：告知/恢复（design-db-downgrade-rebuild.md §4.5/§5） ----------

    /** 降级 UI 状态：[quarantined] 非空 = 本次启动发生了隔离（一次性告知）；否则看 [recoverable]。 */
    data class DowngradeState(
        val quarantined: DowngradeQuarantineStore.QuarantineMarker? = null,
        val recoverable: List<DowngradeQuarantineStore.QuarantineEntry> = emptyList(),
    )

    private val _downgradeState = MutableStateFlow(DowngradeState())
    val downgradeState = _downgradeState.asStateFlow()

    /** 告知弹窗「知道了」。 */
    fun acknowledgeDowngradeNotice() {
        _downgradeState.value = _downgradeState.value.copy(quarantined = null)
    }

    /** 重新扫描可恢复隔离件（备份页进出时、操作后调用）。 */
    fun refreshDowngradeEntries() {
        get<AppScope>().launch(Dispatchers.Default) {
            _downgradeState.value = _downgradeState.value.copy(
                recoverable = DowngradeQuarantineStore.recoverableEntries(filesDir, AppDatabase.SCHEMA_VERSION),
            )
        }
    }

    /**
     * 恢复一份隔离件：stage 进 PendingRestoreStore（move 语义），成功即置进程级重启闸门——
     * 真正换库在下一次启动走完整校验/回滚管线。失败原样返回给 UI 弹 toast（fail-closed，
     * 隔离件未动）。
     */
    suspend fun restoreDowngradeEntry(entry: DowngradeQuarantineStore.QuarantineEntry): Result<Unit> =
        runCatching {
            DowngradeQuarantineStore.stageForRestore(filesDir, entry.dir.name, AppDatabase.SCHEMA_VERSION)
        }.onSuccess {
            RestoreRestartSignal.requestRestart()
        }

    /** 启动恢复提示选「不再提示」。 */
    suspend fun dismissDowngradeEntry(entry: DowngradeQuarantineStore.QuarantineEntry): Result<Unit> =
        runCatching {
            DowngradeQuarantineStore.markDismissed(filesDir, entry.dir.name)
        }.onSuccess {
            refreshDowngradeEntries()
        }

    /** 备份页清理空间：删除一份隔离件。 */
    suspend fun deleteDowngradeEntry(entry: DowngradeQuarantineStore.QuarantineEntry): Result<Unit> =
        runCatching {
            DowngradeQuarantineStore.deleteEntry(filesDir, entry.dir.name)
        }.onSuccess {
            refreshDowngradeEntries()
        }

    /**
     * 原 onCreate 中 startKoin 之后的步骤，顺序原样保留。
     * **主线程调用**（MemoryConsolidationRuntime 注册 ProcessLifecycleOwner 观察者的约束）。
     */
    private fun postReadyInit(readyAt: Long) {
        get<app.androidrik.rikkahub.data.sync.localsnapshot.LocalSnapshotService>().registerSchedule()

        // 后台图片缓存温和收敛 + 系统内存压力分级释放（主线程注册 ProcessLifecycleOwner）
        BackgroundMemoryTrimController(
            context = this,
            scope = get<AppScope>(),
            okHttpClientsProvider = {
                listOfNotNull(
                    runCatching { get<OkHttpClient>() }.getOrNull(),
                    runCatching { get<OkHttpClient>(app.androidrik.rikkahub.di.IMAGE_OKHTTP_QUALIFIER) }.getOrNull(),
                )
            },
        ).also {
            memoryTrimController = it
            it.register()
        }

        // 做梦（V3）：接上触发面（轮末 / 切后台 / 启动补漏）。**主线程调用**——
        // ProcessLifecycleOwner 要求在主线程注册观察者（与 ChatNotificationManager 同款）。
        // 整理本身仍然只在设置里那个助手级开关开着时才跑（门控在 scheduler 的 worker 契约里）。
        get<MemoryConsolidationRuntime>().start()

        // 做梦墙钟触发（P1）：配置流常驻对账——排首槽 / 错过重排 / 模式切走撤闹钟。
        // 只排闹钟不直接执行（BOOT/后台态的 BG-FGS 限制，见 MemoryTriggerScheduleManager）。
        get<MemoryTriggerScheduleManager>().start()

        // SCHEMA_VERSION 漂移哨兵（design-db-downgrade-rebuild.md §0）：Room 真实开库版本
        // vs 常量。编译期闸门是 SchemaVersionConsistencyTest（schemas/ 最新 JSON 对账），
        // 这里是运行时兜底。漂移即抛（2026-10-31 拍板：接 CrashHandler 上报）——crash 文件
        // 落 logs/crash-*.txt、下次启动进 SafeMode 展示（进入即清标记，不会循环崩）。
        // **不能用 AppScope**：它的 CoroutineExceptionHandler 会把异常吞成 Log.e，
        // 走不到 CrashHandler 挂的默认 uncaught handler；这里是故意的裸协程（毫秒级即结束）。
        CoroutineScope(Dispatchers.Default).launch {
            val actual = runCatching { get<AppDatabase>().openHelper.writableDatabase.version }
                .getOrElse { e ->
                    Log.e(TAG, "schema version canary: database failed to open", e)
                    return@launch
                }
            check(actual == AppDatabase.SCHEMA_VERSION) {
                "SCHEMA_VERSION drifted: Room opened version=$actual, " +
                    "constant=${AppDatabase.SCHEMA_VERSION}"
            }
        }

        // 插件内核:先启动状态加载,再注册内置插件(register 内部等待加载完成,
        // 避免"注册早于读取"导致持久化的启用状态被默认值覆盖)
        get<PluginManager>().also { manager ->
            manager.start()
            get<AppScope>().launch {
                installPluginToolUIBridge(manager)
                installPluginChatAppearanceBridge(manager)
                installBuiltInPlugins(manager)
                runCatching { manager.register(BuiltinChatAppearancePlugin) }
                    .onFailure { Log.e(TAG, "failed to register appearance plugin", it) }
                // 已安装的 JSON 规则插件物化回注册表(与内置插件同一套状态与开关)
                runCatching {
                    get<app.androidrik.rikkahub.data.plugin.rules.RulePluginInstaller>()
                        .restoreAll(
                            get<app.androidrik.rikkahub.data.plugin.rules.JsonRulePluginStore>().read()
                        )
                }.onFailure { Log.e(TAG, "failed to restore rule plugins", it) }
                // 已安装的 JS 沙箱插件同样物化(沙箱实例按需创建,这里只注册)
                runCatching {
                    get<app.androidrik.rikkahub.data.plugin.js.JsPluginInstaller>()
                        .restoreAll(
                            get<app.androidrik.rikkahub.data.plugin.js.JsPluginStore>().read()
                        )
                }.onFailure { Log.e(TAG, "failed to restore js plugins", it) }
            }
        }

        // 初始化日志落盘目录 + 应用持久化的落盘开关（在生成/网络发生前就绪）
        initLogToFile()

        // Start WebServer if enabled in settings
        startWebServerIfEnabled()

        // Start keep-alive foreground service if enabled in settings
        startKeepAliveIfEnabled()

        // 定时任务 sweeper 对账（design-scheduled-ai-tasks §三）：有启用任务才排唯一周期工作
        reconcileScheduledTasks()

        // Resume media generations interrupted by the last process death
        resumeMediaCreations()

        // P0.5：上一个进程遗留的 run 标成 interrupted（账本不会自己变终态）
        reconcileAgentRuns()

        // Increment launch count
        incrementLaunchCount()

        // 非首帧工作两级错峰（借鉴 BiliPai 34c73bfe6/35ca60a83）：
        // 1.5s 后执行可降级预热/元数据装载，3.0s 后执行纯磁盘清理、对账与存量搬迁。
        schedulePostReadyStaggered(
            scope = get<AppScope>(),
            preloadTasks = listOf(
                "quickjs_preload" to ::preloadQuickJs,
                "tokenizer_preload" to ::preloadTokenizer,
                "extract_builtin_skills" to ::extractBuiltinSkills,
                "update_models_dev" to ::updateModelsDev,
            ),
            maintenanceTasks = listOf(
                "delete_temp_files" to ::deleteRetiredTempFiles,
                "purge_expired_exports" to { purgeExpiredExports(readyAt) },
                "cleanup_tool_outputs" to ::cleanupToolOutputs,
                "check_workspace_integrity" to ::checkWorkspaceIntegrity,
                "report_orphan_background_tasks" to ::reportOrphanBackgroundTasks,
                "sync_managed_files" to ::syncManagedFiles,
                "migrate_legacy_avatars" to ::migrateLegacyAvatars,
                "migrate_legacy_backgrounds" to ::migrateLegacyBackgrounds,
                "skill_update_monitor" to { get<app.androidrik.rikkahub.service.SkillUpdateMonitor>().start() },
            ),
            onError = { name, e -> Log.e(TAG, "staggered postReadyInit task '$name' failed", e) },
        )

        // Composer.setDiagnosticStackTraceMode(ComposeStackTraceMode.Auto)
    }

    // QuickJS native 库预热（#9）：Ready 之后无路径依赖它立即就绪，eval_javascript 使用点会幂等补齐。
    private fun preloadQuickJs() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching { QuickJsInit.ensureInitialized() }
                .onFailure { Log.e(TAG, "quickjs preload failed (will retry on first use)", it) }
        }
    }

    // 真 tokenizer 预热：预热完成前所有 estimateTokens 走字符启发式兜底，装好后挂持久化计数缓存。
    private fun preloadTokenizer() {
        get<AppScope>().launch(Dispatchers.Default) {
            val startedAt = SystemClock.elapsedRealtime()
            val ok = TokenizerRegistry.installFromClasspath()
            Log.i(
                TAG,
                "tokenizer install ok=$ok vocab=${TokenizerRegistry.current?.vocabSize} " +
                    "in ${SystemClock.elapsedRealtime() - startedAt}ms",
            )
            TokenizerRegistry.lastError?.let { Log.e(TAG, "tokenizer install failed", it) }
            if (ok) {
                TokenCountDiskCache.attach(filesDir)
                Log.i(TAG, "token count cache entries=${TokenCountDiskCache.size}")
            }
        }
    }

    private fun resumeMediaCreations() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<MediaCreationService>().resumePending()
                get<ScheduledMediaRunner>().reconcile()
            }.onFailure {
                Log.e(TAG, "resumeMediaCreations failed", it)
            }
        }
    }

    /**
     * P0.5 启动对账：把上一个进程遗留的 pending/running/awaiting_approval 标成
     * [AgentRunEntity.STATUS_INTERRUPTED]。
     *
     * 只改状态，**不重试、不恢复半截生成**——生成协程已随进程消失，谎称「恢复」
     * 比显示「已中断」更糟。失败只记日志：对账不是启动阻塞项，下一次启动还会再对。
     */
    private fun reconcileAgentRuns() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                val reconciled = AgentRunReconciler(
                    agentRunDAO = get<AgentRunDAO>(),
                ).reconcileProcessRestart()
                if (reconciled > 0) {
                    Log.i(TAG, "reconcileAgentRuns: $reconciled unfinished run(s) marked interrupted")
                }
            }.onFailure {
                Log.e(TAG, "reconcileAgentRuns failed", it)
            }
            get<app.androidrik.rikkahub.service.ChatService>().startNoticeDelivery()
        }
    }

    private val processBornAt = System.currentTimeMillis()

    private fun reconcileScheduledTasks() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                val repository = get<app.androidrik.rikkahub.data.scheduled.ScheduledTaskRepository>()
                repository.interruptOldApprovals(processBornAt)
                get<ScheduledTaskSweeperKeeper>().rearm(repository)
            }.onFailure {
                Log.e(TAG, "reconcileScheduledTasks failed", it)
            }
        }
    }

    private fun incrementLaunchCount() {
        get<AppScope>().launch {
            runCatching {
                // 只原子改 launch_count 单键：原实现「读整份快照 → copy → update() 整份写回」
                // 在启动时机极早、读链尚未产出真实数据时会把默认值当用户数据写回，
                // 抹掉全部设置（上游 70b382f5 修的正是这条路径）。
                val count = get<SettingsStore>().incrementLaunchCount()
                Log.i(TAG, "incrementLaunchCount: $count")
            }.onFailure {
                Log.e(TAG, "incrementLaunchCount failed", it)
            }
        }
    }

    private fun checkWorkspaceIntegrity() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<WorkspaceRepository>().checkIntegrity()
            }.onFailure {
                Log.e(TAG, "checkWorkspaceIntegrity failed", it)
            }
        }
    }

    /**
     * 报告上个进程遗留、本进程注册表不认识的 shell 任务进程（P3）。
     *
     * **只报告**：这些进程可能仍在正常产出（例如用户期待的长下载），注册表丢失不等于应当终止；
     * 自动清理必须由用户设置显式开启，P3 先提供可见的诊断日志。
     */
    private fun reportOrphanBackgroundTasks() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<WorkspaceRepository>().findOrphanBackgroundTaskMarkers()
            }.onSuccess { markers ->
                if (markers.isNotEmpty()) {
                    Log.w(
                        TAG,
                        "reportOrphanBackgroundTasks: ${markers.size} orphan shell task process(es) " +
                            "from a previous process: ${markers.joinToString()}",
                    )
                }
            }.onFailure {
                Log.e(TAG, "reportOrphanBackgroundTasks failed", it)
            }
        }
    }

    private fun deleteRetiredTempFiles() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<StorageUsageManager>().clearRetiredTemps()
            }.onSuccess { failures ->
                if (failures.isNotEmpty()) Log.w(TAG, "Failed to remove ${failures.size} retired directories")
            }.onFailure {
                Log.e(TAG, "deleteRetiredTempFiles failed", it)
            }
        }
    }

    /**
     * 清理导出留存区（`files/exports`）中已过期的文件。
     *
     * 与 [deleteRetiredTempFiles] 的"清空"不同：留存区是**用户想留的产物**，按 TTL 清理
     * （`Settings.exportRetentionDays`，0 = 不清理）。见 `docs/design/design-export-retention.md` §4.3。
     *
     * **必须读 `settingsFlowRaw.first()`** 而不是 `settingsFlow.value`——后者在 DataStore
     * 尚未加载时是 `Settings.dummy()`（全默认），会静默用默认值而非用户设置
     * （同 [initLogToFile] 里记录的坑）。
     *
     * 顺带清掉写入中断残留的临时文件（`.tmp-` 前缀）：它们未被登记进 `managed_files`，
     * 若不清理会永远留在盘上。
     */
    private fun purgeExpiredExports(readyAt: Long) {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                val dir = File(filesDir, FileFolders.EXPORTS)
                if (!dir.isDirectory) return@runCatching
                // 延迟执行时本次启动的导出可能仍在写入，只处理 Ready 之前的残留。
                dir.listFiles()
                    ?.filter { it.isFile && it.name.startsWith(EXPORT_TEMP_PREFIX) && it.lastModified() < readyAt }
                    ?.forEach { file ->
                        if (!file.delete()) {
                            Log.w(TAG, "purgeExpiredExports: failed to delete temp ${file.name}")
                        }
                    }

                val retentionDays = get<SettingsStore>().settingsFlowRaw.first().exportRetentionDays
                val cutoff = exportRetentionCutoff(retentionDays, System.currentTimeMillis())
                // null = 用户在设置里关掉了 TTL：仍要对账库里的孤儿记录（见下方 syncFolder）
                if (cutoff != null) {
                    var removed = 0
                    dir.listFiles()?.forEach { file ->
                        if (file.isFile && isExportExpired(file.lastModified(), cutoff)) {
                            if (file.delete()) {
                                removed++
                            } else {
                                Log.w(TAG, "purgeExpiredExports: failed to delete ${file.name}")
                            }
                        }
                    }
                    if (removed > 0) {
                        Log.i(TAG, "purgeExpiredExports: removed $removed expired export(s) " +
                            "(retention=${retentionDays}d)")
                    }
                }

                // 删盘之后必须对账 managed_files：原实现只删文件、不删行，于是「文件管理 → 导出」
                // 会一直显示已清理的幽灵条目（看起来像 TTL 没生效），这些行也永久留在数据库里。
                // syncFolder 同时把磁盘上未登记的文件补录回来（写盘成功但落库失败的情况）。
                val synced = get<FilesManager>().syncFolder(FileFolders.EXPORTS)
                if (synced.removed > 0) {
                    Log.i(TAG, "purgeExpiredExports: dropped ${synced.removed} stale managed_files row(s)")
                }
            }.onFailure {
                Log.e(TAG, "purgeExpiredExports failed", it)
            }
        }
    }

    private fun cleanupToolOutputs() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                val dir = File(filesDir, FileFolders.TOOL_OUTPUTS)
                if (dir.exists()) {
                    dir.deleteRecursivelyNoFollow()
                }
            }
        }
    }

    private fun extractBuiltinSkills() {
        get<AppScope>().launch(Dispatchers.IO) {
            get<SkillManager>().ensureBuiltinSkillsExtracted()
        }
    }

    /**
     * 装载 / 刷新 models.dev 模型元数据（上下文长度、模态、能力）。
     *
     * 后台协程：本地缓存或 assets 快照的解析 + 每天一次的网络刷新都在 IO 上，
     * 绝不把启动拖成等网络；装载前的查询会回落到 ModelRegistry 原有的 token 规则。
     */
    private fun updateModelsDev() {
        get<AppScope>().launch {
            get<ModelsDevUpdater>().start()
        }
    }

    private fun syncManagedFiles() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                get<FilesManager>().syncFolder()
                // avatars 目录同样对账：搬迁（或用户直接放文件）后 managed_files 要跟上
                get<FilesManager>().syncFolder(FileFolders.AVATARS)
            }.onFailure {
                Log.e(TAG, "syncManagedFiles failed", it)
            }
        }
    }

    /**
     * 把老版本留在 `upload/` 的头像搬进 `avatars/` 并改写引用（上游 #2127 的存量部分）。
     *
     * 幂等且静默失败：没有可搬的就直接返回，单个头像搬不动就保持原状（引用不改）。
     */
    private fun migrateLegacyAvatars() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                AvatarMigration.migrate(
                    context = this@RikkaHubApp,
                    repository = get(),
                    settingsStore = get(),
                )
            }.onFailure {
                Log.e(TAG, "migrateLegacyAvatars failed", it)
            }
        }
    }

    /** 把老版本遗留在 `upload/` 的助手背景搬进 `backgrounds/`（#2127 同款坑，2026-10-31）。 */
    private fun migrateLegacyBackgrounds() {
        get<AppScope>().launch(Dispatchers.IO) {
            runCatching {
                BackgroundsMigration.migrate(
                    context = this@RikkaHubApp,
                    repository = get(),
                    settingsStore = get(),
                )
            }.onFailure {
                Log.e(TAG, "migrateLegacyBackgrounds failed", it)
            }
        }
    }

    private fun startWebServerIfEnabled() {
        get<AppScope>().launch {
            runCatching {
                delay(500)
                val settings = get<SettingsStore>().settingsFlowRaw.first()
                if (settings.webServerEnabled) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            this@RikkaHubApp,
                            android.Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        Log.w(TAG, "startWebServerIfEnabled: notification permission not granted, skipping")
                        return@launch
                    }
                    if (Build.VERSION.SDK_INT >= 37 &&
                        !settings.webServerLocalhostOnly &&
                        ContextCompat.checkSelfPermission(
                            this@RikkaHubApp,
                            android.Manifest.permission.ACCESS_LOCAL_NETWORK
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        Log.w(TAG, "startWebServerIfEnabled: local network permission not granted, skipping")
                        return@launch
                    }
                    val intent = Intent(this@RikkaHubApp, WebServerService::class.java).apply {
                        action = WebServerService.ACTION_START
                        putExtra(WebServerService.EXTRA_PORT, settings.webServerPort)
                        putExtra(WebServerService.EXTRA_LOCALHOST_ONLY, settings.webServerLocalhostOnly)
                    }
                    startForegroundService(intent)
                }
            }.onFailure {
                Log.e(TAG, "startWebServerIfEnabled failed", it)
            }
        }
    }

    /**
     * 初始化日志落盘：指定目录 + 应用持久化开关。
     *
     * 同步执行（不 launch）以确保在网络/生成开始前就绪——[Logging] 的落盘写入是
     * 触发性追加，开关状态在进程早期必须正确。
     */
    private fun initLogToFile() {
        Logging.initLogDirectory(File(filesDir, FileFolders.LOGS))
        // 必须读 settingsFlowRaw（真实 DataStore 流）：settingsFlow.value 在 DataStore 尚未加载时
        // 是 Settings.dummy()（全默认 false），同步读会永远得到「关闭」——这正是「开关开着却不写文件」的坑。
        // 持续跟随（而非只读一次）：用户在 Log 页切换后即使不经由直接 setter 也能生效
        get<AppScope>().launch {
            runCatching {
                get<SettingsStore>().settingsFlowRaw.collect { settings ->
                    Logging.setFileLoggingEnabled(settings.logToFileEnabled)
                    // 两个开关都要跟随：只恢复落盘而请求记录重置为关时，文件会一直是空的（静默失效）
                    Logging.setRequestLoggingEnabled(settings.recordRequestsEnabled)
                }
            }.onFailure {
                Log.w(TAG, "initLogToFile: failed to observe settings, keeping logging off", it)
            }
        }
    }

    private fun startKeepAliveIfEnabled() {
        get<AppScope>().launch {
            runCatching {
                delay(500)
                if (!KeepAliveService.isEnabled(this@RikkaHubApp)) return@launch
                // 前台服务的常驻通知必须可见：无通知权限时不启动（设置页有引导）
                if (!KeepAliveService.hasNotificationPermission(this@RikkaHubApp)) {
                    Log.w(TAG, "startKeepAliveIfEnabled: notification permission not granted, skipping")
                    return@launch
                }
                KeepAliveService.start(this@RikkaHubApp)
            }.onFailure {
                Log.e(TAG, "startKeepAliveIfEnabled failed", it)
            }
        }
    }

    private fun createNotificationChannel() {
        val notificationManager = NotificationManagerCompat.from(this)
        val chatCompletedChannel = NotificationChannelCompat
            .Builder(
                CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_HIGH
            )
            .setName(getString(R.string.notification_channel_chat_completed))
            .setVibrationEnabled(true)
            .build()
        notificationManager.createNotificationChannel(chatCompletedChannel)

        val chatLiveUpdateChannel = NotificationChannelCompat
            .Builder(
                CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_LOW
            )
            .setName(getString(R.string.notification_channel_chat_live_update))
            .setVibrationEnabled(false)
            .build()
        notificationManager.createNotificationChannel(chatLiveUpdateChannel)

        val webServerChannel = NotificationChannelCompat
            .Builder(WEB_SERVER_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.notification_channel_web_server))
            .setVibrationEnabled(false)
            .setShowBadge(false)
            .build()
        notificationManager.createNotificationChannel(webServerChannel)

        val keepAliveChannel = NotificationChannelCompat
            .Builder(KEEP_ALIVE_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.notification_channel_keep_alive))
            .setVibrationEnabled(false)
            .setShowBadge(false)
            .build()
        notificationManager.createNotificationChannel(keepAliveChannel)

        val phoneUseDisplayChannel = NotificationChannelCompat
            .Builder(PHONE_USE_DISPLAY_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.notification_channel_phone_use_display))
            .setVibrationEnabled(false)
            .setShowBadge(false)
            .build()
        notificationManager.createNotificationChannel(phoneUseDisplayChannel)

        val mediaCreationChannel = NotificationChannelCompat
            .Builder(MEDIA_CREATION_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName(getString(R.string.media_creation_title))
            .build()
        notificationManager.createNotificationChannel(mediaCreationChannel)

        val scheduledRunChannel = NotificationChannelCompat
            .Builder(SCHEDULED_RUN_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName(getString(R.string.notification_channel_scheduled_run))
            .build()
        notificationManager.createNotificationChannel(scheduledRunChannel)

        val backupChannel = NotificationChannelCompat
            .Builder(BACKUP_NOTIFICATION_CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName("备份与恢复")
            .setDescription("备份 / 恢复任务进度；离开备份页后任务继续运行")
            .setVibrationEnabled(false)
            .setShowBadge(false)
            .build()
        notificationManager.createNotificationChannel(backupChannel)

        val subagentApprovalChannel = NotificationChannelCompat
            .Builder(
                SUBAGENT_APPROVAL_NOTIFICATION_CHANNEL_ID,
                NotificationManagerCompat.IMPORTANCE_HIGH
            )
            .setName(getString(R.string.notification_channel_subagent_approval))
            .setDescription(getString(R.string.notification_channel_subagent_approval_desc))
            .setVibrationEnabled(true)
            .build()
        notificationManager.createNotificationChannel(subagentApprovalChannel)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        memoryTrimController?.onTrimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        memoryTrimController?.onLowMemory()
    }

    override fun onTerminate() {
        super.onTerminate()
        get<AppScope>().cancel()
        stopService(Intent(this, WebServerService::class.java))
    }
}

class AppScope : CoroutineScope by CoroutineScope(
    SupervisorJob()
        + Dispatchers.Main
        + CoroutineName("AppScope")
        + CoroutineExceptionHandler { _, e ->
        Log.e(TAG, "AppScope exception", e)
    }
)
