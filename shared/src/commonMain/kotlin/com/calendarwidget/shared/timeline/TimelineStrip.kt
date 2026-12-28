package com.calendarwidget.shared.timeline

import kotlin.math.ceil
import kotlin.math.floor

/**
 * How far one tap on an arrow moves the widget's timeline, as a share of its width. Half of what
 * was in view stays, so it is easy to follow. Android's animations in res/anim-v31 depend on this.
 */
const val STRIP_STEP = 0.5f

/** In pixels. Days reach this far below the next one. Without it, light and dark lines show between them. */
private const val OVERLAP = 2

/** The whole timeline of a widget, of which only a part is in view. */
class TimelineStrip(private val painter: TimelinePainter, private val size: Size, private val contentTop: Float) {
    private val step = size.width * STRIP_STEP
    private val parts: List<StripPart>

    /** The number of steps to the end. */
    val lastStep: Int

    init {
        val drawn = painter.strip()
        val last = drawn.last()
        lastStep = ceil((last.travel + last.width - size.width) / step).toInt().coerceAtLeast(0)
        // The last days go on until the last step is full.
        val end = maxOf(last.travel + last.width, size.width + lastStep * step)
        parts = drawn.dropLast(1) + last.copy(width = end - last.travel, beforeGap = false)
    }

    /** What is in view after this many steps. */
    fun shown(steps: Int): Rect {
        val left = steps.coerceIn(0, lastStep) * step
        return Rect(left, 0f, left + size.width, size.height)
    }

    /** Where the visible part of each card is, on the whole strip. */
    fun cards(area: Rect): Map<TimelineCard, Rect> {
        val found = LinkedHashMap<TimelineCard, Rect>()
        for (part in partsIn(area)) {
            val bounds = Rect(part.travel, 0f, part.travel + part.width, size.height).intersect(area)
            for ((card, inPart) in painter.cards(part, Size(part.width, size.height), contentTop)) {
                val piece = inPart.moved(part.travel)
                if (!piece.overlaps(bounds)) continue
                val visible = piece.intersect(bounds)
                // A card that goes on past midnight is in both days.
                found[card] = found[card]?.let { Rect(it.left, it.top, maxOf(it.right, visible.right), it.bottom) } ?: visible
            }
        }
        return found
    }

    fun draw(canvas: SkyCanvas, area: Rect) {
        for (part in partsIn(area)) {
            // Whole pixels, so there are no seams.
            canvas.part(floor(part.travel - area.left), ceil(part.width) + OVERLAP) {
                with(painter) { paintPart(part, contentTop) }
            }
        }
    }

    private fun partsIn(area: Rect) = parts.filter { it.travel < area.right && it.travel + it.width > area.left }
}
