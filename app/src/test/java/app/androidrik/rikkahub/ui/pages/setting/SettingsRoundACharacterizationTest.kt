package app.androidrik.rikkahub.ui.pages.setting

import app.androidrik.ai.provider.RetrySetting
import app.androidrik.rikkahub.data.ai.MemoryConsolidationBudget
import app.androidrik.rikkahub.data.ai.ToolContextBudgetSettings
import app.androidrik.rikkahub.data.ai.ToolContextPreset
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.ai.transformers.Base64ImageToLocalFileTransformer
import app.androidrik.rikkahub.data.ai.transformers.DeepSeekDocumentOcrTransformer
import app.androidrik.rikkahub.data.ai.transformers.DocumentAsPromptTransformer
import app.androidrik.rikkahub.data.ai.transformers.InputMessageTransformer
import app.androidrik.rikkahub.data.ai.transformers.RegexOutputTransformer
import app.androidrik.rikkahub.data.ai.transformers.ThinkTagTransformer
import app.androidrik.rikkahub.data.ai.transformers.TimeReminderTransformer
import app.androidrik.rikkahub.data.ai.transformers.ToolResultBalancingTransformer
import app.androidrik.rikkahub.data.ai.transformers.TransformerStage
import app.androidrik.rikkahub.data.ai.transformers.defaultOutputTransformers
import app.androidrik.rikkahub.data.ai.transformers.defaultTransformerChainRegistry
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.ConfigValueSource
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.GroupChatConfig
import app.androidrik.rikkahub.data.model.GroupChatMember
import app.androidrik.rikkahub.data.model.SessionOverrides
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.data.model.UpstreamConversationConfig
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.applySessionOverridesToAssistant
import app.androidrik.rikkahub.data.model.resolveEffectiveSessionConfig
import app.androidrik.rikkahub.ui.components.ai.configBoxOwnsConfig
import app.androidrik.rikkahub.ui.components.ai.resolveChatInputSlots
import app.androidrik.rikkahub.ui.pages.chat.applyWorkspaceSelection
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.descriptors.elementNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.uuid.Uuid

/**
 * SPEC IA-RoundA §7.2 Characterization 基线（纯 JVM，先写后改）。
 * 钉住会话存储边界、写回目标、回调顺序、默认值/解析、工具预算顺序、transformer 顺序与可达矩阵现状画像。
 */
class SettingsRoundACharacterizationTest {

    private fun readSource(relativePathUnderJava: String): String {
        val candidates = listOf(
            File("src/main/java/$relativePathUnderJava"),
            File("app/src/main/java/$relativePathUnderJava"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Source not found: $relativePathUnderJava from ${File(".").absolutePath}")
        return file.readText().replace("\r\n", "\n")
    }

    private fun compact(source: String): String = source.replace(Regex("\\s+"), " ")

    /** 从 source 中提取包含 [signature] 的函数块（按花括号配平）。 */
    private fun functionBlock(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("Cannot find '$signature'", start >= 0)
        val open = source.indexOf('{', start)
        assertTrue("Function '$signature' has no body block", open >= 0)
        var depth = 0
        for (i in open until source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(start, i + 1)
                }
            }
        }
        error("Unclosed braces for '$signature'")
    }

    // ------------------------------------------------------------------
    // SPEC IA-RoundA §4.1 / §7.2.2：SessionOverrides 仅 5 组；非覆写 Conversation 字段不受清覆写影响
    // ------------------------------------------------------------------

    @Test
    fun `SPEC IA-RoundA §7-2 SessionOverrides schema contains only the five override groups`() {
        val fields = SessionOverrides.serializer().descriptor.elementNames.toSet()
        assertEquals(
            setOf(
                "enableWebSearch",
                "reasoningLevel", "reasoningPresetId", "reasoningPresetCleared",
                "localTools", "mcpServers", "enabledSkills",
            ),
            fields,
        )
        val forbiddenSessionLocal = setOf(
            "permissionMode", "memoryDisabled", "workspaceCwd", "customSystemPrompt",
            "goal", "modeInjectionIds", "lorebookIds",
        )
        assertTrue(fields.intersect(forbiddenSessionLocal).isEmpty())
        // 序列化往返不变形（钉住 session_overrides 解析/编码契约）
        val sample = SessionOverrides(
            enableWebSearch = true,
            reasoningLevel = app.androidrik.ai.core.ReasoningLevel.HIGH,
            reasoningPresetId = null,
            reasoningPresetCleared = true,
            localTools = listOf(LocalToolOption.Clipboard),
            mcpServers = setOf(Uuid.random()),
            enabledSkills = setOf("s1"),
        )
        val json = Json { ignoreUnknownKeys = true }
        assertEquals(sample, json.decodeFromString(SessionOverrides.serializer(), json.encodeToString(SessionOverrides.serializer(), sample)))
        assertFalse(SessionOverrides().isEmpty.not())
        assertNull(SessionOverrides().normalized())
        assertEquals(listOf(sample), json.decodeFromString(ListSerializer(SessionOverrides.serializer()), json.encodeToString(ListSerializer(SessionOverrides.serializer()), listOf(sample))))
    }

    @Test
    fun `SPEC IA-RoundA §7-2 clearSessionOverrides boundary leaves all non-override Conversation fields untouched`() {
        val assistant = richAssistant()
        val conv = richConversation(assistant)
        val cleared = conv.copy(sessionOverrides = null)

        assertNull(cleared.sessionOverrides)
        assertEquals(conv.permissionMode, cleared.permissionMode)
        assertEquals(conv.memoryDisabled, cleared.memoryDisabled)
        assertEquals(conv.workspaceCwd, cleared.workspaceCwd)
        assertEquals(conv.customSystemPrompt, cleared.customSystemPrompt)
        assertEquals(conv.goal, cleared.goal)
        assertEquals(conv.modeInjectionIds, cleared.modeInjectionIds)
        assertEquals(conv.lorebookIds, cleared.lorebookIds)
        assertEquals(conv.upstreamConfig, cleared.upstreamConfig)
        assertEquals(conv.groupChat, cleared.groupChat)

        // 源码守护：ChatVM.clearSessionOverrides 只走 session_overrides 列并隔离群聊
        val vmSource = compact(readSource("app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt"))
        val clearFn = functionBlock(vmSource, "fun clearSessionOverrides(conversation: Conversation)")
        assertTrue(clearFn.contains("if (conversation.groupChat != null) return"))
        assertTrue(clearFn.contains("chatService.setConversationSessionOverrides(conversation.id, null)"))
        assertFalse(clearFn.contains("permissionMode"))
        assertFalse(clearFn.contains("memoryDisabled"))
        assertFalse(clearFn.contains("workspaceCwd"))

        // Conversation 其他专属字段的写回通道独立落 DB，不进 session_overrides
        assertTrue(functionBlock(vmSource, "fun setConversationInjections(").contains("chatService.setConversationInjections(_conversationId, modeInjectionIds, lorebookIds)"))
        assertTrue(functionBlock(vmSource, "fun setConversationSystemPrompt(prompt: String?)").contains("chatService.setConversationSystemPrompt(_conversationId, prompt)"))
        assertTrue(functionBlock(vmSource, "fun updateConversationGoal(goal: String?)").contains("chatService.setConversationGoal(_conversationId, goal)"))
    }

    @Test
    fun `SPEC IA-RoundA §4-1 resolveEffectiveSessionConfig touches only five override groups on Assistant`() {
        val assistant = richAssistant()
        val conv = richConversation(assistant)
        val resolved = resolveEffectiveSessionConfig(assistant, conv)
        val o = requireNotNull(conv.sessionOverrides)

        val expectedEffective = assistant.copy(
            enableWebSearch = o.enableWebSearch!!,
            reasoningLevel = o.reasoningLevel!!,
            reasoningPresetId = null, // reasoningPresetCleared = true
            localTools = o.localTools!!,
            mcpServers = o.mcpServers!!,
            enabledSkills = o.enabledSkills!!,
        )
        assertEquals(expectedEffective, resolved.effectiveAssistant)
        assertEquals(5, resolved.overrideCount)
        assertTrue(resolved.hasAnyOverride)
        assertEquals(SessionPermissionMode.FULL, resolved.permissionMode)

        // 同步写回助手（applySessionOverridesToAssistant）也只动这 5 组
        assertEquals(expectedEffective, applySessionOverridesToAssistant(assistant, conv))
    }

    @Test
    fun `SPEC IA-RoundA §4-1 group chat GUARDED isolation ignores session overrides and keeps local conversation fields`() {
        val assistant = richAssistant()
        val conv = richConversation(assistant)
        val groupConv = conv.copy(
            permissionMode = SessionPermissionMode.FULL,
            upstreamConfig = (conv.upstreamConfig ?: UpstreamConversationConfig()).copy(
                groupChat = GroupChatConfig(
                    members = listOf(
                        GroupChatMember(assistantId = assistant.id, name = "A"),
                        GroupChatMember(assistantId = Uuid.random(), name = "B"),
                    ),
                    selectedSpeakerId = assistant.id,
                )
            ),
        )
        val resolved = resolveEffectiveSessionConfig(assistant, groupConv)
        assertEquals(assistant, resolved.effectiveAssistant)
        assertEquals(SessionPermissionMode.GUARDED, resolved.permissionMode)
        assertEquals(0, resolved.overrideCount)
        assertFalse(resolved.hasAnyOverride)
        assertEquals(ConfigValueSource.INHERITED, resolved.webSearchSource)
        assertEquals(ConfigValueSource.INHERITED, resolved.reasoningSource)
        assertEquals(ConfigValueSource.INHERITED, resolved.localToolsSource)
        assertEquals(ConfigValueSource.INHERITED, resolved.mcpServersSource)
        assertEquals(ConfigValueSource.INHERITED, resolved.enabledSkillsSource)

        // 群聊下 Conversation 自身的存储字段不会被解析器篡改
        assertEquals(groupConv.sessionOverrides, conv.sessionOverrides)
        assertEquals(groupConv.memoryDisabled, conv.memoryDisabled)
        assertEquals(groupConv.workspaceCwd, conv.workspaceCwd)

        // ChatVM.updateSessionOverrides / clearSessionOverrides / sync 对群聊 early-return
        val vmSource = compact(readSource("app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt"))
        assertTrue(functionBlock(vmSource, "fun updateSessionOverrides(").contains("if (conversation.groupChat != null) return"))
        assertTrue(functionBlock(vmSource, "fun clearSessionOverrides(conversation: Conversation)").contains("if (conversation.groupChat != null) return"))
        assertTrue(functionBlock(vmSource, "fun syncSessionOverridesToAssistant(").contains("if (conversation.groupChat != null) return"))
    }

    // ------------------------------------------------------------------
    // SPEC IA-RoundA §4.1 / §7.2.2：applyWorkspaceSelection 回调顺序与工作区副作用
    // ------------------------------------------------------------------

    @Test
    fun `SPEC IA-RoundA §7-2 applyWorkspaceSelection updates assistant before clearing CWD and only on workspace change`() {
        val assistant = Assistant(workspaceId = Uuid.random())
        val otherWorkspace = Uuid.random()
        val conv = Conversation(assistantId = assistant.id, messageNodes = emptyList(), workspaceCwd = "/work/sub")

        // 1) 主工作区改变且 CWD 非空：先 onUpdateAssistant，再 onUpdateConversation 清 CWD
        val events = mutableListOf<String>()
        applyWorkspaceSelection(
            assistant = assistant,
            conversation = conv,
            selection = assistant.copy(workspaceId = otherWorkspace),
            onUpdateAssistant = { updated ->
                assertEquals(otherWorkspace, updated.workspaceId)
                events.add("assistant")
            },
            onUpdateConversation = { updated ->
                assertNull(updated.workspaceCwd)
                assertEquals(conv.id, updated.id)
                events.add("cwd_clear")
            },
        )
        assertEquals(listOf("assistant", "cwd_clear"), events)

        // 2) 只改 extraWorkspaceIds：写助手，不清 CWD（不写 Conversation）
        val extraEvents = mutableListOf<String>()
        applyWorkspaceSelection(
            assistant = assistant,
            conversation = conv,
            selection = assistant.copy(extraWorkspaceIds = setOf(Uuid.random())),
            onUpdateAssistant = { extraEvents.add("assistant") },
            onUpdateConversation = { extraEvents.add("conversation") },
        )
        assertEquals(listOf("assistant"), extraEvents)

        // 3) 未变化：两个回调都不触发
        val noopEvents = mutableListOf<String>()
        applyWorkspaceSelection(
            assistant = assistant,
            conversation = conv,
            selection = assistant.copy(),
            onUpdateAssistant = { noopEvents.add("assistant") },
            onUpdateConversation = { noopEvents.add("conversation") },
        )
        assertTrue(noopEvents.isEmpty())
    }

    @Test
    fun `SPEC IA-RoundA §4-1 search service selection and session overrides write different stores`() {
        val chatVm = compact(readSource("app/androidrik/rikkahub/ui/pages/chat/ChatVM.kt"))
        val selectService = functionBlock(chatVm, "fun selectSearchService(index: Int)")
        assertTrue(selectService.contains("settingsStore.update { it.copy(searchServiceSelected = index) }"))

        val sheet = compact(readSource("app/androidrik/rikkahub/ui/pages/chat/ChatConfigSheet.kt"))
        assertTrue(sheet.contains("vm.updateSessionOverrides(conversation) { it.copy(enableWebSearch = enabled) }"))
        assertTrue(sheet.contains("vm.updateSessionOverrides(conversation) { it.copy(mcpServers = servers) }"))
        assertTrue(sheet.contains("vm.updateSessionOverrides(conversation) { it.copy(enabledSkills = skills) }"))
        assertTrue(sheet.contains("vm.updateSessionOverrides(conversation) { it.withReasoning(level, null) }"))
        assertTrue(sheet.contains("vm.updateSessionOverrides(conversation) { val current = it.localTools ?: assistant.localTools"))
        assertTrue(sheet.contains("it.copy(localTools = tools)"))

        // 内置搜索：订阅走 onUpdateBuiltInSearch（会话 upstreamConfig），非订阅改全局 providers 中 Model.tools
        val searchPicker = compact(readSource("app/androidrik/rikkahub/ui/components/ai/SearchPicker.kt"))
        val builtInFn = functionBlock(searchPicker, "internal fun BuiltInSearchSwitch(")
        assertTrue(builtInFn.contains("if (onUpdateBuiltInSearch != null) { onUpdateBuiltInSearch(checked) return@Switch }"))
        assertTrue(builtInFn.contains("settingsStore.update { settings ->"))
        assertTrue(builtInFn.contains("providerSetting.editModel("))
        assertTrue(builtInFn.contains("currentModel.tools + searchTool"))
        assertFalse(builtInFn.contains("searchServiceSelected"))
    }

    @Test
    fun `SPEC IA-RoundA §3-2 PhoneUse assistant tools write Assistant while device target intent write DisplaySetting`() {
        // B1-1B 纯抽取后正文位于伴生文件 AssistantLocalToolSections.kt；合并读取两文件保持源码守护对移动透明
        val localToolPage = compact(
            readSource("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantLocalToolPage.kt") +
                readSource("app/androidrik/rikkahub/ui/pages/assistant/detail/AssistantLocalToolSections.kt"),
        )
        assertTrue(localToolPage.contains("onUpdate(assistant.copy(localTools = newLocalTools))"))
        assertTrue(
            Regex("""settingsStore\.update\s*\{\s*current\s*->\s*current\.copy\(\s*displaySetting\s*=\s*current\.displaySetting\.copy\(\s*phoneUseTargetMode\s*=\s*target\s*,?\s*\)\s*\)\s*\}""").containsMatchIn(localToolPage)
        )
        assertTrue(
            Regex("""displaySetting\s*=\s*current\.displaySetting\.copy\(\s*phoneUseIntentEnabled\s*=\s*enabled\s*,?""").containsMatchIn(localToolPage)
        )
        // SPEC §3.2（B4-4A）：设备级共享 PhoneUse 设置移入 assistant.tools.phone_use_device 独立折叠，移出 phoneUseEnabled 条件
        assertFalse("Device PhoneUseExperimentSetting must not be gated by assistant phoneUseEnabled", localToolPage.contains("if (phoneUseEnabled) PhoneUseExperimentSetting()"))
        assertTrue(localToolPage.contains("foldId = \"assistant.tools.phone_use_device\""))
    }

    @Test
    fun `SPEC IA-RoundA §2-7 network global user agent and proxy write global Settings`() {
        val networkPage = compact(readSource("app/androidrik/rikkahub/ui/pages/setting/SettingPreferencesNetworkPage.kt"))
        assertTrue(networkPage.contains("vm.updateSettings { it.copy(globalUserAgent = text.trim()) }"))
        assertTrue(networkPage.contains("it.copy(globalProxy = it.globalProxy.copy("))
    }

    // ------------------------------------------------------------------
    // SPEC IA-RoundA §7.2.1 / §7.2.3：RetrySetting、预算默认值与解析、工具预算顺序
    // ------------------------------------------------------------------

    @Test
    fun `SPEC IA-RoundA §2-4 RetrySetting defaults and parseDelays contract`() {
        val r = RetrySetting()
        assertFalse(r.enabled)
        assertEquals(listOf(2, 2, 2, 2, 2, 5, 10, 20, 60, 120), r.delaysSeconds)
        assertEquals(RetrySetting.DEFAULT_DELAYS_SECONDS, r.delaysSeconds)
        assertTrue(r.keepPartialOnFailure)
        assertFalse(r.retryAfterPartial)
        assertEquals(50, r.partialOutputMinChars)
        assertFalse(r.autoContinueOnLengthTruncation)
        assertTrue(r.autoContinueOnIncomplete)
        assertEquals(3, r.maxAutoContinuations)
        assertEquals(300, r.firstChunkTimeoutSeconds)
        assertEquals(90, r.streamIdleTimeoutSeconds)
        assertEquals(0, RetrySetting(maxAutoContinuations = -5).effectiveMaxAutoContinuations)
        assertEquals(20, RetrySetting(maxAutoContinuations = 99).effectiveMaxAutoContinuations)

        assertEquals(listOf(1, 2, 3), RetrySetting.parseDelays("1, 2,3"))
        assertEquals(listOf(1, 2, 3), RetrySetting.parseDelays("1，2，3")) // 半角与全角逗号均接受
        assertEquals(listOf(0, 5), RetrySetting.parseDelays(" 0 , 5 "))
        for (bad in listOf("", "   ", "1,,2", ",1", "1,", "-1,2", "1.5", "abc", "1、2")) {
            assertNull("Expected null for '$bad'", RetrySetting.parseDelays(bad))
        }
    }

    @Test
    fun `SPEC IA-RoundA §7-2 ToolContextPreset order and policy mapping plus budget clamps are stable`() {
        assertEquals(listOf("ECONOMICAL", "BALANCED", "DETAILED"), ToolContextPreset.entries.map { it.name })
        val econ = ToolContextPreset.ECONOMICAL.policy
        val bal = ToolContextPreset.BALANCED.policy
        val det = ToolContextPreset.DETAILED.policy
        assertEquals(16384, econ.baseChars)
        assertEquals(32768, bal.baseChars)
        assertEquals(65536, det.baseChars)
        assertEquals(16384, bal.midChars)
        assertEquals(8192, bal.minChars)
        assertTrue(econ.baseChars < bal.baseChars && bal.baseChars < det.baseChars)
        assertTrue(econ.keepRecent < det.keepRecent)

        val budget = ToolContextBudgetSettings()
        assertEquals(ToolContextPreset.BALANCED, budget.preset)
        assertEquals(4000, budget.replyReserveTokens)
        assertEquals(bal, budget.policy)
        assertEquals(512, ToolContextBudgetSettings(replyReserveTokens = 1).effectiveReplyReserve)
        assertEquals(64000, ToolContextBudgetSettings(replyReserveTokens = 999999).effectiveReplyReserve)

        val mcb = MemoryConsolidationBudget()
        assertEquals(16, mcb.autoMaxSteps)
        assertEquals(32, mcb.manualMaxSteps)
        assertEquals(6000, mcb.transcriptTokens)
        assertEquals(4000, mcb.libraryTokens)
        assertEquals(128, MemoryConsolidationBudget(autoMaxSteps = 9999).effectiveAutoSteps)
        assertEquals(10, MemoryConsolidationBudget(manualInputPercent = 1).effectiveManualInputPercent)
    }

    // ------------------------------------------------------------------
    // SPEC IA-RoundA §7.2.3：提示词 transformer 链顺序契约
    // ------------------------------------------------------------------

    @Test
    fun `SPEC IA-RoundA §7-2 input and output transformer chain order is assembly-mode independent`() {
        val template = object : InputMessageTransformer {}
        val workspace = object : InputMessageTransformer {}
        val legacyChain = defaultTransformerChainRegistry(template, workspace, registeredAssembly = false).snapshot(emptyList())
        val registeredChain = defaultTransformerChainRegistry(template, workspace, registeredAssembly = true).snapshot(emptyList())

        assertEquals(legacyChain.inputTransformers, registeredChain.inputTransformers)
        assertSame(TimeReminderTransformer, registeredChain.inputTransformers.first())
        assertSame(ToolResultBalancingTransformer, registeredChain.inputTransformers.last())
        assertEquals(TransformerStage.FINALIZER, registeredChain.inputs.last().stage)
        assertTrue(
            registeredChain.inputTransformers.indexOf(DeepSeekDocumentOcrTransformer) <
                registeredChain.inputTransformers.indexOf(DocumentAsPromptTransformer),
        )
        assertEquals(
            listOf(ThinkTagTransformer, Base64ImageToLocalFileTransformer, RegexOutputTransformer),
            defaultOutputTransformers,
        )
    }

    // ------------------------------------------------------------------
    // SPEC IA-RoundA §4.2 / §4.3 / §7.2.5：可达矩阵现状画像与小圆点现状
    // ------------------------------------------------------------------

    private enum class ConfigEntry {
        SEARCH, REASONING, MEMORY, MODEL,
        WORKSPACE, WORKSPACE_CWD, MCP, EXTENSIONS,
        CREATE_SCHEDULED_TASK, COMPRESS, PROMPT_PREVIEW,
        SESSION_SYSTEM_PROMPT, GOAL,
    }

    private enum class Container {
        INPUT_BAR, HUB_RING_CHIP, CHAT_CONFIG_SHEET, PLUS_PANEL,
        GROUP_CONFIG_SHEET, GROUP_CAPABILITIES_SHEET, SLASH_OR_RUNTIME_CONSOLE,
    }

    /**
     * 当前生产代码的纯模型（由下方源码守护断言钉住对应真实分支）：
     * - `pureAttachmentsOnly = (HUB_RING || chatInputConfigBox) && groupChatContext == null`（FilesPicker.kt）
     * - 圆环 `onOpenConfig`：群聊开 GroupCapabilitiesSheet，单聊开 ChatConfigSheet（ChatPage.kt）
     * - `GroupChatControls` 对一切群聊恒组合，滑杆按钮开 `GroupConfigSheet`（ChatPage.kt / GroupChatControls.kt）
     * - `GroupConfigSheet` 6 格：成员 / 参数 / 记忆 / 能力 / 群工作区 / 压缩
     * - 斜杠：`INSPECT`/`GOAL`/`TASKS` 群聊可见（`isVisibleFor` else -> true）；权限三档群聊不可见。
     */
    private fun currentContainersFor(
        entry: ConfigEntry,
        mode: ChatInputInteractionMode,
        configBox: Boolean,
        groupChat: Boolean,
        reasoningSupported: Boolean,
        hasMemory: Boolean,
        hasWorkspace: Boolean,
        allowSystemPrompt: Boolean,
    ): Set<Container> {
        val hubRing = mode == ChatInputInteractionMode.HUB_RING
        val out = mutableSetOf<Container>()
        val slots = resolveChatInputSlots(
            configBox = configBox,
            groupChat = groupChat,
            reasoningSupported = reasoningSupported,
            hasMemory = hasMemory,
            hasContextUsage = false,
        )
        if (slots.model && entry == ConfigEntry.MODEL) out.add(if (hubRing) Container.HUB_RING_CHIP else Container.INPUT_BAR)
        if (!hubRing) {
            if (slots.search && entry == ConfigEntry.SEARCH) out.add(Container.INPUT_BAR)
            if (slots.reasoning && entry == ConfigEntry.REASONING) out.add(Container.INPUT_BAR)
            if (slots.memory && entry == ConfigEntry.MEMORY) out.add(Container.INPUT_BAR)
        }
        // ChatConfigSheet 仅单聊由 boxEntry 或 HUB_RING onOpenConfig 打开
        val chatConfigSheetOpened = !groupChat && (slots.boxEntry || hubRing)
        // pureAttachmentsOnly（FilesPicker 真实公式）
        val pureAttachmentsOnly = (hubRing || configBox) && !groupChat

        when (entry) {
            ConfigEntry.SEARCH -> if (chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
            ConfigEntry.REASONING -> if (chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
            ConfigEntry.MEMORY -> if (chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
            ConfigEntry.MODEL -> Unit // 已由槽位/模型 chip 覆盖
            ConfigEntry.WORKSPACE -> {
                if (!pureAttachmentsOnly) out.add(Container.PLUS_PANEL)
                if (chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
                if (groupChat) out.add(Container.GROUP_CONFIG_SHEET) // GroupWorkspaceSheet（群工作区权限）
            }
            ConfigEntry.WORKSPACE_CWD -> {
                // GroupConfigSheet 的 workspace 入口打开的是 GroupWorkspaceSheet（权限/文件），不含 CWD 选择器
                if (hasWorkspace && !pureAttachmentsOnly) out.add(Container.PLUS_PANEL)
                if (hasWorkspace && chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
            }
            ConfigEntry.MCP, ConfigEntry.EXTENSIONS -> {
                if (!pureAttachmentsOnly) out.add(Container.PLUS_PANEL)
                if (chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
                if (groupChat) out.add(Container.GROUP_CAPABILITIES_SHEET) // group_mcp_open / group_skills_open
            }
            ConfigEntry.CREATE_SCHEDULED_TASK -> {
                if (!pureAttachmentsOnly) out.add(Container.PLUS_PANEL)
                if (chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
            }
            ConfigEntry.COMPRESS -> {
                if (!pureAttachmentsOnly) out.add(Container.PLUS_PANEL)
                if (chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
                if (groupChat) out.add(Container.GROUP_CONFIG_SHEET) // onCompress 格
            }
            ConfigEntry.PROMPT_PREVIEW -> {
                if (!pureAttachmentsOnly) out.add(Container.PLUS_PANEL)
                if (chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
                // /inspect 与运行时控制台 PROMPT Tab 对群聊均可用
                out.add(Container.SLASH_OR_RUNTIME_CONSOLE)
            }
            ConfigEntry.SESSION_SYSTEM_PROMPT -> {
                if (!pureAttachmentsOnly && allowSystemPrompt) out.add(Container.PLUS_PANEL)
                if (chatConfigSheetOpened && allowSystemPrompt) out.add(Container.CHAT_CONFIG_SHEET)
                // ChatEmptyState 显式要求 conversation.groupChat == null，且此处画像针对非空会话
            }
            ConfigEntry.GOAL -> {
                if (!pureAttachmentsOnly) out.add(Container.PLUS_PANEL)
                if (chatConfigSheetOpened) out.add(Container.CHAT_CONFIG_SHEET)
                out.add(Container.SLASH_OR_RUNTIME_CONSOLE) // /goal <text> 群聊可用
            }
        }
        return out
    }

    @Test
    fun `SPEC IA-RoundA §4-2 reachability matrix pins slot behavior and post-fix full applicable entry reachability`() {
        var combinations = 0
        var groupRingGapCombos = 0
        for (mode in ChatInputInteractionMode.entries) {
            for (configBox in listOf(false, true)) {
                for (groupChat in listOf(false, true)) {
                    for (reasoningSupported in listOf(false, true)) {
                        for (hasMemory in listOf(false, true)) {
                            for (hasWorkspace in listOf(false, true)) {
                                for (allowSystemPrompt in listOf(false, true)) {
                                    combinations++
                                    // 1) 槽位纯函数行为快照不变量（SPEC §4.2 不改槽位计算）
                                    val slots = resolveChatInputSlots(configBox, groupChat, reasoningSupported, hasMemory, false)
                                    assertTrue(slots.model)
                                    assertEquals(configBox && !groupChat, slots.boxEntry)
                                    assertEquals(!groupChat && !(configBox && !groupChat), slots.search)
                                    assertEquals(reasoningSupported && !(configBox && !groupChat), slots.reasoning)
                                    assertEquals(hasMemory && !(configBox && !groupChat), slots.memory)
                                    assertEquals(configBox && !groupChat, configBoxOwnsConfig(configBox, groupChat))

                                    val reachable = ConfigEntry.entries.associateWith { entry ->
                                        currentContainersFor(
                                            entry, mode, configBox, groupChat, reasoningSupported,
                                            hasMemory, hasWorkspace, allowSystemPrompt,
                                        ).isNotEmpty()
                                    }
                                    val hubRingGroup = groupChat && mode == ChatInputInteractionMode.HUB_RING
                                    // 2) B 修复后：群聊下 Plus 面板保持原样（pureAttachmentsOnly=false），
                                    //    原先群聊+圆环下丢失的 CREATE_SCHEDULED_TASK / SESSION_SYSTEM_PROMPT / CWD 全部恢复可达
                                    if (hubRingGroup) {
                                        assertTrue(reachable[ConfigEntry.CREATE_SCHEDULED_TASK]!!)
                                        assertTrue(reachable[ConfigEntry.PROMPT_PREVIEW]!!)
                                        assertTrue(reachable[ConfigEntry.COMPRESS]!!)
                                        assertTrue(reachable[ConfigEntry.GOAL]!!)
                                        if (allowSystemPrompt) assertTrue(reachable[ConfigEntry.SESSION_SYSTEM_PROMPT]!!)
                                        if (hasWorkspace) assertTrue(reachable[ConfigEntry.WORKSPACE_CWD]!!)
                                    }
                                    if (!reachable.getValue(ConfigEntry.CREATE_SCHEDULED_TASK) ||
                                        !reachable.getValue(ConfigEntry.PROMPT_PREVIEW)
                                    ) {
                                        if (hubRingGroup) groupRingGapCombos++
                                    }
                                    val applicableAllReachable = ConfigEntry.entries
                                        .filter { e ->
                                            when (e) {
                                                ConfigEntry.SESSION_SYSTEM_PROMPT -> allowSystemPrompt
                                                ConfigEntry.WORKSPACE, ConfigEntry.WORKSPACE_CWD -> hasWorkspace
                                                ConfigEntry.SEARCH -> !groupChat
                                                ConfigEntry.REASONING -> !groupChat && reasoningSupported
                                                ConfigEntry.MEMORY -> !groupChat && hasMemory
                                                else -> true
                                            }
                                        }
                                        .all { reachable[it] == true }
                                    assertTrue(
                                        "Unreachable applicable entry in mode=$mode box=$configBox group=$groupChat ws=$hasWorkspace allowSys=$allowSystemPrompt",
                                        applicableAllReachable,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        assertEquals(128, combinations)
        assertEquals(0, groupRingGapCombos)
    }

    @Test
    fun `SPEC IA-RoundA §4-2 source guards pin matrix assumptions to real FilesPicker ChatPage GroupConfigSheet branches`() {
        val filesPicker = compact(readSource("app/androidrik/rikkahub/ui/components/ai/FilesPicker.kt"))
        assertTrue(
            Regex(
                """val\s+pureAttachmentsOnly\s*=\s*\(\s*settings\.displaySetting\.chatInputInteractionMode\s*==\s*ChatInputInteractionMode\.HUB_RING\s*\|\|\s*settings\.displaySetting\.chatInputConfigBox\s*\)\s*&&\s*assistant\.groupChatContext\s*==\s*null"""
            ).containsMatchIn(filesPicker),
        )
        assertTrue(filesPicker.contains("if (!pureAttachmentsOnly) {"))

        val chatPage = compact(readSource("app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt"))
        assertTrue(chatPage.contains("onOpenConfig = { if (conversation.groupChat != null) showGroupCapabilities = true else showConfigSheet = true }"))
        assertTrue(chatPage.contains("onOpenIdentitySwitcher = { if (conversation.groupChat != null) { editingGroup = true showGroupSheet = true } else { showIdentitySwitcher = true } }"))
        assertTrue(chatPage.contains("conversation.groupChat?.let { group -> GroupChatControls("))

        val groupConfig = compact(readSource("app/androidrik/rikkahub/ui/pages/chat/GroupConfigSheet.kt"))
        assertFalse("GroupConfigSheet must not secretly already contain scheduled task create", groupConfig.contains("SettingScheduledTaskCreate"))
        assertFalse("GroupConfigSheet must not secretly already contain CWD picker", groupConfig.contains("workspaceCwd"))

        val chatList = compact(readSource("app/androidrik/rikkahub/ui/pages/chat/ChatList.kt"))
        assertTrue("ChatEmptyState is excluded for groupChat, cannot serve as group fallback", chatList.contains("conversation.groupChat == null ) { ChatEmptyState("))

        val slashProvider = compact(readSource("app/androidrik/rikkahub/ui/components/ai/completion/SlashCommandCompletionProvider.kt"))
        assertTrue(slashProvider.contains("BuiltinSlashCommand.GUARDED, BuiltinSlashCommand.FULL -> !availability.isGroupChat"))
        assertTrue(slashProvider.contains("BuiltinSlashCommand.TASKS -> true"))
        assertTrue(slashProvider.contains("else -> true"))
    }

    @Test
    fun `SPEC IA-RoundA §4-3 dot uses hasSessionConfigDeviations from session override memory and permission sources`() {
        val chatInput = compact(readSource("app/androidrik/rikkahub/ui/components/ai/ChatInput.kt"))
        assertTrue("ChatInput must read assistant from effectiveSettings projection", chatInput.contains("settings.getCurrentAssistant()"))
        assertTrue(chatInput.contains("val showConfigDot = slots.boxEntry && hasSessionConfigDeviations("))
        assertTrue(chatInput.contains("hasSessionOverrides = hasSessionOverrides,"))
        assertTrue(chatInput.contains("memoryDisabled = memoryDisabled,"))
        assertTrue(chatInput.contains("permissionModeDeviated = permissionModeDeviated,"))
        assertFalse(chatInput.contains("hasConfigOverrides("))

        val chatPage = compact(readSource("app/androidrik/rikkahub/ui/pages/chat/ChatPage.kt"))
        assertTrue(chatPage.contains("hasSessionOverrides = effectiveSessionConfig.hasAnyOverride"))
        assertTrue(chatPage.contains("memoryDisabled = conversation.memoryDisabled"))

        val dotSource = compact(readSource("app/androidrik/rikkahub/ui/components/ai/ChatInputSlotPolicy.kt"))
        assertTrue(dotSource.contains("internal fun hasSessionConfigDeviations("))
        assertTrue(
            Regex(
                """hasSessionConfigDeviations\(\s*hasSessionOverrides:\s*Boolean,\s*memoryDisabled:\s*Boolean,\s*permissionModeDeviated:\s*Boolean,?\s*\)\s*:\s*Boolean\s*=\s*hasSessionOverrides\s*\|\|\s*memoryDisabled\s*\|\|\s*permissionModeDeviated"""
            ).containsMatchIn(dotSource)
        )
        assertFalse(dotSource.contains("hasConfigOverrides("))
    }

    private fun richAssistant() = Assistant(
        name = "Base",
        systemPrompt = "Keep assistant prompt",
        chatModelId = Uuid.random(),
        enableWebSearch = false,
        reasoningLevel = app.androidrik.ai.core.ReasoningLevel.LOW,
        reasoningPresetId = "preset-base",
        localTools = listOf(LocalToolOption.TimeInfo),
        mcpServers = setOf(Uuid.random()),
        enabledSkills = setOf("skill-a"),
        enableMemory = true,
        useGlobalMemory = false,
        memoryCreateApproval = true,
        memoryModifyApproval = true,
        temperature = 0.7f,
        topP = 0.9f,
        maxTokens = 2048,
        streamOutput = false,
        pureRequest = false,
        modeInjectionIds = setOf(Uuid.random()),
        promptPresetIds = setOf(Uuid.random()),
        lorebookIds = setOf(Uuid.random()),
        allowConversationSystemPrompt = true,
        allowConversationPromptInjection = true,
        workspaceId = Uuid.random(),
    )

    private fun richConversation(assistant: Assistant) = Conversation(
        assistantId = assistant.id,
        messageNodes = emptyList(),
        customSystemPrompt = "Session prompt",
        goal = "Ship round A",
        workspaceCwd = "/workspace/subdir",
        memoryDisabled = true,
        modeInjectionIds = setOf(Uuid.random()),
        lorebookIds = setOf(Uuid.random()),
        permissionMode = SessionPermissionMode.FULL,
        sessionOverrides = SessionOverrides(
            enableWebSearch = true,
            reasoningLevel = app.androidrik.ai.core.ReasoningLevel.HIGH,
            reasoningPresetId = null,
            reasoningPresetCleared = true,
            localTools = listOf(LocalToolOption.JavascriptEngine),
            mcpServers = setOf(Uuid.random()),
            enabledSkills = setOf("skill-b"),
        ),
    )
}
