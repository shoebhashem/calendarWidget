package com.calendarwidget.shared.ios

import com.calendarwidget.shared.CalendarCore
import com.calendarwidget.shared.backend.BackendConfig
import com.calendarwidget.shared.backend.createBackendClient
import com.calendarwidget.shared.calendar.NewEvent
import com.calendarwidget.shared.data.LocalStore
import com.calendarwidget.shared.levelFor
import com.calendarwidget.shared.model.isLeapYear
import com.calendarwidget.shared.model.maxDayOfMonth
import com.calendarwidget.shared.sharing.BlockedPerson
import com.calendarwidget.shared.sharing.ReportReason
import com.calendarwidget.shared.sharing.Share
import com.calendarwidget.shared.sharing.ShareKind
import com.calendarwidget.shared.sharing.ShareLevel
import com.calendarwidget.shared.sharing.SupabaseSharingApi
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.upcoming
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Apple
import io.github.jan.supabase.auth.providers.Google
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import platform.EventKit.EKEvent
import platform.EventKit.EKEventStore
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSURLComponents
import platform.Foundation.NSURLQueryItem
import kotlin.math.round
import kotlin.time.Clock
import kotlin.time.Instant

/** What the iPhone app and its widget use of the shared code, with types that are plain in Swift. */
object Daysight {
    /** The folder and settings that the app shares with its widget. */
    const val APP_GROUP = "group.com.calendarwidget.daysight"

    private val device = IosDeviceCalendars()

    /** Only made in the app: the widget has little memory and needs no backend. */
    internal val core: CalendarCore by lazy {
        val supabase = createBackendClient()
        CalendarCore(device, newStore(), supabase, SupabaseSharingApi(supabase))
    }

    /** Reads the file again, which the widget needs, since the app may have changed it. */
    internal fun newStore(): LocalStore {
        val folder = NSFileManager.defaultManager.containerURLForSecurityApplicationGroupIdentifier(APP_GROUP)
        val path = checkNotNull(folder?.path) { "The app was signed without its app group $APP_GROUP" }
        return LocalStore(GroupTextFile("$path/calendar.json"))
    }

    internal suspend fun entries(store: LocalStore, now: Instant) = upcoming(device, store, now)

    /** Used to ask for access and to show events. */
    val eventStore: EKEventStore get() = device.store

    val calendarAccess: Boolean get() = device.hasPermission()

    fun phoneEvent(entryId: String): EKEvent? = device.event(entryId)

    @Throws(Exception::class)
    suspend fun state(): AppState = withContext(Dispatchers.Default) {
        val now = Clock.System.now()
        val access = device.hasPermission()
        val calendars = if (access) device.calendars() else emptyList()
        val entries = entries(core.store, now)
        AppState(core.store.get(), entries, calendars, access, now, TimeZone.currentSystemDefault())
    }

    @Throws(Exception::class)
    suspend fun setTheme(name: String) = core.setTheme(name)

    @Throws(Exception::class)
    suspend fun setCalendarEnabled(key: String, enabled: Boolean) = core.setCalendarEnabled(key, enabled)

    // Places and weather

    /** Rounded to about ten kilometres, so moving around town doesn't fetch the weather again. */
    @Throws(Exception::class)
    suspend fun setPhoneLocation(latitude: Double, longitude: Double) =
        core.setPlace(Place("", round(latitude * 10) / 10, round(longitude * 10) / 10))

    @Throws(Exception::class)
    suspend fun setPlace(place: Place) = core.setPlace(place)

    @Throws(Exception::class)
    suspend fun searchPlaces(name: String): List<Place> = core.weather.search(name, language())

    @Throws(Exception::class)
    suspend fun refreshWeather() = core.refreshWeather()

    // Dates

    @Throws(Exception::class)
    suspend fun saveBirthday(id: String?, name: String, month: Int, day: Int, birthYear: String) =
        core.saveBirthday(id, name, month, day, birthYear.toIntOrNull())

    @Throws(Exception::class)
    suspend fun deleteBirthday(id: String) = core.deleteBirthday(id)

    /** Whether the month has this day. Without a year, February has 29. */
    fun isValidDay(day: String, month: Int, birthYear: String): Boolean {
        val number = day.toIntOrNull() ?: return false
        val year = birthYear.toIntOrNull()
        return number in 1..maxDayOfMonth(month) && !(month == 2 && number == 29 && year != null && !isLeapYear(year))
    }

    @Throws(Exception::class)
    suspend fun addEvent(calendarKey: String, title: String, location: String, start: NSDate, end: NSDate, allDay: Boolean) {
        val name = title.trim()
        val place = location.trim().ifEmpty { null }
        core.addEvent(
            if (allDay) allDayEvent(calendarKey, name, place, start.toLocal().date, end.toLocal().date)
            else NewEvent(calendarKey, name, place, start.toInstant(), end.toInstant(), allDay = false),
        )
    }

    // Account and sharing

    /** The page to sign in on. It returns to `calendarwidget://auth`, which [finishSignIn] takes. */
    fun signInUrl(apple: Boolean): NSURL {
        val url = core.supabase.auth.getOAuthUrl(
            if (apple) Apple else Google, redirectUrl = "${BackendConfig.REDIRECT_SCHEME}://${BackendConfig.REDIRECT_HOST}",
        )
        return checkNotNull(NSURL.URLWithString(url))
    }

    @Throws(Exception::class)
    suspend fun finishSignIn(callback: NSURL) {
        val values = NSURLComponents(callback, false).queryItems.orEmpty().filterIsInstance<NSURLQueryItem>().associate { it.name to it.value }
        val code = values["code"] ?: error("Sign-in failed: ${values["error_description"] ?: values["error"]}")
        core.supabase.auth.exchangeCodeForSession(code)
    }

    /** Null when signed out. Only what the phone knows, so it's there at once. */
    @Throws(Exception::class)
    suspend fun account(): Account? = core.userId()?.let { Account(it, core.supabase.auth.currentUserOrNull()?.email.orEmpty()) }

    /** Syncs, and then gets the name and shares too. */
    @Throws(Exception::class)
    suspend fun loadAccount(): Account? {
        val id = core.userId() ?: return null
        core.syncSharing()
        return Account(
            id, core.supabase.auth.currentUserOrNull()?.email.orEmpty(), core.sharing.displayName(id), core.sharing.ownShares(id),
        )
    }

    /** Does nothing when signed out. */
    @Throws(Exception::class)
    suspend fun syncSharing() = core.syncSharing()

    @Throws(Exception::class)
    suspend fun setDisplayName(name: String) {
        core.userId()?.let { core.sharing.setDisplayName(it, name.trim()) }
    }

    @Throws(Exception::class)
    suspend fun requestConnection(email: String) = core.requestConnection(email)

    @Throws(Exception::class)
    suspend fun acceptConnection(id: String) = core.sharing.acceptConnection(id)

    /** Also declines a request. */
    @Throws(Exception::class)
    suspend fun removeConnection(id: String) = core.sharing.removeConnection(id)

    /** Also reports the person when there is a [reason]. */
    @Throws(Exception::class)
    suspend fun block(userId: String, reason: ReportReason?, note: String) = core.sharing.block(userId, reason, note.trim())

    @Throws(Exception::class)
    suspend fun unblock(userId: String) = core.sharing.unblock(userId)

    @Throws(Exception::class)
    suspend fun blocked(): List<BlockedPerson> = core.sharing.blocked()

    /** Without a [calendarKey] it's about the birthdays. */
    @Throws(Exception::class)
    suspend fun setShareLevel(viewerId: String, calendarKey: String?, level: ShareLevel) =
        core.setShareLevel(viewerId, kind(calendarKey), calendarKey, level)

    @Throws(Exception::class)
    suspend fun signOut() = core.signOut()

    @Throws(Exception::class)
    suspend fun deleteAccount() = core.deleteAccount()

    /** What iOS lets the app do now and then while it isn't open. Being offline is normal there. */
    @Throws(CancellationException::class)
    suspend fun refreshInBackground() {
        quietly { core.syncSharing() }
        quietly { core.refreshWeather() }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("Refreshing failed, will retry the next time: ${e.message}")
        }
    }

    private fun language() = NSBundle.mainBundle.preferredLocalizations.firstOrNull() as? String ?: "en"
}

class Account internal constructor(
    val id: String, val email: String, val displayName: String = "", private val shares: List<Share> = emptyList(),
) {
    fun sharesWith(userId: String): Boolean = shares.any { it.viewerId == userId }

    /** Without a [calendarKey] it's about the birthdays. */
    fun level(viewerId: String, calendarKey: String?): ShareLevel = shares.levelFor(viewerId, kind(calendarKey), calendarKey)
}

private fun kind(calendarKey: String?) = if (calendarKey == null) ShareKind.BIRTHDAYS else ShareKind.EVENTS
