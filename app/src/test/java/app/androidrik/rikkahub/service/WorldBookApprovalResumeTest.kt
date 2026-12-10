package app.androidrik.rikkahub.service

import app.androidrik.ai.ui.UIMessage
import app.androidrik.rikkahub.data.ai.worldbook.*
import app.androidrik.rikkahub.data.model.Conversation
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class WorldBookApprovalResumeTest {
    private val entry = WorldBookTimingCandidate("book:entry", "sig", cooldown = 1, keywordMatched = true)

    @Test fun `approval keeps clock and effects until the next user turn resets session`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val session = ConversationSession(Uuid.random(), Conversation.ofId(Uuid.random()), scope, onIdle = {})
        try {
            val user = UIMessage.user("dragon")
            val timing = session.worldBookTimingForTurn {
                WorldBookTimingSession(WorldBookTiming.clockFor(listOf(user)))
            }
            timing.evaluate(listOf(entry))
            repeat(3) {
                val resumed = session.worldBookTimingForTurn { error("Approval must not rebuild the clock") }
                assertSame(timing, resumed)
                assertEquals(WorldBookTimingDecision.STICKY,
                    resumed.evaluate(listOf(entry.copy(keywordMatched = false))).decisions[entry.key])
            }
            session.beginNewTurn()
            val next = session.worldBookTimingForTurn {
                WorldBookTimingSession(WorldBookTiming.clockFor(listOf(user, UIMessage.assistant("step"), UIMessage.user("plain"))), timing.state)
            }
            assertNotSame(timing, next)
            assertEquals(WorldBookTimingDecision.INACTIVE, next.evaluate(listOf(entry.copy(keywordMatched = false))).decisions[entry.key])
        } finally { session.cleanup(); scope.cancel() }
    }

    @Test fun `evicted session recovers frozen persisted prefix instead of counting tool preambles`() {
        val history = listOf(UIMessage.user("dragon"))
        val timing = WorldBookTimingSession(WorldBookTiming.clockFor(history))
        timing.evaluate(listOf(entry))
        val duringTools = history + UIMessage.assistant("first tool") + UIMessage.assistant("second tool")
        val clock = WorldBookTiming.clockForToolResume(duringTools, timing.state)
        assertEquals(timing.clock, clock)
        val restored = WorldBookTimingSession(clock, timing.state)
        assertEquals(WorldBookTimingDecision.STICKY,
            restored.evaluate(listOf(entry.copy(keywordMatched = false))).decisions[entry.key])
    }

    @Test fun `missing or mismatched persisted state excludes current assistant tail and resets old branch`() {
        val old = listOf(UIMessage.user("old"))
        val timing = WorldBookTimingSession(WorldBookTiming.clockFor(old))
        timing.evaluate(listOf(entry))
        val newUser = UIMessage.user("new branch")
        val history = listOf(newUser, UIMessage.assistant("tool preamble"))
        for (state in listOf(WorldBookTimingState(), timing.state)) {
            val clock = WorldBookTiming.clockForToolResume(history, state)
            assertEquals(WorldBookTiming.clockFor(listOf(newUser)), clock)
            val result = WorldBookTimingSession(clock, state).evaluate(listOf(entry.copy(keywordMatched = false)))
            assertEquals(WorldBookTimingDecision.INACTIVE, result.decisions[entry.key])
        }
    }

    @Test fun `a stale valid prefix from an earlier turn must still include the latest user`() {
        val history = listOf(UIMessage.user("old"))
        val timing = WorldBookTimingSession(WorldBookTiming.clockFor(history))
        timing.evaluate(listOf(entry))
        val throughUser = history + UIMessage.assistant("done") + UIMessage.user("new")
        val duringTools = throughUser + UIMessage.assistant("current tool")
        assertEquals(WorldBookTiming.clockFor(throughUser), WorldBookTiming.clockForToolResume(duringTools, timing.state))
    }
}
