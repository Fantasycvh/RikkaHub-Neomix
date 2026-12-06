package app.androidrik.rikkahub.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import app.androidrik.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageQueueTest {
    @Test fun `immediate send precedes queued edits without dropping their contents`() {
        val queue = MessageQueue()
        queue.enqueue(text("queued"))
        val existing = queue.state.value.messages.single().id
        queue.beginEdit(existing)
        queue.pause()
        queue.enqueueFirst(text("new intent"), true, emptyList())
        queue.resume()
        assertEquals(text("new intent"), queue.takeNext()!!.parts)
        assertNull(queue.takeNext())
        assertEquals(existing, queue.state.value.messages.single().id)
        queue.finishEdit(existing, text("edited"))
        assertEquals(text("edited"), queue.takeNext()!!.parts)
    }
    private fun text(value: String) = listOf(UIMessagePart.Text(value))

    @Test
    fun `editing a voice message preserves its reply observer and queue position`() {
        val queue = MessageQueue()
        val reply = CompletableDeferred<String?>()
        queue.enqueue(text("original"), reply = reply)
        queue.enqueue(text("later"))
        val id = queue.state.value.messages.first().id
        queue.beginEdit(id)
        assertNull(queue.takeNext())
        queue.finishEdit(id, text("edited"))
        val dispatched = queue.takeNext()!!
        assertEquals(text("edited"), dispatched.parts)
        assertTrue(dispatched.reply === reply)
        assertFalse(reply.isCompleted)
        assertEquals(text("later"), queue.takeNext()!!.parts)
    }

    @Test
    fun `pausing resolves voice observers but retains queued content for manual resume`() = runBlocking {
        val queue = MessageQueue()
        val reply = CompletableDeferred<String?>()
        queue.enqueue(text("keep me"), reply = reply)
        queue.pause()
        assertTrue(reply.isCompleted)
        assertTrue(runCatching { reply.await() }.exceptionOrNull() is IllegalStateException)
        assertEquals(text("keep me"), queue.state.value.messages.single().parts)
        queue.resume()
        assertEquals(text("keep me"), queue.takeNext()!!.parts)
    }

    @Test
    fun `tool approval can release reply observers without removing or resuming messages`() = runBlocking {
        val queue = MessageQueue()
        val reply = CompletableDeferred<String?>()
        queue.enqueue(text("pending"), reply = reply)
        queue.failReplyWaiters("approval required")
        assertEquals("approval required", runCatching { reply.await() }.exceptionOrNull()?.message)
        assertEquals(1, queue.state.value.messages.size)
        assertFalse(queue.state.value.paused)
    }

    @Test
    fun `dispatches in submission order and preserves send without answer`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        queue.enqueue(text("second"), answer = false)

        assertEquals(text("first"), queue.takeNext()!!.parts)
        val second = queue.takeNext()!!
        assertEquals(text("second"), second.parts)
        assertFalse(second.answer)
        assertNull(queue.takeNext())
    }

    @Test
    fun `editing the head blocks later messages and keeps its position`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        queue.enqueue(text("second"))
        val id = queue.state.value.messages.first().id

        queue.beginEdit(id)
        assertNull(queue.takeNext())
        queue.finishEdit(id, text("edited"))

        val first = queue.takeNext()!!
        assertEquals(id, first.id)
        assertEquals(text("edited"), first.parts)
        assertEquals(text("second"), queue.takeNext()!!.parts)
    }

    @Test
    fun `editing a later message does not block earlier messages`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        queue.enqueue(text("second"))
        queue.beginEdit(queue.state.value.messages.last().id)

        assertEquals(text("first"), queue.takeNext()!!.parts)
        assertNull(queue.takeNext())
    }

    @Test
    fun `cancelling an edit restores the original input and attachments`() {
        val queue = MessageQueue()
        val parts = text("question") + UIMessagePart.Image("file:///test.png")
        queue.enqueue(parts)
        val id = queue.state.value.messages.single().id
        queue.beginEdit(id)
        queue.finishEdit(id)

        assertEquals(parts, queue.takeNext()!!.parts)
    }

    @Test
    fun `removing a message skips it without changing following input`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        queue.enqueue(text("second"))
        queue.remove(queue.state.value.messages.first().id)

        assertEquals(text("second"), queue.takeNext()!!.parts)
        assertNull(queue.takeNext())
    }

    @Test
    fun `new input and edits cannot silently resume a paused queue`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        queue.pause()
        queue.enqueue(text("second"))
        val id = queue.state.value.messages.first().id
        queue.beginEdit(id)
        queue.finishEdit(id, text("edited"))

        assertTrue(queue.state.value.paused)
        assertNull(queue.takeNext())
        queue.resume()
        assertEquals(text("edited"), queue.takeNext()!!.parts)
        assertEquals(text("second"), queue.takeNext()!!.parts)
    }

    @Test
    fun `late edit cannot recreate a removed or dispatched message`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        val id = queue.takeNext()!!.id

        assertNull(queue.beginEdit(id))
        queue.finishEdit(id, text("late"))
        assertTrue(queue.state.value.messages.isEmpty())
    }

    @Test
    fun `rejects empty input but accepts attachment only input`() {
        val queue = MessageQueue()
        queue.enqueue(text("  "))
        queue.enqueue(emptyList())
        assertNull(queue.takeNext())

        val parts = listOf(UIMessagePart.Image("file:///test.png"))
        queue.enqueue(parts)
        assertEquals(parts, queue.takeNext()!!.parts)
    }

    @Test
    fun `submission snapshots caller owned list`() {
        val queue = MessageQueue()
        val parts = mutableListOf<UIMessagePart>(UIMessagePart.Text("original"))
        queue.enqueue(parts)
        parts.clear()

        assertEquals(text("original"), queue.takeNext()!!.parts)
    }

    @Test
    fun `queues are isolated per conversation`() {
        val first = MessageQueue()
        val second = MessageQueue()
        first.enqueue(text("first"))
        second.enqueue(text("second"))
        first.pause()

        assertNull(first.takeNext())
        assertEquals(text("second"), second.takeNext()!!.parts)
    }

    // ---- 置顶（下一条就发它） ----

    @Test
    fun `moving a later message to front makes it the next dispatched`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        queue.enqueue(text("second"))
        queue.enqueue(text("third"))
        val third = queue.state.value.messages.last().id

        assertTrue("本条不在队首，应真的发生移动", queue.moveToFront(third))

        assertEquals(third, queue.state.value.messages.first().id)
        assertEquals(text("third"), queue.takeNext()!!.parts)
        // 其余保持原有相对顺序（不是排序、也不是反转）
        assertEquals(text("first"), queue.takeNext()!!.parts)
        assertEquals(text("second"), queue.takeNext()!!.parts)
    }

    @Test
    fun `moving the head to front is a no-op so the UI can grey the button out`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        queue.enqueue(text("second"))
        val head = queue.state.value.messages.first().id

        assertFalse("已在队首 ⇒ 无需移动，UI 靠这个返回值显示成「下一条」并置灰", queue.moveToFront(head))
        assertEquals(head, queue.state.value.messages.first().id)
        assertEquals(text("first"), queue.takeNext()!!.parts)
    }

    @Test
    fun `moving an unknown id is a no-op and preserves the queue`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        queue.enqueue(text("second"))

        assertFalse(queue.moveToFront(kotlin.uuid.Uuid.random()))
        assertEquals(2, queue.state.value.messages.size)
        assertEquals(text("first"), queue.takeNext()!!.parts)
    }

    @Test
    fun `moving to front does not silently resume a paused queue`() {
        val queue = MessageQueue()
        queue.enqueue(text("first"))
        queue.enqueue(text("second"))
        val second = queue.state.value.messages.last().id
        queue.pause()

        queue.moveToFront(second)

        // 置顶只改顺序：暂停态不许被静默解除（与 enqueue / 编辑同一约束）
        assertTrue("置顶不得隐式恢复队列", queue.state.value.paused)
        assertNull(queue.takeNext())
        queue.resume()
        assertEquals("恢复后先发被置顶的那条", text("second"), queue.takeNext()!!.parts)
    }

    @Test
    fun `takeSteering pops only ready steering items in FIFO order and preserves normal queued items`() {
        val queue = MessageQueue()
        queue.enqueue(text("normal-1"))
        queue.enqueue(text("steer-1"), steer = true)
        queue.enqueue(text("normal-2"))
        queue.enqueue(text("steer-2"), steer = true)

        val consumed = queue.takeSteering()
        assertEquals(listOf(text("steer-1"), text("steer-2")), consumed.map { it.parts })
        assertEquals(listOf(text("normal-1"), text("normal-2")), queue.state.value.messages.map { it.parts })
        assertTrue(queue.takeSteering().isEmpty())
    }

    @Test
    fun `takeSteering skips paused queue, editing items, send-without-answer, and voice reply waiters`() {
        val queue = MessageQueue()
        queue.enqueue(text("steer-edit"), steer = true)
        queue.enqueue(text("steer-no-answer"), answer = false, steer = true)
        queue.enqueue(text("steer-voice"), reply = CompletableDeferred(), steer = true)
        queue.enqueue(text("steer-ready"), steer = true)

        val editId = queue.state.value.messages.first().id
        queue.beginEdit(editId)
        queue.pause()
        assertTrue("paused queue must not dispense steering", queue.takeSteering().isEmpty())

        queue.resume()
        val consumed = queue.takeSteering()
        assertEquals(listOf(text("steer-ready")), consumed.map { it.parts })
        assertEquals(3, queue.state.value.messages.size)
    }

    @Test
    fun `setSteer promotes and demotes eligible queued messages`() {
        val queue = MessageQueue()
        queue.enqueue(text("queued"))
        val id = queue.state.value.messages.single().id

        assertTrue(queue.setSteer(id, true))
        assertTrue(queue.state.value.messages.single().steer)
        assertFalse("already true is a no-op", queue.setSteer(id, true))

        assertTrue(queue.setSteer(id, false))
        assertFalse(queue.state.value.messages.single().steer)
        assertTrue(queue.takeSteering().isEmpty())
    }

    @Test
    fun `clear empties queue, supports keeping paused state, and completes reply waiters with null`() {
        val queue = MessageQueue()
        val reply = CompletableDeferred<String?>()
        queue.enqueue(text("queued-1"), reply = reply)
        queue.enqueue(text("queued-2"))
        queue.pause()

        val cleared = queue.clear()
        assertEquals(2, cleared.size)
        assertTrue(queue.state.value.messages.isEmpty())
        assertFalse(queue.state.value.paused)
        assertTrue(reply.isCompleted)

        val secondReply = CompletableDeferred<String?>()
        queue.enqueue(text("queued-3"), reply = secondReply)
        val clearedPaused = queue.clear(paused = true)
        assertEquals(1, clearedPaused.size)
        assertTrue(queue.state.value.messages.isEmpty())
        assertTrue("删除排空需维持 paused=true 防异步派发", queue.state.value.paused)
        assertNull(queue.takeNext())
        assertTrue(secondReply.isCompleted)
        assertNull(secondReply.getCompleted())
    }
}
