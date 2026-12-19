package app.androidrik.rikkahub.ui.pages.setting.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.files.*
import app.androidrik.rikkahub.data.model.*
import app.androidrik.rikkahub.ui.components.ui.*
import app.androidrik.rikkahub.ui.context.LocalToaster
import kotlinx.coroutines.*
import java.util.UUID

@Composable
internal fun SkinPackageManager(skin: AppSkin, selected: String?, onSelect: (String) -> Unit, onDismiss: () -> Unit,
    onTry: ((String) -> Unit)? = null, packageStore: SkinPackageStore? = null) {
    val context = LocalContext.current
    val store = remember(packageStore) { packageStore ?: SkinPackageStore(context) }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var items by remember { mutableStateOf(emptyList<SkinPackageManifest>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    var deleting by remember { mutableStateOf<SkinPackageManifest?>(null) }
    var historyFor by remember { mutableStateOf<SkinPackageManifest?>(null) }
    var versions by remember { mutableStateOf(emptyList<SkinPackageManifest>()) }
    var switching by remember { mutableStateOf<Pair<SkinPackageManifest, SkinPackageManifest>?>(null) }
    var id by remember { mutableStateOf(selected?.takeIf { it.startsWith("package:") }?.removePrefix("package:") ?: UUID.randomUUID().toString()) }
    val defaultSkinName = stringResource(R.string.setting_skin_pkg_default_name)
    var name by remember { mutableStateOf(defaultSkinName) }
    var version by remember { mutableStateOf("1") }
    fun run(action: suspend () -> Unit) { scope.launch {
        busy = true; error = null
        try { action(); items = withContext(Dispatchers.IO) { store.list() } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message ?: context.getString(R.string.setting_skin_pkg_op_failed); toaster.show(error!!) }
        finally { busy = false }
    } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val bytes = pending; pending = null
        if (uri != null && bytes != null) run { withContext(Dispatchers.IO) {
            requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
        }; toaster.show(context.getString(R.string.setting_skin_pkg_exported)) }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            val result = withContext(Dispatchers.IO) {
                val bytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { readLimited(it, SkinPackageArchive.MAX_BYTES + 512 * 1024) }
                store.install(bytes)
            }
            toaster.show(context.getString(R.string.setting_skin_pkg_installed_toast, result.name, result.version))
        }
    }
    LaunchedEffect(Unit) { run {
        items = withContext(Dispatchers.IO) { store.list() }
        items.firstOrNull { "package:${it.id}" == selected }?.let { item ->
            name = item.name
            version = (maxOf(item.version, withContext(Dispatchers.IO) { store.history(item.id).maxOfOrNull { it.version } ?: 0 }).toLong() + 1).toString()
        }
    } }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.setting_skin_packages), style = MaterialTheme.typography.titleLarge)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text(stringResource(R.string.setting_skin_pkg_desc))
            AppButton(enabled = !busy, onClick = { open.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text(stringResource(R.string.setting_skin_pkg_install_zip)) }
            Text(stringResource(R.string.setting_skin_pkg_export_heading), style = MaterialTheme.typography.titleMedium)
            AppOutlinedTextField(id, { id = it }, label = { Text(stringResource(R.string.setting_skin_pkg_id_label)) }, enabled = !busy)
            AppOutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.setting_skin_pkg_name_label)) }, enabled = !busy)
            AppOutlinedTextField(version, { version = it }, label = { Text(stringResource(R.string.setting_skin_pkg_version_label)) }, enabled = !busy)
            AppOutlinedButton(enabled = !busy && id.matches(Regex("[a-zA-Z0-9_-]{1,64}")) && name.isNotBlank() && name.length <= 128 && (version.toIntOrNull() ?: 0) > 0,
                onClick = { run {
                    pending = withContext(Dispatchers.IO) { store.exportSkin(id, name, version.toInt(), skin) }
                    save.launch("$id-v$version.skin.zip")
                } }) { Text(stringResource(R.string.setting_skin_pkg_export_current)) }
            HorizontalDivider()
            Text(stringResource(R.string.setting_skin_pkg_installed_count, items.size))
            items.forEach { item ->
                Text("${item.name} · v${item.version}\n${item.id}")
                Row {
                    AppTextButton(enabled = !busy, onClick = { onSelect("package:${item.id}") }) { Text(stringResource(if (selected == "package:${item.id}") R.string.setting_skin_pkg_selected else R.string.setting_skin_pkg_select)) }
                    AppTextButton(enabled = !busy, onClick = { run {
                        pending = withContext(Dispatchers.IO) { store.exportInstalled(item.id) }
                        save.launch("${item.id}-v${item.version}.skin.zip")
                    } }) { Text(stringResource(R.string.setting_skin_pkg_export)) }
                    AppTextButton(enabled = !busy, onClick = { deleting = item }) { Text(stringResource(R.string.setting_skin_pkg_uninstall)) }
                }
                Row {
                    if (onTry != null) AppTextButton(enabled = !busy, onClick = { onTry("package:${item.id}") }) { Text(stringResource(R.string.setting_skin_pkg_try_full)) }
                    AppTextButton(enabled = !busy, onClick = { run {
                        versions = withContext(Dispatchers.IO) { store.history(item.id) }
                        historyFor = item
                    } }) { Text(stringResource(R.string.setting_skin_pkg_history)) }
                }
            }
            Text(stringResource(R.string.setting_skin_pkg_footer_hint))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            AppTextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.setting_skin_pkg_close)) }
        }
    }
    historyFor?.let { current -> ModalBottomSheet(onDismissRequest = { if (!busy) historyFor = null }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.setting_skin_pkg_history_title, current.name, current.version), style = MaterialTheme.typography.titleLarge)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text(stringResource(R.string.setting_skin_pkg_history_desc))
            versions.forEach { target ->
                AppOutlinedButton(enabled = !busy && target.version != current.version, onClick = { switching = current to target }) {
                    Text(
                        stringResource(
                            if (target.version == current.version) R.string.setting_skin_pkg_version_current
                            else R.string.setting_skin_pkg_version_switch,
                            target.version,
                            target.name,
                        )
                    )
                }
            }
            if (versions.isEmpty()) Text(stringResource(R.string.setting_skin_pkg_history_empty))
            AppTextButton(enabled = !busy, onClick = { historyFor = null }) { Text(stringResource(R.string.setting_skin_pkg_close_history)) }
        }
    } }
    switching?.let { (current, target) -> AlertDialog(onDismissRequest = { switching = null },
        title = { Text(stringResource(R.string.setting_skin_pkg_switch_title)) }, text = { Text(stringResource(R.string.setting_skin_pkg_switch_desc, current.name, current.version, target.version)) },
        confirmButton = { AppTextButton(onClick = { switching = null; run {
            withContext(Dispatchers.IO) { store.rollback(current.id, target.version, current.version) }
            historyFor = null
        } }) { Text(stringResource(R.string.setting_skin_pkg_switch_confirm)) } }, dismissButton = { AppTextButton(onClick = { switching = null }) { Text(stringResource(R.string.common_cancel)) } }) }
    deleting?.let { item -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.setting_skin_pkg_uninstall_title, item.name)) },
        text = { Text(stringResource(R.string.setting_skin_pkg_uninstall_desc)) },
        confirmButton = { AppTextButton(onClick = { deleting = null; run { withContext(Dispatchers.IO) { store.uninstall(item.id) } } }) { Text(stringResource(R.string.setting_skin_pkg_uninstall)) } },
        dismissButton = { AppTextButton(onClick = { deleting = null }) { Text(stringResource(R.string.common_cancel)) } }) }
}

@Composable
internal fun SkinResourceControls(skin: AppSkin, onChange: (AppSkin) -> Unit, onBusy: (Boolean) -> Unit, enabled: Boolean = true) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var role by remember { mutableStateOf("logo") }
    var busy by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(skin)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch {
        busy = true; onBusy(true)
        try {
            val hash = withContext(Dispatchers.IO) { BubbleTextureStore(context).importImage(uri) }
            onChange(latest.copy(resources = if (role == "logo") latest.resources.copy(logo = hash) else latest.resources.copy(chatBackground = hash)))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { toaster.show(failure.message ?: context.getString(R.string.setting_skin_res_import_failed)) }
        finally { busy = false; onBusy(false) }
    } }
    Text(stringResource(R.string.setting_skin_res_title), style = MaterialTheme.typography.titleMedium)
    Row {
        AppTextButton(enabled = !busy && enabled, onClick = { role = "logo"; picker.launch(arrayOf("image/*")) }) { Text(stringResource(R.string.setting_skin_res_import_logo)) }
        AppTextButton(enabled = !busy && enabled, onClick = { role = "background"; picker.launch(arrayOf("image/*")) }) { Text(stringResource(R.string.setting_skin_res_import_bg)) }
    }
    Text(stringResource(R.string.setting_skin_res_hint))
    AppTextButton(enabled = !busy && enabled, onClick = { onChange(skin.copy(resources = AppSkinResources())) }) { Text(stringResource(R.string.setting_skin_res_clear)) }
}
