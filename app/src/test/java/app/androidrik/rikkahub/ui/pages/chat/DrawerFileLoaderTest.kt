package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.workspace.WorkspaceFileEntry
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerFileLoaderTest {
    private val file = WorkspaceFileEntry("a.txt", "a.txt", false, 5L, 0L)

    @Test
    fun sshTimeoutIsRetryableAndOnlySuccessfulDirectoriesAreCached() = runTest {
        val timeout = IOException("SSH connection failed", SocketTimeoutException())
        val requests = mutableListOf<String>()
        val loader = DrawerFileLoader(
            list = { path ->
                requests += path
                if (requests.size == 1) throw timeout
                if (path.isEmpty()) listOf(file) else emptyList()
            },
            search = { error("Unexpected search") },
        )
        assertSame(timeout, loader.load("", "").exceptionOrNull())
        assertEquals(listOf(file), loader.load("", "").getOrThrow())
        assertTrue(loader.load("sub", "").getOrThrow().isEmpty())
        assertEquals(listOf(file), loader.load("", " ").getOrThrow())
        assertEquals(listOf("", "", "sub"), requests)
    }

    @Test
    fun searchIsDebouncedAndDoesNotCacheFailuresOrReplaceTheDirectory() = runTest {
        val searches = mutableListOf<String>()
        val loader = DrawerFileLoader(
            list = { listOf(file) },
            search = { query ->
                searches += query
                if (searches.size == 1) throw IOException("offline")
                emptyList()
            },
        )
        loader.load("", "").getOrThrow()
        val obsolete = async { loader.load("", "a") }
        kotlinx.coroutines.delay(100)
        obsolete.cancel()
        assertTrue(loader.load("", "ab").isFailure)
        assertTrue(loader.load("", "ab").getOrThrow().isEmpty())
        assertEquals(listOf("ab", "ab"), searches)
        assertEquals(listOf(file), loader.load("", "").getOrThrow())
    }

    @Test
    fun cancellationIsNotAnOfflineError() = runTest {
        val cancelled = CancellationException("left panel")
        val loader = DrawerFileLoader(list = { throw cancelled }, search = { throw cancelled })
        for (query in listOf("", "a")) {
            val thrown = runCatching { loader.load("", query) }.exceptionOrNull()
            assertSame(cancelled, thrown)
        }
    }
}
