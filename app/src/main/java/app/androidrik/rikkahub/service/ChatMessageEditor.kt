package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.isEmptyInputMessage
import app.androidrik.rikkahub.data.ai.prompts.buildCompactionCheckpointText
import app.androidrik.rikkahub.data.ai.prompts.compactionCheckpointBody
import app.androidrik.rikkahub.data.ai.transformers.buildActionRegexMacroResolver
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.getAssistantById
import app.androidrik.rikkahub.data.datastore.getCurrentAssistant
import app.androidrik.rikkahub.data.model.CompressionSummary
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.ForkCheckpointTarget
import app.androidrik.rikkahub.data.model.MessageNode
import app.androidrik.rikkahub.data.model.groupChat
import app.androidrik.rikkahub.data.model.latestLeafIdOfSubtree
import app.androidrik.rikkahub.data.model.nodeIndexOfMessage
import app.androidrik.rikkahub.data.model.pathNodes
import app.androidrik.rikkahub.data.model.pruneSubtree
import app.androidrik.rikkahub.data.model.resolveForkCheckpoint
import app.androidrik.rikkahub.data.model.taskAnchorSuffix
import app.androidrik.rikkahub.data.model.withBranchForkAt
import app.androidrik.rikkahub.web.BadRequestException
import app.androidrik.rikkahub.web.NotFoundException
import java.time.Instant
import kotlin.uuid.Uuid
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

internal interface MessageEditorPersistence {
    suspend fun getTitlesOfAssistant(assistantId: Uuid): Set<String>
    suspend fun addCompressionCheckpoint(checkpoint: CompressionSummary): CompressionSummary
    fun copyLocalFile(url: String): String?
}

/**
 * 消息编辑、分支切换、子树删改与会话分叉控制器（P12 从 `ChatService` 拆出）。
 */
internal class ChatMessageEditor(
    private val latestSettings: suspend () -> Settings,
    private val conversations: ChatSessionStore,
    private val persistence: MessageEditorPersistence,
    private val onBranchStructureChanged: () -> Unit,
) {
    /**
     * 需要完整节点集的操作入口：稀疏且 [available] 不成立时先全量补齐，再返回最新内存态。
     */
    private suspend fun conversationWithFullNodesIfNeeded(
        conversationId: Uuid,
        available: (Conversation) -> Boolean,
    ): Conversation {
        val current = conversations.currentConversation(conversationId)
        if (!current.isSparse || available(current)) return current
        conversations.hydrateAll(conversationId)
        return conversations.currentConversation(conversationId)
    }

    suspend fun editMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>,
        keepFollowing: Boolean = true,
    ) {
        if (parts.isEmptyInputMessage()) return

        // 稀疏加载：目标消息可能在未加载窗口里（引用/搜索/树面板入口）——先补齐整棵树，
        // 编辑/重新生成要写节点，绝不能只拿窗口当全量。
        val currentConversation = conversationWithFullNodesIfNeeded(conversationId) { conv ->
            conv.messageNodes.any { node -> node.messages.any { it.id == messageId } }
        }
        val settings = latestSettings()
        val assistant = settings.getAssistantById(currentConversation.assistantId)
            ?: settings.getCurrentAssistant()

        val targetNode = currentConversation.messageNodes.firstOrNull { node ->
            node.messages.any { it.id == messageId }
        } ?: return

        val macroResolver = buildActionRegexMacroResolver(assistant, settings.displaySetting.userNickname)
        val processedParts = if (currentConversation.groupChat != null) {
            parts
        } else {
            preprocessEditedMessageParts(
                parts = parts,
                role = targetNode.role,
                assistant = assistant,
                macroResolver = macroResolver,
                promptPresets = settings.promptPresets,
            )
        }

        // 被编辑的那条（而非 node.currentMessage——编辑候选时别串到别的分支）
        val editedSource = targetNode.messages.find { it.id == messageId }
        val editedMessage = UIMessage(
            role = targetNode.role,
            parts = processedParts,
            annotations = editedSource?.annotations.orEmpty(),
        ).let { base ->
            // #1991 现象 B：编辑只改**内容**，不改**来源**——新分支必须继承「谁生成的」，
            // 否则切到该分支时模型名/图标全空（上游实测，fork 同款）。
            // 刻意**不继承** usage / finishedAt：它们描述的是被替换掉的那次生成，
            // 套在用户手改后的文本上会把「手动编辑」误报成模型产出。
            editedSource?.let { source ->
                base.copy(
                    modelId = source.modelId,
                    modelNameSnapshot = source.modelNameSnapshot,
                    providerNameSnapshot = source.providerNameSnapshot,
                    createdAt = source.createdAt,
                )
            } ?: base
        }

        val hasFollowing = currentConversation.nodeIndexOfMessage(messageId)
            ?.let { it < currentConversation.pathNodes().lastIndex } == true
        // 纯分支需建兄弟节点；根节点无父、兄弟根不可表达（会破坏 heal 的「null 父 = 遗留线性」
        // 前提），故在根处退化为候选追加（数据不丢，下游共享——同 scope B 的根角落，见实施笔记）
        if (!keepFollowing && hasFollowing && targetNode.parentId != null) {
            // 纯分支：兄弟节点承载新版本，激活叶子切过去；旧节点与其下游原样保留
            val branchNode = MessageNode(
                id = Uuid.random(),
                parentId = targetNode.parentId,
                messages = listOf(editedMessage),
                selectIndex = 0,
            )
            conversations.saveConversation(
                conversationId,
                currentConversation.copy(
                    messageNodes = currentConversation.messageNodes + branchNode,
                    activeLeafNodeId = branchNode.id,
                ),
            )
            return
        }

        // 候选追加（保留后续 / 无下游）：原语义逐字节不变
        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (node.id != targetNode.id) {
                node
            } else {
                node.copy(
                    messages = node.messages + editedMessage,
                    selectIndex = node.messages.size
                )
            }
        }

        // 编辑区域内的消息后，检查点由 activeCompression 的指纹校验自动失效（无需显式处理）
        conversations.saveConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
    }

    /**
     * 从开头或最近压缩检查点（[fromLastCheckpoint]）复制到 [messageId] 所在节点（含），得到一个新会话。
     *
     * 为 false 或路径前无有效检查点时保留 `0..target` 全量历史，并迁移落在前缀内的有效原生压缩检查点
     * （确保用户选择「完整对话」后压缩之前的历史仍不发给模型）；为 true 时只带最近有效检查点及之后的节点。
     */
    suspend fun forkConversationAtMessage(
        conversationId: Uuid,
        messageId: Uuid,
        fromLastCheckpoint: Boolean = false,
    ): Conversation {
        // 分叉复制的是激活路径前缀：稀疏窗口只有尾巴，必须全量补齐，否则新会话丢历史。
        if (conversations.currentConversation(conversationId).isSparse) {
            conversations.hydrateAll(conversationId)
        }
        val currentConversation = conversations.currentConversation(conversationId)
        // 分叉复制的是**激活路径前缀**（树形分支 P1：列表序 = 创建序 ≠ 路径序，
        // 用列表前缀会把 off-path 兄弟子树也带进新会话）
        val path = currentConversation.pathNodes()
        val targetNodeIndex = path.indexOfFirst { node ->
            node.messages.any { it.id == messageId }
        }
        if (targetNodeIndex == -1) {
            throw NotFoundException("Message not found")
        }

        if (fromLastCheckpoint) {
            when (val target = currentConversation.resolveForkCheckpoint(targetNodeIndex)) {
                is ForkCheckpointTarget.NativeSummary -> {
                    val tail = path.subList(target.boundaryIndex + 1, targetNodeIndex + 1)
                    val tailMessages = tail.map { it.currentMessage }
                    val summaryBody = compactionCheckpointBody(target.summary.content)
                    val checkpointMessage = UIMessage(
                        role = MessageRole.USER,
                        parts = listOf(
                            UIMessagePart.Text(
                                buildCompactionCheckpointText(summaryBody) +
                                    taskAnchorSuffix(tailMessages)
                            )
                        ),
                        isSynthetic = true,
                        isContextCheckpoint = true,
                    )
                    val checkpointNode = MessageNode(messages = listOf(checkpointMessage))
                    val copiedTail = copyLinearChain(tail, initialParentId = checkpointNode.id)
                    val carriedCount = target.summary.messageCount.takeIf { it > 0 }
                        ?: path.take(target.boundaryIndex + 1).count { !it.currentMessage.isContextCheckpoint }
                    return saveCheckpointFork(
                        source = currentConversation,
                        checkpointNode = checkpointNode,
                        copiedTail = copiedTail,
                        tailMessages = tailMessages,
                        summaryBody = summaryBody,
                        carriedCount = carriedCount,
                        persistSummary = true,
                    )
                }

                is ForkCheckpointTarget.ImportedNode -> {
                    val slice = path.subList(target.checkpointIndex, targetNodeIndex + 1)
                    val copiedSlice = copyLinearChain(slice, initialParentId = null)
                    val rootCheckpointNode = copiedSlice.first()
                    val copiedTail = copiedSlice.drop(1)
                    val tailMessages = slice.drop(1).map { it.currentMessage }
                    val origId = path[target.checkpointIndex].id.toString()
                    val origSummary = currentConversation.compressionSummaries
                        .lastOrNull { it.boundaryNodeId == origId }
                    val carriedCount = origSummary?.messageCount?.takeIf { it > 0 }
                        ?: path.take(target.checkpointIndex).count { !it.currentMessage.isContextCheckpoint }
                    return saveCheckpointFork(
                        source = currentConversation,
                        checkpointNode = rootCheckpointNode,
                        copiedTail = copiedTail,
                        tailMessages = tailMessages,
                        summaryBody = compactionCheckpointBody(rootCheckpointNode.currentMessage.toText()),
                        carriedCount = carriedCount,
                        persistSummary = carriedCount > 0,
                    )
                }

                null -> Unit
            }
        }

        val copiedNodes = path
            .subList(0, targetNodeIndex + 1)
            .map { node ->
                node.copy(
                    id = Uuid.random(),
                    // 新会话是独立线性链：旧父 id 在新会话中不存在（悬空），清空后
                    // 由 healMissingParents 按序补链（与迁移/导入同口径）
                    parentId = null,
                    messages = node.messages.map { message ->
                        message.copy(
                            parts = message.parts.map { part ->
                                part.copyWithForkedFileUrl()
                            }
                        )
                    }
                )
            }

        // 标题避让：取该助手下已有会话的标题集合，让分叉标题拿到第一个空出的序号。
        // 注意作用域是**助手**而非「所有会话」——分叉不改变 assistantId，同助手内唯一即可
        // （与上游 458c16df 同口径）。
        val existingTitles = persistence.getTitlesOfAssistant(currentConversation.assistantId)
        val forkConversation = createForkConversation(currentConversation, copiedNodes, existingTitles)

        conversations.saveConversation(forkConversation.id, forkConversation)

        val pathIds = path.map { it.id }
        val importedIndex = path.take(targetNodeIndex + 1).indexOfLast { it.currentMessage.isContextCheckpoint }
        val preserved = currentConversation.compressionSummaries
            .asReversed()
            .firstNotNullOfOrNull { summary ->
                val boundaryIdx = currentConversation.validCompressionBoundaryIndex(summary, pathIds)
                    ?.takeIf { it in 0..targetNodeIndex }
                    ?: return@firstNotNullOfOrNull null
                if (boundaryIdx > importedIndex ||
                    (boundaryIdx == importedIndex && path[boundaryIdx].currentMessage.isContextCheckpoint)
                ) {
                    summary to boundaryIdx
                } else {
                    null
                }
            }
        if (preserved != null) {
            val (summary, boundaryIdx) = preserved
            val checkpoint = CompressionSummary(
                conversationId = forkConversation.id,
                content = summary.content,
                messageCount = summary.messageCount,
                boundaryNodeId = copiedNodes[boundaryIdx].id.toString(),
                createdAt = Instant.now(),
                areaFingerprint = forkConversation.areaFingerprintFor(boundaryIdx),
                seq = summary.seq,
                batchCount = summary.batchCount,
            )
            val saved = persistence.addCompressionCheckpoint(checkpoint)
            val updated = forkConversation.copy(compressionSummaries = listOf(saved))
            conversations.putConversation(updated.id, updated)
            return updated
        }
        return forkConversation
    }

    suspend fun forkConversationFromCompressionWindow(conversationId: Uuid): Conversation? {
        // 稀疏会话的路径只有尾巴，边界下标/累计条数都算不出来——先补齐整条路径再分叉。
        if (conversations.currentConversation(conversationId).isSparse) {
            conversations.hydrateAll(conversationId)
        }
        val source = conversations.currentConversation(conversationId)
        val window = source.compressionWindow() ?: return null
        val summary = source.displayCompression() ?: return null
        val path = source.pathNodes()
        if (window.boundaryIndex !in path.indices) return null
        val tail = path.drop(window.boundaryIndex + 1)
        if (tail.isEmpty()) return null

        val tailMessages = tail.map { it.currentMessage }
        val summaryBody = compactionCheckpointBody(summary.content)
        val checkpointMessage = UIMessage(
            role = MessageRole.USER,
            parts = listOf(
                UIMessagePart.Text(
                    buildCompactionCheckpointText(summaryBody) +
                        taskAnchorSuffix(tailMessages)
                )
            ),
            isSynthetic = true,
            isContextCheckpoint = true,
        )
        val checkpointNode = MessageNode(messages = listOf(checkpointMessage))
        val copiedTail = copyLinearChain(tail, initialParentId = checkpointNode.id)
        val carriedCount = summary.messageCount.takeIf { it > 0 }
            ?: path.take(window.boundaryIndex).count { !it.currentMessage.isContextCheckpoint }
        return saveCheckpointFork(
            source = source,
            checkpointNode = checkpointNode,
            copiedTail = copiedTail,
            tailMessages = tailMessages,
            summaryBody = summaryBody,
            carriedCount = carriedCount,
            persistSummary = true,
        )
    }

    private fun copyLinearChain(
        nodes: List<MessageNode>,
        initialParentId: Uuid?,
    ): List<MessageNode> {
        val copiedNodes = ArrayList<MessageNode>(nodes.size)
        var parentId = initialParentId
        nodes.forEach { node ->
            val copied = node.copy(
                id = Uuid.random(),
                parentId = parentId,
                messages = node.messages.map { message ->
                    message.copy(parts = message.parts.map { it.copyWithForkedFileUrl() })
                },
            )
            copiedNodes += copied
            parentId = copied.id
        }
        return copiedNodes
    }

    private suspend fun saveCheckpointFork(
        source: Conversation,
        checkpointNode: MessageNode,
        copiedTail: List<MessageNode>,
        tailMessages: List<UIMessage>,
        summaryBody: String,
        carriedCount: Int,
        persistSummary: Boolean,
    ): Conversation {
        val nodes = listOf(checkpointNode) + copiedTail
        val existingTitles = persistence.getTitlesOfAssistant(source.assistantId)
        val base = createForkConversation(source, nodes, existingTitles)
            .copy(
                activeLeafNodeId = nodes.last().id,
                upstreamConfig = source.upstreamConfig,
                customSystemPrompt = source.customSystemPrompt,
                modeInjectionIds = source.modeInjectionIds,
                lorebookIds = source.lorebookIds,
                workspaceCwd = source.workspaceCwd,
                folderId = source.folderId,
                goal = source.goal,
                memoryDisabled = source.memoryDisabled,
                frozenAnchors = source.frozenAnchors,
                frozenFileAnchors = source.frozenFileAnchors,
                exportDisplayConfig = source.exportDisplayConfig,
                exportDisplayOverrides = source.exportDisplayOverrides.filterKeys { key ->
                    copiedTail.any { node -> node.messages.any { it.id.toString() == key } }
                },
                lastMessageAt = (tailMessages.lastOrNull() ?: checkpointNode.currentMessage).let {
                    Instant.ofEpochMilli(
                        it.createdAt.toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()
                    )
                },
            )

        conversations.saveConversation(base.id, base)
        if (!persistSummary) return base

        // 摘要随检查点节点迁移：boundary 指向根检查点节点并重算区域指纹，
        // 折叠行才能继续显示原累计条数（见 Conversation.displayCompression）。
        val checkpoint = CompressionSummary(
            conversationId = base.id,
            content = summaryBody,
            messageCount = carriedCount,
            boundaryNodeId = checkpointNode.id.toString(),
            createdAt = Instant.now(),
            areaFingerprint = base.areaFingerprintFor(0),
        )
        val saved = persistence.addCompressionCheckpoint(checkpoint)
        val fork = base.copy(compressionSummaries = listOf(saved))
        conversations.putConversation(fork.id, fork)
        return fork
    }

    suspend fun selectMessageNode(
        conversationId: Uuid,
        nodeId: Uuid,
        selectIndex: Int,
    ) {
        val currentConversation = conversationWithFullNodesIfNeeded(conversationId) { conversation ->
            conversation.messageNodes.any { it.id == nodeId }
        }
        val targetNode = currentConversation.messageNodes.firstOrNull { it.id == nodeId }
            ?: throw NotFoundException("Message node not found")

        if (selectIndex !in targetNode.messages.indices) {
            throw BadRequestException("Invalid selectIndex")
        }

        if (targetNode.selectIndex == selectIndex) {
            return
        }

        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (node.id == nodeId) {
                node.copy(selectIndex = selectIndex)
            } else {
                node
            }
        }

        conversations.saveConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
        onBranchStructureChanged()
    }

    suspend fun switchMessageBranch(
        conversationId: Uuid,
        nodeId: Uuid,
    ) {
        // 分支切换要算「子树最近更新叶子」，必须看到完整子树。稀疏会话先判断目标子树是否
        // 整体在内存窗口内（如点击窗口内节点）：在就直接用内存树，避免无谓的全量载入。
        val state = conversations.currentConversation(conversationId)
        if (state.isSparse && !state.isSubtreeFullyLoaded(nodeId)) {
            conversations.hydrateAll(conversationId)
        }
        val currentConversation = conversations.currentConversation(conversationId)
        val node = currentConversation.messageNodes.firstOrNull { it.id == nodeId }
            ?: throw NotFoundException("Message node not found")

        val leafId = currentConversation.messageNodes.latestLeafIdOfSubtree(node.id) ?: node.id
        if (currentConversation.activeLeafNodeId == leafId) {
            return
        }

        conversations.saveConversation(conversationId, currentConversation.copy(activeLeafNodeId = leafId))
        onBranchStructureChanged()
    }

    suspend fun forkBranchAtMessage(
        conversationId: Uuid,
        messageId: Uuid,
    ) {
        // 树内分叉要落兄弟节点并切叶子：稀疏窗口先补齐（父链/叶子推进依赖完整树元数据）。
        if (conversations.currentConversation(conversationId).isSparse) {
            conversations.hydrateAll(conversationId)
        }
        val currentConversation = conversations.currentConversation(conversationId)
        val updated = currentConversation.withBranchForkAt(messageId)
        if (updated !== currentConversation) {
            conversations.saveConversation(conversationId, updated)
            onBranchStructureChanged()
        }
    }

    suspend fun deleteNodeSubtree(
        conversationId: Uuid,
        nodeId: Uuid,
    ) {
        // 剪枝必须看到整棵子树，否则会漏删未加载的后代（库中孤儿，不可逆）。
        if (conversations.currentConversation(conversationId).isSparse) {
            conversations.hydrateAll(conversationId)
        }
        val currentConversation = conversations.currentConversation(conversationId)
        val updated = currentConversation.pruneSubtree(nodeId) ?: return
        conversations.saveConversation(conversationId, updated)
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        messageId: Uuid,
        failIfMissing: Boolean = true,
    ) {
        // 删除走「删候选 → 候选空则剪枝子树」，与剪枝同款：稀疏窗口先补齐整棵树。
        if (conversations.currentConversation(conversationId).isSparse) {
            conversations.hydrateAll(conversationId)
        }
        val currentConversation = conversations.currentConversation(conversationId)
        val updatedConversation = buildConversationAfterMessageDelete(currentConversation, messageId)

        if (updatedConversation == null) {
            if (failIfMissing) {
                throw NotFoundException("Message not found")
            }
            return
        }

        // 删除区域内的消息后，检查点由 activeCompression 的指纹校验自动失效（无需显式处理）
        conversations.saveConversation(conversationId, updatedConversation)
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        message: UIMessage,
    ) {
        deleteMessage(conversationId, message.id, failIfMissing = false)
    }

    suspend fun updateMessageReasoning(
        conversationId: Uuid,
        messageId: Uuid,
        reasoningCreatedAt: kotlin.time.Instant,
        reasoningText: String,
    ) {
        val currentConversation = conversations.currentConversation(conversationId)
        val settings = latestSettings()
        val assistant = settings.getAssistantById(currentConversation.assistantId)
            ?: settings.getCurrentAssistant()
        val effectiveReasoningText = if (currentConversation.groupChat != null) {
            reasoningText
        } else {
            applyEditReasoningRegex(
                reasoningText = reasoningText,
                assistant = assistant,
                macroResolver = buildActionRegexMacroResolver(assistant, settings.displaySetting.userNickname),
                promptPresets = settings.promptPresets,
            )
        }
        val updatedNodes = updateMessageReasoningInNodes(
            nodes = currentConversation.messageNodes,
            messageId = messageId,
            reasoningCreatedAt = reasoningCreatedAt,
            reasoningText = effectiveReasoningText,
        ) ?: return
        conversations.putConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
        conversations.saveConversation(conversationId, conversations.currentConversation(conversationId))
    }

    private fun UIMessagePart.copyWithForkedFileUrl(): UIMessagePart {
        fun copyLocalFileIfNeeded(url: String): String {
            if (!url.startsWith("file:")) return url
            val copied = persistence.copyLocalFile(url)
            return copied ?: url
        }

        return when (this) {
            is UIMessagePart.Image -> copy(url = copyLocalFileIfNeeded(url))
            is UIMessagePart.Document -> copy(url = copyLocalFileIfNeeded(url))
            is UIMessagePart.Video -> copy(url = copyLocalFileIfNeeded(url))
            is UIMessagePart.Audio -> copy(url = copyLocalFileIfNeeded(url))
            else -> this
        }
    }
}

/**
 * 消息删除（树形分支 P1，设计稿 §四.2 删除语义）：
 * - 节点还有其它候选 → 只删该候选（selectIndex 夹取）；
 * - 候选删空 → **剪枝子树**（该节点 + 全部后代移除，破坏性——UI 层负责确认）。
 *   激活叶子在子树内时由 [pruneSubtree] 收回（父节点/剩余森林最新叶）。
 */
internal fun buildConversationAfterMessageDelete(
    conversation: Conversation,
    messageId: Uuid,
): Conversation? {
    val targetNode = conversation.messageNodes.firstOrNull { node ->
        node.messages.any { it.id == messageId }
    } ?: return null

    val nextMessages = targetNode.messages.filterNot { it.id == messageId }
    if (nextMessages.isNotEmpty()) {
        val nextSelectIndex = targetNode.selectIndex.coerceAtMost(nextMessages.lastIndex)
        return conversation.copy(
            messageNodes = conversation.messageNodes.map { node ->
                if (node.id == targetNode.id) {
                    node.copy(messages = nextMessages, selectIndex = nextSelectIndex)
                } else {
                    node
                }
            }
        )
    }

    return conversation.pruneSubtree(targetNode.id)
}
