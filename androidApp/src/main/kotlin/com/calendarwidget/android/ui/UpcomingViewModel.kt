package com.calendarwidget.android.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.calendarwidget.android.calendarCore
import com.calendarwidget.android.data.PhoneLocation
import com.calendarwidget.android.sync.RefreshWorker
import com.calendarwidget.android.widget.UpcomingWidget
import com.calendarwidget.shared.calendar.NewEvent
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.calendar.QuickAdd
import com.calendarwidget.shared.calendar.nextChange
import com.calendarwidget.shared.data.LocalData
import com.calendarwidget.shared.model.Birthday
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.timeline.SkyTheme
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Switching between apps shouldn't cause a full sync every time. */
private val MIN_SYNC_INTERVAL = 5.minutes

data class UpcomingState(
    val now: Instant,
    val zone: TimeZone = TimeZone.currentSystemDefault(),
    /** Null until the first load is done. */
    val entries: List<CalendarEntry>? = null,
    val calendarAccess: Boolean = true,
    val filter: EntryFilter = EntryFilter.ALL,
    val selectedId: String? = null,
    /** Set when the full form should open with this. */
    val form: QuickAdd? = null,
    val calendars: List<PhoneCalendar> = emptyList(),
    val local: LocalData = LocalData(),
    val locating: Boolean = false,
    val locationFailed: Boolean = false,
) {
    val today: LocalDate get() = now.toLocalDateTime(zone).date
    val loaded: Boolean get() = entries != null
    val theme: SkyTheme get() = SkyTheme.named(local.theme)
    val shown: List<CalendarEntry> get() = entries.orEmpty().filter(filter::matches)
    val selected: CalendarEntry? get() = entries?.firstOrNull { it.id == selectedId }
    val writableCalendars: List<PhoneCalendar> get() = local.calendarsForNewEvents(calendars)
    fun birthday(id: String?): Birthday? = local.birthdays.firstOrNull { it.id == id }
}

/** The upcoming list, and everything the user changes on this phone. */
class UpcomingViewModel(app: Application) : AndroidViewModel(app) {
    private val core = app.calendarCore
    private val location = PhoneLocation(app)
    private val _state = MutableStateFlow(UpcomingState(Clock.System.now()))
    val state: StateFlow<UpcomingState> = _state.asStateFlow()

    private var lastSync: TimeMark? = null

    init {
        viewModelScope.launch {
            core.store.get()
            core.store.data.collectLatest { reload() }
        }
        // Countdowns and the timeline's "now" move on while the app is open.
        viewModelScope.launch {
            _state.subscriptionCount.collectLatest { watching ->
                while (watching > 0) {
                    delay(1.minutes - (Clock.System.now().toEpochMilliseconds() % 60_000).milliseconds)
                    val now = Clock.System.now()
                    if (now >= nextChange(_state.value.entries.orEmpty(), _state.value.now, _state.value.zone)) reload()
                    else _state.update { it.copy(now = now) }
                }
            }
        }
    }

    /** Called when the app comes to the front; calendars may have changed meanwhile. */
    fun refresh() {
        viewModelScope.launch {
            reload()
            launch { updateSky() }
            if (lastSync?.let { it.elapsedNow() < MIN_SYNC_INTERVAL } != true) sync()
        }
    }

    fun setFilter(filter: EntryFilter) = _state.update { it.copy(filter = filter) }

    fun select(id: String?) = _state.update { it.copy(selectedId = id) }

    /** What the full form starts with. */
    var draft: QuickAdd? = null
        private set

    fun openForm(text: String) {
        draft = parseQuickAdd(text, getApplication())
        _state.update { it.copy(form = draft) }
    }

    fun formOpened() = _state.update { it.copy(form = null) }

    fun setTheme(theme: SkyTheme) {
        viewModelScope.launch { core.setTheme(theme.name) }
    }

    /** Null means the phone's own location, which must be allowed by now. */
    fun setPlace(place: Place?) {
        viewModelScope.launch {
            _state.update { it.copy(locating = place == null, locationFailed = false) }
            val found = place ?: location.current()
            if (found != null) core.setPlace(found)
            _state.update { it.copy(locating = false, locationFailed = found == null) }
            updateWeather()
        }
    }

    suspend fun searchPlaces(name: String): List<Place> =
        core.weather.search(name, getApplication<Application>().resources.configuration.locales[0].language)

    /** Follows the phone when its own location is used. The widget then shows this place until the next time. */
    private suspend fun updateSky() {
        if (core.store.get().place?.isPhoneLocation == true) location.current()?.let { core.setPlace(it) }
        updateWeather()
    }

    /** The timeline works without weather, so being offline is no reason for an error. */
    private suspend fun updateWeather() {
        try {
            core.refreshWeather()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("UpcomingViewModel", "Weather update failed", e)
        }
    }

    fun saveBirthday(id: String?, name: String, month: Int, day: Int, year: Int?) = change {
        core.saveBirthday(id, name, month, day, year)
    }

    fun deleteBirthday(id: String) = change { core.deleteBirthday(id) }

    fun setCalendarEnabled(key: String, enabled: Boolean) = change { core.setCalendarEnabled(key, enabled) }

    fun addEvent(event: NewEvent, onResult: (saved: Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = try {
                core.addEvent(event)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("UpcomingViewModel", "Adding an event failed", e)
                false
            }
            onResult(saved)
            if (saved) {
                reload()
                sync()
            }
        }
    }

    private fun change(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            sync()
        }
    }

    /** Sharing is a background matter here; the People screen reports connection problems. */
    private suspend fun sync() {
        try {
            core.syncSharing()
            lastSync = TimeSource.Monotonic.markNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("UpcomingViewModel", "Sharing sync failed", e)
            RefreshWorker.redrawSoon(getApplication())
        }
    }

    private suspend fun reload() {
        val access = core.device.hasPermission()
        val calendars = if (access) core.device.calendars() else emptyList()
        val entries = core.upcoming()
        val local = core.store.get()
        _state.update {
            it.copy(
                now = Clock.System.now(),
                zone = TimeZone.currentSystemDefault(),
                entries = entries,
                calendarAccess = access,
                calendars = calendars,
                local = local,
            )
        }
        UpcomingWidget.refreshInBackground(getApplication())
    }
}
