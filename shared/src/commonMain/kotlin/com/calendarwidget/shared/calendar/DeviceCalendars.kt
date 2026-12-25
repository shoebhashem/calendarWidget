package com.calendarwidget.shared.calendar

import kotlin.time.Instant

enum class CalendarType { OWN, EXTERNAL, BIRTHDAYS }

/** A calendar that exists on this phone. */
data class PhoneCalendar(
    /** Stable across reinstalls and phones, and safe to upload (contains no account name). */
    val key: String,
    val name: String,
    val accountName: String,
    val color: Int,
    val type: CalendarType,
    val writable: Boolean,
    /** Whether the phone's own calendar app shows it. */
    val visible: Boolean = true,
)

/** One occurrence of an event. All-day events start and end at midnight UTC, end exclusive. */
data class PhoneEvent(
    val calendarKey: String,
    /** Stable id of this occurrence, unique within the calendar. */
    val externalId: String,
    val localEventId: Long,
    val title: String,
    val location: String?,
    val startsAt: Instant,
    val endsAt: Instant,
    val allDay: Boolean,
)

data class NewEvent(
    val calendarKey: String,
    val title: String,
    val location: String?,
    val startsAt: Instant,
    val endsAt: Instant,
    val allDay: Boolean,
)

/**
 * Access to the calendars on the device.
 * Android implements this with the Calendar Provider, iOS with EventKit.
 */
interface DeviceCalendars {
    fun hasPermission(): Boolean

    suspend fun calendars(): List<PhoneCalendar>

    suspend fun events(calendarKeys: Set<String>, from: Instant, to: Instant): List<PhoneEvent>

    suspend fun addEvent(event: NewEvent)
}
