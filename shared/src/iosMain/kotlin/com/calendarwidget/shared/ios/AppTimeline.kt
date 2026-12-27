package com.calendarwidget.shared.ios

import com.calendarwidget.shared.timeline.Offset
import com.calendarwidget.shared.timeline.Size
import com.calendarwidget.shared.timeline.SkyTheme
import com.calendarwidget.shared.timeline.TimelineData
import com.calendarwidget.shared.timeline.TimelinePainter
import com.calendarwidget.shared.timeline.TimelineStyle
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import platform.Foundation.NSLock
import platform.UIKit.UIImage

/** The hours stand close together, so larger text would overlap. The list follows the iPhone's text size fully. */
const val MAX_FONT_SCALE = 1.15

/** The app's scrolling timeline, drawn in pieces that lie next to each other. Positions are points after midnight today. */
class AppTimeline internal constructor(private val data: TimelineData, theme: SkyTheme, fontScale: Double) {
    // The painter remembers what it measured, and pictures are drawn in the background.
    private val lock = NSLock()
    private val painter = TimelinePainter(
        data, theme, TimelineStyle.App, density = 1f, IosRuler(fontScale.coerceAtMost(MAX_FONT_SCALE)), IosEntryText(),
    )

    val width: Double = painter.totalWidth.toDouble()
    val now: Double = painter.position(data.now).toDouble()

    /** The left edge of an entry, or null when it isn't on the timeline. */
    fun position(entryId: String): Double? = locked { data.entries.firstOrNull { it.id == entryId }?.let { painter.position(it).toDouble() } }

    /** Where the morning is this many days from the day at [position]. */
    fun morning(position: Double, days: Int): Double = locked {
        val day = painter.dayAt(position.toFloat()).plus(days, DateTimeUnit.DAY)
        painter.startOf(day).toDouble() + painter.startOf(data.today.plus(1, DateTimeUnit.DAY)) / 4
    }

    /** How far everything moved to the left since [earlier], which is only at midnight. */
    fun shift(earlier: AppTimeline): Double =
        if (earlier.data.today == data.today) 0.0 else earlier.locked { earlier.painter.startOf(data.today).toDouble() }

    fun entryAt(x: Double, y: Double, height: Double, contentTop: Double): String? = locked {
        painter.entryAt(Offset(x.toFloat(), y.toFloat()), 0f, Size(painter.totalWidth, height.toFloat()), contentTop.toFloat())?.id
    }

    /** The piece of the timeline that starts at [left]. */
    fun image(left: Double, width: Double, height: Double, contentTop: Double, scale: Double): UIImage = locked {
        picture(Size(width.toFloat(), height.toFloat()), scale) { canvas ->
            with(painter) { canvas.paintPiece(left.toFloat(), contentTop.toFloat()) }
        }
    }

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}
