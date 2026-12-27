package com.calendarwidget.shared.timeline

import com.calendarwidget.shared.calendar.Countdown
import com.calendarwidget.shared.calendar.countdown
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.model.EntrySource
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** The words that dates are described with. Both apps have them in their translated strings, under [key]. */
enum class Phrase(val key: String) {
    BUSY("busy"),
    UNTITLED("untitled"),
    TODAY("today"),
    TOMORROW("tomorrow"),
    ONGOING("ongoing"),
    HOURS_SHORT("hours_short"),
    MINUTES_SHORT("minutes_short"),
    UNIT_MINUTES("unit_minutes"),
    ALL_DAY("all_day"),
    UNTIL_DATE("until_date"),
    ENDS_AT("ends_at"),
    LAST_DAY("last_day"),
    BIRTHDAY("birthday"),
    TURNS_AGE("turns_age"),
    SHARED_BY("shared_by"),
    TIMELINE_LATER("timeline_later"),
}

/** Words that depend on a number. */
enum class Plural(val key: String) {
    DAYS_LEFT("days_left"),
    UNIT_HOURS("unit_hours"),
    UNIT_DAYS("unit_days"),
}

/** Turns entries into the words shown in the app and the widget, in the user's language. */
abstract class EntryText {
    protected abstract fun phrase(phrase: Phrase, value: Any? = null): String
    protected abstract fun plural(plural: Plural, count: Int): String

    /** "Thu, Jan 14" */
    abstract fun shortDay(date: LocalDate): String

    /** "Jan 14" */
    protected abstract fun dayMonth(date: LocalDate): String
    abstract fun fullDay(date: LocalDate): String
    abstract fun monthYear(date: LocalDate): String
    abstract fun time(value: LocalTime): String

    /** A whole hour, as short as possible: "15" or "3 PM". */
    abstract fun hour(value: LocalTime): String

    /** What is written below the days that the widget's timeline leaves out. */
    val later: String get() = phrase(Phrase.TIMELINE_LATER)

    fun days(count: Int): String = plural(Plural.DAYS_LEFT, count)

    fun title(entry: CalendarEntry): String = when {
        entry.busyOnly -> phrase(Phrase.BUSY)
        entry.title.isBlank() -> phrase(Phrase.UNTITLED)
        else -> entry.title
    }

    fun daysLeft(entry: CalendarEntry, today: LocalDate): String = when (val days = entry.daysLeft(today)) {
        0 -> phrase(Phrase.TODAY)
        1 -> phrase(Phrase.TOMORROW)
        else -> days(days)
    }

    /** "3 h 20 min" when it's close, "4 days" when it isn't. */
    fun countdown(entry: CalendarEntry, now: Instant, zone: TimeZone): String =
        when (val left = entry.countdown(now, zone)) {
            Countdown.Ongoing -> phrase(Phrase.ONGOING)
            is Countdown.Days -> daysLeft(entry, now.toLocalDateTime(zone).date)
            is Countdown.Hours -> when {
                left.hours == 24 -> days(1)
                left.hours > 24 -> "${days(1)} ${phrase(Phrase.HOURS_SHORT, left.hours - 24)}"
                left.hours == 0 -> phrase(Phrase.MINUTES_SHORT, left.minutes)
                left.minutes == 0 -> phrase(Phrase.HOURS_SHORT, left.hours)
                else -> "${phrase(Phrase.HOURS_SHORT, left.hours)} ${phrase(Phrase.MINUTES_SHORT, left.minutes)}"
            }
        }

    /** The countdown as one large value with a small unit below it: "4" and "days", or only "Today". */
    data class TimeLeft(val value: String, val unit: String?)

    /** [live] is off where the text stays up for a while, and minutes would soon be wrong. */
    fun timeLeft(entry: CalendarEntry, now: Instant, zone: TimeZone, live: Boolean = true): TimeLeft {
        val left = entry.countdown(now, zone)
        return when {
            left == Countdown.Ongoing -> TimeLeft(phrase(Phrase.ONGOING), null)
            left is Countdown.Hours && left.hours == 0 && !live -> TimeLeft("<1", plural(Plural.UNIT_HOURS, 1))
            left is Countdown.Hours && left.hours == 0 -> TimeLeft("${left.minutes}", phrase(Phrase.UNIT_MINUTES))
            left is Countdown.Hours && left.hours < 24 -> {
                val hours = if (left.minutes >= 30) left.hours + 1 else left.hours
                TimeLeft("$hours", plural(Plural.UNIT_HOURS, hours))
            }
            else -> when (val days = entry.daysLeft(now.toLocalDateTime(zone).date)) {
                0 -> TimeLeft(phrase(Phrase.TODAY), null)
                else -> TimeLeft("$days", plural(Plural.UNIT_DAYS, days))
            }
        }
    }

    /** Time, age and whose date it is, for example "10:00 · Private" or "Turns 8 · Sam". */
    fun details(entry: CalendarEntry): String =
        listOfNotNull(whenText(entry), source(entry).takeIf { it.isNotBlank() }).joinToString(" · ")

    /** [details] with the day in front. */
    fun dayAndDetails(entry: CalendarEntry): String =
        listOf(shortDay(entry.date), details(entry)).filter { it.isNotBlank() }.joinToString(" · ")

    fun whenText(entry: CalendarEntry): String? {
        val start = entry.startTime
        val end = entry.endTime
        return when {
            entry.kind == EntryKind.BIRTHDAY -> entry.age?.let { phrase(Phrase.TURNS_AGE, it) } ?: phrase(Phrase.BIRTHDAY)
            entry.endDate > entry.date -> phrase(Phrase.UNTIL_DATE, dayMonth(entry.endDate))
            start == null -> phrase(Phrase.ALL_DAY)
            end == null || end == start -> time(start)
            else -> "${time(start)}–${time(end)}"
        }
    }

    fun until(time: LocalTime): String = phrase(Phrase.UNTIL_DATE, time(time))

    /** What the last day of an event over several days says: "Ends 4:00 PM" or "Last day". */
    fun ending(entry: CalendarEntry): String = entry.endTime?.takeIf { entry.endsAtTime }
        ?.let { phrase(Phrase.ENDS_AT, time(it)) } ?: phrase(Phrase.LAST_DAY)

    fun source(entry: CalendarEntry): String = when (entry.source) {
        EntrySource.SHARED -> phrase(Phrase.SHARED_BY, entry.sourceName)
        else -> entry.sourceName
    }
}
