package app.androidrik.rikkahub.ui.pages.chat

import android.content.Intent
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
import app.androidrik.rikkahub.data.ai.tools.*
import app.androidrik.rikkahub.data.datastore.*
import app.androidrik.rikkahub.data.files.GroupWorkspaceStore
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.service.*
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
class GroupShellDeviceTest {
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
    @Test fun isolatedSystemShellPipesLimitsPrivateDenialTimeoutAndCleanup() = runBlocking {
        val context = ready(); val client = GroupShellClient(context)
        val out = File(context.filesDir, "group-g06-shell").apply { mkdirs() }
        val records = mutableListOf<String>()
        suspend fun run(command: String, stdin: String = "", seconds: Int = 5): GroupShellResult =
            withTimeout(20_000) { client.execute(GroupShellRequest(command, stdin, seconds)) }.also {
                records += "$command\n$it"; File(out, "runtime.txt").writeText(records.joinToString("\n\n"))
            }
        val normal = run("id; cat | tr a-z A-Z; for i in 1 2 3; do printf \"%s \" \"\$i\"; done", "hello\n")
        assertEquals(normal.toString(), 0, normal.exitCode); assertTrue(normal.stdout.contains("HELLO")); assertTrue(normal.stdout.contains("1 2 3"))
        assertFalse(normal.stdout.contains("uid=${android.os.Process.myUid()}(")); assertTrue(normal.stdout.contains("isolated_app"))
        val secret = File(context.filesDir, "shell-private-canary").apply { writeText("SHELL_PRIVATE_CANARY") }
        try {
            val denied = run("cat '${secret.absolutePath}'; cat /proc/${android.os.Process.myPid()}/root${secret.absolutePath}; echo bad > /data/local/tmp/group-shell-denied")
            assertTrue(denied.exitCode != 0); assertFalse(denied.stdout.contains("SHELL_PRIVATE_CANARY"))
            assertEquals("SHELL_PRIVATE_CANARY", secret.readText())
        } finally { secret.delete() }
        val network = run("/system/bin/toybox nc -w 1 127.0.0.1 9 < /dev/null")
        assertTrue(network.exitCode != 0); assertTrue(network.stderr.contains("Permission denied") || network.stderr.contains("Operation not permitted"))
        val background = run("sleep 40 & echo \$!; echo done")
        assertEquals(0, background.exitCode); assertTrue(background.stdout.contains("done"))
        val child = background.stdout.lineSequence().first().trim().toInt()
        delay(300)
        val proc = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("ps -A -o PID,ARGS").use { fd ->
            java.io.FileInputStream(fd.fileDescriptor).bufferedReader().readText()
        }
        assertFalse(proc.lineSequence().any { it.trimStart().startsWith("$child ") })
        val timeout = run("echo begun; sleep 40; echo must-not-finish", seconds = 1)
        assertTrue(timeout.timedOut); assertFalse(timeout.stdout.contains("must-not-finish"))
        val huge = run("yes x | head -c 100000")
        assertTrue(huge.truncated); assertEquals(65536, huge.stdout.toByteArray().size)
        val invalid = run("printf '\\377'")
        assertFalse(invalid.utf8)
        fun processes() = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("ps -A -o PID,ARGS").use { fd ->
            java.io.FileInputStream(fd.fileDescriptor).bufferedReader().readText()
        }
        val marker = "shell_cancel_${Uuid.random().toString().replace("-", "")}"
        val cancelled = launch { client.execute(GroupShellRequest("sleep 40; : $marker", "", 60)) }
        withTimeout(10_000) { while (!processes().contains(marker)) delay(100) }
        val survivor = async { run("sleep 2; printf other-instance-survived") }
        val begun = System.currentTimeMillis()
        cancelled.cancelAndJoin()
        withTimeout(3000) { while (processes().contains(marker)) delay(100) }
        assertTrue(System.currentTimeMillis() - begun < 5000)
        assertEquals("other-instance-survived", survivor.await().stdout)
        assertEquals("262144", run("ulimit -d").stdout.trim())
        val deathMarker = "shell_death_${Uuid.random().toString().replace("-", "")}"
        val died = runCatching { run("kill -9 \$PPID; sleep 40; : $deathMarker") }
        assertTrue(died.isFailure)
        withTimeout(3000) { while (processes().contains(deathMarker)) delay(100) }
        assertEquals("after-stop", run("printf after-stop").stdout)
        File(out, "runtime.txt").writeText(records.joinToString("\n\n"))
        File(out, "runtime-passed").writeText("PASS real sh/pipes/loops; isolated UID/private/proc denial; network denied; orphan cleanup; timeout/output/UTF8; cancellation")
    }

    @Test fun groupShellUiApprovalOwnerFilesCasRevocationAndStop() = runBlocking {
        val context = ready(); val settings = GlobalContext.get().get<SettingsStore>(); val before = settings.settingsFlow.value
        val chat = GlobalContext.get().get<ChatService>(); val files = GroupWorkspaceStore(File(context.filesDir, "workspaces"))
        val fixture = GroupSkillDeviceTest.Fixture(); val out = File(context.filesDir, "group-g06-shell").apply { mkdirs() }
        val model = Model(modelId = "group-shell-fixture", abilities = listOf(ModelAbility.TOOL), contextLength = 64000)
        val provider: ProviderSetting = ProviderSetting.OpenAI(name = "Shell loopback", apiKey = "fixture-only", baseUrl = "http://127.0.0.1:${fixture.port}/v1", models = listOf(model))
        val a = Assistant(name = "Shell甲", chatModelId = model.id, streamOutput = false, systemPrompt = "GROUP_SKILL_PERSONA_A")
        val b = a.copy(id = Uuid.random(), name = "Shell乙", systemPrompt = "GROUP_SKILL_PERSONA_B")
        val permissions = GroupWorkspacePermission.entries.toSet()
        var id: Uuid? = null; var activity: ActivityScenario<RouteActivity>? = null; var expected: String? = null
        fun current() = chat.getConversationFlow(requireNotNull(id)).value
        suspend fun idle() = pump { chat.getGenerationJobStateFlow(requireNotNull(id)).first() == null }
        suspend fun send(stage: String) {
            fixture.stage = stage
            withContext(Dispatchers.Main) { chat.sendMessage(requireNotNull(id), listOf(UIMessagePart.Text("群 Shell $stage"))) }
            pump { current().pendingToolCalls.isNotEmpty() && chat.getGenerationJobStateFlow(requireNotNull(id)).first() == null }
        }
        fixture.customCall = { stage -> "group_shell" to buildJsonObject {
            put("command", if (stage.startsWith("running-")) "sleep 30; printf WRONG" else "tr a-z A-Z")
            put("stdin_path", "input.txt"); put("stdout_path", if (stage == "cas") "result.txt" else "$stage.txt")
            if (stage == "cas") put("expected_sha256", expected)
        } }
        try {
            settings.update { it.copy(providers = listOf(provider), assistants = listOf(a, b), assistantId = b.id, chatModelId = model.id,
                fastModelId = model.id, enableAutoTitle = false, enableSuggestion = false, autoCompressEnabled = false, fallbackChatModelId = null,
                retrySetting = RetrySetting(enabled = false)) }
            id = withContext(Dispatchers.Main) { chat.createGroupConversation("群 Shell 验收", listOf(a.id, b.id)) }; val groupId = requireNotNull(id)
            chat.writeGroupWorkspaceFile(groupId, "input.txt", "group_shell_public\n", null)
            activity = ActivityScenario.launch(Intent(context, RouteActivity::class.java).putExtra("conversationId", groupId.toString()))
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("group_workspace_open").fetchSemanticsNodes().isNotEmpty() }
            click("group_workspace_open"); click("group_workspace_enabled")
            permissions.forEach { click("group_workspace_allow_${it.name}"); click("group_workspace_member_${a.id}_${it.name}") }
            click("group_workspace_save_permissions"); pump { GroupWorkspacePermission.SHELL in current().groupChat!!.workspaceFor(a.id) }
            activity.close(); activity = null
            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(replyMode = GroupReplyMode.IN_ORDER))
            send("result"); assertFalse(files.list(groupId).any { it.path == "result.txt" })
            val pending = current().pendingToolCalls.single()
            assertEquals(a.id, current().currentMessages.last().groupSpeakerId)
            chat.updateGroupReplySelection(groupId, current().groupChat!!.copy(selectedSpeakerId = b.id))
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, pending.toolCallId, true) }; idle()
            assertEquals("GROUP_SHELL_PUBLIC\n", files.read(groupId, "result.txt").content)
            val requests = fixture.requests.filter { it["stage"]!!.jsonPrimitive.content == "result" }
            assertEquals(3, requests.size); assertTrue(requests[1].toString().contains("GROUP_SHELL_PUBLIC")); assertFalse(requests[2].toString().contains("GROUP_SHELL_PUBLIC"))
            assertTrue(requests[2]["payload"]!!.jsonObject["tools"]?.jsonArray.orEmpty().isEmpty())
            expected = files.read(groupId, "result.txt").sha256
            send("cas"); val cas = current().pendingToolCalls.single()
            files.write(groupId, "result.txt", "MANUAL_WINS", expected)
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, cas.toolCallId, true) }; idle()
            assertEquals("MANUAL_WINS", files.read(groupId, "result.txt").content)
            send("revoke"); val revoke = current().pendingToolCalls.single()
            chat.updateGroupWorkspacePermissions(groupId, true, permissions - GroupWorkspacePermission.SHELL, mapOf(a.id to permissions))
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, revoke.toolCallId, true) }; idle()
            assertFalse(files.list(groupId).any { it.path == "revoke.txt" })
            chat.updateGroupWorkspacePermissions(groupId, true, permissions, mapOf(a.id to permissions))
            send("running-revoke"); val runningRevoke = current().pendingToolCalls.single()
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, runningRevoke.toolCallId, true) }
            delay(900)
            val revokeStarted = System.currentTimeMillis()
            chat.updateGroupWorkspacePermissions(groupId, true, permissions - GroupWorkspacePermission.SHELL, mapOf(a.id to permissions))
            idle(); assertTrue(System.currentTimeMillis() - revokeStarted < 5000)
            assertFalse(files.list(groupId).any { it.path == "running-revoke.txt" })
            chat.updateGroupWorkspacePermissions(groupId, true, permissions, mapOf(a.id to permissions))
            send("running-stop"); val stop = current().pendingToolCalls.single()
            withContext(Dispatchers.Main) { chat.handleToolApproval(groupId, stop.toolCallId, true) }
            delay(900); withContext(Dispatchers.Main) { chat.stopGeneration(groupId) }; idle()
            assertFalse(files.list(groupId).any { it.path == "running-stop.txt" })
            File(out, "conversation-id").writeText(groupId.toString())
            File(out, "group-passed").writeText("PASS UI dual Shell grant; approval/speaker binding; real stdin/stdout; member result isolation; CAS/revoke/stop")
        } finally {
            id?.let { withContext(Dispatchers.Main) { chat.stopGeneration(it) } }; fixture.close(); activity?.close(); settings.update { before }
            File(out, "requests.json").writeText(JsonArray(fixture.requests.toList()).toString())
        }
    }

    @Test fun coldRestartRetainsShellPermissionAndCommittedFiles() = runBlocking {
        val context = ready(); val out = File(context.filesDir, "group-g06-shell")
        val id = Uuid.parse(File(out, "conversation-id").readText())
        val conversation = requireNotNull(GlobalContext.get().get<ConversationRepository>().getConversationById(id))
        val group = requireNotNull(conversation.groupChat)
        assertTrue(GroupWorkspacePermission.SHELL in group.workspacePermissions)
        assertTrue(GroupWorkspacePermission.SHELL in group.workspaceFor(group.members.first().assistantId))
        val files = GroupWorkspaceStore(File(context.filesDir, "workspaces"))
        assertEquals("MANUAL_WINS", files.read(id, "result.txt").content)
        assertFalse(files.list(id).any { it.path.startsWith("running-") })
        File(out, "restart-passed").writeText("PASS cold restart retained Shell grants and committed files, no stopped/revoked output")
    }
}
