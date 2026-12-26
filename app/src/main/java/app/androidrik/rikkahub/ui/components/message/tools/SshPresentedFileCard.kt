package app.androidrik.rikkahub.ui.components.message.tools

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.export.sanitizeShareDisplayName
import app.androidrik.rikkahub.data.repository.SshFileDelivery
import app.androidrik.rikkahub.data.repository.WorkspaceRepository
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.utils.fileProviderUri
import app.androidrik.rikkahub.utils.fileSizeToString
import app.androidrik.rikkahub.utils.guessMimeTypeFromFileName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.File
import kotlin.uuid.Uuid

private enum class FileAction(val error: Int) {
    OPEN(R.string.tool_ui_ssh_file_open_failed),
    SHARE(R.string.media_creation_page_share_failed),
    EXPORT(R.string.workspace_export_failed),
}

@Composable
internal fun SshPresentedFileCard(file: SshFileDelivery, note: String?) {
    val context = LocalContext.current
    val repository: WorkspaceRepository = koinInject()
    val scope = rememberCoroutineScope()
    val name = remember(file) { sanitizeShareDisplayName(file.name) }
    val mime = remember(name) { guessMimeTypeFromFileName(name) }
    var transfer by remember { mutableStateOf<Job?>(null) }
    var downloaded by remember { mutableLongStateOf(0L) }
    var failed by remember { mutableStateOf<FileAction?>(null) }
    var downloadFailed by remember { mutableStateOf(false) }
    var pendingExport by rememberSaveable { mutableStateOf<File?>(null) }
    var saving by remember { mutableStateOf(false) }
    val launchExternal = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        val cached = pendingExport ?: return@rememberLauncherForActivityResult
        pendingExport = null
        saving = true
        scope.launch {
            try {
                if (uri != null) withContext(Dispatchers.IO) {
                    cached.inputStream().use { input ->
                        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { input.copyTo(it) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = FileAction.EXPORT
            } finally {
                saving = false
                cached.discardDelivery()
            }
        }
    }

    fun start(action: FileAction) {
        if (transfer != null || pendingExport != null || saving) return
        downloaded = 0
        failed = null
        downloadFailed = false
        transfer = scope.launch {
            // Unique per click so another card with the same filename cannot overwrite a shared URI.
            val cached = File(context.cacheDir, "workspace_share/${Uuid.random()}/$name")
            var handedOff = false
            var ready = false
            try {
                withContext(Dispatchers.IO) {
                    check(cached.parentFile!!.mkdirs())
                    cached.outputStream().buffered().use { output ->
                        var lastUpdate = 0L
                        repository.downloadSshFile(file, output) { bytes ->
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastUpdate >= 100 || bytes == file.sizeBytes) {
                                downloaded = bytes
                                lastUpdate = now
                            }
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                ready = true
                if (action == FileAction.EXPORT) {
                    pendingExport = cached
                    export.launch(name)
                } else {
                    val uri = context.fileProviderUri(cached, name)
                    val intent = if (action == FileAction.OPEN) {
                        Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                    } else {
                        Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                    }
                    intent.clipData = ClipData.newRawUri(name, uri)
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    launchExternal.launch(if (action == FileAction.OPEN) intent else Intent.createChooser(intent, null))
                }
                handedOff = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                downloadFailed = !ready
                failed = action
            } finally {
                // Returning from IO can itself be cancelled. Release the UI before cleanup suspends.
                transfer = null
                if (!handedOff) {
                    pendingExport = null
                    cached.discardDelivery()
                }
            }
        }
    }

    val busy = transfer != null || pendingExport != null || saving
    PresentedFileSurface(name, file.sizeBytes, note, enabled = !busy, onOpen = { start(FileAction.OPEN) }) {
        Text("SSH · ${file.path}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        if (transfer != null) {
            LinearProgressIndicator(
                progress = { downloaded.toFloat() / file.sizeBytes.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.workspace_detail_downloading, downloaded.fileSizeToString(),
                    " / " + file.sizeBytes.fileSizeToString()), style = MaterialTheme.typography.labelSmall)
                AppTextButton(onClick = { transfer?.cancel() }) { Text(stringResource(R.string.cancel)) }
            }
        } else if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            failed?.let { action ->
                Text(stringResource(if (downloadFailed) R.string.tool_ui_ssh_file_failed else action.error),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextButton(onClick = { start(FileAction.EXPORT) }) { Text(stringResource(R.string.tool_ui_present_file_export)) }
                AppTextButton(onClick = { start(FileAction.SHARE) }) { Text(stringResource(R.string.tool_ui_present_file_share)) }
                failed?.let { action ->
                    AppTextButton(onClick = { start(action) }) { Text(stringResource(R.string.tool_ui_ssh_file_retry)) }
                }
            }
        }
    }
}

private suspend fun File.discardDelivery() = withContext(NonCancellable + Dispatchers.IO) {
    delete()
    parentFile?.delete()
}
