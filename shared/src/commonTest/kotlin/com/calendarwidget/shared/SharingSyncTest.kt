package com.calendarwidget.shared

import com.calendarwidget.shared.calendar.CalendarType
import com.calendarwidget.shared.calendar.DeviceCalendars
import com.calendarwidget.shared.calendar.NewEvent
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.calendar.PhoneEvent
import com.calendarwidget.shared.data.LocalStore
import com.calendarwidget.shared.data.TextFile
import com.calendarwidget.shared.model.Birthday
import com.calendarwidget.shared.sharing.BlockedPerson
import com.calendarwidget.shared.sharing.Connection
import com.calendarwidget.shared.sharing.ConnectionStatus
import com.calendarwidget.shared.sharing.ReportReason
import com.calendarwidget.shared.sharing.Share
import com.calendarwidget.shared.sharing.ShareDetail
import com.calendarwidget.shared.sharing.ShareKind
import com.calendarwidget.shared.sharing.SharedBirthday
import com.calendarwidget.shared.sharing.SharedEvent
import com.calendarwidget.shared.sharing.SharingApi
import com.calendarwidget.shared.sharing.SharingSync
import com.calendarwidget.shared.sharing.StoredEvent
import com.calendarwidget.shared.sharing.UploadedEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

class SharingSyncTest {
    private val now = Instant.parse("2027-01-10T11:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }
    private val api = FakeApi()
    private val device = FakeDevice()
    private val file = MemoryFile()
    private val store = LocalStore(file)
    private val sync = SharingSync(api, device, store, clock)

    @Test
    fun uploadsNothingUntilSomethingIsShared() = runTest {
        store.update { it.copy(birthdays = listOf(Birthday("b", "Anna", 3, 1))) }
        sync.sync("me")
        assertEquals(emptyMap(), api.events)
        assertEquals(emptyList(), api.birthdays)
    }

    @Test
    fun uploadsOnlyTheSharedCalendarAndRemovesItWhenSharingStops() = runTest {
        api.shares += share("s1", "work")
        sync.sync("me")
        assertEquals(listOf("work-1"), api.events.values.map { it.externalId })

        api.shares.clear()
        sync.sync("me")
        assertEquals(emptyMap(), api.events)
    }

    @Test
    fun secondSyncWithoutChangesUploadsNothing() = runTest {
        api.shares += share("s1", "work")
        sync.sync("me")
        api.upsertCalls = 0
        sync.sync("me")
        assertEquals(0, api.upsertCalls)

        device.events = device.events.map { it.copy(title = "New title") }
        sync.sync("me")
        assertEquals(1, api.upsertCalls)
        assertEquals(listOf("New title"), api.events.values.map { it.title })
    }

    @Test
    fun eventDeletedOnThePhoneIsRemoved() = runTest {
        api.shares += share("s1", "work")
        sync.sync("me")
        device.events = emptyList()
        sync.sync("me")
        assertEquals(emptyMap(), api.events)
    }

    @Test
    fun keepsEventsOfSharedCalendarsThatLiveOnAnotherPhone() = runTest {
        api.shares += share("s1", "tablet")
        val other = UploadedEvent("tablet", "Tablet", "t-1", "x", null, now, now, false)
        api.events["remote"] = other
        sync.sync("me")
        assertEquals(mapOf("remote" to other), api.events)
    }

    @Test
    fun losingCalendarPermissionDoesNotWipeSharedEvents() = runTest {
        api.shares += share("s1", "work")
        sync.sync("me")
        device.permission = false
        sync.sync("me")
        assertEquals(1, api.events.size)
    }

    @Test
    fun switchingACalendarOffStopsSharingIt() = runTest {
        api.shares += share("s1", "work")
        sync.sync("me")
        store.update { it.copy(calendarChoices = mapOf("work" to false)) }
        sync.sync("me")
        assertEquals(emptyList(), api.shares)
        assertEquals(emptyMap(), api.events)
    }

    @Test
    fun newPhoneGetsUploadedBirthdaysInsteadOfDeletingThem() = runTest {
        val anna = Birthday("b", "Anna", 3, 1, 1990)
        api.birthdays += anna
        api.shares += Share("s", "you", ShareKind.BIRTHDAYS, null, ShareDetail.FULL)
        sync.sync("me")
        assertEquals(listOf(anna), store.get().birthdays)
        assertEquals(listOf(anna), api.birthdays)

        store.update { it.copy(birthdays = emptyList()) }
        sync.sync("me")
        assertEquals(emptyList(), api.birthdays)
    }

    @Test
    fun sentRequestDisappearsOnceConnectedAndDataSurvivesRestart() = runTest {
        store.update { it.copy(sentRequests = listOf("Sam@example.com", "eva@example.com")) }
        api.connections += Connection("c", "you", "Sam", "sam@example.com", ConnectionStatus.ACCEPTED)
        sync.sync("me")
        val reloaded = LocalStore(file).get()
        assertEquals(listOf("eva@example.com"), reloaded.sentRequests)
        assertEquals("Sam", reloaded.shared.nameOf("you"))
    }

    private fun share(id: String, key: String) = Share(id, "you", ShareKind.EVENTS, key, ShareDetail.FULL)

    private inner class FakeDevice : DeviceCalendars {
        var permission = true
        var events = listOf("work", "private").map {
            PhoneEvent(it, "$it-1", 1, "Meeting", null, now, now, false)
        }

        override fun hasPermission() = permission
        override suspend fun calendars() = listOf("work", "private").map {
            PhoneCalendar(it, it, "me@example.com", 0, CalendarType.OWN, true)
        }

        override suspend fun events(calendarKeys: Set<String>, from: Instant, to: Instant) =
            events.filter { it.calendarKey in calendarKeys }

        override suspend fun addEvent(event: NewEvent) = Unit
    }
}

private class MemoryFile : TextFile {
    private var text: String? = null
    override suspend fun read() = text
    override suspend fun write(text: String) {
        this.text = text
    }
}

private class FakeApi : SharingApi {
    val connections = mutableListOf<Connection>()
    val shares = mutableListOf<Share>()
    val events = mutableMapOf<String, UploadedEvent>()
    val birthdays = mutableListOf<Birthday>()
    var upsertCalls = 0

    override suspend fun ensureProfile() = Unit
    override suspend fun displayName(userId: String) = ""
    override suspend fun setDisplayName(userId: String, name: String) = Unit
    override suspend fun connections() = connections.toList()
    override suspend fun requestConnection(email: String) = Unit
    override suspend fun acceptConnection(connectionId: String) = Unit
    override suspend fun removeConnection(connectionId: String) = Unit
    override suspend fun block(userId: String, reason: ReportReason?, note: String) = Unit
    override suspend fun unblock(userId: String) = Unit
    override suspend fun blocked() = emptyList<BlockedPerson>()
    override suspend fun ownShares(userId: String) = shares.toList()
    override suspend fun addShare(
        userId: String,
        viewerId: String,
        kind: ShareKind,
        calendarKey: String?,
        detail: ShareDetail,
    ) = Unit

    override suspend fun updateShare(shareId: String, detail: ShareDetail) = Unit
    override suspend fun removeShare(shareId: String) {
        shares.removeAll { it.id == shareId }
    }

    override suspend fun ownEvents(userId: String) = events.map { (id, event) -> StoredEvent(id, event) }
    override suspend fun upsertEvents(userId: String, events: List<UploadedEvent>) {
        upsertCalls++
        events.forEach { this.events["${it.calendarKey}/${it.externalId}"] = it }
    }

    override suspend fun deleteEvents(ids: List<String>) {
        events -= ids.toSet()
    }

    override suspend fun ownBirthdays(userId: String) = birthdays.toList()
    override suspend fun upsertBirthdays(userId: String, birthdays: List<Birthday>) {
        this.birthdays.removeAll { old -> birthdays.any { it.id == old.id } }
        this.birthdays += birthdays
    }

    override suspend fun deleteBirthdays(ids: List<String>) {
        birthdays.removeAll { it.id in ids }
    }

    override suspend fun sharedEvents(from: Instant, to: Instant) = emptyList<SharedEvent>()
    override suspend fun sharedBirthdays() = emptyList<SharedBirthday>()
    override suspend fun deleteAccount() = Unit
}
