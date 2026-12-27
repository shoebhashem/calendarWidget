package com.calendarwidget.shared.ios

import com.calendarwidget.shared.calendar.nextChange
import com.calendarwidget.shared.calendar.nextUp
import com.calendarwidget.shared.calendar.startsAt
import com.calendarwidget.shared.data.LocalStore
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
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.UIKit.UIImageJPEGRepresentation
import kotlin.time.Duration.Companion.minutes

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

/** Reads the dates once, and draws the widget for one or more moments. */
class WidgetSource {
    private val store: LocalStore = Daysight.newStore()

    @Throws(Exception::class)
    suspend fun content(at: NSDate, filter: EntryFilter, step: Int, size: WidgetSize): WidgetContent = withContext(Dispatchers.Default) {
        val now = at.toInstant()
        val zone = TimeZone.currentSystemDefault()
        val local = store.get()
        val theme = SkyTheme.named(local.theme)
        val entries = Daysight.entries(store, now).filter(filter::matches)
        val next = entries.nextUp(now, zone)
        val text = IosEntryText()
        // The first is already above the timeline.
        val listed = entries.filter { it != next || size.skyHeight == 0.0 }.take(size.rows)
        val changes = listOfNotNull(nextChange(entries, now, zone), entries.firstNotNullOfOrNull { it.startsAt(zone)?.takeIf { start -> start > now } })
        val strip = if (size.skyHeight == 0.0) null else WidgetStrip(
            TimelineData(now, zone, if (size.showsEvents) entries.take(MAX_ON_TIMELINE) else emptyList(), local.place, local.forecast),
            theme, size, step,
        )
        WidgetContent(
            theme = ThemeItem.named(local.theme),
            next = next?.let { EntryItem(it, text, theme, now, zone, live = false) },
            rows = listed.map { EntryItem(it, text, theme, now, zone, live = false) },
            step = strip?.step ?: 0,
            lastStep = strip?.lastStep ?: 0,
            pieces = strip?.pieces.orEmpty(),
            cards = strip?.cards.orEmpty(),
            nextChange = minOf(changes.min(), now + WIDGET_STEP).toNSDate(),
        )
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
 * the timeline slides when an arrow is tapped: the same piece is then at another place.
 */
class WidgetPiece internal constructor(val index: Int, val left: Double, val width: Double, val jpeg: NSData)

/** Where a card is, to make it react to taps. */
class WidgetCard internal constructor(
    val entryId: String, val label: String, val left: Double, val top: Double, val width: Double, val height: Double,
)

private class WidgetStrip(data: TimelineData, theme: SkyTheme, private val size: WidgetSize, wanted: Int) {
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
    val step = wanted.coerceIn(0, lastStep)
    private val shown = strip.shown(step)

    val cards = strip.cards(shown).map { (card, place) ->
        val time = if (card.ending) text.ending(card.entry) else text.countdown(card.entry, data.now, data.zone)
        WidgetCard(
            card.entry.id, "${text.title(card.entry)}, $time",
            (place.left - shown.left).toDouble(), place.top.toDouble(), place.width.toDouble(), place.height.toDouble(),
        )
    }

    val pieces = run {
        val pieceWidth = area.width * STRIP_STEP
        val inView = (1 / STRIP_STEP).toInt()
        (maxOf(step - 1, 0)..minOf(step + inView, lastStep + inView - 1)).map { index ->
            val left = index * pieceWidth
            // Reaches a little below the next one, so that no line shows between them.
            val part = Rect(left, 0f, left + pieceWidth + 1, area.height)
            val image = picture(Size(part.width, part.height), size.scale) { strip.draw(it, part) }
            WidgetPiece(
                index, (left - shown.left).toDouble(), part.width.toDouble(),
                checkNotNull(UIImageJPEGRepresentation(image, PICTURE_QUALITY)),
            )
        }
    }

    private companion object {
        /** Below these heights, the ground is lower so that events keep their room. */
        const val LOW = 190.0
        const val TALL = 262.0
    }
}
