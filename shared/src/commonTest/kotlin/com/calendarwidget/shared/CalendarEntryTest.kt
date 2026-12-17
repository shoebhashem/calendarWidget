package com.calendarwidget.shared

import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntrySource
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class CalendarEntryTest {
    @Test
    fun entriesSortByDate() {
        val later = CalendarEntry("1", "Later", LocalDate(2027, 3, 1), EntrySource.OWN_CALENDAR)
        val sooner = CalendarEntry("2", "Sooner", LocalDate(2027, 1, 1), EntrySource.BIRTHDAY)
        assertEquals(listOf(sooner, later), listOf(later, sooner).sortedBy { it.date })
    }
}
