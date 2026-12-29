package app.androidrik.rikkahub.service

import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 上游 `179cf36be`+`26c320077` 常驻压缩错误卡：按会话可见、下次重试前清理、清除全部只清当前对话可见卡。 */
class ChatErrorReporterTest {

    @Test
    fun `persistent compression errors are scoped per conversation and cleared on retry`() {
        val reporter = ChatErrorReporter()
        val convA = Uuid.random()
        val convB = Uuid.random()

        reporter.addError(IllegalStateException("autoDismiss default true"), convA, title = "normal")
        reporter.addError(IllegalStateException("compress A failed"), convA, autoDismiss = false)
        reporter.addError(IllegalStateException("compress B failed"), convB, autoDismiss = false)

        assertEquals(3, reporter.errors.value.size)
        assertTrue(reporter.errors.value.first { it.error.message == "compress A failed" }.let { !it.autoDismiss })

        reporter.dismissCompressionErrors(convA)
        val after = reporter.errors.value.map { it.error.message }
        assertEquals(listOf("autoDismiss default true", "compress B failed"), after)
    }

    @Test
    fun `visibility and clearErrors only affect current conversation plus global errors`() {
        val convA = Uuid.random()
        val convB = Uuid.random()
        val global = ChatError(error = IllegalStateException("global"), conversationId = null, autoDismiss = false)
        val a = ChatError(error = IllegalStateException("a"), conversationId = convA, autoDismiss = false)
        val b = ChatError(error = IllegalStateException("b"), conversationId = convB, autoDismiss = false)

        assertTrue(global.isVisibleIn(convA))
        assertTrue(a.isVisibleIn(convA))
        assertFalse(b.isVisibleIn(convA))

        val reporter = ChatErrorReporter()
        reporter.addError(global.error, conversationId = null, autoDismiss = false)
        reporter.addError(a.error, conversationId = convA, autoDismiss = false)
        reporter.addError(b.error, conversationId = convB, autoDismiss = false)

        reporter.clearErrors(convA)
        assertEquals(listOf("b"), reporter.errors.value.map { it.error.message })
    }
}
