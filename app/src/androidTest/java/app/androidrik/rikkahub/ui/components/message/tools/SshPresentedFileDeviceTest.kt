package app.androidrik.rikkahub.ui.components.message.tools

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.platform.app.InstrumentationRegistry
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.RikkaHubApp
import app.androidrik.rikkahub.SketchTestHostActivity
import app.androidrik.rikkahub.data.ai.tools.createWorkspaceTools
import app.androidrik.rikkahub.data.model.SshWorkspaceDraft
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.utils.fileProviderUri
import app.androidrik.workspace.WorkspaceStorageArea
import app.androidrik.workspace.ssh.SshAuthType
import app.androidrik.workspace.ssh.SshUnknownHostKeyException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.koin.java.KoinJavaComponent
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import kotlin.uuid.Uuid

/** #2470. Real SSH + Compose card. Capture Android intents instead of sending documents to other apps. */
class SshPresentedFileDeviceTest {
    @get:Rule val rule = createAndroidComposeRule<SketchTestHostActivity>()

    @Test
    fun cardDownloadsOnDemandAndRetriesWithTheOriginalWorkspace() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val user = args.getString("sshUser").orEmpty()
        val password = args.getString("sshPassword").orEmpty()
        assumeTrue(user.isNotBlank() && password.isNotBlank())
        val context = rule.activity
        assertTrue((context.application as RikkaHubApp).awaitBootReady(45_000))
        val repo = KoinJavaComponent.getKoin().get<WorkspaceRepository>()
        val dir = "card-${Uuid.random()}"
        val draft = SshWorkspaceDraft(
            name = dir, host = args.getString("sshHost") ?: "127.0.0.1",
            port = args.getString("sshPort")?.toInt() ?: 22, username = user,
            authType = SshAuthType.PASSWORD, password = password, remoteDir = "/home/$user/$dir",
        )
        val key = try {
            repo.probeSsh(null, draft).hostKey
        } catch (e: SshUnknownHostKeyException) {
            e.hostKey
        }
        val ws = repo.saveSsh(null, draft.copy(hostKey = key))
        val name = "报告 data.dat"
        val bytes = ByteArray(360_012) { it.toByte() }
        val destination = File(context.cacheDir, "$dir.dat")
        try {
            val area = WorkspaceStorageArea.FILES
            repo.importFile(ws.id, area, "reports", name, bytes.inputStream())
            val present = createWorkspaceTools(ws.id, repo).single { it.name == "workspace_present_file" }
            val path = "~/$dir/reports/$name"
            val input = buildJsonObject { put("path", path); put("note", "SSH result") }
            val output = present.execute(input)
            val content = Json.parseToJsonElement((output.single() as UIMessagePart.Text).text).jsonObject
            assertEquals(path, content.getValue("path").jsonPrimitive.content)
            assertEquals(bytes.size.toString(), content.getValue("sizeBytes").jsonPrimitive.content)
            assertEquals(ws.id, content.getValue("workspaceId").jsonPrimitive.content)
            suspend fun shell(command: String) {
                val result = repo.executeCommand(ws.id, command)
                assertEquals(result.stderr, 0, result.exitCode)
            }
            shell("ln -s reports link && ln -s 'reports/$name' linked && mv 'reports/$name' held")
            val calls = LinkedBlockingQueue<Intent>()
            val registry = object : ActivityResultRegistryOwner {
                override val activityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
                    ) {
                        val intent = contract.createIntent(context, input)
                        calls.add(intent)
                        if (intent.action == Intent.ACTION_CREATE_DOCUMENT) {
                            dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(context.fileProviderUri(destination)))
                        } else dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                    }
                }
            }
            val tool = UIMessagePart.Tool("delivery", present.name, input.toString(), output)
            rule.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides registry) {
                    MaterialTheme {
                        PresentFileToolUI.Summary(ToolUIContext(tool, input, content, false, workspaceId = "other"))
                    }
                }
            }
            fun click(text: String) {
                rule.waitUntil(15_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
                rule.onNodeWithText(text).performClick()
            }
            fun nextIntent(): Intent {
                rule.waitUntil(15_000) { calls.isNotEmpty() }
                return calls.remove()
            }
            val retry = context.getString(R.string.tool_ui_ssh_file_retry)
            // Hold the workspace write lock to keep the transfer pending even on a fast loopback link.
            repo.withFileAccess(repo.workspaceAccess(ws.id)) {
                click(name)
                click(context.getString(R.string.cancel))
                rule.waitUntil(10_000) {
                    rule.onAllNodesWithText(context.getString(R.string.tool_ui_present_file_share))
                        .fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue(calls.isEmpty())
                rule.onNodeWithText(retry).assertDoesNotExist()
            }
            click(name)
            rule.waitUntil(15_000) { rule.onAllNodesWithText(retry).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(calls.isEmpty())
            shell("mv held 'reports/$name'")
            for (invalid in listOf("~/$dir/link/$name", "~/$dir/linked", "/etc/hosts", "~/$dir/../outside")) {
                assertTrue(runCatching { present.execute(buildJsonObject { put("path", invalid) }) }.isFailure)
            }
            click(retry)
            val open = nextIntent()
            assertEquals(Intent.ACTION_VIEW, open.action)
            assertTrue(open.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertArrayEquals(bytes, context.contentResolver.openInputStream(open.data!!)!!.use { it.readBytes() })
            click(context.getString(R.string.tool_ui_present_file_share))
            val chooser = nextIntent()
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            val share = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
            assertEquals(Intent.ACTION_SEND, share.action)
            val uri = share.clipData!!.getItemAt(0).uri
            assertTrue(open.data != uri)
            assertArrayEquals(bytes, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
            click(context.getString(R.string.tool_ui_present_file_export))
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, nextIntent().action)
            rule.waitUntil(15_000) { destination.length() == bytes.size.toLong() }
            assertArrayEquals(bytes, destination.readBytes())
        } finally {
            destination.delete()
            try {
                repo.deleteFile(ws.id, WorkspaceStorageArea.FILES, "reports", recursive = true)
                repo.executeCommand(ws.id, "rm -f link linked held")
            } finally {
                repo.delete(ws.id)
            }
        }
    }
}
