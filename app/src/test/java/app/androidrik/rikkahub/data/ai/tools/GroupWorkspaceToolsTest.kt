package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.ai.provider.*
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.remapForImport
import app.androidrik.rikkahub.data.files.GroupWorkspaceStore
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.data.sync.WorkspaceBackupHelper
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.uuid.Uuid

class GroupWorkspaceToolsTest {
    @get:Rule val temp = TemporaryFolder()
    private suspend fun rejected(block: suspend () -> Unit) {
        try { block(); fail("Operation must fail closed") } catch (_: IllegalArgumentException) { }
    }

    @Test fun groupRootsNeverSelectAnotherGroupAndWritesUseCompareAndSwap() = runBlocking {
        val base = temp.newFolder(); val store = GroupWorkspaceStore(base); val a = Uuid.random(); val b = Uuid.random()
        val first = store.write(a, "notes/plan.txt", "red", null)!!
        store.write(b, "notes/plan.txt", "blue", null)
        assertEquals("red", store.read(a, first.path).content); assertEquals("blue", store.read(b, first.path).content)
        assertEquals(listOf(first.path), store.search(a, "red").map { it.first })
        assertTrue(store.search(b, "red").isEmpty())
        rejected { store.write(a, first.path, "overwrite", null) }
        val newer = store.write(a, first.path, "green", first.sha256)!!
        rejected { store.write(a, first.path, "stale", first.sha256) }
        rejected { store.write(a, first.path, null, first.sha256) }
        assertEquals("green", store.read(a, first.path).content)
        listOf("../other", "/etc/passwd", "a/../private", "a\\private", "C:/data", ".hidden").forEach { path -> rejected { store.read(a, path) } }
        store.write(a, first.path, null, newer.sha256); assertTrue(store.list(a).isEmpty()); assertEquals(1, store.list(b).size)
    }

    @Test fun serialWritersAcrossInstancesOnlyOneCanCommitAndCancelledAdmissionCannotWrite() = runBlocking {
        val base = temp.newFolder(); val a = GroupWorkspaceStore(base); val b = GroupWorkspaceStore(base); val id = Uuid.random()
        val first = a.write(id, "shared.txt", "start", null)!!
        val outcomes = listOf(a, b).mapIndexed { index, store -> async(Dispatchers.Default) {
            runCatching { store.write(id, first.path, "writer-$index", first.sha256) }.isSuccess
        } }.awaitAll()
        assertEquals(1, outcomes.count { it }); assertTrue(a.read(id, first.path).content.startsWith("writer-"))
        val entered = CompletableDeferred<Unit>(); val gate = CompletableDeferred<Unit>()
        val task = launch { a.write(id, "cancelled.txt", "must not persist", null) { entered.complete(Unit); gate.await() } }
        entered.await(); task.cancelAndJoin(); assertFalse(a.list(id).any { it.path == "cancelled.txt" })
    }

    @Test fun backupUsesExistingWorkspaceFilesCategoryAndRestoreAndDeleteKeepGroupOwnership() = runBlocking {
        val base = temp.newFolder(); val store = GroupWorkspaceStore(base); val id = Uuid.random()
        store.write(id, "public.md", "shared", null)
        val packed = ByteArrayOutputStream()
        ZipOutputStream(packed).use { WorkspaceBackupHelper.addWorkspaceFilesToZip(it, base, WorkspaceBackupHelper.listWorkspaceRoots(base)) }
        val restored = temp.newFolder()
        ZipInputStream(packed.toByteArray().inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val target = requireNotNull(WorkspaceBackupHelper.resolveRestoreTarget(restored, entry.name))
                target.parentFile!!.mkdirs(); target.writeBytes(zip.readBytes()); entry = zip.nextEntry
            }
        }
        assertEquals("shared", GroupWorkspaceStore(restored).read(id, "public.md").content)
        val export = ByteArrayOutputStream(); store.export(id, export)
        ZipInputStream(export.toByteArray().inputStream()).use { assertEquals("public.md", it.nextEntry.name); assertEquals("shared", it.readBytes().decodeToString()) }
        store.delete(id) { false }; assertEquals(1, store.list(id).size)
        store.delete(id) { true }; assertTrue(store.list(id).isEmpty())
    }

    @Test fun lateOutsideChangesAreCheckedAgainAfterTheFinalAuthorization() = runBlocking {
        val base = temp.newFolder(); val store = GroupWorkspaceStore(base); val id = Uuid.random()
        val original = store.write(id, "plan.md", "old", null)!!; var checks = 0
        rejected { store.write(id, "plan.md", "overwrite", original.sha256) {
            if (++checks == 2) base.resolve("${GroupWorkspaceStore.rootName(id)}/files/plan.md").writeText("external winner")
        } }
        assertEquals("external winner", store.read(id, "plan.md").content)
    }

    @Test fun toolGrantsAreExplicitWritesAlwaysApproveAndRevocationOrDeletionBlocksCapturedTools() = runBlocking {
        val store = GroupWorkspaceStore(temp.newFolder()); val a = GroupChatMember(Uuid.random(), "A", workspacePermissions = setOf(GroupWorkspacePermission.READ, GroupWorkspacePermission.WRITE))
        val b = GroupChatMember(Uuid.random(), "B")
        val group = GroupChatConfig(listOf(a, b), workspaceEnabled = true, workspacePermissions = setOf(GroupWorkspacePermission.READ, GroupWorkspacePermission.WRITE))
        var c = Conversation.ofId(Uuid.random(), a.assistantId).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group)); var exists = true
        val ctx = GroupChatContext(a, listOf(a, b), conversationId = c.id, workspaceEnabled = true, workspacePermissions = group.workspaceFor(a.assistantId))
        val access = GroupToolAccess(current = { c }, writeMemory = { error("No private memory") }, exists = { exists })
        val tool = createGroupWorkspaceTools(ctx, access, store).single()
        val write = buildJsonObject { put("action", "write"); put("path", "answer.md"); put("content", "result") }
        assertTrue(tool.needsApproval(write)); assertFalse(tool.concurrentSafe); assertNull(tool.resourceAccess)
        tool.execute(write); assertEquals("result", store.read(c.id, "answer.md").content)
        val hash = store.read(c.id, "answer.md").sha256
        val edit = buildJsonObject { put("action", "edit"); put("path", "answer.md"); put("expected_sha256", hash); put("old_text", "result"); put("new_text", "changed") }
        tool.execute(edit); assertEquals("changed", store.read(c.id, "answer.md").content)
        c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group.copy(workspaceEnabled = false)))
        rejected { tool.execute(write) }
        c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group.copy(workspacePermissions = emptySet())))
        rejected { tool.execute(write) }
        c = c.copy(upstreamConfig = c.upstreamConfig!!.copy(groupChat = group)); exists = false
        rejected { tool.execute(write) }
        assertEquals("changed", store.read(c.id, "answer.md").content)
        assertTrue(createGroupWorkspaceTools(ctx.copy(workspacePermissions = emptySet()), access, store).isEmpty())
    }

    @Test fun filePermissionSnapshotsImportsAndPrivateWorkspaceBindingRemainIndependent() {
        val model = Model(modelId = "fixture", abilities = listOf(ModelAbility.TOOL)); val privateId = Uuid.random()
        val a = Assistant(name = "A", chatModelId = model.id, workspaceId = privateId); val b = a.copy(id = Uuid.random())
        val settings = Settings(assistants = listOf(a, b), providers = listOf(ProviderSetting.OpenAI(models = listOf(model))), chatModelId = model.id)
        val group = GroupChatConfig(listOf(GroupChatMember(a.id, "A", workspacePermissions = setOf(GroupWorkspacePermission.READ, GroupWorkspacePermission.WRITE)), GroupChatMember(b.id, "B")),
            workspaceEnabled = true, workspacePermissions = setOf(GroupWorkspacePermission.READ, GroupWorkspacePermission.WRITE))
        val frozen = group.copy(workspaceEnabled = false).captureParameters(settings, a.id)
        assertFalse(group.resolveMember(settings, a.id, frozen).assistant.groupChatContext!!.workspaceEnabled)
        assertNull(group.resolveMember(settings, a.id).assistant.workspaceId); assertEquals(privateId, settings.assistants.first().workspaceId)
        val c = Conversation.ofId(Uuid.random(), a.id).copy(upstreamConfig = UpstreamConversationConfig(groupChat = group))
        val imported = c.remapForImport(b.id)
        assertFalse(imported.groupChat!!.workspaceEnabled); assertTrue(imported.groupChat!!.workspacePermissions.isEmpty())
        assertTrue(imported.groupChat!!.members.all { it.workspacePermissions.isEmpty() })
    }
}
