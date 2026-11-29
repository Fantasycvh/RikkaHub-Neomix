package app.androidrik.rikkahub.data.files

import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.utils.JsonInstant
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkillUpdateCheckStateTest {
    @get:Rule val temporary = TemporaryFolder()
    private val source = SkillSource(SkillInstaller.GitHubRepoInfo("o", "r", "main", "skills/demo"),
        "a".repeat(40), mapOf("SKILL.md" to "old"))
    private fun skill(source: SkillSource? = this.source) = SkillMetadata("demo", "description", skillDir = File("demo"), source = source)
    private fun record(remote: String = "new") = SkillUpdateCheckRecord(source.checkIdentity(), 100, true, remote)

    @Test fun `automatic checks default off and settings survive backup JSON`() {
        assertFalse(SkillUpdateCheckSettings().enabled)
        assertTrue(SkillUpdateCheckSettings().unmeteredOnly)
        assertFalse(Json.decodeFromString<SkillUpdateCheckSettings>("{}").enabled)
        val settings = Settings(skillUpdateChecks = SkillUpdateCheckSettings(true, false, false))
        assertEquals(settings.skillUpdateChecks, JsonInstant.decodeFromString<Settings>(JsonInstant.encodeToString(settings)).skillUpdateChecks)
    }

    @Test fun `cache retains timestamps update records and notification deduplication across restart`() {
        val file = temporary.newFile("checks.json")
        val state = SkillUpdateCheckState(mapOf("demo" to record()), 200, "notified")
        SkillUpdateCheckCache(file).write(state)
        assertEquals(state, SkillUpdateCheckCache(file).read())
    }

    @Test fun `corrupt or missing cache does not block skills`() {
        assertEquals(SkillUpdateCheckState(), SkillUpdateCheckCache(File(temporary.root, "missing")).read())
        val file = temporary.newFile().apply { writeText("partial json") }
        assertEquals(SkillUpdateCheckState(), SkillUpdateCheckCache(file).read())
    }

    @Test fun `updated removed rebound and builtin skills do not inherit a cached badge`() {
        val state = SkillUpdateCheckState(mapOf("demo" to record()))
        assertEquals(1, state.validRecords(listOf(skill())).size)
        assertTrue(state.validRecords(emptyList()).isEmpty())
        assertTrue(state.validRecords(listOf(skill(null))).isEmpty())
        assertTrue(state.validRecords(listOf(skill().copy(builtin = true))).isEmpty())
        assertTrue(state.validRecords(listOf(skill(source.copy(hashes = mapOf("SKILL.md" to "new"))))).isEmpty())
        assertTrue(state.validRecords(listOf(skill(source.copy(repo = source.repo.copy(branch = "other"))))).isEmpty())
    }

    @Test fun `unrelated commit changes and check time do not generate another notification`() {
        val before = record()
        val anotherCommit = source.copy(commit = "b".repeat(40))
        assertEquals(source.checkIdentity(), anotherCommit.checkIdentity())
        assertEquals(skillUpdateNoticeFingerprint(mapOf("demo" to before)),
            skillUpdateNoticeFingerprint(mapOf("demo" to before.copy(checkedAt = 999))))
        assertNotEquals(skillUpdateNoticeFingerprint(mapOf("demo" to before)),
            skillUpdateNoticeFingerprint(mapOf("demo" to record("newer"))))
        assertNull(skillUpdateNoticeFingerprint(mapOf("demo" to before.copy(available = false))))
    }

    @Test fun `a transient failure preserves prior update evidence only for the same installation`() {
        val failed = failedSkillRecord(source, record(), 200, "offline")
        assertTrue(failed.available)
        assertEquals("offline", failed.error)
        assertFalse(failedSkillRecord(source.copy(hashes = mapOf("SKILL.md" to "changed")), record(), 200, "offline").available)
    }

    @Test fun `fingerprints are independent of skill enumeration and hash map insertion order`() {
        assertEquals(skillContentIdentity(mapOf("a" to "1", "b" to "2")), skillContentIdentity(mapOf("b" to "2", "a" to "1")))
        assertEquals(skillUpdateNoticeFingerprint(mapOf("demo" to record(), "other" to record())),
            skillUpdateNoticeFingerprint(mapOf("other" to record(), "demo" to record())))
    }
}
