package com.calendarwidget.android

import com.calendarwidget.android.ui.Account
import com.calendarwidget.android.ui.PeopleActions
import com.calendarwidget.android.ui.PeopleState
import com.calendarwidget.android.ui.SettingsActions
import com.calendarwidget.android.ui.UpcomingActions
import com.calendarwidget.android.ui.UpcomingState
import com.calendarwidget.shared.calendar.CalendarType
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.model.EntrySource
import com.calendarwidget.shared.sharing.Connection
import com.calendarwidget.shared.sharing.ConnectionStatus
import com.calendarwidget.shared.sharing.Share
import com.calendarwidget.shared.sharing.ShareDetail
import com.calendarwidget.shared.sharing.ShareKind
import com.calendarwidget.shared.sharing.ShareLevel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** Made-up data for screenshots. Also stands in for every action, doing nothing. */
object Samples : UpcomingActions, PeopleActions, SettingsActions {
    val today = LocalDate(2027, 1, 10)

    val calendars = listOf(
        PhoneCalendar("private", "Private", "alex@example.com", 0xFF3F7DE0.toInt(), CalendarType.OWN, true),
        PhoneCalendar("work", "Work", "alex@example.com", 0xFF2E9E5B.toInt(), CalendarType.OWN, true),
        PhoneCalendar("club", "Handball F14", "alex@example.com", 0xFFE0A03F.toInt(), CalendarType.EXTERNAL, false, visible = false),
    )

    private val entries = listOf(
        CalendarEntry("birthday:1", "Anna", LocalDate(2027, 1, 12), EntryKind.BIRTHDAY, age = 8, birthdayId = "1"),
        CalendarEntry(
            "2", "Dentist", LocalDate(2027, 1, 14), startTime = LocalTime(10, 0), endTime = LocalTime(10, 45),
            sourceName = "Private", location = "Storgatan 1", phoneEventId = 1,
        ),
        CalendarEntry(
            "3", "Match against Lugi", LocalDate(2027, 1, 16), source = EntrySource.EXTERNAL,
            startTime = LocalTime(13, 30), endTime = LocalTime(15, 0), sourceName = "Handball F14",
        ),
        CalendarEntry(
            "4", "", LocalDate(2027, 1, 18), source = EntrySource.SHARED, startTime = LocalTime(9, 0),
            endTime = LocalTime(11, 0), sourceName = "Sam Berg", busyOnly = true,
        ),
        CalendarEntry(
            "5", "Ski trip with the whole family and the neighbours", LocalDate(2027, 2, 20),
            source = EntrySource.SHARED, endDate = LocalDate(2027, 2, 27), sourceName = "Sam Berg",
        ),
        CalendarEntry("birthday:6", "Olle", LocalDate(2027, 3, 3), EntryKind.BIRTHDAY, birthdayId = "6"),
        CalendarEntry(
            "7", "Farmor", LocalDate(2027, 4, 21), EntryKind.BIRTHDAY, EntrySource.SHARED,
            sourceName = "Sam Berg", age = 80,
        ),
    )

    val upcoming = UpcomingState(today, entries, calendars = calendars)

    val connections = listOf(
        Connection("c1", "u1", "Kim Lind", "kim@example.com", ConnectionStatus.PENDING),
        Connection("c2", "u2", "Sam Berg", "sam@example.com", ConnectionStatus.ACCEPTED),
        Connection("c3", "u3", "Robin Ek", "robin@example.com", ConnectionStatus.ACCEPTED),
    )

    val people = PeopleState(
        account = Account("me", "alex@example.com", "Alex"),
        shares = listOf(
            Share("s1", "u2", ShareKind.BIRTHDAYS, null, ShareDetail.FULL),
            Share("s2", "u2", ShareKind.EVENTS, "work", ShareDetail.BUSY),
        ),
    )

    override fun setFilter(filter: EntryFilter) = Unit
    override fun select(id: String?) = Unit
    override fun allowCalendar() = Unit
    override fun addEvent() = Unit
    override fun addBirthday() = Unit
    override fun editBirthday(id: String) = Unit
    override fun deleteBirthday(id: String) = Unit
    override fun openInCalendar(entry: CalendarEntry) = Unit
    override fun signInWithGoogle() = Unit
    override fun signInWithApple() = Unit
    override fun refresh() = Unit
    override fun requestConnection(email: String) = Unit
    override fun accept(connection: Connection) = Unit
    override fun remove(connection: Connection) = Unit
    override fun open(connection: Connection) = Unit
    override fun setShareLevel(connection: Connection, kind: ShareKind, calendarKey: String?, level: ShareLevel) = Unit
    override fun addWidget() = Unit
    override fun setCalendarEnabled(key: String, enabled: Boolean) = Unit
    override fun openLink(url: String) = Unit
    override fun setDisplayName(name: String) = Unit
    override fun signOut() = Unit
    override fun deleteAccount() = Unit
}
