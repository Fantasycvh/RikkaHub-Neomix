package app.androidrik.rikkahub.data.model

import app.androidrik.rikkahub.data.ai.mcp.McpServerConfig
import app.androidrik.rikkahub.data.ai.mcp.McpTool
import app.androidrik.rikkahub.data.ai.mcp.McpNameSanitizer
import app.androidrik.rikkahub.data.ai.mcp.serverUrl
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

const val GROUP_MCP_MAX_GRANTS = 64

/** Exact public definition and endpoint, never credentials or inherited assistant permissions. */
@Serializable
data class GroupMcpGrant(val serverId: Uuid, val toolName: String, val fingerprint: String) {
    init { require(toolName.isNotBlank() && toolName.length <= 512 && fingerprint.matches(Regex("[a-f0-9]{64}"))) }
}

private fun String.groupMcpHash(): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

private fun JsonElement.canonical(): JsonElement = when (this) {
    is JsonObject -> JsonObject(toSortedMap().mapValues { it.value.canonical() })
    is JsonArray -> JsonArray(map { it.canonical() })
    else -> this
}

fun McpServerConfig.groupGrant(tool: McpTool): GroupMcpGrant = GroupMcpGrant(id, tool.name, buildJsonObject {
    put("transport", if (this@groupGrant is McpServerConfig.SseTransportServer) "sse" else "streamable_http")
    put("url", serverUrl)
    put("tool", JsonInstant.encodeToJsonElement(tool.copy(enable = true, needsApproval = true)))
}.canonical().toString().groupMcpHash())

/** Definition changes also change the function name: old approvals cannot call a replacement tool. */
fun GroupMcpGrant.functionName(): String = "gmcp_${McpNameSanitizer.sanitizeSegment(toolName).take(20)}_" +
    "$serverId:$toolName:$fingerprint".groupMcpHash().take(32)

fun GroupChatConfig.mcpFor(memberId: Uuid): Set<GroupMcpGrant> =
    mcpGrants.intersect(members.firstOrNull { it.assistantId == memberId }?.mcpGrants.orEmpty())

/** Exclude ambiguous duplicate IDs/names rather than let ordering choose an execution target. */
fun availableGroupMcpTools(servers: List<McpServerConfig>, grants: Set<GroupMcpGrant>): List<Pair<McpServerConfig, McpTool>> {
    if (grants.isEmpty()) return emptyList()
    val byServer = grants.groupBy { it.serverId }
    return servers.groupBy { it.id }.values.mapNotNull { it.singleOrNull() }
        .filter { it.commonOptions.enable && it.id in byServer }
        .flatMap { server ->
            val names = byServer.getValue(server.id).map { it.toolName }.toSet()
            server.commonOptions.tools.groupBy { it.name }.values.mapNotNull { it.singleOrNull() }
                .filter { it.enable && it.name in names && server.groupGrant(it) in grants }.map { server to it }
        }
}

fun McpServerConfig.matchesGroupGrant(grant: GroupMcpGrant): Boolean =
    id == grant.serverId && availableGroupMcpTools(listOf(this), setOf(grant)).size == 1
