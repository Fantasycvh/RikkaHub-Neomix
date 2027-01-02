package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.*
import app.androidrik.rikkahub.data.db.AppDatabase
import app.androidrik.rikkahub.*
import app.androidrik.rikkahub.data.ai.*
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.MemoryRepository
import app.androidrik.rikkahub.ui.context.*
import app.androidrik.rikkahub.ui.pages.assistant.detail.*
import com.dokar.sonner.rememberToasterState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class RelationProposalDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private suspend fun pump(label: String, check: suspend () -> Boolean) {
        try { withTimeout(30_000) { while (!check()) { compose.mainClock.advanceTimeBy(64); delay(20) } } }
        catch (timeout: TimeoutCancellationException) { throw AssertionError("Timed out at $label", timeout) }
    }
    private fun clickTag(tag: String) {
        val node = compose.onNodeWithTag(tag)
        runCatching { node.performScrollTo() }; node.performClick(); compose.mainClock.advanceTimeBy(300)
    }

    @Test fun requireExplicitDisclosureAndAcceptOnlyFreshSuggestions() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        // Only this isolated verification package: a failed prior run may leave the crash-recovery gate set.
        val app = context.applicationContext as RikkaHubApp
        withContext(Dispatchers.Main) { app.resumeAfterCrashRecovery() }
        check(app.awaitBootReady(30_000))
        val koin = GlobalContext.get()
        val settings = koin.get<SettingsStore>().also { it.awaitLoaded() }
        val original = settings.settingsFlow.value
        val memoryRepo = koin.get<MemoryRepository>()
        val model = Model(modelId = "fixture-relations")
        val provider = ProviderSetting.OpenAI(
            baseUrl = "http://127.0.0.1:9/v1", apiKey = "unused", models = listOf(model))
        val assistant = Assistant(name = "仅本地验收", enableMemory = true, chatModelId = model.id)
        val store = assistant.memoryId()
        val viewModels = ViewModelStore()
        var activity: ActivityScenario<SketchTestHostActivity>? = null
        try {
            settings.update { original.copy(assistants = original.assistants + assistant,
                assistantId = assistant.id, providers = original.providers + provider) }
            val first = memoryRepo.createMemoryInStore(store, "周三参加面试")
            val other = memoryRepo.createMemoryInStore(store, "准备面试作品集")
            val third = memoryRepo.createMemoryInStore(store, "不公开的私人内容")
            val rows = listOf(first, other, third)
            val calls = AtomicInteger()
            val client = RelationProposalClient { target, system, payload ->
                calls.incrementAndGet()
                assertEquals(model.id, target.model.id)
                assertFalse(system.contains(first.content))
                assertTrue(payload.contains(first.content) && payload.contains(other.content))
                assertFalse(payload.contains(third.content) || payload.contains(first.id))
                """[{"from":"M1","to":"M2","type":"DEPENDS_ON","reason":"面试前要准备作品集",
                    "fromQuote":"参加面试","toQuote":"准备面试作品集"}]"""
            }
            val dao = koin.get<AppDatabase>().memoryRelationDao()
            val vm = koin.get<AssistantDetailVM> { parametersOf(assistant.id.toString()) }
            viewModels.put("relations", vm)
            val stack = mutableStateListOf<NavKey>(Screen.SettingScheduledTasks)
            val nav = Navigator(stack)
            withTimeout(30_000) { vm.settings.first { it.proposalTarget(store) != null } }
            val component = "${context.packageName}/app.androidrik.rikkahub.SketchTestHostActivity"
            android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation()
                .uiAutomation.executeShellCommand("am start -W -n $component")).use { it.readBytes() }
            activity = ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
            activity.onActivity { host -> host.setContent {
                val currentSettings by settings.settingsFlow.collectAsStateWithLifecycle()
                CompositionLocalProvider(LocalSettings provides currentSettings,
                    LocalToaster provides rememberToasterState(), LocalNavController provides nav) {
                    MaterialTheme { Surface(Modifier.fillMaxSize()) {
                        MemoryRelationView(store, rows, rows, vm, Modifier.fillMaxSize(), client) {}
                    } }
                }
            } }
            suspend fun request(expectedCalls: Int) {
                clickTag("memory_proposal_open")
                clickTag("memory_proposal_pick_${first.id}")
                clickTag("memory_proposal_pick_${other.id}")
                clickTag("memory_proposal_preview")
                assertEquals(expectedCalls, calls.get())
                clickTag("memory_proposal_send")
                pump("proposal shown") {
                    compose.onAllNodesWithTag("memory_proposal_accept").fetchSemanticsNodes().isNotEmpty()
                }
                assertEquals(expectedCalls + 1, calls.get())
                assertTrue(dao.list(store).isEmpty())
            }
            compose.waitForIdle()
            request(0)
            clickTag("memory_proposal_ignore")
            pump("ignored") { compose.onAllNodesWithText("本轮建议已处理。").fetchSemanticsNodes().isNotEmpty() }
            clickTag("memory_proposal_close")
            assertTrue(dao.list(store).isEmpty())
            request(1)
            val target = checkNotNull(vm.settings.value.proposalTarget(store))
            val input = rows.take(2).map { checkNotNull(ProposalInput.from(it)) }
            val review = vm.relations.propose(store, target, input, memoryRepo, client)
            val candidate = review.candidates.single()
            clickTag("memory_proposal_accept")
            pump("accepted") { dao.list(store).size == 1 }
            assertEquals(MemoryRelation(first.id, other.id, MemoryRelationType.DEPENDS_ON),
                dao.list(store).single().relation())
            assertFalse(vm.relations.accept(review, candidate))
            val more = listOf(input[0], checkNotNull(ProposalInput.from(third)))
            val stale = vm.relations.propose(store, target, more, memoryRepo, RelationProposalClient { _, _, _ ->
                """[{"from":"M1","to":"M2","type":"RELATED","reason":"仅用于过期验证",
                    "fromQuote":"参加面试","toQuote":"私人内容"}]"""
            })
            val expired = ProposalReview(store, target, more,
                android.os.SystemClock.elapsedRealtime() - PROPOSAL_TTL_MS, stale.candidates)
            assertFalse(vm.relations.accept(expired, expired.candidates.single()))
            val configured = settings.settingsFlow.value
            settings.update { it.copy(assistants = it.assistants.map { owner ->
                if (owner.id == assistant.id) owner.copy(useGlobalMemory = true) else owner
            }) }
            withTimeout(30_000) { settings.settingsFlow.first { it.proposalTarget(store) == null } }
            assertFalse(vm.relations.accept(stale, stale.candidates.single()))
            settings.update { configured }
            withTimeout(30_000) { settings.settingsFlow.first { it.proposalTarget(store) != null } }
            memoryRepo.updateMemoryInStore(store, third.id, "不再有效", third.importance,
                third.description, third.isAnchor, third.revision)
            assertFalse(vm.relations.accept(stale, stale.candidates.single()))
            assertEquals(1, dao.list(store).size)
        } finally {
            activity?.close()
            withContext(Dispatchers.Main) { viewModels.clear() }
            memoryRepo.deleteMemoriesOfAssistant(store)
            settings.update { original }
        }
    }
}
