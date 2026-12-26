package com.calendarwidget.shared.data

import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.model.Birthday
import com.calendarwidget.shared.sharing.SharedData
import com.calendarwidget.shared.sky.Forecast
import com.calendarwidget.shared.sky.Place
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything the app keeps on the phone. */
@Serializable
data class LocalData(
    val birthdays: List<Birthday> = emptyList(),
    /** Calendars the user switched on or off in this app, by key. */
    val calendarChoices: Map<String, Boolean> = emptyMap(),
    val shared: SharedData = SharedData(),
    /** Emails the user sent requests to; the backend never says whether they have an account. */
    val sentRequests: List<String> = emptyList(),
    /** The account whose uploaded birthdays were already merged into [birthdays]. */
    val mergedUserId: String? = null,
    /** Where the timeline's sun and weather are for. Null until the user picks a place. */
    val place: Place? = null,
    val forecast: Forecast? = null,
    /** Name of the colour theme; unknown names fall back to the default one. */
    val theme: String? = null,
    /** Where the last event was added; the next one goes there too. */
    val lastCalendarKey: String? = null,
) {
    /** The calendars a new event can go to, the likeliest first. */
    fun calendarsForNewEvents(calendars: List<PhoneCalendar>): List<PhoneCalendar> =
        calendars.filter { it.writable && isEnabled(it) }.sortedByDescending { it.key == lastCalendarKey }


    /** Until the user chooses, a calendar follows the phone's own calendar app. */
    fun isEnabled(calendar: PhoneCalendar): Boolean = calendarChoices[calendar.key] ?: calendar.visible
}

/** A single text file in private app storage. */
interface TextFile {
    suspend fun read(): String?
    suspend fun write(text: String)
}

class LocalStore(private val file: TextFile) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val state = MutableStateFlow<LocalData?>(null)

    val data: Flow<LocalData> = state.filterNotNull()

    suspend fun get(): LocalData = mutex.withLock { load() }

    suspend fun update(change: (LocalData) -> LocalData): LocalData = mutex.withLock {
        val current = load()
        val updated = change(current)
        if (updated != current) {
            file.write(json.encodeToString(LocalData.serializer(), updated))
            state.value = updated
        }
        updated
    }

    private suspend fun load(): LocalData = state.value ?: run {
        val loaded = file.read()?.let { json.decodeFromString(LocalData.serializer(), it) } ?: LocalData()
        state.value = loaded
        loaded
    }
}
