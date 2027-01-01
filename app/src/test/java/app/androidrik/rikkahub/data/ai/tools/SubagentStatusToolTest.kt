package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.core.InputSchema
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.ToolEffect
import app.androidrik.rikkahub.data.ai.classifyToolEffect
import app.androidrik.rikkahub.data.model.SubagentExecutionMode
import app.androidrik.rikkahub.data.model.SubagentPreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** NMoi B4: only the dispatching turn may inspect status; results still arrive by notice. */
class SubagentStatusToolTest {
    private val parent = "parent"
    private val turn = "turn:original"
    private val args = buildJsonObject { put("run_id", "run-1") }
    private val unavailable = buildJsonObject { put("status", "unavailable") }
    private var owner: String? = turn
    private var onRead: suspend () -> String? = { "running" }
    private var reads = 0
    private val dispatcher = object : SubagentDispatcher {
        override suspend fun dispatchAndAwait(
            preset: SubagentPreset,
            goal: String,
            timeoutMillis: Long,
            parentConversationId: String?,
            context: SubagentDispatchContext,
        ): SubagentRunResult? = error("status must not dispatch")

        override suspend fun backgroundRunStatus(
            runId: String,
            parentConversationId: String,
            scopeToken: String,
        ): String? {
            assertEquals("run-1", runId)
            assertEquals(parent, parentConversationId)
            assertEquals(turn, scopeToken)
            reads++
            return onRead()
        }
    }

    private fun tools(
        chat: String? = parent,
        enabled: Boolean = true,
        autoResume: Boolean = false,
        mode: SubagentExecutionMode = SubagentExecutionMode.BACKGROUND,
    ) = createSubagentTools(
        presets = listOf(SubagentPreset(name = "worker", executionMode = mode)),
        dispatcher = dispatcher,
        parentConversationId = chat,
        enableBackgroundSubagent = enabled,
        autoResume = autoResume,
        dispatchContext = { SubagentDispatchContext(scopeToken = turn) },
        currentSubagentScope = { owner },
    )

    private fun status() = tools().single { it.name == SUBAGENT_STATUS_TOOL_NAME }
    private suspend fun Tool.query(input: JsonObject = args): JsonObject =
        Json.parseToJsonElement((execute(input).single() as UIMessagePart.Text).text).jsonObject

    @Test fun `registration requires explicit background permission and a live chat turn`() {
        val legacy = listOf(SUBAGENT_DISPATCH_TOOL_NAME, SUBAGENT_LIST_TOOL_NAME)
        assertEquals(legacy, tools(enabled = false, autoResume = true).map { it.name })
        assertEquals(legacy, tools(chat = null).map { it.name })
        assertEquals(legacy, tools(mode = SubagentExecutionMode.BLOCKING).map { it.name })
        assertEquals(legacy + SUBAGENT_STATUS_TOOL_NAME, tools().map { it.name })
        assertEquals(legacy + SUBAGENT_STATUS_TOOL_NAME,
            tools(autoResume = true, mode = SubagentExecutionMode.BLOCKING).map { it.name })
        for (invalid in listOf(null, "", "turn:", "turn: ", "run:child", "sched:task")) {
            owner = invalid
            assertEquals(legacy, tools().map { it.name })
        }
        assertEquals(0, reads)
    }

    @Test fun `query does not grant nesting or advertise an approval requirement`() {
        val tool = status()
        val schema = tool.parameters() as InputSchema.Obj
        assertEquals(setOf("run_id"), schema.properties.keys)
        assertEquals(listOf("run_id"), schema.required)
        assertFalse(tool.needsApproval(args))
        assertFalse(tool.endTurnOnSuccess)
        assertEquals(ToolEffect.EXPLORE, classifyToolEffect(tool.name, args))
        val segments = listOf(ToolSegment(ToolSource.Subagent, tools()))
        assertFalse(tool.name in runToolCatalog(segments))
        assertFalse(tool.name in resolveSubagentEnvelope(segments, setOf(tool.name)))
    }

    @Test fun `returns only a known state and optional fixed reason on repeated requests`() = runBlocking {
        val tool = status()
        val states = mapOf(
            "pending" to null, "running" to null, "awaiting_approval" to "approval_required",
            "completed" to null, "failed" to "run_failed", "cancelled" to "run_cancelled",
            "interrupted" to "process_restart",
        )
        for ((state, reason) in states) {
            onRead = { state }
            val expected = buildJsonObject {
                put("status", state)
                if (reason != null) put("reason", reason)
            }
            assertEquals(expected, tool.query())
        }
        assertEquals(states.size, reads)
    }

    @Test fun `unknown inaccessible malformed and stale requests are indistinguishable`() = runBlocking {
        val tool = status()
        assertEquals(unavailable, tool.query(buildJsonObject {}))
        assertEquals(unavailable, tool.query(buildJsonObject { put("run_id", 123) }))
        assertEquals(unavailable, tool.query(buildJsonObject { put("run_id", " ") }))
        assertEquals(unavailable, tool.query(buildJsonObject { put("run_id", "run-1"); put("scope", turn) }))
        assertEquals(0, reads)
        onRead = { null }
        assertEquals(unavailable, tool.query())
        onRead = { "unknown sensitive server text" }
        assertEquals(unavailable, tool.query())
        onRead = { error("database detail") }
        assertEquals(unavailable, tool.query())
        onRead = { owner = "turn:new"; "completed" }
        assertEquals(unavailable, tool.query())
        assertEquals(unavailable, tool.query())
        assertEquals(4, reads)
    }

    @Test(expected = CancellationException::class)
    fun `cancellation is not converted to a status`() = runBlocking<Unit> {
        onRead = { throw CancellationException() }
        status().query()
    }
}
