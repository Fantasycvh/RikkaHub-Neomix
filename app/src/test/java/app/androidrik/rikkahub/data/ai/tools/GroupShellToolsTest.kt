package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.provider.*
import app.androidrik.ai.ui.*
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.data.files.GroupWorkspaceStore
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.uuid.Uuid

class GroupShellToolsTest {
    @get:Rule val temp = TemporaryFolder()
    private val a = GroupChatMember(Uuid.random(), "A", workspacePermissions = GroupWorkspacePermission.entries.toSet())
    private val b = GroupChatMember(Uuid.random(), "B")
    private val group = GroupChatConfig(listOf(a, b), workspaceEnabled = true, workspacePermissions = a.workspacePermissions)
    private var c = Conversation.ofId(Uuid.random(), a.assistantId).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))
    private var exists = true
    private val ctx get() = GroupChatContext(a, listOf(a, b), conversationId = c.id, workspaceEnabled = true, workspacePermissions = a.workspacePermissions)
    private val access = GroupToolAccess({ c }, { error("No private memory") }, exists = { exists })
    private fun args(source: String? = null, destination: String? = "out.txt", hash: String? = null) = buildJsonObject {
        put("command", "tr a-z A-Z"); source?.let { put("stdin_path", it) }; destination?.let { put("stdout_path", it) }; hash?.let { put("expected_sha256", it) }
    }
    private suspend fun rejected(action: suspend () -> Unit) {
        try { action(); fail("Must fail closed") } catch (_: IllegalArgumentException) { }
    }
    @Test fun approvedShellUsesOnlyGroupInputAndCasOutput() = runBlocking {
        val files = GroupWorkspaceStore(temp.newFolder()); files.write(c.id, "in.txt", "public", null)
        val tool = createGroupShellTools(ctx, access, files) { request ->
            assertEquals("public", request.stdin); assertEquals(15, request.timeoutSeconds)
            GroupShellResult(0, request.stdin.uppercase(), "")
        }.single()
        assertTrue(tool.needsApproval(args())); assertFalse(tool.concurrentSafe); assertNull(tool.resourceAccess)
        tool.execute(args("in.txt")); assertEquals("PUBLIC", files.read(c.id, "out.txt").content)
        rejected { tool.execute(args("in.txt")) }
        rejected { tool.execute(args("../private")) }
        val prior = files.read(c.id, "out.txt")
        val conflict = createGroupShellTools(ctx, access, files) {
            files.write(c.id, "out.txt", "manual", prior.sha256); GroupShellResult(0, "overwrite", "")
        }.single()
        rejected { conflict.execute(args(hash = prior.sha256)) }; assertEquals("manual", files.read(c.id, "out.txt").content)
    }
    @Test fun failureTimeoutTruncationAndInvalidUtf8NeverSavePartialOutput() = runBlocking {
        val files = GroupWorkspaceStore(temp.newFolder())
        for (result in listOf(GroupShellResult(1, "partial", "failed"), GroupShellResult(0, "partial", "", truncated = true),
            GroupShellResult(0, "partial", "", timedOut = true), GroupShellResult(0, "replacement", "", utf8 = false))) {
            createGroupShellTools(ctx, access, files) { result }.single().execute(args())
            assertTrue(files.list(c.id).isEmpty())
        }
    }
    @Test fun everyPermissionIsRequiredAndRevocationCancelsRunningShell() = runBlocking {
        val files = GroupWorkspaceStore(temp.newFolder()); var invoked = false
        val tool = createGroupShellTools(ctx, access, files) { invoked = true; GroupShellResult(0, "", "") }.single()
        c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group.copy(workspacePermissions = setOf(GroupWorkspacePermission.SHELL))))
        rejected { tool.execute(args()) }; assertFalse(invoked)
        c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group)); exists = false
        rejected { tool.execute(args(destination = null)) }; assertFalse(invoked); exists = true
        val entered = CompletableDeferred<Unit>(); val stopped = CompletableDeferred<Unit>()
        val running = createGroupShellTools(ctx, access, files) {
            entered.complete(Unit); try { awaitCancellation() } finally { stopped.complete(Unit) }
        }.single()
        supervisorScope {
            val task = async { running.execute(args()) }
            entered.await(); c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group.copy(workspaceEnabled = false)))
            runCatching { task.await() }; withTimeout(2000) { stopped.await() }
        }
        assertTrue(files.list(c.id).isEmpty())
    }
    @Test fun shellOnlyHasNoFileToolsAndApprovalScopeCannotChangeOwners() {
        val shell = ctx.copy(workspacePermissions = setOf(GroupWorkspacePermission.SHELL))
        assertEquals(listOf("group_shell"), createGroupToolSegments(Settings(), shell, null).flatMap { it.tools }.map { it.name })
        assertTrue(createGroupShellTools(ctx.copy(workspaceEnabled = false), access, null, null).isEmpty())
        val stamped = stampGroupToolEvidence(UIMessagePart.Tool(toolCallId = "call", toolName = "group_shell", input = "{}"), ctx)
        restoreGroupToolEvidence(stamped, ctx)
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(stamped, ctx.copy(speaker = b)) }
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(stamped, ctx.copy(conversationId = Uuid.random())) }
    }
    @Test fun queueAndImportNeverGrantNewShellAccess() {
        val model = Model(modelId = "fixture", abilities = listOf(ModelAbility.TOOL))
        val settings = Settings(assistants = listOf(Assistant(id = a.assistantId, chatModelId = model.id), Assistant(id = b.assistantId)),
            providers = listOf(ProviderSetting.OpenAI(models = listOf(model))), chatModelId = model.id)
        val noShell = group.copy(workspacePermissions = setOf(GroupWorkspacePermission.READ, GroupWorkspacePermission.WRITE))
        val queued = noShell.captureParameters(settings, a.assistantId)
        assertFalse(GroupWorkspacePermission.SHELL in group.resolveMember(settings, a.assistantId, queued).assistant.groupChatContext!!.workspacePermissions)
        val imported = c.remapForImport(a.assistantId)
        assertTrue(imported.groupChat!!.workspacePermissions.isEmpty()); assertTrue(imported.groupChat!!.members.all { it.workspacePermissions.isEmpty() })
    }
}
