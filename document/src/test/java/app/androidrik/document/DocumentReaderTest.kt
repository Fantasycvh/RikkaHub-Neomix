package app.androidrik.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 文档"按单元抽"的单测（真实 zip 夹具，DOCX / PPTX / EPUB）。
 *
 * 为什么值得为它造夹具：这三条解析路径此前只有"整本抽"，**没有测试**；按单元抽一旦把索引算错，
 * 表现是"模型拿到第 2 章的内容却以为是第 1 章"——它能读、能答，只是答案对应错了页，用户很难发现。
 *
 * **PDF 不在这里测**：`PdfParser` 走 MuPDF 的 native 库（Android 侧才有），JVM 单测跑不了；
 * 它只在真机路径上验证（见 `docs/planning/roadmap.md`）。所以这里至少钉住"扩展名判定"这条不含 native 的逻辑。
 */
class DocumentReaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ---------- 扩展名判定 ----------

    @Test
    fun `formats are detected by extension case-insensitively`() {
        assertEquals(DocumentFormat.PDF, DocumentFormat.of("/upload/report.PDF"))
        assertEquals(DocumentFormat.DOCX, DocumentFormat.of("/workspace/notes.docx"))
        assertEquals(DocumentFormat.PPTX, DocumentFormat.of("slides.pptx"))
        assertEquals(DocumentFormat.EPUB, DocumentFormat.of("/upload/book.epub"))
        assertEquals(null, DocumentFormat.of("/workspace/main.kt"))
        assertEquals("没有扩展名就是普通文本，不该被当文档", null, DocumentFormat.of("/workspace/somefile"))
    }

    @Test
    fun `an unsupported document format fails instead of silently returning text`() {
        val file = tempFolder.newFile("legacy.doc")
        val error = assertThrows(IllegalArgumentException::class.java) {
            DocumentReader.read(file, "legacy.doc", startUnit = 1, unitCount = 1)
        }
        assertTrue(error.message!!.contains("unsupported document format"))
    }

    // ---------- 全文 facade（readAllText / fromMime / totalUnits 显式格式） ----------

    @Test
    fun `mime detection covers the four formats and tolerates parameters`() {
        assertEquals(DocumentFormat.PDF, DocumentFormat.fromMime("application/pdf"))
        assertEquals(
            DocumentFormat.DOCX,
            DocumentFormat.fromMime("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        )
        assertEquals(
            DocumentFormat.PPTX,
            DocumentFormat.fromMime("application/vnd.openxmlformats-officedocument.presentationml.presentation"),
        )
        assertEquals(DocumentFormat.EPUB, DocumentFormat.fromMime("application/epub+zip"))
        // 参数段（charset 等）与大小写归一化：附件 mime 经常带 "; charset=..."
        assertEquals(
            DocumentFormat.DOCX,
            DocumentFormat.fromMime(
                "APPLICATION/VND.OPENXMLFORMATS-OFFICEDOCUMENT.WORDPROCESSINGML.DOCUMENT; charset=utf-8",
            ),
        )
        assertEquals("纯文本/未注册的 mime 不是文档格式", null, DocumentFormat.fromMime("text/plain"))
        assertEquals(null, DocumentFormat.fromMime(""))
    }

    @Test
    fun `readAllText reads the whole document by path extension`() {
        val file = epub(listOf("chapter one", "chapter two"))

        val text = DocumentReader.readAllText(file, file.name)

        assertTrue(text.contains("chapter one"))
        assertTrue(text.contains("chapter two"))
    }

    @Test
    fun `readAllText honors an explicit format without relying on the file name`() {
        // 调用方手里有比文件名更权威的格式信息（附件 mime）时用显式重载
        val file = docx(listOf("only paragraph"))

        val text = DocumentReader.readAllText(DocumentFormat.DOCX, file)

        assertTrue(text.contains("only paragraph"))
        assertEquals("DOCX 无真实分页 ⇒ 总数未知", -1, DocumentReader.totalUnits(DocumentFormat.DOCX, file))
    }

    @Test
    fun `readAllText rejects unsupported formats like read does`() {
        val file = tempFolder.newFile("legacy.doc")

        val error = assertThrows(IllegalArgumentException::class.java) {
            DocumentReader.readAllText(file, file.name)
        }
        assertTrue(error.message!!.contains("unsupported document format"))
    }

    // ---------- DOCX ----------

    @Test
    fun `docx blocks are sliced by paragraph count`() {
        // 250 段 ⇒ 3 块（100 / 100 / 50）：第 2 块必须正好是第 101–200 段
        val paragraphs = (1..250).map { "para$it" }
        val file = docx(paragraphs)

        val first = DocxParser.parseBlocks(file, startBlock = 1, blockCount = 1)
        val second = DocxParser.parseBlocks(file, startBlock = 2, blockCount = 1)
        val third = DocxParser.parseBlocks(file, startBlock = 3, blockCount = 5)

        assertEquals(1, first.firstUnit)
        assertEquals(1, first.lastUnit)
        assertTrue(first.text.contains("para1"))
        assertFalse("第 1 块不该漏进第 101 段", first.text.contains("para101"))

        assertEquals(2, second.firstUnit)
        assertEquals(2, second.lastUnit)
        assertTrue(second.text.contains("para101"))
        assertTrue(second.text.contains("para200"))
        assertFalse(second.text.contains("para201"))

        assertEquals("最后一块只有 50 段，读 5 块也只到第 3 块", 3, third.lastUnit)
        assertTrue(third.text.contains("para250"))
    }

    @Test
    fun `docx reports an unknown total because it has no real pagination`() {
        val file = docx(listOf("only one paragraph"))

        val slice = DocxParser.parseBlocks(file, startBlock = 1, blockCount = 1)

        assertEquals("DOCX 没有真实分页 ⇒ 总数报 -1（未知），不假装知道", -1, slice.totalUnits)
        assertEquals("only one paragraph", slice.text)
    }

    @Test
    fun `an out of range docx block yields an empty slice`() {
        val file = docx(listOf("a", "b"))

        val slice = DocxParser.parseBlocks(file, startBlock = 99, blockCount = 1)

        assertEquals("", slice.text)
        assertEquals("空片段：lastUnit 必须小于 firstUnit", 98, slice.lastUnit)
    }

    // ---------- PPTX ----------

    @Test
    fun `pptx slides are addressed by number and sorted numerically`() {
        // slide2 / slide10 一起放：按字符串排序会把 slide10 排到 slide2 前面
        val file = pptx(mapOf(2 to "second slide", 10 to "tenth slide", 1 to "first slide"))

        assertEquals(3, PptxParser.slideCount(file))

        val second = PptxParser.parseSlides(file, startSlide = 2, slideCount = 1)
        assertEquals("按幻灯片号排序，不是按文件名排序", 2, second.firstUnit)
        assertTrue(second.text.contains("second slide"))
        assertFalse(second.text.contains("tenth slide"))

        val third = PptxParser.parseSlides(file, startSlide = 3, slideCount = 1)
        assertTrue("第 3 张应当是 slide10 的内容", third.text.contains("tenth slide"))
    }

    @Test
    fun `an out of range pptx slide yields an empty slice with the real total`() {
        val file = pptx(mapOf(1 to "only slide"))

        val slice = PptxParser.parseSlides(file, startSlide = 5, slideCount = 2)

        assertEquals("", slice.text)
        assertEquals(1, slice.totalUnits)
        assertEquals(4, slice.lastUnit)
    }

    // ---------- EPUB ----------

    @Test
    fun `epub sections follow the spine order`() {
        val file = epub(listOf("chapter one", "chapter two", "chapter three"))

        assertEquals(3, EpubParser.sectionCount(file))

        val second = EpubParser.parseSections(file, startSection = 2, sectionCount = 1)
        assertEquals(2, second.firstUnit)
        assertEquals(2, second.lastUnit)
        assertTrue(second.text.contains("chapter two"))
        assertFalse(second.text.contains("chapter one"))
        assertEquals(3, second.totalUnits)
    }

    @Test
    fun `an epub without an opf fails loudly`() {
        val file = zip("broken.epub", mapOf("mimetype" to "application/epub+zip"))

        assertThrows(IllegalStateException::class.java) {
            EpubParser.parseSections(file, startSection = 1, sectionCount = 1)
        }
    }

    // ---------- 夹具 ----------

    private fun docx(paragraphs: List<String>): File {
        val body = paragraphs.joinToString("") { """<w:p><w:r><w:t>${escape(it)}</w:t></w:r></w:p>""" }
        val xml = """<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="x"><w:body>$body</w:body></w:document>"""
        return zip("sample.docx", mapOf("word/document.xml" to xml))
    }

    private fun pptx(slides: Map<Int, String>): File {
        val entries = slides.entries.associate { (number, text) ->
            "ppt/slides/slide$number.xml" to
                """<?xml version="1.0" encoding="UTF-8"?><p:sld xmlns:a="a" xmlns:p="p"><p:cSld><p:sp><p:txBody><a:p><a:r><a:t>${escape(text)}</a:t></a:r></a:p></p:txBody></p:sp></p:cSld></p:sld>"""
        }
        return zip("sample.pptx", entries)
    }

    private fun epub(chapters: List<String>): File {
        val manifest = chapters.indices.joinToString("") { """<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>""" }
        val spine = chapters.indices.joinToString("") { """<itemref idref="c$it"/>""" }
        val opf = """<?xml version="1.0" encoding="UTF-8"?><package><manifest>$manifest</manifest><spine>$spine</spine></package>"""
        val container = """<?xml version="1.0" encoding="UTF-8"?><container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"""
        val entries = buildMap {
            put("META-INF/container.xml", container)
            put("OEBPS/content.opf", opf)
            chapters.forEachIndexed { index, text ->
                put("OEBPS/c$index.xhtml", "<html><body><p>${escape(text)}</p></body></html>")
            }
        }
        return zip("sample.epub", entries)
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;")

    private fun zip(name: String, entries: Map<String, String>): File {
        val file = File(tempFolder.newFolder(name.substringBeforeLast('.')), name)
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (path, content) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return file
    }

    // ---------- 全空即空（真机上实测到的 bug 的回归测试） ----------

    @Test
    fun `all-blank units produce an empty text instead of a header-only string`() {
        // 真机现象：纯图像 PDF 的回执是 "Page 1:\n\nPage 2:" —— 看着有内容，其实一个字的文本都没有，
        // 于是工具层不发 notice，用户/模型都不知道这是扫描件。
        val empty = assembleUnitText(listOf("Page 1:" to "", "Page 2:" to "   \n "))

        assertEquals("", empty)
    }

    @Test
    fun `a partially textless document keeps its page markers`() {
        // 只有部分是扫描页时（混排）不能丢页头：模型得知道"第 2 页没有文本"
        val mixed = assembleUnitText(listOf("Page 1:" to "hello", "Page 2:" to ""))

        assertTrue(mixed.contains("Page 1:"))
        assertTrue(mixed.contains("hello"))
        assertTrue("没有文本的页也要点名（否则模型不知道缺哪页）", mixed.contains("Page 2:"))
    }

    @Test
    fun `an image-only pptx reads as empty too`() {
        // 纯图片幻灯片：PPTX 与 PDF 是同源问题（"## Slide N" 页头）
        val file = pptxSlides(mapOf(1 to "", 2 to ""))

        assertTrue(PptxParser.parseSlides(file, startSlide = 1, slideCount = 5).text.isBlank())
    }

    private fun pptxSlides(slides: Map<Int, String>): File {
        val entries = slides.entries.associate { (number, text) ->
            "ppt/slides/slide$number.xml" to
                """<?xml version="1.0" encoding="UTF-8"?><p:sld xmlns:a="a" xmlns:p="p"><p:cSld>""" +
                (if (text.isBlank()) "<p:pic/>" else "<p:sp><p:txBody><a:p><a:r><a:t>$text</a:t></a:r></a:p></p:txBody></p:sp>") +
                "</p:cSld></p:sld>"
        }
        return zip("image-only.pptx", entries)
    }
}
