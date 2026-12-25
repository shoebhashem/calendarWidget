package com.calendarwidget.shared.sky

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.round
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * open-meteo.com: 16 days ahead, no key. Free for non-commercial use only,
 * so an app with ads or a price needs their paid plan or another [WeatherApi].
 */
class OpenMeteo(private val clock: Clock = Clock.System) : WeatherApi {
    private val http by lazy { HttpClient() }

    override suspend fun forecast(place: Place): Forecast {
        val response = http.get("https://api.open-meteo.com/v1/forecast") {
            // Two decimals is about a kilometre: plenty for weather, and no more than the service needs to know.
            parameter("latitude", twoDecimals(place.latitude))
            parameter("longitude", twoDecimals(place.longitude))
            parameter("hourly", "temperature_2m,weather_code")
            parameter("forecast_days", 16)
            parameter("timeformat", "unixtime")
        }
        return parseForecast(response.text(), place, clock.now())
    }

    override suspend fun search(name: String, language: String): List<Place> {
        val response = http.get("https://geocoding-api.open-meteo.com/v1/search") {
            parameter("name", name)
            parameter("count", 5)
            parameter("language", language)
        }
        return parsePlaces(response.text())
    }

    private suspend fun HttpResponse.text(): String {
        check(status.isSuccess()) { "Weather service answered $status" }
        return bodyAsText()
    }
}

private val json = Json { ignoreUnknownKeys = true }

private fun twoDecimals(value: Double) = round(value * 100) / 100

@Serializable
private data class ForecastAnswer(val hourly: Hourly)

@Serializable
private data class Hourly(
    val time: List<Long>,
    @SerialName("temperature_2m") val temperature: List<Double?>,
    @SerialName("weather_code") val code: List<Int?>,
)

internal fun parseForecast(text: String, place: Place, now: Instant): Forecast {
    val hourly = json.decodeFromString(ForecastAnswer.serializer(), text).hourly
    return Forecast(
        place = place,
        fetchedAt = now,
        firstHour = Instant.fromEpochSeconds(hourly.time.first()),
        hours = hourly.time.indices.map { i ->
            val temperature = hourly.temperature.getOrNull(i)
            val code = hourly.code.getOrNull(i)
            if (temperature == null || code == null) null else HourWeather(temperature, weatherKind(code))
        },
    )
}

@Serializable
private data class PlacesAnswer(val results: List<PlaceResult> = emptyList())

@Serializable
private data class PlaceResult(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val admin1: String? = null,
    val country: String? = null,
)

internal fun parsePlaces(text: String): List<Place> =
    json.decodeFromString(PlacesAnswer.serializer(), text).results.map {
        Place(listOfNotNull(it.name, it.admin1, it.country).distinct().joinToString(", "), it.latitude, it.longitude)
    }

/** WMO weather codes, grouped by what the timeline can draw. */
internal fun weatherKind(code: Int): WeatherKind = when (code) {
    0, 1 -> WeatherKind.CLEAR
    2 -> WeatherKind.PARTLY_CLOUDY
    45, 48 -> WeatherKind.FOG
    in 51..67, in 80..82 -> WeatherKind.RAIN
    in 71..77, 85, 86 -> WeatherKind.SNOW
    in 95..99 -> WeatherKind.THUNDER
    else -> WeatherKind.CLOUDY
}
