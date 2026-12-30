package app.androidrik.rikkahub.ui.pages.setting.components

import app.androidrik.ai.provider.isDeepSeekEndpoint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.scale
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton as OutlinedButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.dokar.sonner.ToastType
import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import app.androidrik.rikkahub.ui.components.ui.AppContainedLoadingIndicator as ContainedLoadingIndicator
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearWavyProgressIndicator
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.ai.provider.ApiKeyEntry
import app.androidrik.ai.provider.ChatGPTLoginMode
import app.androidrik.ai.provider.ChatGPTRegistration
import app.androidrik.ai.provider.ClaudePromptCacheTtl
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderQuota
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.supportsQuota
import app.androidrik.rikkahub.data.ai.account.AccountLoginStatus
import app.androidrik.rikkahub.data.ai.account.CodexAuth
import app.androidrik.rikkahub.data.datastore.chatGPTAccountsFor
import app.androidrik.rikkahub.data.ai.account.ProviderAccountManager
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.utils.DragOrderState
import app.androidrik.rikkahub.utils.reorderForDrag
import app.androidrik.rikkahub.data.datastore.DEFAULT_PROVIDERS
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.DragDropVertical
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import app.androidrik.rikkahub.ui.context.LocalToaster
import androidx.compose.ui.platform.LocalResources
import app.androidrik.rikkahub.ui.components.ai.displayPercent
import app.androidrik.rikkahub.ui.components.ai.label
import app.androidrik.rikkahub.ui.components.ai.longLabel
import app.androidrik.rikkahub.ui.components.ai.rememberProviderQuota
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupIcon
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import app.androidrik.rikkahub.utils.openUrl
import app.androidrik.rikkahub.utils.toMessageTimeString
import app.androidrik.oauth.CustomTabsOAuthAuthorizationLauncher
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.DashboardSpeed02
import me.rerere.hugeicons.stroke.Login03
import me.rerere.hugeicons.stroke.Logout03
import me.rerere.hugeicons.stroke.UserCircle
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.reflect.KClass
import kotlin.time.toJavaInstant

@Composable
fun ProviderConfigure(
    provider: ProviderSetting,
    modifier: Modifier = Modifier,
    onEdit: (provider: ProviderSetting) -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
    ) {
        // 账号类提供商（ChatGPT / Grok）的 API 格式由登录方式决定，不参与类型切换
        if (!provider.builtIn && provider !is ProviderSetting.Account) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ProviderSetting.Types.forEachIndexed { index, option ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = ProviderSetting.Types.size
                        ),
                        // 用显式展示名而非 `KClass.simpleName`：后者在 release 下是 R8
                        // 混淆后的短名（it9/ft9/bt9），只有正式版会暴露——见 ProviderSetting.Types
                        label = { Text(option.displayName) },
                        selected = provider::class == option.type,
                        onClick = { onEdit(provider.convertTo(option.type)) }
                    )
                }
            }
        }

        when (provider) {
            is ProviderSetting.OpenAI -> ProviderConfigureOpenAI(provider, onEdit)
            is ProviderSetting.Google -> ProviderConfigureGoogle(provider, onEdit)
            is ProviderSetting.Claude -> ProviderConfigureClaude(provider, onEdit)
            is ProviderSetting.ChatGPT -> ProviderConfigureAccount(
                provider = provider,
                onEdit = onEdit,
                serviceName = "ChatGPT",
                plan = if (provider.loginMode == ChatGPTLoginMode.CODEX) {
                    provider.credential?.plan?.let { plan ->
                        "ChatGPT ${CodexAuth.planDisplayName(plan)}"
                    }
                } else null,
                disclaimer = stringResource(R.string.setting_provider_page_chatgpt_disclaimer),
            )

            is ProviderSetting.Grok -> ProviderConfigureAccount(
                provider = provider,
                onEdit = onEdit,
                serviceName = "Grok",
                plan = null,
                disclaimer = stringResource(R.string.setting_provider_page_grok_disclaimer),
            )
        }

        // 思考强度映射的提供商级兜底：模型级覆盖优先于它，它优先于内置映射（见 ReasoningOverride）
        ReasoningOverrideSettings(
            title = stringResource(R.string.setting_provider_page_reasoning_override_provider),
            description = stringResource(R.string.setting_provider_page_reasoning_override_provider_desc),
            override = provider.reasoningOverride,
            onUpdate = { onEdit(provider.copyProvider(reasoningOverride = it)) }
        )
    }
}

fun ProviderSetting.convertTo(type: KClass<out ProviderSetting>): ProviderSetting {
    if (this::class == type) return this

    // convertTo 只在 API Key 类之间切换；账号类没有这些字段，调用方也不应走到这里
    val apiKeySetting = this as? ProviderSetting.ApiKey ?: return this
    val apiKey = when (apiKeySetting) {
        is ProviderSetting.OpenAI -> apiKeySetting.apiKey
        is ProviderSetting.Google -> apiKeySetting.apiKey
        is ProviderSetting.Claude -> apiKeySetting.apiKey
    }
    val apiKeys = when (apiKeySetting) {
        is ProviderSetting.OpenAI -> apiKeySetting.apiKeys
        is ProviderSetting.Google -> apiKeySetting.apiKeys
        is ProviderSetting.Claude -> apiKeySetting.apiKeys
    }
    val sourceBaseUrl = when (apiKeySetting) {
        is ProviderSetting.OpenAI -> apiKeySetting.baseUrl
        is ProviderSetting.Google -> apiKeySetting.baseUrl
        is ProviderSetting.Claude -> apiKeySetting.baseUrl
    }
    val highSafety = when (apiKeySetting) {
        is ProviderSetting.OpenAI -> apiKeySetting.deepseekSafetyCheck
        is ProviderSetting.Claude -> apiKeySetting.deepseekSafetyCheck
        else -> false
    }
    val withdrawStreamRefusal = when (apiKeySetting) {
        is ProviderSetting.OpenAI -> apiKeySetting.deepseekWithdrawStreamRefusal
        is ProviderSetting.Claude -> apiKeySetting.deepseekWithdrawStreamRefusal
        else -> false
    }
    val quotaQuery = apiKeySetting.quotaQuery
    val targetDefaultBaseUrl = when (type) {
        ProviderSetting.OpenAI::class -> ProviderSetting.OpenAI().baseUrl
        ProviderSetting.Google::class -> ProviderSetting.Google().baseUrl
        ProviderSetting.Claude::class -> ProviderSetting.Claude().baseUrl
        else -> error("Unsupported provider type: $type")
    }
    val convertedBaseUrl = sourceBaseUrl.convertToTargetBaseUrl(targetDefaultBaseUrl)

    return when (type) {
        ProviderSetting.OpenAI::class -> ProviderSetting.OpenAI(
            deepseekSafetyCheck = highSafety,
            deepseekWithdrawStreamRefusal = withdrawStreamRefusal,
            id = this.id, enabled = this.enabled, name = this.name, models = this.models,
            proxy = this.proxy, customHeaders = this.customHeaders,
            builtIn = this.builtIn, description = this.description, shortDescription = this.shortDescription,
            apiKey = apiKey, apiKeys = apiKeys, baseUrl = convertedBaseUrl,
            quotaQuery = quotaQuery, reasoningOverride = this.reasoningOverride
        )
        ProviderSetting.Google::class -> ProviderSetting.Google(
            id = this.id, enabled = this.enabled, name = this.name, models = this.models,
            proxy = this.proxy, customHeaders = this.customHeaders,
            builtIn = this.builtIn, description = this.description, shortDescription = this.shortDescription,
            apiKey = apiKey, apiKeys = apiKeys, baseUrl = convertedBaseUrl,
            quotaQuery = quotaQuery, reasoningOverride = this.reasoningOverride
        )
        ProviderSetting.Claude::class -> ProviderSetting.Claude(
            deepseekSafetyCheck = highSafety,
            deepseekWithdrawStreamRefusal = withdrawStreamRefusal,
            id = this.id, enabled = this.enabled, name = this.name, models = this.models,
            proxy = this.proxy, customHeaders = this.customHeaders,
            builtIn = this.builtIn, description = this.description, shortDescription = this.shortDescription,
            apiKey = apiKey, apiKeys = apiKeys, baseUrl = convertedBaseUrl,
            quotaQuery = quotaQuery, reasoningOverride = this.reasoningOverride
        )
        else -> error("Unsupported provider type: $type")
    }
}

internal fun ProviderSetting.defaultBaseUrlForReset(): String {
    val defaultProvider = DEFAULT_PROVIDERS.find { it.id == id }
    if (defaultProvider != null) {
        when (this) {
            is ProviderSetting.OpenAI -> if (defaultProvider is ProviderSetting.OpenAI) return defaultProvider.baseUrl
            is ProviderSetting.Google -> if (defaultProvider is ProviderSetting.Google) return defaultProvider.baseUrl
            is ProviderSetting.Claude -> if (defaultProvider is ProviderSetting.Claude) return defaultProvider.baseUrl
            is ProviderSetting.Account -> return ""
        }
    }
    return when (this) {
        is ProviderSetting.OpenAI -> ProviderSetting.OpenAI().baseUrl
        is ProviderSetting.Google -> ProviderSetting.Google().baseUrl
        is ProviderSetting.Claude -> ProviderSetting.Claude().baseUrl
        is ProviderSetting.Account -> ""
    }
}

internal fun ProviderSetting.resetBaseUrlToDefault(): ProviderSetting {
    val defaultBaseUrl = defaultBaseUrlForReset()
    return when (this) {
        is ProviderSetting.OpenAI -> this.copy(baseUrl = defaultBaseUrl)
        is ProviderSetting.Google -> this.copy(baseUrl = defaultBaseUrl)
        is ProviderSetting.Claude -> this.copy(baseUrl = defaultBaseUrl)
        is ProviderSetting.Account -> this
    }
}

internal fun ProviderSetting.isUsingDefaultBaseUrl(): Boolean {
    val baseUrl = when (this) {
        is ProviderSetting.OpenAI -> this.baseUrl
        is ProviderSetting.Google -> this.baseUrl
        is ProviderSetting.Claude -> this.baseUrl
        is ProviderSetting.Account -> return true
    }
    return baseUrl == defaultBaseUrlForReset()
}

private fun String.convertToTargetBaseUrl(targetDefaultBaseUrl: String): String {
    val sourceUrl = this.toHttpUrlOrNull() ?: return this
    val sourceHost = sourceUrl.host.lowercase()
    if (sourceHost in OFFICIAL_PROVIDER_HOSTS) return targetDefaultBaseUrl
    val targetUrl = targetDefaultBaseUrl.toHttpUrlOrNull() ?: return this
    val convertedPath = sourceUrl.encodedPath.convertToTargetPath(targetUrl.encodedPath)
    return sourceUrl.newBuilder().encodedPath(convertedPath).build().toString()
}

private fun String.convertToTargetPath(targetPath: String): String {
    val source = this.normalizePath()
    val target = targetPath.normalizePath()
    val replaced = when {
        source.lowercase().endsWith(V1_BETA_SUFFIX) -> source.dropLast(V1_BETA_SUFFIX.length) + target
        source.lowercase().endsWith(V1_SUFFIX) -> source.dropLast(V1_SUFFIX.length) + target
        source.isBlank() -> target
        else -> source + target
    }
    return replaced.normalizePath()
}

private fun String.normalizePath(): String {
    val value = this.trim()
    if (value.isEmpty() || value == "/") return ""
    val path = if (value.startsWith("/")) value else "/$value"
    return path.trimEnd('/')
}

private fun String.isValidBaseUrl(): Boolean = this.toHttpUrlOrNull() != null

private const val OPENAI_OFFICIAL_HOST = "api.openai.com"
private const val GOOGLE_OFFICIAL_HOST = "generativelanguage.googleapis.com"
private const val CLAUDE_OFFICIAL_HOST = "api.anthropic.com"
private const val V1_SUFFIX = "/v1"
private const val V1_BETA_SUFFIX = "/v1beta"
private val OFFICIAL_PROVIDER_HOSTS = setOf(
    OPENAI_OFFICIAL_HOST,
    GOOGLE_OFFICIAL_HOST,
    CLAUDE_OFFICIAL_HOST
)

@Composable
private fun ProviderConfigureOpenAI(
    provider: ProviderSetting.OpenAI,
    onEdit: (provider: ProviderSetting.OpenAI) -> Unit
) {
    val toaster = LocalToaster.current

    provider.description()

    OutlinedTextField(
        value = provider.name,
        onValueChange = { onEdit(provider.copy(name = it)) },
        label = { Text(stringResource(R.string.setting_provider_page_name)) },
        modifier = Modifier.fillMaxWidth(),
    )

    // 多 key 编辑器：每 key 一框 + 启用开关（兼容旧单 key 字段展示）
    ProviderApiKeysEditor(
        keys = provider.apiKeys,
        legacyKey = provider.apiKey,
        onChange = { newKeys -> onEdit(provider.copy(apiKeys = newKeys)) },
    )

    OutlinedTextField(
        value = provider.baseUrl,
        onValueChange = { onEdit(provider.copy(baseUrl = it.trim())) },
        label = { Text(stringResource(R.string.setting_provider_page_api_base_url)) },
        modifier = Modifier.fillMaxWidth(),
        isError = provider.baseUrl.isNotBlank() && !provider.baseUrl.isValidBaseUrl(),
    )

    // API 路径按协议切换：Response API 用 responsesPath，Chat Completions 用 chatCompletionsPath
    //（对齐上游 a61d116d：此前 Response API 路径固定 /responses，中转端点无法自定义）
    OutlinedTextField(
        value = if (provider.useResponseApi) provider.responsesPath else provider.chatCompletionsPath,
        onValueChange = {
            onEdit(
                if (provider.useResponseApi) {
                    provider.copy(responsesPath = it.trim())
                } else {
                    provider.copy(chatCompletionsPath = it.trim())
                }
            )
        },
        label = { Text(stringResource(R.string.setting_provider_page_api_path)) },
        modifier = Modifier.fillMaxWidth(),
        enabled = !provider.builtIn,
    )

    val responseAPIWarning = stringResource(R.string.setting_provider_page_response_api_warning)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.setting_provider_page_response_api))
        Switch(
            checked = provider.useResponseApi,
            onCheckedChange = {
                onEdit(provider.copy(useResponseApi = it))
                if (it && provider.baseUrl.toHttpUrlOrNull()?.host != "api.openai.com") {
                    toaster.show(message = responseAPIWarning, type = ToastType.Warning)
                }
            }
        )
    }

    if (provider.isDeepSeekEndpoint) {
        DeepSeekSafetySetting(
            high = provider.deepseekSafetyCheck,
            onHighChange = { onEdit(provider.copy(deepseekSafetyCheck = it)) },
            withdrawStreamRefusal = provider.deepseekWithdrawStreamRefusal,
            onWithdrawStreamRefusalChange = { onEdit(provider.copy(deepseekWithdrawStreamRefusal = it)) },
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.setting_provider_page_include_history_reasoning))
        Switch(
            checked = provider.includeHistoryReasoning,
            onCheckedChange = { onEdit(provider.copy(includeHistoryReasoning = it)) }
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.setting_provider_page_enable))
        Switch(
            checked = provider.enabled,
            onCheckedChange = { onEdit(provider.copy(enabled = it)) }
        )
    }
}

@Composable
private fun DeepSeekSafetySetting(
    high: Boolean,
    onHighChange: (Boolean) -> Unit,
    withdrawStreamRefusal: Boolean,
    onWithdrawStreamRefusalChange: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.setting_provider_page_deepseek_safety_check), Modifier.weight(1f))
                Switch(
                    checked = high,
                    onCheckedChange = onHighChange
                )
            }
            Text(
                text = stringResource(R.string.setting_provider_page_deepseek_safety_check_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.setting_provider_page_deepseek_withdraw_stream_refusal),
                    Modifier.weight(1f),
                )
                Switch(
                    checked = withdrawStreamRefusal,
                    onCheckedChange = onWithdrawStreamRefusalChange
                )
            }
            Text(
                text = stringResource(R.string.setting_provider_page_deepseek_withdraw_stream_refusal_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProviderConfigureClaude(
    provider: ProviderSetting.Claude,
    onEdit: (provider: ProviderSetting.Claude) -> Unit
) {
    provider.description()

    OutlinedTextField(
        value = provider.name,
        onValueChange = { onEdit(provider.copy(name = it)) },
        label = { Text(stringResource(R.string.setting_provider_page_name)) },
        modifier = Modifier.fillMaxWidth(),
        maxLines = 3,
    )

    // 多 key 编辑器：每 key 一框 + 启用开关（兼容旧单 key 字段展示）
    ProviderApiKeysEditor(
        keys = provider.apiKeys,
        legacyKey = provider.apiKey,
        onChange = { newKeys -> onEdit(provider.copy(apiKeys = newKeys)) },
    )

    OutlinedTextField(
        value = provider.baseUrl,
        onValueChange = { onEdit(provider.copy(baseUrl = it.trim())) },
        label = { Text(stringResource(R.string.setting_provider_page_api_base_url)) },
        modifier = Modifier.fillMaxWidth(),
        isError = provider.baseUrl.isNotBlank() && !provider.baseUrl.isValidBaseUrl(),
    )

    if (provider.isDeepSeekEndpoint) {
        DeepSeekSafetySetting(
            high = provider.deepseekSafetyCheck,
            onHighChange = { onEdit(provider.copy(deepseekSafetyCheck = it)) },
            withdrawStreamRefusal = provider.deepseekWithdrawStreamRefusal,
            onWithdrawStreamRefusalChange = { onEdit(provider.copy(deepseekWithdrawStreamRefusal = it)) },
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.setting_provider_page_enable))
        Switch(
            checked = provider.enabled,
            onCheckedChange = { onEdit(provider.copy(enabled = it)) }
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.setting_provider_page_claude_prompt_caching))
        Switch(
            checked = provider.promptCaching,
            onCheckedChange = { onEdit(provider.copy(promptCaching = it)) }
        )
    }

    if (provider.promptCaching) {
        Text(stringResource(R.string.setting_provider_page_claude_prompt_cache_ttl))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            ClaudePromptCacheTtl.entries.forEachIndexed { index, ttl ->
                SegmentedButton(
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = ClaudePromptCacheTtl.entries.size
                    ),
                    label = {
                        Text(
                            when (ttl) {
                                ClaudePromptCacheTtl.FIVE_MINUTES -> stringResource(R.string.setting_provider_page_claude_prompt_cache_ttl_5m)
                                ClaudePromptCacheTtl.ONE_HOUR -> stringResource(R.string.setting_provider_page_claude_prompt_cache_ttl_1h)
                            }
                        )
                    },
                    selected = provider.promptCacheTtl == ttl,
                    onClick = { onEdit(provider.copy(promptCacheTtl = ttl)) }
                )
            }
        }
    }
}

@Composable
private fun ProviderConfigureGoogle(
    provider: ProviderSetting.Google,
    onEdit: (provider: ProviderSetting.Google) -> Unit
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val serviceAccountJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        try {
            val content = context.contentResolver.openInputStream(uri)
                ?.bufferedReader()
                ?.readText()
                ?: return@rememberLauncherForActivityResult
            val json = Json.parseToJsonElement(content).jsonObject
            onEdit(
                provider.copy(
                    projectId = json["project_id"]?.jsonPrimitive?.contentOrNull?.ifEmpty { null } ?: provider.projectId,
                    serviceAccountEmail = json["client_email"]?.jsonPrimitive?.contentOrNull?.ifEmpty { null } ?: provider.serviceAccountEmail,
                    privateKey = json["private_key"]?.jsonPrimitive?.contentOrNull?.ifEmpty { null } ?: provider.privateKey,
                )
            )
            toaster.show("Service account imported", type = ToastType.Success)
        } catch (e: Exception) {
            toaster.show("Failed to import: ${e.message}", type = ToastType.Error)
        }
    }

    provider.description()

    OutlinedTextField(
        value = provider.name,
        onValueChange = { onEdit(provider.copy(name = it)) },
        label = { Text(stringResource(R.string.setting_provider_page_name)) },
        modifier = Modifier.fillMaxWidth(),
    )

    if (!(provider.vertexAI && provider.useServiceAccount)) {
        // 多 key 编辑器：每 key 一框 + 启用开关（兼容旧单 key 字段展示）
        ProviderApiKeysEditor(
            keys = provider.apiKeys,
            legacyKey = provider.apiKey,
            onChange = { newKeys -> onEdit(provider.copy(apiKeys = newKeys)) },
        )
    }

    if (!provider.vertexAI) {
        OutlinedTextField(
            value = provider.baseUrl,
            onValueChange = { onEdit(provider.copy(baseUrl = it.trim())) },
            label = { Text(stringResource(R.string.setting_provider_page_api_base_url)) },
            modifier = Modifier.fillMaxWidth(),
            isError = provider.baseUrl.isNotBlank() && (
                !provider.baseUrl.isValidBaseUrl() || !provider.baseUrl.endsWith("/v1beta")
                ),
            supportingText = if (!provider.baseUrl.endsWith("/v1beta")) {
                { Text("The base URL usually ends with `/v1beta`") }
            } else null,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.setting_provider_page_enable))
        Switch(
            checked = provider.enabled,
            onCheckedChange = { onEdit(provider.copy(enabled = it)) }
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.setting_provider_page_vertex_ai))
        Switch(
            checked = provider.vertexAI,
            onCheckedChange = { onEdit(provider.copy(vertexAI = it)) }
        )
    }

    if (provider.vertexAI) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.setting_provider_page_use_service_account))
            Switch(
                checked = provider.useServiceAccount,
                onCheckedChange = { onEdit(provider.copy(useServiceAccount = it)) }
            )
        }
    }

    if (provider.vertexAI && provider.useServiceAccount) {
        OutlinedButton(
            onClick = { serviceAccountJsonLauncher.launch(arrayOf("application/json", "*/*")) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.setting_provider_page_import_service_account_json))
        }

        OutlinedTextField(
            value = provider.serviceAccountEmail,
            onValueChange = { onEdit(provider.copy(serviceAccountEmail = it.trim())) },
            label = { Text(stringResource(R.string.setting_provider_page_service_account_email)) },
            modifier = Modifier.fillMaxWidth(),
        )

        var privateKeyVisible by remember { mutableStateOf(false) }
        OutlinedTextField(
            value = provider.privateKey,
            onValueChange = { onEdit(provider.copy(privateKey = it.trim())) },
            label = { Text(stringResource(R.string.setting_provider_page_private_key)) },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 6,
            minLines = 3,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetbrainsMono),
            visualTransformation = if (privateKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { privateKeyVisible = !privateKeyVisible }) {
                    Icon(if (privateKeyVisible) HugeIcons.ViewOff else HugeIcons.View, contentDescription = null)
                }
            },
        )

        OutlinedTextField(
            value = provider.location,
            onValueChange = { onEdit(provider.copy(location = it.trim())) },
            label = { Text(stringResource(R.string.setting_provider_page_location)) },
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = provider.projectId,
            onValueChange = { onEdit(provider.copy(projectId = it.trim())) },
            label = { Text(stringResource(R.string.setting_provider_page_project_id)) },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Gemini Interactions API")
                if (!provider.supportsInteractionsApi) {
                    Text(
                        "Available in global, us, and eu.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Switch(
                checked = provider.useInteractionsApi && provider.supportsInteractionsApi,
                enabled = provider.supportsInteractionsApi,
                onCheckedChange = { onEdit(provider.copy(useInteractionsApi = it)) },
            )
        }
        if (provider.useInteractionsApi && provider.supportsInteractionsApi) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Resume stored interactions")
                    Text(
                        "Stores eligible text-only chat turns on Google for 7 days to send only new messages on follow-up turns.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = provider.storeInteractions,
                    onCheckedChange = { onEdit(provider.copy(storeInteractions = it)) },
                )
            }
        }
        var showDeepResearch by remember(provider.id) { mutableStateOf(false) }
        OutlinedButton(
            onClick = { showDeepResearch = true },
            enabled = provider.supportsDeepResearch,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Gemini Deep Research") }
        if (!provider.supportsDeepResearch) {
            Text("Deep Research requires the global region.", style = MaterialTheme.typography.bodySmall)
        }
        if (showDeepResearch && provider.supportsDeepResearch) {
            VertexResearchSheet(provider, onDismiss = { showDeepResearch = false })
        }
    }
}

// SIWC 套餐用量、应用的用量上限和断开连接都在这里管理
private const val CHATGPT_USAGE_URL = "https://chatgpt.com/settings/usage"

/**
 * 账号类提供商（ChatGPT / Grok）的登录状态、订阅用量和说明。
 *
 * 没有 API Key / Base URL 可填：地址写死在各自的 Provider 里，凭据只能通过登录获得，
 * 这样 token 不会被配置发往第三方地址（见 `ProviderSetting.Account`）。
 */
@Composable
private fun ProviderConfigureAccount(
    provider: ProviderSetting.Account,
    onEdit: (provider: ProviderSetting) -> Unit,
    serviceName: String,
    plan: String?,
    disclaimer: String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountManager: ProviderAccountManager = koinInject()
    val loginStatus by accountManager.loginStatus.collectAsStateWithLifecycle()
    val status = loginStatus[provider.id]
    val credential = provider.credential
    val settings = LocalSettings.current
    val toaster = LocalToaster.current
    val sessionNotRevokedWarning = stringResource(R.string.setting_provider_page_chatgpt_session_not_revoked)

    val methodGroupTitle = stringResource(R.string.setting_provider_page_chatgpt_login_method)
    val siwcModeLabel = stringResource(R.string.setting_provider_page_chatgpt_method_siwc)
    val codexModeLabel = stringResource(R.string.setting_provider_page_chatgpt_method_codex)
    if (provider is ProviderSetting.ChatGPT) {
        CardGroup(title = { Text(methodGroupTitle) }) {
            listOf(
                ChatGPTLoginMode.SIWC to siwcModeLabel,
                ChatGPTLoginMode.CODEX to codexModeLabel,
            ).forEach { (mode, label) ->
                item(
                    onClick = { scope.launch { accountManager.switchLoginMode(provider.id, mode) } },
                    supportingContent = {
                        Text(if (mode == ChatGPTLoginMode.SIWC) "api.openai.com/v1" else "chatgpt.com/backend-api/codex")
                    },
                    trailingContent = {
                        if (provider.loginMode == mode) {
                            Text("✓", color = MaterialTheme.colorScheme.primary)
                        }
                    },
                    headlineContent = { Text(label) },
                )
            }
        }
    }

    OutlinedTextField(
        value = provider.name,
        onValueChange = { onEdit(provider.copyProvider(name = it)) },
        label = { Text(stringResource(R.string.setting_provider_page_name)) },
        modifier = Modifier.fillMaxWidth(),
    )

    CardGroup(title = { Text(stringResource(R.string.setting_provider_page_account)) }) {
        if (credential != null) {
            item(
                leadingContent = { CardGroupIcon(HugeIcons.UserCircle) },
                // ListItem 的 supportingContent 只渲染第一个直接子节点：这里只有一段文本，安全
                supportingContent = plan?.let { text -> { Text(text) } },
                headlineContent = {
                    Text(credential.email ?: stringResource(R.string.setting_provider_page_signed_in))
                },
            )
            item(
                onClick = {
                    scope.launch {
                        if (!accountManager.logout(provider.id)) {
                            toaster.show(message = sessionNotRevokedWarning, type = ToastType.Warning)
                        }
                    }
                },
                leadingContent = {
                    CardGroupIcon(
                        icon = HugeIcons.Logout03,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                },
                headlineContent = { Text(stringResource(R.string.setting_provider_page_sign_out)) },
            )
        } else if (status is AccountLoginStatus.DeviceCode) {
            // 设备码登录：验证页已经自动开过一次，点这一项可以重新打开（user_code 已带上）
            item(
                onClick = {
                    CustomTabsOAuthAuthorizationLauncher.launch(context, status.verificationUrl)
                },
                leadingContent = { ContainedLoadingIndicator(modifier = Modifier.size(40.dp)) },
                overlineContent = { Text(stringResource(R.string.setting_provider_page_device_code_hint)) },
                supportingContent = { Text(stringResource(R.string.setting_provider_page_device_code_reopen)) },
                headlineContent = {
                    Text(
                        text = status.userCode,
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        fontFamily = JetbrainsMono,
                    )
                },
            )
            item(
                onClick = { accountManager.cancelLogin(provider.id) },
                leadingContent = { CardGroupIcon(HugeIcons.Cancel01) },
                headlineContent = { Text(stringResource(R.string.cancel)) },
            )
        } else if (status == AccountLoginStatus.Authorizing) {
            item(
                onClick = { accountManager.cancelLogin(provider.id) },
                leadingContent = { ContainedLoadingIndicator(modifier = Modifier.size(40.dp)) },
                supportingContent = {
                    Text(stringResource(R.string.setting_provider_page_waiting_authorization_desc))
                },
                headlineContent = { Text(stringResource(R.string.setting_provider_page_waiting_authorization)) },
            )
        } else if (provider is ProviderSetting.ChatGPT) {
            if (provider.loginMode == ChatGPTLoginMode.SIWC) {
                val savedAccounts = settings.chatGPTAccountsFor(provider)
                val lastAccount = savedAccounts.firstOrNull()
                val firstSupport: (@Composable () -> Unit)? = when {
                    status is AccountLoginStatus.Failed -> {
                        { Text(status.message, color = MaterialTheme.colorScheme.error) }
                    }
                    lastAccount != null -> {
                        { Text(lastAccount.label(savedAccounts)) }
                    }
                    else -> null
                }
                item(
                    onClick = { accountManager.startLogin(provider.id, context, ChatGPTLoginMode.SIWC, lastAccount) },
                    leadingContent = { CardGroupIcon(HugeIcons.Login03) },
                    supportingContent = firstSupport,
                    trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.setting_provider_page_continue_with_chatgpt)) },
                )
                savedAccounts.drop(1).forEach { account ->
                    item(
                        onClick = { accountManager.startLogin(provider.id, context, ChatGPTLoginMode.SIWC, account) },
                        leadingContent = { CardGroupIcon(HugeIcons.Login03) },
                        supportingContent = { Text(account.label(savedAccounts)) },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.setting_provider_page_continue_with_chatgpt)) },
                    )
                }
                if (lastAccount != null) {
                    item(
                        onClick = { accountManager.startLogin(provider.id, context, ChatGPTLoginMode.SIWC, null) },
                        leadingContent = { CardGroupIcon(HugeIcons.UserCircle) },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.setting_provider_page_chatgpt_other_account)) },
                    )
                }
            } else {
                item(
                    onClick = { accountManager.startLogin(provider.id, context, ChatGPTLoginMode.CODEX) },
                    leadingContent = { CardGroupIcon(HugeIcons.Login03) },
                    supportingContent = (status as? AccountLoginStatus.Failed)?.let { failed ->
                        { Text(failed.message, color = MaterialTheme.colorScheme.error) }
                    },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                    headlineContent = {
                        Text(stringResource(R.string.setting_provider_page_sign_in_with, serviceName))
                    },
                )
            }
        } else {
            item(
                onClick = { accountManager.startLogin(provider.id, context) },
                leadingContent = { CardGroupIcon(HugeIcons.Login03) },
                supportingContent = (status as? AccountLoginStatus.Failed)?.let { failed ->
                    { Text(failed.message, color = MaterialTheme.colorScheme.error) }
                },
                trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                headlineContent = {
                    Text(stringResource(R.string.setting_provider_page_sign_in_with, serviceName))
                },
            )
        }
    }

    if (provider.supportsQuota) {
        AccountUsage(provider)
    } else if (provider is ProviderSetting.ChatGPT && credential != null) {
        CardGroup(title = { Text(stringResource(R.string.setting_provider_page_usage)) }) {
            item(
                onClick = { context.openUrl(CHATGPT_USAGE_URL) },
                leadingContent = { CardGroupIcon(HugeIcons.DashboardSpeed02) },
                trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.setting_provider_page_chatgpt_manage_usage)) },
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.setting_provider_page_enable))
        Switch(
            checked = provider.enabled,
            onCheckedChange = { onEdit(provider.copyProvider(enabled = it)) }
        )
    }

    Text(
        text = disclaimer,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 订阅用量：每个窗口一条进度和重置时间。
 *
 * 额度查询按 provider id + 登录账号缓存 2 分钟（见 [rememberProviderQuota]），
 * 进页面、换账号都会重新查；退出登录后 [supportsQuota] 为 false，整块不再渲染。
 */
@Composable
private fun AccountUsage(provider: ProviderSetting.Account) {
    val mode = LocalSettings.current.usageDisplayMode
    val modeLabel = mode.label()
    val result = rememberProviderQuota(provider)
    val limits = result?.getOrNull() as? ProviderQuota.UsageLimits
    CardGroup(title = { Text(stringResource(R.string.setting_provider_page_usage)) }) {
        when {
            result == null -> item(
                leadingContent = { ContainedLoadingIndicator(modifier = Modifier.size(40.dp)) },
                headlineContent = { Text(stringResource(R.string.setting_provider_page_usage_loading)) },
            )

            limits == null -> item(
                leadingContent = { CardGroupIcon(HugeIcons.DashboardSpeed02) },
                supportingContent = {
                    Text(
                        text = result.exceptionOrNull()?.message.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                headlineContent = { Text(stringResource(R.string.setting_provider_page_usage_failed)) },
            )

            limits.windows.isEmpty() -> item(
                leadingContent = { CardGroupIcon(HugeIcons.DashboardSpeed02) },
                headlineContent = { Text(stringResource(R.string.setting_provider_page_usage_none)) },
            )

            else -> limits.windows.forEach { window ->
                val reached = limits.limitReached || window.usedPercent >= 100
                val displayPercent = window.displayPercent(mode)
                formItem(
                    headlineContent = { Text(window.longLabel()) },
                    supportingContent = window.resetsAt?.let { resetsAt ->
                        {
                            val time = LocalDateTime.ofInstant(
                                resetsAt.toJavaInstant(),
                                ZoneId.systemDefault(),
                            )
                            Text(stringResource(R.string.setting_provider_page_usage_resets, time.toMessageTimeString()))
                        }
                    },
                    trailingContent = {
                        Text(
                            text = "$modeLabel $displayPercent%",
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            color = if (reached) MaterialTheme.colorScheme.error else Color.Unspecified,
                        )
                    },
                ) {
                    LinearWavyProgressIndicator(
                        progress = { (displayPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = if (reached) {
                            MaterialTheme.colorScheme.error
                        } else {
                            ProgressIndicatorDefaults.linearColor
                        },
                    )
                }
            }
        }
    }
}

/**
 * 多 key 编辑器：每 key 一框 + 启用开关 + 删除；底部「添加 key」。
 * 旧单 key 字段（apiKey）有值且列表为空时，首行展示旧值，写回时迁入列表。
 */
@Composable
fun ProviderApiKeysEditor(
    keys: List<ApiKeyEntry>,
    legacyKey: String,
    onChange: (List<ApiKeyEntry>) -> Unit,
) {
    // 展示列表：结构化列表优先；空则用旧单 key 字段兜底展示（不修改数据直到用户编辑）
    val entries = remember(keys, legacyKey) {
        if (keys.isNotEmpty()) keys else ApiKeyEntry.fromLegacy(legacyKey)
    }
    // 全局显隐切换：控制所有 key 行明文/遮蔽（对齐单 key 时代的眼睛按钮）
    var keyVisible by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.setting_provider_page_api_key),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { keyVisible = !keyVisible }) {
                Icon(
                    if (keyVisible) HugeIcons.ViewOff else HugeIcons.View,
                    contentDescription = if (keyVisible) {
                        stringResource(R.string.setting_provider_page_hide_keys)
                    } else {
                        stringResource(R.string.setting_provider_page_show_keys)
                    },
                )
            }
        }
        // 拖拽排序：列表顺序即优先级（首个=首选，失败按序切下一个）
        val lazyListState = rememberLazyListState()
        // 拖动只改本地顺序、松手才落盘：onChange 最终走 DataStore 异步回流会抽搐
        val keyDragOrder = remember { DragOrderState<ApiKeyEntry>() }
        val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
            keyDragOrder.onMove(entries) { it.reorderForDrag(from.index, to.index) }
        }
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxWidth()
                // 有限高度约束：Editor 外层是普通 Column（FormItem content），
                // LazyColumn 无高度上限会崩（measure 无限约束）。条目少，固定上限足够。
                .heightIn(max = 240.dp),
        ) {
            itemsIndexed(
                items = keyDragOrder.pendingOrder ?: entries,
                // item key 必须用**稳定 id**（ApiKeyEntry.id）而非内容哈希：
                // 用 key.hashCode() 时每敲一个字符 key 就变 → 该行被销毁重建 →
                // 焦点丢失（IME 收起）+ animateItem 播放动画（抖动）——历史 bug
                key = { _, entry -> entry.id },
            ) { index, entry ->
                ReorderableItem(
                    state = reorderableState,
                    key = entry.id,
                ) { isDragging ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .scale(if (isDragging) 0.95f else 1f)
                            .animateItem(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {},
                            modifier = Modifier.longPressDraggableHandle(
                                onDragStarted = {},
                                onDragStopped = {
                                    keyDragOrder.onDragStopped { order -> onChange(order) }
                                },
                            ),
                        ) {
                            Icon(HugeIcons.DragDropVertical, contentDescription = stringResource(R.string.setting_provider_page_drag_to_reorder))
                        }
                        OutlinedTextField(
                            value = entry.key,
                            onValueChange = { newKey ->
                                val updated = entries.toMutableList().also { it[index] = entry.copy(key = newKey) }
                                onChange(updated)
                            },
                            label = { Text(stringResource(R.string.setting_provider_page_api_key)) },
                            modifier = Modifier.weight(1f),
                            visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        )
                        Switch(
                            checked = entry.enabled,
                            onCheckedChange = { enabled ->
                                val updated = entries.toMutableList().also { it[index] = entry.copy(enabled = enabled) }
                                onChange(updated)
                            },
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        IconButton(
                            onClick = {
                                val updated = entries.toMutableList().also { it.removeAt(index) }
                                onChange(updated)
                            },
                        ) {
                            Icon(HugeIcons.Delete01, contentDescription = stringResource(R.string.setting_provider_page_delete_key))
                        }
                    }
                }
            }
        }

        TextButton(
            onClick = {
                val updated = entries.toMutableList().also { it.add(ApiKeyEntry("")) }
                onChange(updated)
            },
            modifier = Modifier.align(Alignment.Start),
        ) {
            Icon(HugeIcons.Add01, contentDescription = null)
            Text(
                text = stringResource(R.string.setting_provider_page_add_key),
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

// 同一个邮箱在不同工作区下是不同的注册，邮箱重复时带上 client_id 的末尾几位区分
private fun ChatGPTRegistration.label(accounts: List<ChatGPTRegistration>): String {
    val email = email ?: return clientId
    return if (accounts.count { it.email == email } > 1) "$email (${clientId.takeLast(6)})" else email
}
