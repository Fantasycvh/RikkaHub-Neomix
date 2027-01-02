package app.androidrik.rikkahub.ui.components.message

import androidx.compose.ui.res.stringResource
import app.androidrik.rikkahub.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDateTime
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.rikkahub.utils.estimateTokens
import app.androidrik.ai.ui.UIMessage
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Clock02
import me.rerere.hugeicons.stroke.Cpu
import me.rerere.hugeicons.stroke.Download04
import me.rerere.hugeicons.stroke.Refresh
import me.rerere.hugeicons.stroke.Upload02
import me.rerere.hugeicons.stroke.Zap
import me.rerere.hugeicons.stroke.GlobalSearch
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.utils.formatNumber
import app.androidrik.rikkahub.data.ai.DeepSeekToolPricing
import app.androidrik.rikkahub.utils.toFixed
import java.time.Duration
import kotlin.math.roundToInt

/**
 * 显示消息的技术统计信息（如 token 使用量）
 */
@Composable
fun ChatMessageNerdLine(
    message: UIMessage,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
    loading: Boolean = false,
    loadingIndicator: (@Composable () -> Unit)? = null,
) {
    val settings = LocalSettings.current.displaySetting

    ProvideTextStyle(MaterialTheme.typography.labelSmall.copy(color = color)) {
        CompositionLocalProvider(LocalContentColor provides color) {
            val live = settings.showTokenUsage && loading && message.finishedAt == null
            // Share the space of one action row. A late first speed sample must not add a line
            // that disappears independently of the loader when the reply ends.
            if (loadingIndicator != null) {
                Row(
                    modifier = Modifier.heightIn(min = MessageActionHeight),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    loadingIndicator()
                    if (live) LiveTpsItem(message, color)
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = modifier.padding(horizontal = 4.dp),
            ) {
                val usage = message.usage
                if (settings.showTokenUsage && usage != null) {
                    // 输入/缓存命中看「最近一次请求」（#2307）：usage 是整轮口径，多步工具轮里
                    // prompt 虽由 accumulateRound 取最新一步，但某步缺 usage 时会沿用旧值；
                    // 旧消息没有 lastUsage，回退到 usage。
                    val lastUsage = message.lastUsage ?: usage
                    // Input tokens
                    StatsItem(
                        icon = {
                            Icon(
                                imageVector = HugeIcons.Upload02,
                                contentDescription = "Input",
                                tint = color,
                                modifier = Modifier.size(12.dp)
                            )
                        },
                        content = {
                            Text(text = "${lastUsage.promptTokens.formatNumber()} tokens")
                            // Cached tokens：追加命中率（cached 是 prompt 的子集，各 provider 语义已统一）
                            if (lastUsage.cachedTokens > 0) {
                                val rate = (lastUsage.cachedTokens.toDouble() / lastUsage.promptTokens * 100)
                                    .roundToInt()
                                Text(
                                    text = "(${lastUsage.cachedTokens.formatNumber()} cached, $rate%)"
                                )
                            }
                        }
                    )
                    // Output tokens
                    StatsItem(
                        icon = {
                            Icon(
                                imageVector = HugeIcons.Download04,
                                contentDescription = "Output",
                                modifier = Modifier.size(12.dp)
                            )
                        },
                        content = {
                            val output = usage.completionTokens.formatNumber()
                            val safety = usage.safetyTokens
                            Text(if (safety != null && safety > 0) {
                                stringResource(R.string.message_output_with_safety_tokens, output, safety.formatNumber())
                            } else "$output tokens")
                        }
                    )
                    // DeepSeek 内置工具计费次数（配料 P2-2）：>0 才显示，附刊例价估算。
                    // 与 tokens 同风格硬编码英文；估算用当前刊例价（次数已落 usage_record）。
                    val toolBilling = usage.toolSearch + usage.toolFetch + usage.toolImageSearch
                    if (toolBilling > 0) {
                        val toolParts = buildList {
                            if (usage.toolSearch > 0) add("${usage.toolSearch} search")
                            if (usage.toolFetch > 0) add("${usage.toolFetch} fetch")
                            if (usage.toolImageSearch > 0) add("${usage.toolImageSearch} img")
                        }
                        val toolCost = usage.toolSearch * DeepSeekToolPricing.SEARCH_PER_CALL +
                            usage.toolFetch * DeepSeekToolPricing.FETCH_PER_CALL +
                            usage.toolImageSearch * DeepSeekToolPricing.SEARCH_PER_CALL
                        StatsItem(
                            icon = {
                                Icon(
                                    imageVector = HugeIcons.GlobalSearch,
                                    contentDescription = "Built-in tools",
                                    tint = color,
                                    modifier = Modifier.size(12.dp)
                                )
                            },
                            content = {
                                Text(text = "${toolParts.joinToString(" · ")} (≈¥${"%.3f".format(toolCost)})")
                            }
                        )
                    }
                    // TPS
                    if (message.finishedAt != null) {
                        val duration = Duration.between(
                            message.createdAt.toJavaLocalDateTime(),
                            message.finishedAt!!.toJavaLocalDateTime()
                        )
                        val tps = usage.completionTokens.toFloat() / duration.toMillis() * 1000
                        val seconds = (duration.toMillis() / 1000f).toFixed(1)
                        StatsItem(
                            icon = {
                                Icon(
                                    imageVector = HugeIcons.Zap,
                                    contentDescription = "Speed",
                                    modifier = Modifier.size(12.dp)
                                )
                            },
                            content = {
                                Text(text = "${tps.toFixed(1)} tok/s")
                            }
                        )

                        StatsItem(
                            icon = {
                                Icon(
                                    imageVector = HugeIcons.Clock02,
                                    contentDescription = "Duration",
                                    modifier = Modifier.size(12.dp)
                                )
                            },
                            content = {
                                Text(text = "${seconds}s")
                            }
                        )
                    }
                }
                // 工具循环步数（上游 660b5d65f 最小面）：>1 步才显示；无本地化单位，
                // 与 tokens/tok/s 同风格硬编码
                if (message.stepCount > 1) {
                    StatsItem(
                        icon = {
                            Icon(
                                imageVector = HugeIcons.Refresh,
                                contentDescription = "Steps",
                                tint = color,
                                modifier = Modifier.size(12.dp)
                            )
                        },
                        content = {
                            Text(text = "${message.stepCount} steps")
                        }
                    )
                }
                // 生成中实时 tok/s：每 500ms 用「已生成 token / 已用时长」滚动刷新。
                // 闸门用 loading（正在生成的那条）而不是 finishedAt==null——取消后的消息
                // 可能没有 finishedAt，纯靠它会在 UI 上空转计时。
                if (live && loadingIndicator == null) {
                    LiveTpsItem(message = message, color = color)
                }
                // 生成来源「路由 · 模型」（#1805）：来自消息落盘的双快照（存名不存 id，
                // 删模型/重建不悬空）；旧消息无快照时不显示。供多中转核对与成本/质量归因。
                if (settings.showGenerationSource) {
                    val source = listOfNotNull(
                        message.providerNameSnapshot?.takeIf { it.isNotBlank() },
                        message.modelNameSnapshot?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (source.isNotEmpty()) {
                        StatsItem(
                            icon = {
                                Icon(
                                    imageVector = HugeIcons.Cpu,
                                    contentDescription = "Source",
                                    modifier = Modifier.size(12.dp)
                                )
                            },
                            content = {
                                Text(text = source)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun StatsItem(
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        icon()
        content()
    }
}

/**
 * 生成中的实时 tok/s（每 500ms 滚动）。
 *
 * 生成中始终估算当前文本：usage 可能还停留在上一个工具步骤，直接使用会使分子
 * 固定、分母不断增长，即使新步骤仍在输出，显示速率也会持续下降。结束后由上方
 * 的静态统计使用服务端确认用量。分词在后台采样，避免每次流式重组都在主线程计算。
 * 前 1 秒不显示：分母太小，数值噪声会让读数跳得毫无意义。
 */
@Composable
private fun LiveTpsItem(message: UIMessage, color: Color) {
    val latestMessage by rememberUpdatedState(message)
    val sampledTps by produceState<Float?>(initialValue = null, message.id) {
        while (isActive) {
            val snapshot = latestMessage
            val end = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
            val millis = Duration.between(
                snapshot.createdAt.toJavaLocalDateTime(), end.toJavaLocalDateTime()
            ).toMillis()
            value = if (millis >= 1_000) {
                withContext(Dispatchers.Default) {
                    val tokens = snapshot.parts.sumOf { part ->
                        when (part) {
                            is UIMessagePart.Notice -> estimateTokens(part.text)
                            is UIMessagePart.Text -> estimateTokens(part.text)
                            is UIMessagePart.Reasoning -> estimateTokens(part.reasoning)
                            else -> 0
                        }
                    }
                    tokens.toFloat() / millis * 1000
                }
            } else {
                null
            }
            delay(500)
        }
    }
    val tps = sampledTps ?: return
    StatsItem(
        icon = {
            Icon(
                imageVector = HugeIcons.Zap,
                contentDescription = "Speed (live)",
                tint = color,
                modifier = Modifier.size(12.dp)
            )
        },
        content = {
            Text(text = "≈${tps.toFixed(1)} tok/s")
        }
    )
}
