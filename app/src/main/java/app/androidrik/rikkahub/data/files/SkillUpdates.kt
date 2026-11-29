package app.androidrik.rikkahub.data.files

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** App-owned installation receipt. Kept beside SKILL.md so ZIP and repository backups retain it. */
internal const val SKILL_SOURCE_FILE = ".rikka-source.json"

data class SkillSource(
    val repo: SkillInstaller.GitHubRepoInfo,
    val commit: String,
    val hashes: Map<String, String>,
) {
    val url: String get() = "https://github.com/${repo.owner}/${repo.repo}/tree/${encodeSegment(repo.branch)}" +
        repo.path.split('/').filter { it.isNotEmpty() }.joinToString("", transform = { "/${encodeSegment(it)}" })

    fun encode(): ByteArray = buildJsonObject {
        put("format", 1)
        put("owner", repo.owner); put("repo", repo.repo); put("ref", repo.branch); put("path", repo.path)
        put("commit", commit)
        put("hashes", buildJsonObject { hashes.toSortedMap().forEach { (path, hash) -> put(path, hash) } })
    }.toString().toByteArray()

    companion object {
        fun decode(bytes: ByteArray?): SkillSource? = runCatching {
            val json = Json.parseToJsonElement(requireNotNull(bytes).decodeToString()).jsonObject
            require(json.getValue("format").jsonPrimitive.int == 1)
            fun field(key: String) = json.getValue(key).jsonPrimitive.content
            val repo = SkillInstaller.GitHubRepoInfo(field("owner"), field("repo"), field("ref"), field("path"))
            require(SkillInstaller.parseGitHubUrl(SkillSource(repo, "", emptyMap()).url) == repo)
            SkillSource(repo, field("commit"), json.getValue("hashes").jsonObject.mapValues { it.value.jsonPrimitive.content })
        }.getOrNull()
    }
}

internal fun encodeSegment(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

/** Git blob hashes allow checks without downloading every attachment. */
internal fun skillBlobHash(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update("blob ${bytes.size}\u0000".toByteArray())
    return digest.digest(bytes).joinToString("") { "%02x".format(it) }
}

internal fun skillHashes(files: Map<String, ByteArray>, includeReceipt: Boolean = false): Map<String, String> =
    files.filterKeys { includeReceipt || it != SKILL_SOURCE_FILE }.mapValues { skillBlobHash(it.value) }

data class SkillChanges(val added: Int, val modified: Int, val deleted: Int) {
    val any: Boolean get() = added + modified + deleted > 0
    override fun toString() = "新增 $added · 修改 $modified · 删除 $deleted"
}

/** Called while SkillManager holds its mutation lock. Backups remain independently importable. */
internal fun commitSkillUpdate(
    name: String,
    current: Map<String, ByteArray>?,
    expected: Map<String, String>?,
    files: Map<String, ByteArray>,
    backup: Boolean,
    backupDir: File,
    replace: (Map<String, ByteArray>) -> Boolean,
): SkillCommitResult {
    check(current?.let { skillHashes(it, true) } == expected) { "技能已在检查后发生变化，请重新检查更新" }
    var backupFile: File? = null
    if (backup && current != null) {
        check(backupDir.isDirectory || backupDir.mkdirs()) { "无法创建备份目录" }
        backupFile = File.createTempFile("${name.take(48)}-${System.currentTimeMillis()}-", ".tmp", backupDir)
        try {
            java.util.zip.ZipOutputStream(backupFile.outputStream()).use { zip ->
                current.forEach { (path, bytes) ->
                    zip.putNextEntry(java.util.zip.ZipEntry("$name/$path"))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            val completed = File(backupDir, backupFile.name.removeSuffix(".tmp") + ".zip")
            check(backupFile.renameTo(completed)) { "无法完成技能备份" }
            backupFile = completed
        } catch (e: Exception) {
            backupFile.delete()
            throw e
        }
    }
    check(replace(files)) { "保存失败，原技能已保留" }
    return SkillCommitResult(backupFile?.absolutePath)
}

internal fun skillChanges(before: Map<String, String>, after: Map<String, String>) = SkillChanges(
    added = (after.keys - before.keys).size,
    modified = after.count { (path, hash) -> path in before && before[path] != hash },
    deleted = (before.keys - after.keys).size,
)

data class SkillRemoteSnapshot(val commit: String, val hashes: Map<String, String>)
data class SkillUpdatePlan(
    val name: String,
    val source: SkillSource,
    val remote: SkillRemoteSnapshot,
    val expectedLocal: Map<String, String>,
    val localChanges: SkillChanges,
    val changes: SkillChanges,
)
data class SkillCommitResult(val backupPath: String? = null)

interface SkillUpdateStore {
    fun readForUpdate(name: String): Map<String, ByteArray>?
    /** Compare and replace under the same lock. Null expected means a new installation only. */
    fun commitUpdate(name: String, expected: Map<String, String>?, files: Map<String, ByteArray>, backup: Boolean): SkillCommitResult
}

interface SkillGitHubClient {
    fun snapshot(repo: SkillInstaller.GitHubRepoInfo): SkillRemoteSnapshot
    fun download(repo: SkillInstaller.GitHubRepoInfo, snapshot: SkillRemoteSnapshot, path: String): ByteArray
}

class SkillUpdateService(
    private val store: SkillUpdateStore,
    private val github: SkillGitHubClient = HttpSkillGitHubClient(),
) {
    private suspend fun <T> io(block: (kotlin.coroutines.CoroutineContext) -> T): Result<T> = withContext(Dispatchers.IO) {
        try { coroutineContext.ensureActive(); Result.success(block(coroutineContext)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun install(url: String): Result<String> = io { context ->
        val repo = requireNotNull(SkillInstaller.parseGitHubUrl(url)) { "无效的 GitHub 链接" }
        val remote = github.snapshot(repo)
        val files = download(repo, remote)
        val name = validate(files)
        check(store.readForUpdate(name) == null) { "技能已存在，请在管理页绑定来源或检查更新，避免覆盖本地内容" }
        files[SKILL_SOURCE_FILE] = SkillSource(repo, remote.commit, remote.hashes).encode()
        context.ensureActive()
        store.commitUpdate(name, null, files, false)
        name
    }

    /** Attaching a source does not change any skill content; differences remain local edits. */
    suspend fun attach(name: String, url: String): Result<Unit> = io { context ->
        val files = requireNotNull(store.readForUpdate(name)) { "技能不存在" }
        val expected = skillHashes(files, true)
        val repo = requireNotNull(SkillInstaller.parseGitHubUrl(url)) { "无效的 GitHub 链接" }
        val remote = github.snapshot(repo)
        val md = github.download(repo, remote, "SKILL.md")
        check(skillBlobHash(md) == remote.hashes["SKILL.md"]) { "文件校验失败" }
        check(validate(mapOf("SKILL.md" to md)) == name) { "来源技能名称与当前技能不一致" }
        val next = files.toMutableMap()
        next[SKILL_SOURCE_FILE] = SkillSource(repo, remote.commit, remote.hashes).encode()
        context.ensureActive()
        store.commitUpdate(name, expected, next, false)
        Unit
    }

    suspend fun check(name: String): Result<SkillUpdatePlan> = io {
        val files = requireNotNull(store.readForUpdate(name)) { "技能不存在" }
        val source = requireNotNull(SkillSource.decode(files[SKILL_SOURCE_FILE])) { "尚未记录有效来源，请先绑定 GitHub 链接" }
        val local = skillHashes(files)
        val remote = github.snapshot(source.repo)
        SkillUpdatePlan(name, source, remote, skillHashes(files, true),
            skillChanges(source.hashes, local), skillChanges(source.hashes, remote.hashes))
    }

    suspend fun update(plan: SkillUpdatePlan, allowLocalOverwrite: Boolean = false): Result<SkillCommitResult> = io { context ->
        check(!plan.localChanges.any || allowLocalOverwrite) { "存在本地修改，请先确认备份后覆盖" }
        val files = download(plan.source.repo, plan.remote)
        check(validate(files) == plan.name) { "远端技能名称已改变，已取消更新" }
        files[SKILL_SOURCE_FILE] = SkillSource(plan.source.repo, plan.remote.commit, plan.remote.hashes).encode()
        context.ensureActive()
        store.commitUpdate(plan.name, plan.expectedLocal, files, plan.localChanges.any)
    }

    private fun download(repo: SkillInstaller.GitHubRepoInfo, remote: SkillRemoteSnapshot): MutableMap<String, ByteArray> {
        var total = 0L
        return remote.hashes.mapValues { (path, hash) ->
            github.download(repo, remote, path).also {
                total += it.size
                require(total <= 64L * 1024 * 1024) { "技能文件总量超过 64 MB" }
                check(skillBlobHash(it) == hash) { "文件校验失败：$path" }
            }
        }.toMutableMap()
    }

    private fun validate(files: Map<String, ByteArray>): String {
        val md = requireNotNull(files["SKILL.md"]) { "目录中未找到 SKILL.md" }.decodeToString()
        val fields = SkillFrontmatterParser.parse(md)
        val name = fields["name"].orEmpty()
        require(SkillInstaller.validateSkillContent(name, fields["description"].orEmpty(), md) == null &&
            name == name.trim() && !name.startsWith('.')) { "SKILL.md 的名称或描述不合法" }
        return name
    }
}

/** All listings and downloads are pinned to one commit, including repositories with moving branches. */
class HttpSkillGitHubClient(
    private val request: (String) -> ByteArray = ::downloadSkillHttp,
) : SkillGitHubClient {
    override fun snapshot(repo: SkillInstaller.GitHubRepoInfo): SkillRemoteSnapshot {
        val api = "https://api.github.com/repos/${encodeSegment(repo.owner)}/${encodeSegment(repo.repo)}"
        val commit = Json.parseToJsonElement(request("$api/commits/${encodeSegment(repo.branch)}").decodeToString())
            .jsonObject.getValue("sha").jsonPrimitive.content
        require(commit.matches(Regex("[0-9a-f]{40}"))) { "无效的 GitHub commit" }
        val result = linkedMapOf<String, String>()
        var directories = 0
        var totalBytes = 0L
        fun visit(path: String, depth: Int) {
            require(depth <= 24 && ++directories <= 256) { "技能目录过深或过多" }
            val encodedPath = path.split('/').joinToString("/") { encodeSegment(it) }
            val entries = Json.parseToJsonElement(request("$api/contents/$encodedPath?ref=$commit").decodeToString()).jsonArray
            require(entries.size < 1000) { "GitHub 目录达到列表上限，请使用更小的技能目录" }
            entries.forEach { element ->
                val entry = element.jsonObject
                val entryPath = entry.getValue("path").jsonPrimitive.content
                val relative = if (repo.path.isEmpty()) entryPath else entryPath.removePrefix("${repo.path}/")
                require(relative != SKILL_SOURCE_FILE && relative.split('/').all { it.isNotEmpty() && it != "." && it != ".." } &&
                    !relative.contains('\\') && (repo.path.isEmpty() || entryPath.startsWith("${repo.path}/"))) { "无效或保留的技能路径" }
                when (entry.getValue("type").jsonPrimitive.content) {
                    "dir" -> visit(entryPath, depth + 1)
                    "file" -> {
                        val size = entry.getValue("size").jsonPrimitive.long
                        totalBytes += size
                        require(size >= 0 && totalBytes <= 64L * 1024 * 1024) { "技能文件总量超过 64 MB" }
                        require(size <= 16L * 1024 * 1024) { "技能文件超过 16 MB：$relative" }
                        check(result.put(relative, entry.getValue("sha").jsonPrimitive.content) == null)
                        require(result.size <= 512) { "技能文件超过 512 个" }
                    }
                    else -> error("不支持的 GitHub 条目：$relative")
                }
            }
        }
        visit(repo.path, 0)
        require("SKILL.md" in result) { "目录中未找到 SKILL.md，请使用技能所在子目录的链接" }
        return SkillRemoteSnapshot(commit, result)
    }

    override fun download(repo: SkillInstaller.GitHubRepoInfo, snapshot: SkillRemoteSnapshot, path: String): ByteArray {
        require(path in snapshot.hashes)
        val fullPath = listOf(repo.path, path).filter { it.isNotEmpty() }.joinToString("/")
        return try {
            request("https://raw.githubusercontent.com/${encodeSegment(repo.owner)}/${encodeSegment(repo.repo)}/${snapshot.commit}/" +
                fullPath.split('/').joinToString("/") { encodeSegment(it) })
        } catch (rawFailure: IOException) {
            // Some networks reset raw.githubusercontent.com while api.github.com remains reachable.
            // Fetch the exact blob from the checked manifest, keeping the service's hash verification.
            val hash = snapshot.hashes.getValue(path)
            require(hash.matches(Regex("[0-9a-f]{40}"))) { "无效的 GitHub blob" }
            val blob = Json.parseToJsonElement(request(
                "https://api.github.com/repos/${encodeSegment(repo.owner)}/${encodeSegment(repo.repo)}/git/blobs/$hash"
            ).decodeToString()).jsonObject
            require(blob.getValue("encoding").jsonPrimitive.content == "base64") { "不支持的 GitHub blob 编码" }
            Base64.getMimeDecoder().decode(blob.getValue("content").jsonPrimitive.content).also {
                require(it.size <= 16 * 1024 * 1024) { "技能文件超过 16 MB" }
            }
        }
    }

}

private fun downloadSkillHttp(url: String): ByteArray {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 30_000
    connection.setRequestProperty("User-Agent", "RikkaHub-Skills")
    return try {
        if (connection.responseCode != 200) throw IOException("GitHub 请求失败（HTTP ${connection.responseCode}），请检查链接、网络或 API 限额")
        val limit = if (url.startsWith("https://api.github.com/") && "/git/blobs/" in url) 24 else 16
        connection.inputStream.use { readSkillDownload(it, limit * 1024 * 1024) }
    } finally { connection.disconnect() }
}

internal fun readSkillDownload(input: InputStream, limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val read = input.read(buffer)
        if (read == -1) break
        require(output.size().toLong() + read <= limit) { "技能文件超过下载大小限制" }
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
