package app.androidrik.rikkahub.ui.pages.setting.scheduled

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.androidrik.rikkahub.R
import app.androidrik.ai.provider.ModelType
import app.androidrik.rikkahub.data.ai.CronExpression
import app.androidrik.rikkahub.data.datastore.SettingsStore
import app.androidrik.rikkahub.ui.components.ai.ModelSelector
import app.androidrik.rikkahub.data.db.entity.MissPolicy
import app.androidrik.rikkahub.data.db.entity.ScheduleType
import app.androidrik.rikkahub.data.db.entity.ScheduledTaskEntity
import app.androidrik.rikkahub.data.ai.DeliverableChecker
import app.androidrik.rikkahub.data.files.SkillManager
import app.androidrik.rikkahub.data.scheduled.mediaGrant
import app.androidrik.rikkahub.data.scheduled.isMediaTemplate
import app.androidrik.rikkahub.data.scheduled.SchedulePayload
import app.androidrik.rikkahub.data.scheduled.ScheduledMediaAsset
import app.androidrik.rikkahub.data.scheduled.ScheduledMediaAssetStore
import app.androidrik.rikkahub.data.scheduled.ScheduledMediaOperation
import app.androidrik.rikkahub.utils.JsonInstant
import app.androidrik.rikkahub.ui.components.ai.CompletionPopup
import app.androidrik.rikkahub.ui.components.ai.applyTextCompletion
import app.androidrik.rikkahub.ui.components.ai.completion.SkillCompletionMode
import app.androidrik.rikkahub.ui.components.ai.completion.SkillCompletionProvider
import app.androidrik.rikkahub.ui.components.ai.rememberCompletionPopupState
import app.androidrik.rikkahub.ui.components.ui.FormItem
import app.androidrik.rikkahub.ui.components.ui.SegmentedPill
import org.koin.compose.koinInject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * 创建/详情两处共用的表单状态（docs/design/design-scheduled-ai-tasks.md §七）。
 *
 * 目标会话不在表单里：创建时由外层的选择器决定，详情页只读展示（执行锚点不可改）。
 */
@Stable
class ScheduledTaskFormState {
    var title by mutableStateOf("")
    val promptState = TextFieldState()
    var prompt: String
        get() = promptState.text.toString()
        set(value) {
            if (!promptState.text.contentEquals(value)) {
                promptState.setTextAndPlaceCursorAtEnd(value)
            }
        }
    var mediaTemplate by mutableStateOf(false)
    var authorizeMedia by mutableStateOf(false)
    var mediaModel by mutableStateOf<app.androidrik.rikkahub.data.media.MediaModelRef?>(null)
    var mediaCount by mutableIntStateOf(1)
    var mediaResolution by mutableStateOf<String?>(null)
    var mediaConfigurationFingerprint by mutableStateOf<String?>(null)

    /** 模板的生成操作：纯提示词 / 图片编辑 / 首帧视频。带素材的操作同时引用 [mediaAssets]。 */
    var mediaOperation by mutableStateOf(ScheduledMediaOperation.TEXT)

    /** 锁进授权的模板素材（应用私有目录里的副本，见 [ScheduledMediaAssetStore]）。 */
    var mediaAssets by mutableStateOf<List<ScheduledMediaAsset>>(emptyList())

    /**
     * 素材目录 id：编辑既有任务时是任务 id，新建表单时在第一次导素材时生成。
     * `null` = 这个表单还没有动过素材。
     */
    var mediaAssetDirId by mutableStateOf<String?>(null)
    var type by mutableStateOf(ScheduleType.DAILY)
    var randomDaily by mutableStateOf(false)
    var randomEndHourText by mutableStateOf("23")
    var randomEndMinuteText by mutableStateOf("0")
    var randomCountText by mutableStateOf("3")
    var randomAlgorithmVersion by mutableStateOf(1)
    var randomSeed by mutableStateOf(java.util.UUID.randomUUID().mostSignificantBits)
    private val activeRandom: Boolean get() = type == ScheduleType.DAILY && randomDaily
    private fun randomWindow(): app.androidrik.rikkahub.data.scheduled.RandomWindow? {
        if (!activeRandom) return null
        val h = hourText.toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val m = minuteText.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val eh = randomEndHourText.toIntOrNull()?.takeIf { it in 0..24 } ?: return null
        val em = randomEndMinuteText.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val count = randomCountText.toIntOrNull() ?: return null
        return app.androidrik.rikkahub.data.scheduled.RandomWindow(h * 60 + m, eh * 60 + em, count, randomSeed, randomAlgorithmVersion)
            .takeIf { runCatching { it.validate() }.isSuccess }
    }
    var hourText by mutableStateOf("8")
    var minuteText by mutableStateOf("0")
    var dayOfWeek by mutableIntStateOf(1)
    var dayOfMonthText by mutableStateOf("1")
    var intervalText by mutableStateOf("240")
    var runAtDate by mutableStateOf<LocalDate?>(null)
    var missPolicy by mutableStateOf(MissPolicy.RUN_LATE)
    var idleOnly by mutableStateOf(false)
    var withGoal by mutableStateOf(false)

    /** CRON 触发（批次 2）：五段表达式文本；保存闸门按 [cronValid] 拒非法值 */
    var cronText by mutableStateOf("")

    /** 任务级模型绑定（批次 2）：headless 执行覆盖助手绑定；null = 跟随 */
    var modelId by mutableStateOf<kotlin.uuid.Uuid?>(null)

    /** CRON 表达式当前是否可解析（实时校验，输入中就反馈） */
    val cronValid: Boolean
        get() = cronText.trim().let { it.isNotEmpty() && runCatching { CronExpression.parse(it) }.isSuccess }

    /** NEW_EACH_RUN 自动清理（§4.2）：保留最近 N 轮；0 = 关。文本态与「间隔」同一套数字键盘约定 */
    var keepLastText by mutableStateOf("0")

    /**
     * 交付物契约（purrcat A1，design-deliverable-gate.md §三.2）：**每行一个路径**（相对
     * workspace 根）。空 = 不设闸。保存时逐行 [DeliverableChecker.normalizeRelative] 校验，
     * 非法行（绝对路径/..）直接剔除——配置错误不阻断保存，闸门按剩余合法声明执行。
     */
    var deliverablesText by mutableStateOf("")

    fun deliverablesJson(): String? {
        val lines = deliverablesText.lines().mapNotNull(DeliverableChecker::normalizeRelative)
        if (lines.isEmpty()) return null
        return JsonInstant.encodeToString(lines)
    }

    /**
     * DAILY 多时段（P2）：主时刻之外的追加时刻（时,分 文本对，与主行同一套数字键盘约定）。
     * 空输入行（有键无值）不算合法时刻，保存时跳过；列表只在 DAILY 下渲染。
     */
    val extraTimes = mutableStateListOf<Pair<String, String>>()

    val dayOfMonth: Int? get() = dayOfMonthText.toIntOrNull()?.coerceIn(1, 31)
    val keepLast: Int? get() = keepLastText.toIntOrNull()?.coerceIn(0, 999)
    val hour: Int? get() = hourText.toIntOrNull()?.coerceIn(0, 23)
    val minute: Int? get() = minuteText.toIntOrNull()?.coerceIn(0, 59)
    val interval: Long? get() = intervalText.toLongOrNull()?.coerceAtLeast(15)

    private val parsedExtraMinutes: List<Int>?
        get() = extraTimes.map { (h, m) ->
            val hh = h.toIntOrNull()?.coerceIn(0, 23) ?: return null
            val mm = m.toIntOrNull()?.coerceIn(0, 59) ?: return null
            hh * 60 + mm
        }

    /** ONCE 需要 date + 时刻；其余类型只要求时刻/间隔字段可解析（多时段行同样必须可解析）；CRON 只要表达式合法 */
    val isValid: Boolean
        get() = title.isNotBlank() && prompt.isNotBlank() &&
            (type == ScheduleType.CRON || (hour != null && minute != null)) &&
            (type != ScheduleType.INTERVAL || interval != null) &&
            (type != ScheduleType.ONCE || runAtDate != null) &&
            (type != ScheduleType.DAILY || if (activeRandom) randomWindow() != null else parsedExtraMinutes != null) &&
            (type != ScheduleType.MONTHLY || dayOfMonth != null) &&
            (type != ScheduleType.CRON || cronValid) &&
            keepLast != null

    fun payload(): SchedulePayload = SchedulePayload(
        hour = hour ?: 8,
        minute = minute ?: 0,
        dayOfWeek = dayOfWeek,
        dayOfMonth = dayOfMonth ?: 1,
        intervalMinutes = interval ?: 240,
        runAt = runAtDate
            ?.atTime(hour ?: 8, minute ?: 0)
            ?.atZone(ZoneId.systemDefault())
            ?.toInstant()
            ?.toEpochMilli()
            ?: 0L,
        extraMinutesOfDay = if (type == ScheduleType.DAILY && !activeRandom) parsedExtraMinutes.orEmpty() else emptyList(),
        randomWindow = randomWindow(),
        cronExpression = if (type == ScheduleType.CRON) cronText.trim() else null,
    )

    fun loadFrom(entity: ScheduledTaskEntity) {
        val grant = entity.mediaGrant()
        mediaTemplate = entity.isMediaTemplate
        authorizeMedia = grant != null
        mediaModel = grant?.model
        mediaCount = grant?.params?.count ?: 1
        mediaResolution = grant?.params?.resolution
        mediaConfigurationFingerprint = grant?.configurationFingerprint
        mediaOperation = grant?.operation ?: ScheduledMediaOperation.TEXT
        mediaAssets = grant?.templateAssets.orEmpty()
        mediaAssetDirId = entity.id
        val payload = SchedulePayload.decode(entity.schedulePayload)
        randomDaily = payload.randomWindow != null
        payload.randomWindow?.let { window ->
            randomSeed = window.seed
            randomAlgorithmVersion = window.algorithmVersion
            randomEndHourText = (window.endMinute / 60).toString()
            randomEndMinuteText = (window.endMinute % 60).toString()
            randomCountText = window.slotsPerDay.toString()
        }
        title = entity.title
        prompt = entity.prompt
        promptState.undoState.clearHistory()
        type = runCatching { ScheduleType.valueOf(entity.scheduleType) }.getOrDefault(ScheduleType.DAILY)
        hourText = (payload.randomWindow?.startMinute?.div(60) ?: payload.hour).toString()
        minuteText = (payload.randomWindow?.startMinute?.rem(60) ?: payload.minute).toString()
        dayOfWeek = payload.dayOfWeek
        dayOfMonthText = payload.dayOfMonth.toString()
        intervalText = payload.intervalMinutes.toString()
        runAtDate = if (payload.runAt > 0) {
            Instant.ofEpochMilli(payload.runAt).atZone(ZoneId.systemDefault()).toLocalDate()
        } else {
            null
        }
        missPolicy = runCatching { MissPolicy.valueOf(entity.missPolicy) }.getOrDefault(MissPolicy.RUN_LATE)
        idleOnly = entity.idleOnly
        withGoal = entity.withGoal
        cronText = payload.cronExpression.orEmpty()
        modelId = entity.modelId?.let { runCatching { kotlin.uuid.Uuid.parse(it) }.getOrNull() }
        keepLastText = entity.keepLastConversations.toString()
        deliverablesText = entity.deliverables
            ?.let { raw -> runCatching { JsonInstant.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList()) }
            ?.joinToString("\n")
            .orEmpty()
        val primary = payload.hour * 60 + payload.minute
        extraTimes.clear()
        extraTimes.addAll(
            payload.extraMinutesOfDay
                .filter { it in 0..1439 && it != primary }
                .map { (it / 60).toString() to (it % 60).toString() }
        )
    }
}

@Composable
fun rememberScheduledTaskFormState(entity: ScheduledTaskEntity?): ScheduledTaskFormState =
    remember(entity?.id) { ScheduledTaskFormState().apply { entity?.let(::loadFrom) } }

/**
 * 表单字段主体（名称/提示词/周期/时刻/错过策略/idleOnly/附带长期目标）。
 * ONCE 的日期选择对话框内置；会话选择由外层负责（两处形态不同）。
 *
 * [withGoalAvailable]：目标会话写了长期目标（`Conversation.goal`）才显示「附带长期目标」开关
 * （目标语义 purrcat A4.2，§四/§六.2）——没写目标的会话开了开关也注入不了东西，索性不给开。
 * 开关隐藏时不动 state.withGoal：详情页里用户此前开过、后来清了目标，保存应保留原值而不是
 * 静默改写（执行层对 goal 为空本来就按普通 prompt 走，开关挂着无害）。
 */
@Composable
fun ScheduledTaskFormFields(
    state: ScheduledTaskFormState,
    withGoalAvailable: Boolean = false,
    /** NEW_EACH_RUN 才显示「保留最近 N 轮」清理行（§4.2） */
    keepLastVisible: Boolean = false,
    enabledSkills: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var promptFocused by remember { mutableStateOf(false) }
    val skillManager: SkillManager = koinInject()
    val promptCompletionProviders = remember(skillManager, enabledSkills, state.mediaTemplate) {
        if (state.mediaTemplate) {
            emptyList()
        } else {
            listOf(
                SkillCompletionProvider(
                    skillManager = skillManager,
                    enabledSkills = enabledSkills,
                    mode = SkillCompletionMode.INSERT_TEXT,
                ),
            )
        }
    }
    val promptCompletionState = rememberCompletionPopupState(
        textState = state.promptState,
        providers = promptCompletionProviders,
        active = promptFocused && !state.mediaTemplate,
    )
    LaunchedEffect(state) {
        var lastPrompt = state.promptState.text.toString()
        snapshotFlow { state.promptState.text.toString() }.collect { current ->
            if (current != lastPrompt) {
                lastPrompt = current
                if (state.mediaTemplate) {
                    state.authorizeMedia = false
                    state.mediaConfigurationFingerprint = null
                }
            }
        }
    }
    // 「时」按键盘的下一步直接落到「分」，省掉一次点按（此前是行内两个独立输入框，
    // 键盘不切数字、也不串焦点，见 docs/design/design-scheduled-ai-tasks.md §七）
    val minuteFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.title,
            onValueChange = { state.title = it },
            label = { Text(stringResource(R.string.scheduled_task_field_title)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        promptCompletionState.list?.takeIf { it.items.isNotEmpty() }?.let { list ->
            CompletionPopup(
                completionList = list,
                onItemClick = { item ->
                    if (promptCompletionState.matchesCurrent(state.promptState)) {
                        state.promptState.applyTextCompletion(list.replacementRange, item)
                    }
                    promptCompletionState.dismiss()
                },
            )
        }
        OutlinedTextField(
            state = state.promptState,
            label = { Text(stringResource(R.string.scheduled_task_field_prompt)) },
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { promptFocused = it.isFocused },
        )
        FormItem(label = { Text(stringResource(R.string.scheduled_task_field_schedule)) }) {
            SegmentedPill(
                options = ScheduleType.entries,
                selectedOption = state.type,
                onOptionSelected = { state.type = it },
                optionToString = {
                    when (it) {
                        ScheduleType.ONCE -> stringResource(R.string.scheduled_task_type_once)
                        ScheduleType.DAILY -> stringResource(R.string.scheduled_task_type_daily)
                        ScheduleType.WEEKLY -> stringResource(R.string.scheduled_task_type_weekly)
                        ScheduleType.MONTHLY -> stringResource(R.string.scheduled_task_type_monthly)
                        ScheduleType.INTERVAL -> stringResource(R.string.scheduled_task_type_interval_short)
                        ScheduleType.CRON -> "CRON"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        when (state.type) {
            ScheduleType.ONCE -> {
                TextButton(onClick = { showDatePicker = true }) {
                    Text(
                        state.runAtDate?.toString()
                            ?: stringResource(R.string.scheduled_task_pick_date),
                    )
                }
            }

            ScheduleType.WEEKLY -> {
                SegmentedPill(
                    options = (1..7).toList(),
                    selectedOption = state.dayOfWeek,
                    onOptionSelected = { state.dayOfWeek = it },
                    optionToString = { dow ->
                        DayOfWeek.of(dow).getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault())
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            ScheduleType.MONTHLY -> {
                // 「日 → 时 → 分」自然焦点链（Next 默认落到下一个可聚焦项，不指到「分」）
                OutlinedTextField(
                    value = state.dayOfMonthText,
                    onValueChange = { state.dayOfMonthText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.scheduled_task_day_of_month)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            ScheduleType.INTERVAL -> {
                OutlinedTextField(
                    value = state.intervalText,
                    onValueChange = { state.intervalText = it.filter(Char::isDigit).take(4) },
                    label = { Text(stringResource(R.string.scheduled_task_interval_minutes)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            ScheduleType.CRON -> {
                OutlinedTextField(
                    value = state.cronText,
                    onValueChange = { state.cronText = it },
                    label = { Text(stringResource(R.string.scheduled_task_cron_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.cronText.isNotBlank() && !state.cronValid) {
                    Text(
                        stringResource(R.string.scheduled_task_cron_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            else -> Unit
        }
        if (state.type == ScheduleType.DAILY) {
            FormItem(label = { Text(stringResource(R.string.scheduled_task_random_daily_title)) }) {
                Switch(state.randomDaily, { state.randomDaily = it })
                if (state.randomDaily) Text(stringResource(R.string.scheduled_task_random_daily_desc))
            }
        }
        // ONCE/DAILY/WEEKLY 都要时刻；INTERVAL 只看间隔；CRON 由表达式自含时刻
        if (state.type != ScheduleType.INTERVAL && state.type != ScheduleType.CRON) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.hourText,
                    onValueChange = { state.hourText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.scheduled_task_hour)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { minuteFocusRequester.requestFocus() },
                    ),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = state.minuteText,
                    onValueChange = { state.minuteText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.scheduled_task_minute)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(minuteFocusRequester),
                )
            }
        }
        // DAILY 多时段（P2）：主时刻之外的追加时刻，一行一组、随时删
        if (state.type == ScheduleType.DAILY && state.randomDaily) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(state.randomEndHourText,
                    { state.randomEndHourText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.scheduled_task_window_end_hour)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(state.randomEndMinuteText,
                    { state.randomEndMinuteText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.scheduled_task_window_end_minute)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(state.randomCountText,
                    { state.randomCountText = it.filter(Char::isDigit).take(2) },
                    label = { Text(stringResource(R.string.scheduled_task_daily_count)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
            Text(stringResource(R.string.scheduled_task_random_window_hint))
        }
        if (state.type == ScheduleType.DAILY && !state.randomDaily) {
            state.extraTimes.forEachIndexed { index, pair ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = pair.first,
                        onValueChange = { state.extraTimes[index] = it.filter(Char::isDigit).take(2) to pair.second },
                        label = { Text(stringResource(R.string.scheduled_task_hour)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = pair.second,
                        onValueChange = { state.extraTimes[index] = pair.first to it.filter(Char::isDigit).take(2) },
                        label = { Text(stringResource(R.string.scheduled_task_minute)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { state.extraTimes.removeAt(index) }) {
                        Text(stringResource(R.string.delete))
                    }
                }
            }
            TextButton(onClick = { state.extraTimes.add("" to "") }) {
                Text(stringResource(R.string.scheduled_task_add_time))
            }
        }
        FormItem(label = { Text(stringResource(R.string.scheduled_task_field_miss_policy)) }) {
            SegmentedPill(
                options = MissPolicy.entries,
                selectedOption = state.missPolicy,
                onOptionSelected = { state.missPolicy = it },
                optionToString = {
                    when (it) {
                        MissPolicy.RUN_LATE -> stringResource(R.string.scheduled_task_miss_run_late)
                        MissPolicy.SKIP -> stringResource(R.string.scheduled_task_miss_skip)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!state.mediaTemplate) FormItem(
            label = { Text(stringResource(R.string.scheduled_task_idle_only)) },
            description = { Text(stringResource(R.string.scheduled_task_idle_only_desc)) },
            tail = {
                Switch(
                    checked = state.idleOnly,
                    onCheckedChange = { state.idleOnly = it },
                )
            },
        )
        // 任务级模型绑定（批次 2）：仅 headless 执行消费（injected 走目标会话助手）；
        // 整页表单内 ModelSelector 安全（弹窗内禁用是既知坑）。媒体模板任务不走子代理执行，不显示。
        if (!state.mediaTemplate) {
            val settingsStore: SettingsStore = koinInject()
            val providers = settingsStore.settingsFlow.collectAsStateWithLifecycle().value.providers
            FormItem(
                label = { Text(stringResource(R.string.scheduled_task_exec_model_label)) },
                description = { Text(stringResource(R.string.scheduled_task_exec_model_desc)) },
                content = {
                    ModelSelector(
                        modelId = state.modelId,
                        providers = providers,
                        type = ModelType.CHAT,
                        allowClear = true,
                        onClear = { state.modelId = null },
                        onSelect = { state.modelId = it.id },
                    )
                },
            )
        }
        if (withGoalAvailable) {
            FormItem(
                label = { Text(stringResource(R.string.scheduled_task_with_goal)) },
                description = { Text(stringResource(R.string.scheduled_task_with_goal_desc)) },
                tail = {
                    Switch(
                        checked = state.withGoal,
                        onCheckedChange = { state.withGoal = it },
                    )
                },
            )
        }
        if (keepLastVisible) {
            OutlinedTextField(
                value = state.keepLastText,
                onValueChange = { state.keepLastText = it.filter(Char::isDigit).take(3) },
                label = { Text(stringResource(R.string.scheduled_task_keep_last)) },
                supportingText = { Text(stringResource(R.string.scheduled_task_keep_last_desc)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(stringResource(R.string.scheduled_task_memory_footer_hint))
        // 交付物契约（design-deliverable-gate.md）：每行一个相对 workspace 根的路径；
        // 留空 = 不设闸（默认）。放在表单尾部：它是进阶字段，不是排周期的必经之路。
        if (!state.mediaTemplate) OutlinedTextField(
            value = state.deliverablesText,
            onValueChange = { state.deliverablesText = it },
            label = { Text(stringResource(R.string.scheduled_task_deliverables)) },
            supportingText = { Text(stringResource(R.string.scheduled_task_deliverables_desc)) },
            minLines = 1,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = state.runAtDate
                ?.atStartOfDay(ZoneId.of("UTC"))?.toInstant()?.toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    enabled = pickerState.selectedDateMillis != null,
                    onClick = {
                        pickerState.selectedDateMillis?.let { selected ->
                            state.runAtDate = Instant.ofEpochMilli(selected)
                                .atZone(ZoneId.of("UTC")).toLocalDate()
                        }
                        showDatePicker = false
                    },
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) { DatePicker(state = pickerState) }
    }
}
