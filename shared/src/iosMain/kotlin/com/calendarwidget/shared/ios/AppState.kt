package com.calendarwidget.shared.ios

import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.calendar.nextChange
import com.calendarwidget.shared.calendar.nextUp
import com.calendarwidget.shared.data.LocalData
import com.calendarwidget.shared.model.Birthday
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.sharing.Connection
import com.calendarwidget.shared.sharing.ConnectionStatus
import com.calendarwidget.shared.timeline.SkyTheme
import com.calendarwidget.shared.timeline.TimelineData
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import platform.Foundation.NSDate
import kotlin.time.Instant

/** Everything the app shows, as it was at one moment. */
class AppState internal constructor(
    internal val local: LocalData,
    private val entries: List<CalendarEntry>,
    private val phoneCalendars: List<PhoneCalendar>,
    val calendarAccess: Boolean,
    private val loadedAt: Instant,
    private val zone: TimeZone,
) {
    val theme: ThemeItem get() = ThemeItem.named(local.theme)
    val hasPlace: Boolean get() = local.place != null
    val usesPhoneLocation: Boolean get() = local.place?.isPhoneLocation == true
    val placeName: String? get() = local.place?.name
    val calendars: List<CalendarItem> = phoneCalendars.map { CalendarItem(it, local.isEnabled(it)) }

    /** The calendars a new event can go to, the likeliest first. */
    val calendarsForNewEvents: List<CalendarItem> = local.calendarsForNewEvents(phoneCalendars).map { CalendarItem(it, true) }
    val requests: List<Connection> get() = local.shared.connections.filter { it.status == ConnectionStatus.PENDING }
    val connections: List<Connection> get() = local.shared.connections.filter { it.status == ConnectionStatus.ACCEPTED }
    val sentRequests: List<String> get() = local.sentRequests

    fun birthday(id: String): Birthday? = local.birthdays.firstOrNull { it.id == id }

    /** Whether something ended since this was loaded. */
    fun outdated(now: NSDate): Boolean = now.toInstant() >= nextChange(entries, loadedAt, zone) || zone != TimeZone.currentSystemDefault()

    fun upcoming(filter: EntryFilter, now: NSDate, fontScale: Double) = UpcomingView(entries, filter, local, now.toInstant(), zone, fontScale)

    fun entry(id: String, now: NSDate): EntryItem? = entries.firstOrNull { it.id == id }
        ?.let { EntryItem(it, IosEntryText(), SkyTheme.named(local.theme), now.toInstant(), zone, live = true) }
}

/** The first screen: the next date, the timeline and the list. */
class UpcomingView internal constructor(
    all: List<CalendarEntry>, filter: EntryFilter, local: LocalData, now: Instant, zone: TimeZone, fontScale: Double,
) {
    val next: EntryItem?
    val months: List<MonthItem>
    val isEmpty: Boolean
    val timeline: AppTimeline

    init {
        val shown = all.filter(filter::matches)
        val text = IosEntryText()
        val theme = SkyTheme.named(local.theme)
        val today = now.toLocalDateTime(zone).date
        fun item(entry: CalendarEntry) = EntryItem(entry, text, theme, now, zone, live = true)
        val first = shown.nextUp(now, zone)
        next = first?.let(::item)
        months = shown.filter { it != first }
            .groupBy { maxOf(it.date, today).let { day -> LocalDate(day.year, day.month, 1) } }
            .map { (month, entries) -> MonthItem(text.monthYear(month), entries.map(::item)) }
        isEmpty = shown.isEmpty()
        timeline = AppTimeline(TimelineData(now, zone, shown, local.place, local.forecast), theme, fontScale)
    }
}
