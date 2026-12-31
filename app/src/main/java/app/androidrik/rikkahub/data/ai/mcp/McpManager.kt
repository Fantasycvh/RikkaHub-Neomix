package app.androidrik.rikkahub.data.ai.mcp

import android.content.Context
import androidx.core.net.toUri
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import mcp4k.client.Client
import mcp4k.types.ImageContent
import mcp4k.types.TextContent
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.event.AppEventBus
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.files.saveUploadFromBytes
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.data.model.GroupMcpGrant
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

// 工具可能等待审批，折叠桥也要等到执行时才知道目标。两层超时必须取自同一次调用的配置。
internal suspend fun <T : Any> McpCommonOptions.withMcpToolTimeout(
    toolName: String,
    block: suspend (timeoutSeconds: Int) -> T,
): T {
    val limit = toolExecutionTimeoutMillis()
    return withTimeoutOrNull(limit) { block(effectiveTimeoutSeconds()) }
        ?: error("MCP tool $toolName timed out after ${limit / 1000}s without returning a result.")
}

/**
 * MCP 子系统的公共入口。
 *
 * 这里仅协调配置、OAuth、连接注册表与 UI 内容转换；单个服务器的连接状态机由
 * [McpSessionRegistry] 管理，OAuth 协议细节由 [McpOAuthCoordinator] 管理。
 */
class McpManager(
    private val settingsStore: SettingsStore,
    private val appScope: AppScope,
    private val filesManager: FilesManager,
    appEventBus: AppEventBus,
) {
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followSslRedirects(true)
        .followRedirects(true)
        .build()

    private val httpClient = HttpClient(OkHttp) {
        engine {
            // OAuth 继续使用原有客户端，只有工具传输需要覆盖最长的自定义超时。
            preconfigured = okHttpClient.newBuilder()
                .readTimeout(MCP_TRANSPORT_READ_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                .build()
        }
    }

    private val statusStore = McpStatusStore()
    private val oauthCoordinator = McpOAuthCoordinator(
        settingsStore = settingsStore,
        appScope = appScope,
        appEventBus = appEventBus,
        oauthClient = McpOAuthClient(okHttpClient),
        updateStatus = statusStore::update,
    )
    private val sessionRegistry = McpSessionRegistry(
        settingsStore = settingsStore,
        appScope = appScope,
        httpClient = httpClient,
        oauthCoordinator = oauthCoordinator,
        statusStore = statusStore,
    )

    init {
        appScope.launch {
            settingsStore.settingsFlow
                .map { settings -> settings.mcpServers }
                .distinctUntilChanged()
                .collect(sessionRegistry::reconcile)
        }
    }

    val syncingStatus: StateFlow<Map<Uuid, McpStatus>>
        get() = statusStore.status

    fun getClient(config: McpServerConfig): Client? = sessionRegistry.getClient(config.id)

    fun getServerInstructions(serverId: Uuid): String? =
        sessionRegistry.getServerInstructions(serverId)
            ?: settingsStore.settingsFlow.value.mcpServers
                .find { it.id == serverId }
                ?.commonOptions
                ?.instructions
                ?.let(::normalizeMcpServerInstructions)

    fun getStatus(config: McpServerConfig): Flow<McpStatus> = sessionRegistry.getStatus(config.id)

    fun getAllAvailableTools(enabledServerIds: Set<Uuid>? = null): List<Triple<Uuid, String, McpTool>> {
        val settings = settingsStore.settingsFlow.value
        val allowed = enabledServerIds ?: settings.getCurrentAssistant().mcpServers
        return settings.mcpServers
            .filter { it.commonOptions.enable && it.id in allowed }
            .flatMap { server ->
                server.commonOptions.tools
                    .filter { tool -> tool.enable }
                    .map { tool -> Triple(server.id, server.commonOptions.name, tool) }
            }
    }

    fun getAvailableSkills(assistant: Assistant): List<McpSkillRef> =
        settingsStore.settingsFlow.value.mcpServers
            .filter { it.commonOptions.enable && it.id in assistant.mcpServers }
            .flatMap { it.availableSkills() }

    suspend fun readSkill(skill: McpSkillRef, path: String?): String =
        sessionRegistry.readSkill(skill.serverId, skill.uri, path)

    suspend fun callTool(serverId: Uuid, toolName: String, args: JsonObject, expectedGroupGrant: GroupMcpGrant? = null,
        beforeCall: (suspend () -> Unit)? = null): List<UIMessagePart> {
        val options = settingsStore.settingsFlow.value.mcpServers.firstOrNull { it.id == serverId }?.commonOptions
            ?: return listOf(UIMessagePart.Text("Failed to execute MCP tool: server no longer configured"))
        return options.withMcpToolTimeout(toolName) { timeoutSeconds ->
            val result = try {
                sessionRegistry.callTool(serverId, toolName, args, timeoutSeconds, expectedGroupGrant, beforeCall)
            } catch (e: McpClientUnavailableException) {
                return@withMcpToolTimeout listOf(
                    UIMessagePart.Text("Failed to execute MCP tool: ${e.message ?: e.javaClass.name}")
                )
            }
            result.content.map { content ->
                when (content) {
                    is TextContent -> UIMessagePart.Text(content.text)
                    is ImageContent -> convertImageContentToFilePart(content)
                    else -> UIMessagePart.Text(JsonInstant.encodeToString(content))
                }
            }
        }
    }

    suspend fun addClient(config: McpServerConfig) = sessionRegistry.addClient(config)

    suspend fun removeClient(config: McpServerConfig) = sessionRegistry.removeClient(config)

    suspend fun syncAll() = sessionRegistry.syncAll()

    fun startAuthorization(config: McpServerConfig, context: Context) {
        oauthCoordinator.startAuthorization(config, context)
    }

    fun cancelAuthorization(config: McpServerConfig) {
        oauthCoordinator.cancelAuthorization(config.id)
    }

    suspend fun clearAuthorization(config: McpServerConfig) {
        val freshConfig = oauthCoordinator.clearAuthorization(config)
        sessionRegistry.addClient(freshConfig)
    }

    private suspend fun convertImageContentToFilePart(image: ImageContent): UIMessagePart.Image {
        val bytes = Base64.decode(image.data)
        val extension = android.webkit.MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(image.mimeType) ?: "bin"
        val entity = filesManager.saveUploadFromBytes(
            bytes = bytes,
            displayName = "mcp_image.$extension",
            mimeType = image.mimeType,
        )
        return UIMessagePart.Image(url = filesManager.getFile(entity).toUri().toString())
    }
}
