package app.androidrik.rikkahub.ui.pages.home

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.pages.setting.scheduled.ProactiveCenterBell
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.ui.components.ui.AppFloatingToolbar
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.navigation.navigateToChatPage
import app.androidrik.rikkahub.ui.pages.chat.GroupChatSheet
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.ui.theme.LocalMotionTokens
import app.androidrik.rikkahub.ui.theme.isReduced
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.BubbleChat
import me.rerere.hugeicons.stroke.GridView
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.UserCircle
import org.koin.androidx.compose.koinViewModel

internal enum class HomeTab(@StringRes val labelRes: Int, val icon: ImageVector) {
    Conversations(R.string.home_page_tab_conversations, HugeIcons.BubbleChat),
    Assistants(R.string.home_page_tab_assistants, HugeIcons.LookTop),
    Hub(R.string.home_page_tab_hub, HugeIcons.GridView),
    Me(R.string.home_page_tab_me, HugeIcons.UserCircle),
}

internal fun HomeTab.showsNewChatButton(): Boolean =
    this == HomeTab.Conversations || this == HomeTab.Assistants

private val ToolbarClearance = 96.dp

/** IM 模式首页：会话时间流 + 助手网格 + 个人页入口 + 悬浮底栏。 */
@Composable
fun HomePage(vm: HomeVM = koinViewModel()) {
    val navController = LocalNavController.current
    val settings = LocalSettings.current
    val toaster = LocalToaster.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    var tab by rememberSaveable { mutableStateOf(HomeTab.Conversations) }
    var showAssistantPicker by rememberSaveable { mutableStateOf(false) }
    var showCreateGroupSheet by rememberSaveable { mutableStateOf(false) }
    var groupToEdit by androidx.compose.runtime.remember { mutableStateOf<Conversation?>(null) }
    var deleteTarget by androidx.compose.runtime.remember { mutableStateOf<Conversation?>(null) }
    var deleting by androidx.compose.runtime.remember { mutableStateOf(false) }

    val conversations = vm.conversations.collectAsLazyPagingItems()
    val hasGroupChats by vm.hasGroupChats.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val generatingIds by vm.generatingIds.collectAsStateWithLifecycle()
    val activeTaskCount by vm.activeTaskCount.collectAsStateWithLifecycle()
    val todayUsage by vm.todayUsage.collectAsStateWithLifecycle()
    val draftConversationIds by vm.draftConversationIds.collectAsStateWithLifecycle()
    val draftPreviews by vm.draftPreviews.collectAsStateWithLifecycle()

    val conversationListState = rememberLazyListState()
    val assistantGridState = rememberLazyGridState()
    val hubListState = rememberLazyListState()
    val profileListState = rememberLazyListState()
    val deletedGroupMsg = stringResource(R.string.group_chats_deleted_toast)
    val twoPane = isHomeTwoPane()
    val reducedMotion = LocalMotionTokens.current.isReduced

    LaunchedEffect(tab) {
        if (tab == HomeTab.Hub) {
            vm.refreshTodayUsage()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding()) {
                if (tab != HomeTab.Me) {
                    HomeSearchBar(
                        settings = settings,
                        onSearch = { navController.navigate(Screen.MessageSearch) },
                        onProfile = { tab = HomeTab.Me },
                    )
                }
                SectionHeader(
                    title = stringResource(tab.labelRes),
                    actions = {
                        when (tab) {
                            HomeTab.Conversations -> ProactiveCenterBell()
                            HomeTab.Assistants -> IconButton(onClick = { navController.navigate(Screen.Assistant) }) {
                                Icon(
                                    imageVector = HugeIcons.Settings03,
                                    contentDescription = stringResource(R.string.assistant_page_title),
                                )
                            }
                            HomeTab.Me -> IconButton(onClick = { navController.navigate(Screen.Setting) }) {
                                Icon(
                                    imageVector = HugeIcons.Settings03,
                                    contentDescription = stringResource(R.string.settings),
                                )
                            }
                            else -> Unit
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
        ) {
            val contentPadding = PaddingValues(
                bottom = innerPadding.calculateBottomPadding() + ToolbarClearance,
            )
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                    else fadeIn() togetherWith fadeOut()
                },
                label = "homeTabContent",
            ) { currentTab ->
                when (currentTab) {
                    HomeTab.Conversations -> HomeConversationsTab(
                        conversations = conversations,
                        hasGroupChats = hasGroupChats,
                        filter = filter,
                        onFilterChange = vm::selectFilter,
                        generatingIds = generatingIds,
                        draftConversationIds = draftConversationIds,
                        draftPreviews = draftPreviews,
                        activeTaskCount = activeTaskCount,
                        showRuntimeCapsule = settings.taskCenterEnabled,
                        onOpenTaskCenter = { navController.navigate(Screen.TaskCenter) },
                        selectedId = if (twoPane && navController.isChatDirectlyOverHome) {
                            navController.currentChat?.id
                        } else {
                            null
                        },
                        settings = settings,
                        listState = conversationListState,
                        contentPadding = contentPadding,
                        onClick = { conv -> navigateToChatPage(navController, conv.id) },
                        onTogglePinned = vm::togglePinned,
                        onRegenerateTitle = { conv ->
                            scope.launch {
                                if (!vm.regenerateTitle(conv)) {
                                    toaster.show(
                                        resources.getString(R.string.error_title_model_unconfigured),
                                        type = ToastType.Warning,
                                    )
                                }
                            }
                        },
                        onOpenGroupDetails = { conv ->
                            scope.launch {
                                vm.loadConversation(conv.id)?.let { groupToEdit = it }
                            }
                        },
                        onRequestDelete = { conv -> deleteTarget = conv },
                    )

                    HomeTab.Assistants -> HomeAssistantsTab(
                        settings = settings,
                        gridState = assistantGridState,
                        contentPadding = contentPadding,
                        onStartChat = { assistant ->
                            navigateToChatPage(navController, assistantId = assistant.id)
                        },
                        onEdit = { assistant ->
                            navController.navigate(Screen.AssistantDetail(assistant.id.toString()))
                        },
                    )

                    HomeTab.Hub -> HomeHubTab(
                        todayUsage = todayUsage,
                        activeTaskCount = activeTaskCount,
                        taskCenterEnabled = settings.taskCenterEnabled,
                        listState = hubListState,
                        contentPadding = contentPadding,
                        onNavigate = { destination -> navController.navigate(destination) },
                    )

                    HomeTab.Me -> ProfilePage(
                        embedded = true,
                        listState = profileListState,
                        contentPadding = contentPadding,
                    )
                }
            }

            AppFloatingToolbar(
                expanded = true,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                HomeTab.entries.forEach { entry ->
                    val selected = tab == entry
                    IconToggleButton(
                        checked = selected,
                        onCheckedChange = { if (it) tab = entry },
                        modifier = Modifier.testTag("home_tab_${entry.name.lowercase()}"),
                    ) {
                        Icon(
                            imageVector = entry.icon,
                            contentDescription = stringResource(entry.labelRes),
                        )
                    }
                }
                AnimatedVisibility(visible = tab.showsNewChatButton()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(4.dp))
                        FilledIconButton(
                            onClick = {
                                if (settings.assistants.size <= 1) {
                                    navigateToChatPage(
                                        navigator = navController,
                                        assistantId = settings.assistants.firstOrNull()?.id,
                                    )
                                } else {
                                    showAssistantPicker = true
                                }
                            },
                            modifier = Modifier.testTag("home_new_chat_button"),
                        ) {
                            Icon(
                                imageVector = HugeIcons.MessageAdd01,
                                contentDescription = stringResource(R.string.chat_page_new_chat),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAssistantPicker) {
        NewChatAssistantSheet(
            settings = settings,
            onSelect = { assistant ->
                showAssistantPicker = false
                navigateToChatPage(navController, assistantId = assistant.id)
            },
            onCreateGroup = {
                showAssistantPicker = false
                showCreateGroupSheet = true
            },
            onDismiss = { showAssistantPicker = false },
        )
    }

    if (showCreateGroupSheet) {
        GroupChatSheet(
            assistants = settings.assistants,
            initial = null,
            onDismiss = { showCreateGroupSheet = false },
            onSave = { title, config ->
                val id = vm.createGroup(title, config)
                showCreateGroupSheet = false
                navigateToChatPage(navController, id)
            },
            templates = settings.groupTemplates,
            onSaveTemplate = vm::saveGroupTemplate,
            onRenameTemplate = vm::renameGroupTemplate,
            onDeleteTemplate = vm::deleteGroupTemplate,
        )
    }

    groupToEdit?.let { group ->
        GroupChatSheet(
            assistants = settings.assistants,
            initial = group.groupChat,
            initialTitle = group.title,
            onDismiss = { groupToEdit = null },
            onSave = { title, config ->
                vm.updateGroup(group.id, title, config)
                groupToEdit = null
            },
            onDelete = {
                vm.deleteConversation(group)
                navController.replaceDeletedConversationInBackStack(group.id.toString())
                groupToEdit = null
                toaster.show(deletedGroupMsg)
            },
            templates = settings.groupTemplates,
            onSaveTemplate = vm::saveGroupTemplate,
            onRenameTemplate = vm::renameGroupTemplate,
            onDeleteTemplate = vm::deleteGroupTemplate,
        )
    }

    deleteTarget?.let { target ->
        val isGroup = target.groupChat != null
        val fallbackTitle = stringResource(if (isGroup) R.string.group_chats_unnamed else R.string.chat_page_new_chat)
        val displayTitle = target.title.ifBlank { fallbackTitle }
        AlertDialog(
            onDismissRequest = { if (!deleting) deleteTarget = null },
            title = {
                Text(
                    stringResource(
                        if (isGroup) R.string.group_chats_delete_confirm_title else R.string.home_page_delete_confirm_title
                    )
                )
            },
            text = {
                Text(
                    stringResource(
                        if (isGroup) R.string.group_chats_delete_confirm_message else R.string.home_page_delete_confirm_message,
                        displayTitle,
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        val toDelete = target
                        deleteTarget = null
                        deleting = true
                        scope.launch {
                            try {
                                vm.deleteConversation(toDelete)
                                navController.replaceDeletedConversationInBackStack(toDelete.id.toString())
                                if (toDelete.groupChat != null) toaster.show(deletedGroupMsg)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                toaster.show(
                                    error.message ?: resources.getString(R.string.group_chats_action_failed),
                                    type = ToastType.Error,
                                )
                            } finally {
                                deleting = false
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.chat_page_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(enabled = !deleting, onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun HomeSearchBar(
    settings: Settings,
    onSearch: () -> Unit,
    onProfile: () -> Unit,
) {
    val chrome = LocalComponentStyle.current.chrome
    val barShape = when (chrome) {
        ChromeStyle.ENGINEERING -> appSkinRoundedShape(6f)
        ChromeStyle.MINIMAL -> appSkinRoundedShape(12f)
        else -> CircleShape
    }
    val border = when (chrome) {
        ChromeStyle.ENGINEERING -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ChromeStyle.MINIMAL -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
        else -> null
    }
    val containerColor = when (chrome) {
        ChromeStyle.ENGINEERING, ChromeStyle.MINIMAL -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val nickname = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) }

    Surface(
        onClick = onSearch,
        shape = barShape,
        color = containerColor,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .heightIn(min = 52.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = HugeIcons.Search01,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.chat_page_search_chats),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            UIAvatar(
                name = nickname,
                value = settings.displaySetting.userAvatar,
                shape = CircleShape,
                onClick = onProfile,
                modifier = Modifier.size(36.dp),
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}
