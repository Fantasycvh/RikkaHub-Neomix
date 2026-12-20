package app.androidrik.rikkahub.di

import app.androidrik.rikkahub.data.ai.AIRequestInterceptor
import app.androidrik.rikkahub.data.ai.RequestLoggingInterceptor
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import okhttp3.Authenticator
import okhttp3.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Test

class ImageOkHttpClientTest {

    private val noProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = listOf(Proxy.NO_PROXY)
        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
    }

    @Test
    fun dedicatedImageClientHasIsolatedPoolDispatcherTimeoutsAndNoBusinessInterceptors() {
        val imageClient = buildImageOkHttpClient(
            proxySelector = noProxySelector,
            proxyAuthenticator = Authenticator.NONE,
            userAgentProvider = { "custom-ua" },
            forceHttp1 = false,
        )
        val otherClient = buildImageOkHttpClient(
            proxySelector = noProxySelector,
            proxyAuthenticator = Authenticator.NONE,
            userAgentProvider = { "custom-ua" },
            forceHttp1 = false,
        )

        assertNotSame(imageClient.connectionPool, otherClient.connectionPool)
        assertNotSame(imageClient.dispatcher, otherClient.dispatcher)
        assertEquals(24, imageClient.dispatcher.maxRequests)
        assertEquals(12, imageClient.dispatcher.maxRequestsPerHost)
        assertEquals(15_000, imageClient.connectTimeoutMillis)
        assertEquals(30_000, imageClient.readTimeoutMillis)
        assertEquals(15_000, imageClient.writeTimeoutMillis)
        assertFalse(imageClient.interceptors.any { it is AIRequestInterceptor })
        assertFalse(imageClient.networkInterceptors.any { it is RequestLoggingInterceptor })
    }

    @Test
    fun forceHttp1FlagPinsHttp11Protocol() {
        val client = buildImageOkHttpClient(
            proxySelector = noProxySelector,
            proxyAuthenticator = Authenticator.NONE,
            userAgentProvider = { "" },
            forceHttp1 = true,
        )
        assertEquals(listOf(Protocol.HTTP_1_1), client.protocols)
    }
}
