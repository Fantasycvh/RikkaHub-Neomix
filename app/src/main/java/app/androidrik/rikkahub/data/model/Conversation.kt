package app.androidrik.rikkahub.data.model

import android.net.Uri
import androidx.core.net.toUri
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.isExternalNotice
import app.androidrik.ai.ui.semanticRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.finishReasoning
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.util.InstantSerializer
import app.androidrik.rikkahub.data.ai.prompts.buildCompactionCheckpointText
import app.androidrik.rikkahub.data.datastore.DEFAULT_ASSISTANT_ID
import app.androidrik.rikkahub.data.export.ExportDisplayConfig
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import java.time.Instant
import kotlin.uuid.Uuid

/** 稀疏窗口的边界哨兵：已加载的消息全部位于压缩检查点边界之后。 */
private const val SPARSE_WINDOW_BOUNDARY = -1

/**
 * 无正文场景的摘要化指纹（压缩前缀物理清理后重写用，阶段 6）：
 * 只看摘要路径与选中候选，与 [Conversation.areaFingerprintFor] 同源同格式。
 *
 * 阶段 11 起为 v3：`id:选中消息 id:selectIndex`（选中消息缺失时用 `-` 占位）。
 * 语义同 [NodeSummary.selectedMessageId]。
 */
fun summaryAreaFingerprint(
    summaries: List<NodeSummary>,
    activeLeafNodeId: Uuid?,
    boundaryNodeId: Uuid,
): String? {
    val path = summaryPathIds(summaries, activeLeafNodeId)
    val boundaryIndex = path.indexOf(boundaryNodeId)
    if (boundaryIndex < 0) return null
    val byId = summaries.associateBy { it.id }
    val builder = StringBuilder()
    for (index in 0..boundaryIndex) {
        val id = path[index]
        val summary = byId[id]
        builder.append(id).append(':')
            .append(summary?.selectedMessageId ?: "-")
            .append(':').append(summary?.selectIndex ?: 0)
            .append('|')
    }
    return FINGERPRINT_V3_PREFIX + builder.toString().sha256()
}

/**
 * 摘要化指纹版本前缀（阶段 5/11）：
 * - `v3:` = `节点 id + 选中消息 id + selectIndex`——稀疏加载也能校验，
 *   且覆盖「原地替换选中候选、index 不变」；
 * - `v2:` = `节点 id + selectIndex`（阶段 5 落库的存量检查点，只保留校验兼容）；
 * - 无前缀 = 旧 `id + 选中消息 id` 形式（只在全量加载时校验）。
 */
internal const val FINGERPRINT_V2_PREFIX = "v2:"
internal const val FINGERPRINT_V3_PREFIX = "v3:"

/** Only selected messages count, matching the message-queue approval gate. */
internal val Conversation.pendingToolCalls: List<UIMessagePart.Tool>
    get() = currentMessages.flatMap { message ->
        message.parts.filterIsInstance<UIMessagePart.Tool>().filter { it.isPending }
    }

@Serializable
data class Conversation(
    val id: Uuid = Uuid.random(),
    val assistantId: Uuid,
    val title: String = "",
    val messageNodes: List<MessageNode>,
    /**
     * 树形分支：激活路径的叶子节点 id（设计稿 design-conversation-tree-branching.md §五）。
     * **P1 起权威**（激活路径 = root→此叶子，[pathNodes] 树遍历）。
     * null = 线性回退（旧数据/轻量投影）：列表即路径。
     */
    val activeLeafNodeId: Uuid? = null,
    /**
     * 压缩检查点列表（末行 = 最新边界 = active）。从 compression_checkpoint 表按需加载注入，
     * 不存入 conversations 表（与 messageNodes 同模式——独立表管理，避免污染元数据列）。
     * 默认空 = 未压缩。设计见 [CompressionSummary] 与 `docs/design/design-auto-compaction.md` §4.4。
     */
    val compressionSummaries: List<CompressionSummary> = emptyList(),
    val upstreamConfig: UpstreamConversationConfig? = null,
    val chatSuggestions: List<String> = emptyList(),
    val isPinned: Boolean = false,
    @Serializable(with = InstantSerializer::class)
    val createAt: Instant = Instant.now(),
    @Serializable(with = InstantSerializer::class)
    val updateAt: Instant = Instant.now(),
    /**
     * **末尾消息的 `createdAt`**（列表行内「最近活跃」显示用；见
     * `docs/design/design-conversation-manual-order.md` §一.3）。
     *
     * 与 [updateAt] 的区别：后者会被改标题/置顶/重新生成等**非消息动作**刷新，
     * 用它当"最近活跃"会撒谎。旧数据为 null，UI 回退 [updateAt]。
     */
    @Serializable(with = InstantSerializer::class)
    val lastMessageAt: Instant? = null,
    val customSystemPrompt: String? = null,
    /**
     * **会话长期目标**（定时任务 P2，purrcat A4.2；见 `docs/design/design-scheduled-ai-tasks.md` §四）。
     *
     * 目标是**会话的属性**而非任务表字段——多个任务可以共享同一份；`withGoal = true` 的定时任务
     * 注入时把它拼在 prompt 头部，使多次自唤醒围绕同一目标而非孤立 prompt
     * （这是「主动 agent」与「定时 prompt」的分界）。用户在聊天页编辑；
     * 持久化在 conversations 表的 `goal` 列（DB v51→52，`""` = 未设置）。
     */
    val goal: String? = null,
    val modeInjectionIds: Set<Uuid> = emptySet(),
    val lorebookIds: Set<Uuid> = emptySet(),
    // Absolute path inside the workspace rootfs
    val workspaceCwd: String? = null,
    // 所属文件夹（助手内分组），null 表示未归入任何文件夹
    val folderId: Uuid? = null,
    /**
     * **本对话不使用记忆**（隐身对话；见 `docs/design/design-memory-discipline.md` §4.4）。
     *
     * 语义（V2 批次）：**不注入记忆（含清单层）+ 不提供记忆工具**——开关要真能拦住「这次对话
     * 碰我的记忆库」，否则工具仍可逐条读回来、开关等于装饰。「不整理」留给 V3 的做梦框架。
     *
     * 默认 false = 现行为；缺字段反序列化也是 false ⇒ 无需数据回填。
     */
    val memoryDisabled: Boolean = false,
    /**
     * **隐藏会话**（定时任务 P3，`docs/design/design-proactive-task-management.md` §二）：
     * 默认 false；任务会话的工作台属性，列表/搜索/统计不显示，任务详情页与通知直达。
     * 手动切换（移出 = 收养进列表，可再移入）；不进任何执行路径判断。
     */
    val hidden: Boolean = false,
    /**
     * **本会话的导出显示覆盖**（PNG / Markdown / HTML 导出标签；`null` = 跟随全局
     * `Settings.exportDisplayConfig`）。
     *
     * 为什么要会话级：导出图常按会话用途分享（公开帖 / 技术群 vs 内部记录），
     * 逐个会话改全局开关既麻烦，又会让上一次的选择漏到下一个会话。
     * 只影响渲染层，JSON 归档不受影响（与全局配置同一条纪律）。
     *
     * 持久化：conversations 表 `export_display_config`（DB v58→59，可空纯列 ⇒ 无需回填）。
     * **写入点唯一** = `ConversationDAO.updateExportDisplayConfig`，理由同 `frozen_anchors`：
     * 列表轻投影（LightConversationEntity）不带本列，走整行 UPDATE 会被旧快照写回 null。
     */
    val exportDisplayConfig: ExportDisplayConfig? = null,
    /**
     * **按消息覆盖导出显示**：`messageId`（字符串形式的 [Uuid]）→ 该消息的导出标签配置。
     *
     * 优先级：消息覆盖 > [exportDisplayConfig] > 全局 `Settings.exportDisplayConfig`
     * （决议点见 `data/export/ExportDisplayLabel.kt`：先 `effectiveExportDisplayConfig`
     * 得会话级，再逐条 `messageExportDisplayConfig` 叠消息级）。
     * 只影响 PNG / Markdown / HTML 渲染；JSON 归档不受影响。
     *
     * 为什么挂在会话上而不是 `UIMessage` 里：`UIMessage` 是 ai 模块的线上消息模型，加导出专用的
     * 展示字段会污染归档/发送路径；而按会话存一份 map 只要**一次**单列写，多选批量设置天然原子。
     * 悬空键（消息被删/分支未选中）只是匹配不到，导出侧按「当前导出消息集合」取交集计数。
     *
     * 持久化：conversations 表 `export_display_overrides`（DB v59→60，可空纯列 ⇒ 无需回填）。
     * **写入点唯一** = `ConversationDAO.updateExportDisplayOverrides`，理由同
     * [exportDisplayConfig]：列表轻投影不带本列，整行 UPDATE 会被旧快照写回 null。
     */
    val exportDisplayOverrides: Map<String, ExportDisplayConfig> = emptyMap(),
    /**
     * **冻结的锚点集合**（L1）：会话开始时一次 + 用户手动「固化记忆」时重写。
     *
     * 存的是**锚点 id（逗号分隔）**，不是锚点文本 —— 文本按当前内容实时渲染。理由：记忆库
     * 有两条**自动**删除路径（做梦整理 `MemoryConsolidationGenerationAgent`、200 条上限淘汰
     * `MemoryRepository.enforceMaxCount`），存文本会让「已经删掉的记忆」永远留在 system 里
     * （既忘不掉也改不动），而这两条路径都不可能去逐个刷新会话。存 id 则「删除即消失、
     * 改写即生效」，而 system 的**字节稳定性只由集合决定**：集合不变时逐字节不变，
     * 前缀缓存照常命中。
     *
     * 三态：`null` = 未冻结（实时锚点，存量会话的默认）；`""` = 冻结且当时无锚点 ⇒ 不产生块。
     * 见 `docs/design/design-memory-injection-tiering.md` §5。
     */
    val frozenAnchors: String? = null,
    val frozenFileAnchors: String? = null,
    @Transient val newConversation: Boolean = false,
    /**
     * **稀疏加载的节点摘要**（阶段 4，设计稿 `design-conversation-lazy-load.md` §三）。
     *
     * 非空 = 稀疏模式：`messageNodes` 只含已加载正文的窗口（边界之后的尾巴 + 按需 hydrate 的节点），
     * 摘要才是全量（路径/边界/「加载更早」计数都从它算）。空 = 全量加载（旧行为）。
     *
     * @Transient：不参与序列化与 `equals`；`copy` 原样保留（hydrate 只换 messageNodes）。
     * 全量补齐（[ChatService.hydrateAll]）会换回不带摘要的对象，模式自动退出。
     */
    @Transient val nodeSummaries: List<NodeSummary> = emptyList(),
    /**
     * 加载期因损坏/超限而被跳过的节点拓扑（nodeId → parentId，null 表示该坏节点本身是根）。
     *
     * 与 [nodeSummaries] 独立：不触发 [isSparse]，仅供 [ConversationPathIndex] 在父链遍历
     * 遇到缺失正文的节点时跨过去继续向上回溯，避免父链断裂回退全量而把旁支混入当前上下文。
     *
     * 随导出/备份/同步序列化；导入新会话时以空正文节点持久化拓扑，读取时仍过滤正文。
     */
    val missingNodeParents: Map<Uuid, Uuid?> = emptyMap(),
    /** 列表查询带出的最后一条消息纯文本摘要，只读；保存时由映射层按激活分支重算。 */
    @Transient val preview: String? = null,
    val sessionOverrides: SessionOverrides? = null, // 单聊会话级配置覆写（DB v91→92，专用单列写）
    val permissionMode: SessionPermissionMode = SessionPermissionMode.GUARDED, // 会话级权限三档（DB v91→92，专用单列写）
) {
    /**
     * 激活路径索引（阶段 1 性能优化）：每个 [Conversation] 实例只构建一次父索引与路径。
     *
     * 放在类体内而非构造参数：不参与 `equals`/序列化；所有变更都走 `copy` 产生新实例，
     * 缓存自然失效，无需手工版本号。设计见
     * `docs/design/in-progress/design-conversation-lazy-load.md` §七。
     */
    internal val pathIndex: ConversationPathIndex by lazy(LazyThreadSafetyMode.PUBLICATION) {
        ConversationPathIndex(messageNodes, activeLeafNodeId, nodeSummaries, missingNodeParents)
    }

    /** 是否稀疏加载（摘要全量、正文只有窗口）。 */
    val isSparse: Boolean
        get() = nodeSummaries.isNotEmpty() && messageNodes.size < nodeSummaries.size

    /**
     * 激活路径的摘要 id 序列（稀疏模式下路径的权威来源）；非稀疏时等价于 [pathNodes] 的 id。
     *
     * 本轮新生成/新写入的节点尚未进入摘要（摘要只在打开会话时读一次），按创建序追加在末尾：
     * 它们必然是尾部追加，跳过会让新消息从激活路径里消失。
     */
    fun summaryPathNodeIds(): List<Uuid> {
        if (nodeSummaries.isEmpty()) return pathNodes().map { it.id }
        val known = nodeSummaries.mapTo(HashSet()) { it.id }
        return summaryPathIds(nodeSummaries, activeLeafNodeId) +
            messageNodes.map { it.id }.filter { it !in known }
    }

    /** 路径上尚未加载正文的节点数（UI「加载更早」入口的计数）；非稀疏恒为 0。 */
    val omittedNodeCount: Int
        get() {
            if (!isSparse) return 0
            val loaded = messageNodes.mapTo(HashSet()) { it.id }
            return summaryPathNodeIds().count { it !in loaded }
        }

    /**
     * [rootId] 的子树是否整体落在已加载正文里（稀疏会话判断「切分支是否需要全量补齐」）。
     * 用摘要的 parentId 算后代集合，全部命中已加载节点才为 true；摘要缺失时按全量语义判断。
     */
    fun isSubtreeFullyLoaded(rootId: Uuid): Boolean {
        val loaded = messageNodes.mapTo(HashSet()) { it.id }
        if (rootId !in loaded) return false
        if (nodeSummaries.isEmpty()) return true
        val childrenByParent = nodeSummaries.groupBy { it.parentId }
        val stack = ArrayDeque<Uuid>()
        stack.addLast(rootId)
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (id !in loaded) return false
            childrenByParent[id]?.forEach { stack.addLast(it.id) }
        }
        return true
    }

    /**
     * [frozenAnchors] 的解码视图：`null` = 未冻结，空集 = 冻结且当时无锚点。
     *
     * 计算属性（无 backing field）⇒ 不参与序列化。
     */
    val frozenAnchorIds: Set<String>?
        get() = frozenAnchors?.let { raw ->
            if (raw.isEmpty()) emptySet() else raw.split(',').filter { it.isNotBlank() }.toSet()
        }

    val files: List<Uri>
        get() = messageNodes
            .flatMap { node -> node.messages.flatMap { it.parts } }
            .collectAllParts()
            .mapNotNull { it.fileUri() }

    /**
     *  当前选中的 message。P1：沿激活路径（[pathNodes] = root→activeLeaf 树遍历）取每节点
     *  选中候选（树形分支设计稿 §三——路径仍线性，渲染/发送的线性语义不变）。
     */
    val currentMessages
        get(): List<UIMessage> {
            return pathNodes().map { node -> node.messages[node.safeSelectIndex] }
        }

    fun getMessageNodeByMessage(message: UIMessage): MessageNode? {
        return messageNodes.firstOrNull { node -> node.messages.contains(message) }
    }

    fun getMessageNodeByMessageId(messageId: Uuid): MessageNode? {
        return messageNodes.firstOrNull { node -> node.messages.any { it.id == messageId } }
    }

    // ---- 压缩检查点（设计见 docs/design/design-auto-compaction.md §4.1 三边界对齐）----

    /**
     * 当前生效的压缩检查点。
     *
     * **失效判定（树形分支 P1，§六.4）**：从最新往旧找第一条「边界节点在激活路径上且指纹匹配」的
     * 检查点——切到别的分支后旧边界不在路径上，但切回来它应复活；取最新有效条而非恒取末行。
     * boundaryNodeId 指向的节点不存在（被剪枝）时该条失效。boundaryNodeId 为空视为永不失效。
     */
    fun activeCompression(): CompressionSummary? {
        val pathIds = summaryPathNodeIds()
        return compressionSummaries.lastOrNull { checkpoint ->
            checkpoint.boundaryNodeId == null || validCompressionBoundaryIndex(checkpoint, pathIds) != null
        }
    }

    /**
     * 校验 [checkpoint] 在 [pathIds] 上是否有效（边界节点存在且区域指纹匹配）。
     * 与 [activeCompression] 共用同一校验口径。
     */
    internal fun validCompressionBoundaryIndex(
        checkpoint: CompressionSummary,
        pathIds: List<Uuid> = summaryPathNodeIds(),
    ): Int? {
        val boundaryId = checkpoint.boundaryNodeId ?: return null
        val boundaryIndex = pathIds.indexOfFirst { it.toString() == boundaryId }
        if (boundaryIndex < 0) return null
        val fingerprint = checkpoint.areaFingerprint ?: return boundaryIndex
        val valid = when {
            fingerprint.startsWith(FINGERPRINT_V3_PREFIX) -> computeSummaryAreaFingerprint(boundaryIndex) == fingerprint
            fingerprint.startsWith(FINGERPRINT_V2_PREFIX) -> computeV2SummaryAreaFingerprint(boundaryIndex) == fingerprint
            isSparse -> true
            else -> computeAreaFingerprint(boundaryIndex) == fingerprint
        }
        return boundaryIndex.takeIf { valid }
    }

    /**
     * 计算被摘要区域指纹：`nodes[0..boundaryIndex]` 各节点的 id 与其**选中消息** id 的拼接哈希。
     *
     * 覆盖四种改动路径：编辑（节点候选追加 + 选中项变）、删除（节点/候选减少）、
     * 重新生成（新增候选并选中）、切换分支（selectIndex 变）——都反映为「节点 id 序列」
     * 或「选中消息 id」的变化。窗口（边界之后）的改动不影响指纹：那部分本就原样发送。
     *
     * **只用于校验阶段 5 之前的旧指纹**；新检查点改用 [computeSummaryAreaFingerprint]。
     */
    private fun computeAreaFingerprint(boundaryIndex: Int): String {
        val nodes = pathNodes()
        val builder = StringBuilder()
        for (index in 0..boundaryIndex) {
            val node = nodes.getOrNull(index) ?: break
            builder.append(node.id).append(':')
            node.messages.getOrNull(node.selectIndex)?.let { builder.append(it.id) }
            builder.append('|')
        }
        return builder.toString().sha256()
    }

    /**
     * **摘要化指纹 v3**（阶段 11，设计稿 §十二.2）：`节点 id + 选中消息 id + selectIndex` 的拼接哈希。
     *
     * 选中消息 id 来自摘要列 `selected_message_id`（DB v72，迁移时回填），所以稀疏加载也能
     * 校验，并覆盖「原地替换选中候选、候选数/下标不变」——v2 只看 selectIndex 会漏检。
     * 已加载节点优先用内存里的选中消息（覆盖本进程刚做的改动），未加载节点用落库摘要；
     * 选中消息缺失时用 `-` 占位（迁移回填失败的行），selectIndex 仍参与哈希。
     */
    private fun computeSummaryAreaFingerprint(boundaryIndex: Int): String {
        val pathIds = summaryPathNodeIds()
        val loadedById = messageNodes.associateBy { it.id }
        val summariesById = nodeSummaries.associateBy { it.id }
        val builder = StringBuilder()
        for (index in 0..boundaryIndex) {
            val nodeId = pathIds.getOrNull(index) ?: break
            val loaded = loadedById[nodeId]
            val summary = summariesById[nodeId]
            val selectIndex = loaded?.selectIndex ?: summary?.selectIndex ?: 0
            val selected = loaded?.selectedMessageIdOrNull ?: summary?.selectedMessageId ?: "-"
            builder.append(nodeId).append(':').append(selected).append(':').append(selectIndex).append('|')
        }
        return FINGERPRINT_V3_PREFIX + builder.toString().sha256()
    }

    /**
     * **摘要化指纹 v2**（阶段 5）：`节点 id + selectIndex`。只为校验存量检查点保留，
     * 新落库一律走 [computeSummaryAreaFingerprint]（v3）。分支切换、编辑（候选追加并选中）、
     * 重新生成、删除都会改变下标或节点序列，但「原地替换候选」漏检。
     */
    private fun computeV2SummaryAreaFingerprint(boundaryIndex: Int): String {
        val pathIds = summaryPathNodeIds()
        val loadedById = messageNodes.associateBy { it.id }
        val summariesById = nodeSummaries.associateBy { it.id }
        val builder = StringBuilder()
        for (index in 0..boundaryIndex) {
            val nodeId = pathIds.getOrNull(index) ?: break
            val selectIndex = loadedById[nodeId]?.selectIndex
                ?: summariesById[nodeId]?.selectIndex
                ?: 0
            builder.append(nodeId).append(':').append(selectIndex).append('|')
        }
        return FINGERPRINT_V2_PREFIX + builder.toString().sha256()
    }

    /**
     * 压缩发送窗口的**可重算**描述：只固化「检查点消息 + 边界下标」，不固化消息列表。
     *
     * **为什么不直接给窗口列表**：一个回合内工具调用会让 live messages 增长（新增 assistant
     * 消息及其工具结果）。若沿用回合初的窗口快照，模型在下一步就**看不到自己刚发出的 tool call
     * 的结果** → 会重复调用同一工具（实测 memory_tool create 被重复执行、search_web 同一 query
     * 跑两次）。改为每步对 live messages 重算即可让工具结果自然进入上下文。
     *
     * @param checkpointMessage native 合成消息，或 upstream 原始已持久化检查点（不改正文/角色/标记）
     * @param boundaryIndex native 最后排除的节点，或 upstream 原始检查点所在节点；其后为原文
     */
    data class CompressionWindow(
        val checkpointMessage: UIMessage,
        val boundaryIndex: Int,
    ) {
        /**
         * 应用到给定消息列表：`[检查点] + drop(boundaryIndex + 1)`。
         *
         * 传入的 [messages] 允许是**本回合 live** 的列表——生成只向尾部追加，只要它以前缀形式
         * 保留 turn-start 消息，边界下标的语义就不变，回合内新增的工具调用与结果因而自动带上。
         */
        fun applyTo(messages: List<UIMessage>): List<UIMessage> {
            // 稀疏窗口哨兵：摘要区域未加载，传入的 messages 全都位于边界之后。
            if (boundaryIndex < 0) return listOf(checkpointMessage) + messages
            if (boundaryIndex !in messages.indices) return messages
            // 外部结果不经摘要改写；压缩越过它时仍保留原文供主模型使用。
            return listOf(checkpointMessage) +
                messages.take(boundaryIndex + 1).filter { it.isExternalNotice } +
                messages.drop(boundaryIndex + 1)
        }
    }

    /**
     * 当前生效的压缩窗口（可重算）；无有效检查点 / 无边界 / 边界节点已消失时返回 null
     * （= 直接发送 live messages）。
     */
    fun compressionWindow(): CompressionWindow? {
        if (isSparse) return sparseCompressionWindow()
        val nodes = pathNodes()
        val importedIndex = nodes.indexOfLast { node ->
            node.messages.getOrNull(node.selectIndex)?.isContextCheckpoint == true
        }
        val checkpoint = activeCompression()
        val boundaryIndex = checkpoint?.boundaryNodeId?.let { boundaryId ->
            nodes.indexOfFirst { it.id.toString() == boundaryId }
        } ?: -1
        // Native boundaries name the last excluded node; an upstream boundary is the
        // original retained checkpoint itself. Only a strictly newer native boundary wins.
        if (importedIndex >= 0 && importedIndex >= boundaryIndex) {
            return CompressionWindow(nodes[importedIndex].currentMessage, importedIndex)
        }
        if (checkpoint == null || boundaryIndex < 0) return null
        val checkpointMessage = UIMessage(
            role = MessageRole.USER,
            parts = listOf(
                UIMessagePart.Text(
                    buildCompactionCheckpointText(checkpoint.content) + taskAnchorSuffix(currentMessages)
                )
            ),
            isSynthetic = true,
        )
        return CompressionWindow(checkpointMessage, boundaryIndex)
    }

    /**
     * 稀疏模式的压缩窗口：摘要区域**未加载正文**，边界之后的尾巴全部在窗口里。
     *
     * - 已 hydrated 的导入检查点节点仍在已加载路径上 ⇒ 沿用它的原文（不改正文/角色/标记）；
     * - 否则用 [activeCompression] 的摘要正文合成检查点（与 native 同款包裹），
     *   并以 [CompressionWindow.boundaryIndex] = -1 作为「传入消息全在边界之后」的哨兵。
     *
     * 注：合成正文不写回、不落库；仓库层只在边界节点不是导入检查点消息时启用稀疏加载。
     */
    private fun sparseCompressionWindow(): CompressionWindow? {
        val nodes = pathNodes()
        val importedIndex = nodes.indexOfLast { it.currentMessage.isContextCheckpoint }
        if (importedIndex >= 0) {
            return CompressionWindow(nodes[importedIndex].currentMessage, importedIndex)
        }
        val checkpoint = activeCompression() ?: return null
        val boundaryId = checkpoint.boundaryNodeId ?: return null
        val checkpointMessage = UIMessage(
            role = MessageRole.USER,
            parts = listOf(
                UIMessagePart.Text(
                    buildCompactionCheckpointText(checkpoint.content) + taskAnchorSuffix(currentMessages)
                )
            ),
            isSynthetic = true,
        )
        // 「加载更早」可能已把边界节点本身 hydrate 回来：此时用真实下标，
        // 否则哨兵会把边界的原文重复发送到检查点之后。
        val boundaryIndex = nodes.indexOfFirst { it.id.toString() == boundaryId }
        return CompressionWindow(
            checkpointMessage,
            if (boundaryIndex >= 0) boundaryIndex else SPARSE_WINDOW_BOUNDARY,
        )
    }

    /**
     * 发送窗口（检查点作为新段起点，边界之前的历史不发送）：
     * `[检查点合成消息] + 边界节点之后的全部消息`；无有效检查点或边界找不到时返回全量。
     *
     * **轨迹只追加**：不改动 messageNodes，仅在发送时组装——历史可回溯 + 前缀稳定利于 prompt cache。
     * 检查点合成消息为 isSynthetic（不落库），带前导语与 `<compressed-summary>` 包裹。
     *
     * 注：这是**回合初**的一次性组装（对 turn-start messages 求值）。生成循环内应改用
     * [compressionWindow] + 逐步重算，否则工具结果进不了上下文（见 [CompressionWindow]）。
     */
    fun requestWindowMessages(): List<UIMessage> =
        compressionWindow()?.applyTo(currentMessages) ?: currentMessages

    /**
     * 以 [boundaryNodeIndex] 为边界时应记录的指纹（压缩落库时调用，与 [activeCompression] 校验同源）。
     * 阶段 11 起返回**摘要化指纹 v3**（带 [FINGERPRINT_V3_PREFIX]），稀疏加载也能校验。越界返回 null。
     */
    fun areaFingerprintFor(boundaryNodeIndex: Int): String? =
        if (boundaryNodeIndex in pathNodes().indices) computeSummaryAreaFingerprint(boundaryNodeIndex) else null

    /** A loaded path's index can omit ancestors. Resolve the boundary on the complete ID path instead. */
    internal fun selectedPathFingerprintThrough(nodeId: Uuid): String? =
        summaryPathNodeIds().indexOf(nodeId).takeIf { it >= 0 }?.let(::computeSummaryAreaFingerprint)

    /**
     * 边界之后的节点（存储侧视图，UI 折叠与压缩输入都以它为准）；无有效检查点时返回全量。
     */
    fun windowNodes(): List<MessageNode> {
        val nodes = pathNodes()
        val window = compressionWindow() ?: return nodes
        return nodes.drop(window.boundaryIndex + 1)
    }

    /** Display-only projection; imported checkpoints remain authoritative persisted message nodes. */
    fun displayCompression(): CompressionSummary? {
        // 稀疏模式：摘要区域正文未加载，折叠行直接用检查点摘要（计数/正文都在库里）。
        if (isSparse) return activeCompression()
        val window = compressionWindow() ?: return null
        if (!window.checkpointMessage.isContextCheckpoint) return activeCompression()
        val message = window.checkpointMessage
        val nodes = pathNodes()
        val boundaryNodeId = nodes[window.boundaryIndex].id.toString()
        // 「压缩后在新会话继续」把摘要落成了根检查点节点：节点前计数为 0，
        // 沿用随节点一起迁移过来的累计条数，折叠行才不会显示「已压缩 0 条」。
        val storedCount = activeCompression()
            ?.takeIf { it.boundaryNodeId == boundaryNodeId }
            ?.messageCount
        return CompressionSummary(
            conversationId = id,
            content = message.toText(),
            messageCount = storedCount ?: nodes.take(window.boundaryIndex)
                .count { !it.currentMessage.isContextCheckpoint },
            boundaryNodeId = boundaryNodeId,
            // 检查点自身的生成时间：ContextLength 的 usage 陈旧判定与原生检查点同口径。
            createdAt = java.time.Instant.ofEpochMilli(
                message.createdAt.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds(),
            ),
        )
    }

    /**
     * 判断某节点位置是否落在压缩边界内（含边界节点本身）。
     *
     * 用途：编辑/删除边界内的历史消息后，摘要与实际历史不一致（摘要反映的是压缩时刻的内容），
     * 调用方据此丢弃检查点回退全量发送，避免 AI 的上下文与用户所见对不上。
     * 无有效检查点时恒为 false。
     */
    fun isWithinCompressionBoundary(nodeIndex: Int): Boolean {
        val boundaryIndex = compressionWindow()?.boundaryIndex ?: return false
        return nodeIndex <= boundaryIndex
    }

    companion object {
        fun ofId(
            id: Uuid,
            assistantId: Uuid = DEFAULT_ASSISTANT_ID,
            messages: List<MessageNode> = emptyList(),
            newConversation: Boolean = false
        ) = Conversation(
            id = id,
            assistantId = assistantId,
            messageNodes = messages,
            newConversation = newConversation,
        )
    }
}

internal sealed interface ForkCheckpointTarget {
    data class ImportedNode(val checkpointIndex: Int) : ForkCheckpointTarget
    data class NativeSummary(val summary: CompressionSummary, val boundaryIndex: Int) : ForkCheckpointTarget
}

/**
 * 到 [targetNodeIndex]（含）为止可用于「从上次压缩处开始创建分支」的有效检查点。
 * 兼顾原生 [Conversation.compressionSummaries] 与持久化 [UIMessage.isContextCheckpoint] 节点，
 * 优先级同 [Conversation.compressionWindow]。
 */
internal fun Conversation.resolveForkCheckpoint(targetNodeIndex: Int): ForkCheckpointTarget? {
    if (isSparse) return null
    val path = pathNodes()
    if (targetNodeIndex !in path.indices) return null
    val pathIds = path.map { it.id }
    val importedIndex = path.take(targetNodeIndex + 1).indexOfLast { it.currentMessage.isContextCheckpoint }
    val nativeCandidate = compressionSummaries
        .asReversed()
        .firstNotNullOfOrNull { summary ->
            val boundaryIndex = validCompressionBoundaryIndex(summary, pathIds)
                ?.takeIf { it in 0 until targetNodeIndex }
                ?: return@firstNotNullOfOrNull null
            // 已从检查点创建的分支根检查点（无更早普通消息）不作为可裁剪前缀提供
            if (path.take(boundaryIndex + 1).none { !it.currentMessage.isContextCheckpoint }) {
                return@firstNotNullOfOrNull null
            }
            ForkCheckpointTarget.NativeSummary(summary, boundaryIndex)
        }
    return when {
        nativeCandidate != null && nativeCandidate.boundaryIndex > importedIndex -> nativeCandidate
        importedIndex > 0 -> ForkCheckpointTarget.ImportedNode(importedIndex)
        else -> null
    }
}

/** 在 [messageId] 处创建分支时，最近的压缩检查点之前还有没有可略去的历史消息。 */
internal fun Conversation.canForkFromCheckpoint(messageId: Uuid): Boolean {
    val loaded = pathNodes()
    val loadedTargetIndex = loaded.indexOfFirst { node -> node.messages.any { it.id == messageId } }
    if (loadedTargetIndex < 0) return false
    if (!isSparse) return resolveForkCheckpoint(loadedTargetIndex) != null

    val summaryPath = summaryPathNodeIds()
    val targetSummaryIndex = summaryPath.indexOf(loaded[loadedTargetIndex].id)
    if (targetSummaryIndex < 0) return false

    val loadedCheckpoint = loaded.take(loadedTargetIndex + 1).lastOrNull { it.currentMessage.isContextCheckpoint }
    val importedSummaryIndex = loadedCheckpoint?.let { summaryPath.indexOf(it.id) } ?: -1
    val firstSummaryId = summaryPath.firstOrNull()
    val firstIsCheckpoint = firstSummaryId != null &&
        loaded.firstOrNull()?.id == firstSummaryId &&
        loaded.firstOrNull()?.currentMessage?.isContextCheckpoint == true

    val nativeBoundaryIndex = compressionSummaries
        .asReversed()
        .firstNotNullOfOrNull { summary ->
            validCompressionBoundaryIndex(summary, summaryPath)?.takeIf { boundary ->
                boundary in 0 until targetSummaryIndex && !(boundary == 0 && firstIsCheckpoint)
            }
        } ?: -1

    return (nativeBoundaryIndex > importedSummaryIndex) || importedSummaryIndex > 0
}

@Serializable
data class MessageNode(
    val id: Uuid = Uuid.random(),
    /**
     * 树形分支：父节点 id（null = 根）。**P1 起权威**——分支 = 兄弟节点，各带独立子树；
     * 历史行的 null 由 [healMissingParents] 按创建序补齐（P0 惰性回填未触达的行）。
     */
    val parentId: Uuid? = null,
    val messages: List<UIMessage>,
    val selectIndex: Int = 0,
    @Transient
    val isFavorite: Boolean = false,
) {
    /**
     * 越界防御的选中下标。`select_index` 落库无约束，历史脏数据（崩溃写入/旧版本 bug/导入）
     * 可能让它越界——直接抛异常会让 [Conversation.currentMessages]、token 估算、压缩等
     * 所有读路径一起失败，且用户无法自救（修复入口本身要先读会话）。夹取到合法区间，
     * 宁可选中非预期分支也不要整个会话打不开。
     */
    val safeSelectIndex: Int
        get() = if (messages.isEmpty()) 0 else selectIndex.coerceIn(0, messages.lastIndex)

    val currentMessage get() = if (messages.isEmpty()) {
        throw IllegalStateException("MessageNode has no messages: selectIndex=$selectIndex")
    } else {
        messages[safeSelectIndex]
    }

    val role get() = messages.firstOrNull()?.semanticRole ?: MessageRole.USER

    companion object {
        fun of(message: UIMessage) = MessageNode(
            messages = listOf(message),
            selectIndex = 0
        )
    }
}

/**
 * 选中候选的消息 id（落库列 `selected_message_id` 与指纹 v3 共用同一派生规则）。
 * 无候选 / 下标越界返回 null（与迁移回填失败同语义，指纹侧退回 `#selectIndex`）。
 */
internal val MessageNode.selectedMessageIdOrNull: String?
    get() = messages.getOrNull(selectIndex)?.id?.toString()

/**
 * 把**流式中途**的节点标记为「未完成」，用于落库半截内容（流式检查点 / 用户停止）。
 *
 * 解决两个只有「进程被杀后重开」才会暴露的问题（曾实测：强杀后重开，半截内容在，但既没有
 * 「不完整」提示也没法接着写）：
 * 1. `finishIncomplete` 原本只在流**正常收尾**时写入，进程被杀时那一行永远不会执行 ⇒
 *    恢复出来的半截消息看起来像一条正常完成的回复。标记后横幅会提示并提供「继续生成」。
 * 2. 未结束的推理块 `finishedAt == null` ⇒ 思考卡片按「进行中」渲染（计时器每 50ms 自增），
 *    在一条已死的消息上永远走表。用 [finishReasoning] 收尾。
 *
 * **只标记当前选中的候选**（`selectIndex`）：同一节点的其它候选是历史版本，可能本已正常完成，
 * 一并标记会伪造「它也被截断了」。
 *
 * 调用方约定：只用于**写库的那份副本**。内存态不要带上这个标记——内存态由流收尾的
 * `markLastFinish` 写真实结束状态，若内存也标脏，正常结束前 UI 就会弹横幅。
 */
fun Conversation.markGeneratingNodeIncomplete(nodeIndex: Int): Conversation {
    val node = messageNodes.getOrNull(nodeIndex) ?: return this
    val activeIndex = node.selectIndex
    val active = node.messages.getOrNull(activeIndex) ?: return this
    if (active.role != MessageRole.ASSISTANT) return this
    val markedNode = node.copy(
        messages = node.messages.toMutableList().also {
            it[activeIndex] = active.finishReasoning().copy(finishIncomplete = true)
        }
    )
    return copy(messageNodes = messageNodes.toMutableList().also { it[nodeIndex] = markedNode })
}

fun UIMessage.toMessageNode(): MessageNode {
    return MessageNode(        messages = listOf(this),
        selectIndex = 0
    )
}

/**
 * 递归展开所有 parts，包括工具调用结果中的嵌套 parts。
 * 深度上限：恶意/异常深嵌套工具结果曾触发 StackOverflowError。
 */
private const val MAX_PARTS_DEPTH = 16

private fun List<UIMessagePart>.collectAllParts(depth: Int = 0): List<UIMessagePart> =
    if (depth >= MAX_PARTS_DEPTH) {
        this
    } else {
        this + filterIsInstance<UIMessagePart.Tool>().flatMap { it.output.collectAllParts(depth + 1) }
    }

/**
 * 提取 part 中引用的本地文件 URI，新增文件类型时只需在此处添加。
 */
private fun UIMessagePart.fileUri(): Uri? = when (this) {
    is UIMessagePart.Image -> url.takeIf { it.startsWith("file://") }?.toUri()
    is UIMessagePart.Document -> url.takeIf { it.startsWith("file://") }?.toUri()
    is UIMessagePart.Video -> url.takeIf { it.startsWith("file://") }?.toUri()
    is UIMessagePart.Audio -> url.takeIf { it.startsWith("file://") }?.toUri()
    else -> null
}

/** 递归提取 parts（含工具输出嵌套）中引用的本地文件 URL——消息队列附件清理用它判断引用。 */
internal fun List<UIMessagePart>.localFileUrls(): Set<String> = buildSet {
    this@localFileUrls.forEach { part ->
        val url = when (part) {
            is UIMessagePart.Image -> part.url
            is UIMessagePart.Document -> part.url
            is UIMessagePart.Video -> part.url
            is UIMessagePart.Audio -> part.url
            is UIMessagePart.Tool -> {
                addAll(part.output.localFileUrls())
                null
            }
            else -> null
        }
        if (url?.startsWith("file://") == true) add(url)
    }
}


/**
 * 修复「检查点合成消息被误当作回写基线」造成的节点候选损坏（压缩功能早期实现的 bug）。
 *
 * 症状：`generateText` 曾把「发送窗口」（含检查点合成消息，且已 drop 掉边界前节点）当作回写
 * 基线，`updateCurrentMessages` 按索引把窗口消息逐条**追加到各节点候选末尾** —— 于是每个节点
 * 多出若干条「后文消息的副本」，`selectIndex` 也被改指向副本，界面表现为：展开压缩历史时只多出
 * 一条消息、部分消息在展开/收起两个状态下重复出现。
 *
 * 修复策略（保守、幂等、非破坏性判断）：
 * - 同一 message id 出现在**多个节点** = 追加副本（正常的分支/编辑历史各自 id 不同，不会跨节点重复）
 * - 对这类受损节点只保留**首个候选**（追加永远发生在末尾，故首个候选必为该节点原始消息）
 * - 未被污染的节点（无跨节点重复）完全不动，编辑/重生成历史得以保留
 *
 * 注：根因已在 `GenerationHandler`（发送上下文与回写基线分离）修复，本函数只用于自愈
 * 已受影响的既有数据；加载时执行，随下次保存落库。
 */
internal fun List<MessageNode>.repairCorruptedCandidates(): List<MessageNode> {
    val idCounts = HashMap<Uuid, Int>()
    forEach { node ->
        node.messages.forEach { message -> idCounts[message.id] = (idCounts[message.id] ?: 0) + 1 }
    }
    return map { node ->
        if (node.messages.size <= 1) return@map node
        val hasCrossNodeDuplicate = node.messages.any { (idCounts[it.id] ?: 0) > 1 }
        if (!hasCrossNodeDuplicate) {
            node
        } else {
            node.copy(messages = listOf(node.messages.first()), selectIndex = 0)
        }
    }
}

/** 指纹用 SHA-256（仅取前 32 hex 字符，足够区分且节省存储） */
private fun String.sha256(): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    val bytes = digest.digest(this.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }.take(32)
}

/** 任务锚点引用长度上限：**原样截取**（不概括），超长截断加省略号。 */
internal const val TASK_ANCHOR_MAX_CHARS = 400

/**
 * 任务锚点（借鉴 NMoi D185「压缩摘要尾附当前任务」，台账 `docs/references/other-projects/nmoi-agent.md`
 * §13.4 候选 3；nmoi 实现 `crates/core/src/anchor.rs`）。
 *
 * 为什么需要：压缩把早期历史折成摘要后，**用户最近一条指令可能恰好落在被摘要的区域**——
 * 模型看到摘要却丢了「现在到底要干什么」。锚点把最近一条用户消息**原样**（不概括、不改写，
 * 概括会引入二次失真）附到检查点合成消息末尾，且**不新增消息**——新增会改变消息序列，
 * 让「最后一条 user 消息」的寻址（模板变量、压缩触发判定）指到锚点自己。
 *
 * 纯函数、每次请求重算：窗口内出现更新的用户消息时锚点自动跟随；无有效用户消息返回空串。
 * 只挂在 native 合成检查点上（upstream 原始检查点不改正文）。
 */
internal fun taskAnchorSuffix(messages: List<UIMessage>): String {
    val anchor = messages.asReversed().firstOrNull { message ->
        message.role == MessageRole.USER &&
            !message.isSynthetic &&
            !message.isExternalNotice
    }?.parts?.filterIsInstance<UIMessagePart.Text>()
        ?.joinToString("\n") { it.text }
        ?.trim()
        ?.takeIf { it.isNotEmpty() } ?: return ""
    val excerpt = if (anchor.length > TASK_ANCHOR_MAX_CHARS) {
        anchor.take(TASK_ANCHOR_MAX_CHARS) + "…"
    } else {
        anchor
    }
    return "\n\n当前任务（原样引用最近一条用户消息）：\n$excerpt"
}

private const val PREVIEW_MAX_LENGTH = 100

// 摘要里不需要的 Markdown 标记：代码围栏、行内代码、粗体/删除线、标题和引用的前缀、链接和图片
private val PreviewMarkdownNoise =
    Regex("""```[\w-]*|`|\*\*|__|~~|^\s{0,3}#{1,6}\s+|^\s{0,3}>\s?|!?\[([^\]]*)]\([^)]*\)""", RegexOption.MULTILINE)
private val PreviewWhitespace = Regex("""\s+""")

/**
 * 会话列表显示的最后一条消息摘要：从最新的消息往前，取第一条有文字的用户或助手消息，
 * 去掉常见的 Markdown 标记并压成一行。还在思考、只有工具调用/图片或外部通知的消息会被跳过。
 */
fun conversationPreview(messagesNewestFirst: Sequence<UIMessage>): String = messagesNewestFirst
    .filter {
        (it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT) &&
            !it.isContextCheckpoint &&
            !it.isExternalNotice
    }
    .map { it.toText().toPreviewLine() }
    .firstOrNull { it.isNotEmpty() }
    .orEmpty()

/** 按当前激活分支（root → activeLeafNodeId）算出的最后一条消息摘要。 */
fun Conversation.computePreview(): String = conversationPreview(
    currentMessages.asReversed().asSequence()
)

private fun String.toPreviewLine(): String = take(PREVIEW_MAX_LENGTH * 20)
    .replace(PreviewMarkdownNoise) { it.groupValues[1] }
    .replace(PreviewWhitespace, " ")
    .trim()
    .take(PREVIEW_MAX_LENGTH)
