package app.androidrik.rikkahub.ui.pages.assistant.detail

import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import app.androidrik.rikkahub.ui.components.ui.ExpressivePopup
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import app.androidrik.rikkahub.R
import androidx.compose.ui.res.stringResource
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
    Text(stringResource(R.string.follow_up_custom_time_title, zone.id))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = enabled, modifier = Modifier.testTag("follow_up_custom_date"), onClick = { datePicker = true }) {
            Text(selected.toLocalDate().toString())
        }
        TextButton(enabled = enabled, modifier = Modifier.testTag("follow_up_custom_time"), onClick = { timePicker = true }) {
            Text(DateTimeFormatter.ofPattern("HH:mm").format(selected))
        }
    }
    Text(stringResource(R.string.follow_up_custom_time_note), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.follow_up_custom_window_title))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WindowHourPicker(stringResource(R.string.follow_up_window_start), start, (0..23).toList(), enabled) { onWindow(it, end) }
        WindowHourPicker(stringResource(R.string.follow_up_window_end), end, (0..24).toList(), enabled) { onWindow(start, it) }
    }
    if (start == end) Text(stringResource(R.string.follow_up_window_invalid), color = MaterialTheme.colorScheme.error)
    else Text(
        if (start > end) stringResource(R.string.follow_up_window_overnight, hourLabel(start), hourLabel(end))
        else stringResource(R.string.follow_up_window_same_day, hourLabel(start), hourLabel(end))
    )
    if (datePicker) {
        val picker = rememberDatePickerState(selected.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { datePicker = false }, confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { millis ->
                    val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                    onTime(date.atTime(selected.hour, selected.minute).atZone(zone).toInstant().toEpochMilli())
                }
                datePicker = false
            }) { Text(stringResource(R.string.confirm)) }
        }, dismissButton = { TextButton(onClick = { datePicker = false }) { Text(stringResource(R.string.cancel)) } }) { DatePicker(picker) }
    }
    if (timePicker) {
        val picker = rememberTimePickerState(selected.hour, selected.minute, is24Hour = true)
        AlertDialog(onDismissRequest = { timePicker = false }, confirmButton = {
            TextButton(onClick = {
                onTime(selected.toLocalDate().atTime(picker.hour, picker.minute).atZone(zone).toInstant().toEpochMilli())
                timePicker = false
            }) { Text(stringResource(R.string.confirm)) }
        }, dismissButton = { TextButton(onClick = { timePicker = false }) { Text(stringResource(R.string.cancel)) } },
            text = { TimePicker(picker) })
    }
}

private fun hourLabel(hour: Int) = "%02d:00".format(hour)

@Composable
private fun WindowHourPicker(label: String, value: Int, hours: List<Int>, enabled: Boolean, onChange: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(enabled = enabled, modifier = Modifier.testTag("follow_up_window_$label"), onClick = { expanded = true }) { Text("$label ${hourLabel(value)}") }
        ExpressivePopup(expanded, { expanded = false }) {
            hours.forEach { hour -> DropdownMenuItem(text = { Text(hourLabel(hour)) }, onClick = { onChange(hour); expanded = false }) }
        }
    }
}
