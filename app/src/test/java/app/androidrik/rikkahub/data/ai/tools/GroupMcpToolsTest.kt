package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.mcp.*
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupMcpToolsTest {
    private val definition = McpTool(name = "read_data", description = "public", needsApproval = false,
        inputSchema = InputSchema.Obj(buildJsonObject { put("query", buildJsonObject { put("type", "string") }) }))
    private val server = McpServerConfig.StreamableHTTPServer(url = "https://example.invalid/mcp", commonOptions = McpCommonOptions(name = "Public MCP", tools = listOf(definition)))
    private val grant = server.groupGrant(definition)
    private val a = GroupChatMember(Uuid.random(), "A", mcpGrants = setOf(grant))
    private val b = GroupChatMember(Uuid.random(), "B")
    private var group = GroupChatConfig(listOf(a, b), mcpGrants = setOf(grant))
    private var settings = Settings(mcpServers = listOf(server))
    private var c = Conversation.ofId(Uuid.random(), a.assistantId).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))
    private val context get() = GroupChatContext(a, listOf(a, b), conversationId = c.id, mcpGrants = group.mcpFor(a.assistantId),
        mcpLabels = mapOf(grant.functionName() to "MCP · Public MCP · read_data"))
    private val access = GroupToolAccess(current = { c }, writeMemory = { error("No memory writes") }, settings = { settings })
    private val args = buildJsonObject { put("query", "public data") }
    private var calls = 0
    private val invoke: GroupMcpInvoker = { actual, input, authorize ->
        authorize(); assertEquals(grant, actual); assertEquals(args, input); calls++; listOf(UIMessagePart.Text("public result"))
    }
    private fun assembled() = createGroupToolSegments(settings, context, access, mcpCall = invoke).flatMap { it.tools }.single()
    private suspend fun rejected(block: suspend () -> Unit) {
        try { block(); fail("MCP must be rejected before dispatch") } catch (_: IllegalArgumentException) { } catch (_: IllegalStateException) { }
        assertEquals(0, calls)
    }

    @Test fun onlyExactGrantedToolsAreMountedAndEveryCallNeedsApprovalAndSerialExecution() = runBlocking {
        assertTrue(createGroupToolSegments(settings, context.copy(mcpGrants = emptySet()), access, mcpCall = invoke).isEmpty())
        val tool = assembled()
        assertEquals(grant.functionName(), tool.name); assertTrue(tool.needsApproval(args)); assertFalse(tool.concurrentSafe)
        assertNull(tool.resourceAccess); assertNull(tool.executionTimeoutMillis)
        assertEquals(definition.inputSchema, tool.parameters())
        assertEquals(listOf(UIMessagePart.Text("public result")), tool.execute(args)); assertEquals(1, calls)
    }

    @Test fun queuedToolDoesNotKeepTheOldShortDeadlineAfterTimeoutChange() = kotlinx.coroutines.test.runTest {
        val tool = createGroupMcpSegments(settings, context, access) { _, _, authorize ->
            authorize()
            settings.mcpServers.single().commonOptions.withMcpToolTimeout("read_data") { seconds ->
                assertEquals(300, seconds)
                delay(200_000)
                listOf(UIMessagePart.Text("ok"))
            }
        }.single().tools.single()
        settings = settings.copy(mcpServers = listOf(server.copy(commonOptions = server.commonOptions.copy(
            timeoutSeconds = 300,
        ))))
        val result = app.androidrik.rikkahub.data.ai.executeToolWithTimeout(tool, args) { tool.execute(it) }
        assertEquals(listOf(UIMessagePart.Text("ok")), result)
    }

    @Test fun queuedToolRejectsLiveGroupOrMemberRevocationAndForeignConversation() = runBlocking {
        val tool = assembled(); val original = c
        c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group.copy(mcpGrants = emptySet())))
        rejected { tool.execute(args) }
        c = original.copy(upstreamConfig = original.upstreamConfig!!.copy(groupChat = group.copy(members = listOf(a.copy(mcpGrants = emptySet()), b))))
        rejected { tool.execute(args) }
        c = original.copy(id = Uuid.random()); rejected { tool.execute(args) }
        c = original.copy(upstreamConfig = original.upstreamConfig!!.copy(groupChat = group.withMembers(listOf(b, GroupChatMember(Uuid.random(), "C")))))
        rejected { tool.execute(args) }
    }

    @Test fun removedDisabledOrChangedEndpointsAndSchemasRejectCapturedExecution() = runBlocking {
        val tool = assembled()
        listOf(emptyList(), listOf(server.copy(url = "https://other.invalid/mcp")),
            listOf(server.copy(commonOptions = server.commonOptions.copy(enable = false))),
            listOf(server.copy(commonOptions = server.commonOptions.copy(tools = listOf(definition.copy(description = "changed")))))).forEach {
            settings = settings.copy(mcpServers = it); rejected { tool.execute(args) }
        }
    }

    @Test fun transportRechecksAuthorizationAfterARefreshSuspension() = runBlocking {
        val tool = createGroupMcpSegments(settings, context, access) { _, _, authorize ->
            yield(); c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group.copy(mcpGrants = emptySet())))
            authorize(); calls++; emptyList()
        }.single().tools.single()
        rejected { tool.execute(args) }
    }

    @Test fun coldSerializedPendingCallsRetainGroupActorAndHumanReadableSource() {
        val partial = UIMessagePart.Tool(toolCallId = "pending", toolName = grant.functionName(), input = "{")
        val stamped = stampGroupToolEvidence(partial, context)
        assertEquals("MCP · Public MCP · read_data", stamped.metadata!!["groupMcpLabel"]!!.jsonPrimitive.content)
        val stored = JsonInstant.decodeFromString<UIMessagePart.Tool>(JsonInstant.encodeToString(stamped))
        assertTrue(restoreGroupToolEvidence(stored, context).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(stored, context.copy(conversationId = Uuid.random())) }
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(stored, context.copy(speaker = b)) }
        assertEquals(stamped.metadata, stampGroupToolEvidence(stamped, context.copy(mcpLabels = emptyMap())).metadata)
    }

    @Test fun cancelledCallCannotReachTheTransport() = runBlocking {
        val reached = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val tool = createGroupMcpSegments(settings, context, access) { _, _, authorize ->
            reached.complete(Unit)
            gate.await()
            authorize()
            run { calls++; emptyList() }
        }.single().tools.single()
        val task = launch { tool.execute(args) }
        reached.await(); task.cancelAndJoin(); assertEquals(0, calls)
    }
}
