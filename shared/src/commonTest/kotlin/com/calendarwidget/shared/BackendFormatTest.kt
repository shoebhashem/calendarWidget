package com.calendarwidget.shared

import com.calendarwidget.shared.backend.backendJson
import com.calendarwidget.shared.sharing.BlockedPerson
import com.calendarwidget.shared.sharing.Connection
import com.calendarwidget.shared.sharing.ConnectionStatus
import com.calendarwidget.shared.sharing.SharedEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/** Rows exactly as the backend writes them. */
class BackendFormatTest {
    @Test
    fun readsSharedEvent() {
        val event = backendJson.decodeFromString<SharedEvent>(
            """{"id":"1","owner_id":"2","calendar_name":"","title":"Busy","location":null,
               "starts_at":"2027-01-10T11:00:00+00:00","ends_at":"2027-01-10T12:30:00.5+00:00",
               "all_day":false,"busy_only":true}""",
        )
        assertEquals(Instant.parse("2027-01-10T11:00:00Z"), event.startsAt)
        assertEquals(Instant.parse("2027-01-10T12:30:00.5Z"), event.endsAt)
    }

    @Test
    fun readsConnection() {
        val connection = backendJson.decodeFromString<Connection>(
            """{"id":"1","user_id":"2","display_name":"","email":"sam@example.com","status":"accepted"}""",
        )
        assertEquals(ConnectionStatus.ACCEPTED, connection.status)
        assertEquals("sam@example.com", connection.name)
    }

    @Test
    fun readsBlockedPerson() {
        val person = backendJson.decodeFromString<BlockedPerson>(
            """{"user_id":"2","display_name":"Sam Berg","email":"sam@example.com"}""",
        )
        assertEquals("Sam Berg", person.name)
    }
}
