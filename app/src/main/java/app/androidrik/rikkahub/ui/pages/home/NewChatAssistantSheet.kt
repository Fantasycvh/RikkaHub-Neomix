package app.androidrik.rikkahub.ui.pages.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.ui.components.ui.AppModalBottomSheet
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Users
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Tick02

/** IM 模式新建会话前选择助手（可附带「新建群聊」入口）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewChatAssistantSheet(
    settings: Settings,
    onSelect: (Assistant) -> Unit,
    onCreateGroup: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var selectedTagIds by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(settings.assistantTags) {
        val validIds = settings.assistantTags.map { it.id.toString() }.toSet()
        if (selectedTagIds.any { it !in validIds }) {
            selectedTagIds = selectedTagIds.filter { it in validIds }
        }
    }
    val assistants = remember(settings.assistants, settings.assistantId, selectedTagIds) {
        val (current, others) = settings.assistants
            .filterByTags(selectedTagIds)
            .partition { it.id == settings.assistantId }
        current + others
    }

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp),
        ) {
            Text(
                text = stringResource(R.string.home_page_choose_assistant),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            )
            if (onCreateGroup != null && settings.assistants.size >= 2) {
                Surface(
                    onClick = {
                        scope.launch { sheetState.hide() }.invokeOnCompletion { onCreateGroup() }
                    },
                    shape = appSkinRoundedShape(14f),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    ListItem(
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.group_chats_create),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingContent = {
                            Icon(Lucide.Users, contentDescription = null)
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            headlineColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            leadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    )
                }
            }
            if (settings.assistantTags.isNotEmpty()) {
                AssistantTagFilter(
                    settings = settings,
                    selectedTagIds = selectedTagIds,
                    onChange = { selectedTagIds = it },
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(assistants, key = { it.id }) { assistant ->
                    val current = assistant.id == settings.assistantId
                    val name = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) }
                    val model = settings.findModelById(assistant.chatModelId ?: settings.chatModelId)
                    val rowShape = appSkinRoundedShape(14f)
                    Surface(
                        onClick = {
                            scope.launch { sheetState.hide() }.invokeOnCompletion { onSelect(assistant) }
                        },
                        shape = rowShape,
                        color = if (current) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .animateItem(),
                    ) {
                        ListItem(
                            headlineContent = {
                                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = model?.let {
                                { Text(it.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            },
                            leadingContent = {
                                UIAvatar(
                                    name = name,
                                    value = assistant.avatar,
                                    shape = assistant.homeAvatarShape(),
                                    onClick = {
                                        scope.launch { sheetState.hide() }.invokeOnCompletion { onSelect(assistant) }
                                    },
                                    modifier = Modifier.size(40.dp),
                                )
                            },
                            trailingContent = if (current) {
                                { Icon(HugeIcons.Tick02, contentDescription = null) }
                            } else {
                                null
                            },
                            colors = ListItemDefaults.colors(
                                containerColor = if (current) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}
