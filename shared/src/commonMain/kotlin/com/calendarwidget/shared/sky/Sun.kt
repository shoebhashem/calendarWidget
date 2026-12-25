package com.calendarwidget.shared.sky

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Altitude of the sun's centre at sunrise and sunset, with refraction and the sun's own size included. */
private const val HORIZON_DEGREES = -0.833

private const val RAD = PI / 180
private const val J2000_SECONDS = 946_728_000L

/**
 * Degrees the sun stands above the horizon; negative at night. Uses the
 * Astronomical Almanac's short formula, which is good to about 0.01 degrees until 2050.
 */
fun sunAltitude(at: Instant, latitude: Double, longitude: Double): Double {
    val days = (at.epochSeconds - J2000_SECONDS) / 86_400.0
    val meanLongitude = 280.460 + 0.9856474 * days
    val anomaly = (357.528 + 0.9856003 * days) * RAD
    val ecliptic = (meanLongitude + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly)) * RAD
    val tilt = (23.439 - 0.0000004 * days) * RAD
    val rightAscension = atan2(cos(tilt) * sin(ecliptic), cos(ecliptic))
    val declination = asin(sin(tilt) * sin(ecliptic))
    val siderealDegrees = 280.46061837 + 360.98564736629 * days + longitude
    val hourAngle = siderealDegrees * RAD - rightAscension
    val lat = latitude * RAD
    return asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)) / RAD
}

/** Null where the sun doesn't cross the horizon that day, as in northern summers and winters. */
data class SunTimes(val sunrise: Instant?, val sunset: Instant?)

fun sunTimes(date: LocalDate, zone: TimeZone, latitude: Double, longitude: Double): SunTimes {
    val start = date.atStartOfDayIn(zone)
    var sunrise: Instant? = null
    var sunset: Instant? = null
    fun above(at: Instant) = sunAltitude(at, latitude, longitude) > HORIZON_DEGREES
    // Steps of 10 minutes also catch the very short days around polar night.
    val step = 10.minutes
    var from = start
    val end = start + 24.hours
    while (from < end) {
        val to = from + step
        val before = above(from)
        if (before != above(to)) {
            var low = from
            var high = to
            while (high - low > 5.seconds) {
                val middle = low + (high - low) / 2
                if (above(middle) == before) low = middle else high = middle
            }
            if (before) sunset = sunset ?: high else sunrise = sunrise ?: high
        }
        from = to
    }
    return SunTimes(sunrise, sunset)
}
