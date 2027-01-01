package app.androidrik.rikkahub.ui.pages.setting.memory

import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.lifecycle.ViewModelStore
import androidx.navigation3.runtime.NavKey
import androidx.room.Room
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.data.repository.RoomMemoryTransactionRunner
import app.androidrik.rikkahub.data.repository.SharedMemoryRepository
import app.androidrik.rikkahub.ui.context.*
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Uses a throwaway database and explicit dependencies, including on the isolated storage runner. */
class SharedMemoryUiTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val compose = AndroidComposeTestRule(
        ActivityScenarioRule<SketchTestHostActivity>(Intent(context, SketchTestHostActivity::class.java)),
    ) { activityRule ->
        var host: SketchTestHostActivity? = null
        activityRule.scenario.onActivity { host = it }
        requireNotNull(host)
    }

    private fun waitFor(tag: String) {
        compose.waitUntil(15_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tap(tag: String) {
        waitFor(tag)
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    @Test fun chooseEntryAndMemberThenRevokeFromOriginal() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val source = Assistant(name = "Origin", enableMemory = true)
        val reader = Assistant(name = "Reader", enableMemory = true)
        val repo = MemoryRepository(db.memoryDao(), RoomMemoryTransactionRunner(db), db.memoryHistoryDao(), db.memoryTrashDao())
        val shares = SharedMemoryRepository(db, repo, flowOf(listOf(source, reader)))
        val vm = SharedMemoryVM(shares)
        val store = ViewModelStore().apply { put("shared", vm) }
        val stack = mutableStateListOf<NavKey>(Screen.SharedMemories())
        try {
            val memory = repo.addMemory(source.id.toString(), "Selected fact")
            repo.addMemory(source.id.toString(), "Keep private")
            compose.setContent {
                CompositionLocalProvider(
                    LocalSettings provides Settings(),
                    LocalToaster provides rememberToasterState(),
                    LocalNavController provides remember { Navigator(stack) },
                ) {
                    MaterialTheme { key(stack.last()) { SharedMemoryPage(stack.last() as Screen.SharedMemories, vm) } }
                }
            }
            compose.waitUntil(15_000) { vm.catalog.value != null }
            tap("share_name")
            compose.onNodeWithTag("share_name_field").performTextInput("Team")
            tap("share_name_save")
            tap("share_choose_entries")
            compose.onNodeWithTag("share_search").performTextInput("Selected")
            compose.onNodeWithText(context.getString(R.string.shared_memory_select_all)).performClick()
            tap("share_review")
            assertTrue(db.sharedMemoryDao().grants().isEmpty())
            // Another editor changes the entry while the old confirmation is on screen.
            repo.updateContentInStore(source.id.toString(), memory.id, "Updated fact", expectedRevision = memory.revision)
            tap("share_confirm")
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("share_confirm").fetchSemanticsNodes().isEmpty() }
            assertTrue(db.sharedMemoryDao().grants().isEmpty())
            tap("share_choose_entries")
            compose.onNodeWithTag("share_search").performTextInput("Updated")
            compose.onNodeWithText(context.getString(R.string.shared_memory_select_all)).performClick()
            tap("share_review")
            tap("share_confirm")
            compose.waitUntil(10_000) { vm.catalog.value?.libraries?.singleOrNull()?.grants?.size == 1 }
            compose.onNodeWithText(context.getString(R.string.shared_memory_members), substring = true).performClick()
            tap("share_choose_members")
            tap("share_choice_${reader.id}")
            tap("share_review")
            assertNull(shares.openSession(reader, false, false, emptySet()))
            tap("share_confirm")
            compose.waitUntil(10_000) { vm.catalog.value?.receivedBy(reader.id.toString())?.size == 1 }
            val session = requireNotNull(shares.openSession(reader, false, false, emptySet()))
            assertEquals(listOf(memory.id), session.entries.map { it.id })
            compose.runOnIdle { stack.add(Screen.SharedMemories()) }
            tap("share_map")
            compose.onNodeWithTag("share_name").assertDoesNotExist()
            tap("share_map_entry_${memory.id}")
            compose.onNodeWithText("Keep private").assertDoesNotExist()
            compose.onNodeWithText(context.getString(R.string.shared_memory_map_readers, reader.name))
                .performScrollTo().assertIsDisplayed()
            val library = vm.catalog.value!!.libraries.single()
            tap("share_map_library_${memory.id}_${library.id}")
            val none = context.getString(R.string.shared_memory_map_none)
            compose.onNodeWithText(context.getString(R.string.shared_memory_map_retained, none))
                .performScrollTo().assertIsDisplayed()
            assertEquals(1, db.sharedMemoryDao().grants().size)
            compose.runOnIdle { stack.add(Screen.SharedMemories(reader.id.toString())) }
            tap("share_tab_2")
            compose.onNodeWithText("Updated fact").assertIsDisplayed()
            compose.onNodeWithText("Keep private").assertDoesNotExist()
            compose.runOnIdle { stack.add(Screen.SharedMemories(source.id.toString(), memory.id)) }
            compose.onNodeWithText(context.getString(R.string.shared_memory_revoke_all)).performScrollTo().performClick()
            tap("share_confirm")
            compose.waitUntil(10_000) { vm.catalog.value?.receivedBy(reader.id.toString())?.isEmpty() == true }
            assertNull(shares.openSession(reader, false, false, emptySet()))
            compose.runOnIdle { stack.add(Screen.SharedMemories()) }
            tap("share_map")
            compose.onNodeWithTag("share_map_entry_${memory.id}").assertDoesNotExist()
            compose.onNodeWithText(context.getString(R.string.shared_memory_no_entries)).assertIsDisplayed()
            assertEquals("Updated fact", repo.getMemoryInStore(source.id.toString(), memory.id)?.content)
        } finally {
            compose.runOnIdle { store.clear() }
            db.close()
        }
    }
}
