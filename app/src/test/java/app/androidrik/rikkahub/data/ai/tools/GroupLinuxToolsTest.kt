package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.ui.*
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.files.GroupWorkspaceStore
import app.androidrik.rikkahub.data.model.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.uuid.Uuid

class GroupLinuxToolsTest {
    @get:Rule val temporary = TemporaryFolder()
    private val image = "a".repeat(64)
    private val a = GroupChatMember(Uuid.random(), "A", workspacePermissions = GroupWorkspacePermission.entries.toSet())
    private val b = GroupChatMember(Uuid.random(), "B")
    private val group = GroupChatConfig(listOf(a, b), workspaceEnabled = true, workspacePermissions = a.workspacePermissions, linuxImageId = image)
    private var conversation = Conversation.ofId(Uuid.random(), a.assistantId).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))
    private var exists = true
    private val context get() = GroupChatContext(a, listOf(a, b), conversationId = conversation.id, workspaceEnabled = true,
        workspacePermissions = a.workspacePermissions, linuxImageId = image)
    private val access = GroupToolAccess({ conversation }, { error("No private memory") }, exists = { exists })
    private fun args(source: String? = null, destination: String? = "out.txt", hash: String? = null) = buildJsonObject {
        put("command", "python3 -c 'print(42)'")
        source?.let { put("stdin_path", it) }; destination?.let { put("stdout_path", it) }; hash?.let { put("expected_sha256", it) }
    }

    @Test fun linuxIsSeparatePermissionAndNeverLeaksFileTools() {
        val only = context.copy(workspacePermissions = setOf(GroupWorkspacePermission.LINUX))
        assertEquals(listOf("group_linux"), createGroupToolSegments(Settings(), only, null).flatMap { it.tools }.map { it.name })
        assertTrue(createGroupLinuxTools(context.copy(linuxImageId = null), access, null, null).isEmpty())
        assertTrue(createGroupLinuxTools(context.copy(workspacePermissions = setOf(GroupWorkspacePermission.SHELL)), access, null, null).isEmpty())
    }

    @Test fun onlyBoundGroupInputAndSuccessfulOutputCrossTheGuestBoundary() = runBlocking {
        val files = GroupWorkspaceStore(temporary.newFolder())
        files.write(conversation.id, "in.txt", "公开输入", null)
        val tool = createGroupLinuxTools(context, access, files, { request ->
            assertEquals(image, request.image); assertEquals("公开输入", request.stdin); assertEquals(30, request.timeoutSeconds)
            GroupShellResult(0, "42", "")
        }).single()
        assertTrue(tool.needsApproval(args())); assertFalse(tool.concurrentSafe)
        tool.execute(args("in.txt"))
        assertEquals("42", files.read(conversation.id, "out.txt").content)
        assertTrue(runCatching { tool.execute(args("in.txt")) }.isFailure)
        assertTrue(runCatching { tool.execute(args("../private")) }.isFailure)
    }

    @Test fun failedTimedOutTruncatedAndInvalidUtf8CannotCommit() = runBlocking {
        val files = GroupWorkspaceStore(temporary.newFolder())
        for (result in listOf(GroupShellResult(1, "partial", "error"), GroupShellResult(0, "partial", "", timedOut = true),
            GroupShellResult(0, "partial", "", truncated = true), GroupShellResult(0, "partial", "", utf8 = false))) {
            createGroupLinuxTools(context, access, files, { result }).single().execute(args())
            assertTrue(files.list(conversation.id).isEmpty())
        }
    }

    @Test fun permissionsAndExistenceAreCheckedBeforeAndDuringExecution() = runBlocking {
        val files = GroupWorkspaceStore(temporary.newFolder())
        var called = false
        val tool = createGroupLinuxTools(context, access, files, { called = true; GroupShellResult(0, "unsafe", "") }).single()
        conversation = conversation.copy(upstreamConfig = conversation.upstreamConfig!!.copy(groupChat = group.copy(workspacePermissions = emptySet())))
        assertTrue(runCatching { tool.execute(args()) }.isFailure); assertFalse(called)
        conversation = conversation.copy(upstreamConfig = conversation.upstreamConfig!!.copy(groupChat = group)); exists = false
        assertTrue(runCatching { tool.execute(args()) }.isFailure); assertFalse(called); exists = true
        val entered = CompletableDeferred<Unit>(); val stopped = CompletableDeferred<Unit>()
        val waiting = createGroupLinuxTools(context, access, files, {
            entered.complete(Unit); try { awaitCancellation() } finally { stopped.complete(Unit) }
        }).single()
        supervisorScope {
            val task = async { waiting.execute(args()) }
            entered.await()
            conversation = conversation.copy(upstreamConfig = conversation.upstreamConfig!!.copy(groupChat = group.copy(workspaceEnabled = false)))
            assertTrue(runCatching { task.await() }.isFailure)
            withTimeout(2_000) { stopped.await() }
        }
        assertTrue(files.list(conversation.id).isEmpty())
    }

    @Test fun fileVersionIsRecheckedAfterGuestExecution() = runBlocking {
        val files = GroupWorkspaceStore(temporary.newFolder())
        val before = requireNotNull(files.write(conversation.id, "out.txt", "old", null))
        val tool = createGroupLinuxTools(context, access, files, {
            files.write(conversation.id, "out.txt", "manual wins", before.sha256)
            GroupShellResult(0, "guest output", "")
        }).single()
        assertTrue(runCatching { tool.execute(args(hash = before.sha256)) }.isFailure)
        assertEquals("manual wins", files.read(conversation.id, "out.txt").content)
    }

    @Test fun approvalEvidencePinsImageOwnerAndConversation() {
        val stamped = stampGroupToolEvidence(UIMessagePart.Tool("call", "group_linux", "{}"), context)
        assertTrue(restoreGroupToolEvidence(stamped, context).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(stamped, context.copy(linuxImageId = "b".repeat(64))) }
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(stamped, context.copy(speaker = b)) }
        assertThrows(IllegalArgumentException::class.java) { restoreGroupToolEvidence(stamped, context.copy(conversationId = Uuid.random())) }
    }
}
