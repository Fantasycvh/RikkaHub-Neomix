package app.androidrik.rikkahub.ui.pages.promptinspect

import me.rerere.hugeicons.stroke.GitCompare
import app.androidrik.rikkahub.data.ai.diagnosePrefixDivergence
import app.androidrik.rikkahub.data.ai.PromptDebugState
import app.androidrik.rikkahub.data.ai.PurgeObservationStore
import app.androidrik.rikkahub.data.ai.PrefixDivergence
import app.androidrik.rikkahub.data.ai.PromptSegmentStability
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.PromptSegment
import app.androidrik.rikkahub.data.ai.PromptSegmentKind
import app.androidrik.rikkahub.data.ai.PromptSegmentLocation
import app.androidrik.rikkahub.data.ai.PromptSegmentOrigin
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.ScrollJumperBar
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.JetbrainsMono
import app.androidrik.rikkahub.utils.plus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert02
import me.rerere.hugeicons.stroke.ChartLineData01
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.Tools
import org.koin.androidx.compose.koinViewModel

@Composable
fun PromptInspectPage(
    conversationId: String,
    vm: PromptInspectVM = koinViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberLazyListState()
    val itemCount by remember(listState) { derivedStateOf { listState.layoutInfo.totalItemsCount } }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val navController = LocalNavController.current

    LaunchedEffect(conversationId) {
        vm.load(conversationId)
    }

    // 滚动结束后 1.5s 隐藏跳转条（与 ChatList 同款节奏）
    var isRecentScroll by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) {
        isRecentScroll = true
        delay(1500)
        isRecentScroll = false
    }

    // 段落下标 = 概览(0) + 缓存提示(1) + 分叉诊断(2) + 净化 dry-run(3) + 目录(4) 之后的第 n 项 ⇒ n + SEGMENT_OFFSET。
    // 注意：这些全是 `item {}` 槽位，即使内容 compose 为空也**仍然占位**，
    // 所以偏移是常量、不随是否渲染而变化（目录卡在段数 ≤1 时返回空，同样占位）。
    val segmentOffset = 4

    Box(modifier = Modifier.fillMaxSize()) {
        GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.prompt_inspect_title)) },
                    navigationIcon = { BackButton() },
                    scrollBehavior = scrollBehavior,
                    colors = pageGlassTopBarColors(CustomColors.topBarColors),
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor,
        ) { innerPadding ->
            val inspection = state.inspection
            when {
                state.loading -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator()
                    // ③ 首屏骨架：不等组装/分词，先把已知的条数显示出来
                    state.headerMessageCount?.let { count ->
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.prompt_inspect_loaded_count, count),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                inspection == null -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = HugeIcons.Alert02,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.prompt_inspect_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = innerPadding + PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item { SummaryCard(inspection) }
                    item { PrefixCacheHint(inspection) }
                    item { DivergenceDiagnosisCard(conversationId) }
                    item { PurgeDryRunCard(conversationId) }
                    item { SegmentIndexCard(inspection, segmentOffset) {
                        scope.launch { listState.animateScrollToItem(it) }
                    } }
                    // 目录卡恒存在 ⇒ 段落下标 = 目录之后 + n，偏移即 4
                    itemsIndexed(
                        items = inspection.segments,
                        key = { index, _ -> index },
                    ) { index, segment ->
                        SegmentCard(
                            index = index,
                            segment = segment,
                            debugKey = conversationId,
                            onCopyContent = {
                                copyToClipboard(context, segment.content)
                                toaster.show(resources.getString(R.string.prompt_inspect_copied))
                            },
                            onCopyWithHeader = {
                                copyToClipboard(context, segmentClipboardText(index, segment))
                                toaster.show(resources.getString(R.string.prompt_inspect_copied))
                            },
                            onShare = { shareText(context, segmentClipboardText(index, segment)) },
                            onJumpToEntry = segment.source?.let { source ->
                                {
                                    // Tier 4：跳到产出该段的条目编辑处（预设详情 / 世界书详情）。
                                    // 用 navigate 而非 popBackStack —— 预览页留在返回栈里，
                                    // 用户改完条目按返回即回到预览继续看。
                                    navController.navigate(
                                        Screen.PromptEntryTarget(
                                            containerId = source.containerId,
                                            entryId = source.entryId,
                                            lorebook = source.origin == PromptSegmentOrigin.LOREBOOK,
                                        )
                                    )
                                }
                            },
                        )
                    }
                    item { LegendCard() }
                }
            }
        }

        // 段卡可以高到几十屏（system 段含全部工具 schema），跳转条是必需的。
        // 与聊天页一致：只在**刚滚动过**时浮现，静止 1.5s 后隐去——常显会压住正文。
        ScrollJumperBar(
            show = isRecentScroll && !listState.isScrollInProgress && state.inspection != null,
            // 靠右：正文满宽，靠左会叠在文字上（聊天页靠左是因为消息本身左右留白）
            onLeft = false,
            scope = scope,
            state = listState,
            itemLabel = if (state.inspection != null) {
                "${listState.firstVisibleItemIndex + 1}/$itemCount"
            } else null,
        )
    }
}

private fun copyToClipboard(context: android.content.Context, text: String) {
    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("prompt", text))
}

private fun shareText(context: android.content.Context, text: String) {
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_TEXT, text)
    }
    context.startActivity(android.content.Intent.createChooser(intent, null))
}

/** 复制带表头（段号/来源/角色/token），便于贴到论坛或对比工具里时仍能对上来源。 */
private fun segmentClipboardText(index: Int, segment: PromptSegment): String =
    "#${index + 1} ${segment.label} [${segment.role}, ≈${segment.tokens}]\n\n${segment.content}"

@Composable
private fun SummaryCard(inspection: app.androidrik.rikkahub.data.ai.PromptInspection) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.prompt_inspect_summary),
                style = MaterialTheme.typography.titleSmallEmphasized,
            )
            if (inspection.omittedTransformers.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.prompt_inspect_omitted_transformers,
                        inspection.omittedTransformers.joinToString(", "),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MetaRow(
                label = stringResource(R.string.prompt_inspect_segments),
                value = inspection.segments.size.toString(),
            )
            MetaRow(
                label = stringResource(R.string.prompt_inspect_estimated_tokens),
                value = "≈ ${inspection.totalTokens}",
            )
            // 渐进式渲染：先出近似计数，精确 BPE 算完会自动刷新；标出来避免被当成精确值
            if (inspection.segments.any { it.tokensApproximate }) {
                Text(
                    text = stringResource(R.string.prompt_inspect_counting_precise),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MetaRow(
                label = stringResource(R.string.prompt_inspect_message_count_label),
                value = stringResource(
                    R.string.prompt_inspect_message_count,
                    inspection.sentHistoryCount,
                    inspection.totalMessageCount,
                ),
            )
            if (inspection.contextMessageLimit > 0) {
                MetaRow(
                    label = stringResource(R.string.prompt_inspect_context_limit),
                    value = inspection.contextMessageLimit.toString(),
                )
            }
            // 缓存稳定性分组（stable/turn/event）：一眼看出「哪些内容每轮都在变」
            val byStability = inspection.segments.groupBy { it.stability }
            fun tokensOf(s: PromptSegmentStability) =
                byStability[s]?.sumOf { it.tokens } ?: 0
            MetaRow(
                label = stringResource(R.string.prompt_inspect_stability),
                value = stringResource(
                    R.string.prompt_inspect_stability_values,
                    tokensOf(PromptSegmentStability.STABLE),
                    tokensOf(PromptSegmentStability.EVENT),
                    tokensOf(PromptSegmentStability.TURN),
                ),
            )
        }
    }
}

/**
 * 段落目录：一行一段（有界高度内滚动），点按跳到该段。
 *
 * 为什么需要：段卡可高达几十屏，光有「上下箭头」只能逐项挪；目录是按来源**随机访问**的入口。
 */
@Composable
private fun SegmentIndexCard(
    inspection: app.androidrik.rikkahub.data.ai.PromptInspection,
    segmentOffset: Int,
    onJump: (Int) -> Unit,
) {
    if (inspection.segments.size <= 1) return
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.prompt_inspect_index_title),
                style = MaterialTheme.typography.titleSmallEmphasized,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 200.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                inspection.segments.forEachIndexed { index, segment ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJump(index + segmentOffset) }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "#${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = segment.label,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "≈ ${segment.tokens}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 前缀缓存提示：system 在位置 0，**任何随会话变化的内容出现在 system 里都会让整段缓存失效**。
 * 这里只在「system 中存在非 systemPrompt 来源的易变内容」时给出解释性提醒。
 */
/**
 * 前缀分叉诊断卡（借鉴华灯 PromptDebugCache，§八.1）：对比上次与本次实际请求，
 * 定位第一条分叉消息并给出可命中前缀的 token 估算。数据来自 PromptDebugCache
 * （生成时以 conversationId 为键记录），视图打开时在后台线程计算。
 */
@Composable
private fun DivergenceDiagnosisCard(conversationId: String) {
    val diagnosis by produceState(
        initialValue = null as PrefixDivergence?,
        conversationId,
    ) {
        value = withContext(Dispatchers.Default) {
            PromptDebugState.latestRequest(conversationId)?.let { (current, previous) ->
                previous?.let { diagnosePrefixDivergence(previous, current) }
            }
        }
    }
    // 尚无上次请求时占位一行，保持页面结构稳定
    val text = when {
        diagnosis == null -> stringResource(R.string.prompt_debug_no_previous)
        else -> {
            val d = diagnosis!!
            if (d.divergedMessagePreview == null) {
                stringResource(R.string.prompt_debug_identical)
            } else {
                stringResource(
                    R.string.prompt_debug_summary,
                    d.commonPrefixMessages, d.commonPrefixTokens, d.previousSize, d.currentSize,
                ) + "\n" + stringResource(
                    R.string.prompt_debug_diverged_at,
                    // 1-based 序号：与上一行「前缀一致 N 条」连贯（分叉的就是第 N+1 条）。
                    // ⚠️ 这里必须补上第一个 `%1$d` 实参——此前只传了 preview 字符串，
                    // `%1$d` 收到 String ⇒ 真机 IllegalFormatConversionException「d != java.lang.String」
                    // 并整页崩溃（`StringFormatArgsGuardTest` 现已把这类调用钉住）。
                    d.commonPrefixMessages + 1,
                    d.divergedMessagePreview,
                )
            }
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = HugeIcons.GitCompare,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.prompt_debug_title),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 净化 dry-run 卡（P0，`design-context-purification.md` §7）：显示「如果开启净化会怎么改」。
 *
 * 数据来自**最近一次真实请求**的记录（`PromptDebugState` store 3，与分叉诊断卡同款取数
 * 模式）——这比预览时现算更贴 P0 的目的（真实命中率）；预览路径本身不算净化，零额外开销。
 * 文案暂不本地化（P0 诊断卡，与首屏骨架「已加载 N 条消息」同款处理）。
 */
@Composable
private fun PurgeDryRunCard(conversationId: String) {
    val snapshot by produceState(
        initialValue = null as PromptDebugState.PurgeSnapshot?,
        conversationId,
    ) {
        value = PromptDebugState.latestPurge(conversationId)
    }
    // P0 累计观察（跨进程持久，§7）：决策门双口径从这里取数，不受 Logcat/LRU 丢失影响
    val context = LocalContext.current
    val observation by produceState(
        initialValue = null as PurgeObservationStore.Summary?,
        conversationId,
    ) {
        value = withContext(Dispatchers.IO) { PurgeObservationStore.summary(context.filesDir) }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = HugeIcons.ChartLineData01,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.prompt_inspect_purge_dryrun_title),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                val s = snapshot
                val summary = when {
                    s == null -> stringResource(R.string.prompt_inspect_purge_no_record)
                    s.decisions.isEmpty() -> stringResource(R.string.prompt_inspect_purge_no_hit, s.windowCount)
                    else -> stringResource(
                        R.string.prompt_inspect_purge_hit,
                        s.windowCount,
                        s.decisions.size,
                        s.savedChars,
                    )
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = purgeObservationText(observation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                s?.decisions?.take(8)?.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (s != null && s.decisions.size > 8) {
                    Text(
                        text = stringResource(R.string.prompt_inspect_purge_more, s.decisions.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** P0 累计观察的一行摘要（决策门双口径 + 排除口径）；诊断卡文案沿用本卡约定。 */
@Composable
private fun purgeObservationText(summary: PurgeObservationStore.Summary?): String {
    if (summary == null) return stringResource(R.string.prompt_inspect_p0_no_data)
    val percent = String.format(java.util.Locale.US, "%.1f%%", summary.hitSessionRatio * 100)
    val guard = if (summary.guardStoppedSessions > 0) {
        stringResource(R.string.prompt_inspect_p0_guard_excluded, summary.guardStoppedSessions)
    } else {
        ""
    }
    return stringResource(
        R.string.prompt_inspect_p0_summary,
        summary.requests,
        summary.hitRequests,
        summary.hitSessions,
        summary.eligibleSessions,
        percent,
        summary.hitSessionSavedCharsMedian,
        summary.flips,
        guard,
    )
}

@Composable
private fun PrefixCacheHint(inspection: app.androidrik.rikkahub.data.ai.PromptInspection) {
    val system = inspection.segments.firstOrNull { it.kind == PromptSegmentKind.SYSTEM } ?: return
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = HugeIcons.ChartLineData01,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.prompt_inspect_cache_title),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                )
                Text(
                    text = stringResource(
                        R.string.prompt_inspect_cache_body,
                        system.tokens,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun SegmentCard(
    index: Int,
    segment: PromptSegment,
    debugKey: String,
    onCopyContent: () -> Unit,
    onCopyWithHeader: () -> Unit,
    onShare: () -> Unit,
    /** Tier 4：非空 = 该段有可跳转的来源条目 */
    onJumpToEntry: (() -> Unit)? = null,
) {
    // 正文**全文直出、不做自动截断**（2026-09-19 决策）：概览职责已由段落目录卡承担，
    // 截断只会让「读内容」这个页面主用途多点一步，且 SelectionContainer 选不到未渲染的文本。
    // 折叠保留为**手动**动作：把整段正文收起、只留卡头——用来把不关心的大段（如工具 schema）
    // 从浏览路径里挪开。默认全部展开。
    // 折叠状态双源持久化（方案 A+B）：store 跨导航存活；rememberSaveable 叠加进程死亡恢复
    // （初值同源自 store，两不打架）。键=段下标：同会话不变轮次间稳定，消息增删后错位属已知边界。
    var folded by rememberSaveable(index) { mutableStateOf(PromptDebugState.foldState(debugKey, index)) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "#${index + 1}  ${segment.label}",
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    // ⚠️ 必须带 weight：否则超长标题会把右侧的 token 数、折叠开关与三个操作图标
                    // **整体挤出卡片**——表现为「折叠按钮找不到」（2026-09-24 用户报，由新增的
                    // 「工具输出 · <工具名>」长标签暴露）。
                    // fill=false 而非默认 true：标题短时仍让右侧操作靠最右（SpaceBetween 的观感），
                    // 长时则被限制在可用宽度内、由 maxLines+Ellipsis 收尾，操作区始终可见。
                    modifier = Modifier.weight(1f, fill = false),
                    // 留 2 行而非 1 行：工具名这类标识一旦截断就认不出是哪条，
                    // 宁可换行也不丢信息（真正独占整屏的长内容仍靠折叠开关注册）。
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "≈ ${segment.tokens}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // 折叠开关放**卡头**：两个方向都可达（正文可长达几十屏，放正文下方会够不着）
                    Surface(
                        onClick = {
                            folded = !folded
                            PromptDebugState.setFolded(debugKey, index, folded)
                        },
                        shape = CircleShape,
                        color = Color.Transparent,
                    ) {
                        Icon(
                            imageVector = if (folded) HugeIcons.ArrowDown01 else HugeIcons.ArrowUp01,
                            contentDescription = stringResource(
                                if (folded) R.string.prompt_inspect_expand
                                else R.string.prompt_inspect_collapse
                            ),
                            modifier = Modifier
                                .padding(6.dp)
                                .size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 段级快捷操作：长段无法手动划选（等同于没有），必须给「一键复制」
                    SegmentAction(icon = HugeIcons.Copy01, description = stringResource(R.string.copy), onClick = onCopyContent)
                    SegmentAction(
                        icon = HugeIcons.Copy01,
                        description = stringResource(R.string.prompt_inspect_copy_with_header),
                        onClick = onCopyWithHeader,
                    )
                    SegmentAction(icon = HugeIcons.Share04, description = stringResource(R.string.share), onClick = onShare)
                }
            }
            if (!folded) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = segment.role,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (segment.isSynthetic) {
                        Text(
                            text = stringResource(R.string.prompt_inspect_synthetic),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    // 顶层字段（工具 schema）不属于任何消息——不标出来会被误读成
                    // 某条 system 消息的一部分（它实际与 `messages` 平级）。
                    if (segment.location == PromptSegmentLocation.TOP_LEVEL_FIELD) {
                        Text(
                            text = stringResource(R.string.prompt_inspect_not_in_messages),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
                // Tier 4：来源行——「这段是从哪条来的」+ 一键跳到它的编辑处。
                // 只对注入段出现（system/历史/检查点没有单一可跳的条目）。
                if (onJumpToEntry != null && segment.source != null) {
                    val source = segment.source
                    val originLabel = stringResource(
                        if (source.origin == PromptSegmentOrigin.LOREBOOK) {
                            R.string.prompt_inspect_source_lorebook
                        } else {
                            R.string.prompt_inspect_source_preset
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.prompt_inspect_source_format,
                                originLabel,
                                source.containerName.ifBlank {
                                    stringResource(R.string.prompt_page_unnamed)
                                },
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        SegmentAction(
                            icon = HugeIcons.Tools,
                            description = stringResource(R.string.prompt_inspect_jump_to_entry),
                            onClick = onJumpToEntry,
                        )
                    }
                }
                SelectionContainer {
                    Text(
                        text = segment.content.ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetbrainsMono),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier
                .padding(6.dp)
                .size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LegendCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CustomColors.cardColorsOnSurfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.prompt_inspect_legend_title),
                style = MaterialTheme.typography.titleSmallEmphasized,
            )
            Text(
                text = stringResource(R.string.prompt_inspect_legend_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
