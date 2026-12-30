package app.androidrik.ai.provider

import androidx.compose.runtime.Composable
import app.androidrik.ai.core.ReasoningOverride
import app.androidrik.common.http.CustomHeader
import app.androidrik.common.http.ProviderProxy
import app.androidrik.common.settings.Enableable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.reflect.KClass
import kotlin.uuid.Uuid

/**
 * 生成失败自动重试配置。
 *
 * [delaysSeconds] 的长度即重试次数（不含首次请求），值即每次重试前的等待秒数，
 * 可表达任意阶梯节奏。默认值含义：前 5 次每 2 秒重试一次，之后 5s/10s/20s/60s/120s。
 */
@Serializable
data class RetrySetting(
    val enabled: Boolean = false,
    val delaysSeconds: List<Int> = DEFAULT_DELAYS_SECONDS,
    /** #1812：半截输出失败时保留已流式内容为草稿（默认开）；false 则照旧清空重试 */
    val keepPartialOnFailure: Boolean = true,
    /** #1812：半截输出失败后仍自动重试（默认关，给想要全自动的用户）；开时 keepPartialOnFailure 不生效 */
    val retryAfterPartial: Boolean = false,
    /** #1812：半截输出判定阈值——过滤 reasoning 后可见 Text 字符数 ≥ 该值视为「已产生有效输出」 */
    val partialOutputMinChars: Int = 50,
    /**
     * 撞输出上限（`finishReason=length` 等）时**自动续写**（默认关）。
     *
     * 为什么默认关：续写要重发整个上下文，用户可能只想要一段就停——连烧多轮的成本应由用户
     * 显式同意（这是 #1812「成本控制权在用户」的一贯取舍）。关闭时 UI 仍会提示「已达输出上限」
     * 并提供手动「继续生成」。
     *
     * 裸断流由 [autoContinueOnIncomplete] 单独控制；两类共用 [maxAutoContinuations]。
     */
    val autoContinueOnLengthTruncation: Boolean = false,
    val autoContinueOnIncomplete: Boolean = true,
    val maxAutoContinuations: Int = 3,
    val firstChunkTimeoutSeconds: Int = 300,
    val streamIdleTimeoutSeconds: Int = 90,
) {
    val effectiveMaxAutoContinuations: Int get() = maxAutoContinuations.coerceIn(0, 20)
    val firstChunkTimeoutMillis: Long get() = firstChunkTimeoutSeconds.coerceIn(5, 600) * 1000L
    val streamIdleTimeoutMillis: Long get() = streamIdleTimeoutSeconds.coerceIn(5, 600) * 1000L

    companion object {
        val DEFAULT_DELAYS_SECONDS = listOf(2, 2, 2, 2, 2, 5, 10, 20, 60, 120)

        /**
         * 解析逗号分隔的秒数序列（UI 输入），非法返回 null。
         * 允许空白；每项必须是非负整数。
         */
        fun parseDelays(text: String): List<Int>? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split(',', ',', '，').map { it.trim() }
            if (parts.any { it.isEmpty() }) return null
            return parts.map {
                it.toIntOrNull()?.takeIf { v -> v >= 0 } ?: return null
            }
        }
    }
}

@Serializable
enum class ClaudePromptCacheTtl(val apiValue: String?) {
    @SerialName("5m")
    FIVE_MINUTES(null),

    @SerialName("1h")
    ONE_HOUR("1h")
}

@Serializable
data class ApiKeyEntry(
    val key: String,
    val enabled: Boolean = true,
    /**
     * 稳定 id：UI 列表的 item key 用它而不是 [key] 的哈希。
     *
     * 为什么需要：编辑器（`ProviderApiKeysEditor`）的 LazyColumn 若以内容哈希作 key，
     * 每敲一个字符 key 就变 ⇒ Compose 视为「旧行销毁 + 新行创建」⇒ 焦点丢失（IME 收起）
     * + `animateItem` 播放消失/出现动画（界面抖动）——每个字符都抖一次（历史 bug）。
     *
     * 兼容性：参与序列化；旧 JSON 缺此字段时用默认随机值 ⇒ 进程内稳定（settings 在内存中
     * 是同一批对象），首次写回后落盘、此后跨进程也稳定。两个空 key 行也不会 key 冲突
     * （旧方案 `"".hashCode()` 恒等，添加两个空行会触发 Compose duplicate-key 崩溃）。
     */
    val id: String = Uuid.random().toString(),
) {
    /**
     * id **不参与** equals/hashCode。
     *
     * id 是 UI 列表的稳定锚点，但解析旧数据时它只能取随机默认值——若参与相等性，
     * 「同一份内容重新解析前后」会被误判为变化，任何依赖 equals 的 diff/缓存/测试
     * 断言都会被这个随机性污染（GenerationRetryTest 实测踩到：轮转副本与预期列表
     * key 全同却因 id 不同而不等）。业务身份就是 `key + enabled`。
     */
    override fun equals(other: Any?): Boolean =
        other is ApiKeyEntry && other.key == key && other.enabled == enabled

    override fun hashCode(): Int = 31 * key.hashCode() + enabled.hashCode()

    companion object {
        /** 从旧单 key 字段（空白/逗号分隔）拆出结构化列表 */
        fun fromLegacy(legacy: String): List<ApiKeyEntry> =
            legacy.split("[\\s,]+".toRegex())
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .map { ApiKeyEntry(it) }
    }
}

/** 多 key 统一读取：enabled 过滤后回退旧单 key 字段（备份兼容，单 key 用户零迁移） */
val ProviderSetting.effectiveApiKeys: String
    get() {
        // 账号类提供商没有 API Key（凭据由账号层提供）
        val apiKeyProvider = this as? ProviderSetting.ApiKey ?: return ""
        val keys = apiKeyProvider.apiKeys.filter { it.enabled }.map { it.key }
            .filter { it.isNotBlank() }.distinct()
        return if (keys.isNotEmpty()) {
            keys.joinToString("\n")
        } else {
            apiKeyProvider.apiKey
        }
    }

/** 官方 Codex 后端（ChatGPT 订阅账号态）。 */
const val OPENAI_CODEX_BASE_URL = "https://chatgpt.com/backend-api/codex"

/** ChatGPT 账号登录方式：官方 SIWC（api.openai.com/v1）或 Codex 兼容后端。 */
@Serializable
enum class ChatGPTLoginMode {
    @SerialName("siwc")
    SIWC,

    @SerialName("codex")
    CODEX,
}

/**
 * Sign in with ChatGPT（SIWC）在某个账号某个工作区下的客户端注册，首次登录时由 OpenAI 签发。
 * 同一个邮箱可以有多份，用 [clientId] 区分。里面没有密钥，退出登录后也保留以便下次沿用。
 */
@Serializable
data class ChatGPTRegistration(
    val clientId: String,
    // ID token 的 sub，重新登录时用来确认还是同一个账号。已经签发、但登录没走完时还不知道
    val subject: String? = null,
    val email: String? = null,
    // 用户是否允许使用套餐额度，没允许时下次登录要重新征求同意
    val planUsageGranted: Boolean = true,
)

@Serializable
sealed class ProviderSetting : Enableable {
    abstract override val id: Uuid
    abstract override val enabled: Boolean
    abstract val name: String
    abstract val models: List<Model>
    abstract val proxy: ProviderProxy
    abstract val customHeaders: List<CustomHeader>
    /** per-provider 重试配置覆盖；null = 跟随全局 Settings.retrySetting */
    abstract val retryOption: RetrySetting?
    /** per-provider 请求守卫（RPM/TPM/允许时间窗/定时锁定）；null = 未启用 */
    abstract val guardOption: ProviderGuardConfig?
    /** Provider context window override; individual model overrides take precedence. */
    abstract val contextLengthOverride: Int?
    /**
     * 思考强度映射的**提供商级兜底覆盖**（模型级 [Model.reasoningOverride] 优先）。
     * null = 该提供商全部跟随内置映射。见 [ReasoningOverride]。
     */
    abstract val reasoningOverride: ReasoningOverride?

    abstract val builtIn: Boolean
    abstract val description: @Composable() () -> Unit
    abstract val shortDescription: @Composable() () -> Unit

    abstract fun addModel(model: Model): ProviderSetting
    abstract fun editModel(model: Model): ProviderSetting
    abstract fun delModel(model: Model): ProviderSetting
    abstract fun moveMove(from: Int, to: Int): ProviderSetting
    abstract fun copyProvider(
        id: Uuid = this.id,
        enabled: Boolean = this.enabled,
        name: String = this.name,
        models: List<Model> = this.models,
        proxy: ProviderProxy = this.proxy,
        customHeaders: List<CustomHeader> = this.customHeaders,
        retryOption: RetrySetting? = this.retryOption,
        guardOption: ProviderGuardConfig? = this.guardOption,
        reasoningOverride: ReasoningOverride? = this.reasoningOverride,
        contextLengthOverride: Int? = this.contextLengthOverride,
        builtIn: Boolean = this.builtIn,
        description: @Composable (() -> Unit) = this.description,
        shortDescription: @Composable (() -> Unit) = this.shortDescription,
    ): ProviderSetting

    @Serializable
    sealed class ApiKey : ProviderSetting() {
        /** 单 key 旧字段（多 key 用户以 [apiKeys] 为准，见 [effectiveApiKeys]） */
        abstract var apiKey: String

        /** 多 key 轮询列表 */
        abstract var apiKeys: List<ApiKeyEntry>

        abstract var baseUrl: String

        /**
         * 用户自定义额度查询（本仓对齐上游 #2186 的余额替换入口）。
         *
         * 只有 API Key 类提供商有；账号类（ChatGPT/Grok 订阅）的额度查询写死在各自
         * Provider 里，账号凭据不会被发往用户配置的地址。
         */
        abstract val quotaQuery: QuotaQuery

        /** 更新额度查询配置（设置页编辑用；泛型 copy 在抽象子类上不可用） */
        abstract fun copyQuotaQuery(quotaQuery: QuotaQuery): ApiKey
    }

    @Serializable
    @SerialName("openai")
    data class OpenAI(
        override var id: Uuid = Uuid.random(),
        override var enabled: Boolean = true,
        override var name: String = "OpenAI",
        override var models: List<Model> = emptyList(),
        override var proxy: ProviderProxy = ProviderProxy.Inherit,
        override val customHeaders: List<CustomHeader> = emptyList(),
        override val retryOption: RetrySetting? = null,
        override val guardOption: ProviderGuardConfig? = null,
        override var reasoningOverride: ReasoningOverride? = null,
        override var contextLengthOverride: Int? = null,
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable (() -> Unit) = {},
        @Transient override val shortDescription: @Composable (() -> Unit) = {},
        override var apiKey: String = "",
        override var apiKeys: List<ApiKeyEntry> = emptyList(),
        override var baseUrl: String = "https://api.openai.com/v1",
        override val quotaQuery: QuotaQuery = QuotaQuery(),
        var chatCompletionsPath: String = "/chat/completions",
        var useResponseApi: Boolean = false,
        var includeHistoryReasoning: Boolean = true,
        var responsesPath: String = "/responses",
        /** DeepSeek 加强审核。false 保留服务端默认 low，旧配置沿用原有布尔值。 */
        var deepseekSafetyCheck: Boolean = false,
        /** DeepSeek 流式拒答时撤回本次请求已发出的内容（默认关：保留已流式内容并展示拦截提示）。 */
        var deepseekWithdrawStreamRefusal: Boolean = false,
    ) : ApiKey() {
        override fun copyQuotaQuery(quotaQuery: QuotaQuery): ApiKey {
            return copy(quotaQuery = quotaQuery)
        }

        override fun addModel(model: Model): ProviderSetting {
            return copy(models = models + model)
        }

        override fun editModel(model: Model): ProviderSetting {
            return copy(models = models.map { if (it.id == model.id) model.copy() else it })
        }

        override fun delModel(model: Model): ProviderSetting {
            return copy(models = models.filter { it.id != model.id })
        }

        override fun moveMove(
            from: Int,
            to: Int
        ): ProviderSetting {
            return copy(models = models.toMutableList().apply {
                val model = removeAt(from)
                add(to, model)
            })
        }

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            proxy: ProviderProxy,
            customHeaders: List<CustomHeader>,
            retryOption: RetrySetting?,
            guardOption: ProviderGuardConfig?,
            reasoningOverride: ReasoningOverride?,
            contextLengthOverride: Int?,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                builtIn = builtIn,
                description = description,
                proxy = proxy,
                customHeaders = customHeaders,
                retryOption = retryOption,
                guardOption = guardOption,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = contextLengthOverride,
                shortDescription = shortDescription
            )
        }
    }

    @Serializable
    @SerialName("google")
    data class Google(
        override var id: Uuid = Uuid.random(),
        override var enabled: Boolean = true,
        override var name: String = "Google",
        override var models: List<Model> = emptyList(),
        override var proxy: ProviderProxy = ProviderProxy.Inherit,
        override val customHeaders: List<CustomHeader> = emptyList(),
        override val retryOption: RetrySetting? = null,
        override val guardOption: ProviderGuardConfig? = null,
        override var reasoningOverride: ReasoningOverride? = null,
        override var contextLengthOverride: Int? = null,
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable (() -> Unit) = {},
        @Transient override val shortDescription: @Composable (() -> Unit) = {},
        override var apiKey: String = "",
        override var apiKeys: List<ApiKeyEntry> = emptyList(),
        override var baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
        override val quotaQuery: QuotaQuery = QuotaQuery(),
        var vertexAI: Boolean = false,
        var useServiceAccount: Boolean = false,
        var privateKey: String = "", // only for vertex AI service account
        var serviceAccountEmail: String = "", // only for vertex AI service account
        var location: String = "us-central1", // only for vertex AI service account
        var projectId: String = "", // only for vertex AI service account
        val useInteractionsApi: Boolean = false,
        val storeInteractions: Boolean = false,
    ) : ApiKey() {
        val supportsInteractionsApi: Boolean
            get() = vertexAI && useServiceAccount && location in setOf("global", "us", "eu")

        val supportsDeepResearch: Boolean
            get() = supportsInteractionsApi && location == "global"

        override fun copyQuotaQuery(quotaQuery: QuotaQuery): ApiKey {
            return copy(quotaQuery = quotaQuery)
        }

        override fun addModel(model: Model): ProviderSetting {
            return copy(models = models + model)
        }

        override fun editModel(model: Model): ProviderSetting {
            return copy(models = models.map { if (it.id == model.id) model.copy() else it })
        }

        override fun delModel(model: Model): ProviderSetting {
            return copy(models = models.filter { it.id != model.id })
        }

        override fun moveMove(
            from: Int,
            to: Int
        ): ProviderSetting {
            return copy(models = models.toMutableList().apply {
                val model = removeAt(from)
                add(to, model)
            })
        }

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            proxy: ProviderProxy,
            customHeaders: List<CustomHeader>,
            retryOption: RetrySetting?,
            guardOption: ProviderGuardConfig?,
            reasoningOverride: ReasoningOverride?,
            contextLengthOverride: Int?,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
                proxy = proxy,
                customHeaders = customHeaders,
                retryOption = retryOption,
                guardOption = guardOption,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = contextLengthOverride
            )
        }
    }

    @Serializable
    @SerialName("claude")
    data class Claude(
        override var id: Uuid = Uuid.random(),
        override var enabled: Boolean = true,
        override var name: String = "Claude",
        override var models: List<Model> = emptyList(),
        override var proxy: ProviderProxy = ProviderProxy.Inherit,
        override val customHeaders: List<CustomHeader> = emptyList(),
        override val retryOption: RetrySetting? = null,
        override val guardOption: ProviderGuardConfig? = null,
        override var reasoningOverride: ReasoningOverride? = null,
        override var contextLengthOverride: Int? = null,
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable (() -> Unit) = {},
        @Transient override val shortDescription: @Composable (() -> Unit) = {},
        override var apiKey: String = "",
        override var apiKeys: List<ApiKeyEntry> = emptyList(),
        override var baseUrl: String = "https://api.anthropic.com/v1",
        override val quotaQuery: QuotaQuery = QuotaQuery(),
        var promptCaching: Boolean = false,
        var promptCacheTtl: ClaudePromptCacheTtl = ClaudePromptCacheTtl.FIVE_MINUTES,
        var deepseekSafetyCheck: Boolean = false,
        var deepseekWithdrawStreamRefusal: Boolean = false,
    ) : ApiKey() {
        override fun copyQuotaQuery(quotaQuery: QuotaQuery): ApiKey {
            return copy(quotaQuery = quotaQuery)
        }

        override fun addModel(model: Model): ProviderSetting {
            return copy(models = models + model)
        }

        override fun editModel(model: Model): ProviderSetting {
            return copy(models = models.map { if (it.id == model.id) model.copy() else it })
        }

        override fun delModel(model: Model): ProviderSetting {
            return copy(models = models.filter { it.id != model.id })
        }

        override fun moveMove(
            from: Int,
            to: Int
        ): ProviderSetting {
            return copy(models = models.toMutableList().apply {
                val model = removeAt(from)
                add(to, model)
            })
        }

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            proxy: ProviderProxy,
            customHeaders: List<CustomHeader>,
            retryOption: RetrySetting?,
            guardOption: ProviderGuardConfig?,
            reasoningOverride: ReasoningOverride?,
            contextLengthOverride: Int?,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                proxy = proxy,
                customHeaders = customHeaders,
                retryOption = retryOption,
                guardOption = guardOption,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = contextLengthOverride,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
            )
        }
    }


    /**
     * 绑定官方账号的提供商（P3 账号层基础设施；provider 实现与界面在 P4 接入）。
     *
     * 没有 baseUrl 和 apiKey：请求地址由具体类型写死，凭据只能通过账号登录获得，保证 token
     * 不会被发到第三方地址。凭据由 app 层的账号管理负责登录、刷新和写回，界面编辑不应改动它
     * （见 app 层 `preserveCredential`）。
     */
    @Serializable
    sealed class Account : ProviderSetting() {
        /** 未登录时为 null */
        abstract val credential: OAuthCredential?

        abstract fun withCredential(credential: OAuthCredential?): Account
    }

    @Serializable
    @SerialName("chatgpt")
    data class ChatGPT(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val name: String = "ChatGPT",
        override val models: List<Model> = emptyList(),
        override val proxy: ProviderProxy = ProviderProxy.Inherit,
        override val customHeaders: List<CustomHeader> = emptyList(),
        override val retryOption: RetrySetting? = null,
        override val guardOption: ProviderGuardConfig? = null,
        override val reasoningOverride: ReasoningOverride? = null,
        override val contextLengthOverride: Int? = null,
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable() () -> Unit = {},
        @Transient override val shortDescription: @Composable() () -> Unit = {},
        override val credential: OAuthCredential? = null,
        /** 默认官方 SIWC；存量 Codex 凭据由设置加载时自动迁回 [ChatGPTLoginMode.CODEX]。 */
        val loginMode: ChatGPTLoginMode = ChatGPTLoginMode.SIWC,
        /** 仅 SIWC 使用：OpenAI 签发给本应用的 client_id 等注册信息。 */
        val registration: ChatGPTRegistration? = null,
    ) : Account() {
        override fun withCredential(credential: OAuthCredential?): Account =
            copy(credential = credential)

        override fun addModel(model: Model): ProviderSetting {
            return copy(models = models + model)
        }

        override fun editModel(model: Model): ProviderSetting {
            return copy(models = models.map { if (it.id == model.id) model.copy() else it })
        }

        override fun delModel(model: Model): ProviderSetting {
            return copy(models = models.filter { it.id != model.id })
        }

        override fun moveMove(
            from: Int,
            to: Int
        ): ProviderSetting {
            return copy(models = models.toMutableList().apply {
                val model = removeAt(from)
                add(to, model)
            })
        }

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            proxy: ProviderProxy,
            customHeaders: List<CustomHeader>,
            retryOption: RetrySetting?,
            guardOption: ProviderGuardConfig?,
            reasoningOverride: ReasoningOverride?,
            contextLengthOverride: Int?,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                proxy = proxy,
                customHeaders = customHeaders,
                retryOption = retryOption,
                guardOption = guardOption,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = contextLengthOverride,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
            )
        }
    }

    @Serializable
    @SerialName("grok")
    data class Grok(
        override val id: Uuid = Uuid.random(),
        override val enabled: Boolean = true,
        override val name: String = "Grok",
        override val models: List<Model> = emptyList(),
        override val proxy: ProviderProxy = ProviderProxy.Inherit,
        override val customHeaders: List<CustomHeader> = emptyList(),
        override val retryOption: RetrySetting? = null,
        override val guardOption: ProviderGuardConfig? = null,
        override val reasoningOverride: ReasoningOverride? = null,
        override val contextLengthOverride: Int? = null,
        @Transient override val builtIn: Boolean = false,
        @Transient override val description: @Composable() () -> Unit = {},
        @Transient override val shortDescription: @Composable() () -> Unit = {},
        override val credential: OAuthCredential? = null,
    ) : Account() {
        override fun withCredential(credential: OAuthCredential?): Account =
            copy(credential = credential)

        override fun addModel(model: Model): ProviderSetting {
            return copy(models = models + model)
        }

        override fun editModel(model: Model): ProviderSetting {
            return copy(models = models.map { if (it.id == model.id) model.copy() else it })
        }

        override fun delModel(model: Model): ProviderSetting {
            return copy(models = models.filter { it.id != model.id })
        }

        override fun moveMove(
            from: Int,
            to: Int
        ): ProviderSetting {
            return copy(models = models.toMutableList().apply {
                val model = removeAt(from)
                add(to, model)
            })
        }

        override fun copyProvider(
            id: Uuid,
            enabled: Boolean,
            name: String,
            models: List<Model>,
            proxy: ProviderProxy,
            customHeaders: List<CustomHeader>,
            retryOption: RetrySetting?,
            guardOption: ProviderGuardConfig?,
            reasoningOverride: ReasoningOverride?,
            contextLengthOverride: Int?,
            builtIn: Boolean,
            description: @Composable (() -> Unit),
            shortDescription: @Composable (() -> Unit),
        ): ProviderSetting {
            return this.copy(
                id = id,
                enabled = enabled,
                name = name,
                models = models,
                proxy = proxy,
                customHeaders = customHeaders,
                retryOption = retryOption,
                guardOption = guardOption,
                reasoningOverride = reasoningOverride,
                contextLengthOverride = contextLengthOverride,
                builtIn = builtIn,
                description = description,
                shortDescription = shortDescription,
            )
        }
    }

    companion object {
        /**
         * 提供商**类型**（= API 格式）及其**展示名**。
         *
         * **展示名必须显式写死，绝不能用 `KClass.simpleName`**：release 构建经 R8 混淆后
         * `ProviderSetting$OpenAI` → `it9`、`$Google` → `ft9`、`$Claude` → `bt9`
         * （见 `app/build/outputs/mapping/release/mapping.txt`），于是正式版里类型选择器
         * 显示的是 "it9"/"ft9" 这种短名，而 debug 不混淆、看着完全正常——**只在正式版暴露**。
         * 把展示名写进本列表，等于新增类型时强制补齐它的展示名。
         */
        val Types: List<ProviderType> by lazy {
            listOf(
                ProviderType(OpenAI::class, "OpenAI"),
                ProviderType(Google::class, "Google"),
                ProviderType(Claude::class, "Claude"),
            )
        }
    }
}

/**
 * 提供商类型（API 格式）描述符：类 + 展示名。
 *
 * @param type 用于类型切换（[ProviderConfigure] 的 SegmentedButton）
 * @param displayName **用户可见**的名称，见 [ProviderSetting.Types] 的注释（勿用类名）
 */
data class ProviderType(
    val type: KClass<out ProviderSetting>,
    val displayName: String,
)

/**
 * 实例 → 类型展示名（唯一来源是 [ProviderSetting.Types]，避免两处各写一份漂移）。
 *
 * 典型用途：模型详情页的 provider-override 标签——那里同样不能显示混淆类名。
 */
val ProviderSetting.providerTypeDisplayName: String
    get() = ProviderSetting.Types.firstOrNull { it.type == this::class }?.displayName ?: "Unknown"

