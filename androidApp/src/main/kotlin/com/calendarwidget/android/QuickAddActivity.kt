package com.calendarwidget.android

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.calendarwidget.android.data.AndroidDeviceCalendars
import com.calendarwidget.android.sync.RefreshWorker
import com.calendarwidget.android.ui.AppTheme
import com.calendarwidget.android.ui.NewEntry
import com.calendarwidget.android.ui.QuickAddSheet
import com.calendarwidget.android.ui.QuickAddState
import com.calendarwidget.android.ui.newEvent
import com.calendarwidget.android.widget.UpcomingWidget
import com.calendarwidget.shared.timeline.SkyTheme
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One line to add a date with, opened by the plus in the widget and in the app. */
class QuickAddActivity : ComponentActivity() {
    private val model: QuickAddViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { model.load() }
            AppTheme(state.theme) {
                QuickAddSheet(
                    state = state,
                    now = LocalDateTime.now(),
                    onSave = { entry ->
                        model.save(entry) {
                            Toast.makeText(this, getString(R.string.quick_add_saved, entry.title), Toast.LENGTH_SHORT).show()
                            finish()
                        }
                    },
                    onAllowCalendar = { permission.launch(AndroidDeviceCalendars.PERMISSIONS) },
                    onMore = { text ->
                        startActivity(MainActivity.formIntent(this, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    },
                    onClose = ::finish,
                )
            }
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, QuickAddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

class QuickAddViewModel(app: Application) : AndroidViewModel(app) {
    private val core = app.calendarCore
    private val _state = MutableStateFlow(QuickAddState())
    val state: StateFlow<QuickAddState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            val local = core.store.get()
            val access = core.device.hasPermission()
            val calendars = if (access) local.calendarsForNewEvents(core.device.calendars()) else emptyList()
            _state.update { it.copy(theme = SkyTheme.named(local.theme), calendarAccess = access, calendars = calendars) }
        }
    }

    fun save(entry: NewEntry, onSaved: () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, failed = false) }
            val saved = try {
                store(entry)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("QuickAdd", "Adding failed", e)
                false
            }
            // Stays "saving" once it is saved, so a second tap can't add it twice.
            _state.update { it.copy(saving = saved, failed = !saved) }
            if (saved) {
                onSaved()
                UpcomingWidget.refreshInBackground(getApplication())
                // Shares the new date with connections, also when the app isn't open.
                RefreshWorker.redrawSoon(getApplication())
            }
        }
    }

    private suspend fun store(entry: NewEntry) = when (entry) {
        is NewEntry.Birthday -> core.saveBirthday(null, entry.title, entry.date.monthValue, entry.date.dayOfMonth, entry.birthYear)
        is NewEntry.Event -> core.addEvent(newEvent(entry.calendar, entry.title, "", entry.start, entry.end, entry.allDay))
    }
}
