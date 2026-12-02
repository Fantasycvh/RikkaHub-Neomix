package app.androidrik.rikkahub.data.model

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.rikkahub.data.ai.mcp.*
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.ConversationSerializer
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class GroupMcpTest {
    private val tool = McpTool(name = "工具 / read", description = "Read public data",
        inputSchema = InputSchema.Obj(buildJsonObject { put("query", buildJsonObject { put("type", "string"); put("description", "a query") }) }))
    private val server = McpServerConfig.StreamableHTTPServer(url = "https://example.invalid/mcp",
        commonOptions = McpCommonOptions(name = "服务器", tools = listOf(tool)))
    private val grant = server.groupGrant(tool)
    private val model = Model(modelId = "fixture", abilities = listOf(ModelAbility.TOOL))
    private val a = Assistant(name = "A", chatModelId = model.id, mcpServers = setOf(server.id))
    private val b = Assistant(name = "B", chatModelId = model.id)
    private val settings = Settings(assistants = listOf(a, b), assistantId = b.id, chatModelId = model.id,
        providers = listOf(ProviderSetting.OpenAI(models = listOf(model))), mcpServers = listOf(server))
    private val group = GroupChatConfig(listOf(GroupChatMember(a.id, "A", mcpGrants = setOf(grant)), GroupChatMember(b.id, "B")), mcpGrants = setOf(grant))

    @Test fun exactDefinitionAndEndpointHaveStableCanonicalIdentityWithoutCredentials() {
        val schema = InputSchema.Obj(buildJsonObject { put("query", buildJsonObject { put("description", "a query"); put("type", "string") }) })
        assertEquals(grant, server.groupGrant(tool.copy(inputSchema = schema, needsApproval = true, enable = false)))
        val rotated = server.copy(commonOptions = server.commonOptions.copy(name = "Renamed", headers = listOf("Authorization" to "never-persist-secret")))
        assertEquals(grant, rotated.groupGrant(tool))
        assertFalse(JsonInstant.encodeToString(grant).contains("never-persist-secret"))
        listOf(server.copy(url = "https://other.invalid/mcp").groupGrant(tool), server.groupGrant(tool.copy(description = "Write data")),
            server.groupGrant(tool.copy(inputSchema = InputSchema.Obj(buildJsonObject { }))),
            McpServerConfig.SseTransportServer(id = server.id, url = server.url).groupGrant(tool)).forEach {
            assertNotEquals(grant, it); assertNotEquals(grant.functionName(), it.functionName())
        }
        assertTrue(grant.functionName().matches(Regex("[a-zA-Z0-9_-]{1,64}")))
        assertNotEquals(grant.functionName(), server.copy(id = Uuid.random()).groupGrant(tool).functionName())
    }

    @Test fun newOrAmbiguousToolsAndDisabledServersDoNotInheritGrants() {
        assertEquals(1, availableGroupMcpTools(listOf(server), setOf(grant)).size)
        assertTrue(availableGroupMcpTools(listOf(server, server), setOf(grant)).isEmpty())
        assertTrue(availableGroupMcpTools(listOf(server.copy(commonOptions = server.commonOptions.copy(tools = listOf(tool, tool)))), setOf(grant)).isEmpty())
        assertTrue(availableGroupMcpTools(listOf(server.copy(commonOptions = server.commonOptions.copy(enable = false))), setOf(grant)).isEmpty())
        assertTrue(availableGroupMcpTools(listOf(server.copy(commonOptions = server.commonOptions.copy(tools = listOf(tool.copy(enable = false))))), setOf(grant)).isEmpty())
        assertTrue(availableGroupMcpTools(listOf(server.copy(commonOptions = server.commonOptions.copy(tools = listOf(tool.copy(name = "new"))))), setOf(grant)).isEmpty())
    }

    @Test fun dualGrantsFreezeAtEnqueueAndPrivateAssistantSelectionNeverGrantsMcp() {
        val snapshot = group.captureParameters(settings, a.id)
        assertEquals(setOf(grant), group.resolveMember(settings, a.id, snapshot).assistant.groupChatContext!!.mcpGrants)
        assertTrue(group.copy(mcpGrants = emptySet()).resolveMember(settings, a.id, snapshot).assistant.groupChatContext!!.mcpGrants.isEmpty())
        assertTrue(group.resolveMember(settings, b.id).assistant.groupChatContext!!.mcpGrants.isEmpty())
        val beforeGrant = group.copy(mcpGrants = emptySet()).captureParameters(settings, a.id)
        assertTrue(group.resolveMember(settings, a.id, beforeGrant).assistant.groupChatContext!!.mcpGrants.isEmpty())
        assertTrue(group.resolveMember(settings, a.id).assistant.mcpServers.isEmpty())
        assertEquals(setOf(server.id), settings.assistants.first().mcpServers)
    }

    @Test fun archiveRoundTripKeepsDataButNewConversationImportClearsAllMcpGrants() {
        val c = Conversation.ofId(Uuid.random(), a.id).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))
        val stored = ConversationSerializer.parse(ConversationSerializer.toJson(c))
        assertEquals(group, stored.groupChat)
        val imported = stored.remapForImport(b.id)
        assertTrue(imported.groupChat!!.mcpGrants.isEmpty())
        assertTrue(imported.groupChat!!.members.all { it.mcpGrants.isEmpty() })
        assertEquals(setOf(grant), c.groupChat!!.mcpGrants)
    }
}
