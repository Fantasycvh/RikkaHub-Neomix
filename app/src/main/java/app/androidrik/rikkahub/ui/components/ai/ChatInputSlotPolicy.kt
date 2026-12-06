package app.androidrik.rikkahub.ui.components.ai

import app.androidrik.ai.core.ReasoningLevel

/**
 * 输入栏图标槽位可见性（design-chat-config-consolidation.md §六）。
 *
 * 存在理由：这些 `if` 原本散在 `ChatInput` 的两个 `buildList` 里，条件各不相同（群聊 / 模型能力 /
 * 助手记忆开关 / usage 有无 / 盒开关），改一处要读懂四处。收敛成纯函数后，**开关两态的行为
 * 由一张表决定，且可单测**。
 *
 * 语义（P3 定稿）：
 * - 开盒（`configBox && !groupChat`）= 搜索 / 思考 / 记忆**归盒**，输入栏只剩
 *   模型 + 盒入口 + 上下文环 + 加号 + 语音 + 发送。一个能力只留一个入口。
 * - 关盒 = 回到 pre-box 经典装配，四个图标全在输入栏。
 * - 群聊没有盒（配置在 `GroupChatControls`），故群聊下永远走经典装配——否则能力一个入口都不剩。
 *
 * 术语：`configBox` = `DisplaySetting.chatInputConfigBox`（开 = 盒呈现）。
 */
internal data class ChatInputSlots(
    /** 模型选择器：高频主操作，两态都在输入栏，也不进盒（盒里嵌模型列表会三层 sheet 叠加）。 */
    val model: Boolean,
    /** 联网搜索：开盒时移入盒（生成组），群聊走 GroupChatControls 恒不在此。 */
    val search: Boolean,
    /** 思考档位：仅当前模型声明 REASONING 能力时出现；开盒时移入盒（生成组）。 */
    val reasoning: Boolean,
    /** 上下文占用圆环：有 usage 才画（窗口未知不显示假数据）。两态都常驻输入栏。 */
    val contextRing: Boolean,
    /** 记忆入口（隐身/固化）：助手开了记忆才出现；开盒时移入盒（会话组）。 */
    val memory: Boolean,
    /** 会话配置盒入口：开关开 + 非群聊；**常驻组**，不受 iconFade 影响。 */
    val boxEntry: Boolean,
)

/**
 * 盒是否接管配置项。群聊没有盒，故群聊恒为 false（配置在群聊控制条里）。
 *
 * 单拎成函数是因为它同时被三处判定用（本表、入口小圆点、验收单测），
 * 内联成 `configBox && !groupChat` 三次容易漏掉群聊这个反向条件。
 */
internal fun configBoxOwnsConfig(configBox: Boolean, groupChat: Boolean): Boolean =
    configBox && !groupChat

internal fun resolveChatInputSlots(
    configBox: Boolean,
    groupChat: Boolean,
    reasoningSupported: Boolean,
    hasMemory: Boolean,
    hasContextUsage: Boolean,
): ChatInputSlots {
    val boxOwns = configBoxOwnsConfig(configBox, groupChat)
    return ChatInputSlots(
        model = true,
        search = !groupChat && !boxOwns,
        reasoning = reasoningSupported && !boxOwns,
        contextRing = hasContextUsage,
        memory = hasMemory && !boxOwns,
        boxEntry = boxOwns,
    )
}

/**
 * 盒入口是否要画「有非默认配置」的小圆点。
 *
 * 只认**会话级 / 显式改过**的三项：联网搜索开、思考档位非 AUTO 或绑了预设、本会话记忆被禁用。
 * 本地工具刻意排除：它是助手级长期能力，多数用户本就开着几件，画上去等于恒亮，反而淹没前两项。
 */
internal fun hasConfigOverrides(
    enableWebSearch: Boolean,
    reasoningLevel: ReasoningLevel,
    reasoningPresetId: String?,
    memoryDisabled: Boolean,
): Boolean = enableWebSearch || reasoningPresetId != null ||
    reasoningLevel != ReasoningLevel.AUTO || memoryDisabled

