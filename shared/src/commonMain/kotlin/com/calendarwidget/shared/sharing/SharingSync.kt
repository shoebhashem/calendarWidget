package com.calendarwidget.shared.sharing

import com.calendarwidget.shared.calendar.DeviceCalendars
import com.calendarwidget.shared.data.LocalData
import com.calendarwidget.shared.data.LocalStore
import com.calendarwidget.shared.model.Birthday
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

/** How far ahead events are shared. */
private val SHARE_WINDOW = 180.days

/**
 * Keeps the backend copy equal to what the user shares right now, and fetches
 * what connections share. Only shared calendars and birthdays leave the phone.
 */
class SharingSync(
    private val api: SharingApi,
    private val device: DeviceCalendars,
    private val store: LocalStore,
    private val clock: Clock = Clock.System,
) {
    private val mutex = Mutex()

    suspend fun sync(userId: String) = mutex.withLock {
        api.ensureProfile()
        mergeUploadedBirthdays(userId)
        val local = store.get()
        val shares = removeSharesOfDisabledCalendars(api.ownShares(userId), local)
        uploadEvents(userId, shares)
        uploadBirthdays(userId, shares, local.birthdays)
        download()
    }

    /** On a new phone, start from the birthdays this account already uploaded. */
    private suspend fun mergeUploadedBirthdays(userId: String) {
        if (store.get().mergedUserId == userId) return
        val uploaded = api.ownBirthdays(userId)
        store.update { it.copy(birthdays = mergeBirthdays(it.birthdays, uploaded), mergedUserId = userId) }
    }

    /** Switching a calendar off in the app also stops sharing it for good. */
    private suspend fun removeSharesOfDisabledCalendars(shares: List<Share>, local: LocalData): List<Share> {
        val (removed, kept) = shares.partition { local.calendarChoices[it.calendarKey] == false }
        removed.forEach { api.removeShare(it.id) }
        return kept
    }

    private suspend fun uploadEvents(userId: String, shares: List<Share>) {
        val sharedKeys = shares.filter { it.kind == ShareKind.EVENTS }.mapNotNull { it.calendarKey }.toSet()
        val uploaded = api.ownEvents(userId)
        // Without calendar permission this phone can't tell what changed, only what is no longer shared.
        val onThisPhone = if (device.hasPermission()) device.calendars().filter { it.key in sharedKeys } else emptyList()
        val names = onThisPhone.associate { it.key to it.name }
        val now = clock.now()
        val current = if (onThisPhone.isEmpty()) emptyList() else {
            device.events(names.keys, now - 1.days, now + SHARE_WINDOW).map {
                UploadedEvent(
                    it.calendarKey, names.getValue(it.calendarKey), it.externalId,
                    it.title, it.location, it.startsAt, it.endsAt, it.allDay,
                )
            }
        }
        val changes = diffEvents(uploaded, current, sharedKeys, names.keys)
        if (changes.deleteIds.isNotEmpty()) api.deleteEvents(changes.deleteIds)
        if (changes.upsert.isNotEmpty()) api.upsertEvents(userId, changes.upsert)
    }

    private suspend fun uploadBirthdays(userId: String, shares: List<Share>, birthdays: List<Birthday>) {
        val wanted = if (shares.any { it.kind == ShareKind.BIRTHDAYS }) birthdays else emptyList()
        val uploaded = api.ownBirthdays(userId)
        val wantedIds = wanted.mapTo(mutableSetOf()) { it.id }
        val deleteIds = uploaded.map { it.id }.filter { it !in wantedIds }
        val changed = wanted - uploaded.toSet()
        if (deleteIds.isNotEmpty()) api.deleteBirthdays(deleteIds)
        if (changed.isNotEmpty()) api.upsertBirthdays(userId, changed)
    }

    private suspend fun download() {
        val now = clock.now()
        val connections = api.connections()
        val shared = SharedData(
            connections = connections,
            events = api.sharedEvents(now - 1.days, now + SHARE_WINDOW),
            birthdays = api.sharedBirthdays(),
        )
        val knownEmails = connections.mapNotNullTo(mutableSetOf()) { it.email?.lowercase() }
        store.update { local ->
            local.copy(
                shared = shared,
                sentRequests = local.sentRequests.filter { it.lowercase() !in knownEmails },
            )
        }
    }
}

internal data class EventChanges(val upsert: List<UploadedEvent>, val deleteIds: List<String>)

/**
 * Compares uploaded events with the phone. A calendar that is shared but not on
 * this phone is left alone, because another phone with the same account owns it.
 */
internal fun diffEvents(
    uploaded: List<StoredEvent>,
    current: List<UploadedEvent>,
    sharedKeys: Set<String>,
    keysOnThisPhone: Set<String>,
): EventChanges {
    val currentByKey = current.associateBy { it.calendarKey to it.externalId }
    val uploadedByKey = uploaded.associateBy { it.event.calendarKey to it.event.externalId }
    val deleteIds = uploaded.filter { stored ->
        val key = stored.event.calendarKey
        key !in sharedKeys || (key in keysOnThisPhone && (key to stored.event.externalId) !in currentByKey)
    }.map { it.id }
    val upsert = currentByKey.filter { (key, event) -> uploadedByKey[key]?.event != event }.values.toList()
    return EventChanges(upsert, deleteIds)
}

internal fun mergeBirthdays(local: List<Birthday>, uploaded: List<Birthday>): List<Birthday> {
    val ids = local.mapTo(mutableSetOf()) { it.id }
    val people = local.mapTo(mutableSetOf()) { Triple(it.name.lowercase(), it.month, it.day) }
    return local + uploaded.filter {
        it.id !in ids && Triple(it.name.lowercase(), it.month, it.day) !in people
    }
}
