package app.androidrik.rikkahub.data.ai.regex

import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.mergeImportedRegexScripts
import app.androidrik.rikkahub.data.model.runAssistantRegexes
import app.androidrik.rikkahub.data.model.toTavernScript
import app.androidrik.rikkahub.ui.pages.assistant.detail.parseAssistantFromJsonText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SillyTavernCardRegexImportTest {

    @Test
    fun `imports ST card extensions regex_scripts preserves disabled and bad rules without blocking and deduplicates`() {
        val cardJson = """
            {
              "spec": "chara_card_v2",
              "data": {
                "name": "Aria",
                "description": "Heroine",
                "first_mes": "Hello!",
                "extensions": {
                  "regex_scripts": [
                    {
                      "id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                      "scriptName": "Hide OOC",
                      "findRegex": "/\\[OOC:[^\\]]*\\]/gi",
                      "replaceString": "",
                      "trimStrings": [],
                      "placement": [2],
                      "disabled": false,
                      "markdownOnly": true,
                      "promptOnly": false,
                      "runOnEdit": false,
                      "substituteRegex": 0
                    },
                    {
                      "id": "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
                      "scriptName": "Hide OOC",
                      "findRegex": "/\\[OOC:[^\\]]*\\]/gi",
                      "replaceString": "",
                      "placement": [2]
                    },
                    {
                      "scriptName": "Disabled Rule",
                      "findRegex": "/secret/g",
                      "replaceString": "***",
                      "placement": [1],
                      "disabled": true
                    },
                    {
                      "scriptName": "Broken Syntax",
                      "findRegex": "/([unclosed/g",
                      "replaceString": "x",
                      "placement": [2]
                    },
                    "malformed-entry-should-be-skipped"
                  ]
                }
              }
            }
        """.trimIndent()

        val imported = parseAssistantFromJsonText(context = null, jsonText = cardJson).assistant
        assertEquals("Aria", imported.name)
        // 5 项中：1 项非法字符串跳过 + 1 项与 Hide OOC 重复去重 = 保留 3 条
        assertEquals(3, imported.regexes.size)
        assertEquals(listOf("Hide OOC", "Disabled Rule", "Broken Syntax"), imported.regexes.map { it.name })
        assertTrue(imported.regexes[0].enabled)
        assertTrue(imported.regexes[0].markdownOnly)
        assertFalse(imported.regexes[1].enabled)

        // 导入后可直接执行，且坏规则被隔离、禁用规则不触发
        val rendered = "Answer [ooc:skip]!".runAssistantRegexes(
            assistant = imported,
            placement = RegexPlacement.AI_OUTPUT,
            isMarkdown = true,
        )
        assertEquals("Answer !", rendered)

        // 二次合并导入不重复
        val reimported = parseAssistantFromJsonText(context = null, jsonText = cardJson).assistant.regexes
        val merged = mergeImportedRegexScripts(imported.regexes, reimported)
        assertEquals(3, merged.size)

        // ST JSON 往返一致
        val serialized = RegexScriptJson.serialize(imported.regexes[0].toTavernScript())
        val roundTripped = RegexScriptJson.parse(serialized).script
        assertEquals(imported.regexes[0].name, roundTripped.name)
        assertEquals(imported.regexes[0].placement, roundTripped.placement)
        assertEquals(imported.regexes[0].markdownOnly, roundTripped.markdownOnly)
    }

    @Test
    fun `fixture card imports full ST field set and keeps unsupported lookbehind isolated`() {
        val cardJson = checkNotNull(javaClass.classLoader?.getResource("sillytavern/st-card-regex-parity-v2.json"))
            .readText()

        val imported = parseAssistantFromJsonText(context = null, jsonText = cardJson).assistant
        assertEquals("Fixture Aria", imported.name)
        assertEquals(9, imported.regexes.size)
        assertEquals(
            listOf(
                "Markdown OOC strip",
                "Prompt-only debug",
                "Reasoning emphasis",
                "Depth window",
                "Upper property",
                "Emoji escape",
                "JS lookbehind",
                "Named group",
                "Snake display",
            ),
            imported.regexes.map { it.name },
        )

        // depth / runOnEdit / substituteRegex / trimStrings 全部经角色卡路径落到模型
        val depthRule = imported.regexes[3]
        assertEquals(1, depthRule.minDepth)
        assertEquals(2, depthRule.maxDepth)
        assertTrue(depthRule.runOnEdit)
        assertEquals(RegexSubstitute.ESCAPED, depthRule.substituteRegex)
        assertEquals(setOf(RegexPlacement.USER_INPUT), depthRule.placement)

        val mdOoc = imported.regexes[0]
        assertEquals(setOf(RegexPlacement.AI_OUTPUT), mdOoc.placement)
        assertTrue(mdOoc.markdownOnly)
        assertTrue(mdOoc.replaceAll)
        assertEquals(listOf(" "), mdOoc.trimStrings)

        // placement 6 -> REASONING；snake_case 别名同样被接受
        assertEquals(setOf(RegexPlacement.REASONING), imported.regexes[2].placement)
        val snake = imported.regexes[8]
        assertEquals("/SNAKE/g", snake.findRegex)
        assertEquals("snake", snake.replaceString)
        assertTrue(snake.markdownOnly)
        assertTrue(snake.runOnEdit)

        // 显示侧：\p{Lu} 与 \u{...}/u 正常执行；命名组 $<word> 展开
        val sorted = "hello WORLD \uD83D\uDE00 cat".runAssistantRegexes(
            assistant = imported,
            placement = RegexPlacement.AI_OUTPUT,
            isMarkdown = true,
        )
        assertEquals("hello [CAPS] :) <cat>", sorted)

        // 存储侧：markdownOnly/promptOnly 规则都不写回
        assertEquals(
            "hello WORLD \uD83D\uDE00 cat",
            "hello WORLD \uD83D\uDE00 cat".runAssistantRegexes(
                assistant = imported,
                placement = RegexPlacement.AI_OUTPUT,
                isMarkdown = false,
            ),
        )

        // promptOnly 只改组请求
        assertEquals(
            "DEBUG hello",
            "DEBUG_INFO hello".runAssistantRegexes(
                assistant = imported,
                placement = RegexPlacement.AI_OUTPUT,
                isPrompt = true,
            ),
        )

        // 推理规则独立生效
        assertEquals(
            "bold",
            "**bold**".runAssistantRegexes(
                assistant = imported,
                placement = RegexPlacement.REASONING,
            ),
        )

        // runOnEdit + depth 窗口
        fun userInput(text: String, isEdit: Boolean, depth: Int?) = text.runAssistantRegexes(
            assistant = imported,
            placement = RegexPlacement.USER_INPUT,
            isEdit = isEdit,
            depth = depth,
        )
        assertEquals("***", userInput("secret", isEdit = true, depth = null))
        assertEquals("***", userInput("secret", isEdit = false, depth = null))
        assertEquals("***", userInput("secret", isEdit = true, depth = 2))
        assertEquals("secret", userInput("secret", isEdit = true, depth = 0))
        assertEquals("secret", userInput("secret", isEdit = true, depth = 3))

        // 变长 lookbehind 若编译失败只跳过单条；JVM/Android 支持差异不改变其他规则结果
        val withLookbehind = "aaab \uD83D\uDE00".runAssistantRegexes(
            assistant = imported,
            placement = RegexPlacement.AI_OUTPUT,
            isMarkdown = true,
        )
        assertTrue(
            "lookbehind rule must not abort the chain: $withLookbehind",
            withLookbehind == "aaab :)" || withLookbehind == "aaaX :)",
        )
    }
}
