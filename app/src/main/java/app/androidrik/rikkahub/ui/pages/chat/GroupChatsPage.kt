package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupChatsPage(vm: GroupChatsVM = koinViewModel()) {
    val navigator = LocalNavController.current
    val settings = LocalSettings.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val groups = vm.conversations.collectAsLazyPagingItems()
    val members by vm.members.collectAsStateWithLifecycle()
    val member by vm.member.collectAsStateWithLifecycle()
    val search = rememberTextFieldState(vm.query.value)
    LaunchedEffect(search) { snapshotFlow { search.text.toString() }.debounce(250).distinctUntilChanged().collect(vm::setQuery) }
    var create by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Conversation?>(null) }
    fun action(block: suspend () -> Unit) { scope.launch {
        try { block() } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { toaster.show(failure.message ?: "操作失败，请重试") }
    } }
    Scaffold(topBar = { TopAppBar(title = { Text("群聊") }, navigationIcon = {
        TextButton(onClick = { navigator.popBackStack() }) { Text("返回") }
    }, actions = { TextButton(onClick = { create = true }) { Text("新建群聊") } }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(state = search, label = { Text("搜索群名") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("group_search"))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = member == null, onClick = { vm.selectMember(null) }, label = { Text("全部群聊") })
                members.forEach { option -> FilterChip(selected = member == option.assistantId,
                    onClick = { vm.selectMember(option.assistantId) }, label = { Text(option.name) }) }
            }
            if (groups.loadState.refresh is LoadState.Error) {
                TextButton(onClick = { groups.retry() }) { Text("加载失败，点击重试") }
            } else if (groups.itemCount == 0 && groups.loadState.refresh !is LoadState.Loading) {
                Text("没有匹配的群聊。可新建群聊或调整筛选。", Modifier.padding(24.dp))
            }
            key(member, vm.query.collectAsStateWithLifecycle().value) {
                val listState = rememberLazyListState()
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag("group_list"), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(groups.itemCount, key = groups.itemKey { it.id }) { index -> groups[index]?.let { conversation ->
                        ListItem(modifier = Modifier.clickable { navigator.navigate(Screen.Chat(conversation.id.toString())) },
                            headlineContent = { Text(conversation.title.ifBlank { "未命名群聊" }) },
                            supportingContent = { Column {
                                Text("群聊 · ${conversation.groupChat?.members?.size ?: 0} 位成员${if (conversation.isPinned) " · 已置顶" else ""}")
                                Text(conversation.groupChat?.members.orEmpty().joinToString("、") { entry ->
                                    settings.assistants.find { it.id == entry.assistantId }?.name?.ifBlank { entry.name } ?: "${entry.name}（已删除）"
                                })
                            } }, trailingContent = { Row {
                                TextButton(onClick = { action { vm.pin(conversation.id) } }) { Text(if (conversation.isPinned) "取消置顶" else "置顶") }
                                TextButton(onClick = { action { detail = vm.load(conversation.id) } }) { Text("详情") }
                            } })
                    } }
                    if (groups.loadState.append is LoadState.Loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    if (groups.loadState.append is LoadState.Error) item { TextButton(onClick = { groups.retry() }) { Text("加载更多失败，重试") } }
                }
            }
        }
    }
    if (create) GroupChatSheet(settings.assistants, null, onDismiss = { create = false }, onSave = { title, config ->
        val id = vm.create(title, config)
        navigator.navigate(Screen.Chat(id.toString()))
    })
    detail?.let { conversation -> GroupChatSheet(settings.assistants, conversation.groupChat,
        initialTitle = conversation.title, onDismiss = { detail = null }, onSave = { title, config -> vm.update(conversation.id, title, config) }) }
}
