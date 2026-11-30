package app.androidrik.rikkahub.ui.components.message.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.data.ai.tools.readTextInRootfs
import app.androidrik.rikkahub.ui.theme.AppSkinPanelBox
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.utils.DiffRowType
import app.androidrik.rikkahub.utils.LineDiffResult
import app.androidrik.rikkahub.utils.computeLineDiff
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.koin.compose.koinInject

/**
 * 工具审批卡片的动作预览（MineChat 二轮交互 #8，design-minechat-round2-adoption.md §九.8）。
 *
 * 两形态收进统一审批面：
 * ① 覆盖写入类（workspace_write_file / workspace_edit_file）→ **行级 diff**；
 * ② shell 类（workspace_shell / workspace_run_background）→ **命令预览**（等宽文本，非 diff）。
 *
 * 只在待审批（Pending）时渲染——批准/拒绝之后用户关心的是结果而不是预告。
 * 截断兜底：预览行数/字符数有上限，超限显示「完整内容见工具请求参数」。
 */
internal val approvalPreviewToolNames = setOf(
    "workspace_write_file",
    "workspace_edit_file",
    "workspace_shell",
    "workspace_run_background",
)

internal fun hasToolApprovalPreview(toolName: String): Boolean = toolName in approvalPreviewToolNames

/** 预览上限：diff 行数（超出行数靠 computeLineDiff 的 maxRows 截断） */
private const val MAX_DIFF_ROWS = 120

/** 命令预览字符上限 */
private const val MAX_COMMAND_CHARS = 800

@Composable
internal fun ToolApprovalPreview(context: ToolUIContext) {
    when (context.tool.toolName) {
        "workspace_shell", "workspace_run_background" -> ShellCommandPreview(context.arguments)
        "workspace_edit_file" -> EditFileDiffPreview(context.arguments)
        "workspace_write_file" -> WriteFileDiffPreview(context.arguments, context.workspaceId)
        else -> Unit
    }
}

@Composable
private fun ShellCommandPreview(arguments: JsonElement) {
    val command = (arguments as? JsonObject)?.get("command")?.jsonPrimitive?.contentOrNull ?: return
    val truncated = command.length > MAX_COMMAND_CHARS
    PreviewPanel {
        Text(
            text = if (truncated) command.take(MAX_COMMAND_CHARS) else command,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (truncated) TruncatedNote()
}

@Composable
private fun EditFileDiffPreview(arguments: JsonElement) {
    val params = arguments as? JsonObject ?: return
    val path = params.textContent("path") ?: return
    val oldText = params.textContent("old_text") ?: return
    val newText = params.textContent("new_text") ?: ""
    val diff = remember(oldText, newText) { computeLineDiff(oldText, newText, maxRows = MAX_DIFF_ROWS) }
    DiffView(path = path, diff = diff)
}

/**
 * write_file 的旧值不在参数里，从工作区读当前文件内容（读不到 = 新建文件或不可读，
 * 两种情况都退化为「仅显示将写入的内容」）。
 */
@Composable
private fun WriteFileDiffPreview(arguments: JsonElement, workspaceId: String?) {
    val params = arguments as? JsonObject ?: return
    val path = params.textContent("path") ?: return
    val newText = params.textContent("text") ?: return
    val repository = koinInject<WorkspaceRepository>()

    var oldText by remember(path, workspaceId) { mutableStateOf<String?>(null) }
    var oldUnavailable by remember(path, workspaceId) { mutableStateOf(false) }
    LaunchedEffect(path, workspaceId) {
        if (workspaceId == null) {
            oldUnavailable = true
            return@LaunchedEffect
        }
        runCatching { repository.readTextInRootfs(workspaceId, path) }
            .onSuccess { oldText = it }
            .onFailure { oldUnavailable = true }
    }

    val diff = remember(oldText, newText, oldUnavailable) {
        when {
            oldText == null && !oldUnavailable -> null // 读取中，先不渲染
            else -> computeLineDiff(oldText.orEmpty(), newText, maxRows = MAX_DIFF_ROWS)
        }
    }
    if (diff == null) return
    if (oldUnavailable) {
        Text(
            text = stringResource(R.string.chat_message_tool_preview_original_unavailable),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    DiffView(path = path, diff = diff)
}

@Composable
private fun DiffView(path: String, diff: LineDiffResult) {
    Text(
        text = path,
        style = MaterialTheme.typography.labelSmall,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    PreviewPanel {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            diff.rows.forEach { row ->
                val (bg, fg) = rowColors(row.type)
                Text(
                    text = when (row.type) {
                        DiffRowType.REMOVED -> "- " + row.text
                        DiffRowType.ADDED -> "+ " + row.text
                        DiffRowType.EQUAL -> "  " + row.text
                        DiffRowType.SKIP -> "···"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = fg,
                    softWrap = false,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier
                        .background(bg)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
    }
    if (diff.truncated) TruncatedNote()
}

@Composable
private fun rowColors(type: DiffRowType): Pair<Color, Color> = when (type) {
    DiffRowType.REMOVED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f) to
        MaterialTheme.colorScheme.onErrorContainer
    DiffRowType.ADDED -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) to
        MaterialTheme.colorScheme.onPrimaryContainer
    else -> Color.Transparent to MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun PreviewPanel(content: @Composable () -> Unit) {
    AppSkinPanelBox(LocalAppSkin.current.skin.cards.tool, Modifier.fillMaxWidth()) {
        content()
    }
}

@Composable
private fun TruncatedNote() {
    Text(
        text = stringResource(R.string.chat_message_tool_preview_truncated),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** JsonObject 的 string 字段读取（JsonPrimitive.content，非字符串/null 返回 null）。 */
private fun JsonObject.textContent(name: String): String? =
    (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
