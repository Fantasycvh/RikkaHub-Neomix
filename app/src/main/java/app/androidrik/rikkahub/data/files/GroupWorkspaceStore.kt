package app.androidrik.rikkahub.data.files

import app.androidrik.rikkahub.data.model.GroupFileEntry
import app.androidrik.rikkahub.data.model.GroupFileSnapshot
import app.androidrik.workspace.deleteRecursivelyNoFollow
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.uuid.Uuid

/** Files only. No WorkspaceEntity, rootfs, mounts, shell, app directories or assistant binding. */
internal class GroupWorkspaceStore(private val base: File) {
    companion object {
        const val MAX_FILE_BYTES = 256 * 1024
        private const val MAX_TOTAL_BYTES = 16L * 1024 * 1024
        private val locks = ConcurrentHashMap<String, Mutex>()
        fun rootName(id: Uuid) = "group-$id"
    }
    private fun root(id: Uuid): File {
        require(!Files.isSymbolicLink(base.toPath()))
        val parent = base.resolve(rootName(id))
        require(!Files.isSymbolicLink(parent.toPath()))
        val files = parent.resolve("files")
        require(!Files.isSymbolicLink(files.toPath()))
        return files
    }
    private fun target(id: Uuid, path: String): File {
        require(path.isNotBlank() && path.length <= 240 && !path.startsWith('/') && !path.contains('\\') && !path.contains(':')) { "请使用本群工作区内的相对路径" }
        val parts = path.split('/')
        require(parts.size <= 16 && parts.none { it.isBlank() || it.startsWith('.') }) { "路径不能包含隐藏目录或上级目录" }
        val root = root(id)
        var current = root
        parts.forEach { current = current.resolve(it); require(!Files.isSymbolicLink(current.toPath())) { "工作区不允许符号链接" } }
        require(current.canonicalPath.startsWith(root.canonicalPath + File.separator))
        return current
    }
    private suspend fun <T> locked(id: Uuid, authorize: suspend () -> Unit, action: suspend () -> T): T =
        locks.getOrPut(base.absolutePath + "/" + rootName(id)) { Mutex() }.withLock {
            authorize(); withContext(Dispatchers.IO) { currentCoroutineContext().ensureActive(); action() }
        }
    private fun bytes(file: File): ByteArray {
        require(file.isFile && file.length() <= MAX_FILE_BYTES) { "文件不存在或超过 256 KiB" }
        return file.inputStream().use { input ->
            val buffer = ByteArray(MAX_FILE_BYTES + 1); var count = 0
            while (count < buffer.size) { val n = input.read(buffer, count, buffer.size - count); if (n < 0) break; count += n }
            require(count <= MAX_FILE_BYTES); buffer.copyOf(count)
        }
    }
    private fun ByteArray.hash() = java.security.MessageDigest.getInstance("SHA-256").digest(this)
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun text(bytes: ByteArray) = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    private fun entries(id: Uuid): List<GroupFileEntry> {
        val root = root(id)
        if (!root.exists()) return emptyList()
        val result = mutableListOf<GroupFileEntry>(); var visited = 0; var total = 0L
        Files.walk(root.toPath()).use { stream -> stream.iterator().forEach { item ->
            require(++visited <= 4096 && !Files.isSymbolicLink(item)) { "文件过多或包含符号链接" }
            if (Files.isRegularFile(item)) {
                val path = root.toPath().relativize(item).toString().replace('\\', '/')
                target(id, path)
                val content = bytes(item.toFile()); total += content.size
                require(result.size < 128 && total <= MAX_TOTAL_BYTES) { "本群文件超过 128 个或 16 MiB" }
                result += GroupFileEntry(path, content.size.toLong(), content.hash())
            }
        } }
        return result.sortedBy { it.path }
    }
    suspend fun list(id: Uuid, authorize: suspend () -> Unit = {}): List<GroupFileEntry> = locked(id, authorize) { entries(id).also { authorize() } }
    suspend fun read(id: Uuid, path: String, authorize: suspend () -> Unit = {}): GroupFileSnapshot = locked(id, authorize) {
        val content = bytes(target(id, path)); val result = GroupFileSnapshot(path, text(content), content.hash())
        authorize(); result
    }
    suspend fun checkWriteVersion(id: Uuid, path: String, expectedSha256: String?, authorize: suspend () -> Unit = {}) = locked(id, authorize) {
        val file = target(id, path)
        require(if (file.exists()) expectedSha256 != null && bytes(file).hash() == expectedSha256 else expectedSha256 == null) {
            "输出文件已变化，请重新读取版本；新建不能覆盖已有文件"
        }
        authorize()
    }
    suspend fun search(id: Uuid, query: String, authorize: suspend () -> Unit = {}): List<Pair<String, String>> = locked(id, authorize) {
        require(query.isNotBlank() && query.length <= 200)
        val result = entries(id).mapNotNull { entry ->
            val content = runCatching { text(bytes(target(id, entry.path))) }.getOrNull().orEmpty()
            val index = content.indexOf(query, ignoreCase = true)
            if (index < 0 && !entry.path.contains(query, true)) null
            else entry.path to content.substring(index.coerceAtLeast(0)).take(240)
        }.take(20)
        authorize(); result
    }
    suspend fun write(id: Uuid, path: String, content: String?, expectedSha256: String?, authorize: suspend () -> Unit = {}): GroupFileEntry? = locked(id, authorize) {
        val file = target(id, path)
        val old = if (file.exists()) bytes(file) else null
        require(if (old == null) expectedSha256 == null else expectedSha256 == old.hash()) { "文件已变化，请重新读取版本；新建不能覆盖已有文件" }
        fun recheckVersion() {
            val latest = target(id, path)
            require(if (latest.exists()) expectedSha256 != null && bytes(latest).hash() == expectedSha256 else expectedSha256 == null) {
                "文件在提交前已变化，请重新读取"
            }
        }
        require(content != null || old != null) { "文件不存在" }
        if (content == null) {
            authorize(); currentCoroutineContext().ensureActive(); recheckVersion(); check(file.delete())
            var parent = file.parentFile
            while (parent != null && parent != root(id) && parent.listFiles()?.isEmpty() == true) { parent.delete(); parent = parent.parentFile }
            null
        }
        else {
            val data = content.toByteArray(Charsets.UTF_8); require(data.size <= MAX_FILE_BYTES) { "单文件最多 256 KiB" }
            val all = entries(id)
            require(all.size < 128 || old != null)
            require(all.sumOf { it.bytes } - (old?.size ?: 0) + data.size <= MAX_TOTAL_BYTES)
            check(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs())
            val staging = File.createTempFile(".group-write-", ".tmp", root(id).parentFile)
            try {
                staging.outputStream().use { it.write(data) }
                authorize(); currentCoroutineContext().ensureActive()
                recheckVersion()
                Files.move(staging.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                GroupFileEntry(path, data.size.toLong(), data.hash())
            } finally { staging.delete() }
        }
    }
    suspend fun export(id: Uuid, output: OutputStream, authorize: suspend () -> Unit = {}) = locked(id, authorize) {
        val selected = entries(id)
        ZipOutputStream(output).use { zip -> selected.forEach {
            authorize(); currentCoroutineContext().ensureActive()
            zip.putNextEntry(ZipEntry(it.path)); zip.write(bytes(target(id, it.path))); zip.closeEntry()
        } }
    }
    suspend fun delete(id: Uuid, stillDeleted: suspend () -> Boolean) = locked(id, {}) {
        if (stillDeleted()) {
            val files = root(id)
            if (files.exists()) { entries(id); check(files.deleteRecursivelyNoFollow()) }
            files.parentFile?.takeIf { it.listFiles()?.isEmpty() == true }?.delete()
        }
    }
}
