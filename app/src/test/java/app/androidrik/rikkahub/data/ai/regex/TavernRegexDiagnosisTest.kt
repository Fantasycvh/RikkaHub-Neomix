package app.androidrik.rikkahub.data.ai.regex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TavernRegexDiagnosisTest {

    private fun issuesOf(script: TavernRegexScript): Set<TavernRegexDiagnosisIssue> =
        diagnoseTavernRegex(script).map { it.issue }.toSet()

    @Test
    fun `blank pattern produces no diagnostics`() {
        assertTrue(diagnoseTavernRegex(TavernRegexScript(findRegex = "")).isEmpty())
        assertTrue(diagnoseTavernRegex(TavernRegexScript(findRegex = "   ")).isEmpty())
    }

    @Test
    fun `invalid flags and invalid pattern are reported cleanly`() {
        assertEquals(
            setOf(TavernRegexDiagnosisIssue.INVALID_FLAGS),
            issuesOf(TavernRegexScript(findRegex = "/abc/vy", placement = emptySet())),
        )
        assertEquals(
            setOf(TavernRegexDiagnosisIssue.INVALID_PATTERN),
            issuesOf(TavernRegexScript(findRegex = "([unclosed", placement = setOf(RegexPlacement.AI_OUTPUT))),
        )
    }

    @Test
    fun `unsupported JS syntax warns on dollar-amp and unflagged u-brace`() {
        assertTrue(
            TavernRegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX in issuesOf(
                TavernRegexScript(
                    findRegex = "/foo/g",
                    replaceString = "[$&]",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                )
            )
        )
        assertTrue(
            TavernRegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX in issuesOf(
                TavernRegexScript(
                    findRegex = """/\u{1F600}/g""",
                    replaceString = "",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                )
            )
        )
        // 带 /u 时不再报 UNSUPPORTED_JS_SYNTAX
        assertFalse(
            TavernRegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX in issuesOf(
                TavernRegexScript(
                    findRegex = """/\u{1F600}/gu""",
                    replaceString = "",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                )
            )
        )
    }

    @Test
    fun `empty placement slash-only and invalid depth range are diagnosed`() {
        assertEquals(
            setOf(TavernRegexDiagnosisIssue.NO_SCOPE),
            issuesOf(TavernRegexScript(findRegex = "foo", placement = emptySet())),
        )
        assertEquals(
            setOf(TavernRegexDiagnosisIssue.INERT_SLASH_COMMAND),
            issuesOf(TavernRegexScript(findRegex = "foo", placement = setOf(RegexPlacement.SLASH_COMMAND))),
        )
        assertEquals(
            setOf(TavernRegexDiagnosisIssue.INVALID_DEPTH_RANGE),
            issuesOf(
                TavernRegexScript(
                    findRegex = "foo",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                    minDepth = 5,
                    maxDepth = 2,
                )
            ),
        )
    }

    @Test
    fun `WORLD_INFO default script has no warning per D2 relaxation`() {
        val issues = issuesOf(
            TavernRegexScript(
                findRegex = "/foo/g",
                replaceString = "bar",
                placement = setOf(RegexPlacement.WORLD_INFO),
                markdownOnly = false,
                promptOnly = false,
            )
        )
        assertTrue("WORLD_INFO 默认脚本按 D2 放宽，不应告警：$issues", issues.isEmpty())
    }

    @Test
    fun `AMPLIFIES_OUTPUT respects destination and replaceAll`() {
        // 默认 AI_OUTPUT/REASONING 且自我放大 -> 告警
        assertTrue(
            TavernRegexDiagnosisIssue.AMPLIFIES_OUTPUT in issuesOf(
                TavernRegexScript(
                    findRegex = "a",
                    replaceString = "aa",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                    replaceAll = true,
                )
            )
        )
        assertTrue(
            TavernRegexDiagnosisIssue.AMPLIFIES_OUTPUT in issuesOf(
                TavernRegexScript(
                    findRegex = "/^/m",
                    replaceString = ">> ",
                    placement = setOf(RegexPlacement.REASONING),
                )
            )
        )
        // markdownOnly / promptOnly / USER_INPUT 不写回历史，不报 AMPLIFIES_OUTPUT
        assertTrue(
            issuesOf(
                TavernRegexScript(
                    findRegex = "a",
                    replaceString = "aa",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                    markdownOnly = true,
                )
            ).isEmpty()
        )
        assertTrue(
            issuesOf(
                TavernRegexScript(
                    findRegex = "a",
                    replaceString = "aa",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                    promptOnly = true,
                )
            ).isEmpty()
        )
        assertTrue(
            issuesOf(
                TavernRegexScript(
                    findRegex = "a",
                    replaceString = "aa",
                    placement = setOf(RegexPlacement.USER_INPUT),
                )
            ).isEmpty()
        )
    }

    @Test
    fun `substituteRegex with macro placeholder in findRegex is not misdiagnosed as invalid pattern`() {
        val issues = issuesOf(
            TavernRegexScript(
                findRegex = "/{{user}}:/gi",
                replaceString = "User:",
                placement = setOf(RegexPlacement.AI_OUTPUT),
                substituteRegex = RegexSubstitute.ESCAPED,
            )
        )
        assertTrue("带宏的 substituteRegex 规则不应误报：$issues", issues.isEmpty())

        // 嵌套宏（动态宏内嵌静态占位符）同样不应误报 INVALID_PATTERN
        val nestedIssues = issuesOf(
            TavernRegexScript(
                findRegex = "/{{random::{{user}}::{{char}}}}:/gi",
                replaceString = "Speaker:",
                placement = setOf(RegexPlacement.AI_OUTPUT),
                substituteRegex = RegexSubstitute.ESCAPED,
            )
        )
        assertTrue("嵌套宏的 substituteRegex 规则不应误报：$nestedIssues", nestedIssues.isEmpty())
    }

    @Test
    fun `multiple UNSUPPORTED_JS_SYNTAX diagnostics on findRegex and replaceString are all preserved`() {
        val diags = diagnoseTavernRegex(
            TavernRegexScript(
                findRegex = """/\u{1F600}/g""",
                replaceString = "$&",
                placement = setOf(RegexPlacement.AI_OUTPUT),
            )
        ).filter { it.issue == TavernRegexDiagnosisIssue.UNSUPPORTED_JS_SYNTAX }
        assertEquals("应同时保留 find 与 replace 的两条提示：$diags", 2, diags.size)
    }
}
