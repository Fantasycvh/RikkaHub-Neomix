package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * SPEC design-settings-round-b-2026-12-31 §4.3（5）：正则导入/导出与助手详情 VM 的 i18n 清零契约测试。
 */
class AssistantRegexI18nAndFileContractTest {

    private val expectedKeys = listOf(
        "regex_import_json",
        "regex_export_json",
        "regex_export_all_json",
        "regex_import_export_hint",
        "regex_file_export_failed",
        "regex_file_unknown_error",
        "regex_file_invalid_request",
        "regex_file_select_json_required",
        "regex_file_read_failed",
        "regex_file_open_target_failed",
        "regex_file_too_large",
        "regex_file_imported_toast",
        "regex_file_saved_toast",
        "regex_file_import_done_title",
        "regex_file_import_done_summary",
        "regex_file_warnings_header",
        "regex_file_warnings_omitted",
        "regex_file_got_it",
        "memory_followup_task_title",
        "memory_followup_future_time_required",
    )

    private val detailSourceDir = "app/androidrik/rikkahub/ui/pages/assistant/detail"

    private fun readAppFile(relativePath: String): String {
        val candidates = listOf(File("src/main/$relativePath"), File("app/src/main/$relativePath"))
        val file = candidates.firstOrNull { it.isFile } ?: error("Missing file $relativePath")
        return file.readText().replace("\r\n", "\n")
    }

    // ---- 1. 硬编码中文计数（与 scripts/audit_hardcoded_zh.py 同口径） ----
    private val cjk = Regex("[\\u4e00-\\u9fff]")
    private val stringLiteral = Regex("\"((?:[^\"\\\\\\n]|\\\\.)*)\"")

    private fun stripLineComment(line: String): String {
        val out = StringBuilder()
        var inStr = false
        var escaped = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (inStr) {
                out.append(ch)
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inStr = false
                }
            } else {
                when {
                    ch == '"' -> {
                        inStr = true
                        out.append(ch)
                    }
                    ch == '/' && i + 1 < line.length && line[i + 1] == '/' -> break
                    else -> out.append(ch)
                }
            }
            i++
        }
        return out.toString()
    }

    private fun countHardcodedZh(path: String): Int {
        var hits = 0
        var inPreview = false
        var previewDepth = 0
        var depth = 0
        readAppFile(path).split("\n").forEach { line ->
            val stripped = line.trim()
            if (stripped.startsWith("//") || stripped.startsWith("*") || stripped.startsWith("/*")) return@forEach
            if (Regex("@Preview\\b").containsMatchIn(line)) {
                inPreview = true
                previewDepth = depth
            }
            val code = stripLineComment(line)
            depth += code.count { it == '{' } - code.count { it == '}' }
            if (inPreview) {
                if (depth <= previewDepth && code.contains("}")) inPreview = false
                return@forEach
            }
            if (stripped.startsWith("@Composable") || stripped.startsWith("import ")) return@forEach
            stringLiteral.findAll(code).forEach { match ->
                if (cjk.containsMatchIn(match.groupValues[1])) hits++
            }
        }
        return hits
    }

    @Test
    fun `regex UI files have zero hardcoded chinese and detail VM stays under the legacy baseline`() {
        assertEquals(0, countHardcodedZh("java/$detailSourceDir/AssistantPromptContentSection.kt"))
        assertEquals(0, countHardcodedZh("java/$detailSourceDir/AssistantRegexEditor.kt"))
        assertEquals(0, countHardcodedZh("java/$detailSourceDir/AssistantRegexFileActions.kt"))
        assertTrue(
            "AssistantDetailVM.kt must not exceed the old 15 baseline",
            countHardcodedZh("java/$detailSourceDir/AssistantDetailVM.kt") <= 15,
        )
    }

    // ---- 2. 枚举分支替代字符串比较 ----
    @Test
    fun `regex file actions branch on enum instead of chinese string comparison`() {
        val source = readAppFile("java/$detailSourceDir/AssistantRegexFileActions.kt")
        assertFalse(source.contains("operation == \"导入\""))
        assertFalse(source.contains("operation = \"导出\""))
        assertTrue(source.contains("RegexFileOperation.EXPORT"))
        assertTrue(source.contains("RegexFileOperation.IMPORT"))
        assertTrue(source.contains("enum class RegexFileOperation"))
    }

    // ---- 3. readUtf8Bounded 纯 JVM 行为 ----
    @Test
    fun `readUtf8Bounded decodes small input unchanged`() {
        val text = "中文 regex \\n \"quoted\""
        val decoded = readUtf8Bounded(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)), 1024)
        assertEquals(text, decoded)
    }

    @Test
    fun `readUtf8Bounded throws localized transfer exception when limit exceeded`() {
        val payload = ByteArray(4 * 1024 * 1024 + 1) { 'a'.code.toByte() }
        val failure = runCatching {
            readUtf8Bounded(ByteArrayInputStream(payload), 4 * 1024 * 1024)
        }.exceptionOrNull()
        assertNotNull(failure)
        assertTrue("Expected RegexFileTransferException, got $failure", failure is RegexFileTransferException)
        assertEquals(R.string.regex_file_too_large, (failure as RegexFileTransferException).messageRes)
    }

    // ---- 4. 三语 strings.xml 新 key 与占位符一致性 ----
    private fun loadStrings(path: String): Map<String, String> {
        val candidates = listOf(File("src/main/res/$path"), File("app/src/main/res/$path"))
        val file = candidates.firstOrNull { it.isFile } ?: error("Missing $path")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName("string")
        val result = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            val attributes = node.attributes
            val name = attributes?.getNamedItem("name")?.nodeValue ?: continue
            result[name] = node.textContent.orEmpty()
        }
        return result
    }

    private fun placeholders(text: String): Set<String> =
        Regex("%(?:\\d+\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z]")
            .findAll(text)
            .map { it.value }
            .toSet()

    @Test
    fun `new regex and follow-up strings exist non-empty in three locales with matching placeholders`() {
        val locales = listOf(
            "values/strings.xml",
            "values-zh/strings.xml",
            "values-zh-rTW/strings.xml",
        ).associateWith { loadStrings(it) }

        for (key in expectedKeys) {
            val texts = locales.mapValues { (_, table) -> table[key] }
            for ((locale, text) in texts) {
                assertNotNull("Missing key $key in $locale", text)
                assertTrue("Empty key $key in $locale", text!!.isNotBlank())
            }
            val enPlaceholders = placeholders(texts["values/strings.xml"]!!)
            for ((locale, text) in texts) {
                assertEquals(
                    "Placeholder mismatch for $key in $locale",
                    enPlaceholders,
                    placeholders(text!!),
                )
            }
        }
    }
}
