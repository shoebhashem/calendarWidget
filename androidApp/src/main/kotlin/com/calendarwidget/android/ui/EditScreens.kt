package com.calendarwidget.android.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.calendarwidget.android.R
import com.calendarwidget.shared.calendar.NewEvent
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.calendar.QuickAdd
import com.calendarwidget.shared.model.Birthday
import com.calendarwidget.shared.model.isLeapYear
import com.calendarwidget.shared.model.maxDayOfMonth
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import kotlinx.datetime.number
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaLocalTime
import kotlin.time.toKotlinInstant

@Composable
fun EventScreen(
    calendars: List<PhoneCalendar>,
    today: LocalDate,
    onSave: (NewEvent, onResult: (Boolean) -> Unit) -> Unit,
    onBack: () -> Unit,
    now: LocalTime = LocalTime.now(),
    draft: QuickAdd? = null,
) {
    var title by rememberSaveable { mutableStateOf(draft?.title.orEmpty()) }
    var location by rememberSaveable { mutableStateOf("") }
    var calendarKey by rememberSaveable { mutableStateOf<String?>(null) }
    var allDay by rememberSaveable { mutableStateOf(draft?.date != null && draft.time == null) }
    val nextHour = LocalDateTime.of(today, now).plusHours(1).withMinute(0).withSecond(0).withNano(0)
    val firstStart = draft?.date?.toJavaLocalDate()?.atTime(draft.time?.toJavaLocalTime() ?: nextHour.toLocalTime()) ?: nextHour
    var start by rememberSaveable { mutableStateOf(firstStart) }
    var end by rememberSaveable { mutableStateOf(draft?.end(firstStart) ?: firstStart.plusHours(1)) }
    var saving by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }

    val calendar = calendars.firstOrNull { it.key == calendarKey } ?: calendars.firstOrNull()
    val endsBeforeStart = if (allDay) end.toLocalDate() < start.toLocalDate() else end < start

    // Moving the start keeps the length of the event.
    fun moveStart(newStart: LocalDateTime) {
        end = newStart.plus(java.time.Duration.between(start, end))
        start = newStart
    }

    SubScreen(
        title = stringResource(R.string.new_event),
        onBack = onBack,
        action = {
            TextButton(
                enabled = title.isNotBlank() && calendar != null && !endsBeforeStart && !saving,
                onClick = {
                    saving = true
                    failed = false
                    onSave(newEvent(calendar!!, title, location, start, end, allDay)) { saved ->
                        saving = false
                        if (saved) onBack() else failed = true
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        },
    ) {
        if (calendar == null) {
            BodyText(stringResource(R.string.no_writable_calendar))
            return@SubScreen
        }
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text(stringResource(R.string.field_title)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.all_day), style = MaterialTheme.typography.bodyLarge)
            Switch(allDay, onCheckedChange = { allDay = it })
        }
        DateTimeRow(stringResource(R.string.field_starts), start, showTime = !allDay) { moveStart(it) }
        DateTimeRow(stringResource(R.string.field_ends), end, showTime = !allDay) { end = it }
        if (endsBeforeStart) ErrorText(stringResource(R.string.error_end_before_start))
        Spacer(Modifier.height(12.dp))
        Dropdown(
            label = stringResource(R.string.field_calendar),
            selected = calendar.name,
            options = calendars.map { it.name to it.accountName },
            onSelect = { calendarKey = calendars[it].key },
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = location,
            onValueChange = { location = it },
            label = { Text(stringResource(R.string.field_location)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (failed) ErrorText(stringResource(R.string.error_save_event))
    }
}

/** An end before the start means the next day. */
internal fun QuickAdd.end(start: LocalDateTime): LocalDateTime? =
    endTime?.toJavaLocalTime()?.let { start.with(it) }?.let { if (it <= start) it.plusDays(1) else it }

internal fun newEvent(
    calendar: PhoneCalendar,
    title: String,
    location: String,
    start: LocalDateTime,
    end: LocalDateTime,
    allDay: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
): NewEvent {
    // All-day events run from midnight to midnight in UTC, and the end day is not included.
    val startsAt = if (allDay) start.toLocalDate().atStartOfDay(ZoneOffset.UTC) else start.atZone(zone)
    val endsAt = if (allDay) end.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC) else end.atZone(zone)
    return NewEvent(
        calendarKey = calendar.key,
        title = title.trim(),
        location = location.trim().ifEmpty { null },
        startsAt = startsAt.toInstant().toKotlinInstant(),
        endsAt = endsAt.toInstant().toKotlinInstant(),
        allDay = allDay,
    )
}

@Composable
private fun DateTimeRow(label: String, value: LocalDateTime, showTime: Boolean, onChange: (LocalDateTime) -> Unit) {
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    val text = rememberEntryText()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = { pickDate = true }) {
            Text(text.shortDay(kotlinx.datetime.LocalDate(value.year, value.monthValue, value.dayOfMonth)))
        }
        if (showTime) {
            TextButton(onClick = { pickTime = true }) {
                Text(text.time(kotlinx.datetime.LocalTime(value.hour, value.minute)))
            }
        }
    }
    if (pickDate) DateDialog(value.toLocalDate(), onDismiss = { pickDate = false }) { onChange(it.atTime(value.toLocalTime())) }
    if (pickTime) TimeDialog(value.toLocalTime(), onDismiss = { pickTime = false }) { onChange(value.with(it)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(date: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    // The picker works in UTC midnights.
    val state = rememberDatePickerState(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(time: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onPick(LocalTime.of(state.hour, state.minute))
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = { TimePicker(state) },
    )
}

@Composable
fun BirthdayScreen(
    birthday: Birthday?,
    thisYear: Int,
    onSave: (name: String, month: Int, day: Int, year: Int?) -> Unit,
    onBack: () -> Unit,
    draft: QuickAdd? = null,
) {
    val date = draft?.date
    var name by rememberSaveable { mutableStateOf(birthday?.name ?: draft?.title.orEmpty()) }
    var day by rememberSaveable { mutableStateOf((birthday?.day ?: date?.day)?.toString().orEmpty()) }
    var month by rememberSaveable { mutableIntStateOf(birthday?.month ?: date?.month?.number ?: 1) }
    var year by rememberSaveable { mutableStateOf((birthday?.birthYear ?: draft?.birthYear)?.toString().orEmpty()) }

    val yearNumber = year.toIntOrNull()
    val yearValid = year.isEmpty() || yearNumber in 1900..thisYear
    val dayValid = isValidDay(day.toIntOrNull(), month, yearNumber.takeIf { yearValid })
    val locale = LocalConfiguration.current.locales[0]

    SubScreen(
        title = stringResource(if (birthday == null) R.string.new_birthday else R.string.edit_birthday),
        onBack = onBack,
        action = {
            TextButton(
                enabled = name.isNotBlank() && dayValid && yearValid,
                onClick = {
                    onSave(name, month, day.toInt(), yearNumber)
                    onBack()
                },
            ) { Text(stringResource(R.string.save)) }
        },
    ) {
        OutlinedTextField(
            value = name,
            // The backend accepts at most 120 characters.
            onValueChange = { name = it.take(120) },
            label = { Text(stringResource(R.string.field_name)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
            OutlinedTextField(
                value = day,
                onValueChange = { input -> day = input.filter(Char::isDigit).take(2) },
                label = { Text(stringResource(R.string.field_day)) },
                isError = day.isNotEmpty() && !dayValid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.width(96.dp),
            )
            Spacer(Modifier.width(12.dp))
            Dropdown(
                label = stringResource(R.string.field_month),
                selected = monthName(month, locale),
                options = (1..12).map { monthName(it, locale) to null },
                onSelect = { month = it + 1 },
                modifier = Modifier.weight(1f),
            )
        }
        if (day.isNotEmpty() && !dayValid) ErrorText(stringResource(R.string.error_day))
        OutlinedTextField(
            value = year,
            onValueChange = { input -> year = input.filter(Char::isDigit).take(4) },
            label = { Text(stringResource(R.string.field_year)) },
            supportingText = {
                Text(stringResource(if (year.length == 4 && !yearValid) R.string.error_year else R.string.year_help))
            },
            isError = year.length == 4 && !yearValid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
    }
}

internal fun isValidDay(day: Int?, month: Int, year: Int?): Boolean {
    if (day == null || day !in 1..maxDayOfMonth(month)) return false
    return !(month == 2 && day == 29 && year != null && !isLeapYear(year))
}

private fun monthName(month: Int, locale: java.util.Locale): String =
    Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Dropdown(
    label: String,
    selected: String,
    /** Each option with an optional second line. */
    options: List<Pair<String, String?>>,
    onSelect: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, onExpandedChange = { open = it }, modifier) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(open, onDismissRequest = { open = false }) {
            options.forEachIndexed { index, (name, detail) ->
                DropdownMenuItem(
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text(name)
                            if (detail != null) BodyText(detail)
                        }
                    },
                    onClick = {
                        onSelect(index)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}
