package app.androidrik.rikkahub.ui.components.message.tools

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.ai.tools.local.PHONE_USE_TOOL_NAME
import app.androidrik.rikkahub.phoneuse.PhoneUseIntentPolicy
import app.androidrik.rikkahub.utils.getStringContent
import kotlinx.serialization.json.JsonObject
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Camera01
import me.rerere.hugeicons.stroke.GridView
import me.rerere.hugeicons.stroke.Hourglass
import me.rerere.hugeicons.stroke.Keyboard
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.hugeicons.stroke.ScrollVertical
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.hugeicons.stroke.SwipeRight01
import me.rerere.hugeicons.stroke.Tap01
import me.rerere.hugeicons.stroke.Touch01
import me.rerere.hugeicons.stroke.View

/**
 * Phone Use：一轮里会连续调用很多次，标题和图标按 action 区分，并带上该动作的关键参数。
 * 输出是给模型看的界面元素文本（不是 JSON），详情沿用默认渲染。
 */
object PhoneUseToolUI : ToolUIRenderer {
    private const val TEXT_MAX_CHARS = 40

    override val toolName: String = PHONE_USE_TOOL_NAME

    override fun icon(context: ToolUIContext): ImageVector =
        when (context.arguments.getStringContent("action")) {
            "observe" -> HugeIcons.View
            "screenshot" -> HugeIcons.Camera01
            "tap" -> HugeIcons.Tap01
            "long_press" -> HugeIcons.Touch01
            "swipe" -> HugeIcons.SwipeRight01
            "scroll" -> HugeIcons.ScrollVertical
            "type" -> HugeIcons.Keyboard
            "open_app", "open_url", "intent" -> HugeIcons.Rocket01
            "list_apps" -> HugeIcons.GridView
            "wait" -> HugeIcons.Hourglass
            else -> HugeIcons.SmartPhone01
        }

    @Composable
    override fun title(context: ToolUIContext): String {
        val args = context.arguments
        // 参数还在流式输出，或模型给了未知动作/参数时用通用标题
        val generic = stringResource(R.string.chat_message_tool_call_generic, toolName)
        return when (args.getStringContent("action")) {
            "observe" -> stringResource(R.string.chat_message_tool_phone_use_observe)
            "screenshot" -> stringResource(R.string.chat_message_tool_phone_use_screenshot)
            "tap" -> target(context)
                ?.let { stringResource(R.string.chat_message_tool_phone_use_tap_target, it) }
                ?: stringResource(R.string.chat_message_tool_phone_use_tap)

            "long_press" -> target(context)
                ?.let { stringResource(R.string.chat_message_tool_phone_use_long_press_target, it) }
                ?: stringResource(R.string.chat_message_tool_phone_use_long_press)

            "swipe" -> {
                val from = point(context, "x", "y")
                val to = point(context, "to_x", "to_y")
                if (from != null && to != null) {
                    stringResource(R.string.chat_message_tool_phone_use_swipe_path, from, to)
                } else {
                    stringResource(R.string.chat_message_tool_phone_use_swipe)
                }
            }

            // 不传 direction 时工具按 down 执行
            "scroll" -> when (args.getStringContent("direction") ?: "down") {
                "up" -> stringResource(R.string.chat_message_tool_phone_use_scroll_up)
                "down" -> stringResource(R.string.chat_message_tool_phone_use_scroll_down)
                "left" -> stringResource(R.string.chat_message_tool_phone_use_scroll_left)
                "right" -> stringResource(R.string.chat_message_tool_phone_use_scroll_right)
                else -> generic
            }

            "type" -> args.getStringContent("text")
                ?.let { if (it.length > TEXT_MAX_CHARS) it.take(TEXT_MAX_CHARS) + "…" else it }
                ?.let { stringResource(R.string.chat_message_tool_phone_use_type_text, it) }
                ?: stringResource(R.string.chat_message_tool_phone_use_type)

            "press" -> when (args.getStringContent("key")?.lowercase()) {
                "back" -> stringResource(R.string.chat_message_tool_phone_use_press_back)
                "home" -> stringResource(R.string.chat_message_tool_phone_use_press_home)
                "recents" -> stringResource(R.string.chat_message_tool_phone_use_press_recents)
                "notifications" -> stringResource(R.string.chat_message_tool_phone_use_press_notifications)
                "enter" -> stringResource(R.string.chat_message_tool_phone_use_press_enter)
                else -> generic
            }

            "open_app" -> args.getStringContent("app")
                ?.let { stringResource(R.string.chat_message_tool_phone_use_open_app_name, it) }
                ?: stringResource(R.string.chat_message_tool_phone_use_open_app)

            "open_url" -> args.getStringContent("app")?.let { "Open link in $it" } ?: "Open link"

            "intent" -> args.getStringContent("intent_action")
                ?.let { PhoneUseIntentPolicy.shortActionName(it) }
                ?.let { stringResource(R.string.chat_message_tool_phone_use_intent_action, it) }
                ?: stringResource(R.string.chat_message_tool_phone_use_intent)

            "list_apps" -> stringResource(R.string.chat_message_tool_phone_use_list_apps)
            // 不传 seconds 时工具等 2 秒
            "wait" -> stringResource(
                R.string.chat_message_tool_phone_use_wait,
                args.getStringContent("seconds")?.trimNumber() ?: "2",
            )

            else -> generic
        }
    }

    override fun hasSummary(context: ToolUIContext): Boolean =
        intentSummaryText(context) != null

    @Composable
    override fun Summary(context: ToolUIContext) {
        val summary = intentSummaryText(context) ?: return
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }

    /** 审批可见性守恒：标题把 intent 简化为短动作名后，目标包名、URI 与 extras 必须在摘要中可见 */
    internal fun intentSummaryText(context: ToolUIContext): String? {
        val args = context.arguments
        if (args.getStringContent("action") != "intent") return null
        val parts = buildList {
            args.getStringContent("intent_package")?.takeIf { it.isNotBlank() }?.let { add("package=$it") }
            args.getStringContent("intent_data")?.takeIf { it.isNotBlank() }?.let { add("data=$it") }
            args.getStringContent("intent_type")?.takeIf { it.isNotBlank() }?.let { add("type=$it") }
            val extras = (args as? JsonObject)?.get("extras") as? JsonObject
            if (extras != null && extras.isNotEmpty()) {
                val formatted = extras.entries.joinToString(", ") { (k, v) ->
                    "${k.substringAfterLast('.')}=$v"
                }
                add("extras={$formatted}")
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    /** 点击目标：优先元素编号，否则网格坐标 */
    private fun target(context: ToolUIContext): String? =
        context.arguments.getStringContent("element")?.let { "#${it.trimNumber()}" }
            ?: point(context, "x", "y")

    private fun point(context: ToolUIContext, xKey: String, yKey: String): String? {
        val x = context.arguments.getStringContent(xKey) ?: return null
        val y = context.arguments.getStringContent(yKey) ?: return null
        return "(${x.trimNumber()}, ${y.trimNumber()})"
    }

    // 模型常把整数写成 500.0
    private fun String.trimNumber(): String = removeSuffix(".0")
}
