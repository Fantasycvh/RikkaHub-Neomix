package app.androidrik.rikkahub.ui.pages.setting.scheduled

import app.androidrik.rikkahub.data.ai.memoryId
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskRunEntity
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.data.scheduled.*
import kotlin.uuid.Uuid
import org.junit.Assert.*
import org.junit.Test

class NaturalContactFormTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val owner = Assistant(enableMemory = true, useGlobalMemory = false, memoryMode = MemoryMode.ENTRIES)
    private val chatId = Uuid.random()
    private val contact = NaturalContact("周末散步", NaturalStyle.GREETING)
    private val single = FollowUpPolicyPlan()

    @Test fun `review rejects empty or overlong topics and keeps the boundary`() {
        assertNotNull(contactError("  ", now + day, 0, 24, single, now))
        assertNotNull(contactError("字".repeat(201), now + day, 0, 24, single, now))
        assertNull(contactError("字".repeat(200), now + day, 0, 24, single, now))
    }

    @Test fun `first attempt must be in the future and no more than ninety days away`() {
        for (invalid in listOf(now - day, now, now + 90 * day + 1)) {
            assertNotNull(contactError(contact.topic, invalid, 9, 21, single, now))
        }
        assertNull(contactError(contact.topic, now + 90 * day, 9, 21, single, now))
    }

    @Test fun `overnight and full day windows are valid but not empty or out of range`() {
        for ((start, end) in listOf(-1 to 10, 24 to 10, 18 to -1, 10 to 25, 9 to 9)) {
            assertNotNull(contactError(contact.topic, now + day, start, end, single, now))
        }
        assertNull(contactError(contact.topic, now + day, 22, 6, single, now))
        assertNull(contactError(contact.topic, now + day, 0, 24, single, now))
    }

    @Test fun `preview and expiry match the exact confirmed policy without upgrading invalid plans`() {
        val at = now + day
        assertEquals(at + 2 * day, ContactPreview(contact, at, 9, 21, single).expiresAt)
        val policy = checkNotNull(FollowUpPolicyPlan.recurring(null, at, 3, 24, 7))
        assertEquals(at + 7 * day, ContactPreview(contact, at, 9, 21, policy).expiresAt)
        assertNotNull(contactError(contact.topic, at, 9, 21, null, now))
    }

    private fun task(natural: Boolean): ScheduledTaskEntity {
        val at = now + day
        val grant = MemoryFollowUp(owner.id.toString(), owner.memoryId(),
            if (natural) naturalKey(chatId) else "real-task", at + 2 * day,
            natural = if (natural) contact else null)
        return ScheduledTaskEntity(
            id = grant.taskId(), conversationId = chatId.toString(), assistantId = grant.assistantId,
            title = "same title", prompt = "prompt", scheduleType = "ONCE",
            schedulePayload = SchedulePayload(runAt = at, memoryFollowUp = grant).encode(), nextRunAt = at,
            missPolicy = "SKIP", idleOnly = true, enabled = true, createdAt = now - day,
        )
    }

    @Test fun `same chat and title do not confuse memory and natural grants or different owners`() {
        val memory = task(natural = false)
        val natural = task(natural = true)
        val entries = centerLedger(listOf(memory, natural), emptyList(), listOf(owner)).entries
        assertEquals(2, entries.size)
        assertEquals(natural, entries.existingContact(owner.id, chatId))
        assertNull(entries.existingContact(Uuid.random(), chatId))
        assertNull(entries.existingContact(owner.id, Uuid.random()))
        assertNull(listOf(FollowUpTaskEntry.from(memory)).existingContact(owner.id, chatId))
    }

    @Test fun `natural notices must match the exact authorized conversation`() {
        val job = task(natural = true)
        val run = ScheduledTaskRunEntity(id = "natural-run", taskId = job.id, source = "alarm",
            conversationId = chatId.toString(), startedAt = now, finishedAt = now + 1, status = TaskRunStatus.OK)
        val wrong = run.copy(id = "wrong-chat", conversationId = Uuid.random().toString())
        val notice = centerLedger(listOf(job), listOf(run, wrong), listOf(owner)).notices.single()
        assertTrue(notice.natural)
        assertEquals(run.id, notice.run.id)
    }

    @Test fun `when natural permission is withdrawn the center hides the topic without hiding real tasks`() {
        val memory = task(natural = false)
        val ledger = centerLedger(listOf(memory, task(natural = true)), emptyList(),
            listOf(owner.copy(pureRequest = true)))
        assertTrue(ledger.restricted)
        assertEquals(memory, ledger.entries.single().task)
    }
}
