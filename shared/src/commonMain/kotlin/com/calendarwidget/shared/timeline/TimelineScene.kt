package com.calendarwidget.shared.timeline

import com.calendarwidget.shared.calendar.startsAt
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.sky.Forecast
import com.calendarwidget.shared.sky.HourWeather
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.sky.SunTimes
import com.calendarwidget.shared.sky.sunAltitude
import com.calendarwidget.shared.sky.sunTimes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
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

    /** The hours that the card for the end of an entry stands for, or null when the entry gets no such card. */
    fun ending(entry: CalendarEntry): ClosedFloatingPointRange<Float>? {
        // The card for what goes on now already tells when it ends today.
        if (entry.endDate <= maxOf(entry.date, today)) return null
        val span = span(entry)
        // A party that goes on past midnight isn't an event over several days.
        if (span.endInclusive - span.start < LONG_EVENT_HOURS) return null
        return if (entry.endsAtTime) span.endInclusive..span.endInclusive else startOf(entry.endDate)..span.endInclusive
    }
}

private const val LONG_EVENT_HOURS = 12

/** Whether an entry ends during its last day, not with it. */
val CalendarEntry.endsAtTime: Boolean get() = endTime != null && endTime != LocalTime(0, 0)

/** An entry has one card for its start, and another for its end when that is on a later day. */
data class TimelineCard(val entry: CalendarEntry, val ending: Boolean = false)

/** A card's place on the timeline. [lane] 0 is nearest the ground; null when there was no room for a card. */
data class TimelineItem(
    val card: TimelineCard,
    val start: Float,
    val end: Float,
    val allDay: Boolean,
    val lane: Int?,
    /** Left edge of its card in pixels. To the right of [start] when another card is in the way there. */
    val left: Float,
) {
    val entry: CalendarEntry get() = card.entry
    val ending: Boolean get() = card.ending
}

/**
 * A piece of the widget's timeline, which leaves out days without events.
 * Hours count from midnight today, like everywhere on the timeline.
 */
data class StripPart(
    val from: Float,
    val to: Float,
    /** Midnight after the shown day. */
    val dayEnd: Float,
    /** Pixels of the whole timeline before this piece. */
    val scroll: Float,
    /** Pixels of the strip before this piece, without the days that are left out. */
    val travel: Float,
    val width: Float,
    /** Days left out here; 0 for a piece that shows a day. */
    val skipped: Int = 0,
    val afterGap: Boolean = false,
    val beforeGap: Boolean = false,
)

/** What [TimelineLayout] needs to know about cards, in pixels. */
class CardSizes(
    val width: (TimelineCard) -> Float,
    val lanes: Int,
    /** Free room to the right of each card. */
    val gap: Float,
    /** How far a card may move away from its time before the day gets wider instead. */
    val smallShift: Float,
)

/** How much wider than an empty day a full one may get. */
private const val MAX_STRETCH = 12f
private const val STRETCH_STEP = 0.25f

/**
 * Where everything is on the timeline, in pixels from midnight today. Cards
 * never cover each other: a day with much going on is wider than an empty one,
 * and what still doesn't fit moves a little to the right.
 */
class TimelineLayout(data: TimelineData, private val hourWidth: Float, sizes: CardSizes, firstHour: Float) {
    /**
     * Where the scale may change, in hours and in pixels: at the current time
     * and at each midnight. The part of today that is over is never stretched.
     */
    private val hours = FloatArray(TIMELINE_DAYS + 2)
    private val pixels = FloatArray(TIMELINE_DAYS + 2)
    val items: List<TimelineItem>

    init {
        for (day in 1..TIMELINE_DAYS) hours[day + 1] = data.startOf(data.today.plus(day, DateTimeUnit.DAY))
        hours[1] = data.hour(data.now).coerceIn(0.01f, hours[2] - 0.01f)
        val spans = data.entries.flatMap { entry ->
            listOfNotNull(
                TimelineCard(entry) to data.span(entry),
                data.ending(entry)?.let { TimelineCard(entry, ending = true) to it },
            )
        }.sortedBy { (_, span) -> span.start }
        // What has begun already is shown at the start.
        fun anchor(span: ClosedFloatingPointRange<Float>) = maxOf(span.start, firstHour)
        val byStretch = spans.groupBy { (_, span) -> indexIn(hours, anchor(span)) }
        val placed = mutableListOf<TimelineItem>()
        var free = FloatArray(sizes.lanes) { Float.NEGATIVE_INFINITY }
        for (i in 0 until hours.lastIndex) {
            val entries = byStretch[i]
            var width = (hours[i + 1] - hours[i]) * hourWidth
            if (entries != null) {
                val steps = if (i == 0) 0 else ((MAX_STRETCH - 1) / STRETCH_STEP).toInt()
                val tries = List(steps + 1) { step ->
                    val stretch = 1 + step * STRETCH_STEP
                    place(entries, i, hourWidth * stretch, free, sizes, ::anchor) to stretch
                }
                // No card may move into the next day, unless there are too many for any width.
                val fitting = tries.filter { (cards, stretch) -> cards.lastLeft - pixels[i] <= width * stretch }.ifEmpty { tries.takeLast(1) }
                val best = fitting.firstOrNull { (cards, _) -> cards.shift <= sizes.smallShift }
                    // Moving cards a lot is worse than making the day a bit wider.
                    ?: fitting.minBy { (cards, stretch) -> cards.shift + (stretch - 1) * width * 0.15f }
                placed += best.first.items
                free = best.first.free
                width *= best.second
            }
            pixels[i + 1] = pixels[i] + width
        }
        items = placed
    }

    private class Placed(val items: List<TimelineItem>, val free: FloatArray, val shift: Float, val lastLeft: Float)

    private fun place(
        entries: List<Pair<TimelineCard, ClosedFloatingPointRange<Float>>>,
        index: Int,
        hourWidth: Float,
        before: FloatArray,
        sizes: CardSizes,
        anchor: (ClosedFloatingPointRange<Float>) -> Float,
    ): Placed {
        val free = before.copyOf()
        var shift = 0f
        var last = 0f
        val items = entries.map { (card, span) ->
            val wanted = pixels[index] + (anchor(span) - hours[index]) * hourWidth
            // The lowest of the lanes where it can be closest to its time.
            val lane = free.indices.minByOrNull { maxOf(free[it], wanted) }
            val left = if (lane == null) wanted else maxOf(free[lane], wanted)
            if (lane != null) free[lane] = left + sizes.width(card) + sizes.gap
            shift = maxOf(shift, left - wanted)
            last = maxOf(last, left)
            val allDay = if (card.ending) !card.entry.endsAtTime else card.entry.startTime == null
            TimelineItem(card, span.start, span.endInclusive, allDay, lane, left)
        }
        return Placed(items, free, shift, last)
    }

    private fun indexIn(edges: FloatArray, value: Float): Int {
        var low = 0
        var high = edges.lastIndex
        while (high - low > 1) {
            val middle = (low + high) / 2
            if (edges[middle] <= value) low = middle else high = middle
        }
        return low
    }

    /** Hours before today are as wide as in an empty day. */
    fun x(hour: Float): Float {
        if (hour < 0) return hour * hourWidth
        val i = indexIn(hours, hour)
        return pixels[i] + (hour - hours[i]) * (pixels[i + 1] - pixels[i]) / (hours[i + 1] - hours[i])
    }

    fun hour(x: Float): Float {
        if (x < 0) return x / hourWidth
        val i = indexIn(pixels, x)
        return hours[i] + (x - pixels[i]) * (hours[i + 1] - hours[i]) / (pixels[i + 1] - pixels[i])
    }

    val width: Float get() = pixels.last()
}
