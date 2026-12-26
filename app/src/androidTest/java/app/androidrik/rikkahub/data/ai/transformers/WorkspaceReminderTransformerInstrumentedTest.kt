package app.androidrik.rikkahub.data.ai.transformers

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.data.ai.tools.ChatToolFactory
import app.androidrik.rikkahub.data.ai.tools.STAGE_SKILL_TOOL
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.files.SkillManager
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.data.model.SshWorkspaceDraft
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.workspace.WorkspaceStorageArea
import app.androidrik.workspace.ssh.SshAuthType
import app.androidrik.workspace.ssh.SshUnknownHostKeyException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent
import kotlin.uuid.Uuid

/**
 * 真机验证工作区提醒注入：真实 SSH 工作区 + 真实 Repository，不经过 UI 预览。
 *
 * 预览（`请求内容`）此前只投影 `buildSystemBlocks`，会丢掉 transformer 追加到 system 的
 * 工作区提醒；这里直接断言 transformer 输出，避免被预览缺陷误判成“没有注入”。
 * 未提供 sshUser/sshPassword 时跳过。
 */
@RunWith(AndroidJUnit4::class)
class WorkspaceReminderTransformerInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val args = InstrumentationRegistry.getArguments()
    private val user = args.getString("sshUser").orEmpty()
    private val password = args.getString("sshPassword").orEmpty()
    private val host = args.getString("sshHost") ?: "127.0.0.1"
    private val port = args.getString("sshPort")?.toIntOrNull() ?: 22

    private fun requireCredentials() {
        assumeTrue("sshUser not provided", user.isNotBlank())
        assumeTrue("sshPassword not provided", password.isNotBlank())
        runBlocking { assertTrue((context.applicationContext as RikkaHubApp).awaitBootReady(45_000)) }
    }

    private fun draft(name: String, targetPort: Int) = SshWorkspaceDraft(
        name = name,
        host = host,
        port = targetPort,
        username = user,
        authType = SshAuthType.PASSWORD,
        password = password,
        remoteDir = "/home/$user/rikkahub-prompt-it",
    )

    private suspend fun transformToText(
        repository: WorkspaceRepository,
        workspaceId: String,
    ): String {
        val transformer = WorkspaceReminderTransformer(repository)
        val ctx = TransformerContext(
            context = context,
            model = Model(),
            assistant = Assistant(workspaceId = Uuid.parse(workspaceId)),
            settings = Settings(),
        )
        val output = transformer.transform(ctx, listOf(UIMessage.system("BASE")))
        return output.first().parts
            .filterIsInstance<UIMessagePart.Text>()
            .joinToString("") { it.text }
    }

    @Test
    fun sshWorkspaceInjectsRemotePromptWithoutAgentsMd() {
        requireCredentials()
        runBlocking {
            val repository = KoinJavaComponent.getKoin().get<WorkspaceRepository>()
            val draft = draft("prompt-it-${System.currentTimeMillis()}", port)
            val hostKey = try {
                repository.probeSsh(null, draft).hostKey
            } catch (unknown: SshUnknownHostKeyException) {
                unknown.hostKey
            }
            val workspace = repository.saveSsh(null, draft.copy(hostKey = hostKey))
            try {
                val text = transformToText(repository, workspace.id)
                assertTrue(text.startsWith("BASE"))
                assertTrue("missing workspace tag", text.contains("<workspace>"))
                assertTrue(text.contains("persistent remote workspace"))
                assertTrue(text.contains(workspace.name))
                assertTrue(text.contains("~/rikkahub-prompt-it"))
                assertTrue(text.contains("workspace_read_file"))
                assertTrue(text.contains("workspace_shell"))
                assertTrue(text.contains("workspace_write_file"))
                assertTrue(text.contains("use_skill"))
                assertTrue(text.contains("save_skill"))
                assertFalse(text.contains("/skills/"))
                assertFalse(text.contains("/builtin_skills/"))
                assertFalse("remote workspace must not read AGENTS.md", text.contains("AGENTS.md"))
            } finally {
                repository.delete(workspace.id)
            }
        }
    }

    /** #2480: exercise the real chat tool registry, app storage, SFTP and SSH shell together. */
    @Test(timeout = 150_000)
    fun sshSkillRoundTrip() {
        requireCredentials()
        runBlocking {
            val koin = KoinJavaComponent.getKoin()
            val repository = koin.get<WorkspaceRepository>()
            val manager = koin.get<SkillManager>()
            val factory = koin.get<ChatToolFactory>()
            val name = "ssh-it-${Uuid.random()}"
            val draft = draft(name, port)
            val hostKey = try {
                repository.probeSsh(null, draft).hostKey
            } catch (unknown: SshUnknownHostKeyException) {
                unknown.hostKey
            }
            val workspace = repository.saveSsh(null, draft.copy(hostKey = hostKey))
            val assistant = Assistant(workspaceId = Uuid.parse(workspace.id), enabledSkills = emptySet())
            val model = Model()
            val settings = Settings(nativeDeferredToolLoading = false)
            suspend fun tools(
                messages: List<UIMessage> = emptyList(),
                mode: SessionPermissionMode = SessionPermissionMode.GUARDED,
                enabled: Set<String> = emptySet(),
            ) = factory.createTools(
                settings, assistant.copy(enabledSkills = enabled), model,
                imageMessages = messages, permissionMode = mode,
            ).associateBy { it.name }
            suspend fun Tool.text(args: JsonObject) = (execute(args).single() as UIMessagePart.Text).text
            val area = WorkspaceStorageArea.FILES
            val body = "Read [notes](notes.md) and run scripts/verify.sh with assets/a b.bin"
            var copy: String? = null
            try {
                val before = repository.listFiles(workspace.id, area, "").map { it.name }.toSet()
                val initial = tools()
                assertFalse(STAGE_SKILL_TOOL in initial)
                initial.getValue("save_skill").text(buildJsonObject {
                    put("name", name)
                    put("description", "SSH round trip")
                    put("content", body)
                })
                // Match ChatPage's chip snapshot, including the newline added by save_skill.
                val savedBody = requireNotNull(manager.readSkillBody(name))
                assertEquals(body, savedBody.trimEnd())
                val files = requireNotNull(manager.readSkillFilesBytes(name)) + mapOf(
                    "notes.md" to "phone-only".toByteArray(),
                    "scripts/verify.sh" to "set -eu\ntest ! -e notes.md\nod -An -tu1 'assets/a b.bin'\n".toByteArray(),
                    "assets/a b.bin" to byteArrayOf(0, 1, -1, 10),
                )
                assertTrue(manager.saveSkillFileBytesAtomically(name, files))
                val enabled = tools(enabled = setOf("skill-creator", name))
                assertTrue(STAGE_SKILL_TOOL in enabled)
                val creator = enabled.getValue("use_skill").text(buildJsonObject { put("name", "skill-creator") })
                assertTrue(creator.contains("save_skill") && creator.contains(STAGE_SKILL_TOOL))
                val turn = listOf(UIMessage.user("run").copy(
                    annotations = listOf(UIMessageAnnotation.InvokedSkill(name, savedBody)),
                ))
                val plan = tools(turn, SessionPermissionMode.PLAN)
                assertFalse(STAGE_SKILL_TOOL in plan)
                assertFalse("workspace_shell" in plan)
                val notes = buildJsonObject { put("name", name); put("path", "notes.md") }
                assertEquals("phone-only", plan.getValue("use_skill").text(notes))
                assertEquals(before, repository.listFiles(workspace.id, area, "").map { it.name }.toSet())
                val active = tools(turn)
                val stage = active.getValue(STAGE_SKILL_TOOL)
                val request = buildJsonObject {
                    put("name", name)
                    putJsonArray("paths") { add("scripts/verify.sh"); add("assets/a b.bin") }
                }
                assertTrue(stage.needsApproval(request))
                val result = Json.parseToJsonElement(stage.text(request)).jsonObject
                val directory = result.getValue("directory").jsonPrimitive.content
                val leaf = directory.substringAfterLast('/')
                require(leaf.matches(Regex("rikka-skill-[a-f0-9-]{36}")) && leaf !in before)
                copy = leaf
                assertEquals("~/rikkahub-prompt-it/$leaf", directory)
                assertEquals(workspace.id, result.getValue("workspaceId").jsonPrimitive.content)
                val run = buildJsonObject { put("cwd", directory); put("command", "sh scripts/verify.sh") }
                val shell = active.getValue("workspace_shell")
                assertTrue(shell.needsApproval(run))
                val output = Json.parseToJsonElement(shell.text(run)).jsonObject
                assertEquals(output.toString(), "0", output.getValue("exitCode").jsonPrimitive.content)
                assertEquals("0 1 255 10", output.getValue("stdout").jsonPrimitive.content.trim().replace(Regex(" +"), " "))
                val next = tools(turn + UIMessage.user("next"))
                assertFalse(STAGE_SKILL_TOOL in next)
                assertFalse("use_skill" in next)
            } finally {
                try {
                    copy?.let { repository.deleteFile(workspace.id, area, it, recursive = true) }
                } finally {
                    manager.findSkill(name)?.let { manager.deleteSkill(it) }
                    repository.delete(workspace.id)
                }
            }
        }
    }

    @Test(timeout = 90_000)
    fun unreachableWorkspaceInjectsUnreachablePrompt() {
        requireCredentials()
        runBlocking {
            val repository = KoinJavaComponent.getKoin().get<WorkspaceRepository>()
            // saveSsh 不探测连接；端口 1 必然连不上，用于触发不可达分支
            val workspace = repository.saveSsh(
                null,
                draft("unreachable-it-${System.currentTimeMillis()}", 1),
            )
            try {
                val text = transformToText(repository, workspace.id)
                assertTrue(text.startsWith("BASE"))
                assertTrue(text.contains("<workspace>"))
                assertTrue(text.contains("currently unreachable"))
                assertTrue(text.contains("use_skill"))
                assertFalse(text.contains("persistent remote workspace"))
            } finally {
                repository.delete(workspace.id)
            }
        }
    }
}
