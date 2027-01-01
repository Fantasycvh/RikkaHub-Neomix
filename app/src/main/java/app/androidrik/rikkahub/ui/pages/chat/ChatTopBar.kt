package app.androidrik.rikkahub.ui.pages.chat

// 批次 7 拆出：TopBar + ContextUsageReadout 自 ChatPage.kt 拆出（同包，private→internal）

import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinTextSize
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.layout.Arrangement
import app.androidrik.rikkahub.ui.theme.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.TopBarChromeStyle
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.datastore.getCurrentChatModel
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.ui.components.ai.ContextUsage
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.components.haze.TopBarCapsule
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopup
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopupAlignment
import app.androidrik.rikkahub.ui.components.haze.liquidGlassChromeEffect
import app.androidrik.rikkahub.ui.components.motion.rememberSystemReduceMotion
import app.androidrik.rikkahub.ui.hooks.EditStateContent
import app.androidrik.rikkahub.ui.hooks.useEditState
import app.androidrik.rikkahub.ui.pages.taskcenter.ConversationTasksSheet
import app.androidrik.rikkahub.utils.CONTEXT_USAGE_WARNING_RATIO
import app.androidrik.rikkahub.utils.formatContextLength
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ListTree
import com.dokar.sonner.ToastType
import dev.chrisbanes.haze.HazeState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.LeftToRightListBullet
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.Menu03
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Share01

/**
 * 标题旁的上下文占用读数：状态点 + `已用/上限（余 X）`。
 *
 * 与输入栏指示器**分工**：这里给精确数字、那里只给状态（2026-10-02 决定）。
 * 颜色落在状态点、常态浅蓝，达共用的警戒阈值（[CONTEXT_USAGE_WARNING_RATIO]）才切红。
 * 读数不可省略（左侧助手/模型名可省略）。
 */
@Composable
internal fun ContextUsageReadout(
    usedTokens: Int,
    windowTokens: Int,
) {
    val fraction = if (windowTokens > 0) (usedTokens.toFloat() / windowTokens).coerceIn(0f, 1f) else 0f
    val isWarning = windowTokens > 0 && fraction >= CONTEXT_USAGE_WARNING_RATIO
    val remaining = (windowTokens - usedTokens).coerceAtLeast(0)
    val isEngineering = LocalComponentStyle.current.chrome == ChromeStyle.ENGINEERING
    val rowModifier = if (isEngineering) {
        val frameShape = appSkinRoundedShape(4f)
        Modifier
            .padding(start = 6.dp)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, frameShape)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    } else {
        Modifier.padding(start = 6.dp)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = rowModifier,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (isWarning) MaterialTheme.colorScheme.error else ContextStatusDotNormal),
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(
                R.string.context_capacity_titlebar_readout,
                formatContextLength(usedTokens),
                formatContextLength(windowTokens),
                formatContextLength(remaining),
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (isWarning) MaterialTheme.colorScheme.error else LocalContentColor.current.copy(0.65f),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = appSkinTextSize(11.sp)),
        )
    }
}

@Composable
internal fun TopBar(
    settings: Settings,
    conversation: Conversation,
    contextUsage: ContextUsage,
    drawerOpen: Boolean,
    onOpenDrawer: () -> Unit,
    bigScreen: Boolean,
    previewMode: Boolean,
    hazeState: HazeState,
    glassHazeState: HazeState,
    showCapsuleBackground: Boolean,
    onClickMenu: () -> Unit,
    onShowTreeView: () -> Unit,
    onNewChat: () -> Unit,
    onExport: () -> Unit,
    onUpdateTitle: (String) -> Unit,
    onOpenIdentitySwitcher: () -> Unit = {},
    onCreateGroup: () -> Unit = {},
    onGroupDetails: () -> Unit = {},
    onDuplicateGroup: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    showDrawerButton: Boolean = !bigScreen,
    onOpenWorkspaceFiles: (() -> Unit)? = null,
    onOpenRuntimeConsole: (() -> Unit)? = null,
    /** 角色扮演沉浸舞台：顶栏强制走胶囊形态（按钮各自实色胶囊底，背景原图铺满到状态栏）。 */
    roleplayStage: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var showTasks by remember(conversation.id) { mutableStateOf(false) }
    val titleState = useEditState<String> {
        onUpdateTitle(it)
    }
    val editTitleWarning = stringResource(R.string.chat_page_edit_title_warning)
    val onEditTitleClick: () -> Unit = {
        if (conversation.messageNodes.isNotEmpty()) {
            titleState.open(conversation.title)
        } else {
            toaster.show(editTitleWarning, type = ToastType.Warning)
        }
    }
    // 顶栏 chrome 两套共存（上游 b40d7a273）：CAPSULES 时整条效果让位给浮动胶囊
    val skin = LocalAppSkin.current.skin
    val panel = skin.topBar.panel
    val barShape = panel.shape(RectangleShape, continuous = skin.shapes.continuous)
    val barInk = if (roleplayStage) {
        MaterialTheme.colorScheme.onSurface
    } else {
        panel.ink(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surfaceContainerLow)
    }
    val barBorder = panel.border()
    val capsuleMode = roleplayStage || skin.topBarMode(settings.displaySetting) == TopBarChromeStyle.CAPSULES

    // 右侧操作按钮：FULL_BAR 直挂 actions，CAPSULES 由胶囊包裹（背景随滚动淡入）。
    // 「新聊天」和「本会话任务」可直接点击，其余操作收进「更多」菜单。
    var showMoreMenu by remember { mutableStateOf(false) }
    val topBarActions: @Composable RowScope.() -> Unit = {
        IconButton(onClick = onNewChat) {
            Icon(HugeIcons.MessageAdd01, stringResource(R.string.chat_page_new_chat))
        }
        IconButton(onClick = { onOpenRuntimeConsole?.invoke() ?: run { showTasks = true } }) {
            Icon(HugeIcons.CheckList, stringResource(R.string.chat_runtime_console_title))
        }
        Box {
            IconButton(onClick = { showMoreMenu = !showMoreMenu }) {
                Icon(HugeIcons.MoreVertical, "More")
            }
            ExpressivePopup(
                expanded = showMoreMenu,
                onDismissRequest = { showMoreMenu = false },
                alignment = ExpressivePopupAlignment.End,
                // 顶栏菜单项少、文本短，比 ExpressivePopup 默认的 280dp 再收窄一档
                modifier = Modifier.widthIn(max = 220.dp),
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chat_page_edit_title)) },
                    onClick = {
                        showMoreMenu = false
                        onEditTitleClick()
                    },
                    leadingIcon = {
                        Icon(HugeIcons.PencilEdit01, null)
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chat_page_tree_view)) },
                    onClick = {
                        showMoreMenu = false
                        onShowTreeView()
                    },
                    leadingIcon = {
                        Icon(Lucide.ListTree, null)
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.chat_page_more_menu_options)) },
                    onClick = {
                        showMoreMenu = false
                        onClickMenu()
                    },
                    leadingIcon = {
                        Icon(if (previewMode) HugeIcons.Cancel01 else HugeIcons.LeftToRightListBullet, null)
                    }
                )
                if (conversation.groupChat != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_topbar_group_details)) },
                        onClick = {
                            showMoreMenu = false
                            onGroupDetails()
                        },
                        leadingIcon = { Icon(HugeIcons.Settings03, null) }
                    )
                    if (onDuplicateGroup != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_topbar_duplicate_group)) },
                            onClick = {
                                showMoreMenu = false
                                onDuplicateGroup()
                            },
                            leadingIcon = { Icon(HugeIcons.Copy01, null) }
                        )
                    }
                } else {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_topbar_new_group)) },
                        onClick = {
                            showMoreMenu = false
                            onCreateGroup()
                        },
                        leadingIcon = { Icon(HugeIcons.LookTop, null) }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.common_export)) },
                    onClick = {
                        showMoreMenu = false
                        onExport()
                    },
                    leadingIcon = { Icon(HugeIcons.Share01, null) }
                )
                if (onOpenWorkspaceFiles != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_page_workspace_files)) },
                        onClick = {
                            showMoreMenu = false
                            onOpenWorkspaceFiles()
                        },
                        leadingIcon = { Icon(HugeIcons.Folder01, null) }
                    )
                }
            }
        }
    }

    val chromeStyle = LocalComponentStyle.current.chrome
    val barModifier = Modifier.then(if (!capsuleMode && panel.radiusDp != null) Modifier.clip(barShape) else Modifier).then(
        // 与输入栏同款机制（BackgroundEffectType BLUR/GLASS 二选一）：消费 hazeState
        // （背景 + 穿底内容）——列表经 contentPadding 从顶栏底下穿过，穿过的部分被
        // 实时模糊/玻璃化（上游截图同款效果）。顶栏是悬浮层，采样聊天内容不踩
        // 「blur 容器含可滚动子节点」坑。胶囊档不挂整条效果（按钮各自带胶囊背景）。
        if (settings.displaySetting.enableTopBarBlur && !capsuleMode && panel.background == null) Modifier.liquidGlassChromeEffect(
            hazeState = hazeState,
            effectType = settings.displaySetting.topBarEffectType,
            readabilityMode = settings.displaySetting.liquidGlassReadabilityMode,
        ) else Modifier
    ).then(if (!capsuleMode) Modifier.appSkinPanelBackground(panel, MaterialTheme.colorScheme.surfaceContainerLow, barInk, barShape)
        .then(if (barBorder != null) Modifier.border(barBorder, barShape) else Modifier) else Modifier)
    // The list scrolls under this bar. When blur is off it still needs an opaque backing.
    val solidBar = showCapsuleBackground && !capsuleMode && !settings.displaySetting.enableTopBarBlur &&
        panel.background == null
    val barColors = TopAppBarDefaults.topAppBarColors(
        containerColor = if (solidBar) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent,
        titleContentColor = barInk,
        navigationIconContentColor = barInk,
        actionIconContentColor = barInk,
    )
    val navIconContent: @Composable () -> Unit = {
        if (onBack != null) {
            if (capsuleMode) {
                TopBarCapsule(
                    hazeState = hazeState,
                    displaySetting = settings.displaySetting,
                    showBackground = showCapsuleBackground,
                    forceSolidBackground = roleplayStage,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(HugeIcons.ArrowLeft01, stringResource(R.string.back))
                    }
                }
            } else {
                IconButton(onClick = onBack) {
                    Icon(HugeIcons.ArrowLeft01, stringResource(R.string.back))
                }
            }
        } else if (showDrawerButton) {
            if (capsuleMode) {
                TopBarCapsule(
                    hazeState = hazeState,
                    displaySetting = settings.displaySetting,
                    showBackground = showCapsuleBackground,
                    forceSolidBackground = roleplayStage,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                ) {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(HugeIcons.Menu03, "Messages")
                    }
                }
            } else {
                IconButton(onClick = onOpenDrawer) {
                    Icon(HugeIcons.Menu03, "Messages")
                }
            }
        }
    }
    val centeredIosTitle = !capsuleMode && chromeStyle == ChromeStyle.IOS
    val model = settings.getCurrentChatModel()
    val provider = model?.findProvider(providers = settings.providers, checkOverwrite = false)
    // Capsule paddings also leave too little width for the exact token counts at normal scale.
    val separateUsage = model != null && provider != null && (capsuleMode || LocalDensity.current.fontScale >= 1.3f)
    val reduceMotion = LocalMotionTokens.current.isReduced || rememberSystemReduceMotion()
    val titleSlotContent: @Composable () -> Unit = {
        val onTitleClick: () -> Unit = {
            if (conversation.groupChat != null) onGroupDetails() else onOpenIdentitySwitcher()
        }
        val titleBody: @Composable (Modifier) -> Unit = { bodyModifier ->
            Column(
                modifier = bodyModifier,
                horizontalAlignment = if (centeredIosTitle) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy((panel.gapDp ?: 1f).dp),
            ) {
                val assistant = settings.getCurrentAssistant()
                Text(
                    text = conversation.title.ifBlank { stringResource(R.string.chat_page_new_chat) },
                    maxLines = 1,
                    style = when (chromeStyle) {
                        ChromeStyle.HYPER_OS -> MaterialTheme.typography.titleMedium
                        ChromeStyle.IOS -> MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                        ChromeStyle.ENGINEERING -> MaterialTheme.typography.labelLarge
                        else -> MaterialTheme.typography.bodyMedium
                    },
                    modifier = if (reduceMotion) Modifier else Modifier.basicMarquee(),
                    overflow = TextOverflow.Ellipsis,
                )
                if (model != null && provider != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) }} · ${model.displayName}",
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 1,
                            // 助手/模型可省略，右侧占用读数是精确读数、不可省略
                            modifier = Modifier.weight(1f, fill = false),
                            color = LocalContentColor.current.copy(0.65f),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = appSkinTextSize(11.sp),
                            )
                        )
                        if (!separateUsage) ContextUsageReadout(
                            usedTokens = contextUsage.usedTokens,
                            windowTokens = contextUsage.windowTokens,
                        )
                        if (conversation.groupChat == null &&
                            conversation.permissionMode != app.androidrik.rikkahub.data.model.SessionPermissionMode.GUARDED
                        ) {
                            val mode = conversation.permissionMode
                            val badgeText = if (mode == app.androidrik.rikkahub.data.model.SessionPermissionMode.PLAN) {
                                stringResource(R.string.permission_mode_badge_plan)
                            } else {
                                stringResource(R.string.permission_mode_badge_full)
                            }
                            Text(
                                text = " · $badgeText",
                                maxLines = 1,
                                color = sessionPermissionModeAccentColor(mode),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = appSkinTextSize(11.sp),
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                }
            }
        }
        if (capsuleMode) {
            TopBarCapsule(
                hazeState = hazeState,
                displaySetting = settings.displaySetting,
                showBackground = showCapsuleBackground,
                forceSolidBackground = roleplayStage,
                contentPadding = PaddingValues(
                    horizontal = (panel.paddingHorizontalDp ?: 14f).dp,
                    vertical = (panel.paddingVerticalDp ?: 6f).dp,
                ),
                onClick = onTitleClick,
                onLongClick = onEditTitleClick,
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                titleBody(Modifier)
            }
        } else {
            Box(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .combinedClickable(
                        onClick = onTitleClick,
                        onLongClick = onEditTitleClick,
                    ),
            ) {
                titleBody(
                    Modifier.padding(
                        horizontal = (panel.paddingHorizontalDp ?: 0f).dp,
                        vertical = (panel.paddingVerticalDp ?: 0f).dp,
                    )
                )
            }
        }
    }
    val actionsSlotContent: @Composable RowScope.() -> Unit = {
        if (capsuleMode) {
            TopBarCapsule(
                hazeState = hazeState,
                displaySetting = settings.displaySetting,
                showBackground = showCapsuleBackground,
                forceSolidBackground = roleplayStage,
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp),
                modifier = Modifier.padding(start = 4.dp, end = 8.dp),
                content = topBarActions,
            )
        } else {
            topBarActions()
        }
    }
    val showBottomRule = !capsuleMode && barBorder == null
    Column(modifier = Modifier.fillMaxWidth()) {
        if (centeredIosTitle) {
            CenterAlignedTopAppBar(
                modifier = barModifier,
                colors = barColors,
                navigationIcon = navIconContent,
                title = titleSlotContent,
                actions = actionsSlotContent,
            )
        } else {
            TopAppBar(
                modifier = barModifier,
                colors = barColors,
                navigationIcon = navIconContent,
                title = titleSlotContent,
                actions = actionsSlotContent,
            )
        }
        if (separateUsage) {
            Surface(
                modifier = if (solidBar) Modifier.fillMaxWidth() else Modifier.align(Alignment.CenterHorizontally),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = if (solidBar) RectangleShape else appSkinRoundedShape(12f),
            ) {
                Box(Modifier.padding(end = 6.dp, bottom = 2.dp), contentAlignment = Alignment.Center) {
                    ContextUsageReadout(contextUsage.usedTokens, contextUsage.windowTokens)
                }
            }
        }
        if (showBottomRule) {
            when (chromeStyle) {
                ChromeStyle.IOS -> HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                ChromeStyle.ENGINEERING -> HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                ChromeStyle.MINIMAL -> HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                ChromeStyle.CLASSIC, ChromeStyle.EXPRESSIVE, ChromeStyle.HYPER_OS -> Unit
            }
        }
    }
    if (showTasks) ConversationTasksSheet(conversation.id) { showTasks = false }
    titleState.EditStateContent { title, onUpdate ->
        AlertDialog(
            onDismissRequest = {
                titleState.dismiss()
            },
            title = {
                Text(stringResource(R.string.chat_page_edit_title))
            },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        titleState.confirm()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        titleState.dismiss()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }
}
