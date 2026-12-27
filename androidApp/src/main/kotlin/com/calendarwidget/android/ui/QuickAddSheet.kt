package com.calendarwidget.android.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calendarwidget.android.R
import com.calendarwidget.android.entryIcon
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.calendar.QuickAdd
import com.calendarwidget.shared.calendar.parseQuickAdd
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.timeline.EntryText
import com.calendarwidget.shared.timeline.SkyTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaLocalTime
import kotlinx.datetime.toKotlinLocalDate
import kotlinx.datetime.toKotlinLocalDateTime
import kotlinx.datetime.toKotlinLocalTime

data class QuickAddState(
    val theme: SkyTheme = SkyTheme.DAWN,
    val calendarAccess: Boolean = true,
    /** Where an event can be saved, the likeliest first. */
    val calendars: List<PhoneCalendar> = emptyList(),
    val saving: Boolean = false,
    val failed: Boolean = false,
)

/** A date that is ready to be saved. */
sealed interface NewEntry {
    val title: String

    data class Birthday(override val title: String, val date: LocalDate, val birthYear: Int?) : NewEntry

    data class Event(
        override val title: String,
        val calendar: PhoneCalendar,
        val start: LocalDateTime,
        val end: LocalDateTime,
        val allDay: Boolean,
    ) : NewEntry
}

/** Reads 5/6 the way the phone's language writes dates. */
fun parseQuickAdd(text: String, context: Context, now: LocalDateTime = LocalDateTime.now()): QuickAdd {
    val order = DateFormat.getBestDateTimePattern(context.resources.configuration.locales[0], "Md")
    return parseQuickAdd(text, now.toKotlinLocalDateTime(), dayFirst = order.indexOf('d') < order.indexOf('M'))
}

/**
 * A field that understands "Dentist Thursday 14:00", and shows right away what it understood.
 * The day and time can also be tapped, so nothing needs to be written but a title.
 */
@Composable
fun QuickAddSheet(
    state: QuickAddState,
    now: LocalDateTime,
    onSave: (NewEntry) -> Unit,
    onAllowCalendar: () -> Unit,
    onMore: (text: String) -> Unit,
    onClose: () -> Unit,
    initialText: String = "",
) {
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf(initialText) }
    // Tapped choices; a day or time written later on takes their place again.
    var tappedDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var tappedTime by rememberSaveable { mutableStateOf<LocalTime?>(null) }
    var calendarKey by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }

    val read = remember(input) { parseQuickAdd(input, context, now) }
    val today = now.toLocalDate()
    val date = tappedDate ?: read.date?.toJavaLocalDate() ?: today
    val time = if (read.birthday) null else tappedTime ?: read.time?.toJavaLocalTime()
    val calendar = state.calendars.firstOrNull { it.key == calendarKey } ?: state.calendars.firstOrNull()
    val dateKnown = tappedDate != null || read.date != null
    val entry = when {
        read.title.isBlank() -> null
        // Everything else can wait for a guess, but not the day someone was born.
        read.birthday -> if (dateKnown) NewEntry.Birthday(read.title, date, read.birthYear) else null
        calendar == null -> null
        else -> {
            val start = date.atTime(time ?: LocalTime.MIDNIGHT)
            val end = if (time == null) start else read.end(start).takeIf { tappedTime == null } ?: start.plusHours(1)
            NewEntry.Event(read.title, calendar, start, end, allDay = time == null)
        }
    }
    val needsAccess = !read.birthday && !state.calendarAccess
    val save = { if (entry != null && !state.saving) onSave(entry) }

    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose).imePadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surface,
            // Keeps taps between the controls from closing it.
            modifier = Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, indication = null) { },
        ) {
            Column(Modifier.navigationBarsPadding().padding(20.dp)) {
                InputField(input, state.failed, save) {
                    val next = parseQuickAdd(it, context, now)
                    if (next.date != read.date) tappedDate = null
                    if (next.time != read.time) tappedTime = null
                    input = it
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                    val days = listOf(R.string.today to today, R.string.tomorrow to today.plusDays(1), R.string.next_week to monday)
                    days.forEach { (label, day) ->
                        Chip(stringResource(label), dateKnown && date == day) { tappedDate = day }
                    }
                    Chip(stringResource(R.string.pick_day), dateKnown && days.none { it.second == date }) { picking = Picking.DATE }
                    if (!read.birthday) Chip(stringResource(R.string.add_time), time != null) { picking = Picking.TIME }
                }
                Preview(read, date, time, dateKnown, now, onDate = { picking = Picking.DATE }, onTime = { picking = Picking.TIME })
                if (needsAccess) {
                    BodyText(stringResource(R.string.quick_add_needs_calendar), Modifier.padding(top = 12.dp))
                    TextButton(onClick = onAllowCalendar) { Text(stringResource(R.string.permission_allow)) }
                } else if (!read.birthday) {
                    CalendarChoice(calendar, state.calendars) { calendarKey = it }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onMore(input) }) { Text(stringResource(R.string.quick_add_more)) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = save, enabled = entry != null && !state.saving) {
                        Text(stringResource(R.string.save), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
    when (picking) {
        Picking.DATE -> DateDialog(date, onDismiss = { picking = null }) { tappedDate = it }
        Picking.TIME -> TimeDialog(
            time ?: LocalTime.of(now.plusHours(1).hour, 0), onDismiss = { picking = null },
        ) { tappedTime = it }
        null -> Unit
    }
}

private enum class Picking { DATE, TIME }

@Composable
private fun InputField(input: String, failed: Boolean, onDone: () -> Unit, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = input,
        onValueChange = onChange,
        placeholder = { Text(stringResource(R.string.quick_add_hint)) },
        supportingText = { Text(stringResource(if (failed) R.string.quick_add_failed else R.string.quick_add_help)) },
        isError = failed,
        singleLine = true,
        textStyle = MaterialTheme.typography.titleLarge,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected, onClick, label = { Text(label) }, shape = CircleShape)
}

/** The date as it will look in the list, with the countdown it will have. */
@Composable
private fun Preview(
    read: QuickAdd,
    date: LocalDate,
    time: LocalTime?,
    dateKnown: Boolean,
    now: LocalDateTime,
    onDate: () -> Unit,
    onTime: () -> Unit,
) {
    val text = rememberEntryText()
    val day = date.toKotlinLocalDate()
    val entry = CalendarEntry(
        "new", read.title, day, if (read.birthday) EntryKind.BIRTHDAY else EntryKind.EVENT,
        startTime = time?.toKotlinLocalTime(), age = read.birthYear?.let { date.year - it },
    )
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val zone = TimeZone.currentSystemDefault()
            CountdownTile(entry, text, now.toKotlinLocalDateTime().toInstant(zone), zone)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(entryIcon(entry)), null, Modifier.size(19.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = read.title.ifBlank { stringResource(R.string.field_title) },
                        color = if (read.title.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(Modifier.padding(top = 2.dp)) {
                    val pick = MaterialTheme.colorScheme.primary
                    val style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = pick)
                    Text(
                        if (read.birthday && !dateKnown) stringResource(R.string.pick_day) else text.shortDay(day),
                        style = style, modifier = Modifier.clickable(onClick = onDate),
                    )
                    Text("  ·  ", style = style)
                    when {
                        read.birthday -> Text(text.whenText(entry).orEmpty(), style = style)
                        else -> Text(text.whenText(entry).orEmpty(), style = style, modifier = Modifier.clickable(onClick = onTime))
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarChoice(calendar: PhoneCalendar?, calendars: List<PhoneCalendar>, onSelect: (key: String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (calendar == null) return BodyText(stringResource(R.string.no_writable_calendar), Modifier.padding(top = 12.dp))
    Box {
        TextButton(onClick = { open = true }, enabled = calendars.size > 1) {
            Box(Modifier.size(12.dp).background(Color(calendar.color), CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.quick_add_calendar, calendar.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            calendars.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.name) },
                    leadingIcon = { Box(Modifier.size(14.dp).background(Color(option.color), CircleShape)) },
                    onClick = {
                        open = false
                        onSelect(option.key)
                    },
                )
            }
        }
    }
}
