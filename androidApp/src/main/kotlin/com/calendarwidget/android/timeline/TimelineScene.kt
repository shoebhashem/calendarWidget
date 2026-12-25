package com.calendarwidget.android.timeline

import com.calendarwidget.shared.calendar.startsAt
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.sky.Forecast
import com.calendarwidget.shared.sky.HourWeather
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.sky.SunTimes
import com.calendarwidget.shared.sky.sunAltitude
import com.calendarwidget.shared.sky.sunTimes
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.offsetAt
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The timeline reaches as far as the upcoming list. */
const val TIMELINE_DAYS = 366

/** What the timeline shows. Positions on it are hours since midnight today, so daylight saving needs no special care. */
data class TimelineData(
    val now: Instant,
    val zone: TimeZone,
    val entries: List<CalendarEntry>,
    val place: Place? = null,
    val forecast: Forecast? = null,
) {
    val today: LocalDate = now.toLocalDateTime(zone).date
    private val origin: Instant = today.atStartOfDayIn(zone)

    /**
     * Without a place the sky still shifts between day and night, for the middle
     * of the time zone. Exact sun times are only shown once the place is known.
     */
    private val latitude = place?.latitude ?: 45.0
    private val longitude = place?.longitude ?: (zone.offsetAt(now).totalSeconds / 240.0)

    private val days = HashMap<LocalDate, SunTimes>()

    fun hour(at: Instant): Float = ((at - origin).inWholeSeconds / 3600.0).toFloat()
    fun instant(hour: Float): Instant = origin + (hour * 3600.0).toLong().seconds
    fun day(hour: Float): LocalDate = instant(hour).toLocalDateTime(zone).date
    fun startOf(day: LocalDate): Float = hour(day.atStartOfDayIn(zone))
    fun altitude(hour: Float): Double = sunAltitude(instant(hour), latitude, longitude)
    fun weather(hour: Float): HourWeather? = forecast?.at(instant(hour))

    /** Null until the place is known. */
    fun sun(day: LocalDate): SunTimes? = place?.let { place ->
        days.getOrPut(day) { sunTimes(day, zone, place.latitude, place.longitude) }
    }

    /** Hours from the start to the end of an entry. Entries without a time cover their whole days. */
    fun span(entry: CalendarEntry): ClosedFloatingPointRange<Float> {
        val dayAfter = startOf(entry.endDate.plus(1, DateTimeUnit.DAY))
        val start = entry.startsAt(zone)?.let(::hour) ?: startOf(entry.date)
        val end = when (val time = entry.endTime) {
            null -> if (entry.startTime == null) dayAfter else start
            LocalTime(0, 0) -> dayAfter
            else -> hour(entry.endDate.atTime(time).toInstant(zone))
        }
        return start..maxOf(start, end)
    }
}

/** An entry's place on the timeline. [lane] 0 is nearest the ground; null when there was no room for a card. */
data class TimelineItem(
    val entry: CalendarEntry,
    val start: Float,
    val end: Float,
    /** Covers whole days, so its card follows along while those days are in view. */
    val allDay: Boolean,
    val lane: Int?,
)

/** Gives each entry the lowest lane where its card doesn't cover another one. */
fun placeItems(data: TimelineData, lanes: Int, cardHours: (CalendarEntry) -> Float): List<TimelineItem> {
    val freeFrom = FloatArray(lanes) { Float.NEGATIVE_INFINITY }
    return data.entries
        .map { it to data.span(it) }
        .sortedBy { (_, span) -> span.start }
        .map { (entry, span) ->
            val allDay = entry.startTime == null
            val until = if (allDay) span.endInclusive else span.start + cardHours(entry)
            val lane = freeFrom.indices.firstOrNull { freeFrom[it] <= span.start }
            if (lane != null) freeFrom[lane] = until
            TimelineItem(entry, span.start, span.endInclusive, allDay, lane)
        }
}
