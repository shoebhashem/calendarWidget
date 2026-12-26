package com.calendarwidget.android

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.startup.InitializationProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.calendarwidget.android.sync.RefreshWorker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

class TestCalendarApp : CalendarApp() {
    override fun onCreate() {
        // Phones run library initializers before the app starts. Robolectric leaves that to us.
        Robolectric.setupContentProvider(InitializationProvider::class.java, "$packageName.androidx-startup")
        // WorkManager needs its test setup before the app schedules anything.
        WorkManagerTestInitHelper.initializeTestWorkManager(this, Configuration.Builder().build())
        super.onCreate()
    }
}

/** Runs the real app against a stand-in for the phone's calendar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TestCalendarApp::class, qualifiers = "w400dp-h860dp-xhdpi")
class AppFlowTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<TestCalendarApp>()

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(FakeCalendarProvider::class.java, CalendarContract.AUTHORITY)
    }

    private fun waitForText(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun addsABirthdayWithoutCalendarAccess() {
        ActivityScenario.launch(QuickAddActivity::class.java).use { screen ->
            compose.onNode(hasSetTextAction()).performTextInput("Anna's birthday 3 March")
            compose.onNodeWithText("Save").performClick()
            // It closes by itself once the birthday is saved.
            var closing = false
            compose.waitUntil(10_000) {
                screen.onActivity { closing = it.isFinishing }
                closing
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("Allow calendar access")
            waitForText("Anna")
        }
    }

    @Test
    fun opensTheFullFormWithWhatWasWritten() {
        ActivityScenario.launch<MainActivity>(MainActivity.formIntent(app, "Leo birthday 12 June 2015")).use {
            waitForText("New birthday")
            compose.onNodeWithText("Leo").assertIsDisplayed()
            compose.onNodeWithText("2015").assertIsDisplayed()
        }
    }

    @Test
    fun showsPhoneEventsExceptCancelledAndDeclinedOnes() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        val titles = runBlocking { app.core.upcoming() }.map { it.title }
        assertEquals(listOf("Dentist"), titles)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("Dentist")
            compose.onNodeWithText("People").performClick()
            waitForText("Continue with Google")
            compose.onNodeWithText("Settings").performClick()
            waitForText("Private")
        }
    }

    @Test
    fun remembersTheChosenColors() {
        fun openSettings() {
            waitForText("Settings")
            compose.onNodeWithText("Settings").performClick()
            waitForText("Aurora")
        }

        fun waitUntilAuroraIsChosen() = compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("Aurora") and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openSettings()
            compose.onNodeWithText("Aurora").performClick()
            waitUntilAuroraIsChosen()
        }
        // Opened again, the screen starts from what was saved.
        ActivityScenario.launch(MainActivity::class.java).use {
            openSettings()
            waitUntilAuroraIsChosen()
        }
    }

    @Test
    fun backgroundRefreshSucceeds() = runBlocking {
        val worker = TestListenableWorkerBuilder<RefreshWorker>(app).build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
    }
}

private val start = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(30)

class FakeCalendarProvider : ContentProvider() {
    private val calendar = mapOf<String, Any?>(
        Calendars._ID to 7, Calendars.CALENDAR_DISPLAY_NAME to "Private", Calendars.ACCOUNT_NAME to "a@example.com",
        Calendars.ACCOUNT_TYPE to "com.google", Calendars.OWNER_ACCOUNT to "a@example.com",
        Calendars.CALENDAR_COLOR to -1, Calendars.CALENDAR_ACCESS_LEVEL to Calendars.CAL_ACCESS_OWNER,
        Calendars.VISIBLE to 1,
    )

    private fun instance(id: Int, title: String, status: Int?, answer: Int) = mapOf(
        Instances.EVENT_ID to id, Instances.CALENDAR_ID to 7, Instances.BEGIN to start,
        Instances.END to start + 1000, Instances.TITLE to title, Instances.ALL_DAY to 0,
        Instances.STATUS to status, Instances.SELF_ATTENDEE_STATUS to answer,
    )

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor {
        val rows = when (uri.pathSegments.first()) {
            "calendars" -> listOf(calendar)
            "instances" -> listOf(
                instance(1, "Dentist", null, Attendees.ATTENDEE_STATUS_NONE),
                instance(2, "Cancelled", Events.STATUS_CANCELED, Attendees.ATTENDEE_STATUS_NONE),
                instance(3, "Declined", Events.STATUS_CONFIRMED, Attendees.ATTENDEE_STATUS_DECLINED),
            )
            else -> listOf(mapOf(Events._ID to 1, Events._SYNC_ID to "sync-1"))
        }
        return MatrixCursor(projection!!).apply {
            rows.forEach { row -> addRow(projection.map { row[it] }) }
        }
    }

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
}
