package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.db.entity.AgentRunEntity
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val SUBAGENT_STATUS_TOOL_NAME = "subagent_status"

/** Only a live parent chat can grant this capability. Never derive ownership from model input. */
internal fun createSubagentStatusTool(
    dispatcher: SubagentDispatcher,
    parentConversationId: String,
    currentScope: () -> String?,
): Tool? {
    val scope = currentScope()?.takeIf { it.startsWith("turn:") && it.removePrefix("turn:").isNotBlank() }
        ?: return null
    return Tool(
        name = SUBAGENT_STATUS_TOOL_NAME,
        description = "Check a background subagent's status in this turn only, without retrieving its output. " +
            "Do not poll or redispatch; results still arrive by notice.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("run_id", buildJsonObject {
                        put("type", "string")
                        put("description", "The run_id returned by dispatch_subagent.")
                    })
                },
                required = listOf("run_id"),
            )
        },
        execute = { args ->
            val fields = (args as? JsonObject)?.takeIf { it.size == 1 }
            val id = (fields?.get("run_id") as? JsonPrimitive)?.takeIf { it.isString }?.content
            val status = if (!id.isNullOrBlank() && id.length <= 128 && currentScope() == scope) {
                try {
                    // A cancellation or a new user turn can race a suspended Room read.
                    dispatcher.backgroundRunStatus(id, parentConversationId, scope).takeIf { currentScope() == scope }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null // Don't leak database or provider errors through the tool result.
                }
            } else null
            listOf(UIMessagePart.Text(statusPayload(status)))
        },
    )
}

/** Never copy free text (including unrecognized status strings) into a provider request. */
private fun statusPayload(status: String?): String = buildJsonObject {
    val reason = when (status) {
        AgentRunEntity.STATUS_PENDING, AgentRunEntity.STATUS_RUNNING, AgentRunEntity.STATUS_COMPLETED -> null
        AgentRunEntity.STATUS_AWAITING_APPROVAL -> "approval_required"
        AgentRunEntity.STATUS_FAILED -> "run_failed"
        AgentRunEntity.STATUS_CANCELLED -> "run_cancelled"
        AgentRunEntity.STATUS_INTERRUPTED -> "process_restart"
        else -> {
            put("status", SUBAGENT_STATUS_UNAVAILABLE)
            return@buildJsonObject
        }
    }
    put("status", status)
    if (reason != null) put("reason", reason)
}.toString()
