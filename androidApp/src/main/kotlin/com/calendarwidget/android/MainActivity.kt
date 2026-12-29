package com.calendarwidget.android

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.calendarwidget.android.data.AndroidDeviceCalendars
import com.calendarwidget.android.data.PhoneLocation
import com.calendarwidget.android.timeline.TimelineState
import com.calendarwidget.android.ui.AppTheme
import com.calendarwidget.android.ui.BirthdayScreen
import com.calendarwidget.android.ui.ConnectionScreen
import com.calendarwidget.android.ui.EventScreen
import com.calendarwidget.android.ui.PeopleActions
import com.calendarwidget.android.ui.PeopleScreen
import com.calendarwidget.android.ui.PeopleViewModel
import com.calendarwidget.android.ui.SettingsActions
import com.calendarwidget.android.ui.SettingsScreen
import com.calendarwidget.android.ui.UpcomingActions
import com.calendarwidget.android.ui.UpcomingScreen
import com.calendarwidget.android.ui.UpcomingViewModel
import com.calendarwidget.android.widget.UpcomingWidget
import com.calendarwidget.android.widget.UpcomingWidgetReceiver
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.sharing.BlockedPerson
import com.calendarwidget.shared.sharing.Connection
import com.calendarwidget.shared.sharing.ReportReason
import com.calendarwidget.shared.sharing.ShareKind
import com.calendarwidget.shared.sharing.ShareLevel
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.timeline.SkyTheme
import io.github.jan.supabase.auth.handleDeeplinks
import kotlinx.datetime.toJavaLocalDate

class MainActivity : ComponentActivity() {
    private val upcoming: UpcomingViewModel by viewModels()
    private val people: PeopleViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val state by upcoming.state.collectAsStateWithLifecycle()
            AppTheme(state.theme) { App(upcoming, people) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        // Often back to the home screen, where the widget should show what is next.
        if (!isChangingConfigurations) UpcomingWidget.returnInBackground(applicationContext)
    }

    override fun onResume() {
        super.onResume()
        upcoming.refresh()
    }

    private fun handleIntent(intent: Intent) {
        calendarCore.supabase.handleDeeplinks(intent)
        intent.getStringExtra(EXTRA_ENTRY)?.let(upcoming::select)
        intent.getStringExtra(EXTRA_FORM)?.let(upcoming::openForm)
    }

    companion object {
        private const val EXTRA_ENTRY = "entry"
        private const val EXTRA_FORM = "form"

        /** The action makes each entry's intent distinct, or Android would reuse the first one. */
        fun openEntryIntent(context: Context, entryId: String): Intent =
            Intent(context, MainActivity::class.java).setAction("open:$entryId").putExtra(EXTRA_ENTRY, entryId)

        /** Opens the full form, filled in with what was already written. */
        fun formIntent(context: Context, text: String): Intent =
            Intent(context, MainActivity::class.java).setAction("form").putExtra(EXTRA_FORM, text)
    }
}

private enum class Tab(val route: String, val label: Int, val icon: Int) {
    UPCOMING("upcoming", R.string.nav_upcoming, R.drawable.ic_upcoming),
    PEOPLE("people", R.string.nav_people, R.drawable.ic_people),
    SETTINGS("settings", R.string.nav_settings, R.drawable.ic_settings),
}

@Composable
private fun Activity.App(upcoming: UpcomingViewModel, people: PeopleViewModel) {
    val nav = rememberNavController()
    val timeline = remember { TimelineState() }
    val upcomingState by upcoming.state.collectAsStateWithLifecycle()
    val peopleState by people.state.collectAsStateWithLifecycle()

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val denied = result.values.any { !it }
        val canAskAgain = AndroidDeviceCalendars.PERMISSIONS.any {
            ActivityCompat.shouldShowRequestPermissionRationale(this, it)
        }
        // Android stops showing the prompt after two refusals; only its settings page helps then.
        if (denied && !canAskAgain) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        upcoming.refresh()
    }
    val askForCalendar = { permission.launch(AndroidDeviceCalendars.PERMISSIONS) }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Without it, a town can be picked in Settings.
        if (granted) upcoming.setPlace(null) else nav.navigate(Tab.SETTINGS.route) { launchSingleTop = true }
    }
    val useLocation = { locationPermission.launch(PhoneLocation.PERMISSION) }
    val openLinkOutside = { url: String -> openOutside(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    val upcomingActions = object : UpcomingActions {
        override fun setFilter(filter: EntryFilter) = upcoming.setFilter(filter)
        override fun select(id: String?) = upcoming.select(id)
        override fun allowCalendar() = askForCalendar()
        override fun usePhoneLocation() = useLocation()
        override fun add() = startActivity(QuickAddActivity.intent(this@App))
        override fun editBirthday(id: String) {
            upcoming.select(null)
            nav.navigate("birthday?id=$id")
        }

        override fun deleteBirthday(id: String) = upcoming.deleteBirthday(id)
        override fun openInCalendar(entry: CalendarEntry) {
            val id = entry.phoneEventId ?: return
            openOutside(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id)))
        }
    }
    val peopleActions = object : PeopleActions {
        override fun signInWithGoogle() = people.signInWithGoogle()
        override fun signInWithApple() = people.signInWithApple()
        override fun openLink(url: String) = openLinkOutside(url)
        override fun refresh() = people.refresh()
        override fun requestConnection(email: String) = people.requestConnection(email)
        override fun accept(connection: Connection) = people.acceptConnection(connection.id)
        override fun remove(connection: Connection) = people.removeConnection(connection.id)
        override fun block(connection: Connection, reason: ReportReason?, note: String) =
            people.block(connection.userId, reason, note)
        override fun unblock(person: BlockedPerson) = people.unblock(person.userId)
        override fun open(connection: Connection) = nav.navigate("connection/${connection.id}")
        override fun setShareLevel(connection: Connection, kind: ShareKind, calendarKey: String?, level: ShareLevel) =
            people.setShareLevel(connection.userId, kind, calendarKey, level)
    }
    val settingsActions = object : SettingsActions {
        override fun addWidget() {
            AppWidgetManager.getInstance(this@App).requestPinAppWidget(
                ComponentName(this@App, UpcomingWidgetReceiver::class.java), null, null,
            )
        }

        override fun setCalendarEnabled(key: String, enabled: Boolean) = upcoming.setCalendarEnabled(key, enabled)
        override fun allowCalendar() = askForCalendar()
        override fun setTheme(theme: SkyTheme) = upcoming.setTheme(theme)
        override fun usePhoneLocation() = useLocation()
        override fun setPlace(place: Place) = upcoming.setPlace(place)
        override suspend fun searchPlaces(name: String) = upcoming.searchPlaces(name)
        override fun openLink(url: String) = openLinkOutside(url)
        override fun setDisplayName(name: String) = people.setDisplayName(name)
        override fun signOut() = people.signOut()
        override fun deleteAccount() = people.deleteAccount()
    }

    // An entry opened from the widget shows on the Upcoming tab, whichever screen was open.
    LaunchedEffect(upcomingState.selectedId) {
        if (upcomingState.selectedId != null) nav.popBackStack(Tab.UPCOMING.route, inclusive = false)
    }

    LaunchedEffect(upcomingState.form, upcomingState.loaded) {
        val form = upcomingState.form.takeIf { upcomingState.loaded } ?: return@LaunchedEffect
        if (!form.birthday && !upcomingState.calendarAccess) askForCalendar()
        nav.navigate(if (form.birthday) "birthday" else "event") { launchSingleTop = true }
        upcoming.formOpened()
    }

    NavHost(nav, startDestination = Tab.UPCOMING.route) {
        composable(Tab.UPCOMING.route) {
            UpcomingScreen(upcomingState, upcomingActions, timeline) { BottomBar(nav, Tab.UPCOMING) }
        }
        composable(Tab.PEOPLE.route) {
            PeopleScreen(
                state = peopleState,
                connections = upcomingState.local.shared.connections,
                sentRequests = upcomingState.local.sentRequests,
                actions = peopleActions,
            ) { BottomBar(nav, Tab.PEOPLE) }
        }
        composable(Tab.SETTINGS.route) {
            SettingsScreen(
                upcoming = upcomingState,
                people = peopleState,
                canAddWidget = AppWidgetManager.getInstance(this@App).isRequestPinAppWidgetSupported,
                actions = settingsActions,
            ) { BottomBar(nav, Tab.SETTINGS) }
        }
        composable("connection/{id}") { entry ->
            val id = entry.arguments?.getString("id")
            upcomingState.local.shared.connections.firstOrNull { it.id == id }?.let { connection ->
                ConnectionScreen(
                    connection = connection,
                    state = peopleState,
                    calendars = upcomingState.calendars.filter(upcomingState.local::isEnabled),
                    actions = peopleActions,
                    onBack = { nav.popBackStack() },
                )
            }
        }
        composable("event") {
            EventScreen(
                calendars = upcomingState.writableCalendars,
                today = upcomingState.today.toJavaLocalDate(),
                onSave = upcoming::addEvent,
                draft = upcoming.draft,
                onBack = { nav.popBackStack() },
            )
        }
        composable("birthday?id={id}") { entry ->
            val birthday = upcomingState.birthday(entry.arguments?.getString("id"))
            BirthdayScreen(
                birthday = birthday,
                draft = upcoming.draft.takeIf { birthday == null },
                thisYear = upcomingState.today.year,
                onSave = { name, month, day, year -> upcoming.saveBirthday(birthday?.id, name, month, day, year) },
                onBack = { nav.popBackStack() },
            )
        }
    }
}

@Composable
private fun BottomBar(nav: NavController, current: Tab) {
    NavigationBar {
        Tab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == current,
                onClick = {
                    nav.navigate(tab.route) {
                        popUpTo(Tab.UPCOMING.route) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}

/** Does nothing when no app on the phone can open it. */
private fun Activity.openOutside(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
}
