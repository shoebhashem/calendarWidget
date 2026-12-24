package com.calendarwidget.android

import android.provider.CalendarContract.Calendars
import com.calendarwidget.android.data.calendarKey
import com.calendarwidget.android.data.calendarType
import com.calendarwidget.android.ui.googleCalendarLink
import com.calendarwidget.android.ui.isValidDay
import com.calendarwidget.android.ui.newEvent
import com.calendarwidget.shared.calendar.CalendarType
import com.calendarwidget.shared.calendar.PhoneCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class LogicTest {
    private val calendar = PhoneCalendar("k", "Private", "a@example.com", 0, CalendarType.OWN, true)

    @Test
    fun calendarTypes() {
        val owner = Calendars.CAL_ACCESS_OWNER
        val read = Calendars.CAL_ACCESS_READ
        assertEquals(CalendarType.OWN, calendarType("a@example.com", owner))
        assertEquals(CalendarType.EXTERNAL, calendarType("x@import.calendar.google.com", owner))
        assertEquals(CalendarType.EXTERNAL, calendarType("club@group.calendar.google.com", read))
        assertEquals(CalendarType.BIRTHDAYS, calendarType("addressbook#contacts@group.v.calendar.google.com", read))
    }

    @Test
    fun calendarKeyIsStableAndHidesTheAccount() {
        val key = calendarKey("com.google", "a@example.com", "a@example.com", "")
        assertEquals(key, calendarKey("com.google", "a@example.com", "a@example.com", ""))
        assertNotEquals(key, calendarKey("com.google", "b@example.com", "a@example.com", ""))
        assertEquals(32, key.length)
        assertFalse(key.contains("example"))
    }

    @Test
    fun allDayEventCoversItsLastDay() {
        val day = LocalDateTime.of(2027, 1, 15, 10, 0)
        val event = newEvent(calendar, " Trip ", " ", day, day.plusDays(1), allDay = true, ZoneId.of("Europe/Stockholm"))
        assertEquals("2027-01-15T00:00:00Z", event.startsAt.toString())
        assertEquals("2027-01-17T00:00:00Z", event.endsAt.toString())
        assertEquals("Trip", event.title)
        assertNull(event.location)
    }

    @Test
    fun timedEventUsesThePhonesTimeZone() {
        val start = LocalDateTime.of(2027, 7, 1, 10, 0)
        val event = newEvent(calendar, "A", "", start, start.plusHours(1), allDay = false, ZoneId.of("Europe/Stockholm"))
        assertEquals("2027-07-01T08:00:00Z", event.startsAt.toString())
    }

    @Test
    fun birthdayDays() {
        assertTrue(isValidDay(29, 2, null))
        assertTrue(isValidDay(29, 2, 2024))
        assertFalse(isValidDay(29, 2, 2023))
        assertFalse(isValidDay(31, 4, null))
        assertFalse(isValidDay(null, 4, null))
    }

    @Test
    fun externalCalendarLinks() {
        val expected = "https://calendar.google.com/calendar/r?cid=webcal%3A%2F%2Fclub.example%2Fa.ics%3Fteam%3D1"
        assertEquals(expected, googleCalendarLink(" webcal://club.example/a.ics?team=1 "))
        assertEquals(expected, googleCalendarLink("https://club.example/a.ics?team=1"))
        assertNull(googleCalendarLink("club calendar"))
        assertNull(googleCalendarLink("https://"))
    }
}
