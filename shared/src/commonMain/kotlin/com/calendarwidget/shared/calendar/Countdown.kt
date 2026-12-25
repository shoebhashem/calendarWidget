package com.calendarwidget.shared.calendar

import com.calendarwidget.shared.model.CalendarEntry
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Time left until an entry, as precise as is useful at that distance. */
sealed interface Countdown {
    /** All-day entries and anything two days away or more. 0 is today. */
    data class Days(val days: Int) : Countdown

    data class Hours(val hours: Int, val minutes: Int) : Countdown

    data object Ongoing : Countdown
}

fun CalendarEntry.startsAt(zone: TimeZone): Instant? = startTime?.let { date.atTime(it).toInstant(zone) }

fun CalendarEntry.countdown(now: Instant, zone: TimeZone): Countdown {
    val today = now.toLocalDateTime(zone).date
    val start = startsAt(zone)
    if (start == null) return if (date < today) Countdown.Ongoing else Countdown.Days(daysLeft(today))
    if (start <= now) return Countdown.Ongoing
    // Rounded up, so it never claims there is less time left than there is.
    val minutes = ((start - now).inWholeSeconds + 59) / 60
    return if (minutes < 48 * 60) Countdown.Hours((minutes / 60).toInt(), (minutes % 60).toInt())
    else Countdown.Days(daysLeft(today))
}

/**
 * The entry to count down to: the first that hasn't started. A long trip that
 * is already going on would otherwise hide everything after it.
 */
fun List<CalendarEntry>.nextUp(now: Instant, zone: TimeZone): CalendarEntry? =
    firstOrNull { it.countdown(now, zone) != Countdown.Ongoing } ?: firstOrNull()
