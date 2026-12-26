package com.calendarwidget.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.calendarwidget.android.EntryText
import com.calendarwidget.android.MainActivity
import com.calendarwidget.android.R
import com.calendarwidget.android.theme.SkyTheme
import com.calendarwidget.android.timeline.TimelineData
import com.calendarwidget.android.timeline.TimelineStyle
import com.calendarwidget.shared.model.CalendarEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.ceil

/** How much larger than visible the list is laid out. The same as in widget_strip.xml. */
private const val ENLARGED = 3

private const val PICTURE_QUALITY = 92

/** Before Android 13 a list stays empty when it is inside another part of the widget, as the strip is. */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
val canSwipeTimeline: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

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
    val cards: List<StripCard>,
)

/** Where a card is in its picture, in dp. */
class StripCard(val entry: CalendarEntry, val area: Rect)

/**
 * Drawing takes a while and widgets are put together on the main thread, so
 * the pictures are drawn ahead of that, elsewhere, and kept here.
 */
object StripPictures {
    private const val KEPT = 6
    private val drawn = LinkedHashMap<Pair<StripKey, Configuration>, List<StripPicture>>()

    suspend fun prepare(context: Context, key: StripKey) {
        withContext(Dispatchers.Default) { get(context, key) }
    }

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
        return painter.strip().map { part ->
            val pixels = Size(part.width, with(density) { key.height.toPx() })
            val top = with(density) { key.contentTop.toPx() }
            val bitmap = Bitmap.createBitmap(ceil(pixels.width).toInt(), ceil(pixels.height).toInt(), Bitmap.Config.ARGB_8888)
            CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), pixels) {
                with(painter) { paintPart(part, top) }
            }
            val cards = painter.cards(part, pixels, top).map { (entry, card) ->
                val visible = card.intersect(Rect(Offset.Zero, pixels))
                val scale = density.density
                StripCard(entry, Rect(visible.left / scale, visible.top / scale, visible.right / scale, visible.bottom / scale))
            }
            StripPicture(compressed(bitmap), part.width / density.density, cards)
        }
    }
}

/** The timeline as a row of pictures that can be swiped sideways. widget_strip.xml explains how. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
fun timelineStrip(context: Context, key: StripKey, width: Dp): RemoteViews {
    val text = EntryText(context)
    val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
    StripPictures.get(context, key).forEachIndexed { index, picture ->
        items.addItem(index.toLong(), partViews(context, picture, key, text))
    }
    val dp = TypedValue.COMPLEX_UNIT_DIP
    return RemoteViews(context.packageName, R.layout.widget_strip).apply {
        // On its side, so its width is the height of the timeline.
        setViewLayoutWidth(R.id.strip, key.height.value * ENLARGED, dp)
        setViewLayoutHeight(R.id.strip, width.value * ENLARGED, dp)
        setContentDescription(R.id.strip, context.getString(R.string.timeline_description))
        setRemoteAdapter(R.id.strip, items.build())
        setPendingIntentTemplate(
            R.id.strip,
            // Mutable, because each card adds its own date.
            PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun partViews(context: Context, picture: StripPicture, key: StripKey, text: EntryText): RemoteViews {
    val dp = TypedValue.COMPLEX_UNIT_DIP
    return RemoteViews(context.packageName, R.layout.widget_strip_part).apply {
        setViewLayoutHeight(R.id.strip_row, picture.width * ENLARGED, dp)
        setViewLayoutWidth(R.id.strip_part, picture.width, dp)
        setViewLayoutHeight(R.id.strip_part, key.height.value, dp)
        setImageViewIcon(R.id.strip_picture, picture.icon)
        setOnClickFillInIntent(R.id.strip_picture, Intent())
        // The view may be reused for another part.
        removeAllViews(R.id.strip_cards)
        picture.cards.forEach { card ->
            addView(
                R.id.strip_cards,
                RemoteViews(context.packageName, R.layout.widget_strip_card).apply {
                    setViewLayoutMargin(R.id.strip_card, RemoteViews.MARGIN_LEFT, card.area.left, dp)
                    setViewLayoutMargin(R.id.strip_card, RemoteViews.MARGIN_TOP, card.area.top, dp)
                    setViewLayoutWidth(R.id.strip_card, card.area.width, dp)
                    setViewLayoutHeight(R.id.strip_card, card.area.height, dp)
                    val left = text.countdown(card.entry, key.data.now, key.data.zone)
                    setContentDescription(R.id.strip_card, "${text.title(card.entry)}, $left")
                    setOnClickFillInIntent(R.id.strip_card, MainActivity.entryExtras(card.entry.id))
                },
            )
        }
    }
}

/** Compressed, since launchers limit the size of a widget's bitmaps to one and a half screens. */
private fun compressed(bitmap: Bitmap): Icon {
    val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }.toByteArray()
    bitmap.recycle()
    return Icon.createWithData(bytes, 0, bytes.size)
}

/** Moves the strip of one widget to the next or previous piece, for those who rather tap than swipe. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
fun moveStrip(context: Context, appWidgetId: Int, by: Int) {
    val views = RemoteViews(context.packageName, R.layout.widget_strip)
    views.setRelativeScrollPosition(R.id.strip, by)
    AppWidgetManager.getInstance(context).partiallyUpdateAppWidget(appWidgetId, views)
}
