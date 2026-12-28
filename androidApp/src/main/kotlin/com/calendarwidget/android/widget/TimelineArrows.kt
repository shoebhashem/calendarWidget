package com.calendarwidget.android.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.ui.unit.DpSize
import androidx.core.content.edit
import com.calendarwidget.android.R
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** After this long the widget is back at now for sure, should [ReturnToNow] not have run. */
private val LOOK_AHEAD_LIFETIME = 10.minutes

/** Widgets are drawn anew every half hour, or a little later. */
private val MOMENT_LIFETIME = 45.minutes

/** How long a home screen may take to load a whole widget. A new update makes it stop. */
private const val LOADING_MILLIS = 700L

/** A little longer than the slide, which loading new pages could disturb. */
private val SOON = 400.milliseconds

/** After the last tap. */
private val LATER = 1200.milliseconds

/** What the home screen's memory may be used for by one widget's pages, which it keeps uncompressed. */
private const val PAGES_BYTES = 20_000_000f

/**
 * The part of the timeline that a widget has loaded. A page's slot depends only on its step, so when newer
 * pages arrive, those that were there already keep their slot.
 */
data class TimelinePages(val steps: IntRange, val slots: Int) {
    fun slot(step: Int): Int = step % slots

    companion object {
        const val MIN = 3
        const val MAX = 8

        /** More to come than gone by, because people mostly look ahead. */
        fun around(step: Int, slots: Int): TimelinePages {
            val first = (step - slots / 3).coerceAtLeast(0)
            return TimelinePages(first until first + slots, slots)
        }

        /** How many pages of the largest of these [sizes] a home screen has memory for. */
        fun slots(context: Context, sizes: List<DpSize>): Int {
            val density = minOf(context.resources.displayMetrics.density, MAX_SCALE)
            val largest = sizes.maxOf { it.width.value * it.height.value } * density * density * 4
            return if (largest <= 0f) MIN else (PAGES_BYTES / largest).toInt().coerceIn(MIN, MAX)
        }
    }
}

/** Where the arrows have moved the timeline of each widget, and which pages its home screen has. */
class TimelinePosition(context: Context) {
    private val context = context.applicationContext
    private val manager = AppWidgetManager.getInstance(context)
    private val stored: SharedPreferences = context.getSharedPreferences("timeline-position", Context.MODE_PRIVATE)

    /** The pages a widget had before its last whole update, and when that was. */
    private class Update(val before: TimelinePages?, val at: Long)

    private val updates = HashMap<Int, Update>()

    /** How many taps on the arrow the timeline is ahead of now. */
    @Synchronized
    fun step(widget: Int): Int {
        val moved = Instant.fromEpochMilliseconds(stored.getLong("moved-$widget", 0))
        return if (Clock.System.now() - moved < LOOK_AHEAD_LIFETIME) stored.getInt("step-$widget", 0) else 0
    }

    /** What a tap on an arrow leads to. */
    enum class Move {
        /** Nothing, at either end of the timeline. */
        NONE,

        /** The page was there already, and slides in. */
        SLIDING,

        /** The same, but it's one of the last. */
        SLIDING_NEAR_END,

        /** The home screen needs a whole update to show it. */
        MISSING,
    }

    /** Does what a tap needs right away. Everything else can wait until the timeline has moved. */
    @Synchronized
    fun move(widget: Int, by: Int, last: Int): Move {
        val before = step(widget)
        val step = (before + by).coerceIn(0, last)
        if (step == before) return Move.NONE
        val update = updates[widget]?.takeIf { SystemClock.elapsedRealtime() - it.at < LOADING_MILLIS }
        val pages = when {
            update == null -> pages(widget)
            // It may be replaced by this one before it is on the screen.
            else -> pages(widget)?.sharedWith(update.before)
        }
        val slides = pages != null && step in pages.steps && before in pages.steps
        if (slides) {
            val layout = stored.getInt("layout-$widget", 0)
            manager.partiallyUpdateAppWidget(widget, turnPage(context.packageName, layout, pages, before, step))
        }
        stored.edit {
            putInt("step-$widget", step)
            putLong("moved-$widget", Clock.System.now().toEpochMilliseconds())
            if (slides && update != null) putPages(widget, pages)
        }
        return when {
            !slides -> Move.MISSING
            minOf(step + 2, last) in pages.steps && maxOf(step - 1, 0) in pages.steps -> Move.SLIDING
            else -> Move.SLIDING_NEAR_END
        }
    }

    /** Sends the whole widget, unless the timeline was moved away from [step] while it was drawn. */
    @Synchronized
    fun update(widget: Int, step: Int, pages: TimelinePages, moment: Instant, views: RemoteViews): Boolean {
        if (step(widget) != step) return false
        updates[widget] = Update(pages(widget), SystemClock.elapsedRealtime())
        manager.updateAppWidget(widget, views)
        stored.edit {
            putPages(widget, pages)
            putInt("layout-$widget", views.layoutId)
            putLong("moment-$widget", moment.toEpochMilliseconds())
        }
        return true
    }

    /** The moment that the widget's timeline starts at. Null when that is too long ago to go on with. */
    @Synchronized
    fun drawnFor(widget: Int): Instant? =
        Instant.fromEpochMilliseconds(stored.getLong("moment-$widget", 0)).takeIf { Clock.System.now() - it in Duration.ZERO..MOMENT_LIFETIME }

    /** False when it was there already. */
    @Synchronized
    fun returnToNow(widget: Int): Boolean {
        val moved = step(widget) > 0
        stored.edit { remove("step-$widget") }
        return moved
    }

    @Synchronized
    fun forget(widgets: IntArray) = stored.edit {
        for (widget in widgets) for (key in listOf("step", "moved", "first", "count", "slots", "layout", "moment")) remove("$key-$widget")
    }

    private fun pages(widget: Int): TimelinePages? {
        val slots = stored.getInt("slots-$widget", 0)
        if (slots == 0) return null
        val first = stored.getInt("first-$widget", 0)
        return TimelinePages(first until first + stored.getInt("count-$widget", 0), slots)
    }

    private fun SharedPreferences.Editor.putPages(widget: Int, pages: TimelinePages) {
        putInt("first-$widget", pages.steps.first)
        putInt("count-$widget", pages.steps.count())
        putInt("slots-$widget", pages.slots)
    }

    private fun TimelinePages.sharedWith(other: TimelinePages?): TimelinePages? =
        if (other?.slots != slots) null
        else copy(steps = maxOf(steps.first, other.steps.first)..minOf(steps.last, other.steps.last))

    companion object {
        private var instance: TimelinePosition? = null

        /** The one for the whole app. */
        @Synchronized
        fun get(context: Context): TimelinePosition = instance ?: TimelinePosition(context).also { instance = it }
    }
}

/**
 * The smallest update that slides to another page. [layout] is the one the widget has, because
 * home screens build the widget anew for any other.
 */
fun turnPage(packageName: String, layout: Int, pages: TimelinePages, from: Int, to: Int) =
    RemoteViews(packageName, layout).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Widgets can't choose another animation, so to slide back all is mirrored, and each page once more.
            val side = if (to > from) 1f else -1f
            setFloat(R.id.timeline_pages, "setScaleX", side)
            SLOT_IDS.forEachIndexed { slot, id ->
                setFloat(id, "setScaleX", side)
                // After a quick second tap, the page before these two would still be sliding away, over them.
                setFloat(id, "setAlpha", if (slot == pages.slot(from) || slot == pages.slot(to)) 1f else 0f)
            }
        }
        setDisplayedChild(R.id.timeline_pages, pages.slot(to))
    }

/** A tap on an arrow. Moves the timeline without waiting for anything to be read or drawn. */
class ArrowTap : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val move = TimelinePosition.get(context).move(widget, intent.getIntExtra(BY, 0), intent.getIntExtra(LAST, 0))
        // Not with goAsync, because Android only delivers the next tap when that is finished.
        when (move) {
            TimelinePosition.Move.NONE -> Unit
            TimelinePosition.Move.SLIDING -> UpcomingWidget.redrawAfter(context, widget, LATER)
            TimelinePosition.Move.SLIDING_NEAR_END -> UpcomingWidget.redrawAfter(context, widget, SOON)
            TimelinePosition.Move.MISSING -> UpcomingWidget.redrawAfter(context, widget)
        }
        ReturnToNow.schedule(context)
    }

    companion object {
        private const val BY = "by"
        private const val LAST = "last"

        fun intent(context: Context, widget: Int, by: Int, last: Int): Intent = Intent(context, ArrowTap::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
            .putExtra(BY, by)
            .putExtra(LAST, last)
            // Someone is waiting.
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
    }
}
