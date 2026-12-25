package app.androidrik.rikkahub.ui.components.ai

import app.androidrik.ai.core.ReasoningLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 输入栏槽位表测试（design-chat-config-consolidation.md §十二）。
 *
 * P3 起钉的是**收敛后的行为**：开盒（且非群聊）= 搜索 / 思考 / 记忆归盒，输入栏只剩
 * 模型 + 盒入口 + 上下文环；关盒 = 回到 pre-box 经典装配。群聊永远经典。
 *
 * 历史：P0 这组用例钉的是改动前语义（开盒时三件仍留在输入栏），P3 把断言翻成 `false`
 * 并把「过渡态」用例改写成「归盒」，red→green 就是这次收敛的验收证据。
 */
class ChatInputSlotPolicyTest {

    private val all = booleanArrayOf(false, true)

    @Test
    fun `32 种组合都落在槽位表上`() {
        var checked = 0
        for (configBox in all) for (groupChat in all) for (reasoning in all) for (memory in all) for (usage in all) {
            val slots = resolveChatInputSlots(
                configBox = configBox,
                groupChat = groupChat,
                reasoningSupported = reasoning,
                hasMemory = memory,
                hasContextUsage = usage,
            )
            val boxOwns = configBox && !groupChat
            assertTrue("模型选择器两态恒在输入栏", slots.model)
            assertEquals("搜索：群聊没有；开盒时归盒，否则留在输入栏", !groupChat && !boxOwns, slots.search)
            assertEquals("思考：开盒时归盒，否则只看模型能力", reasoning && !boxOwns, slots.reasoning)
            assertEquals("上下文圆环只在有 usage 时出现", usage, slots.contextRing)
            assertEquals("记忆：开盒时归盒，否则只看助手开关", memory && !boxOwns, slots.memory)
            assertEquals("盒入口 = 开关开 且 非群聊", boxOwns, slots.boxEntry)
            checked++
        }
        assertEquals("矩阵应覆盖 2^5 = 32 组", 32, checked)
    }

    @Test
    fun `关盒时入口消失、其余槽位回到经典装配`() {
        val slots = resolveChatInputSlots(
            configBox = false,
            groupChat = false,
            reasoningSupported = true,
            hasMemory = true,
            hasContextUsage = true,
        )
        assertFalse("关盒 = 无盒，也就没有入口", slots.boxEntry)
        assertTrue("搜索留在输入栏", slots.search)
        assertTrue("思考留在输入栏", slots.reasoning)
        assertTrue("记忆留在输入栏", slots.memory)
        assertTrue("上下文圆环保留", slots.contextRing)
    }

    @Test
    fun `开盒时搜索思考记忆全部移入盒`() {
        val slots = resolveChatInputSlots(
            configBox = true,
            groupChat = false,
            reasoningSupported = true,
            hasMemory = true,
            hasContextUsage = true,
        )
        assertTrue("开盒 = 入口常驻", slots.boxEntry)
        assertFalse("搜索已归盒（生成组）", slots.search)
        assertFalse("思考已归盒（生成组）", slots.reasoning)
        assertFalse("记忆已归盒（会话组）", slots.memory)
        assertTrue("上下文圆环保留：盒内不重复读数", slots.contextRing)
        assertTrue("模型选择器保留：盒内嵌模型列表会三层叠加", slots.model)
    }

    @Test
    fun `群聊任何开关值都不出现盒入口且保持经典装配`() {
        for (configBox in all) {
            val slots = resolveChatInputSlots(
                configBox = configBox,
                groupChat = true,
                reasoningSupported = true,
                hasMemory = true,
                hasContextUsage = true,
            )
            assertFalse("群聊无盒：configBox=$configBox", slots.boxEntry)
            assertFalse("群聊无联网搜索入口", slots.search)
            assertTrue("群聊思考仍在输入栏（否则一个入口都不剩）", slots.reasoning)
            assertTrue("群聊记忆仍在输入栏", slots.memory)
        }
    }

    @Test
    fun `无 usage 时不画圆环`() {
        val slots = resolveChatInputSlots(
            configBox = true,
            groupChat = false,
            reasoningSupported = false,
            hasMemory = false,
            hasContextUsage = false,
        )
        assertFalse(slots.contextRing)
        assertFalse(slots.reasoning)
        assertFalse(slots.memory)
        assertTrue(slots.model)
        assertTrue(slots.boxEntry)
    }

    // ── 入口小圆点（非默认配置）──────────────────────────────────────────────

    @Test
    fun `全默认时不画圆点`() {
        assertFalse(
            hasConfigOverrides(
                enableWebSearch = false,
                reasoningLevel = ReasoningLevel.AUTO,
                reasoningPresetId = null,
                memoryDisabled = false,
            )
        )
    }

    @Test
    fun `三项任意一项非默认就画圆点`() {
        assertTrue(
            "开了联网搜索",
            hasConfigOverrides(
                enableWebSearch = true,
                reasoningLevel = ReasoningLevel.AUTO,
                reasoningPresetId = null,
                memoryDisabled = false,
            )
        )
        assertTrue(
            hasConfigOverrides(
                enableWebSearch = false,
                reasoningLevel = ReasoningLevel.HIGH,
                reasoningPresetId = null,
                memoryDisabled = false,
            )
        )
        assertTrue("绑了预设（档位可能仍是 AUTO）必画", hasConfigOverrides(false, ReasoningLevel.AUTO, "p1", false))
        assertTrue("本会话隐身", hasConfigOverrides(false, ReasoningLevel.AUTO, null, true))
        assertTrue("有会话级覆写", hasConfigOverrides(false, ReasoningLevel.AUTO, null, false, hasSessionOverrides = true))
        assertTrue("权限档偏离默认", hasConfigOverrides(false, ReasoningLevel.AUTO, null, false, permissionModeDeviated = true))
    }

    @Test
    fun `configBoxOwnsConfig 只有开盒且非群聊才成立`() {
        assertTrue(configBoxOwnsConfig(configBox = true, groupChat = false))
        assertFalse(configBoxOwnsConfig(configBox = true, groupChat = true))
        assertFalse(configBoxOwnsConfig(configBox = false, groupChat = false))
        assertFalse(configBoxOwnsConfig(configBox = false, groupChat = true))
    }
}
