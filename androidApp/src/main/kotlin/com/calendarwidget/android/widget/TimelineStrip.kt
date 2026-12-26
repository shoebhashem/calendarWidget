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
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.calendarwidget.android.EntryText
import com.calendarwidget.android.MainActivity
import com.calendarwidget.android.R
import com.calendarwidget.android.theme.SkyTheme
import com.calendarwidget.android.timeline.TimelineCard
import com.calendarwidget.android.timeline.TimelineData
import com.calendarwidget.android.timeline.TimelineStyle
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.round

/** How much larger than visible the list is laid out. The same as in widget_strip.xml. */
private const val ENLARGED = 3

private const val PICTURE_QUALITY = 92

/** In pixels. */
private const val OVERLAP = 2

/** Busy days are spread over several pictures, since phones can't show a picture of any width. */
private val MAX_PICTURE_WIDTH = 360.dp

/** Android scrolls back to the wrong end of the first picture if that is wider than the widget. */
private val MAX_FIRST_WIDTH = 190.dp

/** Older versions of Android can't take pictures for a list, or place views at an exact spot. */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
val canSwipeTimeline: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Everything the pictures of one strip depend on. */
data class StripKey(
    val data: TimelineData,
    val theme: SkyTheme,
    val style: TimelineStyle,
    val height: Dp,
    val contentTop: Dp,
)

/** A piece of the strip, ready to be shown. */
class StripPicture(
    val icon: Icon,
    /** In dp. */
    val width: Float,
    /** The picture reaches this much further, below the next one. Without it, light and dark lines show between them. */
    val overlap: Float,
    val cards: List<StripCard>,
)

/** Where a card is in its picture, in dp. */
class StripCard(val card: TimelineCard, val area: Rect)

/** Drawing takes a while, so the pictures are kept for when only something else in the widget changes. */
object StripPictures {
    private const val KEPT = 6
    private val drawn = LinkedHashMap<Pair<StripKey, Configuration>, List<StripPicture>>()

    fun get(context: Context, key: StripKey): List<StripPicture> {
        // Text size and language change the pictures too.
        val full = key to Configuration(context.resources.configuration)
        synchronized(drawn) { drawn[full] }?.let { return it }
        val pictures = draw(context, key)
        synchronized(drawn) {
            drawn[full] = pictures
            while (drawn.size > KEPT) drawn.remove(drawn.keys.first())
        }
        return pictures
    }

    private fun draw(context: Context, key: StripKey): List<StripPicture> {
        val density = pictureDensity(context, maxScale = 3f)
        val style = TimelineStyle.strip(key.style).fitting(key.height, key.contentTop)
        val painter = painter(context, key.data, key.theme, style, density)
        val scale = density.density
        val height = with(density) { key.height.toPx() }
        val top = with(density) { key.contentTop.toPx() }
        return painter.strip().flatMapIndexed { index, part ->
            val whole = Size(part.width, height)
            val cards = painter.cards(part, whole, top)
            val count = ceil(part.width / with(density) { (if (index == 0) MAX_FIRST_WIDTH else MAX_PICTURE_WIDTH).toPx() }).toInt()
            // Whole pixels, so there are no seams.
            val edges = List(count + 1) { if (it == count) part.width else round(part.width * it / count) }
            edges.zipWithNext { left, right ->
                val area = Rect(left, 0f, right, height)
                val overlap = if (right < part.width) OVERLAP else 0
                val bitmap = Bitmap.createBitmap(ceil(area.width).toInt() + overlap, ceil(height).toInt(), Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap.asImageBitmap()).apply { translate(-left, 0f) }
                CanvasDrawScope().draw(density, LayoutDirection.Ltr, canvas, whole) {
                    with(painter) { paintPart(part, top) }
                }
                val shown = cards.filter { (_, card) -> card.overlaps(area) }.map { (card, whole) ->
                    val visible = whole.intersect(area).translate(-left, 0f)
                    StripCard(card, Rect(visible.left / scale, visible.top / scale, visible.right / scale, visible.bottom / scale))
                }
                StripPicture(compressed(bitmap), area.width / scale, overlap / scale, shown)
            }
        }
    }
}

/** The place of the timeline in the widget. widget_strip.xml explains how it can be swiped sideways. */
@RequiresApi(Build.VERSION_CODES.S)
fun emptyStrip(context: Context, size: DpSize): RemoteViews =
    RemoteViews(context.packageName, R.layout.widget_strip).apply {
        val dp = TypedValue.COMPLEX_UNIT_DIP
        // On its side, so its width is the height of the timeline.
        setViewLayoutWidth(R.id.strip, size.height.value * ENLARGED, dp)
        setViewLayoutHeight(R.id.strip, size.width.value * ENLARGED, dp)
        setContentDescription(R.id.strip, context.getString(R.string.timeline_description))
    }

/**
 * Fills the strip in [widget], and moves it to its start if [toNow]. The [widget] has to be the outermost
 * layout: home screens ignore this in any other.
 */
@RequiresApi(Build.VERSION_CODES.S)
fun fillStrip(context: Context, widget: RemoteViews, key: StripKey, toNow: Boolean) {
    val text = EntryText(context)
    val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
    StripPictures.get(context, key).forEachIndexed { index, picture ->
        items.addItem(index.toLong(), partViews(context, picture, key, text))
    }
    widget.setRemoteAdapter(R.id.strip, items.build())
    if (toNow) widget.setScrollPosition(R.id.strip, 0)
    widget.setPendingIntentTemplate(
        R.id.strip,
        // Mutable, because each card adds its own date.
        PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    )
}

@RequiresApi(Build.VERSION_CODES.S)
private fun partViews(context: Context, picture: StripPicture, key: StripKey, text: EntryText): RemoteViews {
    val dp = TypedValue.COMPLEX_UNIT_DIP
    return RemoteViews(context.packageName, R.layout.widget_strip_part).apply {
        setViewLayoutHeight(R.id.strip_row, picture.width * ENLARGED, dp)
        setViewLayoutWidth(R.id.strip_part, picture.width, dp)
        setViewLayoutHeight(R.id.strip_part, key.height.value, dp)
        setViewLayoutWidth(R.id.strip_picture, picture.width + picture.overlap, dp)
        setImageViewIcon(R.id.strip_picture, picture.icon)
        setOnClickFillInIntent(R.id.strip_picture, Intent())
        CARD_IDS.forEachIndexed { index, id ->
            val card = picture.cards.getOrNull(index)
            // The view may be reused for another part.
            setViewVisibility(id, if (card == null) View.GONE else View.VISIBLE)
            if (card != null) {
                setViewLayoutMargin(id, RemoteViews.MARGIN_LEFT, card.area.left, dp)
                setViewLayoutMargin(id, RemoteViews.MARGIN_TOP, card.area.top, dp)
                setViewLayoutWidth(id, card.area.width, dp)
                setViewLayoutHeight(id, card.area.height, dp)
                val entry = card.card.entry
                val time = if (card.card.ending) text.ending(entry) else text.countdown(entry, key.data.now, key.data.zone)
                setContentDescription(id, "${text.title(entry)}, $time")
                setOnClickFillInIntent(id, MainActivity.entryExtras(entry.id))
            }
        }
    }
}

private val CARD_IDS = listOf(
    R.id.strip_card_1, R.id.strip_card_2, R.id.strip_card_3, R.id.strip_card_4,
    R.id.strip_card_5, R.id.strip_card_6, R.id.strip_card_7, R.id.strip_card_8,
    R.id.strip_card_9, R.id.strip_card_10, R.id.strip_card_11, R.id.strip_card_12,
)

/** Compressed, since launchers limit the size of a widget's bitmaps to one and a half screens. */
private fun compressed(bitmap: Bitmap): Icon {
    val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }.toByteArray()
    bitmap.recycle()
    return Icon.createWithData(bytes, 0, bytes.size)
}
