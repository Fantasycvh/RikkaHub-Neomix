package app.androidrik.rikkahub.data.repository

import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.db.entity.MessageNodeEntity
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 落单代理字符的读取路径契约（对齐上游 `716288868`）。
 *
 * SQLite 的 UTF-16 → UTF-8 转换不校验代理对：落单代理会吞掉紧跟的 `"` 或 `\`，把 JSON 弄坏，
 * 导致整条会话打不开。修复点在 [decodeMessagesOrThrow]：先尝试还原被吞掉的结构字符，
 * 仍失败才抛给调用方跳过该行。
 */
class ConversationNodeStoreSurrogateTest {

    /** 与 SQLite 一致：遇到代理码元就把下一个码元当低位代理拼成补充平面字符。 */
    private fun simulateSqliteRoundTrip(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i].code
            if (c in 0xD800..0xDFFF && i + 1 < text.length) {
                val c2 = text[i + 1].code
                val cp = (c2 and 0x3FF) + ((c and 0x3F) shl 10) + (((c and 0x3C0) + 0x40) shl 10)
                out.appendCodePoint(cp)
                i += 2
            } else {
                out.append(text[i])
                i++
            }
        }
        return out.toString()
    }

    private fun entity(messages: String) = MessageNodeEntity(
        id = Uuid.random().toString(),
        conversationId = Uuid.random().toString(),
        nodeIndex = 0,
        messages = messages,
        selectIndex = 0,
    )

    private fun text(message: UIMessage) = (message.parts.single() as UIMessagePart.Text).text

    @Test
    fun `坏 JSON 还原被吞掉的引号后仍可读取`() {
        val raw = JsonInstant.encodeToString(listOf(UIMessage.assistant("👜n word \"\uD83D\" [action: click]")))
        val stored = simulateSqliteRoundTrip(raw)

        val decoded = entity(stored).decodeMessagesOrThrow()

        assertEquals("👜n word \"\uFFFD\" [action: click]", text(decoded.single()))
    }

    @Test
    fun `正常 emoji 不被误修`() {
        val raw = JsonInstant.encodeToString(listOf(UIMessage.user("bye 👜 世界")))
        val stored = simulateSqliteRoundTrip(raw)

        val decoded = entity(stored).decodeMessagesOrThrow()

        assertEquals("bye 👜 世界", text(decoded.single()))
    }

    @Test
    fun `完全坏的行抛出后由调用方跳过`() {
        assertThrows(SerializationException::class.java) {
            entity("not json").decodeMessagesOrThrow()
        }
    }
}
