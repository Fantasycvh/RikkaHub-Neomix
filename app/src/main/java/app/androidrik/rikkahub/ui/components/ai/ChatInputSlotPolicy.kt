package app.androidrik.rikkahub.ui.components.ai

/**
 * 输入栏图标槽位可见性（design-chat-config-consolidation.md §六）。
 *
 * 存在理由：这些 `if` 原本散在 `ChatInput` 的两个 `buildList` 里，条件各不相同（群聊 / 模型能力 /
 * 助手记忆开关 / usage 有无 / 盒开关），改一处要读懂四处。收敛成纯函数后，**开关两态的行为
 * 由一张表决定，且可单测**。
 *
 * ⚠️ 本表当前是**characterization**：语义严格等于改动前（P0/P1）。P3 会把搜索/思考/记忆改成
 * 「开盒时移入盒」，届时**只改本文件与其单测**，不动 ChatInput 的装配代码。
 *
 * 术语：`configBox` = `DisplaySetting.chatInputConfigBox`（开 = 盒呈现）。
 */
internal data class ChatInputSlots(
    /** 模型选择器：高频主操作，两态都在输入栏，也不进盒（盒里嵌模型列表会三层 sheet 叠加）。 */
    val model: Boolean,
    /** 联网搜索：群聊走 GroupChatControls，单聊才有。 */
    val search: Boolean,
    /** 思考档位：仅当前模型声明 REASONING 能力时出现。 */
    val reasoning: Boolean,
    /** 上下文占用圆环：有 usage 才画（窗口未知不显示假数据）。 */
    val contextRing: Boolean,
    /** 记忆入口（隐身/固化）：助手开了记忆才出现。 */
    val memory: Boolean,
    /** 会话配置盒入口：开关开 + 非群聊；**常驻组**，不受 iconFade 影响。 */
    val boxEntry: Boolean,
)

internal fun resolveChatInputSlots(
    configBox: Boolean,
    groupChat: Boolean,
    reasoningSupported: Boolean,
    hasMemory: Boolean,
    hasContextUsage: Boolean,
): ChatInputSlots = ChatInputSlots(
    model = true,
    search = !groupChat,
    reasoning = reasoningSupported,
    contextRing = hasContextUsage,
    memory = hasMemory,
    boxEntry = configBox && !groupChat,
)
