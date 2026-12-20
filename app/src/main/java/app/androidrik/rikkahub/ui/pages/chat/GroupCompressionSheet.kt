package app.androidrik.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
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
    val nothingToCompressMsg = stringResource(R.string.group_compress_nothing_to_compress)
    val previewFailedMsg = stringResource(R.string.group_compress_preview_failed)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.group_compress_title), style = MaterialTheme.typography.titleLarge)
            Text(description)
            Text(stringResource(R.string.group_compress_desc))
            OutlinedTextField(target, { target = it; preview = null }, label = { Text(stringResource(R.string.group_compress_target_tokens)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(retain, { retain = it; preview = null }, label = { Text(stringResource(R.string.group_compress_retain_percent)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(keep, { keep = it; preview = null }, label = { Text(stringResource(R.string.group_compress_keep_recent)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(prompt, { prompt = it }, label = { Text(stringResource(R.string.group_compress_extra_prompt)) }, modifier = Modifier.fillMaxWidth())
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = {
                loading = true; problem = null
                scope.launch {
                    try {
                        preview = onPreview(retain.toInt() / 100.0, keep.toInt())
                        if (preview == null) problem = nothingToCompressMsg
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (error: Exception) { problem = error.message ?: previewFailedMsg }
                    finally { loading = false }
                }
            }, enabled = valid && !loading, modifier = Modifier.testTag("group_compress_preview")) {
                Text(stringResource(if (loading) R.string.group_compress_previewing else R.string.group_compress_preview_button))
            }
            preview?.let {
                Text(stringResource(R.string.group_compress_preview_summary, it.toCompressCount, it.estimatedTokens, it.keptCount))
                Text(it.firstSnippet, maxLines = 3)
                Text(it.lastSnippet, maxLines = 3)
                Text(stringResource(R.string.group_compress_preview_note))
            }
            Button(onClick = {
                onConfirm(prompt, target.toInt(), retain.toInt() / 100.0, keep.toInt())
                onDismiss()
            }, enabled = valid && preview != null && !loading, modifier = Modifier.testTag("group_compress_confirm")) {
                Text(stringResource(R.string.group_compress_start))
            }
        }
    }
}
