package com.calendarwidget.shared

import com.calendarwidget.shared.calendar.DeviceCalendars
import com.calendarwidget.shared.calendar.NewEvent
import com.calendarwidget.shared.calendar.buildUpcoming
import com.calendarwidget.shared.data.LocalStore
import com.calendarwidget.shared.model.Birthday
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.sharing.SharedData
import com.calendarwidget.shared.sharing.Share
import com.calendarwidget.shared.sharing.ShareDetail
import com.calendarwidget.shared.sharing.ShareKind
import com.calendarwidget.shared.sharing.ShareLevel
import com.calendarwidget.shared.sharing.SharingApi
import com.calendarwidget.shared.sharing.SharingSync
import com.calendarwidget.shared.sky.OpenMeteo
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.sky.WeatherApi
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import kotlinx.datetime.TimeZone
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** How far ahead the upcoming list reaches; a full year so every birthday is in it. */
private val HORIZON = 366.days

private val FORECAST_LIFETIME = 3.hours

/** Reads phone calendars fresh; shared dates come from the last sync, so this works offline. */
suspend fun upcoming(device: DeviceCalendars, store: LocalStore, now: Instant): List<CalendarEntry> {
    val local = store.get()
    val calendars = if (device.hasPermission()) device.calendars().filter(local::isEnabled) else emptyList()
    val events =
        if (calendars.isEmpty()) emptyList()
        else device.events(calendars.mapTo(mutableSetOf()) { it.key }, now - 1.days, now + HORIZON)
    return buildUpcoming(now, TimeZone.currentSystemDefault(), calendars, events, local.birthdays, local.shared)
}

/** Entry point to the shared logic for both apps and their widgets. */
class CalendarCore(
    val device: DeviceCalendars,
    val store: LocalStore,
    val supabase: SupabaseClient,
    val sharing: SharingApi,
    val weather: WeatherApi = OpenMeteo(),
    private val clock: Clock = Clock.System,
) {
    private val sync = SharingSync(sharing, device, store, clock)

    suspend fun upcoming(): List<CalendarEntry> = upcoming(device, store, clock.now())

    suspend fun addEvent(event: NewEvent) {
        device.addEvent(event)
        store.update { it.copy(lastCalendarKey = event.calendarKey) }
    }

    /** Id of the signed-in user, or null. Waits until a saved session has been loaded. */
    suspend fun userId(): String? {
        supabase.auth.awaitInitialization()
        return supabase.auth.currentUserOrNull()?.id
    }

    /** Does nothing when signed out. Throws when the backend can't be reached. */
    suspend fun syncSharing() {
        userId()?.let { sync.sync(it) }
    }

    @OptIn(ExperimentalUuidApi::class)
    suspend fun saveBirthday(id: String?, name: String, month: Int, day: Int, birthYear: Int?) {
        val birthday = Birthday(id ?: Uuid.random().toString(), name.trim(), month, day, birthYear)
        store.update { data ->
            data.copy(birthdays = data.birthdays.filter { it.id != birthday.id } + birthday)
        }
    }

    suspend fun deleteBirthday(id: String) {
        store.update { data -> data.copy(birthdays = data.birthdays.filter { it.id != id }) }
    }

    suspend fun setCalendarEnabled(key: String, enabled: Boolean) {
        store.update { it.copy(calendarChoices = it.calendarChoices + (key to enabled)) }
    }

    suspend fun setTheme(name: String) {
        store.update { it.copy(theme = name) }
    }

    suspend fun setPlace(place: Place?) {
        store.update { data -> data.copy(place = place, forecast = data.forecast?.takeIf { it.place == place }) }
    }

    /** Fetches a new forecast when the saved one is getting old. Throws when the service can't be reached. */
    suspend fun refreshWeather() {
        val data = store.get()
        val place = data.place ?: return
        val saved = data.forecast
        if (saved != null && saved.place == place && clock.now() - saved.fetchedAt < FORECAST_LIFETIME) return
        val forecast = weather.forecast(place)
        // The place may have changed while the request was running.
        store.update { if (it.place == place) it.copy(forecast = forecast) else it }
    }

    suspend fun requestConnection(email: String) {
        val address = email.trim()
        sharing.requestConnection(address)
        store.update { data ->
            data.copy(sentRequests = data.sentRequests.filter { !it.equals(address, ignoreCase = true) } + address)
        }
    }

    suspend fun setShareLevel(viewerId: String, kind: ShareKind, calendarKey: String?, level: ShareLevel) {
        val userId = userId() ?: return
        val existing = sharing.ownShares(userId).firstOrNull {
            it.viewerId == viewerId && it.kind == kind && it.calendarKey == calendarKey
        }
        val detail = when (level) {
            ShareLevel.NONE -> null
            ShareLevel.BUSY_FREE -> ShareDetail.BUSY
            ShareLevel.FULL -> ShareDetail.FULL
        }
        when {
            detail == null -> existing?.let { sharing.removeShare(it.id) }
            existing == null -> sharing.addShare(userId, viewerId, kind, calendarKey, detail)
            existing.detail != detail -> sharing.updateShare(existing.id, detail)
        }
    }

    suspend fun signOut() {
        supabase.auth.signOut(SignOutScope.LOCAL)
        forgetAccountData()
    }

    /** Deletes the user's data from the backend. Birthdays on this phone stay. */
    suspend fun deleteAccount() {
        sharing.deleteAccount()
        supabase.auth.clearSession()
        forgetAccountData()
    }

    private suspend fun forgetAccountData() {
        store.update { it.copy(shared = SharedData(), sentRequests = emptyList(), mergedUserId = null) }
    }
}

fun List<Share>.levelFor(viewerId: String, kind: ShareKind, calendarKey: String?): ShareLevel =
    when (firstOrNull { it.viewerId == viewerId && it.kind == kind && it.calendarKey == calendarKey }?.detail) {
        null -> ShareLevel.NONE
        ShareDetail.BUSY -> ShareLevel.BUSY_FREE
        ShareDetail.FULL -> ShareLevel.FULL
    }
