package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.data.ai.compression.CompressionPreview
import kotlinx.coroutines.launch

/** Local form state in a permanent scroll host; persistence only starts after explicit confirmation. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupCompressionSheet(
    description: String,
    initialTarget: Int,
    initialRetain: Int,
    onPreview: suspend (Double, Int) -> CompressionPreview?,
    onConfirm: (String, Int, Double, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var target by remember { mutableStateOf(initialTarget.toString()) }
    var retain by remember { mutableStateOf(initialRetain.toString()) }
    var keep by remember { mutableStateOf("0") }
    var prompt by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<CompressionPreview?>(null) }
    var loading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val valid = (target.toIntOrNull() ?: 0) in 256..16000 && (retain.toIntOrNull() ?: 0) in 5..90 && (keep.toIntOrNull() ?: -1) in 0..999
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("压缩群公开历史", style = MaterialTheme.typography.titleLarge)
            Text(description)
            Text("只压缩公开正文并保留发言者身份，原消息和分支保留。检查点可撤回；生成或有待发消息时不可操作。")
            OutlinedTextField(target, { target = it; preview = null }, label = { Text("摘要目标 token（256–16000）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(retain, { retain = it; preview = null }, label = { Text("保留窗口比例（5–90%）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(keep, { keep = it; preview = null }, label = { Text("至少保留最近消息数（0–999）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(prompt, { prompt = it }, label = { Text("附加摘要要求（可选）") }, modifier = Modifier.fillMaxWidth())
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = {
                loading = true; problem = null
                scope.launch {
                    try {
                        preview = onPreview(retain.toInt() / 100.0, keep.toInt())
                        if (preview == null) problem = "没有可压缩内容，请调整保留量"
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (error: Exception) { problem = error.message ?: "无法预览压缩范围" }
                    finally { loading = false }
                }
            }, enabled = valid && !loading, modifier = Modifier.testTag("group_compress_preview")) {
                Text(if (loading) "正在预览…" else "预览范围")
            }
            preview?.let {
                Text("本次压缩 ${it.toCompressCount} 条（约 ${it.estimatedTokens} token），保留 ${it.keptCount} 条")
                Text(it.firstSnippet, maxLines = 3)
                Text(it.lastSnippet, maxLines = 3)
                Text("范围以执行时为准；完成后显示实际估算节省量。")
            }
            Button(onClick = {
                onConfirm(prompt, target.toInt(), retain.toInt() / 100.0, keep.toInt())
                onDismiss()
            }, enabled = valid && preview != null && !loading, modifier = Modifier.testTag("group_compress_confirm")) {
                Text("开始压缩")
            }
        }
    }
}
