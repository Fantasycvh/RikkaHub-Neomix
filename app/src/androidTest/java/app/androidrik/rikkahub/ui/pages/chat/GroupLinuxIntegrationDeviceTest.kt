package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
import android.os.ParcelFileDescriptor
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
import app.androidrik.rikkahub.data.files.*
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.service.GroupLinuxRequest
import app.androidrik.rikkahub.service.GroupLinuxRuntime
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import kotlin.uuid.Uuid

@RunWith(AndroidJUnit4::class)
class GroupLinuxIntegrationDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private suspend fun ready() = InstrumentationRegistry.getInstrumentation().targetContext.also {
        check(it.packageName == "app.androidrik.rikkahub.nativeverification.debug")
        check((it.applicationContext as RikkaHubApp).awaitBootReady(30_000))
        GlobalContext.get().get<SettingsStore>().awaitLoaded()
    }
    private suspend fun pump(timeoutMs: Long = 45_000, predicate: suspend () -> Boolean) = withTimeout(timeoutMs) {
        while (!predicate()) { compose.mainClock.advanceTimeBy(64); delay(10) }
    }
    private fun back() {
        ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent 4")).use { it.readBytes() }
    }
    private fun click(tag: String) {
        val node = compose.onNodeWithTag(tag)
        runCatching { node.performScrollTo() }
        node.performClick(); compose.mainClock.advanceTimeBy(300)
    }

    @Test fun installerRejectsSymlinkMappingsAndRepairsSafely() = runBlocking {
        val context = ready()
        val catalog = GlobalContext.get().get<GroupLinuxImageStore>().states().map { it.entry }
        val base = File(context.cacheDir, "linux-installer-links-${Uuid.random()}").apply { mkdirs() }
        val outside = File(base, "outside").apply { mkdirs() }
        val root = File(base, "images")
        try {
            android.system.Os.symlink(outside.absolutePath, root.absolutePath)
            assertTrue(runCatching { GroupLinuxImageStore(root, catalog) }.isFailure)
            root.delete()
            val store = GroupLinuxImageStore(root, catalog)
            val image = store.install(context.assets.open("linux-test/image.rklinux.zip"))
            val directory = File(root, image.fingerprint)
            val asset = File(directory, "v86.wasm")
            val target = File(outside, "keep.wasm").apply { writeBytes(asset.readBytes()) }
            asset.delete(); android.system.Os.symlink(target.absolutePath, asset.absolutePath)
            assertEquals(LinuxImageStatus.CORRUPT, store.states().single().status)
            store.install(context.assets.open("linux-test/image.rklinux.zip"))
            assertEquals(LinuxImageStatus.READY, store.states().single().status)
            assertTrue(target.isFile)
            store.remove(image.fingerprint)
            android.system.Os.symlink(outside.absolutePath, directory.absolutePath)
            assertEquals(LinuxImageStatus.CORRUPT, store.states().single().status)
            store.install(context.assets.open("linux-test/image.rklinux.zip"))
            assertEquals(LinuxImageStatus.READY, store.states().single().status)
            assertTrue(target.isFile)
            store.remove(image.fingerprint)
        } finally { base.deleteRecursively() }
    }

    @Test fun imageUiGroupApprovalFilesRevocationAndDiscussionTimeout() = runBlocking {
        val context = ready()
        val chat = GlobalContext.get().get<ChatService>()
        val images = GlobalContext.get().get<GroupLinuxImageStore>()
        val settings = GlobalContext.get().get<SettingsStore>()
        val before = settings.settingsFlow.value
        val fixture = GroupSkillDeviceTest.Fixture()
        val output = File(context.filesDir, "group-linux-integration").apply { mkdirs() }
        File(output, "group-passed").delete()
        val image = images.states().single().entry
        images.remove(image.fingerprint)
        assertTrue(runCatching { images.install(context.assets.open("linux-test/image.rklinux.zip").use { it.readBytes().copyOf(1024) }.inputStream()) }.isFailure)
        assertEquals(LinuxImageStatus.MISSING, images.states().single().status)
        chat.installGroupLinuxImage(context.assets.open("linux-test/image.rklinux.zip"))
        val model = Model(modelId = "group-linux-fixture", abilities = listOf(ModelAbility.TOOL), contextLength = 64_000)
        val provider = ProviderSetting.OpenAI(name = "Linux loopback", apiKey = "fixture-only", baseUrl = "http://127.0.0.1:${fixture.port}/v1", models = listOf(model))
        val a = Assistant(name = "Linux甲", chatModelId = model.id, streamOutput = false, enableMemory = false, systemPrompt = "GROUP_SKILL_PERSONA_A")
        val b = a.copy(id = Uuid.random(), name = "Linux乙", systemPrompt = "GROUP_SKILL_PERSONA_B")
        var id: Uuid? = null
        var activity: ActivityScenario<RouteActivity>? = null
        var hash: String? = null
        fun current() = chat.getConversationFlow(requireNotNull(id)).value
        fun latestTool() = current().currentMessages.flatMap { it.getTools() }.last { it.toolName == "group_linux" }
        suspend fun idle(timeoutMs: Long = 180_000) = pump(timeoutMs) { chat.getGenerationJobStateFlow(requireNotNull(id)).first() == null }
        suspend fun send(stage: String) {
            fixture.stage = stage
            withContext(Dispatchers.Main) { chat.sendMessage(requireNotNull(id), listOf(UIMessagePart.Text("Linux fixture $stage"))) }
            pump { current().pendingToolCalls.isNotEmpty() && chat.getGenerationJobStateFlow(requireNotNull(id)).first() == null }
        }
        val permissions = setOf(GroupWorkspacePermission.READ, GroupWorkspacePermission.WRITE, GroupWorkspacePermission.LINUX)
        suspend fun grant(value: Boolean) = chat.updateGroupWorkspacePermissions(requireNotNull(id), true,
            if (value) permissions else permissions - GroupWorkspacePermission.LINUX,
            mapOf(a.id to permissions, b.id to emptySet()))
        fixture.customCall = { stage -> "group_linux" to buildJsonObject {
            put("command", "python3 -c 'import sys,json,ssl,sqlite3,pathlib; pathlib.Path(\"/workspace/guest-marker\").write_text(\"old\"); print(json.dumps({\"answer\":42,\"text\":sys.stdin.read()},ensure_ascii=False))'")
            put("stdin_path", "input.txt"); put("stdout_path", if (stage == "success" || stage == "conflict") "result.txt" else "$stage.txt")
            hash?.takeIf { stage == "conflict" }?.let { put("expected_sha256", it) }
        } }
        try {
            settings.update { it.copy(providers = listOf(provider), assistants = listOf(a, b), assistantId = a.id,
                chatModelId = model.id, fastModelId = model.id, fallbackChatModelId = null, enableAutoTitle = false,
                enableSuggestion = false, autoCompressEnabled = false, retrySetting = RetrySetting(enabled = false)) }
            id = withContext(Dispatchers.Main) { chat.createGroupConversation("Linux安装与执行验收", listOf(a.id, b.id)).also { chat.ensureConversationLoaded(it) } }
            val groupId = requireNotNull(id)
            activity = ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", groupId.toString()))
            pump { runCatching { compose.onAllNodesWithTag("group_workspace_open").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false) }
            click("group_workspace_open")
            click("group_linux_images_open")
            pump { compose.onAllNodesWithTag("group_linux_images_sheet").fetchSemanticsNodes().isNotEmpty() }
            pump { runCatching { compose.onNodeWithTag("group_linux_select_${image.fingerprint}").assertIsEnabled(); true }.getOrDefault(false) }
            click("group_linux_select_${image.fingerprint}")
            pump { current().groupChat!!.linuxImageId == image.fingerprint }
            back()
            pump { runCatching { compose.onAllNodesWithTag("group_linux_images_sheet").fetchSemanticsNodes().isEmpty() }.getOrDefault(false) }
            click("group_workspace_open")
            click("group_workspace_enabled")
            for (permission in permissions) {
                click("group_workspace_allow_${permission.name}")
                click("group_workspace_member_${a.id}_${permission.name}")
            }
            click("group_workspace_save_permissions")
            pump { current().groupChat!!.workspaceFor(a.id).containsAll(permissions) }
            assertFalse(GroupWorkspacePermission.LINUX in current().groupChat!!.workspaceFor(b.id))
            back()
            chat.writeGroupWorkspaceFile(groupId, "input.txt", "公开中文输入", null)
            val other = withContext(Dispatchers.Main) { chat.createGroupConversation("Linux另群隔离", listOf(a.id, b.id)) }
            chat.writeGroupWorkspaceFile(other, "private.txt", "OTHER_GROUP_PRIVATE_CANARY", null)

            send("denied")
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, latestTool().toolCallId, false) }
            idle(); assertFalse(chat.listGroupWorkspaceFiles(groupId).any { it.path == "denied.txt" })

            send("before-revoke"); grant(false)
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, latestTool().toolCallId, true) }
            idle()
            File(output, "before-revoke-result.json").writeText(JsonInstant.encodeToString(latestTool()))
            assertTrue("Revoked tool must have a terminal result: ${latestTool()}", latestTool().isExecuted)
            val rejection = latestTool().output.toString()
            assertTrue(rejection, rejection.contains("已撤销") || rejection.contains("not available"))
            assertFalse(chat.listGroupWorkspaceFiles(groupId).any { it.path == "before-revoke.txt" })
            assertEquals(0, images.states().single().activeUses)
            grant(true)

            send("success")
            assertEquals("群 Linux / Python", latestTool().metadata?.get("groupLinuxLabel")?.jsonPrimitive?.content)
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, latestTool().toolCallId, true) }
            idle()
            val saved = chat.readGroupWorkspaceFile(groupId, "result.txt")
            assertTrue(saved.content.contains("公开中文输入")); assertTrue(saved.content.contains("42"))
            assertFalse(saved.content.contains("OTHER_GROUP_PRIVATE_CANARY"))
            assertEquals("OTHER_GROUP_PRIVATE_CANARY", chat.readGroupWorkspaceFile(other, "private.txt").content)
            hash = saved.sha256

            send("conflict")
            chat.writeGroupWorkspaceFile(groupId, "result.txt", "MANUAL_WINS", hash)
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, latestTool().toolCallId, true) }
            idle(); assertEquals("MANUAL_WINS", chat.readGroupWorkspaceFile(groupId, "result.txt").content)

            send("live-revoke")
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, latestTool().toolCallId, true) }
            pump { images.states().single().activeUses > 0 }
            assertTrue(runCatching { images.remove(image.fingerprint) }.isFailure)
            val revokeStart = android.os.SystemClock.elapsedRealtime()
            grant(false); idle(15_000)
            assertTrue(android.os.SystemClock.elapsedRealtime() - revokeStart < 10_000)
            assertEquals(0, images.states().single().activeUses)
            assertFalse(chat.listGroupWorkspaceFiles(groupId).any { it.path == "live-revoke.txt" }); grant(true)

            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(replyMode = GroupReplyMode.ROUND_ROBIN,
                discussion = GroupDiscussionConfig(roundRobinCycles = 1, budget = GroupDiscussionBudget(maxDurationSeconds = 15))))
            send("duration")
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, latestTool().toolCallId, true) }
            idle(30_000)
            assertEquals(GroupDiscussionStopReason.DURATION_LIMIT_REACHED, chat.observeGroupDiscussionState(groupId).value?.stopReason)
            assertEquals(0, images.states().single().activeUses)
            assertFalse(chat.listGroupWorkspaceFiles(groupId).any { it.path == "duration.txt" })
            File(output, "conversation-id").writeText(groupId.toString())
            File(output, "image-id").writeText(image.fingerprint)
            File(output, "group-passed").writeText("PASS image verify/install/UI select; UI dual Linux grants; approval deny; real Python UTF8 stdin/stdout/CAS; group isolation; before/live revoke; active removal blocked; G07 active deadline")
        } catch (failure: Throwable) {
            id?.let { File(output, "failure-conversation.json").writeText(JsonInstant.encodeToString(current())) }
            File(output, "failure-errors.txt").writeText(chat.errors.value.filter { it.conversationId == id }.joinToString("\n"))
            throw failure
        } finally {
            id?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }
            fixture.close(); activity?.close(); settings.update { before }
            File(output, "requests.json").writeText(JsonArray(fixture.requests.toList()).toString())
        }
    }

    @Test fun runtimeBoundsFreshFilesAndForcedStop() = runBlocking {
        val context = ready(); val images = GlobalContext.get().get<GroupLinuxImageStore>(); val runtime = GlobalContext.get().get<GroupLinuxRuntime>()
        val image = images.install(context.assets.open("linux-test/image.rklinux.zip"))
        val command = "python3 -c 'import os,sys; assert not os.path.exists(\"/workspace/guest-marker\"); sys.stderr.write(\"FRESH_OK\"); sys.stderr.flush(); sys.stderr.buffer.write(b\"\\xff\"); sys.stderr.flush(); sys.stdout.buffer.write(b\"x\"*70000); sys.stdout.flush(); exec(\"while True: pass\")'"
        val result = withTimeout(200_000) { runtime.execute(GroupLinuxRequest(image.fingerprint, command, "", 30)) }
        assertTrue(result.timedOut); assertTrue(result.truncated); assertFalse(result.utf8)
        assertEquals(65536, result.stdout.toByteArray().size); assertTrue(result.stderr.contains("FRESH_OK"))
        val running = launch { runtime.execute(GroupLinuxRequest(image.fingerprint, "while :; do :; done", "", 120)) }
        pump { images.states().single().activeUses > 0 }
        val start = android.os.SystemClock.elapsedRealtime()
        running.cancelAndJoin()
        assertTrue(android.os.SystemClock.elapsedRealtime() - start < 5_000)
        assertEquals(0, images.states().single().activeUses)
        File(context.filesDir, "group-linux-integration/runtime-passed").apply { parentFile?.mkdirs() }
            .writeText("PASS fresh guest; stdout cap; invalid UTF8; guest timeout; active cancellation and image lease release")
    }

    @Test fun coldRestartKeepsImageSelectionWithoutAutoExecution() = runBlocking {
        val context = ready(); val output = File(context.filesDir, "group-linux-integration")
        val id = Uuid.parse(File(output, "conversation-id").readText())
        val expected = File(output, "image-id").readText()
        val conversation = requireNotNull(GlobalContext.get().get<ConversationRepository>().getConversationById(id))
        assertEquals(expected, conversation.groupChat!!.linuxImageId)
        assertTrue(GroupWorkspacePermission.LINUX in conversation.groupChat!!.workspaceFor(conversation.groupChat!!.members.first().assistantId))
        assertEquals(LinuxImageStatus.READY, GlobalContext.get().get<GroupLinuxImageStore>().states().single().status)
        withContext(Dispatchers.Main) { GlobalContext.get().get<ChatService>().ensureConversationLoaded(id) }
        assertEquals("MANUAL_WINS", GlobalContext.get().get<ChatService>().readGroupWorkspaceFile(id, "result.txt").content)
        assertNull(GlobalContext.get().get<ChatService>().observeGroupDiscussionState(id).value)
        File(output, "restart-passed").writeText("PASS cold restart retained image fingerprint, grants and committed group files; no automatic discussion execution")
    }
}
