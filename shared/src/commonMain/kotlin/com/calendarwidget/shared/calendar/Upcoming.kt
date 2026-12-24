package com.calendarwidget.shared.calendar

import com.calendarwidget.shared.model.Birthday
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.model.EntrySource
import com.calendarwidget.shared.sharing.SharedBirthday
import com.calendarwidget.shared.sharing.SharedData
import com.calendarwidget.shared.sharing.SharedEvent
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Merges every source into one list sorted by date, without anything that is already over. */
fun buildUpcoming(
    now: Instant,
    zone: TimeZone,
    calendars: List<PhoneCalendar>,
    events: List<PhoneEvent>,
    birthdays: List<Birthday>,
    shared: SharedData,
): List<CalendarEntry> {
    val today = now.toLocalDateTime(zone).date
    val calendarsByKey = calendars.associateBy { it.key }

    val own = events
        .filter { isStillRelevant(it.startsAt, it.endsAt, it.allDay, now, today) }
        .mapNotNull { event ->
            val calendar = calendarsByKey[event.calendarKey] ?: return@mapNotNull null
            val span = span(event.startsAt, event.endsAt, event.allDay, zone)
            CalendarEntry(
                id = "event:${event.calendarKey}:${event.externalId}",
                title = event.title,
                date = span.startDate,
                kind = if (calendar.type == CalendarType.BIRTHDAYS) EntryKind.BIRTHDAY else EntryKind.EVENT,
                source = if (calendar.type == CalendarType.EXTERNAL) EntrySource.EXTERNAL else EntrySource.OWN,
                endDate = span.endDate,
                startTime = span.startTime,
                endTime = span.endTime,
                sourceName = calendar.name,
                location = event.location,
                phoneEventId = event.localEventId,
            )
        }

    val ownBirthdays = birthdays.map { birthday ->
        val date = birthday.nextOccurrence(today)
        CalendarEntry(
            id = "birthday:${birthday.id}",
            title = birthday.name,
            date = date,
            kind = EntryKind.BIRTHDAY,
            age = birthday.ageOn(date),
            birthdayId = birthday.id,
        )
    }

    // The same event can reach us twice: through a calendar both people have
    // on their phones, and through the app. Our own copy wins.
    val ownEventKeys = events.mapTo(mutableSetOf()) { Triple(it.title, it.startsAt, it.endsAt) }
    val sharedEvents = shared.events
        .filter { isStillRelevant(it.startsAt, it.endsAt, it.allDay, now, today) }
        .filter { it.busyOnly || Triple(it.title, it.startsAt, it.endsAt) !in ownEventKeys }
        .map { it.toEntry(shared.nameOf(it.ownerId), zone) }

    val ownBirthdayKeys = birthdays.mapTo(mutableSetOf()) { Triple(it.name.lowercase(), it.month, it.day) }
    val sharedBirthdays = shared.birthdays
        .filter { Triple(it.name.lowercase(), it.month, it.day) !in ownBirthdayKeys }
        .map { it.toEntry(shared.nameOf(it.ownerId), today) }

    return (own + ownBirthdays + sharedEvents + sharedBirthdays).sortedWith(
        // Entries that already started count as today, so they stay next to today's.
        compareBy<CalendarEntry> { maxOf(it.date, today) }
            .thenBy { it.startTime ?: LocalTime(0, 0) }
            .thenBy { it.title }
            .thenBy { it.id },
    )
}

/**
 * When the list looks different next: the first event that ends, or midnight.
 * Widgets refresh then.
 */
fun nextChange(entries: List<CalendarEntry>, now: Instant, zone: TimeZone): Instant {
    val tomorrow = now.toLocalDateTime(zone).date.plus(1, DateTimeUnit.DAY)
    val midnight = tomorrow.atStartOfDayIn(zone)
    // endTime 00:00 means the event ends at that midnight.
    val firstEnd = entries
        .mapNotNull { entry -> entry.endTime?.takeIf { it != LocalTime(0, 0) }?.let { entry.endDate.atTime(it) } }
        .map { it.toInstant(zone) }
        .filter { it > now }
        .minOrNull()
    return if (firstEnd != null && firstEnd < midnight) firstEnd else midnight
}

private data class Span(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val startTime: LocalTime?,
    val endTime: LocalTime?,
)

private fun span(startsAt: Instant, endsAt: Instant, allDay: Boolean, zone: TimeZone): Span {
    if (allDay) {
        val start = startsAt.toLocalDateTime(TimeZone.UTC).date
        val lastDay = endsAt.toLocalDateTime(TimeZone.UTC).date.minus(1, DateTimeUnit.DAY)
        return Span(start, maxOf(start, lastDay), null, null)
    }
    val start = startsAt.toLocalDateTime(zone)
    val end = endsAt.toLocalDateTime(zone)
    // Ending at midnight means it covers the day before, not the day that starts then.
    val endsAtMidnight = end.time == LocalTime(0, 0) && end.date > start.date
    val endDate = if (endsAtMidnight) end.date.minus(1, DateTimeUnit.DAY) else end.date
    return Span(start.date, endDate, start.time, end.time)
}

private fun isStillRelevant(
    startsAt: Instant,
    endsAt: Instant,
    allDay: Boolean,
    now: Instant,
    today: LocalDate,
): Boolean =
    if (allDay) span(startsAt, endsAt, allDay = true, TimeZone.UTC).endDate >= today
    else endsAt > now || startsAt >= now

private fun SharedEvent.toEntry(ownerName: String, zone: TimeZone): CalendarEntry {
    val span = span(startsAt, endsAt, allDay, zone)
    return CalendarEntry(
        id = "shared:$id",
        title = if (busyOnly) "" else title,
        date = span.startDate,
        source = EntrySource.SHARED,
        endDate = span.endDate,
        startTime = span.startTime,
        endTime = span.endTime,
        sourceName = ownerName,
        location = location,
        busyOnly = busyOnly,
    )
}

private fun SharedBirthday.toEntry(ownerName: String, today: LocalDate): CalendarEntry {
    val birthday = Birthday(id, name, month, day, birthYear)
    val date = birthday.nextOccurrence(today)
    return CalendarEntry(
        id = "shared-birthday:$id",
        title = name,
        date = date,
        kind = EntryKind.BIRTHDAY,
        source = EntrySource.SHARED,
        sourceName = ownerName,
        age = birthday.ageOn(date),
    )
}
