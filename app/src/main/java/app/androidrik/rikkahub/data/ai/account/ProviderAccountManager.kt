package app.androidrik.rikkahub.data.ai.account

import android.content.Context
import android.util.Log
import app.androidrik.ai.provider.AccountCredentialProvider
import app.androidrik.ai.provider.ChatGPTLoginMode
import app.androidrik.ai.provider.ChatGPTRegistration
import app.androidrik.ai.provider.OAuthCredential
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.common.http.await
import app.androidrik.oauth.CustomTabsOAuthAuthorizationLauncher
import app.androidrik.oauth.OAuthCallback
import app.androidrik.oauth.OAuthHttpClient
import app.androidrik.oauth.OAuthLoopbackCallbackServer
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.withChatGPTRegistration
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.utils.SecretCipher
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "ProviderAccountManager"

private val AUTHORIZATION_TIMEOUT = 5.minutes
private const val REVOKE_ATTEMPTS = 3

/** `SecretCipher` 密文前缀（`v1:`）；没有该前缀视为尚未加密的明文 */
private const val SECRET_PREFIX = "v1:"

/** 凭据敏感字段的加解密抽象：线上用 [SecretCipher]，单测可注入恒等实现 */
interface CredentialCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(ciphertext: String): String
}

internal object SecretCipherCredentialCipher : CredentialCipher {
    override fun encrypt(plaintext: String): String = SecretCipher.encrypt(plaintext)
    override fun decrypt(ciphertext: String): String = SecretCipher.decrypt(ciphertext)
}

/** 落盘前加密 access/refresh token（email/plan 是展示字段，保持明文） */
internal fun OAuthCredential.encrypted(cipher: CredentialCipher): OAuthCredential = copy(
    accessToken = cipher.encryptIfNeeded(accessToken),
    refreshToken = refreshToken?.let { cipher.encryptIfNeeded(it) },
)

/** 读取设置时解密；解不开（换设备恢复备份）按未登录处理，引导重新登录 */
internal fun OAuthCredential.decrypted(cipher: CredentialCipher): OAuthCredential = copy(
    accessToken = cipher.decryptIfEncrypted(accessToken),
    refreshToken = refreshToken?.let { cipher.decryptIfEncrypted(it) },
)

private fun CredentialCipher.encryptIfNeeded(value: String): String =
    if (value.isEmpty() || value.startsWith(SECRET_PREFIX)) value else encrypt(value)

private fun CredentialCipher.decryptIfEncrypted(value: String): String =
    if (value.isEmpty() || !value.startsWith(SECRET_PREFIX)) value
    else runCatching { decrypt(value) }.getOrElse { "" }

sealed interface AccountLoginStatus {
    data object Authorizing : AccountLoginStatus

    /** 设备码登录：用户在浏览器里打开 [verificationUrl] 确认 [userCode] */
    data class DeviceCode(val userCode: String, val verificationUrl: String) : AccountLoginStatus

    data class Failed(val message: String) : AccountLoginStatus
}

/**
 * 管理账号型提供商（[ProviderSetting.Account]）的登录、token 刷新和凭据持久化。
 *
 * ChatGPT 支持两种并存方式（[ChatGPTLoginMode]）：
 * - [ChatGPTLoginMode.SIWC]：官方 Sign in with ChatGPT（`api.openai.com/v1`），按 `registration.clientId` 刷新与撤销；
 * - [ChatGPTLoginMode.CODEX]：Codex CLI 兼容后端（`backend-api/codex`），沿用 `CodexAuth` 协议参数。
 *
 * 凭据只由这里写回设置（落盘前加密敏感字段），界面编辑提供商时应保留设置里的最新凭据，
 * 见 [preserveCredential]。
 */
class ProviderAccountManager(
    private val settingsStore: SettingsStore,
    private val appScope: AppScope,
    private val client: OkHttpClient,
    private val cipher: CredentialCipher = SecretCipherCredentialCipher,
) : AccountCredentialProvider {
    // 走应用的 OkHttpClient，授权和刷新请求也能用上设置里的代理
    private val oauthClient = OAuthHttpClient(client)
    private val chatGPTCallbackServer = OAuthLoopbackCallbackServer(
        port = ChatGPTAuth.CALLBACK_PORT,
        callbackPath = ChatGPTAuth.CALLBACK_PATH,
        redirectHost = ChatGPTAuth.CALLBACK_HOST,
    )
    private val loginJobs = ConcurrentHashMap<Uuid, Job>()
    private val refreshLocks = ConcurrentHashMap<Uuid, Mutex>()

    // 刷新期间退出登录时没有写回的新 refresh token，由 logout 取走撤销。只在持有对应的 refreshLocks 时读写
    private val discardedRefreshTokens = ConcurrentHashMap<Uuid, String>()

    private val _loginStatus = MutableStateFlow<Map<Uuid, AccountLoginStatus>>(emptyMap())
    val loginStatus: StateFlow<Map<Uuid, AccountLoginStatus>> = _loginStatus.asStateFlow()

    /**
     * [loginMode] 只对 ChatGPT 有效（默认取该提供商当前模式）；[registration] 为 SIWC 要登录回去的账号，
     * 为 null 时会注册一个新的客户端。
     */
    fun startLogin(
        providerId: Uuid,
        context: Context,
        loginMode: ChatGPTLoginMode? = null,
        registration: ChatGPTRegistration? = null,
    ) {
        val provider = findAccount(providerId) ?: return
        val targetChatMode = loginMode ?: (provider as? ProviderSetting.ChatGPT)?.loginMode
        loginJobs.remove(providerId)?.cancel()
        setStatus(providerId, AccountLoginStatus.Authorizing)
        val job = appScope.launch {
            try {
                when (provider) {
                    is ProviderSetting.ChatGPT -> {
                        if (targetChatMode == ChatGPTLoginMode.CODEX) {
                            val credential = loginCodex(context.applicationContext)
                            updateChatGPTAccount(providerId) { current ->
                                current.copy(
                                    loginMode = ChatGPTLoginMode.CODEX,
                                    credential = credential.copy(loginSessionId = Uuid.random().toString())
                                        .encrypted(cipher),
                                )
                            }
                        } else {
                            val login = loginChatGPT(registration, context.applicationContext)
                            updateChatGPTAccount(
                                providerId = providerId,
                                registrationToRemember = login.registration,
                            ) { current ->
                                current.copy(
                                    loginMode = ChatGPTLoginMode.SIWC,
                                    credential = login.credential?.copy(loginSessionId = Uuid.random().toString())
                                        ?.encrypted(cipher),
                                    registration = login.registration,
                                )
                            }
                            if (login.credential == null) {
                                error(context.getString(R.string.setting_provider_page_chatgpt_plan_not_granted))
                            }
                        }
                    }

                    is ProviderSetting.Grok -> {
                        val credential = loginGrok(providerId, context.applicationContext)
                        persistCredential(providerId, credential)
                    }
                }
                setStatus(providerId, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Login failed for ${provider.name}", e)
                setStatus(
                    providerId,
                    AccountLoginStatus.Failed(e.message ?: e.javaClass.simpleName)
                )
            }
        }
        loginJobs[providerId] = job
        job.invokeOnCompletion { loginJobs.remove(providerId, job) }
    }

    fun cancelLogin(providerId: Uuid) {
        loginJobs.remove(providerId)?.cancel()
        setStatus(providerId, null)
    }

    /**
     * 切换 ChatGPT 登录方式（SIWC ↔ Codex）。先退出当前方式（SIWC 会顺带撤销服务端会话），
     * 再写入新模式；`registration` 保留以便切回 SIWC 时沿用。
     */
    suspend fun switchLoginMode(providerId: Uuid, mode: ChatGPTLoginMode) {
        val current = findAccount(providerId) as? ProviderSetting.ChatGPT ?: return
        if (current.loginMode == mode) return
        logout(providerId)
        updateChatGPTAccount(providerId) { it.copy(loginMode = mode, credential = null) }
    }

    /**
     * 退出登录。先清除本地凭据；SIWC 方式再去撤销服务端的会话（Codex 方式维持本地清除）。
     *
     * 返回 false 表示本地已退出，但没能确认服务端的会话已撤销。
     */
    suspend fun logout(providerId: Uuid): Boolean {
        cancelLogin(providerId)
        // 读取和清除要在同一次更新里，否则中间写回的刷新结果会漏掉
        var account: ProviderSetting.ChatGPT? = null
        updateAccount(providerId) {
            account = (it as? ProviderSetting.ChatGPT)?.let { cg ->
                cg.copy(credential = cg.credential?.decrypted(cipher))
            }
            it.withCredential(null)
        }
        val chatGPT = account ?: return true
        if (chatGPT.loginMode != ChatGPTLoginMode.SIWC) return true
        val clientId = chatGPT.registration?.clientId ?: return true
        val refreshToken = chatGPT.credential?.refreshToken ?: return true
        // 本地已经没有这个 token 了，离开页面也要撤销完
        return appScope.async(Dispatchers.IO) {
            val latestToken = refreshLock(providerId).withLock { discardedRefreshTokens.remove(providerId) }
            revokeChatGPT(clientId, latestToken ?: refreshToken)
        }.await()
    }

    private fun refreshLock(providerId: Uuid): Mutex = refreshLocks.computeIfAbsent(providerId) { Mutex() }

    private suspend fun revokeChatGPT(clientId: String, refreshToken: String): Boolean {
        repeat(REVOKE_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(attempt.seconds)
            try {
                oauthClient.revokeToken(ChatGPTAuth.revokeRequest(clientId, refreshToken))
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 重试，仍失败由界面提示用户
            }
        }
        return false
    }

    /**
     * 需要刷新时在 [appScope] 里执行，调用方被取消（停止生成、关掉额度界面）时打断不了已经发出的刷新：
     * 服务端一收到请求就会轮换 refresh token，新的没存下来就只能重新登录。
     */
    override suspend fun getCredential(
        setting: ProviderSetting.Account,
        rejectedAccessToken: String?,
    ): OAuthCredential {
        // 绝大多数请求的 token 都还有效，直接返回，不用切线程排队拿锁
        findAccount(setting.id)?.credential
            ?.takeUnless { it.needsRefresh(rejectedAccessToken) }
            ?.let { return it }
        return appScope.async(Dispatchers.IO) {
            refresher.refreshIfNeeded(setting, rejectedAccessToken)
        }.await()
    }

    /**
     * 并发刷新规则见 [AccountRefreshCoordinator]（串行 + 拿锁后重读设置，refresh token 只能用一次）。
     */
    private val refresher = AccountRefreshCoordinator(
        read = { id -> findAccount(id) },
        refresh = { latest, refreshToken ->
            when (latest) {
                is ProviderSetting.ChatGPT -> if (latest.loginMode == ChatGPTLoginMode.SIWC) {
                    val registration = latest.registration ?: error("${latest.name}: not signed in")
                    ChatGPTAuth.toCredential(
                        token = oauthClient.refreshToken(
                            ChatGPTAuth.refreshRequest(registration.clientId, refreshToken)
                        ),
                        registration = registration,
                        previousRefreshToken = refreshToken,
                    )
                } else {
                    CodexAuth.toCredential(
                        token = oauthClient.refreshToken(CodexAuth.refreshRequest(refreshToken)),
                        previous = latest.credential,
                    )
                }

                is ProviderSetting.Grok -> GrokAuth.toCredential(
                    token = oauthClient.refreshToken(GrokAuth.refreshRequest(refreshToken)),
                    previous = latest.credential,
                )
            }
        },
        store = { id, expected, credential ->
            val replaced = replaceCredential(id, expected, credential)
            if (!replaced) {
                credential.refreshToken?.let { discardedRefreshTokens[id] = it }
            }
            replaced
        },
        locks = refreshLocks,
    )

    private suspend fun loginChatGPT(registration: ChatGPTRegistration?, context: Context): ChatGPTLogin =
        withContext(Dispatchers.IO) {
            val hostId = ChatGPTAuth.loadHostId(File(context.noBackupFilesDir, "chatgpt_agent_host_id"))
            val pkce = oauthClient.generatePkce()
            val state = oauthClient.generateState()
            val nonce = oauthClient.generateState()
            val session = chatGPTCallbackServer.openSession(context, state)
            try {
                val authorizationUrl = oauthClient.buildAuthorizationUrl(
                    ChatGPTAuth.authorizationRequest(
                        registration = registration,
                        hostId = hostId,
                        pkce = pkce,
                        state = state,
                        nonce = nonce,
                        redirectUri = session.redirectUri,
                    )
                )
                withContext(Dispatchers.Main) {
                    CustomTabsOAuthAuthorizationLauncher.launch(context, authorizationUrl)
                }
                val callback =
                    session.awaitCallback(AUTHORIZATION_TIMEOUT) ?: error("Authorization timed out")
                completeChatGPTLogin(callback, registration, pkce.verifier, nonce, session.redirectUri)
            } finally {
                withContext(NonCancellable) { session.close() }
            }
        }

    /** 用授权回调换 token 并校验身份。[registration] 是重新登录的账号，首次登录时为 null。 */
    internal suspend fun completeChatGPTLogin(
        callback: OAuthCallback,
        registration: ChatGPTRegistration?,
        codeVerifier: String,
        nonce: String,
        redirectUri: String,
    ): ChatGPTLogin {
        callback.error?.let { code ->
            error(listOfNotNull(code, callback.errorDescription).joinToString(": "))
        }
        val code = callback.code ?: error("No authorization code returned")
        val issuedClientId = callback.clientId?.takeIf { it.isNotBlank() }
        val clientId = if (registration == null) {
            val newClientId = issuedClientId?.takeIf { it != ChatGPTAuth.DYNAMIC_CLIENT_ID }
                ?: error("No client ID was issued")
            // 这时 OpenAI 那边已经注册好了，后面的步骤失败时要能沿用，不然每重试一次就多一个 RikkaHub
            settingsStore.update { it.withChatGPTRegistration(ChatGPTRegistration(newClientId)) }
            newClientId
        } else {
            // 重新登录时回调可以不带 client_id，带了就必须是原来的
            check(issuedClientId == null || issuedClientId == registration.clientId) { "Unexpected client ID" }
            registration.clientId
        }

        val token = oauthClient.exchangeAuthorizationCode(
            ChatGPTAuth.codeRequest(clientId, code, codeVerifier, redirectUri)
        )
        val claims = ChatGPTAuth.verifyIdToken(
            idToken = token.idToken ?: error("No ID token returned"),
            jwks = fetchChatGPTJwks(),
            clientId = clientId,
            nonce = nonce,
        )
        val subject = claims.claimString("sub") ?: error("ID token has no subject")
        check(registration?.subject == null || registration.subject == subject) {
            "Signed in with a different ChatGPT account"
        }

        val granted = ChatGPTAuth.isPlanUsageGranted(token)
        val newRegistration = ChatGPTRegistration(
            clientId = clientId,
            subject = subject,
            email = claims.claimString("email") ?: registration?.email,
            planUsageGranted = granted,
        )
        if (!granted) {
            // 没有套餐额度的权限就发不了请求，这个会话没有用处
            token.refreshToken?.let { revokeChatGPT(clientId, it) }
            return ChatGPTLogin(credential = null, registration = newRegistration)
        }
        return ChatGPTLogin(ChatGPTAuth.toCredential(token, newRegistration), newRegistration)
    }

    private suspend fun fetchChatGPTJwks(): kotlinx.serialization.json.JsonObject {
        val request = Request.Builder().url(ChatGPTAuth.JWKS_URL).header("Accept", "application/json").build()
        return client.newCall(request).await().use { response ->
            check(response.isSuccessful) { "Failed to fetch signing keys: HTTP ${response.code}" }
            JsonInstant.parseToJsonElement(response.body.string()).jsonObject
        }
    }

    // 登录由 appScope（主线程）发起，网络请求和读响应体都放到 IO
    private suspend fun loginCodex(context: Context): OAuthCredential =
        withContext(Dispatchers.IO) {
            val pkce = oauthClient.generatePkce()
            val state = oauthClient.generateState()
            val session = chatGPTCallbackServer.openSession(context, state)
            try {
                val authorizationUrl = oauthClient.buildAuthorizationUrl(
                    CodexAuth.authorizationRequest(
                        pkce = pkce,
                        state = state,
                        redirectUri = session.redirectUri
                    )
                )
                withContext(Dispatchers.Main) {
                    CustomTabsOAuthAuthorizationLauncher.launch(context, authorizationUrl)
                }
                val callback =
                    session.awaitCallback(AUTHORIZATION_TIMEOUT) ?: error("Authorization timed out")
                callback.error?.let { code ->
                    error(listOfNotNull(code, callback.errorDescription).joinToString(": "))
                }
                val code = callback.code ?: error("No authorization code returned")
                val token = oauthClient.exchangeAuthorizationCode(
                    OAuthHttpClient.AuthorizationCodeTokenRequest(
                        tokenEndpoint = CodexAuth.TOKEN_ENDPOINT,
                        clientId = CodexAuth.CLIENT_ID,
                        code = code,
                        codeVerifier = pkce.verifier,
                        redirectUri = session.redirectUri,
                    )
                )
                CodexAuth.toCredential(token, previous = null)
            } finally {
                withContext(NonCancellable) { session.close() }
            }
        }

    // 登录由 appScope（主线程）发起，网络请求和读响应体都放到 IO
    private suspend fun loginGrok(providerId: Uuid, context: Context): OAuthCredential =
        withContext(Dispatchers.IO) {
            val authorization =
                oauthClient.requestDeviceAuthorization(GrokAuth.deviceAuthorizationRequest())
            // 带 user_code 的地址打开后不用手动输入
            val url = authorization.verificationUriComplete ?: authorization.verificationUri
            require(url.startsWith("https://")) { "Invalid verification URL: $url" }
            setStatus(providerId, AccountLoginStatus.DeviceCode(authorization.userCode, url))
            withContext(Dispatchers.Main) {
                CustomTabsOAuthAuthorizationLauncher.launch(context, url)
            }
            val token = oauthClient.awaitDeviceToken(
                GrokAuth.deviceTokenRequest(authorization.deviceCode),
                authorization
            )
            val credential = GrokAuth.toCredential(token, previous = null)
            if (credential.email != null) credential else credential.copy(email = fetchGrokEmail(credential))
        }

    // token 里没有邮箱时查 userinfo，只用于界面展示，查不到不影响登录
    private suspend fun fetchGrokEmail(credential: OAuthCredential): String? = runCatching {
        val request = Request.Builder()
            .url(GrokAuth.USERINFO_ENDPOINT)
            .header("Authorization", "Bearer ${credential.accessToken}")
            .header("Accept", "application/json")
            .build()
        client.newCall(request).await().use { response ->
            if (!response.isSuccessful) return@use null
            JsonInstant.parseToJsonElement(response.body.string()).jsonObject.claimString("email")
        }
    }.onFailure { Log.w(TAG, "Failed to fetch Grok userinfo", it) }.getOrNull()

    private suspend fun updateAccount(
        providerId: Uuid,
        transform: (ProviderSetting.Account) -> ProviderSetting.Account,
    ) {
        settingsStore.update { old ->
            old.copy(
                providers = old.providers.map { provider ->
                    if (provider.id == providerId && provider is ProviderSetting.Account) {
                        transform(provider)
                    } else {
                        provider
                    }
                }
            )
        }
    }

    private suspend fun updateChatGPTAccount(
        providerId: Uuid,
        registrationToRemember: ChatGPTRegistration? = null,
        transform: (ProviderSetting.ChatGPT) -> ProviderSetting.ChatGPT,
    ) {
        settingsStore.update { old ->
            var updated = old.copy(
                providers = old.providers.map { provider ->
                    if (provider.id == providerId && provider is ProviderSetting.ChatGPT) {
                        transform(provider)
                    } else {
                        provider
                    }
                }
            )
            if (registrationToRemember != null) {
                updated = updated.withChatGPTRegistration(registrationToRemember)
            }
            updated
        }
    }

    private suspend fun persistCredential(providerId: Uuid, credential: OAuthCredential?) {
        val stored = credential?.copy(loginSessionId = Uuid.random().toString())?.encrypted(cipher)
        settingsStore.update { old ->
            old.copy(
                providers = old.providers.map { provider ->
                    if (provider.id == providerId && provider is ProviderSetting.Account) {
                        provider.withCredential(stored)
                    } else {
                        provider
                    }
                }
            )
        }
    }

    /** 设置里的凭据仍是 [expected]（明文比较）时才替换，返回是否替换了 */
    private suspend fun replaceCredential(
        providerId: Uuid,
        expected: OAuthCredential,
        credential: OAuthCredential,
    ): Boolean {
        var replaced = false
        val stored = credential.copy(loginSessionId = expected.loginSessionId).encrypted(cipher)
        settingsStore.update { old ->
            old.copy(
                providers = old.providers.map { provider ->
                    if (provider.id == providerId && provider is ProviderSetting.Account &&
                        provider.credential?.decrypted(cipher) == expected) {
                        replaced = true
                        provider.withCredential(stored)
                    } else {
                        provider
                    }
                }
            )
        }
        return replaced
    }

    /** 设置里存的是密文，读出来先解密（解不开按未登录处理） */
    private fun findAccount(providerId: Uuid): ProviderSetting.Account? =
        (settingsStore.settingsFlow.value.providers
            .find { it.id == providerId } as? ProviderSetting.Account)
            ?.decrypted()

    private fun ProviderSetting.Account.decrypted(): ProviderSetting.Account =
        withCredential(credential?.decrypted(cipher))

    private fun setStatus(providerId: Uuid, status: AccountLoginStatus?) {
        _loginStatus.update { if (status == null) it - providerId else it + (providerId to status) }
    }

}

/**
 * 界面整份写回提供商时用：凭据只能由 [ProviderAccountManager] 修改，
 * 编辑期间后台可能已经刷新过 token，旧凭据写回会把轮换后的 refresh token 覆盖掉。
 */
fun ProviderSetting.preserveCredential(latest: ProviderSetting): ProviderSetting =
    if (this is ProviderSetting.ChatGPT && latest is ProviderSetting.ChatGPT) {
        if (loginMode == latest.loginMode) {
            copy(credential = latest.credential, registration = latest.registration ?: registration)
        } else {
            // 模式发生切换：不沿用旧模式 token，避免跨端点错用凭据
            copy(credential = null, registration = latest.registration ?: registration)
        }
    } else if (this is ProviderSetting.Account && latest is ProviderSetting.Account) {
        withCredential(latest.credential)
    } else {
        this
    }

/** ChatGPT 登录的结果，[credential] 为 null 表示用户没有允许使用套餐额度 */
internal class ChatGPTLogin(val credential: OAuthCredential?, val registration: ChatGPTRegistration)
