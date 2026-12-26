package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.transformers.buildSshWorkspacePrompt
import app.androidrik.rikkahub.data.ai.transformers.invokedSkillsForTurn
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.files.SkillMetadata
import app.androidrik.rikkahub.data.files.mergeWithBuiltinSkills
import app.androidrik.workspace.WorkspaceLayout
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

class SshSkillToolsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun skill(name: String, builtin: Boolean = false): SkillMetadata {
        val dir = temp.newFolder()
        dir.resolve("SKILL.md").writeText("---\nname: $name\ndescription: Test\n---\nRead [notes](notes.md)")
        dir.resolve("notes.md").writeText("reference")
        return SkillMetadata(name, "Test", skillDir = dir, builtin = builtin)
    }

    private fun request(name: String, vararg paths: String) = buildJsonObject {
        put("name", name)
        putJsonArray("paths") { paths.forEach { add(it) } }
    }

    @Test
    fun sshPromptUsesAppToolsAndDoesNotSuggestMounts() {
        val ssh = WorkspaceEntity("id", "remote", "root", createdAt = 0, updatedAt = 0, type = "SSH")
        val layout = WorkspaceLayout("/home/demo/work", emptyList())
        val prompt = buildSshWorkspacePrompt(ssh, layout, buildWorkspacePathMasker(ssh, layout), "/bin/sh", null, null)
        assertTrue(prompt.contains("~/work"))
        assertTrue(prompt.contains("use_skill"))
        assertTrue(prompt.contains("save_skill"))
        assertTrue(prompt.contains("install_skill"))
        assertTrue(prompt.contains("workspace_present_file"))
        assertFalse(prompt.contains("/skills"))
        assertFalse(prompt.contains("/builtin_skills"))
        assertFalse(prompt.contains(STAGE_SKILL_TOOL))
    }

    @Test
    fun temporarySkillsMatchTheCurrentTurnAndInstalledBodyOnly() {
        val local = skill("local")
        val builtin = skill("shipped", builtin = true)
        val installed = mergeWithBuiltinSkills(listOf(local), listOf(skill("local", builtin = true), builtin))
        val choice = UIMessageAnnotation.InvokedSkill("shipped", "Read [notes](notes.md)")
        val user = UIMessage.user("run").copy(annotations = listOf(choice))
        val reminder = UIMessage.user("memory").copy(isSynthetic = true)
        fun available(vararg messages: UIMessage) =
            availableSshSkills(installed, setOf("local"), messages.toList().invokedSkillsForTurn())
        assertEquals(listOf(local, builtin), available(user, reminder))
        assertEquals(listOf(local), available(user, UIMessage.user("next")))
        val scheduled = reminder.copy(annotations = listOf(UIMessageAnnotation.ScheduledTrigger("run")))
        assertEquals(listOf(local), available(user, scheduled))
        assertEquals(listOf(local, builtin), available(scheduled.copy(annotations = scheduled.annotations + choice)))
        builtin.skillFile.appendText("changed")
        assertEquals(listOf(local), available(user))
    }

    @Test
    fun readsStayLocalAndOnlyRequestedDependenciesAreCopied() = runBlocking {
        val builtin = skill("A&B", builtin = true)
        val bytes = byteArrayOf(0, -1, 42)
        builtin.skillDir.resolve("assets").mkdir()
        builtin.skillDir.resolve("assets/a b.bin").writeBytes(bytes)
        var copied = emptyMap<String, ByteArray>()
        val stage = createStageSkillTool(listOf(builtin)) { copied = it; "~/work/copy" }
        assertTrue(stage.systemPrompt(Model(), emptyList()).contains(STAGE_SKILL_TOOL))
        val read = createSkillTools(listOf(builtin)).single()
        val notes = read.execute(buildJsonObject { put("name", "A&B"); put("path", "notes.md") })
        assertEquals("reference", (notes.single() as UIMessagePart.Text).text)
        assertTrue(copied.isEmpty())
        val args = request("A&amp;B", "./assets/a b.bin", "notes.md")
        assertTrue(stage.needsApproval(args))
        val result = stage.execute(args).single() as UIMessagePart.Text
        assertTrue(result.text.contains("~/work/copy"))
        assertEquals(setOf("assets/a b.bin", "notes.md"), copied.keys)
        assertArrayEquals(bytes, copied.getValue("assets/a b.bin"))
    }

    @Test
    fun invalidOrOversizedRequestsNeverStartAnUpload() = runBlocking {
        val local = skill("test")
        local.skillDir.resolve(".rikka-source.json").writeText("private")
        RandomAccessFile(local.skillDir.resolve("large"), "rw").use { it.setLength(8L * 1024 * 1024) }
        val stage = createStageSkillTool(listOf(local)) { error("Unexpected transfer") }
        val invalid = listOf(
            request("disabled", "notes.md"), request("test"), request("test", "notes.md", "../notes.md"),
            request("test", "/notes.md"), request("test", "dir\\notes.md"), request("test", ".rikka-source.json"),
            request("test", *Array(33) { "notes.md" }), request("test", "notes.md", "large"),
        )
        invalid.forEach { args ->
            assertTrue(args.toString(), runCatching { stage.execute(args) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
