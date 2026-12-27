package app.androidrik.rikkahub.ui.pages.setting

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import app.androidrik.rikkahub.ui.components.ui.AppLinearProgressIndicator as LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.AppScope
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.i18n.InstalledLanguagePack
import app.androidrik.rikkahub.data.i18n.LanguagePackCodec
import app.androidrik.rikkahub.data.i18n.LanguagePackFallback
import app.androidrik.rikkahub.data.i18n.LanguagePackPreview
import app.androidrik.rikkahub.data.i18n.LanguagePackRuntime
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.AppTextField
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.openTruncatingOutputStream
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Upload
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.ByteArrayInputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingPreferencesLanguagePage() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val toaster = LocalToaster.current
    val settingsStore: SettingsStore = koinInject()
    val appScope: AppScope = koinInject()
    val uiScope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val installedPacks by LanguagePackRuntime.installedPacks.collectAsState()
    val activeSnapshot by LanguagePackRuntime.activeSnapshot.collectAsState()
    val activePackId = activeSnapshot.pack?.id

    var busy by remember { mutableStateOf(false) }
    var pendingXmlBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingPreview by remember { mutableStateOf<LanguagePackPreview?>(null) }
    var detailPack by remember { mutableStateOf<InstalledLanguagePack?>(null) }
    var deleteConfirmPack by remember { mutableStateOf<InstalledLanguagePack?>(null) }
    var pendingPatchPack by remember { mutableStateOf<InstalledLanguagePack?>(null) }

    fun selectActivePack(packId: String?) {
        LanguagePackRuntime.setActivePack(context, packId)
        appScope.launch(Dispatchers.IO) {
            settingsStore.update { it.copy(activeLanguagePackId = packId) }
        }
    }

    fun selectFallback(fallback: LanguagePackFallback) {
        LanguagePackRuntime.setFallbackBuiltin(context, fallback)
        appScope.launch(Dispatchers.IO) {
            settingsStore.update { it.copy(languagePackFallbackBuiltin = fallback.code) }
        }
    }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        uiScope.launch {
            try {
                val rawBytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use(LanguagePackCodec::readImportDocument)
                } ?: throw IllegalStateException("Cannot open selected file")

                val isZip = rawBytes.size >= 2 && rawBytes[0] == 0x50.toByte() && rawBytes[1] == 0x4B.toByte()
                if (isZip) {
                    val preview = withContext(Dispatchers.IO) {
                        val baseline = LanguagePackRuntime.getBaseline(context)
                        LanguagePackCodec.parseZipPackage(
                            input = ByteArrayInputStream(rawBytes),
                            baseline = baseline,
                            existingLookup = { id -> installedPacks.firstOrNull { it.id == id } },
                        ).getOrThrow()
                    }
                    pendingPreview = preview
                } else {
                    pendingXmlBytes = rawBytes
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toaster.show(
                    message = resources.getString(R.string.language_pack_toast_import_failed, e.message ?: ""),
                    type = ToastType.Error,
                )
            } finally {
                busy = false
            }
        }
    }

    val exportTemplateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        uiScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val baseline = LanguagePackRuntime.getBaseline(context)
                    context.contentResolver.openTruncatingOutputStream(uri)?.use { out ->
                        LanguagePackCodec.writeEnglishTemplateZip(baseline, out)
                    } ?: throw IllegalStateException("Cannot write selected file")
                }
                toaster.show(
                    message = resources.getString(R.string.language_pack_toast_exported),
                    type = ToastType.Success,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toaster.show(
                    message = resources.getString(R.string.language_pack_toast_export_failed, e.message ?: ""),
                    type = ToastType.Error,
                )
            } finally {
                busy = false
            }
        }
    }

    val exportPatchLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val pack = pendingPatchPack
        pendingPatchPack = null
        if (uri == null || pack == null) return@rememberLauncherForActivityResult
        busy = true
        uiScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val baseline = LanguagePackRuntime.getBaseline(context)
                    val existing = LanguagePackRuntime.loadAndroidStrings(context, pack.id)
                    context.contentResolver.openTruncatingOutputStream(uri)?.use { out ->
                        LanguagePackCodec.writeMissingPatchZip(baseline, pack, existing, out)
                    } ?: throw IllegalStateException("Cannot write selected file")
                }
                toaster.show(
                    message = resources.getString(R.string.language_pack_toast_exported),
                    type = ToastType.Success,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toaster.show(
                    message = resources.getString(R.string.language_pack_toast_export_failed, e.message ?: ""),
                    type = ToastType.Error,
                )
            } finally {
                busy = false
            }
        }
    }

    GlassTopBarScaffold(
        displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_page_preferences_language)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            CardGroup(title = { Text(stringResource(R.string.language_pack_section_active)) }) {
                item(
                    onClick = { selectActivePack(null) },
                    leadingContent = {
                        RadioButton(
                            selected = activePackId == null,
                            onClick = { selectActivePack(null) },
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.language_pack_builtin_system_title)) },
                    supportingContent = { Text(stringResource(R.string.language_pack_builtin_system_desc)) },
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    item(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_LOCALE_SETTINGS).apply {
                                        data = Uri.fromParts("package", context.packageName, null)
                                    },
                                )
                            }
                        },
                        headlineContent = { Text(stringResource(R.string.language_pack_open_system_settings)) },
                        trailingContent = { Icon(Lucide.ExternalLink, contentDescription = null) },
                    )
                }
            }

            CardGroup(title = { Text(stringResource(R.string.language_pack_section_installed)) }) {
                if (installedPacks.isEmpty()) {
                    formItem {
                        Text(
                            text = stringResource(R.string.language_pack_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    installedPacks.forEach { pack ->
                        val selected = activePackId == pack.id
                        item(
                            onClick = { selectActivePack(pack.id) },
                            leadingContent = {
                                RadioButton(
                                    selected = selected,
                                    onClick = { selectActivePack(pack.id) },
                                )
                            },
                            headlineContent = { Text(pack.nativeName) },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    val coverage = stringResource(
                                        R.string.language_pack_coverage_summary,
                                        pack.validCount,
                                        pack.totalCount,
                                        pack.coveragePercent,
                                    )
                                    Text(
                                        stringResource(
                                            R.string.language_pack_item_meta,
                                            pack.locale,
                                            pack.versionName,
                                            coverage,
                                        ),
                                    )
                                    if (pack.skippedCount > 0 || pack.outdatedCount > 0) {
                                        Text(
                                            text = stringResource(
                                                R.string.language_pack_issues_badge,
                                                pack.skippedCount,
                                                pack.outdatedCount,
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary,
                                        )
                                    }
                                }
                            },
                            trailingContent = {
                                IconButton(onClick = { detailPack = pack }) {
                                    Icon(
                                        Lucide.Info,
                                        contentDescription = stringResource(R.string.language_pack_detail_title),
                                    )
                                }
                            },
                        )
                    }
                }

                formItem {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppButton(
                            enabled = !busy,
                            onClick = {
                                importPicker.launch(
                                    arrayOf(
                                        "application/zip",
                                        "application/x-zip-compressed",
                                        "text/xml",
                                        "application/xml",
                                        "application/octet-stream",
                                        "*/*",
                                    ),
                                )
                            },
                        ) {
                            Icon(Lucide.Upload, contentDescription = null)
                            Text(
                                text = stringResource(R.string.language_pack_import_btn),
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                        AppOutlinedButton(
                            enabled = !busy,
                            onClick = {
                                exportTemplateLauncher.launch("rikkahub-i18n-template-en.zip")
                            },
                        ) {
                            Icon(Lucide.Download, contentDescription = null)
                            Text(
                                text = stringResource(R.string.language_pack_export_template_btn),
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }

            CardGroup(title = { Text(stringResource(R.string.language_pack_section_fallback)) }) {
                formItem {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.language_pack_fallback_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SegmentedPill(
                            options = LanguagePackFallback.entries,
                            selectedOption = activeSnapshot.fallbackBuiltin,
                            onOptionSelected = ::selectFallback,
                            optionToString = { fb ->
                                when (fb) {
                                    LanguagePackFallback.EN -> stringResource(R.string.language_pack_fallback_en)
                                    LanguagePackFallback.ZH -> stringResource(R.string.language_pack_fallback_zh)
                                    LanguagePackFallback.ZH_TW -> stringResource(R.string.language_pack_fallback_zh_tw)
                                }
                            },
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.language_pack_notice_scope),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    pendingXmlBytes?.let { xmlBytes ->
        StandaloneXmlMetadataSheet(
            onDismiss = { pendingXmlBytes = null },
            onContinue = { locale, nativeName, author ->
                pendingXmlBytes = null
                busy = true
                uiScope.launch {
                    try {
                        val preview = withContext(Dispatchers.IO) {
                            val baseline = LanguagePackRuntime.getBaseline(context)
                            LanguagePackCodec.parseStandaloneAndroidXml(
                                input = ByteArrayInputStream(xmlBytes),
                                locale = locale,
                                nativeName = nativeName,
                                author = author,
                                baseline = baseline,
                                existingLookup = { id -> installedPacks.firstOrNull { it.id == id } },
                            ).getOrThrow()
                        }
                        pendingPreview = preview
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        toaster.show(
                            message = resources.getString(R.string.language_pack_toast_import_failed, e.message ?: ""),
                            type = ToastType.Error,
                        )
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }

    pendingPreview?.let { preview ->
        fun commit(activate: Boolean) {
            pendingPreview = null
            busy = true
            appScope.launch(Dispatchers.IO) {
                try {
                    val installed = LanguagePackRuntime.installOrUpdate(context, preview, activate = activate)
                    if (activate) {
                        settingsStore.update { it.copy(activeLanguagePackId = installed.id) }
                    }
                    withContext(Dispatchers.Main) {
                        toaster.show(
                            message = resources.getString(R.string.language_pack_toast_imported, installed.nativeName),
                            type = ToastType.Success,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        toaster.show(
                            message = resources.getString(R.string.language_pack_toast_import_failed, e.message ?: ""),
                            type = ToastType.Error,
                        )
                    }
                } finally {
                    withContext(Dispatchers.Main) { busy = false }
                }
            }
        }

        AlertDialog(
            onDismissRequest = { pendingPreview = null },
            title = { Text(stringResource(R.string.language_pack_preview_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(
                            R.string.language_pack_preview_locale,
                            preview.manifest.nativeName,
                            preview.manifest.locale,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (preview.manifest.author.isNotBlank()) {
                        Text(
                            stringResource(R.string.language_pack_preview_author, preview.manifest.author),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text(
                        stringResource(
                            R.string.language_pack_preview_version,
                            preview.manifest.versionName,
                            preview.manifest.versionCode,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        stringResource(
                            R.string.language_pack_preview_coverage,
                            preview.validCount,
                            preview.totalBaselineCount,
                            preview.coveragePercent,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (preview.skippedCount > 0) {
                        Text(
                            stringResource(R.string.language_pack_preview_skipped, preview.skippedCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (preview.outdatedCount > 0) {
                        Text(
                            stringResource(R.string.language_pack_preview_outdated, preview.outdatedCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (preview.ignoredCount > 0) {
                        Text(
                            stringResource(R.string.language_pack_preview_ignored, preview.ignoredCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (preview.webNamespaces.isNotEmpty()) {
                        Text(
                            stringResource(R.string.language_pack_preview_web_included, preview.webNamespaces.size),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (preview.isDowngrade) {
                        Text(
                            stringResource(
                                R.string.language_pack_preview_downgrade_warning,
                                preview.existingInstalled!!.versionCode,
                                preview.manifest.versionCode,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (preview.existingInstalled != null) {
                        Text(
                            stringResource(R.string.language_pack_preview_overwrite_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTextButton(onClick = { commit(activate = false) }) {
                        Text(stringResource(R.string.language_pack_import_only))
                    }
                    AppButton(onClick = { commit(activate = true) }) {
                        Text(stringResource(R.string.language_pack_import_and_enable))
                    }
                }
            },
            dismissButton = {
                AppTextButton(onClick = { pendingPreview = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    detailPack?.let { pack ->
        ModalBottomSheet(
            onDismissRequest = { detailPack = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(pack.nativeName, style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.language_pack_preview_locale, pack.nativeName, pack.locale),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (pack.author.isNotBlank()) {
                    Text(
                        stringResource(R.string.language_pack_preview_author, pack.author),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    stringResource(R.string.language_pack_preview_version, pack.versionName, pack.versionCode),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(
                        R.string.language_pack_preview_coverage,
                        pack.validCount,
                        pack.totalCount,
                        pack.coveragePercent,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (pack.hasWebUi) {
                    Text(
                        stringResource(R.string.language_pack_preview_web_included, pack.webNamespaceCount),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (pack.invalidKeys.isNotEmpty()) {
                    Text(
                        stringResource(R.string.language_pack_detail_invalid_keys),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        pack.invalidKeys.take(25).forEach { entry ->
                            Text(
                                text = entry,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                ) {
                    AppOutlinedButton(
                        onClick = {
                            detailPack = null
                            pendingPatchPack = pack
                            exportPatchLauncher.launch("rikkahub-i18n-patch-${pack.locale}.zip")
                        },
                    ) {
                        Text(stringResource(R.string.language_pack_detail_export_missing))
                    }
                    AppTextButton(
                        onClick = {
                            detailPack = null
                            deleteConfirmPack = pack
                        },
                    ) {
                        Text(
                            stringResource(R.string.language_pack_detail_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }

    deleteConfirmPack?.let { pack ->
        AlertDialog(
            onDismissRequest = { deleteConfirmPack = null },
            title = { Text(stringResource(R.string.language_pack_delete_confirm_title)) },
            text = { Text(stringResource(R.string.language_pack_delete_confirm_desc, pack.nativeName)) },
            confirmButton = {
                AppTextButton(
                    onClick = {
                        deleteConfirmPack = null
                        val wasActive = activePackId == pack.id
                        appScope.launch(Dispatchers.IO) {
                            LanguagePackRuntime.deletePack(context, pack.id)
                            if (wasActive) {
                                settingsStore.update { it.copy(activeLanguagePackId = null) }
                            }
                            withContext(Dispatchers.Main) {
                                toaster.show(
                                    message = resources.getString(R.string.language_pack_toast_deleted),
                                    type = ToastType.Success,
                                )
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                AppTextButton(onClick = { deleteConfirmPack = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StandaloneXmlMetadataSheet(
    onDismiss: () -> Unit,
    onContinue: (locale: String, nativeName: String, author: String) -> Unit,
) {
    val localeState = rememberTextFieldState("")
    val nativeNameState = rememberTextFieldState("")
    val authorState = rememberTextFieldState("")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.language_pack_xml_meta_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.language_pack_xml_meta_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AppTextField(
                state = localeState,
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
                label = { Text(stringResource(R.string.language_pack_xml_locale_label)) },
            )
            AppTextField(
                state = nativeNameState,
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
                label = { Text(stringResource(R.string.language_pack_xml_native_name_label)) },
            )
            AppTextField(
                state = authorState,
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
                label = { Text(stringResource(R.string.language_pack_xml_author_label)) },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                AppTextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
                AppButton(
                    enabled = localeState.text.isNotBlank() && nativeNameState.text.isNotBlank(),
                    onClick = {
                        onContinue(
                            localeState.text.toString(),
                            nativeNameState.text.toString(),
                            authorState.text.toString(),
                        )
                    },
                ) {
                    Text(stringResource(R.string.language_pack_xml_continue))
                }
            }
        }
    }
}
