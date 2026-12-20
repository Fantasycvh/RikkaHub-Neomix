package app.androidrik.ai.provider.providers

import app.androidrik.ai.util.SseTraceRecorder
import app.androidrik.ai.util.checkAttachmentLimit
import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.onFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import app.androidrik.ai.core.MessageRole
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.resolveReasoningOverride
import app.androidrik.ai.core.serverToolUseCounts
import app.androidrik.ai.core.TokenUsage
import app.androidrik.ai.provider.effectiveApiKeys
import app.androidrik.ai.provider.ClaudePromptCacheTtl
import app.androidrik.ai.provider.Model
import app.androidrik.ai.provider.*
import app.androidrik.ai.provider.ModelAbility
import app.androidrik.ai.provider.Provider
import app.androidrik.ai.provider.ProviderQuota
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.runQuotaQuery
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.provider.TextGenerationResult
import app.androidrik.ai.provider.providers.claude.ClaudeStreamDecoder
import app.androidrik.ai.provider.stream.SseEvent
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.ui.ClaudeReasoningMetadata
import app.androidrik.ai.ui.DeferredToolSearchResultMetadata
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.metadataAs
import app.androidrik.ai.ui.toMetadata
import app.androidrik.common.http.KeyRoulette
import app.androidrik.common.http.configureClientWithProxy
import app.androidrik.ai.util.configureReferHeaders
import app.androidrik.ai.util.configureSessionHeaders
import app.androidrik.ai.util.encodeBase64
import app.androidrik.ai.util.json
import app.androidrik.common.http.mergeCustomBody
import app.androidrik.ai.util.parseErrorDetail
import app.androidrik.ai.util.stringSafe
import app.androidrik.ai.util.applyCustomHeaders
import app.androidrik.ai.util.toHeaders
import app.androidrik.common.http.await
import app.androidrik.common.http.jsonObjectOrNull
import app.androidrik.common.http.jsonPrimitiveOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import kotlin.time.Clock
import app.androidrik.ai.util.summarizeRequestBody
import app.androidrik.ai.util.summarizeErrorBody
import app.androidrik.ai.util.summarizeSseEvent

private const val TAG = "ClaudeProvider"
private const val ANTHROPIC_VERSION = "2023-06-01"

class ClaudeProvider(private val client: OkHttpClient, context: Context? = null) : Provider<ProviderSetting.Claude> {
    // 默认顺序模式（优先级语义：列表顺序即优先级，首个=首选，失败按序切下一个）；
    // LRU 保留为可选（未来配置切换），当前统一走默认顺序
    private val keyRoulette = KeyRoulette.default()

    override suspend fun fetchModelCatalog(providerSetting: ProviderSetting.Claude): CatalogFetchResult =
        withContext(Dispatchers.IO) {
            val scope = CatalogScope(providerSetting.id.toString(), listOf("claude"))
            val key = keyRoulette.next(providerSetting.effectiveApiKeys, providerSetting.id.toString())
            collectCatalogPages(scope) { cursor ->
                val url = "${providerSetting.baseUrl}/models".toHttpUrl()
                    .newBuilder().addQueryParameter("limit", "100")
                    .apply { cursor?.let { addQueryParameter("after_id", it) } }.build()
                val request = Request.Builder().url(url).get()
                    .addHeader("x-api-key", key).addHeader("anthropic-version", ANTHROPIC_VERSION)
                    .applyCustomHeaders(providerSetting).build()
                parseStandardCatalog(client.configureClientWithProxy(providerSetting.proxy).catalogJson(request), cursorPagination = true)
            }
        }

    override suspend fun generateText(
        providerSetting: ProviderSetting.Claude,
        messages: List<UIMessage>,
        params: TextGenerationParams
    ): TextGenerationResult = withContext(Dispatchers.IO) {
        val requestBody = buildMessageRequest(providerSetting, messages, params)
        val request = Request.Builder()
            .url("${providerSetting.baseUrl}/messages")
            .post(json.encodeToString(requestBody).toRequestBody("application/json".toMediaType()))
            .addHeader("x-api-key", keyRoulette.next(providerSetting.effectiveApiKeys, providerSetting.id.toString()))
            .addHeader("anthropic-version", ANTHROPIC_VERSION)
            .configureSessionHeaders(providerSetting.baseUrl, params.sessionId)
            .configureReferHeaders(providerSetting.baseUrl)
            .applyCustomHeaders(providerSetting, params.customHeaders)
            .build()

        Log.i(TAG, "generateText: ${summarizeRequestBody(json, requestBody)}")

        val response = client.configureClientWithProxy(providerSetting.proxy).newCall(request).await()
        if (!response.isSuccessful) {
            throw Exception("Failed to get response: ${response.code} ${response.body?.string()}")
        }

        val bodyStr = response.body?.string() ?: ""
        val bodyJson = json.parseToJsonElement(bodyStr).jsonObject

        // 从 JsonObject 中提取必要的信息
        val id = bodyJson["id"]?.jsonPrimitive?.contentOrNull ?: ""
        val model = bodyJson["model"]?.jsonPrimitive?.contentOrNull ?: ""
        val content = bodyJson["content"]?.jsonArray ?: JsonArray(emptyList())
        val stopReason = bodyJson["stop_reason"]?.jsonPrimitive?.contentOrNull ?: "unknown"
        val usage = parseTokenUsage(bodyJson)

        TextGenerationResult(
            id = id,
            model = model,
            message = parseMessage(content),
            finishReason = stopReason,
            usage = usage,
        )
    }

    override suspend fun getQuota(providerSetting: ProviderSetting.Claude): ProviderQuota? =
        client.configureClientWithProxy(providerSetting.proxy).runQuotaQuery(providerSetting) {
            keyRoulette.next(providerSetting.effectiveApiKeys, providerSetting.id.toString())
        }

    override suspend fun streamText(
        providerSetting: ProviderSetting.Claude,
        messages: List<UIMessage>,
        params: TextGenerationParams
    ): Flow<StreamChunk> = callbackFlow {
        val requestBody = buildMessageRequest(providerSetting, messages, params, stream = true)
        val request = Request.Builder()
            .url("${providerSetting.baseUrl}/messages")
            .post(json.encodeToString(requestBody).toRequestBody("application/json".toMediaType()))
            .addHeader("x-api-key", keyRoulette.next(providerSetting.effectiveApiKeys, providerSetting.id.toString()))
            .addHeader("anthropic-version", ANTHROPIC_VERSION)
            .addHeader("Content-Type", "application/json")
            .configureSessionHeaders(providerSetting.baseUrl, params.sessionId)
            .configureReferHeaders(providerSetting.baseUrl)
            .applyCustomHeaders(providerSetting, params.customHeaders)
            .build()

        Log.i(TAG, "streamText: ${summarizeRequestBody(json, requestBody)}")

        // 每条流一个解码器实例（对齐上游 #1648）
        val decoder = ClaudeStreamDecoder()

        // SSE 分块轨迹（批次 5a）：只记序号/事件名/字符数，不打正文
        val sseTrace = SseTraceRecorder.start("${providerSetting.baseUrl}/messages", "POST")

        val listener = object : EventSourceListener() {
            override fun onEvent(
                eventSource: EventSource,
                id: String?,
                type: String?,
                data: String
            ) {
                sseTrace?.onEvent(type, data)
                Log.d(TAG, "onEvent: ${summarizeSseEvent(type, data, terminal = type == "message_stop" || type == "error")}")
                try {
                    // 解码器内部处理 content_block_* / message_delta / message_stop / error，
                    // 并把 [DONE] 视作正常收尾。
                    val result = decoder.accept(
                        SseEvent(
                            id = id,
                            event = type?.takeIf { it.isNotBlank() },
                            data = data,
                        )
                    )
                    result.chunks.forEach { chunk ->
                        trySend(chunk).onFailure { e ->
                            Log.w(TAG, "onEvent: chunk dropped (${e?.message})")
                        }
                    }
                    if (result.completed) close()
                } catch (e: Throwable) {
                    close(e)
                }
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                var exception = t
                sseTrace?.finish("failed")

                t?.printStackTrace()
                Log.e(TAG, "onFailure: ${t?.javaClass?.name} ${t?.message} / $response")

                val bodyRaw = response?.body?.stringSafe()
                try {
                    if (!bodyRaw.isNullOrBlank()) {
                        val bodyElement = Json.parseToJsonElement(bodyRaw)
                        Log.i(TAG, "Error response (${summarizeErrorBody(bodyElement.toString())})")
                        exception = bodyElement.parseErrorDetail()
                    }
                } catch (e: Throwable) {
                    Log.w(TAG, "onFailure: failed to parse error body (${summarizeErrorBody(bodyRaw)})")
                    e.printStackTrace()
                } finally {
                    // ⚠️ close(null) 等于**正常结束**：HTTP 非 2xx 且错误体为空/解析失败时
                    // exception 仍是 null，必须给兜底，不能把失败当成功收尾
                    // （同 ChatCompletionsAPI.onFailure 的既有处理）
                    close(exception ?: java.io.IOException("SSE stream failed without exception (HTTP ${response?.code ?: "?"})"))
                }
            }

            override fun onClosed(eventSource: EventSource) {
                sseTrace?.finish("closed")
                close()
            }
        }

        val eventSource = EventSources.createFactory(client.configureClientWithProxy(providerSetting.proxy))
            .newEventSource(request, listener)

        awaitClose {
            Log.d(TAG, "Closing eventSource")
            eventSource.cancel()
        }
        // trySend 在缓冲满时会静默丢弃 delta，导致回复中间缺字 (#1295)，因此缓冲必须无界
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.IO)

    private fun buildMessageRequest(
        providerSetting: ProviderSetting.Claude,
        messages: List<UIMessage>,
        params: TextGenerationParams,
        stream: Boolean = false
    ): JsonObject = buildClaudeRequestBody(providerSetting, messages, params, stream)

    internal fun buildClaudeRequestBody(
        providerSetting: ProviderSetting.Claude,
        messages: List<UIMessage>,
        params: TextGenerationParams,
        stream: Boolean = false
    ): JsonObject {
        val deferredProtocol = params.model.deferredToolProtocol(providerSetting)
        val hasEagerTool = params.tools.any { !it.deferLoading }
        val hasDeferredTool = params.tools.any { it.deferLoading }
        val useDeferLoading = deferredProtocol == DeferredToolProtocol.ANTHROPIC_DEFER_LOADING &&
            hasEagerTool && hasDeferredTool
        val availableToolNames = params.tools.mapTo(mutableSetOf()) { it.name }

        return buildJsonObject {
            put("model", params.model.modelId)
            put(
                "messages",
                buildMessagesInternal(
                    messages = messages,
                    promptCaching = providerSetting.promptCaching,
                    promptCacheTtl = providerSetting.promptCacheTtl,
                    useDeferLoading = useDeferLoading,
                    availableToolNames = availableToolNames,
                )
            )
            put("max_tokens", params.maxTokens ?: 64_000)

            // 顶层 cache_control: 让 Anthropic 自动管理缓存断点
            if (providerSetting.promptCaching) {
                put("cache_control", cacheControlEphemeral(providerSetting.promptCacheTtl))
            }

            if (params.temperature != null && !params.reasoningLevel.isEnabled) put(
                "temperature",
                params.temperature
            )
            if (params.topP != null) put("top_p", params.topP)

            put("stream", stream)

            // system prompt
            val systemMessage = messages.firstOrNull { it.role == MessageRole.SYSTEM }
            val systemTextParts = systemMessage?.parts?.filterIsInstance<UIMessagePart.Text>().orEmpty()
            if (systemTextParts.isNotEmpty()) {
                put("system", buildJsonArray {
                    systemTextParts.forEachIndexed { index, part ->
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", part.text)
                            if (providerSetting.promptCaching && index == systemTextParts.lastIndex) {
                                put("cache_control", cacheControlEphemeral(providerSetting.promptCacheTtl))
                            }
                        })
                    }
                })
            }

            // 处理 thinking
            // Anthropic 新 API: adaptive 模式 + output_config.effort 控制强度
            // 旧的 type=enabled + budget_tokens 在 Opus 4.7+ 上已不支持
            if (params.model.abilities.contains(ModelAbility.REASONING)) {
                when (params.reasoningLevel) {
                    ReasoningLevel.OFF -> {
                        put("thinking", buildJsonObject { put("type", "disabled") })
                    }

                    ReasoningLevel.AUTO -> {
                        put("thinking", buildJsonObject {
                            put("type", "adaptive")
                            put("display", "summarized")
                        })
                    }

                    else -> {
                        put("thinking", buildJsonObject {
                            put("type", "adaptive")
                            put("display", "summarized")
                        })
                        // 模型级覆盖优先,提供商级兜底(见 ReasoningOverride)
                        val override = resolveReasoningOverride(params.model, providerSetting)
                        put("output_config", buildJsonObject {
                            put("effort", override?.effort ?: params.reasoningLevel.effort)
                        })
                    }
                }
            }

            // 处理工具
            if (params.model.abilities.contains(ModelAbility.TOOL) && params.tools.isNotEmpty()) {
                val eagerTools = if (useDeferLoading) params.tools.filterNot { it.deferLoading } else params.tools
                val deferredTools = if (useDeferLoading) params.tools.filter { it.deferLoading } else emptyList()
                val orderedTools = eagerTools + deferredTools
                // 缓存断点禁止打在带 defer_loading 的工具上：启用延迟加载时落到最后一个常驻工具
                val cacheTargetIndex = if (useDeferLoading) eagerTools.lastIndex else orderedTools.lastIndex
                putJsonArray("tools") {
                    orderedTools.forEachIndexed { index, tool ->
                        add(buildJsonObject {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("input_schema", json.encodeToJsonElement(tool.parameters()))
                            if (useDeferLoading && tool.deferLoading) {
                                put("defer_loading", true)
                            }
                            if (providerSetting.promptCaching && index == cacheTargetIndex) {
                                put("cache_control", cacheControlEphemeral(providerSetting.promptCacheTtl))
                            }
                        })
                    }
                }
            }
        }.mergeCustomBody(params.effectiveCustomBody)
    }

    private fun cacheControlEphemeral(promptCacheTtl: ClaudePromptCacheTtl) = buildJsonObject {
        put("type", "ephemeral")
        promptCacheTtl.apiValue?.let { put("ttl", it) }
    }

    private fun buildMessages(
        messages: List<UIMessage>,
        promptCaching: Boolean,
        promptCacheTtl: ClaudePromptCacheTtl,
    ) = buildMessagesInternal(
        messages = messages,
        promptCaching = promptCaching,
        promptCacheTtl = promptCacheTtl,
        useDeferLoading = false,
        availableToolNames = emptySet(),
    )

    private fun buildMessagesInternal(
        messages: List<UIMessage>,
        promptCaching: Boolean,
        promptCacheTtl: ClaudePromptCacheTtl,
        useDeferLoading: Boolean,
        availableToolNames: Set<String>,
    ) = buildJsonArray {
        // 第一条 system 的内容已进顶层 system 参数（见 generateRequestBody）；
        // **后续的 system 消息不能丢弃**（如轮次尾部注入的 system 段）——但 Claude 的
        // messages 不接受 system 角色，且 system 参数在位置 0（动态内容放那里会作废
        // 整段缓存）⇒ 降级为 user 发送：位置语义保住、缓存保住，仅语气降级。
        // ⚠️ 过滤条件必须是「保留全部可上传消息」：曾写成
        // `it.role != SYSTEM || it === firstSystem`，非首条 system 会在进入 `when` 之前被滤掉 ⇒
        // 下面的 SYSTEM→user 降级分支成了**死代码**、后续 system 被**静默丢弃**（与上面声明的
        // 「不能丢弃」相反；2026-10-06 单测实测并修正，GoogleProvider/ResponseAPI 两处同款一并改）。
        val firstSystem = messages.firstOrNull { it.role == MessageRole.SYSTEM }
        val replayIds = ToolReplayIds(messages)
        messages
            .filter { it.isValidToUpload() }
            .forEach { message ->
                when {
                    message.role == MessageRole.ASSISTANT ->
                        addAssistantMessage(message, replayIds, useDeferLoading, availableToolNames)
                    message === firstSystem -> return@forEach // 已进 system 参数，跳过防重复
                    message.role == MessageRole.SYSTEM -> addUserMessage(message.asDowngradedSystemMessage())
                    else -> addUserMessage(message)
                }
            }
    }.let { messagesArray ->
        if (!promptCaching) return@let messagesArray
        insertMessagesCacheControl(messagesArray, promptCacheTtl)
    }

    /**
     * 在倒数第二条非 tool_result 的 user message 的最后一个 content block 上插入 cache_control
     */
    private fun insertMessagesCacheControl(
        messages: JsonArray,
        promptCacheTtl: ClaudePromptCacheTtl
    ): JsonArray {
        // 找出所有非 tool_result 的 user message 的索引
        val realUserIndices = messages.mapIndexedNotNull { index, msg ->
            val obj = msg.jsonObject
            if (obj["role"]?.jsonPrimitive?.contentOrNull == "user") {
                val content = obj["content"]?.jsonArray
                val isToolResult = content?.any {
                    it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "tool_result"
                } == true
                if (!isToolResult) index else null
            } else null
        }

        // 取倒数第二条
        val targetIndex = if (realUserIndices.size >= 2) {
            realUserIndices[realUserIndices.size - 2]
        } else return messages

        // 在目标 message 的最后一个 content block 上添加 cache_control
        return JsonArray(messages.mapIndexed { index, msg ->
            if (index == targetIndex) {
                val obj = msg.jsonObject
                val content = obj["content"]?.jsonArray ?: return@mapIndexed msg
                val newContent = JsonArray(content.mapIndexed { contentIndex, block ->
                    if (contentIndex == content.lastIndex) {
                        JsonObject(
                            block.jsonObject + mapOf("cache_control" to cacheControlEphemeral(promptCacheTtl))
                        )
                    } else block
                })
                JsonObject(obj + mapOf("content" to newContent))
            } else msg
        })
    }

    private fun JsonArrayBuilder.addAssistantMessage(
        message: UIMessage,
        replayIds: ToolReplayIds,
        useDeferLoading: Boolean = false,
        availableToolNames: Set<String> = emptySet(),
    ) {
        val groups = groupPartsByToolBoundary(message.parts, replayIds)
        val contentBuffer = mutableListOf<JsonObject>()

        for (group in groups) {
            when (group) {
                is PartGroup.Content -> {
                    group.parts.mapNotNull { it.toContentBlock() }.forEach { contentBuffer.add(it) }
                }

                is PartGroup.Tools -> {
                    // 添加 tool_use 到内容缓冲
                    group.tools.forEach { contentBuffer.add(it.toToolUseBlock()) }

                    // 输出 assistant 消息
                    add(buildJsonObject {
                        put("role", "assistant")
                        putJsonArray("content") { contentBuffer.forEach { add(it) } }
                    })
                    contentBuffer.clear()

                    // 紧跟 tool_result
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            group.tools.forEach { add(it.toToolResultBlock(useDeferLoading, availableToolNames)) }
                        }
                    })
                }
            }
        }

        // 输出剩余内容
        if (contentBuffer.isNotEmpty()) {
            add(buildJsonObject {
                put("role", "assistant")
                putJsonArray("content") { contentBuffer.forEach { add(it) } }
            })
        }
    }

    private fun JsonArrayBuilder.addUserMessage(message: UIMessage) {
        add(buildJsonObject {
            put("role", message.role.name.lowercase())
            putJsonArray("content") {
                message.parts.mapNotNull { it.toContentBlock() }.forEach { add(it) }
            }
        })
    }

    private fun UIMessagePart.toContentBlock(): JsonObject? = when (this) {
        is UIMessagePart.Text -> buildJsonObject {
            put("type", "text")
            put("text", text)
        }

        is UIMessagePart.Image -> buildJsonObject {
            encodeBase64(withPrefix = false).checkAttachmentLimit().onSuccess { encoded ->
                put("type", "image")
                put("source", buildJsonObject {
                    put("type", "base64")
                    put("media_type", encoded.mimeType)
                    put("data", encoded.base64)
                })
            }.onFailure {
                Log.w(TAG, "encode image failed: $url", it)
                put("type", "text")
                put("text", "")
            }
        }

        is UIMessagePart.Reasoning -> {
            val meta = metadataAs<ClaudeReasoningMetadata>()
            when {
                // redacted_thinking 原样回传（内容不可见，只有 data）
                meta?.redactedData != null -> buildJsonObject {
                    put("type", "redacted_thinking")
                    put("data", meta.redactedData)
                }
                // 无签名的思考块一律不回传（跨供应商历史/导入/旧消息——Anthropic 会以
                // Invalid signature 拒整请求；省略对旧轮次安全，最后一条工具循环轮的
                // 思考来自本仓流式解析、必带签名）
                meta?.signature == null -> null
                else -> buildJsonObject {
                    put("type", "thinking")
                    put("thinking", reasoning)
                    put("signature", meta.signature)
                }
            }
        }

        else -> null
    }

    private fun UIMessagePart.Tool.toToolUseBlock() = buildJsonObject {
        put("type", "tool_use")
        put("id", toolCallId)
        put("name", toolName)
        put("input", inputAsJson())
    }

    private fun UIMessagePart.Tool.toToolResultBlock(
        useDeferLoading: Boolean = false,
        availableToolNames: Set<String> = emptySet(),
    ) = buildJsonObject {
        put("type", "tool_result")
        put("tool_use_id", toolCallId)
        val searchMeta = if (useDeferLoading) {
            output.firstNotNullOfOrNull { it.metadataAs<DeferredToolSearchResultMetadata>() }
        } else {
            null
        }
        val validRefs = searchMeta?.loadedToolNames
            .orEmpty()
            .distinct()
            .filter { it in availableToolNames }
        putJsonArray("content") {
            if (validRefs.isNotEmpty()) {
                validRefs.forEach { refName ->
                    add(buildJsonObject {
                        put("type", "tool_reference")
                        put("tool_name", refName)
                    })
                }
            } else {
                val blocks = output.mapNotNull { it.toContentBlock() }
                if (blocks.isNotEmpty()) {
                    blocks.forEach { add(it) }
                } else if (searchMeta != null) {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", "No matching deferred tools available.")
                    })
                }
            }
        }
    }

    private fun parseMessage(content: JsonArray): UIMessage {
        val parts = mutableListOf<UIMessagePart>()

        content.forEach { contentBlock ->
            val block = contentBlock.jsonObject
            val type = block["type"]?.jsonPrimitive?.contentOrNull

            when (type) {
                "text", "text_delta" -> {
                    val text = block["text"]?.jsonPrimitive?.contentOrNull ?: ""
                    if (text.isNotEmpty()) {
                        parts.add(UIMessagePart.Text(text))
                    }
                }

                "thinking", "thinking_delta", "signature_delta" -> {
                    val thinking = block["thinking"]?.jsonPrimitive?.contentOrNull ?: ""
                    val signature = block["signature"]?.jsonPrimitive?.contentOrNull
                    if (thinking.isNotEmpty() || signature != null) {
                        val reasoning = UIMessagePart.Reasoning(
                            reasoning = thinking,
                            createdAt = Clock.System.now(),
                            finishedAt = null
                        )
                        if (signature != null) {
                            reasoning.metadata = ClaudeReasoningMetadata(signature = signature).toMetadata()
                        }
                        parts.add(reasoning)
                    }
                }

                "redacted_thinking" -> {
                    // redacted_thinking（安全策略触发的加密推理）：必须保留并原样回传，
                    // 丢弃会让下一轮请求缺 thinking 块 → Anthropic 400
                    // 「Expected thinking or redacted_thinking, but found tool_use」。
                    // 内容本仓不可见（reasoning 留空），回传走 metadata.redactedData。
                    val data = block["data"]?.jsonPrimitiveOrNull?.contentOrNull
                    if (!data.isNullOrBlank()) {
                        parts.add(
                            UIMessagePart.Reasoning(
                                reasoning = "",
                                metadata = ClaudeReasoningMetadata(redactedData = data).toMetadata()
                            )
                        )
                    }
                }

                "tool_use" -> {
                    val id = block["id"]?.jsonPrimitive?.contentOrNull ?: ""
                    val name = block["name"]?.jsonPrimitive?.contentOrNull ?: ""
                    val input = block["input"]?.jsonObject ?: JsonObject(emptyMap())
                    parts.add(
                        UIMessagePart.Tool(
                            toolCallId = id,
                            toolName = name,
                            input = if (input.isEmpty()) "" else json.encodeToString(input),
                            output = emptyList()
                        )
                    )
                }

                "input_json_delta" -> {
                    val input = block["partial_json"]?.jsonPrimitive?.contentOrNull
                    parts.add(
                        UIMessagePart.Tool(
                            toolCallId = "",
                            toolName = "",
                            input = input ?: "",
                            output = emptyList()
                        )
                    )
                }
            }
        }

        return UIMessage(
            role = MessageRole.ASSISTANT,
            parts = parts
        )
    }

    private fun parseTokenUsage(bodyJson: JsonObject?): TokenUsage? {
        if (bodyJson == null) return null

        // 回退到标准 usage 字段
        val usageJson = bodyJson["usage"]?.jsonObject
            ?: bodyJson["message"]?.jsonObject?.get("usage")?.jsonObject
            ?: return null
        val inputTokens = usageJson["input_tokens"]?.jsonPrimitive?.intOrNull ?: 0
        val cachedInputTokens = usageJson["cache_read_input_tokens"]?.jsonPrimitiveOrNull?.intOrNull ?: 0
        val cachedCreationTokens = usageJson["cache_creation_input_tokens"]?.jsonPrimitiveOrNull?.intOrNull ?: 0
        val completionTokens = usageJson["output_tokens"]?.jsonPrimitive?.intOrNull ?: 0
        val promptTokens = inputTokens + cachedInputTokens + cachedCreationTokens
        // DeepSeek 的 Anthropic 兼容端点同样用 usage.server_tool_use 汇报内置工具计费次数
        val serverToolUse = usageJson.serverToolUseCounts()
        return TokenUsage(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            totalTokens = promptTokens + completionTokens,
            cachedTokens = cachedInputTokens,
            toolSearch = serverToolUse.search,
            toolFetch = serverToolUse.fetch,
            toolImageSearch = serverToolUse.imageSearch,
        )
    }
}

/**
 * Claude 的「服务端工具调用/结果」块类型判定（移植自上游 #1648）。
 *
 * Anthropic 的内置工具（web_search / code_execution / bash 等）在流里以
 * `*_tool_use` / `*_tool_result` 类型出现，与用户自定义工具（`tool_use` / `tool_result`）区分。
 */
internal fun String?.isClaudeServerToolResultType(): Boolean =
    this != null && this != "tool_result" && endsWith("_tool_result")

internal fun String?.isClaudeServerToolUseType(): Boolean =
    this == "server_tool_use" || (this != null && this != "tool_use" && endsWith("_tool_use"))

/** 服务端工具结果是否以错误结束（`*_error` 内容块）。 */
internal fun JsonElement?.isClaudeServerToolError(): Boolean {
    val content = this as? JsonObject ?: return false
    return content["type"]?.jsonPrimitive?.contentOrNull?.endsWith("_error") == true
}
