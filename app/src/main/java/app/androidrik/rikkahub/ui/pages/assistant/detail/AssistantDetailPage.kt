package app.androidrik.rikkahub.ui.pages.assistant.detail

import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Book02
import me.rerere.hugeicons.stroke.BookOpen01
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Code
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.Message02
import me.rerere.hugeicons.stroke.PencilEdit01
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Wrench01
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.datastore.Settings
import app.androidrik.rikkahub.data.datastore.findModelById
import app.androidrik.rikkahub.data.db.entity.WorkspaceEntity
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.data.model.Avatar
import app.androidrik.rikkahub.data.model.ChromeStyle
import app.androidrik.rikkahub.data.model.MemoryMode
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.AppButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppSkinListItemIcon
import app.androidrik.rikkahub.ui.components.ui.AppTextButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupIcon
import app.androidrik.rikkahub.ui.components.ui.CardGroupValueChip
import app.androidrik.rikkahub.ui.components.ui.UIAvatar
import app.androidrik.rikkahub.ui.components.ui.appSkinPagePadding
import app.androidrik.rikkahub.ui.components.ui.appSkinRoundedShape
import app.androidrik.rikkahub.ui.components.ui.appSkinSectionSpacing
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalSettings
import app.androidrik.rikkahub.ui.hooks.heroAnimation
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.ui.theme.LocalComponentStyle
import app.androidrik.rikkahub.utils.plus
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

internal data class AssistantDetailSummaries(
    val customModelName: String?,
    val promptLength: Int,
    val regexCount: Int,
    val requestOverrideCount: Int,
    val boundMcpCount: Int,
    val localToolCount: Int,
    val workspaceName: String?,
    val imageMaxPerCall: Int,
    val imageTimeoutSeconds: Int,
    val knowledgeBaseCount: Int,
    val extensionBindingCount: Int,
    val memoryEnabled: Boolean,
    val memoryUseGlobal: Boolean,
    val memoryMode: MemoryMode,
)

internal fun resolveAssistantDetailSummaries(
    assistant: Assistant,
    settings: Settings,
    workspaces: List<WorkspaceEntity>,
): AssistantDetailSummaries {
    val customModel = assistant.chatModelId?.let { settings.findModelById(it) }
    val customModelName = customModel?.displayName?.takeIf { it.isNotBlank() }
        ?: customModel?.modelId?.takeIf { it.isNotBlank() }
    val workspaceName = assistant.workspaceId?.let { wsId ->
        workspaces.firstOrNull { it.id == wsId.toString() }?.name?.takeIf { it.isNotBlank() }
    }
    return AssistantDetailSummaries(
        customModelName = customModelName,
        promptLength = assistant.systemPrompt.length,
        regexCount = assistant.regexes.size,
        requestOverrideCount = assistant.customHeaders.size + assistant.customBodies.size,
        boundMcpCount = assistant.mcpServers.size,
        localToolCount = assistant.localTools.size +
            (if (assistant.workspaceId != null) 1 else 0) +
            (if (assistant.enableWebSearch) 1 else 0),
        workspaceName = workspaceName,
        imageMaxPerCall = assistant.imageToolSettings.maxImagesPerCall,
        imageTimeoutSeconds = assistant.imageToolSettings.timeoutSeconds,
        knowledgeBaseCount = assistant.enabledKnowledgeBaseIds.size,
        extensionBindingCount = assistant.modeInjectionIds.size +
            assistant.promptPresetIds.size +
            assistant.lorebookIds.size +
            assistant.enabledSkills.size +
            assistant.quickMessageIds.size,
        memoryEnabled = assistant.enableMemory,
        memoryUseGlobal = assistant.useGlobalMemory,
        memoryMode = assistant.memoryMode,
    )
}

private enum class AssistantIconTone {
    PRIMARY,
    SECONDARY,
    TERTIARY,
}

@Composable
private fun AssistantDetailIcon(
    icon: ImageVector,
    tone: AssistantIconTone,
) {
    val chrome = LocalComponentStyle.current.chrome
    if (chrome == ChromeStyle.MINIMAL || chrome == ChromeStyle.ENGINEERING) {
        AppSkinListItemIcon(icon, null)
    } else {
        val scheme = MaterialTheme.colorScheme
        val (container, content) = when (tone) {
            AssistantIconTone.PRIMARY -> scheme.primaryContainer to scheme.onPrimaryContainer
            AssistantIconTone.SECONDARY -> scheme.secondaryContainer to scheme.onSecondaryContainer
            AssistantIconTone.TERTIARY -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        }
        CardGroupIcon(
            icon = icon,
            containerColor = container,
            contentColor = content,
        )
    }
}

@Composable
fun AssistantDetailPage(id: String) {
    val vm: AssistantDetailVM = koinViewModel(
        parameters = {
            parametersOf(id)
        }
    )
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val workspaces by vm.workspaces.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showRenameDialog by rememberSaveable { mutableStateOf(false) }

    val summaries = remember(assistant, settings, workspaces) {
        resolveAssistantDetailSummaries(assistant, settings, workspaces)
    }

    GlassTopBarScaffold(
        displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(
                        text = assistant.name.ifBlank {
                            stringResource(R.string.assistant_page_default_assistant)
                        },
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors)
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + appSkinPagePadding(),
            verticalArrangement = Arrangement.spacedBy(appSkinSectionSpacing()),
        ) {
            item(key = "header") {
                AssistantHeader(
                    assistant = assistant,
                    onAvatarUpdate = { vm.updateAvatar(it) },
                    onRenameClick = { showRenameDialog = true },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp)
                )
            }

            item(key = "group_identity") {
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.assistant_detail_group_identity)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.AssistantBasic(id)) },
                        leadingContent = { AssistantDetailIcon(HugeIcons.Settings03, AssistantIconTone.PRIMARY) },
                        supportingContent = { Text(stringResource(R.string.assistant_detail_basic_desc)) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_tab_basic)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = summaries.customModelName
                                    ?: stringResource(R.string.assistant_detail_summary_follow_global),
                                emphasized = summaries.customModelName != null,
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.AssistantPrompt(id)) },
                        leadingContent = { AssistantDetailIcon(HugeIcons.Message02, AssistantIconTone.SECONDARY) },
                        supportingContent = { Text(stringResource(R.string.assistant_detail_prompt_desc)) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_tab_prompt)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = if (summaries.promptLength > 0) {
                                    stringResource(R.string.assistant_detail_summary_prompt_chars, summaries.promptLength)
                                } else {
                                    stringResource(R.string.setting_page_summary_none)
                                },
                                emphasized = summaries.promptLength > 0,
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.AssistantRequest(id)) },
                        leadingContent = { AssistantDetailIcon(HugeIcons.Code, AssistantIconTone.TERTIARY) },
                        supportingContent = { Text(stringResource(R.string.assistant_detail_request_desc)) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_tab_request)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = if (summaries.requestOverrideCount > 0) {
                                    stringResource(R.string.setting_page_summary_count, summaries.requestOverrideCount)
                                } else {
                                    stringResource(R.string.setting_page_summary_none)
                                },
                                emphasized = summaries.requestOverrideCount > 0,
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                    )
                }
            }

            item(key = "group_capabilities") {
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    title = { Text(stringResource(R.string.assistant_detail_group_capabilities)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.AssistantMcp(id)) },
                        leadingContent = { AssistantDetailIcon(HugeIcons.Wrench01, AssistantIconTone.PRIMARY) },
                        supportingContent = { Text(stringResource(R.string.assistant_detail_mcp_desc)) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_tab_mcp)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = if (summaries.boundMcpCount > 0) {
                                    stringResource(R.string.setting_page_summary_enabled_count, summaries.boundMcpCount)
                                } else {
                                    stringResource(R.string.setting_page_summary_none)
                                },
                                emphasized = summaries.boundMcpCount > 0,
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.AssistantLocalTool(id)) },
                        leadingContent = { AssistantDetailIcon(HugeIcons.BookOpen01, AssistantIconTone.SECONDARY) },
                        supportingContent = { Text(stringResource(R.string.assistant_detail_local_tools_desc)) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_tab_local_tools)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = summaries.workspaceName
                                    ?: if (summaries.localToolCount > 0) {
                                        stringResource(R.string.setting_page_summary_count, summaries.localToolCount)
                                    } else {
                                        stringResource(R.string.setting_page_summary_none)
                                    },
                                emphasized = summaries.workspaceName != null || summaries.localToolCount > 0,
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.AssistantImage(id)) },
                        leadingContent = { AssistantDetailIcon(HugeIcons.Image02, AssistantIconTone.TERTIARY) },
                        supportingContent = { Text(stringResource(R.string.assistant_detail_image_desc)) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_tab_image)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = stringResource(
                                    R.string.assistant_detail_summary_image_limits,
                                    summaries.imageMaxPerCall,
                                    summaries.imageTimeoutSeconds,
                                ),
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.AssistantKnowledgeBase(id)) },
                        leadingContent = { AssistantDetailIcon(HugeIcons.Book02, AssistantIconTone.PRIMARY) },
                        supportingContent = { Text(stringResource(R.string.assistant_detail_kb_desc)) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_tab_knowledge_base)) },
                        trailingValue = {
                            CardGroupValueChip(
                                text = if (summaries.knowledgeBaseCount > 0) {
                                    stringResource(R.string.setting_page_summary_count, summaries.knowledgeBaseCount)
                                } else {
                                    stringResource(R.string.setting_page_summary_none)
                                },
                                emphasized = summaries.knowledgeBaseCount > 0,
                            )
                        },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                    )
                }
            }

            item(key = "group_advanced") {
                var advancedExpanded by rememberSaveable { mutableStateOf(false) }
                val advancedTitle = stringResource(R.string.assistant_detail_group_advanced)
                CardGroup(
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    advancedGroup(
                        title = advancedTitle,
                        expanded = advancedExpanded,
                        onToggle = { advancedExpanded = it },
                    ) {
                        item(
                            onClick = { navController.navigate(Screen.AssistantInjections(id)) },
                            leadingContent = { AssistantDetailIcon(HugeIcons.Puzzle, AssistantIconTone.SECONDARY) },
                            supportingContent = { Text(stringResource(R.string.assistant_detail_extensions_desc)) },
                            headlineContent = { Text(stringResource(R.string.assistant_page_tab_extensions)) },
                            trailingValue = {
                                CardGroupValueChip(
                                    text = if (summaries.extensionBindingCount > 0) {
                                        stringResource(R.string.setting_page_summary_count, summaries.extensionBindingCount)
                                    } else {
                                        stringResource(R.string.setting_page_summary_none)
                                    },
                                    emphasized = summaries.extensionBindingCount > 0,
                                )
                            },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                        )
                        item(
                            onClick = { navController.navigate(Screen.AssistantMemory(id)) },
                            leadingContent = { AssistantDetailIcon(HugeIcons.Brain02, AssistantIconTone.TERTIARY) },
                            supportingContent = { Text(stringResource(R.string.assistant_detail_memory_desc)) },
                            headlineContent = { Text(stringResource(R.string.assistant_page_tab_memory)) },
                            trailingValue = {
                                CardGroupValueChip(
                                    text = if (summaries.memoryEnabled) {
                                        stringResource(
                                            if (summaries.memoryUseGlobal) {
                                                R.string.assistant_detail_summary_memory_global
                                            } else {
                                                R.string.assistant_detail_summary_memory_isolated
                                            }
                                        )
                                    } else {
                                        stringResource(R.string.setting_page_summary_none)
                                    },
                                    emphasized = summaries.memoryEnabled,
                                )
                            },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, null) },
                        )
                    }
                }
            }

            item(key = "scope_note") {
                Text(
                    text = stringResource(R.string.assistant_detail_scope_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
        }
    }

    if (showRenameDialog) {
        AssistantRenameDialog(
            initialName = assistant.name,
            onConfirm = { newName ->
                vm.updateName(newName)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false },
        )
    }
}

@Composable
private fun AssistantHeader(
    assistant: Assistant,
    onAvatarUpdate: (Avatar) -> Unit,
    onRenameClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        UIAvatar(
            value = assistant.avatar,
            name = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) },
            onUpdate = onAvatarUpdate,
            modifier = Modifier
                .size(100.dp)
                .heroAnimation("assistant_${assistant.id}")
        )

        Row(
            modifier = Modifier
                .clip(appSkinRoundedShape(12f))
                .clickable(onClick = onRenameClick)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) },
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = HugeIcons.PencilEdit01,
                contentDescription = stringResource(R.string.assistant_detail_rename_action),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }

        if (assistant.systemPrompt.isNotBlank()) {
            Text(
                text = assistant.systemPrompt.take(100) + if (assistant.systemPrompt.length > 100) "..." else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AssistantRenameDialog(
    initialName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val renameState = rememberTextFieldState(initialText = initialName)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.assistant_detail_rename_title)) },
        text = {
            AppOutlinedTextField(
                state = renameState,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.assistant_detail_rename_hint)) },
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        },
        confirmButton = {
            AppButton(
                onClick = { onConfirm(renameState.text.toString().trim()) },
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            AppTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
