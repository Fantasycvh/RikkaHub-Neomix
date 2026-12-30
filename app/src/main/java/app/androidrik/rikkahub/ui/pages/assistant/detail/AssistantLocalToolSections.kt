package app.androidrik.rikkahub.ui.pages.assistant.detail

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dokar.sonner.ToastType
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.Screen
import app.androidrik.rikkahub.data.ai.tools.local.LocalToolOption
import app.androidrik.rikkahub.data.ai.tools.local.PHONE_USE_BLOCKED_APPS
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.data.datastore.PhoneUseTargetMode
import app.androidrik.rikkahub.data.model.Assistant
import app.androidrik.rikkahub.phoneuse.PhoneUseManager
import app.androidrik.rikkahub.phoneuse.PhoneUseExperimentSetting
import app.androidrik.rikkahub.phoneuse.PhoneUseVirtualDisplays
import app.androidrik.rikkahub.phoneuse.isFloatingChatWindowOn
import app.androidrik.rikkahub.phoneuse.isPhoneUseCheckedInSystem
import app.androidrik.rikkahub.service.ChatService
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.settingAdvancedGroup
import app.androidrik.rikkahub.ui.components.ui.SettingScopeBadge
import app.androidrik.rikkahub.ui.components.ui.SettingScopeKind
import app.androidrik.rikkahub.ui.pages.setting.search.buildFoldHint
import androidx.compose.runtime.saveable.rememberSaveable
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionInfo
import app.androidrik.rikkahub.ui.components.ui.permission.PermissionManager
import app.androidrik.rikkahub.ui.components.ui.permission.rememberPermissionState
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.context.LocalToaster
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.hasUsageStatsPermission
import app.androidrik.rikkahub.utils.openAccessibilitySettings
import app.androidrik.rikkahub.utils.openUsageAccessSettings
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

@Composable
internal fun AssistantLocalToolContent(
    innerPadding: PaddingValues,
    assistant: Assistant,
    onUpdate: (Assistant) -> Unit
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val navController = LocalNavController.current
    val settingsStore: SettingsStore = koinInject()
    val phoneUseManager: PhoneUseManager = koinInject()
    val phoneUseServiceOn = phoneUseManager.controller.collectAsStateWithLifecycle().value != null
    // 系统设置里勾选着但服务没连上：被系统停掉了，要关掉重开。从系统设置回来时重新读
    var phoneUseCheckedInSystem by remember { mutableStateOf(isPhoneUseCheckedInSystem(context)) }
    LifecycleResumeEffect(Unit) {
        phoneUseCheckedInSystem = isPhoneUseCheckedInSystem(context)
        onPauseOrDispose {}
    }
    val phoneUseServiceStopped = !phoneUseServiceOn && phoneUseCheckedInSystem
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    var showPhoneUseBlockedApps by remember { mutableStateOf(false) }
    val phoneUseBlockedPackages = settings.displaySetting.phoneUseBlockedPackages
    val permissionRequiredText =
        stringResource(R.string.assistant_page_local_tools_screen_time_permission_required)
    val floatingWindowRequiredText =
        stringResource(R.string.assistant_page_local_tools_phone_use_floating_window_required)
    val enablePhoneUseServiceText =
        stringResource(R.string.assistant_page_local_tools_phone_use_enable_service)
    val restartPhoneUseServiceText =
        stringResource(R.string.assistant_page_local_tools_phone_use_restart_service)

    val calendarPermissionState = rememberPermissionState(
        permissions = setOf(
            PermissionInfo(
                permission = Manifest.permission.READ_CALENDAR,
                displayName = { Text(stringResource(R.string.permission_calendar_read)) },
                usage = { Text(stringResource(R.string.permission_calendar_read_desc)) },
                required = true
            ),
            PermissionInfo(
                permission = Manifest.permission.WRITE_CALENDAR,
                displayName = { Text(stringResource(R.string.permission_calendar_write)) },
                usage = { Text(stringResource(R.string.permission_calendar_write_desc)) },
                required = true
            ),
        )
    )
    PermissionManager(permissionState = calendarPermissionState)

    fun toggleLocalTool(option: LocalToolOption, enabled: Boolean) {
        // 没有悬浮窗就看不到 AI 在做什么、也不方便随时停下，先去把它打开，这次不开启工具
        if (enabled && option == LocalToolOption.PhoneUse &&
            !isFloatingChatWindowOn(context, settingsStore.settingsFlow.value)
        ) {
            toaster.show(message = floatingWindowRequiredText, type = ToastType.Warning)
            navController.navigate(Screen.SettingPreferencesNotification)
            return
        }
        // 无障碍服务还没开时带用户去系统设置，开关照常打开，开完服务就能用
        if (enabled && option == LocalToolOption.PhoneUse && !phoneUseServiceOn) {
            toaster.show(
                message = if (phoneUseServiceStopped) restartPhoneUseServiceText else enablePhoneUseServiceText,
                type = ToastType.Warning,
            )
            context.openAccessibilitySettings()
        }
        if (enabled && option == LocalToolOption.ScreenTime && !context.hasUsageStatsPermission()) {
            toaster.show(message = permissionRequiredText, type = ToastType.Warning)
            context.openUsageAccessSettings()
        }
        if (enabled && option == LocalToolOption.Calendar && !calendarPermissionState.allPermissionsGranted) {
            calendarPermissionState.requestPermissions()
            return
        }
        val newLocalTools = if (enabled) {
            assistant.localTools + option
        } else {
            assistant.localTools - option
        }
        onUpdate(assistant.copy(localTools = newLocalTools))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // imePadding 在 verticalScroll 之前（视口侧）：键盘弹起先收缩视口。
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(innerPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        var activeFold by rememberSaveable(assistant.id) { mutableStateOf<String?>(null) }

        val phoneUseEnabled = assistant.localTools.contains(LocalToolOption.PhoneUse)
        val expressionTools = listOf(
            LocalToolOption.Tts,
            LocalToolOption.JavascriptEngine,
            LocalToolOption.ChartDisplay,
            LocalToolOption.ScreenTime,
        )
        val planTools = listOf(LocalToolOption.TodoPlan, LocalToolOption.Goal)
        val taskApprovalsOn = listOf(
            assistant.taskCreateApproval,
            assistant.taskModifyApproval,
            assistant.taskDeleteApproval,
        ).count { it }

        val expressionTitle = stringResource(R.string.assistant_tools_fold_expression)
        val expressionHint = stringResource(
            R.string.assistant_fold_hint_on_ratio,
            expressionTools.count { it in assistant.localTools },
            expressionTools.size,
        )
        val planTitle = stringResource(R.string.assistant_tools_fold_plan_goal)
        val planHint = stringResource(
            R.string.assistant_fold_hint_on_ratio,
            planTools.count { it in assistant.localTools },
            planTools.size,
        )
        val taskFoldTitle = stringResource(R.string.assistant_tools_fold_task_manage)
        val taskFoldHint = if (assistant.taskManageEnabled) {
            stringResource(R.string.assistant_task_manage_hint_enabled, taskApprovalsOn)
        } else {
            stringResource(R.string.setting_page_summary_none)
        }
        val phoneAssistantTitle = stringResource(R.string.assistant_tools_fold_phone_assistant)
        val phoneAssistantHint = stringResource(
            R.string.assistant_fold_hint_on_ratio,
            (if (phoneUseEnabled) 1 else 0) + (if (phoneUseEnabled && assistant.phoneUseApproval) 1 else 0),
            2,
        )
        val phoneDeviceTitle = stringResource(R.string.assistant_tools_fold_phone_device)
        val phoneDeviceHint = buildFoldHint(
            tokens = listOf(
                stringResource(settings.displaySetting.phoneUseTargetMode.labelRes()),
                stringResource(R.string.assistant_page_local_tools_phone_use_blocked_apps_count, phoneUseBlockedPackages.size),
            ),
            fallback = phoneDeviceTitle,
        )

        Text(
            text = stringResource(R.string.assistant_local_tool_scope_intro),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        // 未折叠主区：4 个最直观的轻工具（时间信息、日历、剪贴板、询问用户）
        CardGroup {
            item(
                anchorId = "assistant.tool.time_info",
                headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_time_info_title)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_time_info_desc)) },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.TimeInfo),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.TimeInfo, it) },
                    )
                },
            )
            item(
                anchorId = "assistant.tool.calendar",
                headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_calendar_title)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_calendar_desc)) },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.Calendar),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.Calendar, it) },
                    )
                },
            )
            item(
                anchorId = "assistant.tool.clipboard",
                headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_clipboard_title)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_clipboard_desc)) },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.Clipboard),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.Clipboard, it) },
                    )
                },
            )
            item(
                anchorId = "assistant.tool.ask_user",
                headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_ask_user_title)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_ask_user_desc)) },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.AskUser),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.AskUser, it) },
                    )
                },
            )
        }

        // 助手级同级折叠（单开手风琴）
        CardGroup {
            localToolAssistantFoldItems(
                assistant = assistant,
                phoneUseEnabled = phoneUseEnabled,
                phoneUseServiceOn = phoneUseServiceOn,
                phoneUseServiceStopped = phoneUseServiceStopped,
                activeFold = activeFold,
                onActiveFoldChange = { activeFold = it },
                expressionTitle = expressionTitle,
                expressionHint = expressionHint,
                planTitle = planTitle,
                planHint = planHint,
                taskFoldTitle = taskFoldTitle,
                taskFoldHint = taskFoldHint,
                phoneAssistantTitle = phoneAssistantTitle,
                phoneAssistantHint = phoneAssistantHint,
                onToggleLocalTool = ::toggleLocalTool,
                onUpdate = onUpdate,
            )
        }

        // 独立作用域分组：设备级手机操控设置（所有助手共用，写 DisplaySetting，不受 phoneUseEnabled 限制）
        if (PhoneUseManager.isSupported) {
            CardGroup {
                settingAdvancedGroup(
                    title = phoneDeviceTitle,
                    hint = phoneDeviceHint,
                    foldId = "assistant.tools.phone_use_device",
                    expanded = activeFold == "assistant.tools.phone_use_device",
                    onToggle = { open -> activeFold = if (open) "assistant.tools.phone_use_device" else null },
                ) {
                    item(
                        anchorId = "assistant.tool.device_phone_target_mode",
                        headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_phone_use_target_title)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingScopeBadge(kind = SettingScopeKind.GLOBAL)
                                Text(
                                    text = stringResource(R.string.assistant_device_phone_scope_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                PhoneUseTargetModeSelector(
                                    mode = settings.displaySetting.phoneUseTargetMode,
                                    displayRunning = PhoneUseVirtualDisplays.current
                                        .collectAsStateWithLifecycle().value != null,
                                    onChange = { target ->
                                        coroutineScope.launch {
                                            settingsStore.update { current ->
                                                current.copy(
                                                    displaySetting = current.displaySetting.copy(
                                                        phoneUseTargetMode = target,
                                                    )
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        },
                    )
                    formItem {
                        PhoneUseExperimentSetting()
                    }
                    item(
                        anchorId = "assistant.tool.device_phone_intent",
                        headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_phone_use_intent_title)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.assistant_page_local_tools_phone_use_intent_desc))
                                SettingScopeBadge(kind = SettingScopeKind.GLOBAL)
                            }
                        },
                        trailingContent = {
                            Switch(
                                checked = settings.displaySetting.phoneUseIntentEnabled,
                                onCheckedChange = { enabled ->
                                    coroutineScope.launch {
                                        settingsStore.update { current ->
                                            current.copy(
                                                displaySetting = current.displaySetting.copy(
                                                    phoneUseIntentEnabled = enabled,
                                                )
                                            )
                                        }
                                    }
                                },
                            )
                        },
                    )
                    item(
                        anchorId = "assistant.tool.device_phone_blocked_apps",
                        onClick = { showPhoneUseBlockedApps = true },
                        headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_phone_use_blocked_apps_title)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.assistant_page_local_tools_phone_use_blocked_apps_desc))
                                SettingScopeBadge(kind = SettingScopeKind.GLOBAL)
                            }
                        },
                        trailingContent = {
                            Text(
                                text = stringResource(
                                    R.string.assistant_page_local_tools_phone_use_blocked_apps_count,
                                    phoneUseBlockedPackages.size,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
            }
        }
    }

    if (showPhoneUseBlockedApps) {
        PhoneUseBlockedAppsSheet(
            userBlocked = phoneUseBlockedPackages,
            onAdd = { packageName ->
                coroutineScope.launch {
                    settingsStore.update { current ->
                        current.copy(
                            displaySetting = current.displaySetting.copy(
                                phoneUseBlockedPackages = current.displaySetting.phoneUseBlockedPackages + packageName,
                            )
                        )
                    }
                }
            },
            onRemove = { packageName ->
                coroutineScope.launch {
                    settingsStore.update { current ->
                        current.copy(
                            displaySetting = current.displaySetting.copy(
                                phoneUseBlockedPackages = current.displaySetting.phoneUseBlockedPackages - packageName,
                            )
                        )
                    }
                }
            },
            onDismiss = { showPhoneUseBlockedApps = false },
        )
    }
}

private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

@Composable
private fun PhoneUseBlockedAppsSheet(
    userBlocked: Set<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    // 只允许完全展开：默认半展开 + 键盘弹起会把输入框压在 IME 下面
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.assistant_page_local_tools_phone_use_blocked_sheet_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.assistant_page_local_tools_phone_use_blocked_sheet_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppOutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        invalid = false
                    },
                    modifier = Modifier.weight(1f),
                    label = {
                        Text(stringResource(R.string.assistant_page_local_tools_phone_use_blocked_placeholder))
                    },
                    singleLine = true,
                    isError = invalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                )
                Button(
                    onClick = {
                        val packageName = input.trim()
                        if (!PACKAGE_NAME_REGEX.matches(packageName)) {
                            invalid = true
                            return@Button
                        }
                        onAdd(packageName)
                        input = ""
                        invalid = false
                    }
                ) {
                    Text(stringResource(R.string.assistant_page_local_tools_phone_use_blocked_add))
                }
            }
            if (invalid) {
                Text(
                    text = stringResource(R.string.assistant_page_local_tools_phone_use_blocked_invalid),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                text = stringResource(R.string.assistant_page_local_tools_phone_use_blocked_builtin),
                style = MaterialTheme.typography.labelLarge,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PHONE_USE_BLOCKED_APPS.sorted().forEach { packageName ->
                    Text(
                        text = packageName,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = stringResource(R.string.assistant_page_local_tools_phone_use_blocked_extra),
                style = MaterialTheme.typography.labelLarge,
            )
            if (userBlocked.isEmpty()) {
                Text(
                    text = stringResource(R.string.assistant_page_local_tools_phone_use_blocked_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                userBlocked.sorted().forEach { packageName ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = packageName,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        IconButton(onClick = { onRemove(packageName) }) {
                            Icon(
                                imageVector = HugeIcons.Delete01,
                                contentDescription = stringResource(
                                    R.string.assistant_page_local_tools_phone_use_blocked_remove
                                ),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Phone Use 操作目标三选一（design-phoneuse-target-mode.md §3.4）。
 *
 * 切换只影响下一轮：目标在每轮生成开始时冻结（`PhoneUseTurnBudget.pinDisplay`），
 * 因此有轮进行中时如实提示；轮进行中状态用 500ms 轮询进程级会话状态（精确到实际处理中）。
 */
@Composable
private fun PhoneUseTargetModeSelector(
    mode: PhoneUseTargetMode,
    displayRunning: Boolean,
    onChange: (PhoneUseTargetMode) -> Unit,
) {
    val chatService: ChatService = koinInject()
    var turnRunning by remember { mutableStateOf(false) }
    LaunchedEffect(chatService) {
        while (true) {
            turnRunning = chatService.isAnyTurnProcessing()
            delay(500)
        }
    }

    Text(
        text = stringResource(R.string.assistant_page_local_tools_phone_use_target_title),
        style = MaterialTheme.typography.labelLarge,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PhoneUseTargetMode.entries.forEach { option ->
            FilterChip(
                selected = mode == option,
                onClick = { if (mode != option) onChange(option) },
                label = { Text(stringResource(option.labelRes())) },
            )
        }
    }
    Text(
        text = stringResource(mode.descRes()),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (turnRunning) {
        Text(
            text = stringResource(R.string.assistant_page_local_tools_phone_use_target_next_turn),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (mode == PhoneUseTargetMode.DEVICE && displayRunning) {
        Text(
            text = stringResource(R.string.assistant_page_local_tools_phone_use_target_device_display_running),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

private fun PhoneUseTargetMode.labelRes(): Int = when (this) {
    PhoneUseTargetMode.AUTO -> R.string.assistant_page_local_tools_phone_use_target_auto
    PhoneUseTargetMode.DEVICE -> R.string.assistant_page_local_tools_phone_use_target_device
    PhoneUseTargetMode.VIRTUAL -> R.string.assistant_page_local_tools_phone_use_target_virtual
}

private fun PhoneUseTargetMode.descRes(): Int = when (this) {
    PhoneUseTargetMode.AUTO -> R.string.assistant_page_local_tools_phone_use_target_auto_desc
    PhoneUseTargetMode.DEVICE -> R.string.assistant_page_local_tools_phone_use_target_device_desc
    PhoneUseTargetMode.VIRTUAL -> R.string.assistant_page_local_tools_phone_use_target_virtual_desc
}
