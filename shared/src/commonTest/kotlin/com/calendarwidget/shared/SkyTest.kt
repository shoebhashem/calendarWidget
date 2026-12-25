package com.calendarwidget.shared

import com.calendarwidget.shared.calendar.Countdown
import com.calendarwidget.shared.calendar.countdown
import com.calendarwidget.shared.calendar.nextUp
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryCategory
import com.calendarwidget.shared.model.category
import com.calendarwidget.shared.sky.Place
import com.calendarwidget.shared.sky.WeatherKind
import com.calendarwidget.shared.sky.parseForecast
import com.calendarwidget.shared.sky.parsePlaces
import com.calendarwidget.shared.sky.sunAltitude
import com.calendarwidget.shared.sky.sunTimes
import com.calendarwidget.shared.sky.weatherKind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class SkyTest {
    private val stockholm = TimeZone.of("Europe/Stockholm")

    @Test
    fun sunIsOverheadAtTheEquatorAtEquinoxNoon() {
        // The March equinox of 2026; the sun is due south at 12:07 UTC on the Greenwich meridian.
        val altitude = sunAltitude(Instant.parse("2026-03-20T12:07:00Z"), 0.0, 0.0)
        assertTrue(altitude > 89.5, "$altitude")
    }

    @Test
    fun midsummerInStockholmHasAShortNight() {
        val times = sunTimes(LocalDate(2026, 6, 21), stockholm, 59.33, 18.07)
        assertNear(LocalTime(3, 31), times.sunrise)
        assertNear(LocalTime(22, 8), times.sunset)
    }

    @Test
    fun sunStaysUpOrDownInTheFarNorth() {
        val summer = sunTimes(LocalDate(2026, 6, 21), stockholm, 67.86, 20.23)
        assertNull(summer.sunrise)
        assertNull(summer.sunset)
        assertNull(sunTimes(LocalDate(2026, 12, 21), stockholm, 67.86, 20.23).sunrise)
    }

    private fun assertNear(expected: LocalTime, actual: Instant?) {
        val time = actual!!.toLocalDateTime(stockholm).time
        val minutes = (time.toSecondOfDay() - expected.toSecondOfDay()) / 60
        assertTrue(minutes in -4..4, "expected about $expected but was $time")
    }

    @Test
    fun readsAForecast() {
        val text = """{"latitude":59.3,"hourly":{"time":[1767225600,1767229200,1767232800],
            "temperature_2m":[-3.4,null,1.0],"weather_code":[71,3,95]},"elevation":10}"""
        val now = Instant.fromEpochSeconds(1767225600)
        val forecast = parseForecast(text, Place("", 59.33, 18.07), now)
        assertEquals(WeatherKind.SNOW, forecast.at(now + 0.5.hours)?.kind)
        assertEquals(-3.4, forecast.at(now)?.temperature)
        assertNull(forecast.at(now + 1.hours))
        assertEquals(WeatherKind.THUNDER, forecast.at(now + 2.hours)?.kind)
        assertNull(forecast.at(now + 3.hours))
        assertNull(forecast.at(now - 0.5.hours))
    }

    @Test
    fun readsPlaces() {
        val text = """{"results":[{"name":"Lund","latitude":55.7,"longitude":13.19,"admin1":"Skåne","country":"Sverige"}]}"""
        assertEquals(listOf(Place("Lund, Skåne, Sverige", 55.7, 13.19)), parsePlaces(text))
        assertEquals(emptyList(), parsePlaces("""{"generationtime_ms":0.5}"""))
    }

    @Test
    fun groupsWeatherCodes() {
        assertEquals(WeatherKind.CLEAR, weatherKind(1))
        assertEquals(WeatherKind.CLOUDY, weatherKind(3))
        assertEquals(WeatherKind.RAIN, weatherKind(81))
        assertEquals(WeatherKind.SNOW, weatherKind(86))
    }

    @Test
    fun picksIconsFromTheTitle() {
        fun category(title: String) = CalendarEntry("1", title, LocalDate(2027, 1, 1)).category
        assertEquals(EntryCategory.DENTIST, category("Tandläkare Anna"))
        assertEquals(EntryCategory.SPORT, category("Match mot Lugi"))
        assertEquals(EntryCategory.WORK, category("Weekly meeting"))
        assertEquals(EntryCategory.SCHOOL, category("Skolavslutning"))
        assertEquals(EntryCategory.OTHER, category("Catering"))
        assertEquals(EntryCategory.OTHER, category(""))
    }

    @Test
    fun countsDownToWhatHasNotStarted() {
        val now = Instant.parse("2027-01-10T08:00:00Z")
        val trip = CalendarEntry("trip", "Trip", LocalDate(2027, 1, 8), endDate = LocalDate(2027, 1, 14))
        val lunch = CalendarEntry("lunch", "Lunch", LocalDate(2027, 1, 11), startTime = LocalTime(12, 0))
        assertEquals(lunch, listOf(trip, lunch).nextUp(now, stockholm))
        assertEquals(trip, listOf(trip).nextUp(now, stockholm))
        assertNull(emptyList<CalendarEntry>().nextUp(now, stockholm))
    }

    @Test
    fun countsDownInDaysThenHours() {
        val now = Instant.parse("2027-01-10T08:20:30Z") // 09:20:30 in Stockholm
        fun left(day: Int, time: LocalTime?) =
            CalendarEntry("1", "Dentist", LocalDate(2027, 1, day), startTime = time).countdown(now, stockholm)
        assertEquals(Countdown.Days(4), left(14, LocalTime(10, 0)))
        assertEquals(Countdown.Hours(24, 40), left(11, LocalTime(10, 0)))
        assertEquals(Countdown.Hours(0, 1), left(10, LocalTime(9, 21)))
        assertEquals(Countdown.Ongoing, left(10, LocalTime(9, 0)))
        assertEquals(Countdown.Days(0), left(10, null))
        assertEquals(Countdown.Days(1), left(11, null))
        assertEquals(Countdown.Ongoing, left(9, null))
    }
}
