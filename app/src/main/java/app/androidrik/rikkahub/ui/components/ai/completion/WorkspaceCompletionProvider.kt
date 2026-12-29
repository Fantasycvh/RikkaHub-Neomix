package app.androidrik.rikkahub.ui.components.ai.completion

import java.util.Collections
import kotlinx.coroutines.CancellationException
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.Folder01
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.workspace.WorkspaceFileEntry
import app.androidrik.workspace.WorkspaceStorageArea
import kotlin.math.max

internal data class WorkspaceIndexMeta(
    val name: String,
    val startsOnAccess: Boolean,
    val localFiles: Boolean,
    val workspaceDir: String?,
)

internal interface WorkspaceIndexSource {
    suspend fun getWorkspaceMeta(id: String): WorkspaceIndexMeta?
    fun fileMutationVersion(id: String): Long
    suspend fun listFiles(id: String, area: WorkspaceStorageArea, path: String): List<WorkspaceFileEntry>
    suspend fun readText(id: String, path: String): String
}

private class RepositoryWorkspaceIndexSource(
    private val repository: WorkspaceRepository,
) : WorkspaceIndexSource {
    override suspend fun getWorkspaceMeta(id: String): WorkspaceIndexMeta? {
        val workspace = repository.getById(id) ?: return null
        val capabilities = workspace.capabilities()
        return WorkspaceIndexMeta(
            name = workspace.name,
            startsOnAccess = capabilities.startsOnAccess,
            localFiles = capabilities.localFiles,
            workspaceDir = repository.layout(id)?.workspaceDir,
        )
    }

    override fun fileMutationVersion(id: String): Long = repository.fileMutationVersion(id)

    override suspend fun listFiles(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): List<WorkspaceFileEntry> = repository.listFiles(id, area, path)

    override suspend fun readText(id: String, path: String): String = repository.readText(id, path)
}

class WorkspaceCompletionProvider internal constructor(
    private val workspaceId: String?,
    private val source: WorkspaceIndexSource,
    private val currentCwd: String? = null,
    private val workspaceLabel: String? = null,
    private val showWorkspaceName: Boolean = false,
    private val clockMs: () -> Long = System::currentTimeMillis,
) : ChatCompletionProvider {
    constructor(
        workspaceId: String?,
        repository: WorkspaceRepository,
        currentCwd: String? = null,
        workspaceLabel: String? = null,
        showWorkspaceName: Boolean = false,
    ) : this(
        workspaceId = workspaceId,
        source = RepositoryWorkspaceIndexSource(repository),
        currentCwd = currentCwd,
        workspaceLabel = workspaceLabel,
        showWorkspaceName = showWorkspaceName,
    )

    override val id: String = "workspace_files"

    // Metadata and directory indexes must refer to the same workspace revision.
    private var metaVersion: Long? = null
    private var workspaceDir: String? = null
    private var remote = false
    private var relativeCwd = ""
    private var resolvedLabel: String? = workspaceLabel?.takeIf { it.isNotBlank() }

    override suspend fun complete(context: ChatCompletionContext): ChatCompletionList? {
        val id = workspaceId?.takeIf { it.isNotBlank() } ?: return null
        if (context.hasSelection) return null
        val mention = findWorkspaceMention(context) ?: return null
        val version = source.fileMutationVersion(id)
        if (!loadWorkspace(id, version)) return null
        val query = mention.query.normalizeWorkspaceQuery()
        val absoluteQuery = mention.query.isWorkspaceAbsoluteQuery()
        val entries = loadEntries(id, version)
        if (source.fileMutationVersion(id) != version) return null

        val items = entries
            .asSequence()
            .mapNotNull { entry ->
                val score = entry.matchScore(query, absoluteQuery) ?: return@mapNotNull null
                val path = entry.workspacePath()
                ChatCompletionItem(
                    label = path,
                    insertText = if (entry.isDirectory) "@$path/" else "@$path ",
                    detail = resolvedLabel,
                    icon = if (entry.isDirectory) HugeIcons.Folder01 else HugeIcons.File02,
                    sortScore = score,
                    key = "${this.id}:$id:$path",
                )
            }
            .sortedWith(
                compareByDescending<ChatCompletionItem> { it.sortScore }
                    .thenBy { it.label.length }
                    .thenBy { it.label.lowercase() }
            )
            .take(MAX_COMPLETION_ITEMS)
            .toList()

        if (items.isEmpty()) return null
        return ChatCompletionList(
            providerId = this.id,
            replacementRange = mention.range,
            items = items,
        )
    }

    private suspend fun loadWorkspace(id: String, version: Long): Boolean {
        if (metaVersion == version) return true
        val meta = source.getWorkspaceMeta(id) ?: return false
        if (meta.startsOnAccess) return false
        workspaceDir = meta.workspaceDir ?: return false
        remote = !meta.localFiles
        relativeCwd = currentCwd.toWorkspaceRelativePath()
        resolvedLabel = workspaceLabel?.takeIf { it.isNotBlank() }
            ?: meta.name.takeIf { showWorkspaceName && it.isNotBlank() }
        metaVersion = version
        return true
    }

    private suspend fun loadEntries(id: String, version: Long): List<WorkspaceFileEntry> {
        val now = clockMs()
        // 远程工作区每列一个目录都是一次网络往返, 索引范围更小、缓存更久
        val cacheTtl = if (remote) REMOTE_CACHE_TTL_MILLIS else CACHE_TTL_MILLIS
        val maxDirs = if (remote) MAX_REMOTE_INDEXED_DIRS else MAX_INDEXED_DIRS
        val key = IndexCacheKey(id, relativeCwd)
        // 全局复用索引缓存，文件发生写入/命令/挂载变更时随版本号立即失效
        indexCache[key]?.let { cached ->
            if (cached.version == version && now - cached.cachedAt in 0L until cacheTtl) {
                return cached.entries
            }
        }

        val result = mutableListOf<WorkspaceFileEntry>()
        val queue = ArrayDeque<String>()
        val seenDirs = mutableSetOf<String>()
        val seenEntries = mutableSetOf<String>()
        val matcherCache = mutableMapOf<String, WorkspaceIgnoreMatcher>()
        if (relativeCwd.isNotBlank()) {
            queue.add(relativeCwd)
            seenDirs += relativeCwd
        }
        queue.add("")
        seenDirs += ""
        var complete = true
        var visitedDirs = 0

        while (queue.isNotEmpty() && result.size < MAX_INDEXED_ENTRIES && visitedDirs < maxDirs) {
            val path = queue.removeFirst()
            visitedDirs++
            val ignoreMatcher = matcherForDirectory(path, matcherCache)
            val entries = try {
                source.listFiles(
                    id = id,
                    area = WorkspaceStorageArea.FILES,
                    path = path,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                complete = false
                emptyList()
            }
            entries.forEach { entry ->
                if (result.size >= MAX_INDEXED_ENTRIES) return@forEach
                if (ignoreMatcher.isIgnored(entry.path, entry.isDirectory)) return@forEach
                if (seenEntries.add(entry.path)) {
                    result += entry
                }
                if (entry.isDirectory && queue.size < maxDirs && seenDirs.add(entry.path)) {
                    queue.add(entry.path)
                }
            }
        }

        val snapshot = result.toList()
        if (complete && source.fileMutationVersion(id) == version) {
            indexCache[key] = IndexCacheEntry(snapshot, now, version)
        }
        return snapshot
    }

    private suspend fun matcherForDirectory(
        directory: String,
        cache: MutableMap<String, WorkspaceIgnoreMatcher>,
    ): WorkspaceIgnoreMatcher {
        val normalized = directory.toWorkspaceRelativePath()
        cache[normalized]?.let { return it }

        var matcher = WorkspaceIgnoreMatcher()
        directoryAncestors(normalized).forEach { path ->
            cache[path]?.let {
                matcher = it
                return@forEach
            }
            val gitignore = readGitignore(path)
            if (gitignore != null) {
                matcher = matcher.withGitignore(path, gitignore)
            }
            cache[path] = matcher
        }
        return matcher
    }

    private suspend fun readGitignore(directory: String): String? {
        val id = workspaceId ?: return null
        val path = if (directory.isBlank()) ".gitignore" else "$directory/.gitignore"
        return try {
            source.readText(id, path)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun directoryAncestors(path: String): List<String> {
        if (path.isBlank()) return listOf("")
        val parts = path.split('/').filter { it.isNotBlank() }
        val result = mutableListOf("")
        parts.fold("") { current, part ->
            val next = if (current.isBlank()) part else "$current/$part"
            result += next
            next
        }
        return result
    }

    private fun WorkspaceFileEntry.workspacePath(): String =
        workspaceDir.orEmpty().trimEnd('/') + "/" + path

    private fun WorkspaceFileEntry.matchScore(query: String, absoluteQuery: Boolean): Int? {
        val normalizedPath = path.lowercase()
        val normalizedName = name.lowercase()
        val normalizedQuery = query.lowercase()
        val globalScore = if (normalizedQuery.isBlank()) {
            1
        } else {
            max(
                normalizedPath.fuzzyScore(normalizedQuery) ?: -1,
                normalizedName.fuzzyScore(normalizedQuery) ?: -1,
            ).takeIf { it >= 0 } ?: return null
        }

        val cwdScore = if (!absoluteQuery) matchCwdScore(normalizedQuery) else null
        val score = max(globalScore, cwdScore ?: -1)
        return score + if (isDirectory) DIRECTORY_SCORE_BONUS else 0
    }

    private fun WorkspaceFileEntry.matchCwdScore(query: String): Int? {
        val cwdPath = path.relativeToCwdOrNull()?.lowercase() ?: return null
        val score = if (query.isBlank()) {
            1
        } else {
            max(
                cwdPath.fuzzyScore(query) ?: -1,
                name.lowercase().fuzzyScore(query) ?: -1,
            ).takeIf { it >= 0 } ?: return null
        }
        return score + CWD_SCORE_BONUS
    }

    private fun String.relativeToCwdOrNull(): String? {
        if (relativeCwd.isBlank()) return this
        if (this == relativeCwd) return ""
        val prefix = "$relativeCwd/"
        return if (startsWith(prefix)) removePrefix(prefix) else null
    }

    private fun String.fuzzyScore(query: String): Int? {
        if (query.isBlank()) return 1
        if (this == query) return 1000
        if (startsWith(query)) return 900 - length.coerceAtMost(200)
        val containsIndex = indexOf(query)
        if (containsIndex >= 0) return 800 - containsIndex.coerceAtMost(200)

        var queryIndex = 0
        var firstMatch = -1
        var lastMatch = -1
        forEachIndexed { index, char ->
            if (queryIndex < query.length && char == query[queryIndex]) {
                if (firstMatch < 0) firstMatch = index
                lastMatch = index
                queryIndex++
            }
        }
        if (queryIndex != query.length) return null

        val span = (lastMatch - firstMatch + 1).coerceAtLeast(query.length)
        return 500 - span.coerceAtMost(300) - firstMatch.coerceAtLeast(0).coerceAtMost(100)
    }

    private fun String.normalizeWorkspaceQuery(): String {
        val normalized = replace('\\', '/').trimStart()
        return normalized.removeWorkspacePrefix().trimStart('/')
    }

    private fun String?.toWorkspaceRelativePath(): String {
        if (isNullOrBlank()) return ""
        return replace('\\', '/')
            .trim()
            .removeWorkspacePrefix()
            .trim('/')
    }

    // 工作区目录本身和省略开头斜杠的写法 (如本地的 workspace/src) 都算绝对路径
    private fun String.isWorkspaceAbsoluteQuery(): Boolean {
        val normalized = replace('\\', '/').trimStart()
        val dir = workspaceDir.orEmpty().trim('/')
        return normalized.startsWith("/") ||
            dir.isNotEmpty() && (normalized == dir || normalized.startsWith("$dir/"))
    }

    private fun String.removeWorkspacePrefix(): String {
        val dir = workspaceDir.orEmpty().trim('/')
        if (dir.isEmpty()) return this
        return when {
            this == "/$dir" || this == dir -> ""
            startsWith("/$dir/") -> removePrefix("/$dir/")
            startsWith("$dir/") -> removePrefix("$dir/")
            else -> this
        }
    }

    private data class IndexCacheKey(
        val workspaceId: String,
        val cwd: String,
    )

    private data class IndexCacheEntry(
        val entries: List<WorkspaceFileEntry>,
        val cachedAt: Long,
        val version: Long,
    )

    companion object {
        private const val MAX_COMPLETION_ITEMS = 20
        private const val MAX_INDEXED_ENTRIES = 1200
        private const val MAX_INDEXED_DIRS = 150
        private const val MAX_REMOTE_INDEXED_DIRS = 40
        private const val CACHE_TTL_MILLIS = 120_000L
        private const val REMOTE_CACHE_TTL_MILLIS = 300_000L
        private const val DIRECTORY_SCORE_BONUS = 25
        private const val CWD_SCORE_BONUS = 1_500

        // A chat can visit arbitrarily many working directories. Bound retained snapshots.
        private val indexCache = Collections.synchronizedMap(
            object : LinkedHashMap<IndexCacheKey, IndexCacheEntry>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<IndexCacheKey, IndexCacheEntry>) =
                    size > 16
            }
        )

        internal fun evictWorkspace(workspaceId: String) {
            synchronized(indexCache) { indexCache.keys.removeIf { it.workspaceId == workspaceId } }
        }

        internal fun clearCacheForTest() {
            indexCache.clear()
        }
    }
}
