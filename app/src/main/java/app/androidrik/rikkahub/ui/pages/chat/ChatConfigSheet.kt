package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.ui.components.ai.ReasoningScale
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01

/**
 * 会话配置盒薄版（MineChat 二轮批次交互 #7，design-minechat-round2-adoption.md §九.7）。
 *
 * 三件起步：思考档位 / 本地工具开关 / 立即压缩；面板底部统一标注值来源层。
 * 写回语义 = **直达助手编辑**（与输入栏既有控件的 `onUpdateAssistant` 同一通道），
 * 会话级覆盖语义不进薄版。入口是输入栏低频组的常规图标控件——不照抄 MineChat 的
 * 长按扇弧手势（其 README 需写记忆口诀才查得到，可发现性差）。
 *
 * 工具开关只收**无系统权限门槛**的 8 件；屏幕时间/日历/手机操作需要权限引导流，
 * 留在助手设置页（薄版边界，见 supporting 说明）。
 *
 * IME 陷阱规范（AGENTS.md 规则 2）：sheet 内 Column+verticalScroll、子项常驻；
 * 本面板无文本框，且 CardGroup 是 Column 实现天然免疫 LazyList 视口裁剪。
 */
@Composable
fun ChatConfigSheet(
    assistant: Assistant,
    reasoningSupported: Boolean,
    onUpdateAssistant: (Assistant) -> Unit,
    onCompress: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppModalBottomSheet(onDismissRequest = onDismiss) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.chat_config_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            // 思考档位：薄版收编档位选择（ReasoningScale 与完整思考面板同一控件），
            // 预设绑定仍走输入栏 ReasoningButton 的完整面板；选档位即解除预设绑定
            // （与既有 onUpdateReasoningLevel 语义一致）。
            CardGroup {
                item(
                    headlineContent = { Text(stringResource(R.string.setting_provider_page_reasoning)) },
                    supportingContent = {
                        if (reasoningSupported) {
                            ReasoningScale(
                                selectedLevel = assistant.reasoningLevel,
                                onSelect = { level ->
                                    onUpdateAssistant(
                                        assistant.copy(reasoningLevel = level, reasoningPresetId = null)
                                    )
                                },
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.chat_config_sheet_reasoning_unsupported),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
            }

            // 工具开关
            Text(
                text = stringResource(R.string.chat_config_sheet_tools),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            CardGroup {
                thinConfigurableTools.forEach { option ->
                    item(
                        headlineContent = { Text(localToolLabel(option)) },
                        trailingContent = {
                            Switch(
                                checked = assistant.localTools.contains(option),
                                onCheckedChange = { enabled ->
                                    val newTools = if (enabled) {
                                        assistant.localTools + option
                                    } else {
                                        assistant.localTools - option
                                    }
                                    onUpdateAssistant(assistant.copy(localTools = newTools))
                                },
                            )
                        },
                    )
                }
            }

            // 立即压缩：打开既有的压缩参数对话框（与 + 菜单/容量面板同一入口收敛）
            CardGroup {
                item(
                    onClick = onCompress,
                    headlineContent = { Text(stringResource(R.string.chat_config_sheet_compress)) },
                    supportingContent = { Text(stringResource(R.string.chat_config_sheet_compress_desc)) },
                    trailingContent = {
                        Icon(imageVector = HugeIcons.ArrowRight01, contentDescription = null)
                    },
                )
            }

            Text(
                text = stringResource(R.string.chat_config_sheet_scope_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

/** 薄版收编的工具子集：无系统权限门槛、开关即生效的 8 件。 */
private val thinConfigurableTools = listOf(
    LocalToolOption.JavascriptEngine,
    LocalToolOption.TimeInfo,
    LocalToolOption.Clipboard,
    LocalToolOption.Tts,
    LocalToolOption.AskUser,
    LocalToolOption.ChartDisplay,
    LocalToolOption.TodoPlan,
    LocalToolOption.Goal,
)

/** 与助手设置页同一套标题文案（不重复造词）。sealed 全枚举，缺分支编译不过。 */
@Composable
private fun localToolLabel(option: LocalToolOption): String = when (option) {
    LocalToolOption.JavascriptEngine -> stringResource(R.string.assistant_page_local_tools_javascript_engine_title)
    LocalToolOption.TimeInfo -> stringResource(R.string.assistant_page_local_tools_time_info_title)
    LocalToolOption.Clipboard -> stringResource(R.string.assistant_page_local_tools_clipboard_title)
    LocalToolOption.Tts -> stringResource(R.string.assistant_page_local_tools_tts_title)
    LocalToolOption.AskUser -> stringResource(R.string.assistant_page_local_tools_ask_user_title)
    LocalToolOption.ScreenTime -> stringResource(R.string.assistant_page_local_tools_screen_time_title)
    LocalToolOption.Calendar -> stringResource(R.string.assistant_page_local_tools_calendar_title)
    LocalToolOption.ChartDisplay -> stringResource(R.string.assistant_page_local_tools_chart_display_title)
    LocalToolOption.TodoPlan -> stringResource(R.string.assistant_page_local_tools_todo_plan_title)
    LocalToolOption.Goal -> stringResource(R.string.assistant_page_local_tools_goal_title)
    LocalToolOption.PhoneUse -> stringResource(R.string.assistant_page_local_tools_phone_use_title)
}
