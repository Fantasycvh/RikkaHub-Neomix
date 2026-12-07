package app.androidrik.rikkahub.data.ai.regex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TavernRegexFlagsTest {

    @Test
    fun `table-driven slash flags compilation and matching`() {
        data class Case(
            val pattern: String,
            val input: String,
            val expectedReplaceAll: Boolean,
            val expectedFlags: Set<Char>,
            val shouldMatch: Boolean,
            val expectedMatchesCount: Int,
        )

        val cases = listOf(
            Case("/foo/g", "foo FOO foo", expectedReplaceAll = true, setOf('g'), shouldMatch = true, 2),
            Case("/foo/", "foo FOO foo", expectedReplaceAll = false, emptySet(), shouldMatch = true, 2),
            Case("/foo/i", "FOO", expectedReplaceAll = false, setOf('i'), shouldMatch = true, 1),
            Case("/^bar$/m", "foo\nbar\nbaz", expectedReplaceAll = false, setOf('m'), shouldMatch = true, 1),
            Case("/a.b/s", "a\nb", expectedReplaceAll = false, setOf('s'), shouldMatch = true, 1),
            Case("/a.b/", "a\nb", expectedReplaceAll = false, emptySet(), shouldMatch = false, 0),
            Case("/\\u{1F600}/u", "hi 😀!", expectedReplaceAll = false, setOf('u'), shouldMatch = true, 1),
            Case("/^hello.world$/gimsu", "HELLO\nWORLD\nhello\nworld", expectedReplaceAll = true, setOf('g', 'i', 'm', 's', 'u'), shouldMatch = true, 2),
        )

        for (c in cases) {
            val result = compileTavernRegex(c.pattern, defaultReplaceAll = true)
            assertTrue("Expected Success for ${c.pattern}, got $result", result is RegexCompileResult.Success)
            val compiled = (result as RegexCompileResult.Success).compiled
            assertTrue(compiled.isSlashDelimited)
            assertEquals("replaceAll for ${c.pattern}", c.expectedReplaceAll, compiled.replaceAll)
            assertEquals("flags for ${c.pattern}", c.expectedFlags, compiled.flags)
            val matches = compiled.regex.findAll(c.input).toList()
            assertEquals("shouldMatch for ${c.pattern}", c.shouldMatch, matches.isNotEmpty())
            assertEquals("match count for ${c.pattern}", c.expectedMatchesCount, matches.size)
        }
    }

    @Test
    fun `bare pattern does not enable multiline by default and respects defaultReplaceAll`() {
        val multilineRes = compileTavernRegex("^bar$", defaultReplaceAll = true) as RegexCompileResult.Success
        assertFalse(multilineRes.compiled.isSlashDelimited)
        assertTrue(multilineRes.compiled.replaceAll)
        assertFalse(
            "Bare pattern must NOT enable MULTILINE by default",
            multilineRes.compiled.regex.containsMatchIn("foo\nbar\nbaz"),
        )

        val singleRes = compileTavernRegex("bar", defaultReplaceAll = false) as RegexCompileResult.Success
        assertFalse(singleRes.compiled.replaceAll)
    }

    @Test
    fun `escaped forward slashes inside slash pattern are unescaped accurately`() {
        val result = compileTavernRegex("""/a\/b\\/g""") as RegexCompileResult.Success
        assertTrue(result.compiled.regex.matches("a/b\\"))
        assertFalse(result.compiled.regex.matches("a\\/b\\"))
    }

    @Test
    fun `escaped backslash before u brace is not rewritten under u flag`() {
        val rewritten = rewriteUnicodeBracedEscapes("""\\u{41}+\u{1F600}""")
        assertEquals("""\\u{41}+\x{1F600}""", rewritten)
        val result = compileTavernRegex("""/\\u\{41\}\u{1F600}/u""") as RegexCompileResult.Success
        assertTrue(result.compiled.regex.matches("""\u{41}😀"""))
    }

    @Test
    fun `unsupported unknown and duplicate flags return InvalidFlags`() {
        val unsupportedY = compileTavernRegex("/abc/y") as RegexCompileResult.InvalidFlags
        assertEquals(setOf('y'), unsupportedY.unsupportedFlags)

        val unsupportedD = compileTavernRegex("/abc/d") as RegexCompileResult.InvalidFlags
        assertEquals(setOf('d'), unsupportedD.unsupportedFlags)

        val unsupportedV = compileTavernRegex("/abc/v") as RegexCompileResult.InvalidFlags
        assertEquals(setOf('v'), unsupportedV.unsupportedFlags)

        val unknownX = compileTavernRegex("/abc/xG") as RegexCompileResult.InvalidFlags
        assertEquals(setOf('x', 'G'), unknownX.invalidFlags)

        val duplicateG = compileTavernRegex("/abc/gg") as RegexCompileResult.InvalidFlags
        assertEquals(setOf('g'), duplicateG.duplicateFlags)
    }

    @Test
    fun `invalid pattern syntax returns cached CompileError without throwing`() {
        val first = compileTavernRegex("/([unclosed/g")
        val second = compileTavernRegex("/([unclosed/g")
        assertTrue(first is RegexCompileResult.CompileError)
        assertTrue(second is RegexCompileResult.CompileError)
    }

    @Test
    fun `compileTavernRegexWithMacros handles NONE RAW and ESCAPED`() {
        val resolver = MapRegexMacroResolver(
            staticValues = mapOf(
                "user" to { "Dr. Strange (1)" },
                "pat" to { "/hello\\s+world/gi" },
            ),
            dynamicVars = mutableMapOf("tag" to "[a+b]"),
        )

        val noneResult = compileTavernRegexWithMacros(
            rawPattern = """{{user}}""",
            substituteRegex = RegexSubstitute.NONE,
            defaultReplaceAll = true,
            macroResolver = resolver,
        )
        assertTrue("Unexpanded {{user}} is invalid repetition syntax in Java regex", noneResult is RegexCompileResult.CompileError)

        val escapedResult = compileTavernRegexWithMacros(
            rawPattern = """/{{user}}\s+(\d+)/i""",
            substituteRegex = RegexSubstitute.ESCAPED,
            defaultReplaceAll = true,
            macroResolver = resolver,
        ) as RegexCompileResult.Success
        assertTrue(escapedResult.compiled.regex.matches("dr. strange (1)   42"))
        assertFalse(escapedResult.compiled.regex.matches("drX strange 1   42"))

        val rawSlashResult = compileTavernRegexWithMacros(
            rawPattern = """{{pat}}""",
            substituteRegex = RegexSubstitute.RAW,
            defaultReplaceAll = false,
            macroResolver = resolver,
        ) as RegexCompileResult.Success
        assertTrue(rawSlashResult.compiled.replaceAll)
        assertTrue(rawSlashResult.compiled.regex.matches("HELLO   world"))

        val escapedDyn = compileTavernRegexWithMacros(
            rawPattern = """/{{getvar::tag}}/""",
            substituteRegex = RegexSubstitute.ESCAPED,
            defaultReplaceAll = true,
            macroResolver = resolver,
        ) as RegexCompileResult.Success
        assertTrue(escapedDyn.compiled.regex.matches("[a+b]"))
        assertFalse(escapedDyn.compiled.regex.matches("a"))
    }

    @Test
    fun `empty slash literal is not treated as empty regex and syncSlashPatternGlobalFlag syncs g`() {
        val emptySlash = splitSlashPattern("//g")
        assertFalse("//g should be treated as bare literal, not empty regex", emptySlash.isSlashDelimited)
        assertEquals("//g", emptySlash.body)

        val script = TavernRegexScript(
            findRegex = "//g",
            replaceString = "X",
            placement = setOf(RegexPlacement.AI_OUTPUT),
        )
        assertEquals("abc", runScript("abc", script, RegexRunContext(RegexPlacement.AI_OUTPUT)))
        assertEquals("X", runScript("//g", script, RegexRunContext(RegexPlacement.AI_OUTPUT)))

        // 宏展开后若变成空模式也不得向字符间隙逐字注入
        val emptyMacroScript = TavernRegexScript(
            findRegex = "{{empty}}",
            replaceString = "X",
            placement = setOf(RegexPlacement.AI_OUTPUT),
            substituteRegex = RegexSubstitute.RAW,
        )
        val emptyResolver = MapRegexMacroResolver(staticValues = mapOf("empty" to { "" }))
        assertEquals(
            "abc",
            runScript("abc", emptyMacroScript, RegexRunContext(RegexPlacement.AI_OUTPUT, macroResolver = emptyResolver)),
        )

        // syncSlashPatternGlobalFlag
        assertEquals("/foo/gi", syncSlashPatternGlobalFlag("/foo/i", replaceAll = true))
        assertEquals("/foo/gi", syncSlashPatternGlobalFlag("/foo/gi", replaceAll = true))
        assertEquals("/foo/i", syncSlashPatternGlobalFlag("/foo/gi", replaceAll = false))
        assertEquals("bare+pattern", syncSlashPatternGlobalFlag("bare+pattern", replaceAll = false))
    }

    @Test
    fun `nested static inside dynamic macros resolves completely and escapes once under ESCAPED`() {
        val resolver = MapRegexMacroResolver(
            staticValues = mapOf(
                "user" to { "A+B" },
                "char" to { "C.D" },
            ),
            dynamicVars = mutableMapOf(),
        )

        // setvar 嵌套 {{char}} 后再 getvar：ESCAPED 只转义一次（不能变成 C\\.D）
        val compiledSetGet = compileTavernRegexWithMacros(
            rawPattern = "/{{setvar::who::{{char}}}}{{getvar::who}}/i",
            substituteRegex = RegexSubstitute.ESCAPED,
            macroResolver = resolver,
        ) as RegexCompileResult.Success
        assertTrue(compiledSetGet.compiled.regex.matches("c.d"))
        assertFalse(compiledSetGet.compiled.regex.matches("cXd"))
        assertFalse(compiledSetGet.compiled.regex.matches("""c\.d"""))

        // random 嵌套静态占位符
        val compiledRandom = compileTavernRegexWithMacros(
            rawPattern = "/^{{random::{{user}}::{{char}}}}$/",
            substituteRegex = RegexSubstitute.ESCAPED,
            macroResolver = resolver,
        ) as RegexCompileResult.Success
        assertTrue(
            compiledRandom.compiled.regex.matches("A+B") ||
                compiledRandom.compiled.regex.matches("C.D")
        )

        // 正则前部含转义花括号 `\{\{` 时不得把后续顶层宏误判为嵌套宏漏掉转义
        val compiledEscapedBrace = compileTavernRegexWithMacros(
            rawPattern = """/\{\{{{user}}\}\}/""",
            substituteRegex = RegexSubstitute.ESCAPED,
            macroResolver = resolver,
        ) as RegexCompileResult.Success
        assertTrue(compiledEscapedBrace.compiled.regex.matches("{{A+B}}"))
        assertFalse(compiledEscapedBrace.compiled.regex.matches("{{AAB}}"))
    }
}
