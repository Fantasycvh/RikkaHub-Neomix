package app.androidrik.rikkahub.ui.pages.setting.scheduled

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
import app.androidrik.rikkahub.data.scheduled.FollowUpTaskEntry
import app.androidrik.rikkahub.data.scheduled.FollowUpStatus
import app.androidrik.rikkahub.data.scheduled.followUpAgenda
import app.androidrik.rikkahub.data.scheduled.followUpStatus
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import app.androidrik.rikkahub.data.scheduled.memoryFollowUp
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.db.entity.TaskRunStatus
import app.androidrik.rikkahub.data.scheduled.SchedulePayload
import app.androidrik.rikkahub.service.KeepAliveService
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.FormItem
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.rikkahub.utils.NotificationUtil
import app.androidrik.rikkahub.Screen
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Delete01
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import org.koin.androidx.compose.koinViewModel

@Composable
fun ScheduledTasksPage(vm: ScheduledTasksVM = koinViewModel()) {
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val conversationTitles by vm.conversationTitles.collectAsStateWithLifecycle()
    val assistantNames by vm.assistantNames.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    // 删除是永久的（任务 + 排程），列表里点一下垃圾桶就删太容易误触，先弹确认
    var pendingDelete by remember { mutableStateOf<ScheduledTaskEntity?>(null) }
    var followUpOnly by rememberSaveable { mutableStateOf(false) }
    var agenda by rememberSaveable { mutableStateOf(false) }
    var assistantFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var statusFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val followUps = tasks.map(FollowUpTaskEntry::from).filter { it.binding != null }
    val groups = if (followUpOnly) followUpAgenda(tasks, assistantFilter, statusFilter?.let(FollowUpStatus::valueOf)) else emptyMap()
    val visibleTasks = if (followUpOnly) groups.values.flatten().map { it.task } else tasks

    GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.scheduled_task_page_title)) },
                navigationIcon = { BackButton() },
                actions = {
                    IconButton(onClick = { navController.navigate(Screen.SettingScheduledTaskCreate()) }) {
                        Icon(HugeIcons.Add01, contentDescription = stringResource(R.string.scheduled_task_create))
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            // 曲面屏/新装机的常见坑：通知权限没给，任务跑了但用户完全无感。
            // 三种可探测的前置状态在回到页面时刷新（组合期直读函数不会因授权返回而重组），
            // 否则授权回来提示仍挂着；ROM 自启动管理无法程序探测，保持常驻。
            val context = LocalContext.current
            var notifGranted by remember {
                mutableStateOf(NotificationUtil.hasNotificationPermission(context))
            }
            var batteryIgnored by remember {
                mutableStateOf(KeepAliveService.isIgnoringBatteryOptimizations(context))
            }
            var keepAliveEnabled by remember { mutableStateOf(KeepAliveService.isEnabled(context)) }
            LifecycleResumeEffect(Unit) {
                notifGranted = NotificationUtil.hasNotificationPermission(context)
                batteryIgnored = KeepAliveService.isIgnoringBatteryOptimizations(context)
                keepAliveEnabled = KeepAliveService.isEnabled(context)
                onPauseOrDispose { }
            }
            if (!notifGranted) {
                TaskPermissionHint(
                    text = stringResource(R.string.scheduled_task_notif_permission_hint),
                    action = stringResource(R.string.scheduled_task_notif_permission_action),
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    },
                )
            }
            // 准点性的两个前置：电池优化白名单 + 国产 ROM 的「应用启动管理」。
            // 真机实测（OnePlus/ColorOS 15）：即使闹钟精确投递，ROM 的 OplusAppStartupManager
            // 也会 `prevent start ... by broadcast system[alarmManger]`——必须让用户把本应用
            // 加进「允许自启动 / 允许后台活动」，App 侧无法代劳。
            if (!batteryIgnored) {
                TaskPermissionHint(
                    text = stringResource(R.string.scheduled_task_battery_hint),
                    action = stringResource(R.string.scheduled_task_battery_action),
                    onClick = {
                        runCatching { context.startActivity(KeepAliveService.batteryOptimizationIntent(context)) }
                    },
                )
            }
            // 保活开关：这台 ROM 的「应用启动管理」会丢弃后台广播/启动（§6.2.1 实测
            // SKIPPED ... reason: oplus startup），而进程常驻时闹钟广播能正常投递——真机上
            // 「开着保活 + 熄屏」是唯一验证通过的组合，所以这里一定要提示。
            if (!keepAliveEnabled) {
                TaskPermissionHint(
                    text = stringResource(R.string.scheduled_task_keepalive_hint),
                    action = stringResource(R.string.scheduled_task_keepalive_action),
                    onClick = {
                        KeepAliveService.setEnabled(context, true)
                        KeepAliveService.start(context)
                        keepAliveEnabled = true
                    },
                )
            }
            val romBrand = remember { (Build.MANUFACTURER + " " + Build.BRAND).lowercase() }
            val isOplus = remember(romBrand) {
                romBrand.contains("oppo") || romBrand.contains("oneplus") || romBrand.contains("realme")
            }
            val isAggressiveRom = remember(romBrand) {
                isOplus || listOf(
                    "xiaomi", "redmi", "vivo", "iqoo", "huawei", "honor", "meizu", "samsung",
                ).any { romBrand.contains(it) }
            }
            if (isAggressiveRom) {
                TaskPermissionHint(
                    text = stringResource(R.string.scheduled_task_rom_hint),
                    action = stringResource(R.string.scheduled_task_rom_action),
                    onClick = {
                        // ColorOS/realme UI 有专门的应用启动管理页；其它 ROM 退到应用详情页
                        val opened = isOplus && runCatching {
                            context.startActivity(
                                Intent(OPLUS_STARTUP_ACTION)
                                    .setComponent(ComponentName(OPLUS_STARTUP_PACKAGE, OPLUS_STARTUP_ACTIVITY))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                            true
                        }.getOrDefault(false)
                        if (!opened) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                        .setData(Uri.parse("package:${context.packageName}")),
                                )
                            }
                        }
                    },
                )
            }
            if (tasks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.scheduled_task_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalContentColor.current.copy(alpha = 0.6f),
                    )
                }
            }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!followUpOnly, { followUpOnly = false }, label = {
                        Text(stringResource(R.string.scheduled_filter_all_tasks, tasks.size))
                    })
                    FilterChip(followUpOnly, { followUpOnly = true }, label = {
                        Text(stringResource(R.string.scheduled_filter_followups, followUps.size))
                    })
                }
                if (followUpOnly) {
                    FollowUpLimitsPanel(LocalSettings.current.followUpLimits, vm::updateFollowUpLimits)
                    Text(
                        stringResource(
                            R.string.scheduled_followup_summary,
                            followUps.count { it.task.enabled },
                            followUps.count { followUpStatus(it.task) == FollowUpStatus.PAUSED },
                            followUps.count { followUpStatus(it.task) == FollowUpStatus.ASKED },
                        )
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(assistantFilter == null, { assistantFilter = null }, label = { Text(stringResource(R.string.scheduled_filter_all_assistants)) })
                        followUps.map { requireNotNull(it.binding).assistantId }.distinct().forEach { id ->
                            FilterChip(assistantFilter == id, { assistantFilter = id }, label = {
                                Text(assistantNames[id] ?: stringResource(R.string.scheduled_filter_deleted_assistant))
                            })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(statusFilter == null, { statusFilter = null }, label = { Text(stringResource(R.string.scheduled_filter_all_status)) })
                        FollowUpStatus.entries.forEach { status -> FilterChip(statusFilter == status.name,
                            { statusFilter = status.name }, label = { Text(followUpStatusText(status)) }) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!agenda, { agenda = false }, label = { Text(stringResource(R.string.scheduled_view_list)) })
                        FilterChip(agenda, { agenda = true }, label = { Text(stringResource(R.string.scheduled_view_agenda)) })
                    }
                    Text(
                        stringResource(R.string.scheduled_agenda_note),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (visibleTasks.isEmpty()) Text(stringResource(R.string.scheduled_followup_empty))
                }
            }
            CardGroup(
                // 曲面屏两侧的曲率区会吃掉贴边内容，比其它设置页的 8dp 再宽一档
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                visibleTasks.forEachIndexed { index, task ->
                    val entry = FollowUpTaskEntry.from(task)
                    if (followUpOnly && agenda) {
                        val date = Instant.ofEpochMilli(task.nextRunAt).atZone(ZoneId.systemDefault()).toLocalDate()
                        val previous = visibleTasks.getOrNull(index - 1)?.let { Instant.ofEpochMilli(it.nextRunAt).atZone(ZoneId.systemDefault()).toLocalDate() }
                        if (date != previous) item(headlineContent = { Text(date.toString(), style = MaterialTheme.typography.titleMedium) })
                    }
                    item(
                        onClick = {
                            navController.navigate(Screen.SettingScheduledTaskDetail(task.id))
                        },
                        headlineContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(task.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                // 来源徽标（AI 管理任务 §三.4）：用户必须能一眼分出「这条不是我建的」
                                if (task.createdBy == ScheduledTaskEntity.CREATED_BY_AI) {
                                    Text(
                                        text = stringResource(R.string.scheduled_task_created_by_ai),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(start = 6.dp),
                                    )
                                }
                            }
                        },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = targetDescription(task, conversationTitles, assistantNames),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (entry.invalid) stringResource(R.string.scheduled_task_invalid_params) else scheduleDescription(task),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                                task.lastStatus?.takeIf { entry.binding == null }?.let { status ->
                                    Text(
                                        text = statusLabel(status),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LocalContentColor.current.copy(alpha = 0.6f),
                                    )
                                }
                                key(task.id) { FollowUpTaskActions(entry, vm) }
                            }
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (entry.binding?.policy == null && entry.binding?.natural == null) Switch(
                                    checked = task.enabled,
                                    onCheckedChange = { vm.setEnabled(task.id, it) },
                                    enabled = if (entry.invalid) task.enabled else entry.binding == null || task.lastRunAt == null,
                                )
                                IconButton(onClick = { pendingDelete = task }) {
                                    Icon(
                                        HugeIcons.Delete01,
                                        contentDescription = stringResource(R.string.delete),
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    pendingDelete?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.scheduled_task_delete_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.scheduled_task_delete_confirm_message))
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalContentColor.current.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.delete(task.id)
                        pendingDelete = null
                    },
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun scheduleDescription(task: ScheduledTaskEntity): String {
    val payload = SchedulePayload.decode(task.schedulePayload)
    val type = runCatching { ScheduleType.valueOf(task.scheduleType) }.getOrDefault(ScheduleType.DAILY)
    return when (type) {
        ScheduleType.ONCE ->
            stringResource(R.string.scheduled_task_type_once) + " · " + formatDateTime(payload.runAt)

        ScheduleType.DAILY -> {
            payload.randomWindow?.let { window ->
                return stringResource(
                    R.string.scheduled_task_random_daily_summary,
                    formatTime(window.startMinute / 60, window.startMinute % 60),
                    if (window.endMinute == 1440) "24:00" else formatTime(window.endMinute / 60, window.endMinute % 60),
                    window.slotsPerDay,
                )
            }
            // 多时段（P2）：展示全部时刻（去重升序），单时刻时与旧形态一致
            stringResource(R.string.scheduled_task_type_daily) + " · " +
                payload.dailyMinutes.joinToString(" / ") { formatTime(it / 60, it % 60) }
        }

        ScheduleType.WEEKLY ->
            stringResource(R.string.scheduled_task_type_weekly) + " · " +
                DayOfWeek.of(payload.dayOfWeek.coerceIn(1, 7)).getDisplayName(TextStyle.SHORT, Locale.getDefault()) +
                " " + formatTime(payload.hour, payload.minute)

        ScheduleType.MONTHLY ->
            stringResource(R.string.scheduled_task_type_monthly) + " · " +
                payload.dayOfMonth.coerceIn(1, 31) + " " + formatTime(payload.hour, payload.minute)

        ScheduleType.INTERVAL ->
            stringResource(R.string.scheduled_task_type_interval, payload.intervalMinutes)

        ScheduleType.CRON ->
            "CRON · " + payload.cronExpression.orEmpty().ifBlank { stringResource(R.string.scheduled_task_cron_missing) }
    }
}

private fun formatTime(hour: Int, minute: Int): String =
    String.format(Locale.getDefault(), "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

internal fun formatDateTime(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

@Composable
internal fun statusLabel(status: String): String = when (status) {
    TaskRunStatus.OK -> stringResource(R.string.scheduled_task_status_ok)
    TaskRunStatus.FAILED -> stringResource(R.string.scheduled_task_status_failed)
    TaskRunStatus.TIMEOUT -> stringResource(R.string.scheduled_task_status_timeout)
    TaskRunStatus.SKIPPED_MISSED -> stringResource(R.string.scheduled_task_status_skipped_missed)
    TaskRunStatus.TARGET_GONE -> stringResource(R.string.scheduled_task_status_target_gone)
    TaskRunStatus.ASSISTANT_GONE -> stringResource(R.string.scheduled_task_status_assistant_gone)
    // P0.5 取消态：复用子代理 run 已有的「已取消」文案（同一语义，不再新造 key）
    TaskRunStatus.CANCELLED -> stringResource(R.string.agent_run_status_cancelled)
    TaskRunStatus.FOLLOW_UP_STOPPED -> "已终止"
    else -> status
}

/**
 * 定时任务前置权限/白名单缺口的提示条：文案 + 一个直达系统设置的按钮。
 *
 * 三种缺口（通知权限、电池优化白名单、闹钟和提醒授权）都只是**降级**而不是"不能用"，
 * 所以不用弹窗打断，进页面就能看到一条可点掉的提示即可。
 */
@Composable
private fun TaskPermissionHint(
    text: String,
    action: String,
    onClick: () -> Unit,
) {
    FormItem(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        label = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        },
    ) {
        TextButton(onClick = onClick) { Text(action) }
    }
}

/** ColorOS / realme UI 的「应用启动管理」入口（真机 PJX110 上实测存在，见 OplusAppStartupManager）。 */
private const val OPLUS_STARTUP_ACTION = "com.oplus.battery.permission.startup.StartupAppListActivity"
private const val OPLUS_STARTUP_PACKAGE = "com.oplus.battery"
private const val OPLUS_STARTUP_ACTIVITY = "com.oplus.startupapp.view.StartupAppListActivity"
