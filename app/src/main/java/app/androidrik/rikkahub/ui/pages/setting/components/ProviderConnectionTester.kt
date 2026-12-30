package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import app.androidrik.ai.core.ReasoningLevel
import app.androidrik.ai.core.Tool
import app.androidrik.ai.provider.ModelType
import app.androidrik.ai.provider.ProviderManager
import app.androidrik.ai.provider.ProviderSetting
import app.androidrik.ai.provider.TextGenerationParams
import app.androidrik.ai.ui.UIMessage
import app.androidrik.ai.provider.isDeepSeekEndpoint
import app.androidrik.ai.provider.withdrawDeepSeekStreamRefusal
import app.androidrik.ai.ui.isContentFilterTruncation
import app.androidrik.ai.ui.StreamChunk
import app.androidrik.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Connect
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.findProvider
import app.androidrik.rikkahub.ui.components.ai.ModelSelector
import app.androidrik.rikkahub.ui.theme.extendColors
import app.androidrik.rikkahub.utils.UiState
import org.koin.compose.koinInject

@Composable
fun ProviderConnectionTester(
    internalProvider: ProviderSetting,
) {
    var showTestDialog by remember { mutableStateOf(false) }
    val providerManager = koinInject<ProviderManager>()
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current

    // 带标签的入口（而非纯图标）：此前只有一个小图标、无任何文字，
    // 用户普遍不知道这里能测连通性（handoff 待办「测试连接入口可发现性」）。
    // 顺带修了无障碍：原先 `Icon(..., null)` 连 contentDescription 都没有，读屏软件读不出这是干什么的。
    TextButton(onClick = { showTestDialog = true }) {
        Icon(
            imageVector = HugeIcons.Connect,
            contentDescription = null, // 按钮文字即标签，避免读屏重复播报
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.setting_provider_page_test_connection))
    }

    if (showTestDialog) {
        var model by remember(internalProvider) {
            // 优先用**未被停用**的模型来测连通性（停用往往意味着该模型不可用/不想用）；
            // 若全被停用则退回任意一个，保证「测试连接」始终有东西可测。
            mutableStateOf(
                internalProvider.models.firstOrNull { it.type == ModelType.CHAT && it.enabled }
                    ?: internalProvider.models.firstOrNull { it.type == ModelType.CHAT }
            )
        }
        var nonStreamingState: UiState<String> by remember { mutableStateOf(UiState.Idle) }
        var streamingState: UiState<String> by remember { mutableStateOf(UiState.Idle) }
        var toolsState: UiState<String> by remember { mutableStateOf(UiState.Idle) }
        var streamingText by remember { mutableStateOf("") }

        fun resetStates() {
            nonStreamingState = UiState.Idle
            streamingState = UiState.Idle
            toolsState = UiState.Idle
            streamingText = ""
        }

        AlertDialog(
            onDismissRequest = { showTestDialog = false },
            title = {
                Text(stringResource(R.string.setting_provider_page_test_connection))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModelSelector(
                        modelId = model?.id,
                        providers = listOf(internalProvider),
                        type = ModelType.CHAT,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        model = it
                    }

                    TestResultItem(
                        label = stringResource(R.string.setting_provider_page_test_non_streaming),
                        state = nonStreamingState,
                        resultText = (nonStreamingState as? UiState.Success)?.data ?: ""
                    )

                    TestResultItem(
                        label = stringResource(R.string.setting_provider_page_test_streaming),
                        state = streamingState,
                        resultText = streamingText
                    )

                    TestResultItem(
                        label = stringResource(R.string.setting_provider_page_test_tool_call),
                        state = toolsState,
                        resultText = (toolsState as? UiState.Success)?.data ?: ""
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showTestDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val testModel = model ?: return@TextButton
                        // 上游 #2356（1fb091529）：和聊天一致——模型设置了提供商重写
                        // （providerOverwrite：API Key、Base URL 等）时，测试也用重写后的
                        // 配置发请求，否则重写配置在这里永远测不到真实生效情况
                        val providerSetting = testModel.findProvider(listOf(internalProvider)) ?: internalProvider
                        val provider = providerManager.getProviderByType(providerSetting)
                        val deepSeek = providerSetting.isDeepSeekEndpoint
                        val withdrawStreamRefusal = providerSetting.withdrawDeepSeekStreamRefusal
                        fun checkResponse(reason: String?, streaming: Boolean = false) {
                            if (deepSeek && isContentFilterTruncation(reason)) {
                                if (streaming && withdrawStreamRefusal) streamingText = ""
                                error(resources.getString(R.string.message_content_refused))
                            }
                        }
                        resetStates()
                        // ⚠️ 三个测试都必须显式传 `reasoningLevel = AUTO`，别删（上游 #2141）。
                        // `TextGenerationParams.reasoningLevel` 的默认值是 **OFF**（Provider.kt），而 OFF 会被
                        // provider 翻成「显式关闭思考」——GLM-5.3 这类**始终思考**的模型直接拒绝（错误码 1210），
                        // 于是连接测试报错、用户以为自己的配置有问题。测试的语义是「与聊天默认行为一致」，
                        // 所以取 AUTO（与 `backgroundTextGenerationParams` 的默认值同款）。
                        scope.launch {
                            launch {
                                runCatching {
                                    nonStreamingState = UiState.Loading
                                    val result = provider.generateText(
                                        providerSetting = providerSetting,
                                        messages = listOf(UIMessage.system("You are a helpful assistant"), UIMessage.user("hello")),
                                        params = TextGenerationParams(
                                            model = testModel,
                                            customHeaders = testModel.customHeaders,
                                            customBody = testModel.customBodies,
                                            reasoningLevel = ReasoningLevel.AUTO
                                        )
                                    )
                                    checkResponse(result.finishReason)
                                    val text = result.message.parts
                                        ?.filterIsInstance<UIMessagePart.Text>()
                                        ?.joinToString("") { it.text } ?: ""
                                    nonStreamingState = UiState.Success(text)
                                }.onFailure { nonStreamingState = UiState.Error(it) }
                            }
                            launch {
                                runCatching {
                                    streamingState = UiState.Loading
                                    val flow = provider.streamText(
                                        providerSetting = providerSetting,
                                        messages = listOf(UIMessage.system("You are a helpful assistant"), UIMessage.user("hello")),
                                        params = TextGenerationParams(
                                            model = testModel,
                                            customHeaders = testModel.customHeaders,
                                            customBody = testModel.customBodies,
                                            reasoningLevel = ReasoningLevel.AUTO
                                        )
                                    )
                                    flow.collect { chunk ->
                                        if (chunk is StreamChunk.Finish) {
                                            checkResponse(chunk.finishReason, streaming = true)
                                        }
                                        if (chunk is StreamChunk.TextDelta) streamingText += chunk.text
                                    }
                                    streamingState = UiState.Success("")
                                }.onFailure { streamingState = UiState.Error(it) }
                            }
                            launch {
                                runCatching {
                                    toolsState = UiState.Loading
                                    val testTool = Tool(
                                        name = "get_current_time",
                                        description = "Get the current date and time.",
                                        execute = { emptyList() }
                                    )
                                    val generation = provider.generateText(
                                        providerSetting = providerSetting,
                                        messages = listOf(UIMessage.system("You are a helpful assistant"), UIMessage.user("Use the get_current_time tool.")),
                                        params = TextGenerationParams(
                                            model = testModel,
                                            tools = listOf(testTool),
                                            customHeaders = testModel.customHeaders,
                                            customBody = testModel.customBodies,
                                            reasoningLevel = ReasoningLevel.AUTO
                                        )
                                    )
                                    checkResponse(generation.finishReason)
                                    val message = generation.message
                                    val toolCall = message.parts
                                        ?.filterIsInstance<UIMessagePart.Tool>()
                                        ?.firstOrNull()
                                    val result = if (toolCall != null) {
                                        resources.getString(
                                            R.string.setting_provider_page_test_tool_called,
                                            toolCall.toolName,
                                            toolCall.input
                                        )
                                    } else {
                                        val text = message.parts
                                            .filterIsInstance<UIMessagePart.Text>()
                                            ?.joinToString("") { it.text } ?: ""
                                        resources.getString(
                                            R.string.setting_provider_page_test_tool_not_called,
                                            text
                                        )
                                    }
                                    toolsState = UiState.Success(result)
                                }.onFailure { toolsState = UiState.Error(it) }
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.setting_provider_page_test))
                }
            }
        )
    }
}

@Composable
private fun TestResultItem(
    label: String,
    state: UiState<String>,
    resultText: String
) {
    var showErrorSheet by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.width(120.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        when (state) {
            is UiState.Idle -> Text(
                text = "—",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            is UiState.Loading -> LinearWavyProgressIndicator(modifier = Modifier.weight(1f))
            is UiState.Success -> Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "✓",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.extendColors.green6
                )
                if (resultText.isNotBlank()) {
                    Text(
                        text = resultText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            is UiState.Error -> Text(
                text = state.error.message ?: "Error",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.extendColors.red6,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable { showErrorSheet = true }
            )
        }
    }

    if (showErrorSheet && state is UiState.Error) {
        val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        val stackTrace = remember(state.error) {
            state.error.stackTraceToString()
        }
        ModalBottomSheet(
            onDismissRequest = { showErrorSheet = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.8f)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = state.error.message ?: "Error",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.extendColors.red6
                )
                Text(
                    text = stackTrace,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
