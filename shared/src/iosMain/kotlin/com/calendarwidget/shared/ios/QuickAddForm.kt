package com.calendarwidget.shared.ios

import com.calendarwidget.shared.calendar.NewEvent
import com.calendarwidget.shared.calendar.QuickAdd
import com.calendarwidget.shared.calendar.parseQuickAdd
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.timeline.SkyTheme
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import kotlin.time.Duration.Companion.hours

/** Reads 5/6 the way the iPhone's region writes dates. */
private fun read(input: String, now: LocalDateTime): QuickAdd {
    val order = NSDateFormatter.dateFormatFromTemplate("Md", 0u, NSLocale.currentLocale).orEmpty()
    return parseQuickAdd(input, now, dayFirst = order.indexOf('d') < order.indexOf('M'))
}

/** An end before the start means the next day. */
private fun QuickAdd.end(start: LocalDateTime): LocalDateTime? =
    endTime?.let { if (it > start.time) LocalDateTime(start.date, it) else LocalDateTime(start.date.plus(1, DateTimeUnit.DAY), it) }

/** What a line such as "Dentist Thursday 14:00" says, together with a day and time that were tapped. */
class QuickAddForm(
    input: String,
    tappedDate: NSDate?,
    tappedTime: NSDate?,
    private val calendarKey: String?,
    themeName: String,
    now: NSDate,
) {
    private val zone = TimeZone.currentSystemDefault()
    private val today = now.toLocal(zone).date
    private val read = read(input, now.toLocal(zone))
    private val day = tappedDate?.toLocal(zone)?.date ?: read.date ?: today
    private val at = if (read.birthday) null else tappedTime?.toLocal(zone)?.time?.let { LocalTime(it.hour, it.minute) } ?: read.time
    private val timeTapped = tappedTime != null

    val title: String get() = read.title
    val birthday: Boolean get() = read.birthday
    val dateKnown: Boolean = tappedDate != null || read.date != null
    val hasTime: Boolean get() = at != null

    /** These change when a different day or time is written, which then replaces the tapped one. */
    val writtenDate: String? get() = read.date?.toString()
    val writtenTime: String? get() = read.time?.toString()

    /** For the pickers. Without a time it's the next whole hour. */
    val date: NSDate = day.at(at ?: LocalTime((now.toLocal(zone).hour + 1) % 24, 0), zone)

    /** Everything but the day someone was born can wait for a guess. */
    val canSave: Boolean = read.title.isNotBlank() && if (read.birthday) dateKnown else calendarKey != null

    /** The date as it will look in the list. */
    val preview: EntryItem = EntryItem(
        CalendarEntry(
            "new", read.title, day, if (read.birthday) EntryKind.BIRTHDAY else EntryKind.EVENT,
            startTime = at, age = read.birthYear?.let { day.year - it },
        ),
        IosEntryText(), SkyTheme.named(themeName), now.toInstant(), zone, live = true,
    )

    val chips: List<DayChip> = listOf(
        "today" to today,
        "tomorrow" to today.plus(1, DateTimeUnit.DAY),
        "next_week" to today.plus(7 - today.dayOfWeek.ordinal, DateTimeUnit.DAY),
    ).map { (label, chipDay) -> DayChip(label, chipDay.toNSDate(zone), dateKnown && chipDay == day) }

    @Throws(Exception::class)
    suspend fun save() {
        if (read.birthday) return Daysight.core.saveBirthday(null, read.title, day.month.number, day.day, read.birthYear)
        val key = checkNotNull(calendarKey) { "No calendar to save to" }
        val start = LocalDateTime(day, at ?: LocalTime(0, 0))
        val startsAt = start.toInstant(zone)
        val endsAt = read.end(start).takeIf { !timeTapped }?.toInstant(zone) ?: (startsAt + 1.hours)
        Daysight.core.addEvent(if (at == null) allDayEvent(key, read.title, null, day, day) else NewEvent(key, read.title, null, startsAt, endsAt, false))
    }
}

/** [label] is a key in the translated strings. */
class DayChip internal constructor(val label: String, val date: NSDate, val selected: Boolean)

/** All-day events run from midnight to midnight in UTC, and the end day is not included. */
internal fun allDayEvent(calendarKey: String, title: String, location: String?, first: LocalDate, last: LocalDate) = NewEvent(
    calendarKey, title, location,
    first.atStartOfDayIn(TimeZone.UTC), last.plus(1, DateTimeUnit.DAY).atStartOfDayIn(TimeZone.UTC), allDay = true,
)

/** What the full form starts with. */
class FormDraft(input: String, now: NSDate) {
    private val zone = TimeZone.currentSystemDefault()
    private val read = read(input, now.toLocal(zone))
    private val nextHour = (now.toInstant() + 1.hours).toNSDate().toLocal(zone).let { LocalDateTime(it.date, LocalTime(it.hour, 0)) }
    private val from = read.date?.let { LocalDateTime(it, read.time ?: nextHour.time) } ?: nextHour

    val birthday: Boolean get() = read.birthday
    val title: String get() = read.title
    val allDay: Boolean = read.date != null && read.time == null
    val start: NSDate = from.toInstant(zone).toNSDate()
    val end: NSDate = (read.end(from)?.toInstant(zone) ?: (from.toInstant(zone) + 1.hours)).toNSDate()

    /** 0 when no day was written. */
    val day: Int = read.date?.day ?: 0
    val month: Int = read.date?.month?.number ?: 1
    val birthYear: String = read.birthYear?.toString().orEmpty()
}
