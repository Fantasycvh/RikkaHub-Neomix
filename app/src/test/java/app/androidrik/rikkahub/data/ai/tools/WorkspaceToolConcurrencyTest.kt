package app.androidrik.rikkahub.data.ai.tools

import app.androidrik.rikkahub.data.model.SandboxService
import app.androidrik.rikkahub.data.model.SandboxWorkspaceSettings
import android.content.ContextWrapper
import app.androidrik.ai.core.InputSchema
import app.androidrik.rikkahub.data.model.Assistant
import kotlin.uuid.Uuid
import app.androidrik.ai.core.Tool
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.db.dao.WorkspaceDAO
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.files.SkillMetadata
import app.androidrik.rikkahub.data.model.SshWorkspaceSettings
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.data.repository.SshFileDelivery
import app.androidrik.rikkahub.data.repository.sshDeliverySource
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.workspace.RootfsInstaller
import app.androidrik.workspace.WorkspaceCommandResult
import app.androidrik.workspace.WorkspaceManager
import app.androidrik.workspace.WorkspaceShellContext
import app.androidrik.workspace.WorkspaceShellRunner
import app.androidrik.workspace.WorkspaceShellStatus
import app.androidrik.workspace.WorkspaceType
import app.androidrik.workspace.ssh.SshConnectionPool
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WorkspaceToolConcurrencyTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private lateinit var manager: WorkspaceManager
    private lateinit var repository: WorkspaceRepository
    private lateinit var pool: SshConnectionPool
    private lateinit var appScope: AppScope
    @Volatile private var lastShell: WorkspaceShellContext? = null
    private var beforeCommand: (String) -> Unit = {}
    private var others = emptyList<WorkspaceEntity>()
    private var entity = WorkspaceEntity("test", "test", "root", createdAt = 0, updatedAt = 0)

    @Before fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        appScope = AppScope().also { it.cancel() }
        val shell = listOf("/bin/sh", "C:/Program Files/Git/bin/bash.exe").first { File(it).isFile }
        manager = WorkspaceManager(temporaryFolder.newFolder("workspaces"), shellRunner = object : WorkspaceShellRunner {
            override fun execute(context: WorkspaceShellContext): WorkspaceCommandResult {
                lastShell = context
                beforeCommand(context.command)
                val command = context.command.replace("/workspace", context.filesDir.path.replace('\\', '/'))
                val script = File.createTempFile("shell-", ".sh", temporaryFolder.root).apply { writeText(command) }
                val process = ProcessBuilder(shell, script.path.replace('\\', '/')).redirectErrorStream(false).start()
                process.outputStream.use { it.write(context.stdin ?: byteArrayOf()) }
                check(process.waitFor(10, TimeUnit.SECONDS)) { "Test shell timed out" }
                return WorkspaceCommandResult(process.exitValue(), process.inputStream.bufferedReader().readText(),
                    process.errorStream.bufferedReader().readText())
            }
        })
        manager.ensureWorkspace(entity.root)
        val dao = object : WorkspaceDAO {
            override fun listFlow() = flowOf(listOf(entity))
            override suspend fun getById(id: String) = entity.takeIf { it.id == id } ?: others.find { it.id == id }
            override suspend fun getByRoot(root: String) = entity.takeIf { it.root == root }
            override suspend fun getAll() = listOf(entity)
            override suspend fun upsert(workspace: WorkspaceEntity) = Unit
            override suspend fun updateShellStatus(id: String, shellStatus: String, updatedAt: Long) = 0
            override suspend fun setShellCompatibilityMode(id: String, enabled: Boolean, updatedAt: Long) = 0
            override suspend fun setFastShell(id: String, enabled: Boolean, updatedAt: Long) = 0
            override suspend fun updateName(id: String, value: String, updatedAt: Long) = 0
            override suspend fun updateSsh(id: String, name: String, value: String, updatedAt: Long) = 0
            override suspend fun updateMaxReadFileBytes(id: String, value: Long, updatedAt: Long) = 0
            override suspend fun updateToolApprovals(id: String, value: String, updatedAt: Long) = 0
            override suspend fun updateShellBlockRules(id: String, value: String, updatedAt: Long) = 0
            override suspend fun updatePackageMirrors(id: String, value: String, updatedAt: Long) = 0
            override suspend fun updateStorageMounts(id: String, value: String, updatedAt: Long) = 0
            override fun getSandboxId(id: String): String? = null
            override fun setSandboxId(id: String, sandboxId: String?): Int = 0
            override fun getSandboxConfig(id: String): String? = null
            override fun updateSandbox(id: String, name: String, config: String, updatedAt: Long): Int = 0
            override fun deleteByIdBlocking(id: String): Int = 0
            override suspend fun deleteById(id: String) = 0
        }
        pool = SshConnectionPool()
        repository = WorkspaceRepository(dao, manager, RootfsInstaller(manager),
            SettingsStore(ContextWrapper(null), appScope, File(temporaryFolder.root, "settings.preferences_pb")), pool)
    }

    @After fun tearDown() {
        pool.close()
        appScope.cancel()
        Dispatchers.resetMain()
    }

    private suspend fun tools() = createWorkspaceTools(entity.id, repository).associateBy { it.name }
    private suspend fun Tool.call(args: JsonObject): JsonObject = JsonInstant.parseToJsonElement(
        (execute(args).first() as UIMessagePart.Text).text
    ).jsonObject
    private fun file(name: String) = File(manager.filesDir(entity.root), name)

    @Test fun `cloud tools do not probe the service and exclude local and SSH capabilities`() = runBlocking {
        val id = Uuid.random()
        val settings = SandboxWorkspaceSettings(
            service = SandboxService.E2B, template = "base", workspaceDir = "/home/user",
            apiUrl = "https://example.invalid", domain = "sandbox.invalid", encryptedApiKey = "not-a-real-key",
        )
        entity = entity.copy(
            id = id.toString(), shellStatus = WorkspaceShellStatus.READY.name,
            type = WorkspaceType.SANDBOX.name, sandboxConfig = JsonInstant.encodeToString(settings),
        )
        val assistant = Assistant(workspaceId = id)
        val hosts = repository.readyWorkspacesOf(assistant, null)
        assertEquals("/home/user", hosts.single().layout.workspaceDir)
        val tools = createWorkspaceTools(hosts, repository, null, null, emptyList()).associateBy { it.name }
        assertEquals(setOf("workspace_read_file", "workspace_write_file", "workspace_edit_file", "workspace_shell"), tools.keys)
        assertFalse(tools.values.any { "SSH" in it.description || "SFTP" in it.description })
        val caps = entity.capabilities()
        assertTrue(caps.terminal)
        assertTrue(entity.supportsTerminal())
        assertFalse(caps.rootfs)
        assertFalse(caps.localFiles)
        assertFalse(caps.backgroundTasks)
        assertEquals(setOf("sandbox/$id"), repository.workspaceAccess(id.toString()).writes)
        entity = entity.copy(sandboxConfig = JsonInstant.encodeToString(settings.copy(encryptedApiKey = null)))
        assertTrue(repository.readyWorkspacesOf(assistant, null).isEmpty())
        val stale = runCatching { tools.getValue("workspace_shell").execute(buildJsonObject { put("command", "pwd") }) }
        assertTrue(stale.exceptionOrNull()?.message.orEmpty().contains("Workspace changed"))
    }

    @Test fun `mixed bindings filter unready and extra local hosts and dispatch by supported capability`() = runBlocking {
        val primary = Uuid.random()
        val remote = Uuid.random()
        val otherLocal = Uuid.random()
        val disabled = Uuid.random()
        entity = entity.copy(id = primary.toString(), shellStatus = WorkspaceShellStatus.READY.name)
        val ssh = entity.copy(
            id = remote.toString(), type = WorkspaceType.SSH.name, root = "ssh",
            sshConfig = JsonInstant.encodeToString(SshWorkspaceSettings(host = "example.invalid", username = "test", remoteDir = "/srv")),
            toolApprovals = """{"workspace_shell":false}""",
        )
        others = listOf(ssh, entity.copy(id = otherLocal.toString()),
            ssh.copy(id = disabled.toString(), shellStatus = WorkspaceShellStatus.DISABLED.name))
        val assistant = Assistant(workspaceId = primary, extraWorkspaceIds = setOf(remote, otherLocal, disabled))
        val hosts = repository.readyWorkspacesOf(assistant, "subdir")
        assertEquals(listOf(primary.toString(), remote.toString()), hosts.map { it.id })
        assertEquals(listOf("subdir", null), hosts.map { it.cwd })
        assertTrue(repository.readyWorkspacesOf(assistant, null, "missing-isolation").isEmpty())
        assertEquals(listOf(ssh), repository.readyWorkspacesOf(assistant, null, ssh.id).map { it.entity })

        val single = createWorkspaceTools(hosts.take(1), repository, null, null, emptyList())
        val original = createWorkspaceTools(entity.id, repository, "subdir")
        assertEquals(original.map { it.name to it.parameters() }, single.map { it.name to it.parameters() })
        val skill = SkillMetadata("demo", "test", skillDir = temporaryFolder.newFolder("demo"))
        val mixed = createWorkspaceTools(hosts, repository, null, null, listOf(skill))
        assertEquals(mixed.size, mixed.distinctBy { it.name }.size)
        val schemas = mixed.associate { it.name to it.parameters() as InputSchema.Obj }
        assertTrue(schemas.values.all { it.required?.first() == "workspace" })
        fun labels(name: String) = schemas.getValue(name).properties.getValue("workspace").jsonObject["enum"]
        assertEquals(JsonInstant.parseToJsonElement("""["${hosts.first().label}"]"""), labels("workspace_glob"))
        assertEquals(JsonInstant.parseToJsonElement("""["${hosts.last().label}"]"""), labels(STAGE_SKILL_TOOL))
        val shell = mixed.single { it.name == "workspace_shell" }
        fun args(host: BoundWorkspace, command: String = "touch a.txt") = buildJsonObject {
            put("workspace", host.label)
            put("command", command)
        }
        assertFalse(shell.needsApproval(args(hosts.first(), "ls")))
        assertTrue(shell.needsApproval(args(hosts.first())))
        assertFalse(shell.needsApproval(args(hosts.last())))
        val write = mixed.single { it.name == "workspace_write_file" }
        assertTrue(write.needsApproval(buildJsonObject { put("workspace", hosts.last().label); put("path", "/etc/hosts") }))
        assertFalse(write.needsApproval(buildJsonObject { put("workspace", hosts.last().label); put("path", "/srv/test") }))
        val result = write.call(buildJsonObject {
            put("workspace", hosts.first().label); put("path", "/workspace/out.txt"); put("text", "ok")
        })
        assertEquals(primary.toString(), result.getValue("workspaceId").jsonPrimitive.content)
        assertEquals("ok", file("out.txt").readText())
        others = listOf(ssh.copy(name = "renamed"))
        val failure = runCatching { shell.execute(args(hosts.last())) }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty(), failure?.message.orEmpty().contains("Workspace changed"))
    }

    @Test fun `removing a captured deny rule cannot execute an unapproved shell call`() = runBlocking {
        for (name in listOf("workspace_shell", "workspace_run_background")) {
            entity = entity.copy(shellBlockRules = JsonInstant.encodeToString(listOf(ShellCommandBlockRule(pattern = "printf *"))))
            val tool = tools().getValue(name)
            val args = buildJsonObject { put("command", "printf blocked") }
            assertFalse(tool.needsApproval(args))
            entity = entity.copy(shellBlockRules = "[]")
            var executed = false
            beforeCommand = { executed = true }
            val failure = runCatching { tool.execute(args) }.exceptionOrNull()
            assertTrue(failure?.message.orEmpty(), failure?.message.orEmpty().contains("Command blocked"))
            assertFalse(executed)
            assertTrue(tools().getValue(name).needsApproval(buildJsonObject { put("command", "rm -v example") }))
        }
    }

    @Test fun `read edit and write preserve literal home paths in source files`() = runBlocking {
        val original = "config=/root/project\n"
        file("config.txt").writeText(original)
        val tools = tools()
        val read = tools.getValue("workspace_read_file").call(buildJsonObject { put("path", "/workspace/config.txt") })
        val text = read.getValue("text").jsonPrimitive.content
        assertEquals(original, text)
        tools.getValue("workspace_edit_file").call(buildJsonObject {
            put("path", "/workspace/config.txt"); put("old_text", text); put("new_text", text + "edited\n")
        })
        assertEquals(original + "edited\n", file("config.txt").readText())
        tools.getValue("workspace_write_file").call(buildJsonObject { put("path", "/workspace/copy.txt"); put("text", text) })
        assertEquals(original, file("copy.txt").readText())
        val grep = tools.getValue("workspace_grep").call(buildJsonObject { put("query", "config=") })
        assertTrue(grep.toString().contains("/root/project"))
    }

    @Test fun `approval preview reads the same absolute file as the write tool`() = runBlocking {
        file("config.json").writeText("actual original")
        file("workspace/config.json").apply { parentFile?.mkdirs(); writeText("wrong original") }
        assertEquals("actual original", repository.readTextInRootfs(entity.id, "/workspace/config.json"))
        val writer = tools().getValue("workspace_write_file")
        writer.call(buildJsonObject { put("path", "/workspace/config.json"); put("text", "updated") })
        assertEquals("updated", repository.readTextInRootfs(entity.id, "/workspace/config.json"))
        assertEquals("wrong original", file("workspace/config.json").readText())
    }

    @Test fun `only SSH with available skills can stage and changing hosts invalidates an assembled tool`() = runBlocking {
        val skill = SkillMetadata("test", "demo", skillDir = temporaryFolder.newFolder("skill"))
        skill.skillFile.writeText("demo")
        suspend fun stageTool() = createWorkspaceTools(entity.id, repository, sshSkills = listOf(skill))
            .singleOrNull { it.name == STAGE_SKILL_TOOL }
        assertTrue(stageTool() == null)
        val config = SshWorkspaceSettings(host = "example.invalid", username = "test", remoteDir = "/remote")
        entity = entity.copy(type = WorkspaceType.SSH.name, sshConfig = JsonInstant.encodeToString(config),
            shellStatus = WorkspaceShellStatus.READY.name)
        assertFalse(STAGE_SKILL_TOOL in tools())
        val stage = requireNotNull(stageTool())
        entity = entity.copy(sshConfig = JsonInstant.encodeToString(config.copy(host = "changed.invalid")))
        val failure = runCatching {
            stage.execute(buildJsonObject {
                put("name", "test")
                putJsonArray("paths") { add("SKILL.md") }
            })
        }.exceptionOrNull()
        assertEquals("SSH workspace changed or unavailable", failure?.message)
    }

    @Test fun `file cards stay bound to their SSH endpoint and directory across credential changes`() = runBlocking {
        val settings = SshWorkspaceSettings(host = "server.invalid", username = "owner", remoteDir = "/home/owner/work")
        fun ssh(config: SshWorkspaceSettings) = entity.copy(
            type = WorkspaceType.SSH.name, sshConfig = JsonInstant.encodeToString(config),
        )
        entity = ssh(settings)
        val card = SshFileDelivery(entity.id, "~/work/result.csv", entity.sshDeliverySource(), 4, 0)
        assertEquals(card.source, ssh(settings.copy(encryptedPassword = "rotated")).sshDeliverySource())
        val present = tools().getValue("workspace_present_file")
        for (changed in listOf(settings.copy(host = "other.invalid"), settings.copy(remoteDir = "/different"),
            settings.copy(port = 2222), settings.copy(username = "other"))) {
            entity = ssh(changed)
            val stream = java.io.ByteArrayOutputStream()
            val error = runCatching { repository.downloadSshFile(card, stream) {} }.exceptionOrNull()
            assertEquals("SSH workspace changed", error?.message)
            assertEquals(0, stream.size())
            val publish = runCatching { present.call(buildJsonObject { put("path", card.path) }) }
            assertEquals("SSH workspace changed", publish.exceptionOrNull()?.message)
        }
    }

    @Test fun `local file cards keep the original Rootfs path and workspace id`() = runBlocking {
        file("result.csv").writeText("1,2")
        val card = tools().getValue("workspace_present_file").call(buildJsonObject { put("path", "/workspace/result.csv") })
        assertEquals("/workspace/result.csv", card.getValue("path").jsonPrimitive.content)
        assertEquals(entity.id, card.getValue("workspaceId").jsonPrimitive.content)
        assertEquals("3", card.getValue("sizeBytes").jsonPrimitive.content)
        assertFalse("sshSource" in card)
    }

    @Test fun `local search finds files but SSH tools never search the local mirror`() = runBlocking {
        file("a.txt").writeText("local-only content")
        val localTools = tools()
        assertTrue("workspace_glob" in localTools)
        assertTrue("workspace_grep" in localTools)
        assertEquals(1, repository.globFiles(entity.id, "*.txt").size)
        assertEquals(1, repository.grepFiles(entity.id, "local-only").size)

        entity = entity.copy(type = WorkspaceType.SSH.name, sshConfig = JsonInstant.encodeToString(
            SshWorkspaceSettings(host = "example.invalid", username = "test", remoteDir = "/remote"),
        ))
        val sshTools = tools()
        assertTrue("workspace_read_file" in sshTools)
        assertTrue("workspace_write_file" in sshTools)
        assertTrue("workspace_edit_file" in sshTools)
        assertTrue("workspace_shell" in sshTools)
        assertTrue("workspace_run_background" in sshTools)
        assertTrue("workspace_task_status" in sshTools)
        assertTrue("workspace_kill_task" in sshTools)
        assertFalse("workspace_glob" in sshTools)
        assertFalse("workspace_grep" in sshTools)
        assertTrue("workspace_present_file" in sshTools)
        assertTrue(sshTools.getValue("workspace_present_file").description.contains("/remote"))
        // SSH 写工具保留可写根审批守卫：/remote 内默认免批，/etc 等根外路径强制审批
        val sshWrite = sshTools.getValue("workspace_write_file")
        assertFalse(sshWrite.needsApproval(buildJsonObject { put("path", "/remote/app.kt"); put("text", "ok") }))
        assertTrue(sshWrite.needsApproval(buildJsonObject { put("path", "/etc/hosts"); put("text", "no") }))
        assertTrue(runCatching { repository.globFiles(entity.id, "*.txt") }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { repository.grepFiles(entity.id, "local-only") }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun `two independently assembled tool sets edit the same file without losing updates`() = runBlocking {
        file("a.txt").writeText("one\ntwo\n")
        val first = tools().getValue("workspace_edit_file")
        val second = tools().getValue("workspace_edit_file")
        withTimeout(10_000) {
            listOf(first to "one", second to "two").map { (tool, old) -> async {
                tool.call(buildJsonObject {
                    put("path", "/workspace/a.txt"); put("old_text", old); put("new_text", old.uppercase())
                })
            } }.awaitAll()
        }
        assertEquals("ONE\nTWO\n", file("a.txt").readText())
    }

    @Test fun `stale hash rejects same-size same-mtime overwrite and force stays explicit`() = runBlocking {
        val file = file("a.txt").apply { writeText("first") }
        val tools = tools()
        val read = tools.getValue("workspace_read_file").call(buildJsonObject { put("path", "/workspace/a.txt") })
        val hash = read.getValue("sha256").jsonPrimitive.content
        val mtime = file.lastModified()
        file.writeText("other")
        check(file.setLastModified(mtime))
        val args = buildJsonObject {
            put("path", "/workspace/a.txt"); put("text", "stale"); put("expectedSha256", hash)
        }
        val error = try { tools.getValue("workspace_write_file").call(args); error("stale write accepted") }
            catch (expected: IllegalArgumentException) { expected }
        assertTrue(error.message.orEmpty().contains("WRITE_CONFLICT"))
        assertEquals("other", file.readText())
        tools.getValue("workspace_write_file").call(buildJsonObject {
            args.forEach { (key, value) -> put(key, value) }; put("force", true)
        })
        assertEquals("stale", file.readText())
    }

    @Test fun `writes to independent files pass the transaction gate together`() = runBlocking {
        val entered = CountDownLatch(2)
        beforeCommand = { command ->
            if ("mktemp" in command) {
                entered.countDown()
                check(entered.await(5, TimeUnit.SECONDS)) { "different file writes were serialized" }
            }
        }
        val writer = tools().getValue("workspace_write_file")
        withTimeout(10_000) {
            listOf("a.txt", "b.txt").map { name -> async {
                writer.call(buildJsonObject { put("path", "/workspace/$name"); put("text", name) })
            } }.awaitAll()
        }
        assertEquals("a.txt", file("a.txt").readText())
        assertEquals("b.txt", file("b.txt").readText())
    }

    @Test fun `canonical aliases declare the same resource and deletion rejects stale timestamp`() = runBlocking {
        file("a.txt").writeText("original")
        val tools = tools()
        val reader = tools.getValue("workspace_read_file")
        val direct = buildJsonObject { put("path", "/workspace/a.txt") }
        val alias = buildJsonObject { put("path", "/workspace/./a.txt") }
        assertEquals(reader.resourceAccess!!.invoke(direct), reader.resourceAccess!!.invoke(alias))
        val mtime = file("a.txt").lastModified()
        val hash = reader.call(direct).getValue("sha256")
        check(file("a.txt").delete())
        for (guard in listOf(buildJsonObject { put("expectedMtimeMs", mtime) }, buildJsonObject { put("expectedSha256", hash) })) {
            val error = try {
                tools.getValue("workspace_write_file").call(buildJsonObject {
                    put("path", "/workspace/a.txt"); put("text", "stale")
                    guard.forEach { (key, value) -> put(key, value) }
                })
                error("deleted file recreated from stale state")
            } catch (expected: IllegalStateException) { expected }
            assertTrue(error.message.orEmpty().contains("WRITE_CONFLICT"))
        }
    }

    @Test fun `task selection routes reads and writes to private files and merge publishes them`() = runBlocking {
        file("a.txt").writeText("main")
        val task = repository.createIsolatedTask(entity.id, "private")
        val tools = tools()
        tools.getValue("workspace_write_file").call(buildJsonObject {
            put("path", "/workspace/a.txt"); put("text", "task"); put("isolation_task_id", task.id)
        })
        assertEquals("main", file("a.txt").readText())
        val result = tools.getValue("workspace_read_file").call(buildJsonObject {
            put("path", "/workspace/a.txt"); put("isolation_task_id", task.id)
        })
        assertEquals("task", result.getValue("text").jsonPrimitive.content)
        assertEquals(WorkspaceRepository.isolatedWorkspaceId(task.id), result.getValue("workspaceId").jsonPrimitive.content)
        assertTrue(repository.mergeIsolatedTask(entity.id, task.id).conflicts.isEmpty())
        assertEquals("task", file("a.txt").readText())
    }

    @Test fun `only the foreground shell tool uses the live workspace fast mode`() = runBlocking {
        val shell = tools().getValue("workspace_shell")
        val args = buildJsonObject { put("command", "true") }
        shell.call(args)
        assertEquals(null, checkNotNull(lastShell).fastShell)
        entity = entity.copy(fastShell = true)
        shell.call(args)
        assertTrue(checkNotNull(lastShell).fastShell != null)
        repository.executeCommand(entity.id, "true")
        assertEquals(null, checkNotNull(lastShell).fastShell)
        entity = entity.copy(fastShell = false)
        shell.call(args)
        assertEquals(null, checkNotNull(lastShell).fastShell)
    }

    @Test fun `shells in separate isolated tasks run concurrently and cannot change main files`() = runBlocking {
        file("a.txt").writeText("main")
        val first = repository.createIsolatedTask(entity.id, "first")
        val second = repository.createIsolatedTask(entity.id, "second")
        val shell = tools().getValue("workspace_shell")
        val entered = CountDownLatch(2)
        beforeCommand = { command -> if ("TASK_TEST" in command) {
            entered.countDown()
            check(entered.await(5, TimeUnit.SECONDS)) { "isolated shell calls were serialized" }
        } }
        fun input(task: String, text: String) = buildJsonObject {
            put("isolation_task_id", task); put("command", "printf '$text' > /workspace/a.txt # TASK_TEST")
        }
        val a = input(first.id, "first"); val b = input(second.id, "second")
        assertTrue(shell.resourceAccess!!.invoke(a)!!.conflictsWith(shell.resourceAccess!!.invoke(a)!!))
        assertTrue(!shell.resourceAccess!!.invoke(a)!!.conflictsWith(shell.resourceAccess!!.invoke(b)!!))
        withTimeout(10_000) { listOf(a, b).map { args -> async { shell.call(args) } }.awaitAll() }
        assertEquals("main", file("a.txt").readText())
        assertEquals("first", File(manager.filesDir(first.id), "a.txt").readText())
        assertEquals("second", File(manager.filesDir(second.id), "a.txt").readText())
    }

    @Test fun `active task lease blocks merging and terminal workspace resolves to its private root`() = runBlocking {
        val task = repository.createIsolatedTask(entity.id, "terminal")
        val taskId = WorkspaceRepository.isolatedWorkspaceId(task.id)
        val workspace = repository.getById(taskId)!!
        assertEquals(task.id, workspace.root)
        assertEquals(taskId, repository.getByRoot(task.id)!!.id)
        repository.acquireWorkspaceExecution(taskId).use {
            val error = try { repository.mergeIsolatedTask(entity.id, task.id); error("active task merged") }
                catch (expected: IllegalStateException) { expected }
            assertTrue(error.message.orEmpty().contains("busy"))
        }
        assertTrue(repository.mergeIsolatedTask(entity.id, task.id).conflicts.isEmpty())
    }

    @Test fun `isolation mutation actions require approval and cross-workspace ids are refused`() = runBlocking {
        val task = repository.createIsolatedTask(entity.id, "private")
        val lifecycle = tools().getValue("workspace_isolation")
        for (action in listOf("merge", "recover", "discard")) {
            assertTrue(lifecycle.needsApproval(buildJsonObject { put("action", action) }))
        }
        assertTrue(!lifecycle.needsApproval(buildJsonObject { put("action", "diff") }))
        val error = try {
            repository.isolatedTaskWorkspace(WorkspaceRepository.isolatedWorkspaceId(task.id), task.id)
            error("nested workspace accepted")
        } catch (expected: IllegalArgumentException) { expected }
        assertTrue(error.message.orEmpty().contains("different workspace"))
    }

    @Test fun `all shared terminal tabs must exit before AI writes can run`() = runBlocking {
        file("a.txt").writeText("main")
        val first = repository.acquireTerminalExecution(entity.id)
        val second = repository.acquireTerminalExecution(entity.id)
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        beforeCommand = { entered.complete(Unit) }
        val writer = tools().getValue("workspace_write_file")
        val writing = async {
            writer.call(buildJsonObject { put("path", "/workspace/a.txt"); put("text", "after terminals") })
        }
        try {
            assertEquals(null, kotlinx.coroutines.withTimeoutOrNull(250) { entered.await() })
            first.close()
            assertEquals(null, kotlinx.coroutines.withTimeoutOrNull(250) { entered.await() })
            assertEquals("main", file("a.txt").readText())
        } finally { first.close(); second.close() }
        withTimeout(10_000) { writing.await() }
        assertEquals("after terminals", file("a.txt").readText())
    }

    @Test fun `terminal in one isolated task does not block another task`() = runBlocking {
        file("a.txt").writeText("main")
        val first = repository.createIsolatedTask(entity.id, "terminal")
        val second = repository.createIsolatedTask(entity.id, "parallel")
        val terminal = repository.acquireTerminalExecution(WorkspaceRepository.isolatedWorkspaceId(first.id))
        try {
            val writer = tools().getValue("workspace_write_file")
            withTimeout(10_000) { writer.call(buildJsonObject {
                put("path", "/workspace/a.txt"); put("text", "parallel"); put("isolation_task_id", second.id)
            }) }
            assertEquals("main", File(manager.filesDir(first.id), "a.txt").readText())
            assertEquals("parallel", File(manager.filesDir(second.id), "a.txt").readText())
        } finally { terminal.close() }
    }

    @Test fun `main terminal rejects task copy and merge without waiting for its entire lifetime`() = runBlocking {
        val task = repository.createIsolatedTask(entity.id, "merge")
        repository.acquireTerminalExecution(entity.id).use {
            withTimeout(2_000) {
                for (action in listOf<suspend () -> Unit>(
                    { repository.createIsolatedTask(entity.id, "blocked") },
                    { repository.mergeIsolatedTask(entity.id, task.id) },
                )) {
                    val error = try { action(); error("busy workspace accepted") } catch (expected: IllegalStateException) { expected }
                    assertTrue(error.message.orEmpty().contains("busy"))
                }
            }
        }
    }
}
