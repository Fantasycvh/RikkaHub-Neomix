package app.androidrik.rikkahub.ui.pages.chat

import app.androidrik.rikkahub.ui.components.message.PlanBar
import app.androidrik.rikkahub.data.ai.openai.resolveSubscriptionProviderLock
import app.androidrik.rikkahub.data.ai.tools.local.latestTodoPlan
import app.androidrik.rikkahub.ui.components.ai.CompressContextDialog
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import app.androidrik.rikkahub.utils.formatContextLength
import app.androidrik.rikkahub.data.ai.computeContextCapacity
import app.androidrik.rikkahub.utils.CONTEXT_USAGE_WARNING_RATIO
import app.androidrik.rikkahub.data.ai.ComposerCredentialDetector
import app.androidrik.rikkahub.data.ai.ContextCapacity
import app.androidrik.rikkahub.data.ai.compression.CompressionProgress
import app.androidrik.rikkahub.data.ai.compression.CompressionProgressStage
import app.androidrik.rikkahub.service.CompressionEvent
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import app.androidrik.rikkahub.ui.components.drawer.ChatScalingDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.TopAppBar
import androidx.lifecycle.compose.LifecycleStartEffect
import app.androidrik.rikkahub.data.task.TaskVisibility
import app.androidrik.rikkahub.ui.pages.taskcenter.ConversationTasksSheet
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ListTree
import com.composables.icons.lucide.Shrink
import com.composables.icons.lucide.X
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.dokar.sonner.ToastType
import com.dokar.sonner.TextToastAction
import app.androidrik.rikkahub.data.model.canForkFromCheckpoint
import app.androidrik.rikkahub.data.model.followingCount
import app.androidrik.rikkahub.data.model.followingMessages
import app.androidrik.rikkahub.service.ChatService
import dev.chrisbanes.haze.HazeState
import app.androidrik.rikkahub.ui.components.haze.LocalGlassScrollActive
import app.androidrik.rikkahub.ui.components.search.ImageSearchSheet
import app.androidrik.rikkahub.ui.components.ui.LocalChatImageSearch
import app.androidrik.search.findUsableDeepSeekImageSearch
import app.androidrik.rikkahub.ui.components.haze.hazeSourceCompat
import app.androidrik.rikkahub.ui.components.haze.liquidGlassChromeEffect
import app.androidrik.rikkahub.ui.components.haze.rememberRecoverableHazeState
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.androidrik.rikkahub.ui.pages.share.handler.SharedFileInfo
import app.androidrik.rikkahub.ui.pages.share.handler.importSharedAttachments
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.Model
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessageAnnotation
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isEmptyInputMessage
import app.androidrik.ai.ui.toQuotedMessage
import app.androidrik.ai.ui.toQuotedSelection
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.LeftToRightListBullet
import me.rerere.hugeicons.stroke.Menu03
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Share01
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.ChatInputInteractionMode
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.db.dao.AgentRunDAO
import app.androidrik.rikkahub.data.model.SessionPermissionMode
import app.androidrik.rikkahub.data.task.ConversationTaskSnapshot
import app.androidrik.rikkahub.data.task.ConversationTaskTree
import app.androidrik.rikkahub.ui.components.ai.ChatHubRingBindings
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.withRoleplayStage
import app.androidrik.rikkahub.data.model.resolveRoleplayModeEnabled
import app.androidrik.rikkahub.ui.theme.rememberChatAppearance
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.datastore.getCurrentChatModel
import app.androidrik.rikkahub.data.files.FilesManager
import app.androidrik.rikkahub.data.files.SkillManager
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.subtreeIdsOf
import app.androidrik.rikkahub.data.model.workspaceIds
import app.androidrik.rikkahub.data.repository.ConversationRepository
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.service.ChatError
import app.androidrik.rikkahub.service.MessageQueueState
import app.androidrik.rikkahub.ui.pages.chat.VoiceSessionState
import app.androidrik.rikkahub.ui.pages.chat.rememberVoiceModeStarter
import app.androidrik.rikkahub.ui.pages.home.isHomeTwoPane
import app.androidrik.rikkahub.ui.components.ai.ChatInput
import app.androidrik.rikkahub.ui.components.ai.ContextUsage
import app.androidrik.rikkahub.ui.components.ai.FilesPicker
import app.androidrik.rikkahub.ui.components.ai.completion.BuiltinSlashCommand
import app.androidrik.rikkahub.ui.components.ai.completion.ChatCompletionProvider
import app.androidrik.rikkahub.ui.components.ai.completion.GroupMentionCompletionProvider
import app.androidrik.rikkahub.ui.components.ai.completion.SendSlashParseResult
import app.androidrik.rikkahub.ui.components.ai.completion.SkillCompletionProvider
import app.androidrik.rikkahub.ui.components.ai.completion.SlashCommandAvailability
import app.androidrik.rikkahub.ui.components.ai.completion.SlashCommandCall
import app.androidrik.rikkahub.ui.components.ai.completion.SlashCommandCompletionProvider
import app.androidrik.rikkahub.ui.components.ai.completion.WorkspaceCompletionProvider
import app.androidrik.rikkahub.ui.components.ai.completion.parseSendTimeSlashInput
import app.androidrik.rikkahub.ui.components.ai.useCropLauncher
import app.androidrik.rikkahub.utils.DEFAULT_CONTEXT_LENGTH
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.utils.estimateWindowTokens
import app.androidrik.rikkahub.data.ai.compression.groupContextBudget
import app.androidrik.rikkahub.data.ai.compression.groupInputLimit
import app.androidrik.rikkahub.data.model.resolveGroupMember
import app.androidrik.rikkahub.data.datastore.resolveCompressionModel
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionCamera
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionManager
import app.androidrik.rikkahub.ui.components.ui.permission.rememberPermissionState
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.context.Navigator
import app.androidrik.rikkahub.ui.hooks.ChatInputState
import app.androidrik.rikkahub.ui.hooks.EditStateContent
import app.androidrik.rikkahub.ui.hooks.useEditState
import app.androidrik.rikkahub.utils.base64Decode
import app.androidrik.rikkahub.ui.navigation.isAllowedFileType
import androidx.compose.foundation.layout.fillMaxHeight
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.pages.home.NewChatAssistantSheet
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.navigation.navigateToChatPage
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf
import java.io.File
import java.io.IOException
import kotlin.uuid.Uuid

/**
 * 「编辑消息」的**生成中守卫**（与 `onDelete` 同款）：返回 true = 已拒绝并已提示。
 *
 * 为什么必须拦：编辑的落点会改写 `messageNodes`，而生成中每一块流式内容都在往同一个节点上
 * 回写。放行编辑就会出现两份写入互相覆盖——用户的编辑被下一块流冲掉，或者反过来把在途正文
 * 冲掉（`ChatVM.updateConversation` 的旧落点还是「整对象替换」，丢得更彻底）。
 *
 * 抽成顶层纯函数是为了能证伪（`onDelete` 的同类守卫在 Compose 回调里，JVM 单测够不到）。
 */
internal fun rejectMessageEditWhileGenerating(
    loadingJob: Job?,
    onReject: () -> Unit,
): Boolean {
    if (loadingJob == null) return false
    onReject()
    return true
}

/**
 * 手动压缩后台化提示条（design-manual-compress-background §4.3）：常驻输入框上方，
 * 阶段文案三档 + 取消按钮，无进度条。只渲染**当前会话**的进度（调用方按会话 id 过滤），
 * 不参与消息列表滚动；无任务时不渲染。
 */
@Composable
private fun CompressBackgroundBar(
    progress: CompressionProgress?,
    onCancel: () -> Unit,
) {
    val current = progress ?: return
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(
                Lucide.Shrink,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                // 通用前缀 + 三档阶段文案（§6）：解析上下文 → 生成摘要 → 写回检查点
                text = stringResource(R.string.chat_page_compress_background_running) +
                    " · " + compressBackgroundStageText(current),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onCancel) {
                Icon(
                    Lucide.X,
                    contentDescription = stringResource(R.string.chat_page_compress_background_cancel),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** [CompressionProgressStage] → 三档文案映射（§4.3）：校验/兜底并入末档「写回检查点」 */
@Composable
private fun compressBackgroundStageText(progress: CompressionProgress): String = when (progress.stage) {
    CompressionProgressStage.PREPARING -> stringResource(R.string.chat_page_compress_stage_parsing)
    CompressionProgressStage.CHUNK, CompressionProgressStage.REFINING, CompressionProgressStage.SINGLE_PASS ->
        stringResource(R.string.chat_page_compress_stage_summarizing)
    CompressionProgressStage.VALIDATING, CompressionProgressStage.FALLBACK ->
        stringResource(R.string.chat_page_compress_stage_writing)
}

@Composable
fun ChatPage(
    id: Uuid,
    text: String?,
    files: List<Uri>,
    nodeId: Uuid? = null,
    assistantId: Uuid? = null,
) {
    LifecycleStartEffect(id) {
        val lease = TaskVisibility.acquire("conversation:$id")
        onStopOrDispose { lease.close() }
    }
    val vm: ChatVM = koinViewModel(
        parameters = {
            parametersOf(id.toString(), assistantId?.toString())
        }
    )
    val filesManager: FilesManager = koinInject()
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()

    val setting by vm.settings.collectAsStateWithLifecycle()
    val conversation by vm.conversation.collectAsStateWithLifecycle()
    val loadingJob by vm.conversationJob.collectAsStateWithLifecycle()
    val messageQueueState by vm.messageQueue.collectAsStateWithLifecycle()
    val processingStatus by vm.processingStatus.collectAsStateWithLifecycle()
    val currentChatModel by vm.currentChatModel.collectAsStateWithLifecycle()
    val enableWebSearch by vm.enableWebSearch.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    val voiceState by vm.voiceSession.state.collectAsStateWithLifecycle()
    val startVoiceMode = rememberVoiceModeStarter(vm, setting)

    // 手动压缩后台化（design-manual-compress-background §4.2）：事件（完成 toast / fork 结果 /
    // 失败兜底）在本页一次性消费；阶段进度在 ChatPageContent 内收集渲染提示条
    val compressFailureToaster = LocalToaster.current
    val compressFailureResources = LocalResources.current
    LaunchedEffect(vm) {
        vm.compressionEvents.collect { event ->
            when (event) {
                is CompressionEvent.SavedTokens -> compressFailureToaster.show(
                    message = compressFailureResources.getString(
                        R.string.chat_page_compress_background_done,
                        event.savings.savedTokens,
                        event.savings.beforeTokens,
                        event.savings.afterTokens,
                    ),
                    type = ToastType.Success,
                )

                is CompressionEvent.ForkReady ->
                    if (event.fromId != id || !navController.replaceCurrentChat(
                            id.toString(), Screen.Chat(id = event.forkId.toString()),
                        )
                    ) {
                        // 已离开源会话：仅提示，新会话在会话列表可见
                        compressFailureToaster.show(
                            compressFailureResources.getString(R.string.chat_page_compress_background_fork_ready),
                            type = ToastType.Success,
                        )
                    }

                is CompressionEvent.ForkFailed -> compressFailureToaster.show(
                    compressFailureResources.getString(R.string.chat_page_compress_new_window_failed),
                    type = ToastType.Error,
                )

                is CompressionEvent.Failed ->
                    // 源会话页上错误卡已可见，不重复 toast；离开场景用 toast 兜底
                    if (event.conversationId != id) {
                        compressFailureToaster.show(
                            compressFailureResources.getString(R.string.chat_page_compress_background_failed),
                            type = ToastType.Error,
                        )
                    }
            }
        }
    }

    // 上下文占用**只算一份**：标题旁读数、输入栏指示器、容量面板共用同一个来源（2026-10-02 决定）。
    // **计算必须离开主线程**（ANR 实测 2026-10-02，trace：main 线程 97s CPU 全在
    // ByteLevelBpe）：真 tokenizer 全窗分词 + 流式期间每个 chunk 都触发重组，在组合期
    // 同步算会被打满。这里 300ms 节流 + Default 线程计算 + latest-wins（慢计算被新
    // 实例取代即取消）；首帧 0/上限，首个计算 ≤300ms 后到达。
    val contextWindowTokens = currentChatModel?.effectiveContextLength(setting) ?: DEFAULT_CONTEXT_LENGTH
    val contextUsage by produceState(
        initialValue = ContextUsage(
            usedTokens = 0,
            windowTokens = contextWindowTokens,
        ),
        currentChatModel,
        contextWindowTokens,
        setting,
    ) {
        var lastComputedAt = 0L
        var job: Job? = null
        var trailingJob: Job? = null
        var latestConvo: Conversation? = null
        fun compute(convo: Conversation) {
            job?.cancel()
            job = launch(Dispatchers.Default) {
                val usedTokens = if (convo.groupChat == null) convo.estimateWindowTokens(currentChatModel) else
                    runCatching { convo.groupContextBudget(setting, convo.resolveGroupMember(setting)).inputTokens }.getOrDefault(0)
                value = ContextUsage(
                    usedTokens = usedTokens,
                    windowTokens = contextWindowTokens,
                )
            }
        }
        snapshotFlow { conversation }.collect { convo ->
            latestConvo = convo
            val now = System.currentTimeMillis()
            val since = now - lastComputedAt
            if (since >= 300) {
                trailingJob?.cancel()
                lastComputedAt = now
                compute(convo)
            } else if (trailingJob?.isActive != true) {
                // 尾沿补偿：节流窗口内的更新不丢弃（旧实现直接 return，
                // 流式收尾前最后一批 chunk 落在窗口内时读数永远停在旧值）
                trailingJob = launch {
                    delay(300 - since)
                    lastComputedAt = System.currentTimeMillis()
                    latestConvo?.let { compute(it) }
                }
            }
        }
    }

    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    val imMode = navController.isImMode
    val isTwoPaneChat = imMode && isHomeTwoPane() && navController.isChatDirectlyOverHome
    val softwareKeyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(imMode) {
        if (imMode && drawerOpen) {
            drawerOpen = false
        }
    }

    // Handle back press when drawer is open (small screen only)
    val windowAdaptiveInfo = currentWindowDpSize()
    val isBigScreen =
        windowAdaptiveInfo.width > windowAdaptiveInfo.height && windowAdaptiveInfo.width >= 1100.dp

    // Hide keyboard when drawer opens
    LaunchedEffect(drawerOpen) {
        if (drawerOpen) {
            softwareKeyboardController?.hide()
        }
    }

    // Reset drawer state when entering big screen mode
    LaunchedEffect(isBigScreen) {
        if (isBigScreen && drawerOpen) {
            drawerOpen = false
        }
    }

    val inputState = vm.inputState

    // 单向草稿写出（TextField Host Rules 第 4 条）：绝不向活跃 inputState 回灌；
    // 去抖持久化在 ChatDraftStore 内走 AppScope，离页 dispose 时立即补写最后未提交内容。
    LaunchedEffect(vm, inputState) {
        snapshotFlow { inputState.toDraft() }
            .collect { draft -> vm.onInputDraftChanged(draft) }
    }
    DisposableEffect(vm, inputState) {
        onDispose { vm.flushInputDraftNow() }
    }

    val shareContext = LocalContext.current
    val shareToaster = LocalToaster.current

    var sharedImportJob by remember { mutableStateOf<Job?>(null) }
    if (sharedImportJob != null) {
        AlertDialog(
            onDismissRequest = { sharedImportJob?.cancel() },
            text = { Text("Importing attachments…") },
            confirmButton = {
                TextButton(onClick = { sharedImportJob?.cancel() }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // 初始化输入状态（处理传入的 files 和 text 参数；先等待草稿恢复完成，保证顺序恒定不覆盖旧草稿）
    LaunchedEffect(files, text) {
        val needsShareInit = (vm.initializedShareText != text && !text.isNullOrEmpty()) ||
            (files.isNotEmpty() && vm.initializedShareFiles != files)
        if (needsShareInit) {
            vm.awaitDraftRestored()
        }
        val decodedShareText = text?.base64Decode()?.takeIf { it.isNotEmpty() }
        val hasNewShareText = vm.initializedShareText != text && decodedShareText != null
        val hasNewShareFiles = files.isNotEmpty() && vm.initializedShareFiles != files
        if ((hasNewShareText || hasNewShareFiles) && inputState.isEditing()) {
            // 先恢复原草稿，再按普通输入的规则追加分享内容。
            inputState.exitEditingMode()
        }
        if (vm.initializedShareText != text) {
            decodedShareText?.let { sharedText ->
                if (inputState.textContent.text.isBlank()) {
                    inputState.setMessageText(sharedText)
                } else {
                    inputState.appendText(sharedText)
                }
            }
            vm.initializedShareText = text
        }
        if (hasNewShareFiles) {
            sharedImportJob = currentCoroutineContext().job
            try {
                val imported = withContext(Dispatchers.IO) {
                    importSharedAttachments(
                        sources = files.map { it.toString() },
                        describe = { source ->
                            val uri = source.toUri()
                            val name = filesManager.getFileNameFromUri(uri) ?: "file"
                            SharedFileInfo(
                                name = name,
                                mime = filesManager.getFileMimeType(uri)
                                    ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                                    ?: "application/octet-stream",
                            )
                        },
                        copy = { source ->
                            val saved = filesManager.saveManagedFromUri(
                                app.androidrik.rikkahub.data.files.FileFolders.UPLOAD, source.toUri(),
                            )
                            filesManager.getFile(saved).toUri().toString()
                        },
                        isText = { source -> filesManager.isTextContent(source.toUri()) },
                    )
                }
                inputState.messageContent = inputState.messageContent + imported.parts
                vm.initializedShareFiles = files
                imported.failures.forEach { failure ->
                    shareToaster.show(
                        shareContext.getString(
                            if (failure.unsupported) R.string.chat_input_unsupported_file_type else R.string.chat_input_file_read_failed,
                            failure.name,
                        ),
                        type = ToastType.Error,
                    )
                }
            } finally {
                sharedImportJob = null
            }
        }
    }

    val chatListState = rememberLazyListState()
    val chatListScrollController = rememberSaveable(conversation.id, saver = ChatListScrollController.Saver) { ChatListScrollController() }
    LaunchedEffect(nodeId, conversation.messageNodes.size) {
        if (!vm.chatListInitialized && conversation.messageNodes.isNotEmpty()) {
            if (nodeId != null) {
                // 稀疏会话的目标可能在窗口外（搜索/引用直达）：先按 id 补齐，滚动请求挂起后消费。
                if (conversation.isSparse && conversation.messageNodes.none { it.id == nodeId }) {
                    vm.ensureNodeLoaded(nodeId)
                }
                chatListScrollController.scrollToMessage(nodeId)
            } else if (chatListScrollController.readAnchor == null) {
                chatListScrollController.scrollToBottom()
            }
            vm.chatListInitialized = true
        }
    }

    // 抽屉玻璃的采样 state（方向 C）：抽屉只采背景（垫底层），源注册在 ChatPageContent 的背景上
    val drawerGlassState = rememberRecoverableHazeState(userEnabled = setting.displaySetting.enablePageGlassTheme)
    when {
        imMode -> {
            ChatPageContent(
                inputState = inputState,
                loadingJob = loadingJob,
                processingStatus = processingStatus,
                setting = setting,
                drawerGlassState = drawerGlassState,
                conversation = conversation,
                contextUsage = contextUsage,
                drawerOpen = false,
                onOpenDrawer = {},
                navController = navController,
                vm = vm,
                chatListState = chatListState,
                chatListScrollController = chatListScrollController,
                enableWebSearch = enableWebSearch,
                currentChatModel = currentChatModel,
                messageQueueState = messageQueueState,
                voiceState = voiceState,
                startVoiceMode = startVoiceMode,
                bigScreen = false,
                imMode = true,
                isTwoPaneChat = isTwoPaneChat,
                errors = errors,
                onDismissError = { vm.dismissError(it) },
                onClearAllErrors = { vm.clearAllErrors() },
            )
        }

        isBigScreen -> {
            PermanentNavigationDrawer(
                drawerContent = {
                    ChatDrawerContent(
                        navController = navController,
                        current = conversation,
                        vm = vm,
                        settings = setting,
                        glassState = drawerGlassState
                    )
                }
            ) {
                ChatPageContent(
                    inputState = inputState,
                    loadingJob = loadingJob,
                    processingStatus = processingStatus,
                    setting = setting,
                    drawerGlassState = drawerGlassState,
                    conversation = conversation,
                    contextUsage = contextUsage,
                    drawerOpen = false,
                    onOpenDrawer = {},
                    navController = navController,
                    vm = vm,
                    chatListState = chatListState,
                    chatListScrollController = chatListScrollController,
                    enableWebSearch = enableWebSearch,
                    currentChatModel = currentChatModel,
                    messageQueueState = messageQueueState,
                    voiceState = voiceState,
                    startVoiceMode = startVoiceMode,
                    bigScreen = true,
                    errors = errors,
                    onDismissError = { vm.dismissError(it) },
                    onClearAllErrors = { vm.clearAllErrors() },
                )
            }
        }

        else -> {
            ChatScalingDrawer(
                open = drawerOpen,
                onOpenChange = { drawerOpen = it },
                drawerContent = {
                    ChatDrawerContent(
                        navController = navController,
                        current = conversation,
                        vm = vm,
                        settings = setting,
                        glassState = drawerGlassState,
                        drawerModifier = Modifier.fillMaxWidth(),
                        drawerVisible = drawerOpen,
                    )
                },
                content = {
                    ChatPageContent(
                        inputState = inputState,
                        loadingJob = loadingJob,
                        processingStatus = processingStatus,
                        setting = setting,
                        drawerGlassState = drawerGlassState,
                        conversation = conversation,
                        contextUsage = contextUsage,
                        drawerOpen = drawerOpen,
                        onOpenDrawer = { drawerOpen = true },
                        navController = navController,
                        vm = vm,
                        chatListState = chatListState,
                        chatListScrollController = chatListScrollController,
                        enableWebSearch = enableWebSearch,
                        currentChatModel = currentChatModel,
                        messageQueueState = messageQueueState,
                        voiceState = voiceState,
                        startVoiceMode = startVoiceMode,
                        bigScreen = false,
                        errors = errors,
                        onDismissError = { vm.dismissError(it) },
                        onClearAllErrors = { vm.clearAllErrors() },
                    )
                }
            )
        }
    }
}

@Composable
private fun ChatPageContent(
    inputState: ChatInputState,
    loadingJob: Job?,
    processingStatus: String? = null,
    setting: Settings,
    bigScreen: Boolean,
    imMode: Boolean = false,
    isTwoPaneChat: Boolean = false,
    drawerGlassState: HazeState,
    conversation: Conversation,
    contextUsage: ContextUsage,
    drawerOpen: Boolean,
    onOpenDrawer: () -> Unit,
    navController: Navigator,
    vm: ChatVM,
    chatListState: LazyListState,
    chatListScrollController: ChatListScrollController,
    enableWebSearch: Boolean,
    currentChatModel: Model?,
    messageQueueState: MessageQueueState,
    voiceState: VoiceSessionState,
    startVoiceMode: () -> Unit,
    errors: List<ChatError>,
    onDismissError: (Uuid) -> Unit,
    onClearAllErrors: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val workspaceRepository: WorkspaceRepository = koinInject()
    val agentRunDao: AgentRunDAO = koinInject()
    val chatService: ChatService = koinInject()
    val conversationRepo: ConversationRepository = koinInject()
    val skillManager: SkillManager = koinInject()
    val mediaFilesManager: FilesManager = koinInject()
    // 树面板的轻量树信息（稀疏会话）；全量会话为空列表，面板按内存节点渲染
    val treeNodes by vm.treeNodes.collectAsStateWithLifecycle()
    val switchingBranch by vm.switchingBranch.collectAsStateWithLifecycle()
    // 手动压缩阶段进度（design-manual-compress-background §4.2）：按当前会话 id 过滤渲染提示条
    val compressionStates by vm.compressionStates.collectAsStateWithLifecycle()
    // 树面板点选后保持打开、显示切换进度，切换完成再收起并定位
    var pendingTreeSwitchNodeId by remember { mutableStateOf<Uuid?>(null) }

    /**
     * 执行重生成。scope B = **非破坏分支**（树形分支 P1）：旧时间线保留、新回复开新子树，
     * 数据零丢失 ⇒ 无需撤销（撤销机制已随 P1 移除，见设计稿 §四.3）。
     */
    fun doRegenerate(message: UIMessage, regenerateScope: ChatService.RegenerateScope) {
        vm.regenerateAtMessage(message, regenerateScope)
        // 重新生成也要贴底跟随（与发送路径同语义）：贴底闩锁只在「拖动到底」或
        // 「Bottom 滚动请求」时置 true——用户拖动过（比如滚上来点重新生成按钮）闩锁
        // 就被清了，此前 regen 没有任何滚动请求 ⇒ 生成中内容增长视口永远停在原地。
        // scrollToBottomAfter 带 waitForChange：等最后一个消息 id 变化（新候选节点出现）
        // 才跳，不会跳到尚在显示的旧内容上。
        chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
    }
    var previewMode by rememberSaveable { mutableStateOf(false) }
    val hazeState = rememberRecoverableHazeState()
    val glassHazeState = rememberRecoverableHazeState()
    val assistant = conversation.effectiveAssistant(setting)
    val validMcpIds = remember(setting.mcpServers) { setting.mcpServers.mapTo(linkedSetOf()) { it.id } }
    val effectiveSessionConfig = remember(assistant, conversation, validMcpIds) {
        app.androidrik.rikkahub.data.model.resolveEffectiveSessionConfig(
            assistant = assistant,
            conversation = conversation,
            validMcpServerIds = validMcpIds,
        )
    }
    val effectiveAssistant = effectiveSessionConfig.effectiveAssistant
    val effectiveEnableWebSearch = if (conversation.groupChat == null) {
        effectiveAssistant.enableWebSearch
    } else {
        enableWebSearch
    }
    /**
     * 订阅对话的提供商锁定：Codex 后端只认它自家生成的加密推理，换到其它 provider 后
     * 这些块既解不开也回传不了，所以这类对话里不允许切换提供商（同提供商换模型照旧）。
     *
     * 只看**对话历史**：模型选择是助手级的，按"当前选中的模型"判定会把该助手所有历史对话
     * 一起锁死（连切回去的路都没有）。
     */
    val subscriptionProviderLock = remember(setting.providers, conversation) {
        resolveSubscriptionProviderLock(
            providers = setting.providers,
            historyModelIds = conversation.currentMessages.filter { conversation.groupChat == null || it.groupSpeakerId == assistant.id }.mapNotNull { it.modelId },
        )
    }
    // UI-only projection: never persist this whole settings object back to the global store.
    val effectiveSettings = remember(setting, effectiveAssistant, currentChatModel) {
        setting.copy(
            assistantId = effectiveAssistant.id,
            assistants = setting.assistants.map { if (it.id == effectiveAssistant.id) effectiveAssistant else it },
            providers = setting.providers.map { provider ->
                currentChatModel?.let { provider.editModel(it) } ?: provider
            },
        )
    }
    // 沉浸舞台投影：仅作用于本聊天页的 UI 设置副本，绝不写回全局 SettingsStore。
    val roleplayStageEnabled = remember(setting.displaySetting.roleplayModeEnabled, effectiveAssistant.roleplayMode) {
        resolveRoleplayModeEnabled(setting.displaySetting.roleplayModeEnabled, effectiveAssistant.roleplayMode)
    }
    val chatStageSettings = if (roleplayStageEnabled) {
        // 以生效中的皮肤/预设为底，保留字体、颜色、排列和气泡形状。
        val appearance = rememberChatAppearance(setting.displaySetting)
        remember(effectiveSettings, appearance) {
            effectiveSettings.copy(
                displaySetting = setting.displaySetting.withRoleplayStage(true, appearance),
            )
        }
    } else effectiveSettings
    val messageSettings = if (roleplayStageEnabled) chatStageSettings else setting
    var showRuntimeConsole by remember { mutableStateOf(false) }
    var pendingSlashPermissionUpgrade by remember(conversation.id) { mutableStateOf<SessionPermissionMode?>(null) }
    var showFilesSheet by remember { mutableStateOf(false) }
    var showIdentitySwitcher by remember { mutableStateOf(false) }
    var showSystemPromptSheet by remember { mutableStateOf(false) }
    var showGoalSheet by remember { mutableStateOf(false) }
    // 会话配置盒（design-chat-config-consolidation.md）：盒与盒入口同属一个开关，
    // 渲染条件 = 开关开 且 非群聊（群聊配置在 GroupChatControls，盒不提供）。
    var showConfigSheet by remember { mutableStateOf(false) }
    LaunchedEffect(vm) {
        if (vm.claimConfigBoxHint()) {
            toaster.show(message = resources.getString(R.string.chat_config_box_first_run_hint), duration = 5.seconds)
        }
    }
    val onFreezeMemory: () -> Unit = {
        scope.launch {
            val count = vm.freezeMemoryAnchors(conversation)
            toaster.show(message = resources.getString(R.string.chat_memory_freeze_toast, count))
        }
    }
    var showExportSheet by remember { mutableStateOf(false) }
    var showGroupSheet by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf(false) }
    var groupParametersFor by remember { mutableStateOf<Uuid?>(null) }
    var showGroupMemory by remember { mutableStateOf(false) }
    var showGroupCapabilities by remember { mutableStateOf(false) }
    var showGroupMcp by remember { mutableStateOf(false) }
    var showGroupSkills by remember { mutableStateOf(false) }
    var showGroupWorkspace by remember { mutableStateOf(false) }
    var showGroupLinuxImages by remember { mutableStateOf(false) }
    var showWorkspaceFilesSheet by remember { mutableStateOf(false) }
    var showNewChatAssistantPicker by remember { mutableStateOf(false) }
    val imBoundWorkspaceId = if (imMode && conversation.groupChat == null) assistant.workspaceId else null
    val startNewChat: () -> Unit = {
        if (imMode && conversation.groupChat != null && setting.assistants.size >= 2) {
            showNewChatAssistantPicker = true
        } else if (conversation.groupChat == null) {
            navigateToChatPage(navController, assistantId = conversation.assistantId)
        } else {
            navigateToChatPage(navController)
        }
    }
    // 会话树视图（树形分支 P2 §7.3）：顶栏菜单入口；剪枝确认待办挂在页面级
    var showTreeSheet by remember { mutableStateOf(false) }
    var treePruneConfirmFor by remember { mutableStateOf<MessageNode?>(null) }
    // 树面板点选 → 切换分支完成后才收起面板并定位到该节点
    LaunchedEffect(pendingTreeSwitchNodeId, switchingBranch) {
        val nodeId = pendingTreeSwitchNodeId ?: return@LaunchedEffect
        if (switchingBranch) return@LaunchedEffect
        pendingTreeSwitchNodeId = null
        showTreeSheet = false
        chatListScrollController.scrollToMessage(nodeId)
    }
    // 上下文容量面板 + 压缩参数对话框（压缩入口在面板里，参数界面与 + 菜单共用同一个）
    var showContextSheet by remember { mutableStateOf(false) }
    var showCompressDialog by remember { mutableStateOf(false) }
    // 重生成 scope 选择：非空时显示 RegenerateScopeDialog（仅当有下游时才需要选/确认）
    var regenerateScopeFor by remember { mutableStateOf<UIMessage?>(null) }

    fun requestRegenerate(message: UIMessage) {
        // 有下游才需要选择/确认；无下游时两个 scope 等价，直接执行非破坏的 A
        if (conversation.requiresRegenerateScope(message)) {
            regenerateScopeFor = message
        } else {
            doRegenerate(message, ChatService.RegenerateScope.THIS_ONLY)
        }
    }

    // 「导出后继续」：导出下游消息的 sheet；关闭后执行 scope B
    var exportThenRegenerateFor by remember { mutableStateOf<UIMessage?>(null) }
    // 剪枝确认：删除整节点 = 剪掉其子树（含全部下游，不可恢复），有下游时先确认（树形分支 P1）
    var deleteConfirmFor by remember { mutableStateOf<UIMessage?>(null) }
    // 分支确认：分支点之前压缩过上下文时，选择从上次压缩处开始或带全量历史
    var forkingMessage by remember { mutableStateOf<UIMessage?>(null) }
    val forkAt: (UIMessage, Boolean) -> Unit = { target, fromLastCheckpoint ->
        scope.launch {
            val fork = vm.forkMessage(message = target, fromLastCheckpoint = fromLastCheckpoint)
            navigateToChatPage(navController, chatId = fork.id)
        }
    }
    // 编辑「保留后续」开关（§四.4）：随 ChatInputState 持久化，开 = 候选追加（下游共享，默认）；关 = 纯分支（下游归旧版本）
    val showEditKeepFollowing = inputState.isEditing() &&
        (inputState.editingMessage?.let { conversation.followingCount(it) } ?: 0) > 0

    val isEditing = inputState.isEditing()
    val canContinueLastMessage = conversation.currentMessages.lastOrNull().canContinueReply(loadingJob != null)
    val slashAvailability = remember(
        conversation.currentMessages.size,
        canContinueLastMessage,
        loadingJob != null,
        compressionStates.containsKey(conversation.id),
        conversation.goal,
    ) {
        SlashCommandAvailability(
            hasMessages = conversation.currentMessages.isNotEmpty(),
            canContinue = canContinueLastMessage,
            isGenerating = loadingJob != null,
            isCompressing = compressionStates.containsKey(conversation.id),
            hasGoal = !conversation.goal.isNullOrBlank(),
            isGroupChat = conversation.groupChat != null,
        )
    }
    val groupSelectedSpeakerHint = stringResource(R.string.group_mention_selected_speaker_hint)
    val groupUnnamedMember = stringResource(R.string.group_sheet_unnamed_assistant)
    val completionProviders = remember(
        effectiveAssistant.workspaceId,
        effectiveAssistant.extraWorkspaceIds,
        conversation.workspaceCwd,
        conversation.groupChat,
        setting.assistants,
        workspaceRepository,
        effectiveAssistant.enabledSkills,
        skillManager,
        isEditing,
        slashAvailability,
        inputState.pendingSkills,
        groupSelectedSpeakerHint,
        groupUnnamedMember,
    ) {
        buildList<ChatCompletionProvider> {
            val activeGroup = conversation.groupChat
            if (activeGroup == null) {
                val workspaceIds = effectiveAssistant.workspaceIds
                val multiWorkspace = workspaceIds.size > 1
                workspaceIds.forEachIndexed { index, workspaceId ->
                    add(
                        WorkspaceCompletionProvider(
                            workspaceId = workspaceId.toString(),
                            repository = workspaceRepository,
                            currentCwd = if (index == 0) conversation.workspaceCwd else null,
                            showWorkspaceName = multiWorkspace,
                        )
                    )
                }
            } else if (!isEditing) {
                val memberOptions = activeGroup.members.mapNotNull { member ->
                    val resolvedAssistant = setting.assistants.find { it.id == member.assistantId } ?: return@mapNotNull null
                    val displayName = resolvedAssistant.name.ifBlank { member.name.ifBlank { groupUnnamedMember } }
                    val detail = if (member.assistantId == activeGroup.selectedSpeakerId) {
                        groupSelectedSpeakerHint
                    } else {
                        null
                    }
                    GroupMentionCompletionProvider.MemberOption(
                        assistantId = member.assistantId,
                        name = displayName,
                        detail = detail,
                    )
                }
                if (memberOptions.isNotEmpty()) {
                    add(GroupMentionCompletionProvider(memberOptions))
                }
            }
            if (!isEditing) {
                add(SlashCommandCompletionProvider(slashAvailability))
                add(
                    SkillCompletionProvider(
                        skillManager = skillManager,
                        enabledSkills = effectiveAssistant.enabledSkills,
                        excludedSkills = inputState.pendingSkills.toSet(),
                    )
                )
            }
        }
    }

    var preparingSkill by remember(inputState) { mutableStateOf(false) }
    // 发送前凭据拦截（借鉴 Miffan 51c6b0f2）：命中高置信凭据时先弹确认框，保留输入框内容不丢失
    var pendingCredentialConfirm by remember {
        mutableStateOf<Pair<ComposerCredentialDetector.Warning, () -> Unit>?>(null)
    }
    fun guardCredentials(parts: List<UIMessagePart>, proceed: () -> Unit) {
        val warning = ComposerCredentialDetector.scanParts(parts, setting.providers, setting.assistants)
        if (warning.hasFindings) {
            pendingCredentialConfirm = warning to proceed
        } else {
            proceed()
        }
    }

    suspend fun dispatchWithSkills(
        baseParts: List<UIMessagePart>,
        skillNames: List<String>,
        quote: UIMessageAnnotation.QuotedMessage?,
        expectedText: String,
        expectedChipSkills: List<String>,
        requireModel: Boolean,
        send: (List<UIMessagePart>, List<UIMessageAnnotation>) -> Unit,
    ) {
        if (requireModel && currentChatModel == null) {
            toaster.show(resources.getString(R.string.media_creation_page_select_model_first), type = ToastType.Error)
            return
        }
        val annotations = listOfNotNull(quote)
        val distinctSkills = skillNames.distinct()
        if (conversation.groupChat != null && distinctSkills.isNotEmpty()) {
            toaster.show(resources.getString(R.string.chat_group_skills_use_capabilities_toast), type = ToastType.Info)
            return
        }
        if (distinctSkills.isEmpty()) {
            if (baseParts.isEmptyInputMessage()) return
            guardCredentials(baseParts) {
                send(baseParts, annotations)
                inputState.clearInput()
            }
            return
        }

        val loaded = withContext(Dispatchers.IO) {
            distinctSkills.map { skillName ->
                val body = try {
                    skillManager.readSkillBody(skillName)
                } catch (_: IOException) {
                    null
                }
                skillName to body
            }
        }
        if (inputState.textContent.text.toString() != expectedText ||
            inputState.pendingSkills != expectedChipSkills ||
            inputState.isEditing() ||
            inputState.pendingQuote != quote
        ) return

        val failed = loaded.firstOrNull { it.second.isNullOrBlank() }
        if (failed != null) {
            toaster.show(
                resources.getString(R.string.skills_page_read_failed_path, "/${failed.first}"),
                type = ToastType.Error,
            )
            return
        }

        val skillAnnotations = loaded.map { (name, body) ->
            UIMessageAnnotation.InvokedSkill(name, body!!)
        }
        val content = if (baseParts.isEmptyInputMessage()) {
            listOf(UIMessagePart.Text(distinctSkills.joinToString(" ") { "/$it" }))
        } else {
            baseParts
        }
        guardCredentials(content) {
            send(content, annotations + skillAnnotations)
            inputState.clearInput()
        }
    }

    fun executeSlashCommand(call: SlashCommandCall) {
        when (call.command) {
            BuiltinSlashCommand.NEW -> {
                inputState.clearInput()
                startNewChat()
            }

            BuiltinSlashCommand.COMPRESS -> {
                inputState.clearInput()
                if (call.argument.isBlank()) {
                    showCompressDialog = true
                } else {
                    vm.handleCompressContext(
                        additionalPrompt = call.argument,
                        targetTokens = setting.autoCompressTargetTokens,
                        retainRatio = setting.autoCompressRetainPercent / 100.0,
                        keepRecentMessages = 0,
                        continueInNewWindow = false,
                    )
                }
            }

            BuiltinSlashCommand.RETRY -> {
                when (val target = conversation.retryTarget(loadingJob != null)) {
                    RetryTarget.Generating -> toaster.show(
                        resources.getString(R.string.chat_vm_stop_generation_before_edit), type = ToastType.Error
                    )
                    RetryTarget.Missing -> toaster.show(
                        resources.getString(R.string.chat_toast_no_retry_target), type = ToastType.Info
                    )
                    is RetryTarget.Ready -> {
                        inputState.clearInput()
                        requestRegenerate(target.message)
                    }
                }
            }

            BuiltinSlashCommand.CONTINUE -> {
                val target = conversation.currentMessages.lastOrNull()
                val canContinue = target.canContinueReply(loadingJob != null)
                if (loadingJob != null) {
                    toaster.show(resources.getString(R.string.chat_vm_stop_generation_before_edit), type = ToastType.Error)
                } else if (!canContinue) {
                    toaster.show(resources.getString(R.string.chat_toast_cannot_continue), type = ToastType.Info)
                } else {
                    inputState.clearInput()
                    vm.continueMessage()
                    chatListScrollController.scrollToBottom()
                }
            }

            BuiltinSlashCommand.FORK -> {
                val target = conversation.currentMessages.lastOrNull()
                if (target == null) {
                    toaster.show(resources.getString(R.string.chat_toast_no_fork_target), type = ToastType.Info)
                } else {
                    inputState.clearInput()
                    if (conversation.canForkFromCheckpoint(target.id)) {
                        forkingMessage = target
                    } else {
                        forkAt(target, false)
                    }
                }
            }

            BuiltinSlashCommand.STOP -> {
                inputState.clearInput()
                when (stopTarget(loadingJob != null, compressionStates.containsKey(conversation.id))) {
                    StopTarget.GENERATION -> vm.stopGeneration()
                    StopTarget.COMPRESSION -> vm.cancelManualCompression()
                    StopTarget.NONE -> toaster.show(resources.getString(R.string.chat_toast_nothing_to_stop), type = ToastType.Info)
                }
            }

            BuiltinSlashCommand.NOTE -> {
                val attachments = inputState.messageContent
                val chipSkills = inputState.pendingSkills
                if (call.argument.isBlank() && attachments.isEmpty() && chipSkills.isEmpty()) {
                    toaster.show(resources.getString(R.string.chat_toast_note_usage), type = ToastType.Info)
                    return
                }
                val noteParts = if (call.argument.isBlank()) {
                    attachments
                } else {
                    listOf(UIMessagePart.Text(call.argument)) + attachments
                }
                val expectedText = inputState.textContent.text.toString()
                val quote = inputState.pendingQuote
                if (preparingSkill) return
                preparingSkill = true
                scope.launch {
                    try {
                        dispatchWithSkills(
                            baseParts = noteParts,
                            skillNames = chipSkills,
                            quote = quote,
                            expectedText = expectedText,
                            expectedChipSkills = chipSkills,
                            requireModel = false,
                        ) { content, annotations ->
                            vm.handleMessageSend(content, answer = false, annotations = annotations)
                            chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
                        }
                    } finally {
                        preparingSkill = false
                    }
                }
            }

            BuiltinSlashCommand.TREE -> {
                inputState.clearInput()
                vm.prepareTreeView()
                showTreeSheet = true
            }

            BuiltinSlashCommand.EXPORT -> {
                inputState.clearInput()
                showExportSheet = true
            }

            BuiltinSlashCommand.INSPECT -> {
                inputState.clearInput()
                navController.navigate(Screen.PromptInspect(conversation.id.toString()))
            }

            BuiltinSlashCommand.GOAL -> {
                val arg = call.argument.trim()
                if (arg.isBlank()) {
                    val currentGoal = conversation.goal?.takeIf { it.isNotBlank() }
                    toaster.show(
                        message = if (currentGoal != null) {
                            resources.getString(R.string.chat_toast_goal_current, currentGoal)
                        } else {
                            resources.getString(R.string.chat_toast_goal_usage)
                        },
                        type = ToastType.Info,
                    )
                } else if (arg.equals("clear", ignoreCase = true) || arg.equals("off", ignoreCase = true)) {
                    inputState.clearInput()
                    vm.updateConversationGoal(null)
                    toaster.show(resources.getString(R.string.chat_toast_goal_cleared), type = ToastType.Success)
                } else {
                    inputState.clearInput()
                    vm.updateConversationGoal(arg)
                    toaster.show(resources.getString(R.string.chat_toast_goal_updated), type = ToastType.Success)
                }
            }

            BuiltinSlashCommand.TASKS -> {
                inputState.clearInput()
                showRuntimeConsole = true
            }

            BuiltinSlashCommand.PLAN,
            BuiltinSlashCommand.GUARDED,
            BuiltinSlashCommand.FULL -> {
                inputState.clearInput()
                val target = when (call.command) {
                    BuiltinSlashCommand.PLAN -> SessionPermissionMode.PLAN
                    BuiltinSlashCommand.GUARDED -> SessionPermissionMode.GUARDED
                    else -> SessionPermissionMode.FULL
                }
                when {
                    conversation.groupChat != null -> toaster.show(
                        resources.getString(R.string.slash_cmd_permission_group_unsupported),
                        type = ToastType.Info,
                    )
                    conversation.messageNodes.isEmpty() -> toaster.show(
                        resources.getString(R.string.permission_mode_empty_locked),
                        type = ToastType.Warning,
                    )
                    conversation.permissionMode.isUpgradeTo(target) -> pendingSlashPermissionUpgrade = target
                    else -> {
                        vm.setPermissionMode(conversation, target)
                        val labelRes = when (target) {
                            SessionPermissionMode.PLAN -> R.string.permission_mode_plan
                            SessionPermissionMode.GUARDED -> R.string.permission_mode_guarded
                            SessionPermissionMode.FULL -> R.string.permission_mode_full
                        }
                        toaster.show(
                            resources.getString(R.string.slash_cmd_permission_switched, resources.getString(labelRes)),
                            type = ToastType.Success,
                        )
                    }
                }
            }
        }
    }

    fun submitMessage(
        requireModel: Boolean = true,
        send: (List<UIMessagePart>, List<UIMessageAnnotation>) -> Unit,
    ) {
        if (preparingSkill) return
        val rawText = inputState.textContent.text.toString()
        val attachments = inputState.messageContent
        val quote = inputState.pendingQuote
        val chipSkills = inputState.pendingSkills

        if (!rawText.trimStart().startsWith("/") && chipSkills.isEmpty()) {
            if (requireModel && currentChatModel == null) {
                toaster.show(resources.getString(R.string.media_creation_page_select_model_first), type = ToastType.Error)
                return
            }
            val parts = inputState.getContents()
            if (parts.isEmptyInputMessage()) return
            guardCredentials(parts) {
                send(parts, listOfNotNull(quote))
                inputState.clearInput()
            }
            return
        }

        preparingSkill = true
        scope.launch {
            try {
                if (!rawText.trimStart().startsWith("/")) {
                    dispatchWithSkills(
                        baseParts = inputState.getContents(),
                        skillNames = chipSkills,
                        quote = quote,
                        expectedText = rawText,
                        expectedChipSkills = chipSkills,
                        requireModel = requireModel,
                        send = send,
                    )
                    return@launch
                }

                val installedSkills = withContext(Dispatchers.IO) {
                    skillManager.listSkills().mapTo(HashSet()) { it.name }
                }
                if (inputState.textContent.text.toString() != rawText ||
                    inputState.pendingSkills != chipSkills ||
                    inputState.isEditing() ||
                    inputState.pendingQuote != quote
                ) return@launch

                when (val parsed = parseSendTimeSlashInput(
                    rawText = rawText,
                    allowBuiltinCommands = true,
                    skillExists = { it in installedSkills },
                )) {
                    is SendSlashParseResult.ClientCommand -> {
                        if (parsed.call.command == BuiltinSlashCommand.NOTE) {
                            val noteArg = parsed.call.argument
                            if (noteArg.isBlank() && attachments.isEmpty() && chipSkills.isEmpty()) {
                                toaster.show(resources.getString(R.string.chat_toast_note_usage), type = ToastType.Info)
                                return@launch
                            }
                            val noteParts = if (noteArg.isBlank()) {
                                attachments
                            } else {
                                listOf(UIMessagePart.Text(noteArg)) + attachments
                            }
                            dispatchWithSkills(
                                baseParts = noteParts,
                                skillNames = chipSkills,
                                quote = quote,
                                expectedText = rawText,
                                expectedChipSkills = chipSkills,
                                requireModel = false,
                            ) { content, annotations ->
                                vm.handleMessageSend(content, answer = false, annotations = annotations)
                                chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
                            }
                        } else {
                            executeSlashCommand(parsed.call)
                        }
                    }

                    is SendSlashParseResult.UnknownExplicitSkill -> {
                        toaster.show(
                            resources.getString(R.string.skills_page_read_failed_path, "/${parsed.skillName}"),
                            type = ToastType.Error,
                        )
                    }

                    is SendSlashParseResult.SkillChain -> {
                        val combinedSkills = (chipSkills + parsed.skillNames).distinct()
                        val effectiveParts = if (parsed.remainingText.isBlank()) {
                            attachments
                        } else {
                            listOf(UIMessagePart.Text(parsed.remainingText)) + attachments
                        }
                        dispatchWithSkills(
                            baseParts = effectiveParts,
                            skillNames = combinedSkills,
                            quote = quote,
                            expectedText = rawText,
                            expectedChipSkills = chipSkills,
                            requireModel = requireModel,
                            send = send,
                        )
                    }

                    SendSlashParseResult.Plain -> {
                        dispatchWithSkills(
                            baseParts = inputState.getContents(),
                            skillNames = chipSkills,
                            quote = quote,
                            expectedText = rawText,
                            expectedChipSkills = chipSkills,
                            requireModel = requireModel,
                            send = send,
                        )
                    }
                }
            } finally {
                preparingSkill = false
            }
        }
    }

    // 计划条（todo_write）：当前分支里最后一次 todo_write 调用的参数即当前清单，
    // 消息正文不再渲染计划卡（借鉴 Yuihub 最终形态），输入栏上方的 PlanBar 是唯一展示面
    val planTodos = remember(conversation) { latestTodoPlan(conversation) }

    // goal 连跑运行态（批次 1）：session 内存态，无活跃 session 时恒 null（dock 不显示）
    val goalRunState by vm.goalRunState.collectAsStateWithLifecycle()
    val groupDiscussionState by vm.groupDiscussionState.collectAsStateWithLifecycle()

    groupParametersFor?.let { id -> conversation.groupChat?.takeIf { group -> group.members.any { it.assistantId == id } }?.let { group ->
        GroupMemberSettingsSheet(setting, conversation, id, onDismiss = { groupParametersFor = null },
            onSave = { vm.saveGroupMemberOverrides(id, it) })
    } }
    if (showGroupMemory && conversation.groupChat != null) GroupMemorySheet(conversation,
        onDismiss = { showGroupMemory = false }, onChange = { vm.changeGroupMemory(it); Unit },
        onRestore = { id, revision -> vm.restoreGroupMemory(id, revision) })
    if (showGroupCapabilities) conversation.groupChat?.let { group -> GroupCapabilitiesSheet(group, setting.assistants,
        onDismiss = { showGroupCapabilities = false }, onSave = { memory, allowed, members -> vm.saveGroupCapabilities(memory, allowed, members) },
        onOpenMcp = { showGroupCapabilities = false; showGroupMcp = true },
        onOpenSkills = { showGroupCapabilities = false; showGroupSkills = true }) }
    if (showGroupMcp) conversation.groupChat?.let { group -> GroupMcpCapabilitiesSheet(group, setting.assistants, setting.mcpServers,
        onDismiss = { showGroupMcp = false }, onSave = { grants, members -> vm.saveGroupMcpGrants(grants, members) }) }
    if (showGroupSkills) conversation.groupChat?.let { group -> GroupSkillCapabilitiesSheet(group, setting.assistants, skillManager,
        onDismiss = { showGroupSkills = false }, onSave = { grants, members -> vm.saveGroupSkillGrants(grants, members) }) }
    if (showGroupWorkspace && conversation.groupChat != null) GroupWorkspaceSheet(conversation, setting.assistants,
        onDismiss = { showGroupWorkspace = false }, onPermissions = { enabled, permissions, members -> vm.saveGroupWorkspacePermissions(enabled, permissions, members) },
        onList = { vm.listGroupWorkspaceFiles() }, onRead = { vm.readGroupWorkspaceFile(it) },
        onWrite = { path, content, hash -> vm.writeGroupWorkspaceFile(path, content, hash); Unit }, onExport = { vm.exportGroupWorkspace(it) },
        onLinuxImages = { showGroupWorkspace = false; showGroupLinuxImages = true })
    if (showGroupLinuxImages && conversation.groupChat != null) GroupLinuxImagesSheet(conversation,
        onDismiss = { showGroupLinuxImages = false }, onList = { vm.groupLinuxImages() },
        onInstall = { vm.installGroupLinuxImage(it).fingerprint }, onRemove = { vm.removeGroupLinuxImage(it) },
        onInfo = { vm.groupLinuxImageInfo(it) }, onSelect = { vm.selectGroupLinuxImage(it) })
    if (showGroupSheet) GroupChatSheet(
        assistants = setting.assistants,
        initial = if (editingGroup) conversation.groupChat else null,
        initialTitle = if (editingGroup) conversation.title else "",
        onDismiss = { showGroupSheet = false },
        onSave = { title, config ->
            if (editingGroup) vm.updateGroup(config, title) else {
                val id = vm.createGroup(title, config)
                navigateToChatPage(navController, chatId = id)
            }
        },
        onDelete = if (editingGroup) {
            {
                vm.deleteCurrentGroup()
                toaster.show(resources.getString(R.string.group_chats_deleted_toast))
                if (imMode) navController.popBackStack() else navigateToChatPage(navController)
            }
        } else null,
        templates = setting.groupTemplates,
        onSaveTemplate = vm::saveGroupTemplate,
        onRenameTemplate = vm::renameGroupTemplate,
        onDeleteTemplate = vm::deleteGroupTemplate,
    )
    if (showNewChatAssistantPicker) {
        NewChatAssistantSheet(
            settings = setting,
            onSelect = { selected ->
                showNewChatAssistantPicker = false
                navigateToChatPage(navController, assistantId = selected.id)
            },
            onCreateGroup = {
                showNewChatAssistantPicker = false
                editingGroup = false
                showGroupSheet = true
            },
            onDismiss = { showNewChatAssistantPicker = false },
        )
    }
    var imFilesPath by remember(imBoundWorkspaceId) { mutableStateOf("") }
    if (showWorkspaceFilesSheet && imBoundWorkspaceId != null) {
        var filesSearchInput by rememberSaveable(imBoundWorkspaceId.toString()) { mutableStateOf("") }
        AppModalBottomSheet(onDismissRequest = { showWorkspaceFilesSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.85f)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_page_workspace_files),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
                WorkspaceFilesPanel(
                    workspaceId = imBoundWorkspaceId.toString(),
                    active = true,
                    path = imFilesPath,
                    onPathChange = { imFilesPath = it },
                    searchQuery = filesSearchInput,
                    onSearchChange = { filesSearchInput = it },
                    navController = navController,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    TTSAutoPlay(vm = vm, setting = setting, conversation = conversation)

    // 顶栏胶囊档（上游 b40d7a273）：消息滚到标题栏下方才淡入胶囊背景，
    // 空页或列表在顶部时按钮直接浮在背景上；previewMode（截图预览）不显示
    val listScrolledUnderTopBar by remember(chatListState) {
        derivedStateOf { chatListState.canScrollBackward }
    }
    val chatScrollActiveState = remember(chatListState) {
        derivedStateOf { chatListState.isScrollInProgress }
    }
    val deepSeekImageSearch = remember(setting.searchServices) {
        setting.searchServices.findUsableDeepSeekImageSearch()
    }
    var imageSearchTargetUrl by remember { mutableStateOf<String?>(null) }

    CompositionLocalProvider(
        LocalGlassScrollActive provides chatScrollActiveState,
        LocalChatImageSearch provides deepSeekImageSearch?.let { { url -> imageSearchTargetUrl = url } },
    ) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        // 抽屉玻璃（方向 C）采样同一份背景：抽屉是垫底层，绝不采聊天内容
        AssistantBackground(
            setting = messageSettings,
            roleplayStage = roleplayStageEnabled,
            modifier = Modifier.hazeSourceCompat(hazeState).hazeSourceCompat(glassHazeState)
                .then(if (setting.displaySetting.enablePageGlassTheme) Modifier.hazeSourceCompat(drawerGlassState) else Modifier))
        var tikzBackfillSession by remember(conversation.id) {
            mutableStateOf<ChatPageTikzBackfillSession?>(null)
        }
        Scaffold(
            topBar = {
                TopBar(
                    settings = chatStageSettings,
                    roleplayStage = roleplayStageEnabled,
                    conversation = conversation,
                    contextUsage = contextUsage,
                    drawerOpen = drawerOpen,
                    onOpenDrawer = onOpenDrawer,
                    bigScreen = bigScreen,
                    previewMode = previewMode,
                    hazeState = hazeState,
                    glassHazeState = glassHazeState,
                    showCapsuleBackground = !previewMode && (roleplayStageEnabled || listScrolledUnderTopBar),
                    onNewChat = startNewChat,
                    onBack = if (imMode && !isTwoPaneChat) navController::popBackStack else null,
                    showDrawerButton = !imMode && !bigScreen,
                    onOpenWorkspaceFiles = imBoundWorkspaceId?.let { { showWorkspaceFilesSheet = true } },
                    onClickMenu = {
                        previewMode = !previewMode
                    },
                    onShowTreeView = {
                        // 树面板：稀疏会话用轻量树信息（SQL 抽取角色/预览/候选数）渲染，
                        // 不再全量补齐正文；未加载节点的分叉/剪枝入口置灰（需正文）。
                        vm.prepareTreeView()
                        showTreeSheet = true
                    },
                    onExport = {
                        showExportSheet = true
                    },
                    onUpdateTitle = {
                        vm.updateTitle(it)
                    },
                    onOpenIdentitySwitcher = { showIdentitySwitcher = true },
                    onCreateGroup = { editingGroup = false; showGroupSheet = true },
                    onGroupDetails = { editingGroup = true; showGroupSheet = true },
                    onDuplicateGroup = if (conversation.groupChat != null) {
                        {
                            scope.launch {
                                try {
                                    val duplicatedId = vm.duplicateCurrentGroup()
                                    toaster.show(resources.getString(R.string.group_chat_duplicated_toast))
                                    navigateToChatPage(navController, chatId = duplicatedId)
                                } catch (failure: Exception) {
                                    toaster.show(
                                        failure.message ?: resources.getString(R.string.group_chats_action_failed),
                                        type = ToastType.Error,
                                    )
                                }
                            }
                        }
                    } else {
                        null
                    },
                    onOpenRuntimeConsole = { showRuntimeConsole = true },
                )
            },
            bottomBar = {
                Column {
                // AI 反问/工具审批待答（design-ask-user-interrupt）：待答时生成已结束、
                // isGenerating=false，但用户同样需要打断出口、定位入口与队列滞留提示
                val (pendingInteractionCount, pendingInteractionNodeId) = remember(conversation) {
                    findPendingInteractionSummary(conversation)
                }
                val hasPendingInteraction = pendingInteractionCount > 0
                val statusDockModel = remember(
                    pendingInteractionCount,
                    pendingInteractionNodeId,
                    compressionStates[conversation.id],
                    planTodos,
                    goalRunState,
                    groupDiscussionState,
                ) {
                    resolveChatStatusDock(
                        pendingInteractionCount = pendingInteractionCount,
                        pendingTargetNodeId = pendingInteractionNodeId,
                        compressionProgress = compressionStates[conversation.id],
                        todos = planTodos,
                        goalRun = goalRunState,
                        groupDiscussion = groupDiscussionState,
                    )
                }
                ChatStatusDock(
                    model = statusDockModel,
                    onJumpToPending = { targetNodeId ->
                        chatListScrollController.scrollToApproval(targetNodeId)
                    },
                    onCancelCompression = { vm.cancelManualCompression() },
                    renderCompressionBar = { progress, onCancel ->
                        CompressBackgroundBar(progress = progress, onCancel = onCancel)
                    },
                    onStopGroupDiscussion = { vm.stopGeneration() },
                    onDismissGroupDiscussion = { vm.dismissGroupDiscussionState() },
                )
                conversation.groupChat?.let { group ->
                    GroupChatControls(conversation, group, setting.assistants, loadingJob != null || messageQueueState.messages.isNotEmpty() || compressionStates.containsKey(conversation.id),
                        onChange = { config -> scope.launch {
                            try { vm.updateGroupReplySelection(config) }
                            catch (failure: Exception) { toaster.show(failure.message ?: resources.getString(R.string.chat_toast_group_update_failed), type = ToastType.Error) }
                        } },
                        onReply = { id ->
                            try { vm.requestGroupReply(id) }
                            catch (failure: Exception) { toaster.show(failure.message ?: resources.getString(R.string.chat_toast_group_reply_failed), type = ToastType.Error) }
                        },
                        onManage = { editingGroup = true; showGroupSheet = true },
                        onParameters = { groupParametersFor = group.selectedSpeakerId },
                        onCompress = { showCompressDialog = true },
                        planLocked = compressionStates.containsKey(conversation.id),
                        onMemory = { showGroupMemory = true }, onCapabilities = { showGroupCapabilities = true }, onWorkspace = { showGroupWorkspace = true })
                }
                val isHubRingMode = setting.displaySetting.chatInputInteractionMode == ChatInputInteractionMode.HUB_RING
                val hubRuntimeSnapshot by produceState(ConversationTaskSnapshot(), isHubRingMode, conversation.id) {
                    if (!isHubRingMode) {
                        value = ConversationTaskSnapshot()
                    } else {
                        ConversationTaskTree(agentRunDao, workspaceRepository)
                            .observe(conversation.id.toString()) { chatService.getTurnOwner(conversation.id) }
                            .collect { value = it }
                    }
                }
                val hasActiveRuntimeTasks = remember(hubRuntimeSnapshot) {
                    hubRuntimeSnapshot.runs.any {
                        !it.task.state.isTerminal || it.approvals.isNotEmpty() || it.commands.any { cmd -> !cmd.state.isTerminal }
                    } || hubRuntimeSnapshot.commands.any { !it.state.isTerminal }
                }
                val hubRingBindings = if (isHubRingMode) {
                    ChatHubRingBindings(
                        conversationId = conversation.id,
                        modelLabel = currentChatModel?.displayName?.ifBlank { currentChatModel.modelId }.orEmpty(),
                        permissionMode = conversation.permissionMode,
                        hasSessionOverrides = effectiveSessionConfig.hasAnyOverride,
                        hasActiveRuntimeTasks = hasActiveRuntimeTasks,
                        groupChat = conversation.groupChat != null,
                        isReturnToHome = imMode,
                        doubleTapEnabled = setting.displaySetting.hubRingDoubleTapEnabled,
                        showFirstRunHint = !setting.displaySetting.hubRingFirstRunHintShown,
                        onDismissFirstRunHint = { vm.dismissHubRingFirstRunHint() },
                        onOpenIdentitySwitcher = {
                            if (conversation.groupChat != null) {
                                editingGroup = true
                                showGroupSheet = true
                            } else {
                                showIdentitySwitcher = true
                            }
                        },
                        onOpenConfig = {
                            if (conversation.groupChat != null) showGroupCapabilities = true else showConfigSheet = true
                        },
                        onOpenRuntimeConsole = { showRuntimeConsole = true },
                        onSpaceReturn = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                            when {
                                imMode && !isTwoPaneChat -> navController.popBackStack()
                                !imMode && !bigScreen -> onOpenDrawer()
                                else -> Unit
                            }
                        },
                        onOpenSpeechSettings = { navController.navigate(Screen.SettingSpeech) },
                    )
                } else null
                tikzBackfillSession?.let { backfillSession ->
                    TikzBackfillBanner(
                        session = backfillSession,
                        messages = conversation.currentMessages,
                        isGenerating = loadingJob != null,
                        onApply = { fence ->
                            scope.launch {
                                val applied = vm.applyTikzBackfill(backfillSession.tikzCode, fence)
                                if (applied != null) {
                                    tikzBackfillSession = backfillSession.copy(applied = applied)
                                    toaster.show(resources.getString(R.string.tikz_backfill_applied_toast))
                                } else {
                                    toaster.show(
                                        resources.getString(
                                            if (vm.conversationJob.value != null) R.string.tikz_backfill_busy_toast
                                            else R.string.tikz_backfill_no_source_toast,
                                        ),
                                        type = ToastType.Error,
                                    )
                                }
                            }
                        },
                        onUndo = {
                            val applied = backfillSession.applied ?: return@TikzBackfillBanner
                            scope.launch {
                                if (vm.undoTikzBackfill(applied)) {
                                    tikzBackfillSession = backfillSession.copy(applied = null)
                                    toaster.show(resources.getString(R.string.tikz_backfill_undone_toast))
                                } else {
                                    toaster.show(
                                        resources.getString(R.string.tikz_backfill_undo_failed_toast),
                                        type = ToastType.Error,
                                    )
                                }
                            }
                        },
                        onDismiss = { tikzBackfillSession = null },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
                ChatInput(
                    groupChat = conversation.groupChat != null,
                    hubRingBindings = hubRingBindings,
                    forceSolidBackground = roleplayStageEnabled,
                    state = inputState,
                    loading = loadingJob != null,
                    hasPendingInteraction = hasPendingInteraction,
                    settings = chatStageSettings,
                    modelProviderLock = subscriptionProviderLock,
                    hazeState = hazeState,
                    completionProviders = completionProviders,
                    onExecuteSlashCommand = ::executeSlashCommand,
                    contextUsage = contextUsage,
                    onShowContextSheet = { showContextSheet = true },
                    onShowCompressDialog = { showCompressDialog = true },
                    onCancelClick = {
                        vm.stopGeneration()
                    },
                    enableSearch = effectiveEnableWebSearch,
                    onToggleSearch = { enabled ->
                        if (conversation.groupChat == null) {
                            vm.updateSessionOverrides(conversation) { it.copy(enableWebSearch = enabled) }
                        } else {
                            vm.updateAssistantControls(assistant, assistant.copy(enableWebSearch = enabled))
                        }
                    },
                    hasSessionOverrides = effectiveSessionConfig.hasAnyOverride,
                    permissionModeDeviated = conversation.groupChat == null &&
                        conversation.permissionMode != app.androidrik.rikkahub.data.model.SessionPermissionMode.GUARDED,
                    onUpdateBuiltInSearch = if (conversation.upstreamConfig != null && conversation.groupChat == null) {
                        { enabled -> vm.setBuiltInSearch(enabled); Unit }
                    } else null,
                    // 会话内记忆入口（docs/design/design-memory-injection-tiering.md §8.3）。
                    // 与抽屉菜单里的同名项是**同一套语义**，只是作用对象固定为"当前这条会话"。
                    memoryDisabled = conversation.memoryDisabled,
                    onToggleMemoryDisabled = { disabled ->
                        vm.setMemoryDisabled(conversation, disabled)
                    },
                    onFreezeMemory = onFreezeMemory,
                    onSendClick = {
                        if (inputState.isEditing()) {
                            if (currentChatModel == null) {
                                toaster.show(resources.getString(R.string.media_creation_page_select_model_first), type = ToastType.Error)
                                return@ChatInput
                            }
                            val parts = inputState.getContents()
                            val editingId = inputState.editingMessage!!
                            guardCredentials(parts) {
                                vm.handleMessageEdit(
                                    parts = parts,
                                    messageId = editingId,
                                    keepFollowing = inputState.editKeepFollowing,
                                )
                                // #2522：提交编辑后退出编辑态并恢复进入编辑前暂存的原草稿
                                inputState.exitEditingMode()
                            }
                        } else {
                            submitMessage(requireModel = true) { content, annotations ->
                                vm.handleMessageSend(content, annotations = annotations)
                                chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
                            }
                        }
                    },
                    onLongSendClick = {
                        if (inputState.isEditing()) {
                            val parts = inputState.getContents()
                            val editingId = inputState.editingMessage!!
                            guardCredentials(parts) {
                                vm.handleMessageEdit(
                                    parts = parts,
                                    messageId = editingId,
                                    keepFollowing = inputState.editKeepFollowing,
                                )
                                // #2522：提交编辑后退出编辑态并恢复进入编辑前暂存的原草稿
                                inputState.exitEditingMode()
                            }
                        } else {
                            submitMessage(requireModel = false) { content, annotations ->
                                vm.handleMessageSend(content, answer = false, annotations = annotations)
                                chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
                            }
                        }
                    },
                    // 插队发送：打断当前生成、立刻发这条（半截落成可编辑候选、待审批工具默认拒绝）。
                    // AI 反问（ask_user）待答时同样可见，语义变为「跳过提问并发送」
                    // （design-ask-user-interrupt §3.2）——不放宽的话，用户在提问待答期间
                    // 既没有插队入口、普通发送又被 pending 闸静默滞留。
                    // 编辑态下不提供——编辑历史消息与「打断当前轮次」是两件事，混在一起语义不清。
                    onInterruptSendClick = {
                        submitMessage { content, annotations ->
                            vm.handleMessageSendInterrupting(
                                content = content,
                                annotations = annotations,
                                // 生成中 = 常规插队；仅 pending（提问/审批待答）= 跳过语义
                                skipQuestion = loadingJob == null && hasPendingInteraction,
                            )
                            chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
                        }
                    },
                    onRetainTasksSendClick = {
                        submitMessage { content, annotations ->
                            vm.handleMessageSendRetainingTasks(content, annotations)
                            chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
                        }
                    },
                    showSteerSend = conversation.groupChat == null,
                    onSteerSendClick = {
                        submitMessage { content, annotations ->
                            vm.handleMessageSendSteering(content, annotations)
                            chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
                        }
                    },
                    messageQueue = messageQueueState,
                    onRemoveQueuedMessage = vm::removeQueuedMessage,
                    onBeginEditQueuedMessage = vm::beginEditQueuedMessage,
                    onFinishEditQueuedMessage = { id, parts -> vm.finishEditQueuedMessage(id, parts) },
                    onMoveQueuedMessageToFront = vm::moveQueuedMessageToFront,
                    onToggleQueuedMessageSteer = vm::setQueuedMessageSteer,
                    onResumeMessageQueue = vm::resumeMessageQueue,
                    voiceState = voiceState,
                    onStartVoiceMode = startVoiceMode,
                    onStopVoiceMode = vm.voiceSession::stop,
                    onUpdateChatModel = {
                        vm.setChatModel(assistant = assistant, model = it)
                    },
                    onUpdateReasoning = { level, presetId ->
                        if (conversation.groupChat == null) {
                            vm.updateSessionOverrides(conversation) { it.withReasoning(level, presetId) }
                        } else {
                            vm.updateAssistantControls(assistant, assistant.copy(
                                reasoningLevel = level ?: assistant.reasoningLevel,
                                reasoningPresetId = presetId,
                            ))
                        }
                    },
                    onUpdateSearchService = { vm.selectSearchService(it) },
                    onMoreClick = {
                        showFilesSheet = true
                    },
                    onOpenConfigSheet = { showConfigSheet = true },
                    // #1906：待发引用预览。只在非编辑态显示——编辑历史消息时引用来自
                    // 该消息自身的注解（ChatService.editMessage 保留），不经过这里。
                    pendingQuote = inputState.pendingQuote.takeUnless { inputState.isEditing() },
                    onCancelQuote = { inputState.pendingQuote = null },
                    // 编辑「保留后续」开关（树形分支 P1 §四.4）：仅编辑有下游的消息时显示
                    editKeepFollowing = inputState.editKeepFollowing,
                    onEditKeepFollowingChange = { inputState.editKeepFollowing = it },
                    showEditKeepFollowing = showEditKeepFollowing,
                )
                }
            },
            containerColor = Color.Transparent,
        ) { innerPadding ->
            // 包 4：卡片交互桥的宿主服务。卡片永远不直接触碰 VM/输入框/仓库，
            // 一律经这份受控接口；发送动作仍走输入框同一条 guardCredentials 通道。
            val cardStateStore: app.androidrik.rikkahub.data.cards.CardStateStore = koinInject()
            val currentCardGuard by androidx.compose.runtime.rememberUpdatedState(::guardCredentials)
            val cardChatHost = remember(vm, inputState, conversation.id, cardStateStore) {
                object : app.androidrik.rikkahub.ui.components.cards.CardChatHost {
                    override val conversationId: String = conversation.id.toString()
                    override val stateStore = cardStateStore
                    override val enableCommunityCompat: Boolean
                        get() = vm.settings.value.displaySetting.let {
                            it.enableHtmlCardInteraction && it.enableHtmlCardCommunityCompat
                        }

                    override fun isGenerating(): Boolean = vm.conversationJob.value != null

                    override fun toast(message: String) {
                        toaster.show(message)
                    }

                    override fun fillInput(text: String, replace: Boolean) {
                        if (vm.conversation.value.id.toString() != conversationId) return
                        // 卡片填入永远作用于「下一条新消息」：正在编辑历史消息时先退出编辑态，
                        // 否则卡片内容会静默覆盖被编辑的那条旧消息正文。
                        if (inputState.isEditing()) inputState.exitEditingMode()
                        if (replace) inputState.setMessageText(text) else inputState.appendText(text)
                    }

                    override fun sendText(text: String) {
                        if (vm.conversation.value.id.toString() != conversationId) return
                        val trimmed = text.trim()
                        if (trimmed.isEmpty()) return
                        if (vm.conversationJob.value != null) {
                            toaster.show(
                                resources.getString(R.string.card_send_rejected_generating),
                                type = ToastType.Error,
                            )
                            return
                        }
                        val parts = listOf(UIMessagePart.Text(trimmed))
                        currentCardGuard(parts) {
                            if (vm.conversation.value.id.toString() != conversationId || isGenerating()) return@currentCardGuard
                            // 确认框只展示了卡片正文，输入框的待发引用与编辑草稿仍归用户所有。
                            vm.handleMessageSend(parts)
                            chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
                        }
                    }

                    override fun requestTikzConvert(text: String, tikzCode: String) {
                        if (vm.conversation.value.id.toString() != conversationId) return
                        val assistantIds = vm.conversation.value.currentMessages
                            .filter { it.role == app.androidrik.ai.core.MessageRole.ASSISTANT }
                            .mapTo(mutableSetOf()) { it.id }
                        tikzBackfillSession = ChatPageTikzBackfillSession(
                            tikzCode = tikzCode,
                            baselineAssistantIds = assistantIds,
                        )
                        fillInput(text, replace = false)
                    }

                    override fun recentChatMessages(limit: Int) =
                        app.androidrik.rikkahub.ui.components.cards.recentCardMessages(
                            vm.conversation.value.takeIf { it.id.toString() == conversationId }?.currentMessages.orEmpty(),
                            limit,
                        )
                }
            }
            Box {
            androidx.compose.runtime.CompositionLocalProvider(
                app.androidrik.rikkahub.ui.components.message.tools.LocalChatMediaReference provides { path, sourceRecordId ->
                    scope.launch {
                        if (inputState.isEditing()) {
                            toaster.show(resources.getString(R.string.chat_toast_finish_editing_first))
                            return@launch
                        }
                        val copied = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            mediaFilesManager.createChatFilesByContents(listOf(android.net.Uri.fromFile(java.io.File(path))))
                        }
                        if (copied.isEmpty()) {
                            toaster.show(resources.getString(R.string.chat_toast_reference_image_unreadable))
                        } else {
                            if (inputState.isEditing() || vm.conversation.value.id != conversation.id) {
                                toaster.show(resources.getString(R.string.chat_toast_finish_editing_first))
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    copied.forEach { uri -> java.io.File(requireNotNull(uri.path)).delete() }
                                }
                            } else {
                                inputState.addMediaReference(copied, sourceRecordId)
                                toaster.show(resources.getString(R.string.chat_toast_reference_image_added))
                            }
                        }
                    }
                },
                app.androidrik.rikkahub.ui.components.cards.LocalCardChatHost provides cardChatHost,
                LocalFollowUpSuggestion provides followUpSuggestionHost(
                    conversation, assistant, generating = loadingJob != null, preview = previewMode,
                ),
                LocalChatFollowUp provides chatFollowUpAction(
                    conversation, assistant, available = !previewMode && loadingJob == null,
                ),
                // 叙事层仅作用于消息列表子树：LocalSettings 与 ChatList 统一使用舞台投影副本，
                // 列表外的弹窗/抽屉仍读原始全局设置；导出图片等其它入口不经过这里。
                app.androidrik.rikkahub.ui.context.LocalSettings provides messageSettings,
                app.androidrik.rikkahub.ui.components.message.LocalRoleplayInnerBubbles provides
                    (roleplayStageEnabled && chatStageSettings.displaySetting.roleplayReasoningBubbles),
            ) {
            val viewport = vm.replyViewport.collectAsStateWithLifecycle().value?.takeIf { it.job === loadingJob }
            ChatList(
                replyMessageId = viewport?.messageId,
                generationKey = loadingJob,
                replyContinuation = viewport?.continuing == true,
                scrollController = chatListScrollController,
                innerPadding = innerPadding,
                conversation = conversation,
                state = chatListState,
                loading = loadingJob != null,
                processingStatus = processingStatus,
                previewMode = previewMode,
                settings = messageSettings,
                hazeState = hazeState,
                glassHazeState = glassHazeState,
                enableListHazeSource = chatStageSettings.displaySetting.enableBlurEffect ||
                    chatStageSettings.displaySetting.enableTopBarBlur,
                errors = errors,
                onDismissError = onDismissError,
                onLoadEarlierNodes = { vm.loadEarlierMessages() },
                onHydrateNode = { vm.ensureNodeLoaded(it) },
                onUpdateCompressionSummary = { summaryId, content, onResult ->
                    vm.updateCompressionSummary(summaryId, content, onResult)
                },
                onDeleteCompressionSummary = { summaryId, onResult ->
                    vm.deleteCompressionSummary(summaryId, onResult)
                },
                onClearAllErrors = onClearAllErrors,
                onRegenerate = ::requestRegenerate,
                onContinue = {
                    // 续写是「同一条消息往下写」，无下游语义问题（只作用于末条）
                    vm.continueMessage()
                    // 续写往**同一条消息**追加内容（id 不变），scrollToBottomAfter 的
                    // waitForChange（等 id 变化）永远等不到 ⇒ 用立即贴底请求重立闩锁
                    chatListScrollController.scrollToBottom()
                },
                onEdit = {
                    inputState.editingMessage = it.id
                    inputState.setContents(it.parts)
                },
                onEditSegment = { message, textPartIndex ->
                    // 多文本段消息（工具轮续跑形状）按段编辑：装的是被选中那段文本，
                    // 提交时 mergeEditedParts 只替换该段、原样保留 Tool/Reasoning。
                    inputState.editingMessage = message.id
                    inputState.setContents(message.parts, textPartIndex)
                },
                onQuoteMessage = { message ->
                    // 引用是「下一条新消息」的行为：进入引用即退出编辑态，
                    // 否则发送会走编辑分支、引用被丢掉。
                    inputState.exitEditingMode()
                    inputState.pendingQuote = message.toQuotedMessage()
                },
                onQuoteSelection = { message, selectedText ->
                    message.toQuotedSelection(selectedText)?.let { quote ->
                        inputState.exitEditingMode()
                        inputState.pendingQuote = quote
                    }
                },
                onForkMessage = {
                    if (conversation.canForkFromCheckpoint(it.id)) {
                        forkingMessage = it
                    } else {
                        forkAt(it, false)
                    }
                },
                onForkBranch = {
                    // 树内分叉（§7.3）：改写 messageNodes，与编辑同款生成中守卫
                    if (rejectMessageEditWhileGenerating(
                            loadingJob = loadingJob,
                            onReject = vm::showEditBlockedWhileGeneratingError,
                        )
                    ) {
                        return@ChatList
                    }
                    vm.forkBranchAtMessage(it)
                },
                onDelete = {
                    if (loadingJob != null) {
                        vm.showDeleteBlockedWhileGeneratingError()
                    } else if (conversation.followingCount(it.id) > 0) {
                        // 删整节点 = 剪枝子树（下游一并消失）：先确认
                        deleteConfirmFor = it
                    } else {
                        vm.deleteMessage(it)
                    }
                },
                onUpdateMessage = { newNode ->
                    // 与 onDelete 同款守卫：生成中拒绝编辑。
                    // 为什么：编辑的落点会改写 messageNodes，而生成中每一块流式内容都在往同一个
                    // 节点上回写；两份写入互相覆盖（用户的编辑被下一块流冲掉，或反过来冲掉正文）。
                    // 判定抽成 [rejectMessageEditWhileGenerating]，可在 JVM 单测里证伪
                    //（见 `ChatMessageEditGuardTest`）。
                    val blocked = rejectMessageEditWhileGenerating(
                        loadingJob = loadingJob,
                        onReject = vm::showEditBlockedWhileGeneratingError,
                    )
                    if (!blocked) {
                        // 落点是**基于 current 的纯函数变换**（只换目标节点），
                        // 不再用回调闭包里的 `conversation` 快照整对象替换。
                        vm.updateMessageNode(newNode)
                        vm.saveConversationAsync()
                    }
                },
                onSwitchBranch = { nodeId ->
                    // 分支（时间线）切换：改 activeLeafNodeId，整条下游换新
                    if (loadingJob != null) {
                        vm.showEditBlockedWhileGeneratingError()
                    } else {
                        vm.switchMessageBranch(nodeId)
                    }
                },
                onClickSuggestion = { suggestion ->
                    inputState.exitEditingMode()
                    inputState.setMessageText(suggestion)
                },
                onLongClickSuggestion = { suggestion ->
                    if (currentChatModel == null) {
                        toaster.show(
                            resources.getString(R.string.media_creation_page_select_model_first),
                            type = ToastType.Error,
                        )
                    } else if (suggestion.isNotBlank()) {
                        inputState.exitEditingMode()
                        vm.handleMessageSend(listOf(UIMessagePart.Text(suggestion)))
                        chatListScrollController.scrollToBottomAfter(conversation.currentMessages.lastOrNull()?.id)
                    }
                },
                onTranslate = { message, locale ->
                    vm.translateMessage(message, locale)
                },
                onClearTranslation = { message ->
                    vm.clearTranslationField(message.id)
                },
                onJumpToMessage = { _ ->
                    // 只负责退出预览：滚动由 ChatListNormal 的 quoteJump 管线解析
                    // （按节点定位，含检查点行偏移与「目标在折叠历史里先展开」）
                    previewMode = false
                },
                onToolApproval = { toolCallId, approved, reason ->
                    vm.handleToolApproval(toolCallId, approved, reason)
                },
                onToolAnswer = { toolCallId, answer ->
                    vm.handleToolAnswer(toolCallId, answer)
                },
                onToolSkip = { toolCallId ->
                    vm.handleToolSkip(toolCallId)
                },
                onApproveAll = {
                    vm.handleApproveAllPending()
                },
                onEditReasoning = { messageId, reasoning, text ->
                    vm.updateMessageReasoning(messageId, reasoning.createdAt, text)
                },
                onToggleFavorite = { node ->
                    vm.toggleMessageFavorite(node)
                },
                onOpenIdentitySwitcher = { showIdentitySwitcher = true },
                onQuickMessageClick = { msg ->
                    inputState.appendText(msg)
                },
                onEditConversationSystemPrompt = { showSystemPromptSheet = true },
                onEditConversationGoal = { showGoalSheet = true },
            )
            }
            // 隐形会话（design-proactive-task-management.md §二.3）：任务工作台的唯一 UI 开关。
            // 覆盖在列表顶部（不挤占 ChatList 的 padding）；「移出隐藏」= 收养进列表。
            if (conversation.hidden) {
                HiddenSessionBanner(
                    onUnhide = {
                        vm.setHidden(conversation, false)
                        toaster.show(resources.getString(R.string.chat_hidden_adopted_toast))
                    },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            }
        }

        if (showContextSheet) {
            ChatContextCapacitySheet(
                vm = vm,
                assistantName = assistant.name,
                modelName = currentChatModel?.displayName.orEmpty(),
                contextUsage = contextUsage,
                onCompress = {
                    showContextSheet = false
                    showCompressDialog = true
                },
                onDismiss = { showContextSheet = false },
            )
        }

        // 压缩参数对话框：入口有两个（+ 菜单与容量面板），故渲染在页面级
        if (showCompressDialog && conversation.groupChat != null) {
            val summaryModelLabel = setting.resolveCompressionModel(currentChatModel)?.displayName
                ?: stringResource(R.string.group_compress_model_unset)
            val invalidBudgetLabel = stringResource(R.string.group_compress_budget_invalid)
            val minBudgetText = runCatching {
                conversation.groupChat!!.replyPlan().minOf { conversation.resolveGroupMember(setting, it).groupInputLimit(setting) }.toString()
            }.getOrDefault(invalidBudgetLabel)
            GroupCompressionSheet(
                description = stringResource(R.string.group_compress_sheet_info, summaryModelLabel, minBudgetText),
                initialTarget = setting.autoCompressTargetTokens,
                initialRetain = setting.autoCompressRetainPercent,
                onPreview = { retain, keep -> vm.previewCompression(retain, keep) },
                onConfirm = { prompt, target, retain, keep -> vm.handleCompressContext(prompt, target, retain, keep) },
                onDismiss = { showCompressDialog = false },
            )
        } else if (showCompressDialog) {
            CompressContextDialog(
                onDismiss = { showCompressDialog = false },
                onConfirm = { additionalPrompt, targetTokens, retainRatio, keepRecentMessages, continueInNewWindow ->
                    vm.handleCompressContext(
                        additionalPrompt = additionalPrompt,
                        targetTokens = targetTokens,
                        retainRatio = retainRatio,
                        keepRecentMessages = keepRecentMessages,
                        continueInNewWindow = continueInNewWindow,
                    )
                },
                // 阶段 2 范围预览（#2294 R1）：只读切分，与执行同一段代码同窗口口径
                onPreview = { retainRatio, keepRecentMessages ->
                    vm.previewCompression(
                        retainRatio = retainRatio,
                        keepRecentMessages = keepRecentMessages,
                    )
                },
                // 初值取当前设置（与 + 菜单里的入口同一约定）
                initialRetainPercent = setting.autoCompressRetainPercent,
                initialTargetTokens = setting.autoCompressTargetTokens,
                customPresets = setting.compressPresets,
            )
        }

        if (showConfigSheet &&
            (setting.displaySetting.chatInputConfigBox ||
                setting.displaySetting.chatInputInteractionMode == ChatInputInteractionMode.HUB_RING) &&
            conversation.groupChat == null
        ) {
            ChatConfigSheet(
                settings = effectiveSettings,
                searchModel = currentChatModel,
                onFreezeMemory = onFreezeMemory,
                assistant = assistant,
                conversation = conversation,
                vm = vm,
                reasoningSupported = currentChatModel?.abilities?.contains(ModelAbility.REASONING) == true,
                // 联网搜索：开盒后输入栏的搜索图标收起，这里是唯一入口（与输入栏同一套回调）
                enableSearch = effectiveEnableWebSearch,
                onToggleSearch = { enabled ->
                    vm.updateSessionOverrides(conversation) { it.copy(enableWebSearch = enabled) }
                },
                onUpdateSearchService = { vm.selectSearchService(it) },
                onUpdateBuiltInSearch = if (conversation.upstreamConfig != null && conversation.groupChat == null) {
                    { enabled -> vm.setBuiltInSearch(enabled); Unit }
                } else null,
                // 盒内行已经先 onDismiss 再调这些回调：这里只负责打开页面级对话框 / 跳转
                onRequestCompress = { showCompressDialog = true },
                onCreateScheduledTask = {
                    // 新聊天还没落库：先保存再跳，否则创建页按 id 查不到会话、目标预选落空
                    scope.launch {
                        vm.saveConversationNow()
                        navController.navigate(
                            Screen.SettingScheduledTaskCreate(conversationId = conversation.id.toString())
                        )
                    }
                },
                onDismiss = { showConfigSheet = false },
                onEditSystemPrompt = { showSystemPromptSheet = true },
                onEditGoal = { showGoalSheet = true },
            )
        }

        if (showRuntimeConsole) {
            ChatRuntimeConsoleSheet(
                conversation = conversation,
                contextUsage = contextUsage,
                onSelectPermissionMode = { mode -> vm.setPermissionMode(conversation, mode) },
                onInspectPrompt = rememberRuntimeConsoleInspectCallback(vm),
                onDismiss = { showRuntimeConsole = false },
            )
        }

        pendingSlashPermissionUpgrade?.let { target ->
            SessionPermissionUpgradeDialog(
                targetMode = target,
                onConfirm = {
                    pendingSlashPermissionUpgrade = null
                    vm.setPermissionMode(conversation, target)
                    val labelRes = when (target) {
                        SessionPermissionMode.PLAN -> R.string.permission_mode_plan
                        SessionPermissionMode.GUARDED -> R.string.permission_mode_guarded
                        SessionPermissionMode.FULL -> R.string.permission_mode_full
                    }
                    toaster.show(
                        resources.getString(R.string.slash_cmd_permission_switched, resources.getString(labelRes)),
                        type = ToastType.Success,
                    )
                },
                onDismiss = { pendingSlashPermissionUpgrade = null },
            )
        }

        if (showFilesSheet) {
            ChatFilesPickerSheet(
                inputState = inputState,
                setting = effectiveSettings,
                conversation = conversation,
                assistant = assistant,
                effectiveAssistant = effectiveAssistant,
                vm = vm,
                onRequestCompress = { showCompressDialog = true },
                onDismiss = { showFilesSheet = false },
                onCreateScheduledTask = {
                    // 新聊天还没落库：先保存再跳，否则创建页按 id 查不到会话、目标预选落空
                    scope.launch {
                        vm.saveConversationNow()
                        navController.navigate(
                            Screen.SettingScheduledTaskCreate(conversationId = conversation.id.toString())
                        )
                    }
                },
                onEditSystemPrompt = { showSystemPromptSheet = true },
                onEditGoal = { showGoalSheet = true },
            )
        }

        ChatPageIdentityAndMetadataSheets(
            showIdentitySwitcher = showIdentitySwitcher,
            onDismissIdentitySwitcher = { showIdentitySwitcher = false },
            showSystemPromptSheet = showSystemPromptSheet,
            onDismissSystemPromptSheet = { showSystemPromptSheet = false },
            showGoalSheet = showGoalSheet,
            onDismissGoalSheet = { showGoalSheet = false },
            effectiveSettings = effectiveSettings,
            assistant = assistant,
            conversation = conversation,
            currentModel = currentChatModel,
            modelProviderLock = subscriptionProviderLock,
            vm = vm,
            conversationRepo = conversationRepo,
            navController = navController,
        )

        if (showExportSheet) {
            ChatExportSheet(
                visible = showExportSheet,
                onDismissRequest = {
                    // 单纯关闭 = **取消**：清掉待续作（用户可能反悔，不该触发破坏性动作）
                    showExportSheet = false
                    exportThenRegenerateFor = null
                },
                conversation = conversation,
                // 「先导出再移除」时只导**将被移除的下游**（那才是要留存的）；否则导当前全量
                selectedMessages = exportThenRegenerateFor
                    ?.let { conversation.followingMessages(it.id) }
                    ?: conversation.currentMessages,
                // 「先导出再继续」= 破坏性操作前的留存，故要求**真落地**（SAF 另存）。
                // 只有用户真正选定位置并写盘成功才续作 scope B；取消另存 = 不续作
                // （内容已在留存区，见 docs/design/design-export-retention.md §二 决策 1）。
                saveToDocument = exportThenRegenerateFor != null,
                // 本会话导出显示覆盖：写回会话（null = 恢复跟随全局）。只影响本会话的导出渲染。
                onUpdateExportDisplayConfig = { config ->
                    vm.setExportDisplayConfig(conversation, config)
                },
                // 按消息覆盖（多选）：整张 map 替换，空 map = 全部清除
                onUpdateExportDisplayOverrides = { overrides ->
                    vm.setExportDisplayOverrides(conversation, overrides)
                },
                onExported = {
                    exportThenRegenerateFor?.let { pending ->
                        exportThenRegenerateFor = null
                        doRegenerate(pending, ChatService.RegenerateScope.INCLUDE_FOLLOWING)
                    }
                },
            )
        }

        // 重生成 scope 选择（不按角色区分；仅 B 需确认，且提供「导出后继续」）
        regenerateScopeFor?.let { message ->
            RegenerateScopeDialog(
                followingCount = conversation.followingCount(message.id),
                onDismiss = { regenerateScopeFor = null },
                onConfirm = { chosen ->
                    regenerateScopeFor = null
                    doRegenerate(message, chosen)
                },
                onExportThenContinue = {
                    regenerateScopeFor = null
                    // 先打开导出（只含将被移除的下游）；导出成功后由 onExported 续作移除（取消则不续作）
                    exportThenRegenerateFor = message
                    showExportSheet = true
                },
            )
        }

        // 剪枝确认：删除整节点会连子树（全部下游）一起移除且不可恢复
        deleteConfirmFor?.let { message ->
            ChatBranchDeleteDialog(
                pruneCount = conversation.followingCount(message.id),
                onDismiss = { deleteConfirmFor = null },
                onConfirm = {
                    deleteConfirmFor = null
                    vm.deleteMessage(message)
                },
            )
        }

        forkingMessage?.let { target ->
            ForkConversationDialog(
                onDismiss = { forkingMessage = null },
                onFork = { fromLastCheckpoint ->
                    forkingMessage = null
                    forkAt(target, fromLastCheckpoint)
                },
            )
        }

        // 会话树视图（树形分支 P2 §7.3）：缩进树形列表，切换/分叉/剪枝
        if (showTreeSheet) {
            ConversationTreeSheet(
                conversation = conversation,
                sparseTree = treeNodes,
                switching = switchingBranch,
                onDismissRequest = { showTreeSheet = false },
                onSwitchToNode = { nodeId ->
                    if (loadingJob != null) {
                        vm.showEditBlockedWhileGeneratingError()
                    } else {
                        // 面板先留在原地显示切换进度，完成后由上面的 LaunchedEffect 收起并定位
                        pendingTreeSwitchNodeId = nodeId
                        vm.switchMessageBranch(nodeId)
                    }
                },
                onForkBranchAt = { message ->
                    showTreeSheet = false
                    if (loadingJob == null) {
                        vm.forkBranchAtMessage(message)
                    } else {
                        vm.showEditBlockedWhileGeneratingError()
                    }
                },
                onDeleteBranch = { node ->
                    // 剪枝是破坏性操作：关树视图、页面级确认弹窗（计数 = 子树内全部消息）
                    showTreeSheet = false
                    treePruneConfirmFor = node
                },
            )
        }

        // 树视图剪枝确认：节点 + 全部后代（含候选）一并移除且不可恢复
        treePruneConfirmFor?.let { node ->
            val pruneCount = conversation.messageNodes
                .subtreeIdsOf(node.id)
                .sumOf { id -> conversation.messageNodes.first { it.id == id }.messages.size }
            ChatBranchDeleteDialog(
                pruneCount = pruneCount,
                onDismiss = { treePruneConfirmFor = null },
                onConfirm = {
                    treePruneConfirmFor = null
                    vm.pruneNodeSubtree(node)
                },
            )
        }

        pendingCredentialConfirm?.let { (warning, proceed) ->
            ChatCredentialConfirmationDialog(
                warning = warning,
                onDismiss = { pendingCredentialConfirm = null },
                onConfirm = {
                    pendingCredentialConfirm = null
                    proceed()
                },
            )
        }

        imageSearchTargetUrl?.let { targetUrl ->
            val deepSeek = deepSeekImageSearch
            if (deepSeek != null) {
                androidx.compose.runtime.key(targetUrl) {
                    ImageSearchSheet(
                        initialImageUrl = targetUrl,
                        deepSeekOptions = deepSeek,
                        commonOptions = setting.searchCommonOptions,
                        onInsertIntoChat = { formatted ->
                            inputState.appendText(formatted)
                            toaster.show(resources.getString(R.string.image_search_inserted_toast))
                        },
                        onDismiss = { imageSearchTargetUrl = null },
                    )
                }
            }
        }
    }
    }
}
