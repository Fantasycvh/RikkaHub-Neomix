package app.androidrik.rikkahub.ui.components.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 输入栏槽位表的 characterization test（design-chat-config-consolidation.md §十二）。
 *
 * 现在钉的是**改动前的行为**：搜索只受群聊约束、思考只看模型能力、记忆只看助手开关，
 * 盒入口 = 开关开 且 非群聊。P3 把「开盒时搜索/思考/记忆移入盒」落地时，本文件的期望值
 * 必须同步翻转——那一刻的 red→green 就是这次 UI 收敛的证明。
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
            assertTrue("模型选择器两态恒在输入栏", slots.model)
            assertEquals("搜索只在单聊出现", !groupChat, slots.search)
            assertEquals("思考档位只看模型能力", reasoning, slots.reasoning)
            assertEquals("上下文圆环只在有 usage 时出现", usage, slots.contextRing)
            assertEquals("记忆只看助手开关", memory, slots.memory)
            assertEquals("盒入口 = 开关开 且 非群聊", configBox && !groupChat, slots.boxEntry)
            checked++
        }
        assertEquals("矩阵应覆盖 2^5 = 32 组", 32, checked)
    }

    @Test
    fun `关盒时入口消失、其余槽位不动`() {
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
    fun `开盒时入口可见但搜索思考记忆暂未迁走`() {
        val slots = resolveChatInputSlots(
            configBox = true,
            groupChat = false,
            reasoningSupported = true,
            hasMemory = true,
            hasContextUsage = true,
        )
        assertTrue(slots.boxEntry)
        // P3 之前这些仍留在输入栏：本行是「过渡态」的显式记录，P3 时要改成 assertFalse
        assertTrue(slots.search)
        assertTrue(slots.reasoning)
        assertTrue(slots.memory)
    }

    @Test
    fun `群聊任何开关值都不出现盒入口`() {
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
}
