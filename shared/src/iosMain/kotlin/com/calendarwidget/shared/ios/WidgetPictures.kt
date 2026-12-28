package com.calendarwidget.shared.ios

import com.calendarwidget.shared.calendar.nextChange
import com.calendarwidget.shared.calendar.nextUp
import com.calendarwidget.shared.calendar.startsAt
import com.calendarwidget.shared.data.LocalData
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.timeline.Rect
import com.calendarwidget.shared.timeline.STRIP_STEP
import com.calendarwidget.shared.timeline.Size
import com.calendarwidget.shared.timeline.SkyTheme
import com.calendarwidget.shared.timeline.TimelineData
import com.calendarwidget.shared.timeline.TimelinePainter
import com.calendarwidget.shared.timeline.TimelineStrip
import com.calendarwidget.shared.timeline.TimelineStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.localeIdentifier
import platform.UIKit.UIImageJPEGRepresentation
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private const val MAX_ON_TIMELINE = 60
private const val PICTURE_QUALITY = 0.92

/** The widget's timeline keeps up with the time in steps of this long. */
private val WIDGET_STEP = 30.minutes

/** Sizes in points. */
class WidgetSize(
    val width: Double,
    /** Of the timeline. 0 when only the list is shown. */
    val skyHeight: Double,
    /** Room for the countdown on top of the sky. */
    val headerHeight: Double,
    /** The small widget has room for the sky, but not for events. */
    val showsEvents: Boolean,
    val rows: Int,
    val fontScale: Double,
    /** Pixels in a point. */
    val scale: Double,
)

/** What the phone and the app knew at one moment. */
private class Known(val local: LocalData, val entries: List<CalendarEntry>, val zone: TimeZone)

/**
 * Draws the widget. Keeps what it read and drew, because someone who taps an arrow waits for the
 * result: when they tap, the widget asks for the same moment again, at another step.
 */
class WidgetSource {
    private val oneAtATime = Mutex()
    private val known = LinkedHashMap<Instant, Known>()
    private val strips = LinkedHashMap<String, WidgetStrip>()

    /** With [again], this moment was drawn before, and what was known then is still good. */
    @Throws(Exception::class)
    suspend fun content(at: NSDate, filter: EntryFilter, step: Int, size: WidgetSize, again: Boolean): WidgetContent =
        withContext(Dispatchers.Default) { oneAtATime.withLock { draw(at.toInstant(), filter, step, size, again) } }

    private suspend fun draw(now: Instant, filter: EntryFilter, step: Int, size: WidgetSize, again: Boolean): WidgetContent {
        val known = known[now]?.takeIf { again } ?: read(now).also { known.keep(now, it, MOMENTS) }
        val zone = known.zone
        val local = known.local
        val theme = SkyTheme.named(local.theme)
        val entries = known.entries.filter(filter::matches)
        val next = entries.nextUp(now, zone)
        val text = IosEntryText()
        // The first is already above the timeline.
        val listed = entries.filter { it != next || size.skyHeight == 0.0 }.take(size.rows)
        val changes = listOfNotNull(nextChange(entries, now, zone), entries.firstNotNullOfOrNull { it.startsAt(zone)?.takeIf { start -> start > now } })
        val strip = if (size.skyHeight == 0.0) null else {
            val shown = if (size.showsEvents) entries.take(MAX_ON_TIMELINE) else emptyList()
            val data = TimelineData(now, zone, shown, local.place, local.forecast)
            val language = NSLocale.currentLocale.localeIdentifier
            val key = "$data ${theme.name} ${size.width} ${size.skyHeight} ${size.headerHeight} ${size.fontScale} ${size.scale} $language"
            strips[key] ?: WidgetStrip(data, theme, size, PictureFiles(key)).also { strips.keep(key, it, STRIPS) }
        }
        val at = step.coerceIn(0, strip?.lastStep ?: 0)
        return WidgetContent(
            theme = ThemeItem.named(local.theme),
            next = next?.let { EntryItem(it, text, theme, now, zone, live = false) },
            rows = listed.map { EntryItem(it, text, theme, now, zone, live = false) },
            step = at,
            lastStep = strip?.lastStep ?: 0,
            pieces = strip?.pieces(at).orEmpty(),
            cards = strip?.cards(at).orEmpty(),
            nextChange = minOf(changes.min(), now + WIDGET_STEP).toNSDate(),
        )
    }

    /** Does what can wait until the widget is on the screen. */
    fun cleanUp() = PictureFiles.removeOld()

    private suspend fun read(now: Instant): Known {
        val store = Daysight.newStore()
        return Known(store.get(), Daysight.entries(store, now), TimeZone.currentSystemDefault())
    }

    private fun <K, V> LinkedHashMap<K, V>.keep(key: K, value: V, most: Int) {
        remove(key)
        put(key, value)
        while (size > most) remove(keys.first())
    }

    private companion object {
        /** A widget has a few of them, and there can be widgets of three sizes. */
        const val MOMENTS = 12

        /** These take more memory, of which iOS gives widgets little. */
        const val STRIPS = 4
    }
}

class WidgetContent internal constructor(
    val theme: ThemeItem,
    val next: EntryItem?,
    val rows: List<EntryItem>,
    val step: Int,
    val lastStep: Int,
    val pieces: List<WidgetPiece>,
    val cards: List<WidgetCard>,
    /** When it should be drawn anew. */
    val nextChange: NSDate,
)

/**
 * A piece of the timeline that is one step wide. The pieces next to the ones in view are there too, so that
 * the timeline slides when an arrow is tapped: the same piece is then at another place. There are enough for
 * two quick taps.
 */
class WidgetPiece internal constructor(val index: Int, val left: Double, val width: Double, val jpeg: NSData)

/** Where a card is, to make it react to taps. */
class WidgetCard internal constructor(
    val entryId: String, val label: String, val left: Double, val top: Double, val width: Double, val height: Double,
)

private class WidgetStrip(private val data: TimelineData, theme: SkyTheme, private val size: WidgetSize, private val files: PictureFiles) {
    private val area = Size(size.width.toFloat(), size.skyHeight.toFloat())
    private val style = when {
        size.skyHeight < LOW -> TimelineStyle.SmallWidget
        size.skyHeight < TALL || !size.showsEvents -> TimelineStyle.LowWidget
        else -> TimelineStyle.Widget
    }.fitting(size.skyHeight.toFloat(), size.headerHeight.toFloat())
    private val text = IosEntryText()
    private val strip = TimelineStrip(
        TimelinePainter(data, theme, style, density = 1f, IosRuler(size.fontScale.coerceAtMost(MAX_FONT_SCALE)), text),
        area, size.headerHeight.toFloat(),
    )
    val lastStep = strip.lastStep

    fun cards(step: Int): List<WidgetCard> {
        val shown = strip.shown(step)
        return strip.cards(shown).map { (card, place) ->
            val time = if (card.ending) text.ending(card.entry) else text.countdown(card.entry, data.now, data.zone)
            WidgetCard(
                card.entry.id, "${text.title(card.entry)}, $time",
                (place.left - shown.left).toDouble(), place.top.toDouble(), place.width.toDouble(), place.height.toDouble(),
            )
        }
    }

    fun pieces(step: Int): List<WidgetPiece> {
        val inView = (1 / STRIP_STEP).toInt()
        // The small widget has no arrows.
        val spare = if (size.showsEvents) SPARE else 0
        val near = maxOf(step - spare, 0)..minOf(step + inView - 1 + spare, lastStep + inView - 1)
        return near.map { index ->
            // Reaches a little below the next one, so that no line shows between them.
            WidgetPiece(index, (index - step) * pieceWidth.toDouble(), pieceWidth + 1.0, files.get(index) { draw(index) })
        }
    }

    private val pieceWidth = area.width * STRIP_STEP

    private fun draw(index: Int): NSData {
        val left = index * pieceWidth
        val part = Rect(left, 0f, left + pieceWidth + 1, area.height)
        val image = picture(Size(part.width, part.height), size.scale) { strip.draw(it, part) }
        return checkNotNull(UIImageJPEGRepresentation(image, PICTURE_QUALITY))
    }

    private companion object {
        /** Below these heights, the ground is lower so that events keep their room. */
        const val LOW = 190.0
        const val TALL = 262.0

        /** Pieces on each side of those in view. */
        const val SPARE = 2
    }
}
