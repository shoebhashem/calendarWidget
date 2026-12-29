package com.calendarwidget.android

import android.app.AlarmManager
import android.app.Application
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.RemoteViews
import android.widget.ViewFlipper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.test.core.app.ApplicationProvider
import com.calendarwidget.android.ui.AppTheme
import com.calendarwidget.android.ui.BirthdayScreen
import com.calendarwidget.android.ui.BlockDialog
import com.calendarwidget.android.ui.BlockForm
import com.calendarwidget.android.ui.ConnectionScreen
import com.calendarwidget.android.ui.EventScreen
import com.calendarwidget.android.ui.PeopleScreen
import com.calendarwidget.android.ui.PeopleState
import com.calendarwidget.android.ui.QuickAddSheet
import com.calendarwidget.android.ui.QuickAddState
import com.calendarwidget.android.ui.ReportForm
import com.calendarwidget.android.ui.SettingsScreen
import com.calendarwidget.android.ui.UpcomingScreen
import com.calendarwidget.android.ui.UpcomingState
import com.calendarwidget.android.widget.ReturnToNow
import com.calendarwidget.android.widget.TimelinePages
import com.calendarwidget.android.widget.TimelinePosition
import com.calendarwidget.android.widget.TimelinePosition.Move
import com.calendarwidget.android.widget.UpcomingWidgetReceiver
import com.calendarwidget.android.widget.WidgetData
import com.calendarwidget.android.widget.WidgetView
import com.calendarwidget.android.widget.pagesOf
import com.calendarwidget.android.widget.turnPage
import com.calendarwidget.android.widget.widgetViews
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.timeline.CardSizes
import com.calendarwidget.shared.timeline.SkyTheme
import com.calendarwidget.shared.timeline.TimelineData
import com.calendarwidget.shared.timeline.TimelineLayout
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Renders every screen and widget size with sample data, to look at in build/screenshots. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w400dp-h860dp-xhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun upcoming() = screen("upcoming") { UpcomingScreen(Samples.upcoming, Samples) { } }

    @Test
    fun upcomingDark() = screen("upcoming-dark", "+night") { UpcomingScreen(Samples.upcoming, Samples) { } }

    @Test
    fun upcomingSwedish() = screen("upcoming-sv", "+sv") { UpcomingScreen(Samples.upcoming, Samples) { } }

    @Test
    fun upcomingLargeText() {
        RuntimeEnvironment.setFontScale(1.6f)
        screen("upcoming-large-text") { UpcomingScreen(Samples.upcoming, Samples) { } }
    }

    @Test
    fun summer() = screen("summer") { UpcomingScreen(Samples.summer, Samples) { } }

    @Test
    fun busyDay() = screen("busy-day") { UpcomingScreen(Samples.busy, Samples) { } }

    /** However full a day is, no card may cover another one, and none is left out. */
    @Test
    fun cardsNeverCoverEachOther() {
        val state = Samples.busy
        val data = TimelineData(state.now, state.zone, state.entries.orEmpty())
        for (lanes in 1..3) {
            val layout = TimelineLayout(data, 32f, CardSizes({ 200f + it.entry.title.length * 10 }, lanes, gap = 8f, smallShift = 40f), 8f)
            assertEquals(data.entries.size, layout.items.size)
            layout.items.groupBy { it.lane }.forEach { (lane, items) ->
                assertNotNull(lane)
                items.sortedBy { it.left }.zipWithNext { a, b ->
                    assertTrue("${a.entry.title} covers ${b.entry.title}", a.left + 200 + a.entry.title.length * 10 <= b.left)
                }
            }
            for (item in layout.items.filter { !it.allDay }) assertTrue(item.entry.title, item.left >= layout.x(item.start) - 0.1f)
            for (hour in listOf(-5f, 0f, 13.5f, 40f, 500f)) assertEquals(hour, layout.hour(layout.x(hour)), 0.01f)
        }
    }

    /** What takes several days also has a card where it ends. */
    @Test
    fun longEventsShowTheirEnd() {
        fun endings(state: UpcomingState): Map<String, Float> {
            val data = TimelineData(state.now, state.zone, state.entries.orEmpty())
            return TimelineLayout(data, 32f, CardSizes({ 200f }, 2, gap = 8f, smallShift = 40f), 8f).items
                .filter { it.ending }.associate { it.entry.title to it.start }
        }
        // The trip ends at 16 on the third day after today, the festival's last day is the tenth.
        assertEquals(mapOf("Stockholm" to 3 * 24 + 16f, "Festival" to 10 * 24f), endings(Samples.trip))
        // Its card for today already says when it ends.
        assertEquals(setOf("Festival"), endings(Samples.lastTripDay).keys)
        val party = Samples.trip.entries!!.first().copy(
            startTime = kotlinx.datetime.LocalTime(20, 0), endDate = Samples.summerDay.plus(1, DateTimeUnit.DAY), endTime = kotlinx.datetime.LocalTime(2, 0),
        )
        assertEquals(emptyMap<String, Float>(), endings(Samples.trip.copy(entries = listOf(party))))
    }

    @Test
    fun tripInTheApp() = screen("trip") { UpcomingScreen(Samples.trip, Samples) { } }

    @Test
    fun widgetTrip() = moveThrough("widget-trip", Samples.trip)

    @Test
    fun widgetLastTripDay() = widget("widget-trip-last-day", 340, 430, data = widgetData(Samples.lastTripDay))

    @Test
    fun themes() {
        var theme by mutableStateOf(SkyTheme.DAWN)
        var state by mutableStateOf(Samples.upcoming)
        compose.setContent { AppTheme(theme) { UpcomingScreen(state, Samples) { } } }
        for (season in listOf("winter" to Samples.upcoming, "summer" to Samples.summer)) {
            for (each in SkyTheme.entries) {
                theme = each
                state = season.second
                compose.waitForIdle()
                capture("theme-${each.name.lowercase()}-${season.first}")
            }
        }
    }

    @Test
    fun scrollsTheTimelineAndTheList() {
        compose.setContent { AppTheme { UpcomingScreen(Samples.upcoming, Samples) { } } }
        val timeline = compose.onNodeWithContentDescription("Timeline with", substring = true)
        repeat(2) { timeline.performTouchInput { swipeLeft(startX = right - 20, endX = left + 20, durationMillis = 1500) } }
        compose.waitForIdle()
        capture("scrolled")
        compose.onNodeWithText("Now").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Now").assertDoesNotExist()
        compose.onNodeWithText("2 days").performClick()
        compose.waitForIdle()
        capture("at-next")
        compose.onNodeWithText("Dentist").performTouchInput { swipeUp(startY = 0f, endY = -500f) }
        compose.waitForIdle()
        capture("list-scrolled")
    }

    @Test
    fun firstStart() = screen("first-start") {
        UpcomingScreen(UpcomingState(Samples.now, Samples.zone, emptyList(), calendarAccess = false), Samples) { }
    }

    @Test
    fun entryDetails() = screen("entry-details") {
        UpcomingScreen(Samples.upcoming.copy(selectedId = "birthday:1"), Samples) { }
    }

    @Test
    fun signedOut() = screen("people-signed-out") {
        PeopleScreen(PeopleState(), emptyList(), emptyList(), Samples) { }
    }

    @Test
    fun people() = screen("people") {
        PeopleScreen(Samples.people, Samples.connections, listOf("eva@example.com"), Samples) { }
    }

    @Test
    fun connection() = screen("connection") {
        ConnectionScreen(Samples.connections[1], Samples.people, Samples.calendars, Samples) { }
    }

    @Test
    fun block() = screen("block") { BlockDialog("Kim Lind", { _, _ -> }, {}) }

    // Without its dialog: a text field inside a dialog never settles in these tests.
    @Test
    fun report() = screen("report") {
        Surface { BlockForm(ReportForm(report = true, note = "Rude event titles"), {}, Modifier.padding(24.dp)) }
    }

    @Test
    fun connectionSwedish() = screen("connection-sv", "+sv") {
        ConnectionScreen(Samples.connections[1], Samples.people, Samples.calendars, Samples) { }
    }

    @Test
    fun settings() = screen("settings") { SettingsScreen(Samples.upcoming, Samples.people, true, Samples) { } }

    @Test
    fun newEvent() = screen("new-event") {
        EventScreen(Samples.calendars, LocalDate.of(2027, 1, 10), { _, _ -> }, {}, LocalTime.of(9, 20))
    }

    @Test
    fun newBirthday() = screen("new-birthday") { BirthdayScreen(null, 2027, { _, _, _, _ -> }, {}) }

    @Test
    fun quickAdd() {
        var text by mutableStateOf("")
        compose.setContent {
            AppTheme {
                Box(Modifier.background(Color(0xFF6B7A90))) {
                    key(text) {
                        QuickAddSheet(QuickAddState(calendars = Samples.calendars.take(2)), LocalDateTime.of(2027, 1, 10, 9, 20), {}, {}, {}, {}, text)
                    }
                }
            }
        }
        for ((name, input) in listOf("empty" to "", "event" to "Dentist Thursday 14:00", "birthday" to "Anna's birthday 12 March 2019")) {
            text = input
            compose.waitForIdle()
            capture("quick-add-$name")
        }
    }

    @Test
    fun widgetSmall() = widget("widget-small", 150, 150)

    @Test
    fun widgetLow() = widget("widget-low", 340, 120)

    @Test
    fun widgetLowList() = widget("widget-low-list", 340, 120, WidgetView(list = true))

    @Test
    fun widgetTimeline() = widget("widget-timeline", 340, 210)

    @Test
    fun widgetNextDays() = (1..3).forEach { widget("widget-day-$it", 340, 210, WidgetView(step = it)) }

    @Test
    fun widgetList() = widget("widget-list", 340, 430)

    /** The size most home screens give it at first. */
    @Test
    fun widgetBusyMedium() = widget("widget-busy-medium", 340, 330, data = widgetData(Samples.busy))

    @Test
    fun widgetTallTimeline() = widget("widget-tall-timeline", 340, 300, WidgetView(list = false))

    @Test
    fun widgetSummer() = widget("widget-summer", 340, 430, data = widgetData(Samples.summer))

    @Test
    fun widgetThemes() = SkyTheme.entries.forEach {
        widget("widget-theme-${it.name.lowercase()}", 340, 330, data = widgetData(Samples.summer).copy(theme = it))
    }

    @Test
    fun widgetSwedish() {
        RuntimeEnvironment.setQualifiers("+sv")
        widget("widget-sv", 340, 430)
    }

    @Test
    fun widgetDark() {
        RuntimeEnvironment.setQualifiers("+night")
        widget("widget-dark", 340, 430)
    }

    private fun widgetData(state: UpcomingState) =
        WidgetData(state.entries.orEmpty(), state.now, state.zone, state.local.place, state.local.forecast)

    /** Android hands the widget to the launcher in one message of at most 0.5 MB. */
    @Test
    fun fullWidgetFitsInOneMessage() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val entries = List(300) { i -> Samples.upcoming.entries!![i % 7].copy(id = "$i", title = "A rather long event title, number $i") }
        val data = widgetData(Samples.upcoming).copy(entries = entries)
        // The widget sends one layout for each way the phone can be turned.
        val bytes = listOf(260, 520).sumOf { height ->
            val views = runBlocking { widgetViews(context, data, WidgetView(step = 3), listOf(DpSize(320.dp, height.dp)), widgetId) }
            val parcel = Parcel.obtain()
            views.writeToParcel(parcel, 0)
            // A phone passes on what is larger than 16 kB in shared memory, outside the message. The test environment doesn't.
            val message = parcel.marshall()
            parcel.recycle()
            message.size - jpegSizes(message).filter { it > 16 * 1024 }.sum()
        }
        println("Widget size: $bytes bytes")
        assertTrue("$bytes bytes", bytes < 500_000)
    }

    private fun jpegSizes(bytes: ByteArray): List<Int> {
        fun find(from: Int, vararg values: Int) =
            (from..bytes.size - values.size).firstOrNull { at -> values.indices.all { bytes[at + it] == values[it].toByte() } }
        return generateSequence(find(0, 0xFF, 0xD8, 0xFF)) { start -> find(start + 3, 0xFF, 0xD8, 0xFF) }
            .map { start -> checkNotNull(find(start, 0xFF, 0xD9)) + 2 - start }.toList()
    }

    /** Before Android 12 the cards of the timeline can't be tapped. */
    @Test
    @Config(sdk = [30])
    fun widgetOnAndroid11() = widget("widget-android-11", 340, 430)
    /** Taps on the arrows move the timeline by half its width, to pages that are there already. */
    @Test
    @Config(sdk = [30, 32, 33, 36])
    fun widgetMoved() = moveThrough("widget-moved", Samples.upcoming)

    @Test
    fun widgetMovedOnABusyDay() = moveThrough("widget-busy", Samples.busy)

    private fun moveThrough(name: String, state: UpcomingState) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val size = listOf(DpSize(340.dp, 430.dp))
        widget("$name-0", 340, 430, data = widgetData(state))
        val layout = runBlocking { widgetViews(context, widgetData(state), WidgetView(), size, widgetId) }.layoutId
        var pages = pagesOf(context, WidgetView(), size)
        fun tap(from: Int, to: Int) {
            assertTrue("$to in $pages", to in pages.steps)
            // As drawn from the start at this place, which must look the same.
            reapply(turnPage(context.packageName, layout, pages, from, to))
            capture("$name-$to")
            assertShown(pages, to)
            assertEquals(if (to < from && Build.VERSION.SDK_INT >= 31) -1f else 1f, flipper.scaleX)
        }
        for (i in 1..2) tap(i - 1, i)
        // What comes later is loaded in the meantime, without anything moving.
        update(state, WidgetView(step = 2))
        pages = pagesOf(context, WidgetView(step = 2), size)
        assertShown(pages, 2)
        assertTrue((0 until flipper.childCount).all { flipper.getChildAt(it).animation == null })
        for (i in 3..4) tap(i - 1, i)
        update(state, WidgetView(step = 4))
        pages = pagesOf(context, WidgetView(step = 4), size)
        capture("$name-rest")
        tap(4, 3)
        capture("$name-back")
        // Both pages move, so nothing shows between them.
        if (Build.VERSION.SDK_INT >= 31) {
            assertNotNull(flipper.inAnimation)
            assertEquals(320, flipper.inAnimation.duration)
        }
    }

    private val flipper get() = checkNotNull(host).findViewById<ViewFlipper>(R.id.timeline_pages)

    private fun assertShown(pages: TimelinePages, step: Int) {
        val shown = flipper.currentView as ViewGroup
        assertEquals(pages.slot(step), flipper.displayedChild)
        assertEquals("only one page is there", 1, shown.childCount)
        assertEquals(1, (0 until flipper.childCount).count { flipper.getChildAt(it).visibility == View.VISIBLE })
        assertEquals("unmirrored", 1f, flipper.scaleX * shown.scaleX)
    }

    /** What the phone does with a tap: a small update at once, and a whole one when the pages run out. */
    @Test
    fun arrowTapsTurnPages() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        checkNotNull(widgetId)
        val position = TimelinePosition(context)
        val now = Instant.fromEpochMilliseconds(System.currentTimeMillis())
        val pages = TimelinePages.around(0, 5)
        val whole = RemoteViews(context.packageName, R.layout.widget_timeline)
        assertEquals("nothing is loaded yet", Move.MISSING, position.move(1, 1, 20))
        position.returnToNow(1)
        assertTrue(position.update(1, 0, pages, now, whole))
        assertEquals(now, position.drawnFor(1))
        assertEquals("may not be on the screen yet", Move.MISSING, position.move(1, 1, 20))
        position.returnToNow(1)
        SystemClock.sleep(1000)
        assertEquals(Move.NONE, position.move(1, -1, 20))
        assertEquals(Move.SLIDING, position.move(1, 1, 20))
        assertEquals(Move.SLIDING, position.move(1, 1, 20))
        assertEquals(Move.SLIDING_NEAR_END, position.move(1, 1, 20))
        assertEquals(3, position.step(1))
        assertFalse("drawn for another place", position.update(1, 2, TimelinePages.around(2, 5), now, whole))
        assertTrue(position.update(1, 3, TimelinePages.around(3, 5), now, whole))
        assertEquals("both have this page", Move.SLIDING_NEAR_END, position.move(1, 1, 20))
        assertEquals("only the newest has this one", Move.MISSING, position.move(1, 1, 20))
        assertTrue(position.returnToNow(1))
        assertEquals(0, position.step(1))
        position.forget(intArrayOf(1))
    }

    /** A tap can only turn the page when home screens see the layout they have already. */
    @Test
    fun allSizesHaveTheSameLayout() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val layouts = listOf(DpSize(340.dp, 430.dp), DpSize(640.dp, 200.dp), DpSize(150.dp, 150.dp)).map {
            runBlocking { widgetViews(context, widgetData(Samples.upcoming), WidgetView(), listOf(it), widgetId) }.layoutId
        }
        assertEquals(1, layouts.distinct().size)
    }

    /** Each tap on an arrow puts off the return to now, and nothing wakes the phone for it. */
    @Test
    fun widgetPlansItsReturnToNow() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        ReturnToNow.schedule(context)
        ReturnToNow.schedule(context)
        val alarm = alarms.scheduledAlarms.single()
        assertEquals(AlarmManager.ELAPSED_REALTIME, alarm.type)
        ReturnToNow.cancel(context)
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    /** The way a home screen updates a widget that it shows already. */
    private fun update(state: UpcomingState, view: WidgetView) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = runBlocking { widgetViews(context, widgetData(state), view, listOf(DpSize(340.dp, 430.dp)), widgetId) }
        reapply(views)
    }

    private fun reapply(views: RemoteViews) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        compose.runOnUiThread { views.reapply(context, checkNotNull(host).getChildAt(0)) }
        repeat(10) {
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            compose.waitForIdle()
        }
    }

    @Test
    @Config(sdk = [32, 33, 36])
    fun cardsInTheTimelineCanBeTapped() {
        widget("widget-tapped", 340, 430, data = widgetData(Samples.summer))
        val card = checkNotNull(host).findViewById<View>(R.id.timeline_card_1)
        // Android ignores what a card should open in some places of a layout, and then sets no listener.
        assertTrue(card.hasOnClickListeners())
    }

    @Test
    fun widgetEmpty() = widget("widget-empty", 320, 260, data = widgetData(Samples.upcoming).copy(entries = emptyList()))

    /** Pictures for the app's page on Google Play, written to build/screenshots/store. */
    @Test
    fun storeEnglish() = store("en", Samples.summer, listOf(
        "See what's next,\nwithout opening an app", "Your days ahead\non one timeline",
        "Add a date\nin one line", "Share dates with\nthe people you choose",
    ), "Dentist Thursday 14:00", Samples.calendars)

    @Test
    fun storeSwedish() = store("sv", Samples.summerSwedish, listOf(
        "Se vad som väntar,\nutan att öppna en app", "Dagarna framåt\npå en tidslinje",
        "Lägg till ett datum\npå en rad", "Dela datum med\ndem du väljer",
    ), "Tandläkare torsdag 14:00", Samples.calendarsSwedish)

    private fun store(
        language: String,
        state: UpcomingState,
        titles: List<String>,
        quickAdd: String,
        calendars: List<PhoneCalendar>,
    ) {
        RuntimeEnvironment.setQualifiers("+$language-w360dp-h640dp-xxhdpi")
        val context = ApplicationProvider.getApplicationContext<Application>()
        val views = runBlocking { widgetViews(context, widgetData(state), WidgetView(), listOf(DpSize(328.dp, 440.dp)), widgetId) }
        var shown by mutableStateOf(0)
        compose.setContent {
            AppTheme {
                Column(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF16337A), Color(0xFF7A4B9C)))),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        titles[shown], Modifier.padding(top = 32.dp, bottom = 24.dp),
                        color = Color.White, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                    if (shown == 0) {
                        AndroidView(factory = { homeScreen(it, views) }, modifier = Modifier.size(328.dp, 440.dp))
                    } else {
                        // The whole screen, a little smaller.
                        val density = LocalDensity.current
                        CompositionLocalProvider(LocalDensity provides Density(density.density * 0.82f, density.fontScale)) {
                            Box(Modifier.size(380.dp, 660.dp).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))) {
                                when (shown) {
                                    1 -> UpcomingScreen(state, Samples) { }
                                    2 -> Box(Modifier.fillMaxSize().background(Color(0xFF8797AB)), Alignment.BottomCenter) {
                                        QuickAddSheet(
                                            QuickAddState(calendars = calendars.take(2)),
                                            LocalDateTime.of(2027, 1, 10, 9, 20), {}, {}, {}, {}, quickAdd,
                                        )
                                    }
                                    else -> ConnectionScreen(Samples.connections[1], Samples.people, calendars, Samples) { }
                                }
                            }
                        }
                    }
                }
            }
        }
        titles.indices.forEach {
            shown = it
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            capture("store/$language-${it + 1}")
        }
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun screen(name: String, qualifiers: String? = null, content: @Composable () -> Unit) {
        qualifiers?.let { RuntimeEnvironment.setQualifiers(it) }
        compose.setContent { AppTheme { content() } }
        compose.waitForIdle()
        capture(name)
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) = captureScreenRoboImage("build/screenshots/$name.png")

    private fun widget(
        name: String,
        width: Int,
        height: Int,
        view: WidgetView = WidgetView(),
        data: WidgetData = widgetData(Samples.upcoming),
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val remoteViews = runBlocking { widgetViews(context, data, view, listOf(DpSize(width.dp, height.dp)), widgetId) }
        // Lists in a widget only fill in inside a real widget host.
        shownWidget = Triple(remoteViews, width, height)
        if (!hosting) {
            hosting = true
            compose.setContent { WidgetHost() }
        }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        capture(name)
    }

    private var shownWidget by mutableStateOf<Triple<RemoteViews, Int, Int>?>(null)
    private var hosting = false
    private var host: AppWidgetHostView? = null

    private val widgetId: GlanceId
        get() {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val info = AppWidgetProviderInfo().apply { provider = ComponentName(context, UpcomingWidgetReceiver::class.java) }
            shadowOf(AppWidgetManager.getInstance(context)).addBoundWidget(1, info)
            return GlanceAppWidgetManager(context).getGlanceIdBy(1)
        }

    /**
     * Loads the widget in the background like home screens do. Android then ignores more of what a
     * widget asks for, which stays unnoticed with the simpler [RemoteViews.apply]. Apps can't call this.
     */
    private fun homeScreen(context: Context, views: RemoteViews) = AppWidgetHostView(context).apply {
        setPadding(0, 0, 0, 0)
        val listener = Class.forName("android.widget.RemoteViews\$OnViewAppliedListener")
        val whenApplied = Proxy.newProxyInstance(listener.classLoader, arrayOf(listener)) { _, method, arguments ->
            when (method.name) {
                "onViewApplied" -> addView(arguments[0] as View)
                "onError" -> throw arguments[0] as Exception
            }
        }
        RemoteViews::class.java
            .getMethod("applyAsync", Context::class.java, ViewGroup::class.java, Executor::class.java, listener)
            .invoke(views, context, this, Executor(Runnable::run), whenApplied)
    }

    /** Stands in for a home screen. */
    @Composable
    private fun WidgetHost() {
        val (views, width, height) = shownWidget ?: return
        Box(
            Modifier.size((width + 24).dp, (height + 24).dp).background(Color(0xFF8797AB)),
            contentAlignment = Alignment.Center,
        ) {
            key(views) {
                AndroidView(
                    factory = { homeScreen(it, views).also { host = it } },
                    modifier = Modifier.size(width.dp, height.dp),
                )
            }
        }
    }
}
