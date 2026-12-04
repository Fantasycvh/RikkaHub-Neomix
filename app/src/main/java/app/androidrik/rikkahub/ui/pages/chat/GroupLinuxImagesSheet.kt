package app.androidrik.rikkahub.ui.pages.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.javascriptengine.JavaScriptSandbox
import app.androidrik.rikkahub.data.files.LinuxImageState
import app.androidrik.rikkahub.data.files.LinuxImageStatus
import app.androidrik.rikkahub.data.model.Conversation
import app.androidrik.rikkahub.data.model.groupChat
import kotlinx.coroutines.*
import java.io.InputStream

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun GroupLinuxImagesSheet(conversation: Conversation, onDismiss: () -> Unit,
    onList: suspend () -> List<LinuxImageState>, onInstall: suspend (InputStream) -> String,
    onRemove: suspend (String) -> Unit, onSelect: suspend (String?) -> Unit,
    onInfo: suspend (String) -> String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var states by remember { mutableStateOf(emptyList<LinuxImageState>()) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var supported by remember { mutableStateOf<Boolean?>(null) }
    var deleting by remember { mutableStateOf<LinuxImageState?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    val selected = conversation.groupChat?.linuxImageId
    fun run(action: suspend () -> Unit) {
        busy = true; notice = null
        scope.launch {
            try { action(); states = onList() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { notice = error.message ?: "镜像操作失败" }
            finally { busy = false }
        }
    }
    LaunchedEffect(conversation.id) {
        supported = withContext(Dispatchers.IO) { runCatching { JavaScriptSandbox.isSupported() }.getOrDefault(false) }
        try { states = onList() } catch (error: Exception) { if (error is CancellationException) throw error; notice = error.message }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            val installed = withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openInputStream(uri)).use { onInstall(it) } }
            if (selected == null && supported == true) onSelect(installed)
            notice = "镜像已校验安装；请返回工作区为群和成员授权 Linux"
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).testTag("group_linux_images_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (info != null) {
                TextButton(onClick = { info = null }) { Text("返回镜像管理") }
                Text("来源与许可证", style = MaterialTheme.typography.titleLarge)
                androidx.compose.foundation.text.selection.SelectionContainer { Text(requireNotNull(info), style = MaterialTheme.typography.bodySmall) }
            } else {
            Text("Linux / Python 镜像", style = MaterialTheme.typography.titleLarge)
            Text("镜像安装在本机，不随会话备份。只有应用受信清单中的版本可导入，安装不会自动授予模型执行权限。")
            Text("每次运行使用新的临时客体，不挂载 Android 或私聊目录；本批不提供联网、持久磁盘或后台任务。首次启动可能需约一分钟，启动上限两分钟；群讨论预算仍可提前停止。")
            if (supported == false) Text("当前 WebView 不支持独立运行器；可更新系统 WebView 后再检查。系统 Shell 仍可单独使用。", color = MaterialTheme.colorScheme.error)
            Button(enabled = !busy, onClick = { importer.launch(arrayOf("application/zip", "application/octet-stream")) },
                modifier = Modifier.testTag("group_linux_import")) { Text(if (busy) "正在校验…" else "导入镜像包 (.rklinux.zip)") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            notice?.let { Text(it, modifier = Modifier.testTag("group_linux_notice")) }
            states.forEach { state ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(state.entry.manifest.displayName, style = MaterialTheme.typography.titleMedium)
                        Text("32 位 x86 · ${state.entry.manifest.memoryMiB} MiB 客体内存 · ${when (state.status) {
                            LinuxImageStatus.MISSING -> "未安装"; LinuxImageStatus.READY -> "已校验安装"; LinuxImageStatus.CORRUPT -> "文件已损坏，请重新导入"
                        }}", modifier = Modifier.testTag("group_linux_status_${state.entry.fingerprint}"))
                        Text("内核 ${state.entry.manifest.kernel} · 临时群执行环境", style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy && state.status == LinuxImageStatus.READY && supported == true,
                                modifier = Modifier.testTag("group_linux_select_${state.entry.fingerprint}"),
                                onClick = { run { onSelect(state.entry.fingerprint); notice = "已为本群选择此版本" } }) {
                                Text(if (selected == state.entry.fingerprint) "本群已选择" else "用于本群")
                            }
                            if (state.status != LinuxImageStatus.MISSING) TextButton(enabled = !busy && state.activeUses == 0,
                                modifier = Modifier.testTag("group_linux_remove_${state.entry.fingerprint}"), onClick = { deleting = state }) { Text("移除镜像") }
                            if (state.status == LinuxImageStatus.READY) TextButton(enabled = !busy, onClick = { run { info = onInfo(state.entry.fingerprint) } }) { Text("来源与许可证") }
                        }
                    }
                }
            }
            if (selected != null) TextButton(enabled = !busy, onClick = { run { onSelect(null); notice = "本群已停用 Linux 入口，系统 Shell 授权不变" } }) { Text("本群停用 Linux") }
            Spacer(Modifier.height(16.dp))
            }
        }
    }
    deleting?.let { state -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("移除本机镜像？") },
        text = { Text("不会删除群文件。其他引用此版本的群需要重新安装才能执行；正在运行的镜像不能移除。") },
        confirmButton = { TextButton(onClick = {
            deleting = null
            run { onRemove(state.entry.fingerprint); if (selected == state.entry.fingerprint) onSelect(null); notice = "镜像已移除" }
        }) { Text("移除") } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
}
