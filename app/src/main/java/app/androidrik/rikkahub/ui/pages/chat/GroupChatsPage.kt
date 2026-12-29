package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopupAlignment
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopup
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.navigation.navigateToChatPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupChatsPage(vm: GroupChatsVM = koinViewModel()) {
    val navigator = LocalNavController.current
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.group_chats_title)) }, navigationIcon = {
        TextButton(onClick = { navigator.popBackStack() }) { Text(stringResource(R.string.back)) }
    }) }) { padding ->
        GroupChatsContent(
            vm = vm,
            modifier = Modifier.fillMaxSize().padding(padding),
            onOpen = { navigateToChatPage(navigator, it) },
            onDeleted = { deletedId ->
                navigator.replaceDeletedConversationInBackStack(deletedId.toString())
            },
        )
    }
}

/** Shared pager/form for the chat drawer and the existing standalone route. */
@Composable
@OptIn(kotlinx.coroutines.FlowPreview::class)
internal fun GroupChatsContent(
    vm: GroupChatsVM,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    currentId: Uuid? = null,
    onOpen: (Uuid) -> Unit,
    onDeleted: (Uuid) -> Unit = {},
) {
    val settings = LocalSettings.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val groups = vm.conversations.collectAsLazyPagingItems()
    val members by vm.members.collectAsStateWithLifecycle()
    val member by vm.member.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val search = rememberTextFieldState(vm.query.value)
    LaunchedEffect(search) { snapshotFlow { search.text.toString() }.debounce(250).distinctUntilChanged().collect(vm::setQuery) }
    DisposableEffect(search) { onDispose { vm.setQuery(search.text.toString()) } }
    var create by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Conversation?>(null) }
    var deleteTarget by remember { mutableStateOf<Conversation?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val actionFailedMsg = stringResource(R.string.group_chats_action_failed)
    val deletedMsg = stringResource(R.string.group_chats_deleted_toast)
    val duplicatedMsg = stringResource(R.string.group_chat_duplicated_toast)
    val unnamedGroup = stringResource(R.string.group_chats_unnamed)
    fun action(block: suspend () -> Unit) { scope.launch {
        try { block() } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { toaster.show(failure.message ?: actionFailedMsg) }
    } }
    Column(modifier.fillMaxSize()) {
        TextButton(onClick = { create = true }, modifier = Modifier.align(androidx.compose.ui.Alignment.End).testTag("group_create")) { Text(stringResource(R.string.group_chats_create)) }
        OutlinedTextField(state = search, label = { Text(stringResource(R.string.group_chats_search_label)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("group_search"))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = member == null, onClick = { vm.selectMember(null) }, label = { Text(stringResource(R.string.group_chats_filter_all)) })
            members.forEach { option -> FilterChip(selected = member == option.assistantId,
                onClick = { vm.selectMember(option.assistantId) }, label = { Text(option.name) }) }
        }
        if (groups.loadState.refresh is LoadState.Error) {
            TextButton(onClick = { groups.retry() }) { Text(stringResource(R.string.group_chats_load_failed_retry)) }
        } else if (groups.itemCount == 0 && groups.loadState.refresh !is LoadState.Loading) {
            Text(stringResource(R.string.group_chats_empty_hint), Modifier.padding(24.dp))
        }
        key(member, query) {
            val position = remember { vm.scrollPosition(query, member) }
            val listState = rememberLazyListState(position.first, position.second)
            LaunchedEffect(listState) {
                snapshotFlow { if (listState.isScrollInProgress) null else listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                    .distinctUntilChanged().collect { it?.let { (index, offset) -> vm.saveScrollPosition(query, member, index, offset) } }
            }
            DisposableEffect(listState) { onDispose {
                vm.saveScrollPosition(query, member, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            } }
            LazyColumn(state = listState, modifier = Modifier.weight(1f).testTag("group_list"), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(groups.itemCount, key = groups.itemKey { it.id }) { index -> groups[index]?.let { conversation ->
                    var menu by remember { mutableStateOf(false) }
                    ListItem(modifier = Modifier.testTag("group_row_${conversation.id}").clickable { onOpen(conversation.id) },
                        colors = ListItemDefaults.colors(containerColor = when {
                            conversation.id == currentId -> MaterialTheme.colorScheme.secondaryContainer
                            compact -> Color.Transparent
                            else -> MaterialTheme.colorScheme.surface
                        }),
                        headlineContent = { Text(conversation.title.ifBlank { stringResource(R.string.group_chats_unnamed) }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Column {
                            val memberCount = conversation.groupChat?.members?.size ?: 0
                            Text(
                                stringResource(
                                    if (conversation.isPinned) R.string.group_chats_meta_members_pinned else R.string.group_chats_meta_members,
                                    memberCount,
                                )
                            )
                            val memberNames = conversation.groupChat?.members.orEmpty().map { entry ->
                                settings.assistants.find { it.id == entry.assistantId }?.name?.ifBlank { entry.name }
                                    ?: stringResource(R.string.group_chats_member_deleted, entry.name)
                            }.joinToString(", ")
                            Text(memberNames, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        } }, trailingContent = { if (compact) Box {
                            TextButton(onClick = { menu = true }) { Text(stringResource(R.string.group_chats_action_more)) }
                            ExpressivePopup(
                                expanded = menu,
                                onDismissRequest = { menu = false },
                                alignment = ExpressivePopupAlignment.End,
                            ) {
                                DropdownMenuItem(text = { Text(stringResource(if (conversation.isPinned) R.string.group_chats_action_unpin else R.string.group_chats_action_pin)) }, onClick = { menu = false; action { vm.pin(conversation.id) } })
                                DropdownMenuItem(text = { Text(stringResource(R.string.group_chats_action_details)) }, onClick = { menu = false; action { detail = vm.load(conversation.id) } })
                                DropdownMenuItem(text = { Text(stringResource(R.string.group_chats_action_duplicate)) }, onClick = {
                                    menu = false
                                    action {
                                        val duplicatedId = vm.duplicate(conversation.id)
                                        toaster.show(duplicatedMsg)
                                        onOpen(duplicatedId)
                                    }
                                })
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.chat_page_delete), color = MaterialTheme.colorScheme.error) },
                                    modifier = Modifier.testTag("group_delete_${conversation.id}"),
                                    onClick = { menu = false; deleteTarget = conversation },
                                )
                            }
                        } else Row {
                            TextButton(onClick = { action { vm.pin(conversation.id) } }) { Text(stringResource(if (conversation.isPinned) R.string.group_chats_action_unpin else R.string.group_chats_action_pin)) }
                            TextButton(onClick = { action { detail = vm.load(conversation.id) } }) { Text(stringResource(R.string.group_chats_action_details)) }
                            TextButton(onClick = {
                                action {
                                    val duplicatedId = vm.duplicate(conversation.id)
                                    toaster.show(duplicatedMsg)
                                    onOpen(duplicatedId)
                                }
                            }) { Text(stringResource(R.string.group_chats_action_duplicate)) }
                            TextButton(
                                onClick = { deleteTarget = conversation },
                                modifier = Modifier.testTag("group_delete_${conversation.id}"),
                            ) { Text(stringResource(R.string.chat_page_delete), color = MaterialTheme.colorScheme.error) }
                        } })
                } }
                if (groups.loadState.append is LoadState.Loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (groups.loadState.append is LoadState.Error) item { TextButton(onClick = { groups.retry() }) { Text(stringResource(R.string.group_chats_load_more_failed)) } }
            }
        }
    }
    if (create) GroupChatSheet(
        assistants = settings.assistants,
        initial = null,
        onDismiss = { create = false },
        onSave = { title, config ->
            val id = vm.create(title, config)
            onOpen(id)
        },
        templates = settings.groupTemplates,
        onSaveTemplate = vm::saveTemplate,
        onRenameTemplate = vm::renameTemplate,
        onDeleteTemplate = vm::deleteTemplate,
    )
    detail?.let { conversation ->
        GroupChatSheet(
            assistants = settings.assistants,
            initial = conversation.groupChat,
            initialTitle = conversation.title,
            onDismiss = { detail = null },
            onSave = { title, config -> vm.update(conversation.id, title, config) },
            onDelete = {
                vm.delete(conversation.id)
                detail = null
                toaster.show(deletedMsg)
                onDeleted(conversation.id)
            },
            templates = settings.groupTemplates,
            onSaveTemplate = vm::saveTemplate,
            onRenameTemplate = vm::renameTemplate,
            onDeleteTemplate = vm::deleteTemplate,
        )
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!deleting) deleteTarget = null },
            title = { Text(stringResource(R.string.group_chats_delete_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.group_chats_delete_confirm_message,
                        target.title.ifBlank { unnamedGroup },
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        val targetToDelete = target
                        deleteTarget = null
                        deleting = true
                        action {
                            try {
                                vm.delete(targetToDelete.id)
                                if (detail?.id == targetToDelete.id) detail = null
                                toaster.show(deletedMsg)
                                onDeleted(targetToDelete.id)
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
