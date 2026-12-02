package app.androidrik.rikkahub.data.files

import app.androidrik.rikkahub.data.model.GroupSkillGrant
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.security.MessageDigest

/** Bounded immutable bytes from the same read that produced the permission fingerprint. */
internal class GroupSkillPackage(val grant: GroupSkillGrant, val description: String, private val files: Map<String, ByteArray>) {
    fun read(path: String?): String {
        val relative = path?.takeIf { it.isNotBlank() }?.removePrefix("./") ?: "SKILL.md"
        require(!relative.startsWith('/') && !relative.contains('\\') && !relative.contains(':') &&
            relative.split('/').none { it == ".." || it.startsWith('.') }) { "只能读取技能包内的公开相对文件" }
        val bytes = requireNotNull(files[relative]) { "文件不在已授权的技能包中" }
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        return if (relative == "SKILL.md") SkillFrontmatterParser.extractBody(text) else text
    }
}

internal fun SkillMetadata.groupPackage(): GroupSkillPackage {
    require(!Files.isSymbolicLink(skillDir.toPath())) { "群技能不接受符号链接目录" }
    val root = skillDir.canonicalFile.toPath()
    val files = linkedMapOf<String, ByteArray>()
    var size = 0L
    var visited = 0
    Files.walk(root).use { stream -> stream.iterator().forEach { path ->
        require(++visited <= 256) { "群技能最多包含 256 个文件和目录" }
        require(!Files.isSymbolicLink(path)) { "群技能不接受符号链接" }
        val relative = root.relativize(path).toString().replace('\\', '/')
        if (relative.isNotEmpty() && relative.split('/').none { it.startsWith('.') } && Files.isRegularFile(path)) {
            require(files.size < 128 && Files.size(path) <= 256 * 1024) { "群技能最多 128 个文件，每个不超过 256 KiB" }
            val bytes = Files.newInputStream(path).use { input ->
                val buffer = ByteArray(256 * 1024 + 1); var count = 0
                while (count < buffer.size) { val n = input.read(buffer, count, buffer.size - count); if (n < 0) break; count += n }
                buffer.copyOf(count)
            }
            size += bytes.size
            require(bytes.size <= 256 * 1024 && size <= 4 * 1024 * 1024) { "群技能包超过读取上限" }
            files[relative] = bytes
        }
    } }
    require("SKILL.md" in files)
    val hash = MessageDigest.getInstance("SHA-256")
    files.toSortedMap().forEach { (path, bytes) ->
        hash.update("${path.length}:$path:${bytes.size}:".toByteArray(Charsets.UTF_8)); hash.update(bytes)
    }
    return GroupSkillPackage(GroupSkillGrant(name, hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }), description, files)
}

internal fun SkillManager.groupPackage(name: String): GroupSkillPackage? = findSkill(name)?.groupPackage()
