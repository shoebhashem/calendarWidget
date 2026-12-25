package com.calendarwidget.android.data

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import com.calendarwidget.shared.calendar.CalendarType
import com.calendarwidget.shared.calendar.DeviceCalendars
import com.calendarwidget.shared.calendar.NewEvent
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.calendar.PhoneEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest
import java.time.ZoneId
import kotlin.time.Instant

/** Reads and writes calendars through Android's Calendar Provider. */
class AndroidDeviceCalendars(private val context: Context) : DeviceCalendars {
    private val resolver: ContentResolver get() = context.contentResolver

    override fun hasPermission(): Boolean = PERMISSIONS.all {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }

    override suspend fun calendars(): List<PhoneCalendar> = withContext(Dispatchers.IO) {
        queryCalendars().map { it.calendar }
    }

    override suspend fun events(
        calendarKeys: Set<String>,
        from: Instant,
        to: Instant,
    ): List<PhoneEvent> = withContext(Dispatchers.IO) {
        val keysById = queryCalendars().filter { it.calendar.key in calendarKeys }.associate { it.id to it.calendar.key }
        if (keysById.isEmpty()) return@withContext emptyList()
        val calendarFilter = keysById.keys.joinToString(",", "${Events.CALENDAR_ID} IN (", ")")
        val syncIds = querySyncIds(calendarFilter)

        val uri = Instances.CONTENT_URI.buildUpon().let {
            ContentUris.appendId(it, from.toEpochMilliseconds())
            ContentUris.appendId(it, to.toEpochMilliseconds())
            it.build()
        }
        query(uri, INSTANCE_COLUMNS, calendarFilter, "${Instances.BEGIN} ASC") { row ->
            val cancelled = !row.isNull(7) && row.getInt(7) == Events.STATUS_CANCELED
            val declined = row.getInt(8) == Attendees.ATTENDEE_STATUS_DECLINED
            if (cancelled || declined) return@query null
            val eventId = row.getLong(0)
            val begin = row.getLong(2)
            PhoneEvent(
                calendarKey = keysById.getValue(row.getLong(1)),
                externalId = "${syncIds[eventId] ?: "local-$eventId"}@$begin",
                localEventId = eventId,
                title = row.getString(4).orEmpty(),
                location = row.getString(5)?.takeIf { it.isNotBlank() },
                startsAt = Instant.fromEpochMilliseconds(begin),
                endsAt = Instant.fromEpochMilliseconds(maxOf(begin, row.getLong(3))),
                allDay = row.getInt(6) == 1,
            )
        }.filterNotNull()
    }

    override suspend fun addEvent(event: NewEvent): Unit = withContext(Dispatchers.IO) {
        val calendar = queryCalendars().firstOrNull { it.calendar.key == event.calendarKey }
            ?: throw IOException("Calendar is no longer on this phone")
        val values = ContentValues().apply {
            put(Events.CALENDAR_ID, calendar.id)
            put(Events.TITLE, event.title)
            put(Events.EVENT_LOCATION, event.location)
            put(Events.DTSTART, event.startsAt.toEpochMilliseconds())
            put(Events.DTEND, event.endsAt.toEpochMilliseconds())
            put(Events.ALL_DAY, if (event.allDay) 1 else 0)
            put(Events.EVENT_TIMEZONE, if (event.allDay) "UTC" else ZoneId.systemDefault().id)
        }
        resolver.insert(Events.CONTENT_URI, values) ?: throw IOException("The calendar did not accept the event")
    }

    private class CalendarRow(val id: Long, val calendar: PhoneCalendar)

    private fun queryCalendars(): List<CalendarRow> =
        query(Calendars.CONTENT_URI, CALENDAR_COLUMNS, null, Calendars.CALENDAR_DISPLAY_NAME) { row ->
            val account = row.getString(2).orEmpty()
            val owner = row.getString(4).orEmpty()
            val access = row.getInt(6)
            val name = row.getString(1).orEmpty()
            CalendarRow(
                id = row.getLong(0),
                calendar = PhoneCalendar(
                    key = calendarKey(row.getString(3).orEmpty(), account, owner, row.getString(8).orEmpty()),
                    name = name,
                    accountName = account,
                    color = row.getInt(5),
                    type = calendarType(owner, access),
                    writable = access >= Calendars.CAL_ACCESS_CONTRIBUTOR,
                    visible = row.getInt(7) == 1,
                ),
            )
        }

    /** The server's id for each event, which is the same on every phone with this account. */
    private fun querySyncIds(calendarFilter: String): Map<Long, String> =
        query(Events.CONTENT_URI, arrayOf(Events._ID, Events._SYNC_ID), calendarFilter, null) { row ->
            row.getString(1)?.let { row.getLong(0) to it }
        }.filterNotNull().toMap()

    private fun <T> query(
        uri: Uri,
        columns: Array<String>,
        selection: String?,
        order: String?,
        read: (Cursor) -> T,
    ): List<T> = resolver.query(uri, columns, selection, null, order)?.use { cursor ->
        buildList(cursor.count) { while (cursor.moveToNext()) add(read(cursor)) }
    }.orEmpty()

    companion object {
        /** One group, so Android shows a single prompt. */
        val PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

        private val CALENDAR_COLUMNS = arrayOf(
            Calendars._ID,
            Calendars.CALENDAR_DISPLAY_NAME,
            Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE,
            Calendars.OWNER_ACCOUNT,
            Calendars.CALENDAR_COLOR,
            Calendars.CALENDAR_ACCESS_LEVEL,
            Calendars.VISIBLE,
            Calendars.NAME,
        )

        private val INSTANCE_COLUMNS = arrayOf(
            Instances.EVENT_ID,
            Instances.CALENDAR_ID,
            Instances.BEGIN,
            Instances.END,
            Instances.TITLE,
            Instances.EVENT_LOCATION,
            Instances.ALL_DAY,
            Instances.STATUS,
            Instances.SELF_ATTENDEE_STATUS,
        )
    }
}

internal fun calendarType(ownerAccount: String, accessLevel: Int): CalendarType = when {
    // Google's calendar of contacts' birthdays.
    ownerAccount.endsWith("#contacts@group.v.calendar.google.com") -> CalendarType.BIRTHDAYS
    ownerAccount.endsWith("@import.calendar.google.com") -> CalendarType.EXTERNAL
    accessLevel < Calendars.CAL_ACCESS_CONTRIBUTOR -> CalendarType.EXTERNAL
    else -> CalendarType.OWN
}

/** Hashed because connections can see the key, and the parts contain email addresses. */
internal fun calendarKey(accountType: String, accountName: String, ownerAccount: String, name: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(listOf(accountType, accountName, ownerAccount, name).joinToString("\n").toByteArray())
        .take(16)
        .joinToString("") { "%02x".format(it) }
