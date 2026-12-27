package app.androidrik.document.pdf

import app.androidrik.document.PdfPureKotlinPreview
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import java.util.zip.Deflater

class PdfByteSourceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun fixture(name: String): File = File(javaClass.getResource("/pdf/$name")!!.toURI())

    @Test
    fun tinyPagedByteSourceMatchesInMemoryByteArrayAcrossAllFixtures() {
        val fixtures = listOf(
            "broken_xref.pdf",
            "chrome_rtl_vertical.pdf",
            "cjk_predefined_cmap.pdf",
            "clipping_forms.pdf",
            "encrypted_aes_128.pdf",
            "encrypted_aes_256.pdf",
            "encrypted_rc4_128.pdf",
            "encrypted_rc4_40.pdf",
            "encrypted_user_password.pdf",
            "filters_encodings.pdf",
            "incremental.pdf",
            "no_xref.pdf",
            "object_streams.pdf",
            "truncated.pdf",
            "type3_annots.pdf",
        )
        for (name in fixtures) {
            val file = fixture(name)
            if (name == "encrypted_user_password.pdf") {
                assertThrows(name, PdfException::class.java) {
                    PdfFile(file.readBytes()).close()
                }
                assertThrows(name, PdfException::class.java) {
                    PdfPureKotlinPreview.extractWithMetrics(file, pageSize = 64, maxCachedPages = 2)
                }
                continue
            }
            val memoryPages = PdfFile(file.readBytes()).use { pdf ->
                val extractor = PdfTextExtractor(pdf)
                pdf.pages().map { extractor.extract(it) }
            }
            val pagedPages = PdfFile.open(file, pageSize = 64, maxCachedPages = 2).use { pdf ->
                val extractor = PdfTextExtractor(pdf)
                pdf.pages().map { extractor.extract(it) }
            }
            assertEquals("Per-page parity failed for $name", memoryPages, pagedPages)

            val fullFromMemory = PdfPureKotlinPreview.parserPdf(file)
            val fullFromTinyPages = PdfPureKotlinPreview.extractWithMetrics(
                file,
                pageSize = 64,
                maxCachedPages = 2,
            ).value
            assertEquals("Full text parity failed for $name", fullFromMemory, fullFromTinyPages)
        }
    }

    @Test
    fun crossPagePatternSearchAndRangeReadsAreExact() {
        val payload = buildString {
            append("0123456789ABCDEF") // page 0 (0..15)
            append("0123456789endstr") // page 1 (16..31) - split right inside "endstream"!
            append("eam_middle______") // page 2 (32..47)
            append("____startxref_12") // page 3 (48..63)
            append("34end_trailer___") // page 4 (64..79)
        }.toByteArray(Charsets.ISO_8859_1)

        val file = tempFolder.newFile("cross-page.bin")
        file.writeBytes(payload)

        val endstream = "endstream".toByteArray(Charsets.ISO_8859_1)
        val startxref = "startxref".toByteArray(Charsets.ISO_8859_1)

        PagedFilePdfByteSource(file, pageSize = 16, maxCachedPages = 2).use { paged ->
            assertEquals(payload.size.toLong(), paged.size)
            assertEquals(26L, paged.indexOf(endstream, 0L))
            assertEquals(-1L, paged.indexOf(endstream, 27L))
            assertEquals(52L, paged.lastIndexOf(startxref, paged.size - 1L))
            assertEquals(52L, paged.lastIndexOf(startxref, 52L))
            assertEquals(-1L, paged.lastIndexOf(startxref, 51L))
            assertArrayEquals(
                payload.copyOfRange(24, 42),
                paged.readRange(24L, 18),
            )
            assertEquals("89endstream", paged.readAscii(24L, 11))
        }
    }

    @Test
    fun lazyStreamSkipsImagePayloadsInScannedPdf() {
        val scannedPdf = tempFolder.newFile("large-scanned.pdf")
        buildSyntheticPdf(
            target = scannedPdf,
            pageCount = 10,
            payloadBytesPerPage = 400 * 1024,
            alternateJpegAndFlate = true,
            pageTextProvider = { null },
        )
        val totalSize = scannedPdf.length()
        assertTrue("Synthetic scanned PDF should be > 3.5 MiB, was $totalSize", totalSize > 3_500_000L)

        val countResult = PdfPureKotlinPreview.pageCountWithMetrics(scannedPdf)
        assertEquals(10, countResult.value)
        assertTrue(
            "pageCount read too much from disk: ${countResult.metrics.bytesReadFromDisk} / $totalSize",
            countResult.metrics.bytesReadFromDisk < totalSize / 20L,
        )

        val sliceResult = PdfPureKotlinPreview.parsePagesWithMetrics(scannedPdf, startPage = 1, pageCount = 10)
        assertEquals("", sliceResult.value.text)
        assertEquals(10, sliceResult.value.totalUnits)
        assertTrue(
            "parsePages on scanned PDF read image payloads: ${sliceResult.metrics.bytesReadFromDisk} / $totalSize",
            sliceResult.metrics.bytesReadFromDisk < totalSize / 20L,
        )

        val fullResult = PdfPureKotlinPreview.extractWithMetrics(scannedPdf)
        assertTrue(fullResult.value.replace(Regex("---Page \\d+:"), "").isBlank())
        assertTrue(
            "parserPdf on scanned PDF read image payloads: ${fullResult.metrics.bytesReadFromDisk} / $totalSize",
            fullResult.metrics.bytesReadFromDisk < totalSize / 20L,
        )
    }

    @Test
    fun singlePageWindowReadsOnlyTargetPageAndSkipsImageStreams() {
        val mixedPdf = tempFolder.newFile("mixed-pages.pdf")
        buildSyntheticPdf(
            target = mixedPdf,
            pageCount = 10,
            payloadBytesPerPage = 250 * 1024,
            alternateJpegAndFlate = false,
            pageTextProvider = { pageNum -> "UniqueTextPage-$pageNum" },
        )
        val totalSize = mixedPdf.length()
        assertTrue(totalSize > 2_000_000L)

        val sliceResult = PdfPureKotlinPreview.parsePagesWithMetrics(mixedPdf, startPage = 5, pageCount = 1)
        val slice = sliceResult.value
        assertEquals(5, slice.firstUnit)
        assertEquals(5, slice.lastUnit)
        assertEquals(10, slice.totalUnits)
        assertTrue(slice.text.contains("UniqueTextPage-5"))
        assertFalse(slice.text.contains("UniqueTextPage-4"))
        assertFalse(slice.text.contains("UniqueTextPage-6"))
        assertTrue(
            "Single-page read touched too much of file: ${sliceResult.metrics.bytesReadFromDisk} / $totalSize",
            sliceResult.metrics.bytesReadFromDisk < totalSize / 10L,
        )

        val outOfRange = PdfPureKotlinPreview.parsePages(mixedPdf, startPage = 999, pageCount = 1)
        assertEquals("", outOfRange.text)
        assertEquals(999, outOfRange.firstUnit)
        assertEquals(998, outOfRange.lastUnit)
        assertEquals(10, outOfRange.totalUnits)
    }

    @Test
    fun errorContractAndSafetyLimitsAreEnforcedWithoutLeakingHandles() {
        val garbage = tempFolder.newFile("not-a-pdf.pdf")
        garbage.writeText("plain text pretending to be a pdf %!not-pdf", Charsets.UTF_8)

        assertThrows(PdfException::class.java) { PdfPureKotlinPreview.parserPdf(garbage) }
        assertThrows(PdfException::class.java) { PdfPureKotlinPreview.pageCount(garbage) }
        assertThrows(PdfException::class.java) { PdfPureKotlinPreview.parsePages(garbage, 1, 1) }

        val lockedCopy = tempFolder.newFile("locked.pdf")
        fixture("encrypted_user_password.pdf").copyTo(lockedCopy, overwrite = true)
        assertThrows(PdfException::class.java) { PdfPureKotlinPreview.parserPdf(lockedCopy) }
        assertThrows(PdfException::class.java) { PdfPureKotlinPreview.pageCount(lockedCopy) }
        assertThrows(PdfException::class.java) { PdfPureKotlinPreview.parsePages(lockedCopy, 1, 1) }
        assertTrue("PagedFilePdfByteSource leaked file handle on exception", lockedCopy.delete())

        // 解压炸弹必须显式抛 PdfException，而不是静默截断
        val zeros = ByteArray(1024 * 1024)
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        val compressed = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        repeat(34) {
            deflater.setInput(zeros)
            while (!deflater.needsInput()) {
                val n = deflater.deflate(buf)
                if (n > 0) compressed.write(buf, 0, n)
            }
        }
        deflater.finish()
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) compressed.write(buf, 0, n)
        }
        deflater.end()

        assertThrows(PdfException::class.java) {
            PdfFilters.decode(compressed.toByteArray(), listOf("FlateDecode"), listOf(null))
        }
    }

    private fun buildSyntheticPdf(
        target: File,
        pageCount: Int,
        payloadBytesPerPage: Int,
        alternateJpegAndFlate: Boolean,
        pageTextProvider: (Int) -> String?,
    ) {
        val random = Random(42L)
        val pageIds = ArrayList<Int>(pageCount)
        val entries = ArrayList<Pair<Int, ByteArray>>(pageCount * 3)
        var nextId = 3

        for (index in 0 until pageCount) {
            val pageNum = index + 1
            val pageId = nextId++
            val imgId = nextId++
            val contentId = nextId++
            pageIds += pageId

            val isJpeg = alternateJpegAndFlate && (index % 2 == 1)
            val rawImage = ByteArray(payloadBytesPerPage)
            random.nextBytes(rawImage)
            if (isJpeg) {
                rawImage[0] = 0xFF.toByte()
                rawImage[1] = 0xD8.toByte()
                rawImage[rawImage.lastIndex - 1] = 0xFF.toByte()
                rawImage[rawImage.lastIndex] = 0xD9.toByte()
            }
            val filterName = if (isJpeg) "DCTDecode" else "FlateDecode"
            val imgHeader = "<< /Type /XObject /Subtype /Image /Width 100 /Height 100 " +
                "/ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /$filterName " +
                "/Length ${rawImage.size} >>\nstream\n"
            val imgBody = ByteArrayOutputStream().apply {
                write(imgHeader.toByteArray(Charsets.ISO_8859_1))
                write(rawImage)
                write("\nendstream\n".toByteArray(Charsets.ISO_8859_1))
            }.toByteArray()
            entries += imgId to imgBody

            val pageText = pageTextProvider(pageNum)
            // 扫描页也发出 `/Im0 Do`，直接验证 PdfTextExtractor 对 Image XObject 不触发读盘和解码
            val contentStream = if (pageText != null) {
                "q 400 0 0 500 50 50 cm /Im0 Do Q BT /F1 12 Tf 72 720 Td ($pageText) Tj ET"
            } else {
                "q 400 0 0 500 50 50 cm /Im0 Do Q"
            }
            val contentBody = "<< /Length ${contentStream.length} >>\nstream\n$contentStream\nendstream\n"
            entries += contentId to contentBody.toByteArray(Charsets.ISO_8859_1)

            val pageDict = buildString {
                append("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] ")
                append("/Resources << ")
                if (pageText != null) append("/Font << /F1 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >> ")
                append("/XObject << /Im0 $imgId 0 R >> >> ")
                append("/Contents $contentId 0 R >>\n")
            }
            entries += pageId to pageDict.toByteArray(Charsets.ISO_8859_1)
        }

        val finalOut = ByteArrayOutputStream()
        val offsets = LinkedHashMap<Int, Long>()
        fun emitObj(id: Int, body: ByteArray) {
            offsets[id] = finalOut.size().toLong()
            finalOut.write("$id 0 obj\n".toByteArray(Charsets.ISO_8859_1))
            finalOut.write(body)
            finalOut.write("endobj\n".toByteArray(Charsets.ISO_8859_1))
        }

        finalOut.write("%PDF-1.4\n".toByteArray(Charsets.ISO_8859_1))
        emitObj(1, "<< /Type /Catalog /Pages 2 0 R >>\n".toByteArray(Charsets.ISO_8859_1))
        val kids = pageIds.joinToString(" ") { "$it 0 R" }
        emitObj(2, "<< /Type /Pages /Count $pageCount /Kids [$kids] >>\n".toByteArray(Charsets.ISO_8859_1))
        for ((id, body) in entries) {
            emitObj(id, body)
        }

        val xrefOffset = finalOut.size().toLong()
        finalOut.write("xref\n0 $nextId\n0000000000 65535 f \n".toByteArray(Charsets.ISO_8859_1))
        for (id in 1 until nextId) {
            val off = offsets[id] ?: 0L
            finalOut.write(String.format("%010d 00000 n \n", off).toByteArray(Charsets.ISO_8859_1))
        }
        finalOut.write(
            "trailer\n<< /Size $nextId /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n"
                .toByteArray(Charsets.ISO_8859_1),
        )
        target.writeBytes(finalOut.toByteArray())
    }
}
