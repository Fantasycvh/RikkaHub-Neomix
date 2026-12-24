package app.androidrik.rikkahub.di

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import android.content.Context
import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.HttpHeaders
import io.pebbletemplates.pebble.PebbleEngine
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import io.requery.android.database.sqlite.SQLiteCustomExtension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.rikkahub.data.ai.account.ProviderAccountManager
import app.androidrik.mediagen.provider.MediaGenerationManager
import app.androidrik.rikkahub.data.ai.MemoryConsolidationAgent
import app.androidrik.rikkahub.data.ai.FileMemoryOrganizer
import app.androidrik.rikkahub.data.ai.MemoryConsolidationGenerationAgent
import app.androidrik.rikkahub.data.ai.MemoryConsolidationRuntime
import app.androidrik.rikkahub.data.ai.MemoryConsolidationScheduler
import app.androidrik.rikkahub.data.ai.MemoryConsolidationTrigger
import app.androidrik.rikkahub.data.ai.MemoryConsolidationWorker
import app.androidrik.rikkahub.data.ai.MemoryConsolidator
import app.androidrik.rikkahub.data.ai.AppForegroundState
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.MemoryProposalRepository
import app.androidrik.rikkahub.data.repository.MemoryProposalStore
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.repository.MemoryTransactionRunner
import app.androidrik.rikkahub.data.repository.RoomMemoryTransactionRunner
import app.androidrik.common.http.AcceptLanguageBuilder
import app.androidrik.common.android.sanitizeSensitiveText
import app.androidrik.rikkahub.BuildConfig
import app.androidrik.rikkahub.data.ai.AIRequestInterceptor
import app.androidrik.rikkahub.data.ai.RequestLoggingInterceptor
import app.androidrik.rikkahub.data.ai.transformers.AssistantTemplateLoader
import app.androidrik.rikkahub.data.ai.GenerationHandler
import app.androidrik.rikkahub.data.ai.UsageRecorder
import app.androidrik.rikkahub.data.ai.transformers.TemplateTransformer
import app.androidrik.rikkahub.data.rag.RagRepository
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.files.RemoteFileStore
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.ai.VertexResearchRepository
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.db.keepFilesOnCorruptionFactory
import app.androidrik.rikkahub.data.db.fts.createMessageFtsTables
import app.androidrik.rikkahub.data.db.fts.MessageFtsManager
import app.androidrik.rikkahub.data.db.migrations.Migration_6_7
import app.androidrik.rikkahub.data.db.migrations.Migration_11_12
import app.androidrik.rikkahub.data.db.migrations.Migration_13_14
import app.androidrik.rikkahub.data.db.migrations.Migration_14_15
import app.androidrik.rikkahub.data.db.migrations.Migration_15_16
import app.androidrik.rikkahub.data.db.migrations.Migration_27_28
import app.androidrik.rikkahub.data.db.migrations.Migration_28_29
import app.androidrik.rikkahub.data.db.migrations.Migration_40_41
import app.androidrik.rikkahub.data.db.migrations.Migration_41_42
import app.androidrik.rikkahub.data.db.migrations.Migration_43_44
import app.androidrik.rikkahub.data.db.migrations.Migration_46_47
import app.androidrik.rikkahub.data.db.migrations.Migration_47_48
import app.androidrik.rikkahub.data.db.migrations.Migration_68_69
import app.androidrik.rikkahub.data.db.migrations.Migration_69_70
import app.androidrik.rikkahub.data.db.migrations.Migration_70_71
import app.androidrik.rikkahub.data.db.migrations.Migration_71_72
import app.androidrik.rikkahub.data.db.migrations.Migration_86_87
import app.androidrik.rikkahub.data.db.migrations.Migration_84_85
import app.androidrik.rikkahub.data.db.migrations.Migration_90_91
import app.androidrik.rikkahub.data.ai.mcp.McpManager
import app.androidrik.rikkahub.data.network.RikkaProxyAuthenticator
import app.androidrik.rikkahub.data.remote.ModelsDevUpdater
import app.androidrik.rikkahub.data.ai.catalog.ProviderModelCatalogRepository
import app.androidrik.rikkahub.data.ai.catalog.FileCatalogSnapshotStore
import app.androidrik.rikkahub.data.network.SettingsProxyAuthenticator
import app.androidrik.rikkahub.data.network.SettingsProxySelector
import app.androidrik.rikkahub.data.network.SocksCredentialRegistry
import app.androidrik.rikkahub.data.network.UserAgentInterceptor
import app.androidrik.rikkahub.data.sync.BackupArchiveEngine
import app.androidrik.rikkahub.data.sync.localsnapshot.LocalSnapshotService
import app.androidrik.rikkahub.data.sync.lan.LanPairingService
import app.androidrik.rikkahub.data.sync.lan.LanSyncData
import app.androidrik.rikkahub.data.sync.lan.LanSyncService
import app.androidrik.rikkahub.data.sync.webdav.WebDavSync
import app.androidrik.search.SearchService
import app.androidrik.rikkahub.data.sync.S3Sync
import app.androidrik.rikkahub.ui.hooks.readBooleanPreference
import okhttp3.Authenticator
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.logging.HttpLoggingInterceptor
import org.koin.core.qualifier.named
import org.koin.dsl.module
import java.net.ProxySelector
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

/**
 * 强制 HTTP/1.1 的开关，给 HTTP/2 兼容性不好的代理环境用（上游 `a257c2561`）。
 * 放在 SharedPreferences 里：OkHttpClient 启动时就会构建，那时 Settings 可能还没读完，
 * 协议只能在构建时同步决定，改了要重启应用才生效。
 */
const val FORCE_HTTP1_PREFERENCE = "network_force_http1"

internal val IMAGE_OKHTTP_QUALIFIER = named("image_okhttp")

internal fun buildImageOkHttpClient(
    settingsStore: SettingsStore,
    forceHttp1: Boolean,
): OkHttpClient = buildImageOkHttpClient(
    proxySelector = SettingsProxySelector(settingsStore),
    proxyAuthenticator = SettingsProxyAuthenticator(settingsStore),
    userAgentProvider = { settingsStore.settingsFlow.value.globalUserAgent },
    forceHttp1 = forceHttp1,
)

/**
 * 专供 Coil 图片加载的轻量客户端：
 * - 独立连接池与调度器，避免远端图片与长寿命 LLM SSE/MCP 争用连接；
 * - 保留两层代理与 `FORCE_HTTP1_PREFERENCE`，收紧超时为 15s / 30s / 15s；
 * - 不挂 `RequestLoggingInterceptor` / `AIRequestInterceptor` / JSON 头改写与 HTTP 日志拦截器。
 */
internal fun buildImageOkHttpClient(
    proxySelector: ProxySelector,
    proxyAuthenticator: Authenticator,
    userAgentProvider: () -> String,
    forceHttp1: Boolean,
): OkHttpClient = OkHttpClient.Builder()
    .proxySelector(proxySelector)
    .proxyAuthenticator(proxyAuthenticator)
    .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
    .dispatcher(
        Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 12
        }
    )
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .followSslRedirects(true)
    .followRedirects(true)
    .retryOnConnectionFailure(true)
    .apply {
        if (forceHttp1) {
            protocols(listOf(Protocol.HTTP_1_1))
        }
    }
    .addInterceptor(UserAgentInterceptor("RikkaHub-Android/${BuildConfig.VERSION_NAME}", userAgentProvider))
    .build()

val dataSourceModule = module {
    single {
        SettingsStore(context = get(), scope = get(), beforeAssistantRegistration = { ids ->
            get<AppDatabase>().sharedMemoryDao().forgetAssistants(ids)
        })
    }

    // 素材上传（媒体生成参考素材等）：独立 uploadS3Config，与备份 S3 桶互不影响
    single {
        RemoteFileStore(
            settingsStore = get(),
            httpClient = get(),
            scope = get<AppScope>(),
        )
    }

    // models.dev 模型元数据：启动时装本地缓存/assets 快照，之后每天最多刷新一次（见 RikkaHubApp）
    single {
        ModelsDevUpdater(context = get(), client = get())
    }

    single {
        val context: Context = get()
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(
                Migration_6_7, Migration_11_12, Migration_13_14, Migration_14_15,
                Migration_15_16, Migration_27_28, Migration_28_29, Migration_40_41, Migration_41_42,
                Migration_43_44, Migration_46_47, Migration_47_48, Migration_68_69, Migration_69_70, Migration_70_71,
                Migration_71_72,
                Migration_84_85, Migration_86_87, Migration_90_91,
            )
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    // 旧版本搜索用 jieba 分词，会把词典解压到这里（约 14MB），现在不再需要
                    File(context.filesDir, "simple_dict").takeIf { it.exists() }?.deleteRecursively()
                    // 索引表 + conversation_id → rowid 映射表（后者让按会话增删不必扫全表）
                    createMessageFtsTables(db)
                }
            })
            .openHelperFactory(
                // 保留报损库文件（不删库）：默认 onCorruption 会删掉 .db/-wal/-shm 重建空库（上游 a09e4dc54）
                keepFilesOnCorruptionFactory(
                    RequerySQLiteOpenHelperFactory(
                        listOf(
                    RequerySQLiteOpenHelperFactory.ConfigurationOptions { options ->
                        options.customExtensions.add(
                            SQLiteCustomExtension(
                                context.applicationInfo.nativeLibraryDir + "/libsimple",
                                null
                            )
                        )
                        options
                    }
                )))
            )
            .build()
    }

    single {
        AssistantTemplateLoader(settingsStore = get())
    }

    single {
        PebbleEngine.Builder()
            .loader(get<AssistantTemplateLoader>())
            .defaultLocale(Locale.getDefault())
            .autoEscaping(false)
            .build()
    }

    single { TemplateTransformer(engine = get(), settingsStore = get()) }

    single {
        get<AppDatabase>().conversationDao()
    }

    single { get<AppDatabase>().conversationWorldBookStateDao() }

    single {
        get<AppDatabase>().memoryDao()
    }

    single {
        get<AppDatabase>().memoryConsolidationDao()
    }

    single {
        get<AppDatabase>().knowledgeBaseDao()
    }

    single {
        RagRepository(
            context = get(),
            dao = get(),
            settingsStore = get(),
            providerManager = get(),
            json = get(),
        )
    }

    single {
        get<AppDatabase>().genMediaDao()
    }

    single {
        get<AppDatabase>().mediaCreationDao()
    }

    single {
        get<AppDatabase>().messageNodeDao()
    }

    single {
        get<AppDatabase>().messageFileRefDao()
    }

    single {
        get<AppDatabase>().managedFileDao()
    }

    single {
        get<AppDatabase>().favoriteDao()
    }

    single {
        get<AppDatabase>().workspaceDao()
    }

    single {
        get<AppDatabase>().folderDao()
    }

    single {
        get<AppDatabase>().compressionCheckpointDao()
    }

    single {
        get<AppDatabase>().agentRunDao()
    }

    single {
        get<AppDatabase>().usageRecordDao()
    }

    single {
        get<AppDatabase>().translationHistoryDao()
    }

    // 用量流水写入器：每次模型请求记一行（见 UsageRecorder 与 docs/design/design-usage-stats.md）
    single {
        UsageRecorder(dao = get(), scope = get<AppScope>())
    }

    single {
        MessageFtsManager(get())
    }

    single { McpManager(settingsStore = get(), appScope = get(), filesManager = get(), appEventBus = get()) }

    single {
        GenerationHandler(
            context = get(),
            providerManager = get(),
            json = get(),
            usageRecorder = get(),
            memoryFiles = get(),
        )
    }

    single<OkHttpClient> {
        val settingsStore: SettingsStore = get()
        val acceptLang = AcceptLanguageBuilder.fromAndroid(get())
            .build()

        // 两层代理的全局层（docs/design/design-proxy-two-layer.md §二）：
        // 只装在共享 client 上——ai 模块对全局设置零感知（provider 选 Inherit 即不配置）。
        val socksRegistry = SocksCredentialRegistry()
        runCatching {
            java.net.Authenticator.setDefault(RikkaProxyAuthenticator(socksRegistry))
        }
        // 启动即刷新一次凭据表；之后随 settings 变化持续跟进（热切换，无需重建 client）
        get<AppScope>().launch {
            settingsStore.settingsFlowRaw.collect { settings ->
                socksRegistry.update(
                    globalProxy = settings.globalProxy,
                    providers = settings.providers.map { it.proxy },
                )
            }
        }

        OkHttpClient.Builder()
            .proxySelector(SettingsProxySelector(settingsStore))
            .proxyAuthenticator(SettingsProxyAuthenticator(settingsStore))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(120, TimeUnit.SECONDS)
            .followSslRedirects(true)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .apply {
                if (get<Context>().readBooleanPreference(FORCE_HTTP1_PREFERENCE, false)) {
                    protocols(listOf(Protocol.HTTP_1_1))
                }
            }
            .addInterceptor(UserAgentInterceptor("RikkaHub-Android/${BuildConfig.VERSION_NAME}") {
                settingsStore.settingsFlow.value.globalUserAgent
            })
            .addInterceptor { chain ->
                val originalRequest = chain.request()
                val requestBuilder = originalRequest.newBuilder()
                    .addHeader(HttpHeaders.AcceptLanguage, acceptLang)

                chain.proceed(requestBuilder.build())
            }
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val contentTypeHeader = request.header("Content-Type")
                if (
                    contentTypeHeader != null &&
                    contentTypeHeader.contains(";") &&
                    contentTypeHeader.substringBefore(";").trim().equals("application/json", ignoreCase = true)
                ) {
                    chain.proceed(
                        request.newBuilder()
                            .header("Content-Type", contentTypeHeader.substringBefore(";").trim())
                            .build()
                    )
                } else {
                    chain.proceed(request)
                }
            }
            .addNetworkInterceptor(RequestLoggingInterceptor())
            .addInterceptor(AIRequestInterceptor())
            .apply {
                // 仅 debug 输出 HTTP 日志：release 不挂该拦截器（避免把请求行/凭据打到 logcat）。
                if (BuildConfig.DEBUG) {
                    addInterceptor(
                        HttpLoggingInterceptor { message ->
                            // 请求行含完整 URL：预签名 query 参数（X-Amz-Signature 等）先统一脱敏再进 logcat。
                            Log.d("HttpLogging", sanitizeSensitiveText(message))
                        }.apply {
                            redactHeader("Authorization")
                            redactHeader("x-api-key")
                            redactHeader("x-goog-api-key")
                            redactHeader("Proxy-Authorization")
                            redactHeader("ChatGPT-Account-ID")
                            level = HttpLoggingInterceptor.Level.HEADERS
                        }
                    )
                }
            }
            .build().also { SearchService.init(it, get()) }
    }

    single<OkHttpClient>(IMAGE_OKHTTP_QUALIFIER) {
        val settingsStore: SettingsStore = get()
        val forceHttp1 = get<Context>().readBooleanPreference(FORCE_HTTP1_PREFERENCE, false)
        buildImageOkHttpClient(
            settingsStore = settingsStore,
            forceHttp1 = forceHttp1,
        )
    }

    single {
        ProviderManager(
            client = get(),
            context = get(),
            // 显式按实现类型取：接口无单独 definition，裸 get() 会 NoDefinitionFound
            accountCredentials = get<ProviderAccountManager>(),
        )
    }

    single { VertexResearchRepository(get(), get(), get()) }

    single(createdAtStart = true) {
        val context: Context = get()
        val manager: ProviderManager = get()
        ProviderModelCatalogRepository(
            settings = get<SettingsStore>().settingsFlow,
            store = FileCatalogSnapshotStore(java.io.File(context.noBackupFilesDir, "model-catalog")),
            parentScope = get<AppScope>(),
            fetch = { setting -> manager.getProviderByType(setting).fetchModelCatalog(setting) },
        )
    }

    single {
        MediaGenerationManager(client = get())
    }

    single {
        // 独立暴露给 BackupVM（「仅恢复对话对象」直用引擎，不借道 WebDavSync）
        BackupArchiveEngine(
            settingsStore = get(),
            json = get(),
            context = get(),
            appDatabase = get(),
        )
    }

    single {
        WebDavSync(
            settingsStore = get(),
            json = get(),
            context = get(),
            httpClient = get(),
            appDatabase = get(),
        )
    }

    single<HttpClient> {
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(20, TimeUnit.SECONDS)
                    readTimeout(10, TimeUnit.MINUTES)
                    writeTimeout(120, TimeUnit.SECONDS)
                    followSslRedirects(true)
                    followRedirects(true)
                    retryOnConnectionFailure(true)
                }
            }
        }
    }

    single {
        S3Sync(
            settingsStore = get(),
            json = get(),
            context = get(),
            httpClient = get(),
            appDatabase = get(),
        )
    }

    single {
        app.androidrik.rikkahub.data.sync.repo.IncrementalBackupService(
            context = get(), settings = get(), database = get(), httpClient = get(), json = get(),
        )
    }

    single { LocalSnapshotService(get(), get(), get(), get(), get(), get()) }

    single { LanPairingService(get(), get(), get(), get()) }
    single {
        val chat = get<app.androidrik.rikkahub.service.ChatService>()
        LanSyncData(get(), get(), get(), get(), get(), chat::isAnyTurnProcessing, chat::refreshLanConversations)
    }
    single { LanSyncService(get(), get(), get(), get()) }

    // 这里原本有一个指向 `https://api.rikka-ai.com`（上游作者自己的中转）的 Retrofit 与
    // `RikkaHubAPI`（**空接口**，全仓零调用）。那个内置供应商已从出厂默认移除 ⇒ 两者都是死代码，
    // 一并删掉：留着等于把一个已经不再提供的上游服务地址继续编进包里。
    // 见 `DefaultProviders.kt` 的 `DEFAULT_AUTO_MODEL_ID` kdoc。

    // ---- 做梦（V3）：整理 agent / worker / 触发器 / 运行时 ----
    // 全部是 single：同一记忆库不许并发跑两次（调度器内部还有 Mutex，这里是第二道）。

    // 同样必须绑定到接口：worker 要的是 MemoryConsolidationAgent
    single<MemoryConsolidationAgent> {
        MemoryConsolidationGenerationAgent(
            generationHandler = get(),
            memoryRepository = get(),
            json = get(),
        )
    }

    // 建议的落库与应用：要在 worker 之前建（MemoryConsolidator 委托给它）
    //
    // **必须显式绑定到接口 `MemoryProposalStore`**（`MemoryConsolidator` 的形参是那个窄接口）。
    // 按具体类型注册时 Koin 只认 `MemoryProposalRepository`，而 `get<MemoryProposalStore>()`
    // 会抛 `NoDefinitionFound`——**真机装机当场崩在 Application.onCreate**
    // （`Could not create instance for '[Singleton: …]'` → `No definition found for type …`）。
    // 与下面那条 worker 绑定是**同一个坑的第二例**：源码扫描守卫看不出这种绑定缺失，
    // 只有真机（或 Koin 的 verify）能发现。已在 `MemoryProposalWiringTest` 补一条守卫钉住。
    // All memory DAOs and nested units of work join this same Room database transaction.
    single<MemoryTransactionRunner> { RoomMemoryTransactionRunner(get<AppDatabase>()) }
    single { FileMemoryOrganizer(get(), get()) }

    single<MemoryProposalStore> {
        val database: AppDatabase = get()
        MemoryProposalRepository(
            proposalDAO = database.memoryProposalDao(),
            memoryRepository = get(),
            transactions = get(),
            memoryFiles = get(),
        )
    }

    // 必须显式绑定到**接口**：调度器要的是 MemoryConsolidationWorker，
    // 按具体类型注册时 Koin 只认 MemoryConsolidator，`get()` 会抛 NoDefinitionFound——
    // 真机才发现（源码扫描守卫看不出这种绑定缺失）
    single<MemoryConsolidationWorker> {
        val memoryRepository: MemoryRepository = get()
        val settingsStore: SettingsStore = get()
        MemoryConsolidator(
            repository = get(),
            memories = { memoryId -> memoryRepository.getMemoriesOfAssistant(memoryId) },
            agent = get(),
            settings = { settingsStore.settingsFlow.first() },
            proposals = get(),
            transactions = get(),
            memoryFiles = get(),
            fileOrganizer = get(),
        )
    }

    single { AppForegroundState() }

    single {
        val foreground: AppForegroundState = get()
        val settingsStore: SettingsStore = get()
        MemoryConsolidationScheduler(
            // **必须是后台调度器**：AppScope 是 Dispatchers.Main，而整理要跑模型循环、
            // 切轮次、数 token——放主线程等于拿输入响应当代价（同 AppScope 的那批主线程账单）。
            // 只换 dispatcher，Job 仍挂在 AppScope 上（进程级生命周期不变）。
            scope = CoroutineScope(get<AppScope>().coroutineContext + Dispatchers.Default),
            worker = get(),
            isAppVisible = { foreground.isForeground },
            // 触发方式配置每次事件现读（改了立刻生效，见 MemoryTriggerConfig 的 kdoc）
            config = { settingsStore.settingsFlow.first().memoryTriggerConfig },
            extractionConfig = { settingsStore.settingsFlow.first().memoryExtraction },
            loadConversation = { id -> get<ConversationRepository>().getConversationById(id) },
        )
    }

    single {
        val conversationRepository: ConversationRepository = get()
        MemoryConsolidationTrigger(
            scheduler = get(),
            conversations = { id -> conversationRepository.getConversationById(id) },
        )
    }

    single {
        MemoryConsolidationRuntime(
            trigger = get(),
            scheduler = get(),
            foreground = get(),
            appEventBus = get(),
            appScope = get<AppScope>(),
        )
    }
}
