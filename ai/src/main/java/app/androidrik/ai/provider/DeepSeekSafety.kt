package app.androidrik.ai.provider

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Only the official endpoint promises the DeepSeek refusal and moderation contracts. */
val ProviderSetting.isDeepSeekEndpoint: Boolean
    get() = this is ProviderSetting.ApiKey &&
        (this is ProviderSetting.OpenAI || this is ProviderSetting.Claude) &&
        baseUrl.toHttpUrlOrNull()?.host == "api.deepseek.com"

/** Whether streaming content-policy refusals on the official DeepSeek endpoint should retract streamed output. */
val ProviderSetting.withdrawDeepSeekStreamRefusal: Boolean
    get() = isDeepSeekEndpoint && when (this) {
        is ProviderSetting.OpenAI -> deepseekWithdrawStreamRefusal
        is ProviderSetting.Claude -> deepseekWithdrawStreamRefusal
        else -> false
    }

internal fun JsonObjectBuilder.putDeepSeekSafety(high: Boolean) {
    // Omission means low. It also keeps requests from existing profiles byte-compatible.
    if (high) put("safety_check", buildJsonObject { put("level", "high") })
}
