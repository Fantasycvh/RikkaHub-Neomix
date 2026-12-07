package app.androidrik.rikkahub.data.ai.regex

import android.app.Application
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.transformers.RegexOutputTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerContext
import app.androidrik.rikkahub.data.ai.transformers.transformMessages
import app.androidrik.rikkahub.data.ai.transformers.transformPromptRegexMessages
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.export.parseSillyTavernPreset
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.data.model.InjectionPosition
import app.androidrik.rikkahub.data.model.Lorebook
import app.androidrik.rikkahub.data.model.PromptInjection
import app.androidrik.rikkahub.data.model.PromptPreset
import app.androidrik.rikkahub.data.model.mergeImportedRegexScripts
import app.androidrik.rikkahub.data.model.runAssistantRegexes
import app.androidrik.rikkahub.service.preprocessUserInputParts
import app.androidrik.rikkahub.ui.components.message.messageMarkdownText
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class SillyTavernPresetRegexImportTest {

    @Test
    fun `imports ST preset extensions regex_scripts and SPreset RegexBinding with deduplication`() {
        val presetJson = """
            {
              "prompts": [
                {"identifier": "main", "name": "Main", "role": "system", "content": "Be helpful."}
              ],
              "prompt_order": [
                {"character_id": 100000, "order": [{"identifier": "main", "enabled": true}]}
              ],
              "extensions": {
                "regex_scripts": [
                  {
                    "scriptName": "Preset Step",
                    "findRegex": "/A/g",
                    "replaceString": "B",
                    "placement": [1, 2, 5],
                    "disabled": false,
                    "promptOnly": false
                  },
                  {
                    "scriptName": "Disabled Preset Rule",
                    "findRegex": "/Z/g",
                    "replaceString": "W",
                    "placement": [2],
                    "disabled": true
                  },
                  "bad-item"
                ],
                "SPreset": {
                  "RegexBinding": {
                    "regexes": [
                      {
                        "scriptName": "Preset Step",
                        "findRegex": "/A/g",
                        "replaceString": "B",
                        "placement": [1, 2, 5]
                      },
                      {
                        "scriptName": "SPreset Prompt Rule",
                        "findRegex": "/TOKEN/g",
                        "replaceString": "MASKED",
                        "placement": [1],
                        "promptOnly": true
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val preset = parseSillyTavernPreset(presetJson, "MySTPreset")
        assertNotNull(preset)
        preset!!
        assertEquals(3, preset.regexScripts.size)
        assertEquals(
            listOf("Preset Step", "Disabled Preset Rule", "SPreset Prompt Rule"),
            preset.regexScripts.map { it.name },
        )
        assertTrue(preset.regexScripts[0].enabled)
        assertFalse(preset.regexScripts[1].enabled)
        assertTrue(preset.regexScripts[2].promptOnly)

        // 二次合并导入不重复
        val reimported = parseSillyTavernPreset(presetJson, "MySTPreset")!!.regexScripts
        assertEquals(3, mergeImportedRegexScripts(preset.regexScripts, reimported).size)
    }

    @Test
    fun `runtime executes Preset before Assistant across all hooks and ignores unbound or disabled presets`() = runTest {
        // 严格顺序断言：预设 A -> B，助手 B -> C；若顺序颠倒则无法得到 C！
        val boundPreset = PromptPreset(
            id = Uuid.random(),
            name = "Bound",
            enabled = true,
            regexScripts = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    name = "Preset A->B",
                    findRegex = "A",
                    replaceString = "B",
                    placement = setOf(
                        RegexPlacement.USER_INPUT,
                        RegexPlacement.AI_OUTPUT,
                        RegexPlacement.REASONING,
                        RegexPlacement.WORLD_INFO,
                    ),
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    name = "Preset Prompt A->B",
                    findRegex = "PA",
                    replaceString = "PB",
                    placement = setOf(RegexPlacement.USER_INPUT),
                    promptOnly = true,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    name = "Preset Display A->B",
                    findRegex = "DA",
                    replaceString = "DB",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                    markdownOnly = true,
                ),
            ),
        )
        val disabledPreset = PromptPreset(
            id = Uuid.random(),
            name = "Disabled",
            enabled = false,
            regexScripts = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "C",
                    replaceString = "DISABLED_SHOULD_NOT_RUN",
                    placement = setOf(RegexPlacement.USER_INPUT, RegexPlacement.AI_OUTPUT),
                )
            ),
        )
        val unboundPreset = PromptPreset(
            id = Uuid.random(),
            name = "Unbound",
            enabled = true,
            regexScripts = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    findRegex = "C",
                    replaceString = "UNBOUND_SHOULD_NOT_RUN",
                    placement = setOf(RegexPlacement.USER_INPUT, RegexPlacement.AI_OUTPUT),
                )
            ),
        )

        val assistant = Assistant(
            promptPresetIds = setOf(boundPreset.id, disabledPreset.id),
            regexes = listOf(
                AssistantRegex(
                    id = Uuid.random(),
                    name = "Assistant B->C",
                    findRegex = "B",
                    replaceString = "C",
                    placement = setOf(
                        RegexPlacement.USER_INPUT,
                        RegexPlacement.AI_OUTPUT,
                        RegexPlacement.REASONING,
                        RegexPlacement.WORLD_INFO,
                    ),
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    name = "Assistant Prompt PB->PC",
                    findRegex = "PB",
                    replaceString = "PC",
                    placement = setOf(RegexPlacement.USER_INPUT),
                    promptOnly = true,
                ),
                AssistantRegex(
                    id = Uuid.random(),
                    name = "Assistant Display DB->DC",
                    findRegex = "DB",
                    replaceString = "DC",
                    placement = setOf(RegexPlacement.AI_OUTPUT),
                    markdownOnly = true,
                ),
            ),
        )

        val allPresets = listOf(boundPreset, disabledPreset, unboundPreset)

        // 1. 直接执行（USER_INPUT）
        assertEquals("C", "A".runAssistantRegexes(assistant, RegexPlacement.USER_INPUT, promptPresets = allPresets))

        // 2. preprocessUserInputParts
        val userProcessed = preprocessUserInputParts(
            listOf(UIMessagePart.Text("A")),
            assistant,
            promptPresets = allPresets,
        )
        assertEquals("C", (userProcessed.single() as UIMessagePart.Text).text)

        // 3. RegexOutputTransformer
        val settings = Settings.dummy().copy(promptPresets = allPresets)
        val ctx = TransformerContext(Application(), Model(), assistant, settings)
        val outputTransformed = RegexOutputTransformer.visualTransform(
            ctx,
            listOf(
                UIMessage(
                    role = app.androidrik.ai.core.MessageRole.ASSISTANT,
                    parts = listOf(UIMessagePart.Reasoning("A"), UIMessagePart.Text("A")),
                )
            ),
        ).single()
        assertEquals("C", (outputTransformed.parts[0] as UIMessagePart.Reasoning).reasoning)
        assertEquals("C", (outputTransformed.parts[1] as UIMessagePart.Text).text)

        // 4. promptOnly 请求旁路
        val prompted = transformPromptRegexMessages(
            listOf(UIMessage.user("PA")),
            assistant,
            promptPresets = allPresets,
        )
        assertEquals("PC", prompted.single().toText())

        // 5. WORLD_INFO 世界书
        val lorebookId = Uuid.random()
        val worldResult = transformMessages(
            messages = listOf(UIMessage.user("trigger")),
            assistant = assistant.copy(lorebookIds = setOf(lorebookId)),
            modeInjections = emptyList(),
            lorebooks = listOf(
                Lorebook(
                    id = lorebookId,
                    name = "L",
                    enabled = true,
                    entries = listOf(
                        PromptInjection.RegexInjection(
                            id = Uuid.random(),
                            name = "W",
                            enabled = true,
                            position = InjectionPosition.AFTER_SYSTEM_PROMPT,
                            content = "A",
                            keywords = listOf("trigger"),
                        )
                    ),
                )
            ),
            promptPresets = allPresets,
        )
        assertTrue(worldResult.joinToString("\n") { it.toText() }.contains("C"))

        // 6. 显示渲染
        assertEquals(
            "DC",
            messageMarkdownText(
                text = "DA",
                truncatedNotice = "[truncated]",
                assistant = assistant,
                role = app.androidrik.ai.core.MessageRole.ASSISTANT,
                promptPresets = allPresets,
            ),
        )
    }
}
