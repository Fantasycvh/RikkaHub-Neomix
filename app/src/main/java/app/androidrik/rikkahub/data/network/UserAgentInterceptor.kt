package app.androidrik.rikkahub.data.network

import okhttp3.Interceptor
import okhttp3.Response

/** OkHttp 请求头支持可打印 ASCII 和制表符，禁止换行、控制符及非 ASCII 字符。 */
fun isValidUserAgent(value: CharSequence): Boolean =
    value.all { it == '\t' || it in ' '..'~' }

/** 每次请求读取最新设置；保留请求级覆盖，非法导入值安全回落到默认值。 */
class UserAgentInterceptor(
    private val defaultUserAgent: String,
    private val configuredUserAgent: () -> String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("User-Agent") != null) return chain.proceed(request)
        val configured = configuredUserAgent()
        val userAgent = configured.takeIf { isValidUserAgent(it) }
            ?.trim()?.takeIf { it.isNotEmpty() } ?: defaultUserAgent
        return chain.proceed(request.newBuilder().header("User-Agent", userAgent).build())
    }
}
