package com.calendarwidget.android.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.calendarwidget.android.EntryText
import com.calendarwidget.android.MainActivity
import com.calendarwidget.android.R
import com.calendarwidget.android.theme.SkyTheme
import com.calendarwidget.android.timeline.MAX_FONT_SCALE
import com.calendarwidget.android.timeline.StripPart
import com.calendarwidget.android.timeline.TimelineCard
import com.calendarwidget.android.timeline.TimelineData
import com.calendarwidget.android.timeline.TimelinePainter
import com.calendarwidget.android.timeline.TimelineStyle
import com.calendarwidget.android.ui.Figtree
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.floor

/**
 * How far one tap on an arrow moves the timeline, as a share of its width. Half of what was in
 * view stays, so it is easy to follow. The animations in res/anim depend on this.
 */
private const val STEP = 0.5f

private const val PICTURE_QUALITY = 92

private const val MAX_SCALE = 3f

/** In pixels. Days reach this far below the next one. Without it, light and dark lines show between them. */
private const val OVERLAP = 2

/** Older versions of Android can't place views at an exact spot, so there the timeline doesn't slide and its cards can't be tapped. */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
private val canPlaceViews: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Everything a widget's timeline depends on. */
data class StripKey(
    val data: TimelineData,
    val theme: SkyTheme,
    val style: TimelineStyle,
    val width: Dp,
    val height: Dp,
    val contentTop: Dp,
)

/** The whole timeline of a widget, of which only a part is in view. */
class TimelineStrip private constructor(context: Context, private val key: StripKey) {
    private val density = Density(
        minOf(context.resources.displayMetrics.density, MAX_SCALE),
        context.resources.configuration.fontScale.coerceAtMost(MAX_FONT_SCALE),
    )
    private val painter = TimelinePainter(
        context, key.data, key.theme, key.style.fitting(key.height, key.contentTop), density,
        TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr, cacheSize = 64),
        Figtree, EntryText(context),
    )
    private val width = with(density) { key.width.toPx() }
    private val height = with(density) { key.height.toPx() }
    private val top = with(density) { key.contentTop.toPx() }
    private val parts: List<StripPart>

    /** The number of steps to the end. */
    val lastStep: Int

    init {
        val drawn = painter.strip()
        val last = drawn.last()
        lastStep = ceil((last.travel + last.width - width) / (width * STEP)).toInt().coerceAtLeast(0)
        // The last days go on until the last step is full.
        val end = maxOf(last.travel + last.width, width + lastStep * width * STEP)
        parts = drawn.dropLast(1) + last.copy(width = end - last.travel, beforeGap = false)
    }

    /**
     * The timeline after [step] steps. [moved] is 1 or -1 when it comes from the step before or
     * after, and 0 otherwise. The picture then has both places, to slide from one to the other.
     */
    fun views(context: Context, step: Int, moved: Int): RemoteViews {
        val slide = if (canPlaceViews) moved.coerceIn(-1, 1) else 0
        val shown = step.coerceIn(0, lastStep) * width * STEP
        val from = if (slide > 0) shown - width * STEP else shown
        val picture = Rect(from, 0f, from + if (slide == 0) width else width * (1 + STEP), height)
        val layout = when {
            slide > 0 -> R.layout.widget_timeline_forward
            slide < 0 -> R.layout.widget_timeline_back
            else -> R.layout.widget_timeline
        }
        return RemoteViews(context.packageName, layout).apply {
            setImageViewIcon(R.id.timeline_picture, compressed(draw(picture)))
            setContentDescription(R.id.timeline_picture, context.getString(R.string.timeline_description))
            setOnClickPendingIntent(R.id.timeline_picture, open(context, Intent(context, MainActivity::class.java)))
            if (canPlaceViews) {
                val dp = TypedValue.COMPLEX_UNIT_DIP
                setViewLayoutWidth(R.id.timeline_content, picture.width / density.density, dp)
                val cards = cards(Rect(shown, 0f, shown + width, height)).toList()
                val text = EntryText(context)
                CARD_IDS.zip(cards).forEach { (id, placed) ->
                    val (card, area) = placed
                    val scale = density.density
                    setViewVisibility(id, View.VISIBLE)
                    setViewLayoutMargin(id, RemoteViews.MARGIN_LEFT, (area.left - from) / scale, dp)
                    setViewLayoutMargin(id, RemoteViews.MARGIN_TOP, area.top / scale, dp)
                    setViewLayoutWidth(id, area.width / scale, dp)
                    setViewLayoutHeight(id, area.height / scale, dp)
                    val time = if (card.ending) text.ending(card.entry) else text.countdown(card.entry, key.data.now, key.data.zone)
                    setContentDescription(id, "${text.title(card.entry)}, $time")
                    setOnClickPendingIntent(id, open(context, MainActivity.openEntryIntent(context, card.entry.id)))
                }
            }
        }
    }

    private fun open(context: Context, intent: Intent) =
        PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Where the visible part of each card is, on the whole strip. */
    private fun cards(area: Rect): Map<TimelineCard, Rect> {
        val found = LinkedHashMap<TimelineCard, Rect>()
        for (part in partsIn(area)) {
            val bounds = Rect(part.travel, 0f, part.travel + part.width, height).intersect(area)
            for ((card, inPart) in painter.cards(part, Size(part.width, height), top)) {
                val piece = inPart.translate(part.travel, 0f)
                if (!piece.overlaps(bounds)) continue
                val visible = piece.intersect(bounds)
                // A card that goes on past midnight is in both days.
                found[card] = found[card]?.let { Rect(it.left, it.top, maxOf(it.right, visible.right), it.bottom) } ?: visible
            }
        }
        return found
    }

    private fun partsIn(area: Rect) = parts.filter { it.travel < area.right && it.travel + it.width > area.left }

    private fun draw(area: Rect): Bitmap {
        val bitmap = Bitmap.createBitmap(ceil(area.width).toInt(), ceil(height).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap.asImageBitmap())
        for (part in partsIn(area)) {
            // Whole pixels, so there are no seams.
            val left = floor(part.travel - area.left)
            val size = Size(ceil(part.width) + OVERLAP, height)
            canvas.save()
            canvas.translate(left, 0f)
            canvas.clipRect(0f, 0f, size.width, size.height)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, canvas, size) { with(painter) { paintPart(part, top) } }
            canvas.restore()
        }
        return bitmap
    }

    companion object {
        private const val KEPT = 4
        private val made = LinkedHashMap<Pair<StripKey, Configuration>, TimelineStrip>()

        /** Laying out the timeline takes a while, so it is kept for the next tap on an arrow. */
        fun get(context: Context, key: StripKey): TimelineStrip = synchronized(made) {
            // Text size and language change the timeline too.
            val full = key to Configuration(context.resources.configuration)
            made.getOrPut(full) { TimelineStrip(context.applicationContext, key) }
                .also { while (made.size > KEPT) made.remove(made.keys.first()) }
        }
    }
}

private val CARD_IDS = listOf(
    R.id.timeline_card_1, R.id.timeline_card_2, R.id.timeline_card_3, R.id.timeline_card_4,
    R.id.timeline_card_5, R.id.timeline_card_6, R.id.timeline_card_7, R.id.timeline_card_8,
)

/** Compressed, since launchers limit the size of a widget's bitmaps to one and a half screens. */
private fun compressed(bitmap: Bitmap): Icon {
    val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }.toByteArray()
    bitmap.recycle()
    return Icon.createWithData(bytes, 0, bytes.size)
}
