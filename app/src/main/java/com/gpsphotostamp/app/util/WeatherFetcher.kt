package com.gpsphotostamp.app.util

import com.gpsphotostamp.app.model.WeatherData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

object WeatherFetcher {

    private var lastKey: String? = null
    private var lastWeather: WeatherData? = null
    private var lastFetchMillis: Long = 0L

    /**
     * Fetches current Wind (km/h), Surface Pressure (hPa), Relative Humidity (%),
     * and Temperature (°C) from Open-Meteo (free, no API key required).
     */
    suspend fun fetchCurrentWeather(lat: Double, lng: Double): WeatherData? {
        val key = String.format(Locale.US, "%.2f,%.2f", lat, lng)
        val now = System.currentTimeMillis()
        if (key == lastKey && lastWeather != null && (now - lastFetchMillis) < 10 * 60_000L) {
            return lastWeather
        }

        return withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                val urlStr = String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f&current=temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m",
                    lat,
                    lng
                )
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "GPSPhotoStampApp/1.0")
                }

                if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                val current = root.optJSONObject("current") ?: return@withContext null

                val temp = if (current.has("temperature_2m")) current.optDouble("temperature_2m") else Double.NaN
                val humidity = if (current.has("relative_humidity_2m")) current.optDouble("relative_humidity_2m") else Double.NaN
                val pressure = if (current.has("surface_pressure")) current.optDouble("surface_pressure") else Double.NaN
                val wind = if (current.has("wind_speed_10m")) current.optDouble("wind_speed_10m") else Double.NaN

                val data = WeatherData(
                    windKmh = wind.takeIf { !it.isNaN() },
                    pressureHpa = pressure.takeIf { !it.isNaN() },
                    humidityPercent = humidity.takeIf { !it.isNaN() }?.roundToInt(),
                    temperatureC = temp.takeIf { !it.isNaN() }
                )
                if (data.hasAnyData) {
                    lastKey = key
                    lastWeather = data
                    lastFetchMillis = now
                    data
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            } finally {
                conn?.disconnect()
            }
        }
    }
}
