package com.calendarwidget.android.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.calendarwidget.android.calendarCore
import com.calendarwidget.android.sync.RefreshWorker
import com.calendarwidget.android.widget.UpcomingWidget
import com.calendarwidget.shared.calendar.NewEvent
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.data.LocalData
import com.calendarwidget.shared.model.Birthday
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Switching between apps shouldn't cause a full sync every time. */
private val MIN_SYNC_INTERVAL = 5.minutes

data class UpcomingState(
    val today: LocalDate,
    /** Null until the first load is done. */
    val entries: List<CalendarEntry>? = null,
    val calendarAccess: Boolean = true,
    val filter: EntryFilter = EntryFilter.ALL,
    val selectedId: String? = null,
    val calendars: List<PhoneCalendar> = emptyList(),
    val local: LocalData = LocalData(),
) {
    val shown: List<CalendarEntry> get() = entries.orEmpty().filter(filter::matches)
    val selected: CalendarEntry? get() = entries?.firstOrNull { it.id == selectedId }
    val writableCalendars: List<PhoneCalendar> get() = calendars.filter { it.writable && local.isEnabled(it) }
    fun birthday(id: String?): Birthday? = local.birthdays.firstOrNull { it.id == id }
}

/** The upcoming list, and everything the user changes on this phone. */
class UpcomingViewModel(app: Application) : AndroidViewModel(app) {
    private val core = app.calendarCore
    private val _state = MutableStateFlow(UpcomingState(today()))
    val state: StateFlow<UpcomingState> = _state.asStateFlow()

    private var lastSync: TimeMark? = null

    init {
        viewModelScope.launch {
            core.store.get()
            core.store.data.collectLatest { reload() }
        }
    }

    /** Called when the app comes to the front; calendars may have changed meanwhile. */
    fun refresh() {
        viewModelScope.launch {
            reload()
            if (lastSync?.let { it.elapsedNow() < MIN_SYNC_INTERVAL } != true) sync()
        }
    }

    fun setFilter(filter: EntryFilter) = _state.update { it.copy(filter = filter) }

    fun select(id: String?) = _state.update { it.copy(selectedId = id) }

    fun saveBirthday(id: String?, name: String, month: Int, day: Int, year: Int?) = change {
        core.saveBirthday(id, name, month, day, year)
    }

    fun deleteBirthday(id: String) = change { core.deleteBirthday(id) }

    fun setCalendarEnabled(key: String, enabled: Boolean) = change { core.setCalendarEnabled(key, enabled) }

    fun addEvent(event: NewEvent, onResult: (saved: Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = try {
                core.device.addEvent(event)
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
                today = today(),
                entries = entries,
                calendarAccess = access,
                calendars = calendars,
                local = local,
            )
        }
        UpcomingWidget.refreshAll(getApplication())
    }

    private fun today() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
}
