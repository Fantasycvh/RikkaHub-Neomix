package app.androidrik.rikkahub.di

import app.androidrik.rikkahub.data.db.dao.WorkspaceDAO
import okhttp3.OkHttpClient
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.draft.CHAT_DRAFTS_FILE_NAME
import app.androidrik.rikkahub.data.draft.ChatDraftStore
import app.androidrik.rikkahub.data.sync.WorkspaceBackupHelper
import android.content.Context
import app.androidrik.rikkahub.data.files.FileConversationScanner
import app.androidrik.rikkahub.data.files.FileFolders
import app.androidrik.rikkahub.data.files.FileRefSync
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.files.SkillManager
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.WorldBookTimingRepository
import app.androidrik.rikkahub.data.repository.FavoriteRepository
import app.androidrik.rikkahub.data.repository.FolderRepository
import app.androidrik.rikkahub.data.repository.FilesRepository
import app.androidrik.rikkahub.data.repository.GenMediaRepository
import app.androidrik.rikkahub.data.repository.GenerationFailureStore
import app.androidrik.rikkahub.data.repository.MemoryConsolidationRepository
import app.androidrik.rikkahub.data.repository.MediaCreationRepository
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.repository.SharedMemoryRepository
import app.androidrik.rikkahub.data.repository.MemoryFileRepository
import app.androidrik.rikkahub.data.repository.TranslationHistoryRepository
import app.androidrik.rikkahub.data.scheduled.ScheduledTaskRepository
import app.androidrik.rikkahub.data.repository.sandboxSessions
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.data.storage.StorageUsageManager
import app.androidrik.workspace.ProotBackgroundLauncher
import app.androidrik.workspace.ProotShellRunner
import app.androidrik.workspace.ReadOnlyMountSnapshots
import app.androidrik.workspace.RootfsInstaller
import app.androidrik.workspace.WorkspaceBindMount
import app.androidrik.workspace.WorkspaceManager
import app.androidrik.workspace.ssh.SshConnectionPool
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map
import org.koin.dsl.module
import org.koin.dsl.onClose
import java.io.File

val repositoryModule = module {
    single { WorldBookTimingRepository(get()) }
    single { MemoryFileRepository(get()) }
    single {
        SharedMemoryRepository(
            database = get(),
            memories = get(),
            assistants = get<SettingsStore>().settingsFlow.filterNot { it.init }.map { it.assistants },
        )
    }
    single {
        ChatDraftStore(
            storageFile = File(get<FilesManager>().getFilesDir(), CHAT_DRAFTS_FILE_NAME),
            scope = get<AppScope>(),
        )
    }
    single {
        app.androidrik.rikkahub.data.cards.CardStateStore(filesDir = get<FilesManager>().getFilesDir())
    }
    single {
        ConversationRepository(
            get(), get(), get(), get(), get(), get(), get(), get(), get(), get(),
            cardStateStore = get(),
            appScope = get(),
            generationFailures = GenerationFailureStore(get<Context>().noBackupFilesDir),
        )
    }

    single {
        FolderRepository(get(), get())
    }

    single {
        MediaCreationRepository(
            context = get(),
            database = get(),
            dao = get(),
            json = get(),
        )
    }

    single {
        val database: AppDatabase = get()
        MemoryRepository(
            memoryDAO = database.memoryDao(),
            transactions = get(),
            historyDAO = database.memoryHistoryDao(),
            trashDAO = database.memoryTrashDao(),
            scheduledTasks = get(),
        )
    }

    single {
        GenMediaRepository(get())
    }

    single {
        FilesRepository(get())
    }

    single {
        TranslationHistoryRepository(get())
    }

    single {
        val database: AppDatabase = get()
        ScheduledTaskRepository(database.scheduledTaskDao())
    }

    single {
        FavoriteRepository(get())
    }

    single {
        val context: Context = get()
        // 同一实例既做同步执行也做后台任务启动：预检/命令行构造只有一份实现，避免两处漂移
        val prootRunner = ProotShellRunner(
            nativeLibraryDir = File(context.applicationInfo.nativeLibraryDir),
        )
        WorkspaceManager(
            baseDir = WorkspaceBackupHelper.workspacesDir(context),
            shellRunner = prootRunner,
            // 同一份挂载表既用于 PRoot 的 -b 参数, 也用于文件工具的路径解析, 避免两处漂移
            bindMounts = listOf(
                WorkspaceBindMount(
                    source = File(context.filesDir, FileFolders.SKILLS).apply { mkdirs() },
                    target = "/skills",
                ),
                WorkspaceBindMount(
                    source = File(context.filesDir, FileFolders.BUILTIN_SKILLS).apply { mkdirs() },
                    target = "/builtin_skills",
                ),
                WorkspaceBindMount(
                    source = File(context.filesDir, FileFolders.TOOL_OUTPUTS).apply { mkdirs() },
                    target = "/tool_outputs",
                ),
                WorkspaceBindMount(
                    source = File(context.filesDir, FileFolders.UPLOAD).apply { mkdirs() },
                    target = "/upload",
                    // 只读挂载（design-readonly-mount-snapshots）：shell 前必须先快照，
                    // 否则 workspace_shell 的 rm/写操作会绕过工具层保护删掉用户上传原件
                    readOnly = true,
                ),
            ),
            backgroundLauncher = ProotBackgroundLauncher(prootRunner),
            // 只读挂载快照存储（design-readonly-mount-snapshots §3.3）：全局一份，跨工作区复用
            readOnlySnapshotStorage = File(context.filesDir, ReadOnlyMountSnapshots.DIRECTORY),
            // 后台任务时长上限可配（Tier 1）：此单例首次注入发生在首次会话/工作区使用时，
            // DataStore 已加载完毕（dummy 值 = Settings 默认值 30，即使真提前读也回落到原行为）
            maxBackgroundTaskLifetimeMillis =
                get<SettingsStore>().settingsFlow.value.workspaceTaskMaxDurationMinutes * 60_000L,
        )
    }

    single {
        SshConnectionPool()
    } onClose { it?.close() }

    single {
        RootfsInstaller(get())
    }

    single {
        val dao: WorkspaceDAO = get()
        // Keep the app proxy and TLS settings, but never send sandbox traffic through request loggers.
        val client = get<OkHttpClient>().newBuilder().apply {
            interceptors().clear()
            networkInterceptors().clear()
            cookieJar(okhttp3.CookieJar.NO_COOKIES)
            cache(null)
            eventListener(okhttp3.EventListener.NONE)
        }.build()
        WorkspaceRepository(dao, get(), get(), get(), get(), sandboxSessions(dao, client))
    }

    single {
        FilesManager(get(), get(), get(), get(), get())
    }

    single {
        app.androidrik.rikkahub.data.files.AttachmentDocumentReader(
            cacheDir = get<android.content.Context>().cacheDir,
        )
    }

    single {
        FileConversationScanner(get(), get(), get())
    }

    // SettingFilesVM 构造依赖 + 冷启动 message_file_ref 回填（RikkaHubApp.backfillFileRefsIfPending）
    // 都按类型取它；Phase B（daf709f67d）加构造参数时漏了注册，缺定义时 VM 创建抛
    // InstanceCreationException、回填被 runCatching 静默吞掉。
    single {
        FileRefSync(get(), get(), get<FilesManager>().getFilesDir())
    }

    single {
        StorageUsageManager(get<Context>())
    }

    single {
        app.androidrik.rikkahub.tikz.TikzCacheSolidifier(
            context = get<Context>(),
            database = get(),
            conversationRepository = get(),
            chatService = get(),
        )
    }

    single {
        SkillManager(get(), get())
    }
    single { app.androidrik.rikkahub.service.SkillUpdateMonitor(get(), get(), get(), get()) }

    /**
     * 做梦（V3）的数据面：门控、基线与进度都在这里（见 `docs/design/design-memory-consolidation.md` §3）。
     *
     * 两个 lambda 是刻意的：助手列表与「按 id 载会话」都按需取，避免把整个 Settings / Conversation
     * 仓库拖进构造，也让这一层在 JVM 单测里能替换成假数据。
     */
    single {
        val settingsStore: SettingsStore = get()
        val conversationRepository: ConversationRepository = get()
        val database: AppDatabase = get()
        MemoryConsolidationRepository(
            consolidationDAO = get(),
            reviewCursorDAO = database.memoryReviewCursorDao(),
            assistants = { settingsStore.settingsFlow.first().assistants },
            conversationLoader = { id -> conversationRepository.getConversationById(id) },
            config = { settingsStore.settingsFlow.first().memoryTriggerConfig },
            fileProgressDAO = database.memoryFileProgressDao(),
            minimumAutoIntervalMillis = { settingsStore.settingsFlow.first().memoryConsolidationBudget.autoMinIntervalMillis },
        )
    }
}
