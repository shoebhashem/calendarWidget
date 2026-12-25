package com.calendarwidget.shared.sky

import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** Where the sky and weather are shown for. A blank [name] means the phone's own location. */
@Serializable
data class Place(val name: String, val latitude: Double, val longitude: Double) {
    val isPhoneLocation: Boolean get() = name.isBlank()
}

enum class WeatherKind { CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, RAIN, SNOW, THUNDER }

@Serializable
data class HourWeather(val temperature: Double, val kind: WeatherKind)

/** Hour by hour from [firstHour]. */
@Serializable
data class Forecast(
    val place: Place,
    val fetchedAt: Instant,
    val firstHour: Instant,
    val hours: List<HourWeather?>,
) {
    /** Null outside the days the forecast covers. */
    fun at(time: Instant): HourWeather? {
        val seconds = (time - firstHour).inWholeSeconds
        return if (seconds < 0) null else hours.getOrNull((seconds / 3600).toInt())
    }
}

interface WeatherApi {
    suspend fun forecast(place: Place): Forecast
    suspend fun search(name: String, language: String): List<Place>
}
