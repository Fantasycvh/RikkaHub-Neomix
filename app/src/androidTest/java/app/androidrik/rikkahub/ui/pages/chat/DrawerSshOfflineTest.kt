package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.rikkahub.IM_MODE_PREFERENCE
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.awaitLoaded
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.SshWorkspaceDraft
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.hooks.readBooleanPreference
import app.androidrik.rikkahub.ui.hooks.writeBooleanPreference
import com.dokar.sonner.rememberToasterState
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent
import kotlin.uuid.Uuid

/** Discussion #11. A loopback peer closes each SSH handshake without receiving credentials. */
@RunWith(AndroidJUnit4::class)
class DrawerSshOfflineTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private class OfflineSshPeer : AutoCloseable {
        private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        private val connections = LinkedBlockingQueue<Unit>()
        val port: Int get() = server.localPort

        private val acceptThread = Thread({
            while (!server.isClosed) {
                try {
                    server.accept().close()
                    connections.offer(Unit)
                } catch (_: IOException) {
                    if (server.isClosed) break
                }
            }
        }, "offline-ssh-peer-${server.localPort}").apply {
            isDaemon = true
            start()
        }

        fun hasConnection(): Boolean = connections.peek() != null

        fun consumeConnection() {
            assertNotNull("Expected an SSH connection attempt", connections.poll())
        }

        fun pollConnection(timeoutMs: Long): Unit? = connections.poll(timeoutMs, TimeUnit.MILLISECONDS)

        override fun close() {
            runCatching { server.close() }
            acceptThread.interrupt()
        }
    }

    private fun assertIdle(peer: OfflineSshPeer, windowMs: Long = 600) {
        val deadline = System.currentTimeMillis() + windowMs
        while (System.currentTimeMillis() < deadline) {
            rule.mainClock.advanceTimeBy(50)
            assertNull("Unexpected SSH connection attempt", peer.pollConnection(50))
        }
    }

    private fun awaitConnectionAndError(
        peer: OfflineSshPeer,
        failedText: String,
        timeoutMs: Long = 10_000,
    ) {
        rule.waitUntil(timeoutMs) { peer.hasConnection() }
        peer.consumeConnection()
        rule.waitUntil(timeoutMs) {
            rule.onAllNodesWithText(failedText).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun hiddenPanelIsIdleAndFailedListingRetryAndSearchStayInPanel() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue(runBlocking { (context.applicationContext as RikkaHubApp).awaitBootReady() })
        val repository = KoinJavaComponent.getKoin().get<WorkspaceRepository>()
        val failed = context.getString(R.string.workspace_detail_load_files_failed)
        val retry = context.getString(R.string.card_action_retry)
        val active = mutableStateOf(false)
        val query = mutableStateOf("")
        val navigator = Navigator(mutableListOf())

        OfflineSshPeer().use { peer ->
            val workspace = runBlocking {
                repository.saveSsh(
                    null,
                    SshWorkspaceDraft(
                        name = "drawer-offline-${peer.port}",
                        host = "127.0.0.1",
                        port = peer.port,
                        username = "test",
                        password = "unused",
                        remoteDir = "/workspace",
                    ),
                )
            }
            var scenario: ActivityScenario<SketchTestHostActivity>? = null
            try {
                scenario = ActivityScenario.launch(Intent(context, SketchTestHostActivity::class.java))
                scenario.onActivity { activity ->
                    activity.setContent {
                        CompositionLocalProvider(LocalToaster provides rememberToasterState()) {
                            MaterialTheme {
                                WorkspaceFilesPanel(
                                    workspaceId = workspace.id,
                                    active = active.value,
                                    path = "",
                                    onPathChange = {},
                                    searchQuery = query.value,
                                    onSearchChange = { query.value = it },
                                    navController = navigator,
                                )
                            }
                        }
                    }
                }
                rule.waitForIdle()
                assertIdle(peer)

                rule.runOnIdle { active.value = true }
                awaitConnectionAndError(peer, failed)
                assertIdle(peer)

                rule.onNodeWithText(retry).performClick()
                awaitConnectionAndError(peer, failed)
                assertIdle(peer)

                rule.runOnIdle { query.value = "file" }
                awaitConnectionAndError(peer, failed)
                assertIdle(peer)

                rule.runOnIdle {
                    active.value = false
                    query.value = "hidden"
                }
                assertIdle(peer)
            } finally {
                scenario?.close()
                runBlocking { repository.delete(workspace.id) }
            }
        }
    }

    @Test
    fun appStartupWithOfflineSshWorkspaceDoesNotConnectOrCrashAndFilesTabShowsRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        assertTrue(runBlocking { (context.applicationContext as RikkaHubApp).awaitBootReady(30_000) })

        val koin = KoinJavaComponent.getKoin()
        val store = koin.get<SettingsStore>()
        runBlocking { store.awaitLoaded() }
        val beforeSettings = store.settingsFlow.value
        val wasImMode = context.readBooleanPreference(IM_MODE_PREFERENCE, false)
        val workspaceRepo = koin.get<WorkspaceRepository>()
        val conversationRepo = koin.get<ConversationRepository>()
        val failed = context.getString(R.string.workspace_detail_load_files_failed)
        val retry = context.getString(R.string.card_action_retry)

        OfflineSshPeer().use { peer ->
            val workspace = runBlocking {
                workspaceRepo.saveSsh(
                    null,
                    SshWorkspaceDraft(
                        name = "startup-offline-${peer.port}",
                        host = "127.0.0.1",
                        port = peer.port,
                        username = "test",
                        password = "unused",
                        remoteDir = "/workspace",
                    ),
                )
            }
            val model = Model(modelId = "offline-ssh-drawer")
            val assistant = Assistant(
                name = "SshOfflineAssistant",
                chatModelId = model.id,
                workspaceId = Uuid.parse(workspace.id),
                enableMemory = false,
            )
            val direct = Conversation.ofId(Uuid.random(), assistant.id).copy(title = "SshOfflineStartup")
            var scenario: ActivityScenario<RouteActivity>? = null
            try {
                context.writeBooleanPreference(IM_MODE_PREFERENCE, false)
                runBlocking {
                    store.update {
                        it.copy(
                            providers = listOf(ProviderSetting.OpenAI(models = listOf(model))),
                            assistants = listOf(assistant),
                            assistantId = assistant.id,
                            chatModelId = model.id,
                            enableAutoTitle = false,
                            enableSuggestion = false,
                            autoCompressEnabled = false,
                        )
                    }
                    conversationRepo.insertConversation(direct)
                }

                scenario = ActivityScenario.launch(
                    Intent(context, RouteActivity::class.java)
                        .putExtra("conversationId", direct.id.toString()),
                )
                rule.waitUntil(30_000) {
                    rule.onAllNodesWithContentDescription("Messages").fetchSemanticsNodes().isNotEmpty()
                }
                assertIdle(peer, windowMs = 1_000)

                rule.onNodeWithContentDescription("Messages").performClick()
                rule.waitUntil(10_000) {
                    runCatching {
                        rule.onNodeWithTag("drawer_tab_chats").assertIsSelected()
                        true
                    }.getOrDefault(false)
                }
                assertIdle(peer, windowMs = 800)

                rule.onNodeWithTag("drawer_tab_files").performClick()
                awaitConnectionAndError(peer, failed)
                assertIdle(peer)

                rule.onNodeWithText(retry).performClick()
                awaitConnectionAndError(peer, failed)
                assertIdle(peer)

                rule.onNodeWithTag("drawer_tab_chats").performClick()
                rule.waitUntil(10_000) {
                    runCatching {
                        rule.onNodeWithTag("drawer_tab_chats").assertIsSelected()
                        true
                    }.getOrDefault(false)
                }
                assertIdle(peer)
            } finally {
                scenario?.close()
                runBlocking {
                    runCatching { conversationRepo.deleteConversation(direct) }
                    runCatching { workspaceRepo.delete(workspace.id) }
                    store.update { beforeSettings }
                }
                context.writeBooleanPreference(IM_MODE_PREFERENCE, wasImMode)
            }
        }
    }
}
