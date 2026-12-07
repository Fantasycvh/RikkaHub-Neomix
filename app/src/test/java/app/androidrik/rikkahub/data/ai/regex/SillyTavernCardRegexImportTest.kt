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
}
