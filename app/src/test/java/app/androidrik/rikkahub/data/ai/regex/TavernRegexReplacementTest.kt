package app.androidrik.rikkahub.data.ai.regex

import org.junit.Assert.assertEquals
import org.junit.Test

class TavernRegexReplacementTest {

    private fun runExpand(
        pattern: String,
        input: String,
        replaceTemplate: String,
        trimStrings: List<String> = emptyList(),
        macroResolver: RegexMacroResolver = RegexMacroResolver.NONE,
    ): String {
        val match = Regex(pattern).find(input) ?: error("Pattern $pattern did not match $input")
        return expandTavernReplacement(
            match = match,
            replaceTemplate = replaceTemplate,
            trimStrings = trimStrings,
            macroResolver = macroResolver,
        )
    }

    @Test
    fun `table-driven ST replacement semantics`() {
        data class Case(
            val label: String,
            val pattern: String,
            val input: String,
            val template: String,
            val expected: String,
        )

        val cases = listOf(
            Case("{{match}}", """\w+""", "hello", "[{{match}}]", "[hello]"),
            Case("{{MATCH}} case insensitive", """\w+""", "hello", "[{{MATCH}}]", "[hello]"),
            Case("\$0", """\w+""", "hello", "<$0>", "<hello>"),
            Case("numbered groups", """(\w+)-(\d+)""", "abc-42", "$2:$1", "42:abc"),
            Case("multi-digit group \$10", """(a)(b)(c)(d)(e)(f)(g)(h)(i)(j)""", "abcdefghij", "$10-$1", "j-a"),
            Case("out of bounds group -> empty", """(\w+)""", "abc", "[$1][$99]", "[abc][]"),
            Case("unmatched optional group -> empty", """(a)(b)?""", "a", "[$1][$2]", "[a][]"),
            Case("named group \$<name>", """(?<word>\w+)""", "hello", "[$<word>]", "[hello]"),
            Case("legacy named group \${name}", """(?<word>\w+)""", "hello", "[${'$'}{word}]", "[hello]"),
            Case("missing named group \$<missing> -> empty", """(\w+)""", "hello", "[$<missing>]", "[]"),
            Case("missing legacy named group \${missing} -> empty", """(\w+)""", "hello", "[${'$'}{missing}]", "[]"),
            Case("JS template literal \${i + 4} preserved", """(\d+)""", "10", "${'$'}{i + 4}=$1", "${'$'}{i + 4}=10"),
            Case("escaped dollar \\\$", """(\w+)""", "hi", """\$1-\$0-\\\$1""", """$1-$0-\$1"""),
            Case("escaped backslash \\\\", """(\w+)""", "hi", """\\$1""", """\hi"""),
            Case("other backslashes \\X preserved verbatim", """(\w+)""", "hi", """\n\d\/\"$1""", """\n\d\/\"hi"""),
            Case("\$& \$' \$` \$\$ preserved verbatim", """(\w+)""", "hi", """$&|$'|${'$'}`|$$""", """$&|$'|${'$'}`|$$"""),
            Case("trailing dollar and unclosed \$<", """\w+""", "hi", """$<$""", """$<$"""),
        )

        for (c in cases) {
            assertEquals(c.label, c.expected, runExpand(c.pattern, c.input, c.template))
        }
    }

    @Test
    fun `trimStrings only trims captured groups and resolves macros inside trims`() {
        val resolver = MapRegexMacroResolver(
            staticValues = mapOf("noise" to { "::" }, "char" to { "Alice" }),
        )
        val out = runExpand(
            pattern = """(?<tag>\[.*?\])\s+(\w+)""",
            input = "[::hello::] world",
            replaceTemplate = "PREFIX::{{char}}->$<tag>|$2|LITERAL::",
            trimStrings = listOf("{{noise}}", "[", "]"),
            macroResolver = resolver,
        )
        // 捕获组 $<tag> 中的 ::、[、] 被移除，而模板自身的字面量 PREFIX:: 和 LITERAL:: 保留不被 trim
        assertEquals("PREFIX::Alice->hello|world|LITERAL::", out)
    }

    @Test
    fun `post-expansion resolves static and dynamic macros without re-expanding group references`() {
        val resolver = MapRegexMacroResolver(
            staticValues = mapOf("user" to { "Bob" }),
            dynamicVars = mutableMapOf("score" to "7"),
        )
        // 若捕获组文本自带 "$2" 或 "{{match}}"，不能发生二次组展开
        val out = runExpand(
            pattern = """(\S+)\s+(\S+)""",
            input = "\$2/{{match}} ok",
            replaceTemplate = "{{user}}: $1 ($2) {{getvar::score}}",
            macroResolver = resolver,
        )
        assertEquals("Bob: \$2/{{match}} (ok) 7", out)
    }
}
