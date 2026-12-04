package app.androidrik.rikkahub.data.files

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

@Serializable
data class LinuxImageFile(val name: String, val bytes: Long, val sha256: String)

@Serializable
data class LinuxImageManifest(
    val format: Int,
    val id: String,
    val displayName: String,
    val kernel: String,
    val python: String,
    val engine: String,
    val memoryMiB: Int,
    val files: List<LinuxImageFile>,
) {
    fun validate() {
        require(format == 1 && engine == "v86-0.5.494" && memoryMiB == 256) { "不支持的 Linux 镜像格式或运行器" }
        require(id.matches(Regex("[a-z0-9][a-z0-9._-]{0,95}")) && displayName.length in 1..200)
        require(files.size in REQUIRED_FILES.size..32 && files.map { it.name }.distinct().size == files.size)
        require(files.map { it.name }.containsAll(REQUIRED_FILES)) { "镜像缺少运行文件或来源材料" }
        require(files.all { it.name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,95}")) && it.name != "manifest.json" &&
            it.bytes in 1..64L * 1024 * 1024 && it.sha256.matches(HASH) })
        require(files.sumOf { it.bytes } <= 128L * 1024 * 1024) { "镜像过大" }
    }

    companion object {
        val HASH = Regex("[a-f0-9]{64}")
        val REQUIRED_FILES = setOf("libv86.js", "v86.wasm", "seabios.bin", "vgabios.bin", "bzimage.bin", "initrd.bin", "NOTICE.txt", "sources.json")
    }
}

@Serializable
data class LinuxImageCatalogEntry(val fingerprint: String, val manifest: LinuxImageManifest)

enum class LinuxImageStatus { MISSING, READY, CORRUPT }
data class LinuxImageState(val entry: LinuxImageCatalogEntry, val status: LinuxImageStatus, val activeUses: Int)

/** Only app-pinned catalog entries may be installed; a ZIP's own hashes do not establish trust. */
class GroupLinuxImageStore(rootDirectory: File, catalog: List<LinuxImageCatalogEntry>) {
    private val root = rootDirectory.canonicalFile
    private val catalog = catalog.toList()
    private val mutex = Mutex()
    private val leases = mutableMapOf<String, Int>()

    init {
        require(!Files.isSymbolicLink(rootDirectory.toPath()))
        require(catalog.map { it.fingerprint }.distinct().size == catalog.size)
        catalog.forEach { require(it.fingerprint.matches(LinuxImageManifest.HASH)); it.manifest.validate() }
    }

    fun entry(fingerprint: String): LinuxImageCatalogEntry =
        requireNotNull(catalog.singleOrNull { it.fingerprint == fingerprint }) { "镜像版本不在受信清单中，请更新应用或重新选择" }

    suspend fun states(): List<LinuxImageState> = withContext(Dispatchers.IO) { mutex.withLock {
        catalog.map { entry -> LinuxImageState(entry, status(entry), leases[entry.fingerprint] ?: 0) }
    } }

    /** A failed/cancelled import never replaces an already-installed version. Owns and closes [input]. */
    suspend fun install(input: InputStream): LinuxImageCatalogEntry = input.use { source -> withContext(Dispatchers.IO) {
        mutex.withLock {
            check(root.isDirectory || root.mkdirs()) { "无法创建镜像目录" }
            val staging = child(".install-${UUID.randomUUID()}")
            check(staging.mkdir())
            try {
                var selected: LinuxImageCatalogEntry? = null
                ZipInputStream(source).use { zip ->
                    val first = requireNotNull(zip.nextEntry) { "镜像包为空" }
                    require(first.name == "manifest.json" && !first.isDirectory) { "镜像包首项必须是 manifest.json" }
                    val raw = java.io.ByteArrayOutputStream().also { output ->
                        val buffer = ByteArray(4096)
                        while (output.size() <= 64 * 1024) {
                            val count = zip.read(buffer, 0, minOf(buffer.size, 64 * 1024 + 1 - output.size()))
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }.toByteArray()
                    require(raw.size <= 64 * 1024) { "镜像清单过大" }
                    val fingerprint = sha256(raw)
                    val known = entry(fingerprint)
                    require(Json.decodeFromString<LinuxImageManifest>(raw.decodeToString()) == known.manifest) { "镜像清单不匹配" }
                    File(staging, "manifest.json").writeBytes(raw)
                    val remaining = known.manifest.files.associateBy { it.name }.toMutableMap()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val item = zip.nextEntry ?: break
                        val expected = requireNotNull(remaining.remove(item.name)) { "镜像包含重复或未授权文件：${item.name.take(100)}" }
                        require(!item.isDirectory) { "镜像不允许目录或路径映射" }
                        val digest = MessageDigest.getInstance("SHA-256")
                        var bytes = 0L
                        FileOutputStream(File(staging, expected.name)).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = zip.read(buffer)
                                if (count < 0) break
                                bytes += count
                                require(bytes <= expected.bytes) { "镜像文件超过声明大小" }
                                output.write(buffer, 0, count); digest.update(buffer, 0, count)
                            }
                            output.fd.sync()
                        }
                        require(bytes == expected.bytes && digest.digest().hex() == expected.sha256) { "镜像文件校验失败：${expected.name}" }
                    }
                    require(remaining.isEmpty()) { "镜像包不完整" }
                    selected = known
                }
                val known = requireNotNull(selected)
                val target = File(root, known.fingerprint)
                if (status(known) == LinuxImageStatus.READY) return@withLock known
                require((leases[known.fingerprint] ?: 0) == 0) { "镜像正在使用，请先停止生成" }
                if (Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) deleteTree(target)
                currentCoroutineContext().ensureActive()
                check(staging.renameTo(target)) { "镜像安装未能完成，请重试" }
                known
            } finally { deleteTree(staging) }
        } }
    }

    suspend fun remove(fingerprint: String) = withContext(Dispatchers.IO) { mutex.withLock {
        entry(fingerprint)
        require((leases[fingerprint] ?: 0) == 0) { "镜像正在使用，请先停止生成" }
        deleteTree(File(root, fingerprint))
    } }

    suspend fun <T> withInstalled(fingerprint: String, block: suspend (InstalledLinuxImage) -> T): T = withContext(Dispatchers.IO) {
        val image = mutex.withLock {
            val known = entry(fingerprint)
            require(status(known) == LinuxImageStatus.READY) { "Linux 镜像未安装或已损坏，请在群工作区重新导入" }
            leases[fingerprint] = (leases[fingerprint] ?: 0) + 1
            InstalledLinuxImage(known, child(fingerprint))
        }
        try { block(image) }
        finally { withContext(NonCancellable) { mutex.withLock {
            val count = (leases[fingerprint] ?: 1) - 1
            if (count == 0) leases.remove(fingerprint) else leases[fingerprint] = count
        } } }
    }

    private fun status(entry: LinuxImageCatalogEntry): LinuxImageStatus {
        val directory = File(root, entry.fingerprint)
        if (!Files.exists(directory.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return LinuxImageStatus.MISSING
        return runCatching {
            require(directory.isDirectory && !Files.isSymbolicLink(directory.toPath()))
            require(directory.list()?.toSet() == entry.manifest.files.map { it.name }.toSet() + "manifest.json")
            val manifest = File(directory, "manifest.json")
            require(!Files.isSymbolicLink(manifest.toPath()) && manifest.length() <= 64 * 1024)
            require(sha256(manifest.readBytes()) == entry.fingerprint)
            entry.manifest.files.forEach { file ->
                val actual = File(directory, file.name)
                require(actual.isFile && !Files.isSymbolicLink(actual.toPath()) && actual.length() == file.bytes)
                require(actual.inputStream().use { sha256(it) } == file.sha256)
            }
        }.fold({ LinuxImageStatus.READY }, { LinuxImageStatus.CORRUPT })
    }

    private fun child(name: String): File = File(root, name).also {
        require(it.canonicalFile.parentFile == root && !Files.isSymbolicLink(it.toPath())) { "镜像目录映射无效" }
    }

    /** walkFileTree does not follow symlinks; never delete the manager root or another directory. */
    private fun deleteTree(directory: File) {
        require(directory.absoluteFile.parentFile == root && directory.name != "." && directory.name != "..")
        if (!Files.exists(directory.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(directory.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file); return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, error: java.io.IOException?): FileVisitResult {
                if (error != null) throw error
                Files.delete(dir); return FileVisitResult.CONTINUE
            }
        })
    }

    companion object {
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
        private fun sha256(input: InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256"); val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
            return digest.digest().hex()
        }
        private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}

class InstalledLinuxImage internal constructor(val entry: LinuxImageCatalogEntry, private val directory: File) {
    fun read(name: String): ByteArray {
        require(!Files.isSymbolicLink(directory.toPath()))
        val spec = requireNotNull(entry.manifest.files.singleOrNull { it.name == name })
        val file = File(directory, name)
        require(!Files.isSymbolicLink(file.toPath()) && file.length() == spec.bytes)
        return file.readBytes().also { require(GroupLinuxImageStore.sha256(it) == spec.sha256) { "运行文件已改变" } }
    }
}
