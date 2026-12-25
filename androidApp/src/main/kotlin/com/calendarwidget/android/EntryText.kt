package com.calendarwidget.android

import android.content.Context
import android.text.format.DateFormat
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.model.EntrySource
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaLocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Turns entries into the words shown in the app and the widget, in the user's language. */
class EntryText(private val context: Context) {
    private val locale: Locale = context.resources.configuration.locales[0]
    private val shortDay = pattern("EEEMMMd")
    private val fullDay = pattern("EEEEMMMMdy")
    private val monthYear = pattern("LLLLy")
    private val dayMonth = pattern("MMMd")
    private val weekday = DateTimeFormatter.ofPattern("EEE", locale)
    private val month = DateTimeFormatter.ofPattern("LLL", locale)
    private val time = pattern(if (DateFormat.is24HourFormat(context)) "Hm" else "hma")

    fun title(entry: CalendarEntry): String = when {
        entry.busyOnly -> context.getString(R.string.busy)
        entry.title.isBlank() -> context.getString(R.string.untitled)
        else -> entry.title
    }

    fun weekday(date: LocalDate): String = weekday.format(date.toJavaLocalDate()).trimEnd('.')
    fun month(date: LocalDate): String = month.format(date.toJavaLocalDate()).trimEnd('.')
    fun shortDay(date: LocalDate): String = shortDay.format(date.toJavaLocalDate())
    fun fullDay(date: LocalDate): String = fullDay.format(date.toJavaLocalDate()).replaceFirstChar { it.titlecase(locale) }
    fun monthYear(date: LocalDate): String = monthYear.format(date.toJavaLocalDate()).replaceFirstChar { it.titlecase(locale) }
    fun time(value: LocalTime): String = time.format(value.toJavaLocalTime())

    fun daysLeft(entry: CalendarEntry, today: LocalDate): String = when (val days = entry.daysLeft(today)) {
        0 -> context.getString(R.string.today)
        1 -> context.getString(R.string.tomorrow)
        else -> context.resources.getQuantityString(R.plurals.days_left, days, days)
    }

    /** Time, age and whose date it is, for example "10:00 · Private" or "Turns 8 · Sam". */
    fun details(entry: CalendarEntry): String =
        listOfNotNull(whenText(entry), source(entry).takeIf { it.isNotBlank() }).joinToString(" · ")

    fun whenText(entry: CalendarEntry): String? {
        val start = entry.startTime
        val end = entry.endTime
        return when {
            entry.kind == EntryKind.BIRTHDAY ->
                entry.age?.let { context.getString(R.string.turns_age, it) } ?: context.getString(R.string.birthday)
            entry.endDate > entry.date ->
                context.getString(R.string.until_date, dayMonth.format(entry.endDate.toJavaLocalDate()))
            start == null -> context.getString(R.string.all_day)
            end == null || end == start -> time(start)
            else -> "${time(start)}–${time(end)}"
        }
    }

    fun source(entry: CalendarEntry): String = when (entry.source) {
        EntrySource.SHARED -> context.getString(R.string.shared_by, entry.sourceName)
        else -> entry.sourceName
    }

    private fun pattern(skeleton: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}
