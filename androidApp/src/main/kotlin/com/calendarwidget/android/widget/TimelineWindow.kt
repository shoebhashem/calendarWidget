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
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.calendarwidget.android.AndroidEntryText
import com.calendarwidget.android.MainActivity
import com.calendarwidget.android.R
import com.calendarwidget.android.timeline.AndroidSkyCanvas
import com.calendarwidget.android.timeline.ComposeRuler
import com.calendarwidget.android.timeline.EntryIcons
import com.calendarwidget.android.timeline.MAX_FONT_SCALE
import com.calendarwidget.android.timeline.toCompose
import com.calendarwidget.shared.timeline.EntryText
import com.calendarwidget.shared.timeline.Rect
import com.calendarwidget.shared.timeline.Size
import com.calendarwidget.shared.timeline.SkyTheme
import com.calendarwidget.shared.timeline.TimelineData
import com.calendarwidget.shared.timeline.TimelinePainter
import com.calendarwidget.shared.timeline.TimelineStrip
import com.calendarwidget.shared.timeline.TimelineStyle
import java.io.ByteArrayOutputStream
import kotlin.math.ceil

private const val PICTURE_QUALITY = 92

internal const val MAX_SCALE = 3f

/** Older versions of Android can't place views at an exact spot, so there the cards of the timeline can't be tapped. */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
private val canPlaceViews: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Everything a widget's timeline depends on. */
data class WindowKey(
    val data: TimelineData,
    val theme: SkyTheme,
    val style: TimelineStyle,
    val width: Dp,
    val height: Dp,
    val contentTop: Dp,
)

/** The timeline of a widget as Android's home screens can show it: as pictures, with a view on top of each card. */
class TimelineWindow private constructor(private val context: Context, private val key: WindowKey) {
    private val density = Density(
        minOf(context.resources.displayMetrics.density, MAX_SCALE),
        context.resources.configuration.fontScale.coerceAtMost(MAX_FONT_SCALE),
    )
    private val size = with(density) { Size(key.width.toPx(), key.height.toPx()) }
    private val strip = TimelineStrip(
        TimelinePainter(
            key.data, key.theme, key.style.fitting(key.height.value, key.contentTop.value), density.density,
            ComposeRuler(TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr, cacheSize = 64), density),
            AndroidEntryText(context),
        ),
        size, with(density) { key.contentTop.toPx() },
    )

    val lastStep: Int get() = strip.lastStep

    private val pictures = LinkedHashMap<Int, Icon>()

    /** The timeline after [step] steps, together with the other [pages] that taps on the arrows can go to at once. */
    fun views(context: Context, step: Int, pages: TimelinePages): RemoteViews {
        val flipper = RemoteViews(context.packageName, R.layout.widget_timeline_pages)
        for (at in pages.steps) {
            // The timeline can be shorter when the phone is turned.
            val shown = if (at == step) step.coerceIn(0, lastStep) else at
            if (shown <= lastStep) flipper.addView(SLOT_IDS[pages.slot(at)], page(context, shown))
        }
        flipper.setDisplayedChild(R.id.timeline_pages, pages.slot(step))
        return RemoteViews(context.packageName, R.layout.widget_timeline).apply {
            // Android keeps the views that Glance adds, and would slide between unrelated pages. These are always new.
            removeAllViews(R.id.timeline)
            addView(R.id.timeline, flipper)
        }
    }

    private fun page(context: Context, step: Int) = RemoteViews(context.packageName, R.layout.widget_timeline_page).apply {
        val shown = strip.shown(step)
        setImageViewIcon(R.id.timeline_picture, picture(step))
        setContentDescription(R.id.timeline_picture, context.getString(R.string.timeline_description))
        setOnClickPendingIntent(R.id.timeline_picture, open(context, Intent(context, MainActivity::class.java)))
        if (canPlaceViews) {
            val dp = TypedValue.COMPLEX_UNIT_DIP
            val scale = density.density
            val text = AndroidEntryText(context)
            CARD_IDS.zip(strip.cards(shown).toList()).forEach { (id, placed) ->
                val (card, area) = placed
                setViewVisibility(id, View.VISIBLE)
                setViewLayoutMargin(id, RemoteViews.MARGIN_LEFT, (area.left - shown.left) / scale, dp)
                setViewLayoutMargin(id, RemoteViews.MARGIN_TOP, area.top / scale, dp)
                setViewLayoutWidth(id, area.width / scale, dp)
                setViewLayoutHeight(id, area.height / scale, dp)
                val time = if (card.ending) text.ending(card.entry) else text.countdown(card.entry, key.data.now, key.data.zone)
                setContentDescription(id, "${text.title(card.entry)}, $time")
                setOnClickPendingIntent(id, open(context, MainActivity.openEntryIntent(context, card.entry.id)))
            }
        }
    }

    /** Kept, so that after a tap only the pages that are new have to be drawn. */
    private fun picture(step: Int): Icon = synchronized(pictures) {
        val icon = pictures.remove(step) ?: compressed(draw(strip.shown(step)))
        pictures[step] = icon
        while (pictures.size > TimelinePages.MAX) pictures.remove(pictures.keys.first())
        icon
    }

    private fun open(context: Context, intent: Intent) =
        PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun draw(area: Rect): Bitmap {
        val bitmap = Bitmap.createBitmap(ceil(area.width).toInt(), ceil(size.height).toInt(), Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(area.width, size.height).toCompose()) {
            strip.draw(AndroidSkyCanvas(this, EntryIcons(context), Size(area.width, size.height)), area)
        }
        return bitmap
    }

    companion object {
        private const val KEPT = 4
        private val made = LinkedHashMap<Pair<WindowKey, Configuration>, TimelineWindow>()

        /** Laying out the timeline takes a while, so it is kept for the next tap on an arrow. */
        fun get(context: Context, key: WindowKey): TimelineWindow = synchronized(made) {
            // Text size and language change the timeline too.
            val full = key to Configuration(context.resources.configuration)
            made.getOrPut(full) { TimelineWindow(context.applicationContext, key) }
                .also { while (made.size > KEPT) made.remove(made.keys.first()) }
        }
    }
}

internal val SLOT_IDS = listOf(
    R.id.timeline_slot_1, R.id.timeline_slot_2, R.id.timeline_slot_3, R.id.timeline_slot_4,
    R.id.timeline_slot_5, R.id.timeline_slot_6, R.id.timeline_slot_7, R.id.timeline_slot_8,
)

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
