package app.androidrik.rikkahub.data.ai.regex

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android 端 `java.util.regex` 由 ICU 实现，和 JVM 的 OpenJDK 实现存在差异。
 * 这些用例把 JVM 黄金向量原样搬到设备上跑，保证导入的 ST 正则在真机上行为一致：
 * 支持差异不得改变其它规则的结果，也不得让异常逃出执行链。
 */
@RunWith(AndroidJUnit4::class)
class TavernRegexIcuDeviceTest {

    @Test
    fun slashFlagsUnicodePropertiesAndCodePointEscapesMatchJvmGoldens() {
        data class Case(val pattern: String, val input: String, val expectedMatches: Int)

        val cases = listOf(
            Case("/foo/g", "foo FOO foo", 2),
            Case("/foo/i", "FOO", 1),
            Case("/^bar$/m", "foo\nbar\nbaz", 1),
            Case("/a.b/s", "a\nb", 1),
            Case("/a.b/", "a\nb", 0),
            Case("/\\u{1F600}/u", "hi \uD83D\uDE00!", 1),
            Case("/\\p{Lu}+/g", "hello WORLD", 1),
            Case("/^hello.world$/gimsu", "HELLO\nWORLD\nhello\nworld", 2),
        )

        for (case in cases) {
            val compiled = compileTavernRegex(case.pattern, defaultReplaceAll = true)
            assertTrue("compile ${case.pattern}: $compiled", compiled is RegexCompileResult.Success)
            val regex = (compiled as RegexCompileResult.Success).compiled.regex
            assertEquals(case.pattern, case.expectedMatches, regex.findAll(case.input).count())
        }
    }

    @Test
    fun unicodePropertyCaseFoldAndDollarExpansionMatchJvmGoldens() {
        val script = TavernRegexScript(
            findRegex = "/(?<word>\\p{L}+)-(\\d+)/gi",
            replaceString = "$<word>:$2/{{match}}",
            placement = setOf(RegexPlacement.AI_OUTPUT),
            replaceAll = true,
        )

        assertEquals(
            "ABC:42/ABC-42",
            runScript("ABC-42", script, RegexRunContext(RegexPlacement.AI_OUTPUT)),
        )
    }

    @Test
    fun unsupportedLookbehindIsContainedPerScript() {
        val scripts = listOf(
            TavernRegexScript(
                findRegex = "/foo/g",
                replaceString = "bar",
                placement = setOf(RegexPlacement.AI_OUTPUT),
            ),
            // JS 允许无界 lookbehind；Java/ICU 可能拒绝。拒绝时必须只跳过这一条。
            TavernRegexScript(
                findRegex = "/(?<=a+)b/g",
                replaceString = "X",
                placement = setOf(RegexPlacement.AI_OUTPUT),
            ),
            TavernRegexScript(
                findRegex = "/\\p{Lu}+/g",
                replaceString = "[CAPS]",
                placement = setOf(RegexPlacement.AI_OUTPUT),
            ),
        )

        val output = runScripts(
            input = "foo aaab WORLD",
            scripts = scripts,
            ctx = RegexRunContext(RegexPlacement.AI_OUTPUT),
        )

        // 第一条与第三条必须生效；中间的差异不允许中断链条
        assertTrue("unexpected chain output: $output", output.startsWith("bar "))
        assertTrue("unexpected chain output: $output", output.endsWith(" [CAPS]"))
        assertTrue(
            "lookbehind must be skipped or applied without escaping: $output",
            output == "bar aaab [CAPS]" || output == "bar aaaX [CAPS]",
        )
    }

    @Test
    fun invalidFlagsAreReportedInsteadOfThrown() {
        val result = compileTavernRegex("/abc/y")
        assertTrue("JS-only flag must not compile: $result", result is RegexCompileResult.InvalidFlags)
    }
}
