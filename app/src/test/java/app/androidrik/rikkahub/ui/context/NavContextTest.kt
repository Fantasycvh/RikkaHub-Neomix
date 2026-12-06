package app.androidrik.rikkahub.ui.context

import androidx.navigation3.runtime.NavKey
import app.androidrik.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavContextTest {

    @Test
    fun `replaceDeletedConversationInBackStack replaces matching chat entry so popBackStack avoids deleted group`() {
        val backStack = mutableListOf<NavKey>(
            Screen.Chat(id = "group-deleted"),
            Screen.GroupChats,
        )
        val navigator = Navigator(backStack)

        val replaced = navigator.replaceDeletedConversationInBackStack("group-deleted") {
            Screen.Chat(id = "fresh-chat")
        }

        assertTrue(replaced)
        assertEquals(listOf(Screen.Chat(id = "fresh-chat"), Screen.GroupChats), backStack)

        navigator.popBackStack()
        assertEquals(listOf(Screen.Chat(id = "fresh-chat")), backStack)
    }

    @Test
    fun `replaceDeletedConversationInBackStack deduplicates multiple entries of the deleted chat`() {
        val backStack = mutableListOf<NavKey>(
            Screen.Chat(id = "group-deleted"),
            Screen.Setting,
            Screen.Chat(id = "group-deleted", nodeId = "node-1"),
            Screen.GroupChats,
        )
        val navigator = Navigator(backStack)

        val replaced = navigator.replaceDeletedConversationInBackStack("group-deleted") {
            Screen.Chat(id = "fresh-chat")
        }

        assertTrue(replaced)
        assertEquals(
            listOf(Screen.Chat(id = "fresh-chat"), Screen.Setting, Screen.GroupChats),
            backStack,
        )
    }

    @Test
    fun `replaceDeletedConversationInBackStack leaves unrelated chat entries untouched`() {
        val backStack = mutableListOf<NavKey>(
            Screen.Chat(id = "other-chat"),
            Screen.GroupChats,
        )
        val navigator = Navigator(backStack)

        val replaced = navigator.replaceDeletedConversationInBackStack("group-deleted") {
            Screen.Chat(id = "fresh-chat")
        }

        assertFalse(replaced)
        assertEquals(listOf(Screen.Chat(id = "other-chat"), Screen.GroupChats), backStack)
    }
}
