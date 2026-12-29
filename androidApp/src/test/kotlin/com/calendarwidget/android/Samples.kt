package com.calendarwidget.android

import com.calendarwidget.android.ui.Account
import com.calendarwidget.android.ui.PeopleActions
import com.calendarwidget.android.ui.PeopleState
import com.calendarwidget.android.ui.SettingsActions
import com.calendarwidget.android.ui.UpcomingActions
import com.calendarwidget.android.ui.UpcomingState
import com.calendarwidget.shared.calendar.CalendarType
import com.calendarwidget.shared.calendar.PhoneCalendar
import com.calendarwidget.shared.data.LocalData
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryFilter
import com.calendarwidget.shared.model.EntryKind
import com.calendarwidget.shared.model.EntrySource
import com.calendarwidget.shared.sharing.BlockedPerson
import com.calendarwidget.shared.sharing.Connection
import com.calendarwidget.shared.sharing.ConnectionStatus
import com.calendarwidget.shared.sharing.ReportReason
import com.calendarwidget.shared.sharing.Share
import com.calendarwidget.shared.sharing.ShareDetail
import com.calendarwidget.shared.sharing.ShareKind
import com.calendarwidget.shared.sharing.ShareLevel
import com.calendarwidget.shared.sky.Forecast
import com.calendarwidget.shared.sky.HourWeather
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.sky.WeatherKind.CLEAR
import com.calendarwidget.shared.sky.WeatherKind.CLOUDY
import com.calendarwidget.shared.sky.WeatherKind.FOG
import com.calendarwidget.shared.sky.WeatherKind.PARTLY_CLOUDY
import com.calendarwidget.shared.sky.WeatherKind.RAIN
import com.calendarwidget.shared.sky.WeatherKind.SNOW
import com.calendarwidget.shared.sky.WeatherKind.THUNDER
import com.calendarwidget.shared.timeline.SkyTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant

/** Made-up data for screenshots. Also stands in for every action, doing nothing. */
object Samples : UpcomingActions, PeopleActions, SettingsActions {
    val today = LocalDate(2027, 1, 10)

    val calendars = listOf(
        PhoneCalendar("private", "Private", "alex@example.com", 0xFF3F7DE0.toInt(), CalendarType.OWN, true),
        PhoneCalendar("work", "Work", "alex@example.com", 0xFF2E9E5B.toInt(), CalendarType.OWN, true),
        PhoneCalendar("club", "Handball F14", "alex@example.com", 0xFFE0A03F.toInt(), CalendarType.EXTERNAL, false, visible = false),
    )

    val calendarsSwedish = calendars.zip(listOf("Privat", "Jobb", "Handboll F14")) { calendar, name -> calendar.copy(name = name) }

    private val entries = listOf(
        CalendarEntry("birthday:1", "Anna", LocalDate(2027, 1, 12), EntryKind.BIRTHDAY, age = 8, birthdayId = "1"),
        CalendarEntry(
            "2", "Dentist", LocalDate(2027, 1, 14), startTime = LocalTime(10, 0), endTime = LocalTime(10, 45),
            sourceName = "Private", location = "Storgatan 1", phoneEventId = 1,
        ),
        CalendarEntry(
            "3", "Match against Lugi", LocalDate(2027, 1, 16), source = EntrySource.EXTERNAL,
            startTime = LocalTime(13, 30), endTime = LocalTime(15, 0), sourceName = "Handball F14",
        ),
        CalendarEntry(
            "4", "", LocalDate(2027, 1, 18), source = EntrySource.SHARED, startTime = LocalTime(9, 0),
            endTime = LocalTime(11, 0), sourceName = "Sam Berg", busyOnly = true,
        ),
        CalendarEntry(
            "5", "Ski trip with the whole family and the neighbours", LocalDate(2027, 2, 20),
            source = EntrySource.SHARED, endDate = LocalDate(2027, 2, 27), sourceName = "Sam Berg",
        ),
        CalendarEntry("birthday:6", "Olle", LocalDate(2027, 3, 3), EntryKind.BIRTHDAY, birthdayId = "6"),
        CalendarEntry(
            "7", "Farmor", LocalDate(2027, 4, 21), EntryKind.BIRTHDAY, EntrySource.SHARED,
            sourceName = "Sam Berg", age = 80,
        ),
    )

    val zone = TimeZone.of("Europe/Stockholm")
    val now = today.atTime(9, 20).toInstant(zone)
    val place = Place("", 59.3, 18.1)

    /** Two weeks that show every kind of weather. */
    val forecast = Forecast(
        place = place,
        fetchedAt = now,
        firstHour = today.atStartOfDayIn(zone),
        hours = List(16 * 24) { hour ->
            val kinds = listOf(CLEAR, CLEAR, PARTLY_CLOUDY, CLOUDY, SNOW, SNOW, CLOUDY, PARTLY_CLOUDY, CLEAR, CLEAR, CLOUDY, RAIN, RAIN, PARTLY_CLOUDY, FOG, CLEAR, THUNDER)
            HourWeather(-1.5 - 3 * cos((hour - 3) * PI / 12) + 2.5 * sin(hour / 19.0), kinds[hour / 5 % kinds.size])
        },
    )

    val upcoming = UpcomingState(
        now, zone, entries, calendars = calendars, local = LocalData(place = place, forecast = forecast),
    )

    /** A long, bright day with several things on it. */
    val summerDay = LocalDate(2027, 6, 12)
    val summer = summerDay.atTime(10, 45).toInstant(zone).let { now ->
        UpcomingState(
            now, zone,
            listOf(
                CalendarEntry("s1", "Football cup", summerDay, startTime = LocalTime(13, 0), endTime = LocalTime(15, 30), source = EntrySource.EXTERNAL, sourceName = "F14"),
                CalendarEntry("s2", "Dinner at Sam's", summerDay, startTime = LocalTime(18, 0), endTime = LocalTime(21, 0), source = EntrySource.SHARED, sourceName = "Sam Berg"),
                CalendarEntry("s3", "Leo", summerDay.plus(1, DateTimeUnit.DAY), EntryKind.BIRTHDAY, age = 12, birthdayId = "3"),
                CalendarEntry("s4", "Flight to Nice", summerDay.plus(1, DateTimeUnit.DAY), startTime = LocalTime(9, 40), endTime = LocalTime(12, 45), sourceName = "Private"),
                CalendarEntry("s5", "Yoga", summerDay.plus(3, DateTimeUnit.DAY), startTime = LocalTime(17, 0), endTime = LocalTime(18, 0), sourceName = "Private"),
                CalendarEntry("s6", "Concert in the park", summerDay.plus(6, DateTimeUnit.DAY), startTime = LocalTime(19, 30), endTime = LocalTime(22, 0), sourceName = "Private"),
            ),
            calendars = calendars,
            local = LocalData(place = place, forecast = forecast.copy(
                firstHour = summerDay.atStartOfDayIn(zone),
                hours = forecast.hours.map { it?.copy(temperature = it.temperature + 19, kind = if (it.kind == SNOW) PARTLY_CLOUDY else it.kind) },
            )),
        )
    }

    private val swedish = mapOf(
        "Football cup" to "Fotbollscup", "Dinner at Sam's" to "Middag hos Sam", "Flight to Nice" to "Flyg till Nice",
        "Concert in the park" to "Konsert i parken",
    )
    val summerSwedish = summer.copy(entries = summer.entries.orEmpty().map { it.copy(title = swedish[it.title] ?: it.title) })

    /** A day with far more on it than fits side by side, some of it at the same time. */
    val busy = summer.copy(
        entries = listOf(
            CalendarEntry("b1", "Anna", summerDay, EntryKind.BIRTHDAY, age = 40, birthdayId = "4"),
            CalendarEntry("b2", "Grandma's nameday", summerDay),
        ) + listOf(
            "Lunch with Kim" to 12, "Football cup" to 13, "Pick up the cake" to 13, "Call the bank" to 14, "Dinner at Sam's" to 18, "Film night" to 21,
        ).mapIndexed { i, (title, hour) ->
            CalendarEntry("b1$i", title, summerDay, startTime = LocalTime(hour, 0), endTime = LocalTime(hour + 1, 0), sourceName = "Private")
        } + summer.entries.orEmpty().drop(2),
    )

    private val stockholm = CalendarEntry(
        "t1", "Stockholm", summerDay.plus(1, DateTimeUnit.DAY), startTime = LocalTime(9, 0),
        endDate = summerDay.plus(3, DateTimeUnit.DAY), endTime = LocalTime(16, 0), sourceName = "Private",
    )

    /** Three days away, and later a festival without times. */
    val trip = summer.copy(
        entries = (summer.entries.orEmpty().filter { it.id in listOf("s1", "s2", "s5") } + stockholm + CalendarEntry(
            "t2", "Festival", summerDay.plus(8, DateTimeUnit.DAY), endDate = summerDay.plus(10, DateTimeUnit.DAY), sourceName = "Private",
        )).sortedBy { it.date },
    )

    /** The same trip on its last day. */
    val lastTripDay = trip.copy(
        now = summerDay.plus(3, DateTimeUnit.DAY).atTime(10, 45).toInstant(zone),
        entries = trip.entries.orEmpty().filter { it.id in listOf("t1", "s5", "t2") },
    )

    val connections = listOf(
        Connection("c1", "u1", "Kim Lind", "kim@example.com", ConnectionStatus.PENDING),
        Connection("c2", "u2", "Sam Berg", "sam@example.com", ConnectionStatus.ACCEPTED),
        Connection("c3", "u3", "Robin Ek", "robin@example.com", ConnectionStatus.ACCEPTED),
    )

    val people = PeopleState(
        account = Account("me", "alex@example.com", "Alex"),
        shares = listOf(
            Share("s1", "u2", ShareKind.BIRTHDAYS, null, ShareDetail.FULL),
            Share("s2", "u2", ShareKind.EVENTS, "work", ShareDetail.BUSY),
        ),
        blocked = listOf(BlockedPerson("u4", "Charlie Ros", "charlie@example.com")),
    )

    override fun setFilter(filter: EntryFilter) = Unit
    override fun select(id: String?) = Unit
    override fun allowCalendar() = Unit
    override fun usePhoneLocation() = Unit
    override fun setTheme(theme: SkyTheme) = Unit
    override fun setPlace(place: Place) = Unit
    override suspend fun searchPlaces(name: String) = emptyList<Place>()
    override fun add() = Unit
    override fun editBirthday(id: String) = Unit
    override fun deleteBirthday(id: String) = Unit
    override fun openInCalendar(entry: CalendarEntry) = Unit
    override fun block(connection: Connection, reason: ReportReason?, note: String) = Unit
    override fun unblock(person: BlockedPerson) = Unit
    override fun signInWithGoogle() = Unit
    override fun signInWithApple() = Unit
    override fun refresh() = Unit
    override fun requestConnection(email: String) = Unit
    override fun accept(connection: Connection) = Unit
    override fun remove(connection: Connection) = Unit
    override fun open(connection: Connection) = Unit
    override fun setShareLevel(connection: Connection, kind: ShareKind, calendarKey: String?, level: ShareLevel) = Unit
    override fun addWidget() = Unit
    override fun setCalendarEnabled(key: String, enabled: Boolean) = Unit
    override fun openLink(url: String) = Unit
    override fun setDisplayName(name: String) = Unit
    override fun signOut() = Unit
    override fun deleteAccount() = Unit
}
