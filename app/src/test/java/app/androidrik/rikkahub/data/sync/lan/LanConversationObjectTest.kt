package app.androidrik.rikkahub.data.sync.lan

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.export.collectAttachmentUrls
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.utils.JsonInstant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.uuid.Uuid

class LanConversationObjectTest {
    @get:Rule val temp = TemporaryFolder()

    @Test(expected = IllegalArgumentException::class)
    fun `missing topology does not allow duplicate readable node IDs in LAN snapshots`() = runBlocking {
        val root = MessageNode(messages = listOf(UIMessage.user("root")))
        val missing = Uuid.random()
        val leaf = MessageNode(parentId = missing, messages = listOf(UIMessage.user("leaf")))
        val original = Conversation(
            assistantId = Uuid.random(), messageNodes = listOf(root, leaf, leaf), activeLeafNodeId = leaf.id,
            missingNodeParents = mapOf(missing to root.id),
        )
        val capture = captureLanConversation(original, temp.newFolder(), temp.newFile(), JsonInstant)
        materializeLanConversation(capture.manifest, temp.newFolder(), JsonInstant) { capture.objectFiles[it] }
        Unit
    }

    @Test
    fun `missing root and active leaf topology survive LAN transfer without mixing sibling branches`() = runBlocking {
        val root = Uuid.random()
        val badLeaf = Uuid.random()
        val active = MessageNode(parentId = root, messages = listOf(UIMessage.user("active")))
        val side = MessageNode(parentId = root, messages = listOf(UIMessage.user("side")))
        for (leafParent in listOf(active.id, root)) {
            val original = Conversation(
                assistantId = Uuid.random(), messageNodes = listOf(active, side), activeLeafNodeId = badLeaf,
                missingNodeParents = mapOf(root to null, badLeaf to leafParent),
            )
            val objectFile = temp.newFile()
            val capture = captureLanConversation(original, temp.newFolder(), objectFile, JsonInstant)
            val imported = materializeLanConversation(capture.manifest, temp.newFolder(), JsonInstant) { digest ->
                capture.objectFiles[digest]
            }
            assertEquals(original.missingNodeParents, imported.missingNodeParents)
            assertEquals(original.pathNodes().map { it.id }, imported.pathNodes().map { it.id })
            assertEquals(capture.manifest.sha256,
                captureLanConversation(imported, temp.newFolder(), temp.newFile(), JsonInstant).manifest.sha256)
        }
    }

    @Test
    fun `portable conversation keeps branch and referenced file across device roots`() = runBlocking {
        val sourceRoot = temp.newFolder("source")
        val destinationRoot = temp.newFolder("destination")
        val file = File(File(sourceRoot, "upload").apply { mkdir() }, "photo.png").apply {
            writeText("fixture bytes")
            check(setLastModified(1_700_000_000_000))
        }
        val first = MessageNode(messages = listOf(UIMessage(role = MessageRole.USER,
            parts = listOf(UIMessagePart.Image(url = "file://${file.absolutePath.replace(File.separatorChar, '/')}")))))
        val branch = MessageNode(parentId = first.id, messages = listOf(UIMessage(role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("answer")))))
        val original = Conversation(assistantId = Uuid.random(), messageNodes = listOf(first, branch),
            activeLeafNodeId = branch.id, workspaceCwd = "/device-private-workspace")
        val objectFile = temp.newFile()
        val capture = captureLanConversation(original, sourceRoot, objectFile, JsonInstant)
        assertFalse(objectFile.readText().contains("device-private-workspace"))
        assertFalse(objectFile.readText().contains("photo.png"))
        val received = LanObjectStore(temp.newFolder("incoming"))
        val result = receiveLanObjects(listOf(capture.manifest), received,
            sourceSize = { capture.objectFiles.getValue(it).length() },
            readRange = { digest, start, size -> readLanFileRange(capture.objectFiles.getValue(digest), start, size) },
        )
        assertTrue(result.remainingObjects.isEmpty())
        val imported = materializeLanConversation(capture.manifest, received, destinationRoot, JsonInstant)
        assertEquals(original.id, imported.id)
        assertEquals(branch.id, imported.activeLeafNodeId)
        assertEquals(first.id, imported.messageNodes.last().parentId)
        val destination = File(imported.collectAttachmentUrls().single().removePrefix("file://"))
        assertTrue(destination.canonicalFile.toPath().startsWith(destinationRoot.canonicalFile.toPath()))
        assertEquals(file.readText(), destination.readText())
        assertEquals(file.lastModified(), destination.lastModified())
        assertEquals(capture.manifest.sha256,
            captureLanConversation(imported, destinationRoot, temp.newFile(), JsonInstant).manifest.sha256)
    }
}
