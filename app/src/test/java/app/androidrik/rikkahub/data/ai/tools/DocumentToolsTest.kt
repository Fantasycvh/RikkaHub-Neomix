package app.androidrik.rikkahub.data.ai.tools

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.DocumentMetadata
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.metadataAs
import android.app.Application
import app.androidrik.ai.provider.Model
import app.androidrik.rikkahub.data.ai.transformers.TransformerContext
import app.androidrik.rikkahub.data.ai.transformers.buildDocumentPrompt
import app.androidrik.rikkahub.data.ai.transformers.shouldAllowDocumentPreview
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.files.DocumentContent
import app.androidrik.rikkahub.data.files.shortId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentToolsTest {
    private val long = UIMessagePart.Document(url = "file:///upload/long.pdf", fileName = "年报.pdf", mime = "application/pdf")
    private val short = UIMessagePart.Document(url = "file:///upload/short.txt", fileName = "note.txt", mime = "text/plain")
    private val longText = (1..40).joinToString("") { "---Page $it:\n${"第${it}页的内容。\n".repeat(100)}" }

    private fun read(document: UIMessagePart.Document) =
        DocumentContent.Text(if (document.shortId == long.shortId) longText else "short")

    private fun call(input: String): UIMessagePart.Text = runBlocking {
        createDocumentTools(listOf(long, short), ::read).single()
            .execute(Json.parseToJsonElement(input)).single() as UIMessagePart.Text
    }

    @Test
    fun `a whitespace spanning match must not return the entire document`() {
        val result = searchDocument("alpha" + " ".repeat(100_000) + "beta", "alpha beta", 0)
        assertTrue(result.contains("offset 0"))
        assertTrue(result.length < 1000)
        assertTrue(searchDocument("abc", "a".repeat(10_000), 0).startsWith("[ERROR"))
        assertTrue(searchDocument("x".repeat(50_000), "x", 0).startsWith("[50000 matches, showing the first 20, next offset: 20]"))
    }

    @Test
    fun `tool is only offered when there is a long document`() = runBlocking {
        assertTrue(createDocumentTools(emptyList(), ::read).isEmpty())
        assertTrue(createDocumentTools(listOf(short), ::read).isEmpty())
        assertEquals(READ_DOCUMENT_TOOL, createDocumentTools(listOf(short, long), ::read).single().name)
    }

    @Test
    fun `files attached after the regenerated reply are not accessible`() = runBlocking {
        val earlier = long.copy(url = "file:///upload/earlier.pdf", fileName = "earlier.pdf")
        val messages = listOf(
            UIMessage(role = MessageRole.USER, parts = listOf(short)),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("reply"))),
            UIMessage(role = MessageRole.USER, parts = listOf(long)),
        )

        assertTrue(createDocumentTools(messages.take(1).attachedDocuments(), ::read).isEmpty())

        val history = listOf(UIMessage(role = MessageRole.USER, parts = listOf(earlier))) + messages.take(2)
        val output = createDocumentTools(history.attachedDocuments()) { DocumentContent.Text(longText) }.single()
            .execute(Json.parseToJsonElement("""{"file_id":"${long.shortId}"}""")).single() as UIMessagePart.Text
        assertTrue(output.text.startsWith("[ERROR, unknown file_id"))
        assertTrue("earlier.pdf" in output.text)
        assertFalse(long.fileName in output.text)
    }

    @Test
    fun `following next offset returns the whole text`() {
        val result = StringBuilder()
        var offset: Int? = 0
        while (offset != null) {
            val output = call("""{"file_id":"${long.shortId}","offset":$offset}""").text
            result.append(output.substringAfter("]\n"))
            offset = Regex("next offset: (\\d+)").find(output.lineSequence().first())?.groupValues?.get(1)?.toInt()
        }

        assertTrue(longText.length > MAX_INLINE_DOCUMENT_CHARS)
        assertEquals(longText, result.toString())
    }

    @Test
    fun `reading does not split surrogate pairs`() {
        val text = "a" + "😀".repeat(10)

        val first = readDocumentRange(text, offset = 0, maxChars = 4)

        assertEquals("[chars 0-3 of 21, next offset: 3]\na😀", first)
    }

    @Test
    fun `offset past the end reports the length`() {
        assertEquals("[ERROR, offset 9 is out of range, the file has 3 characters]", readDocumentRange("abc", 9))
        assertEquals("[ERROR, offset 9 is out of range, the file has 3 characters]", searchDocument("abc", "a", 9))
    }

    @Test
    fun `search reports page and usable offsets`() {
        val text = "---Page 1:\nintro\n---Page 2:\nNet Profit was 5\n"

        val output = searchDocument(text, "net profit", 0)

        assertEquals("[1 matches]\noffset ${text.indexOf("Net")} (page 2): ...$SNIPPET...", output)
    }

    @Test
    fun `search works with local Page N marker format`() {
        val text = "Page 1:\nintro\nPage 2:\nNet Profit was 5\n"
        val output = searchDocument(text, "net profit", 0)
        assertTrue(output.startsWith("[1 matches]\noffset ${text.indexOf("Net")} (page 2): ..."))
        assertEquals(2, documentPageCount(text))
    }

    @Test
    fun `search matches across line breaks but not as a regex`() {
        assertTrue(searchDocument("公司净\n利润增长", "净利润", 0).startsWith("[1 matches]"))
        assertTrue(searchDocument("net\nprofit", "net profit", 0).startsWith("[1 matches]"))
        assertEquals("[no matches]", searchDocument("abc", "a.c", 0))
        assertTrue(searchDocument("cost (a.c) \\E 😀", "(a.c) \\E 😀", 0).startsWith("[1 matches]"))
    }

    @Test
    fun `search continues from next offset`() {
        val text = "key ".repeat(5)

        val first = searchDocument(text, "key", 0, maxResults = 2)
        assertTrue(first.startsWith("[5 matches, showing the first 2, next offset: 8]"))
        assertTrue(searchDocument(text, "key", 8, maxResults = 5).startsWith("[3 matches from offset 8]\noffset 8"))
    }

    @Test
    fun `unknown id lists the files and result carries the file name`() {
        val unknown = call("""{"file_id":"nope"}""")
        assertTrue(unknown.text.contains("${long.shortId}: 年报.pdf"))
        assertTrue(unknown.text.contains("${short.shortId}: note.txt"))

        val found = call("""{"file_id":"${long.shortId}","offset":null,"query":""}""")
        assertTrue(found.text.startsWith("[chars 0-"))
        assertEquals("年报.pdf", found.metadataAs<DocumentMetadata>()?.documentName)
    }

    @Test
    fun `long documents are previewed only when they can be read later`() {
        val content = DocumentContent.Text(longText)

        val preview = buildDocumentPrompt(long, content, path = "/upload/long.pdf", canReadMore = true)
        assertTrue(
            preview.startsWith(
                "<UploadFile id=\"${long.shortId}\" name=\"年报.pdf\" path=\"/upload/long.pdf\" " +
                    "chars=\"${longText.length}\" pages=\"40\">",
            ),
        )
        assertTrue(preview.length < 2_000)
        assertTrue(READ_DOCUMENT_TOOL in preview)

        val full = buildDocumentPrompt(long, content, path = null, canReadMore = false)
        assertTrue(longText in full)
        assertFalse(READ_DOCUMENT_TOOL in full)
    }

    @Test
    fun `on-demand read setting gates both tool offering and long document preview`() {
        val content = DocumentContent.Text(longText)
        val modelWithTools = Model().let { base ->
            base.copy(abilities = base.abilities + app.androidrik.ai.provider.ModelAbility.TOOL)
        }

        for (canReadDocumentsInCtx in listOf(false, true)) {
            val enabledSettings = Settings(documentOnDemandRead = true)
            val disabledSettings = Settings(documentOnDemandRead = false)

            // 开启开关：模型支持工具时提供 read_document，转换器在带工具时只附预览
            if (canReadDocumentsInCtx) {
                assertTrue(shouldOfferDocumentReadTool(enabledSettings, modelWithTools))
            }
            val enabledCtx = TransformerContext(
                context = Application(),
                model = modelWithTools,
                assistant = Assistant(),
                settings = enabledSettings,
                canReadDocuments = canReadDocumentsInCtx,
            )
            assertEquals(canReadDocumentsInCtx, shouldAllowDocumentPreview(enabledCtx))
            val enabledPrompt = buildDocumentPrompt(
                long, content, path = null, canReadMore = shouldAllowDocumentPreview(enabledCtx),
            )
            if (canReadDocumentsInCtx) {
                assertTrue(READ_DOCUMENT_TOOL in enabledPrompt)
                assertTrue(longText !in enabledPrompt)
            } else {
                assertTrue(longText in enabledPrompt)
            }

            // 关闭开关：一律不注册 read_document 工具，即使 ctx.canReadDocuments 为真也不裁剪成长预览
            assertFalse(shouldOfferDocumentReadTool(disabledSettings, modelWithTools))
            val disabledCtx = TransformerContext(
                context = Application(),
                model = modelWithTools,
                assistant = Assistant(),
                settings = disabledSettings,
                canReadDocuments = canReadDocumentsInCtx,
            )
            assertFalse(shouldAllowDocumentPreview(disabledCtx))
            val disabledPrompt = buildDocumentPrompt(
                long, content, path = null, canReadMore = shouldAllowDocumentPreview(disabledCtx),
            )
            assertTrue(longText in disabledPrompt)
            assertFalse(READ_DOCUMENT_TOOL in disabledPrompt)
        }

        val noToolModel = Model()
        if (app.androidrik.ai.provider.ModelAbility.TOOL !in noToolModel.abilities) {
            assertFalse(shouldOfferDocumentReadTool(Settings(documentOnDemandRead = true), noToolModel))
        }
    }

    @Test
    fun `short documents are inlined unchanged`() {
        val table = "| a | b |\n| --- | --- |\n| 1 | 2 |"

        val prompt = buildDocumentPrompt(short, DocumentContent.Text(table), path = null, canReadMore = true)

        assertEquals("<UploadFile name=\"note.txt\">\n```\n$table\n```\n</UploadFile>", prompt)
    }

    private companion object {
        const val SNIPPET = "---Page 1: intro ---Page 2: Net Profit was 5"
    }
}
