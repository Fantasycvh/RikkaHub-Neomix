package app.androidrik.rikkahub.ui.pages.backup

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.sync.BackupZipLimits
import app.androidrik.rikkahub.data.sync.BackupZipLimitsStore
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal class BackupZipLimitsVM(private val context: Context) : ViewModel() {
    var current by mutableStateOf<BackupZipLimits?>(null)
        private set
    var editing by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            try {
                current = withContext(Dispatchers.IO) { BackupZipLimitsStore.read(context) }
            } catch (_: IOException) {
                failed = true
                current = BackupZipLimits.DEFAULT
            }
        }
    }

    fun open() { if (current != null) editing = true }
    fun dismiss() { if (!saving) editing = false }

    fun save(value: BackupZipLimits) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { BackupZipLimitsStore.save(context, value) }
                current = value
                failed = false
                editing = false
            } catch (_: IOException) {
                failed = true
            } finally {
                saving = false
            }
        }
    }
}

private fun displaySize(mib: Long) = if (mib % 1024 == 0L) "${mib / 1024} GiB" else "$mib MiB"

@Composable
internal fun BackupZipLimits.summary() =
    stringResource(R.string.backup_zip_summary, displaySize(entryMiB), displaySize(totalMiB))

/** Keep the form outside the lazy list. Safe mode has no SettingsStore or Koin. */
@Composable
internal fun rememberBackupZipLimitsEditor(): BackupZipLimitsVM {
    val app = LocalContext.current.applicationContext
    val vm = viewModel { BackupZipLimitsVM(app) }
    if (vm.editing) BackupZipLimitsSheet(vm, checkNotNull(vm.current))
    return vm
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupZipLimitsSheet(vm: BackupZipLimitsVM, current: BackupZipLimits) {
    var entry by rememberSaveable { mutableStateOf(current.entryMiB.toString()) }
    var total by rememberSaveable { mutableStateOf(current.totalMiB.toString()) }
    val limits = BackupZipLimits.fromMiB(entry, total)
    val defaults = BackupZipLimits.DEFAULT
    ModalBottomSheet(
        onDismissRequest = vm::dismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.backup_zip_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.backup_zip_help), style = MaterialTheme.typography.bodyMedium)
            LimitField(R.string.backup_zip_entry, entry, !vm.saving) { entry = it }
            LimitField(R.string.backup_zip_total, total, !vm.saving) { total = it }
            if (limits == null) {
                Text(stringResource(R.string.backup_zip_invalid, BackupZipLimits.MAX_MIB), color = MaterialTheme.colorScheme.error)
            } else {
                Text(limits.summary(), style = MaterialTheme.typography.bodyMedium)
            }
            if (vm.failed) Text(stringResource(R.string.backup_zip_error), color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                AppTextButton(
                    onClick = {
                        entry = defaults.entryMiB.toString()
                        total = defaults.totalMiB.toString()
                    },
                    enabled = !vm.saving,
                ) { Text(stringResource(R.string.backup_zip_reset)) }
                AppButton(
                    onClick = { limits?.let(vm::save) },
                    enabled = !vm.saving && limits != null,
                ) { Text(stringResource(R.string.common_save)) }
            }
        }
    }
}

@Composable
private fun LimitField(label: Int, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    AppOutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        suffix = { Text("MiB") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        enabled = enabled,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
