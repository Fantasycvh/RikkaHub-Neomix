package app.androidrik.rikkahub.ui.pages.assistant.detail

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FollowUpTimeControls(at: Long, enabled: Boolean, onTime: (Long) -> Unit,
    start: Int, end: Int, onWindow: (Int, Int) -> Unit) {
    var datePicker by remember { mutableStateOf(false) }
    var timePicker by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val selected = Instant.ofEpochMilli(at).atZone(zone)
    Text("自定义发送时间 · ${zone.id}")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = enabled, modifier = Modifier.testTag("follow_up_custom_date"), onClick = { datePicker = true }) {
            Text(selected.toLocalDate().toString())
        }
        TextButton(enabled = enabled, modifier = Modifier.testTag("follow_up_custom_time"), onClick = { timePicker = true }) {
            Text(DateTimeFormatter.ofPattern("HH:mm").format(selected))
        }
    }
    Text("发送时间保存为确定时刻；允许时窗随系统时区计算。夏令时缺失时刻顺延，重复时刻采用较早偏移。", style = MaterialTheme.typography.bodySmall)
    Text("自定义允许时窗（整点，开始包含、结束不包含）")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WindowHourPicker("开始", start, (0..23).toList(), enabled) { onWindow(it, end) }
        WindowHourPicker("结束", end, (0..24).toList(), enabled) { onWindow(start, it) }
    }
    if (start == end) Text("开始与结束不能相同；全天请选择 00:00–24:00。", color = MaterialTheme.colorScheme.error)
    else Text(if (start > end) "允许跨夜：${hourLabel(start)} 至次日 ${hourLabel(end)}" else "允许 ${hourLabel(start)}–${hourLabel(end)}")
    if (datePicker) {
        val picker = rememberDatePickerState(selected.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { datePicker = false }, confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { millis ->
                    val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                    onTime(date.atTime(selected.hour, selected.minute).atZone(zone).toInstant().toEpochMilli())
                }
                datePicker = false
            }) { Text("确定") }
        }, dismissButton = { TextButton(onClick = { datePicker = false }) { Text("取消") } }) { DatePicker(picker) }
    }
    if (timePicker) {
        val picker = rememberTimePickerState(selected.hour, selected.minute, is24Hour = true)
        AlertDialog(onDismissRequest = { timePicker = false }, confirmButton = {
            TextButton(onClick = {
                onTime(selected.toLocalDate().atTime(picker.hour, picker.minute).atZone(zone).toInstant().toEpochMilli())
                timePicker = false
            }) { Text("确定") }
        }, dismissButton = { TextButton(onClick = { timePicker = false }) { Text("取消") } },
            text = { TimePicker(picker) })
    }
}

private fun hourLabel(hour: Int) = "%02d:00".format(hour)

@Composable
private fun WindowHourPicker(label: String, value: Int, hours: List<Int>, enabled: Boolean, onChange: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(enabled = enabled, modifier = Modifier.testTag("follow_up_window_$label"), onClick = { expanded = true }) { Text("$label ${hourLabel(value)}") }
        DropdownMenu(expanded, { expanded = false }) {
            hours.forEach { hour -> DropdownMenuItem(text = { Text(hourLabel(hour)) }, onClick = { onChange(hour); expanded = false }) }
        }
    }
}
