package com.calendarwidget.android.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.calendarwidget.android.EntryText
import com.calendarwidget.android.MainActivity
import com.calendarwidget.android.R
import com.calendarwidget.android.calendarCore
import com.calendarwidget.android.sync.RefreshWorker
import com.calendarwidget.android.ui.filterLabel
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.model.EntryKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

private val Red = Color(0xFFD2341B)
private val OnRed = ColorProvider(Color.White, Color.White)
private val Background = ColorProvider(Color.White, Color(0xFF1C1C1C))
private val TextColor = ColorProvider(Color(0xFF1A1A1A), Color(0xFFF2F2F2))
private val Muted = ColorProvider(Color(0xFF5E5E5E), Color(0xFFB0B0B0))
private val Accent = ColorProvider(Red, Color(0xFFFF8A73))
private val OnAccent = ColorProvider(Color.White, Color(0xFF3A0A00))
private val Clear = ColorProvider(Color.Transparent, Color.Transparent)

private val SMALL = DpSize(110.dp, 110.dp)
private val WIDE = DpSize(220.dp, 110.dp)
private val MEDIUM = DpSize(220.dp, 180.dp)
private val LARGE = DpSize(220.dp, 400.dp)

/** Android passes every row to the launcher in one message of at most 1 MB, and a row takes about 5 KB. */
private const val MAX_ROWS = 30

data class WidgetData(val entries: List<CalendarEntry>, val today: LocalDate)

class UpcomingWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE, MEDIUM, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        load(context)
        provideContent {
            // A flow, so a widget that is already on screen picks up refreshAll().
            val current by data.collectAsState()
            val filter = filterFrom(currentState<Preferences>()[FILTER_KEY])
            current?.let { WidgetContent(it, filter) }
        }
    }

    companion object {
        val FILTER_KEY = stringPreferencesKey("filter")
        private val data = MutableStateFlow<WidgetData?>(null)

        private suspend fun load(context: Context) {
            val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
            data.value = WidgetData(context.calendarCore.upcoming(), today)
        }

        suspend fun refreshAll(context: Context) {
            load(context)
            UpcomingWidget().updateAll(context)
        }
    }
}

class UpcomingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = UpcomingWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        RefreshWorker.redrawSoon(context)
    }
}

/** Tapping the filter moves to the next one, since widgets can't be swiped. */
class NextFilterAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { state ->
            val next = (filterFrom(state[UpcomingWidget.FILTER_KEY]).ordinal + 1) % EntryFilter.entries.size
            state[UpcomingWidget.FILTER_KEY] = EntryFilter.entries[next].name
        }
        UpcomingWidget().update(context, glanceId)
    }
}

internal fun filterFrom(name: String?): EntryFilter =
    EntryFilter.entries.firstOrNull { it.name == name } ?: EntryFilter.ALL

@Composable
fun WidgetContent(data: WidgetData, filter: EntryFilter) {
    val context = LocalContext.current
    val text = EntryText(context)
    val size = LocalSize.current
    val entries = data.entries.filter(filter::matches).take(MAX_ROWS)
    val next = entries.firstOrNull()

    if (size.height < MEDIUM.height) {
        Box(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(20.dp).background(Red)) {
            when {
                next == null -> EmptyNext(filter)
                size.width < WIDE.width -> SmallNext(next, data.today, text)
                else -> Next(next, data.today, text, filter)
            }
        }
        return
    }

    Column(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(20.dp).background(Background)) {
        Box(GlanceModifier.fillMaxWidth().background(Red)) {
            if (next == null) EmptyNext(filter) else Next(next, data.today, text, filter)
        }
        if (size.height >= LARGE.height) MonthOverview(data.today, entries, text)
        LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight().padding(vertical = 4.dp)) {
            items(entries.drop(1), itemId = { it.id.hashCode().toLong() }) { entry ->
                EntryRow(entry, data.today, text)
            }
        }
    }
}

@Composable
private fun SmallNext(entry: CalendarEntry, today: LocalDate, text: EntryText) {
    Column(GlanceModifier.fillMaxSize().padding(12.dp).clickable(openEntry(entry))) {
        Text(
            text = "${text.weekday(entry.date)} ${text.month(entry.date)}",
            style = TextStyle(color = OnRed, fontSize = 13.sp),
            maxLines = 1,
        )
        Text(
            text = entry.date.day.toString(),
            style = TextStyle(color = OnRed, fontSize = 34.sp, fontWeight = FontWeight.Bold),
        )
        Spacer(GlanceModifier.defaultWeight())
        Text(
            text = text.title(entry),
            style = TextStyle(color = OnRed, fontSize = 14.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
        Text(text.daysLeft(entry, today), style = TextStyle(color = OnRed, fontSize = 13.sp), maxLines = 1)
    }
}

@Composable
private fun Next(entry: CalendarEntry, today: LocalDate, text: EntryText, filter: EntryFilter) {
    Column(GlanceModifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 14.dp)) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = text.daysLeft(entry, today),
                style = TextStyle(color = OnRed, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                modifier = GlanceModifier.defaultWeight(),
            )
            FilterButton(filter)
        }
        Row(
            GlanceModifier.fillMaxWidth().clickable(openEntry(entry)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = entry.date.day.toString(),
                    style = TextStyle(color = OnRed, fontSize = 36.sp, fontWeight = FontWeight.Bold),
                )
                Text(
                    text = "${text.weekday(entry.date)} ${text.month(entry.date)}",
                    style = TextStyle(color = OnRed, fontSize = 12.sp),
                )
            }
            Spacer(GlanceModifier.width(16.dp))
            Column(GlanceModifier.defaultWeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (entry.kind == EntryKind.BIRTHDAY) {
                        Cake(OnRed, 20)
                        Spacer(GlanceModifier.width(6.dp))
                    }
                    Text(
                        text = text.title(entry),
                        style = TextStyle(color = OnRed, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
                Text(text.details(entry), style = TextStyle(color = OnRed, fontSize = 13.sp), maxLines = 1)
            }
        }
    }
}

@Composable
private fun EmptyNext(filter: EntryFilter) {
    val context = LocalContext.current
    Column(GlanceModifier.fillMaxWidth().padding(12.dp)) {
        FilterButton(filter)
        Spacer(GlanceModifier.height(6.dp))
        Text(
            text = context.getString(R.string.widget_empty),
            style = TextStyle(color = OnRed, fontSize = 14.sp),
            modifier = GlanceModifier.clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
        )
    }
}

@Composable
private fun FilterButton(filter: EntryFilter) {
    val context = LocalContext.current
    val label = context.getString(filterLabel(filter))
    Box(
        GlanceModifier
            .height(32.dp)
            .cornerRadius(16.dp)
            .background(Color(0x33000000))
            .padding(horizontal = 12.dp)
            .clickable(actionRunCallback<NextFilterAction>())
            .semantics { contentDescription = context.getString(R.string.widget_filter_description, label) },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = TextStyle(color = OnRed, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
    }
}

@Composable
private fun EntryRow(entry: CalendarEntry, today: LocalDate, text: EntryText) {
    Row(
        GlanceModifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 7.dp)
            .clickable(openEntry(entry)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(GlanceModifier.width(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = entry.date.day.toString(),
                style = TextStyle(color = TextColor, fontSize = 17.sp, fontWeight = FontWeight.Bold),
            )
            Text(text.month(entry.date), style = TextStyle(color = Muted, fontSize = 11.sp), maxLines = 1)
        }
        Spacer(GlanceModifier.width(12.dp))
        Column(GlanceModifier.defaultWeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (entry.kind == EntryKind.BIRTHDAY) {
                    Cake(Accent, 16)
                    Spacer(GlanceModifier.width(4.dp))
                }
                Text(
                    text = text.title(entry),
                    style = TextStyle(color = TextColor, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }
            Text(text.details(entry), style = TextStyle(color = Muted, fontSize = 12.sp), maxLines = 1)
        }
        Spacer(GlanceModifier.width(8.dp))
        Text(
            text = text.daysLeft(entry, today),
            style = TextStyle(color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

/** This month, with today filled and days that have something on them in colour. */
@Composable
private fun MonthOverview(today: LocalDate, entries: List<CalendarEntry>, text: EntryText) {
    val first = LocalDate(today.year, today.month, 1)
    val firstMonday = first.minus(first.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
    val lastOfMonth = first.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)
    Column(GlanceModifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(GlanceModifier.fillMaxWidth()) {
            for (offset in 0..6) {
                DayCell(text.weekday(firstMonday.plus(offset, DateTimeUnit.DAY)).take(2), Muted)
            }
        }
        for (week in 0..5) {
            val monday = firstMonday.plus(week * 7, DateTimeUnit.DAY)
            if (monday > lastOfMonth) break
            Row(GlanceModifier.fillMaxWidth()) {
                for (offset in 0..6) {
                    val day = monday.plus(offset, DateTimeUnit.DAY)
                    val busy = entries.any { day >= it.date && day <= it.endDate }
                    when {
                        day.month != today.month -> DayCell("", Muted)
                        day == today -> DayCell(day.day.toString(), OnAccent, background = true, bold = true)
                        busy -> DayCell(day.day.toString(), Accent, bold = true)
                        else -> DayCell(day.day.toString(), TextColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.glance.layout.RowScope.DayCell(
    label: String,
    color: androidx.glance.unit.ColorProvider,
    background: Boolean = false,
    bold: Boolean = false,
) {
    Box(GlanceModifier.defaultWeight().height(22.dp), contentAlignment = Alignment.Center) {
        Box(
            GlanceModifier.size(22.dp).cornerRadius(11.dp).background(if (background) Accent else Clear),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = TextStyle(
                    color = color,
                    fontSize = 12.sp,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Cake(color: androidx.glance.unit.ColorProvider, size: Int) {
    Image(
        provider = ImageProvider(R.drawable.ic_cake),
        contentDescription = LocalContext.current.getString(R.string.birthday),
        colorFilter = ColorFilter.tint(color),
        modifier = GlanceModifier.size(size.dp),
    )
}

@Composable
private fun openEntry(entry: CalendarEntry) =
    actionStartActivity(MainActivity.openEntryIntent(LocalContext.current, entry.id))
