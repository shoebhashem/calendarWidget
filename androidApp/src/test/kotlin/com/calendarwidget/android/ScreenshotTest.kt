package com.calendarwidget.android

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.os.Parcel
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.ListView
import android.widget.RemoteViews
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.GlanceId
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.test.core.app.ApplicationProvider
import com.calendarwidget.android.theme.SkyTheme
import com.calendarwidget.android.timeline.CardSizes
import com.calendarwidget.android.timeline.TimelineData
import com.calendarwidget.android.timeline.TimelineLayout
import com.calendarwidget.android.ui.AppTheme
import com.calendarwidget.android.ui.BirthdayScreen
import com.calendarwidget.android.ui.ConnectionScreen
import com.calendarwidget.android.ui.EventScreen
import com.calendarwidget.android.ui.PeopleScreen
import com.calendarwidget.android.ui.QuickAddSheet
import com.calendarwidget.android.ui.QuickAddState
import com.calendarwidget.android.ui.SettingsScreen
import com.calendarwidget.android.ui.UpcomingScreen
import com.calendarwidget.android.ui.UpcomingState
import com.calendarwidget.android.ui.PeopleState
import com.calendarwidget.android.widget.WidgetContent
import com.calendarwidget.android.widget.WidgetData
import com.calendarwidget.android.widget.WidgetView
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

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
            val layout = TimelineLayout(data, 32f, CardSizes({ 200f + it.title.length * 10 }, lanes, gap = 8f, smallShift = 40f), 8f)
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
    fun widgetNextDays() = (1..3).forEach { widget("widget-day-$it", 340, 210, WidgetView(day = it)) }

    @Test
    fun widgetList() = widget("widget-list", 340, 430)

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

    /** Android hands the widget to the launcher in one message of at most 1 MB, shared with other traffic. */
    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    @Test
    fun fullWidgetFitsInOneMessage() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val entries = List(300) { i -> Samples.upcoming.entries!![i % 7].copy(id = "$i", title = "A rather long event title, number $i") }
        val full = object : GlanceAppWidget() {
            override val sizeMode = SizeMode.Exact
            override suspend fun provideGlance(context: android.content.Context, id: GlanceId) =
                provideContent { WidgetContent(widgetData(Samples.upcoming).copy(entries = entries), WidgetView()) }
        }
        // The widget sends one layout for each way the phone can be turned.
        val bytes = listOf(260, 520).sumOf { height ->
            val views = runBlocking { full.compose(context, size = DpSize(320.dp, height.dp)) }
            val parcel = Parcel.obtain()
            views.writeToParcel(parcel, 0)
            // A phone passes pictures on in shared memory, outside the message. The test environment doesn't.
            val sky = 320 * 2 * (if (height < 380) 160 else 208) * 2 * 4
            (parcel.dataSize() - sky).also { parcel.recycle() }
        }
        println("Widget size: $bytes bytes")
        assertTrue("$bytes bytes", bytes < 500_000)
    }

    /** Before Android 13 the arrows take the place of swiping. */
    @Test
    @Config(sdk = [32])
    fun widgetOnAndroid12() = widget("widget-android-12", 340, 430)

    /** Swipes the timeline to a later date, the way a finger would. */
    @Test
    @Config(sdk = [33, 36])
    fun widgetSwiped() = swipeThrough("widget-swiped", Samples.upcoming)

    @Test
    fun widgetSwipedOnABusyDay() = swipeThrough("widget-busy", Samples.busy)

    private fun swipeThrough(name: String, state: UpcomingState) {
        widget("$name-0", 340, 430, data = widgetData(state))
        for (i in 1..4) {
            val host = checkNotNull(host)
            val y = host.height * 0.4f
            val from = host.width * 0.9f
            val start = SystemClock.uptimeMillis()
            fun touch(action: Int, x: Float, after: Long) =
                MotionEvent.obtain(start, start + after, action, x, y, 0).let { host.dispatchTouchEvent(it); it.recycle() }
            compose.runOnUiThread {
                touch(MotionEvent.ACTION_DOWN, from, 0)
                for (step in 1..40) touch(MotionEvent.ACTION_MOVE, from - host.width * 0.8f * step / 40, step * 20L)
                // Resting before letting go, so it doesn't roll on.
                touch(MotionEvent.ACTION_MOVE, from - host.width * 0.8f, 1500)
                touch(MotionEvent.ACTION_UP, from - host.width * 0.8f, 1520)
            }
            compose.waitForIdle()
            capture("$name-$i")
        }
        val strip = checkNotNull(host).findViewById<ListView>(R.id.strip)
        assertTrue("Still at the start", strip.firstVisiblePosition > 1 || strip.getChildAt(0).top < -strip.height)
    }

    @Test
    fun widgetEmpty() = widget("widget-empty", 320, 260, data = widgetData(Samples.upcoming).copy(entries = emptyList()))

    @OptIn(ExperimentalRoborazziApi::class)
    private fun screen(name: String, qualifiers: String? = null, content: @Composable () -> Unit) {
        qualifiers?.let { RuntimeEnvironment.setQualifiers(it) }
        compose.setContent { AppTheme { content() } }
        compose.waitForIdle()
        capture(name)
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) = captureScreenRoboImage("build/screenshots/$name.png")

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun widget(
        name: String,
        width: Int,
        height: Int,
        view: WidgetView = WidgetView(),
        data: WidgetData = widgetData(Samples.upcoming),
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val sample = object : GlanceAppWidget() {
            override val sizeMode = SizeMode.Exact
            override suspend fun provideGlance(context: android.content.Context, id: GlanceId) =
                provideContent { WidgetContent(data, view) }
        }
        val remoteViews = runBlocking { sample.compose(context, size = DpSize(width.dp, height.dp)) }
        // Lists in a widget only fill in inside a real widget host.
        shownWidget = Triple(remoteViews, width, height)
        if (!hosting) {
            hosting = true
            compose.setContent { WidgetHost() }
        }
        compose.waitForIdle()
        capture(name)
    }

    private var shownWidget by mutableStateOf<Triple<RemoteViews, Int, Int>?>(null)
    private var hosting = false
    private var host: AppWidgetHostView? = null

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
                    factory = { AppWidgetHostView(it).apply { setPadding(0, 0, 0, 0); addView(views.apply(it, this)); host = this } },
                    modifier = Modifier.size(width.dp, height.dp),
                )
            }
        }
    }
}
