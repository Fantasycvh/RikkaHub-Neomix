package app.androidrik.rikkahub.data.files

import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.document.DocumentFormat
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AttachmentDocumentReaderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var parseCalls = 0
    private var throwOnParse = false

    // 注入假解析器：绕开 MuPDF JNI 与 Android 内置 SAX 在纯 JVM 单测中的限制，专门测缓存与格式分流逻辑
    private val reader by lazy {
        AttachmentDocumentReader(
            cacheDir = temp.root.resolve("cache"),
            parseDocument = { format: DocumentFormat, file: File ->
                parseCalls++
                if (throwOnParse) throw IllegalArgumentException("corrupt ${file.name}")
                "parsed-$format-${file.length()}-${file.lastModified()}"
            },
        )
    }

    private val cachedFiles: List<File>
        get() = temp.root.resolve("cache/document_text").listFiles()
            .orEmpty().filter { it.extension == "txt" }.toList()

    private fun pptx(name: String = "a.pptx"): File = temp.root.resolve(name).also { file ->
        ZipOutputStream(file.outputStream()).use {
            it.putNextEntry(ZipEntry("[Content_Types].xml"))
            it.write("<Types/>".toByteArray())
        }
    }

    private fun readPptx(file: File) = reader.read(
        file,
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    )

    @Test
    fun `plain text is read as is and not cached`() {
        val file = temp.newFile("a.md").apply { writeText("# 标题\n正文") }

        assertEquals(DocumentContent.Text("# 标题\n正文"), reader.read(file, "text/markdown"))
        assertTrue(cachedFiles.isEmpty())
    }

    @Test
    fun `utf-16 text is decoded`() {
        val file = temp.newFile("a.txt").apply { writeText("hello 你好", Charsets.UTF_16) }

        assertEquals(DocumentContent.Text("hello 你好"), reader.read(file, "text/plain"))
    }

    @Test
    fun `binary formats without a parser are not sent as garbage`() {
        val result = reader.read(pptx("a.xlsx"), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
        assertTrue((result as DocumentContent.Unreadable).reason.contains("cannot be read as text: a.xlsx"))

        val legacyDoc = temp.newFile("legacy.doc").apply {
            writeBytes(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0, 1, 2))
        }
        assertTrue(reader.read(legacyDoc, "application/msword") is DocumentContent.Unreadable)
    }

    @Test
    fun `empty and missing files`() {
        assertEquals(DocumentContent.Text(""), reader.read(temp.newFile("empty.txt"), "text/plain"))
        assertTrue(reader.read(temp.root.resolve("gone.pdf"), "application/pdf") is DocumentContent.Unreadable)
    }

    @Test
    fun `parsed text is reused until the file changes`() {
        val file = pptx()
        readPptx(file)
        assertEquals(1, parseCalls)
        // 改掉缓存内容，读到它就说明没有重新解析
        cachedFiles.single().writeText("from cache")
        assertEquals(DocumentContent.Text("from cache"), readPptx(file))
        assertEquals(1, parseCalls)

        file.setLastModified(file.lastModified() - 10_000)
        assertNotEquals(DocumentContent.Text("from cache"), readPptx(file))
        assertEquals(2, parseCalls)
    }

    @Test
    fun `failed parsing is not cached`() {
        val broken = temp.newFile("a.pdf").apply { writeText("not a pdf") }
        throwOnParse = true
        assertTrue(reader.read(broken, "application/pdf") is DocumentContent.Unreadable)
        assertTrue(cachedFiles.isEmpty())

        throwOnParse = false
        assertTrue(reader.read(broken, "application/pdf") is DocumentContent.Text)
        assertEquals(1, cachedFiles.size)
    }

    @Test
    fun `forgetting a deleted file removes only its own cache`() {
        val kept = pptx("kept.pptx")
        val deleted = pptx("deleted.pptx")
        readPptx(kept)
        readPptx(deleted)
        // 文件改动后留下的旧版本缓存也要一起删
        deleted.setLastModified(deleted.lastModified() - 10_000)
        readPptx(deleted)
        assertEquals(3, cachedFiles.size)

        deleted.delete()
        reader.forget(listOf(deleted))

        assertEquals(1, cachedFiles.size)
        cachedFiles.single().writeText("from cache")
        assertEquals(DocumentContent.Text("from cache"), readPptx(kept))
    }

    @Test
    fun `short id depends on the stored file only`() {
        val a = UIMessagePart.Document(url = "file:///data/upload/a.pdf", fileName = "x.pdf", mime = "application/pdf")

        assertEquals(8, a.shortId.length)
        assertEquals(a.shortId, a.copy(url = "file:///other/upload/a.pdf", fileName = "y.pdf").shortId)
        assertNotEquals(a.shortId, a.copy(url = "file:///data/upload/b.pdf").shortId)
    }
}
