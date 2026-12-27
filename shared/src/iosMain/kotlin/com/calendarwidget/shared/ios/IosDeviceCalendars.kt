package com.calendarwidget.shared.ios

import com.calendarwidget.shared.calendar.CalendarType
import com.calendarwidget.shared.calendar.DeviceCalendars
import com.calendarwidget.shared.calendar.NewEvent
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.calendar.PhoneEvent
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.EventKit.EKAuthorizationStatusFullAccess
import platform.EventKit.EKCalendar
import platform.EventKit.EKCalendarType
import platform.EventKit.EKEntityType
import platform.EventKit.EKEvent
import platform.EventKit.EKEventStatusCanceled
import platform.EventKit.EKEventStore
import platform.EventKit.EKParticipant
import platform.EventKit.EKParticipantStatus
import platform.EventKit.EKSpan
import platform.Foundation.NSError
import platform.UIKit.UIColor
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Reads and writes the iPhone's calendars through EventKit. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosDeviceCalendars : DeviceCalendars {
    /** One for as long as the app runs, as EventKit asks for. Made late, because it only sees calendars once access is given. */
    private var opened: EKEventStore? = null
    val store: EKEventStore get() = opened ?: EKEventStore().also { if (hasPermission()) opened = it }

    override fun hasPermission(): Boolean =
        EKEventStore.authorizationStatusForEntityType(EKEntityType.EKEntityTypeEvent) == EKAuthorizationStatusFullAccess

    override suspend fun calendars(): List<PhoneCalendar> = withContext(Dispatchers.Default) {
        keyed().map { (key, calendar) ->
            PhoneCalendar(
                key = key,
                name = calendar.title,
                accountName = calendar.source?.title.orEmpty(),
                color = calendar.CGColor?.let { UIColor(cGColor = it).argb() } ?: 0,
                type = type(calendar),
                writable = calendar.allowsContentModifications,
            )
        }.sortedBy { it.name.lowercase() }
    }

    override suspend fun events(calendarKeys: Set<String>, from: Instant, to: Instant): List<PhoneEvent> =
        withContext(Dispatchers.Default) {
            val keys = keyed().filterKeys { it in calendarKeys }.entries.associate { it.value.calendarIdentifier to it.key }
            find(keyed().filterKeys { it in calendarKeys }.values.toList(), from, to).mapNotNull { event ->
                val key = keys[event.calendar?.calendarIdentifier] ?: return@mapNotNull null
                val (starts, ends) = event.time() ?: return@mapNotNull null
                PhoneEvent(
                    calendarKey = key,
                    externalId = event.externalId(),
                    // EventKit's own ids are texts. The app finds an event again with [event] instead.
                    localEventId = event.externalId().hashCode().toLong(),
                    title = event.title.orEmpty(),
                    location = event.location?.takeIf { it.isNotBlank() },
                    startsAt = starts,
                    endsAt = maxOf(starts, ends),
                    allDay = event.allDay,
                )
            }
        }

    override suspend fun addEvent(event: NewEvent): Unit = withContext(Dispatchers.Default) {
        val calendar = keyed()[event.calendarKey] ?: error("Calendar is no longer on this phone")
        val zone = TimeZone.currentSystemDefault()
        val made = EKEvent.eventWithEventStore(store)
        made.calendar = calendar
        made.title = event.title
        made.location = event.location
        made.allDay = event.allDay
        if (event.allDay) {
            // EventKit counts days in the phone's time zone, and the last day is included.
            made.startDate = event.startsAt.toLocalDateTime(TimeZone.UTC).date.toNSDate(zone)
            made.endDate = event.endsAt.toLocalDateTime(TimeZone.UTC).date.minus(1, DateTimeUnit.DAY).toNSDate(zone)
        } else {
            made.startDate = event.startsAt.toNSDate()
            made.endDate = event.endsAt.toNSDate()
        }
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            if (!store.saveEvent(made, EKSpan.EKSpanThisEvent, error.ptr)) {
                error(error.value?.localizedDescription ?: "The calendar did not accept the event")
            }
        }
    }

    /** The event behind an entry of the upcoming list, to show it on the iPhone's own event screen. */
    fun event(entryId: String): EKEvent? {
        val (key, externalId) = entryId.removePrefix("event:").split(":", limit = 2).takeIf { it.size == 2 } ?: return null
        val calendar = keyed()[key] ?: return null
        val starts = externalId.substringAfterLast('@').toLongOrNull() ?: return null
        val at = Instant.fromEpochMilliseconds(starts)
        return find(listOf(calendar), at - DAY, at + DAY).firstOrNull { it.externalId() == externalId }
    }

    private fun find(calendars: List<EKCalendar>, from: Instant, to: Instant): List<EKEvent> {
        // Without calendars, EventKit would search all of them.
        if (calendars.isEmpty()) return emptyList()
        val predicate = store.predicateForEventsWithStartDate(from.toNSDate(), to.toNSDate(), calendars)
        return store.eventsMatchingPredicate(predicate).filterIsInstance<EKEvent>().filter {
            it.status != EKEventStatusCanceled && !it.declined()
        }
    }

    /**
     * Hashed because connections can see the key, and account names are often email addresses. The
     * identifier EventKit has differs between phones, so it only tells calendars with the same name apart.
     */
    private fun keyed(): Map<String, EKCalendar> {
        val found = LinkedHashMap<String, EKCalendar>()
        for (calendar in store.calendarsForEntityType(EKEntityType.EKEntityTypeEvent).filterIsInstance<EKCalendar>()) {
            val parts = listOf("ios", calendar.source?.title.orEmpty(), calendar.title)
            val key = hash(parts)
            found[if (key in found) hash(parts + calendar.calendarIdentifier) else key] = calendar
        }
        return found
    }

    private fun type(calendar: EKCalendar): CalendarType = when {
        calendar.type == EKCalendarType.EKCalendarTypeBirthday -> CalendarType.BIRTHDAYS
        calendar.type == EKCalendarType.EKCalendarTypeSubscription || !calendar.allowsContentModifications -> CalendarType.EXTERNAL
        else -> CalendarType.OWN
    }

    private fun EKEvent.declined() = attendees.orEmpty().filterIsInstance<EKParticipant>()
        .any { it.isCurrentUser() && it.participantStatus == EKParticipantStatus.EKParticipantStatusDeclined }

    /** The same on every phone with this calendar. */
    private fun EKEvent.externalId() = "${calendarItemExternalIdentifier ?: calendarItemIdentifier}@${time()?.first?.toEpochMilliseconds()}"

    /** Start and end the way [PhoneEvent] wants them: all-day events from midnight to midnight in UTC. */
    private fun EKEvent.time(): Pair<Instant, Instant>? {
        val starts = startDate ?: return null
        val ends = endDate ?: starts
        if (!allDay) return starts.toInstant() to ends.toInstant()
        val lastDay = maxOf(starts.toLocal().date, ends.toLocal().date)
        return starts.toLocal().date.atStartOfDayIn(TimeZone.UTC) to lastDay.plus(1, DateTimeUnit.DAY).atStartOfDayIn(TimeZone.UTC)
    }

    private fun hash(parts: List<String>): String {
        val text = parts.joinToString("\n").encodeToByteArray()
        val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
        text.usePinned { from -> digest.usePinned { to -> CC_SHA256(from.addressOf(0), text.size.toUInt(), to.addressOf(0)) } }
        return digest.take(16).joinToString("") { it.toString(16).padStart(2, '0') }
    }
}

private val DAY = 1.days
