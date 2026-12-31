package app.androidrik.rikkahub.data.ai.mcp

import android.util.Log
import io.ktor.client.HttpClient
import mcp4k.client.CacheMode
import mcp4k.client.Client
import mcp4k.client.ClientOptions
import mcp4k.client.VersionNegotiationMode
import mcp4k.client.VersionNegotiationOptions
import mcp4k.ext.SkillsClient
import mcp4k.protocol.RequestOptions
import mcp4k.transport.SseClientTransport
import mcp4k.transport.SseOptions
import mcp4k.transport.StreamableHttpClientTransport
import mcp4k.transport.StreamableHttpOptions
import mcp4k.transport.Transport
import mcp4k.types.CallToolResult
import mcp4k.types.Implementation
import mcp4k.types.McpHttpException
import mcp4k.types.McpProtocolException
import mcp4k.types.Tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import app.androidrik.ai.core.InputSchema
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.model.GroupMcpGrant
import app.androidrik.rikkahub.data.model.availableGroupMcpTools
import app.androidrik.rikkahub.data.model.matchesGroupGrant
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

private const val TAG = "McpSessionRegistry"
private const val MAX_RECONNECT_ATTEMPTS = 5
private const val BASE_RECONNECT_DELAY_MS = 1000L
private const val MAX_RECONNECT_DELAY_MS = 30000L
private val PING_TIMEOUT = 10.seconds
private val SKILL_LIST_TIMEOUT = 15.seconds

// 列表会随设置一起持久化，服务器可以返回任意多个
private const val MAX_SKILLS_PER_SERVER = 200
private const val MAX_SKILL_TEXT_BYTES = 256 * 1024

/** 单个 MCP Server 的全部运行时状态。 */
internal class McpSession(initialConfig: McpServerConfig) {
    @Volatile
    var generation = Any()
        private set

    @Volatile
    var config: McpServerConfig = initialConfig
        @Synchronized set(value) {
            if (!hasSameConnectionParameters(field, value)) generation = Any()
            field = value
        }

    fun matches(expected: Any, connection: McpServerConfig): Boolean =
        generation === expected && hasSameConnectionParameters(config, connection)

    @Volatile
    var connectedGeneration: Any? = null

    @Volatile
    var client: Client? = null

    @Volatile
    var connectedConfig: McpServerConfig? = null

    val lifecycleMutex = Mutex()
    var reconnectJob: Job? = null
    var reconnectAttempt: Int = 0
}

private sealed interface ConnectResult {
    data object Success : ConnectResult
    data object Stale : ConnectResult
    data object NeedsAuthorization : ConnectResult
    data object Failed : ConnectResult
}

internal class McpClientUnavailableException(message: String) : IllegalStateException(message)

internal class McpStatusStore {
    private val _status = MutableStateFlow<Map<Uuid, McpStatus>>(emptyMap())
    val status: StateFlow<Map<Uuid, McpStatus>> = _status.asStateFlow()

    fun get(configId: Uuid): Flow<McpStatus> =
        status.map { it[configId] ?: McpStatus.Idle }.distinctUntilChanged()

    fun update(configId: Uuid, status: McpStatus) {
        _status.update { current -> current + (configId to status) }
    }

    fun remove(configId: Uuid) {
        _status.update { current -> current - configId }
    }
}

/**
 * MCP 连接运行时注册表。
 *
 * 每个 serverId 对应一个 [McpSession]，该 Session 的连接、同步、关闭和重连通过同一把 Mutex 串行执行。
 * Client 只有在 connect 与首次工具同步都成功后才对外可见。
 */
internal class McpSessionRegistry(
    private val settingsStore: SettingsStore,
    private val appScope: AppScope,
    private val httpClient: HttpClient,
    private val oauthCoordinator: McpOAuthCoordinator,
    private val statusStore: McpStatusStore,
    private val mtlsClientFactory: McpTlsClientFactory = McpTlsClientFactory(),
) {
    private val sessions = ConcurrentHashMap<Uuid, McpSession>()
    private val mtlsClients = ConcurrentHashMap<Uuid, Pair<McpClientCertificate, HttpClient>>()

    fun getClient(configId: Uuid): Client? {
        val session = sessions[configId] ?: return null
        val client = session.client ?: return null
        val stored = settingsStore.settingsFlow.value.mcpServers.find { it.id == configId }
        return client.takeIf {
            session === sessions[configId] && client === session.client && session.connectedGeneration === session.generation &&
                session.connectedConfig?.acceptsCatalog(stored) == true
        }
    }

    fun getServerInstructions(configId: Uuid): String? =
        normalizeMcpServerInstructions(getClient(configId)?.instructions)

    fun getStatus(configId: Uuid): Flow<McpStatus> = statusStore.get(configId)

    fun reconcile(configs: List<McpServerConfig>) {
        val activeConfigs = configs
            .filter { it.commonOptions.enable && it.commonOptions.name.isNotBlank() }
            .associateBy { it.id }

        (sessions.keys - activeConfigs.keys).forEach { configId ->
            val detached = sessions.remove(configId) ?: return@forEach
            oauthCoordinator.forget(configId)
            statusStore.remove(configId)
            releaseMtlsClient(configId)
            appScope.launch { closeSession(detached) }
        }

        activeConfigs.values.forEach { newConfig ->
            val existing = sessions[newConfig.id]
            if (existing == null) {
                val session = McpSession(newConfig)
                if (sessions.putIfAbsent(newConfig.id, session) == null) {
                    appScope.launch { addClient(newConfig) }
                }
                return@forEach
            }

            // 地址变了，针对旧地址的授权流程不再有意义
            if (existing.config.serverUrl != newConfig.serverUrl) {
                oauthCoordinator.abortAuthorization(newConfig.id)
            }
            val mustReconnect = !hasSameConnectionParameters(existing.config, newConfig)
            existing.config = newConfig
            if (mustReconnect) {
                appScope.launch { addClient(newConfig) }
            }
        }
    }

    suspend fun callTool(serverId: Uuid, toolName: String, args: JsonObject, expectedGroupGrant: GroupMcpGrant? = null,
        beforeCall: (suspend () -> Unit)? = null): CallToolResult {
        val session = sessions[serverId]
            ?: throw McpClientUnavailableException("No MCP session for server $serverId")
        val freshConfig = oauthCoordinator.ensureFreshToken(session.config)
        if (!hasSameConnectionParameters(session.connectedConfig, freshConfig)) {
            session.config = freshConfig
            addClient(freshConfig)
        }

        val sdkClient = session.client
            ?: throw McpClientUnavailableException("MCP client $serverId is not connected")
        val config = session.connectedConfig ?: session.config
        if (expectedGroupGrant != null) {
            require(expectedGroupGrant.serverId == serverId && expectedGroupGrant.toolName == toolName &&
                config.matchesGroupGrant(expectedGroupGrant) &&
                availableGroupMcpTools(settingsStore.settingsFlow.value.mcpServers, setOf(expectedGroupGrant)).size == 1) {
                "MCP 连接或工具定义与群授权不匹配，请重新授权"
            }
        }
        beforeCall?.invoke()
        if (getClient(serverId) !== sdkClient) throw McpClientUnavailableException("MCP connection changed")
        Log.i(TAG, "Calling tool $toolName on $serverId (${config.commonOptions.name})")
        // 读取最新落盘超时配置：仅改超时不触发重连，下一次调用也立即生效。
        val timeoutSeconds = settingsStore.settingsFlow.value.mcpServers
            .firstOrNull { it.id == serverId }
            ?.commonOptions?.effectiveTimeoutSeconds()
            ?: config.commonOptions.effectiveTimeoutSeconds()
        return try {
            sdkClient.callTool(
                name = toolName,
                arguments = args,
                options = RequestOptions(timeout = timeoutSeconds.seconds),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when {
                e.isSessionLost() -> requestReconnect(config.id, sdkClient)
                oauthCoordinator.needsAuthorization(config, e) ->
                    statusStore.update(config.id, McpStatus.NeedsAuthorization)

                config is McpServerConfig.SseTransportServer && e !is McpProtocolException ->
                    reconnectIfUnresponsive(config.id, sdkClient)
            }
            throw e
        }
    }

    /** 读取用户启用的技能里的文本文件，[path] 为 null 时读取 SKILL.md 正文。 */
    suspend fun readSkill(serverId: Uuid, uri: String, path: String?): String {
        val session = sessions[serverId]
            ?: throw McpClientUnavailableException("No MCP session for server $serverId")
        val freshConfig = oauthCoordinator.ensureFreshToken(session.config)
        if (!hasSameConnectionParameters(session.connectedConfig, freshConfig)) {
            session.config = freshConfig
            addClient(freshConfig)
        }
        val sdkClient = session.client
            ?: throw McpClientUnavailableException("MCP client $serverId is not connected")
        fun checkSkillAccess() {
            if (getClient(serverId) !== sdkClient) throw McpClientUnavailableException("MCP connection changed")
            val stored = settingsStore.settingsFlow.value.mcpServers.find { it.id == serverId && it.commonOptions.enable }
            check(stored?.commonOptions?.skills?.any { it.uri == uri && it.enable } == true) {
                "Skill $uri is not enabled"
            }
        }
        checkSkillAccess()

        return try {
            val skillsClient = SkillsClient(sdkClient, skipInvalid = true)
            // 每次取最新条目，服务器更新过技能时校验才对得上
            val entry = skillsClient.get(uri)
            checkSkillAccess()
            val file = skillsClient.read(entry, path ?: "SKILL.md")
            checkSkillAccess()
            if (file.bytes.size > MAX_SKILL_TEXT_BYTES) {
                error("${file.uri} is too large to read (${file.bytes.size} bytes, limit $MAX_SKILL_TEXT_BYTES)")
            }
            file.body ?: file.text ?: runCatching { file.bytes.decodeToString(throwOnInvalidSequence = true) }
                .getOrElse { error("${file.uri} is a binary file and cannot be read as text") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (getClient(serverId) === sdkClient && oauthCoordinator.needsAuthorization(session.config, e)) {
                statusStore.update(serverId, McpStatus.NeedsAuthorization)
            }
            throw e
        }
    }

    suspend fun addClient(configInput: McpServerConfig) {
        // SettingsStore 是配置真源。旧任务排队后可能晚于新配置执行，不能再写回旧快照。
        val desiredConfig = settingsStore.settingsFlow.value.mcpServers.find { it.id == configInput.id }
        if (desiredConfig == null) {
            removeClient(configInput)
            return
        }
        if (!desiredConfig.commonOptions.enable || desiredConfig.commonOptions.name.isBlank()) {
            removeClient(desiredConfig)
            return
        }

        val session = sessions.computeIfAbsent(desiredConfig.id) { McpSession(desiredConfig) }
        session.config = desiredConfig
        connectSession(
            session = session,
            requestedConfig = desiredConfig,
            cancelPendingReconnect = true,
            forceReconnect = false,
        )
    }

    suspend fun removeClient(config: McpServerConfig) {
        val session = sessions.remove(config.id)
        oauthCoordinator.forget(config.id)
        if (session != null) closeSession(session)
        statusStore.remove(config.id)
        releaseMtlsClient(config.id)
    }

    suspend fun syncAll() {
        sessions.values.toList().forEach { session -> syncSession(session) }
    }

    private suspend fun connectSession(
        session: McpSession,
        requestedConfig: McpServerConfig,
        cancelPendingReconnect: Boolean,
        forceReconnect: Boolean,
    ): ConnectResult = withContext(Dispatchers.IO) {
        session.lifecycleMutex.withLock {
            if (sessions[requestedConfig.id] !== session) return@withLock ConnectResult.Stale
            if (!hasSameConnectionParameters(session.config, requestedConfig)) {
                return@withLock ConnectResult.Stale
            }

            if (cancelPendingReconnect) {
                session.reconnectJob?.cancel()
                session.reconnectJob = null
                session.reconnectAttempt = 0
            }

            val config = oauthCoordinator.ensureFreshToken(session.config)
            if (sessions[config.id] !== session ||
                !config.acceptsCatalog(settingsStore.settingsFlow.value.mcpServers.find { it.id == config.id })
            ) return@withLock ConnectResult.Stale
            session.config = config
            if (!forceReconnect &&
                session.client != null && session.connectedGeneration === session.generation &&
                hasSameConnectionParameters(session.connectedConfig, config)
            ) {
                return@withLock ConnectResult.Success
            }

            statusStore.update(config.id, McpStatus.Connecting)
            val oldClient = session.client
            session.client = null
            session.connectedConfig = null
            oldClient?.let { closeClient(it, config.commonOptions.name) }

            val generation = session.generation
            val sdkClient = createSdkClient(config)
            installCallbacks(config, sdkClient)

            try {
                sdkClient.connect(createTransport(config))
                val syncedConfig = syncTools(session, sdkClient, config, generation)
                if (syncedConfig == null || sessions[config.id] !== session ||
                    !hasSameConnectionParameters(config, syncedConfig)
                ) {
                    closeClient(sdkClient, config.commonOptions.name)
                    return@withLock ConnectResult.Stale
                }

                session.config = syncedConfig
                session.connectedConfig = syncedConfig
                session.connectedGeneration = generation
                session.client = sdkClient
                session.reconnectAttempt = 0
                statusStore.update(config.id, McpStatus.Connected)
                Log.i(TAG, "Connected MCP server ${config.id} (${config.commonOptions.name})")
                ConnectResult.Success
            } catch (e: CancellationException) {
                closeClient(sdkClient, config.commonOptions.name)
                throw e
            } catch (e: Exception) {
                closeClient(sdkClient, config.commonOptions.name)
                if (sessions[config.id] !== session || !session.matches(generation, config)) {
                    return@withLock ConnectResult.Stale
                }
                Log.e(TAG, "Failed to connect MCP server ${config.id}", e)
                if (oauthCoordinator.needsAuthorization(config, e)) {
                    statusStore.update(config.id, McpStatus.NeedsAuthorization)
                    ConnectResult.NeedsAuthorization
                } else {
                    statusStore.update(config.id, McpStatus.Error.from(e))
                    ConnectResult.Failed
                }
            }
        }
    }

    private suspend fun syncSession(session: McpSession) {
        val config = session.config
        if (session.client == null) {
            addClient(config)
            return
        }

        var reconnectConfig: McpServerConfig? = null
        withContext(Dispatchers.IO) {
            session.lifecycleMutex.withLock {
                val sdkClient = session.client ?: return@withLock
                val connectedConfig = session.connectedConfig ?: return@withLock
                val generation = session.connectedGeneration ?: return@withLock
                if (!session.matches(generation, connectedConfig)) return@withLock
                statusStore.update(config.id, McpStatus.Connecting)
                try {
                    val syncedConfig = syncTools(session, sdkClient, connectedConfig, generation)
                        ?: return@withLock
                    session.config = syncedConfig
                    if (hasSameConnectionParameters(connectedConfig, syncedConfig)) {
                        session.connectedConfig = syncedConfig
                        statusStore.update(config.id, McpStatus.Connected)
                    } else {
                        reconnectConfig = syncedConfig
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (sessions[config.id] !== session || !session.matches(generation, connectedConfig)) return@withLock
                    if (e.isSessionLost()) {
                        session.client = null
                        session.connectedConfig = null
                        closeClient(sdkClient, config.commonOptions.name)
                        reconnectConfig = session.config
                    } else if (oauthCoordinator.needsAuthorization(config, e)) {
                        statusStore.update(config.id, McpStatus.NeedsAuthorization)
                    } else {
                        statusStore.update(config.id, McpStatus.Error.from(e))
                    }
                }
            }
        }
        reconnectConfig?.let { addClient(it) }
    }

    private suspend fun syncTools(
        session: McpSession,
        sdkClient: Client,
        connectionConfig: McpServerConfig,
        generation: Any,
    ): McpServerConfig? {
        fun current() = sessions[connectionConfig.id] === session && session.matches(generation, connectionConfig)
        if (!current()) return null
        val serverTools = sdkClient.listTools(cacheMode = CacheMode.Refresh).tools
        if (!current()) return null
        val serverSkills = listSkills(sdkClient, connectionConfig)
        val serverInstructions = normalizeMcpServerInstructions(sdkClient.instructions)
        Log.i(
            TAG,
            "Synced ${serverTools.size} tools from ${connectionConfig.id}" +
                if (serverInstructions != null) " (instructions=${serverInstructions.length} chars)" else "",
        )
        var updatedConfig: McpServerConfig? = null
        settingsStore.update { old ->
            if (!current()) return@update old
            old.copy(
                mcpServers = old.mcpServers.map { storedConfig ->
                    if (!connectionConfig.acceptsCatalog(storedConfig)) return@map storedConfig
                    val tools = mergeTools(storedConfig.commonOptions.tools, serverTools)
                    storedConfig.clone(
                        commonOptions = storedConfig.commonOptions.copy(
                            tools = tools,
                            skills = serverSkills?.let { mergeSkills(storedConfig.commonOptions.skills, it) }
                                ?: storedConfig.commonOptions.skills,
                            instructions = serverInstructions,
                        )
                    ).also { updatedConfig = it }
                }
            )
        }
        return updatedConfig?.takeIf { current() }
    }

    /** 技能是可选能力，列出失败时返回 null，不影响连接和工具。 */
    private suspend fun listSkills(sdkClient: Client, config: McpServerConfig): List<McpSkill>? = try {
        val listing = SkillsClient(sdkClient, skipInvalid = true)
            .list(options = RequestOptions(timeout = SKILL_LIST_TIMEOUT))
        if (listing.invalid.isNotEmpty()) {
            Log.w(TAG, "Ignored ${listing.invalid.size} invalid skills from ${config.id}: ${listing.invalid.take(3)}")
        }
        listing.skills.take(MAX_SKILLS_PER_SERVER).map { it.toMcpSkill() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Failed to list skills from ${config.id}", e)
        null
    }

    private fun installCallbacks(config: McpServerConfig, sdkClient: Client) {
        sdkClient.onClose = {
            Log.i(TAG, "Connection closed for ${config.id} (${config.commonOptions.name})")
            requestReconnect(config.id, sdkClient)
        }
        // 后台错误不代表连接已断开，传输会自行恢复，无法恢复时才触发 onClose
        sdkClient.onError = { error ->
            Log.w(TAG, "Transport error for ${config.id}: ${error.message}")
        }
    }

    /** SSE 长连接可能在切换网络后静默失效，只表现为请求失败或超时；用 ping 区分连接失效与工具本身出错。 */
    private fun reconnectIfUnresponsive(configId: Uuid, sdkClient: Client) {
        appScope.launch {
            try {
                sdkClient.ping(RequestOptions(timeout = PING_TIMEOUT))
            } catch (e: CancellationException) {
                throw e
            } catch (_: McpProtocolException) {
                // 服务器有应答，只是不支持 ping
            } catch (_: Exception) {
                requestReconnect(configId, sdkClient)
            }
        }
    }

    /** 合并重复的断线通知，并保证每个 Session 最多只有一个重连任务。 */
    private fun requestReconnect(
        configId: Uuid,
        sourceClient: Client?,
        retryAfterFailure: Boolean = false,
    ) {
        appScope.launch {
            val session = sessions[configId] ?: return@launch
            session.lifecycleMutex.withLock {
                if (sessions[configId] !== session) return@withLock
                if (sourceClient != null && session.client !== sourceClient) return@withLock
                if (!retryAfterFailure && statusStore.status.value[configId] != McpStatus.Connected) {
                    return@withLock
                }
                if (session.reconnectJob?.isActive == true) return@withLock

                val attempt = session.reconnectAttempt + 1
                if (attempt > MAX_RECONNECT_ATTEMPTS) {
                    val failedClient = session.client
                    session.client = null
                    session.connectedConfig = null
                    failedClient?.let { closeClient(it, session.config.commonOptions.name) }
                    statusStore.update(configId, McpStatus.Error("连接断开，已达最大重连次数"))
                    return@withLock
                }

                session.reconnectAttempt = attempt
                statusStore.update(configId, McpStatus.Reconnecting(attempt, MAX_RECONNECT_ATTEMPTS))
                session.reconnectJob = appScope.launch {
                    reconnectAfterDelay(session, calculateBackoffDelay(attempt))
                }
            }
        }
    }

    private suspend fun reconnectAfterDelay(session: McpSession, delayMs: Long) {
        val runningJob = currentCoroutineContext().job
        var retry = false
        try {
            delay(delayMs)
            val latestConfig = settingsStore.settingsFlow.value.mcpServers.find {
                it.id == session.config.id &&
                    it.commonOptions.enable &&
                    it.commonOptions.name.isNotBlank()
            } ?: return
            session.config = latestConfig
            retry = connectSession(
                session = session,
                requestedConfig = latestConfig,
                cancelPendingReconnect = false,
                forceReconnect = true,
            ) == ConnectResult.Failed
        } catch (e: CancellationException) {
            throw e
        } finally {
            withContext(NonCancellable) {
                session.lifecycleMutex.withLock {
                    if (session.reconnectJob === runningJob) session.reconnectJob = null
                }
            }
        }

        if (retry) requestReconnect(session.config.id, sourceClient = null, retryAfterFailure = true)
    }

    private suspend fun closeSession(session: McpSession) = withContext(Dispatchers.IO) {
        session.lifecycleMutex.withLock {
            session.reconnectJob?.cancel()
            session.reconnectJob = null
            session.reconnectAttempt = 0
            val sdkClient = session.client
            session.client = null
            session.connectedConfig = null
            sdkClient?.let { closeClient(it, session.config.commonOptions.name) }
        }
    }

    private suspend fun closeClient(client: Client, serverName: String) {
        runCatching { client.close() }
            .onFailure { Log.w(TAG, "Failed to close MCP client $serverName", it) }
    }

    private fun createSdkClient(config: McpServerConfig): Client = Client(
        clientInfo = Implementation(name = config.commonOptions.name, version = "1.0"),
        options = ClientOptions(
            versionNegotiation = VersionNegotiationOptions(
                mode = when (config) {
                    // HTTP+SSE 只存在于使用 initialize 握手的旧协议，无需探测
                    is McpServerConfig.SseTransportServer -> VersionNegotiationMode.Legacy
                    is McpServerConfig.StreamableHTTPServer -> VersionNegotiationMode.Auto
                }
            ),
        ),
    )

    private fun createTransport(config: McpServerConfig): Transport {
        // 同名请求头按 HTTP 语义合并为逗号分隔的一个值
        val headers = config.resolvedHeaders()
            .groupBy { it.first.lowercase() }
            .values
            .associate { entries -> entries.first().first to entries.joinToString(", ") { it.second } }
        val client = clientFor(config)
        return when (config) {
            is McpServerConfig.SseTransportServer ->
                SseClientTransport(config.url, client, SseOptions(headers = headers))

            is McpServerConfig.StreamableHTTPServer ->
                StreamableHttpClientTransport(config.url, client, StreamableHttpOptions(headers = headers))
        }
    }

    /** 按 server 选择 HttpClient：配置了 mTLS 客户端证书则用独立 mTLS client（缓存），否则用默认共享 client */
    private fun releaseMtlsClient(configId: Uuid) {
        mtlsClients.remove(configId)?.second?.close()
    }

    private fun clientFor(config: McpServerConfig): HttpClient {
        val cert = config.commonOptions.clientCertificate
        if (!cert.enabled || !cert.isConfigured) {
            releaseMtlsClient(config.id)
            return httpClient
        }
        return mtlsClients.compute(config.id) { _, cached ->
            if (cached?.first == cert) return@compute cached
            cached?.second?.close()
            mtlsClientFactory.createHttpClient(cert)?.let { cert to it }
        }?.second ?: httpClient
    }

    private fun calculateBackoffDelay(attempt: Int): Long {
        val exponentialDelay = BASE_RECONNECT_DELAY_MS * (1L shl (attempt - 1).coerceAtMost(10))
        return exponentialDelay.coerceAtMost(MAX_RECONNECT_DELAY_MS)
    }

}

/** 只包含会影响实际连接的字段；工具开关和 Schema 变化不会触发重连。 */
internal data class McpConnectionKey(
    val transportType: String,
    val serverUrl: String,
    val clientName: String,
    val headers: List<Pair<String, String>>,
    val certificate: McpClientCertificate,
)

internal fun McpServerConfig.acceptsCatalog(stored: McpServerConfig?): Boolean =
    stored != null && stored.id == id && stored.commonOptions.enable &&
        stored.commonOptions.name.isNotBlank() && hasSameConnectionParameters(this, stored)

internal fun McpServerConfig.connectionKey(): McpConnectionKey = McpConnectionKey(
    transportType = when (this) {
        is McpServerConfig.SseTransportServer -> "sse"
        is McpServerConfig.StreamableHTTPServer -> "streamable_http"
    },
    serverUrl = serverUrl,
    clientName = commonOptions.name,
    headers = resolvedHeaders(),
    certificate = commonOptions.clientCertificate,
)

/** 服务器已不认识当前会话（例如重启过）。规范要求返回 404，也有不少实现返回 400。 */
private fun Throwable.isSessionLost(): Boolean =
    this is McpHttpException && (status == 404 || status == 400)

private fun hasSameConnectionParameters(
    left: McpServerConfig?,
    right: McpServerConfig?,
): Boolean = left != null && right != null && left.connectionKey() == right.connectionKey()

private fun McpServerConfig.resolvedHeaders(): List<Pair<String, String>> {
    // 设置页「添加请求头」后未填写会留下**空名称**，OkHttp 直接抛 "name is empty"，
    // 表现为整个 MCP 服务器连不上（上游 8b696c0c / #1949）。空名称条目本就无意义，丢弃。
    val base = commonOptions.headers.filter { it.first.isNotBlank() }
    val token = commonOptions.oauth?.takeIf { it.enabled }?.accessToken
    val hasAuthorization = base.any { it.first.equals("Authorization", ignoreCase = true) }
    return if (!token.isNullOrBlank() && !hasAuthorization) {
        base + ("Authorization" to "Bearer $token")
    } else {
        base
    }
}

private fun mergeTools(storedTools: List<McpTool>, serverTools: List<Tool>): List<McpTool> {
    val toolsByName = storedTools.associateBy { it.name }
    return serverTools.map { serverTool ->
        toolsByName[serverTool.name]?.copy(
            description = serverTool.description,
            inputSchema = serverTool.inputSchema.toInputSchema(),
        ) ?: McpTool(
            name = serverTool.name,
            description = serverTool.description,
            enable = true,
            inputSchema = serverTool.inputSchema.toInputSchema(),
        )
    }
}

/**
 * mcp4k 的 `Tool.inputSchema`（[JsonObject]）→ 本仓 [InputSchema]。
 *
 * **`$defs` 必须在此就地展开**（#1974 / #1968），逻辑见 [inlineSchemaRefs]。
 */
internal fun JsonObject.toInputSchema(): InputSchema {
    val properties = this["properties"] as? JsonObject
    val defs = this["\$defs"] as? JsonObject
    val rootType = (this["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    val inlined = inlineSchemaRefs(properties = properties, defs = defs, rootType = rootType)
    if (inlined.resolvedCount > 0) {
        Log.i(TAG, "toInputSchema: inlined ${inlined.resolvedCount} ref(s) from \$defs")
    }
    if (inlined.unresolvedRefs.isNotEmpty()) {
        Log.w(
            TAG,
            "toInputSchema: ${inlined.unresolvedRefs.size} unresolvable ref(s) degraded to {}: " +
                inlined.unresolvedRefs.distinct().take(5).joinToString(", "),
        )
    }
    val required = (this["required"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    return InputSchema.Obj(properties = inlined.schema, required = required)
}
