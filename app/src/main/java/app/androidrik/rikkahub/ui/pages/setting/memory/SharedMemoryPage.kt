package app.androidrik.rikkahub.ui.pages.setting.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.model.LibrarySelection
import app.androidrik.rikkahub.data.model.ShareableMemory
import app.androidrik.rikkahub.data.model.SharedMemoryCatalog
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.AppTextField
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.plus
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@Composable
internal fun SharedMemoryPage(route: Screen.SharedMemories, vm: SharedMemoryVM = koinViewModel()) {
    val data by vm.catalog.collectAsStateWithLifecycle()
    val nav = LocalNavController.current
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val library = data?.libraries?.find { it.id == route.libraryId }
    var picker by remember { mutableStateOf<Pair<SharedMemoryCatalog, SharingTarget>?>(null) }
    var review by remember { mutableStateOf<SharingChange?>(null) }
    var naming by remember { mutableStateOf<SharedMemoryCatalog?>(null) }
    var showMap by rememberSaveable(route) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun runAction(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toaster.show(context.getString(R.string.shared_memory_error))
            } finally {
                busy = false
            }
        }
    }
    fun save(change: SharingChange) = runAction {
        val ok = vm.save(change)
        picker = null
        review = null
        naming = null
        toaster.show(context.getString(if (ok) R.string.shared_memory_saved else R.string.shared_memory_stale))
        if (ok && change.libraries.any { it.second == null }) nav.popBackStack()
    }
    GlassTopBarScaffold(
        displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(library?.name ?: stringResource(R.string.shared_memory_title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = { BackButton() },
                actions = {
                    if (!showMap && (route.libraryId == null || library != null)) {
                        IconButton(onClick = { naming = data }, enabled = data != null && !busy, modifier = Modifier.testTag("share_name")) {
                            if (library == null) Icon(Lucide.Plus, stringResource(R.string.shared_memory_create))
                            else Icon(Lucide.Pencil, stringResource(R.string.shared_memory_rename))
                        }
                    }
                    if (library != null) {
                        IconButton(enabled = !busy, onClick = {
                            data?.let { review = SharingChange(it, it.copy(libraries = it.libraries - library)) }
                        }) { Icon(Lucide.Trash2, stringResource(R.string.shared_memory_delete)) }
                    }
                },
                scrollBehavior = behavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        modifier = Modifier.nestedScroll(behavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        val catalog = data
        val rows = remember(catalog, showMap) {
            if (showMap && catalog != null) catalog.sharedEntryMaps() else emptyList()
        }
        val insets = padding + PaddingValues(16.dp)
        val pick: (SharingTarget) -> Unit = { target -> if (!busy && catalog != null) picker = catalog to target }
        when {
            catalog == null -> CircularProgressIndicator(Modifier.padding(insets))
            library != null -> LibraryDetail(catalog, library, insets, pick) { review = it }
            route.libraryId != null -> Text(stringResource(R.string.shared_memory_missing), Modifier.padding(insets))
            route.assistantId != null -> AssistantSharing(
                catalog, route.assistantId, route.memoryId, insets, pick, { naming = catalog }, { review = it },
            )
            else -> LazyColumn(
                Modifier.fillMaxSize(), contentPadding = insets, verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("views", "tabs") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!showMap, { showMap = false }, label = {
                            Text(stringResource(R.string.shared_memory_title))
                        })
                        FilterChip(showMap, { showMap = true }, modifier = Modifier.testTag("share_map"), label = {
                            Text(stringResource(R.string.shared_memory_map_tab))
                        })
                    }
                }
                if (showMap) {
                    sharingMap(catalog, rows)
                    return@LazyColumn
                }
                item("intro", "notice") { Hint(stringResource(R.string.shared_memory_intro)) }
                if (catalog.libraries.isEmpty()) item("empty", "notice") {
                    Hint(stringResource(R.string.shared_memory_empty))
                    AppButton(onClick = { naming = catalog }) { Text(stringResource(R.string.shared_memory_create)) }
                }
                items(catalog.libraries, key = { it.id }, contentType = { "library" }) { group ->
                    Card(
                        onClick = { nav.navigate(Screen.SharedMemories(libraryId = group.id)) },
                        modifier = Modifier.fillMaxWidth().testTag("share_library_${group.id}"),
                        colors = CustomColors.cardColorsOnSurfaceContainer,
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(group.name, style = MaterialTheme.typography.titleMedium)
                            val approved = catalog.validIds(group).size
                            Text(
                                stringResource(R.string.shared_memory_stats, group.members.size, approved, group.grants.size - approved),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Hint(memberNames(catalog, group))
                        }
                    }
                }
            }
        }
    }
    naming?.let { before ->
        val original = before.libraries.find { it.id == route.libraryId }
        val name = rememberTextFieldState(original?.name.orEmpty())
        val clean = name.text.toString().trim()
        val duplicate = before.libraries.any { it.id != original?.id && it.name.equals(clean, ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { if (!busy) naming = null },
            title = { Text(stringResource(if (original == null) R.string.shared_memory_create else R.string.shared_memory_rename)) },
            text = {
                Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())) {
                    AppTextField(
                        state = name, modifier = Modifier.fillMaxWidth().testTag("share_name_field"),
                        label = { Text(stringResource(R.string.shared_memory_name)) },
                        lineLimits = TextFieldLineLimits.SingleLine, isError = duplicate,
                        supportingText = if (duplicate) ({ Text(stringResource(R.string.shared_memory_duplicate)) }) else null,
                    )
                }
            },
            dismissButton = { AppTextButton(onClick = { naming = null }, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                AppTextButton(
                    enabled = !busy && clean.isNotBlank() && !duplicate && clean != original?.name,
                    modifier = Modifier.testTag("share_name_save"),
                    onClick = {
                        if (original != null) {
                            save(SharingChange(before, before.replace(original.copy(library = original.library.copy(name = clean)))))
                        } else runAction {
                            val created = vm.create(clean)
                            naming = null
                            if (route.assistantId == null) nav.navigate(Screen.SharedMemories(libraryId = created.id))
                        }
                    },
                ) { Text(stringResource(R.string.common_save)) }
            },
        )
    }
    picker?.let { (before, target) ->
        SharingPicker(before, target, onDismiss = { picker = null }, onReview = { review = it })
    }
    review?.let { change ->
        SharingReview(change, busy, onDismiss = { if (!busy) review = null }, onConfirm = { save(change) })
    }
}

@Composable
private fun LibraryDetail(
    data: SharedMemoryCatalog,
    library: LibrarySelection,
    padding: PaddingValues,
    pick: (SharingTarget) -> Unit,
    review: (SharingChange) -> Unit,
) {
    var members by rememberSaveable(library.id) { mutableStateOf(false) }
    val entries = remember(data, library) {
        library.grants.keys.mapNotNull(data.entries::get).sortedByDescending { it.revision != library.grants[it.id] }
    }
    val pending = remember(entries, data, library) { entries.filter { it.eligible && !data.isApproved(library, it) } }
    val memberIds = remember(library.members) { library.members.toList() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("tabs", "tabs") {
            Hint(stringResource(R.string.shared_memory_intro))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!members, { members = false }, label = { Text(stringResource(R.string.shared_memory_entries) + " · " + entries.size) })
                FilterChip(members, { members = true }, label = { Text(stringResource(R.string.shared_memory_members) + " · " + library.members.size) })
            }
            if (members) {
                AppButton(onClick = { pick(SharingTarget.Members(library)) }, modifier = Modifier.testTag("share_choose_members")) {
                    Text(stringResource(R.string.shared_memory_change_members))
                }
            } else {
                Hint(stringResource(R.string.shared_memory_eligible_hint))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(onClick = { pick(SharingTarget.Entries(library)) }, modifier = Modifier.testTag("share_choose_entries")) {
                        Text(stringResource(R.string.shared_memory_change_entries))
                    }
                    if (pending.isNotEmpty()) AppTextButton(onClick = {
                        review(SharingChange(data, data.replace(library.withEntries(pending, true))))
                    }) { Text(stringResource(R.string.shared_memory_reapprove) + " · " + pending.size) }
                }
            }
        }
        if (members) {
            if (library.members.isEmpty()) item("no_people", "notice") { Hint(stringResource(R.string.shared_memory_no_members)) }
            items(memberIds, key = { it }, contentType = { "member" }) { id ->
                Card(Modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
                    Column(Modifier.padding(16.dp)) {
                        Text(assistantLabel(data, id), style = MaterialTheme.typography.titleMedium)
                        if (data.assistants[id]?.active == false) Hint(stringResource(R.string.shared_memory_inactive_hint))
                        AppTextButton(onClick = { review(SharingChange(data, data.replace(library.withMember(id, false)))) }) {
                            Text(stringResource(R.string.shared_memory_remove))
                        }
                    }
                }
            }
        } else {
            if (entries.isEmpty()) item("no_entries", "notice") { Hint(stringResource(R.string.shared_memory_no_entries)) }
            items(entries, key = { it.id }, contentType = { "entry" }) { entry ->
                EntryCard(data, entry) {
                    val approved = data.isApproved(library, entry)
                    if (!approved) Hint(
                        stringResource(if (entry.eligible) R.string.shared_memory_pending else R.string.shared_memory_ineligible),
                        MaterialTheme.colorScheme.error,
                    )
                    FlowRow {
                        if (!approved && entry.eligible) AppTextButton(onClick = {
                            review(SharingChange(data, data.replace(library.withEntries(listOf(entry), true))))
                        }) { Text(stringResource(R.string.shared_memory_reapprove)) }
                        AppTextButton(onClick = {
                            review(SharingChange(data, data.replace(library.withEntries(listOf(entry), false))))
                        }) { Text(stringResource(R.string.shared_memory_remove)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantSharing(
    data: SharedMemoryCatalog,
    id: String,
    memoryId: String?,
    padding: PaddingValues,
    pick: (SharingTarget) -> Unit,
    create: () -> Unit,
    review: (SharingChange) -> Unit,
) {
    val nav = LocalNavController.current
    val me = data.assistants[id]
    val own = remember(data, id, memoryId) {
        data.entries.values.filter { it.sourceId == id && it.eligible && (memoryId == null || it.publicId == memoryId) }
    }
    var tab by rememberSaveable(id, memoryId) { mutableStateOf(0) }
    var selected by remember(id, memoryId) { mutableStateOf(emptySet<Int>()) }
    val chosen = remember(data, selected, id) {
        selected.mapNotNull(data.entries::get).filter { it.sourceId == id && it.eligible }
    }
    val myLibraries = remember(data, id) { data.libraries.filter { id in it.members } }
    val received = remember(data, id) { data.receivedBy(id).mapNotNull(data.entries::get) }
    Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (me == null || (memoryId != null && own.isEmpty())) {
            Text(stringResource(R.string.shared_memory_missing))
            return@Column
        }
        Text(assistantLabel(data, id), style = MaterialTheme.typography.titleMedium)
        if (memoryId == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                R.string.shared_memory_owned to own.size,
                R.string.shared_memory_joined to myLibraries.size,
                R.string.shared_memory_received to received.size,
            ).forEachIndexed { index, (label, size) ->
                FilterChip(tab == index, { tab = index }, modifier = Modifier.testTag("share_tab_$index"),
                    label = { Text(stringResource(label) + " · " + size) })
            }
        }
        if (tab == 0 && chosen.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(onClick = { pick(SharingTarget.Grants(chosen)) }) {
                Text(stringResource(R.string.shared_memory_select, chosen.size))
            }
            AppTextButton(onClick = { selected = emptySet() }) { Text(stringResource(R.string.shared_memory_clear)) }
        }
        androidx.compose.runtime.key(tab) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item("hint", "hint") {
                    if (tab != 0 && !me.active) Hint(stringResource(R.string.shared_memory_inactive_hint))
                    Hint(stringResource(when (tab) {
                        0 -> R.string.shared_memory_eligible_hint
                        1 -> R.string.shared_memory_intro
                        else -> R.string.shared_memory_received_hint
                    }))
                    if (data.libraries.isEmpty()) {
                        AppButton(onClick = create) { Text(stringResource(R.string.shared_memory_create)) }
                    } else if (tab == 1) {
                        AppButton(onClick = { pick(SharingTarget.Memberships(id)) }) {
                            Text(stringResource(R.string.shared_memory_select_libs))
                        }
                    }
                }
                when (tab) {
                    0 -> {
                        if (own.isEmpty()) item("empty", "notice") { Hint(stringResource(R.string.shared_memory_no_entries)) }
                        items(own, key = { it.id }, contentType = { "entry" }) { entry ->
                            val granted = data.grantsFor(entry.id)
                            val recipients = data.recipientsOf(entry)
                            val pending = granted.filterNot { data.isApproved(it, entry) }
                            EntryCard(data, entry, selected = if (memoryId == null && data.libraries.isNotEmpty()) ({ entry.id in selected }) else null,
                                onSelect = { selected = if (entry.id in selected) selected - entry.id else selected + entry.id }) {
                                if (granted.isEmpty()) Hint(stringResource(R.string.shared_memory_private))
                                else {
                                    Hint(granted.joinToString(" · ") { it.name }, MaterialTheme.colorScheme.primary)
                                    if (pending.isNotEmpty()) Hint(
                                        stringResource(R.string.shared_memory_pending) + " · " + pending.joinToString { it.name },
                                        MaterialTheme.colorScheme.error,
                                    )
                                    if (recipients.isNotEmpty()) Hint(stringResource(R.string.shared_memory_readers,
                                        recipients.map { assistantLabel(data, it) }.joinToString()))
                                }
                                if (data.libraries.isNotEmpty()) FlowRow {
                                    val target = SharingTarget.Grants(listOf(entry))
                                    AppTextButton(onClick = { pick(target) }) { Text(stringResource(R.string.shared_memory_manage_grants)) }
                                    if (granted.isNotEmpty()) AppTextButton(onClick = {
                                        review(data.change(target, granted.associate { it.id to false }))
                                    }) { Text(stringResource(R.string.shared_memory_revoke_all)) }
                                }
                            }
                        }
                    }
                    1 -> items(myLibraries, key = { it.id }, contentType = { "library" }) { library ->
                        Card(Modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
                            Column(Modifier.padding(16.dp)) {
                                Text(library.name, style = MaterialTheme.typography.titleMedium)
                                Hint(memberNames(data, library))
                                AppTextButton(onClick = { review(SharingChange(data, data.replace(library.withMember(id, false)))) }) {
                                    Text(stringResource(R.string.shared_memory_leave))
                                }
                            }
                        }
                    }
                    else -> {
                        if (received.isEmpty()) item("empty", "notice") { Hint(stringResource(R.string.shared_memory_no_entries)) }
                        items(received, key = { it.id }, contentType = { "entry" }) { entry ->
                            EntryCard(data, entry) {
                                val via = data.grantsFor(entry.id).filter { id in it.members && data.isApproved(it, entry) }
                                    .joinToString { it.name }
                                Hint(stringResource(R.string.shared_memory_via, via), MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                item("manage", "manage") {
                    AppTextButton(onClick = { nav.navigate(Screen.SharedMemories()) }) {
                        Text(stringResource(R.string.shared_memory_manage_libs))
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryCard(
    data: SharedMemoryCatalog,
    entry: ShareableMemory,
    selected: (() -> Boolean)? = null,
    onSelect: () -> Unit = {},
    actions: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth(), colors = CustomColors.cardColorsOnSurfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (selected != null) {
                ChoiceRow(
                    title = stringResource(R.string.shared_memory_source, assistantLabel(data, entry.sourceId)),
                    detail = "#${entry.publicId}",
                    state = androidx.compose.ui.state.ToggleableState(selected()),
                    onToggle = onSelect,
                )
            } else Hint(stringResource(R.string.shared_memory_source, assistantLabel(data, entry.sourceId)) + " · #${entry.publicId}")
            EntryText(entry)
            actions()
        }
    }
}

@Composable
internal fun EntryText(entry: ShareableMemory) {
    if (entry.description.isNotBlank()) Text(entry.description, style = MaterialTheme.typography.titleSmall)
    Text(entry.content, style = MaterialTheme.typography.bodyMedium)
    if (entry.aliases.isNotEmpty()) {
        Hint(stringResource(R.string.assistant_page_memory_aliases_label) + " · " + entry.aliases.joinToString())
    }
}

@Composable
internal fun Hint(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}

@Composable
internal fun assistantLabel(data: SharedMemoryCatalog, id: String): String {
    val person = data.assistants[id]
    val name = person?.name.orEmpty().ifBlank { stringResource(R.string.assistant_page_default_assistant) }
    val ambiguous = person?.name.isNullOrBlank() || name in data.duplicateNames
    val label = if (ambiguous) "$name · ${id.take(8)}…${id.takeLast(4)}" else name
    return if (person?.active == false) "$label · " + stringResource(R.string.shared_memory_inactive) else label
}

@Composable
internal fun memberNames(data: SharedMemoryCatalog, library: LibrarySelection): String =
    if (library.members.isEmpty()) stringResource(R.string.shared_memory_no_members)
    else library.members.map { assistantLabel(data, it) }.joinToString(" · ")
