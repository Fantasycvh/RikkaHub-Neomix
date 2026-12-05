package app.androidrik.rikkahub.data.files

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SkillDirectoryScanTest {
    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("skill-scan").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun dir(name: String, skillMd: String? = null): File {
        val dir = root.resolve(name).apply { mkdirs() }
        if (skillMd != null) dir.resolve("SKILL.md").writeText(skillMd)
        return dir
    }

    private fun skill(name: String, description: String = "desc") =
        "---\nname: $name\ndescription: $description\n---\n\nbody"

    @Test
    fun `lists only unusable dirs with reasons`() {
        dir("valid", skill("valid-skill"))
        dir("empty")
        dir("no-name", "---\ndescription: d\n---\n")
        dir("no-desc", "---\nname: n\n---\n")

        assertEquals(
            listOf(
                InvalidSkillDir("empty", InvalidSkillReason.MissingSkillMd),
                InvalidSkillDir("no-desc", InvalidSkillReason.MissingDescription),
                InvalidSkillDir("no-name", InvalidSkillReason.MissingName),
            ),
            listInvalidSkillDirsIn(root),
        )
    }

    @Test
    fun `ignores hidden dirs and loose files`() {
        // 原子写入残留：以点开头的目录是 staging/backup，不该出现在清理入口里
        dir(".valid.staging.0.tmp", skill("valid"))
        root.resolve("README.md").writeText("not a dir")

        assertTrue(listInvalidSkillDirsIn(root).isEmpty())
    }

    @Test
    fun `parse valid skill keeps fork metadata`() {
        val dir = dir(
            "folder-name",
            "---\nname: frontmatter-name\ndescription: d\ncategory: research\n---\nbody",
        )

        val skill = parseSkillDir(dir).getOrNull()

        assertNotNull(skill)
        // 目录名与 frontmatter name 不一致仍是有效技能（删除/详情按技能实际目录走）
        assertEquals("frontmatter-name", skill!!.name)
        assertEquals("research", skill.category)
        assertEquals(dir, skill.skillDir)
        assertNull(skill.source)
    }

    @Test
    fun `missing skill md reports reason`() {
        val error = parseSkillDir(dir("empty")).exceptionOrNull() as? InvalidSkillException

        assertEquals(InvalidSkillReason.MissingSkillMd, error?.reason)
    }

    @Test
    fun `skill md that is not a file reports missing`() {
        val dir = root.resolve("weird").apply { mkdirs() }
        dir.resolve("SKILL.md").mkdirs()

        val error = parseSkillDir(dir).exceptionOrNull() as? InvalidSkillException

        assertEquals(InvalidSkillReason.MissingSkillMd, error?.reason)
    }

    // ---- 按实际目录删除（目录名 ≠ frontmatter name 时也能删）----

    @Test
    fun `delete uses actual dir when dir name differs from frontmatter name`() {
        val dir = dir("folder-name", skill("frontmatter-name"))
        val metadata = parseSkillDir(dir).getOrThrow()

        assertTrue(deleteSkillDir(root, metadata))

        assertFalse(dir.exists())
    }

    @Test
    fun `delete refuses builtin skills`() {
        val dir = dir("builtin", skill("builtin"))
        val metadata = parseSkillDir(dir).getOrThrow().copy(builtin = true)

        assertFalse(deleteSkillDir(root, metadata))
        assertTrue(dir.exists())
    }

    @Test
    fun `delete refuses a dir that no longer exists`() {
        val dir = dir("gone", skill("gone"))
        val metadata = parseSkillDir(dir).getOrThrow()
        assertTrue(dir.deleteRecursively())

        assertFalse(deleteSkillDir(root, metadata))
    }
}
