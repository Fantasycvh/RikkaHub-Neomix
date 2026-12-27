package app.androidrik.document

import app.androidrik.document.pdf.PagedFilePdfByteSource
import app.androidrik.document.pdf.PdfException
import app.androidrik.document.pdf.PdfFile
import app.androidrik.document.pdf.PdfTextExtractor
import java.io.File

/**
 * 纯 Kotlin + 分块惰性流 PDF 解析预览入口。
 *
 * 在对比验收阶段与现有 MuPDF [PdfParser] 并行共存，不修改现网调用链路；
 * 验证通过后再替代 [PdfParser] 内部实现。
 */
object PdfPureKotlinPreview {
    data class ReadMetrics(
        val pageCount: Int,
        val bytesReadFromDisk: Long,
        val pageLoadCount: Long,
        val durationMs: Long,
    )

    data class ExtractionResult<T>(
        val value: T,
        val metrics: ReadMetrics,
    )

    fun parserPdf(file: File): String = extractWithMetrics(file).value

    fun pageCount(file: File): Int = pageCountWithMetrics(file).value

    fun parsePages(file: File, startPage: Int, pageCount: Int): DocumentSlice =
        parsePagesWithMetrics(file, startPage, pageCount).value

    fun extractWithMetrics(
        file: File,
        pageSize: Int = PagedFilePdfByteSource.DEFAULT_PAGE_SIZE,
        maxCachedPages: Int = PagedFilePdfByteSource.DEFAULT_MAX_CACHED_PAGES,
    ): ExtractionResult<String> {
        val startedNs = System.nanoTime()
        PdfFile.open(file, pageSize = pageSize, maxCachedPages = maxCachedPages).use { pdf ->
            val pages = pdf.pages()
            if (pages.isEmpty()) throw PdfException("No pages found in PDF")
            val extractor = PdfTextExtractor(pdf)
            val result = StringBuilder()
            var succeededPages = 0
            var firstError: Throwable? = null
            pages.forEachIndexed { i, page ->
                result.append("---")
                result.append("Page ${i + 1}:\n")
                val text = try {
                    extractor.extract(page).also { succeededPages++ }
                } catch (e: PdfException) {
                    throw e
                } catch (e: Exception) {
                    if (firstError == null) firstError = e
                    ""
                }
                result.append(text)
                result.appendLine()
            }
            if (succeededPages == 0 && firstError != null) {
                throw firstError
            }
            val durationMs = (System.nanoTime() - startedNs) / 1_000_000L
            return ExtractionResult(
                value = result.toString(),
                metrics = ReadMetrics(
                    pageCount = pages.size,
                    bytesReadFromDisk = pdf.bytesReadFromDisk,
                    pageLoadCount = pdf.pageLoadCount,
                    durationMs = durationMs,
                ),
            )
        }
    }

    fun pageCountWithMetrics(
        file: File,
        pageSize: Int = PagedFilePdfByteSource.DEFAULT_PAGE_SIZE,
        maxCachedPages: Int = PagedFilePdfByteSource.DEFAULT_MAX_CACHED_PAGES,
    ): ExtractionResult<Int> {
        val startedNs = System.nanoTime()
        PdfFile.open(file, pageSize = pageSize, maxCachedPages = maxCachedPages).use { pdf ->
            val pages = pdf.pages()
            if (pages.isEmpty()) throw PdfException("No pages found in PDF")
            val durationMs = (System.nanoTime() - startedNs) / 1_000_000L
            return ExtractionResult(
                value = pages.size,
                metrics = ReadMetrics(
                    pageCount = pages.size,
                    bytesReadFromDisk = pdf.bytesReadFromDisk,
                    pageLoadCount = pdf.pageLoadCount,
                    durationMs = durationMs,
                ),
            )
        }
    }

    fun parsePagesWithMetrics(
        file: File,
        startPage: Int,
        pageCount: Int,
        pageSize: Int = PagedFilePdfByteSource.DEFAULT_PAGE_SIZE,
        maxCachedPages: Int = PagedFilePdfByteSource.DEFAULT_MAX_CACHED_PAGES,
    ): ExtractionResult<DocumentSlice> {
        val startedNs = System.nanoTime()
        PdfFile.open(file, pageSize = pageSize, maxCachedPages = maxCachedPages).use { pdf ->
            val pages = pdf.pages()
            val total = pages.size
            if (total == 0) throw PdfException("No pages found in PDF")
            val start = startPage.coerceAtLeast(1)
            val safeCount = pageCount.coerceAtLeast(1)
            if (start > total) {
                val durationMs = (System.nanoTime() - startedNs) / 1_000_000L
                return ExtractionResult(
                    value = DocumentSlice("", start, start - 1, total),
                    metrics = ReadMetrics(
                        pageCount = total,
                        bytesReadFromDisk = pdf.bytesReadFromDisk,
                        pageLoadCount = pdf.pageLoadCount,
                        durationMs = durationMs,
                    ),
                )
            }
            val end = (start + safeCount - 1).coerceAtMost(total)
            val extractor = PdfTextExtractor(pdf)
            var succeededPages = 0
            var firstError: Throwable? = null
            val pageUnits = (start..end).map { pageNum ->
                val text = try {
                    extractor.extract(pages[pageNum - 1]).also { succeededPages++ }
                } catch (e: PdfException) {
                    throw e
                } catch (e: Exception) {
                    if (firstError == null) firstError = e
                    ""
                }
                "Page $pageNum:" to text
            }
            if (succeededPages == 0 && firstError != null) {
                throw firstError
            }
            val durationMs = (System.nanoTime() - startedNs) / 1_000_000L
            return ExtractionResult(
                value = DocumentSlice(
                    text = assembleUnitText(pageUnits),
                    firstUnit = start,
                    lastUnit = end,
                    totalUnits = total,
                ),
                metrics = ReadMetrics(
                    pageCount = total,
                    bytesReadFromDisk = pdf.bytesReadFromDisk,
                    pageLoadCount = pdf.pageLoadCount,
                    durationMs = durationMs,
                ),
            )
        }
    }
}
