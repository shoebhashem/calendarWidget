package com.calendarwidget.android.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalGlanceId
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionSendBroadcast
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.runComposition
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.calendarwidget.android.AndroidEntryText
import com.calendarwidget.android.MainActivity
import com.calendarwidget.android.QuickAddActivity
import com.calendarwidget.android.R
import com.calendarwidget.android.calendarCore
import com.calendarwidget.android.entryIcon
import com.calendarwidget.android.sync.RefreshWorker
import com.calendarwidget.android.timeline.color
import com.calendarwidget.android.ui.darkColors
import com.calendarwidget.android.ui.filterLabel
import com.calendarwidget.android.ui.lightColors
import com.calendarwidget.shared.calendar.Countdown
import com.calendarwidget.shared.calendar.countdown
import com.calendarwidget.shared.calendar.nextUp
import com.calendarwidget.shared.calendar.startsAt
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.sky.Forecast
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.timeline.EntryText
import com.calendarwidget.shared.timeline.SkyTheme
import com.calendarwidget.shared.timeline.TimelineData
import com.calendarwidget.shared.timeline.TimelineStyle
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone

/** Below this width there is only room for the countdown. */
private val NARROW = 200.dp

/** From this width the countdown and the buttons next to it have room to be large. */
private val WIDE = 300.dp

/** From this height the list is open until the user closes it. */
private val TALL = 272.dp

/** Below this height hours and days share a row, so that events keep room for two rows. */
private val LOW = 262.dp

/** The timeline is the main part, so the list gets no more than it needs to be useful. */
private const val SKY_SHARE = 0.66f

/** The bar above the list and one row. */
private val MIN_LIST_HEIGHT = 108.dp

/** With less there is no room for events. */
private val MIN_SKY_HEIGHT = 164.dp

/** The bar with the arrows, below the timeline. */
private val BAR_HEIGHT = 52.dp

private val ARROW_SIZE = 48.dp
/** Keeps a thumb from hitting the wrong arrow. */
private val ARROW_GAP = 40.dp

private val ADD_SIZE = 52.dp
private val ADD_MARGIN = 10.dp

/** The add button's size and margin where it is in the bar. */
private val SMALL_ADD_SIZE = 44.dp
private val SMALL_ADD_MARGIN = 4.dp

/** Height the countdown takes on top of the sky. */
private val HEADER_HEIGHT = 64.dp

/**
 * Android passes everything to the launcher in one message of at most 0.5 MB, with one layout for each way
 * the phone can be turned. A row takes about 8 KB. The app shows the rest.
 */
private const val MAX_ROWS = 20

private const val MAX_ON_TIMELINE = 60

private val REUSE_FOR = 15.minutes

data class WidgetData(
    val entries: List<CalendarEntry>,
    val now: Instant,
    val zone: TimeZone = TimeZone.currentSystemDefault(),
    val place: Place? = null,
    val forecast: Forecast? = null,
    val theme: SkyTheme = SkyTheme.DAWN,
    /** What the clock that ticking countdowns go by showed at [now]. */
    val realtime: Long = SystemClock.elapsedRealtime(),
) {
    fun at(moment: Instant) = copy(now = moment, realtime = realtime - (now - moment).inWholeMilliseconds)

    fun shown(view: WidgetView): List<CalendarEntry> = entries.filter(view.filter::matches)
}

/** What the user changed on one widget by tapping it. */
data class WidgetView(
    val filter: EntryFilter = EntryFilter.ALL,
    /** How many taps on the arrow the timeline is ahead of now. */
    val step: Int = 0,
    /** Null until the user opens or closes the list. */
    val list: Boolean? = null,
)

/** What fits in a widget of this size. */
private class WidgetLayout(val size: DpSize, view: WidgetView) {
    val narrow = size.width < NARROW
    val list = !narrow && (view.list ?: (size.height >= TALL))
    val skyHeight = when {
        list -> minOf(size.height * SKY_SHARE, size.height - MIN_LIST_HEIGHT)
        narrow -> size.height
        // A bar only fits when that leaves enough for the timeline.
        else -> (size.height - BAR_HEIGHT).takeIf { it >= MIN_SKY_HEIGHT } ?: size.height
    }.takeIf { !list || it >= MIN_SKY_HEIGHT } ?: 0.dp // Too low for both: the list takes the place of the timeline.
    val bar = skyHeight < size.height
    val style = if (skyHeight < LOW || narrow) TimelineStyle.LowWidget else TimelineStyle.Widget

    fun strip(context: Context, data: WidgetData, entries: List<CalendarEntry>): TimelineWindow {
        val shown = if (narrow) emptyList() else entries.take(MAX_ON_TIMELINE)
        val timeline = TimelineData(data.now, data.zone, shown, data.place, data.forecast)
        return TimelineWindow.get(context, WindowKey(timeline, data.theme, style, size.width, skyHeight, HEADER_HEIGHT))
    }
}

/** The widget for one moment. */
class UpcomingWidget(private val data: WidgetData, private val view: WidgetView, private val pages: TimelinePages) : GlanceAppWidget() {
    // The exact size, because the timeline is a picture made to fit.
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) =
        provideContent { WidgetContent(data, view, pages, LocalSize.current) }

    companion object {
        val FILTER_KEY = stringPreferencesKey("filter")
        val LIST_KEY = booleanPreferencesKey("list")

        private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Keeps an older picture from replacing a newer one. */
        private val oneAtATime = Mutex()

        /** Reused for taps, because pictures drawn for the same moment don't have to be drawn again. */
        private var loaded: WidgetData? = null

        private suspend fun load(context: Context): WidgetData {
            val core = context.calendarCore
            val entries = core.upcoming()
            val local = core.store.get()
            return WidgetData(
                entries, Instant.fromEpochMilliseconds(System.currentTimeMillis()), TimeZone.currentSystemDefault(),
                local.place, local.forecast, SkyTheme.named(local.theme),
            )
        }

        suspend fun refreshAll(context: Context) = refresh(context, widgetIds(context))

        /** Goes on when the screen that asked for it closes. */
        fun refreshInBackground(context: Context) {
            inBackground { refreshAll(context) }
        }

        fun returnInBackground(context: Context) {
            inBackground { returnToNow(context) }
        }

        private fun inBackground(block: suspend () -> Unit): Job =
            background.launch {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("UpcomingWidget", "Drawing the widget failed", e)
                }
            }

        /** After a tap on another button than the arrows. */
        suspend fun redraw(context: Context, id: GlanceId) =
            refresh(context, intArrayOf(GlanceAppWidgetManager(context).getAppWidgetId(id)), reuse = REUSE_FOR)

        private val planned = HashMap<Int, Job>()

        /** Replaces what was planned for this widget before, so that nothing is drawn while the arrows are still being tapped. */
        fun redrawAfter(context: Context, appWidgetId: Int, wait: Duration = Duration.ZERO) = synchronized(planned) {
            planned.remove(appWidgetId)?.cancel()
            planned[appWidgetId] = inBackground {
                delay(wait)
                refresh(context.applicationContext, intArrayOf(appWidgetId), sameMoment = true)
            }
        }

        /** Undoes taps on the arrows. */
        suspend fun returnToNow(context: Context) {
            val position = TimelinePosition.get(context)
            refresh(context, widgetIds(context).filter(position::returnToNow).toIntArray(), reuse = REUSE_FOR)
        }

        fun widgetIds(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, UpcomingWidgetReceiver::class.java))

        suspend fun refresh(
            context: Context,
            appWidgetIds: IntArray,
            reuse: Duration = Duration.ZERO,
            /** For the moment that the widget shows already, so that nothing in its timeline shifts. */
            sameMoment: Boolean = false,
        ) = withContext(Dispatchers.Default) {
            oneAtATime.withLock {
                if (appWidgetIds.isEmpty()) return@withLock
                val position = TimelinePosition.get(context)
                val moment = if (sameMoment) position.drawnFor(appWidgetIds.first()) else null
                val data = loaded?.takeIf { if (moment != null) it.now == moment else Clock.System.now() - it.now < reuse }
                    ?: load(context).let { if (moment != null) it.at(moment) else it }.also { loaded = it }
                val manager = GlanceAppWidgetManager(context)
                appWidgetIds.forEach { appWidgetId ->
                    val id = manager.getGlanceIdBy(appWidgetId)
                    val state = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
                    val sizes = manager.getAppWidgetSizes(id)
                    do {
                        val view = viewFrom(state, position.step(appWidgetId))
                        val pages = pagesOf(context, view, sizes)
                        val views = widgetViews(context, data, view, sizes, id, pages)
                        // Again when an arrow was tapped in the meantime, because this would undo it.
                    } while (!position.update(appWidgetId, view.step, pages, data.now, views))
                }
            }
        }
    }
}

/** The pages of the timeline for a widget that can have these [sizes]. */
fun pagesOf(context: Context, view: WidgetView, sizes: List<DpSize>): TimelinePages =
    TimelinePages.around(view.step, TimelinePages.slots(context, sizes.map { DpSize(it.width, WidgetLayout(it, view).skyHeight) }))

/**
 * Puts the widget together, for each of the [sizes] it can have. Each on its own, because Glance
 * then gives all of them the same layout, which [turnPage] needs to know.
 */
@OptIn(ExperimentalGlanceApi::class)
suspend fun widgetViews(
    context: Context,
    data: WidgetData,
    view: WidgetView,
    sizes: List<DpSize>,
    id: GlanceId,
    pages: TimelinePages = pagesOf(context, view, sizes),
): RemoteViews {
    val views = sizes.distinct().associateWith {
        UpcomingWidget(data, view, pages).runComposition(context, id, sizes = listOf(it)).first()
    }
    return when {
        views.size == 1 -> views.values.single()
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            RemoteViews(views.mapKeys { (size, _) -> SizeF(size.width.value, size.height.value) })
        else -> RemoteViews(views.maxBy { it.key.width }.value, views.minBy { it.key.width }.value)
    }
}

class UpcomingWidgetReceiver : AppWidgetProvider() {
    override fun onEnabled(context: Context) = RefreshWorker.redrawSoon(context)

    override fun onDeleted(context: Context, appWidgetIds: IntArray) = TimelinePosition.get(context).forget(appWidgetIds)

    override fun onDisabled(context: Context) = ReturnToNow.cancel(context)

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) =
        inBackground { UpcomingWidget.refresh(context, appWidgetIds) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, options: Bundle) =
        inBackground { UpcomingWidget.refresh(context, intArrayOf(appWidgetId)) }
}

internal fun BroadcastReceiver.inBackground(block: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
        try {
            block()
        } catch (e: Exception) {
            Log.w("UpcomingWidget", "Drawing the widget failed", e)
        } finally {
            pending.finish()
        }
    }
}

/** Tapping the filter moves to the next one. */
class NextFilterAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        change(context, glanceId) { state ->
            val next = (filterFrom(state[UpcomingWidget.FILTER_KEY]).ordinal + 1) % EntryFilter.entries.size
            state[UpcomingWidget.FILTER_KEY] = EntryFilter.entries[next].name
        }
}

class ShowListAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        change(context, glanceId) { state -> state[UpcomingWidget.LIST_KEY] = parameters[SHOW] ?: true }

    companion object {
        val SHOW = ActionParameters.Key<Boolean>("show")
    }
}

private suspend fun change(context: Context, id: GlanceId, block: (MutablePreferences) -> Unit) {
    updateAppWidgetState(context, id) { block(it) }
    UpcomingWidget.redraw(context, id)
}

internal fun filterFrom(name: String?): EntryFilter =
    EntryFilter.entries.firstOrNull { it.name == name } ?: EntryFilter.ALL

private fun viewFrom(state: Preferences, step: Int) =
    WidgetView(filterFrom(state[UpcomingWidget.FILTER_KEY]), step, state[UpcomingWidget.LIST_KEY])

private val White = ColorProvider(Color.White, Color.White)

/** The app's colours for this theme, in light and dark mode. */
private class WidgetColors(theme: SkyTheme) {
    private val light = lightColors(theme)
    private val dark = darkColors(theme)
    val background = pick { it.surface }
    val text = pick { it.onSurface }
    val muted = pick { it.onSurfaceVariant }
    val accent = pick { it.primary }
    val faded = pick { lerp(it.onSurfaceVariant, it.surface, 0.65f) }
    val chip = pick { it.primaryContainer }
    val onChip = pick { it.onPrimaryContainer }

    private fun pick(color: (ColorScheme) -> Color) = ColorProvider(color(light), color(dark))
}

@Composable
private fun WidgetContent(data: WidgetData, view: WidgetView, pages: TimelinePages, size: DpSize) {
    val context = LocalContext.current
    val text = AndroidEntryText(context)
    val layout = remember(size, view) { WidgetLayout(size, view) }
    val skyHeight = layout.skyHeight
    val colors = WidgetColors(data.theme)
    val entries = data.shown(view)
    val next = entries.nextUp(data.now, data.zone)
    val strip = if (skyHeight > 0.dp) remember(data, entries, layout, context) { layout.strip(context, data, entries) } else null

    Box(
        GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(colors.background),
        contentAlignment = Alignment.BottomEnd,
    ) {
        Column(GlanceModifier.fillMaxSize()) {
            if (strip != null) {
                Sky(data, strip, next, view, pages, text, layout)
            }
            if (layout.bar) {
                Bar(strip, view, layout.list, colors)
            }
            if (layout.list) {
                LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    items(entries.filter { it != next || skyHeight == 0.dp }.take(MAX_ROWS), itemId = { it.id.hashCode().toLong() }) { entry ->
                        EntryRow(entry, data, text, colors)
                    }
                }
            }
        }
        // In the corner that a thumb reaches most easily.
        val inBar = layout.bar && !layout.list
        Box(GlanceModifier.padding(if (inBar) SMALL_ADD_MARGIN else ADD_MARGIN)) {
            val primary = data.theme.primary.color.let { ColorProvider(it, it) }
            val size = if (layout.narrow) 40.dp else if (inBar) SMALL_ADD_SIZE else ADD_SIZE
            if (layout.bar) AddButton(size, colors.accent, colors.background) else AddButton(size, White, primary)
        }
    }
}

@Composable
private fun Sky(
    data: WidgetData,
    strip: TimelineWindow,
    next: CalendarEntry?,
    view: WidgetView,
    pages: TimelinePages,
    text: EntryText,
    layout: WidgetLayout,
) {
    val context = LocalContext.current
    val narrow = layout.narrow
    val size = DpSize(layout.size.width, layout.skyHeight)
    val open = next?.let { openEntry(it) } ?: quickAdd()
    Box(GlanceModifier.fillMaxWidth().height(size.height).background(data.theme.night.top.color)) {
        val timeline = remember(strip, view, pages) { strip.views(context, view.step, pages) }
        AndroidRemoteViews(timeline, GlanceModifier.fillMaxSize())
        Column(GlanceModifier.fillMaxWidth().padding(start = 14.dp, top = 6.dp, end = 8.dp)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(GlanceModifier.defaultWeight().clickable(open)) {
                    if (next == null) {
                        Text(
                            context.getString(R.string.widget_empty),
                            style = TextStyle(color = White, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        )
                    } else {
                        CountdownText(next, data, text, if (size.width < WIDE) 25 else 30)
                    }
                }
                if (!narrow && !layout.bar) {
                    // So low that the top is within reach too.
                    Arrow(-1, strip, view, 40.dp, OnSkyButton, White, FadedWhite)
                    Spacer(GlanceModifier.width(28.dp))
                    Arrow(1, strip, view, 40.dp, OnSkyButton, White, FadedWhite)
                    Spacer(GlanceModifier.width(12.dp))
                    RoundButton(R.drawable.ic_down, R.string.widget_show_list, showList(true), OnSkyButton, White, 40.dp)
                }
            }
            if (next != null) {
                Row(GlanceModifier.clickable(open), verticalAlignment = Alignment.CenterVertically) {
                    Icon(entryIcon(next), White, 16)
                    Spacer(GlanceModifier.width(5.dp))
                    Text(
                        // The date is on the timeline, except where there is no room for that.
                        text = if (narrow) text.title(next) else "${text.title(next)} · ${text.shortDay(next.date)}",
                        style = TextStyle(color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun quickAdd() = actionStartActivity(QuickAddActivity.intent(LocalContext.current))

/** Stands out from the other buttons, because it is the one that is used most. */
@Composable
private fun AddButton(size: Dp, background: androidx.glance.unit.ColorProvider, color: androidx.glance.unit.ColorProvider) {
    val description = LocalContext.current.getString(R.string.widget_add)
    Box(
        GlanceModifier
            .size(size)
            .cornerRadius(size / 2)
            .background(background)
            .clickable(quickAdd())
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(R.drawable.ic_add, color, 26) }
}

/**
 * Fades when it can't go further, but stays, so that the other arrow doesn't move below the thumb. The
 * widget also keeps the same views that way, and home screens can update it without building it anew.
 */
@Composable
private fun Arrow(
    by: Int,
    strip: TimelineWindow,
    view: WidgetView,
    size: Dp,
    background: androidx.glance.unit.ColorProvider,
    color: androidx.glance.unit.ColorProvider,
    faded: androidx.glance.unit.ColorProvider,
) {
    val context = LocalContext.current
    val widget = GlanceAppWidgetManager(context).getAppWidgetId(LocalGlanceId.current)
    val possible = view.step.coerceIn(0, strip.lastStep) + by in 0..strip.lastStep
    RoundButton(
        if (by > 0) R.drawable.ic_next else R.drawable.ic_prev,
        if (by > 0) R.string.widget_forward else R.string.widget_back,
        actionSendBroadcast(ArrowTap.intent(context, widget, by, strip.lastStep)),
        if (possible) background else Transparent,
        if (possible) color else faded,
        size,
    )
}

private fun showList(show: Boolean) = actionRunCallback<ShowListAction>(actionParametersOf(ShowListAction.SHOW to show))

/** Ticks by itself during the last day. */
@Composable
private fun CountdownText(entry: CalendarEntry, data: WidgetData, text: EntryText, size: Int) {
    val context = LocalContext.current
    val left = entry.countdown(data.now, data.zone)
    val start = entry.startsAt(data.zone)
    if (left is Countdown.Hours && left.hours < 24 && start != null) {
        val views = RemoteViews(context.packageName, R.layout.widget_countdown)
        val until = (start - data.now).inWholeMilliseconds
        views.setChronometer(R.id.countdown, data.realtime + until, null, true)
        views.setChronometerCountDown(R.id.countdown, true)
        views.setTextViewTextSize(R.id.countdown, TypedValue.COMPLEX_UNIT_SP, size.toFloat())
        // Without a height it takes all there is, and pushes the title out.
        val height = size * 1.25f * context.resources.configuration.fontScale
        AndroidRemoteViews(views, GlanceModifier.fillMaxWidth().height(height.dp))
    } else {
        Text(
            text.countdown(entry, data.now, data.zone),
            style = TextStyle(color = White, fontSize = size.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

private val Transparent = ColorProvider(Color.Transparent, Color.Transparent)
private val FadedWhite = ColorProvider(Color(0x66FFFFFF), Color(0x66FFFFFF))
private val OnSkyButton = ColorProvider(Color(0x40000000), Color(0x40000000))

@Composable
private fun RoundButton(
    icon: Int,
    label: Int,
    action: Action,
    background: androidx.glance.unit.ColorProvider,
    color: androidx.glance.unit.ColorProvider,
    size: Dp,
) {
    val description = LocalContext.current.getString(label)
    Box(
        GlanceModifier
            .size(size)
            .cornerRadius(size / 2)
            .background(background)
            .clickable(action)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, color, 20) }
}

/** The arrows in the middle, between what belongs to the list: the filter, and the button that opens or closes it. */
@Composable
private fun Bar(strip: TimelineWindow?, view: WidgetView, list: Boolean, colors: WidgetColors) {
    val context = LocalContext.current
    Row(
        GlanceModifier.fillMaxWidth().height(BAR_HEIGHT).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(GlanceModifier.defaultWeight(), contentAlignment = Alignment.CenterStart) {
            if (list) {
                Filter(view.filter, colors)
            } else {
                RoundButton(R.drawable.ic_down, R.string.widget_show_list, showList(true), colors.background, colors.muted, 44.dp)
            }
        }
        if (strip != null) {
            Arrow(-1, strip, view, ARROW_SIZE, colors.chip, colors.onChip, colors.faded)
            Spacer(GlanceModifier.width(if (LocalSize.current.width < WIDE) ARROW_GAP / 2 else ARROW_GAP))
            Arrow(1, strip, view, ARROW_SIZE, colors.chip, colors.onChip, colors.faded)
        } else {
            Text(
                context.getString(R.string.widget_list_title),
                style = TextStyle(color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
        Box(GlanceModifier.defaultWeight(), contentAlignment = Alignment.CenterEnd) {
            if (list) RoundButton(R.drawable.ic_up, R.string.widget_hide_list, showList(false), colors.background, colors.muted, 44.dp)
        }
    }
}

/** Tapping it moves to the next filter. */
@Composable
private fun Filter(filter: EntryFilter, colors: WidgetColors) {
    val context = LocalContext.current
    val label = context.getString(filterLabel(filter))
    Box(
        GlanceModifier
            .height(32.dp)
            .cornerRadius(16.dp)
            .background(colors.chip)
            .padding(horizontal = 14.dp)
            .clickable(actionRunCallback<NextFilterAction>())
            .semantics { contentDescription = context.getString(R.string.widget_filter_description, label) },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = TextStyle(color = colors.onChip, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
    }
}

@Composable
private fun EntryRow(entry: CalendarEntry, data: WidgetData, text: EntryText, colors: WidgetColors) {
    Row(
        GlanceModifier
            .fillMaxWidth()
            // The add button lies over the right side.
            .padding(start = 14.dp, top = 6.dp, end = ADD_SIZE + ADD_MARGIN, bottom = 6.dp)
            .clickable(openEntry(entry)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CountdownTile(entry, data, text)
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(entryIcon(entry), colors.text, 16)
                Spacer(GlanceModifier.width(5.dp))
                Text(
                    text = text.title(entry),
                    style = TextStyle(color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
            Text(
                text = listOf(text.shortDay(entry.date), text.details(entry)).filter { it.isNotBlank() }.joinToString(" · "),
                style = TextStyle(color = colors.muted, fontSize = 12.sp),
                maxLines = 1,
            )
        }
    }
}

/** How long is left, as the first and largest thing in the row. */
@Composable
private fun CountdownTile(entry: CalendarEntry, data: WidgetData, text: EntryText) {
    val left = text.timeLeft(entry, data.now, data.zone, live = false)
    Column(
        GlanceModifier.width(58.dp).height(44.dp).cornerRadius(12.dp).background(data.theme.color(entry).color),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            left.value,
            style = TextStyle(color = White, fontSize = if (left.unit == null) 14.sp else 19.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        left.unit?.let { Text(it, style = TextStyle(color = White, fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1) }
    }
}

@Composable
private fun Icon(id: Int, color: androidx.glance.unit.ColorProvider, size: Int) {
    Image(
        provider = ImageProvider(id),
        contentDescription = null,
        colorFilter = ColorFilter.tint(color),
        modifier = GlanceModifier.size(size.dp),
    )
}

@Composable
private fun openEntry(entry: CalendarEntry) =
    actionStartActivity(MainActivity.openEntryIntent(LocalContext.current, entry.id))
