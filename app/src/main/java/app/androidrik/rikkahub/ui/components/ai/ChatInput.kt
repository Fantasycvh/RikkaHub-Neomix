package app.androidrik.rikkahub.ui.components.ai

import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import coil3.compose.AsyncImage
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppTextField as TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.dokar.sonner.ToastType
import dev.chrisbanes.haze.HazeState
import app.androidrik.rikkahub.ui.components.haze.chatInputBackgroundEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.hasBuiltInSearch
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.ai.core.reasoningPresets
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.util.reasoningOverrideKeys
import app.androidrik.rikkahub.utils.CONTEXT_USAGE_WARNING_RATIO
import app.androidrik.rikkahub.utils.formatContextLength
import app.androidrik.ai.provider.ModelType
import app.androidrik.asr.ASRStatus
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.FullScreen
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.openai.SubscriptionProviderLock
import app.androidrik.rikkahub.data.ai.openai.allowsSendingWith
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.datastore.getCurrentChatModel
import app.androidrik.rikkahub.data.datastore.getQuickMessagesOfAssistant
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.QuickMessage
import app.androidrik.rikkahub.ui.components.ai.completion.ChatCompletionProvider
import app.androidrik.rikkahub.ui.components.ai.completion.SlashCommandCall
import app.androidrik.rikkahub.ui.components.message.MessageQuoteCard
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionManager
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionRecordAudio
import app.androidrik.rikkahub.ui.components.ui.permission.rememberPermissionState
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.ui.context.LocalASRState
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.chatInputFloatingPill
import app.androidrik.rikkahub.ui.hooks.ChatInputState
import app.androidrik.rikkahub.service.MessageQueueState
import app.androidrik.rikkahub.ui.pages.chat.VoicePhase
import app.androidrik.rikkahub.ui.pages.chat.VoiceSessionState
import app.androidrik.rikkahub.service.QueuedMessage
import kotlin.uuid.Uuid
import app.androidrik.rikkahub.utils.SoundEffectPlayer
import org.koin.compose.koinInject
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChatInput(
    state: ChatInputState,
    loading: Boolean,
    settings: Settings,
    hazeState: HazeState,
    enableSearch: Boolean,
    onToggleSearch: (Boolean) -> Unit,
    /**
     * 本对话是否「不使用记忆」（隐身模式）。用于会话内记忆入口的状态显示
     * （见 `MemoryButton` 与 docs/design/design-memory-injection-tiering.md §8.3）。
     */
    memoryDisabled: Boolean = false,
    onToggleMemoryDisabled: (Boolean) -> Unit = {},
    /** 会话级「固化记忆」：本对话采纳当前锚点集合 */
    onFreezeMemory: () -> Unit = {},
    modifier: Modifier = Modifier,
    completionProviders: List<ChatCompletionProvider> = emptyList(),
    onExecuteSlashCommand: (SlashCommandCall) -> Unit = {},
    onUpdateChatModel: (Model) -> Unit,
    onUpdateAssistant: (Assistant) -> Unit,
    onUpdateSearchService: (Int) -> Unit,
    onMoreClick: () -> Unit,
    /** 打开会话配置盒（sheet 由 ChatPage 渲染：盒要一堆页面级依赖，放这里会把参数表撑爆） */
    onOpenConfigSheet: () -> Unit = {},
    groupChat: Boolean = false,
    onCancelClick: () -> Unit,
    onSendClick: () -> Unit,
    onLongSendClick: () -> Unit,
    /**
     * **插队发送**：打断当前生成轮次，立刻发这条（用户 2026-10-13 拍板的语义）。
     *
     * 只在与 [onSendClick] 语义分岔时才显示入口——即「生成中 + 输入框非空」：
     * 此时点普通发送是**排队等**，点这里是**让当前轮次让路**。不显示确认弹窗（用户明确），
     * 半截回复会作为可编辑候选留在会话里，不是真丢。
     *
     * [hasPendingInteraction]：AI 反问/工具审批待答（此时生成已结束、loading=false），
     * 入口同样显示、语义变为「跳过提问并发送」（design-ask-user-interrupt §3.2）。
     */
    onInterruptSendClick: () -> Unit = {},
    onRetainTasksSendClick: () -> Unit = {},
    showSteerSend: Boolean = false,
    onSteerSendClick: () -> Unit = {},
    hasPendingInteraction: Boolean = false,
    messageQueue: MessageQueueState = MessageQueueState(),
    onRemoveQueuedMessage: (Uuid) -> Unit = {},
    onBeginEditQueuedMessage: (Uuid) -> QueuedMessage? = { null },
    onFinishEditQueuedMessage: (Uuid, List<UIMessagePart>?) -> Unit = { _, _ -> },
    /** 把某条待发消息置顶（下一条就发它）；只改顺序，不打断当前轮次。 */
    onMoveQueuedMessageToFront: (Uuid) -> Unit = {},
    onToggleQueuedMessageSteer: (Uuid, Boolean) -> Unit = { _, _ -> },
    onResumeMessageQueue: () -> Unit = {},
    onStartVoiceMode: (() -> Unit)? = null,
    voiceState: VoiceSessionState = VoiceSessionState(),
    onStopVoiceMode: () -> Unit = {},
    contextUsage: ContextUsage? = null,
    onShowContextSheet: () -> Unit = {},
    /** 会话配置盒（薄版交互 #7）里的「立即压缩」：转发给页面级压缩参数对话框 */
    onShowCompressDialog: () -> Unit = {},
    pendingQuote: UIMessageAnnotation.QuotedMessage? = null,
    onCancelQuote: () -> Unit = {},
    /**
     * 编辑「保留后续」开关（树形分支 P1 §四.4）：仅编辑**有下游**的消息时显示
     * （[showEditKeepFollowing]）。开 = 候选追加（下游共享，默认）；关 = 纯分支（下游归旧版本）。
     */
    editKeepFollowing: Boolean = true,
    onEditKeepFollowingChange: (Boolean) -> Unit = {},
    showEditKeepFollowing: Boolean = false,
    /** Non-null for a frozen conversation; null retains the global model setting behavior. */
    onUpdateBuiltInSearch: ((Boolean) -> Unit)? = null,
    /**
     * 订阅对话的提供商锁定（非空 = 本对话已使用 ChatGPT 订阅模型）。
     *
     * Codex 后端的推理是它自家专属的加密块，换 provider 后既解不开也回传不了，
     * 因此锁定期间模型选择器只列出该提供商的模型，选中别家模型会被拦下并提示。
     */
    modelProviderLock: SubscriptionProviderLock? = null,
) {
    val toaster = LocalToaster.current
    val assistant = settings.getCurrentAssistant()
    // 订阅对话锁定：选择器只列同一提供商的模型；选中别家模型的兜底提示文案先取好
    // （stringResource 不能在 onSelect 回调里调用）
    val lockNotice = if (modelProviderLock != null) {
        stringResource(R.string.chat_input_subscription_provider_locked)
    } else {
        null
    }
    val lockSendBlockedNotice = if (modelProviderLock != null) {
        stringResource(R.string.chat_input_subscription_provider_send_blocked)
    } else {
        null
    }
    val modelPickerProviders = remember(settings.providers, modelProviderLock) {
        modelProviderLock?.filterProviders(settings.providers) ?: settings.providers
    }
    val chromeStyle = LocalComponentStyle.current.chrome
    // 开启背景效果时容器透明，铺底/着色由效果负责（BLUR/GLASS 两条路线都如此）
    val hazeTintColor = when (chromeStyle) {
        ChromeStyle.MINIMAL, ChromeStyle.ENGINEERING -> MaterialTheme.colorScheme.surface
        ChromeStyle.IOS -> MaterialTheme.colorScheme.surfaceContainerLowest
        ChromeStyle.HYPER_OS -> MaterialTheme.colorScheme.surfaceContainerHigh
        ChromeStyle.CLASSIC, ChromeStyle.EXPRESSIVE -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    // 键盘弹出时让底部两角变直角，贴合 IME（经典形态）；
    // 浮动 pill 形态（方向 B）保持胶囊 + 键盘上方浮动间距，不再贴底
    val pill = LocalAppSkin.current.skin.chatInputFloatingPill(settings.displaySetting)
    // 会话配置盒模式（design-chat-config-consolidation.md）：关 = 盒与盒入口都不呈现，
    // 搜索/思考/记忆保持原位（经典装配）；开 = 入口进常驻组（盒里的配置不能靠淡出藏起来）。
    // 群聊不提供盒（配置走 GroupChatControls），故入口另带 groupChatContext == null 判定。
    val configBox = settings.displaySetting.chatInputConfigBox
    val imeVisible = WindowInsets.isImeVisible
    // 低频图标组淡入淡出开关（仅浮动 pill 形态生效）：非输入态淡出隐藏而非折叠布局
    val iconFade = pill && settings.displaySetting.chatInputIconFade
    val iconFadeHidden = iconFade && !imeVisible
    val motion = LocalMotionTokens.current
    val iconFadeAlpha by animateFloatAsState(
        targetValue = if (iconFadeHidden) 0f else 1f,
        animationSpec = tween(durationMillis = motion.quickMs),
        label = "chat_input_icon_fade",
    )
    val containerShape = when {
        pill -> RoundedCornerShape(28.dp)
        imeVisible -> MaterialTheme.shapes.largeIncreased.copy(
            bottomStart = CornerSize(0.dp),
            bottomEnd = CornerSize(0.dp),
        )
        else -> MaterialTheme.shapes.largeIncreased
    }

    /**
     * 订阅对话锁定的发送兜底：助手模型可能在别处（如助手设置页）被改成别家 provider，
     * 此时这条对话已含订阅模型生成的加密内容，不能再发给别家——拦住并提示切回。
     */
    fun providerLockAllowsSend(): Boolean {
        if (modelProviderLock == null) return true
        val allowed = modelProviderLock.allowsSendingWith(
            model = settings.getCurrentChatModel(),
            providers = settings.providers,
        )
        if (allowed) return true
        toaster.show(
            message = lockSendBlockedNotice.orEmpty(),
            duration = 3.seconds,
            type = ToastType.Error,
        )
        return false
    }

    fun sendMessage() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        if (loading && !state.canSend()) {
            onCancelClick()
            return
        }
        if (!providerLockAllowsSend()) return
        onSendClick()
    }

    fun sendMessageWithoutAnswer() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        if (loading && !state.canSend()) onCancelClick() else onLongSendClick()
    }

    val asr = LocalASRState.current
    val asrState by asr.state.collectAsState()
    val hapticFeedback = LocalHapticFeedback.current
    val soundEffectPlayer: SoundEffectPlayer = koinInject()
    LaunchedEffect(Unit) {
        soundEffectPlayer.preload(R.raw.asr_start, R.raw.asr_stop)
    }
    val asrPermission = rememberPermissionState(PermissionRecordAudio)
    PermissionManager(permissionState = asrPermission)
    var asrBaseText by remember { mutableStateOf("") }
    LaunchedEffect(asrState.status) {
        when (asrState.status) {
            ASRStatus.Listening -> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                soundEffectPlayer.play(R.raw.asr_start)
            }

            ASRStatus.Stopping -> {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureEnd)
                soundEffectPlayer.play(R.raw.asr_stop)
            }

            else -> {}
        }
    }
    LaunchedEffect(asrState.errorMessage) {
        asrState.errorMessage?.takeIf { it.isNotBlank() }?.let { message ->
            toaster.show(message = message, type = ToastType.Error)
        }
    }

    // 低频动作（模型/搜索/思考强度）与常驻动作（上下文占用/记忆）分开成组：
    // pill 形态下低频组仅在输入中（键盘弹出）淡入呈现，非输入态收起，常驻组恒显；
    // 经典形态两组全部恒显。stringResource 不能在非组合回调里调用，文案先取好
    val enableSearchMsg = stringResource(R.string.web_search_enabled)
    val disableSearchMsg = stringResource(R.string.web_search_disabled)
    val memoryOffMsg = stringResource(R.string.chat_memory_disabled_toast_on)
    val memoryOnMsg = stringResource(R.string.chat_memory_disabled_toast_off)
    // 槽位可见性收敛到纯函数（ChatInputSlotPolicy）：开关两态由一张表决定，单测覆盖矩阵。
    // menuChatModel 提到 buildList 外，模型能力判定与槽位策略共用同一份快照。
    val menuChatModel = settings.getCurrentChatModel()
    val slots = resolveChatInputSlots(
        configBox = configBox,
        groupChat = groupChat,
        reasoningSupported = menuChatModel?.abilities?.contains(ModelAbility.REASONING) == true,
        hasMemory = assistant.enableMemory,
        hasContextUsage = contextUsage != null,
    )
    // 开盒时搜索/思考/记忆都收进盒里，输入栏不再有它们的「已改」痕迹；用活跃状态胶囊（或小圆点）把
    // 「这条会话的配置被改过」透出来。
    val builtInSearchEnabled = menuChatModel?.let {
        it.hasBuiltInSearch(it.findProvider(settings.providers))
    } == true
    val showConfigDot = slots.boxEntry && hasConfigOverrides(
        enableWebSearch = enableSearch || builtInSearchEnabled,
        reasoningLevel = assistant.reasoningLevel,
        reasoningPresetId = assistant.reasoningPresetId,
        memoryDisabled = memoryDisabled,
    )
    val context = LocalContext.current
    val searchPillLabel = stringResource(R.string.chat_config_pill_search)
    val incognitoMemoryLabel = stringResource(R.string.chat_config_pill_memory_off)
    val reasoningPresetsForModel = menuChatModel?.let {
        reasoningPresets(it, it.findProvider(settings.providers))
    }.orEmpty()
    val selectedPresetName = assistant.reasoningPresetId?.let { id ->
        reasoningPresetsForModel.firstOrNull { it.id == id }?.name
    }
    val reasoningLevelLabel = assistant.reasoningLevel.label()
    val enabledMcpCount = settings.mcpServers.count {
        it.commonOptions.enable && assistant.mcpServers.contains(it.id)
    }
    val configSummary = resolveChatConfigSummaryTokens(
        enableWebSearch = enableSearch,
        builtInSearchEnabled = builtInSearchEnabled,
        reasoningSupported = menuChatModel?.abilities?.contains(ModelAbility.REASONING) == true,
        reasoningLevel = assistant.reasoningLevel,
        reasoningPresetName = selectedPresetName,
        reasoningLevelLabel = reasoningLevelLabel,
        memoryDisabled = memoryDisabled,
        hasMemory = assistant.enableMemory,
        enabledMcpCount = enabledMcpCount,
        searchLabel = searchPillLabel,
        incognitoMemoryLabel = incognitoMemoryLabel,
        mcpLabel = { count -> context.getString(R.string.chat_config_pill_mcp, count) },
    )
    val inputFadeItems: List<@Composable () -> Unit> = buildList {
        if (slots.model) add { ModelSelector(
            modelId = assistant.chatModelId ?: settings.chatModelId,
            providers = modelPickerProviders,
            notice = lockNotice,
            onSelect = { model ->
                if (modelProviderLock != null && !modelProviderLock.allows(model, settings.providers)) {
                    lockNotice?.let { toaster.show(message = it, duration = 3.seconds) }
                } else {
                    onUpdateChatModel(model)
                }
            },
            type = ModelType.CHAT,
            onlyIcon = true,
        ) }
        if (slots.search) add { SearchPickerButton(
            enableSearch = enableSearch,
            settings = settings,
            onToggleSearch = { enabled ->
                onToggleSearch(enabled)
                toaster.show(
                    message = if (enabled) enableSearchMsg else disableSearchMsg,
                    duration = 1.seconds,
                    type = if (enabled) ToastType.Success else ToastType.Normal,
                )
            },
            onUpdateSearchService = onUpdateSearchService,
            model = settings.getCurrentChatModel(),
            onUpdateBuiltInSearch = onUpdateBuiltInSearch,
        ) }
        if (slots.reasoning && menuChatModel != null) {
            add { ReasoningButton(
                reasoningLevel = assistant.reasoningLevel,
                presets = reasoningPresets(menuChatModel, menuChatModel.findProvider(settings.providers)),
                selectedPresetId = assistant.reasoningPresetId,
                onSelectPreset = { preset ->
                    onUpdateAssistant(assistant.copy(
                        reasoningLevel = preset?.level ?: assistant.reasoningLevel,
                        reasoningPresetId = preset?.id,
                    ))
                },
                onUpdateReasoningLevel = { onUpdateAssistant(assistant.copy(reasoningLevel = it, reasoningPresetId = null)) },
                onlyIcon = true,
                overrideKeys = (assistant.customBodies + menuChatModel.customBodies).reasoningOverrideKeys(),
            ) }
        }
        // 会话配置盒入口（薄版交互 #7）已挪到常驻组：合并后配置全在盒里，
        // 留在淡出组会让非输入态无法进入（见 inputAlwaysItems）。
    }
    val inputAlwaysItems: List<@Composable () -> Unit> = buildList {
        // 会话配置盒入口（design-chat-config-consolidation.md）：常规图标控件，不做手势隐藏入口
        // （可发现性优先）。开关关掉时整个入口不呈现——盒不存在，入口也没有去处。
        if (slots.boxEntry) add {
            ChatConfigEntryButton(
                summary = configSummary,
                showConfigDot = showConfigDot,
                onClick = onOpenConfigSheet,
            )
        }
        val usage = contextUsage
        if (slots.contextRing && usage != null) {
            add { ContextUsageRingButton(
                usedTokens = usage.usedTokens,
                windowTokens = usage.windowTokens,
                onClick = onShowContextSheet,
            ) }
        }
        if (slots.memory) {
            add { MemoryButton(
                memoryDisabled = memoryDisabled,
                onToggleMemoryDisabled = { disabled ->
                    onToggleMemoryDisabled(disabled)
                    toaster.show(
                        message = if (disabled) memoryOffMsg else memoryOnMsg,
                        duration = 1.seconds,
                    )
                },
                onFreezeMemory = onFreezeMemory,
            ) }
        }
    }

    Surface(
        color = Color.Transparent,
    ) {
        Box(
            modifier = modifier
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = if (pill) 12.dp else 8.dp)
                .padding(
                    bottom = when {
                        pill && imeVisible -> 12.dp
                        pill -> 8.dp
                        imeVisible -> 0.dp
                        else -> 8.dp
                    }
                )
        ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 输入栏背景图（轻量个性化，design-light-personalization.md 决策 4/5）：
            // 与玻璃/模糊互斥——模糊采样的是页面背景，与输入框内叠图语义冲突；
            // 生效时底色转透明、跳过 blur modifier，图放内容层之下。
            val inputBackgroundImage = settings.displaySetting.chatInputBackgroundImage
            val useInputBackground = inputBackgroundImage.isNotBlank()
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(containerShape)
                    .then(
                        if (useInputBackground) {
                            Modifier
                        } else {
                            Modifier.chatInputBackgroundEffect(
                                hazeState = hazeState,
                                displaySetting = settings.displaySetting,
                                containerColor = hazeTintColor,
                                shape = containerShape,
                            )
                        }
                    ),
                shape = containerShape,
                tonalElevation = 0.dp,
                border = when (chromeStyle) {
                    ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ChromeStyle.MINIMAL -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f))
                    ChromeStyle.IOS -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    ChromeStyle.HYPER_OS -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    ChromeStyle.CLASSIC, ChromeStyle.EXPRESSIVE -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                },
                color = if (settings.displaySetting.enableBlurEffect || useInputBackground) {
                    Color.Transparent
                } else {
                    hazeTintColor
                },
            ) {
                Box {
                    if (useInputBackground) {
                        AsyncImage(
                            model = inputBackgroundImage,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .matchParentSize()
                                .alpha(settings.displaySetting.chatInputBackgroundOpacity.coerceIn(0f, 1f)),
                        )
                    }
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                    if (voiceState.phase != VoicePhase.Off) {
                        VoiceModeRow(
                            state = voiceState,
                            onStop = onStopVoiceMode,
                            onRetry = { onStartVoiceMode?.invoke() },
                        )
                        androidx.compose.material3.HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                    }
                    MessageQueuePanel(
                        state = messageQueue,
                        // 待答（ask_user/审批）时队列被 pending 闸堵着不派发，给出可见提示
                        // （design-ask-user-interrupt §3.3；此前文本模式静默滞留，
                        // 与语音模式的显式报错不对称）
                        waitingForInteraction = hasPendingInteraction,
                        loading = loading,
                        showSteerAction = showSteerSend,
                        onRemove = onRemoveQueuedMessage,
                        onBeginEdit = onBeginEditQueuedMessage,
                        onFinishEdit = onFinishEditQueuedMessage,
                        onResume = onResumeMessageQueue,
                        onMoveToFront = onMoveQueuedMessageToFront,
                        onToggleSteer = onToggleQueuedMessageSteer,
                    )

                    // #1906：待发引用预览（可取消）。放队列面板之后、输入行之前——
                    // 它描述的是「下一条要发的消息」，与输入行同属一个语义块。
                    pendingQuote?.let { quote ->
                        MessageQuoteCard(
                            quote = quote,
                            onCancel = onCancelQuote,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    if (state.pendingSkills.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_pending_skill"),
                        ) {
                            state.pendingSkills.forEach { name ->
                                InputChip(
                                    selected = true,
                                    onClick = { state.removePendingSkill(name) },
                                    label = { Text("/$name", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    trailingIcon = {
                                        Icon(HugeIcons.Cancel01, stringResource(R.string.cancel), Modifier.size(16.dp))
                                    },
                                )
                            }
                        }
                    }

                    if (state.messageContent.isNotEmpty()) {
                        MediaFileInputRow(state = state)
                    }

                    TextInputRow(
                        state = state,
                        completionProviders = completionProviders,
                        onExecuteSlashCommand = { call ->
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            onExecuteSlashCommand(call)
                        },
                        onSendMessage = { sendMessage() },
                        hasPendingInteraction = hasPendingInteraction,
                        imeVisible = imeVisible,
                        showEditKeepFollowing = showEditKeepFollowing,
                        editKeepFollowing = editKeepFollowing,
                        onEditKeepFollowingChange = onEditKeepFollowingChange,
                    )

                    AnimatedVisibility(visible = (loading || hasPendingInteraction) && !state.isEditing() && state.canSend() && !asrState.isRecording) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (loading && showSteerSend) {
                                TextButton(
                                    modifier = Modifier.testTag("chat_steer_send"),
                                    onClick = {
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                        onSteerSendClick()
                                    },
                                ) { Text(stringResource(R.string.chat_steer_send)) }
                            }
                            TextButton(
                                modifier = Modifier.testTag("chat_retain_tasks_send"),
                                onClick = {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    onRetainTasksSendClick()
                                },
                            ) { Text(stringResource(R.string.chat_retain_tasks_and_send)) }
                        }
                    }

                    ChatInputActionRow(
                        inputFadeItems = inputFadeItems,
                        inputAlwaysItems = inputAlwaysItems,
                        iconFadeAlpha = iconFadeAlpha,
                        iconFadeHidden = iconFadeHidden,
                        asrState = asrState,
                        loading = loading,
                        hasPendingInteraction = hasPendingInteraction,
                        canSend = state.canSend(),
                        onMoreClick = onMoreClick,
                        onAsrClick = {
                            when (asrState.status) {
                                ASRStatus.Listening -> asr.stop()
                                ASRStatus.Idle, ASRStatus.Error -> {
                                    if (!asrPermission.allRequiredPermissionsGranted) {
                                        asrPermission.requestPermissions()
                                    } else {
                                        asrBaseText = state.textContent.text.toString()
                                        asr.start { transcript ->
                                            val spacer =
                                                if (asrBaseText.isBlank() || transcript.isBlank()) "" else " "
                                            state.setMessageText(asrBaseText + spacer + transcript)
                                        }
                                    }
                                }

                                ASRStatus.Connecting, ASRStatus.Stopping -> {}
                            }
                        },
                        onInterruptSendClick = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            onInterruptSendClick()
                        },
                        onSendClick = { sendMessage() },
                        onLongSendClick = { sendMessageWithoutAnswer() },
                    )
                }
                    }
            }
        }
        }
    }

}

/**
 * 按窗口高度与键盘态动态推导输入栏最大行数（范围 2..6）：
 * 横屏/小屏/分屏时自动收紧避免顶满视口，大屏竖屏允许最多 6 行编辑长提示词。
 */
internal fun resolveComposerMaxLines(windowHeightDp: Int, imeVisible: Boolean): Int {
    if (windowHeightDp <= 0) return 5
    val budgetDp = if (imeVisible) windowHeightDp * 0.14f else windowHeightDp * 0.18f
    return (budgetDp / 22f).roundToInt().coerceIn(2, 6)
}

@Composable
private fun TextInputRow(
    state: ChatInputState,
    completionProviders: List<ChatCompletionProvider>,
    onExecuteSlashCommand: (SlashCommandCall) -> Unit,
    onSendMessage: () -> Unit,
    hasPendingInteraction: Boolean = false,
    imeVisible: Boolean = false,
    showEditKeepFollowing: Boolean = false,
    editKeepFollowing: Boolean = true,
    onEditKeepFollowingChange: (Boolean) -> Unit = {},
) {
    val settings = LocalSettings.current
    val filesManager: FilesManager = koinInject()
    val assistant = settings.getCurrentAssistant()
    val quickMessages = remember(settings.quickMessages, assistant.quickMessageIds) {
        settings.getQuickMessagesOfAssistant(assistant)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (state.isEditing()) {
            Surface(
                shape = appSkinRoundedShape(16f),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = stringResource(R.string.editing))
                    if (showEditKeepFollowing) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = stringResource(R.string.chat_edit_keep_following),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Switch(
                            checked = editKeepFollowing,
                            onCheckedChange = onEditKeepFollowingChange,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Icon(
                        imageVector = HugeIcons.Cancel01,
                        contentDescription = stringResource(R.string.cancel_edit),
                        modifier = Modifier.clickable { state.clearInput() }
                    )
                }
            }
        }

        var isFocused by remember { mutableStateOf(false) }
        var isFullScreen by remember { mutableStateOf(false) }
        val inlineScrollState = rememberScrollState()
        val fullScreenScrollState = rememberScrollState()
        val inputFocusRequester = remember { FocusRequester() }
        var restoreInputFocus by remember { mutableStateOf(false) }
        var inlineHeightPx by remember { mutableStateOf(0) }
        val density = LocalDensity.current
        val focusManager = LocalFocusManager.current
        val completionPopupState = rememberCompletionPopupState(
            textState = state.textContent,
            providers = completionProviders,
            active = isFocused && !isFullScreen,
        )
        val attachmentToaster = LocalToaster.current
        val receiveContentListener = remember(
            settings.displaySetting.pasteLongTextAsFile, settings.displaySetting.pasteLongTextThreshold
        ) {
            ReceiveContentListener { transferableContent ->
                when {
                    transferableContent.hasMediaType(MediaType.Image) -> {
                        transferableContent.consume { item ->
                            val uri = item.uri
                            if (uri != null) {
                                state.addImages(
                                    filesManager.createChatFilesByContents(
                                        listOf(uri), onRejected = { attachmentToaster.show(it) },
                                    )
                                )
                            }
                            uri != null
                        }
                    }

                    settings.displaySetting.pasteLongTextAsFile && transferableContent.hasMediaType(MediaType.Text) -> {
                        transferableContent.consume { item ->
                            val text = item.text?.toString()
                            if (text != null && text.length > settings.displaySetting.pasteLongTextThreshold) {
                                val document = filesManager.createChatTextFile(text)
                                state.addFiles(listOf(document))
                                true
                            } else {
                                false
                            }
                        }
                    }

                    else -> transferableContent
                }
            }
        }

        completionPopupState.list?.takeIf { it.items.isNotEmpty() }?.let { list ->
            CompletionPopup(
                completionList = list,
                onItemClick = { item ->
                    if (completionPopupState.matchesCurrent(state.textContent)) {
                        state.applyCompletion(
                            replacementRange = list.replacementRange,
                            item = item,
                            onExecuteSlashCommand = onExecuteSlashCommand,
                        )
                    }
                    completionPopupState.dismiss()
                },
            )
        }

        LaunchedEffect(isFullScreen, restoreInputFocus) {
            if (!isFullScreen && restoreInputFocus) {
                inputFocusRequester.requestFocus()
                restoreInputFocus = false
            }
        }
        val configuration = LocalConfiguration.current
        val maxInputLines = remember(configuration.screenHeightDp, imeVisible) {
            resolveComposerMaxLines(configuration.screenHeightDp, imeVisible)
        }
        // Both hosts share TextFieldState, but only one may observe/layout it at a time.
        // Keep each host's scroll state outside this branch so switching does not reset it.
        if (!isFullScreen) TextField(
            state = state.textContent,
            scrollState = inlineScrollState,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_input")
                .focusRequester(inputFocusRequester)
                .onSizeChanged { inlineHeightPx = it.height }
                .contentReceiver(receiveContentListener)
                .onFocusChanged {
                    isFocused = it.isFocused
                },
            shape = MaterialTheme.shapes.largeIncreased,
            placeholder = {
                Text(
                    stringResource(
                        if (hasPendingInteraction && !state.isEditing()) {
                            R.string.chat_input_placeholder_pending_interaction
                        } else {
                            R.string.chat_input_placeholder
                        }
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = maxInputLines),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (settings.displaySetting.sendOnEnter) ImeAction.Send else ImeAction.Default
            ),
            onKeyboardAction = {
                if (settings.displaySetting.sendOnEnter && state.canSend()) {
                    onSendMessage()
                }
            },
            colors = TextFieldDefaults.colors().copy(
                unfocusedIndicatorColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
            ),
            trailingIcon = {
                if (isFocused) {
                    IconButton(
                        modifier = Modifier.testTag("chat_input_expand"),
                        onClick = {
                            focusManager.clearFocus()
                            completionPopupState.dismiss()
                            isFullScreen = true
                        }) {
                        Icon(HugeIcons.FullScreen, null)
                    }
                }
            },
            leadingIcon = if (quickMessages.isNotEmpty()) {
                {
                    QuickMessageButton(quickMessages = quickMessages, state = state)
                }
            } else null,
        ) else Spacer(Modifier.height(with(density) { inlineHeightPx.toDp() }))
        if (isFullScreen) {
            FullScreenEditor(state = state, scrollState = fullScreenScrollState) {
                isFullScreen = false
                restoreInputFocus = true
            }
        }
    }
}
