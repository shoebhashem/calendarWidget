package com.calendarwidget.shared.calendar

import com.calendarwidget.shared.model.CalendarEntry
import kotlinx.datetime.LocalDate

/**
 * Access to the calendars on the device.
 * Android implements this with the Calendar Provider, iOS with EventKit.
 */
interface CalendarRepository {
    suspend fun upcoming(from: LocalDate, days: Int): List<CalendarEntry>
}
