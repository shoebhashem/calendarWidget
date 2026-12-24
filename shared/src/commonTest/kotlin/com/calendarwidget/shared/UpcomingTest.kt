package com.calendarwidget.shared

import com.calendarwidget.shared.calendar.CalendarType
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.calendar.PhoneEvent
import com.calendarwidget.shared.calendar.buildUpcoming
import com.calendarwidget.shared.calendar.nextChange
import com.calendarwidget.shared.model.Birthday
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.sharing.Connection
import com.calendarwidget.shared.sharing.ConnectionStatus
import com.calendarwidget.shared.sharing.SharedBirthday
import com.calendarwidget.shared.sharing.SharedData
import com.calendarwidget.shared.sharing.SharedEvent
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class UpcomingTest {
    private val stockholm = TimeZone.of("Europe/Stockholm")
    private val now = Instant.parse("2027-01-10T11:00:00Z") // 12:00 in Stockholm
    private val today = LocalDate(2027, 1, 10)

    private val own = PhoneCalendar("own", "Private", "a@example.com", 0, CalendarType.OWN, true)
    private val club = PhoneCalendar("club", "Club", "a@example.com", 0, CalendarType.EXTERNAL, false)
    private val contacts = PhoneCalendar("bdays", "Birthdays", "a@example.com", 0, CalendarType.BIRTHDAYS, false)

    private fun event(id: String, start: String, end: String, allDay: Boolean = false, calendar: String = "own") =
        PhoneEvent(calendar, id, 1, id, null, Instant.parse(start), Instant.parse(end), allDay)

    private fun upcoming(
        events: List<PhoneEvent> = emptyList(),
        birthdays: List<Birthday> = emptyList(),
        shared: SharedData = SharedData(),
        zone: TimeZone = stockholm,
    ) = buildUpcoming(now, zone, listOf(own, club, contacts), events, birthdays, shared)

    @Test
    fun sortsEverySourceByDateAndDropsWhatIsOver() {
        val result = upcoming(
            events = listOf(
                event("later", "2027-01-12T09:00:00Z", "2027-01-12T10:00:00Z"),
                event("over", "2027-01-10T08:00:00Z", "2027-01-10T09:00:00Z"),
                event("ongoing", "2027-01-10T10:00:00Z", "2027-01-10T12:00:00Z"),
            ),
            birthdays = listOf(Birthday("b", "Anna", 1, 11, 2000)),
        )
        assertEquals(listOf("ongoing", "Anna", "later"), result.map { it.title })
        assertEquals(listOf(0, 1, 2), result.map { it.daysLeft(today) })
        assertEquals(27, result[1].age)
    }

    @Test
    fun allDayEventsKeepTheirDateInEveryTimeZone() {
        val event = event("trip", "2027-01-15T00:00:00Z", "2027-01-18T00:00:00Z", allDay = true)
        for (zone in listOf("America/Los_Angeles", "Asia/Tokyo")) {
            val entry = upcoming(listOf(event), zone = TimeZone.of(zone)).single()
            assertEquals(LocalDate(2027, 1, 15), entry.date)
            assertEquals(LocalDate(2027, 1, 17), entry.endDate)
            assertEquals(null, entry.startTime)
        }
    }

    @Test
    fun yesterdaysAllDayEventIsOver() {
        assertEquals(
            emptyList(),
            upcoming(listOf(event("y", "2027-01-09T00:00:00Z", "2027-01-10T00:00:00Z", allDay = true))),
        )
    }

    @Test
    fun eventThatStartedEarlierCountsAsToday() {
        val result = upcoming(
            listOf(
                event("today", "2027-01-10T15:00:00Z", "2027-01-10T16:00:00Z"),
                event("trip", "2027-01-08T00:00:00Z", "2027-01-12T00:00:00Z", allDay = true),
            ),
        )
        assertEquals(listOf("trip", "today"), result.map { it.title })
        assertEquals(0, result.first().daysLeft(today))
    }

    @Test
    fun eventEndingAtMidnightCoversOneDay() {
        val entry = upcoming(listOf(event("party", "2027-01-11T18:00:00Z", "2027-01-11T23:00:00Z"))).single()
        assertEquals(LocalDate(2027, 1, 11), entry.endDate)
        assertEquals(LocalTime(19, 0), entry.startTime)
    }

    @Test
    fun sharedEntriesShowOwnerAndSkipOnesAlreadyOnThePhone() {
        val dinner = event("Dinner", "2027-01-12T18:00:00Z", "2027-01-12T20:00:00Z")
        fun shared(id: String, title: String, busy: Boolean) =
            SharedEvent(id, "u2", title, null, dinner.startsAt, dinner.endsAt, false, busy)
        val result = upcoming(
            events = listOf(dinner),
            birthdays = listOf(Birthday("b", "Anna", 3, 1)),
            shared = SharedData(
                connections = listOf(Connection("c", "u2", "Sam", "sam@example.com", ConnectionStatus.ACCEPTED)),
                events = listOf(shared("1", "Dinner", false), shared("2", "Busy", true)),
                birthdays = listOf(
                    SharedBirthday("x", "u2", "anna", 3, 1),
                    SharedBirthday("y", "u2", "Olle", 4, 1, 2020),
                ),
            ),
        )
        assertEquals(listOf("shared:2", "event:own:Dinner", "birthday:b", "shared-birthday:y"), result.map { it.id })
        assertEquals("Sam", result.first().sourceName)
        assertEquals("", result.first().title)
    }

    @Test
    fun nextChangeIsTheFirstEndOrMidnight() {
        val ongoing = upcoming(listOf(event("a", "2027-01-10T10:00:00Z", "2027-01-10T12:00:00Z")))
        assertEquals(Instant.parse("2027-01-10T12:00:00Z"), nextChange(ongoing, now, stockholm))
        val untilMidnight = upcoming(listOf(event("b", "2027-01-10T18:00:00Z", "2027-01-10T23:00:00Z")))
        assertEquals(Instant.parse("2027-01-10T23:00:00Z"), nextChange(untilMidnight, now, stockholm))
        assertEquals(Instant.parse("2027-01-10T23:00:00Z"), nextChange(emptyList(), now, stockholm))
    }

    @Test
    fun filtersSeparateSources() {
        val result = upcoming(
            events = listOf(
                event("mine", "2027-01-11T09:00:00Z", "2027-01-11T10:00:00Z"),
                event("match", "2027-01-12T09:00:00Z", "2027-01-12T10:00:00Z", calendar = "club"),
                event("Contact", "2027-01-13T00:00:00Z", "2027-01-14T00:00:00Z", allDay = true, calendar = "bdays"),
            ),
            birthdays = listOf(Birthday("b", "Anna", 3, 1)),
        )
        fun titles(filter: EntryFilter) = result.filter(filter::matches).map { it.title }
        assertEquals(listOf("mine"), titles(EntryFilter.OWN))
        assertEquals(listOf("match"), titles(EntryFilter.EXTERNAL))
        assertEquals(listOf("Contact", "Anna"), titles(EntryFilter.BIRTHDAYS))
        assertEquals(EntryKind.BIRTHDAY, result[2].kind)
        assertEquals(4, titles(EntryFilter.ALL).size)
    }
}
