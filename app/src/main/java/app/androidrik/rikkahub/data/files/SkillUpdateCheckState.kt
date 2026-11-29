package app.androidrik.rikkahub.data.files

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SkillUpdateCheckSettings(
    val enabled: Boolean = false,
    val unmeteredOnly: Boolean = true,
    val notifications: Boolean = true,
)

internal fun skillContentIdentity(hashes: Map<String, String>): String =
    skillBlobHash(hashes.toSortedMap().entries.joinToString("\n") { "${it.key}\u0000${it.value}" }.toByteArray())

internal fun SkillSource.checkIdentity(): String = url + ":" + skillContentIdentity(hashes)

@Serializable
data class SkillUpdateCheckRecord(
    val sourceIdentity: String,
    val checkedAt: Long,
    val available: Boolean,
    val remoteIdentity: String = "",
    val error: String? = null,
) {
    fun matches(skill: SkillMetadata): Boolean = !skill.builtin && skill.source?.checkIdentity() == sourceIdentity
}

@Serializable
data class SkillUpdateCheckState(
    val records: Map<String, SkillUpdateCheckRecord> = emptyMap(),
    val lastBackgroundCheckAt: Long = 0,
    val notifiedFingerprint: String? = null,
) {
    fun validRecords(skills: List<SkillMetadata>): Map<String, SkillUpdateCheckRecord> = records.filter { (name, record) ->
        skills.any { it.name == name && record.matches(it) }
    }
}

internal fun checkedSkillRecord(plan: SkillUpdatePlan, now: Long) = SkillUpdateCheckRecord(
    sourceIdentity = plan.source.checkIdentity(), checkedAt = now, available = plan.changes.any,
    remoteIdentity = skillContentIdentity(plan.remote.hashes),
)

/** A failed check retains an older result only while its installation and source still match. */
internal fun failedSkillRecord(source: SkillSource, previous: SkillUpdateCheckRecord?, now: Long, error: String) =
    (previous?.takeIf { it.sourceIdentity == source.checkIdentity() }
        ?: SkillUpdateCheckRecord(source.checkIdentity(), now, false)).copy(checkedAt = now, error = error)

internal fun skillUpdateNoticeFingerprint(records: Map<String, SkillUpdateCheckRecord>): String? =
    records.filterValues { it.available }.takeIf { it.isNotEmpty() }?.let { available ->
        skillBlobHash(available.toSortedMap().entries.joinToString("\n") {
            "${it.key}\u0000${it.value.sourceIdentity}\u0000${it.value.remoteIdentity}"
        }.toByteArray())
    }

internal class SkillUpdateCheckCache(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    fun read(): SkillUpdateCheckState = runCatching {
        require(file.length() <= 2 * 1024 * 1024)
        json.decodeFromString<SkillUpdateCheckState>(file.readText())
    }.getOrDefault(SkillUpdateCheckState())

    fun write(state: SkillUpdateCheckState) {
        check(writeFileAtomically(file, json.encodeToString(state))) { "保存技能检查状态失败" }
    }
}
