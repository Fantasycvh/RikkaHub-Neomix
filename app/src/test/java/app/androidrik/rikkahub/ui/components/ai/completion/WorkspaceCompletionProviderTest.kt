package app.androidrik.rikkahub.ui.components.ai.completion

import androidx.compose.ui.text.TextRange
import app.androidrik.rikkahub.ui.components.ai.mergeCompletionLists
import app.androidrik.workspace.WorkspaceFileEntry
import app.androidrik.workspace.WorkspaceStorageArea
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WorkspaceCompletionProviderTest {

    private class FakeIndexSource(
        private val clock: AtomicLong = AtomicLong(1_000L),
    ) : WorkspaceIndexSource {
        val listCalls = AtomicInteger(0)
        private val metas = mutableMapOf<String, WorkspaceIndexMeta>()
        private val versions = mutableMapOf<String, AtomicLong>()
        private val files = mutableMapOf<String, List<WorkspaceFileEntry>>()

        fun putWorkspace(
            id: String,
            name: String,
            entries: List<WorkspaceFileEntry>,
            dir: String = "/workspace",
        ) {
            metas[id] = WorkspaceIndexMeta(
                name = name,
                startsOnAccess = false,
                localFiles = true,
                workspaceDir = dir,
            )
            files[id] = entries
            versions.putIfAbsent(id, AtomicLong(0L))
        }

        fun bumpVersion(id: String) {
            versions.getOrPut(id) { AtomicLong(0L) }.incrementAndGet()
        }

        fun setFiles(id: String, entries: List<WorkspaceFileEntry>) {
            files[id] = entries
        }

        override suspend fun getWorkspaceMeta(id: String): WorkspaceIndexMeta? = metas[id]

        override fun fileMutationVersion(id: String): Long = versions[id]?.get() ?: 0L

        override suspend fun listFiles(
            id: String,
            area: WorkspaceStorageArea,
            path: String,
        ): List<WorkspaceFileEntry> {
            listCalls.incrementAndGet()
            return if (path.isBlank()) files[id].orEmpty() else emptyList()
        }

        override suspend fun readText(id: String, path: String): String = ""
    }

    @Before
    fun setUp() {
        WorkspaceCompletionProvider.clearCacheForTest()
    }

    @After
    fun tearDown() {
        WorkspaceCompletionProvider.clearCacheForTest()
    }

    private fun entry(path: String) = WorkspaceFileEntry(
        path = path,
        name = path.substringAfterLast('/'),
        isDirectory = false,
        sizeBytes = 10L,
        updatedAt = 1L,
    )

    @Test
    fun `workspace changes refresh the root and label even on the same provider`() = runBlocking {
        val source = FakeIndexSource()
        source.putWorkspace("w", "Before", listOf(entry("old")), "/before")
        val provider = WorkspaceCompletionProvider("w", source, showWorkspaceName = true)
        val ctx = ChatCompletionContext("@", TextRange(1))
        assertEquals("/before/old", provider.complete(ctx)!!.items.single().label)
        source.putWorkspace("w", "After", listOf(entry("new")), "/after")
        source.bumpVersion("w")
        val result = provider.complete(ctx)!!.items.single()
        assertEquals("/after/new", result.label)
        assertEquals("After", result.detail)
    }

    @Test
    fun `failed and superseded listings are not reused`() = runBlocking {
        val source = FakeIndexSource()
        source.putWorkspace("w", "Local", listOf(entry("ok")))
        var attempt = 0
        val racing = object : WorkspaceIndexSource by source {
            override suspend fun listFiles(id: String, area: WorkspaceStorageArea, path: String): List<WorkspaceFileEntry> {
                return when (++attempt) {
                    1 -> error("temporary")
                    2 -> listOf(entry("old")).also { source.bumpVersion(id) }
                    else -> source.listFiles(id, area, path)
                }
            }
        }
        val provider = WorkspaceCompletionProvider("w", racing)
        val ctx = ChatCompletionContext("@", TextRange(1))
        assertEquals(null, provider.complete(ctx))
        assertEquals(null, provider.complete(ctx))
        assertEquals("/workspace/ok", provider.complete(ctx)!!.items.single().label)
    }

    @Test
    fun `different provider instances share global cache until version bumps or ttl expires`() = runBlocking {
        val clock = AtomicLong(10_000L)
        val source = FakeIndexSource(clock)
        source.putWorkspace("ws-1", "Local", listOf(entry("README.md"), entry("src/Main.kt")))

        val providerA = WorkspaceCompletionProvider("ws-1", source, clockMs = clock::get)
        val providerB = WorkspaceCompletionProvider("ws-1", source, clockMs = clock::get)
        val ctx = ChatCompletionContext("@", TextRange(1))

        val first = providerA.complete(ctx)
        val second = providerB.complete(ctx)
        assertNotNull(first)
        assertNotNull(second)
        assertEquals(1, source.listCalls.get())

        // 文件变更版本号递增 -> 立刻失效重建
        source.setFiles("ws-1", listOf(entry("README.md"), entry("NEW.md")))
        source.bumpVersion("ws-1")
        val afterMutation = providerB.complete(ctx)!!
        assertEquals(2, source.listCalls.get())
        assertTrue(afterMutation.items.any { it.label.endsWith("/NEW.md") })

        // 超过 120s TTL -> 自动刷新
        clock.addAndGet(120_001L)
        providerA.complete(ctx)
        assertEquals(3, source.listCalls.get())
    }

    @Test
    fun `evictWorkspace clears only target workspace`() = runBlocking {
        val source = FakeIndexSource()
        source.putWorkspace("ws-1", "First", listOf(entry("a.txt")))
        source.putWorkspace("ws-2", "Second", listOf(entry("b.txt")))

        val p1 = WorkspaceCompletionProvider("ws-1", source)
        val p2 = WorkspaceCompletionProvider("ws-2", source)
        val ctx = ChatCompletionContext("@", TextRange(1))

        p1.complete(ctx)
        p2.complete(ctx)
        assertEquals(2, source.listCalls.get())

        WorkspaceCompletionProvider.evictWorkspace("ws-1")
        p1.complete(ctx)
        p2.complete(ctx)
        assertEquals(3, source.listCalls.get())
    }

    @Test
    fun `multi-workspace merge keeps duplicate relative paths and exposes workspace label`() = runBlocking {
        val source = FakeIndexSource()
        source.putWorkspace("ws-1", "Local", listOf(entry("src/App.kt")))
        source.putWorkspace("ws-2", "Remote", listOf(entry("src/App.kt")))

        val p1 = WorkspaceCompletionProvider("ws-1", source, showWorkspaceName = true)
        val p2 = WorkspaceCompletionProvider("ws-2", source, showWorkspaceName = true)
        val ctx = ChatCompletionContext("@App", TextRange(4))

        val l1 = p1.complete(ctx)!!
        val l2 = p2.complete(ctx)!!
        val merged = mergeCompletionLists(listOf(l1, l2))!!
        assertEquals(2, merged.items.size)
        assertEquals(setOf("Local", "Remote"), merged.items.map { it.detail }.toSet())
    }
}
