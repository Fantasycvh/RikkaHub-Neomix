package app.androidrik.rikkahub.data.draft

import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.ui.pages.chat.shouldCleanupEmptyImDraftPlaceholder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class ChatDraftStorePreviewTest {
    private fun tempStorageFile() = Files.createTempDirectory("chat_draft_preview_test").toFile().apply {
        deleteOnExit()
    }.resolve(CHAT_DRAFTS_FILE_NAME)

    @Test
    fun `previewLine collapses whitespace, truncates, and returns null for blank text`() {
        assertNull(ChatDraft().previewLine())
        assertNull(ChatDraft(text = "   \n\t  ").previewLine())
        assertNull(ChatDraft(attachments = listOf(UIMessagePart.Image("file:///a.png"))).previewLine())
        assertEquals("hello world next", ChatDraft(text = "  hello \n  world\t\tnext ").previewLine())
        assertEquals("a".repeat(10), ChatDraft(text = "a".repeat(20)).previewLine(maxLength = 10))
    }

    @Test
    fun `draftPreviews tracks save, edit, attachment-only, and remove atomically`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = ChatDraftStore(tempStorageFile(), TestScope(dispatcher), ioDispatcher = dispatcher)
        advanceUntilIdle()
        val id = Uuid.random()

        store.save(id, ChatDraft(text = "Line 1\nLine 2"))
        assertEquals(setOf(id), store.draftConversationIds.value)
        assertEquals(mapOf(id to "Line 1 Line 2"), store.draftPreviews.value)

        // Update text
        store.save(id, ChatDraft(text = "Updated draft"))
        assertEquals(mapOf(id to "Updated draft"), store.draftPreviews.value)

        // Attachment-only keeps id in draftConversationIds but has no text preview
        store.save(id, ChatDraft(attachments = listOf(UIMessagePart.Image("file:///a.png"))))
        assertEquals(setOf(id), store.draftConversationIds.value)
        assertTrue(store.draftPreviews.value.isEmpty())

        // Clearing removes both
        store.save(id, ChatDraft())
        assertTrue(store.draftConversationIds.value.isEmpty())
        assertTrue(store.draftPreviews.value.isEmpty())
    }

    @Test
    fun `shouldCleanupEmptyImDraftPlaceholder enforces all safety guards`() {
        fun check(
            imMode: Boolean = true,
            skipDraftFlush: Boolean = false,
            draftRestored: Boolean = true,
            draftIsEmpty: Boolean = true,
            draftConversationIndexed: Boolean = true,
            isGroupChat: Boolean = false,
            hasMessages: Boolean = false,
            hasActiveJob: Boolean = false,
        ) = shouldCleanupEmptyImDraftPlaceholder(
            imMode = imMode,
            skipDraftFlush = skipDraftFlush,
            draftRestored = draftRestored,
            draftIsEmpty = draftIsEmpty,
            draftConversationIndexed = draftConversationIndexed,
            isGroupChat = isGroupChat,
            hasMessages = hasMessages,
            hasActiveJob = hasActiveJob,
        )

        assertTrue(check())
        assertFalse(check(imMode = false))
        assertFalse(check(skipDraftFlush = true))
        assertFalse(check(draftRestored = false))
        assertFalse(check(draftIsEmpty = false))
        assertFalse(check(draftConversationIndexed = false))
        assertFalse(check(isGroupChat = true))
        assertFalse(check(hasMessages = true))
        assertFalse(check(hasActiveJob = true))
    }
}
