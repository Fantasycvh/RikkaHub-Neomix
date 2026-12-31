package app.androidrik.search

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 华灯 `950485999` 触发的本仓 `Call.await()` 协程取消联动守卫（搜索内部扩展）。 */
class SearchCallAwaitCancellationTest {
    private val request = Request.Builder().url("https://example.com/search-cancel-test").build()

    private class QueuingExecutor : java.util.concurrent.AbstractExecutorService() {
        private val queued = java.util.Collections.synchronizedList(mutableListOf<Runnable>())
        override fun execute(command: Runnable) { queued.add(command) }
        override fun shutdown() {}
        override fun shutdownNow(): List<Runnable> = emptyList()
        override fun isShutdown(): Boolean = false
        override fun isTerminated(): Boolean = false
        override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit): Boolean = false
    }

    private fun nonRunningClient(): OkHttpClient {
        val dispatcher = Dispatcher(QueuingExecutor())
        return OkHttpClient.Builder().dispatcher(dispatcher).build()
    }

    @Test
    fun `coroutine cancellation cancels underlying OkHttp Call`() = runBlocking {
        val call = nonRunningClient().newCall(request)
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            call.await()
        }
        // UNDISPATCHED 已推进到 suspendCancellableCoroutine 挂起点（enqueue 完成）
        assertFalse(call.isCanceled())
        job.cancel()
        job.join()
        assertTrue(call.isCanceled())
    }

    @Test
    fun `already cancelled coroutine still marks OkHttp Call cancelled and completes`() = runBlocking {
        val parent = Job().apply { cancel() }
        val call = nonRunningClient().newCall(request)
        val job = CoroutineScope(parent).launch(start = CoroutineStart.UNDISPATCHED) {
            call.await()
        }
        withTimeout(2_000) { job.join() }
        assertTrue(job.isCancelled)
        assertTrue(call.isCanceled())
    }

    @Test
    fun `normal response completes await without cancelling call`() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("pong".toResponseBody("text/plain".toMediaType()))
                .build()
        }.build()
        val call = client.newCall(request)
        val body = call.await().use { it.code to it.body.string() }
        assertEquals(200 to "pong", body)
        assertFalse(call.isCanceled())
    }
}
