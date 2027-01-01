package app.androidrik.rikkahub.ui.pages.setting.scheduled

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.appEntryProvider
import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskRunEntity
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.scheduled.FollowUpPolicy
import app.androidrik.rikkahub.data.scheduled.MemoryFollowUp
import app.androidrik.rikkahub.data.scheduled.SchedulePayload
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.uuid.Uuid
import org.junit.Assert.*
import org.junit.Test

class ProactiveCenterTest {
    @Test fun `center route resolves in classic and IM mode`() {
        for (imMode in listOf(false, true)) {
            val provider = appEntryProvider(imMode = imMode, reduceMotion = false)
            assertTrue(provider(Screen.ProactiveCenter).contentKey.toString().isNotEmpty())
        }
    }

    private val owner = Assistant(name = "owner", enableMemory = true)
    private val chatId = Uuid.random()
    private val now = Instant.parse("2027-03-14T05:30:00Z").toEpochMilli()
    private val day = 86_400_000L
    private val policy = FollowUpPolicy(maxAttempts = 2, intervalHours = 12)

    private fun task(memory: String, at: Long = now, expires: Long = at + 2 * day,
        recurring: FollowUpPolicy? = null): ScheduledTaskEntity {
        val grant = MemoryFollowUp(owner.id.toString(), owner.memoryId(), memory, expires, policy = recurring)
        return ScheduledTaskEntity(
            id = grant.taskId(), conversationId = chatId.toString(), assistantId = grant.assistantId,
            title = "same title", prompt = "prompt", scheduleType = "ONCE",
            schedulePayload = SchedulePayload(runAt = at, memoryFollowUp = grant).encode(), nextRunAt = at,
            missPolicy = "SKIP", idleOnly = true, enabled = true, createdAt = now - day,
        )
    }

    private val job = task("initial")
    private val run = ScheduledTaskRunEntity(id = "run-id", taskId = job.id, source = "alarm",
        conversationId = chatId.toString(), startedAt = now, finishedAt = now + 1, status = TaskRunStatus.OK)

    @Test fun `success records use original destination and never inflate counts with failures or duplicate ids`() {
        val replacement = job.copy(conversationId = Uuid.random().toString())
        val runs = listOf(run, run, run.copy(id = "later", startedAt = now + 1),
            run.copy(id = "unfinished", finishedAt = null), run.copy(id = "invalid", conversationId = "unknown"),
            run.copy(id = "failed", status = TaskRunStatus.FAILED), run.copy(id = "other", taskId = "ordinary"))
        val ledger = centerLedger(listOf(replacement), runs, listOf(owner))
        assertEquals(listOf("later", run.id), ledger.notices.map { it.run.id })
        assertTrue(ledger.notices.all { it.chatId == chatId })
        assertFalse(ledger.restricted)
    }

    @Test fun `unavailable owner or library and corrupt or unrelated tasks cannot expose reminders`() {
        val tasks = listOf(job, job.copy(id = "ordinary"))
        for (user in listOf(owner.copy(enabled = false), owner.copy(enableMemory = false),
            owner.copy(useGlobalMemory = true), owner.copy(id = Uuid.random()))) {
            val ledger = centerLedger(tasks, listOf(run), listOf(user))
            assertTrue(ledger.restricted)
            assertTrue(ledger.entries.isEmpty())
            assertTrue(ledger.notices.isEmpty())
        }
        val bad = listOf(job.copy(assistantId = "other"), job.copy(schedulePayload = "{}"))
        assertTrue(centerLedger(bad, listOf(run), listOf(owner)).notices.isEmpty())
    }

    @Test fun `today follows local DST calendar and does not duplicate a recurring entry`() {
        // 00:30 on the spring-forward day in New York; 23 hours later is already tomorrow.
        val jobs = listOf(task("today", recurring = policy), task("next", at = now + day - 3_600_000L),
            task("later", at = now + day, recurring = policy))
        val ledger = centerLedger(jobs, emptyList(), listOf(owner))
        val rows = ledger.agenda(now, ZoneId.of("America/New_York"))
        assertEquals(listOf(CenterGroup.TODAY, CenterGroup.FUTURE, CenterGroup.ACTIVE), rows.map { it.group })
        assertEquals(2, rows.count { it.activePolicy })
        assertEquals(3, rows.map { it.entry.task.id }.distinct().size)
        val asia = centerLedger(listOf(task("late", now + day / 2)), emptyList(), listOf(owner))
        assertEquals(CenterGroup.FUTURE, asia.agenda(now, ZoneId.of("Asia/Shanghai")).single().group)
        assertEquals(CenterGroup.TODAY, asia.agenda(now, ZoneOffset.UTC).single().group)
    }

    @Test fun `expired paused skipped stopped and exhausted grants never count as active policies`() {
        val jobs = listOf(
            task("expiry", at = now - day, expires = now, recurring = policy),
            task("paused", recurring = policy).copy(enabled = false),
            task("stop", recurring = policy).copy(enabled = false, lastStatus = TaskRunStatus.FOLLOW_UP_STOPPED),
            task("skipped").copy(enabled = false, lastStatus = TaskRunStatus.FOLLOW_UP_SKIPPED, lastRunAt = now),
            task("end", recurring = policy.copy(attempts = 2, lastRunId = "final")),
        )
        val rows = centerLedger(jobs, emptyList(), listOf(owner)).agenda(now, ZoneOffset.UTC)
        assertTrue(rows.all { it.group == CenterGroup.HISTORY && !it.activePolicy })
        assertEquals("expiry", rows.single { it.expired }.entry.binding?.memoryId)
    }

    @Test fun `reply must belong to the selected proactive turn and to the original private chat`() {
        val notice = centerLedger(listOf(job), listOf(run), listOf(owner)).notices.single()
        val user = UIMessage.user("hidden instruction")
        val marker = UIMessageAnnotation.ScheduledTrigger(run.id, proactive = true)
        val trigger = MessageNode.of(user.copy(role = MessageRole.SYSTEM, isSynthetic = true,
            annotations = listOf(marker)))
        val answer = MessageNode.of(UIMessage.assistant("real question")).copy(parentId = trigger.id)
        val ordinary = MessageNode.of(user.copy(annotations = listOf(marker.copy(proactive = false))))
        val chat = Conversation(chatId, owner.id, messageNodes = listOf(trigger, answer))
        assertEquals(CenterReply(answer.id, "real question"), notice.replyIn(chat))
        val other = MessageNode.of(trigger.currentMessage.copy(annotations = listOf(marker.copy(runId = "new"))))
        assertNull(notice.replyIn(chat.copy(messageNodes = listOf(trigger, other, answer))))
        val group = GroupChatConfig(listOf(GroupChatMember(owner.id, "one"), GroupChatMember(Uuid.random(), "two")))
        assertNull(notice.replyIn(chat.copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))))
        assertNull(notice.replyIn(chat.copy(memoryDisabled = true)))
        assertNull(notice.replyIn(chat.copy(hidden = true)))
        assertNull(notice.replyIn(chat.copy(assistantId = Uuid.random())))
        assertNull(notice.replyIn(chat.copy(id = Uuid.random())))
        assertNull(notice.replyIn(chat.copy(activeLeafNodeId = trigger.id)))
        assertNull(notice.replyIn(chat.copy(messageNodes = listOf(ordinary, answer))))
        assertNull(notice.replyIn(chat.copy(messageNodes = listOf(trigger, ordinary, answer))))
        assertNull(notice.copy(run = run.copy(id = "another")).replyIn(chat))
    }
}
