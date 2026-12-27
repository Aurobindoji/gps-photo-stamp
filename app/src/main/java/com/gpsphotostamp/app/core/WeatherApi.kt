package com.gpsphotostamp.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/** Requests to Open-Meteo (free, no key) and what comes back. */
object WeatherApi {
    private const val FIELDS = "temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m"
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR

    /** Up to this long after the photo was taken, the present weather is its weather. */
    const val CURRENT_MS = HOUR

    /**
     * The address to ask, or null for a time nobody can know about. Older photos get the weather of
     * their own hour, never today's. The place is rounded to about 1 km before it leaves the phone.
     */
    fun url(place: LatLng, timeMillis: Long, nowMillis: Long): String? {
        val where = String.format(Locale.US, "latitude=%.2f&longitude=%.2f", place.lat, place.lng)
        val age = nowMillis - timeMillis
        if (abs(age) <= CURRENT_MS) return "https://api.open-meteo.com/v1/forecast?$where&current=$FIELDS"
        if (age < 0 || timeMillis < OLDEST) return null
        val hour = StampText.time((timeMillis + HOUR / 2) / HOUR * HOUR, "yyyy-MM-dd'T'HH:mm", TimeZone.getTimeZone("GMT"))
        val server = if (age < 80 * DAY) "https://api.open-meteo.com/v1/forecast" else "https://archive-api.open-meteo.com/v1/archive"
        return "$server?$where&hourly=$FIELDS&start_hour=$hour&end_hour=$hour"
    }

    /** Null when the answer holds no weather. */
    fun parse(json: String): Weather? {
        val root = JSONObject(json)
        val block = root.optJSONObject("current") ?: root.optJSONObject("hourly") ?: return null
        fun value(name: String): Double? {
            val raw = when (val v = block.opt(name)) {
                is JSONArray -> v.opt(0)
                else -> v
            }
            return (raw as? Number)?.toDouble()?.takeIf { it.isFinite() }
        }
        return Weather(
            windKmh = value("wind_speed_10m"),
            pressureHpa = value("surface_pressure"),
            humidityPercent = value("relative_humidity_2m")?.roundToInt(),
            temperatureC = value("temperature_2m"),
        ).takeUnless { it.isEmpty }
    }

    private const val OLDEST = -946_771_200_000L   // 1940-01-01, where the archive starts
}
