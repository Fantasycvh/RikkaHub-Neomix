package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupToolsTest {
    private val a = GroupChatMember(Uuid.random(), "A", allowedTools = GroupToolCapability.entries.toSet())
    private val b = GroupChatMember(Uuid.random(), "B")
    private val bank = GroupMemoryBank(enabled = true).change(null, "public project", null, emptyList(), null, "用户", 1)
    private var conversation = Conversation.ofId(Uuid.random(), a.assistantId).copy(memoryDisabled = false,
        upstreamConfig = UpstreamConversationConfig(groupChat = GroupChatConfig(listOf(a, b), memory = bank,
            allowedTools = GroupToolCapability.entries.toSet())))
    private val context get() = GroupChatContext(a, listOf(a, b), conversationId = conversation.id,
        publicMemory = bank, allowedTools = conversation.groupChat!!.toolsFor(a.assistantId))
    private var writes = 0
    private val access = GroupToolAccess(current = { conversation }, writeMemory = { change ->
        writes++
        val group = conversation.groupChat!!
        val updated = group.memory.change(change.id, change.content, change.expectedRevision, emptyList(), a.assistantId, "A", 2)
        conversation = conversation.copy(upstreamConfig = conversation.upstreamConfig!!.copy(groupChat = group.copy(memory = updated)))
        if (change.content == null) null else updated.entries.last()
    })
    private fun input(value: String) = JsonInstant.parseToJsonElement(value)

    @Test fun readAndSearchCannotSelectPrivateOrOtherGroupStores() = runBlocking {
        val tool = createGroupMemoryTool(context, access)
        val read = tool.execute(input("""{"action":"read","id":"${bank.entries.single().id}","store_id":"global"}"""))
        assertTrue(read.toString().contains("public project"))
        val otherId = Uuid.random()
        val missing = tool.execute(input("""{"action":"read","id":"$otherId","conversation_id":"$otherId"}"""))
        assertTrue(missing.toString().contains("null"))
        assertEquals(0, writes)
        assertFalse(tool.needsApproval(input("""{"action":"search","query":"project"}""")))
    }

    @Test fun writesRequireExplicitCapabilityAndApprovalWhileReadsDoNot() = runBlocking {
        val readOnly = createGroupMemoryTool(context.copy(allowedTools = emptySet()), access)
        val mutation = input("""{"action":"create","content":"public","source_message_ids":["${Uuid.random()}"]}""")
        assertFalse(readOnly.needsApproval(mutation))
        try { readOnly.execute(mutation); fail("Write should be rejected") } catch (_: IllegalArgumentException) { }
        val writable = createGroupMemoryTool(context, access)
        assertTrue(writable.needsApproval(mutation))
        try { writable.execute(input("""{"action":"create","content":"missing evidence"}""")); fail("Evidence required") }
        catch (_: IllegalArgumentException) { }
        assertEquals(0, writes)
    }

    @Test fun disablingMemoryAndRemovingTheActorRevokeAlreadyAssembledTools() = runBlocking {
        val tool = createGroupMemoryTool(context, access)
        val read = input("""{"action":"list"}""")
        conversation = conversation.copy(memoryDisabled = true)
        try { tool.execute(read); fail("Disabled conversation must block reads") } catch (_: IllegalArgumentException) { }
        conversation = conversation.copy(memoryDisabled = false, upstreamConfig = conversation.upstreamConfig!!.copy(
            groupChat = conversation.groupChat!!.withMembers(listOf(b, GroupChatMember(Uuid.random(), "C")))))
        try { tool.execute(read); fail("Removed actor must be blocked") } catch (_: IllegalArgumentException) { }
    }

    @Test fun foreignConversationBindingAndLivePermissionRevocationAreCheckedAtExecution() = runBlocking {
        var calls = 0
        val tool = Tool(name = "get_time_info", description = "fixture", concurrentSafe = true,
            execute = { calls++; listOf(UIMessagePart.Text("clock")) }).forGroupScope(context, access, GroupToolCapability.TIME)
        assertFalse(tool.concurrentSafe)
        tool.execute(input("{}")); assertEquals(1, calls)
        conversation = conversation.copy(upstreamConfig = conversation.upstreamConfig!!.copy(groupChat = conversation.groupChat!!.copy(allowedTools = emptySet())))
        try { tool.execute(input("{}")); fail("Revocation must win") } catch (_: IllegalArgumentException) { }
        assertEquals(1, calls)
        conversation = conversation.copy(id = Uuid.random())
        try { tool.execute(input("{}")); fail("Other group must be rejected") } catch (_: IllegalArgumentException) { }
    }

    @Test fun groupAssemblyUsesOnlyTheDedicatedSourcesAndDoesNotInheritPrivateCapabilities() {
        val segments = createGroupToolSegments(Settings(), context, access)
        assertTrue(segments.all { it.source in setOf(ToolSource.Memory, ToolSource.Local, ToolSource.Search) })
        val names = segments.flatMap { it.tools }.map { it.name }.toSet()
        assertTrue("group_memory" in names); assertTrue("get_time_info" in names)
        assertTrue(names.none { it in setOf("memory_tool", "file_memory", "task_manage", "workspace_shell", "read_conversation", "phone_use", "install_skill") })
        val none = createGroupToolSegments(Settings(), context.copy(publicMemory = GroupMemoryBank(), allowedTools = emptySet()), access)
        assertTrue(none.isEmpty())
    }

    @Test fun streamedArgumentsCannotChangeThePersistedEvidenceAndImportedBindingsAreRejected() {
        val source = GroupMemorySource(Uuid.random(), speakerName = "用户", quote = "red", fingerprint = "source-version")
        val ctx = context.copy(publicSources = listOf(source))
        val partial = UIMessagePart.Tool(toolCallId = "call", toolName = "group_memory", input = "{")
        val stamped = stampGroupToolEvidence(partial, ctx)
        val completed = stampGroupToolEvidence(stamped.copy(input = "{}"), ctx.copy(publicSources = emptyList()))
        val stored = JsonInstant.decodeFromString<UIMessagePart.Tool>(JsonInstant.encodeToString(completed))
        assertEquals(listOf(source), restoreGroupToolEvidence(stored, ctx))
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(stored, ctx.copy(conversationId = Uuid.random())) }
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(stored, ctx.copy(speaker = b)) }
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(partial, ctx) }
    }
}
