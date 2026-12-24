package app.androidrik.rikkahub.data.ai

import android.content.ContextWrapper
import app.androidrik.ai.provider.ApiKeyEntry
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.RetrySetting
import app.androidrik.ai.provider.effectiveApiKeys
import app.androidrik.ai.util.HttpException
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class GenerationRetryTest {
    @Test
    fun admissionRetryHonorsSwitchAndBudgetWithoutRotatingKeys() = runBlocking {
        val provider = ProviderSetting.OpenAI(apiKeys = listOf(ApiKeyEntry("one"), ApiKeyEntry("two")))
        val busy = HttpException("busy", 429, retryAfterSeconds = 0, limitSource = "openrouter_admission_control")
        for (enabled in listOf(true, false)) {
            val attempts = mutableListOf<ProviderSetting>()
            val failure = runCatching {
                withGenerationRetry<Unit>(
                    context = ContextWrapper(null),
                    providerSetting = provider,
                    settings = Settings(retrySetting = RetrySetting(enabled = enabled, delaysSeconds = listOf(0, 0))),
                    processingStatus = null,
                ) {
                    attempts += it
                    throw busy
                }
            }.exceptionOrNull()
            assertEquals(busy, failure)
            assertEquals(List(if (enabled) 3 else 1) { provider }, attempts)
        }
    }

    @Test
    fun admissionAndTimedRateLimitsWaitOnTheSameKeyWithinBudget() {
        val admission = HttpException("busy", 429, limitSource = "openrouter_admission_control")
        assertFalse(isKeySwitchingError(admission))
        assertTrue(isRetryableGenerationError(admission))
        assertEquals(listOf(5, 15, 30, 30), (0..3).map { generationRetryDelaySeconds(admission, it, 2) })
        val timed = HttpException("too many tokens", 429, retryAfterSeconds = 8)
        assertFalse(isKeySwitchingError(timed))
        assertEquals(8, generationRetryDelaySeconds(timed, 0, 1))
        assertEquals(15, generationRetryDelaySeconds(timed, 0, 15))
        assertFalse(isInputContextOverflowError(timed))
        assertNull(generationRetryDelaySeconds(HttpException("busy", 429, Long.MAX_VALUE), 0, 1))
        val quota = HttpException("billing", 429, 60, errorCode = "insufficient_quota")
        assertFalse(isRetryableGenerationError(quota))
        assertTrue(isKeySwitchingError(quota))
        assertTrue(isKeySwitchingError(HttpException("slow down", 429)))
    }

    @Test
    fun timeoutWithUnknownOutcomeCannotTriggerAnyRecoveryPath() {
        for (error in listOf(
            IOException("rate limit", HttpException("too many tokens", 524)),
            Exception("Failed to get response: 524 service unavailable"),
            HttpException("HTTP 524: rate limit, too many tokens", 524),
        )) {
            assertTrue(error.isAmbiguousGenerationTimeout())
            assertFalse(isRetryableGenerationError(error))
            assertFalse(isKeySwitchingError(error))
            assertFalse(isInputContextOverflowError(error))
        }
        assertFalse(Exception("input contains 524 tokens").isAmbiguousGenerationTimeout())
        assertTrue(isRetryableGenerationError(HttpException("HTTP 524 in body", 502)))
    }


    // ---------- RetrySetting.parseDelays ----------

    @Test
    fun `parseDelays parses user example sequence`() {
        assertEquals(
            listOf(2, 2, 2, 2, 2, 5, 10, 20, 60, 120),
            RetrySetting.parseDelays("2,2,2,2,2,5,10,20,60,120")
        )
    }

    @Test
    fun `parseDelays tolerates whitespace and fullwidth comma`() {
        assertEquals(listOf(1, 2, 3), RetrySetting.parseDelays(" 1 , 2，3 "))
    }

    @Test
    fun `parseDelays rejects empty garbage negative and empty parts`() {
        assertNull(RetrySetting.parseDelays(""))
        assertNull(RetrySetting.parseDelays("   "))
        assertNull(RetrySetting.parseDelays("a,b"))
        assertNull(RetrySetting.parseDelays("-1,2"))
        assertNull(RetrySetting.parseDelays("1,,2"))
        assertNull(RetrySetting.parseDelays("1.5,2"))
    }

    @Test
    fun `parseDelays accepts zero for immediate retry`() {
        assertEquals(listOf(0, 0), RetrySetting.parseDelays("0,0"))
    }

    @Test
    fun `default delays match user spec`() {
        assertEquals(listOf(2, 2, 2, 2, 2, 5, 10, 20, 60, 120), RetrySetting.DEFAULT_DELAYS_SECONDS)
        assertNotNull(RetrySetting().delaysSeconds)
        assertFalse(RetrySetting().enabled)
    }

    // ---------- RetrySetting JSON 持久化 round-trip（全局 retrySetting 三件套通道） ----------

    @Test
    fun `RetrySetting full-config json round-trip preserves partial fields`() {
        val original = RetrySetting(
            enabled = true,
            delaysSeconds = listOf(1, 4, 9),
            keepPartialOnFailure = false,
            retryAfterPartial = true,
            partialOutputMinChars = 120,
        )
        val restored = JsonInstant.decodeFromString<RetrySetting>(
            JsonInstant.encodeToString(original)
        )
        assertEquals(original, restored)
        // #1812 默认值：保留开、半截重试关、阈值 50
        val defaults = JsonInstant.decodeFromString<RetrySetting>(
            JsonInstant.encodeToString(RetrySetting())
        )
        assertEquals(true, defaults.keepPartialOnFailure)
        assertEquals(false, defaults.retryAfterPartial)
        assertEquals(50, defaults.partialOutputMinChars)
    }

    // ---------- isKeySwitchingError / hasMultipleEnabledKeys ----------

    @Test
    fun `key switching errors are 401 403 and 429`() {
        assertTrue(isKeySwitchingError(RuntimeException("Failed to get response: 401 unauthorized")))
        assertTrue(isKeySwitchingError(RuntimeException("status: 403 Forbidden")))
        // 429 账户级限流：多账户场景换 key 可避开（流式半截 429 已被 #1812 分流拦截）
        assertTrue(isKeySwitchingError(RuntimeException("Failed to get response: 429 too many requests")))
        // 搜索服务 "#${code}" 形态（Tavily/LinkUp 等）：#401 也须识别为可换 key
        assertTrue(isKeySwitchingError(RuntimeException("response failed #401")))
        assertFalse(isKeySwitchingError(RuntimeException("response failed #500")))
        assertFalse(isKeySwitchingError(RuntimeException("response failed #400")))
        assertFalse(isKeySwitchingError(RuntimeException("Failed to get response: 500 internal")))
        assertFalse(isKeySwitchingError(IOException("connect timeout")))
    }

    // ---------- SSE 流内错误文本兜底（无状态码，复制自真实错误提示） ----------

    @Test
    fun `tpm rpm limit error is key switchable and wait retryable`() {
        // 中转站 200 + 流内 error 事件，HttpException 无状态码
        val streamError = Exception("inference exceeds tpm/rpm limit")
        assertTrue(isKeySwitchingError(streamError))
        assertTrue(isRetryableGenerationError(streamError))
        // 非流式形态（带 429 状态码）不受影响
        val httpError = Exception("Failed to get response: 429 {\"error\":{\"message\":\"inference exceeds tpm/rpm limit\"}}")
        assertTrue(isKeySwitchingError(httpError))
        assertTrue(isRetryableGenerationError(httpError))
    }

    @Test
    fun `token quota exhausted switches key but never waits`() {
        // new-api 系余额耗尽：request id 里的长数字串不得被误提取为状态码
        val quota = Exception(
            "token quota is not enough, token remain quota: ¥0.073324, need quota: ¥0.073752 " +
                "(request id: 202609090425431078668348268d9d6Dw4MAYsr)"
        )
        assertTrue(isKeySwitchingError(quota))
        assertFalse(isRetryableGenerationError(quota))
        // OpenAI 官方形态
        assertTrue(isKeySwitchingError(Exception("You exceeded your current quota, please check your plan and billing details")))
        assertFalse(isRetryableGenerationError(Exception("insufficient_quota: this month's balance")))
    }

    @Test
    fun `marker matching does not hijack unrelated errors`() {
        // "tpm" 锚定写法：模型名含 tpm 不误伤
        assertFalse(isKeySwitchingError(Exception("model not found: tpm-mini")))
        assertFalse(isRetryableGenerationError(Exception("model not found: tpm-mini")))
        // 普通参数错误不受兜底影响
        assertFalse(isKeySwitchingError(Exception("This model's maximum context length is 4096 tokens")))
        assertFalse(isRetryableGenerationError(Exception("This model's maximum context length is 4096 tokens")))
    }

    // ---------- 内容风控/违禁词 403：不换 key、不重试 ----------

    @Test
    fun `content firewall 403 does not trigger key switching`() {
        // 真实形态：网关按内容拦截返回 403（关键词仅示意；换 key 无用，所有 key 撞同一防火墙）
        val blocked = Exception(
            "Failed to get response: 403 status_code=403, 触发网站风控违禁词，无法调用模型：" +
                "内容命中网关内容防火墙规则[关键词：anal、sm、sb]，已被拦截。请修改内容后重试。"
        )
        assertFalse(isKeySwitchingError(blocked))
        assertFalse(isRetryableGenerationError(blocked))
    }

    @Test
    fun `content firewall markers cover intl vendors and match without status code`() {
        // 无状态码（200 + 流内 error）形态也要识别
        val openAiFilter = Exception("Your request was rejected as a result of our safety system")
        assertFalse(isKeySwitchingError(openAiFilter))
        assertFalse(isRetryableGenerationError(openAiFilter))
        // 国际厂商常见措辞
        assertFalse(isKeySwitchingError(Exception("This request was flagged by our content policy")))
        assertFalse(isRetryableGenerationError(Exception("moderation_blocked: content filter triggered")))
    }

    @Test
    fun `plain 403 auth failure still switches key`() {
        // 回归保护：普通 403 鉴权失败仍应换 key（不得被内容风控判据误伤）
        assertTrue(isKeySwitchingError(Exception("Failed to get response: 403 invalid api key")))
        assertTrue(isKeySwitchingError(Exception("status: 403 Forbidden - no permission for this model")))
    }

    @Test
    fun `hasMultipleEnabledKeys counts only enabled non-blank keys`() {
        // 空列表回退旧单 key 字段，不算多 key
        assertFalse(hasMultipleEnabledKeys(ProviderSetting.OpenAI()))
        // 多 key 全启用
        val multi = ProviderSetting.OpenAI().copy(
            apiKeys = listOf(ApiKeyEntry("k1"), ApiKeyEntry("k2")),
        )
        assertTrue(hasMultipleEnabledKeys(multi))
        // 禁用的 key 不计入
        val oneEnabled = multi.copy(apiKeys = listOf(ApiKeyEntry("k1", enabled = false), ApiKeyEntry("k2")))
        assertFalse(hasMultipleEnabledKeys(oneEnabled))
        // 空白 key 不计入
        val blank = multi.copy(apiKeys = listOf(ApiKeyEntry("  "), ApiKeyEntry("k2")))
        assertFalse(hasMultipleEnabledKeys(blank))
    }

    // ---------- rotateProviderKeys / splitEffectiveKeys ----------

    @Test
    fun `rotate drops first enabled key in priority order`() {
        val setting = ProviderSetting.OpenAI().copy(
            apiKeys = listOf(ApiKeyEntry("k1"), ApiKeyEntry("k2"), ApiKeyEntry("k3")),
        )
        val rotated = rotateProviderKeys(setting)!!
        // 顺序模式首个=刚失败的 k1，轮转后生效 key 应为 k2,k3
        assertEquals(listOf("k2", "k3"), splitEffectiveKeys(rotated.effectiveApiKeys))
        assertEquals("k2", splitEffectiveKeys(rotated.effectiveApiKeys).first())
        // 轮转副本的 apiKeys 与旧 apiKey 字段同步覆盖
        val openAI = rotated as ProviderSetting.OpenAI
        assertEquals(listOf(ApiKeyEntry("k2"), ApiKeyEntry("k3")), openAI.apiKeys)
        assertEquals("k2\nk3", openAI.apiKey)
        // 再转一次 → 只剩 k3
        val rotated2 = rotateProviderKeys(rotated)!!
        assertEquals(listOf("k3"), splitEffectiveKeys(rotated2.effectiveApiKeys))
        // 最后一次 → null（无可切换）
        assertNull(rotateProviderKeys(rotated2))
    }

    @Test
    fun `rotate skips disabled keys and stops at single remaining`() {
        // 首个启用的才是"刚失败的"；禁用 key 不参与轮转
        val setting = ProviderSetting.OpenAI().copy(
            apiKeys = listOf(
                ApiKeyEntry("k1", enabled = false),
                ApiKeyEntry("k2"),
                ApiKeyEntry("k3"),
            ),
        )
        val rotated = rotateProviderKeys(setting)!!
        assertEquals(listOf("k3"), splitEffectiveKeys(rotated.effectiveApiKeys))
    }

    @Test
    fun `rotate supports legacy newline separated multi key string`() {
        // 旧形态：apiKeys 为空，apiKey 字符串里塞多个 key
        val setting = ProviderSetting.OpenAI().copy(apiKey = "k1\nk2")
        val rotated = rotateProviderKeys(setting)!!
        assertEquals(listOf("k2"), splitEffectiveKeys(rotated.effectiveApiKeys))
    }

    @Test
    fun `rotate returns null for single or empty key`() {
        assertNull(rotateProviderKeys(ProviderSetting.OpenAI()))
        assertNull(rotateProviderKeys(ProviderSetting.OpenAI().copy(apiKey = "only")))
        assertNull(
            rotateProviderKeys(
                ProviderSetting.OpenAI().copy(apiKeys = listOf(ApiKeyEntry("only")))
            )
        )
    }

    @Test
    fun `rotate works for google and claude providers`() {
        val google = rotateProviderKeys(
            ProviderSetting.Google().copy(apiKeys = listOf(ApiKeyEntry("g1"), ApiKeyEntry("g2")))
        )!!
        assertEquals("g2", splitEffectiveKeys(google.effectiveApiKeys).single())
        val claude = rotateProviderKeys(
            ProviderSetting.Claude().copy(apiKeys = listOf(ApiKeyEntry("c1"), ApiKeyEntry("c2")))
        )!!
        assertEquals("c2", splitEffectiveKeys(claude.effectiveApiKeys).single())
    }

    // ---------- isRetryableGenerationError ----------

    @Test
    fun `network IOExceptions are retryable`() {
        assertTrue(isRetryableGenerationError(SocketTimeoutException("timeout")))
        assertTrue(isRetryableGenerationError(UnknownHostException("api.example.com")))
        assertTrue(isRetryableGenerationError(IOException("Connection reset")))
    }

    @Test
    fun `serialization errors are retryable`() {
        assertTrue(
            isRetryableGenerationError(kotlinx.serialization.SerializationException("Unexpected JSON token"))
        )
    }

    @Test
    fun `retryable http codes in message are retried`() {
        assertTrue(isRetryableGenerationError(Exception("Failed to get response: 429 Too Many Requests")))
        assertTrue(isRetryableGenerationError(Exception("Failed to get response: 502 Bad Gateway")))
        assertTrue(isRetryableGenerationError(Exception("Failed to get response: 503 Service Unavailable")))
        assertTrue(isRetryableGenerationError(Exception("Failed to get response: 408 Request Timeout")))
    }

    @Test
    fun `auth and client errors are not retried`() {
        assertFalse(isRetryableGenerationError(Exception("Failed to get response: 401 Unauthorized")))
        assertFalse(isRetryableGenerationError(Exception("Failed to get response: 403 Forbidden")))
        assertFalse(isRetryableGenerationError(Exception("Failed to get response: 400 Bad Request")))
        assertFalse(isRetryableGenerationError(Exception("Failed to get models: 404 Not Found")))
    }

    @Test
    fun `status keyword takes precedence over body digits`() {
        // 前缀形态优先于正文里的数字（如 400 错误体里出现 "500 tokens"）
        assertFalse(
            isRetryableGenerationError(Exception("""code 400: {"usage":"about 500 tokens"}"""))
        )
    }

    @Test
    fun `fallback finds code from colon form and html error pages`() {
        assertTrue(isRetryableGenerationError(Exception(": 500 Internal Server Error")))
        assertTrue(
            isRetryableGenerationError(Exception("<html>502 Bad Gateway cloudflare</html>"))
        )
    }

    @Test
    fun `unrelated exceptions are not retried`() {
        assertFalse(isRetryableGenerationError(IllegalStateException("Provider not found")))
        assertFalse(isRetryableGenerationError(Exception(null as String?)))
    }

    @Test
    fun `cancellation must be classified non-retryable`() {
        // 引擎层在分类前显式直通 CancellationException；分类器兜底也必须返回 false，
        // 防止「停止生成」被误判为可重试错误后吞掉取消语义。
        assertFalse(isRetryableGenerationError(CancellationException("stopped by user")))
    }

    // ---------- 输入超窗分类（design-context-boundaries §3.1，SDK LONG_PROMPT_PATTERNS 移植）----------

    @Test
    fun `real provider overflow errors are classified as context overflow`() {
        // OpenAI 官方 400（maximum context length ... Please reduce the length of ...）
        assertTrue(
            isInputContextOverflowError(
                Exception(
                    "Failed to get response: 400 This model's maximum context length is 128000 tokens. " +
                        "However, your messages resulted in 130000 tokens. " +
                        "Please reduce the length of the messages or completion."
                )
            )
        )
        // Anthropic 官方 400（prompt is too long）
        assertTrue(
            isInputContextOverflowError(
                Exception(
                    "Failed to get response: 400 {\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\"," +
                        "\"message\":\"prompt is too long: 210000 tokens > 200000 maximum\"}}"
                )
            )
        )
        // Gemini / 兼容层措辞
        assertTrue(isInputContextOverflowError(Exception("context length exceeded")))
        assertTrue(isInputContextOverflowError(Exception("input exceeds the context window")))
        // litellm 异常类名透传形态（SDK 判据是类名字面量，无空格）
        assertTrue(isInputContextOverflowError(Exception("ContextWindowExceededError: session too long")))
        // 网关用 5xx 携带超窗文案（SDK 对 InternalServerError 也查文本；Minimax 措辞）
        assertTrue(isInputContextOverflowError(Exception("Failed to get response: 500 context window exceeds limit")))
    }

    @Test
    fun `unrelated errors are not classified as context overflow`() {
        assertFalse(isInputContextOverflowError(Exception("Failed to get response: 400 invalid_request_error")))
        assertFalse(isInputContextOverflowError(Exception("Failed to get response: 429 rate limited")))
        // 输出截断是 finish_reason 语义（isOutputLimitTruncation），异常文本不在此列
        assertFalse(isInputContextOverflowError(Exception("empty response")))
        assertFalse(isInputContextOverflowError(IOException("connection reset")))
        assertFalse(isInputContextOverflowError(CancellationException("stopped by user")))
    }

    @Test
    fun `transient service failures without status code are retryable`() {
        assertTrue(isRetryableGenerationError(Exception("stream disconnected before completion")))
        assertTrue(
            isRetryableGenerationError(
                Exception("The service is temporarily unavailable. Please retry your request.")
            )
        )
        assertTrue(isRetryableGenerationError(Exception("upstream_stream_read_error")))
        assertTrue(isRetryableGenerationError(Exception("model is at capacity")))
        // 额度耗尽是确定性失败：即使同时带「服务暂不可用」也不重试、不换 key
        val quota = Exception("insufficient_quota: service temporarily unavailable")
        assertFalse(isRetryableGenerationError(quota))
        assertFalse(isKeySwitchingError(Exception("service temporarily unavailable")))
    }

    @Test
    fun `throttling with too many tokens is not context overflow`() {
        // Eta 20be6a88 回归：限流文案含 "Too many tokens"，429 应保留为限流重试而不是超窗恢复
        val throttled = Exception(
            "Failed to get response: 429 ThrottlingException: Too many tokens, please wait before trying again."
        )
        assertEquals(OverflowConfidence.NONE, classifyInputContextOverflow(throttled))
        assertTrue(isRetryableGenerationError(throttled))
        // 无状态码的 SSE 流内限流文案同样不判超窗，且仍可重试
        val streamThrottled = Exception("ThrottlingException: Too many tokens, please wait before trying again.")
        assertEquals(OverflowConfidence.NONE, classifyInputContextOverflow(streamThrottled))
        assertTrue(isRetryableGenerationError(streamThrottled))
        assertTrue(isKeySwitchingError(streamThrottled))
        // 真正的超窗文案（含 Too many tokens 以外的明确措辞）不受影响
        assertTrue(isInputContextOverflowError(Exception("prompt is too long: 210000 tokens > 200000 maximum")))
    }
}
