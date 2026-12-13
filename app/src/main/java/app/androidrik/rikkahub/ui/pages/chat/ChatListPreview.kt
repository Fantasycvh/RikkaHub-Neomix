package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.prompts.compactionCheckpointBody
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.ui.components.haze.hazeSourceCompat
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.utils.plus
import dev.chrisbanes.haze.HazeState
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import kotlinx.datetime.toJavaLocalDateTime
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Archive02
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Search01

/** 预览检查点卡片的时间列格式（native 摘要是 Instant，导入检查点是 kotlinx LocalDateTime，统一转 java.time 格式化） */
private val PreviewCheckpointTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 概览卡交给 `Text` 的字符串上限。
 *
 * 判据：`maxLines` 只决定「显示几行」，**不省**排版成本——文本排版要先对整段字符串做
 * span 解析与断行扫描，才知道第一行断在哪；几万字的回复每滑进一张卡片，主线程就要扫一遍
 * 全文，这是长对话概览滑动卡顿的主因。显示前截断到这里即可：一行实际只要几十字，
 * 300 是给宽屏/小字号留的余量；搜索匹配仍用全文（见 `ChatListPreview` 的后台过滤与
 * `extractMatchingSnippet`）。
 */
private const val PreviewCardMaxLength = 300

/**
 * 提取包含搜索词的文本片段，确保匹配词在开头可见
 */
private fun extractMatchingSnippet(
    text: String,
    query: String
): String {
    if (query.isBlank()) {
        return text
    }

    val matchIndex = text.indexOf(query, ignoreCase = true)
    if (matchIndex == -1) {
        return text
    }

    // 直接从匹配词开始显示，确保匹配词在最前面
    val snippet = text.substring(matchIndex)

    // 只在前面有内容时添加省略号
    return if (matchIndex > 0) {
        "...$snippet"
    } else {
        snippet
    }
}

private fun buildHighlightedText(
    text: String,
    query: String,
    highlightColor: Color
): AnnotatedString {
    if (query.isBlank()) {
        return AnnotatedString(text)
    }

    return buildAnnotatedString {
        var startIndex = 0
        var index = text.indexOf(query, startIndex, ignoreCase = true)

        while (index >= 0) {
            // 添加高亮前的文本
            append(text.substring(startIndex, index))

            // 添加高亮文本
            withStyle(
                style = SpanStyle(
                    background = highlightColor,
                    color = Color.Black
                )
            ) {
                append(text.substring(index, index + query.length))
            }

            startIndex = index + query.length
            index = text.indexOf(query, startIndex, ignoreCase = true)
        }

        // 添加剩余文本
        if (startIndex < text.length) {
            append(text.substring(startIndex))
        }
    }
}

@Composable
internal fun ChatListPreview(
    innerPadding: PaddingValues,
    conversation: Conversation,
    settings: Settings,
    hazeState: HazeState,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onJumpToMessage: (MessageNode) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }

    // 搜索词变化时把预览列表拉回顶部（上游 5863c4e4c 残件）：过滤结果换了以后，旧滚动位置
    // 可能停在很深处，命中项在视口外，用户只能手动往回滚。结果由后台异步算出，先滚到顶
    // 再逐帧填充也能看到第一条命中。
    val listState = rememberLazyListState()
    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotBlank()) listState.scrollToItem(0)
    }

    // 过滤消息（跳转按**节点**解析，不再携带完整列表下标——压缩折叠态两套下标空间不可混用）。
    //
    // 搜索要对每条消息 `toText()`（拼接全部文本 part）后做全文匹配：长对话 × 长回复是
    // O(节点数 × 全文) 的主线程工作，而生成中每个 chunk 都会改 `messageNodes`。
    // 关键词非空时挪到后台线程算，并用 `conflate` 丢掉中间状态——只算最新的节点列表 + 关键词；
    // 空关键词不需要过滤（旧行为就是原列表，也省一次后台往返），那条路不进后台。
    // 已有结果在最新一次算完前继续沿用（不闪空）；首次为 null 时列表短暂为空一帧，可接受。
    // `messageNodes` 是普通参数（不是 State），要经 `rememberUpdatedState` 包一层才能在
    // `snapshotFlow` 里被观察到；`searchQuery` 本身就是 State，直接读即可。
    val previewNodes by rememberUpdatedState(conversation.messageNodes)
    val searchMatchedIds by produceState<Set<Uuid>?>(initialValue = null) {
        snapshotFlow { previewNodes to searchQuery }
            .conflate()
            .collect { (nodes, query) ->
                if (query.isBlank()) return@collect
                value = withContext(Dispatchers.Default) {
                    nodes.filter { node ->
                        node.currentMessage.toText().contains(query, ignoreCase = true)
                    }.map { it.id }.toSet()
                }
            }
    }

    // 预览条目 = 消息节点 + 压缩检查点卡片（移植上游 63a5192d8「消息概览标出压缩点」）。
    // 本仓检查点有两个来源，与上游（检查点本身是消息节点）不同：
    // - native 压缩：摘要是独立 CompressionSummary 而非消息节点，预览里完全不可见——
    //   在保留窗口第一个节点前插入标记卡片（boundaryNodeId 指向最后一个被排除的节点）；
    //   边界节点未加载（稀疏模式）或边界本身是导入检查点（已自有卡片）时不插。
    // - 导入检查点：本身就是持久化消息节点（isContextCheckpoint），包装为卡片而非
    //   原始标签文本气泡，跳转目标是自己。
    val activeCheckpoint = conversation.activeCompression()
    val nodes = conversation.messageNodes
    val fullEntries = buildList {
        var nativeMarkerInserted = false
        nodes.forEachIndexed { index, node ->
            val isImportedCheckpoint = node.currentMessage.isContextCheckpoint
            val checkpoint = activeCheckpoint
            if (!isImportedCheckpoint && !nativeMarkerInserted && checkpoint != null) {
                val boundaryId = checkpoint.boundaryNodeId
                if (boundaryId != null && node.id.toString() == boundaryId) {
                    val jumpTo = nodes.getOrNull(index + 1)
                    if (jumpTo != null) {
                        add(
                            PreviewEntry.Checkpoint(
                                jumpTo = jumpTo,
                                messageCount = checkpoint.messageCount,
                                snippet = checkpoint.content,
                                timeText = PreviewCheckpointTimeFormatter
                                    .withZone(ZoneId.systemDefault())
                                    .format(checkpoint.createdAt),
                                id = "summary-${checkpoint.id}",
                            )
                        )
                        nativeMarkerInserted = true
                    }
                }
            }
            if (isImportedCheckpoint) {
                add(
                    PreviewEntry.Checkpoint(
                        jumpTo = node,
                        // 根检查点（「压缩后在新会话继续」）前面没有节点，沿用迁移过来的累计条数；
                        // 其余按预览同款扁平序统计，与主聊天列表 pathNodes 口径一致即可
                        messageCount = if (node.parentId == null) {
                            activeCheckpoint?.messageCount ?: 0
                        } else {
                            nodes.takeWhile { it.id != node.id }
                                .count { !it.currentMessage.isContextCheckpoint }
                        },
                        snippet = compactionCheckpointBody(node.currentMessage.toText()),
                        timeText = node.currentMessage.createdAt
                            .toJavaLocalDateTime()
                            .format(PreviewCheckpointTimeFormatter),
                        id = "node-${node.id}",
                    )
                )
            } else {
                add(PreviewEntry.Message(node))
            }
        }
    }
    // 查询为空 = 结构标注全显示；非空 = 摘要入搜索——节点按后台全文匹配的 id 集，
    // 检查点卡片按摘要正文命中（导入检查点的正文已剥前导语与标签）。
    val previewEntries: List<PreviewEntry> =
        if (searchQuery.isBlank()) {
            fullEntries
        } else {
            val matched = searchMatchedIds
            fullEntries.filter { entry ->
                when (entry) {
                    is PreviewEntry.Message -> matched?.contains(entry.node.id) == true
                    is PreviewEntry.Checkpoint -> entry.snippet.contains(searchQuery, ignoreCase = true)
                }
            }
        }

    // 与 ChatListNormal 统一：列表全尺寸延伸到顶栏底下（contentPadding 穿底），
    // 搜索框悬浮在顶栏下缘（自带底色保证从内容上滚过时可读）
    Box(
        modifier = Modifier
            .fillMaxSize()
            .hazeSourceCompat(state = hazeState),
    ) {
        // 消息预览
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(16.dp) +
                // 顶栏 + 悬浮搜索框高度（singleLine 输入框 56dp + 上下 8dp = 72dp）
                PaddingValues(top = innerPadding.calculateTopPadding() + 72.dp) +
                PaddingValues(bottom = 32.dp + innerPadding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize(),
        ) {
            items(
                items = previewEntries,
                key = { it.stableKey },
            ) { entry ->
                when (entry) {
                    is PreviewEntry.Checkpoint -> {
                        PreviewCheckpointCard(
                            entry = entry,
                            query = searchQuery,
                            onJumpToMessage = onJumpToMessage,
                        )
                    }
                    is PreviewEntry.Message -> {
                        val node = entry.node
                        val message = node.currentMessage
                        val isUser = message.role == app.androidrik.ai.core.MessageRole.USER
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (!isUser) Modifier.padding(end = 24.dp) else Modifier
                                ),
                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                        ) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clickable {
                                            onJumpToMessage(node)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val highlightColor = MaterialTheme.colorScheme.tertiaryContainer
                                    val highlightedText = remember(searchQuery, message) {
                                        val fullText = message.toText().trim().ifBlank { "[...]" }
                                        // 匹配在全文里找（片段从命中处开始），交给 Text 的字符串只留前
                                        // PreviewCardMaxLength 个字符：maxLines 只裁显示，不省排版的
                                        // span 解析/断行扫描，长回复每滑进一张卡片都要主线程扫全文。
                                        val messageText = extractMatchingSnippet(
                                            text = fullText,
                                            query = searchQuery
                                        ).take(PreviewCardMaxLength)
                                        buildHighlightedText(
                                            text = messageText,
                                            query = searchQuery,
                                            highlightColor = highlightColor
                                        )
                                    }
                                    Text(
                                        text = highlightedText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 搜索框：悬浮在顶栏下缘（Box 第二子元素叠在列表上），自带底色
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = innerPadding.calculateTopPadding())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            placeholder = { Text(stringResource(R.string.history_page_search)) },
            leadingIcon = {
                Icon(
                    imageVector = HugeIcons.Search01,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            imageVector = HugeIcons.Cancel01,
                            contentDescription = "Clear",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            },
            singleLine = true,
            shape = CircleShape,
            maxLines = 1,
        )
    }
}

/** 预览条目：普通消息节点卡片，或压缩检查点卡片（移植上游 63a5192d8，摘要入概览搜索）。 */
private sealed interface PreviewEntry {
    /** 稳定 key（Lazy item 复用依据，禁内容哈希） */
    val stableKey: String

    data class Message(
        val node: MessageNode,
    ) : PreviewEntry {
        override val stableKey: String get() = node.id.toString()
    }

    data class Checkpoint(
        /** 点击跳转目标：native = 保留窗口第一个节点，导入 = 检查点节点自身 */
        val jumpTo: MessageNode,
        val messageCount: Int,
        /** 摘要正文（已剥前导语与 <compressed-summary> 标签），参与概览搜索 */
        val snippet: String,
        /** 预格式化的时间列文本（构建条目时算好，组合期零解析） */
        val timeText: String,
        /** 稳定 key 来源：summary-<DB id> / node-<节点 id> */
        val id: String,
    ) : PreviewEntry {
        override val stableKey: String get() = "preview-checkpoint-$id"
    }
}

/**
 * 预览中的压缩检查点卡片：用容器色 + 图标与普通对话气泡区分，一眼看出上下文
 * 从哪里开始被摘要替代（对齐上游 PreviewCheckpointCard 的视觉设计）。
 */
@Composable
private fun PreviewCheckpointCard(
    entry: PreviewEntry.Checkpoint,
    query: String,
    onJumpToMessage: (MessageNode) -> Unit,
) {
    // remember 计算块里不能读 Composable 属性（MaterialTheme.colorScheme 是 Composable getter），先在组合期取出
    val snippetColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
    Surface(
        onClick = { onJumpToMessage(entry.jumpTo) },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = HugeIcons.Archive02,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.compaction_row_title, entry.messageCount),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = entry.timeText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
            if (entry.snippet.isNotBlank()) {
                val snippet = remember(entry.snippet, query) {
                    buildHighlightedText(
                        text = entry.snippet,
                        query = query,
                        highlightColor = snippetColor,
                    )
                }
                Text(
                    text = snippet,
                    style = MaterialTheme.typography.bodyMedium,
                    color = snippetColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
