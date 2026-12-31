package app.androidrik.rikkahub.ui.pages.assistant.detail

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.StringRes
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.export.RegexScriptFile
import app.androidrik.rikkahub.data.export.RegexScriptImport
import app.androidrik.rikkahub.data.export.RegexScriptMergeResult
import app.androidrik.rikkahub.data.model.AssistantRegex
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.utils.openTruncatingOutputStream
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

private const val MAX_IMPORT_BYTES = 4 * 1024 * 1024
private const val MAX_WARNING_LINES = 8
private const val MAX_WARNING_LENGTH = 512

internal enum class RegexFileOperation { IMPORT, EXPORT }

internal class RegexFileTransferException(@StringRes val messageRes: Int) : Exception()

@Stable
class RegexFileActions internal constructor(
    private val busyState: MutableState<Boolean>,
    private val importAction: () -> Unit,
    private val exportSingleAction: (AssistantRegex) -> Unit,
    private val exportAllAction: (List<AssistantRegex>) -> Unit,
) {
    val busy: Boolean
        get() = busyState.value

    fun importFromFile() = importAction()

    fun exportSingle(script: AssistantRegex) = exportSingleAction(script)

    fun exportAll(scripts: List<AssistantRegex>) = exportAllAction(scripts)
}

@Composable
internal fun rememberRegexFileActions(
    assistantId: Uuid,
    onImport: suspend (RegexScriptImport) -> RegexScriptMergeResult,
): RegexFileActions = key(assistantId) {
    rememberRegexFileActionsForAssistant(assistantId, onImport)
}

@Composable
private fun rememberRegexFileActionsForAssistant(
    assistantId: Uuid,
    onImport: suspend (RegexScriptImport) -> RegexScriptMergeResult,
): RegexFileActions {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val currentOnImport by rememberUpdatedState(onImport)
    val currentToaster by rememberUpdatedState(toaster)
    val busyState = remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    var pendingExport by remember { mutableStateOf<PendingExport?>(null) }
    var importReport by remember { mutableStateOf<ImportReport?>(null) }

    fun showError(error: Throwable, operation: RegexFileOperation = RegexFileOperation.IMPORT) {
        val detail = when (error) {
            is RegexFileTransferException -> context.getString(error.messageRes)
            else -> error.message ?: context.getString(R.string.regex_file_unknown_error)
        }
        val message = when (operation) {
            RegexFileOperation.IMPORT -> context.getString(R.string.export_import_failed, detail)
            RegexFileOperation.EXPORT -> context.getString(R.string.regex_file_export_failed, detail)
        }
        currentToaster.show(
            message = message,
            type = ToastType.Error,
        )
    }

    fun showInvalidRequest() {
        currentToaster.show(context.getString(R.string.regex_file_invalid_request), type = ToastType.Error)
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val request = pendingImport.also { pendingImport = null }
        if (request == null || request.assistantId != assistantId) {
            busyState.value = false
            if (uri != null) showInvalidRequest()
            return@rememberLauncherForActivityResult
        }
        if (uri == null) {
            busyState.value = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    val displayName = context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                    if (!displayName.isNullOrBlank() && !displayName.endsWith(".json", ignoreCase = true)) {
                        throw RegexFileTransferException(R.string.regex_file_select_json_required)
                    }
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw RegexFileTransferException(R.string.regex_file_read_failed)
                    val text = input.use { readUtf8Bounded(it, MAX_IMPORT_BYTES) }
                    RegexScriptFile.parse(text)
                }
                val merge = request.onImport(imported)
                importReport = ImportReport(imported, merge)
                currentToaster.show(
                    message = context.getString(
                        R.string.regex_file_imported_toast,
                        merge.added,
                        imported.skipped + merge.skipped,
                    ),
                    type = ToastType.Success,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showError(error)
            } finally {
                busyState.value = false
            }
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val request = pendingExport.also { pendingExport = null }
        if (request == null || request.assistantId != assistantId) {
            busyState.value = false
            if (uri != null) showInvalidRequest()
            return@rememberLauncherForActivityResult
        }
        if (uri == null) {
            busyState.value = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openTruncatingOutputStream(uri)
                        ?: throw RegexFileTransferException(R.string.regex_file_open_target_failed)
                    output.use { it.write(request.text.toByteArray(Charsets.UTF_8)) }
                }
                currentToaster.show(context.getString(R.string.regex_file_saved_toast), type = ToastType.Success)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showError(error, operation = RegexFileOperation.EXPORT)
            } finally {
                busyState.value = false
            }
        }
    }

    val actions = remember {
        RegexFileActions(
            busyState = busyState,
            importAction = importAction@{
                if (busyState.value) return@importAction
                busyState.value = true
                importReport = null
                pendingImport = PendingImport(assistantId, currentOnImport)
                try {
                    openDocumentLauncher.launch(arrayOf("*/*"))
                } catch (error: Exception) {
                    pendingImport = null
                    busyState.value = false
                    showError(error)
                }
            },
            exportSingleAction = exportSingleAction@{ script ->
                if (busyState.value) return@exportSingleAction
                busyState.value = true
                importReport = null
                scope.launch {
                    try {
                        val text = withContext(Dispatchers.IO) {
                            RegexScriptFile.exportSingle(script)
                        }
                        pendingExport = PendingExport(assistantId, text)
                        createDocumentLauncher.launch("regex-${script.id}.json")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        pendingExport = null
                        busyState.value = false
                        showError(error, operation = RegexFileOperation.EXPORT)
                    }
                }
            },
            exportAllAction = exportAllAction@{ scripts ->
                if (busyState.value) return@exportAllAction
                busyState.value = true
                importReport = null
                scope.launch {
                    try {
                        val text = withContext(Dispatchers.IO) {
                            RegexScriptFile.exportAll(scripts.toList())
                        }
                        pendingExport = PendingExport(assistantId, text)
                        createDocumentLauncher.launch("regex-scripts.json")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        pendingExport = null
                        busyState.value = false
                        showError(error, operation = RegexFileOperation.EXPORT)
                    }
                }
            },
        )
    }

    importReport?.let { report ->
        AlertDialog(
            onDismissRequest = { importReport = null },
            title = { Text(stringResource(R.string.regex_file_import_done_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        stringResource(
                            R.string.regex_file_import_done_summary,
                            report.merge.added,
                            report.imported.skipped + report.merge.skipped,
                        )
                    )
                    if (report.imported.warnings.isNotEmpty()) {
                        Text(stringResource(R.string.regex_file_warnings_header, report.imported.warnings.size))
                        report.imported.warnings
                            .take(MAX_WARNING_LINES)
                            .forEach { warning -> Text(warning.take(MAX_WARNING_LENGTH)) }
                        if (report.imported.warnings.size > MAX_WARNING_LINES) {
                            Text(
                                stringResource(
                                    R.string.regex_file_warnings_omitted,
                                    report.imported.warnings.size - MAX_WARNING_LINES,
                                )
                            )
                        }
                    }
                }
            },
            confirmButton = {
                AppTextButton(onClick = { importReport = null }) {
                    Text(stringResource(R.string.regex_file_got_it))
                }
            },
        )
    }

    return actions
}

private data class PendingImport(
    val assistantId: Uuid,
    val onImport: suspend (RegexScriptImport) -> RegexScriptMergeResult,
)

private data class PendingExport(
    val assistantId: Uuid,
    val text: String,
)

private data class ImportReport(
    val imported: RegexScriptImport,
    val merge: RegexScriptMergeResult,
)

internal fun readUtf8Bounded(input: java.io.InputStream, maxBytes: Int): String {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    val output = java.io.ByteArrayOutputStream()
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) throw RegexFileTransferException(R.string.regex_file_too_large)
        output.write(buffer, 0, read)
    }
    return output.toByteArray().toString(Charsets.UTF_8)
}
