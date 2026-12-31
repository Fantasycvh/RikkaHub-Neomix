package app.androidrik.rikkahub.ui.pages.setting

import android.content.ClipData
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.files.AppearanceArchive
import app.androidrik.rikkahub.data.files.BubbleTextureStore
import app.androidrik.rikkahub.data.files.readLimited
import app.androidrik.rikkahub.data.model.CustomTheme
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppFilledTonalButton as FilledTonalButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.RikkaConfirmDialog
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.pages.setting.components.PresetThemeButtonGroup
import app.androidrik.rikkahub.ui.pages.setting.components.SkinPaletteOverrideBanner
import app.androidrik.rikkahub.ui.pages.setting.components.ThemePreferencesCardGroup
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.LocalAppSkin
import app.androidrik.rikkahub.ui.theme.PresetThemes
import app.androidrik.rikkahub.ui.theme.ThemeSnapshot
import app.androidrik.rikkahub.ui.theme.exportTheme
import app.androidrik.rikkahub.ui.theme.importTheme
import app.androidrik.rikkahub.ui.theme.textureIds
import app.androidrik.rikkahub.ui.theme.toAppearanceSnapshot
import app.androidrik.rikkahub.utils.openTruncatingOutputStream
import app.androidrik.rikkahub.ui.theme.withAppearanceSnapshot
import app.androidrik.rikkahub.utils.plus
import com.dokar.sonner.ToastType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.PlusSign
import org.koin.androidx.compose.koinViewModel
import kotlin.uuid.Uuid
import androidx.compose.runtime.CompositionLocalProvider
import app.androidrik.rikkahub.ui.pages.setting.search.LocalActiveSettingAnchorHighlight
import app.androidrik.rikkahub.ui.pages.setting.search.LocalSettingAnchorRegistry
import app.androidrik.rikkahub.ui.pages.setting.search.rememberSettingRevealHost
import app.androidrik.rikkahub.ui.pages.setting.search.settingAnchor

internal val themeJson = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingThemePage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val clipboardManager = LocalClipboard.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val exportSuccessMsg = stringResource(R.string.setting_theme_page_export_success)
    val importSuccessMsg = stringResource(R.string.setting_theme_page_import_success)

    var showEditSheet by remember { mutableStateOf(false) }
    var editingTheme by remember { mutableStateOf<CustomTheme?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }
    var deletingTheme by remember { mutableStateOf<CustomTheme?>(null) }
    val context = LocalContext.current
    val skinPaletteOverriding = LocalAppSkin.current.skin.palette != null
    val textureStore = remember(context) { BubbleTextureStore(context.applicationContext) }
    var pendingThemeArchive by remember { mutableStateOf<ByteArray?>(null) }
    var importedThemeJson by remember { mutableStateOf("") }
    var archiveBusy by remember { mutableStateOf(false) }
    val saveThemeArchive = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val bytes = pendingThemeArchive
        pendingThemeArchive = null
        if (uri != null && bytes != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { context.contentResolver.openTruncatingOutputStream(uri)?.use { it.write(bytes) } ?: error("theme archive: cannot write") }
                toaster.show(exportSuccessMsg, type = ToastType.Success)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { toaster.show(context.getString(R.string.setting_theme_archive_save_failed, failure.message.orEmpty())) }
        }
    }
    val openThemeArchive = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            archiveBusy = true
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use {
                        textureStore.importTheme(readLimited(it, AppearanceArchive.MAX_TOTAL + 1024 * 1024))
                    } ?: error("theme archive: cannot read")
                }
                importedThemeJson = themeJson.encodeToString(ThemeSnapshot.serializer(), snapshot)
                showImportDialog = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { toaster.show(context.getString(R.string.setting_theme_archive_read_failed, failure.message.orEmpty())) }
            finally { archiveBusy = false }
        }
    }

    val listState = rememberLazyListState()
    val handle = rememberSettingRevealHost(
        spec = themePageSpec, settings = settings, onSelectTab = { }, onExpandFold = { },
        prepareAnchor = { anchor ->
            // Fixed prefix: palette banner, preferences, archive, then presets and custom actions.
            when (anchor) {
                "theme.dynamic_color", "theme.amoled_dark" -> listState.scrollToItem(1)
                "theme.preset_list" -> listState.scrollToItem(3)
                "theme.import_theme", "theme.add_theme" -> listState.scrollToItem(4)
            }
        },
    )
    CompositionLocalProvider(LocalSettingAnchorRegistry provides handle.registry, LocalActiveSettingAnchorHighlight provides handle.highlightedAnchor.value) {
        GlassTopBarScaffold(
            displaySetting = LocalSettings.current.displaySetting,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.setting_page_theme_setting)) },
                    navigationIcon = { BackButton() },
                    scrollBehavior = scrollBehavior,
                    colors = pageGlassTopBarColors(CustomColors.topBarColors)
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = CustomColors.topBarColors.containerColor
        ) { innerPadding ->
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .settingAnchor("SettingTheme.top"),
                contentPadding = innerPadding + appSkinPagePadding(),
                verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
            ) {
                item(key = "skin_palette_banner") {
                    SkinPaletteOverrideBanner(
                        settings = settings,
                        onDisableSkinPalette = {
                            vm.updateSettings { current ->
                                current.copy(
                                    displaySetting = current.displaySetting.copy(
                                        appSkinOverrides = current.displaySetting.appSkinOverrides.copy(
                                            ignoreSkinPalette = true,
                                        )
                                    )
                                )
                            }
                        },
                        onRestoreSkinPalette = {
                            vm.updateSettings { current ->
                                current.copy(
                                    displaySetting = current.displaySetting.copy(
                                        appSkinOverrides = current.displaySetting.appSkinOverrides.copy(
                                            ignoreSkinPalette = false,
                                        )
                                    )
                                )
                            }
                        },
                    )
                }
                item(key = "theme_preferences") {
                    ThemePreferencesCardGroup(
                        settings = settings,
                        skinPaletteOverriding = skinPaletteOverriding,
                        onUpdateSettings = { transform -> vm.updateSettings(transform) },
                    )
                }
                item(key = "theme_texture_archive") {
                    TextButton(enabled = !archiveBusy, onClick = { openThemeArchive.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                        Text(
                            stringResource(
                                if (archiveBusy) R.string.setting_theme_archive_importing
                                else R.string.setting_theme_archive_import_button
                            )
                        )
                    }
                }
                if (settings.dynamicColor) {
                    item("dynamicColorHint") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.setting_theme_page_dynamic_color_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (!settings.dynamicColor) {
                    item("presetThemes") {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 8.dp)
                                .alpha(if (skinPaletteOverriding) 0.55f else 1f)
                                .settingAnchor("theme.preset_list"),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_theme_page_preset_themes),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(appSkinRoundedShape(20f))
                                    .background(MaterialTheme.colorScheme.surfaceBright)
                            ) {
                                PresetThemeButtonGroup(
                                    themeId = settings.themeId,
                                    modifier = Modifier.fillMaxWidth(),
                                    onChangeTheme = {
                                        vm.updateSettings(settings.copy(themeId = it))
                                    }
                                )
                            }
                        }
                    }

                    item("customThemesHeader") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_theme_page_custom_themes),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { showImportDialog = true }, modifier = Modifier.settingAnchor("theme.import_theme")) {
                                    Icon(HugeIcons.FileImport, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.setting_theme_page_import_theme))
                                }
                                FilledTonalButton(
                                    onClick = {
                                        editingTheme = null
                                        showEditSheet = true
                                    },
                                    modifier = Modifier.settingAnchor("theme.add_theme"),
                                ) {
                                    Icon(HugeIcons.PlusSign, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.setting_theme_page_add_theme))
                                }
                            }
                        }
                    }

                    if (settings.customThemes.isEmpty()) {
                        item("emptyCustomThemes") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.setting_theme_page_no_custom_themes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    items(settings.customThemes, key = { it.id }) { theme ->
                        CustomThemeItem(
                            theme = theme,
                            isSelected = settings.themeId == theme.id,
                            onSelect = { vm.updateSettings(settings.copy(themeId = theme.id)) },
                            onExport = export@{
                                if (archiveBusy || pendingThemeArchive != null) return@export
                                archiveBusy = true
                                val snapshot = ThemeSnapshot(theme = theme, appearance = settings.displaySetting.toAppearanceSnapshot())
                                scope.launch {
                                    try {
                                        if (snapshot.textureIds().isNotEmpty()) {
                                            pendingThemeArchive = withContext(Dispatchers.IO) { textureStore.exportTheme(snapshot) }
                                            saveThemeArchive.launch("theme.neomix.zip")
                                        } else {
                                            val json = themeJson.encodeToString(ThemeSnapshot.serializer(), snapshot)
                                            clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText("theme", json)))
                                            toaster.show(exportSuccessMsg, type = ToastType.Success)
                                        }
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (failure: Exception) { pendingThemeArchive = null; toaster.show(context.getString(R.string.setting_theme_archive_export_failed, failure.message.orEmpty())) }
                                    finally { archiveBusy = false }
                                }
                            },
                            onEdit = {
                                editingTheme = theme
                                showEditSheet = true
                            },
                            onDelete = { deletingTheme = theme }
                        )
                    }
                }

                item("roleOverrides") {
                    RoleOverridesSection(
                        overrides = settings.displaySetting.themeRoleOverrides,
                        onChange = { transform ->
                            vm.updateSettings { s ->
                                s.copy(
                                    displaySetting = s.displaySetting.copy(
                                        themeRoleOverrides = transform(s.displaySetting.themeRoleOverrides)
                                    )
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    if (showEditSheet) {
        CustomThemeEditSheet(
            theme = editingTheme,
            onDismiss = { showEditSheet = false },
            onSave = { theme ->
                val newThemes = if (editingTheme != null) {
                    settings.customThemes.map { if (it.id == theme.id) theme else it }
                } else {
                    settings.customThemes + theme
                }
                vm.updateSettings(settings.copy(customThemes = newThemes, themeId = theme.id))
                showEditSheet = false
            }
        )
    }

    if (showImportDialog) {
        ImportThemeDialog(
            initialJson = importedThemeJson,
            onDismiss = { showImportDialog = false; importedThemeJson = "" },
            onImport = { theme, appearance ->
                val importedTheme = theme.copy(id = Uuid.random().toString())
                vm.updateSettings { s ->
                    s.copy(
                        customThemes = s.customThemes + importedTheme,
                        themeId = importedTheme.id,
                        displaySetting = if (appearance != null) {
                            s.displaySetting.withAppearanceSnapshot(appearance)
                        } else {
                            s.displaySetting
                        },
                    )
                }
                showImportDialog = false
                importedThemeJson = ""
                toaster.show(importSuccessMsg, type = ToastType.Success)
            }
        )
    }

    RikkaConfirmDialog(
        show = deletingTheme != null,
        title = stringResource(R.string.setting_theme_page_delete_theme_title),
        confirmText = stringResource(android.R.string.ok),
        dismissText = stringResource(android.R.string.cancel),
        onConfirm = {
            deletingTheme?.let { theme ->
                val newThemes = settings.customThemes.filter { it.id != theme.id }
                val newThemeId = if (settings.themeId == theme.id) PresetThemes[0].id else settings.themeId
                vm.updateSettings(settings.copy(customThemes = newThemes, themeId = newThemeId))
            }
            deletingTheme = null
        },
        onDismiss = { deletingTheme = null },
        text = { Text(stringResource(R.string.setting_theme_page_delete_theme_message)) }
    )
}
