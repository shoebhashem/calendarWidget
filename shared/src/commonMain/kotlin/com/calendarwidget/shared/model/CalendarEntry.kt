package com.calendarwidget.shared.model

import kotlinx.datetime.LocalDate

/** Where an entry came from, shown next to it in the app and the widget. */
enum class EntrySource { OWN_CALENDAR, BIRTHDAY, SHARED, EXTERNAL }

/** One item in the upcoming list. Platform calendars, birthdays and shared dates all map to this. */
data class CalendarEntry(
    val id: String,
    val title: String,
    val date: LocalDate,
    val source: EntrySource,
)
