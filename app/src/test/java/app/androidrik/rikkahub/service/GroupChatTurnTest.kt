package app.androidrik.rikkahub.service

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.mergeGenerationMessages
import app.androidrik.rikkahub.data.model.withoutEmptyGenerationCandidate

class GroupChatTurnTest {
    private val first = Uuid.random()
    private val second = Uuid.random()
    @Test fun stoppingBeforeTheNextMemberEmitsCannotInterruptTheFinishedMember() {
        val completed = UIMessage(role = MessageRole.ASSISTANT, groupSpeakerId = first,
            parts = listOf(UIMessagePart.Text("finished")))
        val nextReplyId = Uuid.random()
        val conversation = Conversation.ofId(Uuid.random(), first).mergeGenerationMessages(listOf(completed))
        assertNull(conversation.groupInterruptionTarget(nextReplyId))
        val partial = completed.copy(id = nextReplyId, groupSpeakerId = second, parts = listOf(UIMessagePart.Text("partial")))
        val withPartial = conversation.mergeGenerationMessages(listOf(completed, partial))
        assertEquals(nextReplyId, withPartial.groupInterruptionTarget(nextReplyId))
        assertEquals(completed, withPartial.currentMessages.first())
        val withEmpty = conversation.mergeGenerationMessages(listOf(completed, partial.copy(parts = emptyList())))
        val cleaned = requireNotNull(withEmpty.withoutEmptyGenerationCandidate(nextReplyId))
        assertNull(cleaned.groupInterruptionTarget(nextReplyId))
        assertEquals(listOf(completed), cleaned.currentMessages)
    }
    @Test fun eachMemberSpeaksOnceInOrder() = runBlocking {
        val spoken = mutableListOf<Uuid>()
        runGroupReplyPlan(listOf(first, second)) { spoken += it; true }
        assertEquals(listOf(first, second), spoken)
    }
    @Test fun failureOrIncompleteReplyDoesNotStartNextMember() = runBlocking {
        val spoken = mutableListOf<Uuid>()
        runGroupReplyPlan(listOf(first, second)) { spoken += it; false }
        assertEquals(listOf(first), spoken)
    }
    @Test fun stoppingDuringAReplyDoesNotStartNextMember() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val spoken = mutableListOf<Uuid>()
        val round = launch {
            runGroupReplyPlan(listOf(first, second)) {
                spoken += it
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        round.cancelAndJoin()
        assertEquals(listOf(first), spoken)
    }
}
