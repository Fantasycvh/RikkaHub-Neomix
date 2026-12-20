package app.androidrik.rikkahub.ui.context

import androidx.navigation3.runtime.NavKey
import app.androidrik.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class NavigatorImModeTest {
    private val chatA = Screen.Chat(id = Uuid.random().toString())
    private val chatB = Screen.Chat(id = Uuid.random().toString())

    @Test
    fun `isImMode tracks Home at stack bottom`() {
        val classicStack = mutableListOf<NavKey>(chatA)
        val classicNav = Navigator(classicStack)
        assertFalse(classicNav.isImMode)
        assertEquals(chatA, classicNav.currentChat)

        val imStack = mutableListOf<NavKey>(Screen.Home)
        val imNav = Navigator(imStack)
        assertTrue(imNav.isImMode)
        assertNull(imNav.currentChat)

        imStack.add(chatB)
        assertTrue(imNav.isImMode)
        assertEquals(chatB, imNav.currentChat)
    }

    @Test
    fun `navigateToChat clears stack in classic mode and preserves Home in IM mode`() {
        val classicStack = mutableListOf<NavKey>(chatA, Screen.History)
        Navigator(classicStack).navigateToChat(chatB)
        assertEquals(listOf<NavKey>(chatB), classicStack)

        val imStack = mutableListOf<NavKey>(Screen.Home, chatA, Screen.Setting)
        Navigator(imStack).navigateToChat(chatB)
        assertEquals(listOf<NavKey>(Screen.Home, chatB), imStack)
    }

    @Test
    fun `applyImMode toggles root without restart and keeps valid bottom screen`() {
        val stack = mutableListOf<NavKey>(chatA, Screen.Setting)
        val nav = Navigator(stack)

        nav.applyImMode(true)
        assertEquals(listOf<NavKey>(Screen.Home, chatA, Screen.Setting), stack)
        assertTrue(nav.isImMode)

        // Idempotent when already enabled
        nav.applyImMode(true)
        assertEquals(listOf<NavKey>(Screen.Home, chatA, Screen.Setting), stack)

        nav.applyImMode(false)
        assertEquals(listOf<NavKey>(chatA, Screen.Setting), stack)
        assertFalse(nav.isImMode)

        // Disabling IM mode when stack is [Home, Setting] guarantees a Chat root
        val settingsOnlyStack = mutableListOf<NavKey>(Screen.Home, Screen.Setting)
        val settingsOnlyNav = Navigator(settingsOnlyStack)
        settingsOnlyNav.applyImMode(false)
        assertFalse(settingsOnlyNav.isImMode)
        assertTrue(settingsOnlyStack.first() is Screen.Chat)
        assertEquals(Screen.Setting, settingsOnlyStack.last())
    }

    @Test
    fun `replaceDeletedConversationInBackStack removes Chat in IM mode and replaces in classic mode`() {
        val fallback = Screen.Chat(id = Uuid.random().toString())

        val classicStack = mutableListOf<NavKey>(chatA, Screen.GroupChats)
        val classicRemoved = Navigator(classicStack).replaceDeletedConversationInBackStack(chatA.id) { fallback }
        assertTrue(classicRemoved)
        assertEquals(listOf<NavKey>(fallback, Screen.GroupChats), classicStack)

        val imStack = mutableListOf<NavKey>(Screen.Home, chatA, Screen.GroupChats)
        val imRemoved = Navigator(imStack).replaceDeletedConversationInBackStack(chatA.id) { fallback }
        assertTrue(imRemoved)
        assertEquals(listOf<NavKey>(Screen.Home, Screen.GroupChats), imStack)

        val imNoop = Navigator(imStack).replaceDeletedConversationInBackStack(chatB.id) { fallback }
        assertFalse(imNoop)
        assertEquals(listOf<NavKey>(Screen.Home, Screen.GroupChats), imStack)
    }

    @Test
    fun `fork replaces the selected assistant chat without stacking a second detail`() {
        val stack = mutableListOf<NavKey>(Screen.Home, chatA.copy(assistantId = Uuid.random().toString()))
        val nav = Navigator(stack)
        assertTrue(nav.replaceCurrentChat(chatA.id, chatB))
        assertTrue(nav.isChatDirectlyOverHome)
        assertFalse(nav.replaceCurrentChat(chatA.id, chatA))
        assertEquals(chatB, nav.currentChat)
    }

    @Test
    fun `deleting only the visible detail returns to the IM placeholder`() {
        val stack = mutableListOf<NavKey>(Screen.Home, chatA)
        val nav = Navigator(stack)
        assertFalse(nav.replaceDeletedConversationInBackStack(chatB.id))
        assertEquals(chatA, nav.currentChat)
        assertTrue(nav.replaceDeletedConversationInBackStack(chatA.id))
        assertEquals(listOf<NavKey>(Screen.Home), stack)
    }

    @Test
    fun `isChatDirectlyOverHome is true only when stack is exactly Home and Chat`() {
        assertFalse(Navigator(mutableListOf<NavKey>(Screen.Home)).isChatDirectlyOverHome)
        assertTrue(Navigator(mutableListOf<NavKey>(Screen.Home, chatA)).isChatDirectlyOverHome)
        assertFalse(Navigator(mutableListOf<NavKey>(Screen.Home, Screen.Profile, chatA)).isChatDirectlyOverHome)
        assertFalse(Navigator(mutableListOf<NavKey>(Screen.Home, Screen.Profile)).isChatDirectlyOverHome)
        assertFalse(Navigator(mutableListOf<NavKey>(chatA)).isChatDirectlyOverHome)
    }
}
