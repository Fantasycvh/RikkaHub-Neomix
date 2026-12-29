package app.androidrik.rikkahub.ui.components.ai.completion

import androidx.compose.ui.text.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.uuid.Uuid

class GroupMentionCompletionProviderTest {

    private val idA = Uuid.random()
    private val idB = Uuid.random()
    private val idC = Uuid.random()

    private val provider = GroupMentionCompletionProvider(
        listOf(
            GroupMentionCompletionProvider.MemberOption(idA, "Alice", "当前选中"),
            GroupMentionCompletionProvider.MemberOption(idB, "Bob"),
            GroupMentionCompletionProvider.MemberOption(idC, "Super Alice"),
        )
    )

    @Test
    fun `completes mentions with prefix boost and boundary checks`() = runBlocking {
        val list = provider.complete(ChatCompletionContext("@al", TextRange(3)))
        assertNotNull(list)
        assertEquals(TextRange(0, 3), list!!.replacementRange)
        assertEquals(listOf("Alice", "Super Alice"), list.items.sortedByDescending { it.sortScore }.map { it.label })
        assertEquals("@Alice ", list.items.first { it.label == "Alice" }.insertText)

        // 邮箱等非边界字符后不触发
        assertNull(provider.complete(ChatCompletionContext("test@al", TextRange(7))))
        // @ 后紧跟空格不触发
        assertNull(provider.complete(ChatCompletionContext("@ al", TextRange(4))))
    }

    @Test
    fun `maps replacementRange using textOffset when context is windowed`() = runBlocking {
        val offset = 1200
        val windowText = "hello，@bo"
        val context = ChatCompletionContext(
            text = windowText,
            selection = TextRange(offset + windowText.length),
            textOffset = offset,
        )
        val list = provider.complete(context)
        assertNotNull(list)
        assertEquals(TextRange(offset + 6, offset + windowText.length), list!!.replacementRange)
        assertEquals("@Bob ", list.items.single().insertText)
    }
}
