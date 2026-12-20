package app.androidrik.rikkahub.ui.components.motion

import androidx.navigation3.runtime.NavKey
import app.androidrik.rikkahub.Screen
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class NavigationVisualWorkTest {
    private val chatA = Screen.Chat(id = Uuid.random().toString())

    @Test
    fun `empty stack returns no active entries`() {
        assertEquals(emptyList<NavKey>(), resolveActiveNavEntries(emptyList(), imMode = true, twoPane = true))
    }

    @Test
    fun `classic mode only activates top entry even on wide screens`() {
        assertEquals(listOf<NavKey>(chatA), resolveActiveNavEntries(listOf(chatA), imMode = false, twoPane = true))
        assertEquals(
            listOf<NavKey>(Screen.Setting),
            resolveActiveNavEntries(listOf(chatA, Screen.Setting), imMode = false, twoPane = true),
        )
    }

    @Test
    fun `im narrow mode only activates top entry`() {
        assertEquals(
            listOf<NavKey>(chatA),
            resolveActiveNavEntries(listOf(Screen.Home, chatA), imMode = true, twoPane = false),
        )
    }

    @Test
    fun `im two-pane mode activates both Home and Chat when directly paired`() {
        assertEquals(
            listOf<NavKey>(Screen.Home),
            resolveActiveNavEntries(listOf(Screen.Home), imMode = true, twoPane = true),
        )
        assertEquals(
            listOf<NavKey>(Screen.Home, chatA),
            resolveActiveNavEntries(listOf(Screen.Home, chatA), imMode = true, twoPane = true),
        )
    }

    @Test
    fun `im two-pane mode activates only top entry for non-chat or deep-settings routes`() {
        assertEquals(
            listOf<NavKey>(Screen.Profile),
            resolveActiveNavEntries(listOf(Screen.Home, Screen.Profile), imMode = true, twoPane = true),
        )
        assertEquals(
            listOf<NavKey>(chatA),
            resolveActiveNavEntries(listOf(Screen.Home, Screen.Profile, Screen.Setting, chatA), imMode = true, twoPane = true),
        )
    }
}
