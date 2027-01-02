package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.scheduled.*
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.assistant.detail.FollowUpPolicyEditor
import app.androidrik.rikkahub.ui.pages.assistant.detail.FollowUpPolicyFields
import app.androidrik.rikkahub.ui.pages.assistant.detail.FollowUpTimeControls
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Full-screen on mobile: the topic and policy controls must stay mounted while the IME moves. */
@Composable
internal fun NaturalContactEditor(
    request: NaturalEditorRequest, entries: List<FollowUpTaskEntry>, onDismiss: () -> Unit, onSaved: () -> Unit,
) {
    val scheduler = koinInject<NaturalContactScheduler>()
    val settings = LocalSettings.current
    val owners = settings.assistants.filter { it.canReceiveNaturalContact() }
    val original = request.original
    var ownerId by remember(request) { mutableStateOf(original?.assistantId?.let { Uuid.parseOrNull(it) }) }
    val owner = owners.firstOrNull { it.id == ownerId }
    var saving by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize().testTag("natural_editor")) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (original == null) "授权自然消息" else "调整自然消息",
                        style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    AppTextButton(onClick = onDismiss, enabled = !saving,
                        modifier = Modifier.testTag("natural_close")) {
                        Text("取消")
                    }
                }
                HorizontalDivider()
                when {
                    settings.pureRequestEnabled -> Unavailable("纯请求模式下无法授权自然消息。")
                    owners.isEmpty() -> Unavailable("请启用一位使用个人条目记忆、非纯请求模式的助手。")
                    owner == null && original != null -> Unavailable("原助手或个人记忆库已不可用，请检查设置。")
                    owner == null -> key("assistants") {
                        ContactSelection(owners, "选择助手", "仅显示已启用个人条目记忆的助手。群聊、全局或共享记忆不能授权。",
                            "natural_owner", { it.id }, { it.centerLabel() }) { ownerId = it.id }
                    }
                    else -> key(owner.id) {
                        ChooseChat(owner, original, entries, scheduler, saving, onSaving = { saving = it },
                            onReset = { ownerId = null }, onSaved = onSaved)
                    }
                }
            }
        }
    }
}

@Composable
private fun Unavailable(text: String) {
    Text(text, Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun <T> ContactSelection(
    rows: List<T>, title: String, note: String, tag: String, id: (T) -> Uuid, label: (T) -> String, select: (T) -> Unit,
) {
    val search = rememberTextFieldState()
    val query = search.text.toString().trim()
    val matching = rows.filter { label(it).contains(query, ignoreCase = true) || id(it).toString().contains(query) }
    var count by remember(query) { mutableIntStateOf(20) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(note, style = MaterialTheme.typography.bodySmall)
        if (rows.size > 6 || query.isNotEmpty()) {
            OutlinedTextField(state = search, modifier = Modifier.fillMaxWidth(), label = { Text("搜索名称或 ID") })
        }
        if (matching.isEmpty()) Text("没有符合条件的选项")
        matching.take(count).forEach { row ->
            OutlinedCard(onClick = { select(row) },
                modifier = Modifier.fillMaxWidth().testTag("${tag}_${id(row)}")) {
                Column(Modifier.padding(14.dp)) {
                    Text(label(row), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    Text("ID · ${id(row).toString().take(8)}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (matching.size > count) AppTextButton(onClick = { count += 20 }) { Text("显示更多") }
    }
}

@Composable
private fun ChooseChat(
    owner: Assistant, original: ScheduledTaskEntity?, entries: List<FollowUpTaskEntry>,
    scheduler: NaturalContactScheduler, saving: Boolean, onSaving: (Boolean) -> Unit,
    onReset: () -> Unit, onSaved: () -> Unit,
) {
    var chats by remember { mutableStateOf<List<Conversation>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(original?.conversationId?.let { Uuid.parseOrNull(it) }) }
    var expected by remember { mutableStateOf(original) }
    LaunchedEffect(owner.id) {
        try {
            chats = scheduler.conversations(owner.id).filter { it.isNaturalTarget(owner.id) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    if (original == null) {
        AppTextButton(onClick = onReset, enabled = !saving) { Text("更换助手或私聊") }
    }
    val options = chats
    val recipient = options?.firstOrNull { it.id == selected }
    when {
        failed -> Unavailable("无法读取私聊，请稍后重试。")
        options == null -> CircularProgressIndicator(Modifier.padding(20.dp))
        options.isEmpty() -> Unavailable("${owner.centerLabel()} 没有可用私聊。请先创建私聊并允许使用记忆。")
        selected == null && original == null -> ContactSelection(options, "选择 ${owner.centerLabel()} 的私聊",
            "每个私聊只保留一份授权；如已有安排，将先展示原授权。", "natural_chat", { it.id },
            { it.title.ifBlank { "未命名私聊" } }) { chat ->
            expected = entries.existingContact(owner.id, chat.id)
            selected = chat.id
        }
        recipient == null -> Unavailable("授权的私聊已失效，请检查会话权限。")
        !saving && expected != entries.existingContact(owner.id, recipient.id) ->
            Unavailable("原授权已变化，请关闭后重新查看。")
        expected?.let { followUpStatus(it) } == FollowUpStatus.RUNNING -> Unavailable("请等待本轮发送结束后再调整。")
        else -> ContactForm(owner, recipient, expected, scheduler, saving, onSaving, onSaved)
    }
}

@Composable
private fun ContactForm(
    owner: Assistant, recipient: Conversation, expected: ScheduledTaskEntity?,
    scheduler: NaturalContactScheduler, saving: Boolean, onSaving: (Boolean) -> Unit, onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val binding = remember(expected) { expected?.memoryFollowUp() }
    val previous = binding?.natural
    val topic = rememberTextFieldState(previous?.topic.orEmpty())
    var style by remember { mutableStateOf(previous?.style ?: NaturalStyle.GREETING) }
    var at by remember {
        mutableLongStateOf(expected?.nextRunAt?.takeIf { it > System.currentTimeMillis() } ?: defaultContactTime())
    }
    var start by remember { mutableIntStateOf(binding?.startHour ?: 9) }
    var end by remember { mutableIntStateOf(binding?.endHour ?: 21) }
    val editor = remember { FollowUpPolicyEditor(expected, binding) }
    var preview by remember { mutableStateOf<ContactPreview?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val review = preview
    key(review != null) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (review == null) "设置自然消息" else "确认授权内容", style = MaterialTheme.typography.titleMedium)
            Text("${owner.centerLabel()} · ${owner.id.toString().take(8)}")
            Text("私聊：${recipient.title.ifBlank { "未命名私聊" }} · ${recipient.id.toString().take(8)}")
            if (previous != null) {
                Text("原授权：${previous.style.label()} · ${previous.topic}。确认替换后原授权失效，新授权立即启用，次数重新计算。",
                    color = MaterialTheme.colorScheme.error)
            }
            Text("发送时，已配置的聊天模型将处理这段私聊的上下文和授权主题。主题不是指令，不额外加载记忆、不调用工具，也不创建记忆待办。",
                style = MaterialTheme.typography.bodyMedium)
            if (review == null) {
                OutlinedTextField(state = topic, modifier = Modifier.fillMaxWidth().testTag("natural_topic"),
                    label = { Text("聊什么（1 至 200 字）") },
                    placeholder = { Text("例如：周末的散步计划") })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NaturalStyle.entries.forEach { option ->
                        FilterChip(style == option, { style = option }, label = { Text(option.label()) },
                            modifier = Modifier.testTag("natural_style_${option.name}"))
                    }
                }
                Text("首次发送时间（未来 90 天内）")
                FollowUpTimeControls(at, !saving, { at = it }, start, end) { a, b -> start = a; end = b }
                FollowUpPolicyFields(editor, at, !saving)
            } else {
                ContactSummary(review)
            }
            Text("仅在允许时段内尝试，避开私聊最近 30 分钟的活跃期。还受全局暂停、冷却和每日额度限制，不保证准时或一定发送。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (review == null) {
                Button(modifier = Modifier.testTag("natural_review"), onClick = {
                    val plan = editor.plan(at)
                    val value = topic.text.toString().trim()
                    error = contactError(value, at, start, end, plan, System.currentTimeMillis())
                    if (error == null) {
                        preview = ContactPreview(NaturalContact(value, style), at, start, end, requireNotNull(plan))
                    }
                }) { Text("核对授权") }
            } else {
                val replace = expected != null
                Button(enabled = !saving,
                    modifier = Modifier.testTag(if (replace) "natural_replace" else "natural_confirm"),
                    onClick = {
                        onSaving(true)
                        error = null
                        scope.launch {
                            try {
                                scheduler.schedule(owner.id, recipient.id, review.contact, review.at,
                                    review.startHour, review.endHour, review.plan.policy,
                                    review.plan.expiresAt, expected)
                                toaster.show("已授权自然消息")
                                onSaved()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error = e.message ?: "无法保存，请检查私聊与授权设置。" }
                            finally { onSaving(false) }
                        }
                    },
                ) { Text(if (replace) "确认替换并重新授权" else "确认授权发送") }
                AppTextButton(enabled = !saving, onClick = { preview = null; error = null }) { Text("返回修改") }
            }
        }
    }
}

@Composable
private fun ContactSummary(review: ContactPreview) {
    val policy = review.plan.policy
    val next = if (review.startHour > review.endHour) "次日" else ""
    Text("${review.contact.style.label()} · ${review.contact.topic}")
    Text("首次：${formatDateTime(review.at)} · 本地时间")
    Text("允许时段：${review.startHour}:00 至 $next${review.endHour}:00")
    Text(if (policy == null) "仅发送一次，首次计划时间后 48 小时到期。"
        else "含首次最多 ${policy.maxAttempts} 次，基础间隔 ${policy.intervalHours} 小时。未回复会降频，最长为基础间隔的 4 倍。")
    Text("到期时间：${formatDateTime(review.expiresAt)}。可在主动消息中心暂停或终止。")
}
