package app.androidrik.rikkahub.data.ai.regex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TavernRegexRunnerTest {

    @Test
    fun `replaceAll true vs false with dollar and backslash replacements`() {
        val replaceAllScript = TavernRegexScript(
            findRegex = "foo",
            replaceString = "\\\$bar\\\\",
            placement = setOf(RegexPlacement.AI_OUTPUT),
            replaceAll = true,
        )
        val replaceOnceScript = replaceAllScript.copy(replaceAll = false)
        val ctx = RegexRunContext(placement = RegexPlacement.AI_OUTPUT)

        assertEquals("\$bar\\ \$bar\\", runScript("foo foo", replaceAllScript, ctx))
        assertEquals("\$bar\\ foo", runScript("foo foo", replaceOnceScript, ctx))

        // `/pattern/` 不带 g 时，即使 replaceAll=true 默认值也会按无 g 仅替换首处
        val unglobalSlash = TavernRegexScript(
            findRegex = "/foo/",
            replaceString = "baz",
            placement = setOf(RegexPlacement.AI_OUTPUT),
            replaceAll = true,
        )
        assertEquals("baz foo", runScript("foo foo", unglobalSlash, ctx))
    }

    @Test
    fun `destination matrix matches ST semantics including combined markdownOnly and promptOnly`() {
        fun script(md: Boolean, prompt: Boolean) = TavernRegexScript(
            findRegex = "/x/g",
            replaceString = "Y",
            placement = setOf(RegexPlacement.AI_OUTPUT),
            markdownOnly = md,
            promptOnly = prompt,
        )

        val storageCtx = RegexRunContext(RegexPlacement.AI_OUTPUT, isMarkdown = false, isPrompt = false)
        val mdCtx = RegexRunContext(RegexPlacement.AI_OUTPUT, isMarkdown = true, isPrompt = false)
        val promptCtx = RegexRunContext(RegexPlacement.AI_OUTPUT, isMarkdown = false, isPrompt = true)

        val defaultRule = script(md = false, prompt = false)
        assertTrue(shouldRunScript(defaultRule, storageCtx))
        assertFalse(shouldRunScript(defaultRule, mdCtx))
        assertFalse(shouldRunScript(defaultRule, promptCtx))

        val mdRule = script(md = true, prompt = false)
        assertFalse(shouldRunScript(mdRule, storageCtx))
        assertTrue(shouldRunScript(mdRule, mdCtx))
        assertFalse(shouldRunScript(mdRule, promptCtx))

        val promptRule = script(md = false, prompt = true)
        assertFalse(shouldRunScript(promptRule, storageCtx))
        assertFalse(shouldRunScript(promptRule, mdCtx))
        assertTrue(shouldRunScript(promptRule, promptCtx))

        val bothRule = script(md = true, prompt = true)
        assertFalse(shouldRunScript(bothRule, storageCtx))
        assertTrue(shouldRunScript(bothRule, mdCtx))
        assertTrue(shouldRunScript(bothRule, promptCtx))
    }

    @Test
    fun `WORLD_INFO relaxes D2 to allow both default and promptOnly scripts`() {
        val worldCtx = RegexRunContext(
            placement = RegexPlacement.WORLD_INFO,
            isMarkdown = false,
            isPrompt = true,
            depth = 2,
        )
        val defaultWorldScript = TavernRegexScript(
            findRegex = "/old/g",
            replaceString = "new",
            placement = setOf(RegexPlacement.WORLD_INFO),
            markdownOnly = false,
            promptOnly = false,
        )
        val promptOnlyWorldScript = defaultWorldScript.copy(promptOnly = true)
        val markdownOnlyWorldScript = defaultWorldScript.copy(markdownOnly = true)

        assertTrue(shouldRunScript(defaultWorldScript, worldCtx))
        assertTrue(shouldRunScript(promptOnlyWorldScript, worldCtx))
        assertFalse(shouldRunScript(markdownOnlyWorldScript, worldCtx))
        assertEquals("new text", runScript("old text", defaultWorldScript, worldCtx))
    }

    @Test
    fun `empty placement and SLASH_COMMAND never run`() {
        val emptyPlacement = TavernRegexScript(
            findRegex = "/a/g",
            replaceString = "b",
            placement = emptySet(),
        )
        val slashOnly = TavernRegexScript(
            findRegex = "/a/g",
            replaceString = "b",
            placement = setOf(RegexPlacement.SLASH_COMMAND),
        )
        assertFalse(shouldRunScript(emptyPlacement, RegexRunContext(RegexPlacement.AI_OUTPUT)))
        assertFalse(shouldRunScript(slashOnly, RegexRunContext(RegexPlacement.SLASH_COMMAND)))
        assertFalse(shouldRunScript(slashOnly, RegexRunContext(RegexPlacement.USER_INPUT)))
    }

    @Test
    fun `depth window filters correctly and null depth bypasses window`() {
        val bounded = TavernRegexScript(
            findRegex = "/a/g",
            replaceString = "b",
            placement = setOf(RegexPlacement.AI_OUTPUT),
            promptOnly = true,
            minDepth = 1,
            maxDepth = 3,
        )
        fun ctx(depth: Int?) = RegexRunContext(RegexPlacement.AI_OUTPUT, isPrompt = true, depth = depth)

        assertFalse(shouldRunScript(bounded, ctx(0)))
        assertTrue(shouldRunScript(bounded, ctx(1)))
        assertTrue(shouldRunScript(bounded, ctx(2)))
        assertTrue(shouldRunScript(bounded, ctx(3)))
        assertFalse(shouldRunScript(bounded, ctx(4)))
        assertTrue(shouldRunScript(bounded, ctx(null)))

        // ST sentinel -1 在 maxDepth 时跳过上限检查
        val openMax = bounded.copy(minDepth = 0, maxDepth = -1)
        assertTrue(shouldRunScript(openMax, ctx(100)))
    }

    @Test
    fun `runOnEdit gates edit execution`() {
        val noEdit = TavernRegexScript(
            findRegex = "/a/g",
            replaceString = "b",
            placement = setOf(RegexPlacement.USER_INPUT),
            runOnEdit = false,
        )
        val yesEdit = noEdit.copy(runOnEdit = true)

        assertTrue(shouldRunScript(noEdit, RegexRunContext(RegexPlacement.USER_INPUT, isEdit = false)))
        assertFalse(shouldRunScript(noEdit, RegexRunContext(RegexPlacement.USER_INPUT, isEdit = true)))
        assertTrue(shouldRunScript(yesEdit, RegexRunContext(RegexPlacement.USER_INPUT, isEdit = true)))
    }

    @Test
    fun `per-script failure isolation skips broken rules without aborting chain`() {
        val scripts = listOf(
            TavernRegexScript(findRegex = "/foo/g", replaceString = "bar", placement = setOf(RegexPlacement.AI_OUTPUT)),
            TavernRegexScript(findRegex = "/([broken/g", replaceString = "x", placement = setOf(RegexPlacement.AI_OUTPUT)),
            TavernRegexScript(findRegex = "/bar/v", replaceString = "y", placement = setOf(RegexPlacement.AI_OUTPUT)),
            TavernRegexScript(findRegex = "/bar/g", replaceString = "baz", placement = setOf(RegexPlacement.AI_OUTPUT)),
        )
        val result = runScripts("foo", scripts, RegexRunContext(RegexPlacement.AI_OUTPUT))
        assertEquals("baz", result)
    }

    @Test
    fun `dynamic macro vars flow across scripts in one runScripts pass`() {
        val resolver = MapRegexMacroResolver(dynamicVars = mutableMapOf())
        val scripts = listOf(
            TavernRegexScript(
                findRegex = """/HP:(\d+)/""",
                replaceString = "{{setvar::hp::$1}}HP=$1",
                placement = setOf(RegexPlacement.AI_OUTPUT),
                promptOnly = true,
            ),
            TavernRegexScript(
                findRegex = """/STATUS/""",
                replaceString = "HP is {{getvar::hp}}",
                placement = setOf(RegexPlacement.AI_OUTPUT),
                promptOnly = true,
            ),
        )
        val out = runScripts(
            input = "HP:95 | STATUS",
            scripts = scripts,
            ctx = RegexRunContext(
                placement = RegexPlacement.AI_OUTPUT,
                isPrompt = true,
                macroResolver = resolver,
            ),
        )
        assertEquals("HP=95 | HP is 95", out)
    }
}
