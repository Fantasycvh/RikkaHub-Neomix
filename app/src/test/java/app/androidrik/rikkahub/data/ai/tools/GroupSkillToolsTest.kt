package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.ui.*
import app.androidrik.ai.provider.*
import app.androidrik.rikkahub.data.files.*
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.uuid.Uuid

class GroupSkillToolsTest {
    @get:Rule val temp = TemporaryFolder()
    private fun skill(): SkillMetadata {
        val dir = temp.newFolder()
        dir.resolve("SKILL.md").writeText("---\nname: public\ndescription: Public guidance\n---\nPUBLIC_SKILL")
        dir.resolve("reference.txt").writeText("PUBLIC_REFERENCE")
        dir.resolve(".rikka-source.json").writeText("PRIVATE_RECEIPT")
        return SkillMetadata("public", "Public guidance", skillDir = dir)
    }

    @Test fun packageFingerprintCoversReferencesAndReadUsesTheSameImmutableSnapshot() {
        val skill = skill(); val old = skill.groupPackage()
        skill.skillDir.resolve("reference.txt").writeText("CHANGED_REFERENCE")
        assertEquals("PUBLIC_REFERENCE", old.read("reference.txt"))
        assertEquals("PUBLIC_SKILL", old.read(null).trim())
        assertNotEquals(old.grant, skill.groupPackage().grant)
        listOf("../outside", "/etc/passwd", "C:\\private", ".rikka-source.json").forEach {
            assertThrows(IllegalArgumentException::class.java) { old.read(it) }
        }
    }

    @Test fun oversizedPackagesAndBinaryReadsFailClosed() {
        val skill = skill()
        skill.skillDir.resolve("large").writeBytes(ByteArray(256 * 1024 + 1))
        assertThrows(IllegalArgumentException::class.java) { skill.groupPackage() }
        skill.skillDir.resolve("large").delete()
        skill.skillDir.resolve("binary").writeBytes(byteArrayOf(0xc3.toByte(), 0x28))
        assertThrows(java.nio.charset.CharacterCodingException::class.java) { skill.groupPackage().read("binary") }
    }

    @Test fun scopedReaderDoesNotInheritSkillsOrGrantToolsAndRevocationWinsAfterIo() = runBlocking {
        val skill = skill(); val snapshot = skill.groupPackage(); val grant = snapshot.grant
        val a = GroupChatMember(Uuid.random(), "A", skillGrants = setOf(grant)); val b = GroupChatMember(Uuid.random(), "B")
        val group = GroupChatConfig(listOf(a, b), skillGrants = setOf(grant))
        var c = Conversation.ofId(Uuid.random(), a.assistantId).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))
        val ctx = GroupChatContext(a, listOf(a, b), conversationId = c.id, skillGrants = setOf(grant))
        val access = GroupToolAccess(current = { c }, writeMemory = { error("No memory access") })
        val input = buildJsonObject { put("name", "public") }
        assertTrue(createGroupSkillTools(ctx.copy(skillGrants = emptySet()), access) { snapshot }.isEmpty())
        val tool = createGroupSkillTools(ctx, access) { skill.groupPackage() }.single()
        assertEquals("group_use_skill", tool.name); assertFalse(tool.needsApproval(input)); assertFalse(tool.concurrentSafe)
        assertTrue(tool.execute(input).toString().contains("PUBLIC_SKILL"))
        assertEquals(setOf("group_use_skill"), createGroupToolSegments(Settings(), ctx, access, skillReader = { snapshot }).flatMap { it.tools }.map { it.name }.toSet())
        val revoking = createGroupSkillTools(ctx, access) {
            c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group.copy(skillGrants = emptySet())))
            snapshot
        }.single()
        try { revoking.execute(input); fail("Revocation during IO must block the result") } catch (_: IllegalArgumentException) { }
        c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group))
        skill.skillFile.appendText("\nUpdated")
        try { tool.execute(input); fail("Changed content must require reauthorization") } catch (_: IllegalArgumentException) { }
        c = c.copy(id = Uuid.random())
        try { tool.execute(input); fail("Foreign group must fail") } catch (_: IllegalArgumentException) { }
    }

    @Test fun queuedGrantsCannotExpandAndImportedConversationDropsPermissionsAndInlineInstructions() {
        val grant = skill().groupPackage().grant
        val model = Model(modelId = "fixture", abilities = listOf(ModelAbility.TOOL))
        val a = Assistant(name = "A", chatModelId = model.id, enabledSkills = setOf("private")); val b = a.copy(id = Uuid.random())
        val settings = Settings(assistants = listOf(a, b), providers = listOf(ProviderSetting.OpenAI(models = listOf(model))), chatModelId = model.id)
        val group = GroupChatConfig(listOf(GroupChatMember(a.id, "A", skillGrants = setOf(grant)), GroupChatMember(b.id, "B")), skillGrants = setOf(grant))
        val snapshot = group.copy(skillGrants = emptySet()).captureParameters(settings, a.id)
        assertTrue(group.resolveMember(settings, a.id, snapshot).assistant.groupChatContext!!.skillGrants.isEmpty())
        val granted = group.resolveMember(settings, a.id).assistant
        assertTrue(granted.enabledSkills.isEmpty()); assertEquals(setOf(grant), granted.groupChatContext!!.skillGrants)
        val c = Conversation.ofId(Uuid.random(), a.id).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))
        val imported = c.remapForImport(b.id)
        assertTrue(imported.groupChat!!.skillGrants.isEmpty()); assertTrue(imported.groupChat!!.members.all { it.skillGrants.isEmpty() })
        val message = UIMessage.user("ordinary question").copy(annotations = listOf(UIMessageAnnotation.InvokedSkill("private", "PRIVATE_CANARY")))
        assertFalse(granted.groupChatContext!!.project(listOf(message)).toString().contains("PRIVATE_CANARY"))
    }
}
