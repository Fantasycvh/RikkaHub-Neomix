package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.SubagentExecutionMode
import app.androidrik.rikkahub.data.model.SubagentPreset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** NMoi B0: dispatch ownership comes from the caller, not model-supplied fields or the last active parent. */
class NmoiDispatchBaselineTest {
    @Test fun overlappingBackgroundDispatchesKeepTheirOwnScopeAndCatalog() = runTest {
        val arrived = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = mutableListOf<Pair<String, String?>>()
        val dispatcher = object : SubagentDispatcher {
            override suspend fun dispatchAndAwait(
                preset: SubagentPreset, goal: String, timeoutMillis: Long,
                parentConversationId: String?, context: SubagentDispatchContext,
            ): SubagentRunResult = error("must dispatch in the background")

            override suspend fun dispatchBackground(
                preset: SubagentPreset, goal: String, timeoutMillis: Long,
                parentConversationId: String, context: SubagentDispatchContext,
            ): SubagentRunResult {
                calls += parentConversationId to context.scopeToken
                if (goal == "first") {
                    arrived.complete(Unit)
                    release.await()
                }
                return SubagentRunResult("run-$parentConversationId", "pending", null, null)
            }
        }
        val worker = SubagentPreset(name = "worker", executionMode = SubagentExecutionMode.BACKGROUND)
        fun tools(parent: String) = createSubagentTools(
            listOf(worker), dispatcher, parent, enableBackgroundSubagent = true,
            dispatchContext = { SubagentDispatchContext(scopeToken = "turn-$parent") },
        )
        suspend fun dispatch(parent: String, goal: String): String {
            val tool = tools(parent).single { it.name == SUBAGENT_DISPATCH_TOOL_NAME }
            val result = tool.execute(buildJsonObject {
                put("name", "worker")
                put("goal", goal)
                put("scope_token", "wrong-scope")
                put("parent_conversation_id", "wrong-parent")
            }).single() as UIMessagePart.Text
            val response = Json.parseToJsonElement(result.text).jsonObject
            assertEquals("pending", response.getValue("status").jsonPrimitive.content)
            assertTrue(response.getValue("note").jsonPrimitive.content.contains("do not poll"))
            return response.getValue("run_id").jsonPrimitive.content
        }

        val first = async { dispatch("A", "first") }
        arrived.await()
        try {
            assertEquals("run-B", dispatch("B", "second"))
            assertFalse(first.isCompleted)
            val list = tools("B").single { it.name == SUBAGENT_LIST_TOOL_NAME }
            val result = list.execute(buildJsonObject {}).single() as UIMessagePart.Text
            val catalog = Json.parseToJsonElement(result.text).jsonObject
            assertEquals(setOf("count", "agents"), catalog.keys)
            val item = catalog.getValue("agents").jsonArray.single().jsonObject
            assertEquals("worker", item.getValue("name").jsonPrimitive.content)
            assertFalse("run_id" in item || "status" in item)
        } finally {
            release.complete(Unit)
        }
        assertEquals("run-A", first.await())
        assertEquals(listOf("A" to "turn-A", "B" to "turn-B"), calls)
    }
}
