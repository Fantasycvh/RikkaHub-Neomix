package app.androidrik.rikkahub.ui.context

import androidx.navigation3.runtime.NavKey
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.openConversationFromFiles
import kotlin.uuid.Uuid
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

    @Test
    fun `navigate pops back to root when target already sits at index 0`() {
        val chatA = Screen.Chat(id = "chat-a")
        val backStack = mutableListOf<NavKey>(chatA, Screen.Setting, Screen.SettingFiles)
        val navigator = Navigator(backStack)

        navigator.navigate(chatA)

        assertEquals(listOf<NavKey>(chatA), backStack)
    }

    @Test
    fun `navigate moves existing non-root entry to top without duplicating NavKey`() {
        val chatA = Screen.Chat(id = "chat-a")
        val backStack = mutableListOf<NavKey>(Screen.Home, chatA, Screen.Setting, Screen.SettingFiles)
        val navigator = Navigator(backStack)

        navigator.navigate(chatA)

        assertEquals(listOf<NavKey>(Screen.Home, Screen.Setting, Screen.SettingFiles, chatA), backStack)
    }

    @Test
    fun `navigate is a no-op when target is already at top`() {
        val chatA = Screen.Chat(id = "chat-a")
        val backStack = mutableListOf<NavKey>(Screen.Home, chatA)
        val navigator = Navigator(backStack)

        navigator.navigate(chatA)

        assertEquals(listOf<NavKey>(Screen.Home, chatA), backStack)
    }

    @Test
    fun `openConversationFromFiles clears stack in classic mode and pairs over Home in IM mode`() {
        val idA = Uuid.random()
        val idB = Uuid.random()
        val chatA = Screen.Chat(id = idA.toString())
        val chatB = Screen.Chat(id = idB.toString())

        val classicSame = mutableListOf<NavKey>(chatA, Screen.Setting, Screen.SettingFiles)
        assertTrue(openConversationFromFiles(Navigator(classicSame), idA.toString()))
        assertEquals(listOf<NavKey>(chatA), classicSame)

        val classicOther = mutableListOf<NavKey>(chatA, Screen.Setting, Screen.SettingFiles)
        assertTrue(openConversationFromFiles(Navigator(classicOther), idB.toString()))
        assertEquals(listOf<NavKey>(chatB), classicOther)

        val imStack = mutableListOf<NavKey>(Screen.Home, chatA, Screen.Setting, Screen.SettingFiles)
        val imNavigator = Navigator(imStack)
        assertTrue(openConversationFromFiles(imNavigator, idB.toString()))
        assertEquals(listOf<NavKey>(Screen.Home, chatB), imStack)
        assertTrue(imNavigator.isChatDirectlyOverHome)

        val unchanged = mutableListOf<NavKey>(chatA, Screen.SettingFiles)
        assertFalse(openConversationFromFiles(Navigator(unchanged), "not-a-uuid"))
        assertEquals(listOf<NavKey>(chatA, Screen.SettingFiles), unchanged)
    }
}
