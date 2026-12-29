package app.androidrik.rikkahub.service

import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.StreamChunkHandler
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.data.ai.ProviderRequestObserver
import app.androidrik.rikkahub.data.ai.Redactor
import app.androidrik.rikkahub.data.ai.collectCredentials
import app.androidrik.rikkahub.data.ai.compression.ANCHOR_EXTRACTION_INSTRUCTION
import app.androidrik.rikkahub.data.ai.compression.COMPRESS_SINGLE_STEP_MAX_CHARS
import app.androidrik.rikkahub.data.ai.compression.CompressionProgress
import app.androidrik.rikkahub.data.ai.compression.CompressionTier
import app.androidrik.rikkahub.data.ai.compression.GROUP_COMPRESS_INSTRUCTION
import app.androidrik.rikkahub.data.ai.compression.RollingCompressionResult
import app.androidrik.rikkahub.data.ai.compression.attachTraceSection
import app.androidrik.rikkahub.data.ai.compression.buildRollingAdditionalContext
import app.androidrik.rikkahub.data.ai.compression.buildTruncatedFallback
import app.androidrik.rikkahub.data.ai.compression.chunkTokenBudget
import app.androidrik.rikkahub.data.ai.compression.formatMessageForCompression
import app.androidrik.rikkahub.data.ai.compression.groupSummaryEnvelope
import app.androidrik.rikkahub.data.ai.compression.runCompressionLadder
import app.androidrik.rikkahub.data.ai.compression.runRefinePass
import app.androidrik.rikkahub.data.ai.compression.runRollingCompression
import app.androidrik.rikkahub.data.ai.compression.singleMessageTokenCap
import app.androidrik.rikkahub.data.ai.compression.splitIntoChunks
import app.androidrik.rikkahub.data.ai.compression.stripAnchorsSection
import app.androidrik.rikkahub.data.ai.compression.stripTraceSection
import app.androidrik.rikkahub.data.ai.prompts.MID_TURN_COMPRESS_INSTRUCTION
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.data.datastore.resolveCompressionRefineModel
import app.androidrik.rikkahub.utils.applyPlaceholders
import app.androidrik.rikkahub.utils.effectiveContextLength
import app.androidrik.rikkahub.utils.estimateTokenCount
import java.util.Locale
import kotlin.uuid.Uuid
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

internal fun interface CompressionTextHandler {
    suspend fun generateText(
        provider: ProviderSetting,
        messages: List<UIMessage>,
        params: TextGenerationParams,
    ): TextGenerationResult

    /**
     * 流式生成压缩摘要：长摘要写几分钟时连接持续有数据，不被网关/运营商按空闲断连。
     * 默认回退 `generateText` 仅供纯 JVM 测试桩；生产工厂必须覆写为 `streamText`。
     */
    suspend fun streamText(
        provider: ProviderSetting,
        messages: List<UIMessage>,
        params: TextGenerationParams,
        onReceiving: () -> Unit = {},
    ): UIMessage = generateText(provider, messages, params).message
}

/**
 * 把压缩响应流合并成一条消息；收到第一份内容调用 [onReceiving]。
 * 流正常结束但没有非空结束原因（或连接提前断开未发 Finish）说明摘要可能只写了一半，
 * 抛 [IOException] 供上层自动重试/降级，绝不把半截摘要写进检查点。
 */
internal suspend fun Flow<StreamChunk>.collectCompressionReply(
    model: Model,
    onReceiving: () -> Unit = {},
): UIMessage {
    val handler = StreamChunkHandler(model)
    var reply = UIMessage(role = MessageRole.ASSISTANT, parts = emptyList(), modelId = model.id)
    var receiving = false
    var finishReason: String? = null
    collect { chunk ->
        if (!receiving) {
            receiving = true
            onReceiving()
        }
        if (chunk is StreamChunk.Finish) {
            val reason = chunk.finishReason?.trim()?.lowercase()
            if (!reason.isNullOrBlank()) {
                // Reject explicit truncation even if a gateway later emits a synthetic stop.
                if (reason !in setOf("stop", "end_turn", "stop_sequence", "completed")) {
                    throw IOException("The summary did not complete normally")
                }
                finishReason = reason
            }
        }
        reply = handler.handle(listOf(reply), chunk).last()
    }
    if (finishReason == null) throw IOException("The response ended before the summary was complete")
    // 摘要只取正文 Text parts，避免 reasoning part 混入摘要文本或被 toText() 拼出前导换行
    val textParts = reply.parts.filterIsInstance<UIMessagePart.Text>()
    if (textParts.none { it.text.isNotBlank() }) throw IOException("The response contained no summary text")
    return reply.copy(parts = textParts)
}

internal fun interface CompressionHandlerFactory {
    fun create(
        provider: ProviderSetting,
        conversationId: Uuid,
        onRequestFinished: ((TokenUsage?) -> Unit)?,
        requestObserver: ProviderRequestObserver?,
    ): CompressionTextHandler
}

internal data class CompressionSummaryRequest(
    val conversationId: Uuid,
    val settings: Settings,
    val model: Model,
    val provider: ProviderSetting,
    val followModel: Model?,
    val messagesToCompress: List<UIMessage>,
    val priorSummary: String,
    val additionalPrompt: String,
    val targetTokens: Int,
    val midTurn: Boolean,
    val groupCompression: Boolean,
    val onProgress: (CompressionProgress) -> Unit = {},
    val onRequestFinished: ((TokenUsage?) -> Unit)? = null,
    val requestObserver: ProviderRequestObserver? = null,
    val localeName: String = Locale.getDefault().displayName,
    /** 压缩请求遇到可恢复网络/超时错误进入重试前回调（第 attempt 次重试，共 maxRetries 次） */
    val onRetry: (attempt: Int, maxRetries: Int, cause: Throwable) -> Unit = { _, _, _ -> },
    /** 收到压缩流第一份内容时回调（说明重试已收到响应，可恢复「压缩中」状态） */
    val onReceiving: () -> Unit = {},
)

/**
 * 压缩摘要执行器（第四轮 P10a 从 [ChatService.compressToCheckpoint] 拆出）：
 * 负责密钥脱敏、滚动/精炼/单步/截断失败阶梯及确定性痕迹附录拼接。
 */
internal class CompressionSummaryRunner(
    private val logInfo: (String) -> Unit,
    private val logWarn: (String) -> Unit,
    private val handlerFactory: CompressionHandlerFactory,
) {
    constructor(handlerFactory: CompressionHandlerFactory) : this(
        logInfo = {},
        logWarn = {},
        handlerFactory = handlerFactory,
    )
    suspend fun summarize(request: CompressionSummaryRequest): String {
        val conversationId = request.conversationId
        val settings = request.settings
        val model = request.model
        val provider = request.provider
        val followModel = request.followModel
        val messagesToCompress = request.messagesToCompress
        val priorSummary = request.priorSummary
        val additionalPrompt = request.additionalPrompt
        val targetTokens = request.targetTokens
        val midTurn = request.midTurn
        val groupCompression = request.groupCompression
        val onProgress = request.onProgress
        val onRequestFinished = request.onRequestFinished
        val requestObserver = request.requestObserver
        val localeName = request.localeName

        suspend fun <T> callWithRetry(block: suspend () -> T): T {
            var attempt = 0
            while (true) {
                try {
                    return block()
                } catch (e: Throwable) {
                    if (e is CancellationException && e !is TimeoutCancellationException) throw e
                    val retryable = e is IOException || e is TimeoutCancellationException
                    if (!retryable || attempt >= COMPRESSION_STREAM_MAX_RETRIES) throw e
                    attempt++
                    request.onRetry(attempt, COMPRESSION_STREAM_MAX_RETRIES, e)
                    logWarn("compression stream request failed (retry $attempt/$COMPRESSION_STREAM_MAX_RETRIES): ${e.message}")
                    delay(COMPRESSION_STREAM_RETRY_BASE_DELAY_MS * attempt)
                }
            }
        }

        // L1 已知密钥登记（Redactor §3.1）：供应商 keys + 两级 customHeaders 值。全量收集——
        // 历史里的密钥来源不限于当前助手（用户可能切换过助手/供应商后再压缩）。
        val credentials = collectCredentials(settings.providers, settings.assistants)
        // 脱敏计数归集（trace 附录审计行，§3.3）：prior 与各 chunk 的命中都并到这里
        val totalRedactionCounts = mutableMapOf<String, Int>()
        // 压缩摘要（可能被切成多块并发请求）也计入用量，source=COMPRESSION
        val providerHandler = handlerFactory.create(
            provider = provider,
            conversationId = conversationId,
            onRequestFinished = onRequestFinished,
            requestObserver = requestObserver,
        )

        // 旧检查点的**痕迹附录**不进模型视野（D296）：它是机械清单，模型看到只会原样抄进新摘要，
        // 层层压缩后叠成 N 份。摘掉后由 attachTraceSection 在代码侧接力（去重后并成一段）。
        // prior 进模型前同样过脱敏（§3.2）：历史检查点可能是本功能上线前的产物（含未脱敏密钥），
        // 已脱敏产物幂等通过；计数并入 trace 附录。
        val redactedPrior = Redactor.redact(stripTraceSection(priorSummary), credentials)
        redactedPrior.counts.forEach { (kind, n) -> totalRedactionCounts.merge(kind, n, Int::plus) }
        val priorBodyForCarry = redactedPrior.text

        // 多步压缩二期（design-multi-pass-compression §3.2 / Q5）：按压缩模型窗口算单条帽与分块 token 预算，
        // 取消旧版 2000 字符无条件截断（损失 ①），并消除 256 条无 token 上限的潜在超窗（事实 D）。
        val compressModelWindow = model.effectiveContextLength(settings)
        val perMessageTokenCap = singleMessageTokenCap(compressModelWindow)
        val perChunkTokenBudget = chunkTokenBudget(compressModelWindow)

        suspend fun compressChunk(
            chunk: List<UIMessage>,
            chunkIndex: Int,
            carry: String,
            requestAnchors: Boolean,
        ): String {
            // 提示词组装是纯 CPU 段（逐条格式化 + 脱敏 + 字符串拼接），与网络请求分开搬 IO
            val prompt = withContext(Dispatchers.IO) {
                val contentToCompress = chunk.joinToString("\n\n") {
                    formatMessageForCompression(it, maxTokens = perMessageTokenCap)
                }
                // 脱敏落点在**截断之后**（§3.2）：标记不会被截断切半；
                // 用户 additionalPrompt 不脱敏（显式输入与 chat 同信任域）
                val redactedContent = Redactor.redact(contentToCompress, credentials)
                redactedContent.counts.forEach { (kind, n) -> totalRedactionCounts.merge(kind, n, Int::plus) }
                val additional = buildRollingAdditionalContext(
                    chunkIndex = chunkIndex,
                    additionalPrompt = additionalPrompt,
                    carry = carry,
                )
                buildString {
                    append(
                        if (groupCompression) "$GROUP_COMPRESS_INSTRUCTION\nTarget tokens: $targetTokens; language: $localeName\n" +
                            "Additional context / previous summary:\n$additional\nPublic source records:\n${redactedContent.text}"
                        else settings.compressPrompt.applyPlaceholders(
                            "content" to redactedContent.text,
                            "target_tokens" to targetTokens.toString(),
                            "additional_context" to additional,
                            "locale" to localeName,
                        )
                    )
                    // 中途压缩指令追加在**用户模板之后**：不改用户手改过的提示词，也不与
                    // {additional_context}（用户附加指令）抢位置。
                    if (midTurn) {
                        appendLine()
                        appendLine()
                        append(MID_TURN_COMPRESS_INSTRUCTION)
                    }
                    if (requestAnchors) {
                        appendLine()
                        appendLine()
                        append(ANCHOR_EXTRACTION_INSTRUCTION)
                    }
                }
            }
            val message = callWithRetry {
                providerHandler.streamText(
                    provider = provider,
                    messages = listOf(UIMessage.user(prompt)),
                    params = backgroundTextGenerationParams(model),
                    onReceiving = request.onReceiving,
                )
            }
            return message.toText().trim()
                .takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Failed to generate compressed summary")
        }

        // 失败阶梯 C0(滚动+精炼) → C1(仅滚动) → C2(单步整体) → C4(截断兜底)（design-multi-pass-compression §3–§4）：
        // 滚动摘要串行携带 carry（消除块间失忆与 prior 重复注入）+ 输出侧退化自检（0.95 跳块）；
        // 精炼遍走 fastModelId → 压缩模型 → 对话模型，带回声/长度/不退化/fail-open 护栏。
        val sourceText = withContext(Dispatchers.IO) {
            messagesToCompress.joinToString("\n\n") {
                formatMessageForCompression(it, maxTokens = perMessageTokenCap)
            }
        }
        var latestRollingResult: RollingCompressionResult? = null
        val refineModel = if (groupCompression) null else settings.resolveCompressionRefineModel(followModel)
        val refineProvider = refineModel?.findProvider(settings.providers)
        val refineProviderHandler = if (refineModel != null && refineProvider != null) {
            if (refineModel.id == model.id && refineProvider.id == provider.id) {
                providerHandler
            } else {
                handlerFactory.create(
                    provider = refineProvider,
                    conversationId = conversationId,
                    onRequestFinished = onRequestFinished,
                    requestObserver = requestObserver,
                )
            }
        } else {
            null
        }
        val ladder = runCompressionLadder(
            sourceText = sourceText,
            primaryTier = CompressionTier.ROLLING,
            chunkedSummarize = {
                val chunks = withContext(Dispatchers.IO) {
                    splitIntoChunks(messagesToCompress, maxTokens = perChunkTokenBudget)
                }
                // §3.3 观测先行：每次压缩记录块数与每块估算 token 分布
                val chunkTokens = withContext(Dispatchers.IO) {
                    chunks.map { estimateTokenCount(it) }
                }
                logInfo(
                    "compressToCheckpoint: rolling chunks=${chunks.size} tokens=$chunkTokens " +
                        "budget=$perChunkTokenBudget (conv=$conversationId)",
                )
                val rolling = runRollingCompression(
                    chunks = chunks,
                    priorSummary = priorBodyForCarry,
                    summarizeChunk = { idx, chunk, carry ->
                        compressChunk(
                            chunk = chunk,
                            chunkIndex = idx,
                            carry = carry,
                            requestAnchors = refineProviderHandler != null,
                        )
                    },
                    onProgress = onProgress,
                )
                latestRollingResult = rolling
                logInfo(
                    "compressToCheckpoint: rolling done anchors=${rolling.anchors.size} " +
                        "skipped=${rolling.skippedChunks} containment=${rolling.containmentScores.map { "%.2f".format(it) }} " +
                        "(conv=$conversationId)",
                )
                rolling.summaryBody
            },
            refineSummary = if (refineModel != null && refineProvider != null && refineProviderHandler != null) {
                refine@{ _ ->
                    val rolling = latestRollingResult ?: return@refine null
                    val outcome = runRefinePass(
                        sourceText = sourceText,
                        rollingResult = rolling,
                        targetTokens = targetTokens,
                        locale = localeName,
                        refineCall = { refinePrompt ->
                            callWithRetry {
                                refineProviderHandler.streamText(
                                    provider = refineProvider,
                                    messages = listOf(UIMessage.user(refinePrompt)),
                                    params = backgroundTextGenerationParams(refineModel),
                                    onReceiving = request.onReceiving,
                                )
                            }.toText().trim()
                        },
                    )
                    logInfo(
                        "compressToCheckpoint: refine refined=${outcome.refined} reason=${outcome.reason} " +
                            "facts=${"%.2f".format(outcome.scores.hardFactRatio)} " +
                            "anchors=${"%.2f".format(outcome.scores.anchorRatio)} " +
                            "confidence=${"%.2f".format(outcome.scores.combinedConfidence(outcome.refined))} " +
                            "(conv=$conversationId)",
                    )
                    if (outcome.refined) outcome.summary else null
                }
            } else {
                null
            },
            singleSummarize = if (sourceText.length <= COMPRESS_SINGLE_STEP_MAX_CHARS) {
                {
                    stripAnchorsSection(
                        compressChunk(
                            chunk = messagesToCompress,
                            chunkIndex = 0,
                            carry = priorBodyForCarry,
                            requestAnchors = false,
                        )
                    )
                }
            } else {
                null
            },
            truncatedFallback = buildTruncatedFallback(sourceText),
            onProgress = onProgress,
        )
        if (ladder.tier != CompressionTier.ROLLING_REFINED &&
            ladder.tier != CompressionTier.ROLLING &&
            ladder.tier != CompressionTier.CHUNKED
        ) {
            logWarn("compressToCheckpoint fell to tier=${ladder.tier} for $conversationId (coverage gate / upstream failure)")
        }
        val combined = ladder.summary
        require(!groupCompression || ladder.tier != CompressionTier.TRUNCATED) { "群聊摘要生成失败或覆盖不足，未写入检查点，请重试" }
        // D296 判据（本仓落地）：摘要正文由模型「写」，本段工具/文件/媒体痕迹由代码「抄」。
        // 模型看不到被压掉的原文，摘要里漏掉的路径/句柄压完就再也回不去；附录是纯确定性提取，
        // 不调模型、不幻觉。**覆盖率闸已在阶梯里跑完**（分母 sourceText 只含原文正文），
        // 附录在此之后才拼上，不参与「硬事实逐字命中」判据；附录 token 超过摘要目标 1/4
        // 时整节不接（草稿正文永远优先，见 CompressionTraces.attachTraceSection）。
        val checkpointBody = withContext(Dispatchers.IO) {
            if (groupCompression) groupSummaryEnvelope(combined, messagesToCompress, priorSummary) else attachTraceSection(
                summary = combined,
                priorSummary = priorSummary,
                messages = messagesToCompress,
                targetTokens = targetTokens,
                redactionCounts = totalRedactionCounts,
            )
        }
        if (totalRedactionCounts.isNotEmpty()) {
            // 审计日志（§3.3）：只记 kind×次数，不出现原值
            logInfo(
                "compressToCheckpoint: redacted secrets " +
                    totalRedactionCounts.entries.joinToString(", ") { "${it.key}×${it.value}" } +
                    " (conv=$conversationId)",
            )
        }
        return checkpointBody
    }
}

private const val COMPRESSION_STREAM_MAX_RETRIES = 2
private const val COMPRESSION_STREAM_RETRY_BASE_DELAY_MS = 1_000L
