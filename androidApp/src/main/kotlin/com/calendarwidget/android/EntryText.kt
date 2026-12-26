package com.calendarwidget.android

import android.content.Context
import android.text.format.DateFormat
import com.calendarwidget.android.timeline.endsAtTime
import com.calendarwidget.shared.calendar.Countdown
import com.calendarwidget.shared.calendar.countdown
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.model.EntrySource
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaLocalTime
import kotlinx.datetime.toLocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Instant

/** Turns entries into the words shown in the app and the widget, in the user's language. */
class EntryText(private val context: Context) {
    private val locale: Locale = context.resources.configuration.locales[0]
    private val shortDay = pattern("EEEMMMd")
    private val fullDay = pattern("EEEEMMMMdy")
    private val monthYear = pattern("LLLLy")
    private val dayMonth = pattern("MMMd")
    private val weekday = DateTimeFormatter.ofPattern("EEE", locale)
    private val month = DateTimeFormatter.ofPattern("LLL", locale)
    private val hour = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH" else "h a", locale)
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

    /** A whole hour, as short as possible: "15" or "3 PM". */
    fun hour(value: LocalTime): String = hour.format(value.toJavaLocalTime())

    fun daysLeft(entry: CalendarEntry, today: LocalDate): String = when (val days = entry.daysLeft(today)) {
        0 -> context.getString(R.string.today)
        1 -> context.getString(R.string.tomorrow)
        else -> context.resources.getQuantityString(R.plurals.days_left, days, days)
    }

    /** "3 h 20 min" when it's close, "4 days" when it isn't. */
    fun countdown(entry: CalendarEntry, now: Instant, zone: TimeZone): String =
        when (val left = entry.countdown(now, zone)) {
            Countdown.Ongoing -> context.getString(R.string.ongoing)
            is Countdown.Days -> daysLeft(entry, now.toLocalDateTime(zone).date)
            is Countdown.Hours -> {
                val resources = context.resources
                when {
                    left.hours >= 24 -> {
                        val day = resources.getQuantityString(R.plurals.days_left, 1, 1)
                        if (left.hours == 24) day else "$day ${context.getString(R.string.hours_short, left.hours - 24)}"
                    }
                    left.hours == 0 -> context.getString(R.string.minutes_short, left.minutes)
                    left.minutes == 0 -> context.getString(R.string.hours_short, left.hours)
                    else -> "${context.getString(R.string.hours_short, left.hours)} ${context.getString(R.string.minutes_short, left.minutes)}"
                }
            }
        }

    /** The countdown as one large value with a small unit below it: "4" and "days", or only "Today". */
    data class TimeLeft(val value: String, val unit: String?)

    /** [live] is off where the text stays up for a while, and minutes would soon be wrong. */
    fun timeLeft(entry: CalendarEntry, now: Instant, zone: TimeZone, live: Boolean = true): TimeLeft {
        val left = entry.countdown(now, zone)
        fun days(count: Int) = TimeLeft("$count", context.resources.getQuantityString(R.plurals.unit_days, count))
        return when {
            left == Countdown.Ongoing -> TimeLeft(context.getString(R.string.ongoing), null)
            left is Countdown.Hours && left.hours == 0 && !live -> TimeLeft("<1", context.resources.getQuantityString(R.plurals.unit_hours, 1))
            left is Countdown.Hours && left.hours == 0 -> TimeLeft("${left.minutes}", context.getString(R.string.unit_minutes))
            left is Countdown.Hours && left.hours < 24 -> {
                val hours = if (left.minutes >= 30) left.hours + 1 else left.hours
                TimeLeft("$hours", context.resources.getQuantityString(R.plurals.unit_hours, hours))
            }
            else -> when (val days = entry.daysLeft(now.toLocalDateTime(zone).date)) {
                0 -> TimeLeft(context.getString(R.string.today), null)
                else -> days(days)
            }
        }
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

    fun until(time: LocalTime): String = context.getString(R.string.until_date, time(time))

    /** What the last day of an event over several days says: "Ends 4:00 PM" or "Last day". */
    fun ending(entry: CalendarEntry): String = entry.endTime?.takeIf { entry.endsAtTime }
        ?.let { context.getString(R.string.ends_at, time(it)) } ?: context.getString(R.string.last_day)

    fun source(entry: CalendarEntry): String = when (entry.source) {
        EntrySource.SHARED -> context.getString(R.string.shared_by, entry.sourceName)
        else -> entry.sourceName
    }

    private fun pattern(skeleton: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}
