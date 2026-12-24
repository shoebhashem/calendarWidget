package com.calendarwidget.android

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Parcel
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.test.core.app.ApplicationProvider
import com.calendarwidget.android.ui.AppTheme
import com.calendarwidget.android.ui.BirthdayScreen
import com.calendarwidget.android.ui.ConnectionScreen
import com.calendarwidget.android.ui.EventScreen
import com.calendarwidget.android.ui.PeopleScreen
import com.calendarwidget.android.ui.SettingsScreen
import com.calendarwidget.android.ui.UpcomingScreen
import com.calendarwidget.android.ui.UpcomingState
import com.calendarwidget.android.ui.PeopleState
import com.calendarwidget.android.widget.WidgetContent
import com.calendarwidget.android.widget.WidgetData
import com.calendarwidget.shared.model.EntryFilter
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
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
    fun firstStart() = screen("first-start") {
        UpcomingScreen(UpcomingState(Samples.today, emptyList(), calendarAccess = false), Samples) { }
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
    fun widgetSmall() = widget("widget-small", 150, 150)

    @Test
    fun widgetWide() = widget("widget-wide", 320, 130)

    @Test
    fun widgetMedium() = widget("widget-medium", 320, 260)

    @Test
    fun widgetLargeSwedish() {
        RuntimeEnvironment.setQualifiers("+sv")
        widget("widget-large-sv", 320, 520)
    }

    @Test
    fun widgetDark() {
        RuntimeEnvironment.setQualifiers("+night")
        widget("widget-dark", 320, 520)
    }

    @Test
    fun widgetBirthdays() = widget("widget-birthdays", 320, 260, EntryFilter.BIRTHDAYS)

    /** Android hands the widget to the launcher in one message of at most 1 MB, shared with other traffic. */
    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    @Test
    fun fullWidgetFitsInOneMessage() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val entries = List(300) { i -> Samples.upcoming.entries!![i % 7].copy(id = "$i", title = "A rather long event title, number $i") }
        val full = object : GlanceAppWidget() {
            override val sizeMode = SizeMode.Exact
            override suspend fun provideGlance(context: android.content.Context, id: GlanceId) =
                provideContent { WidgetContent(WidgetData(entries, Samples.today), EntryFilter.ALL) }
        }
        // The widget sends one layout per size it supports; the two tall ones carry the list.
        val bytes = listOf(260, 520).sumOf { height ->
            val views = runBlocking { full.compose(context, size = DpSize(320.dp, height.dp)) }
            val parcel = Parcel.obtain()
            views.writeToParcel(parcel, 0)
            parcel.dataSize().also { parcel.recycle() }
        }
        println("Widget size: $bytes bytes")
        assertTrue("$bytes bytes", bytes < 500_000)
    }

    @Test
    fun widgetEmpty() = widget("widget-empty", 320, 260, data = WidgetData(emptyList(), Samples.today))

    @OptIn(ExperimentalRoborazziApi::class)
    private fun screen(name: String, qualifiers: String? = null, content: @Composable () -> Unit) {
        qualifiers?.let { RuntimeEnvironment.setQualifiers(it) }
        compose.setContent { AppTheme { content() } }
        compose.waitForIdle()
        captureScreenRoboImage("build/screenshots/$name.png")
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun widget(
        name: String,
        width: Int,
        height: Int,
        filter: EntryFilter = EntryFilter.ALL,
        data: WidgetData = WidgetData(Samples.upcoming.entries.orEmpty(), Samples.today),
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val sample = object : GlanceAppWidget() {
            override val sizeMode = SizeMode.Exact
            override suspend fun provideGlance(context: android.content.Context, id: GlanceId) =
                provideContent { WidgetContent(data, filter) }
        }
        val remoteViews = runBlocking { sample.compose(context, size = DpSize(width.dp, height.dp)) }
        val density = context.resources.displayMetrics.density
        val w = (width * density).toInt()
        val h = (height * density).toInt()
        // Lists in a widget only fill in inside a real widget host.
        val parent = AppWidgetHostView(context)
        parent.addView(remoteViews.apply(context, parent))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(bitmap))
        File("build/screenshots").mkdirs()
        File("build/screenshots/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
