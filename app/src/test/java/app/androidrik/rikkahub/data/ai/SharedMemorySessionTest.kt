package app.androidrik.rikkahub.data.ai

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.tools.buildMemoryTools
import app.androidrik.rikkahub.data.db.dao.SharedMemoryPath
import app.androidrik.rikkahub.data.db.entity.SharedMemoryLibrary
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.pages.setting.memory.SharingTarget
import app.androidrik.rikkahub.ui.pages.setting.memory.change
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class SharedMemorySessionTest {
    private val shared = AssistantMemory("abc12345", "Kotlin version", sharedReadOnly = true, sortKey = 5)
    private val own = AssistantMemory("abc12346", "Kotlin version", sortKey = 1)
    private val one = SharedMemoryPath(5, "source", shared.id, 1, "member1", "grant1")
    private val two = one.copy(membershipId = "member2", grantId = "grant2")
    private val binding = "entries:reader"
    private val tool = UIMessagePart.Tool("call", "memory_tool", "{}", memoryContext = binding)

    @Test fun scheduledTurnsStayIsolatedAcrossApprovalAndRegenerationUntilNextRealUser() {
        val user = UIMessage.user("normal")
        val reply = UIMessage.assistant("pending")
        assertFalse(listOf(user, reply).hasScheduledMemoryTrigger())
        for (proactive in listOf(false, true)) {
            val trigger = UIMessage(
                role = if (proactive) MessageRole.SYSTEM else MessageRole.USER,
                parts = listOf(UIMessagePart.Text("scheduled")),
                annotations = listOf(UIMessageAnnotation.ScheduledTrigger("scheduled", proactive, "title")),
                isSynthetic = true,
            )
            val history = listOf(user, trigger, reply, user.copy(isSynthetic = true), UIMessage.user("next"))
            assertTrue(history.dropLast(1).hasScheduledMemoryTrigger())
            assertFalse(history.hasScheduledMemoryTrigger())
            assertFalse(history.take(1).hasScheduledMemoryTrigger())
        }
    }

    @Test fun mixedResultSurvivesOneExitButNotRegainingAccess() = runBlocking {
        var current = listOf(one, two)
        val session = SharedMemorySession(listOf(shared), current) { current }
        val memoryTool = buildMemoryTools(
            Json, { _, _, _ -> error("unexpected") }, { _, _, _, _ -> error("unexpected") }, { error("unexpected") },
            onRead = { session.read(it) }, onSearch = { query, limit -> session.search(listOf(own), query, limit) },
        ).single()
        val output = memoryTool.execute(buildJsonObject {
            put("action", "search")
            put("query", "Kotlin")
        })
        val (bound, cleaned) = session.bind(tool, output)
        val text = cleaned.single() as UIMessagePart.Text
        assertNull(text.metadata)
        assertTrue(text.text.contains("shared_read_only"))
        assertTrue(text.text.contains(own.id))
        assertTrue(text.text.indexOf(own.id) < text.text.indexOf(shared.id))
        assertTrue(session.used)
        assertEquals(mapOf(shared.id to listOf(one.token(), two.token())), bound.sharedMemoryAccess)
        val persisted = applyToolOutput(
            listOf(UIMessage(role = MessageRole.ASSISTANT, parts = listOf(tool))), bound.copy(output = cleaned),
        ).single()
        val loaded = JsonInstant.decodeFromString<UIMessage>(JsonInstant.encodeToString(UIMessage.serializer(), persisted))
        assertTrue(loaded.sharedMemoryUsed)
        assertNull(loaded.withMemoryToolHistoryFor(binding))
        assertNull(loaded.withMemoryToolHistoryFor(MEMORY_CONTEXT_OFF, session))
        assertNull(loaded.withMemoryToolHistoryFor("entries:another", session))
        current = listOf(two)
        session.verify()
        assertEquals(loaded, loaded.withMemoryToolHistoryFor(binding, session))
        current = listOf(two.copy(membershipId = "new-member"))
        assertTrue(runCatching { session.verify() }.exceptionOrNull() is SharedMemoryChanged)
        val rejoined = SharedMemorySession(listOf(shared), current) { current }
        assertNull(loaded.withMemoryToolHistoryFor(binding, rejoined))
        assertNotNull(rejoined.read(shared.id))
        assertNull(rejoined.read(one.memoryId.toString()))
    }

    @Test fun readMetadataIsBoundBeforeClippingAndNeverReplayedPartially() = runBlocking {
        val session = SharedMemorySession(listOf(shared), listOf(one)) { listOf(one) }
        val impl = buildMemoryTools(
            Json, { _, _, _ -> error("unexpected") }, { _, _, _, _ -> error("unexpected") }, { error("unexpected") },
            onRead = { session.read(it) },
        ).single()
        val raw = impl.execute(buildJsonObject { put("action", "read"); put("id", shared.id) })
        val (bound, output) = session.bind(tool, raw)
        assertTrue((output.single() as UIMessagePart.Text).text.contains("shared_read_only"))
        val mixed = bound.copy(output = output, sharedMemoryAccess = bound.sharedMemoryAccess + ("other" to listOf("missing")))
        val msg = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("public"), mixed))
        val filtered = requireNotNull(msg.withMemoryToolHistoryFor(binding, session))
        assertEquals(listOf(UIMessagePart.Text("public")), filtered.parts)
        assertNull(findLargestEvictableToolResult(listOf(msg), emptySet(), minChars = 1))
        val clipped = ToolOutputCompressor.compressSuccess(null, bound, output, 1, workspaceBound = true, hasShellAccess = true)
        assertNull(clipped.savedFilePath)
    }

    @Test fun privateTieWinsAndReadOnlyMarkerCountsAgainstOneBudget() {
        assertEquals(listOf(own, shared), rankedMemoryCandidates(listOf(shared, own), 1L))
        assertTrue(indexLine(shared).contains("shared read-only"))
        val plan = buildMemoryInjectionPlan(listOf(own, shared), budgetTokens = 4000, now = 1)
        assertTrue(plan.dataText.contains("shared_read_only"))
        assertTrue(plan.anchors.isEmpty())
        assertEquals(2, plan.fullText.size)
        for (budget in listOf(0, 250, 420, 650, 900, 1200, 1600, 4000)) {
            val limited = buildMemoryInjectionPlan(listOf(own, shared), budgetTokens = budget, now = 1)
            assertTrue(limited.totalEstimatedTokens <= budget)
        }
    }

    @Test fun consolidationSkipsSharedReplyButConsumesItsWatermark() {
        val reply = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("SHARED_PRIVATE")),
            sharedMemoryUsed = true)
        val source = Conversation.ofId(Uuid.random(), Uuid.random()).copy(messageNodes = listOf(
            MessageNode(messages = listOf(UIMessage.user("USER_ORIGINAL"))),
            MessageNode(messages = listOf(reply)),
        ))
        val transcript = buildConsolidationTranscript(listOf(source), emptyMap())
        assertTrue(transcript.text.contains("USER_ORIGINAL"))
        assertFalse(transcript.text.contains("SHARED_PRIVATE"))
        assertEquals(0, transcript.remainingTurns)
        assertTrue(transcript.consumed.isNotEmpty())
    }

    @Test fun removingOneLibraryPreviewsOverlapAndKeepsUntouchedSelections() {
        val a = ShareableMemory(1, "owner", "a", 1, "topic", "one", "", emptyList())
        val b = a.copy(id = 2, publicId = "b")
        val first = LibrarySelection(SharedMemoryLibrary("one", "One"), setOf("reader"), mapOf(1 to 1L, 2 to 1L))
        val second = LibrarySelection(SharedMemoryLibrary("two", "Two"), setOf("reader"), mapOf(1 to 1L))
        val data = SharedMemoryCatalog(listOf("owner", "reader").associateWith { SharingAssistant(it, it, true) },
            mapOf(1 to a, 2 to b), listOf(first, second))
        val change = data.change(SharingTarget.Memberships("reader"), mapOf("one" to false))
        assertEquals(setOf(1), change.affected.single().retained)
        assertEquals(setOf(2), change.affected.single().lost)
        assertEquals(second, change.after.libraries.last())
        val granted = data.change(SharingTarget.Grants(listOf(a, b)), mapOf("two" to true))
        assertEquals(first.grants, granted.after.libraries.last().grants)
        assertEquals(first, granted.after.libraries.first())
        assertEquals(setOf(2), granted.affected.single().retained)
        assertTrue(granted.affected.single().gained.isEmpty())
        val rejoined = change.after.change(SharingTarget.Memberships("reader"), mapOf("one" to true))
        assertEquals(setOf(1), rejoined.affected.single().retained)
        assertEquals(setOf(2), rejoined.affected.single().gained)
        val paused = data.copy(entries = data.entries + (1 to a.copy(revision = 2)))
        assertEquals(setOf(2), paused.receivedBy("reader"))
        assertEquals(setOf("reader"), data.recipientsOf(a))
        assertTrue(paused.recipientsOf(paused.entries.getValue(1)).isEmpty())
    }
}
