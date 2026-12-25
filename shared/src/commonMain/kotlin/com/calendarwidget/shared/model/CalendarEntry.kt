package com.calendarwidget.shared.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.daysUntil

enum class EntryKind { EVENT, BIRTHDAY }

/** Whose date it is, shown next to it in the app and the widget. */
enum class EntrySource { OWN, EXTERNAL, SHARED }

/** One item in the upcoming list. Phone calendars, birthdays and shared dates all map to this. */
data class CalendarEntry(
    val id: String,
    val title: String,
    val date: LocalDate,
    val kind: EntryKind = EntryKind.EVENT,
    val source: EntrySource = EntrySource.OWN,
    /** Last day the entry covers, inclusive. */
    val endDate: LocalDate = date,
    /** Null for all-day entries and birthdays. */
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
    /** Calendar name, or the connection's name for shared entries. */
    val sourceName: String = "",
    val location: String? = null,
    /** Age the person turns on [date], when the birth year is known. */
    val age: Int? = null,
    /** Shared as busy/free: the title is empty and the UI shows its own word for "busy". */
    val busyOnly: Boolean = false,
    /** Set for the user's own birthdays, so the UI can edit them. */
    val birthdayId: String? = null,
    /** Set for events on this phone, so the UI can open them in the calendar app. */
    val phoneEventId: Long? = null,
) {
    /** 0 for today and for multi-day entries that already started. */
    fun daysLeft(today: LocalDate): Int = today.daysUntil(date).coerceAtLeast(0)
}

enum class EntryFilter {
    ALL, BIRTHDAYS, OWN, SHARED, EXTERNAL;

    fun matches(entry: CalendarEntry): Boolean = when (this) {
        ALL -> true
        BIRTHDAYS -> entry.kind == EntryKind.BIRTHDAY
        OWN -> entry.kind == EntryKind.EVENT && entry.source == EntrySource.OWN
        SHARED -> entry.source == EntrySource.SHARED
        EXTERNAL -> entry.source == EntrySource.EXTERNAL
    }
}
