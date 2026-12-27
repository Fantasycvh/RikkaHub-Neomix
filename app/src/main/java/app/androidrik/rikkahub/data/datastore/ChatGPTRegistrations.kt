package app.androidrik.rikkahub.data.datastore

import app.androidrik.ai.provider.ChatGPTLoginMode
import app.androidrik.ai.provider.ChatGPTRegistration
import app.androidrik.ai.provider.ProviderSetting

/**
 * ChatGPT SIWC 客户端注册记录与双模式（SIWC / Codex）规整辅助（参考上游 d02925f23，按本仓保留 Codex 的决策适配）。
 */

/** 记下 [registration]，已有同一个 `client_id` 的就替换，最近使用的排在最后。 */
internal fun Settings.withChatGPTRegistration(registration: ChatGPTRegistration): Settings = copy(
    chatGPTRegistrations = chatGPTRegistrations.filterNot { it.clientId == registration.clientId } + registration
)

/**
 * 读盘与每次修改后统一规整 ChatGPT 状态：
 * 1. 存量 Codex 凭据（无 `registration` 却有 `credential`）自动归入 [ChatGPTLoginMode.CODEX]，保证老用户登录态不丢；
 * 2. 提供商正在用的 `registration` 都记一份到 [Settings.chatGPTRegistrations]，提供商删掉后仍可沿用（SIWC）。
 */
internal fun Settings.withChatGPTAccountNormalization(): Settings {
    val normalizedProviders = providers.map { provider ->
        if (provider is ProviderSetting.ChatGPT &&
            provider.loginMode == ChatGPTLoginMode.SIWC &&
            provider.credential != null &&
            provider.registration == null
        ) {
            provider.copy(loginMode = ChatGPTLoginMode.CODEX)
        } else {
            provider
        }
    }
    val base = if (normalizedProviders == providers) this else copy(providers = normalizedProviders)
    return normalizedProviders.filterIsInstance<ProviderSetting.ChatGPT>()
        .mapNotNull { it.registration }
        .fold(base) { settings, registration -> settings.withChatGPTRegistration(registration) }
}

/** [provider] 可以直接登录回去的 SIWC 账号，它上次用的排在最前，其余按最近使用排序。 */
fun Settings.chatGPTAccountsFor(provider: ProviderSetting.ChatGPT): List<ChatGPTRegistration> =
    (listOfNotNull(provider.registration) + chatGPTRegistrations.asReversed()).distinctBy { it.clientId }

/**
 * 去掉 SIWC 登录凭据（OpenAI SIWC 要求 token 只保存在用户设备上、不写进备份包）。
 * `registration`（无密钥的 client_id）保留，恢复后可直接点选账号重新登录；Codex 凭据维持本仓既有行为。
 */
internal fun Settings.withoutSiwcChatGPTCredentials(): Settings = copy(
    providers = providers.map { provider ->
        if (provider is ProviderSetting.ChatGPT && provider.loginMode == ChatGPTLoginMode.SIWC) {
            provider.copy(credential = null)
        } else {
            provider
        }
    }
)
