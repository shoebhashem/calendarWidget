package com.calendarwidget.android.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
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
import androidx.glance.layout.ContentScale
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
import com.calendarwidget.android.EntryText
import com.calendarwidget.android.MainActivity
import com.calendarwidget.android.QuickAddActivity
import com.calendarwidget.android.R
import com.calendarwidget.android.calendarCore
import com.calendarwidget.android.entryIcon
import com.calendarwidget.android.sync.RefreshWorker
import com.calendarwidget.android.theme.SkyTheme
import com.calendarwidget.android.timeline.TIMELINE_DAYS
import com.calendarwidget.android.timeline.TimelineData
import com.calendarwidget.android.timeline.TimelineStyle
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
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Below this width there is only room for the countdown. */
private val NARROW = 200.dp

/** From this width the countdown and the buttons next to it have room to be large. */
private val WIDE = 300.dp

/** From this height the list is open until the user closes it. */
private val TALL = 260.dp

/** Below this height hours and days share a row, so that events keep room for two rows. */
private val LOW = 262.dp

/** The timeline is the main part, so the list gets no more than it needs to be useful. */
private const val SKY_SHARE = 0.66f

/** The bar above the list and one row. */
private val MIN_LIST_HEIGHT = 96.dp

/** With less there is no room for events. */
private val MIN_SKY_HEIGHT = 164.dp

private val BAR_HEIGHT = 40.dp

/** Height the countdown takes on top of the sky. */
private val HEADER_HEIGHT = 64.dp

/**
 * Android passes everything to the launcher in one message of at most 0.5 MB, with one layout for each way
 * the phone can be turned. A row takes about 8 KB, and a card on the timeline 2 KB. The app shows the rest.
 */
private const val MAX_ROWS = 13
/** In cards. An event over several days has two. */
private const val MAX_ON_TIMELINE = 22

/** After this long the widget returns from a later day to now. */
private val LOOK_AHEAD_LIFETIME = 30.minutes

private val REUSE_FOR = 5.minutes

/**
 * How far an arrow moves the timeline: to the first day that isn't in view.
 * It takes two, because a list that is shrunk counts its last visible row as hidden.
 */
private const val STRIP_STEP = 2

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
    fun shown(view: WidgetView): List<CalendarEntry> = entries.filter(view.filter::matches)
}

/** What the user changed on one widget by tapping it. */
data class WidgetView(
    val filter: EntryFilter = EntryFilter.ALL,
    /** Days the timeline was moved ahead. */
    val day: Int = 0,
    /** Null until the user opens or closes the list. */
    val list: Boolean? = null,
)

/** What fits in a widget of this size. */
private class WidgetLayout(val size: DpSize, view: WidgetView) {
    val narrow = size.width < NARROW
    val list = !narrow && (view.list ?: (size.height >= TALL))
    val skyHeight = if (!list) size.height else {
        // Too low for both: the list takes the place of the timeline.
        minOf(size.height * SKY_SHARE, size.height - MIN_LIST_HEIGHT).takeIf { it >= MIN_SKY_HEIGHT } ?: 0.dp
    }
    val swipe = canSwipeTimeline && !narrow && skyHeight > 0.dp
    val style = if (skyHeight < LOW || narrow) TimelineStyle.LowWidget else TimelineStyle.Widget

    fun timeline(data: WidgetData, entries: List<CalendarEntry>) =
        TimelineData(data.now, data.zone, if (narrow) emptyList() else entries, data.place, data.forecast)

    fun stripKey(data: WidgetData, entries: List<CalendarEntry>): StripKey {
        val all = timeline(data, entries)
        var cards = 0
        val shown = all.entries.takeWhile { entry ->
            cards += if (all.ending(entry) == null) 1 else 2
            cards <= MAX_ON_TIMELINE
        }
        return StripKey(all.copy(entries = shown), data.theme, style, skyHeight, HEADER_HEIGHT)
    }
}

/** The widget for one moment. [size] is null where Glance itself makes a layout for each size. */
class UpcomingWidget(private val data: WidgetData, private val view: WidgetView, private val size: DpSize?) : GlanceAppWidget() {
    // The exact size, because the timeline is a picture made to fit.
    override val sizeMode = if (size == null) SizeMode.Exact else SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) =
        provideContent { WidgetContent(data, view, size ?: LocalSize.current) }

    companion object {
        val FILTER_KEY = stringPreferencesKey("filter")
        val DAY_KEY = intPreferencesKey("day")
        val DAY_SET_KEY = longPreferencesKey("day-set")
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
                entries, Clock.System.now(), TimeZone.currentSystemDefault(),
                local.place, local.forecast, SkyTheme.named(local.theme),
            )
        }

        suspend fun refreshAll(context: Context) {
            val widgets = ComponentName(context, UpcomingWidgetReceiver::class.java)
            refresh(context, AppWidgetManager.getInstance(context).getAppWidgetIds(widgets))
        }

        /** Goes on when the screen that asked for it closes. */
        fun refreshInBackground(context: Context) {
            background.launch {
                try {
                    refreshAll(context)
                } catch (e: Exception) {
                    Log.w("UpcomingWidget", "Drawing the widget failed", e)
                }
            }
        }

        /** After a tap. [moveBy] scrolls the timeline that many pieces, for those who rather tap than swipe. */
        suspend fun redraw(context: Context, id: GlanceId, moveBy: Int = 0) =
            refresh(context, intArrayOf(GlanceAppWidgetManager(context).getAppWidgetId(id)), moveBy, reuse = REUSE_FOR)

        suspend fun refresh(context: Context, appWidgetIds: IntArray, moveBy: Int = 0, reuse: Duration = Duration.ZERO) = withContext(Dispatchers.Default) {
            oneAtATime.withLock {
                if (appWidgetIds.isEmpty()) return@withLock
                val data = loaded?.takeIf { Clock.System.now() - it.now < reuse } ?: load(context).also { loaded = it }
                val manager = GlanceAppWidgetManager(context)
                appWidgetIds.forEach { appWidgetId ->
                    val id = manager.getGlanceIdBy(appWidgetId)
                    val state = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
                    val sizes = manager.getAppWidgetSizes(id)
                    val views = widgetViews(context, data, viewFrom(state, data.now), sizes, id, moveBy)
                    AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, views)
                }
            }
        }
    }
}

/**
 * Puts the widget together with Glance, and then adds the timeline's pictures.
 * Glance can't do that part: home screens fill a list only when it is filled by
 * the outermost layout, and views of our own are never that in Glance.
 */
@OptIn(ExperimentalGlanceApi::class)
suspend fun widgetViews(
    context: Context,
    data: WidgetData,
    view: WidgetView,
    sizes: List<DpSize>,
    id: GlanceId,
    moveBy: Int = 0,
): RemoteViews {
    if (!canSwipeTimeline) return UpcomingWidget(data, view, size = null).runComposition(context, id, sizes = sizes).first()
    val views = sizes.distinct().associate { size ->
        val layout = WidgetLayout(size, view)
        val one = UpcomingWidget(data, view, size).runComposition(context, id).first()
        if (layout.swipe) fillStrip(context, one, layout.stripKey(data, data.shown(view)), moveBy)
        SizeF(size.width.value, size.height.value) to one
    }
    return views.values.singleOrNull() ?: RemoteViews(views)
}

class UpcomingWidgetReceiver : AppWidgetProvider() {
    override fun onEnabled(context: Context) = RefreshWorker.redrawSoon(context)

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) =
        inBackground { UpcomingWidget.refresh(context, appWidgetIds) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, options: Bundle) =
        inBackground { UpcomingWidget.refresh(context, intArrayOf(appWidgetId)) }

    private fun inBackground(block: suspend () -> Unit) {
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
}

/** Tapping the filter moves to the next one. */
class NextFilterAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        change(context, glanceId) { state ->
            val next = (filterFrom(state[UpcomingWidget.FILTER_KEY]).ordinal + 1) % EntryFilter.entries.size
            state[UpcomingWidget.FILTER_KEY] = EntryFilter.entries[next].name
        }
}

/** The arrows on Android versions where the timeline can't be swiped. */
class MoveDayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        change(context, glanceId) { state ->
            state[UpcomingWidget.DAY_KEY] = parameters[DAY] ?: 0
            state[UpcomingWidget.DAY_SET_KEY] = Clock.System.now().toEpochMilliseconds()
        }

    companion object {
        val DAY = ActionParameters.Key<Int>("day")
    }
}

/** The arrows next to a timeline that can also be swiped. */
class MoveStripAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        UpcomingWidget.redraw(context, glanceId, moveBy = parameters[BY] ?: STRIP_STEP)

    companion object {
        val BY = ActionParameters.Key<Int>("by")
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

private fun viewFrom(state: Preferences, now: Instant): WidgetView {
    val movedAt = Instant.fromEpochMilliseconds(state[UpcomingWidget.DAY_SET_KEY] ?: 0)
    return WidgetView(
        filter = filterFrom(state[UpcomingWidget.FILTER_KEY]),
        day = if (now - movedAt < LOOK_AHEAD_LIFETIME) state[UpcomingWidget.DAY_KEY] ?: 0 else 0,
        list = state[UpcomingWidget.LIST_KEY],
    )
}

private val White = ColorProvider(Color.White, Color.White)

/** The app's colours for this theme, in light and dark mode. */
private class WidgetColors(theme: SkyTheme) {
    private val light = lightColors(theme)
    private val dark = darkColors(theme)
    val background = pick { it.surface }
    val text = pick { it.onSurface }
    val muted = pick { it.onSurfaceVariant }
    val accent = pick { it.primary }
    val chip = pick { it.primaryContainer }
    val onChip = pick { it.onPrimaryContainer }

    private fun pick(color: (ColorScheme) -> Color) = ColorProvider(color(light), color(dark))
}

@Composable
private fun WidgetContent(data: WidgetData, view: WidgetView, size: DpSize) {
    val context = LocalContext.current
    val text = EntryText(context)
    val layout = remember(size, view) { WidgetLayout(size, view) }
    val skyHeight = layout.skyHeight
    val colors = WidgetColors(data.theme)
    val entries = data.shown(view)
    val next = entries.nextUp(data.now, data.zone)

    Column(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(colors.background)) {
        if (skyHeight > 0.dp) {
            Sky(data, entries, next, view, text, layout)
        }
        if (layout.list) {
            ListBar(view.filter, colors, add = skyHeight == 0.dp)
            LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) {
                items(entries.filter { it != next || skyHeight == 0.dp }.take(MAX_ROWS), itemId = { it.id.hashCode().toLong() }) { entry ->
                    EntryRow(entry, data, text, colors)
                }
            }
        }
    }
}

@Composable
private fun Sky(
    data: WidgetData,
    entries: List<CalendarEntry>,
    next: CalendarEntry?,
    view: WidgetView,
    text: EntryText,
    layout: WidgetLayout,
) {
    val context = LocalContext.current
    val narrow = layout.narrow
    val size = DpSize(layout.size.width, layout.skyHeight)
    val open = next?.let { openEntry(it) } ?: quickAdd()
    Box(GlanceModifier.fillMaxWidth().height(size.height).background(data.theme.night.top)) {
        if (layout.swipe) {
            AndroidRemoteViews(emptyStrip(context, size), GlanceModifier.fillMaxSize())
        } else {
            val picture = remember(data, entries, layout, view.day, context) {
                timelineBitmap(context, layout.timeline(data, entries), data.theme, size, layout.style, contentTop = HEADER_HEIGHT, view.day)
            }
            Image(
                provider = ImageProvider(picture),
                contentDescription = context.getString(R.string.timeline_description),
                contentScale = ContentScale.FillBounds,
                modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
            )
        }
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
                if (!narrow) {
                    if (layout.swipe) {
                        RoundButton(R.drawable.ic_prev, R.string.widget_back, moveStripBy(-STRIP_STEP))
                        Spacer(GlanceModifier.width(4.dp))
                        RoundButton(R.drawable.ic_next, R.string.widget_forward, moveStripBy(STRIP_STEP))
                    } else {
                        if (view.day > 0) {
                            RoundButton(R.drawable.ic_prev, R.string.widget_back, moveTo(view.day - 1))
                            Spacer(GlanceModifier.width(4.dp))
                        }
                        RoundButton(R.drawable.ic_next, R.string.widget_forward, moveTo(view.day + 1))
                    }
                    if (!layout.list) {
                        Spacer(GlanceModifier.width(4.dp))
                        RoundButton(R.drawable.ic_down, R.string.widget_show_list, showList(true))
                    }
                    Spacer(GlanceModifier.width(4.dp))
                }
                AddButton(if (narrow) 34.dp else 38.dp, White, ColorProvider(data.theme.primary, data.theme.primary))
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
    ) { Icon(R.drawable.ic_add, color, 22) }
}

private fun moveStripBy(by: Int) = actionRunCallback<MoveStripAction>(actionParametersOf(MoveStripAction.BY to by))

private fun moveTo(day: Int) =
    actionRunCallback<MoveDayAction>(actionParametersOf(MoveDayAction.DAY to day.coerceIn(0, TIMELINE_DAYS - 2)))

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

@Composable
private fun RoundButton(icon: Int, label: Int, action: Action) {
    val description = LocalContext.current.getString(label)
    Box(
        GlanceModifier
            .size(38.dp)
            .cornerRadius(19.dp)
            .background(Color(0x40000000))
            .clickable(action)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, White, 17) }
}

/** The filter, and the button that closes the list again. */
@Composable
private fun ListBar(filter: EntryFilter, colors: WidgetColors, add: Boolean) {
    val context = LocalContext.current
    val label = context.getString(filterLabel(filter))
    Row(
        GlanceModifier.fillMaxWidth().height(BAR_HEIGHT).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            context.getString(R.string.widget_list_title),
            style = TextStyle(color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold),
            modifier = GlanceModifier.defaultWeight(),
            maxLines = 1,
        )
        Box(
            GlanceModifier
                .height(30.dp)
                .cornerRadius(15.dp)
                .background(colors.chip)
                .padding(horizontal = 12.dp)
                .clickable(actionRunCallback<NextFilterAction>())
                .semantics { contentDescription = context.getString(R.string.widget_filter_description, label) },
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = TextStyle(color = colors.onChip, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        }
        Box(
            GlanceModifier
                .size(38.dp)
                .clickable(showList(false))
                .semantics { contentDescription = context.getString(R.string.widget_hide_list) },
            contentAlignment = Alignment.Center,
        ) { Icon(R.drawable.ic_up, colors.muted, 17) }
        if (add) AddButton(32.dp, colors.accent, colors.background)
    }
}

@Composable
private fun EntryRow(entry: CalendarEntry, data: WidgetData, text: EntryText, colors: WidgetColors) {
    Row(
        GlanceModifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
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
        GlanceModifier.width(58.dp).height(44.dp).cornerRadius(12.dp).background(data.theme.color(entry)),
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
