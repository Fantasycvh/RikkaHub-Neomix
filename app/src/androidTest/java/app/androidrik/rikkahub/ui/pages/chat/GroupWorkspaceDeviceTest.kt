package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import android.graphics.Bitmap
import android.system.Os
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.RouteActivity
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.files.GroupWorkspaceStore
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class GroupWorkspaceDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private suspend fun ready(): android.content.Context {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((context.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        GlobalContext.get().get<SettingsStore>().awaitLoaded(); return context
    }
    private suspend fun pump(test: suspend () -> Boolean) = withTimeout(45_000) { while (!test()) { compose.mainClock.advanceTimeBy(64); delay(10) } }
    private fun click(tag: String) {
        val node = compose.onNodeWithTag(tag).performScrollTo().assertIsEnabled()
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle(); node.performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(400); compose.waitForIdle()
    }

    @Test fun independentGroupFilesUiApprovalCasIsolationExportAndDeletion() = runBlocking {
        val context = ready(); val store = GlobalContext.get().get<SettingsStore>(); val before = store.settingsFlow.value
        val chat = GlobalContext.get().get<ChatService>(); val repo = GlobalContext.get().get<ConversationRepository>()
        val files = GroupWorkspaceStore(File(context.filesDir, "workspaces")); val fixture = GroupSkillDeviceTest.Fixture()
        val out = File(context.filesDir, "group-g06-workspace").apply { mkdirs() }
        val privateWorkspace = GlobalContext.get().get<WorkspaceRepository>().create("private-${Uuid.random()}")
        val privateFile = File(context.filesDir, "workspaces/${privateWorkspace.root}/files/private.txt").apply { parentFile!!.mkdirs(); writeText("GROUP_WORKSPACE_PRIVATE_CANARY") }
        val model = Model(modelId = "group-workspace-fixture", abilities = listOf(ModelAbility.TOOL), contextLength = 64000)
        val provider: ProviderSetting = ProviderSetting.OpenAI(name = "Group files loopback", apiKey = "fixture-only", baseUrl = "http://127.0.0.1:${fixture.port}/v1", models = listOf(model))
        val a = Assistant(name = "文件甲", chatModelId = model.id, streamOutput = false, systemPrompt = "GROUP_SKILL_PERSONA_A", workspaceId = Uuid.parse(privateWorkspace.id))
        val b = a.copy(id = Uuid.random(), name = "文件乙", systemPrompt = "GROUP_SKILL_PERSONA_B")
        val permissions = setOf(GroupWorkspacePermission.READ, GroupWorkspacePermission.WRITE); var expected = ""
        var id: Uuid? = null; var second: Uuid? = null; var activity: ActivityScenario<RouteActivity>? = null
        fun current() = chat.getConversationFlow(requireNotNull(id)).value
        suspend fun idle() = pump { chat.getGenerationJobStateFlow(requireNotNull(id)).first() == null }
        suspend fun send(stage: String, pending: Boolean = false) {
            fixture.stage = stage
            withContext(Dispatchers.Main) { chat.sendMessage(requireNotNull(id), listOf(UIMessagePart.Text("群文件 $stage"))) }
            if (pending) pump { current().pendingToolCalls.isNotEmpty() && chat.getGenerationJobStateFlow(requireNotNull(id)).first() == null }
            else idle()
        }
        fun clearErrors() = chat.errors.value.filter { it.conversationId == id }.forEach { chat.dismissError(it.id) }
        fixture.customCall = { stage -> "group_workspace" to buildJsonObject {
            put("action", when (stage) { "read", "foreign" -> "read"; "edit" -> "edit"; else -> "write" })
            put("path", when (stage) { "revoke" -> "revoked.md"; "stop" -> "stopped.md"; else -> "notes/model.md" })
            put("content", "GROUP_WORKSPACE_MODEL_FILE")
            if (stage == "edit") { put("expected_sha256", expected); put("old_text", "GROUP_WORKSPACE_MODEL_FILE"); put("new_text", "MODEL_EDIT") }
        } }
        try {
            store.update { it.copy(providers = listOf(provider), assistants = listOf(a, b), assistantId = b.id, chatModelId = model.id,
                fastModelId = model.id, enableAutoTitle = false, enableSuggestion = false, autoCompressEnabled = false, fallbackChatModelId = null,
                retrySetting = RetrySetting(enabled = false)) }
            id = withContext(Dispatchers.Main) { chat.createGroupConversation("独立群工作区验收", listOf(a.id, b.id)) }
            val groupId = requireNotNull(id)
            second = withContext(Dispatchers.Main) { chat.createGroupConversation("另一个文件群", listOf(a.id, b.id)) }
            activity = ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", groupId.toString()))
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("group_workspace_open").fetchSemanticsNodes().isNotEmpty() }
            click("group_workspace_open"); click("group_workspace_enabled")
            permissions.forEach { click("group_workspace_allow_${it.name}"); click("group_workspace_member_${a.id}_${it.name}") }
            click("group_workspace_save_permissions"); pump { current().groupChat!!.workspaceEnabled }
            click("group_workspace_new")
            compose.onNodeWithTag("group_workspace_path").performScrollTo().performTextReplacement("notes/user.md")
            compose.onNodeWithTag("group_workspace_content").performScrollTo().performTextReplacement("USER_PUBLIC_FILE")
            File(out, "editor.png").outputStream().use { requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it) }
            click("group_workspace_save_file"); pump { chat.listGroupWorkspaceFiles(groupId).size == 1 }
            activity.close(); activity = null
            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(replyMode = GroupReplyMode.IN_ORDER))
            send("write", true)
            val pending = current().pendingToolCalls.single()
            assertFalse(files.list(groupId).any { it.path == "notes/model.md" })
            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(selectedSpeakerId = b.id))
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, pending.toolCallId, true) }; idle()
            assertEquals("GROUP_WORKSPACE_MODEL_FILE", chat.readGroupWorkspaceFile(groupId, "notes/model.md").content)
            assertTrue(chat.listGroupWorkspaceFiles(requireNotNull(second)).isEmpty())
            val toolNames = fixture.requests.first()["payload"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }
            assertEquals(listOf("group_workspace"), toolNames)
            send("read")
            val read = fixture.requests.filter { it["stage"]!!.jsonPrimitive.content == "read" }
            assertEquals(3, read.size); assertTrue(read[1].toString().contains("GROUP_WORKSPACE_MODEL_FILE")); assertFalse(read[2].toString().contains("GROUP_WORKSPACE_MODEL_FILE"))
            expected = chat.readGroupWorkspaceFile(groupId, "notes/model.md").sha256
            send("edit", true); val edit = current().pendingToolCalls.single()
            chat.writeGroupWorkspaceFile(groupId, "notes/model.md", "MANUAL_WINS", expected)
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, edit.toolCallId, true) }; idle()
            assertEquals("MANUAL_WINS", files.read(groupId, "notes/model.md").content)
            send("revoke", true); val revoke = current().pendingToolCalls.single()
            chat.updateGroupWorkspacePermissions(groupId, true, setOf(GroupWorkspacePermission.READ), mapOf(a.id to permissions, b.id to emptySet()))
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, revoke.toolCallId, true) }; idle()
            assertFalse(files.list(groupId).any { it.path == "revoked.md" }); clearErrors()
            chat.updateGroupWorkspacePermissions(groupId, true, permissions, mapOf(a.id to permissions, b.id to emptySet()))
            send("stop", true); val stopped = current().pendingToolCalls.single()
            withContext(Dispatchers.Main) { chat.stopGeneration(groupId); chat.handleToolApproval(groupId, stopped.toolCallId, true) }; idle()
            assertFalse(files.list(groupId).any { it.path == "stopped.md" }); clearErrors()
            fixture.stage = "foreign"; withContext(Dispatchers.Main) { chat.requestGroupReply(groupId, b.id) }; idle()
            assertTrue(chat.errors.value.any { it.conversationId == groupId }); clearErrors()
            val link = File(context.filesDir, "workspaces/${GroupWorkspaceStore.rootName(groupId)}/files/outside-link")
            Os.symlink(privateFile.absolutePath, link.absolutePath)
            try { files.read(groupId, "outside-link"); fail("Symlink escape must fail") } catch (_: IllegalArgumentException) { } finally { link.delete() }
            assertEquals("GROUP_WORKSPACE_PRIVATE_CANARY", privateFile.readText())
            assertTrue(fixture.requests.none { it.toString().contains("GROUP_WORKSPACE_PRIVATE_CANARY") })
            val archive = ByteArrayOutputStream(); chat.exportGroupWorkspace(groupId, archive)
            val exported = linkedMapOf<String, String>()
            ZipInputStream(archive.toByteArray().inputStream()).use { zip -> var entry = zip.nextEntry
                while (entry != null) { exported[entry.name] = zip.readBytes().decodeToString(); entry = zip.nextEntry } }
            assertEquals(mapOf("notes/model.md" to "MANUAL_WINS", "notes/user.md" to "USER_PUBLIC_FILE"), exported)
            File(out, "export.zip").writeBytes(archive.toByteArray())
            val saved = repo.getConversationById(groupId)!!; val imported = saved.remapForImport(b.id)
            repo.insertConversation(imported); withContext(Dispatchers.Main) { chat.ensureConversationLoaded(imported.id) }
            assertFalse(imported.groupChat!!.workspaceEnabled); assertTrue(chat.listGroupWorkspaceFiles(imported.id).isEmpty())
            val otherId = requireNotNull(second); chat.writeGroupWorkspaceFile(otherId, "undo.md", "UNDO_FILE", null)
            val other = repo.getConversationById(otherId)!!
            repo.deleteConversation(other, deleteFiles = false); assertEquals("UNDO_FILE", files.read(otherId, "undo.md").content)
            repo.insertConversation(other); repo.deleteConversationFiles(other)
            assertEquals("UNDO_FILE", files.read(otherId, "undo.md").content)
            repo.deleteConversation(other, deleteFiles = true); assertTrue(files.list(otherId).isEmpty())
            assertEquals(2, files.list(groupId).size); assertEquals("GROUP_WORKSPACE_PRIVATE_CANARY", privateFile.readText())
            File(out, "conversation.json").writeText(JsonInstant.encodeToString(saved))
            File(out, "passed").writeText("PASS independent file UI/store; approval/owner/read projection/CAS/revoke/stop; private/group/symlink isolation; ZIP; import empty; undo/delete")
        } catch (e: Throwable) {
            runCatching { File(out, "failure.png").outputStream().use { requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()).compress(Bitmap.CompressFormat.PNG, 100, it) } }; throw e
        } finally {
            id?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            second?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            fixture.close(); activity?.close(); store.update { before }
            File(out, "requests.json").writeText(JsonArray(fixture.requests.toList()).toString())
        }
    }

    @Test fun coldRestartKeepsGroupFilesAndPermissions() = runBlocking {
        val context = ready(); val out = File(context.filesDir, "group-g06-workspace")
        val saved = JsonInstant.decodeFromString<Conversation>(File(out, "conversation.json").readText())
        val chat = GlobalContext.get().get<ChatService>()
        withContext(Dispatchers.Main) { chat.ensureConversationLoaded(saved.id) }
        assertEquals(saved.groupChat, chat.getConversationFlow(saved.id).value.groupChat)
        assertEquals("MANUAL_WINS", chat.readGroupWorkspaceFile(saved.id, "notes/model.md").content)
        assertEquals("USER_PUBLIC_FILE", chat.readGroupWorkspaceFile(saved.id, "notes/user.md").content)
        File(out, "restart-passed").writeText("PASS cold process retained conversation-owned files, versions and grants")
    }
}
